package com.ledgerbook.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ledgerbook.BuildConfig
import com.ledgerbook.data.BudgetStore
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.data.SyncConfigStore
import com.ledgerbook.data.ThemeMode
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.net.SyncState
import com.ledgerbook.net.UpdateManager
import com.ledgerbook.net.UpdateState
import com.ledgerbook.net.resetSyncWatermark
import kotlinx.coroutines.launch

/** 设置页：云端同步、月预算、分类管理入口、数据（导出/重拉）与关于。 */
@Composable
fun SettingsScreen(
    repo: LedgerRepo,
    refresh: Int,
    onSync: () -> Unit,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { CategoryStore(context) }
    val budgetStore = remember { BudgetStore(context) }
    val syncCfg = remember(refresh) { SyncConfigStore(context).load() }
    var budget by remember(refresh) { mutableStateOf(budgetStore.monthly()) }
    var showBudget by remember { mutableStateOf(false) }
    var showTheme by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var showCategory by remember { mutableStateOf(false) }
    var showSyncCfg by remember { mutableStateOf(false) }
    var catType by remember { mutableIntStateOf(TYPE_EXPENSE) }
    var autoCheckUpdate by remember { mutableStateOf(UpdateManager.autoCheckEnabled(context)) }

    if (showSyncCfg) {
        SyncSettingsScreen(
            onBack = { showSyncCfg = false },
            onSaved = {
                showSyncCfg = false
                onSync()
            }
        )
        return
    }

    if (showCategory) {
        CategoryManageScreen(
            type = catType,
            presets = if (catType == TYPE_EXPENSE) EXPENSE_CATEGORIES else INCOME_CATEGORIES,
            store = store,
            onTypeChange = { catType = it },
            onBack = {
                showCategory = false
                CategoryEmoji.reload(store)
            },
            onChanged = { CategoryEmoji.reload(store) }
        )
        return
    }

    val total = remember(refresh) { repo.count() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Text("设置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))

        SettingCard("云端同步") {
            Text(
                text = when {
                    SyncState.syncing -> "同步中…"
                    SyncState.pending > 0 -> "${SyncState.status} · ${SyncState.pending} 笔待上传"
                    else -> SyncState.status
                },
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "账目保存在本机 SQLite，联网后与云端双向同步。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "分类（自定义/排序/隐藏）和月预算也跟着同步，换手机后能带过去。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SyncState.settingsNote?.let {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onSync,
                enabled = !SyncState.syncing,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (SyncState.syncing) "同步中…" else "立即同步") }
        }

        SettingRow(title = "同步设置", subtitle = syncCfg.summary()) { showSyncCfg = true }

        SettingRow(
            title = "月预算",
            subtitle = if (budget > 0L) "每月 ${formatMoney(budget)}，账单页显示还能花多少"
            else "还没设；设了账单页顶部会显示剩余额度"
        ) { showBudget = true }

        SettingRow("分类管理", "改图标、排序，删除不要的分类") { showCategory = true }

        SettingRow("主题", themeMode.label) { showTheme = true }

        SettingCard("数据") {
            InfoLine("本地账目", "$total 笔")
            InfoLine("同步方式", syncCfg.mode.label)
            InfoLine("同步目标", syncCfg.summary().substringAfter("· "))
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    runCatching { shareCsv(context, exportCsv(context, repo)) }
                        .onFailure { Toast.makeText(context, "导出失败：${it.message}", Toast.LENGTH_SHORT).show() }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("导出全部账目 CSV") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { confirmReset = true },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("从云端全量重拉") }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "导出会生成 CSV 并交给系统分享；全量重拉会清掉同步水位，把云端账目重新拉一遍（不删本地）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SettingCard("关于") {
            InfoLine("版本", "${BuildConfig.VERSION_NAME}（versionCode ${BuildConfig.VERSION_CODE}）")
            InfoLine("包名", "com.ledgerbook")
            Spacer(Modifier.height(4.dp))
            Text(
                text = "自用记账本：五页 + 云端同步，数据只在自己服务器上。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("自动检查更新", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "启动 App 时自动检查并下载新版本",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoCheckUpdate,
                    onCheckedChange = {
                        autoCheckUpdate = it
                        UpdateManager.setAutoCheck(context, it)
                    }
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { scope.launch { UpdateManager.checkAndDownload(context) } },
                enabled = !UpdateState.checking && !UpdateState.downloading,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    when {
                        UpdateState.checking -> "检查更新中…"
                        UpdateState.downloading -> "正在下载 ${(UpdateState.progress * 100).toInt()}%"
                        else -> "检查更新"
                    }
                )
            }
            UpdateState.error?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "检查更新失败：$it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            UpdateState.upToDate.takeIf { it }?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "已是最新版本",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val available = UpdateState.available
            val apk = UpdateState.apk
            if (apk != null && available != null) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { UpdateManager.install(context, apk) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("安装 v${available.version}") }
            }
        }
        Spacer(Modifier.height(20.dp))
    }

    if (showTheme) {
        AlertDialog(
            onDismissRequest = { showTheme = false },
            title = { Text("主题") },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onThemeModeChange(mode)
                                    showTheme = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = themeMode == mode,
                                onClick = null
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTheme = false }) { Text("关闭") }
            }
        )
    }

    if (showBudget) {
        BudgetDialog(
            current = budget,
            onDismiss = { showBudget = false },
            onConfirm = { cents ->
                budgetStore.setMonthly(cents)
                budget = cents
                showBudget = false
            }
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("从云端全量重拉？") },
            text = {
                Text("会把同步水位清零，下次同步从头拉取云端全部账目。本地账目不会删除，重复的按 uuid 合并。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    resetSyncWatermark(context)
                    onSync()
                }) { Text("开始重拉") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun BudgetDialog(current: Long, onDismiss: () -> Unit, onConfirm: (Long) -> Unit) {
    var text by remember { mutableStateOf(if (current > 0L) centsToInput(current) else "") }
    val cents = parseCents(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("月预算") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 9) text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("每月可花（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (cents > 0L) "≈ ${formatMoney(cents)}，账单页会显示已花/剩余"
                    else "填 0 或清空 = 不设预算",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(cents) }) { Text("保存") } },
        dismissButton = {
            Row {
                TextButton(onClick = { onConfirm(0L) }) { Text("清除") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
private fun SettingCard(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) { content() }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.clickable(onClick = onClick).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text("›", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
