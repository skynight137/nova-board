package com.novaboard.ime.suggestion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiSuggestionsTest {

    @Test
    fun curatedAliasesResolveInBothLanguages() {
        assertEquals("❤️", EmojiSuggestions.forWord("love"))
        assertEquals("❤️", EmojiSuggestions.forWord("Love"))
        assertEquals("❤️", EmojiSuggestions.forWord("cinta"))
        assertEquals("🙏", EmojiSuggestions.forWord("makasih"))
        assertEquals("🔥", EmojiSuggestions.forWord("api"))
        assertEquals("☕", EmojiSuggestions.forWord("kopi"))
    }

    @Test
    fun datasetNamesResolveByToken() {
        assertEquals("🍕", EmojiSuggestions.forWord("pizza"))
        assertEquals("🚀", EmojiSuggestions.forWord("rocket"))
        assertEquals("🎸", EmojiSuggestions.forWord("guitar"))
    }

    @Test
    fun unmappedAndShortWordsReturnNull() {
        assertNull(EmojiSuggestions.forWord("blorpington"))
        assertNull(EmojiSuggestions.forWord("a"))
        assertNull(EmojiSuggestions.forWord(""))
    }
}
