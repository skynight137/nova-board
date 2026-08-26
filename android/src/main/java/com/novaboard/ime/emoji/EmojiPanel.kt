package com.novaboard.ime.emoji

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.novaboard.ime.R
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.theme.ThemeManager
import com.novaboard.ime.view.KeyboardView

private const val SPAN_COUNT = 8

/**
 * Full Unicode emoji panel: category tabs, search, skin-tone variants (long-press) and recents.
 * Height is bound to the keyboard band ([panelHeight]) so the IME window never exceeds the screen.
 */
class EmojiPanel(
    context: Context,
    private val panelHeight: Int,
    private val onPick: (String) -> Unit,
) {
    private val ctx: Context = ThemeManager.keyboardContext(context)
    private val emojiToItem: Map<String, EmojiItem> = EMOJI_ITEMS.associateBy { it.emoji }

    private var container: ViewGroup? = null
    private var panel: View? = null
    private var recycler: RecyclerView? = null
    private var emojiAdapter: EmojiAdapter? = null
    private var searchField: EditText? = null
    private var searchKeyboard: KeyboardView? = null
    private var tabBar: LinearLayout? = null
    private var popupLayer: FrameLayout? = null
    private val categoryPositions = mutableMapOf<EmojiCategory, Int>()
    private var recentsPosition = -1
    private var searchQuery = ""
    private var activeCategory: EmojiCategory? = null

    fun show(target: ViewGroup) {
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
        content.addView(createSearchBar())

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
        searchKeyboard!!.visibility = View.GONE
        content.addView(
            searchKeyboard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        root.addView(content)

        popupLayer =
            FrameLayout(ctx).apply {
                visibility = View.GONE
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
        target.addView(
            root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        target.visibility = View.VISIBLE
        container = target
        panel = root
        buildBrowseList()
    }

    private fun createSearchBar(): View {
        val row =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setBackgroundColor(ctx.getColor(R.color.kb_background))
            }
        val icon =
            TextView(ctx).apply {
                text = "\ud83d\udd0d"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(ctx.getColor(R.color.kb_toolbar_icon))
                setPadding(dp(8), 0, dp(8), 0)
            }
        searchField =
            EditText(ctx).apply {
                hint = ctx.getString(R.string.emoji_search_hint)
                setHintTextColor(
                    ctx.getColor(R.color.kb_key_text).let {
                        Color.argb(128, Color.red(it), Color.green(it), Color.blue(it))
                    }
                )
                setTextColor(ctx.getColor(R.color.kb_key_text))
                textSize = 16f
                background = null
                isFocusableInTouchMode = true
                setShowSoftInputOnFocus(false)
                addTextChangedListener(
                    object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, p: Int, c: Int, a: Int) =
                            Unit

                        override fun onTextChanged(s: CharSequence?, p: Int, c: Int, a: Int) {
                            searchQuery = s?.toString()?.trim() ?: ""
                            refresh()
                        }

                        override fun afterTextChanged(s: Editable?) = Unit
                    }
                )
                setOnFocusChangeListener { _, hasFocus ->
                    setSearchKeyboardVisible(hasFocus)
                    if (hasFocus) setActiveCategory(null)
                }
                setOnEditorActionListener { _, actionId, _ ->
                    if (
                        actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_NULL
                    ) {
                        clearFocus()
                        true
                    } else {
                        false
                    }
                }
            }
        val close =
            android.widget.ImageButton(ctx).apply {
                setImageResource(R.drawable.ic_arrow_back)
                contentDescription = ctx.getString(R.string.emoji_panel_close)
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(ctx.getColor(R.color.kb_toolbar_icon))
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                setOnClickListener { dismiss() }
            }
        row.addView(icon)
        row.addView(
            searchField,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        row.addView(close)
        return row
    }

    private fun createTabBar(): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setBackgroundColor(ctx.getColor(R.color.kb_background))
            EmojiCategory.DISPLAY_ORDER.forEach { cat ->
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
        val kw =
            KeyboardView(ctx).apply {
                listener =
                    object : KeyboardView.OnKeyListener {
                        override fun onKey(key: Key, outputChar: String) {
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
                            searchField?.clearFocus()
                        }

                        override fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean) {
                            setShiftState(shiftOn, capsLock)
                        }

                        override fun onSwitchToSymbols() {
                            setPage(KeyboardLayouts.symbols(showNumberRow()))
                        }

                        override fun onSwitchToLetters() {
                            setPage(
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
            }
        kw.applyPreferences()
        kw.setPage(
            if (showNumberRow()) KeyboardLayouts.letters
            else KeyboardLayouts.lettersWithoutNumberRow
        )
        return kw
    }

    private fun showNumberRow(): Boolean =
        KeyboardPreferences.getBoolean(ctx, KeyboardPreferences.SHOW_NUMBER_ROW)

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

    private fun setSearchKeyboardVisible(visible: Boolean) {
        searchKeyboard?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun refresh() {
        if (searchQuery.isEmpty()) buildBrowseList() else buildSearchList(searchQuery)
    }

    private fun buildBrowseList() {
        val rows = mutableListOf<Row>()
        categoryPositions.clear()
        val recents = EmojiRecents.get(ctx)
        if (recents.isNotEmpty()) {
            recentsPosition = rows.size
            rows.add(Row.Header(ctx.getString(R.string.emoji_category_recents)))
            recents.forEach { emoji ->
                val item =
                    emojiToItem[emoji] ?: EmojiItem(emoji, emoji, EmojiCategory.SMILEYS, false)
                rows.add(Row.Emoji(item))
            }
        }
        EmojiCategory.DISPLAY_ORDER.forEach { cat ->
            val items = EMOJI_BY_CATEGORY[cat] ?: return@forEach
            categoryPositions[cat] = rows.size
            rows.add(Row.Header(categoryLabel(cat)))
            items.forEach { rows.add(Row.Emoji(it)) }
        }
        emojiAdapter?.submit(rows)
    }

    private fun buildSearchList(query: String) {
        val q = query.lowercase()
        val matches = EMOJI_ITEMS.filter { it.name.lowercase().contains(q) }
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

    private fun showTonePopup(base: EmojiItem) {
        val layer = popupLayer ?: return
        layer.removeAllViews()
        val scrim =
            FrameLayout(ctx).apply {
                setBackgroundColor(Color.parseColor("#80000000"))
                setOnClickListener { hidePopup() }
            }
        val card =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = ColorDrawable(ctx.getColor(R.color.kb_background))
                val params =
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    )
                params.gravity = Gravity.CENTER
                layoutParams = params
            }
        val options =
            listOf(base.emoji) + (0 until SKIN_TONES.size).map { withSkinTone(base.emoji, it) }
        options.forEach { emoji ->
            card.addView(
                TextView(ctx).apply {
                    text = emoji
                    textSize = 30f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        pick(emoji)
                        hidePopup()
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
        layer.visibility = View.VISIBLE
    }

    private fun hidePopup() {
        popupLayer?.removeAllViews()
        popupLayer?.visibility = View.GONE
    }

    fun dismiss() {
        hidePopup()
        panel?.let { container?.removeView(it) }
        container?.visibility = View.GONE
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
        data class Header(val title: String) : Row()

        data class Emoji(val item: EmojiItem) : Row()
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
                    view.text = row.title
                }
                is Row.Emoji -> {
                    val item = row.item
                    view.text = item.emoji
                    view.contentDescription = ctx.getString(R.string.emoji_item, item.emoji)
                    view.setOnClickListener { pick(item.emoji) }
                    view.setOnLongClickListener {
                        if (item.supportsTone) {
                            showTonePopup(item)
                            true
                        } else {
                            false
                        }
                    }
                }
            }
        }
    }
}
