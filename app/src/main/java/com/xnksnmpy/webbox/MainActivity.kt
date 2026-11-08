package com.xnksnmpy.webbox

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.xnksnmpy.webbox.data.IconCache
import com.xnksnmpy.webbox.data.Prefs
import com.xnksnmpy.webbox.data.Site
import com.xnksnmpy.webbox.data.SiteStore
import com.xnksnmpy.webbox.databinding.ActivityMainBinding
import com.xnksnmpy.webbox.ui.SiteAdapter
import com.xnksnmpy.webbox.web.WebProfileManager
import com.xnksnmpy.webbox.web.WebViewPool
import com.xnksnmpy.webbox.web.WebViewState
import java.io.File
import java.util.UUID

/** 首页：站点卡片网格，添加 / 搜索 / 长按拖动排序 / 编辑 / 删除 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: SiteStore
    private lateinit var adapter: SiteAdapter
    private lateinit var touchHelper: ItemTouchHelper
    private var siteCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()
        setSupportActionBar(binding.toolbar)

        store = SiteStore(File(filesDir, "sites.json"))
        adapter = SiteAdapter(
            onOpen = ::openSite,
            onStartDrag = { vh -> if (!adapter.isFiltering) touchHelper.startDrag(vh) },
            onMenu = ::showSiteMenu,
        )

        binding.recycler.layoutManager = GridLayoutManager(this, 2)
        binding.recycler.adapter = adapter
        setupDrag()
        binding.fabAdd.setOnClickListener { showEditDialog(null) }

        maybeWarnProfileUnsupported()
        autoEnterLastSite()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val sites = store.load()
        siteCount = sites.size
        adapter.submit(sites)
        updateEmptyState()
        sites.forEach { site ->
            IconCache.fetchIfNeeded(this, site) { adapter.notifyDataSetChanged() }
        }
    }

    private fun updateEmptyState() {
        binding.emptyView.visibility = when {
            siteCount == 0 -> {
                binding.emptyTitle.setText(R.string.empty_title)
                binding.emptyHint.setText(R.string.empty_hint)
                View.VISIBLE
            }
            adapter.shownCount == 0 -> {
                binding.emptyTitle.setText(R.string.search_no_result)
                binding.emptyHint.text = ""
                View.VISIBLE
            }
            else -> View.GONE
        }
    }

    /** targetSdk 35 强制 edge-to-edge：按系统栏 insets 内收，避免状态栏/导航栏遮挡内容 */
    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    /** 长按卡片拖动排序，松手持久化新顺序 */
    private fun setupDrag() {
        touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or
                ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean {
                adapter.moveItem(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    viewHolder?.itemView?.alpha = 0.85f
                }
                super.onSelectedChanged(viewHolder, actionState)
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.alpha = 1f
                if (!adapter.isFiltering) store.save(adapter.persistedOrder())
            }
        }).also { it.attachToRecyclerView(binding.recycler) }
    }

    // ---------- 右上角搜索 ----------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        val searchItem = menu.findItem(R.id.action_search)
        val searchView = searchItem.actionView as SearchView
        searchView.queryHint = getString(R.string.search_hint)
        searchView.setMaxWidth(Int.MAX_VALUE)
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean = false
            override fun onQueryTextChange(newText: String?): Boolean {
                adapter.filter(newText.orEmpty())
                updateEmptyState()
                return true
            }
        })
        searchItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean = true
            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                adapter.filter("")
                updateEmptyState()
                return true
            }
        })
        return true
    }

    // ---------- 站点操作 ----------

    private fun openSite(site: Site) {
        startActivity(
            Intent(this, BrowseActivity::class.java)
                .putExtra(BrowseActivity.EXTRA_SITE_ID, site.id)
        )
    }

    /** 上次退出时正停在某个站点（或进程被杀时还在浏览页）：冷启动直接进到该站点上次页面 */
    private fun autoEnterLastSite() {
        val lastId = Prefs.lastSiteId(this)
        if (lastId.isEmpty()) return
        store.findById(lastId)?.let(::openSite)
    }

    /** 卡片 ⋮ 菜单：打开 / 重新打开（设置地址） / 编辑 / 删除 */
    private fun showSiteMenu(site: Site) {
        MaterialAlertDialogBuilder(this)
            .setTitle(site.name)
            .setItems(
                arrayOf(
                    getString(R.string.menu_open),
                    getString(R.string.menu_reopen),
                    getString(R.string.menu_edit),
                    getString(R.string.menu_delete),
                )
            ) { _, which ->
                when (which) {
                    0 -> openSite(site)
                    1 -> showReopenDialog(site)
                    2 -> showEditDialog(site)
                    3 -> confirmDelete(site)
                }
            }
            .show()
    }

    /** 指定起始地址重新打开站点：覆盖该站点已保存的页面位置（含暂存页面与历史） */
    private fun showReopenDialog(site: Site) {
        val view = layoutInflater.inflate(R.layout.dialog_reopen_site, null)
        val inputUrl = view.findViewById<TextInputEditText>(R.id.inputReopenUrl)
        inputUrl.setText(site.lastUrl ?: site.url)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.reopen_title, site.name))
            .setView(view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.reopen_ok, null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val raw = inputUrl.text?.toString()?.trim().orEmpty()
            val url = if (raw.isEmpty()) site.url else normalizeUrl(raw)
            if (url == null) {
                Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            store.update(site.copy(lastUrl = url))
            // 旧页面位置作废：暂存池与落盘状态一并清除
            WebViewPool.destroy(site.id)
            WebViewState.clear(this, site.id)
            dialog.dismiss()
            openSite(site)
        }
    }

    /** 添加（existing=null）或编辑站点 */
    private fun showEditDialog(existing: Site?) {
        val view = layoutInflater.inflate(R.layout.dialog_edit_site, null)
        val inputName = view.findViewById<TextInputEditText>(R.id.inputName)
        val inputUrl = view.findViewById<TextInputEditText>(R.id.inputUrl)
        val checkDesktop = view.findViewById<MaterialCheckBox>(R.id.checkDesktop)
        val checkKeepAlive = view.findViewById<MaterialCheckBox>(R.id.checkKeepAlive)
        existing?.let {
            inputName.setText(it.name)
            inputUrl.setText(it.url)
            checkDesktop.isChecked = it.desktopUa
            checkKeepAlive.isChecked = it.keepAlive
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) R.string.add_site else R.string.edit_site)
            .setView(view)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .create()
        dialog.show()
        // 自己接管确定键：校验失败时弹窗不关闭
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = inputName.text?.toString()?.trim().orEmpty()
            val url = normalizeUrl(inputUrl.text?.toString()?.trim().orEmpty())
            if (url == null) {
                Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val finalName = name.ifEmpty { Uri.parse(url).host ?: url }
            if (existing != null) {
                val urlChanged = existing.url != url
                store.update(
                    existing.copy(
                        name = finalName,
                        url = url,
                        desktopUa = checkDesktop.isChecked,
                        keepAlive = checkKeepAlive.isChecked,
                        // 网址变了，上次页面位置作废
                        lastUrl = if (urlChanged) null else existing.lastUrl,
                    )
                )
                // 页面行为相关配置变了：暂存的旧页面作废
                if (urlChanged || existing.desktopUa != checkDesktop.isChecked || !checkKeepAlive.isChecked) {
                    WebViewPool.destroy(existing.id)
                    WebViewState.clear(this, existing.id)
                }
            } else {
                store.add(
                    Site(
                        id = UUID.randomUUID().toString().replace("-", ""),
                        name = finalName,
                        url = url,
                        desktopUa = checkDesktop.isChecked,
                        keepAlive = checkKeepAlive.isChecked,
                    )
                )
            }
            dialog.dismiss()
            refresh()
        }
    }

    private fun confirmDelete(site: Site) {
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
                refresh()
            }
            .show()
    }

    private fun normalizeUrl(raw: String): String? {
        if (raw.isEmpty()) return null
        val url = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
        val uri = Uri.parse(url)
        val host = uri.host ?: return null
        return if (host.contains('.')) url else null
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

    companion object {
        private var warned = false
    }
}
