// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.benchmark

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import java.io.File

/** Test helper: a single multi-line text field with autocorrect + sentence caps; mirrors its content to a file. */
class TypingActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val et = EditText(this)
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        et.contentDescription = "typing-field"
        et.textSize = 22f
        et.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                try { val w = java.io.FileWriter(File(getExternalFilesDir(null), "typed.txt")); w.write(s.toString()); w.close() } catch (e: java.io.IOException) { }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        setContentView(et)
        et.requestFocus()
    }
}
