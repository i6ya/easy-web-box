package com.xnksnmpy.webbox.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 站点图标缓存：按 siteId 存 filesDir/icons/<id>.png，内存里再做一层 Map。
 * 抓取失败时 UI 回退到首字母色块。
 */
object IconCache {

    private val mem = HashMap<String, Bitmap>()
    private val main = Handler(Looper.getMainLooper())

    fun iconFile(context: Context, siteId: String): File =
        File(File(context.applicationContext.filesDir, "icons"), "$siteId.png")

    fun evict(siteId: String) {
        mem.remove(siteId)
    }

    fun load(context: Context, siteId: String): Bitmap? {
        mem[siteId]?.let { return it }
        val f = iconFile(context, siteId)
        if (!f.exists()) return null
        return BitmapFactory.decodeFile(f.absolutePath)?.also { mem[siteId] = it }
    }

    /** 已缓存则跳过；否则后台线程抓站点 favicon，成功后回调（主线程） */
    fun fetchIfNeeded(context: Context, site: Site, onDone: () -> Unit) {
        if (iconFile(context, site.id).exists()) return
        val appCtx = context.applicationContext
        Thread {
            val uri = Uri.parse(site.url)
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return@Thread
            // 两个候选：苹果触摸图标（通常更清晰）、经典 favicon
            for (path in arrayOf("/apple-touch-icon.png", "/favicon.ico")) {
                try {
                    val conn = URL("$scheme://$host$path").openConnection() as HttpURLConnection
                    try {
                        conn.connectTimeout = 5000
                        conn.readTimeout = 5000
                        conn.instanceFollowRedirects = true
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) WebBox/1.0")
                        if (conn.responseCode == 200) {
                            val bmp = BitmapFactory.decodeStream(conn.inputStream)
                            if (bmp != null) {
                                val out = if (maxOf(bmp.width, bmp.height) > 128) {
                                    val ratio = 128f / maxOf(bmp.width, bmp.height)
                                    Bitmap.createScaledBitmap(
                                        bmp,
                                        (bmp.width * ratio).toInt().coerceAtLeast(1),
                                        (bmp.height * ratio).toInt().coerceAtLeast(1),
                                        true
                                    )
                                } else bmp
                                val f = iconFile(appCtx, site.id)
                                f.parentFile?.mkdirs()
                                FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                                mem[site.id] = out
                                main.post { onDone() }
                                return@Thread
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (_: Exception) {
                }
            }
        }.start()
    }
}
