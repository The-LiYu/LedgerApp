package com.ledgerbook.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.SyncConfig
import com.ledgerbook.data.SyncConfigStore
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.net.AiCatalog
import com.ledgerbook.net.ApiException
import com.ledgerbook.voice.ParsedVoice
import com.ledgerbook.voice.sentenceDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SentenceDialog(
    store: CategoryStore,
    onDismiss: () -> Unit,
    loadCatalog: (SyncConfig) -> Map<String, String> = AiCatalog::load,
    onApply: (ParsedVoice) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val expenses = remember { store.merged(TYPE_EXPENSE, EXPENSE_CATEGORIES).map { it.name } }
    val incomes = remember { store.merged(TYPE_INCOME, INCOME_CATEGORIES).map { it.name } }
    var text by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var catalog by remember { mutableStateOf(emptyMap<String, String>()) }
    val preview = remember(text, catalog) { sentenceDraft(text, expenses, incomes, catalog) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.9f), shape = MaterialTheme.shapes.extraLarge) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("一句话记账", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 120) text = it },
                    label = { Text("在本机解析一笔收支") },
                    placeholder = { Text("例如，昨天午饭花了25元") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                if (preview != null) {
                    val fields = preview.fields
                    val kind = if (fields.type == TYPE_INCOME) "收入" else "支出"
                    Text("$kind · ${fields.category} · ${formatMoney(fields.amountCents)}",
                        style = MaterialTheme.typography.titleMedium)
                    Text(fields.day + if (fields.note.isEmpty()) "" else "  ${fields.note}")
                    Text(if (preview.usedAi) "AI 建议分类，核对后再保存" else "本地草稿，填入后可修改",
                        color = MaterialTheme.colorScheme.primary)
                } else if (text.isNotBlank()) {
                    Text("请填写一笔有效的正数金额，最多两位小数。")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("本次使用 AI 分类", Modifier.weight(1f))
                    Checkbox(checked = enabled, enabled = !loading, onCheckedChange = {
                        enabled = it
                        catalog = emptyMap()
                        status = ""
                    })
                }
                if (enabled) {
                    Text("仅请求固定的虚构例句分类表，在本机匹配「其他」支出。不发送原文、账目或匹配结果。分类表由服务端提前生成并缓存；仅使用固定虚构例句。",
                        style = MaterialTheme.typography.bodySmall)
                    val saved = remember { SyncConfigStore(context).load() }
                    var base by remember { mutableStateOf("") }
                    var token by remember { mutableStateOf("") }
                    var useSaved by remember { mutableStateOf(AiCatalog.canUse(saved)) }
                    if (AiCatalog.canUse(saved)) {
                        TextButton(onClick = {
                            useSaved = !useSaved
                            status = ""
                            catalog = emptyMap()
                        }, enabled = !loading) {
                            Text(if (useSaved) "改用独立服务" else "改用同步服务器")
                        }
                    }
                    val config = if (useSaved) {
                        Text("使用已配置的自建服务器和令牌 · ${saved.summary()}")
                        saved
                    } else {
                        Text("可填写独立服务，本次有效。请勿填入模型平台 API 密钥。")
                        OutlinedTextField(base, { base = it }, enabled = !loading, singleLine = true,
                            label = { Text("HTTPS 地址，含 /api/v1") })
                        OutlinedTextField(token, { token = it }, enabled = !loading, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text("服务访问令牌") })
                        SyncConfig(restBase = base, restToken = token)
                    }
                    if (catalog.isEmpty()) {
                        TextButton(
                            enabled = !loading && AiCatalog.canUse(config),
                            onClick = {
                                loading = true
                                status = ""
                                scope.launch {
                                    try {
                                        catalog = withContext(Dispatchers.IO) { loadCatalog(config) }
                                        status = "分类表已就绪，未匹配时沿用本地结果"
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        status = when ((e as? ApiException)?.code) {
                                            401, 403 -> "服务拒绝访问，已使用本地解析"
                                            429 -> "已达请求上限，已使用本地解析"
                                            503 -> "服务未启用，已使用本地解析"
                                            else -> "AI 暂不可用，已使用本地解析"
                                        }
                                    } finally {
                                        loading = false
                                    }
                                }
                            }
                        ) { Text(if (loading) "正在获取…" else "确认仅请求虚构例句分类表") }
                    }
                    if (status.isNotBlank()) Text(status)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    TextButton(onClick = { preview?.let { onApply(it.fields) } }, enabled = preview != null) {
                        Text("填入草稿")
                    }
                }
            }
        }
    }
}
