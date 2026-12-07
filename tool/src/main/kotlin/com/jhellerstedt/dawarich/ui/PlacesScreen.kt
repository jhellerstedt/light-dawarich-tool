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
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import com.jhellerstedt.dawarich.DawarichServices
import com.jhellerstedt.dawarich.location.LocationHelper
import com.jhellerstedt.dawarich.util.Geo
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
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
        val keyboardViewModel = rememberTagAutocompleteKeyboard(
            textFieldState = queryState,
            onSubmit = { viewModel.hideFilterKeyboard() },
        )
        val reserveSuggestionStrip = tagFilterSuggestionStripReserved(state.isFilterKeyboardVisible)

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

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .lightClickable { viewModel.activateFilterInput() }
                            .padding(horizontal = 1f.gridUnitsAsDp()),
                    ) {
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

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 1f.gridUnitsAsDp()),
                    ) {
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
                                text = "No places yet. Sync from Dawarich or tap + to star here.",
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

                    if (reserveSuggestionStrip) {
                        TagSuggestionStrip(
                            query = state.filterTagQuery,
                            suggestions = state.tagSuggestions,
                            onSuggestionSelected = { viewModel.selectFilterTag(it) },
                            blankSectionLabel = "Suggestions",
                        )
                        TagAutocompleteEmbeddedKeyboard(viewModel = keyboardViewModel)
                    }

                    // Sync left; + star/save FAB bottom-right (same corner language as Home ↑).
                    LightBottomBar(
                        items = if (state.isFilterKeyboardVisible) {
                            listOf(
                                LightBarButton.Text(
                                    text = "HIDE",
                                    onClick = { viewModel.hideFilterKeyboard() },
                                ),
                            )
                        } else {
                            listOf(
                                LightBarButton.LightIcon(
                                    icon = LightIcons.REFRESH,
                                    onClick = { viewModel.syncPlaces() },
                                    contentDescription = "Sync places",
                                ),
                                LightBarButton.LightIcon(
                                    icon = LightIcons.ADD,
                                    onClick = {
                                        editText(
                                            title = "Place name",
                                            text = "Starred place",
                                        ) { result ->
                                            if (result is LightTextEditResult.Submitted) {
                                                viewModel.starHere(result.text)
                                            }
                                        }
                                    },
                                    contentDescription = "Star / save here",
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}
