package com.xnksnmpy.webbox.ui

import android.content.Context
import android.text.InputFilter
import android.util.AttributeSet
import android.view.KeyEvent
import com.google.android.material.textfield.TextInputEditText

/**
 * 内容超宽时自动换行显示（长名称 / 长网址能看全），但不允许手动换行：
 * 回车键不生效，粘贴或输入法带进来的换行符替换成空格。
 */
class WrapEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : TextInputEditText(context, attrs) {

    init {
        filters = filters + InputFilter { source, _, _, _, _, _ ->
            if (source.any { it == '\n' || it == '\r' }) source.toString().replace('\n', ' ').replace('\r', ' ')
            else null
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) return true
        return super.onKeyDown(keyCode, event)
    }
}
