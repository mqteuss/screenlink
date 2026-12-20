package app.screenlink.android.ui.motion

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.LayoutDirection
import app.screenlink.android.model.HomeTab
import kotlin.math.abs

/** A continuous joint between two independent pages. Only the selected tree remains at rest. */
@Composable
internal fun GlassHomePager(
    selected: HomeTab,
    progress: State<Float>,
    modifier: Modifier = Modifier,
    content: @Composable (HomeTab) -> Unit
) {
    val target = if (selected == HomeTab.CHATS) 0f else 1f
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val traveling by remember(target, progress) {
        derivedStateOf { abs(progress.value - target) > 0.001f }
    }
    Box(modifier.clipToBounds()) {
        for (page in HomeTab.entries) {
            if (!traveling && page != selected) continue
            key(page) {
                val selectedPage = page == selected
                val acceptsInput = rememberUpdatedState(selectedPage)
                val focus = LocalFocusManager.current
                var hasFocus by remember { mutableStateOf(false) }
                LaunchedEffect(selectedPage) { if (!selectedPage && hasFocus) focus.clearFocus() }
                val pageIndex = if (page == HomeTab.CHATS) 0f else 1f
                Box(Modifier.fillMaxSize()
                    .onFocusChanged { hasFocus = it.hasFocus }
                    .graphicsLayer { translationX = direction * size.width * (pageIndex - progress.value.coerceIn(0f, 1f)) }
                    .pointerInput(Unit) {
                        // Existing pointer streams otherwise stay with their original target
                        // when a second finger retargets the pill during the slide.
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (!acceptsInput.value) event.changes.forEach { it.consume() }
                            }
                        }
                    }
                    .then(if (selectedPage) Modifier else Modifier
                        .clearAndSetSemantics { hideFromAccessibility() }
                        .onPreviewKeyEvent { true }
                        .focusProperties { onEnter = { cancelFocusChange() } })
                    .focusGroup()
                ) { content(page) }
            }
        }
    }
}
