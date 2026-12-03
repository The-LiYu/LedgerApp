package com.ledgerbook.data

import android.content.Context

/** 月预算：只存一个数字（分），0 表示没设预算。 */
class BudgetStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("ledger_budget", Context.MODE_PRIVATE)

    fun monthly(): Long = prefs.getLong("monthly", 0L)

    fun setMonthly(cents: Long) {
        prefs.edit().putLong("monthly", if (cents < 0) 0L else cents).apply()
        SettingsSync.touch(app)
    }

    /** 云端同步用：直接写入，不碰修改时间（时间由 SettingsSync 统一管）。 */
    fun importRaw(cents: Long) {
        prefs.edit().putLong("monthly", if (cents < 0) 0L else cents).apply()
    }
}
