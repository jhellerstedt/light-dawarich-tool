package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.api.models.DawarichPlace
import com.jhellerstedt.dawarich.api.models.DawarichTag
import com.jhellerstedt.dawarich.util.TagSuggest
import com.jhellerstedt.dawarich.util.VisitedPlaceSuggest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisitedPlaceSuggestTest {
    private val starred = DawarichTag(id = 9, name = "Starred")
    private val cafe = DawarichTag(id = 1, name = "Cafe")
    private val tags = listOf(cafe, starred, DawarichTag(id = 2, name = "Street"))

    private val visitedStarred = DawarichPlace(
        id = 10,
        name = "Flinders Lane Cafe",
        latitude = -37.81,
        longitude = 144.96,
        visitsCount = 4,
        createdAt = "2026-12-01T00:00:00Z",
        tags = listOf(starred),
    )
    private val visitedOther = DawarichPlace(
        id = 11,
        name = "Queen Vic Market",
        latitude = -37.80,
        longitude = 144.95,
        visitsCount = 2,
        createdAt = "2026-11-01T00:00:00Z",
        tags = listOf(cafe),
    )
    private val neverVisited = DawarichPlace(
        id = 12,
        name = "Unvisited Starr",
        latitude = -37.82,
        longitude = 144.97,
        visitsCount = 0,
        createdAt = "2026-12-20T00:00:00Z",
        tags = listOf(starred),
    )

    @Test
    fun blankQueryPutsVisitedPlaceFirstAlongsideStarTag() {
        val suggestions = VisitedPlaceSuggest.suggestions(
            places = listOf(neverVisited, visitedOther, visitedStarred),
            tags = tags,
            query = "",
            starTagId = starred.id,
            limit = 2,
        )
        assertEquals("Flinders Lane Cafe · Starred", suggestions[0])
        assertEquals("Starred", suggestions[1])
        assertTrue(VisitedPlaceSuggest.isVisitedPlaceRow(suggestions[0], listOf(visitedStarred)))
        assertFalse(VisitedPlaceSuggest.isVisitedPlaceRow(suggestions[1], listOf(visitedStarred)))
    }

    @Test
    fun starFieldOpensWithVisitedPlaceAheadOfCurrentStarTag() {
        val suggestions = VisitedPlaceSuggest.suggestions(
            places = listOf(visitedStarred, visitedOther),
            tags = tags,
            query = "Starred",
            starTagId = starred.id,
            limit = 2,
            leadWithVisitedPlace = true,
        )
        assertEquals("Flinders Lane Cafe · Starred", suggestions[0])
        assertEquals("Starred", suggestions[1])
    }

    @Test
    fun typedQueryRanksMatchingVisitedPlaceAheadOfTags() {
        val suggestions = VisitedPlaceSuggest.suggestions(
            places = listOf(visitedStarred, visitedOther, neverVisited),
            tags = tags,
            query = "fl",
            starTagId = starred.id,
            limit = 2,
        )
        assertEquals("Flinders Lane Cafe · Starred", suggestions.first())
    }

    @Test
    fun placesWithoutVisitCountsFallBackToMostRecent() {
        val older = visitedStarred.copy(visitsCount = null, createdAt = "2026-10-01T00:00:00Z")
        val newer = visitedOther.copy(
            name = "Newer Pin",
            visitsCount = null,
            createdAt = "2026-12-15T00:00:00Z",
            tags = emptyList(),
        )
        assertTrue(VisitedPlaceSuggest.usedRecentFallback(listOf(older, newer)))
        val suggestions = VisitedPlaceSuggest.suggestions(
            places = listOf(older, newer),
            tags = tags,
            query = "",
            starTagId = starred.id,
            limit = 2,
        )
        assertEquals("Newer Pin", suggestions[0])
        assertEquals("Starred", suggestions[1])
    }

    @Test
    fun placeNameQueryMatchesPlacesAndCommittedLabelResolvesToPlaceName() {
        val label = VisitedPlaceSuggest.displayLabel(visitedStarred, starred.name)
        assertEquals("Flinders Lane Cafe", VisitedPlaceSuggest.placeNameFromSuggestion(label))
        assertTrue(
            VisitedPlaceSuggest.placeNameMatches(
                placeName = visitedStarred.name,
                query = "flinders",
            ),
        )
        assertEquals(
            listOf("Starred", "Street"),
            TagSuggest.filterSuggestions(tags, query = "st", limit = 2),
        )
    }
}
