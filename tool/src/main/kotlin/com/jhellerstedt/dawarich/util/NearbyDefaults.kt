package com.jhellerstedt.dawarich.util

import com.jhellerstedt.dawarich.api.models.DawarichPlace

/**
 * Home / Places nearby listing preferences: up to two preferred tag names
 * (examples: Starred, Potential). Empty / unset falls back to overall nearest.
 */
object NearbyDefaults {
    const val SLOT_COUNT = 2

    /** Always returns [SLOT_COUNT] slots; blank strings mean unset. */
    fun normalizePreferredTags(names: List<String>): List<String> {
        val trimmed = names.map { it.trim() }.take(SLOT_COUNT)
        return trimmed + List(SLOT_COUNT - trimmed.size) { "" }
    }

    fun hasPreferences(names: List<String>): Boolean =
        normalizePreferredTags(names).any { it.isNotEmpty() }

    /**
     * When any preferred tag is set, pick the closest place for each non-blank
     * slot (in order), skipping missing tags and avoiding duplicate places.
     * When all slots are empty, fall back to [Geo.nearestPlaces].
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
