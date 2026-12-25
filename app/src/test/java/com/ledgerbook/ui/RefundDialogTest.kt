package com.ledgerbook.ui

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class RefundDialogTest {
    @get:Rule val compose = createComposeRule()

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
            compose.onNodeWithText("标记已退款").assertDoesNotExist()
            compose.onNodeWithText("取消退款").assertDoesNotExist()
        }
    }
}
