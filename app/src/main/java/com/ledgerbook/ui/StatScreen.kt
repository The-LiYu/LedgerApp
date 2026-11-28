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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import java.time.YearMonth

@Composable
fun StatScreen(
    repo: LedgerRepo,
    month: YearMonth,
    refresh: Int,
    onMonthChange: (YearMonth) -> Unit
) {
    var statType by remember { mutableIntStateOf(TYPE_EXPENSE) }
    val totals = remember(month, refresh) { repo.totals(monthKey(month)) }
    val stats = remember(month, refresh, statType) { repo.categoryStats(monthKey(month), statType) }
    val statTotal = stats.sumOf { it.sumCents }

    Column(modifier = Modifier.fillMaxSize()) {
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
                    formatMoney(totals.balanceCents),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    StatFigure("收入", totals.incomeCents, Modifier.weight(1f))
                    StatFigure("支出", totals.expenseCents, Modifier.weight(1f))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatTab("支出分类", statType == TYPE_EXPENSE, Modifier.weight(1f)) { statType = TYPE_EXPENSE }
            StatTab("收入分类", statType == TYPE_INCOME, Modifier.weight(1f)) { statType = TYPE_INCOME }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (stats.isEmpty()) {
                item { EmptyHint("这个月还没有${if (statType == TYPE_EXPENSE) "支出" else "收入"}记录") }
            }
            items(stats, key = { it.category }) { s ->
                CatBarRow(s, statTotal)
            }
        }
    }
}

@Composable
private fun StatFigure(label: String, cents: Long, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(formatMoney(cents), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, maxLines = 1)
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
private fun CatBarRow(s: CatStat, total: Long) {
    val ratio = if (total <= 0L) 0f else (s.sumCents.toFloat() / total.toFloat()).coerceIn(0.02f, 1f)
    val pct = if (total <= 0L) 0 else ((s.sumCents * 100) / total).toInt()
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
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
