package com.ledgerbook.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ledgerbook.BuildConfig
import com.ledgerbook.data.SyncConfig
import com.ledgerbook.data.SyncConfigStore
import com.ledgerbook.data.SyncMode
import com.ledgerbook.net.RestApi
import com.ledgerbook.net.WebDavClient
import com.ledgerbook.net.resetSyncWatermark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 同步设置页：选同步方式（内置服务器 / 自建服务器 / WebDAV），填地址与凭据，
 * 可以「测试连接」再保存。保存后水位作废并立刻同步一次。
 */
@Composable
fun SyncSettingsScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { SyncConfigStore(context) }
    val scope = rememberCoroutineScope()
    val initial = remember { store.load() }

    var mode by remember { mutableStateOf(initial.mode) }
    var restBase by remember { mutableStateOf(initial.restBase) }
    var restToken by remember { mutableStateOf(initial.restToken) }
    var davUrl by remember { mutableStateOf(initial.davUrl) }
    var davUser by remember { mutableStateOf(initial.davUser) }
    var davPass by remember { mutableStateOf(initial.davPass) }
    var davDir by remember { mutableStateOf(initial.davDir) }
    var davFile by remember { mutableStateOf(initial.davFile) }
    var insecure by remember { mutableStateOf(initial.insecure) }

    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var resultOk by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun build(): SyncConfig = SyncConfig(
        mode = mode,
        restBase = restBase.trim(),
        restToken = restToken.trim(),
        davUrl = davUrl.trim(),
        davUser = davUser.trim(),
        davPass = davPass,
        davDir = davDir.trim().trim('/').ifEmpty { "LedgerApp" },
        davFile = davFile.trim().ifEmpty { WebDavClient.DEFAULT_FILE },
        insecure = insecure
    )

    fun validate(cfg: SyncConfig): String? = when (cfg.mode) {
        SyncMode.BUILTIN -> null
        SyncMode.REST -> when {
            !cfg.restBase.startsWith("http") -> "服务地址要以 http:// 或 https:// 开头"
            cfg.restToken.isEmpty() -> "请填 Token（服务器上的 /opt/ledger/token）"
            else -> null
        }
        SyncMode.WEBDAV -> when {
            !cfg.davUrl.startsWith("http") -> "WebDAV 地址要以 http:// 或 https:// 开头"
            cfg.davUrl.endsWith(".json") -> "地址只填到目录（如 /dav/），文件名填在下面"
            cfg.davUser.isEmpty() -> "请填 WebDAV 账号"
            else -> null
        }
    }

    fun test() {
        val cfg = build()
        val err = validate(cfg)
        if (err != null) {
            error = err
            result = null
            return
        }
        error = null
        result = null
        testing = true
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) {
                try {
                    when (cfg.mode) {
                        SyncMode.WEBDAV -> true to WebDavClient(
                            cfg.davUrl, cfg.davUser, cfg.davPass, cfg.davDir, cfg.davFile, cfg.insecure
                        ).probe()

                        SyncMode.REST -> if (RestApi(cfg.restBase, cfg.restToken, cfg.insecure).health()) {
                            true to "连接成功，服务器在线"
                        } else {
                            false to "连不上服务器（/health 没回 200）"
                        }

                        SyncMode.BUILTIN -> if (RestApi(BuildConfig.API_BASE, BuildConfig.API_TOKEN).health()) {
                            true to "连接成功，内置服务器在线"
                        } else {
                            false to "连不上内置服务器"
                        }
                    }
                } catch (e: Exception) {
                    false to (e.message ?: e.javaClass.simpleName)
                }
            }
            testing = false
            resultOk = ok
            result = msg
        }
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
                "同步设置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                mode = SyncMode.BUILTIN
                restBase = BuildConfig.API_BASE
                restToken = BuildConfig.API_TOKEN
                davUrl = ""
                davUser = ""
                davPass = ""
                davDir = "LedgerApp"
                davFile = "ledger.json"
                insecure = false
                result = null
                error = null
            }) {
                Text("恢复默认", style = MaterialTheme.typography.labelSmall)
            }
        }

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "同步方式",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp)
            )

            ModeOption(
                mode = SyncMode.BUILTIN,
                selected = mode == SyncMode.BUILTIN,
                hint = "编译期写好的自建 API，什么都不用填",
                onClick = { mode = SyncMode.BUILTIN; result = null; error = null }
            )
            ModeOption(
                mode = SyncMode.REST,
                selected = mode == SyncMode.REST,
                hint = "把 server/ 部署到自己机器上，填地址和 Token",
                onClick = { mode = SyncMode.REST; result = null; error = null }
            )
            ModeOption(
                mode = SyncMode.WEBDAV,
                selected = mode == SyncMode.WEBDAV,
                hint = "坚果云 / Nextcloud / Alist / 群晖，整库存成一个 JSON",
                onClick = { mode = SyncMode.WEBDAV; result = null; error = null }
            )

            Spacer(Modifier.height(4.dp))

            when (mode) {
                SyncMode.REST -> {
                    Field("服务地址", restBase, { restBase = it }, "https://example.com/api/v1")
                    Field("Token", restToken, { restToken = it }, "服务器 /opt/ledger/token 里的值", password = true)
                }

                SyncMode.WEBDAV -> {
                    Field("WebDAV 地址", davUrl, { davUrl = it }, "https://dav.jianguoyun.com/dav/")
                    Field("账号", davUser, { davUser = it }, "登录名 / 邮箱")
                    Field("密码", davPass, { davPass = it }, "应用密码（坚果云要用「应用密码」）", password = true)
                    Field("目录", davDir, { davDir = it }, "LedgerApp")
                    Field("文件名", davFile, { davFile = it }, "ledger.json（只要文件名，不用带路径）")
                }

                SyncMode.BUILTIN -> {
                    Text(
                        text = "内置服务器：${BuildConfig.API_BASE}\n想换地址或换成 WebDAV 就选上面另外两项。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            if (mode != SyncMode.BUILTIN) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("允许自签名证书", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "https 证书不被系统信任时（自签证书、内网 IP）才打开；会跳过证书校验。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = insecure, onCheckedChange = { insecure = it })
                }
            }

            if (mode == SyncMode.WEBDAV) {
                Text(
                    text = "账目和设置（分类 / 月预算）都存在这同一个文件里，不会再另建 settings.json；" +
                        "每次同步是「拉整库 → 按 uuid 合并 → 写回整库」，目录不存在会自动建；" +
                        "同一时间只在一台设备上同步最稳。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            error?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            }
            result?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (resultOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { test() },
                enabled = !testing,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (testing) "测试中…" else "测试连接") }

            Button(
                onClick = {
                    val cfg = build()
                    val err = validate(cfg)
                    if (err != null) {
                        error = err
                    } else {
                        error = null
                        store.save(cfg)
                        resetSyncWatermark(context)
                        Toast.makeText(context, "已保存，开始同步", Toast.LENGTH_SHORT).show()
                        onSaved()
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("保存并同步") }

            Text(
                text = "账号密码只存在本机的应用私有目录；账目仍然先写本地，同步失败不影响记账。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ModeOption(
    mode: SyncMode,
    selected: Boolean,
    hint: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (selected) 0.dp else 1.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (selected) "●" else "○",
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    mode.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "",
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Uri
        )
    )
}
