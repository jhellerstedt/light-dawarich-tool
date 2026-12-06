package com.jhellerstedt.dawarich.ui

/**
 * Places filter-tag entry state helpers, mirrored from light-zulip-tool's
 * ChooseParticipants / Compose mention autocomplete: live query with an
 * embedded keyboard, suggestions rendered under the entry above the keyboard.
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

/** Live autocomplete strip shown under the entry while the keyboard is open. */
fun tagFilterAutocompleteVisible(
    isKeyboardVisible: Boolean,
    suggestions: List<String>,
): Boolean = isKeyboardVisible && suggestions.isNotEmpty()
