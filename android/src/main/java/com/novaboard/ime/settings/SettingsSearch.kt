package com.novaboard.ime.settings

/** One searchable Settings home destination: the row view id, its display title, and extra keywords. */
data class SettingsDestination(val viewId: Int, val title: String, val keywords: String)

/**
 * Returns the destinations whose title or keywords contain [query] (case-insensitive),
 * in registry order. A blank query returns an empty list — the caller then shows the
 * full home list instead of results.
 */
fun filterSettingsDestinations(
    query: String,
    destinations: List<SettingsDestination>,
): List<SettingsDestination> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return emptyList()
    return destinations.filter {
        it.title.lowercase().contains(needle) || it.keywords.lowercase().contains(needle)
    }
}
