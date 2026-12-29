package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.api.models.DawarichPlace
import com.jhellerstedt.dawarich.api.models.DawarichTag
import com.jhellerstedt.dawarich.util.LatLng
import com.jhellerstedt.dawarich.util.NearbyDefaults
import kotlin.test.Test
import kotlin.test.assertEquals

class NearbyDefaultsTest {
    private val starred = DawarichTag(id = 1, name = "Starred")
    private val potential = DawarichTag(id = 2, name = "Potential")
    private val cafe = DawarichTag(id = 3, name = "Cafe")

    private val origin = LatLng(0.0, 0.0)

    private val places = listOf(
        DawarichPlace(
            id = 10,
            name = "Far Starred",
            latitude = 0.05,
            longitude = 0.0,
            tags = listOf(starred),
        ),
        DawarichPlace(
            id = 11,
            name = "Near Starred",
            latitude = 0.01,
            longitude = 0.0,
            tags = listOf(starred),
        ),
        DawarichPlace(
            id = 12,
            name = "Near Potential",
            latitude = 0.02,
            longitude = 0.0,
            tags = listOf(potential),
        ),
        DawarichPlace(
            id = 13,
            name = "Closest Cafe",
            latitude = 0.005,
            longitude = 0.0,
            tags = listOf(cafe),
        ),
    )

    @Test
    fun emptyPreferencesFallBackToNearestOverall() {
        val ranked = NearbyDefaults.select(
            origin = origin,
            places = places,
            preferredTagNames = listOf("", ""),
            fallbackLimit = 2,
        )
        assertEquals(listOf("Closest Cafe", "Near Starred"), ranked.map { it.place.name })
    }

    @Test
    fun blankListFallsBackToNearestOverall() {
        val ranked = NearbyDefaults.select(
            origin = origin,
            places = places,
            preferredTagNames = emptyList(),
            fallbackLimit = 2,
        )
        assertEquals(listOf("Closest Cafe", "Near Starred"), ranked.map { it.place.name })
    }

    @Test
    fun preferredTagsPickClosestPerTagInOrder() {
        val ranked = NearbyDefaults.select(
            origin = origin,
            places = places,
            preferredTagNames = listOf("Starred", "Potential"),
            fallbackLimit = 2,
        )
        assertEquals(listOf("Near Starred", "Near Potential"), ranked.map { it.place.name })
    }

    @Test
    fun preferredTagLookupIsCaseInsensitive() {
        val ranked = NearbyDefaults.select(
            origin = origin,
            places = places,
            preferredTagNames = listOf("starred", "POTENTIAL"),
            fallbackLimit = 2,
        )
        assertEquals(listOf("Near Starred", "Near Potential"), ranked.map { it.place.name })
    }

    @Test
    fun missingTagSlotIsSkippedWithoutFillingUnrelated() {
        val ranked = NearbyDefaults.select(
            origin = origin,
            places = places,
            preferredTagNames = listOf("Missing", "Potential"),
            fallbackLimit = 2,
        )
        assertEquals(listOf("Near Potential"), ranked.map { it.place.name })
    }

    @Test
    fun samePlaceNotRepeatedAcrossPreferredTags() {
        val both = DawarichPlace(
            id = 20,
            name = "Both Tags",
            latitude = 0.01,
            longitude = 0.0,
            tags = listOf(starred, potential),
        )
        val otherPotential = DawarichPlace(
            id = 21,
            name = "Other Potential",
            latitude = 0.03,
            longitude = 0.0,
            tags = listOf(potential),
        )
        val ranked = NearbyDefaults.select(
            origin = origin,
            places = listOf(both, otherPotential),
            preferredTagNames = listOf("Starred", "Potential"),
            fallbackLimit = 2,
        )
        assertEquals(listOf("Both Tags", "Other Potential"), ranked.map { it.place.name })
    }

    @Test
    fun normalizePersistsTwoTrimmedSlots() {
        assertEquals(
            listOf("Starred", "Potential"),
            NearbyDefaults.normalizePreferredTags(listOf("  Starred ", "Potential", "Extra")),
        )
        assertEquals(
            listOf("Starred", ""),
            NearbyDefaults.normalizePreferredTags(listOf("Starred")),
        )
        assertEquals(
            listOf("", ""),
            NearbyDefaults.normalizePreferredTags(emptyList()),
        )
        assertEquals(
            listOf("", "Potential"),
            NearbyDefaults.normalizePreferredTags(listOf("", "  Potential ")),
        )
    }

    @Test
    fun hasPreferencesRequiresAtLeastOneNonBlank() {
        assertEquals(false, NearbyDefaults.hasPreferences(listOf("", "")))
        assertEquals(false, NearbyDefaults.hasPreferences(emptyList()))
        assertEquals(true, NearbyDefaults.hasPreferences(listOf("Starred", "")))
        assertEquals(true, NearbyDefaults.hasPreferences(listOf("", "Potential")))
    }

    @Test
    fun selectSectionsShowsTwoPlacesPerPreferredTag() {
        val sections = NearbyDefaults.selectSections(
            origin = origin,
            places = places,
            preferredTagNames = listOf("Starred", "Potential"),
        )
        assertEquals(listOf("Starred", "Potential"), sections.map { it.title })
        assertEquals(
            listOf("Near Starred", "Far Starred"),
            sections[0].places.map { it.place.name },
        )
        assertEquals(
            listOf("Near Potential"),
            sections[1].places.map { it.place.name },
        )
    }

    @Test
    fun selectSectionsHidesEmptyPreferredSlot() {
        val sections = NearbyDefaults.selectSections(
            origin = origin,
            places = places,
            preferredTagNames = listOf("Starred", ""),
        )
        assertEquals(listOf("Starred"), sections.map { it.title })
        assertEquals(2, sections.single().places.size)
    }

    @Test
    fun selectSectionsFallsBackToNearestWhenUnset() {
        val sections = NearbyDefaults.selectSections(
            origin = origin,
            places = places,
            preferredTagNames = listOf("", ""),
        )
        assertEquals(listOf("Nearest"), sections.map { it.title })
        assertEquals(
            listOf("Closest Cafe", "Near Starred"),
            sections.single().places.map { it.place.name },
        )
    }
}
