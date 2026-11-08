package com.xnksnmpy.webbox.web

import android.content.Context
import android.os.Bundle
import android.os.Parcel
import android.webkit.WebView
import java.io.File

/**
 * 站点浏览状态落盘：后退/前进历史栈 + 滚动位置。
 * 进程被杀后重开 APP，站点恢复到离开时的页面与历史（页面本身会重新加载，进程级 DOM 无法跨进程存活）。
 */
object WebViewState {

    data class Restored(val hasHistory: Boolean, val scrollX: Int, val scrollY: Int)

    private const val KEY_X = "wb_scroll_x"
    private const val KEY_Y = "wb_scroll_y"

    private fun file(context: Context, siteId: String): File =
        File(File(context.applicationContext.filesDir, "webstate"), "$siteId.bin")

    /** 离开页面时保存：历史栈 + 当前滚动位置 */
    fun save(context: Context, siteId: String, webView: WebView) {
        try {
            val bundle = Bundle()
            val list = webView.saveState(bundle)
            if (list == null || list.getSize() == 0) return
            bundle.putInt(KEY_X, webView.scrollX)
            bundle.putInt(KEY_Y, webView.scrollY)
            val parcel = Parcel.obtain()
            try {
                bundle.writeToParcel(parcel, 0)
                val bytes = parcel.marshall()
                val f = file(context, siteId)
                f.parentFile?.mkdirs()
                f.writeBytes(bytes)
            } finally {
                parcel.recycle()
            }
        } catch (_: Exception) {
        }
    }

    /** 进站时恢复历史栈到新建的 WebView；返回是否恢复成功及滚动位置 */
    fun restore(context: Context, siteId: String, webView: WebView): Restored {
        return try {
            val f = file(context, siteId)
            if (!f.exists()) return Restored(false, 0, 0)
            val bytes = f.readBytes()
            val parcel = Parcel.obtain()
            val bundle: Bundle
            try {
                parcel.unmarshall(bytes, 0, bytes.size)
                parcel.setDataPosition(0)
                bundle = Bundle.CREATOR.createFromParcel(parcel)
            } finally {
                parcel.recycle()
            }
            webView.restoreState(bundle)
            val has = webView.copyBackForwardList().getSize() > 0
            Restored(has, bundle.getInt(KEY_X, 0), bundle.getInt(KEY_Y, 0))
        } catch (_: Exception) {
            Restored(false, 0, 0)
        }
    }

    fun clear(context: Context, siteId: String) {
        try {
            file(context, siteId).delete()
        } catch (_: Exception) {
        }
    }
}
