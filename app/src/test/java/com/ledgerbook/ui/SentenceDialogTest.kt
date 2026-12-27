package com.ledgerbook.ui

import android.content.Context
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.ledgerbook.data.CategoryStore
import com.ledgerbook.data.LedgerDb
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.data.SyncConfig
import com.ledgerbook.data.SyncConfigStore
import com.ledgerbook.data.SyncMode
import com.ledgerbook.net.ApiException
import com.ledgerbook.net.AiCatalog
import com.ledgerbook.voice.sentenceDraft
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class SentenceDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sentenceToDraftRequiresSave() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LedgerDb(context).use { db ->
            val repo = LedgerRepo(db)
            val draft = AddDraft()
            var saved = 0
            compose.setContent { AddScreen(repo, draft) { saved++ } }
            fun tap(label: String) = compose.onNodeWithText(label).performClick()
            tap("一句话")
            compose.onNode(isToggleable()).assertIsOff()
            compose.onNode(hasSetTextAction()).performTextInput("昨天午饭花了25元")
            compose.onNodeWithText("支出 · 餐饮 · ¥25.00").assertExists()
            tap("取消")
            compose.waitForIdle()
            assertEquals("", draft.amount.value)
            tap("一句话")
            compose.onNode(isToggleable()).performClick()
            compose.onNodeWithText("服务访问令牌").assertExists()
            compose.onNode(isToggleable()).performClick()
            compose.onNode(hasSetTextAction()).performTextInput("午饭25元")
            tap("填入草稿")
            compose.waitForIdle()
            assertEquals("25", draft.amount.value)
            assertEquals(0L, repo.totals(null).expenseCents)
            assertEquals(0, saved)
            tap("保存")
            compose.waitForIdle()
            assertEquals(2500L, repo.totals(null).expenseCents)
            assertEquals(1, saved)
        }
    }

    @Test fun classificationRequiresConsentAndFallsBackOnFailure() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sync = SyncConfigStore(context)
        val config = SyncConfig(restBase = "https://example.org/ledger/api/v1", restToken = "test")
        sync.save(config)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        compose.setContent {
            SentenceDialog(CategoryStore(context), {}, loadCatalog = {
                check(it.restBase == config.restBase)
                if (calls.incrementAndGet() == 1) throw ApiException(503, "disabled")
                mapOf("演唱会" to "娱乐")
            }) {}
        }
        compose.onNode(hasSetTextAction()).performTextInput("昨天演唱会80元")
        compose.onNode(isToggleable()).performClick()
        compose.waitForIdle()
        assertEquals(0, calls.get())
        fun request() = compose.onNodeWithText("确认仅请求虚构例句分类表").performScrollTo().performClick()
        request()
        compose.waitUntil(10000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("服务未启用，已使用本地解析"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("支出 · 其他 · ¥80.00").assertExists()
        request()
        compose.waitUntil(10000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("支出 · 娱乐 · ¥80.00"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(2, calls.get())
        compose.onNode(isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("支出 · 其他 · ¥80.00").assertExists()
        sync.reset()
    }

    @Test fun onlyCanonicalBodyAndStrictHttps() {
        val cfg = SyncConfig(restBase = "https://example.org/ledger/api/v1/", restToken = "test")
        assertFalse(AiCatalog.canUse(cfg.copy(insecure = true)))
        assertFalse(AiCatalog.canUse(cfg.copy(mode = SyncMode.WEBDAV)))
        assertFalse(AiCatalog.canUse(cfg.copy(restBase = "http://example.org")))
        assertFalse(AiCatalog.canUse(cfg.copy(restBase = "https://example.org/?q=x")))
        val request = AiCatalog.request(cfg)
        assertEquals("https://example.org/ledger/api/v1/ai/categories", request.url.toString())
        assertEquals("Bearer test", request.header("Authorization"))
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        assertEquals("""{"catalog":"v1","confirmed":true}""", buffer.readUtf8())
    }

    @Test fun onlyValidatedCategoriesCanChange() {
        val examples = listOf("烘焙课", "水彩课", "编程课", "网课", "教材", "题库", "自习室", "轮渡", "轻轨", "城际列车", "充电桩", "骑行卡", "演唱会", "话剧", "密室逃脱", "游乐园", "滑雪", "桌游", "寿司", "拉面", "披萨", "汉堡", "果汁", "甜品", "鲜花", "洗衣液", "背包", "耳机", "家政", "保洁", "换锁", "房屋维修")
        val json = JSONObject(examples.associateWith { "娱乐" })
        val table = AiCatalog.decode(json.toString())
        val expenses = listOf("娱乐", "其他")
        val text = "昨天演唱会花了80元"
        val local = sentenceDraft(text, expenses, emptyList())!!
        assertEquals("其他", local.fields.category)
        val result = sentenceDraft(text, expenses, emptyList(), table)!!
        assertTrue(result.usedAi)
        assertEquals(local.fields.copy(category = "娱乐"), result.fields)
        assertFalse(sentenceDraft(text, listOf("其他"), emptyList(), table)!!.usedAi)
        assertFalse(sentenceDraft("工资80元", expenses, listOf("工资"), table)!!.usedAi)
        assertNull(sentenceDraft("演唱会", expenses, emptyList(), table))
        assertNull(sentenceDraft("0元", expenses, emptyList(), table))
        assertNull(sentenceDraft("午饭12元，打车8元", expenses, emptyList(), table))
        assertNull(sentenceDraft("奶茶一杯", expenses, emptyList(), table))
        assertNull(sentenceDraft("负二十元", expenses, emptyList(), table))
        assertNull(sentenceDraft("1234567890元", expenses, emptyList(), table))
        assertNull(sentenceDraft("2.543元", expenses, emptyList(), table))
        assertTrue(runCatching { AiCatalog.decode(json.put("演唱会", "恶意分类").toString()) }.isFailure)
        assertTrue(runCatching { AiCatalog.decode("{}") }.isFailure)
    }
}
