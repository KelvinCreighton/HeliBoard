// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import android.app.AlertDialog
import android.os.IBinder
import android.view.WindowManager
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.getPlatformDialogThemeContext

/** the list of profiles that opens above the keyboard, for switching without leaving the app */
fun createProfilePickerDialog(latinIme: LatinIME, windowToken: IBinder): AlertDialog {
    val profiles = Profiles.all
    val dialog = AlertDialog.Builder(getPlatformDialogThemeContext(latinIme))
        .setTitle(R.string.profile_picker_title)
        .setSingleChoiceItems(
            profiles.map { it.displayName(latinIme) }.toTypedArray(),
            profiles.indexOfFirst { it.id == Profiles.currentId }
        ) { di, i ->
            di.dismiss()
            if (profiles[i].id == Profiles.currentId) return@setSingleChoiceItems
            // not while the dialog is still attached to the keyboard, which is going to be rebuilt
            latinIme.mHandler.post {
                ProfileSwitcher.switchTo(latinIme, profiles[i].id)
                latinIme.mHandler.postDelayed({
                    if (latinIme.isInputViewShown)
                        KeyboardSwitcher.getInstance().showToast(profiles[i].displayName(latinIme), true)
                }, 300)
            }
        }
        .setPositiveButton(R.string.profiles_manage) { _, _ -> latinIme.launchProfileSettings() }
        .setNegativeButton(android.R.string.cancel, null)
        .create()

    val window = dialog.window
    val layoutParams = window?.attributes
    layoutParams?.token = windowToken
    layoutParams?.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG
    window?.attributes = layoutParams
    window?.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
    return dialog
}
