package com.lagradost.cloudstream3.tv.presentation.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.tv.presentation.focus.tvFocusFill
import com.lagradost.cloudstream3.tv.presentation.theme.TvColors
import com.lagradost.cloudstream3.tv.presentation.theme.TvDimens
import com.lagradost.cloudstream3.tv.presentation.theme.TvShapes
import com.lagradost.cloudstream3.tv.presentation.theme.TvTextStyles
import kotlinx.coroutines.delay

/** Quiet time after the last change typed without the TV keyboard (e.g. from a phone) before it searches. */
private const val RemoteTypingSearchDelayMs = 1_200L

/**
 * Search pill. D-pad focus lands on the pill itself (white fill); OK moves focus into the text
 * field, which opens the system keyboard. [summary] ("Searching 3 sources…") sits on the right.
 *
 * Text can also come from a phone (Google TV / Google Home app keyboard). The TV keyboard is then usually
 * hidden, so the field must keep focus (moving it away closes the connection the phone types into), and
 * [onRemoteTypingPaused] runs a search once typing pauses, without moving focus to the results.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSearchAction: () -> Unit,
    onRemoteTypingPaused: () -> Unit,
    pillFocusRequester: FocusRequester,
    textFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester?,
    onPillFocusChanged: (Boolean) -> Unit,
    summary: String?,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val interactionSource = remember { MutableInteractionSource() }
    val textFocused by interactionSource.collectIsFocusedAsState()
    var pillHasFocus by remember { mutableStateOf(false) }
    val highlighted = pillHasFocus
    val view = LocalView.current
    var isImeVisible by remember { mutableStateOf(false) }
    // The TV keyboard was open and has been closed (Back) while the field kept focus.
    var imeDismissed by remember { mutableStateOf(false) }
    var wasImeVisible by remember { mutableStateOf(false) }
    val currentOnRemoteTypingPaused by rememberUpdatedState(onRemoteTypingPaused)

    DisposableEffect(view) {
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            isImeVisible = ViewCompat.getRootWindowInsets(view)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        view.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose { view.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }

    // After the IME is dismissed with Back the text field keeps focus and the IME grabs D-pad
    // down (re-opening itself); the D-pad / Back keys are then taken before the IME sees them
    // (see the text field's key handling). Focus is not moved away by itself: the TV keyboard also
    // hides when the text is typed on a phone, and leaving the field would cut that input off.
    LaunchedEffect(isImeVisible, textFocused) {
        if (!textFocused || isImeVisible) {
            imeDismissed = false
        } else if (wasImeVisible) {
            imeDismissed = true
        }
        wasImeVisible = isImeVisible && textFocused
    }

    // Typed while the TV keyboard is not on screen (phone keyboard): search once typing pauses.
    LaunchedEffect(value) {
        if (!textFocused || isImeVisible || value.isBlank()) return@LaunchedEffect
        delay(RemoteTypingSearchDelayMs)
        if (textFocused && !isImeVisible) currentOnRemoteTypingPaused()
    }

    val submit = {
        onSearchAction()
        if (downFocusRequester != null) focusManager.moveFocus(FocusDirection.Down)
    }

    val contentColor = if (highlighted) TvColors.OnFocus else TvColors.Text
    val secondaryColor = if (highlighted) TvColors.OnFocusSecondary else TvColors.LabelPanel

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvDimens.SearchFieldGap),
        modifier = modifier
            .width(TvDimens.SearchFieldWidth)
            .height(TvDimens.SearchFieldHeight)
            .focusRequester(pillFocusRequester)
            .focusProperties { down = downFocusRequester ?: FocusRequester.Default }
            .onFocusChanged {
                pillHasFocus = it.hasFocus
                onPillFocusChanged(it.hasFocus)
            }
            .tvFocusFill(focused = highlighted, shape = TvShapes.Pill, container = TvColors.Card)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button) { textFocusRequester.requestFocus() }
            .padding(horizontal = TvDimens.SearchFieldHorizontalPadding),
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = if (highlighted) TvColors.OnFocusSecondary else TvColors.Text2,
            modifier = Modifier.size(TvDimens.SearchFieldIconSize),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                interactionSource = interactionSource,
                textStyle = TvTextStyles.SearchField.copy(color = contentColor),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // A phone keyboard may send Done / Go / Send instead of Search: each of them searches.
                keyboardActions = KeyboardActions(
                    onDone = { submit() },
                    onGo = { submit() },
                    onSearch = { submit() },
                    onSend = { submit() },
                ),
                cursorBrush = SolidColor(contentColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(textFocusRequester)
                    .focusProperties { down = downFocusRequester ?: FocusRequester.Default }
                    // TV keyboard closed with Back: D-pad / Back leave the field before the IME can take them.
                    .onInterceptKeyBeforeSoftKeyboard { keyEvent ->
                        if (!imeDismissed || keyEvent.type != KeyEventType.KeyDown) return@onInterceptKeyBeforeSoftKeyboard false
                        when (keyEvent.key) {
                            Key.DirectionDown -> {
                                downFocusRequester?.requestFocus()
                                true
                            }

                            Key.DirectionUp, Key.Back -> {
                                pillFocusRequester.requestFocus()
                                true
                            }

                            Key.DirectionLeft -> {
                                pillFocusRequester.requestFocus()
                                focusManager.moveFocus(FocusDirection.Left)
                                true
                            }

                            else -> false
                        }
                    }
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                        when (keyEvent.key) {
                            Key.Enter, Key.NumPadEnter -> {
                                submit()
                                true
                            }

                            else -> false
                        }
                    },
            )
            if (value.isBlank()) {
                Text(
                    text = stringResource(R.string.tv_search_input_placeholder),
                    style = TvTextStyles.SearchField,
                    color = if (highlighted) TvColors.DotSeparator else TvColors.Text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (summary != null) {
            Text(
                text = summary,
                style = TvTextStyles.SearchFieldSummary,
                color = secondaryColor,
                maxLines = 1,
            )
        }
    }
}
