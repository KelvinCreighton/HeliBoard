// SPDX-License-Identifier: GPL-3.0-only
@file:Suppress("DEPRECATION")

package helium314.keyboard.compat

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodSubtype
import helium314.keyboard.latin.RichInputMethodManager

object ImeCompat {
    fun InputMethodService.switchInputMethodAndSubtype(imi: InputMethodInfo, subtype: InputMethodSubtype) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchInputMethod(imi.id, subtype)
        } else {
            val window = window.window ?: return
            val token = window.attributes.token
            RichInputMethodManager.getInstance().inputMethodManager.setInputMethodAndSubtype(token, imi.id, subtype)
        }
    }
}
