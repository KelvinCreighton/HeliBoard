// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import android.content.Context
import helium314.keyboard.latin.utils.Log
import java.io.File

/**
 * Finds the language model file and loads it. Looked up in this order:
 *  1. <internal files>/smartcorrect/model.gguf
 *  2. <app external files dir>/model.gguf        (e.g. `adb push model.gguf /sdcard/Android/data/<package>/files/`)
 *  3. bundled asset `smartlm/model.gguf` (copied to 1. on first start)
 * No model => the keyboard works without the neural part.
 */
object NeuralLmLoader {
    private const val TAG = "NeuralLmLoader"

    fun modelFile(context: Context): File? {
        val internal = File(context.filesDir, "smartcorrect/model.gguf")
        if (internal.exists() && internal.length() > 1_000_000) return internal
        context.getExternalFilesDir(null)?.let { val f = File(it, "model.gguf"); if (f.exists() && f.length() > 1_000_000) return f }
        runCatching {
            context.assets.open("smartlm/model.gguf").use { input ->
                internal.parentFile?.mkdirs()
                val tmp = File(internal.path + ".tmp")
                tmp.outputStream().use { input.copyTo(it, 1 shl 16) }
                tmp.renameTo(internal)
            }
            if (internal.exists()) return internal
        }
        return null
    }

    fun tryLoad(context: Context): ContextLm? {
        if (!SmartCorrect.neuralEnabled) return null
        val f = modelFile(context) ?: run { Log.i(TAG, "no model file found, running without neural LM"); return null }
        val t0 = System.currentTimeMillis()
        val lm = LlamaLm.load(f.absolutePath, threads = 4) ?: return null
        Log.i(TAG, "loaded ${f.name} in ${System.currentTimeMillis() - t0} ms")
        return lm
    }
}
