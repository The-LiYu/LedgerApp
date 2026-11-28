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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME

/**
 * 分类管理页：新建（名字 + 图标，可点常用建议一键填好）、删除自定义分类、
 * 对「预置 + 自定义」整张表做上下移动排序。
 */
@Composable
fun CategoryManageScreen(
    type: Int,
    presets: List<Category>,
    store: CategoryStore,
    onTypeChange: (Int) -> Unit,
    onBack: () -> Unit,
    onChanged: () -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var name by remember(type) { mutableStateOf("") }
    var emoji by remember(type) { mutableStateOf(EMOJI_DEFAULT) }
    var error by remember(type) { mutableStateOf<String?>(null) }

    val cats = remember(type, tick) { store.merged(type, presets) }
    val customNames = remember(type, tick) { store.custom(type).map { it.name }.toSet() }

    fun changed() {
        tick += 1
        onChanged()
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        // 顶栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack, contentPadding = ButtonDefaults.TextButtonContentPadding) {
                Text("‹ 返回", style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.weight(1f))
            Text(
                "分类管理",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { store.resetOrder(type); changed() }) {
                Text("默认顺序", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(6.dp))

        // 支出 / 收入
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ManageTab("支出", type == TYPE_EXPENSE, Modifier.weight(1f)) { onTypeChange(TYPE_EXPENSE) }
            ManageTab("收入", type == TYPE_INCOME, Modifier.weight(1f)) { onTypeChange(TYPE_INCOME) }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
        ) {
            // 新建
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "新建${if (type == TYPE_EXPENSE) "支出" else "收入"}分类",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            if (it.length <= 8) {
                                name = it
                                error = null
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("分类名字（最多 8 字）") },
                        singleLine = true,
                        isError = error != null,
                        shape = RoundedCornerShape(14.dp)
                    )
                    if (error != null) {
                        Text(
                            text = error!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "选一个图标",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(EMOJI_PALETTE) { e ->
                            EmojiCell(e, selected = e == emoji) { emoji = e }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val err = store.add(type, name, emoji)
                            if (err == null) {
                                Toast.makeText(context, "已添加「${name.trim()}」", Toast.LENGTH_SHORT).show()
                                name = ""
                                error = null
                                changed()
                            } else {
                                error = err
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = name.isNotBlank(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("添加")
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "常用分类，点一下直接填好",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SUGGESTED_CATEGORIES) { s ->
                    val exists = cats.any { it.name == s.label }
                    SuggestionChip(s, exists) {
                        if (exists) {
                            Toast.makeText(context, "「${s.label}」已经在分类里了", Toast.LENGTH_SHORT).show()
                        } else {
                            name = s.label
                            emoji = s.emoji
                            error = null
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "全部分类 · ${cats.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "长按无操作，用箭头挪",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))

            cats.forEachIndexed { index, cat ->
                val isCustom = cat.name in customNames
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(cat.emoji, fontSize = 20.sp)
                        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (isCustom) "自定义" else "预置",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        ArrowButton("↑", enabled = index > 0) {
                            store.move(type, cat.name, -1, presets)
                            changed()
                        }
                        ArrowButton("↓", enabled = index < cats.lastIndex) {
                            store.move(type, cat.name, +1, presets)
                            changed()
                        }
                        if (isCustom) {
                            TextButton(onClick = {
                                store.remove(type, cat.name, presets)
                                changed()
                            }) {
                                Text("删除", color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        } else {
                            Spacer(Modifier.width(52.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "排序只改本机这一页的显示顺序，不影响已经记下的账目；预置分类不能删。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ManageTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = fg,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun EmojiCell(emoji: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(emoji, fontSize = 19.sp)
    }
}

@Composable
private fun SuggestionChip(option: EmojiOption, exists: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (exists) MaterialTheme.colorScheme.surfaceVariant
        else MaterialTheme.colorScheme.surface,
        tonalElevation = if (exists) 0.dp else 1.dp
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(option.emoji, fontSize = 15.sp)
            Spacer(Modifier.width(6.dp))
            Text(
                text = option.label,
                style = MaterialTheme.typography.labelLarge,
                color = if (exists) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ArrowButton(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = ButtonDefaults.TextButtonContentPadding
    ) {
        Text(
            symbol,
            fontSize = 16.sp,
            color = if (enabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        )
    }
}
