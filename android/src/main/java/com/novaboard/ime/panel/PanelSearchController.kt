package com.novaboard.ime.panel

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView

/**
 * Hosts the single search field + close button rendered in the prediction strip while any panel
 * (clipboard / gif / emoji) is open. The prediction strip stays visible above the keyboard, so the
 * panel overlay only needs to cover the keyboard region and there is no empty gap. The active panel
 * registers a [Sink] so exactly one panel drives the shared field at a time.
 */
class PanelSearchController(
    private val field: EditText,
    private val closeButton: ImageButton,
) {
    interface Sink {
        fun onTextChanged(query: String)

        fun onFocusChanged(hasFocus: Boolean)

        fun onEditorAction(): Boolean

        fun onCloseRequested()
    }

    private var sink: Sink? = null

    private val textWatcher =
        object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?,
                start: Int,
                count: Int,
                after: Int,
            ) = Unit

            override fun onTextChanged(
                s: CharSequence?,
                start: Int,
                before: Int,
                count: Int,
            ) {
                sink?.onTextChanged(s?.toString().orEmpty())
            }

            override fun afterTextChanged(s: Editable?) = Unit
        }

    private val focusListener = View.OnFocusChangeListener { _, hasFocus ->
        sink?.onFocusChanged(hasFocus)
    }

    private val editorAction = TextView.OnEditorActionListener { _, _, _ ->
        sink?.onEditorAction() ?: false
    }

    init {
        field.addTextChangedListener(textWatcher)
        field.onFocusChangeListener = focusListener
        field.setOnEditorActionListener(editorAction)
        closeButton.setOnClickListener { sink?.onCloseRequested() }
    }

    fun attach(sink: Sink) {
        this.sink = sink
    }

    fun detach() {
        this.sink = null
    }

    fun getField(): EditText = field

    fun clearText() {
        field.setText("")
    }
}
