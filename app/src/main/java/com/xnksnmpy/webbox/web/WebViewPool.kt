package com.xnksnmpy.webbox.web

import android.webkit.WebView

/**
 * keepAlive 站点的 WebView 暂存池：切走时 onPause 不销毁，
 * 切回来直接复用，滚动位置 / 表单内容 / 页面状态原样（走什么样来什么样）。
 * 进程被杀或内存紧张时池会被清空，退化为"恢复上次地址"路径。
 */
object WebViewPool {

    private const val MAX = 8
    private val pool = LinkedHashMap<String, WebView>()

    /** 取出并移除（复用前调用 onResume） */
    fun take(siteId: String): WebView? = pool.remove(siteId)

    /** 暂存（同站点重复暂存时销毁旧的；超过容量淘汰最旧的） */
    fun put(siteId: String, webView: WebView) {
        pool.remove(siteId)?.destroy()
        pool[siteId] = webView
        while (pool.size > MAX) {
            val it = pool.entries.iterator()
            val eldest = it.next()
            it.remove()
            eldest.value.destroy()
        }
    }

    /** 站点被删除 / 配置变更时作废暂存页面 */
    fun destroy(siteId: String) {
        pool.remove(siteId)?.destroy()
    }

    /** 内存紧张：全部释放，下次打开按 lastUrl 恢复 */
    fun destroyAll() {
        pool.values.toList().forEach { it.destroy() }
        pool.clear()
    }
}
