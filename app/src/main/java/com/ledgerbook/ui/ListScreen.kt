package com.ledgerbook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.data.Totals
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import com.ledgerbook.net.SyncState
import java.time.YearMonth

@Composable
fun ListScreen(
    repo: LedgerRepo,
    month: YearMonth,
    refresh: Int,
    onMonthChange: (YearMonth) -> Unit,
    onChanged: () -> Unit,
    onEdit: (Tx) -> Unit,
    onSync: () -> Unit = {}
) {
    val txs = remember(month, refresh) { repo.listMonth(monthKey(month)) }
    val totals = remember(month, refresh) { repo.totals(monthKey(month)) }
    val groups = remember(month, refresh) { txs.groupBy { it.day }.toList() }
    var selected by remember { mutableStateOf<Tx?>(null) }
    var confirmDelete by remember { mutableStateOf<Tx?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        MonthBar(month, onMonthChange)
        SummaryRow(totals, modifier = Modifier.padding(horizontal = 16.dp))
        SyncBadge(onSync, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (groups.isEmpty()) {
                item { EmptyHint("这个月还没有账目\n点下面「记一笔」开始吧") }
            }
            groups.forEach { (day, list) ->
                item(key = "day-$day") { DayHeader(day, list) }
                items(list, key = { it.id }) { tx ->
                    TxRow(tx) { selected = tx }
                }
            }
        }
    }

    val tx = selected
    if (tx != null) {
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("${emojiOf(tx.category)} ${tx.category}") },
            text = {
                Column {
                    Text(
                        text = (if (tx.type == TYPE_INCOME) "+" else "-") + formatMoney(tx.amountCents),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (tx.type == TYPE_INCOME) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("日期：${dayLabel(tx.day, withYear = true)}", style = MaterialTheme.typography.bodyMedium)
                    if (tx.note.isNotBlank()) {
                        Text("备注：${tx.note}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    selected = null
                    onEdit(tx)
                }) { Text("编辑") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        selected = null
                        confirmDelete = tx
                    }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { selected = null }) { Text("关闭") }
                }
            }
        )
    }

    // 删除前再确认一次，避免误触
    val pendingDelete = confirmDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除这笔账？") },
            text = {
                Column {
                    Text(
                        text = "${emojiOf(pendingDelete.category)} ${pendingDelete.category}  " +
                            (if (pendingDelete.isIncome) "+" else "-") + formatMoney(pendingDelete.amountCents),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = dayLabel(pendingDelete.day, withYear = true) +
                            if (pendingDelete.note.isNotBlank()) " · ${pendingDelete.note}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "删除后会同步到云端，无法恢复。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    repo.delete(pendingDelete.id)
                    confirmDelete = null
                    onChanged()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SyncBadge(onSync: () -> Unit, modifier: Modifier = Modifier) {
    val syncing = SyncState.syncing
    val pending = SyncState.pending
    val text = when {
        syncing -> "同步中…"
        pending > 0 -> "${SyncState.status} · ${pending} 笔待上传"
        else -> SyncState.status
    }
    Row(
        modifier = modifier.fillMaxWidth().clickable(enabled = !syncing) { onSync() },
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "☁ " + text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SummaryRow(totals: Totals, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SummaryCell("支出", totals.expenseCents, Modifier.weight(1f))
            SummaryDivider()
            SummaryCell("收入", totals.incomeCents, Modifier.weight(1f))
            SummaryDivider()
            SummaryCell("结余", totals.balanceCents, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SummaryDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 10.dp)
            .size(width = 1.dp, height = 28.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

@Composable
private fun SummaryCell(label: String, cents: Long, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = formatMoney(cents),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun DayHeader(day: String, list: List<Tx>) {
    val expense = list.filter { it.type != TYPE_INCOME }.sumOf { it.amountCents }
    val income = list.filter { it.type == TYPE_INCOME }.sumOf { it.amountCents }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(dayLabel(day), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = buildString {
                if (expense > 0) append("支 ${formatMoney(expense)}")
                if (expense > 0 && income > 0) append("    ")
                if (income > 0) append("收 ${formatMoney(income)}")
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
