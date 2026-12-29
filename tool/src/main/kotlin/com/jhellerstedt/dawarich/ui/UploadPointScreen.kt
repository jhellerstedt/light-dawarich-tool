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

/**
 * Manual upload: note + comma-separated tags with live autocomplete, then upload.
 */
class UploadPointScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Boolean, UploadPointViewModel>(sealedActivity) {

    override val viewModelClass: Class<UploadPointViewModel>
        get() = UploadPointViewModel::class.java

    override fun createViewModel(): UploadPointViewModel =
        UploadPointViewModel(DawarichServices.settings(lightContext))

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val state by viewModel.uiState.collectAsState()
        val tagState = rememberTextFieldState(state.tagQuery)
        val keyboardViewModel = rememberTagAutocompleteKeyboard(
            textFieldState = tagState,
            onSubmit = { viewModel.hideTagKeyboard() },
        )
        val reserveSuggestionStrip = tagFilterSuggestionStripReserved(state.isTagKeyboardVisible)

        LaunchedEffect(state.uploaded) {
            if (state.uploaded) {
                goBack(true)
            }
        }

        LaunchedEffect(state.tagQuery) {
            if (tagState.text.toString() != state.tagQuery) {
                tagState.edit {
                    replace(0, length, state.tagQuery)
                    selection = TextRange(state.tagQuery.length)
                }
            }
        }

        LaunchedEffect(tagState.text.toString()) {
            val query = tagState.text.toString()
            if (query != state.tagQuery) {
                viewModel.setTagQuery(query)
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
                                    goBack(false)
                                }
                            },
                        ),
                        center = LightTopBarCenter.Text("Upload point"),
                        rightButton = LightBarButton.Text(
                            text = if (state.busy) "…" else "SEND",
                            onClick = { if (!state.busy) viewModel.upload() },
                        ),
                        modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
                    )

                    if (state.isTagKeyboardVisible) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 1f.gridUnitsAsDp()),
                        ) {
                            LightText(text = "Tag", variant = LightTextVariant.Superfine)
                            LightText(
                                text = state.tagQuery.ifBlank { "" },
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
                            LightText(
                                text = "Comma-separate multiple tags",
                                variant = LightTextVariant.Superfine,
                                modifier = Modifier.padding(top = 0.25f.gridUnitsAsDp()),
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
                            LightText(
                                text = "Location",
                                variant = LightTextVariant.Superfine,
                            )
                            LightText(
                                text = state.locationLabel,
                                variant = LightTextVariant.Copy,
                                modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
                            )

                            FieldRow(
                                label = "Note",
                                value = state.note.ifBlank { "Optional" },
                            ) {
                                editText(
                                    title = "Note",
                                    text = state.note,
                                ) { result ->
                                    if (result is LightTextEditResult.Submitted) {
                                        viewModel.setNote(result.text)
                                    }
                                }
                            }

                            FieldRow(
                                label = "Tag",
                                value = state.tagQuery.ifBlank { "Optional — tap to type" },
                            ) {
                                viewModel.activateTagInput()
                            }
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

                    if (reserveSuggestionStrip) {
                        TagSuggestionStrip(
                            query = state.tagQuery,
                            suggestions = state.tagSuggestions,
                            onSuggestionSelected = { viewModel.selectTag(it) },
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
private fun FieldRow(label: String, value: String, onClick: () -> Unit) {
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
