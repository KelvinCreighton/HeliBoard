// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import java.io.File
import java.util.concurrent.Executors

/**
 * Entry point of the smart autocorrect layer. Owns the persistent personal models and is called from
 * the suggestion pipeline (ranking / autocorrect decision) and from the input logic (learning).
 */
object SmartCorrect {
    private const val TAG = "SmartCorrect"
    const val PREF_ENABLED = "smart_correct_enabled"
    const val PREF_AGGRESSIVENESS = "smart_correct_aggressiveness"
    const val PREF_NEURAL = "smart_correct_neural"
    const val PREF_PREVIOUS_WORD = "smart_correct_previous_word"
    const val PREF_PREVIOUS_WORD_COUNT = "smart_correct_previous_word_count"
    const val DEFAULT_PREVIOUS_WORD_COUNT = 3
    const val PREF_PREVIOUS_WORD_REVERT = "smart_correct_previous_word_revert"

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "smartcorrect-io").apply { isDaemon = true } }
    private var prefs: SharedPreferences? = null
    private var dir: File? = null
    private var modelHint = ""
    @Volatile private var initialized = false

    val personal = PersonalNgram()
    val memory = CorrectionMemory()
    val corrector = SmartCorrector(personal, memory)
    val replacements = Replacements()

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
    /** human readable state of the language model, shown in settings */
    fun status(): String {
        if (!initialized) return "not started yet - type something first"
        if (!neuralEnabled) return "turned off"
        val sc = corrector.neural ?: return "no model loaded. Copy a .gguf model to $modelHint and restart the keyboard"
        return if (sc.calls == 0) "model loaded, no words scored yet"
        else "model loaded. Scoring: avg ${"%.0f".format(sc.avgMs)} ms, worst ${sc.maxMs} ms (${sc.calls} words) - " +
            "learned ${personal.vocabularySize()} words"
    }

    fun neuralPending(): Boolean = corrector.neural?.isPending() ?: false

    @Synchronized fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        prefs = app.prefs()
        dir = File(app.filesDir, "smartcorrect").apply { mkdirs() }
        modelHint = app.getExternalFilesDir(null)?.absolutePath?.plus("/model.gguf") ?: ""
        personal.load(File(dir, "ngram.tsv"))
        memory.load(File(dir, "corrections.tsv"))
        replacements.load(File(dir, "replacements.tsv")) // not wiped by resetAll: the user wrote these
        initialized = true
        runCatching { NeuralLmLoader.tryLoad(app)?.let { neuralLm = it } }
            .onFailure { Log.w(TAG, "neural LM unavailable: $it") }
    }

    val enabled: Boolean get() = initialized && (prefs?.getBoolean(PREF_ENABLED, true) ?: false)
    val aggressiveness: Double get() = (prefs?.getFloat(PREF_AGGRESSIVENESS, 0.5f) ?: 0.5f).toDouble()
    val neuralEnabled: Boolean get() = prefs?.getBoolean(PREF_NEURAL, true) ?: true

    val previousWordEnabled: Boolean get() = enabled && neuralEnabled && (prefs?.getBoolean(PREF_PREVIOUS_WORD, true) ?: false)
    val previousWordRevert: Boolean get() = prefs?.getBoolean(PREF_PREVIOUS_WORD_REVERT, false) ?: false

    val previousWordCount: Int get() = prefs?.getInt(PREF_PREVIOUS_WORD_COUNT, DEFAULT_PREVIOUS_WORD_COUNT) ?: DEFAULT_PREVIOUS_WORD_COUNT
    private val latestCheck = java.util.concurrent.atomic.AtomicInteger()

    private val rechecker = Executors.newSingleThreadExecutor { r -> Thread(r, "smartcorrect-prev").apply { isDaemon = true } }

    /** calls [onFix] from a background thread if the word before the last one in [text] should change */
    fun checkPreviousWord(text: String, onFix: (PreviousWord.Fix) -> Unit) {
        val lm = neuralLm ?: return
        val count = previousWordCount
        val request = latestCheck.incrementAndGet()
        rechecker.execute {
            // when checking several words, a newer request covers this one, so don't fall behind on old ones
            if (count > 1 && request != latestCheck.get()) return@execute
            runCatching { PreviousWord.check(text, lm, memory, count)?.let(onFix) }
                .onFailure { Log.w(TAG, "previous word check failed: $it") }
        }
    }

    /** a previous-word fix was made: remember it and move the n-gram counts to the new word */
    fun onPreviousWordFixed(prev: List<String>, fix: PreviousWord.Fix, learn: Boolean) {
        if (!initialized || !learn) return
        personal.unlearn(prev, fix.from)
        personal.learn(prev, fix.to)
        scheduleSave()
    }

    /** the user left the fix in place ([kept]) or put the old word back */
    fun onPreviousWordOutcome(fix: PreviousWord.Fix, kept: Boolean) {
        if (!initialized) return
        if (kept) memory.onAccepted(PreviousWord.key(fix.from), fix.to)
        else memory.onRejected(PreviousWord.key(fix.from), fix.to)
        scheduleSave()
    }

    /** test/benchmark hook: sees the raw inputs of every evaluation */
    @Volatile var captureHook: ((String, Boolean, List<Candidate>, List<String>) -> Unit)? = null

    const val CONTEXT_CHARS = 160

    fun evaluate(typed: String, typedKnown: Boolean, candidates: List<Candidate>, prev: List<String>, contextText: String = ""): Result {
        captureHook?.invoke(typed, typedKnown, candidates, prev)
        return corrector.evaluate(typed, typedKnown, candidates, prev, tidyContext(contextText), aggressiveness)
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
        runCatching { personal.save(File(d, "ngram.tsv")); memory.save(File(d, "corrections.tsv")) }
            .onFailure { Log.w(TAG, "saving failed: $it") }
    }

    /** wipe everything learned (settings button) */
    fun resetAll() {
        personal.clear(); memory.clear()
        val d = dir ?: return
        File(d, "ngram.tsv").delete(); File(d, "corrections.tsv").delete()
    }
}
