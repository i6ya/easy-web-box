package com.xnksnmpy.webbox.data

import android.net.Uri
import org.json.JSONArray
import java.io.File

/**
 * 站点列表持久化：单个 JSON 文件（filesDir/sites.json），量级小，直接同步读写。
 */
class SiteStore(private val file: File) {

    fun load(): List<Site> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Site(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    url = o.getString("url"),
                    lastUrl = o.optString("lastUrl").takeIf { it.isNotEmpty() },
                    desktopUa = o.optBoolean("desktopUa"),
                    keepAlive = o.optBoolean("keepAlive"),
                    hideUrl = o.optBoolean("hideUrl"),
                    createdAt = o.optLong("createdAt"),
                )
            } // 数组顺序即展示顺序（支持拖动排序）
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(sites: List<Site>) {
        val arr = JSONArray()
        sites.forEach { s ->
            arr.put(
                org.json.JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("url", s.url)
                    .put("lastUrl", s.lastUrl.orEmpty())
                    .put("desktopUa", s.desktopUa)
                    .put("keepAlive", s.keepAlive)
                    .put("hideUrl", s.hideUrl)
                    .put("createdAt", s.createdAt)
            )
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString(2))
        tmp.renameTo(file).let { ok -> if (!ok) { file.writeText(arr.toString(2)); tmp.delete() } }
    }

    fun add(site: Site) = save(load() + site)

    fun update(site: Site): Unit {
        save(load().map { if (it.id == site.id) site else it })
    }

    fun delete(siteId: String) = save(load().filterNot { it.id == siteId })

    fun findById(siteId: String): Site? = load().firstOrNull { it.id == siteId }

    /** 浏览页退出时记录当前位置，重开恢复 */
    fun updateLastUrl(siteId: String, url: String?) {
        if (url.isNullOrBlank()) return
        load().firstOrNull { it.id == siteId }?.let { update(it.copy(lastUrl = url)) }
    }

    companion object {
        /** 宽松的网址规整：补 https 前缀，必须有含点号的域名；不合法返回 null */
        fun normalizeUrl(raw: String): String? {
            if (raw.isEmpty()) return null
            val url = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
            val uri = Uri.parse(url)
            val host = uri.host ?: return null
            return if (host.contains('.')) url else null
        }
    }
}
