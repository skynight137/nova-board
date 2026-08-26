package com.novaboard.ime.panel

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import com.novaboard.ime.R
import com.novaboard.ime.theme.ThemeManager

/**
 * Shared chrome for in-IME panels (clipboard / gif / emoji) so layout, navigation and search
 * placement stay consistent: a left close button and a top, always-visible search field. Each panel
 * wires the close action and the search-field focus (to reveal its own embedded keyboard) itself.
 */
object PanelChrome {
    data class Header(
        val view: LinearLayout,
        val closeButton: ImageButton,
        val searchField: EditText,
    )

    fun create(
        context: Context,
        closeContentDescription: String,
        searchHint: String,
    ): Header {
        val ctx = ThemeManager.keyboardContext(context)
        val dp = { v: Int -> (v * ctx.resources.displayMetrics.density).toInt() }
        val header =
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(ctx.getColor(R.color.kb_background))
            }
        val close =
            ImageButton(ctx).apply {
                setImageResource(R.drawable.ic_arrow_back)
                contentDescription = closeContentDescription
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(ctx.getColor(R.color.kb_toolbar_icon))
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                minimumWidth = dp(56)
                minimumHeight = dp(56)
            }
        header.addView(close, LinearLayout.LayoutParams(dp(56), dp(56)))
        val search =
            EditText(ctx).apply {
                hint = searchHint
                setSingleLine(true)
                showSoftInputOnFocus = false
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(dp(16), 0, dp(16), 0)
                contentDescription = searchHint
                textSize = 16f
                background = null
                setTextColor(ctx.getColor(R.color.kb_key_text))
                setHintTextColor(dimOf(ctx, R.color.kb_key_text))
            }
        header.addView(search, LinearLayout.LayoutParams(0, dp(56), 1f))
        return Header(header, close, search)
    }

    private fun dimOf(ctx: Context, colorRes: Int): Int {
        val c = ctx.getColor(colorRes)
        return Color.argb(140, Color.red(c), Color.green(c), Color.blue(c))
    }
}
