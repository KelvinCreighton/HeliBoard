// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import helium314.keyboard.latin.utils.Log

/** On-device language model (llama.cpp via JNI, GGUF file). Scores candidate words given the text before them. */
class LlamaLm private constructor(private var handle: Long) : ContextLm {
    @Volatile var lastMs = 0L; private set

    @Synchronized
    override fun score(contextText: String, candidates: List<String>): DoubleArray? {
        if (handle == 0L || candidates.isEmpty()) return null
        val t0 = System.nanoTime()
        val r = nativeScore(handle, contextText, candidates.toTypedArray()) ?: return null
        lastMs = (System.nanoTime() - t0) / 1_000_000
        return DoubleArray(r.size) { r[it].toDouble() }
    }

    @Synchronized fun close() { if (handle != 0L) nativeFree(handle); handle = 0L }

    companion object {
        private const val TAG = "LlamaLm"
        private val libLoaded: Boolean by lazy {
            try { System.loadLibrary("smartlm"); true } catch (e: Throwable) { Log.w(TAG, "libsmartlm not available: $e"); false }
        }

        fun load(path: String, threads: Int = 4, contextTokens: Int = 512): LlamaLm? {
            if (!libLoaded) return null
            val h = nativeLoad(path, threads, contextTokens)
            return if (h == 0L) null else LlamaLm(h)
        }

        @JvmStatic private external fun nativeLoad(path: String, threads: Int, nctx: Int): Long
        @JvmStatic private external fun nativeFree(handle: Long)
        @JvmStatic private external fun nativeScore(handle: Long, prefix: String, cands: Array<String>): FloatArray?
    }
}
