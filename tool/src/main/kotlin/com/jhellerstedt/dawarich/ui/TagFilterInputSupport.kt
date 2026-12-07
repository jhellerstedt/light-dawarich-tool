package com.jhellerstedt.dawarich.ui

/**
 * Tag entry state helpers, mirrored from light-zulip-tool's ChooseParticipants /
 * Compose mention autocomplete: live query with an embedded keyboard, and a
 * fixed-height suggestion strip above the keyboard so empty hits do not shift it.
 */
data class TagFilterInputState(
    val query: String = "",
    val isKeyboardVisible: Boolean = false,
)

fun TagFilterInputState.activateInput(): TagFilterInputState =
    copy(isKeyboardVisible = true)

fun TagFilterInputState.hideKeyboard(): TagFilterInputState =
    copy(isKeyboardVisible = false)

fun TagFilterInputState.updateQuery(value: String): TagFilterInputState =
    copy(query = value)

fun TagFilterInputState.selectSuggestion(name: String): TagFilterInputState =
    copy(query = name, isKeyboardVisible = false)

fun TagFilterInputState.clearQuery(): TagFilterInputState =
    copy(query = "", isKeyboardVisible = false)

/** Whether ranked suggestion rows should render inside the reserved strip. */
fun tagFilterAutocompleteVisible(
    isKeyboardVisible: Boolean,
    suggestions: List<String>,
): Boolean = isKeyboardVisible && suggestions.isNotEmpty()

/**
 * When the keyboard is open, always reserve the suggestion strip height so an
 * empty match list does not move the LP3 keyboard up the screen.
 */
fun tagFilterSuggestionStripReserved(isKeyboardVisible: Boolean): Boolean =
    isKeyboardVisible

/** LightOS grid units for the reserved strip (label + ≤2 suggestion rows). */
const val TAG_FILTER_SUGGESTION_STRIP_GRID_UNITS = 5.5f
