package com.ledgerbook.data

import com.ledgerbook.model.Tx

/** 云端行合并进本地时的决策。 */
enum class MergeAction { INSERT, UPDATE, SKIP }

/**
 * 云端行合并规则：
 * - 本地没有：插入；
 * - 本地有未上传改动（dirty=1）：保留本地，等下次上传覆盖云端；
 * - 云端 updatedAt 更晚：覆盖本地；
 * - 其余保持本地。
 */
fun decideRemoteMerge(local: Tx?, remote: Tx): MergeAction = when {
    local == null -> MergeAction.INSERT
    local.dirty != 0 -> MergeAction.SKIP
    remote.updatedAt > local.updatedAt -> MergeAction.UPDATE
    else -> MergeAction.SKIP
}
