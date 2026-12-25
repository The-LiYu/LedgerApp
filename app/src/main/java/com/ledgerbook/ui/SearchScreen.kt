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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx

@Composable
fun SearchScreen(
    repo: LedgerRepo,
    refresh: Int,
    onEdit: (Tx) -> Unit,
    onChanged: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf<Int?>(null) }
    val results = remember(query, typeFilter, refresh) { repo.search(query, typeFilter) }
    var selected by remember { mutableStateOf<Tx?>(null) }
    var confirmDelete by remember { mutableStateOf<Tx?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { if (it.length <= 30) query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            label = { Text("搜分类或备注") },
            placeholder = { Text("比如 奶茶、房租") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterPill("全部", typeFilter == null) { typeFilter = null }
            FilterPill("支出", typeFilter == TYPE_EXPENSE) { typeFilter = TYPE_EXPENSE }
            FilterPill("收入", typeFilter == TYPE_INCOME) { typeFilter = TYPE_INCOME }
        }

        Text(
            text = if (query.isBlank() && typeFilter == null) "共 ${results.size} 笔记录" else "找到 ${results.size} 笔",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (results.isEmpty()) {
                item { EmptyHint("没找到相关记录") }
            }
            items(results, key = { it.id }) { tx ->
                TxRow(tx, showDay = true) { selected = tx }
            }
        }
    }

    // 搜索结果也能看详情、改、删（和账单页同一套弹窗）
    val tx = selected
    if (tx != null) {
        TxDetailDialog(
            tx = tx,
            onRefundChange = { refunded ->
                repo.update(tx.copy(refunded = refunded))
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
private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}
