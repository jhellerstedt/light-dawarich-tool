package com.jhellerstedt.dawarich.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import com.thelightphone.lp3Keyboard.ui.LayoutOptions
import com.thelightphone.lp3Keyboard.ui.SpecialKey
import com.thelightphone.lp3Keyboard.ui.layout.EnShared
import com.thelightphone.lp3Keyboard.ui.viewmodel.EnQwertyLp3KeyboardViewModel
import com.thelightphone.lp3Keyboard.ui.viewmodel.Lp3KeyboardViewModel
import com.thelightphone.lp3Keyboard.ui.viewmodel.Lp3RepeatableKeyboardCallback
import com.thelightphone.sdk.rememberKeyboardOptions
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.keyboard.LightEmbeddedLp3Keyboard
import com.thelightphone.sdk.ui.lightClickable

/**
 * Fixed-height strip above the embedded keyboard. Always the same height while
 * the keyboard is open so missing suggestions do not shift the keyboard.
 */
@Composable
fun TagSuggestionStrip(
    query: String,
    suggestions: List<String>,
    onSuggestionSelected: (String) -> Unit,
    blankSectionLabel: String = "Recent",
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(TAG_FILTER_SUGGESTION_STRIP_GRID_UNITS.gridUnitsAsDp())
            .padding(horizontal = 1f.gridUnitsAsDp())
            .padding(top = 0.25f.gridUnitsAsDp()),
    ) {
        when {
            suggestions.isNotEmpty() -> {
                LightText(
                    text = if (query.isBlank()) blankSectionLabel else "Suggestions",
                    variant = LightTextVariant.Superfine,
                )
                suggestions.forEach { suggestion ->
                    LightText(
                        text = suggestion,
                        variant = LightTextVariant.Copy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 0.25f.gridUnitsAsDp())
                            .lightClickable(onClick = { onSuggestionSelected(suggestion) }),
                    )
                }
            }
            query.isNotBlank() -> {
                LightText(
                    text = "No matches",
                    variant = LightTextVariant.Superfine,
                    modifier = Modifier.padding(vertical = 0.35f.gridUnitsAsDp()),
                )
            }
            // Blank query with no recent/suggestions: keep empty reserved space.
        }
    }
}

@Composable
fun rememberTagAutocompleteKeyboard(
    textFieldState: TextFieldState,
    onSubmit: () -> Unit,
): Lp3KeyboardViewModel<Unit> {
    val keyboardOptionsFlow = rememberKeyboardOptions()
    val keyboardCallback = remember(textFieldState, onSubmit) {
        TagAutocompleteKeyboardCallback(
            state = textFieldState,
            onSubmit = onSubmit,
        )
    }
    return remember(keyboardCallback, keyboardOptionsFlow) {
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
}

@Composable
fun TagAutocompleteEmbeddedKeyboard(
    viewModel: Lp3KeyboardViewModel<Unit>,
) {
    LightEmbeddedLp3Keyboard(viewModel = viewModel)
}

/**
 * Mirrors light-zulip-tool ChooseParticipants keyboard wiring: keystrokes update
 * the TextFieldState live so ranked tag suggestions can refresh under the entry.
 */
class TagAutocompleteKeyboardCallback(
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
