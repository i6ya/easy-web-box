package com.xnksnmpy.webbox.ui

import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.xnksnmpy.webbox.data.IconCache
import com.xnksnmpy.webbox.data.Site
import com.xnksnmpy.webbox.databinding.ItemSiteBinding

/**
 * 首页站点卡片网格适配器。
 * 支持长按拖动排序（拖动结束由页面持久化顺序）与按名称/网址过滤。
 */
class SiteAdapter(
    private val onOpen: (Site) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit,
    private val onMenu: (Site) -> Unit,
) : RecyclerView.Adapter<SiteAdapter.VH>() {

    private val items = mutableListOf<Site>()   // 全量（即持久化顺序）
    private val shown = mutableListOf<Site>()   // 当前展示（过滤后）
    private var query = ""

    /** 是否处于搜索过滤中（过滤中禁止拖动，避免顺序歧义） */
    val isFiltering: Boolean get() = query.isNotEmpty()

    val shownCount: Int get() = shown.size

    /** 当前全量顺序（拖动结束后用它持久化） */
    fun persistedOrder(): List<Site> = items.toList()

    fun submit(list: List<Site>) {
        items.clear()
        items.addAll(list)
        refilter()
    }

    fun filter(q: String) {
        query = q.trim()
        refilter()
    }

    fun moveItem(from: Int, to: Int) {
        if (from == to || from !in shown.indices || to !in shown.indices) return
        val s = shown.removeAt(from)
        shown.add(to, s)
        if (query.isEmpty()) {
            // 未过滤时 shown 与 items 顺序一致，同步移动
            items.removeAt(from)
            items.add(to, s)
        }
        notifyItemMoved(from, to)
    }

    private fun refilter() {
        shown.clear()
        shown.addAll(
            if (query.isEmpty()) items
            else items.filter {
                it.name.contains(query, ignoreCase = true) ||
                    it.url.contains(query, ignoreCase = true) ||
                    (Uri.parse(it.url).host ?: "").contains(query, ignoreCase = true)
            }
        )
        notifyDataSetChanged()
    }

    class VH(val binding: ItemSiteBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemSiteBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = shown.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val site = shown[position]
        val b = holder.binding
        b.textName.text = site.name
        b.textHost.text = Uri.parse(site.url).host ?: site.url
        bindIcon(b, site)
        b.root.setOnClickListener { onOpen(site) }
        b.root.setOnLongClickListener {
            onStartDrag(holder)
            true
        }
        b.btnMenu.setOnClickListener { onMenu(site) }
    }

    private fun bindIcon(b: ItemSiteBinding, site: Site) {
        val bmp = IconCache.load(b.root.context, site.id)
        if (bmp != null) {
            b.textLetter.visibility = View.GONE
            b.imageIcon.visibility = View.VISIBLE
            b.imageIcon.setImageBitmap(bmp)
        } else {
            // 首字母色块
            b.imageIcon.visibility = View.GONE
            b.textLetter.visibility = View.VISIBLE
            b.textLetter.text = site.name.trim().take(1).uppercase()
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(PLETTE[kotlin.math.abs(site.id.hashCode()) % PLETTE.size])
            }
            b.textLetter.background = bg
        }
    }

    companion object {
        private val PLETTE = intArrayOf(
            0xFF5B8DEF.toInt(), 0xFF66BB6A.toInt(), 0xFFFFA726.toInt(),
            0xFFAB47BC.toInt(), 0xFFEF5350.toInt(), 0xFF26C6DA.toInt(),
            0xFF8D6E63.toInt(), 0xFFEC407A.toInt(),
        )
    }
}
