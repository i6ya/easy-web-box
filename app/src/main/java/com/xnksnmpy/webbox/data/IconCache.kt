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
    private val fetching = HashSet<String>()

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

    /** 已缓存则跳过；否则后台线程抓站点图标并落盘，成功后回调（主线程） */
    fun fetchIfNeeded(context: Context, site: Site, onDone: () -> Unit) {
        if (iconFile(context, site.id).exists()) return
        synchronized(fetching) {
            if (!fetching.add(site.id)) return
        }
        val appCtx = context.applicationContext
        Thread {
            try {
                val uri = Uri.parse(site.url)
                val scheme = uri.scheme ?: "https"
                val host = uri.host ?: return@Thread
                val base = "$scheme://$host"
                // 优先从首页 HTML 里找声明的图标，再试苹果触摸图标和经典 favicon
                val candidates = LinkedHashSet<String>()
                htmlIconUrl(base).orEmpty().let { if (it.isNotEmpty()) candidates.add(it) }
                candidates.add("$base/apple-touch-icon.png")
                candidates.add("$base/favicon.ico")
                for (url in candidates) {
                    val bmp = download(url) ?: continue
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
            } catch (_: Exception) {
            } finally {
                synchronized(fetching) { fetching.remove(site.id) }
            }
        }.start()
    }

    private fun open(url: String): HttpURLConnection? =
        (URL(url).openConnection() as? HttpURLConnection)?.apply {
            connectTimeout = 5000
            readTimeout = 5000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) WebBox/1.0")
        }

    /** 抓站点首页，解析 <link rel="...icon..."> 的 href 并补全为绝对地址 */
    private fun htmlIconUrl(base: String): String? {
        return try {
            val conn = open(base) ?: return null
            try {
                if (conn.responseCode !in 200..399) return null
                val html = conn.inputStream.use { input ->
                    val buf = ByteArray(512 * 1024)
                    var n = 0
                    while (n < buf.size) {
                        val r = input.read(buf, n, buf.size - n)
                        if (r < 0) break
                        n += r
                    }
                    String(buf, 0, n, Charsets.UTF_8)
                }
                val links = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html)
                for (m in links) {
                    val tag = m.value
                    val rel = Regex("rel\\s*=\\s*[\"']?([^\"'>]+)", RegexOption.IGNORE_CASE)
                        .find(tag)?.groupValues?.get(1).orEmpty()
                    if (!rel.contains("icon", ignoreCase = true)) continue
                    val href = Regex("href\\s*=\\s*[\"']?([^\"'>\\s]+)", RegexOption.IGNORE_CASE)
                        .find(tag)?.groupValues?.get(1)?.replace("&amp;", "&") ?: continue
                    val abs = if (href.startsWith("//")) "https:$href"
                    else if (href.startsWith("http://") || href.startsWith("https://")) href
                    else URL(URL(base), href).toString()
                    if (abs.startsWith("http")) return abs
                }
                null
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun download(url: String): Bitmap? {
        return try {
            val conn = open(url) ?: return null
            try {
                if (conn.responseCode != 200) return null
                BitmapFactory.decodeStream(conn.inputStream)
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }
}
