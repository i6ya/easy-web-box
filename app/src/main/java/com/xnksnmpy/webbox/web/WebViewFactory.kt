package com.xnksnmpy.webbox.web

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.Profile
import androidx.webkit.WebViewCompat
import com.xnksnmpy.webbox.R
import com.xnksnmpy.webbox.data.Site

/** 桌面版 Chrome UA（勾选"桌面模式"的站点使用） */
const val DESKTOP_UA: String =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

/**
 * 创建并配置绑定到站点 Profile 的 WebView。
 */
object WebViewFactory {

    @SuppressLint("SetJavaScriptEnabled")
    fun create(context: Context, site: Site, profile: Profile?): WebView {
        val webView = WebView(context)
        // 绑定站点专属 Profile，须在 WebView 加载任何内容之前调用
        if (profile != null) {
            WebViewCompat.setProfile(webView, profile.name)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // 页面缩放
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            // http 页面里的 https 资源放行，兼容老站
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // window.open / target=_blank 直接在当前 WebView 打开，扫码、OAuth 登录不丢
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = if (site.desktopUa) DESKTOP_UA else WebSettings.getDefaultUserAgent(context)
        }

        // Cookie：本站 + 第三方都允许（不少登录依赖第三方域跳转）
        val cookieManager = profile?.cookieManager ?: CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.isFocusableInTouchMode = true
        return webView
    }

    /**
     * 挂载下载处理。每次把 WebView 挂到页面时都要调用：
     * 池内复用的 WebView 携带的旧监听器持有已销毁的 Activity。
     */
    fun attachDownloadListener(context: Context, webView: WebView, cookieManager: CookieManager) {
        webView.setDownloadListener { url, ua, contentDisposition, mimeType, _ ->
            try {
                val req = DownloadManager.Request(Uri.parse(url)).apply {
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    addRequestHeader("User-Agent", ua)
                    cookieManager.getCookie(url)?.let { addRequestHeader("Cookie", it) }
                    setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS,
                        URLUtil.guessFileName(url, contentDisposition, mimeType)
                    )
                }
                (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                Toast.makeText(context, R.string.download_started, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                // 个别协议 DownloadManager 不支持，交给系统浏览器
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                    Toast.makeText(context, R.string.download_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
