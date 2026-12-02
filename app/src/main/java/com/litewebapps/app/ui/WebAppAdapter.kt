package com.litewebapps.app.ui

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.imageview.ShapeableImageView
import com.litewebapps.app.R
import com.litewebapps.app.data.WebAppItem
import com.litewebapps.app.util.FaviconManager

/**
 * RecyclerView adapter displaying saved web apps in either grid or list style.
 */
class WebAppAdapter(
    private var isGrid: Boolean,
    private val onOpen: (WebAppItem) -> Unit,
    private val onMenu: (WebAppItem, View) -> Unit
) : ListAdapter<WebAppItem, WebAppAdapter.ViewHolder>(DIFF) {

    fun setGridMode(grid: Boolean) {
        if (isGrid != grid) {
            isGrid = grid
            notifyDataSetChanged()
        }
    }

    override fun getItemViewType(position: Int): Int = if (isGrid) VIEW_GRID else VIEW_LIST

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val layoutId = if (viewType == VIEW_GRID) R.layout.item_web_app_grid else R.layout.item_web_app_list
        val view = LayoutInflater.from(parent.context).inflate(layoutId, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ShapeableImageView = itemView.findViewById(R.id.ivIcon)
        private val ivIsolated: ImageView = itemView.findViewById(R.id.ivIsolated)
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
            ivFavorite.visibility = if (item.isFavorite) View.VISIBLE else View.GONE

            // Immediate monogram fallback, then async favicon load
            ivIcon.tag = item.id
            val fallback: Bitmap = FaviconManager.createMonogramIcon(item.name, item.accentColor)
            val cached = FaviconManager.getCachedIcon(itemView.context, item.id)
            ivIcon.setImageBitmap(cached ?: fallback)
            if (cached == null) {
                FaviconManager.loadIconAsync(itemView.context, item) { bmp ->
                    if (bmp != null && ivIcon.tag == item.id) {
                        ivIcon.setImageBitmap(bmp)
                    }
                }
            }

            itemView.setOnClickListener { onOpen(item) }
            itemView.setOnLongClickListener {
                onMenu(item, btnMore)
                true
            }
            btnMore.setOnClickListener { onMenu(item, it) }
        }
    }

    companion object {
        private const val VIEW_GRID = 0
        private const val VIEW_LIST = 1

        private val DIFF = object : DiffUtil.ItemCallback<WebAppItem>() {
            override fun areItemsTheSame(oldItem: WebAppItem, newItem: WebAppItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: WebAppItem, newItem: WebAppItem): Boolean =
                oldItem == newItem
        }
    }
}
