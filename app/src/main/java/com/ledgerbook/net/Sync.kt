package com.ledgerbook.net

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ledgerbook.BuildConfig
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.data.SyncConfig
import com.ledgerbook.data.SyncConfigStore
import com.ledgerbook.data.SyncMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 同步状态，界面直接读这里的状态来显示「已同步 / 离线」小字。 */
object SyncState {
    var status by mutableStateOf("尚未同步")
    var pending by mutableStateOf(0)
    var lastSyncAt by mutableStateOf(0L)
    var syncing by mutableStateOf(false)
    var provider by mutableStateOf("")
}

/**
 * 同步引擎：本地优先，按「同步设置」里选的后端分发。
 * 1) 先把本地 dirty 行推上去（删除走 DELETE，其余走幂等 upsert）；
 * 2) 再按服务端 updated_at 水位增量拉取，合并进本地；
 * 3) 水位存 SharedPreferences，断网时本地照常记账，联网后再补推补拉。
 *
 * WebDAV 没有增量接口，走另一条路径（见 syncWebDav）：拉整库快照 → 合并 → 整库写回。
 */
object SyncEngine {
    private const val PREFS = "ledger_sync"
    private const val KEY_SINCE = "since"
    private const val KEY_SIG = "config_sig"
    private const val MAX_ROUNDS = 10

    fun sync(context: Context, repo: LedgerRepo): Boolean {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cfg = SyncConfigStore(app).load()
        SyncState.provider = cfg.mode.label
        SyncState.syncing = true
        return try {
            if (!cfg.configured()) throw IllegalStateException("同步设置还没填完")
            // 换了同步目标：水位作废，从头对一遍
            if (prefs.getString(KEY_SIG, null) != cfg.signature()) {
                prefs.edit().putLong(KEY_SINCE, 0L).putString(KEY_SIG, cfg.signature()).apply()
            }
            when (cfg.mode) {
                SyncMode.WEBDAV -> syncWebDav(cfg, repo)
                else -> syncRest(cfg, repo, prefs)
            }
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

    /** 内置服务器与自建服务器：逐笔推、按水位增量拉。 */
    private fun syncRest(cfg: SyncConfig, repo: LedgerRepo, prefs: SharedPreferences) {
        val api = if (cfg.mode == SyncMode.BUILTIN) {
            RestApi(BuildConfig.API_BASE, BuildConfig.API_TOKEN)
        } else {
            RestApi(cfg.restBase, cfg.restToken, cfg.insecure)
        }

        // 1) 上传本地改动
        repo.dirtyRows().forEach { row ->
            val remote = if (row.deleted == 1) api.delete(row.uuid) else api.push(row)
            repo.markClean(row.id)
            // 服务端若有更晚的版本（被别端改过），直接覆盖回本地
            if (remote != null) repo.mergeRemote(listOf(remote))
        }

        // 2) 增量拉取
        var since = prefs.getLong(KEY_SINCE, 0L)
        var rounds = 0
        while (rounds < MAX_ROUNDS) {
            val batch = api.pullSince(since)
            if (batch.isEmpty()) break
            repo.mergeRemote(batch)
            val newest = batch.maxOf { it.updatedAt }
            if (newest <= since) break
            since = newest
            rounds++
        }
        prefs.edit().putLong(KEY_SINCE, since).apply()
    }

    /**
     * WebDAV：整库单文件快照。
     * 先拉再合再写回——顺序反了的话，云端有、本地还没有的账会被整库上传冲掉。
     */
    private fun syncWebDav(cfg: SyncConfig, repo: LedgerRepo) {
        val dav = WebDavClient(
            url = cfg.davUrl,
            user = cfg.davUser,
            pass = cfg.davPass,
            dir = cfg.davDir,
            file = cfg.davFile,
            insecure = cfg.insecure
        )
        val dirtyBefore = repo.dirtyRows().size
        val remote = dav.download()
        repo.mergeRemote(remote)

        // 本地没改动、云端也已经有数据时不必每次重写整库文件
        if (dirtyBefore > 0 || remote.isEmpty()) {
            val all = repo.allRows()
            if (all.isNotEmpty()) {
                dav.upload(all)
                all.forEach { repo.markClean(it.id) }
            }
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
