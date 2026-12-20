package app.screenlink.android.ui.motion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.screenlink.android.ui.theme.ScreenLinkColors

/** Compact, opaque tonal indicator. Its spring moves geometry only, never the form or keys. */
@Composable
internal fun GlassAuthModeSelector(
    isSignUp: Boolean,
    enabled: Boolean,
    onSelect: (Boolean) -> Unit
) {
    val reduce = rememberReducedMotionEnabled()
    val fraction = animateFloatAsState(
        if (isSignUp) 1f else 0f,
        if (reduce) snap() else spring(dampingRatio = 1f, stiffness = 580f, visibilityThreshold = 0.001f),
        label = "authModeCapsule"
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val surface = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxWidth().clip(surface).background(ScreenLinkColors.SurfaceAmoled)
        .border(1.dp, ScreenLinkColors.ControlBorder, surface).padding(2.dp)) {
        Canvas(Modifier.matchParentSize()) {
            val half = size.width * 0.5f
            val p = fraction.value.coerceIn(0f, 1f)
            val index = if (rtl) 1f - p else p
            val bridge = GlassNavMotion.bridge(p)
            val stretch = bridge * half * 0.07f
            val settle = Offset(half * index - stretch / 2f, 1.dp.toPx())
            val radius = CornerRadius(size.height / 2f)
            drawRoundRect(ScreenLinkColors.ControlBorderStrong, settle,
                Size(half + stretch, (size.height - 2.dp.toPx()).coerceAtLeast(0f)), radius)
            drawRoundRect(ScreenLinkColors.ControlGraphite, settle + Offset(1.dp.toPx(), 1.dp.toPx()),
                Size((half + stretch - 2.dp.toPx()).coerceAtLeast(0f), (size.height - 4.dp.toPx()).coerceAtLeast(0f)), radius)
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (option in listOf(false, true)) {
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(surface)
                        .selectable(option == isSignUp, enabled = enabled, role = Role.Tab) { onSelect(option) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (option) "Criar conta" else "Entrar", textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (option == isSignUp) ScreenLinkColors.TextPrimary else ScreenLinkColors.TextSecondary)
                }
            }
        }
    }
}

/** One accessible announcement for the real result, not a synthetic success. */
@Composable
internal fun GlassEntryNotice(
    message: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
    elevated: Boolean = false
) {
    var last by remember { mutableStateOf("") }
    var lastError by remember { mutableStateOf(false) }
    if (message.isNotBlank()) SideEffect { last = message; lastError = isError }
    val shown = message.isNotBlank()
    val reduce = rememberReducedMotionEnabled()
    val shape = RoundedCornerShape(if (elevated) 24.dp else 14.dp)
    AnimatedVisibility(
        shown,
        modifier = modifier,
        enter = if (reduce) EnterTransition.None else
            fadeIn(tween(110)) + slideInVertically(tween(180)) { it / 3 } + expandVertically(tween(180)),
        exit = if (reduce) ExitTransition.None else
            fadeOut(tween(95)) + shrinkVertically(tween(150))
    ) {
        Text(
            text = if (shown) message else last,
            style = MaterialTheme.typography.bodySmall,
            color = if (if (shown) isError else lastError) ScreenLinkColors.AccentRed else ScreenLinkColors.TextPrimary,
            modifier = Modifier.clip(shape).background(ScreenLinkColors.ControlGraphite)
                .border(1.dp, ScreenLinkColors.ControlBorder, shape)
                .then(if (shown) Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    else Modifier.clearAndSetSemantics { hideFromAccessibility() })
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
internal fun GlassEntryButtonLabel(label: String, busy: Boolean) {
    val reduce = rememberReducedMotionEnabled()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (busy) {
            if (reduce) {
                Box(Modifier.size(12.dp).clearAndSetSemantics {}.border(1.dp, ScreenLinkColors.TextSecondary, CircleShape))
            } else {
                CircularProgressIndicator(Modifier.size(13.dp).clearAndSetSemantics {}, strokeWidth = 1.5.dp,
                    color = ScreenLinkColors.TextSecondary)
            }
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            modifier = if (busy) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)
    }
}

/** Keep the native modal/drag mechanics. Only the small handle's material is custom. */
@Composable
internal fun GlassEntrySheetHandle() {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Spacer(Modifier.width(36.dp).height(5.dp).clip(CircleShape)
            .background(ScreenLinkColors.ControlBorderStrong))
    }
}

/** Animate inner artwork only. Focus, semantics and the hit rectangle remain fixed. */
@Composable
internal fun Modifier.glassPressedArtwork(interaction: MutableInteractionSource): Modifier {
    val reduce = rememberReducedMotionEnabled()
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed && !reduce) 0.92f else 1f,
        if (reduce) snap() else spring(dampingRatio = 0.9f, stiffness = 780f),
        label = "entryControlPress"
    )
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}
