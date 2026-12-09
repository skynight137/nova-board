package com.novaboard.ime.clipboard

import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.panel.KeyboardPanel
import com.novaboard.ime.panel.PanelSearchController
import com.novaboard.ime.panel.PanelSearchKeyboard
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.view.KeyboardView

/**
 * Shows clipboard history as an overlay above the keyboard (rather than a separate Activity, since
 * IME windows can't easily launch activities on top of themselves). Tapping an item pastes it via
 * [onPick]; the pinned-only pin indicator and the three-dot overflow menu (with a scrollable
 * preview and paste/pin/unpin/search-web/delete actions) match the reference screenshot.
 */
class ClipboardPanel(
    private val context: Context,
    private val history: ClipboardHistoryManager,
    private val panelHeight: Int = 0,
    private val searchController: PanelSearchController,
    private val onPick: (ClipboardItem) -> Unit,
    private val onTogglePin: (ClipboardItem) -> Unit,
    private val onDelete: (ClipboardItem) -> Unit,
    private val onSearchWeb: (ClipboardItem) -> Unit,
    private val onClose: () -> Unit,
) : KeyboardPanel {
    private var panel: View? = null
    private var detailView: View? = null
    private var target: ViewGroup? = null
    private lateinit var adapter: ClipboardAdapter
    private lateinit var emptyLabel: TextView
    private lateinit var searchField: EditText
    private lateinit var searchKeyboard: KeyboardView
    private lateinit var searchKeyboardHost: PanelSearchKeyboard
    private lateinit var recycler: RecyclerView
    private var keyboardHeight = 0

    /** When set (>0), overrides the computed key-area height with the measured main keyboard. */
    var searchKeyboardHeightOverride = 0
    private var maxPanelHeight = 0
    private var searchQuery = ""
    private var state = PanelState.NORMAL

    private enum class PanelState {
        NORMAL,
        SEARCH,
        RESULTS,
    }

    override fun show(target: ViewGroup) {
        dismiss()
        // Lock the panel to the keyboard-area height up front so the IME window
        // never resizes (and never exceeds the screen) no matter how many rows
        // the list has. This must be set before the first measure pass.
        if (panelHeight > 0) maxPanelHeight = panelHeight
        val root = FrameLayout(context)
        searchField = searchController.getField()
        searchController.attach(
            object : PanelSearchController.Sink {
                override fun onTextChanged(query: String) {
                    searchQuery = query
                    refresh()
                    updateListVisibility()
                }

                override fun onFocusChanged(hasFocus: Boolean) {
                    if (hasFocus && state != PanelState.SEARCH) {
                        state = PanelState.SEARCH
                        updatePanelState()
                    }
                }

                override fun onEditorAction(): Boolean {
                    if (state == PanelState.SEARCH) {
                        state = PanelState.RESULTS
                        updatePanelState()
                        return true
                    }
                    return false
                }

                override fun onCloseRequested() = onClose()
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
                searchField,
                keyboardHeight,
                KeyboardPreferences.getBoolean(context, AppConfig.SHOW_ARROW_KEYS),
            )
        searchKeyboard = searchKeyboardHost.keyboardView
        searchKeyboard.listener =
            object : KeyboardView.OnKeyListener {
                override fun onKey(key: Key, outputChar: String) {
                    handleKey(key, outputChar)
                }

                override fun onBackspace() {
                    handleBackspace()
                }

                override fun onEnter() {
                    if (state == PanelState.SEARCH) {
                        state = PanelState.RESULTS
                        updatePanelState()
                    }
                }

                override fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean) {
                    searchKeyboard.setShiftState(shiftOn, capsLock)
                }

                override fun onSwitchToSymbols() {
                    searchKeyboard.setPage(KeyboardLayouts.symbols())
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
                    searchField.setText("")
                    return 0
                }
            }
        recycler =
            object : RecyclerView(context) {
                    // The panel lives inside the IME window's wrap_content container, so this
                    // view can be measured with an UNSPECIFIED height. In that mode
                    // LinearLayoutManager lays out *every* row to measure total height, which
                    // makes the IME window taller than the screen (and inflates/binds all rows
                    // at once) -> the IME process is killed. Clamp UNSPECIFIED to AT_MOST of the
                    // IME window height so the list always scrolls within a bounded area.
                    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                        val bounded =
                            if (
                                View.MeasureSpec.getMode(heightSpec) == View.MeasureSpec.UNSPECIFIED
                            ) {
                                val cap =
                                    if (maxPanelHeight > 0) maxPanelHeight
                                    else resources.displayMetrics.heightPixels
                                View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST)
                            } else {
                                heightSpec
                            }
                        super.onMeasure(widthSpec, bounded)
                    }
                }
                .apply {
                    layoutManager = LinearLayoutManager(context)
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    clipToPadding = false
                }
        emptyLabel =
            TextView(context).apply {
                text = context.getString(R.string.clipboard_empty)
                gravity = Gravity.CENTER
                setPadding(24, 48, 24, 48)
            }
        root.addView(
            recycler,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(
            emptyLabel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            searchKeyboardHost,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
        val arrowExtra = searchKeyboardHost.arrowRowExtraHeight()
        (recycler.layoutParams as FrameLayout.LayoutParams)
            .apply {
                bottomMargin = 0
            }
            .also { recycler.layoutParams = it }
        (emptyLabel.layoutParams as FrameLayout.LayoutParams)
            .apply {
                bottomMargin = keyboardHeight + arrowExtra
            }
            .also { emptyLabel.layoutParams = it }

        adapter =
            ClipboardAdapter(
                history.getItems(),
                onPaste = {
                    onPick(it)
                },
                onTogglePin = {
                    history.togglePin(it.id)
                    refresh()
                },
                onDelete = {
                    history.delete(it.id)
                    refresh()
                },
                onSearchWeb = {
                    onSearchWeb(it)
                },
                onOpenMenu = {
                    showItemDetail(it)
                },
            )
        recycler.adapter = adapter

        ItemTouchHelper(
                object :
                    ItemTouchHelper.SimpleCallback(
                        0,
                        ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
                    ) {
                    override fun onMove(
                        rv: RecyclerView,
                        vh: RecyclerView.ViewHolder,
                        target: RecyclerView.ViewHolder,
                    ) = false

                    override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                        val item = adapter.itemAt(vh.bindingAdapterPosition) ?: return
                        history.delete(item.id)
                        refresh()
                    }
                }
            )
            .attachToRecyclerView(recycler)

        refresh()
        history.setOnChangedListener { refresh() }

        target.removeAllViews()
        val rootHeight = if (panelHeight > 0) panelHeight else ViewGroup.LayoutParams.MATCH_PARENT
        target.addView(
            root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            rootHeight,
        )
        target.visibility = View.VISIBLE
        panel = root
        this.target = target
        // Lock the panel height to the IME window (keyboard) height so it never
        // grows past the screen regardless of how many clipboard rows there are.
        root.post {
            val surface = (target.parent as? ViewGroup)?.findViewById<View>(R.id.keyboardSurface)
            val height = surface?.height ?: 0
            if (height > 0) {
                maxPanelHeight = height
                recycler.requestLayout()
            }
        }
        updatePanelState()
    }

    fun handleKey(key: Key, outputChar: String): Boolean {
        if (state != PanelState.SEARCH || !searchField.hasFocus()) {
            focusSearchField()
        }
        when (key.type) {
            KeyType.CHAR,
            KeyType.COMMA,
            KeyType.PERIOD,
            KeyType.SPACE -> {
                val ch = outputChar.firstOrNull() ?: return true
                if (searchKeyboardHost.handleModifiedChar(ch)) return true
                insertAtCursor(outputChar)
            }
            KeyType.BACKSPACE -> {
                val start = searchField.selectionStart
                val end = searchField.selectionEnd
                if (start != end) {
                    searchField.text.delete(minOf(start, end), maxOf(start, end))
                } else if (start > 0) {
                    searchField.text.delete(start - 1, start)
                }
            }
            else -> return false
        }
        return true
    }

    fun handleBackspace(): Boolean = handleKey(Key(KeyType.BACKSPACE, ""), "")

    /** Replaces the selection with [text] at the caret (append would always go to END). */
    private fun insertAtCursor(text: String) {
        val editable = searchField.text ?: return
        val start = searchField.selectionStart.coerceAtLeast(0)
        val end = searchField.selectionEnd.coerceAtLeast(0)
        if (start != end) {
            editable.delete(minOf(start, end), maxOf(start, end))
        }
        val at = searchField.selectionStart.coerceIn(0, editable.length)
        editable.insert(at, text)
    }

    /** Mirror the main keyboard's hotkeys visibility onto the panel search keyboard. */
    override fun setHotkeysVisible(visible: Boolean) {
        if (!::searchKeyboardHost.isInitialized) return
        searchKeyboardHost.setHotkeysVisible(visible)
        if (state == PanelState.SEARCH) {
            val extra =
                keyboardHeight +
                    searchKeyboardHost.arrowRowExtraHeight() +
                    searchKeyboardHost.hotkeysRowExtraHeight()
            (recycler.layoutParams as FrameLayout.LayoutParams).bottomMargin = extra
            (emptyLabel.layoutParams as FrameLayout.LayoutParams).bottomMargin = extra
            recycler.requestLayout()
            emptyLabel.requestLayout()
        }
    }

    fun handleEnter(): Boolean {
        if (state != PanelState.SEARCH) return false
        state = PanelState.RESULTS
        updatePanelState()
        return true
    }

    private fun focusSearchField() {
        state = PanelState.SEARCH
        searchField.requestFocus()
        searchField.setSelection(searchField.length())
    }

    private fun updatePanelState() {
        if (!::searchField.isInitialized) return
        val searching = state == PanelState.SEARCH
        searchField.visibility = View.VISIBLE
        searchKeyboardHost.visibility = if (searching) View.VISIBLE else View.GONE
        val bottomMargin =
            if (searching) {
                keyboardHeight +
                    searchKeyboardHost.arrowRowExtraHeight() +
                    searchKeyboardHost.hotkeysRowExtraHeight()
            } else {
                0
            }
        (recycler.layoutParams as FrameLayout.LayoutParams)
            .apply {
                this.bottomMargin = bottomMargin
            }
            .also { recycler.layoutParams = it }
        (emptyLabel.layoutParams as FrameLayout.LayoutParams)
            .apply {
                this.bottomMargin = bottomMargin
            }
            .also { emptyLabel.layoutParams = it }
        if (searching) {
            focusSearchFieldWithoutChangingState()
        } else {
            searchField.clearFocus()
        }
        refresh()
        updateListVisibility()
    }

    // SEARCH is a "takeover": only the search bar and keyboard are shown and the
    // rows stay hidden until the user commits with Enter (PanelState.RESULTS),
    // which hides the keyboard and shows the filtered results full-panel.
    private fun updateListVisibility() {
        val listVisible = state != PanelState.SEARCH
        recycler.visibility = if (listVisible) View.VISIBLE else View.GONE
        emptyLabel.visibility =
            if (listVisible && adapter.itemCount == 0) View.VISIBLE else View.GONE
    }

    private fun focusSearchFieldWithoutChangingState() {
        searchField.requestFocus()
        searchField.setSelection(searchField.length())
    }

    fun refresh() {
        val list = filterClipboardItems(history.getItems(), searchQuery)
        // Keep the viewport anchored: a new copy lands at the BOTTOM of the visible order, so
        // DiffUtil can shift or rebind rows underneath a mid-scroll user and snap them to the
        // top. Restore the anchor row after dispatch. (notifyDataSetChanged used to do this
        // implicitly and terribly — it rebound everything, which is what made scrolling feel like
        // loading.)
        val layoutManager = recycler.layoutManager as? LinearLayoutManager
        val anchor = layoutManager?.findFirstVisibleItemPosition() ?: -1
        val offset =
            if (anchor >= 0) {
                layoutManager?.findViewByPosition(anchor)?.top?.minus(recycler.paddingTop) ?: 0
            } else {
                0
            }
        adapter.submit(list)
        if (anchor >= 0 && anchor < list.size) {
            layoutManager?.scrollToPositionWithOffset(anchor, offset)
        }
        emptyLabel.text =
            if (searchQuery.trim().isEmpty()) {
                context.getString(R.string.clipboard_empty)
            } else {
                context.getString(R.string.clipboard_no_matches)
            }
        emptyLabel.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    /**
     * Opens a per-item detail overlay rendered inside the clipboard panel (not a PopupWindow) so it
     * stays within the IME surface. Shows a scrollable preview plus Paste / Pin·Unpin / Search web
     * / Delete actions.
     */
    private fun showItemDetail(item: ClipboardItem) {
        val root = panel as? FrameLayout ?: return
        dismissItemDetail()
        // Hide the search keyboard so the detail action bar (anchored at the same bottom edge)
        // isn't covered by it.
        if (::searchKeyboardHost.isInitialized) searchKeyboardHost.visibility = View.GONE
        val scrim =
            FrameLayout(context).apply {
                setBackgroundColor(0x80000000.toInt())
                setOnClickListener { dismissItemDetail() }
            }
        val menu = LayoutInflater.from(context).inflate(R.layout.clipboard_item_menu, null, false)
        val preview = menu.findViewById<TextView>(R.id.menuPreview)
        val actionPaste = menu.findViewById<TextView>(R.id.actionPaste)
        val actionPin = menu.findViewById<TextView>(R.id.actionPin)
        val actionSearch = menu.findViewById<TextView>(R.id.actionSearch)
        val actionDelete = menu.findViewById<TextView>(R.id.actionDelete)
        preview.text =
            if (item.type == ClipType.IMAGE) {
                context.getString(R.string.clipboard_image_content_description)
            } else {
                val full = item.text.orEmpty()
                // Cap to avoid TextView/links layout blow-ups on very large clips.
                if (full.length > 4000) full.take(4000) + "…" else full
            }
        actionPin.setText(
            if (item.pinned) R.string.clipboard_action_unpin else R.string.clipboard_action_pin
        )
        actionSearch.visibility = if (item.type == ClipType.TEXT) View.VISIBLE else View.GONE
        menu.setOnClickListener { /* consume taps so the scrim does not dismiss */ }
        actionPaste.setOnClickListener {
            dismissItemDetail()
            onPick(item)
        }
        actionPin.setOnClickListener {
            dismissItemDetail()
            onTogglePin(item)
        }
        actionSearch.setOnClickListener {
            dismissItemDetail()
            onSearchWeb(item)
        }
        actionDelete.setOnClickListener {
            dismissItemDetail()
            onDelete(item)
        }
        scrim.addView(
            menu,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
        val params =
            FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                .apply { topMargin = dp(56) }
        root.addView(scrim, params)
        detailView = scrim
        // ScrollView does not honor android:maxHeight, so cap its height to the
        // remaining panel space after the action bar. This keeps the action bar
        // visible for long clips (the preview scrolls) and lets short clips hug
        // their content (no empty space).
        menu.post {
            val scroll = menu.findViewById<ScrollView>(R.id.menuScroll) ?: return@post
            val actionsH =
                context.resources.getDimensionPixelSize(R.dimen.nb_panel_action_bar_height) + dp(1)
            val avail = root.height - params.topMargin - actionsH
            if (avail > 0 && scroll.height > avail) {
                scroll.layoutParams =
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, avail)
                scroll.requestLayout()
            }
        }
    }

    private fun dismissItemDetail() {
        detailView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
        }
        detailView = null
    }

    override fun dismiss() {
        searchController.detach()
        history.removeOnChangedListener()
        dismissItemDetail()
        panel?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
        }
        panel = null
        if (target?.childCount == 0) {
            target?.visibility = View.GONE
        }
        target = null
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
