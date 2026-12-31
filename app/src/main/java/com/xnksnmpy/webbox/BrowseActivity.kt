package com.xnksnmpy.webbox

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.xnksnmpy.webbox.data.IconCache
import com.xnksnmpy.webbox.data.Prefs
import com.xnksnmpy.webbox.data.Site
import com.xnksnmpy.webbox.data.SiteStore
import com.xnksnmpy.webbox.databinding.ActivityBrowseBinding
import com.xnksnmpy.webbox.ui.SiteDrawerAdapter
import com.xnksnmpy.webbox.web.WebProfileManager
import com.xnksnmpy.webbox.web.WebViewFactory
import com.xnksnmpy.webbox.web.WebViewPool
import com.xnksnmpy.webbox.web.WebViewState
import java.io.File
import java.util.UUID

/**
 * 浏览页：APP 的唯一页面。多站点同时在线的独立会话容器（各自 Profile 会话），
 * 左侧抽屉承担全部站点管理：切换 / 搜索 / 排序 / 编辑 / 删除 / 新增 / 设置。
 * 未打开任何站点时右侧显示引导空态。
 */
class BrowseActivity : AppCompatActivity() {

    /** 一个已打开的站点页面：独立 WebView + 恢复/错误状态 */
    private class Tab(
        var site: Site,
        val web: WebView,
    ) {
        var pendingScroll: Point? = null
        var waitingRestoredLoad = false
        var safety: Runnable? = null
        var pageLoaded = false
        var errorMsg: String? = null
    }

    private lateinit var binding: ActivityBrowseBinding
    private lateinit var store: SiteStore
    private lateinit var drawerAdapter: SiteDrawerAdapter
    private lateinit var drawerTouchHelper: ItemTouchHelper
    private var site: Site? = null
    private var currentTab: Tab? = null
    private val tabs = LinkedHashMap<String, Tab>()   // siteId -> 已打开页面（迭代序≈最近显示序）
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pausedAt = 0L   // 上次退到后台的时刻，自动刷新用（0 = 不是从后台回来）

    /** 扫码后要把网址填回哪个编辑弹窗；null 表示走「添加网站」弹窗 */
    private var scanForEdit: Site? = null

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        val target = scanForEdit
        scanForEdit = null
        val text = result.contents?.trim().orEmpty()
        if (text.isEmpty()) return@registerForActivityResult
        val url = SiteStore.normalizeUrl(text)
        if (url == null) {
            Toast.makeText(this, R.string.scan_invalid, Toast.LENGTH_SHORT).show()
        } else if (target != null) {
            showEditDialog(target, prefillUrl = url)
        } else {
            showAddSiteDialog(prefillUrl = url)
        }
    }

    /** 打开竖屏扫码页；识别结果回来后填回对应的编辑弹窗 */
    private fun launchScan(target: Site?) {
        scanForEdit = target
        val options = ScanOptions()
            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt(getString(R.string.scan_prompt))
            .setBeepEnabled(false)
            .setOrientationLocked(true)
        scanLauncher.launch(options)
    }

    private val settingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            // 设置页清除了缓存 / Cookie：刷新当前页，让新的会话状态立即生效
            if (result.resultCode == RESULT_OK) reloadCurrent()
        }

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
        binding = ActivityBrowseBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()
        setupDrawer()
        maybeWarnProfileUnsupported()

        binding.btnRefresh.setOnClickListener { reloadCurrent() }
        binding.btnRetry.setOnClickListener { reloadCurrent() }
        binding.emptyView.setOnClickListener { openDrawer() }

        onBackPressedDispatcher.addCallback(this) {
            currentTab?.web?.let { if (it.canGoBack()) it.goBack() else finish() } ?: finish()
        }

        // 启动入口：显式指定的站点 → 上次停留的站点 → 空态
        val requested = intent.getStringExtra(EXTRA_SITE_ID)?.let { store.findById(it) }
        val start = requested
            ?: Prefs.lastSiteId(this).takeIf { it.isNotEmpty() }?.let { store.findById(it) }
        if (start == null) showEmpty() else showTab(openOrRestore(start))
    }

    // ---------- 多页面切换 ----------

    /** 把某个页面挂到容器上显示（原页面切走但状态保留；点谁切谁，不刷新）。
     *  返回是否真的发生了切换（点当前站点时为 false） */
    private fun showTab(tab: Tab): Boolean {
        binding.drawerLayout.closeDrawer(GravityCompat.START)
        val prev = currentTab
        if (prev === tab) return false

        prev?.let { stash(it) }
        currentTab = tab
        site = tab.site
        // LRU 触碰：移到末尾（迭代序变成按最近显示排序）
        tabs.remove(tab.site.id)
        tabs[tab.site.id] = tab

        binding.emptyView.visibility = View.GONE
        binding.btnRefresh.visibility = View.VISIBLE
        binding.webContainer.addView(
            tab.web,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        // 错误浮层须盖在网页上面
        binding.errorView.bringToFront()
        tab.web.onResume()
        tab.web.requestFocus()

        binding.textTitle.text = tab.site.name
        binding.textUrl.text = if (tab.site.hideUrl) "" else tab.web.url.orEmpty()
        binding.progress.visibility = View.GONE
        tab.errorMsg?.let { showError(it) } ?: hideError()
        // 页面加载完但切走时没来得及恢复的滚动位置，切回来补上
        if (tab.pageLoaded) {
            tab.pendingScroll?.let {
                tab.web.post { tab.web.scrollTo(it.x, it.y) }
                tab.pendingScroll = null
            }
        }
        Prefs.setLastSiteId(this, tab.site.id)
        evictIfNeeded()
        return true
    }

    /** 空态：还没有打开的站点，右侧显示引导 */
    private fun showEmpty() {
        binding.drawerLayout.closeDrawer(GravityCompat.START)
        currentTab?.let { stash(it) }   // 防御：确有余页先摘下来
        currentTab = null
        site = null
        binding.textTitle.text = getString(R.string.app_name)
        binding.textUrl.text = ""
        binding.progress.visibility = View.GONE
        binding.btnRefresh.visibility = View.GONE
        hideError()
        binding.emptyView.visibility = View.VISIBLE
        Prefs.setLastSiteId(this, null)
    }

    /** 切走页面：脱离容器并挂起（DOM/状态全保留，定时器暂停省电） */
    private fun stash(tab: Tab) {
        tab.web.onPause()
        tab.web.clearFocus()
        (tab.web.parent as? ViewGroup)?.removeView(tab.web)
    }

    /** 取已打开页面；其次复用上次会话暂存池里的 WebView；最后新建并恢复落盘状态 */
    private fun openOrRestore(s: Site): Tab {
        tabs[s.id]?.let { return it }
        WebViewPool.take(s.id)?.let { pooled ->
            val tab = Tab(s, pooled)
            tabs[s.id] = tab
            // 客户端与下载监听必须重新绑定到当前 Activity（池内复用时旧引用已失效）
            pooled.webViewClient = WebViewClientImpl()
            pooled.webChromeClient = ChromeClientImpl()
            val profile = WebProfileManager.profileFor(s.id)
            WebViewFactory.attachDownloadListener(
                this, pooled, profile?.cookieManager ?: CookieManager.getInstance()
            )
            return tab
        }
        return createTab(s)
    }

    /** 新建站点页面并绑定专属 Profile；优先恢复落盘的浏览状态（历史栈+滚动位置），
     *  没有则恢复上次地址，再没有则打开站点首页 */
    private fun createTab(s: Site): Tab {
        val profile = WebProfileManager.profileFor(s.id)
        val wv = WebViewFactory.create(this, s, profile)
        wv.webViewClient = WebViewClientImpl()
        wv.webChromeClient = ChromeClientImpl()
        WebViewFactory.attachDownloadListener(
            this, wv, profile?.cookieManager ?: CookieManager.getInstance()
        )
        val tab = Tab(s, wv)
        tabs[s.id] = tab

        val state = WebViewState.restore(this, s.id, wv)
        if (state.hasHistory) {
            // Chromium 恢复历史栈后应自动加载当前条目；留兜底：迟迟没动静就按 lastUrl 打开
            tab.pendingScroll = Point(state.scrollX, state.scrollY)
            tab.waitingRestoredLoad = true
            val safety = Runnable {
                if (tab.waitingRestoredLoad) {
                    tab.waitingRestoredLoad = false
                    wv.loadUrl(s.lastUrl?.takeIf { it.isNotBlank() } ?: s.url)
                }
            }
            tab.safety = safety
            mainHandler.postDelayed(safety, 1500)
        } else {
            wv.loadUrl(s.lastUrl?.takeIf { it.isNotBlank() } ?: s.url)
        }
        return tab
    }

    /** 会话内页面数超限：按最久未显示淘汰。先落盘状态；keepAlive 进全局池，其余销毁
     *  （销毁后退化为"恢复上次地址"路径） */
    private fun evictIfNeeded() {
        while (tabs.size > MAX_TABS) {
            val eldest = tabs.entries.first()
            if (eldest.value === currentTab) break
            tabs.remove(eldest.key)
            val tab = eldest.value
            tab.safety?.let { mainHandler.removeCallbacks(it) }
            tab.safety = null
            WebViewState.save(this, tab.site.id, tab.web)
            if (tab.site.keepAlive) {
                tab.web.webViewClient = WebViewClient()
                tab.web.webChromeClient = WebChromeClient()
                WebViewPool.put(tab.site.id, tab.web)
            } else {
                tab.web.destroy()
            }
        }
    }

    private fun reloadCurrent() {
        hideError()
        currentTab?.let { it.errorMsg = null; it.web.reload() }
    }

    private fun tabOf(view: WebView): Tab? = tabs.values.firstOrNull { it.web === view }

    // ---------- 左侧抽屉：站点管理（切换 / 搜索 / 排序 / 编辑 / 删除 / 新增 / 设置） ----------

    private fun setupDrawer() {
        drawerAdapter = SiteDrawerAdapter(::onDrawerSiteSelected, ::onDrawerStartDrag, ::showSiteMenu)
        binding.siteDrawer.layoutManager = LinearLayoutManager(this)
        binding.siteDrawer.adapter = drawerAdapter
        setupDrawerDrag()
        binding.btnMenu.setOnClickListener { openDrawer() }
        binding.titleBlock.setOnClickListener { openDrawer() }
        binding.drawerSearch.doAfterTextChanged { drawerAdapter.filter(it?.toString().orEmpty()) }
        binding.btnAddSite.setOnClickListener { showAddSiteDialog() }
        binding.btnScanSite.setOnClickListener { launchScan(null) }
        binding.btnSettings.setOnClickListener {
            settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun openDrawer() {
        refreshDrawer()
        binding.drawerSearch.setText("") // 每次打开重置过滤
        binding.drawerLayout.openDrawer(GravityCompat.START)
    }

    /** 长按卡片拖动排序，松手持久化新顺序 */
    private fun setupDrawerDrag() {
        drawerTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean {
                drawerAdapter.moveItem(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

            // 长按卡片 = 弹操作菜单，拖动只能从 ☰ 手柄触发
            override fun isLongPressDragEnabled(): Boolean = false

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    viewHolder?.itemView?.alpha = 0.85f
                }
                super.onSelectedChanged(viewHolder, actionState)
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.alpha = 1f
                if (!drawerAdapter.isFiltering) store.save(drawerAdapter.persistedOrder())
            }
        }).also { it.attachToRecyclerView(binding.siteDrawer) }
    }

    private fun onDrawerStartDrag(vh: RecyclerView.ViewHolder) {
        if (!drawerAdapter.isFiltering) drawerTouchHelper.startDrag(vh)
    }

    /** 站点操作菜单（点卡片右侧 ⋮ 或长按卡片）：编辑 / 清除缓存与 Cookie / 删除 */
    private fun showSiteMenu(target: Site) {
        MaterialAlertDialogBuilder(this)
            .setTitle(target.name)
            .setItems(
                arrayOf(
                    getString(R.string.menu_edit),
                    getString(R.string.menu_clear_data),
                    getString(R.string.menu_delete),
                )
            ) { _, which ->
                when (which) {
                    0 -> showEditDialog(target)
                    1 -> onClearSiteData(target)
                    2 -> onDrawerDelete(target)
                }
            }
            .show()
    }

    /** 只清除该站点的缓存与 Cookie（保留站点条目），正开着就清掉重开 */
    private fun onClearSiteData(target: Site) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.site_clear_confirm_title, target.name))
            .setMessage(R.string.site_clear_confirm_msg)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.menu_clear_data) { _, _ ->
                WebProfileManager.clearSiteData(this, target.id)
                WebViewPool.destroy(target.id)
                WebViewState.clear(this, target.id)
                if (closeTabForEdit(target.id)) showTab(openOrRestore(target))
                Toast.makeText(this, R.string.site_clear_done, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    /** 删除：与原首页删除一致的确认与数据清理，同时清理本页打开中的页面 */
    private fun onDrawerDelete(site: Site) {
        val view = layoutInflater.inflate(R.layout.dialog_delete_site, null)
        val checkWipe = view.findViewById<MaterialCheckBox>(R.id.checkWipe)
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.delete_confirm_title, site.name))
            .setView(view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                store.delete(site.id)
                WebViewPool.destroy(site.id)
                WebViewState.clear(this, site.id)
                if (checkWipe.isChecked) {
                    WebProfileManager.deleteProfile(site.id)
                    IconCache.iconFile(this, site.id).delete()
                    IconCache.evict(site.id)
                }
                closeTabIfOpen(site.id)
                refreshDrawer()
            }
            .show()
    }

    /** 删除的站点正开着：销毁其页面；若删的是当前页，切到最近的一个，没有就进空态 */
    private fun closeTabIfOpen(siteId: String) {
        val tab = tabs.remove(siteId) ?: return
        tab.safety?.let { mainHandler.removeCallbacks(it) }
        (tab.web.parent as? ViewGroup)?.removeView(tab.web)
        tab.web.destroy()
        if (currentTab === tab) {
            currentTab = null
            site = null
            val next = tabs.values.lastOrNull()
            if (next == null) showEmpty() else showTab(next)
        }
    }

    /** 编辑后按新配置作废正开着的页面；返回被关的是否是当前页 */
    private fun closeTabForEdit(siteId: String): Boolean {
        val tab = tabs.remove(siteId) ?: return false
        tab.safety?.let { mainHandler.removeCallbacks(it) }
        (tab.web.parent as? ViewGroup)?.removeView(tab.web)
        tab.web.destroy()
        val wasCurrent = tab === currentTab
        if (wasCurrent) {
            currentTab = null
            site = null
        }
        return wasCurrent
    }

    /** 抽屉底部新增站点；还没有打开任何页面时（首次使用）添加后直接打开 */
    private fun showAddSiteDialog(prefillUrl: String? = null) {
        val view = layoutInflater.inflate(R.layout.dialog_edit_site, null)
        val inputName = view.findViewById<TextInputEditText>(R.id.inputName)
        val inputUrl = view.findViewById<TextInputEditText>(R.id.inputUrl)
        val checkHideUrl = view.findViewById<MaterialCheckBox>(R.id.checkHideUrl)
        val checkDesktop = view.findViewById<MaterialCheckBox>(R.id.checkDesktop)
        val checkKeepAlive = view.findViewById<MaterialCheckBox>(R.id.checkKeepAlive)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.add_site)
            .setView(view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .create()
        view.findViewById<View>(R.id.btnScan).setOnClickListener {
            dialog.dismiss()
            launchScan(null)
        }
        if (!prefillUrl.isNullOrEmpty()) {
            inputUrl.setText(prefillUrl)
            inputName.setText(Uri.parse(prefillUrl).host ?: "")
        }
        dialog.show()
        // 自己接管确定键：校验失败时弹窗不关闭
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = inputName.text?.toString()?.trim().orEmpty()
            val url = SiteStore.normalizeUrl(inputUrl.text?.toString()?.trim().orEmpty())
            if (url == null) {
                Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val finalName = name.ifEmpty { Uri.parse(url).host ?: url }
            val added = Site(
                id = UUID.randomUUID().toString().replace("-", ""),
                name = finalName,
                url = url,
                desktopUa = checkDesktop.isChecked,
                keepAlive = checkKeepAlive.isChecked,
                hideUrl = checkHideUrl.isChecked,
            )
            store.add(added)
            dialog.dismiss()
            if (currentTab == null) showTab(openOrRestore(added))
            refreshDrawer()
            // 添加成功后立刻后台缓存站点图标，抓取完刷新抽屉换上图标
            IconCache.fetchIfNeeded(this, added) { refreshDrawer() }
        }
    }

    /** 编辑站点（名称 / 网址 / 桌面 UA / 保留页面）；prefillUrl 为扫码识别出的新网址 */
    private fun showEditDialog(existing: Site, prefillUrl: String? = null) {
        val view = layoutInflater.inflate(R.layout.dialog_edit_site, null)
        val inputName = view.findViewById<TextInputEditText>(R.id.inputName)
        val inputUrl = view.findViewById<TextInputEditText>(R.id.inputUrl)
        val checkHideUrl = view.findViewById<MaterialCheckBox>(R.id.checkHideUrl)
        val checkDesktop = view.findViewById<MaterialCheckBox>(R.id.checkDesktop)
        val checkKeepAlive = view.findViewById<MaterialCheckBox>(R.id.checkKeepAlive)
        inputName.setText(existing.name)
        inputUrl.setText(prefillUrl ?: existing.url)
        checkHideUrl.isChecked = existing.hideUrl
        checkDesktop.isChecked = existing.desktopUa
        checkKeepAlive.isChecked = existing.keepAlive

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.edit_site)
            .setView(view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .create()
        view.findViewById<View>(R.id.btnScan).setOnClickListener {
            dialog.dismiss()
            launchScan(existing)
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = inputName.text?.toString()?.trim().orEmpty()
            val url = SiteStore.normalizeUrl(inputUrl.text?.toString()?.trim().orEmpty())
            if (url == null) {
                Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val finalName = name.ifEmpty { Uri.parse(url).host ?: url }
            val urlChanged = existing.url != url
            val updated = existing.copy(
                name = finalName,
                url = url,
                desktopUa = checkDesktop.isChecked,
                keepAlive = checkKeepAlive.isChecked,
                hideUrl = checkHideUrl.isChecked,
                // 网址变了，上次页面位置作废
                lastUrl = if (urlChanged) null else existing.lastUrl,
            )
            store.update(updated)
            // 页面行为相关配置变了：暂存与落盘状态作废，正开着就按新配置重开
            val behaviorChanged = urlChanged ||
                existing.desktopUa != checkDesktop.isChecked ||
                !checkKeepAlive.isChecked
            if (urlChanged) {
                IconCache.iconFile(this, existing.id).delete()
                IconCache.evict(existing.id)
                IconCache.fetchIfNeeded(this, updated) { refreshDrawer() }
            }
            if (behaviorChanged) {
                WebViewPool.destroy(existing.id)
                WebViewState.clear(this, existing.id)
                if (closeTabForEdit(existing.id)) {
                    showTab(openOrRestore(updated))
                }
            } else if (currentTab?.site?.id == existing.id) {
                // 页面里的站点信息同步更新（隐藏网址开关不用重开页面，立即生效）
                currentTab?.let { tab ->
                    tab.site = updated
                    site = updated
                    binding.textTitle.text = updated.name
                    binding.textUrl.text = if (updated.hideUrl) "" else tab.web.url.orEmpty()
                }
            }
            dialog.dismiss()
            refreshDrawer()
        }
    }

    private fun onDrawerSiteSelected(s: Site) {
        val tab = openOrRestore(s)
        val switched = showTab(tab)
        refreshDrawer()
        // 自动刷新（设置开启才生效）：切回已加载过的站点时刷新拿最新内容
        if (switched && tab.pageLoaded && Prefs.autoRefresh(this)) {
            tab.web.reload()
        }
    }

    /** 抽屉列表：全部站点 + 各自实时页面标题（已打开）或域名（未打开），隐藏网址的只留名称 + 当前高亮 */
    private fun refreshDrawer() {
        val curId = site?.id
        drawerAdapter.submit(
            store.load().map { s ->
                val tab = tabs[s.id]
                val host = Uri.parse(s.url).host ?: s.url
                val title = tab?.web?.title.orEmpty()
                val subtitle = when {
                    s.hideUrl -> ""
                    tab != null && title.isNotBlank() -> title
                    tab != null -> tab.web.url.orEmpty().ifBlank { host }
                    else -> host
                }
                SiteDrawerAdapter.Row(s, subtitle, s.id == curId)
            }
        )
    }

    /** targetSdk 35 强制 edge-to-edge：按系统栏 insets 内收，避免状态栏/导航栏遮挡内容 */
    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.browseContent.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            binding.drawerContent.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
    }

    private fun maybeWarnProfileUnsupported() {
        if (WebProfileManager.profileSupported || warned) return
        warned = true
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.profile_unsupported_title)
            .setMessage(R.string.profile_unsupported_msg)
            .setPositiveButton(android.R.string.ok, null)
            .show()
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

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            // 无论前后台：该页面的恢复兜底到这就该取消，错误状态随新加载作废
            tabOf(view)?.let { tab ->
                tab.waitingRestoredLoad = false
                tab.safety?.let { mainHandler.removeCallbacks(it) }
                tab.safety = null
                tab.errorMsg = null
            }
            if (view !== currentTab?.web) return // 后台页面的跳转不串台顶栏
            binding.textUrl.text = if (site?.hideUrl == true) "" else url
            hideError()
        }

        override fun onPageFinished(view: WebView, url: String) {
            val tab = tabOf(view) ?: return
            tab.pageLoaded = true
            val isCurrent = view === currentTab?.web
            if (isCurrent) {
                // 页面标题变化时刷新抽屉副标题（隐藏网址的站点不展示）
                if (!tab.site.hideUrl && binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    refreshDrawer()
                }
                // 恢复离开时的滚动位置
                tab.pendingScroll?.let {
                    view.post { view.scrollTo(it.x, it.y) }
                    tab.pendingScroll = null
                }
                site?.let { IconCache.fetchIfNeeded(this@BrowseActivity, it) {} }
            }
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) {
            if (!request.isForMainFrame) return
            val message = error.description?.toString() ?: getString(R.string.error_generic)
            tabOf(view)?.errorMsg = message
            if (view === currentTab?.web) showError(message)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (view !== currentTab?.web) return
            binding.textUrl.text = if (site?.hideUrl == true) "" else url
        }
    }

    private inner class ChromeClientImpl : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (view !== currentTab?.web) return // 后台页面的加载进度不上屏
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
        // 记录"最后停留的站点"：APP 关掉再打开直接进到这里（抽屉切换时也会同步）
        site?.id?.let { Prefs.setLastSiteId(this, it) }
        currentTab?.web?.onResume()
        // 自动刷新（设置开启才生效）：回前台且离开超过 3 秒（避免文件选择器这类快速往返）时刷新当前页
        if (pausedAt > 0 &&
            SystemClock.elapsedRealtime() - pausedAt > 3000 &&
            Prefs.autoRefresh(this)
        ) {
            currentTab?.let { if (it.pageLoaded) it.web.reload() }
        }
        pausedAt = 0L
    }

    override fun onPause() {
        super.onPause()
        currentTab?.web?.onPause()
        pausedAt = SystemClock.elapsedRealtime()
        // 所有已打开页面：记录当前页面地址 + 浏览状态（历史栈/滚动位置）落盘，重开 APP 恢复
        tabs.values.forEach { tab ->
            store.updateLastUrl(tab.site.id, tab.web.url)
            WebViewState.save(this, tab.site.id, tab.web)
        }
        // 即将退出：在这里（而不是 onDestroy）清除"最后停留站点"标记。
        // 系统回收主页的场景已不存在（无主页），但提前清仍是正确的时序保证
        if (isFinishing) Prefs.setLastSiteId(this, null)
    }

    override fun onDestroy() {
        tabs.values.forEach { tab ->
            (tab.web.parent as? ViewGroup)?.removeView(tab.web)
            tab.safety?.let { mainHandler.removeCallbacks(it) }
            // 保留页面模式：清掉对已销毁 Activity 的回调引用后暂存进池，切回来不刷新
            if (isFinishing && tab.site.keepAlive) {
                tab.web.webViewClient = WebViewClient()
                tab.web.webChromeClient = WebChromeClient()
                tab.web.onPause()
                WebViewPool.put(tab.site.id, tab.web)
            } else {
                tab.web.destroy()
            }
        }
        tabs.clear()
        currentTab = null
        filePathCallback = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SITE_ID = "site_id"

        /** 会话内同时保留的页面上限，超出按最久未显示淘汰 */
        private const val MAX_TABS = 6

        private var warned = false
    }
}
