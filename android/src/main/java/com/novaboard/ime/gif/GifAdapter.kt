package com.novaboard.ime.gif

import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.novaboard.ime.R

/**
 * Staggered-grid adapter that sizes each GIF tile from the API-reported width/height so previews
 * render at their native aspect ratio instead of being center-cropped into a fixed cell.
 */
class GifAdapter(
    private val spanWidthProvider: () -> Int,
    private val minCellHeightPx: Int,
    private val maxCellHeightPx: Int,
    private val defaultCellHeightPx: Int,
    private val marginPx: Int,
    private val onPick: (GifItem) -> Unit,
    private val onBindPreview: (ImageView, GifItem) -> Unit,
) : RecyclerView.Adapter<GifAdapter.VH>() {

    private val items = mutableListOf<GifItem>()

    class VH(val image: ImageView) : RecyclerView.ViewHolder(image)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val image =
            ImageView(parent.context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(parent.context.getColor(R.color.kb_surface))
            }
        return VH(image)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val spanWidth = spanWidthProvider()
        holder.image.layoutParams =
            RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    cellHeight(item, spanWidth),
                )
                .apply { setMargins(marginPx, marginPx, marginPx, marginPx) }
        holder.image.contentDescription = item.title
        // Tag guards the async preview load: a recycled cell must not receive a bitmap that was
        // fetched for the item previously bound to it.
        holder.image.tag = item.slug
        holder.image.setOnClickListener { onPick(item) }
        onBindPreview(holder.image, item)
    }

    private fun cellHeight(item: GifItem, spanWidth: Int): Int =
        if (item.width > 0 && item.height > 0 && spanWidth > 0) {
            (spanWidth.toLong() * item.height / item.width)
                .toInt()
                .coerceIn(minCellHeightPx, maxCellHeightPx)
        } else {
            defaultCellHeightPx
        }

    override fun getItemCount() = items.size

    fun addAll(newItems: List<GifItem>) {
        val start = items.size
        items.addAll(newItems)
        notifyItemRangeInserted(start, newItems.size)
    }

    fun clear() {
        val count = items.size
        items.clear()
        notifyItemRangeRemoved(0, count)
    }
}
