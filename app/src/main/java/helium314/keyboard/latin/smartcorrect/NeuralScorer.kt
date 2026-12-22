// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

/**
 * Keeps the language model off the UI thread.
 *
 * [scores] never blocks in asynchronous mode: it returns cached scores, or schedules a background job and returns
 * null (the caller ranks without the LM for now). When the job finishes, [onReady] is invoked so the suggestion
 * strip can be recomputed with the new scores (they are then a cache hit). Only the most recent request is kept:
 * while the user keeps typing, stale requests are dropped.
 *
 * [synchronous] = true computes inline (unit tests / benchmarks).
 */
class NeuralScorer(
    private val lm: ContextLm,
    private val synchronous: Boolean = false,
    private val onReady: (() -> Unit)? = null,
) {
    private class Req(val key: String, val context: String, val words: List<String>)

    private val lock = Object()
    private val cache = object : LinkedHashMap<String, DoubleArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DoubleArray>?) = size > 128
    }
    private var pending: Req? = null
    private var running: String? = null
    private var warmed: String? = null
    @Volatile private var latestKey: String? = null
    @Volatile var lastDurationMs = 0L; private set
    @Volatile var calls = 0; private set
    @Volatile var avgMs = 0.0; private set
    @Volatile var maxMs = 0L; private set
    @Volatile var closed = false

    private val worker = if (synchronous) null else Thread({ loop() }, "smartcorrect-lm").apply { isDaemon = true; start() }

    private fun key(context: String, words: List<String>) = context + '\u0000' + words.joinToString("\u0001")

    fun scores(context: String, words: List<String>): DoubleArray? {
        val k = key(context, words)
        synchronized(lock) { cache[k]?.let { return it } }
        if (synchronous) return compute(k, context, words)
        synchronized(lock) {
            latestKey = k
            pending = Req(k, context, words)
            lock.notifyAll()
        }
        return null
    }

    /**
     * Lets the model read [context] now if it has nothing else to do, so that [scores] for it is quicker later: the
     * model remembers the text it read last. Has no result, and [onReady] is not called.
     */
    fun warm(context: String) {
        if (synchronous) return
        synchronized(lock) {
            if (warmed == context || pending != null || running != null) return
            warmed = context
            pending = Req("", context, listOf("the"))
            lock.notifyAll()
        }
    }

    /** true while a result for the latest request is still being computed or queued */
    fun isPending(): Boolean = synchronized(lock) { pending != null || running != null }

    /** wait (at most [ms]) until no job is pending; returns false on timeout */
    fun await(ms: Long): Boolean {
        val end = System.nanoTime() + ms * 1_000_000
        synchronized(lock) {
            while (pending != null || running != null) {
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0) return false
                lock.wait(left)
            }
        }
        return true
    }

    private fun compute(k: String, context: String, words: List<String>): DoubleArray? {
        val t0 = System.nanoTime()
        val r = runCatching { CapsFold.score(lm, context, words) }.getOrNull()
        lastDurationMs = (System.nanoTime() - t0) / 1_000_000
        calls++; avgMs += (lastDurationMs - avgMs) / minOf(calls, 50); if (lastDurationMs > maxMs) maxMs = lastDurationMs
        if (r != null) synchronized(lock) { cache[k] = r }
        return r
    }

    private fun loop() {
        while (!closed) {
            val req: Req
            synchronized(lock) {
                while (pending == null && !closed) lock.wait()
                if (closed) return
                req = pending!!; pending = null; running = req.key
            }
            if (req.key.isEmpty()) runCatching { CapsFold.score(lm, req.context, req.words) }
            else compute(req.key, req.context, req.words)
            val current: Boolean
            synchronized(lock) { running = null; current = latestKey == req.key && pending == null; lock.notifyAll() }
            if (current) runCatching { onReady?.invoke() }
        }
    }

    fun close() { closed = true; synchronized(lock) { lock.notifyAll() } }
}
