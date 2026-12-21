package app.screenlink.android.ui.screens

import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.screenlink.android.model.ChatMessage
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import app.screenlink.android.ui.theme.ScreenLinkTheme
import app.screenlink.android.viewmodel.DirectComposerDraft
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Exercises the real scrolling viewport and composer with local fixture data only. */
class DirectChatMessageFadeTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val fixtureBounds = AtomicReference(Rect.Zero)
    private val composeImeBottomPx = AtomicInteger()

    private val lastBubble = "Fim da conversa de teste"
    private val fixture = (0..39).map { index ->
        ChatMessage(
            id = "fade-fixture-$index",
            senderId = if (index % 2 == 0) "peer" else "self",
            senderName = if (index % 2 == 0) "Contato demo" else "Eu",
            text = if (index == 39) lastBubble else "Mensagem de exemplo $index",
            sentAt = 1_700_000_000_000L + index * 30_000L
        )
    }

    private fun render(
        height: Dp?,
        edgeToEdge: Boolean = false,
        initialText: String = "",
        onSend: (String) -> Unit = {}
    ) {
        if (edgeToEdge) ui.runOnUiThread {
            ui.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            WindowCompat.setDecorFitsSystemWindows(ui.activity.window, false)
        }
        ui.setContent {
            ScreenLinkTheme {
                val rootImeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
                SideEffect { composeImeBottomPx.set(rootImeBottom) }
                val viewport = if (height != null) Modifier.size(width = 320.dp, height = height)
                    else Modifier.width(320.dp).fillMaxHeight()
                Box(viewport.onGloballyPositioned { fixtureBounds.set(it.boundsInRoot()) }) {
                    DirectChatScreen(
                        peerName = "Contato demo",
                        peerHandle = "demo",
                        peerAvatar = "nova",
                        peerOnline = true,
                        selfUserId = "self",
                        messages = fixture,
                        initialDraft = if (initialText.isBlank()) null else DirectComposerDraft(text = initialText),
                        onBack = {},
                        onCallPeer = {},
                        onSendMessage = { body, _ ->
                            onSend(body)
                            true
                        },
                        onClearConversation = {}
                    )
                }
            }
        }
    }

    private fun messageList() = ui.onNode(
        SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)
    )

    @Test
    fun longPressAfterScrollOpensMessageActions() {
        render(height = 520.dp)
        messageList().performScrollToIndex(12)
        ui.onNodeWithText("Mensagem de exemplo 13", useUnmergedTree = true)
            .assertIsDisplayed().performTouchInput { longClick() }
        ui.onNodeWithText("Responder").assertIsDisplayed()
        ui.onNodeWithText("Copiar").assertIsDisplayed()
    }

    @Test
    fun lastMessageRestsAboveFade() {
        render(height = 460.dp)

        val bubble = ui.onNodeWithText(lastBubble, useUnmergedTree = true).assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val viewport = messageList().fetchSemanticsNode().boundsInRoot
        val pxPerDp = ui.density.density
        val fadeDepthPx = minOf(32f * pxPerDp, viewport.height * 0.22f)
        assertTrue(
            "Last bubble overlaps the faded region",
            bubble.bottom <= viewport.bottom - fadeDepthPx - 5f * pxPerDp
        )

    }

    @Test
    fun composerSendsByTouchWithoutOpeningKeyboard() {
        var sent: String? = null
        val text = "Enviado sem teclado"
        render(height = 460.dp, initialText = text) { sent = it }
        val bounds = snapshot("no-ime-before-touch")
        assertEquals(bounds, 0, composeImeBottomPx.get())
        assertTouchSends(bounds)
        ui.runOnIdle { assertEquals(text, sent) }
    }

    @Test
    fun composerSendsByTouchAfterKeyboardOpensInFullHeightWindow() {
        val text = "Enviado com teclado"
        var sent: String? = null
        render(height = null, edgeToEdge = true) { sent = it }
        snapshot("full-before-keyboard")
        editor().performTouchInput { click() }
        waitForImeToSettle("full")
        editor().performTextInput(text)
        waitForImeToSettle("full-after-entry")
        assertTouchSends(snapshot("full-before-touch"))
        ui.runOnIdle { assertEquals(text, sent) }
    }

    /** Diagnostic replay of the original fixture; deliberately keeps the old assertions. */
    @Test
    fun fixedHeightLegacyImeProbeDoesNotSuppressClipping() {
        // Replays the legacy, non-production host only when explicitly requested.
        assumeTrue("Pass -e screenlinkLegacyImeProbe true for the original fixed-window repro",
            InstrumentationRegistry.getArguments().getString("screenlinkLegacyImeProbe") == "true")
        val text = "Enviado pelo compositor"
        var sent: String? = null
        render(height = 460.dp) { sent = it }
        snapshot("legacy-before-entry")
        editor().performTextInput(text)
        assertTouchSends(snapshot("legacy-before-touch"))
        ui.runOnIdle { assertEquals(text, sent) }
    }

    private fun editor() = ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetText))
    private fun sendButton() = ui.onNodeWithContentDescription("Enviar mensagem")

    private fun assertTouchSends(bounds: String) {
        try {
            sendButton().assertIsDisplayed().performTouchInput { click() }
        } catch (failure: AssertionError) {
            throw AssertionError(bounds, failure)
        }
    }

    private fun waitForImeToSettle(label: String) {
        var previous = -1
        var since = SystemClock.elapsedRealtime()
        try {
            ui.waitUntil(timeoutMillis = 6_000) {
                val current = composeImeBottomPx.get()
                val now = SystemClock.elapsedRealtime()
                if (previous != current) { previous = current; since = now }
                current > 0 && now - since >= 170
            }
        } catch (failure: Throwable) {
            throw AssertionError(snapshot("$label-ime-timeout"), failure)
        }
    }

    private fun SemanticsNodeInteraction.measure(): String = runCatching {
        val clipped = fetchSemanticsNode().boundsInRoot
        "clippedPx=$clipped;unclippedDp=" + getUnclippedBoundsInRoot()
    }.getOrDefault("missing")

    // Only fixture geometry and IME metrics; no dump of messages or semantics tree.
    private fun snapshot(label: String): String {
        val windowIme = ui.runOnIdle {
            val view = ui.activity.window.decorView
            val insets = ViewCompat.getRootWindowInsets(view)
            val type = WindowInsetsCompat.Type.ime()
            val visible = android.graphics.Rect().also { view.getWindowVisibleDisplayFrame(it) }
            "visible=" + insets?.isVisible(type) + ";bottomPx=" + insets?.getInsets(type)?.bottom +
                ";visibleFramePx=" + visible.toShortString()
        }
        val msg = "$label density=" + ui.density.density + " root=" + ui.onRoot().measure() +
            " fixturePx=" + fixtureBounds.get() + " windowIme=" + windowIme +
            " composeImePx=" + composeImeBottomPx.get() + " list=" + messageList().measure() +
            " field=" + editor().measure() + " send=" + sendButton().measure()
        Log.i("ScreenLinkImeFixture", msg)
        return msg
    }

    @Test
    fun gestureStartingInsideFadeReachesTheListInAShortViewport() {
        render(height = 272.dp)
        val list = messageList()
        list.performScrollToIndex(12)
        val before = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        val insetPx = 5f * ui.density.density
        list.performTouchInput {
            swipe(
                start = Offset(center.x, height.toFloat() - insetPx),
                end = Offset(center.x, center.y),
                durationMillis = 320
            )
        }
        val after = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue("The gesture did not scroll the list from the fade area", after > before)
        ui.onNodeWithContentDescription("Gravar mensagem de voz").assertIsDisplayed()
    }
}
