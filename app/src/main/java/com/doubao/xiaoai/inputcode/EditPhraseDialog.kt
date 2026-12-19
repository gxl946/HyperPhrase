package com.doubao.xiaoai.inputcode

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import kotlinx.coroutines.delay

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
    val wordsFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(requestImeOnShow) {
        if (requestImeOnShow) {
            delay(120)
            try {
                wordsFocus.requestFocus()
            } catch (_: Throwable) {
            }
            delay(80)
            keyboard?.show()
        }
    }
    OverlayDialog(
        show = true,
        title = if (editing == null) "新建常用语" else "编辑常用语",
        onDismissRequest = onDismiss,
        content = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TextField(
                    value = words,
                    onValueChange = { words = it },
                    modifier = if (requestImeOnShow) Modifier.fillMaxWidth().focusRequester(wordsFocus) else Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 5,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(modifier = Modifier.fillMaxWidth())
                BasicTextField(
                    value = code,
                    onValueChange = { newValue ->
                        code = newValue.filterNot { it.isWhitespace() }.lowercase(Locale.ROOT)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    textStyle = TextStyle(
                        fontSize = 15.sp,
                        color = colorScheme.onSurface,
                    ),
                    singleLine = true,
                    cursorBrush = SolidColor(colorScheme.primary),
                    decorationBox = { innerTextField ->
                        Box {
                            if (code.isEmpty()) {
                                Text(
                                    text = "输入输入码，例如 cz（可留空）",
                                    fontSize = 15.sp,
                                    color = colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "确定",
                        onClick = {
                            val w = words.trim()
                            if (w.isEmpty()) {
                                Toast.makeText(context, "请输入常用语", Toast.LENGTH_SHORT).show()
                            } else {
                                onSave(w, code.trim())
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
