package com.xnksnmpy.webbox.data

import android.content.Context

/** 轻量键值存储（SharedPreferences） */
object Prefs {

    private const val FILE = "webbox"
    private const val KEY_LAST_SITE = "lastSiteId"

    /** 上次停留的站点 id；空串表示当前不在浏览页 */
    fun lastSiteId(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SITE, "").orEmpty()

    fun setLastSiteId(context: Context, id: String?) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_SITE, id.orEmpty()).apply()
    }
}
