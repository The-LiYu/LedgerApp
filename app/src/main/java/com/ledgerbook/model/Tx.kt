package com.ledgerbook.model

import java.util.UUID

const val TYPE_EXPENSE = 0
const val TYPE_INCOME = 1

/**
 * 一笔账。
 * amountCents 以「分」为单位存整数，避免浮点误差。
 * day 为 yyyy-MM-dd 字符串，方便按天/按月分组。
 *
 * uuid 为客户端生成的全局唯一键，云端以此为行主键；本地新增时为空，落库时补上。
 * updatedAt 用于双向增量同步的「最后写入者胜出」比较。
 * deleted 为 1 表示墓碑（软删除），同步后仍保留，用来告知云端删除。
 * dirty 为 1 表示有本地改动待上传，上传成功后清零。
 */
data class Tx(
    val id: Long = 0L,
    val uuid: String = "",
    val type: Int = TYPE_EXPENSE,
    val amountCents: Long = 0L,
    val category: String = "",
    val note: String = "",
    val day: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deleted: Int = 0,
    val dirty: Int = 0,
    val refunded: Boolean = false,
    val budgetExcluded: Boolean = false
) {
    val isIncome: Boolean get() = type == TYPE_INCOME

    fun newUuid(): String = uuid.ifEmpty { UUID.randomUUID().toString() }
}
