package com.litewebapps.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.imageview.ShapeableImageView
import com.litewebapps.app.R
import com.litewebapps.app.data.WebAppItem
import com.litewebapps.app.util.FaviconManager
import java.util.Collections

/**
 * RecyclerView adapter displaying saved web apps in grid or list style with drag-to-reorder support.
 */
class WebAppAdapter(
    private var isGrid: Boolean,
    private val onOpen: (WebAppItem) -> Unit,
    private val onMenu: (WebAppItem, View) -> Unit
) : RecyclerView.Adapter<WebAppAdapter.ViewHolder>() {

    private val items = mutableListOf<WebAppItem>()
    var dragEnabled: Boolean = false

    fun submitList(newList: List<WebAppItem>) {
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = items.size
            override fun getNewListSize(): Int = newList.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
                items[oldPos].id == newList[newPos].id
            override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean =
                items[oldPos] == newList[newPos]
        })
        items.clear()
        items.addAll(newList)
        diff.dispatchUpdatesTo(this)
    }

    fun moveItem(fromPos: Int, toPos: Int) {
        if (fromPos !in items.indices || toPos !in items.indices || fromPos == toPos) return
        if (fromPos < toPos) {
            for (i in fromPos until toPos) Collections.swap(items, i, i + 1)
        } else {
            for (i in fromPos downTo toPos + 1) Collections.swap(items, i, i - 1)
        }
        notifyItemMoved(fromPos, toPos)
    }

    fun currentOrderIds(): List<String> = items.map { it.id }

    fun setGridMode(grid: Boolean) {
        if (isGrid != grid) {
            isGrid = grid
            notifyDataSetChanged()
        }
    }

    override fun getItemCount(): Int = items.size

    override fun getItemViewType(position: Int): Int = if (isGrid) VIEW_GRID else VIEW_LIST

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val layoutId = if (viewType == VIEW_GRID) R.layout.item_web_app_grid else R.layout.item_web_app_list
        val view = LayoutInflater.from(parent.context).inflate(layoutId, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ShapeableImageView = itemView.findViewById(R.id.ivIcon)
        private val ivIsolated: ImageView = itemView.findViewById(R.id.ivIsolated)
        private val ivLocked: ImageView = itemView.findViewById(R.id.ivLocked)
        private val ivFavorite: ImageView = itemView.findViewById(R.id.ivFavorite)
        private val tvName: TextView = itemView.findViewById(R.id.tvName)
        private val tvHost: TextView = itemView.findViewById(R.id.tvHost)
        private val tvCategory: TextView = itemView.findViewById(R.id.tvCategory)
        private val btnMore: MaterialButton = itemView.findViewById(R.id.btnMore)

        fun bind(item: WebAppItem) {
            tvName.text = item.name
            tvHost.text = item.hostName()
            tvCategory.text = item.category
            ivIsolated.visibility = if (item.isolateEnvironment) View.VISIBLE else View.GONE
            ivLocked.visibility = if (item.requireBiometricLock) View.VISIBLE else View.GONE
            ivFavorite.visibility = if (item.isFavorite) View.VISIBLE else View.GONE

            ivIcon.tag = item.id
            ivIcon.setImageBitmap(FaviconManager.getDisplayIconOrFallback(itemView.context, item))
            FaviconManager.loadDisplayIconAsync(itemView.context, item) { bmp ->
                if (bmp != null && ivIcon.tag == item.id) {
                    ivIcon.setImageBitmap(bmp)
                }
            }

            itemView.setOnClickListener { onOpen(item) }
            itemView.setOnLongClickListener {
                if (dragEnabled) {
                    false
                } else {
                    onMenu(item, btnMore)
                    true
                }
            }
            btnMore.setOnClickListener { onMenu(item, it) }
        }
    }

    companion object {
        private const val VIEW_GRID = 0
        private const val VIEW_LIST = 1
    }
}
