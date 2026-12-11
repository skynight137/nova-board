package com.novaboard.ime

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.contains
import androidx.core.view.isVisible
import com.novaboard.ime.settings.KeyboardPreferences

/**
 * The expandable tools row above the always-visible prediction strip: chevron
 * wiring, strip visibility, tool actions, saved order, and drag-to-reorder.
 * Extracted from [NovaBoardService] as extension functions; the service keeps
 * owning the views and platform effects.
 */

// ---- expandable tools row above the always-visible prediction strip ----

internal fun NovaBoardService.wireToggleChevrons(root: View) {
    val fromChevron = root.findViewById<ImageButton>(R.id.btnToggleStripFromSuggestions)
    toolsToggleFromSuggestions = fromChevron
    fromChevron.contentDescription = getString(R.string.cd_expand_tools)
    fromChevron.setOnClickListener {
        if (toolsBar.isVisible) {
            showSuggestionStrip()
        } else {
            showToolsStrip()
        }
    }
}

/**
 * The suggestion strip is shown when the user wants suggestions and the editor is not a
 * password field; panel mode always wins because the strip hosts the panel search chrome. When
 * the strip hides, the tools row takes its place so clipboard paste and the other tools stay
 * reachable (e.g. pasting a password into a password field).
 */
internal fun NovaBoardService.applySuggestionBarVisibility() {
    if (!suggestionBarInitialized) return
    val show =
        panelModeActive ||
            (KeyboardPreferences.getBoolean(this, AppConfig.SHOW_SUGGESTIONS) &&
                !passwordEditorActive())
    suggestionBar.isVisible = show
    if (!show && toolsBarInitialized) toolsBar.isVisible = true
}

internal fun NovaBoardService.showSuggestionStrip() {
    toolsBar.isVisible = false
    suggestionBar.isVisible = true
    toolsToggleFromSuggestions.isVisible = true
    toolsToggleFromSuggestions.setImageResource(R.drawable.ic_chevron_up)
    toolsToggleFromSuggestions.contentDescription = getString(R.string.cd_expand_tools)
}

internal fun NovaBoardService.showToolsStrip() {
    toolsBar.isVisible = true
    suggestionBar.isVisible = true
    toolsToggleFromSuggestions.isVisible = true
    toolsToggleFromSuggestions.setImageResource(R.drawable.ic_chevron_down)
    toolsToggleFromSuggestions.contentDescription = getString(R.string.cd_collapse_tools)
}

// ---- tools row ----

internal fun NovaBoardService.wireToolsBar(root: View) {
    val service = this
    root.findViewById<ImageButton>(R.id.btnDraft).setOnClickListener { toggleDraft() }
    root.findViewById<ImageButton>(R.id.btnClipboard).setOnClickListener {
        if (panels.clipboard != null) return@setOnClickListener
        openClipboard(root)
    }
    root.findViewById<ImageButton>(R.id.btnHotkeys).setOnClickListener { toggleHotkeys() }
    root.findViewById<ImageButton>(R.id.btnVoice).setOnClickListener { toggleVoiceInput() }
    root.findViewById<TextView>(R.id.btnGif).setOnClickListener {
        if (panels.gif != null) return@setOnClickListener
        openGif()
    }
    root.findViewById<ImageButton>(R.id.btnEmoji).apply {
        setOnClickListener { onEmoji() }
        visibility =
            if (
                KeyboardPreferences.getBoolean(
                    service,
                    AppConfig.DEDICATED_EMOJI_KEY,
                )
            ) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }
    applySavedToolbarOrder()
    enableToolbarReorder()
}

/** Stable tool keys in display order; the saved preference reorders these on the bar. */
private val TOOLBAR_ITEM_IDS =
    mapOf(
        "draft" to R.id.btnDraft,
        "clipboard" to R.id.btnClipboard,
        "hotkeys" to R.id.btnHotkeys,
        "voice" to R.id.btnVoice,
        "gif" to R.id.btnGif,
        "emoji" to R.id.btnEmoji,
    )

internal fun NovaBoardService.toolbarItemKey(id: Int): String? =
    TOOLBAR_ITEM_IDS.entries.firstOrNull { it.value == id }?.key

/** Reorder the toolbar children to match the persisted order (no-op on first run). */
internal fun NovaBoardService.applySavedToolbarOrder() {
    val order = KeyboardPreferences.getToolbarOrder(this)
    if (order.isEmpty()) return
    val views =
        order
            .mapNotNull { key ->
                TOOLBAR_ITEM_IDS[key]?.let { toolsBar.findViewById<View>(it) }
            }
            .filter { it in toolsBar }
            .toMutableList()
    for (i in 0 until toolsBar.childCount) {
        val child = toolsBar.getChildAt(i)
        if (child !in views) views.add(child)
    }
    views.forEach {
        toolsBar.removeView(it)
        toolsBar.addView(it)
    }
}

/** Persist the current left-to-right toolbar order. */
internal fun NovaBoardService.persistToolbarOrder() {
    val order = mutableListOf<String>()
    for (i in 0 until toolsBar.childCount) {
        toolbarItemKey(toolsBar.getChildAt(i).id)?.let { order.add(it) }
    }
    KeyboardPreferences.setToolbarOrder(this, order)
}

/**
 * Long-press a toolbar tool and drag to reorder it. A short tap still fires the tool's normal
 * click; only a confirmed long-press (and subsequent drag) is consumed here.
 */
// Short taps are not consumed, so the tools' normal click (and accessibility
// performClick) path stays intact; only a confirmed long-press drag is handled here.
@android.annotation.SuppressLint("ClickableViewAccessibility")
internal fun NovaBoardService.enableToolbarReorder() {
    val parent = toolsBar
    val density = resources.displayMetrics.density
    val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
    for (i in 0 until parent.childCount) {
        val view = parent.getChildAt(i)
        var dragging = false
        var startRawX = 0f
        var longPressRunnable: Runnable? = null
        val clearLongPress = {
            longPressRunnable?.let { view.removeCallbacks(it) }
            longPressRunnable = null
        }
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    dragging = false
                    longPressRunnable = Runnable {
                        dragging = true
                        view.elevation = 16f * density
                        view.isPressed = false
                    }
                    view.postDelayed(longPressRunnable, longPressTimeout)
                    // Don't consume: let the view handle a normal short tap (onClick).
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) {
                        // Moved before the long-press fired — not a drag, allow the tap.
                        if (kotlin.math.abs(event.rawX - startRawX) > touchSlop) {
                            clearLongPress()
                        }
                        return@setOnTouchListener false
                    }
                    clearLongPress()
                    val dx = event.rawX - startRawX
                    view.translationX = dx
                    val cur = parent.indexOfChild(view)
                    val center = view.left + view.translationX + view.width / 2f
                    val target =
                        computeReorderIndex(
                            cur,
                            parent.childCount,
                            center,
                            { i -> parent.getChildAt(i).left.toFloat() },
                            { i -> parent.getChildAt(i).width },
                            { i -> parent.getChildAt(i).isVisible },
                        )
                    if (target != cur) {
                        val otherWidth = parent.getChildAt(target).width
                        parent.removeView(view)
                        parent.addView(view, target)
                        view.translationX =
                            if (target > cur) dx - otherWidth else dx + otherWidth
                        startRawX = event.rawX - view.translationX
                        return@setOnTouchListener true
                    }
                    true
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    clearLongPress()
                    if (dragging) {
                        view.translationX = 0f
                        view.elevation = 0f
                        dragging = false
                        persistToolbarOrder()
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
    }
}
