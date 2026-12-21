package com.ledgerbook.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.ledgerbook.data.BudgetStore
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.LedgerDb
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.data.SyncConfig
import com.ledgerbook.data.SyncConfigStore
import com.ledgerbook.data.SyncMode
import com.ledgerbook.data.ThemeMode
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import com.ledgerbook.net.SyncState
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/**
 * 用 Robolectric + Roborazzi 在 JVM 上渲染 UI 截图，生成 README 用的假数据截图。
 * 运行：./gradlew testDebugUnitTest --tests "com.ledgerbook.ui.ScreenshotTest"
 * 输出：docs/screenshots 下的 PNG
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val today: LocalDate = LocalDate.now()
    private val month: YearMonth = YearMonth.now()

    @Before
    fun setUp() {
        context.deleteDatabase(LedgerDb.DB_NAME)
        seedDemoData()
    }

    private fun seedDemoData() {
        val repo = LedgerRepo(LedgerDb(context))
        fun tx(type: Int, yuan: Long, cat: String, note: String, day: LocalDate) {
            repo.insert(
                Tx(
                    type = type,
                    amountCents = yuan * 100,
                    category = cat,
                    note = note,
                    day = day.toString()
                )
            )
        }

        // 本月演示数据
        tx(TYPE_EXPENSE, 18, "餐饮", "早餐", today)
        tx(TYPE_EXPENSE, 32, "餐饮", "午餐", today)
        tx(TYPE_EXPENSE, 6, "交通", "地铁", today.minusDays(1))
        tx(TYPE_EXPENSE, 128, "购物", "日用品", today.minusDays(1))
        tx(TYPE_EXPENSE, 45, "娱乐", "电影票", today.minusDays(2))
        tx(TYPE_EXPENSE, 18, "餐饮", "奶茶", today.minusDays(2))
        tx(TYPE_EXPENSE, 59, "学习", "技术书", today.minusDays(3))
        tx(TYPE_EXPENSE, 120, "居住", "电费", today.minusDays(3))
        tx(TYPE_EXPENSE, 36, "医疗", "感冒药", today.minusDays(4))
        tx(TYPE_EXPENSE, 28, "餐饮", "午饭", today.minusDays(5))
        tx(TYPE_EXPENSE, 23, "交通", "打车", today.minusDays(6))
        tx(TYPE_INCOME, 8000, "工资", "工资", today.minusDays(7))
        tx(TYPE_INCOME, 200, "红包", "红包", today.minusDays(8))
        tx(TYPE_EXPENSE, 299, "购物", "外套", today.minusDays(9))
        tx(TYPE_EXPENSE, 46, "餐饮", "晚饭", today.minusDays(10))
        tx(TYPE_EXPENSE, 2, "交通", "公交", today.minusDays(11))
        tx(TYPE_EXPENSE, 68, "娱乐", "游戏", today.minusDays(12))
        tx(TYPE_EXPENSE, 99, "学习", "网课", today.minusDays(13))
        tx(TYPE_EXPENSE, 25, "餐饮", "外卖", today.minusDays(14))

        // 前几个月的数据，给统计页的 6 个月走势用
        val pastExpenses = listOf(620L, 880L, 530L, 940L, 1120L)
        pastExpenses.forEachIndexed { idx, total ->
            val m = month.minusMonths((pastExpenses.size - idx).toLong())
            tx(TYPE_EXPENSE, total / 3, "餐饮", "月度餐饮", m.atDay(5))
            tx(TYPE_EXPENSE, total / 3, "购物", "月度购物", m.atDay(12))
            tx(TYPE_EXPENSE, total - (total / 3) * 2, "娱乐", "月度娱乐", m.atDay(20))
            tx(TYPE_INCOME, 1500, "工资", "工资", m.atDay(10))
        }

        // 常用自定义分类，让记一笔页的九宫格更像日常使用状态
        val catStore = CategoryStore(context)
        listOf(
            "零食" to "🍿", "水果" to "🍎", "通讯" to "📱", "宠物" to "🐾",
            "旅行" to "✈️", "数码" to "💻", "理发" to "💈", "礼物" to "🎁"
        ).forEach { (name, emoji) -> catStore.add(TYPE_EXPENSE, name, emoji) }

        BudgetStore(context).setMonthly(180000L)
        SyncConfigStore(context).save(
            SyncConfig(
                mode = SyncMode.WEBDAV,
                davUrl = "https://dav.example.com/dav/",
                davUser = "demo@example.com",
                davPass = "demo-password",
                davDir = "LedgerApp",
                davFile = "ledger.json"
            )
        )
        SyncState.status = "已同步 12:30"
        SyncState.pending = 0
        SyncState.syncing = false
        SyncState.settingsNote = null
        CategoryEmoji.reload(CategoryStore(context))
    }

    @Composable
    private fun Frame(tab: Int, content: @Composable () -> Unit) {
        LedgerTheme(ThemeMode.LIGHT) {
            Scaffold(bottomBar = { LedgerBottomBar(tab) {} }) { padding ->
                Box(modifier = Modifier.fillMaxSize().padding(padding)) { content() }
            }
        }
    }

    private fun shot(name: String) {
        composeRule.waitForIdle()
        val out = File("../docs/screenshots/$name").absoluteFile
        out.parentFile?.mkdirs()
        composeRule.onRoot().captureRoboImage(out.absolutePath)
    }

    @Test
    fun captureAdd() {
        val repo = LedgerRepo(LedgerDb(context))
        composeRule.setContent {
            Frame(tab = 2) { AddScreen(repo = repo, initial = null, onSaved = {}) }
        }
        shot("add.png")
    }

    @Test
    fun captureList() {
        val repo = LedgerRepo(LedgerDb(context))
        composeRule.setContent {
            Frame(tab = 0) {
                ListScreen(
                    repo = repo,
                    month = month,
                    refresh = 0,
                    onMonthChange = {},
                    onChanged = {},
                    onEdit = {}
                )
            }
        }
        shot("list.png")
    }

    @Test
    fun captureStat() {
        val repo = LedgerRepo(LedgerDb(context))
        composeRule.setContent {
            Frame(tab = 1) {
                StatScreen(
                    repo = repo,
                    month = month,
                    refresh = 0,
                    onMonthChange = {},
                    onEdit = {},
                    onChanged = {}
                )
            }
        }
        shot("stats.png")
    }

    @Test
    fun captureSearch() {
        val repo = LedgerRepo(LedgerDb(context))
        composeRule.setContent {
            Frame(tab = 3) {
                SearchScreen(repo = repo, refresh = 0, onEdit = {}, onChanged = {})
            }
        }
        shot("search.png")
    }

    @Test
    fun captureSettings() {
        val repo = LedgerRepo(LedgerDb(context))
        composeRule.setContent {
            Frame(tab = 4) {
                SettingsScreen(
                    repo = repo,
                    refresh = 0,
                    onSync = {},
                    themeMode = ThemeMode.LIGHT,
                    onThemeModeChange = {}
                )
            }
        }
        shot("settings.png")
    }

    @Test
    fun captureSyncSettings() {
        composeRule.setContent {
            Frame(tab = 4) {
                SyncSettingsScreen(onBack = {}, onSaved = {})
            }
        }
        shot("sync-settings.png")
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun recordMode() {
            System.setProperty("roborazzi.test.record", "true")
        }
    }
}
