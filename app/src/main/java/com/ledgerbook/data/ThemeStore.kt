package com.ledgerbook.data

import android.content.Context

/** 主题模式：浅色 / 深色 / 跟随系统。 */
enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun of(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

/** 主题偏好存 SharedPreferences（本机设置，不参与云端同步）。 */
class ThemeStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("ledger_theme", Context.MODE_PRIVATE)

    fun load(): ThemeMode = ThemeMode.of(prefs.getString(KEY_MODE, null))

    fun save(mode: ThemeMode) {
        prefs.edit().putString(KEY_MODE, mode.key).apply()
    }

    private companion object {
        const val KEY_MODE = "mode"
    }
}
