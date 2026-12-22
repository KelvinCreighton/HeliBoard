// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import helium314.keyboard.latin.utils.Log
import java.io.File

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
            val cpuInfo = runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("")
            libraryNames(cpuInfo).any { name ->
                try { System.loadLibrary(name); Log.i(TAG, "using lib$name"); true }
                catch (e: Throwable) { Log.w(TAG, "lib$name not available: $e"); false }
            }
        }

        /**
         * The builds of the native library this CPU can run, fastest first (see smart/tools/build_native_lm.sh).
         * Running one with unsupported instructions crashes the keyboard (SIGILL, can't be caught), so a feature only
         * counts if every core has it. Without arm features (x86, unreadable cpuinfo) only the baseline is left.
         */
        internal fun libraryNames(cpuInfo: String): List<String> {
            val features = cpuInfo.lines().filter { it.startsWith("Features") }
                .map { it.substringAfter(':').trim().split(' ').toSet() }
                .reduceOrNull { a, b -> a intersect b }.orEmpty()
            val dotprod = features.containsAll(listOf("asimddp", "fphp", "asimdhp"))
            return listOfNotNull(
                "smartlm_i8mm".takeIf { dotprod && "i8mm" in features },
                "smartlm_dotprod".takeIf { dotprod },
                "smartlm"
            )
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
