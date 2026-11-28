package com.ledgerbook.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddScreen(
    repo: LedgerRepo,
    initial: Tx?,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    var type by remember(initial) { mutableIntStateOf(initial?.type ?: TYPE_EXPENSE) }
    var amount by remember(initial) { mutableStateOf(initial?.let { centsToInput(it.amountCents) } ?: "") }
    var category by remember(initial) {
        mutableStateOf(initial?.category ?: EXPENSE_CATEGORIES.first().name)
    }
    var note by remember(initial) { mutableStateOf(initial?.note ?: "") }
    var day by remember(initial) { mutableStateOf(initial?.day ?: todayString()) }
    var showPicker by remember { mutableStateOf(false) }
    var showCatDialog by remember { mutableStateOf(false) }
    var customTick by remember { mutableIntStateOf(0) }
    val store = remember { CategoryStore(context) }

    // 预置分类 + 用户自定义分类；customTick 变化时重新拼一次
    val cats = remember(type, customTick) {
        val base = if (type == TYPE_EXPENSE) EXPENSE_CATEGORIES else INCOME_CATEGORIES
        base + store.custom(type)
    }
    LaunchedEffect(type, customTick) {
        if (cats.none { it.name == category }) category = cats.first().name
    }

    fun pressKey(key: String) {
        amount = when (key) {
            "⌫" -> amount.dropLast(1)
            "." -> if (amount.contains(".")) amount else if (amount.isEmpty()) "0." else "$amount."
            else -> {
                val dot = amount.indexOf('.')
                if (dot >= 0 && amount.length - dot > 2) return
                if (dot < 0 && amount.length >= 9) return
                if (amount == "0") key else amount + key
            }
        }
    }

    fun save() {
        val cents = parseCents(amount)
        if (cents <= 0L) {
            Toast.makeText(context, "金额还没填呢", Toast.LENGTH_SHORT).show()
            return
        }
        val tx = Tx(
            id = initial?.id ?: 0L,
            type = type,
            amountCents = cents,
            category = category,
            note = note.trim(),
            day = day
        )
        val ok = runCatching {
            if (initial == null) repo.insert(tx) else repo.update(tx)
        }.isSuccess
        if (ok) {
            Toast.makeText(context, if (initial == null) "已记一笔" else "已更新", Toast.LENGTH_SHORT).show()
            onSaved()
        } else {
            Toast.makeText(context, "保存失败", Toast.LENGTH_SHORT).show()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TypeTab("支出", type == TYPE_EXPENSE, Modifier.weight(1f)) { type = TYPE_EXPENSE }
            TypeTab("收入", type == TYPE_INCOME, Modifier.weight(1f)) { type = TYPE_INCOME }
        }

        Spacer(Modifier.height(12.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(
                    text = if (type == TYPE_EXPENSE) "支出金额" else "收入金额",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "¥",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 8.dp, end = 4.dp)
                    )
                    Text(
                        text = amount.ifEmpty { "0" },
                        fontSize = 40.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = formatNumber(parseCents(amount)).takeIf { it != "0.00" } ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(14.dp))
            Text("分类", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val cells: List<Category?> = cats.map { it as Category? } + listOf(null)
            cells.chunked(4).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { cat ->
                        if (cat == null) {
                            AddCatCell(Modifier.weight(1f)) { showCatDialog = true }
                        } else {
                            CatCell(
                                cat = cat,
                                selected = cat.name == category,
                                modifier = Modifier.weight(1f)
                            ) { category = cat.name }
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            Spacer(Modifier.height(6.dp))
            Text("日期与备注", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PillButton("今天", day == todayString()) { day = todayString() }
                PillButton("昨天", day == LocalDate.now().minusDays(1).toString()) {
                    day = LocalDate.now().minusDays(1).toString()
                }
                PillButton(dayLabel(day), day != todayString() && day != LocalDate.now().minusDays(1).toString()) {
                    showPicker = true
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= 40) note = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("备注（可不填）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(10.dp))
        }

        // 键盘
        Column(modifier = Modifier.padding(bottom = 8.dp)) {
            listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf(".", "0", "⌫")
            ).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { key ->
                        KeyButton(key, Modifier.weight(1f)) { pressKey(key) }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { save() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (initial == null) "保存" else "保存修改",
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }

    if (showCatDialog) {
        CategoryDialog(
            title = if (type == TYPE_EXPENSE) "支出分类" else "收入分类",
            custom = store.names(type),
            onAdd = { name ->
                val err = store.add(type, name)
                if (err == null) {
                    customTick++
                    category = name.trim()
                }
                err
            },
            onRemove = { name ->
                store.remove(type, name)
                customTick++
            },
            onDismiss = {
                showCatDialog = false
                customTick++
            }
        )
    }

    if (showPicker) {
        val initialMillis = runCatching {
            LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showPicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun AddCatCell(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("＋", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text("自定义", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CategoryDialog(
    title: String,
    custom: List<String>,
    onAdd: (String) -> String?,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义$title") },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        if (it.length <= 8) {
                            input = it
                            error = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("新分类名字（最多 8 字）") },
                    singleLine = true,
                    isError = error != null,
                    shape = RoundedCornerShape(14.dp)
                )
                if (error != null) {
                    Text(
                        text = error!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (custom.isEmpty()) "还没有自定义分类" else "已有的自定义分类",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                custom.forEach { name ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { onRemove(name) }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val err = onAdd(input)
                if (err == null) {
                    input = ""
                    error = null
                } else {
                    error = err
                }
            }) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
private fun TypeTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.titleSmall, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun CatCell(cat: Category, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(cat.emoji, fontSize = 20.sp)
        Spacer(Modifier.height(4.dp))
        Text(cat.name, fontSize = 13.sp, color = fg)
    }
}

@Composable
private fun PillButton(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun KeyButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
