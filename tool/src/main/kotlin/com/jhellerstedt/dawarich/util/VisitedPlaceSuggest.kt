package com.jhellerstedt.dawarich.util

import com.jhellerstedt.dawarich.api.models.DawarichPlace
import com.jhellerstedt.dawarich.api.models.DawarichTag

/**
 * Tag-suggestion rows that lead with Places the user has visited, shown
 * alongside the Settings Star tag.
 *
 * Visit history comes from `visits_count` on the existing `GET /api/v1/places`
 * payload. The app does not call `/api/v1/visits`. When no cached place reports
 * a positive visit count, the shortlist falls back to the most recently created
 * places (`created_at`, then id).
 */
object VisitedPlaceSuggest {
    private const val STAR_SEPARATOR = " · "

    fun usedRecentFallback(places: List<DawarichPlace>): Boolean =
        places.none { (it.visitsCount ?: 0) > 0 }

    fun visitedOrRecentPlaces(places: List<DawarichPlace>): List<DawarichPlace> {
        val active = places.filterNot { it.archived }
        val visited = active.filter { (it.visitsCount ?: 0) > 0 }
        val pool = visited.ifEmpty { active }
        return pool.sortedWith(
            compareByDescending<DawarichPlace> { it.visitsCount ?: 0 }
                .thenByDescending { it.createdAt.orEmpty() }
                .thenByDescending { it.id },
        )
    }

    fun displayLabel(place: DawarichPlace, starTagName: String?): String {
        val star = starTagName?.trim().orEmpty()
        val tagged = star.isNotEmpty() && place.tags.any { it.name.equals(star, ignoreCase = true) }
        return if (tagged) "${place.name}$STAR_SEPARATOR$star" else place.name
    }

    fun starTagName(
        starTagId: Int?,
        tags: Iterable<DawarichTag>,
        places: List<DawarichPlace> = emptyList(),
    ): String? {
        if (starTagId == null) return null
        return TagSuggest.uniqueSorted(tags).firstOrNull { it.id == starTagId }?.name
            ?: places.asSequence().flatMap { it.tags.asSequence() }
                .firstOrNull { it.id == starTagId }?.name
    }

    fun placeNameFromSuggestion(suggestion: String): String {
        val trimmed = suggestion.trim()
        val separator = trimmed.lastIndexOf(STAR_SEPARATOR)
        return if (separator > 0) trimmed.substring(0, separator).trim() else trimmed
    }

    fun isVisitedPlaceRow(suggestion: String, places: List<DawarichPlace>): Boolean {
        val name = placeNameFromSuggestion(suggestion)
        return places.any { it.name.equals(name, ignoreCase = true) }
    }

    fun placeNameMatches(placeName: String, query: String): Boolean {
        val fragment = TagSuggest.activeTagFragment(query).trim()
        if (fragment.isEmpty()) return false
        return placeName.contains(fragment, ignoreCase = true)
    }

    fun suggestions(
        places: List<DawarichPlace>,
        tags: Iterable<DawarichTag>,
        query: String,
        starTagId: Int?,
        limit: Int = 2,
        commaSeparated: Boolean = false,
        leadWithVisitedPlace: Boolean = false,
    ): List<String> {
        if (limit <= 0) return emptyList()
        val uniqueTags = TagSuggest.uniqueSorted(tags)
        val starName = starTagName(starTagId, uniqueTags, places)
        val fragment = if (commaSeparated) TagSuggest.activeTagFragment(query) else query
        val placeFragment = if (
            leadWithVisitedPlace &&
            (fragment.isBlank() || (!starName.isNullOrBlank() && fragment.equals(starName, ignoreCase = true)))
        ) {
            ""
        } else {
            fragment
        }
        val rankedPlaces = visitedOrRecentPlaces(places).filter { place ->
            placeFragment.isBlank() || placeNameMatches(place.name, placeFragment)
        }
        val rows = mutableListOf<String>()
        rankedPlaces.firstOrNull()?.let { place ->
            rows += displayLabel(place, starName)
        }
        if (rows.size < limit && !starName.isNullOrBlank()) {
            val starMatches = fragment.isBlank() ||
                starName.contains(fragment.trim(), ignoreCase = true)
            if (starMatches && rows.none { it.equals(starName, ignoreCase = true) }) {
                rows += starName
            }
        }
        if (rows.size < limit) {
            val tagRows = TagSuggest.filterSuggestions(
                tags = uniqueTags,
                query = query,
                limit = limit,
                commaSeparated = commaSeparated,
            )
            for (tag in tagRows) {
                if (rows.size >= limit) break
                if (rows.none { placeNameFromSuggestion(it).equals(tag, ignoreCase = true) || it.equals(tag, ignoreCase = true) }) {
                    rows += tag
                }
            }
        }
        return rows.take(limit)
    }
}
