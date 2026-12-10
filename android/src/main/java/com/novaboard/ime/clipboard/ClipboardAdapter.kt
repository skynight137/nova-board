package com.novaboard.ime.clipboard

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.novaboard.ime.R
import java.util.concurrent.Executors

class ClipboardAdapter(
    private var items: List<ClipboardItem>,
    private val onPaste: (ClipboardItem) -> Unit,
    private val onTogglePin: (ClipboardItem) -> Unit,
    private val onDelete: (ClipboardItem) -> Unit,
    private val onSearchWeb: (ClipboardItem) -> Unit,
    private val onOpenMenu: (ClipboardItem) -> Unit,
) : RecyclerView.Adapter<ClipboardAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val text: TextView = view.findViewById(R.id.clipText)
        val image: ImageView = view.findViewById(R.id.clipImage)
        val pin: ImageButton = view.findViewById(R.id.btnPin)
        val more: ImageButton = view.findViewById(R.id.btnMore)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view =
            LayoutInflater.from(parent.context).inflate(R.layout.clipboard_item, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        if (item.type == ClipType.IMAGE) {
            holder.image.isVisible = true
            holder.text.isVisible = false
            holder.image.contentDescription =
                holder.itemView.context.getString(R.string.clipboard_image_content_description)
            loadImage(holder.image, item.imageUri.orEmpty())
        } else {
            holder.image.isVisible = false
            holder.image.contentDescription = null
            // Release any previous bitmap and cancel a pending load for this row.
            holder.image.tag = null
            holder.image.setImageBitmap(null)
            holder.text.isVisible = true
            // BOUND the text handed to layout. The row TextView measures its ENTIRE text before
            // the maxLines=2 cap applies; a megabyte-long clip (a copied log dump — the 2026-09-23
            // device report of the clipboard panel "sticking while scrolling" after big copies)
            // made every frame pay a giant layout — it looked like loading. 2000 chars is far
            // past what 2 lines can show; the full text stays in history for pasting.
            holder.text.text = item.text?.take(ROW_TEXT_LIMIT)
        }
        holder.pin.isVisible = item.pinned
        holder.pin.contentDescription =
            if (item.pinned) {
                holder.itemView.context.getString(R.string.cd_unpin)
            } else {
                holder.itemView.context.getString(R.string.cd_pin)
            }
        holder.pin.setOnClickListener { onTogglePin(item) }
        holder.itemView.setOnClickListener { onPaste(item) }
        holder.more.setOnClickListener { onOpenMenu(item) }
    }

    override fun getItemCount() = items.size

    /**
     * Applies a new list with a diff instead of notifyDataSetChanged(). The old full rebinding
     * recycled EVERY row — and each image row recycle queues another bitmap decode — so a pin
     * toggle, a new copy, or a keystroke in the clipboard search box re-decoded the whole visible
     * image strip. During a scroll that is exactly the "stuck, maybe loading" stutter. Unchanged
     * rows are now bound zero times.
     */
    fun submit(newItems: List<ClipboardItem>) {
        val callback =
            androidx.recyclerview.widget.DiffUtil.calculateDiff(
                object : androidx.recyclerview.widget.DiffUtil.Callback() {
                    override fun getOldListSize() = items.size

                    override fun getNewListSize() = newItems.size

                    override fun areItemsTheSame(
                        oldPos: Int,
                        newPos: Int,
                    ): Boolean = items[oldPos].id == newItems[newPos].id

                    override fun areContentsTheSame(
                        oldPos: Int,
                        newPos: Int,
                    ): Boolean = items[oldPos] == newItems[newPos]
                },
                false,
            )
        items = newItems
        callback.dispatchUpdatesTo(this)
    }

    fun itemAt(position: Int) = items.getOrNull(position)

    private companion object {
        // Decode clipboard images on a background thread; the IME process has a
        // tight heap and setImageURI() decodes full-resolution bitmaps on the UI
        // thread, which OOM-kills the keyboard when several large image clips
        // scroll into view at once.
        private val ioExecutor = Executors.newSingleThreadExecutor()
        private val mainHandler = Handler(Looper.getMainLooper())
        private const val DISPLAY_DP = 40
        private const val ROW_TEXT_LIMIT = 2000
    }

    private fun loadImage(view: ImageView, uriString: String) {
        val uri =
            runCatching { uriString.toUri() }.getOrNull()
                ?: run {
                    view.setImageBitmap(null)
                    return
                }
        val tag = uriString
        view.tag = tag
        ioExecutor.execute {
            val density = view.context.resources.displayMetrics.density
            val targetPx = (DISPLAY_DP * density).toInt().coerceAtLeast(1)
            val bitmap =
                runCatching {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        view.context.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, bounds)
                        }
                        var sample = 1
                        while (
                            bounds.outWidth / sample > targetPx * 2 &&
                                bounds.outHeight / sample > targetPx * 2
                        ) {
                            sample *= 2
                        }
                        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                        view.context.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, decodeOpts)
                        }
                    }
                    .getOrNull()
            if (bitmap != null) {
                mainHandler.post { if (view.tag == tag) view.setImageBitmap(bitmap) }
            }
        }
    }
}
