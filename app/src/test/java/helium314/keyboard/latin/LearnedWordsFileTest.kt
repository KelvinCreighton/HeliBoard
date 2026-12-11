// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class LearnedWordsFileTest {
    @Test fun saveAndLoadMoveEverythingLearned() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        SmartCorrect.init(ctx)
        SmartCorrect.resetAll()
        SmartCorrect.addWord(ctx, "zorb")
        SmartCorrect.memory.onRejected("zorb", "zoo")
        val saved = ByteArrayOutputStream().also { SmartCorrect.exportLearned(ctx, it) }.toByteArray()

        // another device: nothing learned yet, or something else
        SmartCorrect.resetAll()
        SmartCorrect.addWord(ctx, "other")
        assertTrue(SmartCorrect.importLearned(ctx, ByteArrayInputStream(saved)))
        assertTrue(SmartCorrect.learnedWords(ctx).any { it.first == "zorb" })
        assertFalse(SmartCorrect.learnedWords(ctx).any { it.first == "other" }) // replaced, not mixed
        assertEquals(1, SmartCorrect.corrections(ctx).single { it.typed == "zorb" }.rejected)

        // a file that is something else changes nothing
        assertFalse(SmartCorrect.importLearned(ctx, ByteArrayInputStream("hello".toByteArray())))
        assertTrue(SmartCorrect.learnedWords(ctx).any { it.first == "zorb" })
        SmartCorrect.resetAll()
    }
}
