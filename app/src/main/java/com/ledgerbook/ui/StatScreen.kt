package com.ledgerbook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ledgerbook.data.CatStat
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import java.time.LocalDate
import java.time.YearMonth

private sealed interface StatDetail {
    data class Category(val name: String) : StatDetail
    data object Excluded : StatDetail
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatScreen(
    repo: LedgerRepo,
    month: YearMonth,
    refresh: Int,
    onMonthChange: (YearMonth) -> Unit,
    onEdit: (Tx) -> Unit,
    onChanged: () -> Unit,
    swipeEnabled: Boolean = true
) {
    var statType by remember { mutableIntStateOf(TYPE_EXPENSE) }
    val totals = remember(month, refresh) { repo.totals(monthKey(month)) }
    // 上月结余单独展示，不算进本月收入；本月结余 = 上月结余 + 收入 − 支出
    val carried = remember(month, refresh) { repo.carryover(monthKey(month)) }
    val stats = remember(month, refresh, statType) { repo.categoryStats(monthKey(month), statType) }
    val statTotal = stats.sumOf { it.sumCents }
    val excluded = remember(month, refresh, statType) {
        if (statType == TYPE_EXPENSE) repo.listBudgetExcluded(monthKey(month)) else emptyList()
    }

    // 近 6 个月支出走势 + 上月对比 + 日均
    val series = remember(month, refresh) {
        (5 downTo 0).map { back ->
            val m = month.minusMonths(back.toLong())
            m to repo.totals(monthKey(m)).expenseCents
        }
    }
    val prevExpense = series.getOrNull(series.size - 2)?.second ?: 0L
    val days = if (month == YearMonth.now()) LocalDate.now().dayOfMonth else month.lengthOfMonth()
    val dailyAvg = if (days > 0) totals.expenseCents / days else 0L

    // 点某个分类 -> 底部弹出这个分类本月所有账目
    var detail by remember(month, statType) { mutableStateOf<StatDetail?>(null) }
    var selected by remember { mutableStateOf<Tx?>(null) }
    var confirmDelete by remember { mutableStateOf<Tx?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 左右滑动换月份：同账单页（换页动画进行中时关掉手势）
            .horizontalSwipe(
                onSwipeLeft = { onMonthChange(month.plusMonths(1)) },
                onSwipeRight = { onMonthChange(month.minusMonths(1)) },
                enabled = swipeEnabled
            )
    ) {
        MonthBar(month, onMonthChange)

        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
                Text("本月结余", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Text(
                    formatMoney(carried + totals.balanceCents),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    StatFigure("收入", totals.incomeCents, Modifier.weight(1f))
                    StatFigure("支出", totals.expenseCents, Modifier.weight(1f))
                    StatFigure("上月结余", carried, Modifier.weight(1f))
                }
            }
        }

        TrendCard(
            series = series,
            prevExpense = prevExpense,
            thisExpense = totals.expenseCents,
            dailyAvg = dailyAvg,
            days = days,
            month = month,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatTab("支出分类", statType == TYPE_EXPENSE, Modifier.weight(1f)) {
                statType = TYPE_EXPENSE
            }
            StatTab("收入分类", statType == TYPE_INCOME, Modifier.weight(1f)) {
                statType = TYPE_INCOME
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (stats.isEmpty()) {
                item { EmptyHint("这个月还没有${if (statType == TYPE_EXPENSE) "支出" else "收入"}记录") }
            }
            if (excluded.isNotEmpty()) {
                item {
                    Surface(
                        onClick = { detail = StatDetail.Excluded },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("已排除", fontWeight = FontWeight.Medium)
                                Text("不占预算，已含在下方分类中", style = MaterialTheme.typography.labelSmall)
                            }
                            Text("${excluded.size} 笔 · ${formatMoney(excluded.sumOf { it.amountCents })}")
                        }
                    }
                }
            }
            items(stats, key = { it.category }) { s ->
                CatBarRow(s, statTotal) { detail = StatDetail.Category(s.category) }
            }
        }
    }

    val current = detail
    val rows = remember(current, month, refresh, statType) {
        when (current) {
            StatDetail.Excluded -> excluded
            is StatDetail.Category -> repo.listCategoryMonth(monthKey(month), statType, current.name)
            null -> emptyList()
        }
    }
    if (current != null) {
        val title = when (current) {
            StatDetail.Excluded -> "已排除"
            is StatDetail.Category -> "${emojiOf(current.name)} ${current.name}"
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { detail = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${rows.size} 笔 · ${formatMoney(rows.sumOf { it.amountCents })}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${monthLabel(month)} · 点开可编辑或删除",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 430.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(bottom = 18.dp)
                ) {
                    if (rows.isEmpty()) {
                        item { EmptyHint("这个分类本月没有记录了", "🗂") }
                    }
                    items(rows, key = { it.id }) { tx ->
                        TxRow(tx, showDay = true) { selected = tx }
                    }
                }
            }
        }
    }

    val tx = selected
    if (tx != null) {
        TxDetailDialog(
            tx = tx,
            onUpdate = { updated ->
                repo.update(updated)
                selected = null
                if (rows.size == 1 && (updated.refunded || (current == StatDetail.Excluded && !updated.budgetExcluded))) {
                    detail = null
                }
                onChanged()
            },
            onEdit = {
                selected = null
                detail = null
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
                // 删完这一笔如果分类空了，把面板也收起来，避免看到空列表
                if (rows.size == 1) detail = null
                onChanged()
            },
            onCancel = { confirmDelete = null }
        )
    }
}

/** 近 6 个月支出走势 + 上月对比 + 日均。 */
@Composable
private fun TrendCard(
    series: List<Pair<YearMonth, Long>>,
    prevExpense: Long,
    thisExpense: Long,
    dailyAvg: Long,
    days: Int,
    month: YearMonth,
    modifier: Modifier = Modifier
) {
    val max = series.maxOfOrNull { it.second } ?: 0L
    val diffText = when {
        prevExpense <= 0L && thisExpense <= 0L -> "上月没有支出记录"
        prevExpense <= 0L -> "上月无记录，本月 ${formatMoney(thisExpense)}"
        else -> {
            val pct = ((thisExpense - prevExpense) * 100) / prevExpense
            val arrow = if (pct > 0) "↑" else if (pct < 0) "↓" else "→"
            "较上月 $arrow ${if (pct < 0) -pct else pct}%　上月 ${formatMoney(prevExpense)}"
        }
    }
    val diffUp = prevExpense > 0L && thisExpense > prevExpense
    val isCurrent = month == YearMonth.now()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "近 6 个月支出",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (isCurrent) "日均 ${formatMoney(dailyAvg)}（$days 天）"
                    else "日均 ${formatMoney(dailyAvg)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(68.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                series.forEach { (m, cents) ->
                    val h = if (max <= 0L) 3f else (cents.toFloat() / max.toFloat())
                    val isLast = m == month
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height((44f * h).coerceIn(3f, 44f).dp)
                                .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                .background(
                                    if (isLast) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                )
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${m.monthValue}月",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isLast) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = diffText,
                style = MaterialTheme.typography.labelMedium,
                color = if (diffUp) Color(0xFFC0553F) else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatFigure(label: String, cents: Long, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(
            formatMoney(cents),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            color = if (cents < 0) Color(0xFFC0553F) else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun StatTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun CatBarRow(s: CatStat, total: Long, onClick: () -> Unit) {
    val ratio = if (total <= 0L) 0f else (s.sumCents.toFloat() / total.toFloat()).coerceIn(0.02f, 1f)
    val pct = if (total <= 0L) 0 else ((s.sumCents * 100) / total).toInt()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${emojiOf(s.category)} ${s.category}", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "${formatMoney(s.sumCents)}   $pct%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(catColor(s.category)))
            )
        }
    }
}
