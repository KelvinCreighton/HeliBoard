// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import android.content.Context
import helium314.keyboard.latin.utils.Log
import java.io.File

/**
 * Finds the language model file and loads it (call from a background thread). Looked up in this order:
 *  1. <app external files dir>/model.gguf   (to try another model: `adb push model.gguf /sdcard/Android/data/<package>/files/`)
 *  2. the bundled asset `smartlm/model.gguf`, copied once per app version to the no-backup files dir, which a
 *     settings backup / restore does not touch
 * No model => the keyboard works without the neural part.
 */
object NeuralLmLoader {
    private const val TAG = "NeuralLmLoader"
    /** the name of the model that was loaded, for the settings; null until one is loaded */
    @Volatile var loadedName: String? = null; private set

    fun modelFile(context: Context): File? {
        context.getExternalFilesDir(null)?.let { val f = File(it, "model.gguf"); if (f.exists() && f.length() > 1_000_000) return f }
        File(context.filesDir, "smartcorrect/model.gguf").delete() // where older versions kept it
        val dir = File(context.noBackupFilesDir, "smartlm").apply { mkdirs() }
        val file = File(dir, "model.gguf")
        val stamp = File(dir, "model.version")
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        }.getOrDefault("0")
        if (file.exists() && file.length() > 1_000_000 && stamp.exists() && stamp.readText() == version) return file
        return runCatching {
            context.assets.open("smartlm/model.gguf").use { input ->
                val tmp = File(dir, "model.gguf.tmp")
                tmp.outputStream().use { input.copyTo(it, 1 shl 16) }
                if (!tmp.renameTo(file)) throw IllegalStateException("rename failed")
            }
            stamp.writeText(version)
            file
        }.onFailure { Log.w(TAG, "no bundled model: $it") }.getOrNull()
    }

    fun tryLoad(context: Context): ContextLm? {
        val f = modelFile(context) ?: run { Log.i(TAG, "no model file found, running without neural LM"); return null }
        val t0 = System.currentTimeMillis()
        // Not more: the threads wait for each other, so if drawing takes the core of one, all of them stall. With 4, the
        // answer took seconds while a finger was swiping (emulator); 2 are nearly as fast as 4 when nothing else runs.
        val lm = LlamaLm.load(f.absolutePath, threads = 2) ?: return null
        Log.i(TAG, "loaded ${f.name} in ${System.currentTimeMillis() - t0} ms")
        // the bundled model's name comes with it (smart/tools/fetch_model.sh); a model put on the device by hand is "own"
        val bundled = f.parentFile?.name == "smartlm"
        loadedName = if (bundled) runCatching { context.assets.open("smartlm/model.name").use { String(it.readBytes()).trim() } }
            .getOrNull()?.takeIf { it.isNotEmpty() } else "Own model (${f.name})"
        return lm
    }
}
