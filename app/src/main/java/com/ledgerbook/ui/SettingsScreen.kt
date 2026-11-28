package com.ledgerbook.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ledgerbook.BuildConfig
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.net.SyncState

/** 设置页：云端同步、分类管理入口、数据与关于。 */
@Composable
fun SettingsScreen(
    repo: LedgerRepo,
    refresh: Int,
    onSync: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { CategoryStore(context) }
    var showCategory by remember { mutableStateOf(false) }
    var catType by remember { mutableIntStateOf(TYPE_EXPENSE) }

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
                text = "账目保存在本机 SQLite，联网后与自建服务器双向同步。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onSync,
                enabled = !SyncState.syncing,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (SyncState.syncing) "同步中…" else "立即同步") }
        }

        SettingRow("分类管理", "改图标、排序，删除不要的分类") { showCategory = true }

        SettingCard("数据") {
            InfoLine("本地账目", "$total 笔")
            InfoLine("同步服务器", "<host>")
        }

        SettingCard("关于") {
            InfoLine("版本", "${BuildConfig.VERSION_NAME}（versionCode ${BuildConfig.VERSION_CODE}）")
            InfoLine("包名", "com.ledgerbook")
            Spacer(Modifier.height(4.dp))
            Text(
                text = "自用记账本：四页 + 云端同步，数据只在自己服务器上。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(20.dp))
    }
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
private fun SettingRow(title: String, subtitle: String, onClick: () -> Unit) {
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
