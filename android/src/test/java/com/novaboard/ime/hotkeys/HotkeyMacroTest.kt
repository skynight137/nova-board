package com.novaboard.ime.hotkeys

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class HotkeyMacroTest {
    private fun controller(sent: MutableList<Pair<Int, Int>>): HotkeyController =
        HotkeyController(
            getInputConnection = { null },
            sendKeyViaIme = { sent.add(it to 0) },
            sendKeyWithMetaViaIme = { code, meta -> sent.add(code to meta) },
        )

    @Test
    fun recordsMacroStepsDuringRecording() {
        val sent = mutableListOf<Pair<Int, Int>>()
        val c = controller(sent)
        c.beginRecording()
        c.setCtrlArmed(true)
        c.recordHotkeyStep(HotkeyAction.HOME)
        c.recordHotkeyStep(HotkeyAction.END)

        val steps = c.takeRecordedMacro()
        assertEquals(2, steps.size)
        assertEquals(HotkeyAction.HOME, steps[0].action)
        assertEquals(KeyEvent.META_CTRL_ON, steps[0].meta)
        assertEquals(HotkeyAction.END, steps[1].action)
        // Recording must not dispatch anything live.
        assertEquals(emptyList<Pair<Int, Int>>(), sent)
    }

    @Test
    fun playMacroReplaysStepsWithOriginalModifiers() {
        val sent = mutableListOf<Pair<Int, Int>>()
        val c = controller(sent)
        c.beginRecording()
        c.setCtrlArmed(true)
        c.recordHotkeyStep(HotkeyAction.HOME)
        c.recordHotkeyStep(HotkeyAction.END)
        val steps = c.takeRecordedMacro()
        c.disarm()

        c.playMacro(HotkeyMacro("m1", "m", steps))

        assertEquals(
            listOf(
                KeyEvent.KEYCODE_MOVE_HOME to KeyEvent.META_CTRL_ON,
                KeyEvent.KEYCODE_MOVE_END to KeyEvent.META_CTRL_ON,
            ),
            sent,
        )
    }

    @Test
    fun unlockReplaysRecordedHotkeyStepsOnce() {
        val sent = mutableListOf<Pair<Int, Int>>()
        val c = controller(sent)
        c.beginRecording()
        c.setCtrlArmed(true)
        c.recordHotkeyStep(HotkeyAction.HOME)
        c.setCtrlArmed(false)
        c.recordHotkeyStep(HotkeyAction.PGDN)
        c.endRecording()

        assertEquals(
            listOf(
                KeyEvent.KEYCODE_MOVE_HOME to KeyEvent.META_CTRL_ON,
                KeyEvent.KEYCODE_PAGE_DOWN to 0,
            ),
            sent,
        )
    }
}
