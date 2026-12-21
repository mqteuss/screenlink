package app.screenlink.android.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.unit.Dp
import app.screenlink.android.ui.components.GlassPendingGlyph
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors as C

internal enum class VoiceGesture { Hold, Lock, Discard, Send }

internal fun voiceGesture(left: Float, up: Float, elapsed: Long, released: Boolean): VoiceGesture = when {
    left >= 80 && left >= up -> VoiceGesture.Discard
    up >= 64 -> VoiceGesture.Lock
    !released -> VoiceGesture.Hold
    elapsed >= MIN_VOICE_RECORDING_MS -> VoiceGesture.Send
    else -> VoiceGesture.Lock
}

// Keep one hit target mounted while the composer changes, including during IME movement.
@Composable
internal fun VoiceAction(
    sendContent: Boolean, attachments: Int, enabled: Boolean, busy: Boolean,
    recording: Boolean, holding: Boolean, onStart: () -> Boolean,
    onHold: (Boolean) -> Unit, onCancel: () -> Unit, onFinish: () -> Unit, onSend: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val reduced = rememberReducedMotionEnabled()
    val micEnabled by rememberUpdatedState(enabled && !sendContent && !recording)
    val start by rememberUpdatedState(onStart)
    val finish by rememberUpdatedState(onFinish)
    val discard by rememberUpdatedState(onCancel)
    val hold by rememberUpdatedState(onHold)
    val origin = remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var drag by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val follow = animateOffsetAsState(drag,
        if (reduced || holding) snap() else spring(.74f, 490f), label = "voiceReturn")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val expansion = animateFloatAsState(when {
        reduced -> 1f
        pressed -> .90f
        holding -> 1.20f
        recording -> 1.04f
        else -> 1f
    }, if (reduced) snap() else spring(.66f, 380f), label = "voicePress")
    val lift = animateFloatAsState(if (!reduced && holding) 1f else 0f,
        if (reduced) snap() else spring(.78f, 430f), label = "voiceLift")
    val ring = if (!reduced && holding) rememberInfiniteTransition(label = "voiceRing").animateFloat(
        0f, 1f, infiniteRepeatable(tween(950, easing = LinearOutSlowInEasing)), label = "voiceBreath"
    ) else null
    val action = when {
        recording -> "Enviar áudio"
        !sendContent -> "Gravar mensagem de voz"
        attachments == 0 -> "Enviar mensagem"
        attachments == 1 -> "Enviar 1 anexo"
        else -> "Enviar $attachments anexos"
    }
    val filled = recording || (sendContent && enabled)
    val surface = animateColorAsState(
        when { holding -> C.AccentRed; filled -> C.PrimarySolid; else -> C.ControlGraphiteActive },
        if (reduced) snap() else tween(140),
        label = "voiceSurface"
    )
    val tint = animateColorAsState(if (filled && !holding) C.PrimarySolidText else C.IconPrimary,
        if (reduced) snap() else tween(140), label = "voiceInk")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp)
            .then(if (attachments > 0) Modifier.testTag("dm-media-send") else Modifier)
            .semantics {
                contentDescription = action
                if (busy) stateDescription = "Preparando envio"
                else if (holding) stateDescription = "Solte para enviar, deslize para cima para travar ou à esquerda para cancelar"
                else if (!sendContent && !recording) stateDescription = "Pronto para gravar"
            }
            .onGloballyPositioned { origin.value = it.positionInWindow() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(false, PointerEventPass.Initial)
                    if (!micEnabled) return@awaitEachGesture
                    val initial = down.position + origin.value
                    down.consume()
                    if (!start()) return@awaitEachGesture
                    hold(true)
                    var completed = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed || event.changes.size > 1) break
                            change.consume()
                            val offset = initial - (change.position + origin.value)
                            val left = offset.x / density
                            val up = offset.y / density
                            drag = androidx.compose.ui.geometry.Offset(left.coerceIn(0f, 80f), up.coerceIn(0f, 64f))
                            val gesture = voiceGesture(left, up, change.uptimeMillis - down.uptimeMillis, !change.pressed)
                            if (gesture == VoiceGesture.Hold) continue
                            completed = true
                            when (gesture) {
                                VoiceGesture.Discard -> discard()
                                VoiceGesture.Send -> finish()
                                VoiceGesture.Lock -> haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                else -> Unit
                            }
                            break
                        }
                    } finally {
                        drag = androidx.compose.ui.geometry.Offset.Zero
                        hold(false)
                        if (!completed) discard()
                    }
                }
            }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                when { recording -> finish(); sendContent -> onSend(); else -> start() }
            }
    ) {
        // Only transform the artwork. The pointer origin and the touch target stay fixed.
        Box(Modifier.fillMaxSize().graphicsLayer {
            val offset = follow.value
            val scale = expansion.value - if (reduced) 0f else offset.x / 80f * .18f
            scaleX = scale
            scaleY = scale
            translationX = if (reduced) 0f else -offset.x.dp.toPx() * .55f
            translationY = -lift.value * 5.dp.toPx() - if (reduced) 0f else offset.y.dp.toPx() * .62f
        }) {
            if (ring != null) Box(Modifier.matchParentSize().graphicsLayer {
                scaleX = 1f + ring.value * .33f
                scaleY = scaleX
                alpha = .38f * (1f - ring.value)
            }.background(C.AccentRed, CircleShape))
            Box(Modifier.fillMaxSize().clip(CircleShape).background(surface.value)
                .border(Dp.Hairline, if (holding) C.PrimarySolid else C.ControlBorderStrong, CircleShape),
                contentAlignment = Alignment.Center) {
                val glyph = when {
                    busy -> null
                    holding -> Icons.Rounded.Mic
                    recording -> Icons.Rounded.ArrowUpward
                    sendContent -> Icons.AutoMirrored.Rounded.Send
                    else -> Icons.Rounded.Mic
                }
                AnimatedContent(glyph, transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None
                    else (fadeIn(tween(150, 45)) + scaleIn(spring(.66f, 410f), .58f) +
                        slideInVertically(tween(200)) { it / 3 }) togetherWith
                        (fadeOut(tween(95)) + scaleOut(tween(110), .66f))
                }, label = "voiceGlyph", contentAlignment = Alignment.Center) { icon ->
                    if (icon == null) GlassPendingGlyph(tint.value, reduced, Modifier.size(19.dp))
                    else Icon(icon, null, tint = tint.value, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}
