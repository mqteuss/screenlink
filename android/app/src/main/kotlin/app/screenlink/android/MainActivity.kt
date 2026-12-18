package app.screenlink.android

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.screenlink.android.model.RoomMode
import app.screenlink.android.ui.screens.IncomingInviteOverlay
import app.screenlink.android.ui.screens.LandingScreen
import app.screenlink.android.ui.screens.RoomScreen
import app.screenlink.android.ui.theme.ScreenLinkColors
import app.screenlink.android.ui.theme.ScreenLinkTheme
import app.screenlink.android.viewmodel.RoomViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: RoomViewModel by viewModels()

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.enableMicrophoneAfterPermission()
        } else {
            Toast.makeText(this, "Permissão de microfone negada.", Toast.LENGTH_SHORT).show()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        launchMediaProjectionPrompt()
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startScreenShareWithProjection(data)
        } else {
            viewModel.markScreenSharePending(false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        viewModel.handleIncomingDeepLink(intent?.dataString)

        setContent {
            ScreenLinkTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val localScreenTrack by viewModel.localScreenTrack.collectAsStateWithLifecycle()
                val remoteScreenTracks by viewModel.remoteScreenTracks.collectAsStateWithLifecycle()

                LaunchedEffect(state.mode, state.audioSettings.keepScreenAwake) {
                    if (state.mode == RoomMode.CONNECTED && state.audioSettings.keepScreenAwake) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                LaunchedEffect(state.isFullscreen) {
                    applyFullscreenBars(state.isFullscreen)
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = ScreenLinkColors.Surface,
                    contentColor = ScreenLinkColors.TextPrimary
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                    if (state.mode == RoomMode.LANDING) {
                        LandingScreen(
                            state = state,
                            onCreateRoom = { viewModel.createRoom() },
                            onJoinRoom = { input -> viewModel.joinRoom(input) },
                            onResumeRoom = { viewModel.resumeSavedRoom() },
                            onUpdateProfile = { name, avatar, status ->
                                viewModel.updateProfile(name, avatar, status)
                            },
                            onUpdateServerOrigin = { origin ->
                                viewModel.updateServerOrigin(origin)
                            },
                            onSignIn = { email, pwd -> viewModel.signInAccount(email, pwd) },
                            onSignUp = { email, pwd, handle -> viewModel.signUpAccount(email, pwd, handle) },
                            onSignOut = { viewModel.signOutAccount() },
                            onClearAuthMessages = { viewModel.clearAuthMessages() },
                            onCopyUsername = { handle ->
                                copyToClipboard("Usuário", "@$handle")
                                viewModel.triggerCopiedFeedback("username")
                            },
                            onSendFriendRequest = { handle -> viewModel.sendFriendRequest(handle) },
                            onAcceptFriendRequest = { id -> viewModel.acceptFriendRequest(id) },
                            onRemoveFriendship = { id -> viewModel.removeFriendship(id) },
                            onInviteFriend = { id -> viewModel.inviteFriendToRoom(id) },
                            onDismissError = { viewModel.clearError() }
                        )
                    } else {
                        RoomScreen(
                            state = state,
                            localScreenTrack = localScreenTrack,
                            remoteScreenTracks = remoteScreenTracks,
                            eglBaseContext = viewModel.eglBaseContext,
                            onToggleMicrophone = { handleToggleMicrophone() },
                            onToggleScreenShare = { handleToggleScreenShare(state.sharingScreen) },
                            onToggleSpeakerphone = { viewModel.toggleSpeakerphone() },
                            onTogglePlaybackMute = { viewModel.togglePlaybackMute() },
                            onSetOutputVolume = { viewModel.setOutputVolume(it) },
                            onSetParticipantVolume = { peerId, percent -> viewModel.setParticipantVolume(peerId, percent) },
                            onSetScreenVolume = { peerId, percent -> viewModel.setScreenVolume(peerId, percent) },
                            onUpdateVoiceProcessing = { echo, noise, agc ->
                                viewModel.updateVoiceProcessing(echo, noise, agc)
                            },
                            onSetInterfaceSounds = { viewModel.setInterfaceSoundsEnabled(it) },
                            onTestInterfaceSound = { viewModel.testInterfaceSound() },
                            onSetKeepScreenAwake = { viewModel.setKeepScreenAwake(it) },
                            onUpdateProfile = { name, avatar, status -> viewModel.updateProfile(name, avatar, status) },
                            onSignIn = { email, pwd -> viewModel.signInAccount(email, pwd) },
                            onSignUp = { email, pwd, handle -> viewModel.signUpAccount(email, pwd, handle) },
                            onSignOut = { viewModel.signOutAccount() },
                            onClearAuthMessages = { viewModel.clearAuthMessages() },
                            onCopyUsername = { handle ->
                                copyToClipboard("Usuário", "@$handle")
                                viewModel.triggerCopiedFeedback("username")
                            },
                            onSendFriendRequest = { handle -> viewModel.sendFriendRequest(handle) },
                            onAcceptFriendRequest = { id -> viewModel.acceptFriendRequest(id) },
                            onRemoveFriendship = { id -> viewModel.removeFriendship(id) },
                            onInviteFriend = { id -> viewModel.inviteFriendToRoom(id) },
                            onCopyCode = { code ->
                                copyToClipboard("Código da sala", code)
                                viewModel.triggerCopiedFeedback("code")
                            },
                            onCopyLink = {
                                viewModel.currentInviteLink()?.let { link ->
                                    copyToClipboard("Link da sala", link)
                                    viewModel.triggerCopiedFeedback("link")
                                }
                            },
                            onShareInvite = { shareCurrentInvite() },
                            onFocusScreen = { peerId -> viewModel.setFocusedScreen(peerId) },
                            onToggleFullscreen = { viewModel.setFullscreen(!state.isFullscreen) },
                            onSendChat = { text -> viewModel.sendChatMessage(text) },
                            onChatSheetVisibilityChanged = { open -> viewModel.setChatSheetOpen(open) },
                            onUpdateQuality = { auto, res, fps, adaptive, manualMbps ->
                                viewModel.updateScreenSettings(
                                    automaticQuality = auto,
                                    resolution = res,
                                    fps = fps,
                                    adaptiveBitrate = adaptive,
                                    manualBitrateMbps = manualMbps
                                )
                            },
                            onLeaveRoom = { closeForAll -> viewModel.leaveRoom(closeForAll) },
                            onRetry = { viewModel.retryConnection() },
                            onClearError = { viewModel.clearError() }
                        )
                    }

                    IncomingInviteOverlay(
                        invite = state.friendsState.incomingInvites.firstOrNull(),
                        onAccept = { viewModel.acceptIncomingInvite(it) },
                        onDecline = { viewModel.declineIncomingInvite(it) },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingDeepLink(intent.dataString)
    }

    private fun handleToggleMicrophone() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        viewModel.toggleMicrophone(hasAudioPermission = true)
    }

    private fun handleToggleScreenShare(currentlySharing: Boolean) {
        if (currentlySharing) {
            viewModel.stopScreenShare()
            return
        }
        viewModel.markScreenSharePending(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        launchMediaProjectionPrompt()
    }

    private fun launchMediaProjectionPrompt() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            viewModel.markScreenSharePending(false)
            Toast.makeText(this, "MediaProjection indisponível neste dispositivo.", Toast.LENGTH_SHORT).show()
            return
        }
        screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun shareCurrentInvite() {
        val link = viewModel.currentInviteLink()
        val code = viewModel.uiState.value.joinCode
        val shareText = buildString {
            append("Entre na minha chamada no ScreenLink")
            if (code.isNotBlank()) append(" (código: $code)")
            if (!link.isNullOrBlank()) append("\n$link")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        startActivity(Intent.createChooser(intent, "Convidar para o ScreenLink"))
    }

    private fun applyFullscreenBars(fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
