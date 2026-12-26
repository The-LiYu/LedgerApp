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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerbook.data.BudgetStore
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.data.Totals
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import com.ledgerbook.net.SyncState
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun ListScreen(
    repo: LedgerRepo,
    month: YearMonth,
    refresh: Int,
    onMonthChange: (YearMonth) -> Unit,
    onChanged: () -> Unit,
    onEdit: (Tx) -> Unit,
    onSync: () -> Unit = {},
    swipeEnabled: Boolean = true
) {
    val txs = remember(month, refresh) { repo.listMonth(monthKey(month)) }
    val totals = remember(month, refresh) { repo.totals(monthKey(month)) }
    // 上月结余：本月 1 号之前所有账目的累计结余，只做展示，不算进本月收入
    val carried = remember(month, refresh) { repo.carryover(monthKey(month)) }
    val groups = remember(month, refresh) { txs.groupBy { it.day }.toList() }
    val context = LocalContext.current
    val budget = remember(refresh) { BudgetStore(context).monthly() }
    // 预算日均：当月按「含今天在内的剩余天数」算，未来月按整月天数算，过去的月不显示
    val thisMonth = YearMonth.now()
    val remainingDays = when {
        month == thisMonth -> month.lengthOfMonth() - LocalDate.now().dayOfMonth + 1
        month > thisMonth -> month.lengthOfMonth()
        else -> 0
    }
    var selected by remember { mutableStateOf<Tx?>(null) }
    var confirmDelete by remember { mutableStateOf<Tx?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 左右滑动换月份：左滑下个月，右滑上个月（换页动画进行中时关掉，避免连滑跳两月）
            .horizontalSwipe(
                onSwipeLeft = { onMonthChange(month.plusMonths(1)) },
                onSwipeRight = { onMonthChange(month.minusMonths(1)) },
                enabled = swipeEnabled
            )
    ) {
        MonthBar(month, onMonthChange)
        SummaryRow(totals, carried, modifier = Modifier.padding(horizontal = 16.dp))
        CarryoverBlock(
            cents = carried + totals.balanceCents,
            month = month,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)
        )
        if (budget > 0L) {
            BudgetBar(
                budget = budget,
                spent = remember(txs) {
                    txs.sumOf { if (it.isIncome || it.refunded || it.budgetExcluded) 0L else it.amountCents }
                },
                remainingDays = remainingDays,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)
            )
        }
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

    // 点一条账目：查看详情 -> 编辑 / 删除（删除再确认一次）
    val tx = selected
    if (tx != null) {
        TxDetailDialog(
            tx = tx,
            onUpdate = { updated ->
                repo.update(updated)
                selected = null
                onChanged()
            },
            onEdit = {
                selected = null
                onEdit(tx)
            },
            onDelete = {
                selected = null
                confirmDelete = tx
            },
            onClose = { selected = null }
        )
    }

    val pendingDelete = confirmDelete
    if (pendingDelete != null) {
        TxDeleteDialog(
            tx = pendingDelete,
            onConfirm = {
                repo.delete(pendingDelete.id)
                confirmDelete = null
                onChanged()
            },
            onCancel = { confirmDelete = null }
        )
    }
}

@Composable
private fun BudgetBar(budget: Long, spent: Long, remainingDays: Int, modifier: Modifier = Modifier) {
    val left = budget - spent
    val perDay = if (remainingDays > 0) left / remainingDays else 0L
    val ratio = (spent.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
    val barColor = when {
        spent > budget -> Color(0xFFC0553F)
        ratio >= 0.8f -> Color(0xFFD08C60)
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (left >= 0) "本月还能花 ${formatMoney(left)}"
                    else "已超支 ${formatMoney(-left)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (left >= 0) MaterialTheme.colorScheme.onSurface else barColor
                )
                Text(
                    text = "${formatMoney(spent)} / ${formatMoney(budget)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (remainingDays > 0) {
                Spacer(Modifier.height(3.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (left >= 0)
                            "剩 $remainingDays 天 · 每天最多 ${formatMoney(perDay)}"
                        else
                            "剩 $remainingDays 天 · 预算已花完，每天 ¥0",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (left >= 0) MaterialTheme.colorScheme.onSurfaceVariant else barColor
                    )
                    if (left < 0) {
                        Text(
                            text = "超支 ${formatMoney(-left)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = barColor
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (ratio <= 0f) 0.001f else ratio)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }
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
private fun SummaryRow(totals: Totals, carried: Long, modifier: Modifier = Modifier) {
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
            SummaryCell("上月结余", carried, Modifier.weight(1f))
        }
    }
}

/**
 * 本月剩余单独一块：上月结余 + 本月收入 − 本月支出。
 * 上月结余本身在三格汇总里展示，不计入本月收入。
 */
@Composable
private fun CarryoverBlock(cents: Long, month: YearMonth, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "本月剩余",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "含上月结转",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = formatMoney(cents),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (cents < 0) Color(0xFFC0553F) else MaterialTheme.colorScheme.onSurface
            )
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
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = formatMoney(cents),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            color = if (cents < 0) Color(0xFFC0553F) else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun DayHeader(day: String, list: List<Tx>) {
    val expense = list.filter { it.type != TYPE_INCOME && !it.refunded }.sumOf { it.amountCents }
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
