package com.jhellerstedt.dawarich.util

import com.jhellerstedt.dawarich.api.models.DawarichTag

object TagSuggest {
    fun uniqueSorted(tags: Iterable<DawarichTag>): List<DawarichTag> =
        tags
            .distinctBy { it.id }
            .sortedBy { it.name.lowercase() }

    fun filterNames(tags: Iterable<DawarichTag>, query: String): List<String> {
        val unique = uniqueSorted(tags)
        val q = query.trim()
        if (q.isEmpty()) return unique.map { it.name }
        val lower = q.lowercase()
        val prefix = unique.filter { it.name.lowercase().startsWith(lower) }
        val contains = unique.filter {
            val name = it.name.lowercase()
            !name.startsWith(lower) && name.contains(lower)
        }
        return (prefix + contains).map { it.name }
    }

    fun resolveId(tags: Iterable<DawarichTag>, name: String): Int? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return uniqueSorted(tags).firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.id
    }

    fun resolveIds(tags: Iterable<DawarichTag>, names: Iterable<String>): List<Int> =
        names.mapNotNull { resolveId(tags, it) }.distinct()

    /** Newest-first recent list, capped at [limit] (default 2 for filter chips). */
    fun rememberRecent(
        name: String,
        existing: List<String>,
        limit: Int = 2,
    ): List<String> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return existing.take(limit)
        val without = existing.filterNot { it.equals(trimmed, ignoreCase = true) }
        return (listOf(trimmed) + without).take(limit)
    }

    /** Split a comma-separated tag entry into trimmed non-empty names. */
    fun parseTagNames(query: String): List<String> =
        query.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /**
     * Text after the last comma (the tag currently being typed). Leading/trailing
     * spaces on that fragment are preserved only as typed content for matching.
     */
    fun activeTagFragment(query: String): String {
        val lastComma = query.lastIndexOf(',')
        return if (lastComma < 0) {
            query
        } else {
            query.substring(lastComma + 1).trimStart()
        }
    }

    /** Replace the active (post-last-comma) fragment with [selection], keeping prior tags. */
    fun replaceActiveTagFragment(query: String, selection: String): String {
        val lastComma = query.lastIndexOf(',')
        val prefix = if (lastComma < 0) {
            ""
        } else {
            query.substring(0, lastComma + 1).trimEnd() + " "
        }
        return prefix + selection.trim()
    }

    /**
     * Filter/upload suggestions.
     *
     * - Blank [query]: recent known tags when provided, otherwise alphabetical
     *   shortlist (capped at [limit]) — never the full catalog.
     * - Non-blank [query]: ranked autocomplete via [filterNames] (prefix hits
     *   before contains), capped at [limit] (default 2 for LightOS density).
     * - When [commaSeparated] is true, ranking uses only the active fragment
     *   after the last comma and excludes tags already chosen earlier in the line.
     */
    fun filterSuggestions(
        tags: Iterable<DawarichTag>,
        query: String,
        recent: List<String> = emptyList(),
        limit: Int = 2,
        recentLimit: Int = 2,
        commaSeparated: Boolean = false,
    ): List<String> {
        val unique = uniqueSorted(tags)
        val knownNames = unique.map { it.name }
        val knownLower = knownNames.map { it.lowercase() }.toSet()
        val recentKnown = recent
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.lowercase() in knownLower }
            .distinctBy { it.lowercase() }
            .map { recentName ->
                knownNames.first { it.equals(recentName, ignoreCase = true) }
            }
            .take(recentLimit)

        val fragment = if (commaSeparated) activeTagFragment(query) else query
        val excluded = if (commaSeparated) {
            val names = parseTagNames(query)
            // Exclude completed tags before the active fragment.
            val completed = if (query.contains(',')) {
                val parts = query.split(',')
                parts.dropLast(1).map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                emptyList()
            }
            completed.map { it.lowercase() }.toSet()
        } else {
            emptySet()
        }
        val inventory = if (excluded.isEmpty()) {
            unique
        } else {
            unique.filter { it.name.lowercase() !in excluded }
        }

        val q = fragment.trim()
        if (q.isEmpty()) {
            val shortlist = recentKnown.ifEmpty {
                inventory.map { it.name }.take(limit)
            }
            return shortlist.filter { it.lowercase() !in excluded }.take(limit)
        }

        return filterNames(inventory, q)
            .filter { it.lowercase() !in excluded }
            .take(limit)
    }
}
