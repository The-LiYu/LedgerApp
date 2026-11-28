package com.ledgerbook.net

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ledgerbook.data.LedgerRepo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 同步状态，界面直接读这里的状态来显示「已同步 / 离线」小字。 */
object SyncState {
    var status by mutableStateOf("尚未同步")
    var pending by mutableStateOf(0)
    var lastSyncAt by mutableStateOf(0L)
    var syncing by mutableStateOf(false)
}

/**
 * 同步引擎：本地优先。
 * 1) 先把本地 dirty 行推上去（删除走 DELETE，其余走幂等 upsert）；
 * 2) 再按服务端 updated_at 水位增量拉取，合并进本地；
 * 3) 水位存 SharedPreferences，断网时本地照常记账，联网后再补推补拉。
 */
object SyncEngine {
    private const val PREFS = "ledger_sync"
    private const val KEY_SINCE = "since"
    private const val MAX_ROUNDS = 10

    fun sync(context: Context, repo: LedgerRepo): Boolean {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        SyncState.syncing = true
        return try {
            // 1) 上传本地改动
            repo.dirtyRows().forEach { row ->
                val remote = if (row.deleted == 1) Api.delete(row.uuid) else Api.push(row)
                repo.markClean(row.id)
                // 服务端若有更晚的版本（被别端改过），直接覆盖回本地
                if (remote != null) repo.mergeRemote(listOf(remote))
            }

            // 2) 增量拉取
            var since = prefs.getLong(KEY_SINCE, 0L)
            var rounds = 0
            while (rounds < MAX_ROUNDS) {
                val batch = Api.pullSince(since)
                if (batch.isEmpty()) break
                repo.mergeRemote(batch)
                val newest = batch.maxOf { it.updatedAt }
                if (newest <= since) break
                since = newest
                rounds++
            }
            prefs.edit().putLong(KEY_SINCE, since).apply()

            SyncState.pending = repo.dirtyCount()
            SyncState.lastSyncAt = System.currentTimeMillis()
            SyncState.status =
                "已同步 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            true
        } catch (e: Exception) {
            SyncState.pending = repo.dirtyCount()
            SyncState.status = "离线 · " + (e.message ?: e.javaClass.simpleName).take(28)
            false
        } finally {
            SyncState.syncing = false
        }
    }
}

/** 把增量水位清零，下次同步会从头把云端全部账目拉一遍（修复「只拉到几笔」这类水位错乱）。 */
fun resetSyncWatermark(context: Context) {
    context.applicationContext
        .getSharedPreferences("ledger_sync", Context.MODE_PRIVATE)
        .edit()
        .putLong("since", 0L)
        .apply()
}
