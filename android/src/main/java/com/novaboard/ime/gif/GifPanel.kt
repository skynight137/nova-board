package com.novaboard.ime.gif

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.panel.KeyboardPanel
import com.novaboard.ime.panel.PanelSearchController
import com.novaboard.ime.panel.PanelSearchKeyboard
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.util.AppLog
import com.novaboard.ime.view.KeyboardView
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class GifPanel(
    private val context: android.content.Context,
    private val searchController: PanelSearchController,
    private val onPick: (GifItem) -> Unit,
    private val onClose: () -> Unit,
    private val panelHeight: Int = 0,
) : KeyboardPanel {
    private var executor: ExecutorService? = null
    private val client: GifClient = GifClient()
    private val requestId = AtomicInteger()
    private var target: ViewGroup? = null
    private var root: View? = null
    private lateinit var grid: RecyclerView
    private lateinit var adapter: GifAdapter

    private lateinit var status: TextView
    private lateinit var search: EditText
    private lateinit var searchKeyboard: KeyboardView
    private lateinit var searchKeyboardHost: PanelSearchKeyboard
    private lateinit var content: LinearLayout
    private var searchActive = false
    private var keyboardHeight = 0

    /** When set (>0), overrides the computed key-area height with the measured main keyboard. */
    var searchKeyboardHeightOverride = 0
    private var currentQuery = ""
    private var currentPage = 1
    private var hasMore = false
    private var loading = false
    private val scrollHandler = Handler(Looper.getMainLooper())
    private val loadMoreRunnable = Runnable { load(currentQuery, false) }
    private val gifTag = "NovaBoardGifPanel"

    private companion object {
        const val GIF_SPAN_COUNT = 3
        const val GIF_CELL_MIN_HEIGHT_DP = 64
        const val GIF_CELL_MAX_HEIGHT_DP = 220
        const val GIF_CELL_DEFAULT_HEIGHT_DP = 116
        const val GIF_LOAD_MORE_THRESHOLD = 6
    }

    override fun show(target: ViewGroup) {
        dismiss()
        executor = Executors.newFixedThreadPool(3)
        this.target = target
        val panel =
            FrameLayout(context).apply {
                setBackgroundColor(context.getColor(R.color.kb_background))
            }
        search = searchController.getField()
        searchController.attach(
            object : PanelSearchController.Sink {
                override fun onTextChanged(query: String) {
                    if (searchActive) currentQuery = query
                }

                override fun onFocusChanged(hasFocus: Boolean) {
                    if (hasFocus) {
                        searchActive = true
                        content.isVisible = false
                        setSearchKeyboardVisible(true)
                    }
                }

                override fun onEditorAction(): Boolean {
                    load(search.text.toString(), true)
                    showGifResults()
                    search.clearFocus()
                    return true
                }

                override fun onCloseRequested() {
                    if (searchActive) {
                        search.setText("")
                        searchActive = false
                        load("", true)
                        content.isVisible = true
                        setSearchKeyboardVisible(false)
                        search.clearFocus()
                    } else {
                        onClose()
                    }
                }
            }
        )
        status =
            TextView(context).apply {
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.kb_key_text))
                setPadding(dp(24), dp(12), dp(24), dp(12))
            }
        content =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
        content.addView(status, LinearLayout.LayoutParams(-1, dp(52)))
        grid =
            RecyclerView(context).apply {
                layoutManager =
                    StaggeredGridLayoutManager(GIF_SPAN_COUNT, StaggeredGridLayoutManager.VERTICAL)
                setPadding(dp(4), 0, dp(4), dp(8))
                clipToPadding = false
            }
        adapter =
            GifAdapter(
                spanWidthProvider = ::spanWidth,
                minCellHeightPx = dp(GIF_CELL_MIN_HEIGHT_DP),
                maxCellHeightPx = dp(GIF_CELL_MAX_HEIGHT_DP),
                defaultCellHeightPx = dp(GIF_CELL_DEFAULT_HEIGHT_DP),
                marginPx = dp(2),
                onPick = onPick,
                onBindPreview = ::bindPreview,
            )
        grid.adapter = adapter
        content.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        grid.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (!hasMore || loading) return
                    val layoutManager =
                        recyclerView.layoutManager as? StaggeredGridLayoutManager ?: return
                    val lastVisible =
                        layoutManager.findLastVisibleItemPositions(null).maxOrNull() ?: return
                    if (lastVisible >= adapter.itemCount - GIF_LOAD_MORE_THRESHOLD) {
                        // Debounce: only fire once scrolling settles near the bottom so a single
                        // fling doesn't burn multiple requests against the API rate limit.
                        scrollHandler.removeCallbacks(loadMoreRunnable)
                        scrollHandler.postDelayed(
                            loadMoreRunnable,
                            AppConfig.GIF_LOAD_MORE_DEBOUNCE_MS,
                        )
                    }
                }
            }
        )
        val keyboardRows =
            if (KeyboardPreferences.getBoolean(context, AppConfig.SHOW_NUMBER_ROW)) 5 else 4
        val density = context.resources.displayMetrics.density
        val heightScale = KeyboardPreferences.getKeyboardHeightScale(context) / 100f
        keyboardHeight =
            (keyboardRows * AppConfig.KEY_ROW_HEIGHT_DP * heightScale * density).toInt()
        if (searchKeyboardHeightOverride > 0) keyboardHeight = searchKeyboardHeightOverride
        searchKeyboardHost =
            PanelSearchKeyboard(
                context,
                search,
                keyboardHeight,
                KeyboardPreferences.getBoolean(context, AppConfig.SHOW_ARROW_KEYS),
            )
        searchKeyboard = searchKeyboardHost.keyboardView
        searchKeyboard.listener =
            object : KeyboardView.OnKeyListener {
                override fun onKey(key: Key, outputChar: String) {
                    when (key.type) {
                        KeyType.CHAR,
                        KeyType.COMMA,
                        KeyType.PERIOD,
                        KeyType.SPACE -> {
                            val ch = outputChar.firstOrNull() ?: return
                            if (searchKeyboardHost.handleModifiedChar(ch)) return
                            search.append(outputChar)
                        }
                        KeyType.BACKSPACE -> removePreviousCharacter()
                        else -> Unit
                    }
                }

                override fun onBackspace() = removePreviousCharacter()

                override fun onEnter() {
                    load(search.text.toString(), true)
                    showGifResults()
                    search.clearFocus()
                }

                override fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean) {
                    searchKeyboard.setShiftState(shiftOn, capsLock)
                }

                override fun onSwitchToSymbols() {
                    // KeyboardView already set the requested symbols page (1/2/3);
                    // forcing page 1 here made pages 2 and 3 unreachable in panels.
                }

                override fun onSwitchToLetters() {
                    searchKeyboard.setPage(
                        if (
                            KeyboardPreferences.getBoolean(
                                context,
                                AppConfig.SHOW_NUMBER_ROW,
                            )
                        ) {
                            KeyboardLayouts.letters
                        } else {
                            KeyboardLayouts.lettersWithoutNumberRow
                        }
                    )
                }

                override fun onEmoji() = Unit

                override fun onCursorMove(direction: Int) = Unit

                override fun onQuickDelete(): Int {
                    search.setText("")
                    return 0
                }
            }
        val arrowExtra = searchKeyboardHost.arrowRowExtraHeight()
        panel.addView(
            content,
            FrameLayout.LayoutParams(-1, -1).apply {
                topMargin = 0
                bottomMargin = keyboardHeight + arrowExtra
            },
        )
        panel.addView(
            searchKeyboardHost,
            FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM),
        )
        setSearchKeyboardVisible(false)
        target.removeAllViews()
        val panelH = if (panelHeight > 0) panelHeight else -1
        target.addView(panel, -1, panelH)
        target.isVisible = true
        root = panel
        load("", true)
    }

    private fun removePreviousCharacter() {
        val end = search.selectionEnd.coerceAtLeast(0)
        if (end > 0) search.text.delete(end - 1, end)
    }

    private fun load(query: String, reset: Boolean) {
        if (!reset) {
            if (loading || !hasMore) return
        }
        loading = true
        if (reset) {
            currentQuery = query
            currentPage = 1
            adapter.clear()
            status.text = context.getString(R.string.gif_loading)
            status.isVisible = true
        } else {
            status.text = context.getString(R.string.gif_loading_more)
            status.isVisible = true
        }
        val id = requestId.incrementAndGet()
        val page = currentPage
        submit {
            try {
                val result = client.load(currentQuery, page)
                postIfCurrent(id) {
                    if (reset && result.items.isEmpty()) {
                        status.text = context.getString(R.string.gif_empty)
                        status.isVisible = true
                    } else {
                        status.isVisible = false
                    }
                    adapter.addAll(result.items)
                    hasMore = result.hasMore
                    if (hasMore) currentPage = page + 1
                    if (!reset && result.items.isEmpty()) hasMore = false
                    loading = false
                }
            } catch (error: GifClientException.NotConfigured) {
                postIfCurrent(id) {
                    status.text = context.getString(R.string.gif_not_configured)
                    status.isVisible = true
                    loading = false
                }
            } catch (error: GifClientException.RateLimited) {
                postIfCurrent(id) {
                    AppLog.w(gifTag, "GIF load rate limited; surfacing retry message")
                    status.text = context.getString(R.string.gif_rate_limited)
                    status.isVisible = true
                    loading = false
                }
            } catch (error: Exception) {
                AppLog.w(gifTag, "GIF load failed: $error")
                postIfCurrent(id) {
                    status.text = context.getString(R.string.gif_error)
                    status.isVisible = true
                    loading = false
                }
            }
        }
    }

    private fun spanWidth(): Int {
        val width = if (grid.width > 0) grid.width else context.resources.displayMetrics.widthPixels
        return (width - grid.paddingLeft - grid.paddingRight) / GIF_SPAN_COUNT
    }

    private fun bindPreview(image: ImageView, item: GifItem) {
        image.setImageBitmap(null)
        submit {
            try {
                val bytes =
                    readCapped(URL(item.previewUrl).openStream(), AppConfig.GIF_PREVIEW_MAX_BYTES)
                if (bytes != null) {
                    val bitmap = decodeSampled(bytes, dp(128))
                    if (bitmap != null)
                        image.post {
                            // The tag check drops stale results delivered to a recycled cell
                            // that has since been rebound to a different item.
                            if (image.parent != null && image.tag == item.slug)
                                image.setImageBitmap(bitmap)
                        }
                }
            } catch (_: Exception) {
                // Keep the neutral tile when a single remote preview is unavailable.
            }
        }
    }

    private fun postIfCurrent(id: Int, action: () -> Unit) {
        root?.post { if (requestId.get() == id && root?.parent != null) action() }
    }

    private fun submit(task: () -> Unit) {
        runCatching { executor?.execute(task) }
    }

    override fun dismiss() {
        searchController.detach()
        scrollHandler.removeCallbacks(loadMoreRunnable)
        requestId.incrementAndGet()
        executor?.shutdownNow()
        executor = null
        root?.let { (it.parent as? ViewGroup)?.removeView(it) }
        target?.let { if (it.isEmpty()) it.isVisible = false }
        root = null
        target = null
        loading = false
        hasMore = false
        currentPage = 1
        currentQuery = ""
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    // Reveal search results: grid back, embedded keyboard hidden.
    private fun showGifResults() {
        searchActive = true
        content.isVisible = true
        setSearchKeyboardVisible(false)
    }

    // Toggle the embedded search keyboard. When hidden, the grid reclaims the
    // bottom space so browsing uses the full panel height.
    private fun setSearchKeyboardVisible(visible: Boolean) {
        searchKeyboardHost.isVisible = visible
        (content.layoutParams as FrameLayout.LayoutParams).bottomMargin =
            if (visible) {
                keyboardHeight +
                    searchKeyboardHost.arrowRowExtraHeight() +
                    searchKeyboardHost.hotkeysRowExtraHeight()
            } else {
                0
            }
        content.requestLayout()
    }

    /** Mirror the main keyboard's hotkeys visibility onto the panel search keyboard. */
    override fun setHotkeysVisible(visible: Boolean) {
        if (!::searchKeyboardHost.isInitialized) return
        searchKeyboardHost.setHotkeysVisible(visible)
        if (searchKeyboardHost.isVisible) {
            (content.layoutParams as FrameLayout.LayoutParams).bottomMargin =
                keyboardHeight +
                    searchKeyboardHost.arrowRowExtraHeight() +
                    searchKeyboardHost.hotkeysRowExtraHeight()
            content.requestLayout()
        }
    }

    private fun readCapped(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8 * 1024)
        var total = 0
        return try {
            while (true) {
                val read = stream.read(chunk)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return null
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            runCatching { stream.close() }
        }
    }

    private fun decodeSampled(bytes: ByteArray, targetPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (
            bounds.outWidth / sample > targetPx * 2 && bounds.outHeight / sample > targetPx * 2
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}
