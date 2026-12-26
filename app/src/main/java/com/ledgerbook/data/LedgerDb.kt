package com.ledgerbook.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ledgerbook.model.TYPE_EXPENSE
import com.ledgerbook.model.TYPE_INCOME
import com.ledgerbook.model.Tx
import java.util.UUID

class LedgerDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE tx (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uuid TEXT NOT NULL,
                type INTEGER NOT NULL,
                amount INTEGER NOT NULL,
                category TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                day TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0,
                dirty INTEGER NOT NULL DEFAULT 1,
                refunded INTEGER NOT NULL DEFAULT 0,
                budget_excluded INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_tx_uuid ON tx(uuid)")
        db.execSQL("CREATE INDEX idx_tx_day ON tx(day)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // 老版本只有本地账本，升级时补上同步所需的列，并让所有旧数据都标记待上传
            db.execSQL("ALTER TABLE tx ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE tx ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE tx ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE tx ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_tx_uuid ON tx(uuid)")

            val rows = mutableListOf<Pair<Long, Long>>()
            db.rawQuery("SELECT id, created_at FROM tx", null).use { c ->
                while (c.moveToNext()) rows.add(c.getLong(0) to c.getLong(1))
            }
            rows.forEach { (id, createdAt) ->
                val cv = ContentValues().apply {
                    put("uuid", UUID.randomUUID().toString())
                    put("updated_at", createdAt)
                    put("dirty", 1)
                }
                db.update("tx", cv, "id=?", arrayOf(id.toString()))
            }
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE tx ADD COLUMN refunded INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE tx ADD COLUMN budget_excluded INTEGER NOT NULL DEFAULT 0")
        }
    }

    companion object {
        const val DB_NAME = "ledger.db"
        const val DB_VERSION = 4
    }
}

/** 分类统计：某分类在这段时间的合计与笔数。 */
data class CatStat(val category: String, val sumCents: Long, val count: Int)

/** 某个月（或全部）的支出/收入合计。 */
data class Totals(val expenseCents: Long, val incomeCents: Long) {
    val balanceCents: Long get() = incomeCents - expenseCents
}

private const val EXCLUDED_EXPENSE = "refunded = 0 AND type = $TYPE_EXPENSE AND budget_excluded = 1"

class LedgerRepo(private val helper: LedgerDb) {

    fun insert(tx: Tx): Long {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("uuid", tx.newUuid())
            put("type", tx.type)
            put("refunded", tx.refunded && !tx.isIncome)
            put("budget_excluded", tx.budgetExcluded && !tx.isIncome)
            put("amount", tx.amountCents)
            put("category", tx.category)
            put("note", tx.note)
            put("day", tx.day)
            put("created_at", if (tx.createdAt > 0) tx.createdAt else now)
            put("updated_at", now)
            put("deleted", 0)
            put("dirty", 1)
        }
        return helper.writableDatabase.insert("tx", null, cv)
    }

    fun update(tx: Tx) {
        val cv = ContentValues().apply {
            put("type", tx.type)
            put("refunded", tx.refunded && !tx.isIncome)
            put("budget_excluded", tx.budgetExcluded && !tx.isIncome)
            put("amount", tx.amountCents)
            put("category", tx.category)
            put("note", tx.note)
            put("day", tx.day)
            put("updated_at", System.currentTimeMillis())
            put("dirty", 1)
        }
        helper.writableDatabase.update("tx", cv, "id=?", arrayOf(tx.id.toString()))
    }

    /** 软删除：保留墓碑，交给同步把删除同步到云端。 */
    fun delete(id: Long) {
        val cv = ContentValues().apply {
            put("deleted", 1)
            put("updated_at", System.currentTimeMillis())
            put("dirty", 1)
        }
        helper.writableDatabase.update("tx", cv, "id=?", arrayOf(id.toString()))
    }

    /** monthPrefix 形如 2026-11 */
    fun listMonth(monthPrefix: String): List<Tx> =
        queryRows("deleted = 0 AND day LIKE ?", arrayOf("$monthPrefix%"))

    fun listBudgetExcluded(monthPrefix: String): List<Tx> =
        queryRows(
            "deleted = 0 AND $EXCLUDED_EXPENSE AND day LIKE ?",
            arrayOf("$monthPrefix%")
        )

    /** 某个月里某个分类的全部账目（统计页点分类用）。 */
    fun listCategoryMonth(monthPrefix: String, type: Int, category: String): List<Tx> =
        queryRows(
            "deleted = 0 AND refunded = 0 AND type = ? AND category = ? AND day LIKE ?",
            arrayOf(type.toString(), category, "$monthPrefix%")
        )

    /** query 为空时按类型过滤；type 为 null 时不过滤类型。 */
    fun search(query: String, type: Int?): List<Tx> {
        val conditions = mutableListOf("deleted = 0")
        val args = mutableListOf<String>()
        val keyword = query.trim()
        if (keyword == "已排除") {
            conditions.add(EXCLUDED_EXPENSE)
        } else if (keyword.isNotEmpty()) {
            conditions.add("(note LIKE ? OR category LIKE ?)")
            args.add("%$keyword%")
            args.add("%$keyword%")
        }
        if (type != null) {
            conditions.add("type = ?")
            args.add(type.toString())
        }
        return queryRows(
            conditions.joinToString(" AND "),
            if (args.isEmpty()) null else args.toTypedArray()
        )
    }

    fun totals(monthPrefix: String?): Totals {
        var expense = 0L
        var income = 0L
        val args: Array<String>? = monthPrefix?.let { arrayOf("$it%") }
        val where: String = if (monthPrefix != null) "deleted = 0 AND day LIKE ?" else "deleted = 0"
        val sql = buildString {
            append("SELECT type, SUM(amount) AS s FROM tx WHERE refunded = 0 AND ").append(where)
            append(" GROUP BY type")
        }
        helper.readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val type = c.getInt(0)
                val sum = c.getLong(1)
                if (type == TYPE_INCOME) income = sum else expense = sum
            }
        }
        return Totals(expense, income)
    }

    /**
     * 该月之前的累计结余（分），即账单页的「上月结余」。
     * 只累加真实账目里 day 早于本月 1 号的部分，之前各月不再重复结转，避免重复计算。
     */
    fun carryover(monthPrefix: String): Long {
        var expense = 0L
        var income = 0L
        val sql = "SELECT type, SUM(amount) AS s FROM tx WHERE refunded = 0 AND deleted = 0 AND day < ? GROUP BY type"
        helper.readableDatabase.rawQuery(sql, arrayOf("$monthPrefix-01")).use { c ->
            while (c.moveToNext()) {
                val type = c.getInt(0)
                val sum = c.getLong(1)
                if (type == TYPE_INCOME) income = sum else expense = sum
            }
        }
        return income - expense
    }

    fun categoryStats(monthPrefix: String?, type: Int): List<CatStat> {
        val args: Array<String>
        val where: String
        if (monthPrefix != null) {
            where = "deleted = 0 AND type = ? AND day LIKE ?"
            args = arrayOf(type.toString(), "$monthPrefix%")
        } else {
            where = "deleted = 0 AND type = ?"
            args = arrayOf(type.toString())
        }
        val sql = "SELECT category, SUM(amount) AS s, COUNT(*) AS n FROM tx WHERE refunded = 0 AND $where " +
            "GROUP BY category ORDER BY s DESC"
        val out = mutableListOf<CatStat>()
        helper.readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(CatStat(c.getString(0), c.getLong(1), c.getInt(2)))
            }
        }
        return out
    }

    fun count(): Int {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM tx WHERE deleted = 0", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /** 全部未删除的账目，按日期升序（导出 CSV 用）。 */
    fun all(): List<Tx> = queryRows("deleted = 0", null).sortedBy { it.day }

    /** 全部行，含墓碑（WebDAV 整库快照要带上删除记录，别端才知道哪笔被删了）。 */
    fun allRows(): List<Tx> = queryRows(null, null)

    /** 某分类上一次记的金额（分），记账页做「上次」提示用。 */
    fun lastAmount(type: Int, category: String): Long? {
        helper.readableDatabase.rawQuery(
            "SELECT amount FROM tx WHERE deleted = 0 AND type = ? AND category = ? " +
                "ORDER BY day DESC, id DESC LIMIT 1",
            arrayOf(type.toString(), category)
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else null
        }
    }

    /** 有本地改动待上传的行（含墓碑）。 */
    fun dirtyRows(): List<Tx> = queryRows("dirty = 1", null)

    fun dirtyCount(): Int {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM tx WHERE dirty = 1", null)
            .use { c -> return if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun markClean(id: Long) {
        val cv = ContentValues().apply { put("dirty", 0) }
        helper.writableDatabase.update("tx", cv, "id=?", arrayOf(id.toString()))
    }

    /**
     * 把云端拉到的行合并进本地：本地没有就插入（dirty=0）；
     * 云端更新更晚就覆盖本地；本地有未上传改动时保留本地，等下次上传覆盖云端。
     */
    fun mergeRemote(remote: List<Tx>) {
        val db = helper.writableDatabase
        remote.forEach { r ->
            val local = findByUuid(r.uuid)
            when (decideRemoteMerge(local, r)) {
                MergeAction.INSERT -> {
                    val cv = ContentValues().apply {
                        put("uuid", r.uuid)
                        put("type", r.type)
                        put("refunded", r.refunded && !r.isIncome)
                        put("budget_excluded", r.budgetExcluded && !r.isIncome)
                        put("amount", r.amountCents)
                        put("category", r.category)
                        put("note", r.note)
                        put("day", r.day)
                        put("created_at", r.createdAt)
                        put("updated_at", r.updatedAt)
                        put("deleted", r.deleted)
                        put("dirty", 0)
                    }
                    db.insert("tx", null, cv)
                }
                MergeAction.UPDATE -> {
                    val cv = ContentValues().apply {
                        put("type", r.type)
                        put("refunded", r.refunded && !r.isIncome)
                        put("budget_excluded", r.budgetExcluded && !r.isIncome)
                        put("amount", r.amountCents)
                        put("category", r.category)
                        put("note", r.note)
                        put("day", r.day)
                        put("created_at", r.createdAt)
                        put("updated_at", r.updatedAt)
                        put("deleted", r.deleted)
                    }
                    db.update("tx", cv, "uuid=?", arrayOf(r.uuid))
                }
                MergeAction.SKIP -> Unit
            }
        }
    }

    fun findByUuid(uuid: String): Tx? {
        if (uuid.isEmpty()) return null
        helper.readableDatabase.query(
            "tx", null, "uuid=?", arrayOf(uuid), null, null, null, "1"
        ).use { c -> return if (c.moveToFirst()) c.toTx() else null }
    }

    private fun queryRows(where: String?, args: Array<String>?): List<Tx> {
        val out = mutableListOf<Tx>()
        val cursor: Cursor = helper.readableDatabase.query(
            "tx", null, where, args, null, null, "day DESC, id DESC", null
        )
        cursor.use { c ->
            while (c.moveToNext()) out.add(c.toTx())
        }
        return out
    }

    private fun Cursor.toTx(): Tx = Tx(
        id = getLong(getColumnIndexOrThrow("id")),
        uuid = getString(getColumnIndexOrThrow("uuid")) ?: "",
        type = getInt(getColumnIndexOrThrow("type")),
        amountCents = getLong(getColumnIndexOrThrow("amount")),
        category = getString(getColumnIndexOrThrow("category")),
        note = getString(getColumnIndexOrThrow("note")),
        day = getString(getColumnIndexOrThrow("day")),
        createdAt = getLong(getColumnIndexOrThrow("created_at")),
        updatedAt = getLong(getColumnIndexOrThrow("updated_at")),
        deleted = getInt(getColumnIndexOrThrow("deleted")),
        dirty = getInt(getColumnIndexOrThrow("dirty")),
        refunded = getInt(getColumnIndexOrThrow("refunded")) != 0,
        budgetExcluded = getInt(getColumnIndexOrThrow("budget_excluded")) != 0
    )
}
