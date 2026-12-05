// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.latin.NgramContext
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
    const val DEFAULT_REVISE_COUNT = 3
    const val PREF_REVISE_UNDO = "smart_correct_previous_word_revert"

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
    val replacements = Replacements()
    /** the last committed words, for revising them as the sentence goes on (main thread) */
    val recent = RecentWords()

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

    @Synchronized fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        appContext = app
        prefs = app.prefs()
        dir = File(app.filesDir, "smartcorrect").apply { mkdirs() }
        loadData()
        initialized = true
        ensureModel()
    }

    /** (re)reads what was learned and the user's replacements, e.g. after restoring a backup */
    @Synchronized fun loadData() {
        val d = dir ?: return
        personal.clear(); memory.clear()
        personal.load(File(d, "ngram.tsv"))
        memory.load(File(d, "corrections.tsv"))
        replacements.load(File(d, "replacements.tsv")) // not wiped by resetAll: the user wrote these
    }

    /** loads the language model in the background if it is switched on and not loaded yet; never blocks */
    fun ensureModel() {
        val app = appContext ?: return
        if (!neuralEnabled || neuralLm != null || loading || loadFailed) return
        loading = true
        io.execute {
            runCatching { NeuralLmLoader.tryLoad(app) }
                .onSuccess { if (it != null) neuralLm = it else loadFailed = true }
                .onFailure { loadFailed = true; Log.w(TAG, "neural LM unavailable: $it") }
            loading = false
            refreshRequester?.invoke()
        }
    }

    val enabled: Boolean get() = initialized && (prefs?.getBoolean(PREF_ENABLED, true) ?: false)
    val aggressiveness: Double get() = (prefs?.getFloat(PREF_AGGRESSIVENESS, 0.5f) ?: 0.5f).toDouble()
    val neuralEnabled: Boolean get() = prefs?.getBoolean(PREF_NEURAL, true) ?: true
    private val useNeural: Boolean get() = neuralEnabled.also { if (it) ensureModel() }

    val reviseEnabled: Boolean get() = enabled && neuralEnabled && (prefs?.getBoolean(PREF_REVISE, true) ?: false)
    val reviseUndo: Boolean get() = prefs?.getBoolean(PREF_REVISE_UNDO, false) ?: false
    val reviseCount: Int get() = prefs?.getInt(PREF_REVISE_COUNT, DEFAULT_REVISE_COUNT) ?: DEFAULT_REVISE_COUNT

    private val latestReview = AtomicInteger()
    private val reviewer = Executors.newSingleThreadExecutor { r -> Thread(r, "smartcorrect-revise").apply { isDaemon = true } }

    /**
     * Re-judges the last words in [text] (which ends with a space) in the background; calls [onRevision] from that
     * thread if one should change. A newer request supersedes this one, and the current word always has priority.
     */
    fun reviseRecent(text: String, records: List<WordRecord>, onRevision: (Revision) -> Unit) {
        if (!useNeural) return
        val lm = neuralLm ?: return
        val count = reviseCount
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
            runCatching { ContextReviser.review(text, records, lm, corrector, count, aggr, stop)?.let(onRevision) }
                .onFailure { Log.w(TAG, "revision failed: $it") }
        }
    }

    /** a revision was made: move the n-gram counts to the new word */
    fun onRevised(prev: List<String>, r: Revision, learn: Boolean) {
        if (!initialized || !learn) return
        personal.unlearn(prev, r.from)
        personal.learn(prev, r.to)
        scheduleSave()
    }

    /** the user left the revision in place ([kept]) or put the old word back. Shared with ordinary autocorrect. */
    fun onRevisionOutcome(r: Revision, kept: Boolean) {
        if (!initialized) return
        if (kept) memory.onAccepted(r.typed, r.to) else memory.onRejected(r.typed, r.to)
        scheduleSave()
    }

    /** test/benchmark hook: sees the raw inputs of every evaluation */
    @Volatile var captureHook: ((String, Boolean, List<Candidate>, List<String>) -> Unit)? = null

    const val CONTEXT_CHARS = 160

    fun evaluate(typed: String, typedKnown: Boolean, candidates: List<Candidate>, prev: List<String>, contextText: String = ""): Result {
        captureHook?.invoke(typed, typedKnown, candidates, prev)
        return corrector.evaluate(typed, typedKnown, candidates, prev, tidyContext(contextText), aggressiveness, useNeural)
    }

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

    fun flush() {
        val d = dir ?: return
        runCatching { d.mkdirs(); personal.save(File(d, "ngram.tsv")); memory.save(File(d, "corrections.tsv")) }
            .onFailure { Log.w(TAG, "saving failed: $it") }
    }

    /** wipe everything learned (settings button) */
    fun resetAll() {
        personal.clear(); memory.clear()
        val d = dir ?: return
        File(d, "ngram.tsv").delete(); File(d, "corrections.tsv").delete()
    }
}
