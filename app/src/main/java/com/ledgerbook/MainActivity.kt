package com.ledgerbook

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.LedgerDb
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.data.ThemeMode
import com.ledgerbook.data.ThemeStore
import com.ledgerbook.model.Tx
import com.ledgerbook.net.SyncEngine
import com.ledgerbook.net.UpdateManager
import com.ledgerbook.net.UpdateState
import com.ledgerbook.ui.AddDraft
import com.ledgerbook.ui.AddScreen
import com.ledgerbook.ui.CategoryEmoji
import com.ledgerbook.ui.LedgerBottomBar
import com.ledgerbook.ui.LedgerTheme
import com.ledgerbook.ui.ListScreen
import com.ledgerbook.ui.MonthPager
import com.ledgerbook.ui.SearchScreen
import com.ledgerbook.ui.SettingsScreen
import com.ledgerbook.ui.StatScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

// 底部五个位置：0 账单、1 统计、2 记一笔（中间大圆）、3 搜索、4 设置
private const val TAB_LIST = 0
private const val TAB_STAT = 1
private const val TAB_ADD = 2
private const val TAB_SEARCH = 3
private const val TAB_SETTINGS = 4

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val themeStore = ThemeStore(this)
        setContent {
            var themeMode by remember { mutableStateOf(themeStore.load()) }
            LedgerTheme(themeMode) {
                AppRoot(
                    themeMode = themeMode,
                    onThemeModeChange = {
                        themeMode = it
                        themeStore.save(it)
                    }
                )
            }
        }
    }
}

@Composable
fun AppRoot(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {}
) {
    val context = LocalContext.current
    val repo = remember { LedgerRepo(LedgerDb(context)) }

    var tab by remember { mutableIntStateOf(TAB_ADD) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var refresh by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Tx?>(null) }
    val newDraft = remember { AddDraft() }
    val activeDraft = editing?.let { remember(it) { AddDraft(it) } } ?: newDraft

    val scope = rememberCoroutineScope()
    val syncNow: () -> Unit = {
        scope.launch {
            withContext(Dispatchers.IO) { SyncEngine.sync(context, repo) }
            // 云端可能把分类/预算整份覆盖过来，图标缓存与页面都要跟着刷新
            CategoryEmoji.reload(CategoryStore(context))
            refresh += 1
        }
    }

    // 进 App 先同步一次（断网就只是走本地），顺便把自定义分类图标刷进缓存
    LaunchedEffect(Unit) {
        CategoryEmoji.reload(CategoryStore(context))
        syncNow()
    }

    // 启动时静默检查最新 Release；有新版就自动下载，下完弹安装确认（可在设置里关闭）
    LaunchedEffect(Unit) {
        if (UpdateManager.autoCheckEnabled(context)) {
            UpdateManager.checkAndDownload(context)
        }
    }

    // 系统输入法弹出时收起底部导航（本来也被键盘挡住），把空间留给「记一笔」的备注框
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    Scaffold(
        bottomBar = {
            if (!imeVisible) {
                LedgerBottomBar(
                    selected = tab,
                    onSelect = { index ->
                        if (index == TAB_ADD && tab == TAB_ADD) editing = null
                        tab = index
                    }
                )
            }
        }
    ) { innerPadding ->
        // consumeWindowInsets：告诉下层「Scaffold 的这部分留白已经加过了」，
        // 页面里再用 imePadding 时才不会把底部导航/导航条的高度重复算一遍
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            Crossfade(
                targetState = tab,
                animationSpec = tween(durationMillis = 220),
                label = "tab"
            ) { current ->
                Box(modifier = Modifier.fillMaxSize()) {
                    when (current) {
                TAB_LIST -> MonthPager(month = month) { m, current ->
                    ListScreen(
                        repo = repo,
                        month = m,
                        refresh = refresh,
                        onMonthChange = { month = it },
                        onChanged = {
                            refresh += 1
                            syncNow()
                        },
                        onEdit = {
                            editing = it
                            tab = TAB_ADD
                        },
                        onSync = syncNow,
                        swipeEnabled = current
                    )
                }

                TAB_STAT -> MonthPager(month = month) { m, current ->
                    StatScreen(
                        repo = repo,
                        month = m,
                        refresh = refresh,
                        onMonthChange = { month = it },
                        onEdit = {
                            editing = it
                            tab = TAB_ADD
                        },
                        onChanged = {
                            refresh += 1
                            syncNow()
                        },
                        swipeEnabled = current
                    )
                }

                TAB_SEARCH -> SearchScreen(
                    repo = repo,
                    refresh = refresh,
                    onEdit = {
                        editing = it
                        tab = TAB_ADD
                    },
                    onChanged = {
                        refresh += 1
                        syncNow()
                    }
                )

                TAB_SETTINGS -> SettingsScreen(
                    repo = repo,
                    refresh = refresh,
                    onSync = syncNow,
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange
                )

                else -> AddScreen(repo = repo, draft = activeDraft) {
                    // 保存后留在记账页，方便接着记下一笔；编辑完则回到新建状态
                    refresh += 1
                    editing = null
                    syncNow()
                }
            }
                }
            }
        }
    }

    val update = UpdateState.available
    val apk = UpdateState.apk
    if (UpdateState.promptVisible && update != null && apk != null) {
        AlertDialog(
            onDismissRequest = { UpdateManager.dismissPrompt() },
            title = { Text("发现新版本 v${update.version}") },
            text = {
                Text(
                    buildString {
                        append("新版本已下载完成，是否立即安装？")
                        if (update.notes.isNotBlank()) {
                            append("\n\n")
                            append(update.notes.take(300))
                        }
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { UpdateManager.install(context, apk) }) { Text("立即安装") }
            },
            dismissButton = {
                TextButton(onClick = { UpdateManager.dismissPrompt() }) { Text("稍后") }
            }
        )
    }
}
