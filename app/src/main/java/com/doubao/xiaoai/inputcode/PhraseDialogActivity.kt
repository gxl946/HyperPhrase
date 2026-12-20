package com.doubao.xiaoai.inputcode

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.example.kernelsustyleuikit.ui.theme.XiaoAiTheme
import top.yukonga.miuix.kmp.basic.Scaffold
import java.util.Locale

class PhraseDialogActivity : ComponentActivity() {
    companion object {
        private const val PHRASE_URI = "content://miui.phrase"
        private const val BRIDGE_URI = "content://miui.phrase/xiaoai_codes"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        val initialWords = intent.getStringExtra("words")?.trim().orEmpty()
        val initialCode = intent.getStringExtra("code")?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val passedId = intent.getLongExtra("edit_id", 0L)
        val editing = if (passedId > 0L || initialWords.isNotEmpty()) {
            val base = findEntry(initialWords)
            PhraseEntry(
                if (passedId > 0L) passedId else base.id,
                initialWords,
                if (initialCode.isNotEmpty()) initialCode else base.code,
            )
        } else {
            null
        }
        setContent {
            XiaoAiTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Transparent),
                    )
                    EditPhraseDialog(
                        editing = editing,
                        onDismiss = { finish() },
                        onSave = { words, code ->
                            val entry = editing
                            savePhrase(entry, words, code)
                            finish()
                        },
                        requestImeOnShow = true,
                    )
                }
            }
        }
    }

    private fun findEntry(words: String): PhraseEntry {
        var id = 0L
        try {
            val res = contentResolver.call(Uri.parse(PHRASE_URI), "xiaoai_list", null, Bundle())
            val list = res?.getStringArrayList("words")
            val ids = res?.getLongArray("ids")
            if (list != null && ids != null) {
                val idx = list.indexOf(words)
                if (idx >= 0 && idx < ids.size) id = ids[idx]
            }
        } catch (_: Throwable) {
        }
        val code = findCodeForPhrase(words)
        return PhraseEntry(id, words, code)
    }

    private fun findCodeForPhrase(words: String): String {
        var c: Cursor? = null
        try {
            c = contentResolver.query(Uri.parse(BRIDGE_URI), null, null, null, null)
            if (c != null && c.moveToFirst()) {
                val idx = c.getColumnIndex("lines")
                if (idx >= 0) {
                    val lines = c.getString(idx) ?: ""
                    for (raw in lines.split(Regex("\\r?\\n"))) {
                        val line = raw.trim()
                        val eq = line.indexOf('=')
                        if (eq <= 0) continue
                        val code = line.substring(0, eq).trim().lowercase(Locale.ROOT)
                        val phrase = line.substring(eq + 1).trim()
                        if (phrase == words) return code
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            c?.close()
        }
        return ""
    }

    private fun savePhrase(editing: PhraseEntry?, words: String, code: String) {
        try {
            val args = Bundle().apply {
                putLong("id", editing?.id ?: 0L)
                putString("words", words)
                putString("code", code)
                putString("old_words", editing?.words ?: "")
                putString("old_code", editing?.code ?: "")
            }
            val res = contentResolver.call(Uri.parse(PHRASE_URI), "xiaoai_upsert_phrase", null, args)
            val ok = res?.getBoolean("ok", false) == true
            Toast.makeText(this, if (ok) "已保存" else "保存失败，请重试", Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "保存失败：${t.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
