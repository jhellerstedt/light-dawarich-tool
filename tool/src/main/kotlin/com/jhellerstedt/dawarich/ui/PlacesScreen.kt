package com.jhellerstedt.dawarich.ui

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import com.jhellerstedt.dawarich.DawarichServices
import com.jhellerstedt.dawarich.location.LocationHelper
import com.jhellerstedt.dawarich.util.Geo
import com.thelightphone.lp3Keyboard.ui.LayoutOptions
import com.thelightphone.lp3Keyboard.ui.SpecialKey
import com.thelightphone.lp3Keyboard.ui.layout.EnShared
import com.thelightphone.lp3Keyboard.ui.viewmodel.EnQwertyLp3KeyboardViewModel
import com.thelightphone.lp3Keyboard.ui.viewmodel.Lp3KeyboardViewModel
import com.thelightphone.lp3Keyboard.ui.viewmodel.Lp3RepeatableKeyboardCallback
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.rememberKeyboardOptions
import com.thelightphone.sdk.rememberPermissionRequestLauncher
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.designVerticalPxToDp
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.keyboard.LightEmbeddedLp3Keyboard
import com.thelightphone.sdk.ui.lightClickable

private const val UNDERLINE_THICKNESS_PX = 3f
private const val UNDERLINE_WIDTH_FRACTION = 0.8f

class PlacesScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, PlacesViewModel>(sealedActivity) {

    override val viewModelClass: Class<PlacesViewModel>
        get() = PlacesViewModel::class.java

    override fun createViewModel(): PlacesViewModel =
        PlacesViewModel(DawarichServices.settings(lightContext))

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val state by viewModel.uiState.collectAsState()
        val permissionLauncher = rememberPermissionRequestLauncher(
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
        val queryState = rememberTextFieldState(state.filterTagQuery)
        val keyboardOptionsFlow = rememberKeyboardOptions()
        val keyboardCallback = remember(queryState) {
            TagFilterKeyboardCallback(
                state = queryState,
                onSubmit = { viewModel.hideFilterKeyboard() },
            )
        }
        val keyboardViewModel: Lp3KeyboardViewModel<Unit> = remember(
            keyboardCallback,
            keyboardOptionsFlow,
        ) {
            EnQwertyLp3KeyboardViewModel(
                keyboardCallback,
                keyboardOptionsFlow = keyboardOptionsFlow,
                optionsForLayout = { layout ->
                    LayoutOptions(
                        displayCloseButton = layout is EnShared.ExtendedCharKeyboard ||
                            layout == EnShared.EmojiLayout,
                    )
                },
            )
        }
        val preferredChips = state.preferredNearbyTags
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        val showLiveAutocomplete = tagFilterAutocompleteVisible(
            isKeyboardVisible = state.isFilterKeyboardVisible,
            suggestions = state.tagSuggestions,
        )

        LaunchedEffect(Unit) {
            if (!LocationHelper.hasFineLocationPermission()) {
                permissionLauncher?.launch()
            }
        }

        LaunchedEffect(Unit) {
            LocationHelper.withLocationLease(
                onFix = { viewModel.onFix(it) },
            )
        }

        LaunchedEffect(state.filterTagQuery) {
            if (queryState.text.toString() != state.filterTagQuery) {
                queryState.edit {
                    replace(0, length, state.filterTagQuery)
                    selection = TextRange(state.filterTagQuery.length)
                }
            }
        }

        LaunchedEffect(queryState.text.toString()) {
            val query = queryState.text.toString()
            if (query != state.filterTagQuery) {
                viewModel.setFilterTagQuery(query)
            }
        }

        LightTheme(colors = themeColors) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    LightTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = {
                                if (state.isFilterKeyboardVisible) {
                                    viewModel.hideFilterKeyboard()
                                } else {
                                    goBack()
                                }
                            },
                        ),
                        center = LightTopBarCenter.Text("Places"),
                        modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
                    )

                    // Entry stays above suggestions/keyboard — Zulip DM autocomplete pattern.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .lightClickable { viewModel.activateFilterInput() }
                            .padding(horizontal = 1f.gridUnitsAsDp()),
                    ) {
                        val filterLabel = state.filterTagQuery.trim().ifBlank { "all" }
                        LightText(
                            text = buildString {
                                append(if (state.usingCache) "Cached" else "Live")
                                append(" · ")
                                append(filterLabel)
                                append(" · open Directions manually with the address")
                            },
                            variant = LightTextVariant.Superfine,
                            modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                        )
                        LightText(
                            text = "Filter tag",
                            variant = LightTextVariant.Superfine,
                        )
                        LightText(
                            text = when {
                                state.filterTagQuery.isNotBlank() -> state.filterTagQuery
                                state.isFilterKeyboardVisible -> ""
                                else -> "All places — tap to type"
                            },
                            variant = LightTextVariant.Copy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 0.25f.gridUnitsAsDp()),
                        )
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth(UNDERLINE_WIDTH_FRACTION)
                                .height(UNDERLINE_THICKNESS_PX.designVerticalPxToDp())
                                .background(LightThemeTokens.colors.content),
                        )
                        if (state.filterTagQuery.isNotBlank() && !state.isFilterKeyboardVisible) {
                            LightText(
                                text = "Clear filter",
                                variant = LightTextVariant.Copy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 0.25f.gridUnitsAsDp())
                                    .lightClickable(onClick = { viewModel.clearFilterTag() }),
                            )
                        }
                    }

                    // Closest ranked tags sit under the entry, above the keyboard.
                    if (showLiveAutocomplete) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 1f.gridUnitsAsDp())
                                .padding(top = 0.5f.gridUnitsAsDp(), bottom = 0.25f.gridUnitsAsDp()),
                        ) {
                            LightText(
                                text = if (state.filterTagQuery.isBlank()) "Recent" else "Suggestions",
                                variant = LightTextVariant.Superfine,
                            )
                            state.tagSuggestions.forEach { suggestion ->
                                LightText(
                                    text = suggestion,
                                    variant = LightTextVariant.Copy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 0.35f.gridUnitsAsDp())
                                        .lightClickable(onClick = {
                                            viewModel.selectFilterTag(suggestion)
                                        }),
                                )
                            }
                        }
                    } else if (
                        state.isFilterKeyboardVisible &&
                        state.filterTagQuery.isNotBlank() &&
                        state.tagSuggestions.isEmpty()
                    ) {
                        LightText(
                            text = "No matches",
                            variant = LightTextVariant.Superfine,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 1f.gridUnitsAsDp())
                                .padding(vertical = 0.5f.gridUnitsAsDp()),
                        )
                    }

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 1f.gridUnitsAsDp()),
                    ) {
                        // Preferred / Recent chips when keyboard is closed (quick tap, no typing).
                        if (!state.isFilterKeyboardVisible) {
                            if (state.filterTagQuery.isBlank() && preferredChips.isNotEmpty()) {
                                LightText(
                                    text = "Preferred",
                                    variant = LightTextVariant.Superfine,
                                    modifier = Modifier.padding(top = 0.5f.gridUnitsAsDp()),
                                )
                                preferredChips.forEach { suggestion ->
                                    LightText(
                                        text = suggestion,
                                        variant = LightTextVariant.Copy,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 0.35f.gridUnitsAsDp())
                                            .lightClickable(onClick = {
                                                viewModel.selectFilterTag(suggestion)
                                            }),
                                    )
                                }
                            }
                            if (state.filterTagQuery.isBlank() && state.tagSuggestions.isNotEmpty()) {
                                LightText(
                                    text = "Recent",
                                    variant = LightTextVariant.Superfine,
                                    modifier = Modifier.padding(top = 0.5f.gridUnitsAsDp()),
                                )
                                state.tagSuggestions.forEach { suggestion ->
                                    LightText(
                                        text = suggestion,
                                        variant = LightTextVariant.Copy,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 0.35f.gridUnitsAsDp())
                                            .lightClickable(onClick = {
                                                viewModel.selectFilterTag(suggestion)
                                            }),
                                    )
                                }
                            }
                        }

                        LightText(
                            text = "Star / save here",
                            variant = LightTextVariant.Copy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 0.5f.gridUnitsAsDp())
                                .lightClickable(onClick = {
                                    editText(
                                        title = "Place name",
                                        text = "Starred place",
                                    ) { result ->
                                        if (result is LightTextEditResult.Submitted) {
                                            viewModel.starHere(result.text)
                                        }
                                    }
                                }),
                        )

                        if (state.busy) {
                            LightText(
                                text = "Working…",
                                variant = LightTextVariant.Copy,
                                modifier = Modifier.padding(vertical = 0.5f.gridUnitsAsDp()),
                            )
                        }
                        state.statusMessage?.let { message ->
                            LightText(
                                text = message,
                                variant = LightTextVariant.Copy,
                                modifier = Modifier.padding(vertical = 0.5f.gridUnitsAsDp()),
                            )
                        }
                        state.errorMessage?.let { message ->
                            LightText(
                                text = message,
                                variant = LightTextVariant.Copy,
                                modifier = Modifier.padding(vertical = 0.5f.gridUnitsAsDp()),
                            )
                        }

                        if (state.places.isEmpty()) {
                            LightText(
                                text = "No places yet. Sync from Dawarich or star here.",
                                variant = LightTextVariant.Copy,
                                modifier = Modifier.padding(top = 1f.gridUnitsAsDp()),
                            )
                        } else {
                            state.places.forEach { item ->
                                val distance = if (item.distanceMeters.isFinite()) {
                                    Geo.formatDistance(item.distanceMeters)
                                } else {
                                    "—"
                                }
                                val tags = item.place.tags.joinToString(", ") { it.name }
                                    .ifBlank { "untagged" }
                                LightText(
                                    text = "${item.place.name} · $distance",
                                    variant = LightTextVariant.Copy,
                                    modifier = Modifier.padding(top = 0.75f.gridUnitsAsDp()),
                                )
                                LightText(
                                    text = String.format(
                                        "%.5f, %.5f · %s",
                                        item.place.latitude,
                                        item.place.longitude,
                                        tags,
                                    ),
                                    variant = LightTextVariant.Superfine,
                                    modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                                )
                            }
                        }
                    }

                    if (state.isFilterKeyboardVisible) {
                        LightEmbeddedLp3Keyboard(viewModel = keyboardViewModel)
                    }

                    LightBottomBar(
                        items = listOf(
                            if (state.isFilterKeyboardVisible) {
                                LightBarButton.Text(
                                    text = "HIDE",
                                    onClick = { viewModel.hideFilterKeyboard() },
                                )
                            } else {
                                LightBarButton.LightIcon(
                                    icon = LightIcons.REFRESH,
                                    onClick = { viewModel.syncPlaces() },
                                    contentDescription = "Sync places",
                                )
                            },
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Mirrors light-zulip-tool ChooseParticipants keyboard wiring: keystrokes update
 * the TextFieldState live so ranked tag suggestions can refresh under the entry.
 */
private class TagFilterKeyboardCallback(
    private val state: TextFieldState,
    private val onSubmit: () -> Unit,
) : Lp3RepeatableKeyboardCallback {

    override fun onKeyPressed(code: Int) = Unit

    override fun onSpecialKeyPressed(key: SpecialKey) {
        if (key == SpecialKey.Space) insertAtCursor(" ")
    }

    override fun onKeyReleased(code: Int) {
        insertAtCursor(buildString { appendCodePoint(code) })
    }

    override fun onSpecialKeyReleased(key: SpecialKey) {
        when (key) {
            SpecialKey.Backspace -> deleteBeforeCursor()
            SpecialKey.Return -> onSubmit()
            else -> Unit
        }
    }

    override fun onKeyLongPressed(code: Int) = Unit

    override fun onSpecialKeyLongPressed(key: SpecialKey) {
        if (key == SpecialKey.Backspace) {
            state.edit {
                if (selection.min == 0) return@edit
                delete(0, selection.min)
                selection = TextRange.Zero
            }
        }
    }

    override fun onKeyRepeated(code: Int) {
        insertAtCursor(buildString { appendCodePoint(code) })
    }

    override fun onSpecialKeyRepeated(specialKey: SpecialKey) {
        if (specialKey == SpecialKey.Space) insertAtCursor(" ")
    }

    override fun onSubmitWord(word: CharSequence) = Unit

    private fun insertAtCursor(text: String) {
        state.edit {
            val start = selection.min
            val end = selection.max
            replace(start, end, text)
            selection = TextRange(start + text.length)
        }
    }

    private fun deleteBeforeCursor() {
        state.edit {
            val end = selection.min
            if (end == 0) return@edit
            val start = end - 1
            delete(start, end)
            selection = TextRange(start)
        }
    }
}
