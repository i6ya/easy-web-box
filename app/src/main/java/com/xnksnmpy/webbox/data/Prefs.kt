package com.xnksnmpy.webbox.data

import android.content.Context

/** 轻量键值存储（SharedPreferences） */
object Prefs {

    private const val FILE = "webbox"
    private const val KEY_LAST_SITE = "lastSiteId"
    private const val KEY_AUTO_REFRESH = "autoRefresh"

    /** 上次停留的站点 id；空串表示当前不在浏览页 */
    fun lastSiteId(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SITE, "").orEmpty()

    fun setLastSiteId(context: Context, id: String?) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_SITE, id.orEmpty()).apply()
    }

    /** 自动刷新：切回已打开站点 / APP 回前台时自动 reload（默认关，切回来保持原样） */
    fun autoRefresh(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_REFRESH, false)

    fun setAutoRefresh(context: Context, value: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_REFRESH, value).apply()
    }
}
