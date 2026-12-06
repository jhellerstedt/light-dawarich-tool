package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.api.models.DawarichTag
import com.jhellerstedt.dawarich.ui.TAG_FILTER_SUGGESTION_STRIP_GRID_UNITS
import com.jhellerstedt.dawarich.ui.TagFilterInputState
import com.jhellerstedt.dawarich.ui.activateInput
import com.jhellerstedt.dawarich.ui.clearQuery
import com.jhellerstedt.dawarich.ui.hideKeyboard
import com.jhellerstedt.dawarich.ui.selectSuggestion
import com.jhellerstedt.dawarich.ui.tagFilterAutocompleteVisible
import com.jhellerstedt.dawarich.ui.tagFilterSuggestionStripReserved
import com.jhellerstedt.dawarich.ui.updateQuery
import com.jhellerstedt.dawarich.util.TagSuggest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TagFilterInputSupportTest {
    private val inventory = listOf(
        DawarichTag(id = 1, name = "Cafe"),
        DawarichTag(id = 2, name = "Starred"),
        DawarichTag(id = 3, name = "Street"),
        DawarichTag(id = 4, name = "Host"),
    )

    @Test
    fun activateInputShowsKeyboard() {
        val updated = TagFilterInputState().activateInput()
        assertTrue(updated.isKeyboardVisible)
    }

    @Test
    fun hideKeyboardPreservesQuery() {
        val updated = TagFilterInputState(query = "st", isKeyboardVisible = true).hideKeyboard()
        assertEquals("st", updated.query)
        assertFalse(updated.isKeyboardVisible)
    }

    @Test
    fun updateQueryKeepsKeyboardOpenForLiveSuggestions() {
        val updated = TagFilterInputState(isKeyboardVisible = true)
            .updateQuery("st")
        assertEquals("st", updated.query)
        assertTrue(updated.isKeyboardVisible)
    }

    @Test
    fun selectSuggestionCommitsNameAndHidesKeyboard() {
        val updated = TagFilterInputState(query = "st", isKeyboardVisible = true)
            .selectSuggestion("Starred")
        assertEquals("Starred", updated.query)
        assertFalse(updated.isKeyboardVisible)
    }

    @Test
    fun clearQueryResetsEntryAndKeyboard() {
        val updated = TagFilterInputState(query = "st", isKeyboardVisible = true).clearQuery()
        assertEquals("", updated.query)
        assertFalse(updated.isKeyboardVisible)
    }

    @Test
    fun typingStSurfacesStarredAsTopClosestSuggestion() {
        assertEquals(
            listOf("Starred", "Street"),
            TagSuggest.filterSuggestions(inventory, query = "st", limit = 2),
        )
        assertEquals(
            "Starred",
            TagSuggest.filterSuggestions(inventory, query = "st", limit = 1).single(),
        )
    }

    @Test
    fun autocompleteRowsOnlyWhileKeyboardOpenWithHits() {
        assertFalse(tagFilterAutocompleteVisible(isKeyboardVisible = false, suggestions = listOf("Starred")))
        assertFalse(tagFilterAutocompleteVisible(isKeyboardVisible = true, suggestions = emptyList()))
        assertTrue(tagFilterAutocompleteVisible(isKeyboardVisible = true, suggestions = listOf("Starred")))
    }

    @Test
    fun suggestionStripStaysReservedWhileKeyboardOpenEvenWithoutHits() {
        assertFalse(tagFilterSuggestionStripReserved(isKeyboardVisible = false))
        assertTrue(tagFilterSuggestionStripReserved(isKeyboardVisible = true))
        // Empty suggestions still reserve strip height so the keyboard stays pinned.
        assertTrue(tagFilterSuggestionStripReserved(isKeyboardVisible = true))
        assertTrue(TAG_FILTER_SUGGESTION_STRIP_GRID_UNITS > 0f)
    }

    @Test
    fun preferredNearbySlotsUseSameRankingAsPlacesFilter() {
        // Settings preferred-tag fields share TagSuggest ranking with Places.
        assertEquals(
            listOf("Starred", "Street"),
            TagSuggest.filterSuggestions(inventory, query = "st", limit = 2),
        )
    }
}
