package com.xnksnmpy.webbox.ui

import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.xnksnmpy.webbox.data.IconCache
import com.xnksnmpy.webbox.data.Site
import com.xnksnmpy.webbox.databinding.ItemSiteDrawerBinding

/**
 * 浏览页左侧抽屉的站点管理列表：点卡片切换（不刷新），支持拖动排序、⋮/长按弹操作菜单、关键词过滤。
 * 当前站点高亮，副标题展示实时页面标题（已打开）或域名（未打开）。
 */
class SiteDrawerAdapter(
    private val onSelect: (Site) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit,
    private val onMenu: (Site) -> Unit,
) : RecyclerView.Adapter<SiteDrawerAdapter.VH>() {

    data class Row(val site: Site, val subtitle: String, val active: Boolean)

    private val items = mutableListOf<Row>()   // 全量（即持久化顺序）
    private val shown = mutableListOf<Row>()   // 当前展示（过滤后）
    private var query = ""

    /** 是否处于搜索过滤中（过滤中禁止拖动，避免顺序歧义） */
    val isFiltering: Boolean get() = query.isNotEmpty()

    /** 当前全量顺序（拖动结束后用它持久化） */
    fun persistedOrder(): List<Site> = items.map { it.site }

    fun submit(list: List<Row>) {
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
        val row = shown.removeAt(from)
        shown.add(to, row)
        if (query.isEmpty()) {
            // 未过滤时 shown 与 items 顺序一致，同步移动
            items.removeAt(from)
            items.add(to, row)
        }
        notifyItemMoved(from, to)
    }

    private fun refilter() {
        shown.clear()
        shown.addAll(
            if (query.isEmpty()) items
            else items.filter {
                it.site.name.contains(query, ignoreCase = true) ||
                    it.site.url.contains(query, ignoreCase = true) ||
                    (Uri.parse(it.site.url).host ?: "").contains(query, ignoreCase = true)
            }
        )
        notifyDataSetChanged()
    }

    class VH(val binding: ItemSiteDrawerBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemSiteDrawerBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = shown.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = shown[position]
        val b = holder.binding
        b.textName.text = row.site.name
        // 副标题为空（隐藏网址的站点）时整行隐藏，卡片只留名称、更紧凑
        b.textSubtitle.text = row.subtitle
        b.textSubtitle.visibility = if (row.subtitle.isBlank()) View.GONE else View.VISIBLE
        bindIcon(b, row.site)
        // 当前站点：卡片高亮底色；其余用卡片默认底色
        val card = b.root
        card.setCardBackgroundColor(
            MaterialColors.getColor(
                card,
                if (row.active) com.google.android.material.R.attr.colorSecondaryContainer
                else com.google.android.material.R.attr.colorSurfaceContainerHigh,
            )
        )
        card.setOnClickListener { onSelect(row.site) }
        card.setOnLongClickListener { onMenu(row.site); true }
        b.btnMore.setOnClickListener { onMenu(row.site) }
        b.btnDrag.setOnLongClickListener { onStartDrag(holder); true }
    }

    /** 首字母色块调色盘 */
    private val PLETTE = intArrayOf(
        0xFF5B8DEF.toInt(), 0xFF66BB6A.toInt(), 0xFFFFA726.toInt(),
        0xFFAB47BC.toInt(), 0xFFEF5350.toInt(), 0xFF26C6DA.toInt(),
        0xFF8D6E63.toInt(), 0xFFEC407A.toInt(),
    )

    private fun bindIcon(b: ItemSiteDrawerBinding, site: Site) {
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
}
