package com.doubao.xiaoai.inputcode

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.example.kernelsustyleuikit.R
import com.example.kernelsustyleuikit.ui.component.FloatingBottomBar
import com.example.kernelsustyleuikit.ui.component.FloatingBottomBarItem
import com.example.kernelsustyleuikit.ui.theme.XiaoAiTheme
import java.nio.charset.StandardCharsets
import java.util.Locale
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

data class PhraseEntry(val id: Long, val words: String, val code: String)

data class UiState(
    val phrases: List<PhraseEntry> = emptyList(),
    val codes: Map<String, String> = emptyMap(),
    val codesEnabled: Boolean = true,
    val slideEnabled: Boolean = true,
    val loaded: Boolean = false,
)

sealed interface DialogTarget {
    data object Add : DialogTarget
    data class Edit(val entry: PhraseEntry) : DialogTarget
}

class MainActivity : ComponentActivity() {
    companion object {
        private const val PHRASE_KEY_LINES = "lines"
        private const val APP_PREFS = "phrases"
        private const val SETTINGS_PREFS = "settings"
        private const val BRIDGE_URI = "content://miui.phrase/xiaoai_codes"
        private const val PHRASE_URI = "content://miui.phrase"
        private const val AUTHOR_URL = "https://www.coolapk.com/u/3044418"
        private const val UPDATE_URL = "https://github.com/gxl946/HyperPhrase"
        private const val FEEDBACK_URL = "https://qun.qq.com/universal-share/share?ac=1&authKey=3glWXMK30TPmlip84oP52zsxukgSoUH%2FVIVKqKMgRsRESNZJVCENBwPdnbY321Lr&busi_data=eyJncm91cENvZGUiOiIzMDg4NzA0MDUiLCJ0b2tlbiI6ImtHM3NiakI3RDR1MDhRY09vTlhOZ3Z6cFB6TWZsc21TTHRjbWJIeVJGUG1TTVFtOHJuWnB5aW1oczdwaEx3Y0ciLCJ1aW4iOiIyNzUzMzMwNDg0In0%3D&data=Z1OASOWcNoYdx7R49UpyX2cCOqWRiUaLI8MaoOZDyu_r6PxY0ZzRyIWwo39ILEFL6yYV32mTfh48lYS_EVmYGw&svctype=4&tempid=h5_group_info"
    }

    private var uiState by mutableStateOf(UiState())
    private var selectedTab by mutableStateOf(0)
    private var dialogTarget by mutableStateOf<DialogTarget?>(null)
    private var deleteTarget by mutableStateOf<PhraseEntry?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        clearLegacyModuleLines()
        handleIntent(intent)
        refreshData()
        setContent {
            XiaoAiTheme {
                AppRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshData()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.hasExtra("set_clip")) {
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("slide_test", intent.getStringExtra("set_clip")))
            } catch (_: Throwable) {
            }
        }
        val tab = intent.getStringExtra("tab")
        selectedTab = when (tab) {
            "functions" -> 1
            "about" -> 2
            else -> selectedTab
        }
        if (intent.getBooleanExtra("add_dialog", false)) {
            dialogTarget = DialogTarget.Add
        }
    }

    // ---------------- 数据与同步 ----------------

    private fun refreshData() {
        val prefs = getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
        val codesEnabled = prefs.getBoolean("codes_enabled", true)
        val slideEnabled = prefs.getBoolean("slide_select_enabled", true)
        val codes = parseLines(queryBridgeLines())
        val list = ArrayList<PhraseEntry>()
        var res: Bundle? = null
        try {
            res = contentResolver.call(Uri.parse(PHRASE_URI), "xiaoai_list", null, Bundle())
        } catch (_: Throwable) {
        }
        if (res != null) {
            val words = res.getStringArrayList("words")
            val ids = res.getLongArray("ids")
            val phraseCodes = res.getStringArrayList("codes")
            if (words != null && ids != null) {
                val n = minOf(words.size, ids.size)
                for (i in 0 until n) {
                    val code = if (phraseCodes != null && i < phraseCodes.size) {
                        phraseCodes[i] ?: ""
                    } else {
                        findCodeForPhrase(codes, words[i])
                    }
                    list.add(PhraseEntry(ids[i], words[i], code))
                }
            }
        }
        uiState = UiState(list, codes, codesEnabled, slideEnabled, loaded = true)
    }

    private fun findCodeForPhrase(codes: Map<String, String>, words: String?): String {
        val target = normalizePhrase(words)
        if (target.isEmpty()) return ""
        for ((k, v) in codes) {
            if (target == normalizePhrase(v)) return k
        }
        return ""
    }

    // 旧版本遗留在 SharedPreferences 里的 lines 只用于早期迁移，已停用；
    // 不能再回写到 xiaoai_sync，否则会把系统里删除的常用语重新恢复出来。
    private fun clearLegacyModuleLines() {
        try {
            val appSp = getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
            if (!appSp.getString(PHRASE_KEY_LINES, "").isNullOrEmpty()) {
                appSp.edit().remove(PHRASE_KEY_LINES).apply()
            }
        } catch (_: Throwable) {
        }
    }

    private fun queryBridgeLines(): String {
        var c: Cursor? = null
        try {
            c = contentResolver.query(Uri.parse(BRIDGE_URI), null, null, null, null)
            if (c != null && c.moveToFirst()) {
                val idx = c.getColumnIndex("lines")
                if (idx >= 0) return c.getString(idx) ?: ""
            }
        } catch (_: Throwable) {
        } finally {
            c?.close()
        }
        return ""
    }

    private fun parseLines(text: String?): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (text.isNullOrEmpty()) return map
        var currentCode: String? = null
        val currentValue = StringBuilder()
        fun flush() {
            val code = currentCode ?: return
            val phrase = normalizePhrase(decodePhraseValue(currentValue.toString()))
            if (code.isNotEmpty() && phrase.isNotEmpty()) map[code] = phrase
            currentCode = null
            currentValue.setLength(0)
        }
        for (raw in text.split("\n")) {
            val line = raw.removeSuffix("\r")
            val eq = line.indexOf('=')
            if (eq > 0 && isCodeKey(line.substring(0, eq))) {
                flush()
                currentCode = line.substring(0, eq).trim().lowercase(Locale.ROOT)
                currentValue.append(line.substring(eq + 1))
            } else if (currentCode != null) {
                currentValue.append('\n').append(line)
            }
        }
        flush()
        return map
    }

    private fun isCodeKey(raw: String): Boolean {
        val key = raw.trim()
        if (key.isEmpty()) return false
        return key.all { c ->
            val lower = c.lowercaseChar()
            lower in 'a'..'z' || lower in '0'..'9' || lower == '\'' || lower == '_' || lower == '-'
        }
    }

    private fun normalizePhrase(phrase: String?): String {
        return (phrase ?: "").replace("\r\n", "\n").replace('\r', '\n').trim()
    }

    private fun encodePhraseValue(phrase: String): String {
        return "b64:" + Base64.encodeToString(phrase.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
    }

    private fun decodePhraseValue(raw: String): String {
        val value = raw.trim()
        if (value.startsWith("b64:")) {
            return try {
                String(Base64.decode(value.substring(4), Base64.DEFAULT), StandardCharsets.UTF_8)
            } catch (_: Throwable) {
                value
            }
        }
        return value
    }

    private fun buildLines(map: Map<String, String>): String {
        val sb = StringBuilder()
        for ((k, v) in map) {
            val code = k.trim().lowercase(Locale.ROOT)
            val phrase = normalizePhrase(v)
            if (code.isEmpty() || phrase.isEmpty()) continue
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(code).append('=').append(encodePhraseValue(phrase))
        }
        return sb.toString()
    }

    private fun saveSettings() {
        getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("codes_enabled", uiState.codesEnabled)
            .putBoolean("slide_select_enabled", uiState.slideEnabled)
            .apply()
        try {
            val args = Bundle().apply {
                putBoolean("codes_enabled", uiState.codesEnabled)
                putBoolean("slide_enabled", uiState.slideEnabled)
            }
            contentResolver.call(Uri.parse(PHRASE_URI), "xiaoai_settings", null, args)
        } catch (_: Throwable) {
        }
    }

    private fun restartScope() {
        Toast.makeText(this, "正在重启作用域…", Toast.LENGTH_SHORT).show()
        Thread {
            var ok = false
            var msg = ""
            val shellCmd = "am force-stop com.xiaomi.type; am force-stop com.miui.phrase; echo xiaoai_ok"
            val commands = listOf(
                listOf("/system/bin/su", "-c", shellCmd),
                listOf("su", "-c", shellCmd),
            )
            for (cmd in commands) {
                try {
                    val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
                    val out = process.inputStream.bufferedReader().use { it.readText() }
                    val code = process.waitFor()
                    if (code == 0 && out.contains("xiaoai_ok")) {
                        ok = true
                        break
                    }
                    msg = out.trim().ifBlank { "su 退出码 $code" }
                } catch (t: Throwable) {
                    msg = t.message ?: "未知错误"
                }
            }
            runOnUiThread {
                if (ok) {
                    Toast.makeText(this, "已重启作用域", Toast.LENGTH_SHORT).show()
                    refreshData()
                } else {
                    Toast.makeText(
                        this,
                        "重启失败：请先在 KernelSU 超级用户里授予本应用 Root 权限（${msg.take(80)}）",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }.start()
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
            val failMsg = res?.getString("message")?.takeIf { it.isNotBlank() } ?: "保存失败，请重试"
            Toast.makeText(this, if (ok) "已保存" else failMsg, Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "保存失败：${t.message}", Toast.LENGTH_SHORT).show()
        }
        refreshData()
    }

    private fun deletePhrase(item: PhraseEntry) {
        try {
            val args = Bundle().apply {
                putLong("id", item.id)
                putString("words", item.words)
                putString("code", item.code)
            }
            val res = contentResolver.call(Uri.parse(PHRASE_URI), "xiaoai_delete_phrase", null, args)
            val ok = res?.getBoolean("ok", false) == true
            Toast.makeText(this, if (ok) "已删除" else "删除失败，请重试", Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "删除失败：${t.message}", Toast.LENGTH_SHORT).show()
        }
        refreshData()
    }

    // ---------------- Compose UI ----------------

    @Composable
    private fun AppRoot() {
        val surfaceColor = colorScheme.surface
        val backdrop = rememberLayerBackdrop {
            drawRect(surfaceColor)
            drawContent()
        }
        val tabTitles = listOf("常用语", "功能", "关于")
        val tabIcons = listOf(Icons.Filled.List, Icons.Filled.Settings, Icons.Filled.Info)

        Scaffold(
            topBar = {
                if (selectedTab == 0) {
                    PhrasesTopBar()
                } else {
                    TopAppBar(
                        title = tabTitles[selectedTab.coerceIn(0, 2)],
                        color = colorScheme.surface,
                    )
                }
            },
            bottomBar = {
                Box(modifier = Modifier.fillMaxWidth()) {
                    FloatingBottomBar(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            )
                            .padding(
                                bottom = 12.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                            ),
                        selectedIndex = { selectedTab },
                        onSelected = { selectedTab = it },
                        backdrop = backdrop,
                        tabsCount = tabTitles.size,
                        isBlurEnabled = true,
                    ) {
                        tabTitles.forEachIndexed { index, label ->
                            FloatingBottomBarItem(
                                onClick = { selectedTab = index },
                                modifier = Modifier.defaultMinSize(minWidth = 76.dp),
                            ) {
                                Icon(
                                    imageVector = tabIcons[index],
                                    contentDescription = label,
                                    tint = colorScheme.onSurface,
                                )
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Visible,
                                )
                            }
                        }
                    }
                }
            },
            contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Horizontal),
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(backdrop),
                ) {
                    when (selectedTab) {
                        1 -> FunctionsPage(innerPadding)
                        2 -> AboutPage(innerPadding)
                        else -> PhrasesPage(
                            innerPadding = innerPadding,
                            onAdd = { dialogTarget = DialogTarget.Add },
                            onEdit = { dialogTarget = DialogTarget.Edit(it) },
                            onDeleteRequest = { deleteTarget = it },
                        )
                    }
                }

                // Miuix 的 OverlayDialog 依赖 Scaffold 提供的弹窗宿主，必须放在 Scaffold content 内
                when (val target = dialogTarget) {
                    is DialogTarget.Add -> EditPhraseDialog(
                        editing = null,
                        onDismiss = { dialogTarget = null },
                        onSave = { words, code ->
                            dialogTarget = null
                            savePhrase(null, words, code)
                        },
                    )
                    is DialogTarget.Edit -> EditPhraseDialog(
                        editing = target.entry,
                        onDismiss = { dialogTarget = null },
                        onSave = { words, code ->
                            val editing = target.entry
                            dialogTarget = null
                            savePhrase(editing, words, code)
                        },
                    )
                    null -> Unit
                }

                deleteTarget?.let { item ->
                    ConfirmDeleteDialog(
                        item = item,
                        onDismiss = { deleteTarget = null },
                        onConfirm = {
                            deleteTarget = null
                            deletePhrase(item)
                        },
                    )
                }
            }
        }
    }

    // 常用语页顶栏：标题「常用语」右侧紧跟数据小字（数字用主题色高亮），点击小字刷新
    @Composable
    private fun PhrasesTopBar() {
        val phraseCount = uiState.phrases.size
        val codeCount = uiState.phrases.mapNotNull { it.code.trim().takeIf { c -> c.isNotEmpty() } }.distinct().size
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colorScheme.surface)
                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top))
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 52.dp)
                    .padding(horizontal = 26.dp)
                    .padding(bottom = 4.dp),
            ) {
                Text(
                    text = "常用语",
                    color = colorScheme.onSurface,
                    fontSize = MiuixTheme.textStyles.title1.fontSize,
                    fontWeight = FontWeight.Normal,
                    softWrap = false,
                    modifier = Modifier.alignByBaseline(),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = buildAnnotatedString {
                        append("共 ")
                        withStyle(SpanStyle(color = colorScheme.primary, fontWeight = FontWeight.SemiBold)) {
                            append(phraseCount.toString())
                        }
                        append(" 条常用语 · ")
                        withStyle(SpanStyle(color = colorScheme.primary, fontWeight = FontWeight.SemiBold)) {
                            append(codeCount.toString())
                        }
                        append(" 个输入码")
                    },
                    color = colorScheme.onSurfaceVariantSummary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .alignByBaseline()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { refreshData() }
                        .padding(vertical = 2.dp),
                )
            }
        }
    }

    @Composable
    private fun PhrasesPage(
        innerPadding: PaddingValues,
        onAdd: () -> Unit,
        onEdit: (PhraseEntry) -> Unit,
        onDeleteRequest: (PhraseEntry) -> Unit,
    ) {
        val phrases = uiState.phrases
        var revealedId by remember { mutableStateOf<Long?>(null) }
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(innerPadding.calculateTopPadding() + 12.dp))
                if (phrases.isEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 30.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "还没有常用语",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "点右下角 + 添加一条吧",
                                fontSize = 13.sp,
                                color = colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        phrases.forEach { item ->
                            PhraseRow(
                                item = item,
                                revealed = revealedId == item.id,
                                onReveal = { revealedId = item.id },
                                onClose = { if (revealedId == item.id) revealedId = null },
                                onClick = {
                                    revealedId = null
                                    onEdit(item)
                                },
                                onLongClick = {
                                    revealedId = null
                                    onDeleteRequest(item)
                                },
                                onEditAction = {
                                    revealedId = null
                                    onEdit(item)
                                },
                                onDeleteAction = {
                                    revealedId = null
                                    onDeleteRequest(item)
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(innerPadding.calculateBottomPadding() + 88.dp))
            }
            FloatingActionButton(
                onClick = onAdd,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 20.dp,
                        bottom = innerPadding.calculateBottomPadding() + 16.dp,
                    ),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "添加常用语",
                    tint = colorScheme.onPrimary,
                )
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun PhraseRow(
        item: PhraseEntry,
        revealed: Boolean,
        onReveal: () -> Unit,
        onClose: () -> Unit,
        onClick: () -> Unit,
        onLongClick: () -> Unit,
        onEditAction: () -> Unit,
        onDeleteAction: () -> Unit,
    ) {
        val actionWidth = 104.dp
        val actionWidthPx = with(LocalDensity.current) { actionWidth.toPx() }
        // 用普通状态 + 单个动画协程收尾：拖动时不启协程，避免每帧调度造成卡顿/卡死
        var offsetX by remember(item.id) { mutableFloatStateOf(0f) }
        var dragging by remember(item.id) { mutableStateOf(false) }
        LaunchedEffect(revealed, dragging) {
            if (!dragging) {
                val start = offsetX
                val target = if (revealed) -actionWidthPx else 0f
                if (start != target) {
                    animate(
                        initialValue = start,
                        targetValue = target,
                        animationSpec = tween(durationMillis = 180),
                    ) { value, _ -> offsetX = value }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(item.id, actionWidthPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = true },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount).coerceIn(-actionWidthPx, 0f)
                        },
                        onDragEnd = {
                            dragging = false
                            if (offsetX < -actionWidthPx * 0.35f) onReveal() else onClose()
                        },
                        onDragCancel = {
                            dragging = false
                            if (offsetX < -actionWidthPx * 0.35f) onReveal() else onClose()
                        },
                    )
                },
        ) {
            // 左滑后露出的圆形图标操作区（编辑 / 删除）
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .padding(end = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colorScheme.primary)
                        .clickable(onClick = onEditAction),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Edit,
                        contentDescription = "编辑",
                        tint = colorScheme.onPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colorScheme.error)
                        .clickable(onClick = onDeleteAction),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Delete,
                        contentDescription = "删除",
                        tint = colorScheme.onError,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(offsetX.roundToInt(), 0) },
                cornerRadius = 22.dp,
                insideMargin = PaddingValues(0.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { if (revealed) onClose() else onClick() },
                            onLongClick = onLongClick,
                        )
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    Text(
                        text = item.words,
                        fontSize = 16.sp,
                        lineHeight = 22.sp,
                        color = colorScheme.onSurface,
                    )
                    if (item.code.isNotBlank()) {
                        Spacer(Modifier.height(5.dp))
                        Row {
                            Text(
                                text = item.code,
                                modifier = Modifier
                                    .alignByBaseline()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colorScheme.secondaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = colorScheme.primary,
                            )
                            Text(
                                text = "输入码",
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .alignByBaseline(),
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun FunctionsPage(innerPadding: PaddingValues) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            Spacer(Modifier.height(innerPadding.calculateTopPadding() + 12.dp))
            Card(
                modifier = Modifier
                    .fillMaxWidth(),
            ) {
                SwitchPreference(
                    title = "输入码快捷发送",
                    summary = "输入常用语对应的输入码后，候选栏显示并可直接上屏常用语",
                    checked = uiState.codesEnabled,
                    onCheckedChange = { value ->
                        uiState = uiState.copy(codesEnabled = value)
                        saveSettings()
                    },
                )
            }
            Card(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth(),
            ) {
                SwitchPreference(
                    title = "滑动选词",
                    summary = "长按剪贴板或输入法剪贴板条进入滑词面板，逐字选取并实时同步上屏",
                    checked = uiState.slideEnabled,
                    onCheckedChange = { value ->
                        uiState = uiState.copy(slideEnabled = value)
                        saveSettings()
                    },
                )
            }
            Card(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth(),
            ) {
                ArrowPreference(
                    title = "重启作用域",
                    summary = "需要 Root 权限（在 KernelSU 超级用户里授权本应用）· 强制结束超级小爱输入法和系统常用语，让模块与设置立即生效",
                    onClick = { restartScope() },
                )
            }
            Spacer(Modifier.height(innerPadding.calculateBottomPadding() + 140.dp))
        }
    }

    @Composable
    private fun AboutPage(innerPadding: PaddingValues) {
        val context = LocalContext.current
        val versionName = remember {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull().orEmpty()
        }
        val uriHandler = LocalUriHandler.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            Spacer(Modifier.height(innerPadding.calculateTopPadding() + 12.dp))
            Card(
                modifier = Modifier
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher),
                        contentDescription = "HyperPhrase",
                        modifier = Modifier.size(76.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "HyperPhrase",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (versionName.isNotBlank()) "版本 $versionName · Xposed 模块" else "Xposed 模块",
                        fontSize = 12.5.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "为超级小爱输入法增加输入码快捷短语与滑动选词，让常用语输入更顺手",
                        fontSize = 13.5.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                        lineHeight = 20.sp,
                    )
                }
            }
            Card(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .fillMaxWidth(),
            ) {
                Column {
                    InfoItem("功能", "输入码快捷发送 · 滑动选词 · 系统常用语管理")
                    InfoDivider()
                    InfoItem(
                        title = "作者",
                        value = "沮授大人",
                        onClick = { uriHandler.openUri(AUTHOR_URL) },
                    )
                    InfoDivider()
                    InfoItem(
                        title = "更新地址",
                        value = "github.com/gxl946/HyperPhrase",
                        onClick = { uriHandler.openUri(UPDATE_URL) },
                    )
                    InfoDivider()
                    InfoItem(
                        title = "Bug 反馈群",
                        value = "HyperPhrase反馈群（点击加入群聊）",
                        onClick = { uriHandler.openUri(FEEDBACK_URL) },
                    )
                    InfoDivider()
                    InfoItem("适配应用", "超级小爱输入法 · 系统常用语")
                    InfoDivider()
                    InfoItem("界面模板", "KernelSU-Style-UI-Kit · Miuix Compose")
                }
            }
            Spacer(Modifier.height(innerPadding.calculateBottomPadding() + 140.dp))
        }
    }

    @Composable
    private fun InfoDivider() {
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
    }

    @Composable
    private fun InfoItem(
        title: String,
        value: String,
        onClick: (() -> Unit)? = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 12.5.sp,
                color = if (onClick != null) colorScheme.primary else colorScheme.onSurfaceVariantSummary,
            )
        }
    }

    @Composable
    private fun ConfirmDeleteDialog(
        item: PhraseEntry,
        onDismiss: () -> Unit,
        onConfirm: () -> Unit,
    ) {
        OverlayDialog(
            show = true,
            title = "删除常用语",
            summary = "确定删除「${item.words}」吗？删除后系统常用语里也会同步移除。",
            onDismissRequest = onDismiss,
            content = {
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
                        text = "删除",
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            },
        )
    }
}






