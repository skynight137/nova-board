package com.novaboard.ime.editor

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorPolicyTest {
    @Test
    fun passwordEditorsAreDetected() {
        assertTrue(
            isPasswordEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            )
        )
        assertTrue(
            isPasswordEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )
        )
        assertTrue(
            isPasswordEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            )
        )
        assertTrue(
            isPasswordEditorInputType(
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            )
        )
    }

    @Test
    fun ordinaryEditorsAreNotPasswords() {
        assertFalse(isPasswordEditorInputType(EditorInfo.TYPE_NULL))
        assertFalse(isPasswordEditorInputType(InputType.TYPE_CLASS_TEXT))
        assertFalse(
            isPasswordEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
            )
        )
        assertFalse(
            isPasswordEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            )
        )
        assertFalse(isPasswordEditorInputType(InputType.TYPE_CLASS_NUMBER))
        assertFalse(isPasswordEditorInputType(InputType.TYPE_CLASS_PHONE))
    }

    @Test
    fun typeNullEditorsAreDetected() {
        assertTrue(isTypeNullEditorInputType(EditorInfo.TYPE_NULL))
    }

    @Test
    fun regularTextEditorsAreNotTypeNull() {
        assertFalse(isTypeNullEditorInputType(InputType.TYPE_CLASS_TEXT))
        assertFalse(
            isTypeNullEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
            )
        )
        assertFalse(isTypeNullEditorInputType(InputType.TYPE_CLASS_NUMBER))
        assertFalse(isTypeNullEditorInputType(InputType.TYPE_NULL or InputType.TYPE_CLASS_TEXT))
    }

    @Test
    fun supportedConversationVariationsAreAllowed() {
        assertTrue(isConversationEditorInputType(InputType.TYPE_CLASS_TEXT))
        assertTrue(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
            )
        )
        assertTrue(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
            )
        )
        assertTrue(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE
            )
        )
        assertTrue(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
            )
        )
    }

    @Test
    fun sensitiveAndNonConversationalVariationsAreExcluded() {
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_FILTER
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS
            )
        )
        assertFalse(
            isConversationEditorInputType(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PHONETIC
            )
        )
    }

    @Test
    fun nonTextEditorsAreNotConversationEditors() {
        assertFalse(isConversationEditorInputType(InputType.TYPE_CLASS_NUMBER))
        assertFalse(isConversationEditorInputType(InputType.TYPE_CLASS_PHONE))
    }

    @Test
    fun enterPerformsExplicitEditorActions() {
        assertEquals(EditorInfo.IME_ACTION_SEND, enterEditorAction(EditorInfo.IME_ACTION_SEND))
        assertEquals(EditorInfo.IME_ACTION_DONE, enterEditorAction(EditorInfo.IME_ACTION_DONE))
        assertEquals(EditorInfo.IME_ACTION_GO, enterEditorAction(EditorInfo.IME_ACTION_GO))
        assertEquals(
            EditorInfo.IME_ACTION_NEXT,
            enterEditorAction(EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NAVIGATE_NEXT),
        )
    }

    @Test
    fun enterInsertsNewlineWithoutExplicitAction() {
        assertNull(enterEditorAction(EditorInfo.IME_ACTION_NONE))
        assertNull(enterEditorAction(EditorInfo.IME_ACTION_UNSPECIFIED))
        assertNull(enterEditorAction(0))
        assertNull(enterEditorAction(EditorInfo.IME_FLAG_NAVIGATE_NEXT))
    }

    @Test
    fun sentenceStartDetection() {
        assertTrue(isSentenceStart(""))
        assertTrue(isSentenceStart("   "))
        assertTrue(isSentenceStart("Hello. "))
        assertTrue(isSentenceStart("Hello!  "))
        assertTrue(isSentenceStart("What? "))
        assertTrue(isSentenceStart("Line one\n"))
        assertTrue(isSentenceStart("Line one\n  "))
        assertTrue(isSentenceStart("She said \"Hi.\" "))
        assertFalse(isSentenceStart("Hello "))
        assertFalse(isSentenceStart("Hello, "))
        assertFalse(isSentenceStart("3.5 "))
        assertFalse(isSentenceStart("e.g. x"))
    }

    @Test
    fun doubleSpaceConversionDetection() {
        assertTrue(shouldConvertDoubleSpace("word "))
        assertTrue(shouldConvertDoubleSpace("a "))
        assertTrue(shouldConvertDoubleSpace("covid19 "))
        assertFalse(shouldConvertDoubleSpace("word  "))
        assertFalse(shouldConvertDoubleSpace("word. "))
        assertFalse(shouldConvertDoubleSpace(" "))
        assertFalse(shouldConvertDoubleSpace(""))
        assertFalse(shouldConvertDoubleSpace("word"))
    }

    @Test
    fun noEnterActionFlagForcesNewlineOverAction() {
        // WhatsApp-style multi-line chat inputs pair an action label with
        // IME_FLAG_NO_ENTER_ACTION; Enter must insert a newline, not perform the action.
        assertNull(
            enterEditorAction(EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION)
        )
        assertNull(
            enterEditorAction(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION)
        )
        assertNull(
            enterEditorAction(EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION)
        )
    }
}
