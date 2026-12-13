package com.ledgerbook.net

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ledgerbook.BuildConfig
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.data.SettingsSync
import com.ledgerbook.data.SyncConfig
import com.ledgerbook.data.SyncConfigStore
import com.ledgerbook.data.SyncMode
import com.ledgerbook.model.Tx
import org.json.JSONArray
import org.json.JSONObject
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

    /** 设置（分类 / 月预算）这一块的同步结果：null 表示没问题。 */
    var settingsNote by mutableStateOf<String?>(null)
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
    private const val KEY_FULLPUSH = "full_push"
    private const val MAX_ROUNDS = 10

    fun sync(context: Context, repo: LedgerRepo): Boolean {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cfg = SyncConfigStore(app).load()
        SyncState.provider = cfg.mode.label
        SyncState.syncing = true
        return try {
            if (!cfg.configured()) throw IllegalStateException("同步设置还没填完")
            // 换了同步目标：水位作废，从头对一遍；并且下一次要全量推一次本地账目，
            // 否则新后端只会收到「配置之后改过的几笔」，历史账目永远上不去
            if (prefs.getString(KEY_SIG, null) != cfg.signature()) {
                prefs.edit()
                    .putLong(KEY_SINCE, 0L)
                    .putBoolean(KEY_FULLPUSH, true)
                    .putString(KEY_SIG, cfg.signature())
                    .apply()
            }

            SyncState.settingsNote = null
            if (cfg.mode == SyncMode.WEBDAV) {
                // 账目和设置在同一份快照文件里，一次读写完成
                syncWebDav(app, cfg, repo)
            } else {
                syncRest(cfg, repo, prefs, prefs.getBoolean(KEY_FULLPUSH, false))
                // 账目同步完再同步设置；设置这块失败不影响账目同步的结论
                try {
                    syncSettingsRest(app, cfg)
                } catch (e: ApiException) {
                    SyncState.settingsNote = if (e.code == 404) {
                        "服务器还不支持分类/预算同步（要更新 server）"
                    } else {
                        "设置同步失败：${e.message}"
                    }
                } catch (e: Exception) {
                    SyncState.settingsNote = "设置同步失败：" + (e.message ?: e.javaClass.simpleName)
                }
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

    /**
     * 内置服务器与自建服务器：逐笔推、按水位增量拉。
     *
     * `fullPush` 为真时（首次配置或换了后端）先把云端整库拉下来合并，再把本地全部账目推上去：
     * 只推「本地改动」的增量会让新后端永远缺历史账目，界面上就会看到「账目只有几笔」。
     */
    private fun syncRest(cfg: SyncConfig, repo: LedgerRepo, prefs: SharedPreferences, fullPush: Boolean) {
        val api = apiFor(cfg)
        var since = prefs.getLong(KEY_SINCE, 0L)

        // 0) 全量同步：先把云端已有的拉全，避免待会儿整库上传冲掉别端的账
        if (fullPush) since = pullAll(api, repo, 0L)

        // 1) 上传：全量同步时推本地所有行，平时只推 dirty 行
        val rows = if (fullPush) repo.allRows() else repo.dirtyRows()
        rows.forEach { row ->
            val remote = if (row.deleted == 1) api.delete(row.uuid) else api.push(row)
            repo.markClean(row.id)
            // 服务端若有更晚的版本（被别端改过），直接覆盖回本地
            if (remote != null) repo.mergeRemote(listOf(remote))
        }

        // 2) 增量拉取（全量推送后也顺手补齐这期间别端的改动）
        since = pullAll(api, repo, since)
        prefs.edit().putLong(KEY_SINCE, since).apply()
        if (fullPush) prefs.edit().putBoolean(KEY_FULLPUSH, false).apply()
    }

    /** 从 `startSince` 起一页页拉到没有新数据为止，返回新的水位。 */
    private fun pullAll(api: RestApi, repo: LedgerRepo, startSince: Long): Long {
        var since = startSince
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
        return since
    }

    /**
     * WebDAV：整库单文件快照，顶层 `txs` 放账目、`settings` 放分类/预算，一份文件一次读写。
     * 先拉再合再写回——顺序反了的话，云端有、本地还没有的账会被整库上传冲掉。
     */
    private fun syncWebDav(context: Context, cfg: SyncConfig, repo: LedgerRepo) {
        val dav = WebDavClient(
            url = cfg.davUrl,
            user = cfg.davUser,
            pass = cfg.davPass,
            dir = cfg.davDir,
            file = cfg.davFile,
            insecure = cfg.insecure
        )
        val localSettings = SettingsSync.snapshot(context)

        val remote = dav.downloadSnapshot()
        repo.mergeRemote(remote?.optJSONArray("txs")?.toTxList() ?: emptyList())

        val remoteSettings = remote?.optJSONObject("settings")
        val action = decide(localSettings, remoteSettings)
        if (action == SettingsAction.APPLY && remoteSettings != null) {
            SettingsSync.apply(context, remoteSettings)
        }

        val needTxUpload = repo.dirtyRows().isNotEmpty() || remote == null
        val needSettingsUpload = action == SettingsAction.PUSH
        if (!needTxUpload && !needSettingsUpload) return

        val rows = repo.allRows()
        // 云端本来就空、本地也空：不用写一份空文件上去
        if (rows.isEmpty() && !needSettingsUpload) return

        val settingsToSave =
            if (action == SettingsAction.APPLY && remoteSettings != null) remoteSettings else localSettings
        dav.uploadSnapshot(buildSnapshot(rows, settingsToSave))
        rows.forEach { repo.markClean(it.id) }
    }

    /** 云端文件的结构：账目与设置各占一个键，互不覆盖。 */
    private fun buildSnapshot(rows: List<Tx>, settings: JSONObject): JSONObject = JSONObject().apply {
        put("app", "ledgerbook")
        put("version", 3)
        put("saved_at", System.currentTimeMillis())
        put("txs", JSONArray().apply { rows.forEach { put(it.toJson()) } })
        put("settings", settings)
    }

    private fun apiFor(cfg: SyncConfig): RestApi =
        if (cfg.mode == SyncMode.BUILTIN) {
            RestApi(BuildConfig.API_BASE, BuildConfig.API_TOKEN)
        } else {
            RestApi(cfg.restBase, cfg.restToken, cfg.insecure)
        }

    private enum class SettingsAction { NONE, APPLY, PUSH }

    /**
     * 内置 / 自建服务器上的设置同步：`GET/PUT /settings`，整份 JSON 按 updated_at 后写胜出。
     * 服务器没有这个接口（老版本）会抛 404，由调用方在设置页提示。
     */
    private fun syncSettingsRest(context: Context, cfg: SyncConfig) {
        val local = SettingsSync.snapshot(context)
        val api = apiFor(cfg)
        val remote = api.getSettings()
        when (decide(local, remote)) {
            SettingsAction.APPLY -> remote?.let { SettingsSync.apply(context, it) }
            SettingsAction.PUSH -> {
                // 服务端若有更晚的版本会把它自己的回给我们，本地按它覆盖，避免来回推
                val saved = api.putSettings(local)
                val localTs = local.optLong("updated_at", 0L)
                if (saved != null && saved.optLong("updated_at", 0L) > localTs) {
                    SettingsSync.apply(context, saved)
                }
            }
            SettingsAction.NONE -> Unit
        }
    }

    /** 云端没有就推；云端更新就拉；时间相同但本地是「出厂状态」就拉。 */
    private fun decide(local: JSONObject, remote: JSONObject?): SettingsAction {
        val localTs = local.optLong("updated_at", 0L)
        if (remote == null) {
            return if (SettingsSync.isEmpty(local)) SettingsAction.NONE else SettingsAction.PUSH
        }
        val remoteTs = remote.optLong("updated_at", 0L)
        return when {
            remoteTs > localTs -> SettingsAction.APPLY
            localTs > remoteTs -> SettingsAction.PUSH
            SettingsSync.isEmpty(local) -> SettingsAction.APPLY
            else -> SettingsAction.NONE
        }
    }
}

/**
 * 把增量水位清零，下次同步会从头把云端全部账目拉一遍，并把本地全部账目推一遍。
 * 用来修「云端只收到几笔」「换后端后历史账目丢了」这类水位/增量错乱。
 */
fun resetSyncWatermark(context: Context) {
    context.applicationContext
        .getSharedPreferences("ledger_sync", Context.MODE_PRIVATE)
        .edit()
        .putLong("since", 0L)
        .putBoolean("full_push", true)
        .apply()
}