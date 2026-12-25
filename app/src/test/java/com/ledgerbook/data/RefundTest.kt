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
