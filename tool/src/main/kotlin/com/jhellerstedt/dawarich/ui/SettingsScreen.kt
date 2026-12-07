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
        val draftState = rememberTextFieldState(state.tagDraftQuery)
        val keyboardViewModel = rememberTagAutocompleteKeyboard(
            textFieldState = draftState,
            onSubmit = { viewModel.hideTagKeyboard() },
        )
        val reserveSuggestionStrip = tagFilterSuggestionStripReserved(state.isTagKeyboardVisible)
        val editingField = state.editingField

        LaunchedEffect(state.tagDraftQuery, state.editingField) {
            if (draftState.text.toString() != state.tagDraftQuery) {
                draftState.edit {
                    replace(0, length, state.tagDraftQuery)
                    selection = TextRange(state.tagDraftQuery.length)
                }
            }
        }

        LaunchedEffect(draftState.text.toString()) {
            val query = draftState.text.toString()
            if (state.isTagKeyboardVisible && query != state.tagDraftQuery) {
                viewModel.setTagDraftQuery(query)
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
                                if (state.isTagKeyboardVisible) {
                                    viewModel.hideTagKeyboard()
                                } else {
                                    goBack()
                                }
                            },
                        ),
                        center = LightTopBarCenter.Text("Settings"),
                        modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
                    )

                    if (state.isTagKeyboardVisible && editingField != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 1f.gridUnitsAsDp()),
                        ) {
                            LightText(
                                text = when (editingField) {
                                    SettingsTagField.Nearby1 -> "Nearby tag 1"
                                    SettingsTagField.Nearby2 -> "Nearby tag 2"
                                    SettingsTagField.Star -> "Star tag"
                                },
                                variant = LightTextVariant.Superfine,
                            )
                            LightText(
                                text = state.tagDraftQuery,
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
                        if (!state.isTagKeyboardVisible) {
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
                                label = "Star tag",
                                value = state.starTagLabel.ifBlank { "Optional — used when starring here" },
                            ) {
                                viewModel.activateTagField(SettingsTagField.Star)
                            }

                            LightText(
                                text = "Preferred nearby tags",
                                variant = LightTextVariant.Superfine,
                                modifier = Modifier.padding(top = 0.75f.gridUnitsAsDp()),
                            )
                            LightText(
                                text = "Home sections use these when set. Leave blank for overall nearest.",
                                variant = LightTextVariant.Superfine,
                                modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                            )
                            SettingRow(
                                label = "Nearby tag 1",
                                value = state.preferredNearbyTags.getOrElse(0) { "" }
                                    .ifBlank { "Not set — e.g. Starred" },
                            ) {
                                viewModel.activateTagField(SettingsTagField.Nearby1)
                            }
                            SettingRow(
                                label = "Nearby tag 2",
                                value = state.preferredNearbyTags.getOrElse(1) { "" }
                                    .ifBlank { "Not set — e.g. Potential" },
                            ) {
                                viewModel.activateTagField(SettingsTagField.Nearby2)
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

                    if (reserveSuggestionStrip && editingField != null) {
                        TagSuggestionStrip(
                            query = state.tagDraftQuery,
                            suggestions = state.tagSuggestions,
                            onSuggestionSelected = { viewModel.selectTagSuggestion(it) },
                            blankSectionLabel = "Suggestions",
                        )
                        TagAutocompleteEmbeddedKeyboard(viewModel = keyboardViewModel)
                    }

                    if (state.isTagKeyboardVisible) {
                        LightBottomBar(
                            items = listOf(
                                LightBarButton.Text(
                                    text = "HIDE",
                                    onClick = { viewModel.hideTagKeyboard() },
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
