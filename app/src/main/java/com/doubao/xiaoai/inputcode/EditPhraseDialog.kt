package com.doubao.xiaoai.inputcode

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

private fun isValidInputCode(raw: String): Boolean {
    for (c in raw) {
        if (c.isWhitespace()) continue
        val lc = c.lowercaseChar()
        if ((lc in 'a'..'z') || (lc in '0'..'9') || lc == '_' || lc == '-') continue
        return false
    }
    return true
}

private fun normalizeInputCode(raw: String): String {
    val sb = StringBuilder(raw.length)
    for (c in raw.lowercase(Locale.ROOT)) {
        if (c.isWhitespace()) continue
        if ((c in 'a'..'z') || (c in '0'..'9') || c == '_' || c == '-') sb.append(c)
    }
    return sb.toString()
}

@Composable
private fun NativePhraseEditText(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String,
    textSizeSp: Float,
    singleLine: Boolean,
    minLines: Int = 1,
    maxLines: Int = 1,
    maxLength: Int = 0,
    roundedBackground: Boolean = true,
    onCreated: ((EditText) -> Unit)? = null,
) {
    val context = LocalContext.current
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnCreated by rememberUpdatedState(onCreated)
    val density = context.resources.displayMetrics.density
    val horizontalPadding = if (roundedBackground) (14f * density).toInt() else 0
    val verticalPadding = (12f * density).toInt()
    val textColor = colorScheme.onSurface.toArgb()
    val hintColor = colorScheme.onSurfaceVariantSummary.toArgb()
    val fieldColor = colorScheme.secondaryContainer.toArgb()
    AndroidView(
        modifier = modifier,
        factory = {
            EditText(context).apply {
                setTextColor(textColor)
                setHintTextColor(hintColor)
                this.hint = hint
                textSize = textSizeSp
                gravity = Gravity.TOP or Gravity.START
                setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
                if (roundedBackground) {
                    background = GradientDrawable().apply {
                        cornerRadius = 12f * density
                        setColor(fieldColor)
                    }
                } else {
                    background = null
                }
                if (maxLength > 0) {
                    filters = arrayOf<InputFilter>(InputFilter.LengthFilter(maxLength))
                }
                if (singleLine) {
                    setSingleLine(true)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    setImeOptions(EditorInfo.IME_ACTION_DONE)
                } else {
                    setSingleLine(false)
                    setMinLines(minLines)
                    setMaxLines(maxLines)
                    isHorizontalScrollBarEnabled = false
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    setImeOptions(EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_ACTION_NONE)
                }
                setText(value)
                if (value.isNotEmpty()) setSelection(value.length)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        val next = s?.toString() ?: ""
                        if (next != currentValue) currentOnValueChange(next)
                    }
                })
                currentOnCreated?.invoke(this)
            }
        },
        update = { editText ->
            val current = editText.text?.toString() ?: ""
            if (current != value) {
                editText.setText(value)
                editText.setSelection(value.length)
            }
        },
    )
}

@Composable
internal fun EditPhraseDialog(
    editing: PhraseEntry?,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    requestImeOnShow: Boolean = false,
) {
    val context = LocalContext.current
    val stateKey = editing?.id ?: -1L
    var words by remember(stateKey) { mutableStateOf(editing?.words ?: "") }
    var code by remember(stateKey) { mutableStateOf(editing?.code ?: "") }
    val wordsHolder = remember { arrayOfNulls<EditText>(1) }
    val codeHolder = remember { arrayOfNulls<EditText>(1) }
    fun hideIme() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val view = wordsHolder[0] ?: codeHolder[0]
            if (view != null) {
                imm?.hideSoftInputFromWindow(view.windowToken, 0)
            }
            wordsHolder[0]?.clearFocus()
            codeHolder[0]?.clearFocus()
        } catch (_: Throwable) {
        }
    }
    LaunchedEffect(requestImeOnShow) {
        if (requestImeOnShow) {
            delay(150)
            val edit = wordsHolder[0] ?: return@LaunchedEffect
            try {
                edit.requestFocus()
                edit.post {
                    try {
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }
    OverlayDialog(
        show = true,
        title = if (editing == null) "新建常用语" else "编辑常用语",
        onDismissRequest = {
            hideIme()
            onDismiss()
        },
        content = {
            Column(
                modifier = Modifier.fillMaxWidth(),
            ) {
                NativePhraseEditText(
                    value = words,
                    onValueChange = { words = it.take(1000) },
                    modifier = Modifier.fillMaxWidth(),
                    hint = "输入常用语内容（最多 1000 字）",
                    textSizeSp = 16f,
                    singleLine = false,
                    minLines = 5,
                    maxLines = 5,
                    maxLength = 1000,
                    onCreated = { wordsHolder[0] = it },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Text(
                        text = "${words.length}/1000",
                        fontSize = 11.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                    )
                }
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(modifier = Modifier.fillMaxWidth())
                NativePhraseEditText(
                    value = code,
                    onValueChange = { newValue ->
                        code = newValue
                    },
                    modifier = Modifier.fillMaxWidth(),
                    hint = "输入输入码，例如 cz（可留空）",
                    textSizeSp = 15f,
                    singleLine = true,
                    roundedBackground = false,
                    onCreated = { codeHolder[0] = it },
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        text = "取消",
                        onClick = {
                            hideIme()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "确定",
                        onClick = {
                            val w = words.trim()
                            val rawCode = code.trim()
                            if (w.isEmpty()) {
                                Toast.makeText(context, "请输入常用语", Toast.LENGTH_SHORT).show()
                            } else if (w.length > 1000) {
                                Toast.makeText(context, "常用语最多 1000 字", Toast.LENGTH_SHORT).show()
                            } else if (rawCode.isNotEmpty() && !isValidInputCode(rawCode)) {
                                Toast.makeText(context, "输入码仅支持字母、数字、- 和 _", Toast.LENGTH_SHORT).show()
                            } else {
                                hideIme()
                                onSave(w, normalizeInputCode(rawCode))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = words.trim().isNotEmpty(),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            }
        },
    )
}