package com.jhellerstedt.dawarich.util

import com.jhellerstedt.dawarich.api.models.DawarichPlace

/**
 * One Home nearest section: a preferred tag title (or "Nearest" fallback) and
 * up to [placesPerTag] places.
 */
data class NearbyTagSection(
    val title: String,
    val places: List<PlaceDistance>,
)

/**
 * Home / Places nearby listing preferences: up to two preferred tag names
 * (examples: Starred, Potential). Empty / unset falls back to overall nearest.
 */
object NearbyDefaults {
    const val SLOT_COUNT = 2
    const val PLACES_PER_TAG = 2

    /** Always returns [SLOT_COUNT] slots; blank strings mean unset. */
    fun normalizePreferredTags(names: List<String>): List<String> {
        val trimmed = names.map { it.trim() }.take(SLOT_COUNT)
        return trimmed + List(SLOT_COUNT - trimmed.size) { "" }
    }

    fun hasPreferences(names: List<String>): Boolean =
        normalizePreferredTags(names).any { it.isNotEmpty() }

    /**
     * Home UI sections: one section per non-blank preferred tag (2 places each).
     * Empty preferred slots are omitted. When every slot is empty, a single
     * "Nearest" section with [fallbackLimit] overall closest places.
     */
    fun selectSections(
        origin: LatLng,
        places: List<DawarichPlace>,
        preferredTagNames: List<String>,
        placesPerTag: Int = PLACES_PER_TAG,
        fallbackLimit: Int = PLACES_PER_TAG,
    ): List<NearbyTagSection> {
        val slots = normalizePreferredTags(preferredTagNames)
            .filter { it.isNotEmpty() }
        if (slots.isEmpty()) {
            return listOf(
                NearbyTagSection(
                    title = "Nearest",
                    places = Geo.nearestPlaces(origin, places, limit = fallbackLimit),
                ),
            )
        }

        val usedIds = mutableSetOf<Int>()
        val sections = mutableListOf<NearbyTagSection>()
        for (tagName in slots) {
            val matches = Geo.nearestPlaces(
                origin = origin,
                places = places.filter { place ->
                    place.id !in usedIds &&
                        place.tags.any { it.name.equals(tagName, ignoreCase = true) }
                },
                limit = placesPerTag,
            )
            if (matches.isEmpty()) continue
            usedIds += matches.map { it.place.id }
            sections += NearbyTagSection(title = tagName, places = matches)
        }
        return sections
    }

    /**
     * Flat list used by Places blank-filter ordering and older callers:
     * closest place per preferred tag (1 each), or overall nearest when unset.
     */
    fun select(
        origin: LatLng,
        places: List<DawarichPlace>,
        preferredTagNames: List<String>,
        fallbackLimit: Int = SLOT_COUNT,
    ): List<PlaceDistance> {
        val slots = normalizePreferredTags(preferredTagNames)
            .filter { it.isNotEmpty() }
        if (slots.isEmpty()) {
            return Geo.nearestPlaces(origin, places, limit = fallbackLimit)
        }

        val selected = mutableListOf<PlaceDistance>()
        val usedIds = mutableSetOf<Int>()
        for (tagName in slots) {
            val match = Geo.nearestPlaces(
                origin = origin,
                places = places.filter { place ->
                    place.id !in usedIds &&
                        place.tags.any { it.name.equals(tagName, ignoreCase = true) }
                },
                limit = 1,
            ).firstOrNull() ?: continue
            selected += match
            usedIds += match.place.id
        }
        return selected
    }
}
