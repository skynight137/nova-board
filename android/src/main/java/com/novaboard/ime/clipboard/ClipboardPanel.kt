package com.novaboard.ime.clipboard

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.novaboard.ime.R
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType
import com.novaboard.ime.model.KeyboardLayouts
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
    private val onPick: (ClipboardItem) -> Unit,
    private val onTogglePin: (ClipboardItem) -> Unit,
    private val onDelete: (ClipboardItem) -> Unit,
    private val onSearchWeb: (ClipboardItem) -> Unit,
    private val onClose: () -> Unit,
) {
    private var panel: View? = null
    private var detailView: View? = null
    private var target: ViewGroup? = null
    private lateinit var adapter: ClipboardAdapter
    private lateinit var emptyLabel: TextView
    private lateinit var searchField: EditText
    private lateinit var searchKeyboard: KeyboardView
    private lateinit var title: TextView
    private lateinit var searchAction: TextView
    private lateinit var recycler: RecyclerView
    private var keyboardHeight = 0
    private var maxPanelHeight = 0
    private var searchQuery = ""
    private var state = PanelState.NORMAL

    private enum class PanelState {
        NORMAL,
        SEARCH,
        RESULTS,
    }

    fun show(target: ViewGroup) {
        dismiss()
        // Lock the panel to the keyboard-area height up front so the IME window
        // never resizes (and never exceeds the screen) no matter how many rows
        // the list has. This must be set before the first measure pass.
        if (panelHeight > 0) maxPanelHeight = panelHeight
        val root = FrameLayout(context)
        val header =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(context.getColor(R.color.kb_background))
            }
        val backButton =
            TextView(context).apply {
                text = "‹"
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.kb_key_text))
                minHeight = dp(56)
                setPadding(dp(16), 0, dp(12), 0)
                contentDescription = context.getString(R.string.clipboard_back_to_keyboard)
                setOnClickListener {
                    if (state == PanelState.NORMAL) {
                        onClose()
                    } else {
                        // Returning to the normal list clears the search so the
                        // panel shows the full clipboard, not the last filter.
                        searchQuery = ""
                        searchField.setText("")
                        state = PanelState.NORMAL
                        updatePanelState()
                    }
                }
            }
        title =
            TextView(context).apply {
                text = context.getString(R.string.clipboard_title)
                textSize = 20f
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(context.getColor(R.color.kb_key_text))
            }
        searchField =
            EditText(context).apply {
                hint = context.getString(R.string.clipboard_search_hint)
                setSingleLine(true)
                setText(searchQuery)
                setPadding(dp(12), 0, dp(12), 0)
                contentDescription = context.getString(R.string.clipboard_search_hint)
                isFocusable = true
                isFocusableInTouchMode = true
                showSoftInputOnFocus = false
                visibility = View.GONE
            }
        searchAction =
            TextView(context).apply {
                text = "⌕"
                textSize = 30f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.kb_key_text))
                contentDescription = context.getString(R.string.clipboard_search)
                setPadding(dp(8), 0, dp(16), 0)
                setOnClickListener {
                    state = PanelState.SEARCH
                    updatePanelState()
                }
            }
        searchKeyboard =
            KeyboardView(context).apply {
                listener =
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
                            setShiftState(shiftOn, capsLock)
                        }

                        override fun onSwitchToSymbols() {
                            setPage(
                                KeyboardLayouts.symbols(
                                    KeyboardPreferences.getBoolean(
                                        context,
                                        KeyboardPreferences.SHOW_NUMBER_ROW,
                                    )
                                )
                            )
                        }

                        override fun onSwitchToLetters() {
                            setPage(
                                if (
                                    KeyboardPreferences.getBoolean(
                                        context,
                                        KeyboardPreferences.SHOW_NUMBER_ROW,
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
                applyPreferences()
                setPage(
                    if (
                        KeyboardPreferences.getBoolean(
                            context,
                            KeyboardPreferences.SHOW_NUMBER_ROW,
                        )
                    ) {
                        KeyboardLayouts.letters
                    } else {
                        KeyboardLayouts.lettersWithoutNumberRow
                    }
                )
            }
        header.addView(
            backButton,
            LinearLayout.LayoutParams(dp(52), dp(56)),
        )
        header.addView(
            title,
            LinearLayout.LayoutParams(0, dp(56), 1f),
        )
        header.addView(
            searchField,
            LinearLayout.LayoutParams(0, dp(56), 1f),
        )
        header.addView(
            searchAction,
            LinearLayout.LayoutParams(dp(64), dp(56)),
        )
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
        root.addView(header, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        (recycler.layoutParams as FrameLayout.LayoutParams)
            .apply {
                topMargin = dp(56)
            }
            .also { recycler.layoutParams = it }
        root.addView(
            emptyLabel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        (emptyLabel.layoutParams as FrameLayout.LayoutParams)
            .apply {
                topMargin = dp(56)
            }
            .also { emptyLabel.layoutParams = it }
        root.addView(
            searchKeyboard,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
        val keyboardRows =
            if (
                KeyboardPreferences.getBoolean(
                    context,
                    KeyboardPreferences.SHOW_NUMBER_ROW,
                )
            ) {
                5
            } else {
                4
            }
        keyboardHeight = dp(keyboardRows * 58)
        (recycler.layoutParams as FrameLayout.LayoutParams)
            .apply {
                bottomMargin = 0
            }
            .also { recycler.layoutParams = it }
        (emptyLabel.layoutParams as FrameLayout.LayoutParams)
            .apply {
                bottomMargin = keyboardHeight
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
        searchField.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString().orEmpty()
                    refresh()
                    updateListVisibility()
                }

                override fun afterTextChanged(s: Editable?) = Unit
            }
        )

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
            val kbRoot = (target.parent as? ViewGroup)?.findViewById<View>(R.id.keyboardRoot)
            val height = kbRoot?.height ?: 0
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
            KeyType.SPACE -> searchField.append(outputChar)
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
        title.visibility = if (searching) View.GONE else View.VISIBLE
        title.text =
            context.getString(
                if (state == PanelState.RESULTS) R.string.clipboard_search_results
                else R.string.clipboard_title
            )
        searchField.visibility = if (searching) View.VISIBLE else View.GONE
        searchAction.visibility = if (searching) View.GONE else View.VISIBLE
        searchKeyboard.visibility = if (searching) View.VISIBLE else View.GONE
        val bottomMargin = if (searching) keyboardHeight else 0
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
        adapter.submit(list)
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
    }

    private fun dismissItemDetail() {
        detailView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
        }
        detailView = null
    }

    fun dismiss() {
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
