package com.ledgerbook

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.LedgerDb
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.model.Tx
import com.ledgerbook.net.SyncEngine
import com.ledgerbook.ui.AddScreen
import com.ledgerbook.ui.CategoryEmoji
import com.ledgerbook.ui.LedgerTheme
import com.ledgerbook.ui.ListScreen
import com.ledgerbook.ui.SearchScreen
import com.ledgerbook.ui.StatScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LedgerTheme {
                AppRoot()
            }
        }
    }
}

private data class TabItem(val label: String, val icon: String)

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val repo = remember { LedgerRepo(LedgerDb(context)) }

    var tab by remember { mutableIntStateOf(0) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var refresh by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Tx?>(null) }

    val scope = rememberCoroutineScope()
    val syncNow: () -> Unit = {
        scope.launch {
            withContext(Dispatchers.IO) { SyncEngine.sync(context, repo) }
            refresh += 1
        }
    }

    // 进 App 先同步一次（断网就只是走本地），顺便把自定义分类图标刷进缓存
    LaunchedEffect(Unit) {
        CategoryEmoji.reload(CategoryStore(context))
        syncNow()
    }

    val tabs = listOf(
        TabItem("记一笔", "＋"),
        TabItem("账单", "📄"),
        TabItem("统计", "📊"),
        TabItem("搜索", "🔍")
    )

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                tabs.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = {
                            if (index == 0) editing = null
                            tab = index
                        },
                        icon = { Text(item.icon, fontSize = 17.sp) },
                        label = { Text(item.label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (tab) {
                0 -> AddScreen(repo = repo, initial = editing) {
                    // 保存后留在记账页，方便接着记下一笔；编辑完则回到新建状态
                    refresh += 1
                    editing = null
                    syncNow()
                }

                1 -> ListScreen(
                    repo = repo,
                    month = month,
                    refresh = refresh,
                    onMonthChange = { month = it },
                    onChanged = {
                        refresh += 1
                        syncNow()
                    },
                    onEdit = {
                        editing = it
                        tab = 0
                    },
                    onSync = syncNow
                )

                2 -> StatScreen(
                    repo = repo,
                    month = month,
                    refresh = refresh,
                    onMonthChange = { month = it },
                    onEdit = {
                        editing = it
                        tab = 0
                    },
                    onChanged = {
                        refresh += 1
                        syncNow()
                    }
                )

                else -> SearchScreen(
                    repo = repo,
                    refresh = refresh,
                    onEdit = {
                        editing = it
                        tab = 0
                    },
                    onChanged = {
                        refresh += 1
                        syncNow()
                    }
                )
            }
        }
    }
}
