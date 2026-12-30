// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.latin.App
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Every icon can be changed in the settings, and there should be a real choice. */
@RunWith(RobolectricTestRunner::class)
class IconDesignsTest {
    private val context = ApplicationProvider.getApplicationContext<App>()

    @Test fun `every icon has at least 4 designs, and all of them load`() {
        KeyboardIconsSet.getAllIcons(context).forEach { (name, ids) ->
            assertTrue(ids.size >= 4, "$name has only ${ids.size} designs")
            ids.forEach { assertNotNull(ContextCompat.getDrawable(context, it), "$name: ${context.resources.getResourceEntryName(it)}") }
        }
    }
}
