package com.jhellerstedt.dawarich.ui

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
import com.jhellerstedt.dawarich.util.ContinuousTracking
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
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

class SettingsScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, SettingsViewModel>(sealedActivity) {

    override val viewModelClass: Class<SettingsViewModel>
        get() = SettingsViewModel::class.java

    override fun createViewModel(): SettingsViewModel =
        SettingsViewModel(DawarichServices.settings(lightContext))

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val state by viewModel.uiState.collectAsState()
        val draftState = rememberTextFieldState(state.preferredDraftQuery)
        val keyboardViewModel = rememberTagAutocompleteKeyboard(
            textFieldState = draftState,
            onSubmit = { viewModel.hidePreferredKeyboard() },
        )
        val reserveSuggestionStrip = tagFilterSuggestionStripReserved(state.isPreferredKeyboardVisible)
        val editingSlot = state.editingPreferredSlot

        LaunchedEffect(state.preferredDraftQuery, state.editingPreferredSlot) {
            if (draftState.text.toString() != state.preferredDraftQuery) {
                draftState.edit {
                    replace(0, length, state.preferredDraftQuery)
                    selection = TextRange(state.preferredDraftQuery.length)
                }
            }
        }

        LaunchedEffect(draftState.text.toString()) {
            val query = draftState.text.toString()
            if (state.isPreferredKeyboardVisible && query != state.preferredDraftQuery) {
                viewModel.setPreferredDraftQuery(query)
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
                                if (state.isPreferredKeyboardVisible) {
                                    viewModel.hidePreferredKeyboard()
                                } else {
                                    goBack()
                                }
                            },
                        ),
                        center = LightTopBarCenter.Text("Settings"),
                        modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
                    )

                    if (state.isPreferredKeyboardVisible && editingSlot != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 1f.gridUnitsAsDp()),
                        ) {
                            LightText(
                                text = "Nearby tag ${editingSlot + 1}",
                                variant = LightTextVariant.Superfine,
                            )
                            LightText(
                                text = state.preferredDraftQuery,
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
                        }
                    }

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 1f.gridUnitsAsDp()),
                    ) {
                        if (!state.isPreferredKeyboardVisible) {
                            LightText(
                                text = "HTTP and HTTPS are both allowed. Plain HTTP needs the cleartext-http capability (already set in lighttool.toml).",
                                variant = LightTextVariant.Superfine,
                                modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
                            )

                            SettingRow(
                                label = "Server URL",
                                value = state.baseUrl.ifBlank { "Not set" },
                            ) {
                                editText(
                                    title = "Server URL",
                                    text = state.baseUrl,
                                ) { result ->
                                    if (result is LightTextEditResult.Submitted) {
                                        viewModel.saveBaseUrl(result.text)
                                    }
                                }
                            }

                            SettingRow(
                                label = "Log in with QR",
                                value = "Scan Account → API access QR",
                            ) {
                                navigateTo(screenFactory = { QrLoginScreen(it) }) { result ->
                                    result
                                        .onSuccess { credentials -> viewModel.saveFromQr(credentials) }
                                        .onFailure { error -> viewModel.onQrScanFailed(error) }
                                }
                            }

                            SettingRow(
                                label = "API key",
                                value = if (state.hasApiKey) "Saved (encrypted)" else "Not set — or use QR",
                            ) {
                                editText(
                                    title = "API key",
                                    text = "",
                                ) { result ->
                                    if (result is LightTextEditResult.Submitted) {
                                        viewModel.saveApiKey(result.text)
                                    }
                                }
                            }

                            SettingRow(
                                label = "Star tag id",
                                value = state.starTagId.ifBlank { "Optional filter tag" },
                            ) {
                                editText(
                                    title = "Star tag id",
                                    text = state.starTagId,
                                ) { result ->
                                    if (result is LightTextEditResult.Submitted) {
                                        viewModel.saveStarTagId(result.text)
                                    }
                                }
                            }

                            LightText(
                                text = "Preferred nearby tags",
                                variant = LightTextVariant.Superfine,
                                modifier = Modifier.padding(top = 0.75f.gridUnitsAsDp()),
                            )
                            LightText(
                                text = "Home / Places nearest uses these when set. Leave blank for overall nearest. Tap a slot to type with live suggestions.",
                                variant = LightTextVariant.Superfine,
                                modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                            )
                            SettingRow(
                                label = "Nearby tag 1",
                                value = state.preferredNearbyTags.getOrElse(0) { "" }
                                    .ifBlank { "Not set — e.g. Starred" },
                            ) {
                                viewModel.activatePreferredInput(0)
                            }
                            SettingRow(
                                label = "Nearby tag 2",
                                value = state.preferredNearbyTags.getOrElse(1) { "" }
                                    .ifBlank { "Not set — e.g. Potential" },
                            ) {
                                viewModel.activatePreferredInput(1)
                            }

                            SettingRow(
                                label = ContinuousTracking.SETTINGS_LABEL,
                                value = ContinuousTracking.settingsValue(state.autoUploadEnabled),
                            ) {
                                viewModel.toggleAutoUpload()
                            }

                            SettingRow(
                                label = "About",
                                value = "Unofficial client notice",
                            ) {
                                navigateTo(screenFactory = { AboutScreen(it) })
                            }

                            LightText(
                                text = "Clear settings",
                                variant = LightTextVariant.Copy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 1f.gridUnitsAsDp())
                                    .lightClickable(onClick = { viewModel.clearAll() }),
                            )
                        }

                        state.statusMessage?.let { message ->
                            LightText(
                                text = message,
                                variant = LightTextVariant.Copy,
                                modifier = Modifier.padding(top = 1f.gridUnitsAsDp()),
                            )
                        }
                        state.errorMessage?.let { message ->
                            LightText(
                                text = message,
                                variant = LightTextVariant.Copy,
                                modifier = Modifier.padding(top = 1f.gridUnitsAsDp()),
                            )
                        }
                    }

                    if (reserveSuggestionStrip && editingSlot != null) {
                        TagSuggestionStrip(
                            query = state.preferredDraftQuery,
                            suggestions = state.preferredTagSuggestions,
                            onSuggestionSelected = {
                                viewModel.selectPreferredNearbySuggestion(editingSlot, it)
                            },
                            blankSectionLabel = "Suggestions",
                        )
                        TagAutocompleteEmbeddedKeyboard(viewModel = keyboardViewModel)
                    }

                    if (state.isPreferredKeyboardVisible) {
                        LightBottomBar(
                            items = listOf(
                                LightBarButton.Text(
                                    text = "HIDE",
                                    onClick = { viewModel.hidePreferredKeyboard() },
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, value: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 0.75f.gridUnitsAsDp())
            .lightClickable(onClick = onClick),
    ) {
        LightText(text = label, variant = LightTextVariant.Superfine)
        LightText(text = value, variant = LightTextVariant.Copy)
    }
}
