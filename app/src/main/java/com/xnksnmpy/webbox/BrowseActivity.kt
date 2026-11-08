package com.xnksnmpy.webbox

import android.content.Intent
import android.graphics.Point
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.xnksnmpy.webbox.data.IconCache
import com.xnksnmpy.webbox.data.Prefs
import com.xnksnmpy.webbox.data.Site
import com.xnksnmpy.webbox.data.SiteStore
import com.xnksnmpy.webbox.databinding.ActivityBrowseBinding
import com.xnksnmpy.webbox.web.WebProfileManager
import com.xnksnmpy.webbox.web.WebViewFactory
import com.xnksnmpy.webbox.web.WebViewPool
import com.xnksnmpy.webbox.web.WebViewState
import java.io.File

/** 浏览页：单站点独立会话容器 */
class BrowseActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBrowseBinding
    private lateinit var store: SiteStore
    private var site: Site? = null
    private var webView: WebView? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingScroll: Point? = null
    private var waitingRestoredLoad = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = filePathCallback
            filePathCallback = null
            callback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SiteStore(File(filesDir, "sites.json"))
        site = store.findById(intent.getStringExtra(EXTRA_SITE_ID).orEmpty())
        if (site == null) {
            finish()
            return
        }
        binding = ActivityBrowseBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()

        val s = site!!
        binding.textTitle.text = s.name

        // keepAlive 站点优先复用池中 WebView（页面状态原样保留），否则新建并绑定专属 Profile
        val (wv, fromPool) = obtainWebView(s)
        webView = wv
        binding.webContainer.addView(
            wv,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        // 客户端与下载监听必须重新绑定到当前 Activity（池内复用时旧引用已失效）
        wv.webViewClient = WebViewClientImpl()
        wv.webChromeClient = ChromeClientImpl()
        val profile = WebProfileManager.profileFor(s.id)
        WebViewFactory.attachDownloadListener(
            this, wv, profile?.cookieManager ?: CookieManager.getInstance()
        )

        // 主页 = 回到站点选择页；网页内后退交给系统左滑手势
        binding.btnHome.setOnClickListener { finish() }
        binding.btnRefresh.setOnClickListener { hideError(); webView?.reload() }
        binding.btnRetry.setOnClickListener { hideError(); webView?.reload() }

        onBackPressedDispatcher.addCallback(this) {
            webView?.let { if (it.canGoBack()) it.goBack() else finish() } ?: finish()
        }

        // 池里取回的页面原样继续用；新建的优先恢复落盘的浏览状态（历史栈+滚动位置），
        // 没有则恢复上次地址，再没有则打开站点首页
        if (fromPool) {
            binding.textUrl.text = wv.url.orEmpty()
        } else {
            val state = WebViewState.restore(this, s.id, wv)
            if (state.hasHistory) {
                // Chromium 恢复历史栈后应自动加载当前条目；留兜底：迟迟没动静就按 lastUrl 打开
                pendingScroll = Point(state.scrollX, state.scrollY)
                waitingRestoredLoad = true
                mainHandler.postDelayed(safetyLoad, 1500)
            } else {
                wv.loadUrl(s.lastUrl?.takeIf { it.isNotBlank() } ?: s.url)
            }
        }
    }

    /** 历史栈恢复后万一没自动开页的兜底 */
    private val safetyLoad = Runnable {
        val wv = webView ?: return@Runnable
        if (waitingRestoredLoad) {
            waitingRestoredLoad = false
            val fallback = site?.lastUrl?.takeIf { it.isNotBlank() } ?: site?.url ?: return@Runnable
            wv.loadUrl(fallback)
        }
    }

    /** keepAlive 站点优先从池中取 WebView，取不到（或未开启）才新建 */
    private fun obtainWebView(s: Site): Pair<WebView, Boolean> {
        if (s.keepAlive) {
            WebViewPool.take(s.id)?.let { pooled ->
                pooled.onResume()
                return pooled to true
            }
        }
        return WebViewFactory.create(this, s, WebProfileManager.profileFor(s.id)) to false
    }

    /** targetSdk 35 强制 edge-to-edge：按系统栏 insets 内收，避免状态栏/导航栏遮挡内容 */
    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private inner class WebViewClientImpl : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            val scheme = uri.scheme?.lowercase()
            return if (scheme == "http" || scheme == "https") {
                false // 站内跳转留在容器里
            } else {
                // tel: / mailto: / 微信支付宝唤起等交给系统
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: Exception) {
                }
                true
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            binding.textUrl.text = url
            binding.errorView.visibility = View.GONE
            if (waitingRestoredLoad) {
                waitingRestoredLoad = false
                mainHandler.removeCallbacks(safetyLoad)
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            // 恢复离开时的滚动位置
            pendingScroll?.let {
                view.post { view.scrollTo(it.x, it.y) }
                pendingScroll = null
            }
            site?.let { IconCache.fetchIfNeeded(this@BrowseActivity, it) {} }
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: android.webkit.WebResourceError,
        ) {
            if (request.isForMainFrame) {
                showError(error.description?.toString() ?: getString(R.string.error_generic))
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            binding.textUrl.text = url
        }
    }

    private inner class ChromeClientImpl : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (newProgress >= 100) {
                binding.progress.visibility = View.GONE
            } else {
                binding.progress.visibility = View.VISIBLE
                binding.progress.progress = newProgress
            }
        }

        // 网页文件上传（<input type=file>）
        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = callback
            return try {
                fileChooserLauncher.launch(params.createIntent())
                true
            } catch (e: Exception) {
                filePathCallback = null
                false
            }
        }

        // 定位权限默认拒绝，保持"单纯访问网页"的克制
        override fun onGeolocationPermissionsShowPrompt(
            origin: String,
            callback: GeolocationPermissions.Callback,
        ) {
            callback.invoke(origin, false, false)
        }
    }

    private fun showError(message: String) {
        binding.errorText.text = message
        binding.errorView.visibility = View.VISIBLE
    }

    private fun hideError() {
        binding.errorView.visibility = View.GONE
    }

    override fun onResume() {
        super.onResume()
        // 记录"最后停留的站点"：APP 关掉再打开直接进到这里
        site?.id?.let { Prefs.setLastSiteId(this, it) }
    }

    override fun onPause() {
        super.onPause()
        // 记录当前页面地址 + 浏览状态（历史栈/滚动位置）落盘，重开 APP 恢复
        site?.id?.let { id ->
            store.updateLastUrl(id, webView?.url)
            webView?.let { WebViewState.save(this, id, it) }
        }
    }

    override fun onDestroy() {
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            val s = site
            // 保留页面模式：清掉对已销毁 Activity 的回调引用后暂存进池，切回来不刷新
            if (isFinishing && s != null && s.keepAlive) {
                wv.webViewClient = WebViewClient()
                wv.webChromeClient = WebChromeClient()
                wv.onPause()
                WebViewPool.put(s.id, wv)
            } else {
                wv.destroy()
            }
        }
        webView = null
        filePathCallback = null
        mainHandler.removeCallbacks(safetyLoad)
        // 已离开浏览页：清除"最后停留站点"标记，避免下次冷启动被自动拉回
        if (isFinishing) Prefs.setLastSiteId(this, null)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SITE_ID = "site_id"
    }
}
