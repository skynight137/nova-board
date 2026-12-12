package com.novaboard.ime.emoji

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Recently picked emojis, persisted per-install in SharedPreferences. */
object EmojiRecents {
    private const val PREF = "emoji_recents"
    private const val KEY = "recent"
    private const val MAX = 28
    private const val SEP = "\u0000"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun get(ctx: Context): List<String> {
        val raw = prefs(ctx).getString(KEY, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return raw.split(SEP).filter { it.isNotEmpty() }
    }

    /** Replaces the recents wholesale (backup restore), keeping order and the cap. */
    fun setAll(ctx: Context, emojis: List<String>) {
        prefs(ctx).edit { putString(KEY, emojis.distinct().take(MAX).joinToString(SEP)) }
    }

    fun remove(ctx: Context, emoji: String) {
        prefs(ctx).edit { putString(KEY, (get(ctx) - emoji).joinToString(SEP)) }
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit { putString(KEY, "") }
    }

    fun add(ctx: Context, emoji: String) {
        val list = get(ctx).toMutableList()
        list.remove(emoji)
        list.add(0, emoji)
        prefs(ctx).edit { putString(KEY, list.take(MAX).joinToString(SEP)) }
    }
}
