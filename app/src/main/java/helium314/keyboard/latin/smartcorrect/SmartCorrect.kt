// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.profiles.Profiles
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Entry point of the smart autocorrect layer. Owns the persistent personal models and is called from
 * the suggestion pipeline (ranking / autocorrect decision) and from the input logic (learning, revisions).
 */
object SmartCorrect {
    private const val TAG = "SmartCorrect"
    const val PREF_ENABLED = "smart_correct_enabled"
    const val PREF_AGGRESSIVENESS = "smart_correct_aggressiveness"
    const val PREF_NEURAL = "smart_correct_neural"
    // the keys keep their old names, so settings survive the update
    const val PREF_REVISE = "smart_correct_previous_word"
    const val PREF_REVISE_COUNT = "smart_correct_previous_word_count"
    const val PREF_SYMBOL_FIX = "smart_correct_symbol_fix"
    const val DEFAULT_REVISE_COUNT = 3

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "smartcorrect-io").apply { isDaemon = true } }
    private var prefs: SharedPreferences? = null
    private var dir: File? = null
    @Volatile private var initialized = false
    @Volatile private var loading = false
    @Volatile private var loadFailed = false
    private var appContext: Context? = null

    val personal = PersonalNgram()
    val memory = CorrectionMemory()
    val corrector = SmartCorrector(personal, memory)
    /** the last committed words, for revising them as the sentence goes on (main thread) */
    val recent = RecentWords()

    /** removes a word from the keyboard's own typing history too (set by LatinIME, which owns the dictionaries) */
    @Volatile var decoderForget: ((String) -> Unit)? = null

    /** asks the keyboard to recompute the suggestion strip (set by LatinIME; called from a background thread) */
    @Volatile var refreshRequester: (() -> Unit)? = null
    /** benchmarks / tests: compute LM scores inline instead of in the background */
    @Volatile var synchronousNeural = false

    @Volatile var neuralLm: ContextLm? = null
        set(v) {
            field = v
            corrector.neural?.close()
            corrector.neural = v?.let { NeuralScorer(it, synchronousNeural) { refreshRequester?.invoke() } }
        }

    /** If an LM result for the current word is still being computed, wait a short time for it (called when a word is committed). */
    fun awaitNeural(maxMs: Long): Boolean = corrector.neural?.let { if (it.isPending()) it.await(maxMs) else false } ?: false

    /** state of the smart autocorrect in words, for the settings screen */
    fun status(context: Context): String {
        init(context)
        if (!neuralEnabled) return "Language model off. Learned ${personal.vocabularySize()} of your words."
        val sc = corrector.neural
        return when {
            sc != null && sc.calls > 0 -> "Ready. Learned ${personal.vocabularySize()} of your words. " +
                "Checks take ${"%.0f".format(sc.avgMs)} ms on average."
            sc != null -> "Ready. Learned ${personal.vocabularySize()} of your words."
            loading -> "Loading the language model…"
            loadFailed -> "The language model could not be loaded on this device; corrections work without it."
            else -> "The language model loads when you start typing."
        }
    }

    fun neuralPending(): Boolean = useNeural && (corrector.neural?.isPending() ?: false)

    private fun dataDir(context: Context) = Profiles.filesDir(context)?.let { File(it, "smartcorrect").apply { mkdirs() } }

    /** held while what was learned is read, written or exchanged, so it never ends up in the wrong profile */
    private val dataLock = Any()

    /**
     * What is learned belongs to the profile, the language model is shared. [change] switches the profile: before that,
     * everything learned is stored in the old one, and after it what the new one knows is loaded.
     */
    @Synchronized fun <T> changeProfile(change: () -> T): T = synchronized(dataLock) {
        latestReview.incrementAndGet() // no fixes for words written with the old profile
        if (!initialized) return change()
        flush()
        recent.clear()
        lastTyped = null
        val result = change()
        dir = appContext?.let { dataDir(it) }
        loadData()
        result
    }

    @Synchronized fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        appContext = app
        prefs = app.prefs()
        dir = dataDir(app)
        loadData()
        initialized = true
        prefs?.registerOnSharedPreferenceChangeListener(prefListener)
        ensureModel()
    }

    /** the switches take effect right away: a model that is switched off is unloaded, and nothing more is judged */
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != PREF_NEURAL && key != PREF_ENABLED && key != PREF_REVISE && key != PREF_SYMBOL_FIX) return@OnSharedPreferenceChangeListener
        latestReview.incrementAndGet() // a check waiting to run is dropped
        if (modelWanted) ensureModel() else unloadModel()
    }

    /** the model is used only with smart autocorrect and its language model both switched on */
    private val modelWanted: Boolean get() = neuralEnabled && (prefs?.getBoolean(PREF_ENABLED, true) ?: false)

    /** frees the language model (memory, and no thread computes anything anymore) */
    private fun unloadModel() {
        val lm = neuralLm ?: return
        neuralLm = null // stops the scorer
        io.execute { (lm as? LlamaLm)?.close() } // waits for a computation still running, then frees
        Log.i(TAG, "language model unloaded")
    }

    /** (re)reads what was learned, e.g. after restoring a backup */
    @Synchronized fun loadData(): Unit = synchronized(dataLock) {
        val d = dir ?: return
        personal.clear(); memory.clear()
        personal.load(File(d, "ngram.tsv"))
        memory.load(File(d, "corrections.tsv"))
        File(d, "replacements.tsv").delete() // left over from the removed custom replacements feature
    }

    /** loads the language model in the background if it is switched on and not loaded yet; never blocks */
    fun ensureModel() {
        val app = appContext ?: return
        if (!modelWanted || neuralLm != null || loading || loadFailed) return
        loading = true
        io.execute {
            runCatching { NeuralLmLoader.tryLoad(app) }
                .onSuccess { if (it == null) loadFailed = true else if (modelWanted) neuralLm = it else (it as? LlamaLm)?.close() }
                .onFailure { loadFailed = true; Log.w(TAG, "neural LM unavailable: $it") }
            loading = false
            refreshRequester?.invoke()
        }
    }

    val enabled: Boolean get() = initialized && (prefs?.getBoolean(PREF_ENABLED, true) ?: false)
    val aggressiveness: Double get() = (prefs?.getFloat(PREF_AGGRESSIVENESS, 0.5f) ?: 0.5f).toDouble()
    val neuralEnabled: Boolean get() = prefs?.getBoolean(PREF_NEURAL, true) ?: true
    private val useNeural: Boolean get() = modelWanted.also { if (it) ensureModel() }

    val reviseEnabled: Boolean get() = enabled && neuralEnabled && (prefs?.getBoolean(PREF_REVISE, true) ?: false)
    /** a letter that came out as the symbol next to it ("co.e") is fixed like a typo (needs the language model; a setting) */
    val symbolFixEnabled: Boolean get() = enabled && neuralEnabled && (prefs?.getBoolean(PREF_SYMBOL_FIX, true) ?: false)
    /** one switch for both: backspace undoes an autocorrection and an earlier-word fix */
    val reviseUndo: Boolean get() = prefs?.getBoolean(Settings.PREF_BACKSPACE_REVERTS_AUTOCORRECT,
        Defaults.PREF_BACKSPACE_REVERTS_AUTOCORRECT) ?: Defaults.PREF_BACKSPACE_REVERTS_AUTOCORRECT
    val reviseCount: Int get() = prefs?.getInt(PREF_REVISE_COUNT, DEFAULT_REVISE_COUNT) ?: DEFAULT_REVISE_COUNT

    private val latestReview = AtomicInteger()
    private val reviewer = Executors.newSingleThreadExecutor { r -> Thread(r, "smartcorrect-revise").apply { isDaemon = true } }

    /**
     * Re-judges the last words in [text] (which ends with a space) in the background; calls [onRevision] from that
     * thread if one should change. A newer request supersedes this one, and the current word always has priority.
     */
    fun reviseRecent(text: String, records: List<WordRecord>, symbols: SymbolFix?, onRevision: (Revision) -> Unit) {
        if (!useNeural) return
        val lm = neuralLm ?: return
        // without earlier-word fixes only words with a symbol in them are looked at
        val count = if (reviseEnabled) reviseCount else 0
        if (count == 0 && symbols == null) return
        val aggr = aggressiveness
        val request = latestReview.incrementAndGet()
        reviewer.execute {
            if (request != latestReview.get()) return@execute
            // the word being typed has priority: wait for its check instead of giving up, but stop for a newer review
            val deadline = System.currentTimeMillis() + 3000
            val stop = {
                while (request == latestReview.get() && corrector.neural?.isPending() == true
                    && System.currentTimeMillis() < deadline) corrector.neural?.await(50)
                request != latestReview.get() || System.currentTimeMillis() >= deadline
            }
            runCatching { ContextReviser.review(text, records, lm, corrector, count, aggr, stop, symbols)?.let(onRevision) }
                .onFailure { Log.w(TAG, "revision failed: $it") }
        }
    }

    /** a revision was made: move the n-gram counts to the new word */
    fun onRevised(prev: List<String>, r: Revision, learn: Boolean) {
        if (!initialized || !learn) return
        personal.unlearn(prev, r.from)
        // a word with a symbol in it was committed in parts ("co", "e"), each learned as a word: take those back
        if (ContextReviser.symbolPositions(r.from).isNotEmpty()) {
            var before = prev
            for (part in r.from.split(Regex("[^\\p{L}'’-]+")).filter { it.isNotEmpty() }) {
                personal.unlearn(before, part)
                before = listOf(part)
            }
        }
        personal.learn(prev, r.to)
        scheduleSave()
    }

    /**
     * The symbols of a fix like "co.e" -> "come" and the letters they became ("." -> "m"), so that what is learned
     * about a symbol counts for every word.
     */
    private fun symbolSlips(r: Revision): List<Pair<String, String>> {
        // an apostrophe that was added on top ("tha5s" -> "that's") is not part of the slip
        val to = if (r.to.length == r.typed.length + 1 && !r.typed.contains('\'')) r.to.replaceFirst("'", "") else r.to
        if (r.typed.length != to.length) return emptyList()
        return ContextReviser.symbolPositions(r.typed).mapNotNull { p ->
            val l = to[p]
            if (l.isLetter() || l == '\'') r.typed[p].toString() to l.lowercaseChar().toString() else null
        }
    }

    /** the user left the revision in place. Shared with ordinary autocorrect. */
    fun onRevisionKept(r: Revision) {
        if (!initialized) return
        memory.onAccepted(r.typed, r.to)
        ContextReviser.phrasePair(r)?.let { (a, b) -> memory.onAccepted(a, b) }
        symbolSlips(r).forEach { (s, l) -> memory.onAccepted(s, l) }
        scheduleSave()
    }

    /**
     * The user did not want the revision: they undid it with backspace, or went back and wrote the word again
     * ([restoredWord] is what they wrote, or null when backspace put the old word back). The change is remembered
     * as rejected, so neither the word being typed nor an earlier word gets it again, and the word counts that
     * [onRevised] moved are moved back: what the user wrote is their own word.
     */
    fun onRevisionRejected(r: Revision, restoredWord: String?) {
        if (!initialized) return
        memory.onRejected(r.typed, r.to)
        if (!r.from.equals(r.typed, true)) memory.onRejected(r.from, r.to)
        // a confused pair (its / it's) is undone for this phrase; elsewhere that only counts a little
        ContextReviser.phrasePair(r)?.let { (a, b) -> memory.onRejected(a, b) }
        symbolSlips(r).forEach { (s, l) -> memory.onRejected(s, l) }
        personal.unlearn(r.prev, r.to)
        // a word committed by the user is learned when it is committed; one put back by backspace is learned here
        if (restoredWord == null) personal.learn(r.prev, r.from)
        scheduleSave()
    }

    /** test/benchmark hook: sees the raw inputs of every evaluation */
    @Volatile var captureHook: ((String, Boolean, List<Candidate>, List<String>) -> Unit)? = null

    const val CONTEXT_CHARS = 160

    // the last word evaluated and whether a dictionary knows it, so that the record of the committed word agrees
    @Volatile private var lastTyped: String? = null
    @Volatile private var lastTypedKnown = true

    /** whether a dictionary knew [typed] when it was evaluated, else [fallback] */
    fun typedKnown(typed: String, fallback: Boolean): Boolean = if (typed == lastTyped) lastTypedKnown else fallback
    @Volatile private var lastJudged = true
    /** whether the language model had its say on [typed] as it was typed (the last evaluation of that word) */
    fun typedJudged(typed: String): Boolean = typed != lastTyped || lastJudged

    fun evaluate(typed: String, typedKnown: Boolean, candidates: List<Candidate>, prev: List<String>, contextText: String = ""): Result {
        captureHook?.invoke(typed, typedKnown, candidates, prev)
        lastTypedKnown = typedKnown; lastTyped = typed
        return corrector.evaluate(typed, typedKnown, candidates, prev, tidyContext(contextText), aggressiveness, useNeural)
            .also { lastJudged = it.lmUsed || !useNeural }
    }

    /**
     * The language model's score (log probability) of the [words] a swipe may mean, after [contextText].
     * Waits up to [maxWaitMs] for it (not on the main thread!); null if the model is off, not loaded or too slow.
     */
    fun scoreSwipe(contextText: String, words: List<String>, maxWaitMs: Long): DoubleArray? {
        if (!enabled || !useNeural || words.size < 2) return null
        val scorer = corrector.neural ?: return null
        val context = tidyContext(contextText)
        val start = System.nanoTime()
        scorer.scores(context, words)?.let { return it }
        while (true) {
            val waited = (System.nanoTime() - start) / 1_000_000
            val limit = if (hurrySwipe) minOf(maxWaitMs, HURRY_WAIT_MS) else maxWaitMs
            if (waited >= limit) return null
            // only the latest request is kept, and another one may have replaced this one: then this asks again
            if (scorer.await(minOf(15, limit - waited))) scorer.scores(context, words)?.let { return it }
        }
    }

    /** to be called while the finger is moving: the model reads the text before the word already, see [scoreSwipe] */
    fun warmSwipe(contextText: String) {
        if (enabled && useNeural) corrector.neural?.warm(tidyContext(contextText))
    }

    /** set while the user is already going on after a swipe: its word is needed soon */
    @Volatile var hurrySwipe = false
    private const val HURRY_WAIT_MS = 300L

    /** last words of the text before the cursor, starting at a word boundary, so the LM never sees a cut-off word */
    internal fun tidyContext(text: String): String {
        var t = text.trimEnd()
        if (t.length >= CONTEXT_CHARS - 2) { val i = t.indexOf(' '); if (i in 0 until t.length - 1) t = t.substring(i + 1) }
        return t.trimStart()
    }

    /** previous words, oldest first. The beginning-of-sentence marker is mapped to [PersonalNgram.BOS] */
    fun prevWords(ctx: NgramContext): List<String> =
        ctx.extractPrevWordsContextArray().map { if (it == NgramContext.BEGINNING_OF_SENTENCE_TAG) PersonalNgram.BOS else it }

    // ---- learning hooks -------------------------------------------------------------------------------

    fun onWordCommitted(ctx: NgramContext, word: String) {
        if (!initialized || word.isEmpty() || !word.first().isLetter()) return
        personal.learn(prevWords(ctx), word)
        scheduleSave()
    }

    fun onAutoCorrected(typed: String, corrected: String) {
        if (!initialized) return
        memory.onAccepted(typed, corrected); scheduleSave()
    }

    fun onReverted(ctx: NgramContext, typed: String, corrected: String) {
        if (!initialized) return
        memory.onRejected(typed, corrected)
        personal.unlearn(prevWords(ctx), corrected)
        scheduleSave()
    }

    fun onKeptTyped(typed: String, alternative: String) {
        if (!initialized || typed.isEmpty()) return
        memory.onKeptTyped(typed, alternative); scheduleSave()
    }

    fun onSuggestionPicked(typed: String, picked: String) {
        if (!initialized || typed.isEmpty() || typed.equals(picked, true)) return
        memory.onPicked(typed, picked); scheduleSave()
    }

    @Volatile private var savePending = false
    private fun scheduleSave() {
        if (savePending) return
        savePending = true
        io.execute {
            Thread.sleep(5000)
            savePending = false
            flush()
        }
    }

    fun flush(): Unit = synchronized(dataLock) {
        val d = dir ?: return
        runCatching { d.mkdirs(); personal.save(File(d, "ngram.tsv")); memory.save(File(d, "corrections.tsv")) }
            .onFailure { Log.w(TAG, "saving failed: $it") }
    }

    // ---- the language model screen in the settings ---------------------------------------------------

    class Stats(
        val wordsLearned: Int, val sequences: Int, val wordsTyped: Float, val personalActive: Boolean,
        val corrections: Int, val neuralOn: Boolean, val modelLoaded: Boolean, val modelLoading: Boolean,
        val modelFailed: Boolean, val checks: Int, val avgMs: Double, val maxMs: Long, val modelName: String?,
    )

    fun stats(context: Context): Stats {
        init(context)
        val sc = corrector.neural
        return Stats(personal.vocabularySize(), personal.sequenceCount(), personal.totalCount(),
            personal.totalCount() >= personal.activeFrom, memory.size(), neuralEnabled, neuralLm != null, loading,
            loadFailed, sc?.calls ?: 0, sc?.avgMs ?: 0.0, sc?.maxMs ?: 0L, NeuralLmLoader.loadedName)
    }

    /** the words learned from the user's typing, most frequent first, with how often they were written */
    fun learnedWords(context: Context): List<Pair<String, Float>> { init(context); return personal.words() }

    /** forgets a word learned by mistake, here and in the keyboard's typing history */
    fun forgetWord(word: String) {
        personal.removeWord(word)
        runCatching { decoderForget?.invoke(word) }
        flushSoon()
    }

    /** teaches a word by hand: from now on it counts as one of the user's words */
    fun addWord(context: Context, word: String) {
        init(context)
        val w = word.trim()
        if (w.isEmpty() || w.contains(' ')) return
        val missing = SmartCorrector.USER_WORD_COUNT + 1f - personal.unigram(w)
        if (missing > 0f) personal.learn(emptyList(), w, missing)
        flushSoon()
    }

    /** the corrections remembered (accepted, undone, picked by hand), most used first */
    fun corrections(context: Context): List<CorrectionMemory.Entry> { init(context); return memory.all() }

    fun forgetCorrection(typed: String, corrected: String) { memory.remove(typed, corrected); flushSoon() }

    private fun flushSoon() { io.execute { flush() } }

    private val dataFiles = listOf("ngram.tsv", "corrections.tsv")

    /** writes what was learned (words and corrections) as a zip file, to move it to another device */
    fun exportLearned(context: Context, out: java.io.OutputStream) {
        init(context)
        io.submit {
            flush()
            val d = dir ?: return@submit
            java.util.zip.ZipOutputStream(out).use { zip ->
                for (name in dataFiles) {
                    val f = File(d, name)
                    if (!f.exists()) continue
                    zip.putNextEntry(java.util.zip.ZipEntry(name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }.get()
    }

    /**
     * Replaces what was learned on this device with a file from [exportLearned]. Returns false, and changes nothing,
     * if the file is not such a file.
     */
    fun importLearned(context: Context, input: java.io.InputStream): Boolean {
        init(context)
        val found = HashMap<String, ByteArray>()
        runCatching {
            java.util.zip.ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (!e.isDirectory && e.name in dataFiles) found[e.name] = zip.readBytes()
                }
            }
        }
        val ngram = found["ngram.tsv"]
        if (found.isEmpty() || (ngram != null && !String(ngram, Charsets.UTF_8).startsWith("v1\t"))) return false
        return io.submit<Boolean> {
            val d = dir ?: return@submit false
            d.mkdirs()
            for (name in dataFiles) {
                val f = File(d, name)
                val bytes = found[name]
                if (bytes == null) { f.delete(); continue }
                val tmp = File(d, "$name.tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(f)
            }
            loadData()
            true
        }.get()
    }

    /** wipe everything learned (settings button) */
    fun resetAll(): Unit = synchronized(dataLock) {
        personal.clear(); memory.clear()
        val d = dir ?: return
        File(d, "ngram.tsv").delete(); File(d, "corrections.tsv").delete()
    }
}
