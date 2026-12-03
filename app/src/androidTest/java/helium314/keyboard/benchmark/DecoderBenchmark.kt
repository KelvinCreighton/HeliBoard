// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.benchmark

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.latin.DictionaryFacilitatorImpl
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.InputStyle
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.RichInputMethodSubtype
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.common.CoordinateUtils
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.suggestions.Suggest
import helium314.keyboard.latin.utils.SubtypeUtilsAdditional
import helium314.keyboard.latin.utils.prefs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Runs the real native decoder + Suggest pipeline on a list of typing cases and writes, per case, what the
 * original HeliBoard logic would do (smart layer off) and what the smart layer does (on), plus the raw
 * native candidates so the scoring can be tuned offline.
 *
 * Input:  <externalFilesDir>/cases.tsv   (id, prev words, typed, intended, kind)
 * Output: <externalFilesDir>/dump.jsonl
 */
@RunWith(AndroidJUnit4::class)
class DecoderBenchmark {
    @Test
    fun run() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = ctx.getExternalFilesDir(null)!!
        val cases = File(dir, "cases.tsv").readLines().filter { it.isNotBlank() }.map { it.split('\t') }

        val locale = Locale.US
        val editorInfo = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        Settings.init(ctx)
        Settings.getInstance().loadSettings(ctx, locale, InputAttributes(editorInfo, false, ctx.packageName))
        SmartCorrect.synchronousNeural = true
        SmartCorrect.init(ctx)
        ctx.prefs().edit { putBoolean("auto_correction", true) }

        val facilitator = DictionaryFacilitatorImpl()
        val latch = CountDownLatch(1)
        facilitator.resetDictionaries(ctx, locale, false, false, false, false, "", object : helium314.keyboard.latin.DictionaryFacilitator.DictionaryInitializationListener {
            override fun onUpdateMainDictionaryAvailability(isMainDictionaryAvailable: Boolean) { if (isMainDictionaryAvailable) latch.countDown() }
        })
        check(latch.await(60, TimeUnit.SECONDS) || facilitator.hasAtLeastOneInitializedMainDictionary()) { "main dictionary did not load" }

        val subtype = SubtypeUtilsAdditional.createDummyAdditionalSubtype(locale, "qwerty")
        val keyboard = KeyboardLayoutSet.Builder(ctx, editorInfo, null)
            .setKeyboardGeometry(1080, 660).setSubtype(RichInputMethodSubtype.get(subtype))
            .setIsSpellChecker(true).disableTouchPositionCorrectionData().build()
            .getKeyboard(KeyboardElement.ALPHABET)

        val suggest = Suggest(facilitator)
        val rnd = Random(42)
        val out = File(dir, "dump.jsonl").bufferedWriter()
        var captured: JSONObject? = null
        SmartCorrect.captureHook = { typed, known, cands, prev ->
            captured = JSONObject().put("known", known).put("prev", JSONArray(prev))
                .put("cands", JSONArray(cands.map { JSONArray(listOf(it.word, it.nativeScore, if (it.whitelisted) 1 else 0)) }))
        }
        var nanosBase = 0L; var nanosSmart = 0L

        for (c in cases) {
            val f = c + List(6) { "" }
            val id = f[0]; val prevStr = f[1]; val typed = f[2]; val intended = f[3]; val kind = f[4]; val wide = f[5]
            val prev = prevStr.split(' ').filter { it.isNotEmpty() }
            val ngram = ngramFor(prev)
            val composer = WordComposer()
            val cps = typed.codePoints().toArray()
            val coords = keyboard.getCoordinates(cps)
            for (i in cps.indices) {
                // small touch noise so the spatial model has realistic input
                val x = CoordinateUtils.xFromArray(coords, i) + rnd.nextInt(-12, 13)
                val y = CoordinateUtils.yFromArray(coords, i) + rnd.nextInt(-10, 11)
                composer.applyProcessedEvent(composer.processEvent(Event.createEventForCodePointFromAlreadyTypedText(cps[i], x, y)))
            }
            fun query(smart: Boolean): helium314.keyboard.latin.suggestions.SuggestedWords {
                ctx.prefs().edit { putBoolean(SmartCorrect.PREF_ENABLED, smart) }
                val t0 = System.nanoTime()
                val r = suggest.getSuggestedWords(composer.copy(), null, ngram, keyboard,
                    Settings.getValues().mSettingsValuesForSuggestion, true, InputStyle.TYPING, 0,
                    wide.replace("<s>", "").trim())
                val dt = System.nanoTime() - t0
                if (smart) nanosSmart += dt else nanosBase += dt
                return r
            }
            captured = null
            val base = query(false)
            val smart = query(true)
            fun auto(w: helium314.keyboard.latin.suggestions.SuggestedWords) =
                if (w.willAutoCorrect && w.size > 1) w.getWord(1) else null
            val o = JSONObject().put("id", id).put("wide", wide).put("typed", typed).put("intended", intended).put("kind", kind)
                .put("prev", JSONArray(prev))
                .put("base_auto", auto(base) ?: JSONObject.NULL).put("base_top", if (base.size > 1) base.getWord(1) else JSONObject.NULL)
                .put("smart_auto", auto(smart) ?: JSONObject.NULL).put("smart_top", if (smart.size > 1) smart.getWord(1) else JSONObject.NULL)
            captured?.let { o.put("raw", it) }
            out.write(o.toString()); out.write("\n")
        }
        out.close()
        File(dir, "timing.txt").writeText("cases=${cases.size} base_ms_avg=${nanosBase / 1e6 / cases.size} smart_ms_avg=${nanosSmart / 1e6 / cases.size}\n")
    }

    private fun ngramFor(prev: List<String>): NgramContext {
        if (prev.isEmpty()) return NgramContext.BEGINNING_OF_SENTENCE
        val infos = prev.reversed().map { if (it == "<s>") NgramContext.WordInfo.BEGINNING_OF_SENTENCE_WORD_INFO else NgramContext.WordInfo(it) }
        return NgramContext(*infos.toTypedArray())
    }
}
