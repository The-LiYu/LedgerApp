package com.ledgerbook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import java.time.YearMonth

/** 月份切换条：‹ 2026年11月 › */
@Composable
fun MonthBar(month: YearMonth, onMonthChange: (YearMonth) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundStepButton("‹") { onMonthChange(month.minusMonths(1)) }
        Text(
            text = monthLabel(month),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        RoundStepButton("›") { onMonthChange(month.plusMonths(1)) }
    }
}

@Composable
private fun RoundStepButton(symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(symbol, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 一条账目。showDay 为 true 时第二行显示日期（搜索结果用）。 */
@Composable
fun TxRow(tx: Tx, showDay: Boolean = false, onClick: () -> Unit) {
    val tint = Color(catColor(tx.category))
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Text(emojiOf(tx.category), fontSize = 17.sp)
            }
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                Text(if (tx.refunded) "已退款 · ${tx.category}" else if (tx.budgetExcluded) "已排除 · ${tx.category}" else tx.category, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                val sub = buildString {
                    if (showDay) append(dayLabel(tx.day))
                    if (tx.note.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(tx.note)
                    }
                }
                if (sub.isNotEmpty()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = (if (tx.refunded) "" else if (tx.isIncome) "+" else "−") + formatNumber(tx.amountCents),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (tx.type == TYPE_INCOME) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun EmptyHint(text: String, emoji: String = "📒") {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(emoji, fontSize = 26.sp)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
    )
}

@Composable
fun HSpacer(h: Int) = Spacer(Modifier.height(h.dp))

/** 点一条账目弹出来的详情：编辑 / 删除 / 关闭。账单页和搜索页共用。 */
@Composable
fun TxDetailDialog(
    tx: Tx,
    onUpdate: (Tx) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(28.dp), color = colors.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                            .background(Color(catColor(tx.category)).copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(emojiOf(tx.category), fontSize = 21.sp)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(tx.category, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(dayLabel(tx.day, withYear = true), style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                    TextButton(onClick = onClose) { Text("关闭", color = colors.onSurfaceVariant) }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = (if (tx.refunded) "" else if (tx.isIncome) "+" else "−") + formatMoney(tx.amountCents),
                    style = type.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        tx.refunded -> colors.onSurfaceVariant
                        tx.isIncome -> colors.primary
                        else -> colors.onSurface
                    }
                )
                if (tx.note.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(tx.note, style = type.bodyMedium, color = colors.onSurfaceVariant)
                }
                if (!tx.isIncome) {
                    Spacer(Modifier.height(20.dp))
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(colors.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        if (!tx.refunded) {
                            DetailAction(
                                label = if (tx.budgetExcluded) "恢复计入预算" else "排除预算",
                                hint = if (tx.budgetExcluded) "已排除，仍计入总支出和原分类" else "排除后仍计入总支出和原分类"
                            ) { onUpdate(tx.copy(budgetExcluded = !tx.budgetExcluded)) }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                        }
                        DetailAction(
                            label = if (tx.refunded) "取消退款" else "标记已退款",
                            hint = if (tx.refunded) "已退款，不计入支出" else "退款后不计入支出"
                        ) { onUpdate(tx.copy(refunded = !tx.refunded)) }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TextButton(onClick = onDelete) { Text("删除", color = colors.error) }
                    Button(onClick = onEdit, modifier = Modifier.weight(1f).height(48.dp)) { Text("编辑") }
                }
            }
        }
    }
}

@Composable
private fun DetailAction(label: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 删除前的二次确认，避免误触。 */
@Composable
fun TxDeleteDialog(tx: Tx, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Dialog(onDismissRequest = onCancel) {
        Surface(shape = RoundedCornerShape(28.dp), color = colors.surface) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text("删除这笔账？", style = type.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "删除后会同步到云端，无法恢复。",
                        style = type.bodyMedium,
                        color = colors.error
                    )
                    Spacer(Modifier.height(18.dp))
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(colors.surfaceVariant.copy(alpha = 0.5f)).padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                                    .background(Color(catColor(tx.category)).copy(alpha = 0.13f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(emojiOf(tx.category), fontSize = 19.sp)
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(tx.category, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(dayLabel(tx.day, withYear = true), style = type.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            (if (tx.refunded) "已退款 " else if (tx.isIncome) "+" else "−") + formatMoney(tx.amountCents),
                            style = type.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (tx.isIncome) colors.primary else colors.onSurface
                        )
                        if (tx.note.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(tx.note, style = type.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val button = Modifier.weight(1f).height(48.dp)
                    Button(
                        onClick = onCancel,
                        modifier = button,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceVariant, contentColor = colors.onSurface)
                    ) { Text("取消") }
                    Button(
                        onClick = onConfirm,
                        modifier = button,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                    ) { Text("删除") }
                }
            }
        }
    }
}
