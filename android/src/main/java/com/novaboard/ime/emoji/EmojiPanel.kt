package com.novaboard.ime.emoji

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.panel.KeyboardPanel
import com.novaboard.ime.panel.PanelSearchController
import com.novaboard.ime.panel.PanelSearchKeyboard
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.theme.ThemeManager
import com.novaboard.ime.view.KeyboardView

private const val SPAN_COUNT = 8

private enum class EmojiSearchState {
    BROWSE,
    SEARCH,
    RESULTS,
}

/**
 * Full Unicode emoji panel: category tabs, search, skin-tone variants (long-press) and recents.
 * Height is bound to the keyboard band ([panelHeight]) so the IME window never exceeds the screen.
 */
class EmojiPanel(
    context: Context,
    private val searchController: PanelSearchController,
    private val panelHeight: Int,
    private val onPick: (String) -> Unit,
    private val onClose: () -> Unit = {},
) : KeyboardPanel {
    private val ctx: Context = ThemeManager.keyboardContext(context)
    private val emojiToItem: Map<String, EmojiItem> = EMOJI_ITEMS.associateBy { it.emoji }

    private var container: ViewGroup? = null
    private var panel: View? = null
    private var recycler: RecyclerView? = null
    private var emojiAdapter: EmojiAdapter? = null
    private var searchField: EditText? = null
    private var searchKeyboard: KeyboardView? = null
    private var searchKeyboardHost: PanelSearchKeyboard? = null

    /** When set (>0), overrides the computed key-area height with the measured main keyboard. */
    var searchKeyboardHeightOverride = 0
    private var tabBar: LinearLayout? = null
    private var popupLayer: FrameLayout? = null
    private val categoryPositions = mutableMapOf<EmojiCategory, Int>()
    private var recentsPosition = -1
    private var searchQuery = ""
    private var activeCategory: EmojiCategory? = null
    private var searchState = EmojiSearchState.BROWSE

    override fun show(target: ViewGroup) {
        val root =
            FrameLayout(ctx).apply {
                setBackgroundColor(ctx.getColor(R.color.kb_background))
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        if (panelHeight > 0) panelHeight else ViewGroup.LayoutParams.MATCH_PARENT,
                    )
            }

        val content =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
            }
        searchField = searchController.getField()
        searchController.attach(
            object : PanelSearchController.Sink {
                override fun onTextChanged(query: String) {
                    searchQuery = query.trim()
                    refresh()
                }

                override fun onFocusChanged(hasFocus: Boolean) {
                    if (hasFocus) {
                        searchState = EmojiSearchState.SEARCH
                        updateEmojiSearchUi()
                    }
                }

                override fun onEditorAction(): Boolean {
                    commitEmojiSearch()
                    return true
                }

                override fun onCloseRequested() {
                    if (searchState != EmojiSearchState.BROWSE) resetEmojiSearch() else onClose()
                }
            }
        )
        searchField?.apply {
            // Listeners are wired by PanelSearchController; nothing extra here.
        }

        recycler =
            RecyclerView(ctx).apply {
                layoutManager =
                    GridLayoutManager(ctx, SPAN_COUNT).apply {
                        spanSizeLookup =
                            object : GridLayoutManager.SpanSizeLookup() {
                                override fun getSpanSize(position: Int): Int =
                                    if (emojiAdapter?.isHeader(position) == true) SPAN_COUNT else 1
                            }
                    }
                clipToPadding = false
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
        emojiAdapter = EmojiAdapter()
        recycler!!.adapter = emojiAdapter
        content.addView(
            recycler,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f },
        )

        tabBar = createTabBar()
        content.addView(tabBar)

        searchKeyboard = createSearchKeyboard()
        searchKeyboardHost?.isVisible = false
        content.addView(
            searchKeyboardHost,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        root.addView(content)

        popupLayer =
            FrameLayout(ctx).apply {
                isVisible = false
                isClickable = true
                isFocusable = true
            }
        root.addView(
            popupLayer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        target.removeAllViews()
        val rootHeight = if (panelHeight > 0) panelHeight else ViewGroup.LayoutParams.MATCH_PARENT
        target.addView(
            root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            rootHeight,
        )
        target.isVisible = true
        container = target
        panel = root
        buildBrowseList()
    }

    private fun createTabBar(): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setBackgroundColor(ctx.getColor(R.color.kb_background))
            EmojiCategory.DISPLAY_ORDER.filter {
                    EmojiSupport.supportedByCategory().containsKey(it)
                }
                .forEach { cat ->
                    addView(
                        TextView(ctx).apply {
                            text = cat.icon
                            textSize = 22f
                            gravity = Gravity.CENTER
                            setPadding(dp(8), dp(4), dp(8), dp(4))
                            setTextColor(ctx.getColor(R.color.kb_toolbar_icon))
                            tag = cat
                            setOnClickListener { onCategorySelected(cat) }
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            weight = 1f
                        },
                    )
                }
        }

    private fun createSearchKeyboard(): KeyboardView {
        val rows = if (showNumberRow()) 5 else 4
        val density = ctx.resources.displayMetrics.density
        val heightScale = KeyboardPreferences.getKeyboardHeightScale(ctx) / 100f
        val fallback = (rows * AppConfig.KEY_ROW_HEIGHT_DP * heightScale * density).toInt()
        val keyboardHeightPx =
            if (searchKeyboardHeightOverride > 0) searchKeyboardHeightOverride else fallback
        val host =
            PanelSearchKeyboard(
                ctx,
                searchField ?: EditText(ctx),
                keyboardHeightPx,
                KeyboardPreferences.getBoolean(ctx, AppConfig.SHOW_ARROW_KEYS),
            )
        searchKeyboardHost = host
        val kw = host.keyboardView
        kw.listener =
            object : KeyboardView.OnKeyListener {
                override fun onKey(key: Key, outputChar: String) {
                    val ch = outputChar.firstOrNull()
                    if (ch != null && searchKeyboardHost?.handleModifiedChar(ch) == true) {
                        refresh()
                        return
                    }
                    searchField?.append(outputChar)
                    refresh()
                }

                override fun onBackspace() {
                    val field = searchField ?: return
                    val text = field.text?.toString().orEmpty()
                    if (text.isNotEmpty()) {
                        field.setText(text.substring(0, text.length - 1))
                        field.setSelection(field.text?.length ?: 0)
                        refresh()
                    }
                }

                override fun onEnter() {
                    commitEmojiSearch()
                }

                override fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean) {
                    kw.setShiftState(shiftOn, capsLock)
                }

                override fun onSwitchToSymbols() {
                    // KeyboardView already set the requested symbols page (1/2/3);
                    // forcing page 1 here made pages 2 and 3 unreachable in panels.
                }

                override fun onSwitchToLetters() {
                    kw.setPage(
                        if (showNumberRow()) KeyboardLayouts.letters
                        else KeyboardLayouts.lettersWithoutNumberRow
                    )
                }

                override fun onEmoji() = Unit

                override fun onCursorMove(direction: Int) = Unit

                override fun onQuickDelete(): Int {
                    searchField?.setText("")
                    refresh()
                    return 0
                }
            }
        return kw
    }

    private fun showNumberRow(): Boolean =
        KeyboardPreferences.getBoolean(ctx, AppConfig.SHOW_NUMBER_ROW)

    private fun onCategorySelected(cat: EmojiCategory) {
        searchField?.setText("")
        searchField?.clearFocus()
        searchQuery = ""
        setActiveCategory(cat)
        buildBrowseList()
        val pos = categoryPositions[cat] ?: -1
        if (pos >= 0) recycler?.scrollToPosition(pos)
    }

    private fun setActiveCategory(cat: EmojiCategory?) {
        activeCategory = cat
        val tb = tabBar ?: return
        for (i in 0 until tb.childCount) {
            val view = tb.getChildAt(i)
            val isActive = (view.tag as? EmojiCategory) == cat
            view.setBackgroundColor(
                if (isActive) {
                    ctx.getColor(R.color.kb_background).let {
                        Color.argb(60, Color.red(it), Color.green(it), Color.blue(it))
                    }
                } else {
                    Color.TRANSPARENT
                }
            )
        }
    }

    private fun commitEmojiSearch() {
        searchState = EmojiSearchState.RESULTS
        searchField?.clearFocus()
        updateEmojiSearchUi()
    }

    private fun resetEmojiSearch() {
        searchQuery = ""
        searchField?.setText("")
        searchState = EmojiSearchState.BROWSE
        searchField?.clearFocus()
        updateEmojiSearchUi()
    }

    private fun updateEmojiSearchUi() {
        val searching = searchState == EmojiSearchState.SEARCH
        recycler?.isVisible = !searching
        tabBar?.isVisible = !searching
        searchKeyboardHost?.isVisible = searching
        if (!searching) refresh()
    }

    /** Mirror the main keyboard's hotkeys visibility onto the panel search keyboard. */
    override fun setHotkeysVisible(visible: Boolean) {
        searchKeyboardHost?.setHotkeysVisible(visible)
    }

    private fun refresh() {
        if (searchQuery.isEmpty()) buildBrowseList() else buildSearchList(searchQuery)
    }

    private fun buildBrowseList() {
        val rows = mutableListOf<Row>()
        categoryPositions.clear()
        val recents = EmojiRecents.get(ctx).filter { EmojiSupport.isSupported(it) }
        if (recents.isNotEmpty()) {
            recentsPosition = rows.size
            rows.add(
                Row.Header(ctx.getString(R.string.emoji_category_recents), clearRecents = true)
            )
            recents.forEach { emoji ->
                val item =
                    emojiToItem[emoji] ?: EmojiItem(emoji, emoji, EmojiCategory.SMILEYS, false)
                rows.add(Row.Emoji(item, isRecent = true))
            }
        }
        val byCategory = EmojiSupport.supportedByCategory()
        EmojiCategory.DISPLAY_ORDER.forEach { cat ->
            val items = byCategory[cat] ?: return@forEach
            categoryPositions[cat] = rows.size
            rows.add(Row.Header(categoryLabel(cat)))
            items.forEach { rows.add(Row.Emoji(it)) }
        }
        emojiAdapter?.submit(rows)
    }

    private fun buildSearchList(query: String) {
        val q = query.lowercase()
        val matches = EmojiSupport.supportedItems().filter { emojiMatchesSearch(it, q) }
        emojiAdapter?.submit(matches.map { Row.Emoji(it) })
    }

    private fun categoryLabel(cat: EmojiCategory): String =
        when (cat) {
            EmojiCategory.SMILEYS -> ctx.getString(R.string.emoji_category_smileys)
            EmojiCategory.PEOPLE -> ctx.getString(R.string.emoji_category_people)
            EmojiCategory.NATURE -> ctx.getString(R.string.emoji_category_nature)
            EmojiCategory.FOOD -> ctx.getString(R.string.emoji_category_food)
            EmojiCategory.TRAVEL -> ctx.getString(R.string.emoji_category_travel)
            EmojiCategory.ACTIVITIES -> ctx.getString(R.string.emoji_category_activities)
            EmojiCategory.OBJECTS -> ctx.getString(R.string.emoji_category_objects)
            EmojiCategory.SYMBOLS -> ctx.getString(R.string.emoji_category_symbols)
            EmojiCategory.FLAGS -> ctx.getString(R.string.emoji_category_flags)
        }

    private fun pick(emoji: String) {
        EmojiRecents.add(ctx, emoji)
        onPick(emoji)
    }

    /** Last skin tone chosen in the long-press popup; -1 = base emoji. Stored in the main
     * prefs file so it travels with backup. */
    private fun storedSkinTone(): Int =
        ctx.getSharedPreferences("novaboard_prefs", Context.MODE_PRIVATE)
            .getInt(AppConfig.EMOJI_SKIN_TONE, -1)

    private fun storeSkinTone(tone: Int) {
        ctx.getSharedPreferences("novaboard_prefs", Context.MODE_PRIVATE)
            .edit { putInt(AppConfig.EMOJI_SKIN_TONE, tone) }
    }

    private fun displayEmoji(item: EmojiItem): String =
        if (item.supportsTone) withSkinTone(item.emoji, storedSkinTone()) else item.emoji

    private fun showTonePopup(base: EmojiItem) {
        val layer = popupLayer ?: return
        layer.removeAllViews()
        val scrim =
            FrameLayout(ctx).apply {
                setBackgroundColor("#80000000".toColorInt())
                setOnClickListener { hidePopup() }
            }
        val card =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = ctx.getColor(R.color.kb_background).toDrawable()
                val params =
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    )
                params.gravity = Gravity.CENTER
                layoutParams = params
            }
        val options =
            listOf(-1 to base.emoji) +
                (0 until SKIN_TONES.size).map { it to withSkinTone(base.emoji, it) }
        options.forEach { (tone, emoji) ->
            card.addView(
                TextView(ctx).apply {
                    text = emoji
                    textSize = 30f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        storeSkinTone(tone)
                        pick(emoji)
                        hidePopup()
                        refresh()
                    }
                }
            )
        }
        scrim.addView(card)
        layer.addView(
            scrim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        layer.isVisible = true
    }

    private fun hidePopup() {
        popupLayer?.removeAllViews()
        popupLayer?.isVisible = false
    }

    override fun dismiss() {
        searchController.detach()
        hidePopup()
        panel?.let { container?.removeView(it) }
        container?.isVisible = false
        panel = null
        container = null
        recycler = null
        emojiAdapter = null
        searchKeyboard = null
        tabBar = null
        popupLayer = null
    }

    private fun dp(value: Int): Int = (value * ctx.resources.displayMetrics.density).toInt()

    private sealed class Row {
        data class Header(val title: String, val clearRecents: Boolean = false) : Row()

        data class Emoji(val item: EmojiItem, val isRecent: Boolean = false) : Row()
    }

    private inner class EmojiAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val rows = mutableListOf<Row>()

        fun submit(list: List<Row>) {
            rows.clear()
            rows.addAll(list)
            notifyDataSetChanged()
        }

        fun isHeader(position: Int): Boolean = rows.getOrNull(position) is Row.Header

        override fun getItemViewType(position: Int): Int =
            if (rows[position] is Row.Header) 0 else 1

        override fun getItemCount(): Int = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == 0) {
                val v =
                    TextView(ctx).apply {
                        textSize = 14f
                        setTextColor(ctx.getColor(R.color.kb_key_text))
                        setPadding(dp(8), dp(12), dp(8), dp(4))
                    }
                object : RecyclerView.ViewHolder(v) {}
            } else {
                val v =
                    TextView(ctx).apply {
                        textSize = 30f
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                        setTextColor(ctx.getColor(R.color.kb_key_text))
                        setPadding(dp(2), dp(2), dp(2), dp(2))
                    }
                object : RecyclerView.ViewHolder(v) {}
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = rows[position]
            val view = holder.itemView as TextView
            when (row) {
                is Row.Header -> {
                    view.text =
                        if (row.clearRecents) {
                            row.title + "  ✕"
                        } else {
                            row.title
                        }
                    view.contentDescription =
                        if (row.clearRecents) {
                            ctx.getString(R.string.emoji_recents_clear)
                        } else {
                            row.title
                        }
                    view.setOnClickListener(
                        if (row.clearRecents) {
                            {
                                EmojiRecents.clear(ctx)
                                Toast.makeText(
                                        ctx,
                                        R.string.emoji_recents_cleared,
                                        Toast.LENGTH_SHORT,
                                    )
                                    .show()
                                refresh()
                            }
                        } else {
                            null
                        }
                    )
                    view.setOnLongClickListener(null)
                }
                is Row.Emoji -> {
                    val item = row.item
                    val shown = if (row.isRecent) item.emoji else displayEmoji(item)
                    view.text = shown
                    view.contentDescription = ctx.getString(R.string.emoji_item, shown)
                    view.setOnClickListener { pick(shown) }
                    view.setOnLongClickListener {
                        when {
                            row.isRecent -> {
                                EmojiRecents.remove(ctx, item.emoji)
                                Toast.makeText(
                                        ctx,
                                        R.string.emoji_recent_removed,
                                        Toast.LENGTH_SHORT,
                                    )
                                    .show()
                                refresh()
                                true
                            }
                            item.supportsTone -> {
                                showTonePopup(item)
                                true
                            }
                            else -> false
                        }
                    }
                }
            }
        }
    }
}
