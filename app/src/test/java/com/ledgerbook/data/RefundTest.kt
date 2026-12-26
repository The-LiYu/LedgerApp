package com.ledgerbook.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import com.ledgerbook.net.toJson
import com.ledgerbook.net.toTx
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RefundTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val expense = Tx(uuid = "a", day = "2026-01-05", category = "餐饮", amountCents = 800)

    @Test
    fun searchExcludedAcrossMonthsRespectsStatusAndType() {
        LedgerDb(context).use { db ->
            val repo = LedgerRepo(db)
            val excluded = expense.copy(budgetExcluded = true)
            repo.insert(excluded)
            repo.insert(excluded.copy(uuid = "b", day = "2026-02-01"))
            repo.insert(excluded.copy(uuid = "c", refunded = true))
            repo.delete(repo.insert(excluded.copy(uuid = "d")))
            repo.insert(expense.copy(uuid = "e", note = "已排除故障"))

            assertEquals(listOf("b", "a"), repo.search(" 已排除 ", null).map { it.uuid })
            assertTrue(repo.search("已排除", TYPE_INCOME).isEmpty())
            assertEquals("e", repo.search("故障", null).single().uuid)
            repo.update(repo.findByUuid("b")!!.copy(budgetExcluded = false))
            assertEquals("a", repo.search("已排除", TYPE_EXPENSE).single().uuid)
        }
    }

    @Test
    fun excludedExpenseStillCountsOnceUnlessRefundedOrDeleted() {
        LedgerDb(context).use { db ->
            val repo = LedgerRepo(db)
            val json = expense.copy(budgetExcluded = true).toJson()
            repo.mergeRemote(listOf(json.toTx()))
            json.remove("budget_excluded")
            assertFalse(json.toTx().budgetExcluded)
            repo.insert(expense.copy(uuid = "b", amountCents = 100))
            repo.insert(expense.copy(uuid = "c", type = TYPE_INCOME, budgetExcluded = true))
            assertFalse(repo.findByUuid("c")!!.budgetExcluded)
            val excluded = repo.listBudgetExcluded("2026-01").single()
            assertTrue(repo.listBudgetExcluded("2026-02").isEmpty())
            assertEquals(Totals(900, 800), repo.totals("2026-01"))
            assertEquals(-100L, repo.carryover("2026-02"))
            assertEquals(CatStat("餐饮", 900, 2), repo.categoryStats("2026-01", TYPE_EXPENSE).single())
            repo.update(excluded.copy(refunded = true))
            assertTrue(repo.listBudgetExcluded("2026-01").isEmpty())
            assertEquals(100L, repo.totals(null).expenseCents)
            repo.update(repo.findByUuid("a")!!.copy(refunded = false))
            assertEquals("a", repo.listBudgetExcluded("2026-01").single().uuid)
            repo.delete(excluded.id)
            assertTrue(repo.listBudgetExcluded("2026-01").isEmpty())
        }
    }

    @Test
    fun markAndUndo() {
        LedgerDb(context).use { db ->
            val repo = LedgerRepo(db)
            val id = repo.insert(expense)
            repo.insert(expense.copy(uuid = "b", amountCents = 100))
            repo.insert(expense.copy(uuid = "c", type = TYPE_INCOME, amountCents = 500))
            val original = expense.copy(id = id)
            repo.update(original.copy(refunded = true))
            assertEquals(3, repo.listMonth("2026-01").size)
            assertEquals(800L, repo.search("餐饮", TYPE_EXPENSE).single { it.refunded }.amountCents)
            assertEquals(Totals(100, 500), repo.totals("2026-01"))
            assertEquals(400L, repo.carryover("2026-02"))
            assertEquals(CatStat("餐饮", 100, 1), repo.categoryStats(null, TYPE_EXPENSE).single())
            assertEquals("b", repo.listCategoryMonth("2026-01", TYPE_EXPENSE, "餐饮").single().uuid)
            repo.update(original)
            assertEquals(Totals(900, 500), repo.totals(null))
        }
    }

    @Test
    fun syncAndLegacyData() {
        LedgerDb(context).use { db ->
            val repo = LedgerRepo(db)
            val json = expense.copy(refunded = true).toJson()
            repo.mergeRemote(listOf(json.toTx()))
            assertTrue(repo.findByUuid("a")!!.refunded)
            json.remove("refunded")
            repo.mergeRemote(listOf(json.toTx().copy(updatedAt = 1)))
            assertFalse(repo.findByUuid("a")!!.refunded)
        }
    }

    @Test
    fun upgradeKeepsHistoricalExpense() {
        context.openOrCreateDatabase(LedgerDb.DB_NAME, 0, null).use { db ->
            db.execSQL("CREATE TABLE tx (type INTEGER, amount INTEGER, deleted INTEGER)")
            db.execSQL("INSERT INTO tx VALUES (0, 800, 0)")
            db.version = 2
        }
        LedgerDb(context).use { db ->
            assertEquals(Totals(800, 0), LedgerRepo(db).totals(null))
        }
    }
}
