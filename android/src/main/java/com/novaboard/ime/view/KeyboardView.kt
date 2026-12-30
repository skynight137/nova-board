package com.novaboard.ime.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyRow
import com.novaboard.ime.model.KeyType
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.model.KeyboardPage
import com.novaboard.ime.model.NumberAlternates
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.util.AppLog

/**
 * Renders the number row, QWERTY letters and the bottom row (matches sections 3-4 of the requested
 * layout; the tools/suggestion strip and cursor-arrow row live in the surrounding XML container
 * since they're simple/toggleable).
 */
class KeyboardView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface OnKeyListener {
        fun onKey(key: Key, outputChar: String)

        fun onBackspace()

        fun onEnter()

        fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean)

        fun onSwitchToSymbols()

        fun onSwitchToLetters()

        fun onEmoji()

        fun onCursorMove(direction: Int)

        fun onQuickDelete(): Int

        /**
         * Called when the backspace gesture ends, so the listener can drop deletions it has already
         * queued but not yet delivered.
         *
         * A word delete on an editor whose buffer is only observable through surrounding text is
         * delivered as one spaced DEL key event per character, and those events are posted on the
         * service's own handler — the view cancelling its long-press repeat cannot reach them. A
         * 20-character word therefore keeps deleting for ~1.6s after the finger lifts. Default is a
         * no-op so panel keyboards reusing this listener stay unaffected.
         */
        fun onDeleteGestureEnded() = Unit

        /**
         * Called when a slide across the letter keys completes. [trail] is the visited key sequence
         * (lowercase letters, consecutive repeats preserved). Returns true when the trail was
         * committed, so the view only consumes one-shot shift for gestures that typed. Default
         * returns false so panel keyboards reusing this listener ignore gestures.
         */
        fun onGesture(trail: String, capitalize: Boolean): Boolean = false
    }

    var listener: OnKeyListener? = null

    /** Panel search keyboards and the settings preview opt out of gesture capture. */
    var gestureTypingAllowed = true

    private var page: KeyboardPage = KeyboardLayouts.letters
    private var shiftOn = false
    private var capsLock = false

    private var measuredRowHeight = 58 * resources.displayMetrics.density
    private var heightScale = 1f

    private val rowHeight
        get() = measuredRowHeight

    private val keyMargin = 3 * resources.displayMetrics.density

    private val keyPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = themeColor(R.color.kb_key_bg)
        }
    private val specialKeyPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = themeColor(R.color.kb_key_bg_special)
        }
    private val pressedPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = themeColor(R.color.kb_key_pressed)
        }
    private val lockedKeyPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = themeColor(R.color.kb_accent_pressed)
        }
    private val keyBorderPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = themeColor(R.color.kb_key_border)
            style = Paint.Style.STROKE
            strokeWidth = resources.displayMetrics.density
        }
    private val textPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = themeColor(R.color.kb_key_text)
            textSize = 20 * resources.displayMetrics.scaledDensity
            textAlign = Paint.Align.CENTER
            typeface =
                android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            isFakeBoldText = true
        }

    private fun themeColor(resId: Int) = resources.getColor(resId, context.theme)

    /** Flattened hit-test geometry, rebuilt whenever the page or view size changes. */
    private data class Hit(val key: Key, val rect: RectF)

    private var hitRects: List<Hit> = emptyList()
    private var pressedHit: Hit? = null

    /**
     * Keys recorded into the current combo; painted in the locked color so the user sees exactly
     * which keys they are combining.
     */
    private val comboHighlightKeys = mutableSetOf<Key>()

    internal fun addComboHighlight(key: Key) {
        if (comboHighlightKeys.add(key)) invalidate()
    }

    internal fun clearComboHighlights() {
        if (comboHighlightKeys.isNotEmpty()) {
            comboHighlightKeys.clear()
            invalidate()
        }
    }

    private val pointerHits = mutableMapOf<Int, Hit>()
    private var primaryPointerId = MotionEvent.INVALID_POINTER_ID

    private val longPressHandler = Handler(Looper.getMainLooper())

    // (Historical) per-event spacing NovaBoardService once used to pre-queue foreign/terminal DEL
    // bursts. The service now drains one DEL per repeat tick instead, so the full-burst wait below
    // (queued > 1) is a defensive leftover and no longer taken.
    private val keyPreviewPopups = mutableMapOf<Int, PopupWindow>()
    private var lastDoubleTapTime = 0L
    private var keyPopups = true
    private var keypressSound = false
    private var keypressVibration = false
    private var showEmojiKey = true
    private var cursorControl = true
    private var quickDelete = true
    private var quickDeleteTriggered = false
    private var cursorDragLastX = 0f
    private var deleteRepeatRunnable: Runnable? = null
    private var alternatesRunnable: Runnable? = null
    private var alternatesPopup: PopupWindow? = null
    private var alternatesCells: List<TextView> = emptyList()
    private var alternatesValues: List<String> = emptyList()
    private var alternatesKey: Key? = null
    private var alternatesSelected = 0
    private var alternatesPopupLeft = 0
    private var alternatesCellWidth = 0
    private var deleteRepeatTriggered = false
    private var gestureTyping = false
    private var gestureActive = false

    /** A second finger landing mid-press means fast two-thumb typing, not a slide:
     * gesture interpretation is suppressed for the rest of this touch sequence. */
    private var gestureSuppressed = false
    private val gestureTrail = StringBuilder()
    private var gestureStartHit: Hit? = null
    private var gestureLastHit: Hit? = null
    private var gestureStartX = 0f
    private var gestureStartY = 0f
    private val gesturePath = Path()
    private val gesturePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = themeColor(R.color.kb_key_pressed)
            style = Paint.Style.STROKE
            strokeWidth = 4 * resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    private val audioManager by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    private var toneGenerator: ToneGenerator? = null

    override fun performClick(): Boolean {
        super.performClick()
        pressedHit?.key?.takeIf { it.type != KeyType.BACKSPACE }?.let(::handleKeyUp)
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val availableHeight = MeasureSpec.getSize(heightMeasureSpec)
        measuredRowHeight = 58 * resources.displayMetrics.density * heightScale
        if (heightMode != MeasureSpec.UNSPECIFIED && availableHeight > 0) {
            val density = resources.displayMetrics.density
            val preferredMinimum = 48 * density * heightScale
            val compactMinimum = 36 * density * heightScale
            val maximum = 64 * density * heightScale
            val availablePerRow = availableHeight / page.rows.size.toFloat()
            measuredRowHeight =
                if (availablePerRow >= preferredMinimum) {
                    availablePerRow.coerceAtMost(maximum)
                } else {
                    availablePerRow.coerceAtLeast(compactMinimum.coerceAtMost(availablePerRow))
                }
        }
        val desiredHeight = (rowHeight * page.rows.size).toInt()
        val measuredHeight =
            if (heightMode == MeasureSpec.AT_MOST && availableHeight > 0) {
                desiredHeight.coerceAtMost(availableHeight)
            } else {
                desiredHeight
            }
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), measuredHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildHitRects(w)
    }

    /** Swap the visible page (letters <-> symbols) and re-layout. */
    fun setPage(newPage: KeyboardPage) {
        page = newPage
        rebuildHitRects(width.takeIf { it > 0 } ?: return)
        requestLayout()
        invalidate()
    }

    fun applyPreferences() {
        heightScale = KeyboardPreferences.getKeyboardHeightScale(context) / 100f
        keyPopups = KeyboardPreferences.getBoolean(context, AppConfig.KEY_POPUPS)
        textPaint.textSize = 20f * resources.displayMetrics.scaledDensity
        keypressSound = KeyboardPreferences.getBoolean(context, AppConfig.SOUND_ON_KEYPRESS)
        keypressVibration = KeyboardPreferences.getBoolean(context, AppConfig.VIBRATION_ON_KEYPRESS)
        showEmojiKey = KeyboardPreferences.getBoolean(context, AppConfig.DEDICATED_EMOJI_KEY)
        cursorControl = KeyboardPreferences.getBoolean(context, AppConfig.CURSOR_CONTROL)
        quickDelete = KeyboardPreferences.getBoolean(context, AppConfig.QUICK_DELETE)
        gestureTyping = KeyboardPreferences.getBoolean(context, AppConfig.GESTURE_TYPING)
        resetGestureState()
        rebuildHitRects(width.takeIf { it > 0 } ?: return)
        invalidate()
    }

    fun setShiftState(on: Boolean, lock: Boolean = false) {
        shiftOn = on
        capsLock = lock
        invalidate()
    }

    fun cancelInteractions() {
        cancelPopup()
        cancelDeleteRepeat()
        resetGestureState()
        pressedHit = null
        pointerHits.clear()
        primaryPointerId = MotionEvent.INVALID_POINTER_ID
        quickDeleteTriggered = false
        deleteRepeatTriggered = false
        invalidate()
    }

    private fun resetGestureState() {
        gestureActive = false
        gestureTrail.setLength(0)
        gestureStartHit = null
        gestureLastHit = null
        gesturePath.reset()
    }

    private fun finishGesture() {
        val trail = gestureTrail.toString()
        val startHit = gestureStartHit
        resetGestureState()
        if (KeyboardGesturePolicy.isGestureTrail(trail.length)) {
            val consumed = listener?.onGesture(trail, shiftOn || capsLock) ?: false
            if (consumed && shiftOn && !capsLock) {
                shiftOn = false
                listener?.onShiftToggled(false, false)
            }
        } else {
            // The finger travelled but never left the first key, so commit it as a normal tap
            // instead of dropping the input.
            startHit?.let { handleKeyUp(it.key) }
        }
        pressedHit = null
        pointerHits.clear()
        primaryPointerId = MotionEvent.INVALID_POINTER_ID
        invalidate()
    }

    private fun isGestureKey(hit: Hit?): Boolean =
        hit != null &&
            hit.key.type == KeyType.CHAR &&
            hit.key.label.length == 1 &&
            hit.key.label[0].isLetter()

    private fun rebuildHitRects(width: Int) {
        val hits = mutableListOf<Hit>()
        page.rows.forEachIndexed { rowIndex, row: KeyRow ->
            val visibleKeys = row.keys.filter { it.type != KeyType.EMOJI || showEmojiKey }
            val totalWeight = visibleKeys.sumOf { it.flexWeight.toDouble() }.toFloat()
            var x = 0f
            val top = rowIndex * rowHeight
            visibleKeys.forEach { key ->
                val keyWidth = (key.flexWeight / totalWeight) * width
                hits +=
                    Hit(
                        key,
                        RectF(
                            x + keyMargin,
                            top + keyMargin,
                            x + keyWidth - keyMargin,
                            top + rowHeight - keyMargin,
                        ),
                    )
                x += keyWidth
            }
        }
        hitRects = hits
    }

    override fun onDraw(canvas: Canvas) {
        for (hit in hitRects) {
            val isSpecial =
                hit.key.type != KeyType.CHAR &&
                    hit.key.type != KeyType.COMMA &&
                    hit.key.type != KeyType.PERIOD
            val isKeycap = hit.key.type == KeyType.CHAR || hit.key.type == KeyType.SPACE
            val isPressed = hit == pressedHit || pointerHits.values.any { it === hit }
            val isComboKey = hit.key in comboHighlightKeys
            val paint =
                when {
                    isPressed -> pressedPaint
                    isComboKey -> lockedKeyPaint
                    isSpecial -> specialKeyPaint
                    else -> keyPaint
                }
            val radius = 7 * resources.displayMetrics.density
            // Action keys keep their full touch targets but stay visually open like SwiftKey.
            if (isKeycap || isPressed || isComboKey) {
                canvas.drawRoundRect(hit.rect, radius, radius, paint)
                keyBorderPaint.color =
                    if (isPressed || isComboKey) {
                        themeColor(R.color.kb_key_border_pressed)
                    } else {
                        themeColor(R.color.kb_key_border)
                    }
                canvas.drawRoundRect(hit.rect, radius, radius, keyBorderPaint)
            }

            val label = displayLabel(hit.key)
            if (label.isNotEmpty()) {
                textPaint.color =
                    if (isPressed || isComboKey) {
                        resources.getColor(android.R.color.white, context.theme)
                    } else {
                        themeColor(R.color.kb_key_text)
                    }
                val cy = hit.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
                canvas.drawText(label, hit.rect.centerX(), cy, textPaint)
            }
        }
        if (gestureActive && !gesturePath.isEmpty) {
            canvas.drawPath(gesturePath, gesturePaint)
        }
    }

    private fun displayLabel(key: Key): String {
        if (key.type != KeyType.CHAR || key.label.length != 1) return key.label
        val c = key.label[0]
        return if (shiftOn || capsLock) c.uppercaseChar().toString()
        else c.lowercaseChar().toString()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gestureSuppressed = false
                val hit = hitAt(event.x, event.y) ?: return true
                pressedHit = hit
                primaryPointerId = event.getPointerId(0)
                pointerHits[primaryPointerId] = hit
                deleteRepeatTriggered = false
                if (hit.key.type == KeyType.BACKSPACE) {
                    scheduleDeleteRepeat()
                }
                scheduleNumberAlternates(hit)
                invalidate()
                cursorDragLastX = event.x
                quickDeleteTriggered = false
                if (keypressVibration) {
                    performHapticFeedback(
                        HapticFeedbackConstants.KEYBOARD_TAP,
                        HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
                    )
                }
                if (keyPopups) {
                    showKeyPreview(primaryPointerId, hit)
                }
                if (gestureTyping && gestureTypingAllowed && isGestureKey(hit)) {
                    gestureTrail.setLength(0)
                    gestureTrail.append(hit.key.label[0].lowercaseChar())
                    gestureStartHit = hit
                    gestureLastHit = hit
                    gestureStartX = event.x
                    gestureStartY = event.y
                    gestureActive = false
                    gesturePath.reset()
                    gesturePath.moveTo(event.x, event.y)
                } else {
                    resetGestureState()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (gestureTrail.isNotEmpty()) {
                    // Rollover: the first thumb is still down (and may have drifted far
                    // enough to look like a slide) while the second thumb taps the next
                    // letter. Commit the first letter now and suppress gesture handling
                    // for this sequence, or the second tap is swallowed as part of a
                    // gesture and letters vanish during fast typing.
                    val startHit = gestureStartHit
                    resetGestureState()
                    gestureSuppressed = true
                    cancelActivePopup(primaryPointerId)
                    pointerHits.remove(primaryPointerId)
                    pressedHit = null
                    startHit?.let { handleKeyUp(it.key) }
                }
                val index = event.actionIndex
                val hit = hitAt(event.getX(index), event.getY(index))
                if (hit != null) {
                    val pointerId = event.getPointerId(index)
                    pointerHits[pointerId] = hit
                    if (keyPopups) showKeyPreview(pointerId, hit)
                    invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (alternatesPopup != null) {
                    updateAlternatesSelection(event.x)
                    return true
                }
                val hit = hitAt(event.x, event.y)
                if (gestureTyping && !gestureSuppressed && gestureTrail.isNotEmpty()) {
                    if (!gestureActive) {
                        val travel =
                            kotlin.math.hypot(event.x - gestureStartX, event.y - gestureStartY)
                        if (
                            travel >=
                                KeyboardGesturePolicy.minTravelPx(resources.displayMetrics.density)
                        ) {
                            // Crossing the travel threshold turns the press into a gesture: drop
                            // the pressed-key visuals and preview so the slide owns the pointer.
                            gestureActive = true
                            cancelActivePopup(primaryPointerId)
                            pressedHit = null
                            pointerHits.remove(primaryPointerId)
                        }
                    }
                    if (gestureActive) {
                        gesturePath.lineTo(event.x, event.y)
                        if (hit != null && hit != gestureLastHit && isGestureKey(hit)) {
                            gestureTrail.append(hit.key.label[0].lowercaseChar())
                            gestureLastHit = hit
                        }
                        invalidate()
                        return true
                    }
                }
                if (
                    quickDelete &&
                        !quickDeleteTriggered &&
                        pressedHit?.key?.type == KeyType.BACKSPACE &&
                        KeyboardGesturePolicy.isQuickDeleteDrag(event.x - cursorDragLastX)
                ) {
                    // Immediate quick-delete on a leftward drag, but do NOT cancel the long-press
                    // repeat: a slight thumb drift while holding the backspace key would otherwise
                    // delete once and stop. Letting the repeat continue keeps deletion going
                    // (char-by-char or word-by-word) for the whole hold.
                    quickDeleteTriggered = true
                    listener?.onQuickDelete()
                    cancelActivePopup(primaryPointerId)
                }
                if (
                    cursorControl &&
                        pressedHit?.key?.type == KeyType.SPACE &&
                        KeyboardGesturePolicy.isCursorDrag(event.x - cursorDragLastX)
                ) {
                    listener?.onCursorMove(if (event.x > cursorDragLastX) 1 else -1)
                    cursorDragLastX = event.x
                }
                // Keep the original key during small finger jitter. Clearing the active hit when
                // the pointer briefly leaves a key causes a normal tap to be dropped on ACTION_UP.
                if (hit != null && pressedHit != null && hit != pressedHit) {
                    cancelActivePopup(primaryPointerId)
                    pressedHit = hit
                    if (primaryPointerId != MotionEvent.INVALID_POINTER_ID) {
                        pointerHits[primaryPointerId] = hit
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                val pointerId = event.getPointerId(index)
                dismissKeyPreview(pointerId)
                if (gestureActive) {
                    // A second finger must not type while the gesture owns the primary pointer,
                    // and if the primary finger lifts, the gesture ends now instead of tracking
                    // the pointer Android re-indexes into slot 0.
                    pointerHits.remove(pointerId)
                    if (pointerId == primaryPointerId) {
                        finishGesture()
                    }
                } else {
                    pointerHits.remove(pointerId)?.let { hit ->
                        if (hit.key.type != KeyType.BACKSPACE) {
                            handleKeyUp(hit.key)
                        }
                    }
                    if (pointerId == primaryPointerId) {
                        pressedHit = null
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                cancelNumberAlternatesTimer()
                if (alternatesPopup != null) {
                    val key = alternatesKey
                    val value = alternatesValues.getOrNull(alternatesSelected)
                    dismissNumberAlternates()
                    cancelPopup()
                    if (key != null && value != null) listener?.onKey(key, value)
                    pressedHit = null
                    pointerHits.clear()
                    primaryPointerId = MotionEvent.INVALID_POINTER_ID
                    invalidate()
                    return true
                }
                cancelPopup()
                // Read the flags before cancelDeleteRepeat() clears deleteRepeatTriggered: the
                // release branch below must still see that the hold already deleted, or it fires
                // handleKeyUp -> onBackspace -> scheduleDeleteRepeat and starts a whole extra
                // repeat chain after the finger is off.
                val heldDelete = quickDeleteTriggered || deleteRepeatTriggered
                cancelDeleteRepeat()
                if (gestureActive) {
                    finishGesture()
                } else {
                    resetGestureState()
                    if (pointerHits.size > 1 || pressedHit == null) {
                        pointerHits.values
                            .filter { it.key.type != KeyType.BACKSPACE }
                            .forEach { handleKeyUp(it.key) }
                    } else if (!heldDelete) {
                        // performClick() is the accessibility entry point and handles
                        // the same key-up, except backspace which it deliberately
                        // skips; a physical backspace tap still deletes here.
                        if (pressedHit?.key?.type == KeyType.BACKSPACE) {
                            pressedHit?.let { handleKeyUp(it.key) }
                        } else {
                            performClick()
                        }
                    }
                    pressedHit = null
                    pointerHits.clear()
                    primaryPointerId = MotionEvent.INVALID_POINTER_ID
                    invalidate()
                }
                // Drop the undelivered DEL demand the last quickDelete measured for this word: the
                // service drains bursts one event per repeat tick (nothing is queued ahead), so on
                // release deletion stops mid-word at once. Also clears any DEL still posted by a
                // plain-tap onBackspace — same handler — which is intended here: only a hold ever
                // reaches this line, and a tap's DEL has already run by release time.
                if (heldDelete) listener?.onDeleteGestureEnded()
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelNumberAlternatesTimer()
                dismissNumberAlternates()
                cancelPopup()
                cancelDeleteRepeat()
                listener?.onDeleteGestureEnded()
                resetGestureState()
                pressedHit = null
                pointerHits.clear()
                primaryPointerId = MotionEvent.INVALID_POINTER_ID
                invalidate()
            }
        }
        return true
    }


    private fun scheduleNumberAlternates(hit: Hit) {
        cancelNumberAlternatesTimer()
        val values = NumberAlternates.forLabel(hit.key.label)
        if (values.size < 2) return
        val runnable = Runnable {
            if (pressedHit == hit) showNumberAlternates(hit, values)
        }
        alternatesRunnable = runnable
        longPressHandler.postDelayed(runnable, NUMBER_ALTERNATES_DELAY_MS)
    }

    private fun cancelNumberAlternatesTimer() {
        alternatesRunnable?.let(longPressHandler::removeCallbacks)
        alternatesRunnable = null
    }

    private fun showNumberAlternates(hit: Hit, values: List<String>) {
        cancelPopup()
        val density = resources.displayMetrics.density
        alternatesCellWidth = minOf((52 * density).toInt(), width / values.size)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(themeColor(R.color.kb_key_bg_special))
            setPadding((4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
        }
        alternatesCells = values.map { value ->
            TextView(context).apply {
                text = value
                textSize = 20f
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(alternatesCellWidth, (52 * density).toInt())
                row.addView(this)
            }
        }
        alternatesValues = values
        alternatesKey = hit.key
        alternatesSelected = 0
        val window = PopupWindow(
            row,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            false,
        )
        row.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val maxLeft = (loc[0] + width - row.measuredWidth).coerceAtLeast(loc[0])
        alternatesPopupLeft =
            (loc[0] + hit.rect.centerX().toInt() - row.measuredWidth / 2).coerceIn(loc[0], maxLeft)
        window.showAtLocation(
            this,
            android.view.Gravity.NO_GRAVITY,
            alternatesPopupLeft,
            popupTop(loc[1], hit.rect.top, row.measuredHeight),
        )
        alternatesPopup = window
        paintAlternatesSelection()
        performHapticFeedback(
            HapticFeedbackConstants.KEYBOARD_TAP,
            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
        )
    }

    private fun updateAlternatesSelection(x: Float) {
        if (alternatesCellWidth <= 0) return
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val index = ((loc[0] + x - alternatesPopupLeft) / alternatesCellWidth).toInt()
            .coerceIn(0, alternatesValues.lastIndex)
        if (index != alternatesSelected) {
            alternatesSelected = index
            paintAlternatesSelection()
        }
    }

    private fun paintAlternatesSelection() {
        alternatesCells.forEachIndexed { index, cell ->
            val selected = index == alternatesSelected
            cell.setBackgroundColor(
                if (selected) themeColor(R.color.kb_key_pressed)
                else themeColor(R.color.kb_key_bg_special)
            )
            cell.setTextColor(
                if (selected) resources.getColor(android.R.color.white, context.theme)
                else themeColor(R.color.kb_key_text)
            )
        }
    }

    private fun dismissNumberAlternates() {
        alternatesPopup?.dismiss()
        alternatesPopup = null
        alternatesCells = emptyList()
        alternatesValues = emptyList()
        alternatesKey = null
    }

    private fun scheduleDeleteRepeat() {
        cancelDeleteRepeat()
        deleteRepeatTriggered = false
        val runnable =
            object : Runnable {
                override fun run() {
                    if (pressedHit?.key?.type != KeyType.BACKSPACE) {
                        AppLog.i("NovaBoardDel", "repeat bailed: hit moved off BACKSPACE")
                        return
                    }
                    deleteRepeatTriggered = true
                    AppLog.i("NovaBoardDel", "repeat tick -> onQuickDelete")
                    val queued =
                        if (quickDelete) {
                            listener?.onQuickDelete() ?: 0
                        } else {
                            listener?.onBackspace()
                            0
                        }
                    // Reschedule only after a key-event burst (foreign/terminal editors) has
                    // been fully honored, so its events don't overlap and get coalesced into a
                    // single deletion; the per-case delays live in KeyboardGesturePolicy.
                    val delay = KeyboardGesturePolicy.deleteRepeatDelayMs(queued)
                    longPressHandler.postDelayed(this, delay)
                }
            }
        deleteRepeatRunnable = runnable
        longPressHandler.postDelayed(runnable, AppConfig.QUICK_DELETE_REPEAT_MS)
    }

    private fun cancelDeleteRepeat() {
        deleteRepeatRunnable?.let(longPressHandler::removeCallbacks)
        deleteRepeatRunnable = null
    }

    private fun hitAt(x: Float, y: Float): Hit? = hitRects.firstOrNull { it.rect.contains(x, y) }

    private fun showKeyPreview(pointerId: Int, hit: Hit) {
        val label = displayLabel(hit.key)
        if (label.isEmpty()) return
        dismissKeyPreview(pointerId)
        val preview =
            TextView(context).apply {
                text = label
                textSize = 28f
                gravity = android.view.Gravity.CENTER
                setTextColor(themeColor(R.color.kb_key_text))
                setBackgroundColor(themeColor(R.color.kb_key_bg_special))
                setPadding(22, 12, 22, 12)
            }
        val window =
            PopupWindow(
                preview,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                false,
            )
        val loc = IntArray(2)
        getLocationInWindow(loc)
        preview.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        window.showAtLocation(
            this,
            android.view.Gravity.NO_GRAVITY,
            loc[0] + hit.rect.centerX().toInt() - preview.measuredWidth / 2,
            popupTop(loc[1], hit.rect.top, preview.measuredHeight),
        )
        keyPreviewPopups[pointerId] = window
    }

    private fun cancelPopup() {
        keyPreviewPopups.values.forEach(PopupWindow::dismiss)
        keyPreviewPopups.clear()
    }

    private fun cancelActivePopup(pointerId: Int) {
        dismissKeyPreview(pointerId)
    }

    private fun dismissKeyPreview(pointerId: Int) {
        keyPreviewPopups.remove(pointerId)?.dismiss()
    }

    private fun popupTop(windowTop: Int, keyTop: Float, popupHeight: Int): Int =
        (windowTop + keyTop.toInt() - popupHeight - (8 * resources.displayMetrics.density).toInt())
            .coerceAtLeast(windowTop)

    private fun handleKeyUp(key: Key) {
        if (keypressSound) {
            if (toneGenerator == null) {
                toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            }
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 35)
        }
        when (key.type) {
            KeyType.CHAR,
            KeyType.COMMA,
            KeyType.PERIOD -> {
                val out = displayLabel(key)
                listener?.onKey(key, out)
                if (shiftOn && !capsLock) {
                    shiftOn = false
                    listener?.onShiftToggled(false, false)
                }
            }
            KeyType.SHIFT -> {
                val now = System.currentTimeMillis()
                if (KeyboardGesturePolicy.isDoubleTap(now, lastDoubleTapTime)) {
                    capsLock = true
                    shiftOn = true
                } else if (capsLock) {
                    capsLock = false
                    shiftOn = false
                } else {
                    shiftOn = !shiftOn
                }
                lastDoubleTapTime = now
                listener?.onShiftToggled(shiftOn, capsLock)
            }
            KeyType.BACKSPACE -> listener?.onBackspace()
            KeyType.ENTER -> listener?.onEnter()
            KeyType.SPACE -> listener?.onKey(key, " ")
            KeyType.SYMBOLS -> {
                setPage(KeyboardLayouts.symbols())
                listener?.onSwitchToSymbols()
            }
            KeyType.SYMBOLS_SECONDARY -> {
                setPage(KeyboardLayouts.symbolsSecondary())
                listener?.onSwitchToSymbols()
            }
            KeyType.SYMBOLS_TERTIARY -> {
                setPage(KeyboardLayouts.symbolsTertiary())
                listener?.onSwitchToSymbols()
            }
            KeyType.LETTERS -> {
                setPage(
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
                listener?.onSwitchToLetters()
            }
            KeyType.EMOJI -> listener?.onEmoji()
            KeyType.SWITCH_NUMBER_ROW -> Unit
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelPopup()
        cancelDeleteRepeat()
        toneGenerator?.release()
        toneGenerator = null
        super.onDetachedFromWindow()
    }
    companion object {
        private const val NUMBER_ALTERNATES_DELAY_MS = 350L
    }
}
