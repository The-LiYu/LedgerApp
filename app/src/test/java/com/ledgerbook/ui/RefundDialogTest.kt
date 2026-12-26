package com.ledgerbook.ui

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.ledgerbook.data.BudgetStore
import com.ledgerbook.data.LedgerDb
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class RefundDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun restoringFromExcludedSearchRemovesResult() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LedgerDb(context).use { db ->
            val repo = LedgerRepo(db)
            val tx = Tx(category = "学习", day = "2026-12-25", amountCents = 2997)
            repo.insert(tx.copy(budgetExcluded = true))
            repo.insert(tx.copy(category = "餐饮"))
            val refresh = mutableIntStateOf(0)
            compose.setContent {
                SearchScreen(repo, refresh.intValue, onEdit = {}) { refresh.intValue++ }
            }
            compose.onNode(hasSetTextAction()).performTextInput("已排除")
            compose.onNodeWithText("找到 1 笔").assertExists()
            compose.onNodeWithText("已排除 · 学习").performClick()
            compose.onNodeWithText("恢复计入预算").performClick()
            compose.onNodeWithText("找到 0 笔").assertExists()
        }
    }

    @Test
    fun excludeFromListAndRestoreFromStats() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        BudgetStore(context).importRaw(10000)
        LedgerDb(context).use { db ->
            val repo = LedgerRepo(db)
            val month = YearMonth.of(2026, 12)
            repo.insert(Tx(category = "学习", day = "2026-12-25", amountCents = 2997))
            val refresh = mutableIntStateOf(0)
            val stats = mutableStateOf(false)
            val changed: () -> Unit = { refresh.intValue++ }
            compose.setContent {
                if (stats.value) {
                    StatScreen(repo, month, refresh.intValue, {}, {}, changed)
                } else {
                    ListScreen(repo, month, refresh.intValue, {}, changed, {})
                }
            }
            fun tap(label: String) {
                compose.onNodeWithText(label).performClick()
                compose.waitForIdle()
            }
            compose.onNodeWithText("¥29.97 / ¥100.00").assertExists()
            tap("学习")
            tap("排除预算")
            compose.onNodeWithText("¥0.00 / ¥100.00").assertExists()
            assertEquals(2997L, repo.totals(null).expenseCents)
            stats.value = true
            compose.onNodeWithText("1 笔 · ¥29.97").assertExists()
            compose.onNodeWithText("¥29.97   100%").assertExists()
            tap("已排除")
            tap("已排除 · 学习")
            tap("恢复计入预算")
            compose.onNodeWithText("已排除").assertDoesNotExist()
            stats.value = false
            compose.onNodeWithText("¥29.97 / ¥100.00").assertExists()
        }
    }

    @Test
    fun refundAndUndoFromDetails() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LedgerDb(context).use { db ->
            val repo = LedgerRepo(db)
            val expense = Tx(category = "学习", day = "2026-12-25", amountCents = 2997)
            repo.insert(expense)
            repo.insert(expense.copy(category = "工资", type = TYPE_INCOME))
            val refresh = mutableIntStateOf(0)
            compose.setContent {
                SearchScreen(repo, refresh.intValue, onEdit = { error("不应进入编辑页") }) {
                    refresh.intValue++
                }
            }
            fun tap(label: String) {
                compose.onNodeWithText(label).performClick()
                compose.waitForIdle()
            }
            tap("学习")
            tap("标记已退款")
            assertEquals(0L, repo.totals(null).expenseCents)
            tap("已退款 · 学习")
            tap("取消退款")
            assertEquals(2997L, repo.totals(null).expenseCents)
            tap("工资")
            compose.onNodeWithText("排除预算").assertDoesNotExist()
            compose.onNodeWithText("标记已退款").assertDoesNotExist()
            compose.onNodeWithText("取消退款").assertDoesNotExist()
        }
    }
}
