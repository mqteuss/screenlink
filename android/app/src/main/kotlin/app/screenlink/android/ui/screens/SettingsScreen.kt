package app.screenlink.android.ui.screens

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import app.screenlink.android.ui.components.GlassGlyph
import app.screenlink.android.ui.components.GlassPendingGlyph
import app.screenlink.android.ui.components.glassPanelArrival
import app.screenlink.android.ui.components.glassPress
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import app.screenlink.android.ui.components.glassMaterializeIn
import app.screenlink.android.ui.components.glassMaterializeOut
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.screenlink.android.BuildConfig
import app.screenlink.android.model.AppUpdateUiState
import app.screenlink.android.model.ConversationStorageSummary
import app.screenlink.android.model.LocalStorageStats
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.model.VideoFps
import app.screenlink.android.model.VideoResolution
import app.screenlink.android.model.formatStorageBytes
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.ui.components.AvatarBadge
import app.screenlink.android.ui.components.ScreenLinkSlider
import app.screenlink.android.ui.components.ScreenLinkSwitch
import app.screenlink.android.ui.components.SegmentedOptionRow
import app.screenlink.android.ui.motion.LocalScreenBackEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private sealed interface StorageConfirmAction {
    data class ClearConversationMedia(val conv: ConversationStorageSummary) : StorageConfirmAction
    data class ClearConversationAll(val conv: ConversationStorageSummary) : StorageConfirmAction
    data object ClearAllMedia : StorageConfirmAction
    data object ClearAllData : StorageConfirmAction
}

private enum class PreferencePage(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Profile("Perfil", Icons.Rounded.Person),
    Account("Conta", Icons.Rounded.AccountCircle),
    Notifications("Notificações", Icons.Rounded.Notifications),
    Appearance("Aparência", Icons.Rounded.Palette),
    Audio("Áudio", Icons.Rounded.Mic),
    Calls("Chamadas", Icons.Rounded.Call),
    Video("Vídeo e compartilhamento", Icons.Rounded.Videocam),
    Storage("Armazenamento", Icons.Rounded.Storage),
    Server("Servidor", Icons.Rounded.Dns),
    Updates("Atualizações", Icons.Rounded.SystemUpdate)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: RoomUiState,
    onBack: () -> Unit,
    onUpdateProfile: (name: String, avatar: String, status: String) -> Unit,
    onPickProfilePhoto: (Uri) -> Unit = {},
    onRemoveProfilePhoto: () -> Unit = {},
    onSignIn: (email: String, password: String) -> Unit,
    onSignUp: (email: String, password: String, username: String) -> Unit,
    onSignOut: () -> Unit,
    onClearAuthMessages: () -> Unit,
    onRefreshStorage: () -> Unit,
    onExportMediaToGallery: () -> Unit,
    onShowNotice: (String) -> Unit,
    onClearConversationMedia: (conversationId: String) -> Unit,
    onClearConversation: (conversationId: String) -> Unit,
    onClearAllMedia: () -> Unit,
    onVacuumDatabase: () -> Unit,
    onClearAllLocalData: () -> Unit,
    onUpdateAudioSettings: (
        outputVolume: Int,
        echoCancellation: Boolean,
        noiseSuppression: Boolean,
        autoGainControl: Boolean,
        interfaceSoundsEnabled: Boolean,
        keepScreenAwake: Boolean
    ) -> Unit,
    onTestInterfaceSound: () -> Unit,
    onUpdateScreenSettings: (
        automaticQuality: Boolean,
        resolution: VideoResolution,
        fps: VideoFps,
        adaptiveBitrate: Boolean,
        manualBitrateMbps: Float,
        includeSystemAudio: Boolean
    ) -> Unit,
    onUpdateServerOrigin: (String) -> Unit,
    onCheckForUpdate: () -> Unit = {},
    onDownloadUpdate: () -> Unit = {}
) {
    val context = LocalContext.current
    val settingsActive = LocalScreenBackEnabled.current
    var page by rememberSaveable { mutableStateOf<PreferencePage?>(null) }
    val rootScroll = rememberScrollState()
    var profileSheetOpen by rememberSaveable { mutableStateOf(false) }
    var authSheetOpen by rememberSaveable { mutableStateOf(false) }
    var confirmAction by remember { mutableStateOf<StorageConfirmAction?>(null) }
    androidx.activity.compose.BackHandler(settingsActive && page != null && !profileSheetOpen && !authSheetOpen && confirmAction == null) { page = null }
    var serverDraft by rememberSaveable(state.serverOrigin) { mutableStateOf(state.serverOrigin) }
    val profilePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickProfilePhoto(uri)
        }
    }
    val hasCustomPhoto = state.profile.avatar.startsWith("data:image/", ignoreCase = true)

    if (settingsActive && authSheetOpen && state.friendsState.signedIn) {
        authSheetOpen = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenLinkColors.SurfaceTertiary)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky Top Bar (refined obsidian tonal separation, zero wireframe divider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ScreenLinkColors.SurfaceBar)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = { if (page == null) onBack() else page = null },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Voltar",
                            tint = ScreenLinkColors.TextPrimary
                        )
                    }
                    Text(
                        text = page?.label ?: "Configurações",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ScreenLinkColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(ScreenLinkColors.ControlGraphite)
                            .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = ScreenLinkColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                HorizontalDivider(color = ScreenLinkColors.HairlineSubtle)
            }

            // Scrollable Settings Body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                androidx.compose.runtime.key(page) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth()
                        .imePadding()
                        .verticalScroll(if (page == null) rootScroll else rememberScrollState())
                        .glassPanelArrival(rememberReducedMotionEnabled())
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val audio = state.audioSettings
                    when (page) {
                    null -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(ScreenLinkColors.ControlGraphite)) {
                        PreferencePage.entries.forEachIndexed { index, entry ->
                            if (index != 0) HorizontalDivider(Modifier.padding(start = 56.dp), color = ScreenLinkColors.HairlineSubtle)
                            Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { page = entry }
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Icon(entry.icon, null, tint = ScreenLinkColors.IconSecondary, modifier = Modifier.size(22.dp))
                                Text(entry.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = ScreenLinkColors.TextPrimary)
                                Icon(Icons.Rounded.ChevronRight, null, tint = ScreenLinkColors.TextTertiary)
                            }
                        }
                    }
                    PreferencePage.Appearance -> SettingsSectionCard("Aparência") {
                        val option = app.screenlink.android.ui.motion.appReduceMotion
                        InlineSwitchRow(title = "Reduzir movimento", subtitle = "O ajuste de acessibilidade do Android também é respeitado",
                            checked = option.value, onCheckedChange = {
                                option.value = it
                                context.getSharedPreferences("appearance", 0).edit().putBoolean("reduce_motion", it).apply()
                            })
                    }
                    PreferencePage.Profile, PreferencePage.Account -> SettingsSectionCard(title = page?.label.orEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AvatarBadge(
                                avatarId = state.profile.avatar,
                                name = state.profile.name,
                                size = 64.dp,
                                isActive = hasCustomPhoto
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = state.friendsState.ownProfile?.displayName?.ifBlank { state.profile.name }
                                        ?: state.profile.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ScreenLinkColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = state.friendsState.ownProfile?.username
                                    ?.takeIf { state.friendsState.signedIn && it.isNotBlank() }
                                    ?.let { "@$it" }
                                    ?: "Modo convidado"
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScreenLinkColors.TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Salva localmente · visível para amigos",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScreenLinkColors.TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (page == PreferencePage.Profile) {
                            CompactPillButton(
                                icon = Icons.Rounded.PhotoCamera,
                                label = "Escolher foto",
                                onClick = {
                                    profilePhotoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            )
                            if (hasCustomPhoto) {
                                CompactPillButton(
                                    icon = Icons.Rounded.DeleteOutline,
                                    label = "Remover foto",
                                    onClick = onRemoveProfilePhoto
                                )
                            }
                            CompactPillButton(
                                icon = Icons.Rounded.Edit,
                                label = "Editar perfil",
                                onClick = { profileSheetOpen = true }
                            )
                            } else if (state.friendsState.signedIn) {
                                CompactPillButton(
                                    icon = Icons.AutoMirrored.Rounded.Logout,
                                    label = "Sair",
                                    onClick = onSignOut
                                )
                            } else {
                                CompactPillButton(
                                    icon = Icons.AutoMirrored.Rounded.Login,
                                    label = "Entrar",
                                    filled = true,
                                    onClick = {
                                        onClearAuthMessages()
                                        authSheetOpen = true
                                    }
                                )
                            }
                        }
                    }

                    PreferencePage.Storage -> StorageSectionCard(
                        stats = state.storageStats,
                        onRefresh = onRefreshStorage,
                        onOpenFolder = {
                            val opened = openScreenLinkMediaFolder(context)
                            if (!opened) {
                                onShowNotice("Nenhum gerenciador de arquivos disponível. Use Salvar na galeria.")
                            }
                        },
                        onExportMedia = onExportMediaToGallery,
                        onRequestClearConvMedia = { conv ->
                            confirmAction = StorageConfirmAction.ClearConversationMedia(conv)
                        },
                        onRequestClearConvAll = { conv ->
                            confirmAction = StorageConfirmAction.ClearConversationAll(conv)
                        },
                        onRequestClearAllMedia = {
                            confirmAction = StorageConfirmAction.ClearAllMedia
                        },
                        onVacuum = onVacuumDatabase,
                        onRequestClearAllData = {
                            confirmAction = StorageConfirmAction.ClearAllData
                        }
                    )

                    PreferencePage.Notifications -> SettingsSectionCard(title = "Notificações") { SocialAlertPreferences() }
                    PreferencePage.Audio -> SettingsSectionCard(title = "Áudio") {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Volume de saída",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ScreenLinkColors.TextPrimary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${audio.outputVolume}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ScreenLinkColors.TextPrimary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            ScreenLinkSlider(
                                value = audio.outputVolume.toFloat(),
                                onValueChange = { value ->
                                    onUpdateAudioSettings(
                                        value.roundToInt(),
                                        audio.echoCancellation,
                                        audio.noiseSuppression,
                                        audio.autoGainControl,
                                        audio.interfaceSoundsEnabled,
                                        audio.keepScreenAwake
                                    )
                                },
                                valueRange = 0f..150f,
                                step = 1f,
                                contentDescription = "Volume de saída",
                                stateDescriptionText = "${audio.outputVolume}%"
                            )
                        }

                        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)

                        InlineSwitchRow(
                            title = "Cancelamento de eco",
                            subtitle = "Evita retorno nos alto-falantes",
                            checked = audio.echoCancellation,
                            onCheckedChange = { enabled ->
                                onUpdateAudioSettings(
                                    audio.outputVolume,
                                    enabled,
                                    audio.noiseSuppression,
                                    audio.autoGainControl,
                                    audio.interfaceSoundsEnabled,
                                    audio.keepScreenAwake
                                )
                            }
                        )
                        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
                        InlineSwitchRow(
                            title = "Supressão de ruído",
                            subtitle = "Reduz ruídos ao redor",
                            checked = audio.noiseSuppression,
                            onCheckedChange = { enabled ->
                                onUpdateAudioSettings(
                                    audio.outputVolume,
                                    audio.echoCancellation,
                                    enabled,
                                    audio.autoGainControl,
                                    audio.interfaceSoundsEnabled,
                                    audio.keepScreenAwake
                                )
                            }
                        )
                        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
                        InlineSwitchRow(
                            title = "Ganho automático",
                            subtitle = "Equilibra o volume da sua voz",
                            checked = audio.autoGainControl,
                            onCheckedChange = { enabled ->
                                onUpdateAudioSettings(
                                    audio.outputVolume,
                                    audio.echoCancellation,
                                    audio.noiseSuppression,
                                    enabled,
                                    audio.interfaceSoundsEnabled,
                                    audio.keepScreenAwake
                                )
                            }
                        )
                        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Sons da interface",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ScreenLinkColors.TextPrimary
                                )
                                Text(
                                    text = "Avisos sonoros da chamada",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScreenLinkColors.TextTertiary
                                )
                            }
                            val testInteraction = remember { MutableInteractionSource() }
                            val testFocused by testInteraction.collectIsFocusedAsState()
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(ScreenLinkColors.ControlGraphite)
                                    .border(
                                        if (testFocused) 2.dp else 1.dp,
                                        if (testFocused) ScreenLinkColors.FocusRing else ScreenLinkColors.ControlBorder,
                                        RoundedCornerShape(999.dp)
                                    )
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "Testar som da interface",
                                        interactionSource = testInteraction,
                                        indication = LocalIndication.current
                                    ) { onTestInterfaceSound() }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Testar",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ScreenLinkColors.TextPrimary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            ScreenLinkSwitch(
                                checked = audio.interfaceSoundsEnabled,
                                onCheckedChange = { enabled ->
                                    onUpdateAudioSettings(
                                        audio.outputVolume,
                                        audio.echoCancellation,
                                        audio.noiseSuppression,
                                        audio.autoGainControl,
                                        enabled,
                                        audio.keepScreenAwake
                                    )
                                },
                                contentDescription = "Sons da interface"
                            )
                        }
                    }
                    PreferencePage.Calls -> SettingsSectionCard(title = "Chamadas") {
                        InlineSwitchRow(
                            title = "Manter tela ligada",
                            subtitle = "Evita bloqueio durante chamadas",
                            checked = audio.keepScreenAwake,
                            onCheckedChange = { enabled ->
                                onUpdateAudioSettings(
                                    audio.outputVolume,
                                    audio.echoCancellation,
                                    audio.noiseSuppression,
                                    audio.autoGainControl,
                                    audio.interfaceSoundsEnabled,
                                    enabled
                                )
                            }
                        )
                    }

                    PreferencePage.Video -> {
                    val screen = state.screenSettings
                    val activeRes = screen.effectiveResolution
                    val activeFps = screen.effectiveFps
                    SettingsSectionCard(
                        title = "Vídeo e compartilhamento",
                        trailing = {
                            Text(
                                text = "${activeRes.label} · ${activeFps.value} FPS",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = ScreenLinkColors.TextSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    ) {
                        InlineSwitchRow(
                            title = "Qualidade automática",
                            subtitle = "720p · até 30 FPS",
                            checked = screen.automaticQuality,
                            onCheckedChange = { auto ->
                                onUpdateScreenSettings(
                                    auto,
                                    screen.resolution,
                                    screen.fps,
                                    screen.adaptiveBitrate,
                                    screen.manualBitrateMbps,
                                    screen.includeSystemAudio
                                )
                            }
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Resolução",
                                style = MaterialTheme.typography.labelMedium,
                                color = ScreenLinkColors.TextSecondary
                            )
                            SegmentedOptionRow(
                                options = listOf(
                                    VideoResolution.P480 to "480p",
                                    VideoResolution.P720 to "720p",
                                    VideoResolution.P1080 to "1080p"
                                ),
                                selected = screen.resolution,
                                enabled = !screen.automaticQuality,
                                onSelect = { res ->
                                    onUpdateScreenSettings(
                                        false,
                                        res,
                                        screen.fps,
                                        screen.adaptiveBitrate,
                                        screen.manualBitrateMbps,
                                        screen.includeSystemAudio
                                    )
                                }
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "FPS",
                                style = MaterialTheme.typography.labelMedium,
                                color = ScreenLinkColors.TextSecondary
                            )
                            SegmentedOptionRow(
                                options = listOf(
                                    VideoFps.FPS15 to "15",
                                    VideoFps.FPS30 to "30",
                                    VideoFps.FPS60 to "60"
                                ),
                                selected = screen.fps,
                                enabled = !screen.automaticQuality,
                                onSelect = { fps ->
                                    onUpdateScreenSettings(
                                        false,
                                        screen.resolution,
                                        fps,
                                        screen.adaptiveBitrate,
                                        screen.manualBitrateMbps,
                                        screen.includeSystemAudio
                                    )
                                }
                            )
                        }

                        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)

                        InlineSwitchRow(
                            title = "Bitrate adaptativo",
                            subtitle = "Ajusta automaticamente à conexão",
                            checked = screen.adaptiveBitrate,
                            onCheckedChange = { adaptive ->
                                onUpdateScreenSettings(
                                    screen.automaticQuality,
                                    screen.resolution,
                                    screen.fps,
                                    adaptive,
                                    screen.manualBitrateMbps,
                                    screen.includeSystemAudio
                                )
                            }
                        )

                        SettingsManualBitrateVisibility(visible = !screen.adaptiveBitrate) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                val bitrateLabel = "${String.format(Locale.forLanguageTag("pt-BR"), "%.1f", screen.manualBitrateMbps)} Mb/s"
                                Row(
                                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Bitrate manual",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ScreenLinkColors.TextPrimary
                                    )
                                    Text(
                                        text = bitrateLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ScreenLinkColors.TextPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                ScreenLinkSlider(
                                    value = screen.manualBitrateMbps,
                                    onValueChange = { mbps ->
                                        onUpdateScreenSettings(
                                            screen.automaticQuality,
                                            screen.resolution,
                                            screen.fps,
                                            false,
                                            mbps,
                                            screen.includeSystemAudio
                                        )
                                    },
                                    valueRange = 0.5f..20f,
                                    step = 0.5f,
                                    contentDescription = "Bitrate manual",
                                    stateDescriptionText = bitrateLabel
                                )
                            }
                        }

                        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Áudio do sistema",
                                style = MaterialTheme.typography.labelLarge,
                                color = ScreenLinkColors.TextPrimary
                            )
                            Text(
                                text = "No app Android, compartilhar a tela ainda não envia o som do aparelho. O microfone funciona separadamente.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScreenLinkColors.TextTertiary
                            )
                        }
                    }

                    }
                    PreferencePage.Server -> SettingsSectionCard(title = "Servidor") {
                        TextField(
                            value = serverDraft,
                            onValueChange = { serverDraft = it },
                            placeholder = {
                                Text(
                                    text = ScreenLinkProtocol.DEFAULT_SERVER_ORIGIN,
                                    color = ScreenLinkColors.TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(14.dp)),
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = {
                                onUpdateServerOrigin(serverDraft)
                                onShowNotice("Servidor salvo.")
                            }),
                            colors = TextFieldDefaults.colors(
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                                focusedContainerColor = ScreenLinkColors.SurfaceTertiary,
                                unfocusedContainerColor = ScreenLinkColors.SurfaceTertiary,
                                focusedTextColor = ScreenLinkColors.TextPrimary,
                                unfocusedTextColor = ScreenLinkColors.TextPrimary,
                                cursorColor = ScreenLinkColors.PrimarySolid
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = {
                                    onUpdateServerOrigin(serverDraft)
                                    onShowNotice("Servidor salvo.")
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ScreenLinkColors.PrimarySolid,
                                    contentColor = ScreenLinkColors.PrimarySolidText
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = "Salvar",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    PreferencePage.Updates -> AppUpdatesSectionCard(
                        updateState = state.appUpdateState,
                        onCheckForUpdate = onCheckForUpdate,
                        onDownloadUpdate = onDownloadUpdate
                    )
                    }
                    Spacer(Modifier.height(24.dp))
                }
                }
            }
        }

        val reduced = rememberReducedMotionEnabled()
        // Transient notice pill
        AnimatedVisibility(
            visible = state.statusNotice.isNotBlank(),
            enter = glassMaterializeIn(reduced),
            exit = glassMaterializeOut(reduced),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Box(
                modifier = Modifier
                    .shadow(
                        elevation = 3.dp,
                        shape = RoundedCornerShape(999.dp),
                        ambientColor = Color.Black.copy(alpha = 0.35f),
                        spotColor = Color.Black.copy(alpha = 0.35f)
                    )
                    .clip(RoundedCornerShape(999.dp))
                    .background(ScreenLinkColors.ControlGraphite)
                    .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = state.statusNotice,
                    style = MaterialTheme.typography.labelMedium,
                    color = ScreenLinkColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (settingsActive && profileSheetOpen) {
        ProfileSheet(
            profile = state.profile,
            showAdvancedServer = false,
            onDismiss = { profileSheetOpen = false },
            onPickProfilePhoto = onPickProfilePhoto,
            onRemoveProfilePhoto = onRemoveProfilePhoto,
            onSave = { name, avatar, status, _ ->
                onUpdateProfile(name, avatar, status)
                profileSheetOpen = false
            }
        )
    }

    if (settingsActive && authSheetOpen) {
        AuthBottomSheet(
            friendsState = state.friendsState,
            onSignIn = onSignIn,
            onSignUp = onSignUp,
            onClearMessages = onClearAuthMessages,
            onDismiss = { authSheetOpen = false }
        )
    }

    confirmAction?.takeIf { settingsActive }?.let { action ->
        val (title, body, confirmLabel, destructive) = when (action) {
            is StorageConfirmAction.ClearConversationMedia -> QuadText(
                "Apagar mídias de ${action.conv.title}?",
                "Remove as fotos, vídeos e áudios salvos localmente. As mensagens de texto serão mantidas.",
                "Apagar mídia",
                false
            )
            is StorageConfirmAction.ClearConversationAll -> QuadText(
                "Limpar conversa com ${action.conv.title}?",
                "Apaga todas as mensagens e mídias locais desta conversa neste aparelho.",
                "Limpar",
                true
            )
            StorageConfirmAction.ClearAllMedia -> QuadText(
                "Apagar todas as mídias locais?",
                "Remove todas as fotos, vídeos e áudios armazenados neste dispositivo. Os textos continuam salvos.",
                "Apagar mídias",
                false
            )
            StorageConfirmAction.ClearAllData -> QuadText(
                "Limpar todos os dados locais?",
                "Apaga permanentemente todas as conversas, mensagens e mídias salvas neste aparelho.",
                "Limpar tudo",
                true
            )
        }
        val reduced = rememberReducedMotionEnabled()
        AlertDialog(
            modifier = Modifier.glassPanelArrival(reduced),
            onDismissRequest = { confirmAction = null },
            containerColor = ScreenLinkColors.SurfaceElevated,
            titleContentColor = ScreenLinkColors.TextPrimary,
            textContentColor = ScreenLinkColors.TextSecondary,
            title = { Text(title, style = MaterialTheme.typography.titleMedium) },
            text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAction = null
                        when (action) {
                            is StorageConfirmAction.ClearConversationMedia -> onClearConversationMedia(action.conv.id)
                            is StorageConfirmAction.ClearConversationAll -> onClearConversation(action.conv.id)
                            StorageConfirmAction.ClearAllMedia -> onClearAllMedia()
                            StorageConfirmAction.ClearAllData -> onClearAllLocalData()
                        }
                    }
                ) {
                    Text(
                        text = confirmLabel,
                        color = if (destructive) ScreenLinkColors.AccentRed else ScreenLinkColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) {
                    Text("Cancelar", color = ScreenLinkColors.TextSecondary)
                }
            }
        )
    }
}

private data class QuadText(val title: String, val body: String, val confirmLabel: String, val destructive: Boolean)

@Composable
internal fun SettingsManualBitrateVisibility(visible: Boolean, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotionEnabled()
    // Commit layout and remove the hidden slider immediately. Only half a card, not the page, moves.
    if (visible) Box(Modifier.glassPanelArrival(reduced)) { content() }
}

private data class StorageUsageFractions(
    val database: Float,
    val photos: Float,
    val videos: Float,
    val audio: Float
) {
    companion object {
        val VectorConverter = TwoWayConverter<StorageUsageFractions, AnimationVector4D>(
            convertToVector = { AnimationVector4D(it.database, it.photos, it.videos, it.audio) },
            convertFromVector = { StorageUsageFractions(it.v1, it.v2, it.v3, it.v4) }
        )

        fun from(stats: LocalStorageStats?): StorageUsageFractions {
            val total = (stats?.totalBytes ?: 0L).coerceAtLeast(1L).toDouble()
            fun ratio(bytes: Long?): Float =
                ((bytes ?: 0L).coerceAtLeast(0L) / total).coerceAtMost(1.0).toFloat()
            return StorageUsageFractions(
                ratio(stats?.dbBytes),
                ratio(stats?.photoBytes),
                ratio(stats?.videoBytes),
                ratio(stats?.audioBytes)
            )
        }
    }
}

@Composable
internal fun SettingsStorageUsageBar(
    stats: LocalStorageStats?,
    audioAccentColor: Color,
    modifier: Modifier = Modifier
) {
    val reduced = rememberReducedMotionEnabled()
    val fractions = animateValueAsState(
        targetValue = StorageUsageFractions.from(stats),
        typeConverter = StorageUsageFractions.VectorConverter,
        animationSpec = if (reduced) snap() else tween(220, easing = FastOutSlowInEasing),
        label = "storageUsage"
    )
    Canvas(
        modifier.fillMaxWidth().height(8.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(ScreenLinkColors.SurfaceElevated)
    ) {
        // Observe the animated values here rather than in composition or measure/layout.
        val parts = fractions.value
        fun weight(ratio: Float) = if (ratio > 0.001f) ratio.coerceAtLeast(0.015f) else 0f
        val db = weight(parts.database)
        val photos = weight(parts.photos)
        val videos = weight(parts.videos)
        val audio = weight(parts.audio)
        val rest = (1f - parts.database - parts.photos - parts.videos - parts.audio).coerceAtLeast(0f)
        val units = db + photos + videos + audio + rest
        if (units <= 0f) return@Canvas
        val pixelsPerUnit = size.width / units
        var left = 0f
        fun drawSegment(weight: Float, color: Color) {
            val width = (weight * pixelsPerUnit).coerceAtMost(size.width - left)
            if (width <= 0f) return
            drawRect(color, topLeft = Offset(left, 0f), size = Size(width, size.height))
            left += width
        }
        drawSegment(db, ScreenLinkColors.AccentBlue)
        drawSegment(photos, ScreenLinkColors.AccentGreen)
        drawSegment(videos, ScreenLinkColors.AccentOrange)
        drawSegment(audio, audioAccentColor)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageSectionCard(
    stats: LocalStorageStats?,
    onRefresh: () -> Unit,
    onOpenFolder: () -> Unit,
    onExportMedia: () -> Unit,
    onRequestClearConvMedia: (ConversationStorageSummary) -> Unit,
    onRequestClearConvAll: (ConversationStorageSummary) -> Unit,
    onRequestClearAllMedia: () -> Unit,
    onVacuum: () -> Unit,
    onRequestClearAllData: () -> Unit
) {
    SettingsSectionCard(
        title = "Armazenamento local",
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stats?.let { formatStorageBytes(it.totalBytes) } ?: "…",
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = ScreenLinkColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false
                )
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Atualizar uso",
                        tint = ScreenLinkColors.IconSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    ) {
        val audioAccentColor = Color(0xFF9B8CFF)
        SettingsStorageUsageBar(stats, audioAccentColor)

        // Legend rows
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StorageLegendRow(
                color = ScreenLinkColors.AccentBlue,
                label = "Mensagens (SQLite)",
                detail = if (stats != null) "${stats.messageCount} msgs" else "…",
                sizeText = stats?.let { formatStorageBytes(it.dbBytes) } ?: "—"
            )
            StorageLegendRow(
                color = ScreenLinkColors.AccentGreen,
                label = "Fotos locais",
                detail = if (stats != null) "${stats.photoCount}" else "…",
                sizeText = stats?.let { formatStorageBytes(it.photoBytes) } ?: "—"
            )
            StorageLegendRow(
                color = ScreenLinkColors.AccentOrange,
                label = "Vídeos locais",
                detail = if (stats != null) "${stats.videoCount}" else "…",
                sizeText = stats?.let { formatStorageBytes(it.videoBytes) } ?: "—"
            )
            StorageLegendRow(
                color = audioAccentColor,
                label = "Áudios locais",
                detail = if (stats != null) "${stats.audioCount}" else "…",
                sizeText = stats?.let { formatStorageBytes(it.audioBytes) } ?: "—"
            )
        }

        // Folder path caption
        val shortPath = remember(stats?.mediaDirPath) {
            val raw = stats?.mediaDirPath.orEmpty()
            if (raw.isBlank()) "…/screenlink_media"
            else if (raw.length > 42) "…" + raw.takeLast(40)
            else raw
        }
        Text(
            text = shortPath,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = ScreenLinkColors.TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Primary folder actions
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactPillButton(
                icon = Icons.Rounded.FolderOpen,
                label = "Abrir pasta",
                onClick = onOpenFolder
            )
            CompactPillButton(
                icon = Icons.Rounded.PermMedia,
                label = "Salvar na galeria",
                onClick = onExportMedia
            )
        }

        // Per-conversation storage list
        val conversations = stats?.conversations.orEmpty()
        if (conversations.isNotEmpty()) {
            HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
            Text(
                text = "Por conversa",
                style = MaterialTheme.typography.labelMedium,
                color = ScreenLinkColors.TextSecondary
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                conversations.forEachIndexed { idx, conv ->
                    ConversationStorageRow(
                        conv = conv,
                        onClearMedia = { onRequestClearConvMedia(conv) },
                        onClearAll = { onRequestClearConvAll(conv) }
                    )
                    if (idx < conversations.lastIndex) {
                        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
                    }
                }
            }
        }

        HorizontalDivider(color = ScreenLinkColors.BorderSubtle)

        // Global cleanup actions
        Text(
            text = "Limpeza geral",
            style = MaterialTheme.typography.labelMedium,
            color = ScreenLinkColors.TextSecondary
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactPillButton(
                icon = Icons.Rounded.CleaningServices,
                label = "Apagar mídias",
                onClick = onRequestClearAllMedia
            )
            CompactPillButton(
                icon = Icons.Rounded.Compress,
                label = "Compactar banco",
                onClick = onVacuum
            )
            CompactPillButton(
                icon = Icons.Rounded.DeleteForever,
                label = "Limpar tudo",
                danger = true,
                onClick = onRequestClearAllData
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConversationStorageRow(
    conv: ConversationStorageSummary,
    onClearMedia: () -> Unit,
    onClearAll: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AvatarBadge(
                avatarId = conv.avatar,
                name = conv.title,
                size = 34.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = conv.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = ScreenLinkColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val mediaLabel = if (conv.mediaCount == 1) "1 mídia" else "${conv.mediaCount} mídias"
                Text(
                    text = "${conv.messageCount} msgs · $mediaLabel · ${formatStorageBytes(conv.mediaBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScreenLinkColors.TextTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val hasMedia = conv.mediaCount > 0 || conv.mediaBytes > 0L
            MiniTextActionPill(
                label = "Apagar mídia",
                enabled = hasMedia,
                onClick = onClearMedia
            )
            MiniTextActionPill(
                label = "Limpar",
                danger = true,
                onClick = onClearAll
            )
        }
    }
}

@Composable
private fun StorageLegendRow(
    color: Color,
    label: String,
    detail: String,
    sizeText: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = ScreenLinkColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = ScreenLinkColors.TextTertiary,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = sizeText,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color = ScreenLinkColors.TextSecondary,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun AppUpdatesSectionCard(
    updateState: AppUpdateUiState,
    onCheckForUpdate: () -> Unit,
    onDownloadUpdate: () -> Unit
) {
    val reduced = rememberReducedMotionEnabled()
    val available = updateState.available.takeIf { !updateState.checking && !updateState.updateOfferUnverified }
    val hasDownloadedFile = remember(updateState.downloadedFilePath) {
        val path = updateState.downloadedFilePath
        !path.isNullOrBlank() && File(path).let { it.isFile && it.length() > 0L }
    }
    val percent = (updateState.progress * 100f).roundToInt().coerceIn(0, 100)

    SettingsSectionCard(title = "Atualizações") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Versão atual · v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = ScreenLinkColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            androidx.compose.animation.AnimatedVisibility(visible = available != null,
                enter = glassMaterializeIn(reduced), exit = androidx.compose.animation.ExitTransition.None) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.SurfaceFloatingHigh)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = available?.version?.let { "v$it" }.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = ScreenLinkColors.AccentGreen,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        if (updateState.statusMessage.isNotBlank()) {
            Text(
                text = updateState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    updateState.updateOfferUnverified ->
                        ScreenLinkColors.AccentOrange
                    updateState.updateCheckError != null && available == null -> ScreenLinkColors.AccentRed
                    available != null && !updateState.downloading -> ScreenLinkColors.AccentGreen
                    else -> ScreenLinkColors.TextTertiary
                }
            )
        }

        if (updateState.downloading) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val progress = updateState.progress.coerceIn(0f, 1f)
                val visual = animateFloatAsState(progress, if (reduced) snap() else tween(130), label = "downloadPaint")
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp))
                    .background(ScreenLinkColors.SurfaceElevated)
                    .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) }
                    .drawBehind {
                        val width = size.width * (if (reduced) progress else visual.value.coerceIn(0f, 1f))
                        drawRoundRect(ScreenLinkColors.PrimarySolid, size = androidx.compose.ui.geometry.Size(width, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f))
                    })
                Text(
                    text = "$percent%",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = ScreenLinkColors.TextSecondary
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when {
                updateState.downloading -> {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(ScreenLinkColors.SurfaceFloatingHigh)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassPendingGlyph(ScreenLinkColors.TextPrimary, reduced, Modifier.size(14.dp))
                        Text(
                            text = "Baixando $percent%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ScreenLinkColors.TextPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                available != null && hasDownloadedFile -> {
                    CompactPillButton(
                        icon = Icons.Rounded.Download,
                        label = "Instalar atualização",
                        filled = true,
                        onClick = onDownloadUpdate
                    )
                }
                available != null -> {
                    CompactPillButton(
                        icon = Icons.Rounded.Download,
                        label = "Baixar v${available.version}",
                        filled = true,
                        onClick = onDownloadUpdate
                    )
                    CompactPillButton(
                        icon = Icons.Rounded.Refresh,
                        label = "Verificar novamente",
                        onClick = onCheckForUpdate
                    )
                }
                else -> {
                    val checkInteraction = remember { MutableInteractionSource() }
                    val checkFocused by checkInteraction.collectIsFocusedAsState()
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(ScreenLinkColors.ControlGraphite)
                            .border(
                                if (checkFocused) 2.dp else 1.dp,
                                if (checkFocused) ScreenLinkColors.FocusRing else ScreenLinkColors.ControlBorder,
                                RoundedCornerShape(999.dp)
                            )
                            .clickable(
                                enabled = !updateState.checking,
                                role = Role.Button,
                                interactionSource = checkInteraction,
                                indication = LocalIndication.current,
                                onClick = onCheckForUpdate
                            )
                            .glassPress(checkInteraction, reduced)
                            .padding(horizontal = 15.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GlassGlyph(updateState.checking, reduced, Modifier.size(16.dp)) { checking ->
                            if (checking) GlassPendingGlyph(ScreenLinkColors.TextPrimary, reduced, Modifier.size(16.dp))
                            else Icon(Icons.Rounded.Refresh, contentDescription = null, tint = ScreenLinkColors.TextPrimary,
                                modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = if (updateState.checking) "Verificando…" else "Verificar atualizações",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ScreenLinkColors.TextPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSectionCard(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(ScreenLinkColors.SurfaceSecondary)
            .border(1.dp, ScreenLinkColors.HairlineSubtle, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ScreenLinkColors.TextPrimary,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .padding(end = if (trailing != null) 8.dp else 0.dp)
                    .semantics { heading() }
            )
            if (trailing != null) {
                Box(Modifier.align(Alignment.CenterVertically)) {
                    trailing()
                }
            }
        }
        content()
    }
}

@Composable
private fun InlineSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    val interactions = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                interactionSource = interactions,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = ScreenLinkColors.TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ScreenLinkColors.TextTertiary
            )
        }
        ScreenLinkSwitch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            rowInteraction = interactions
        )
    }
}

@Composable
private fun CompactPillButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    filled: Boolean = false,
    danger: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val reduced = rememberReducedMotionEnabled()
    val bgColor = when {
        filled -> ScreenLinkColors.PrimarySolid
        danger -> ScreenLinkColors.DangerContainer
        else -> ScreenLinkColors.ControlGraphite
    }
    val fgColor = when {
        filled -> ScreenLinkColors.PrimarySolidText
        danger -> ScreenLinkColors.AccentRed
        else -> ScreenLinkColors.IconPrimary
    }
    val borderColor by animateColorAsState(
        targetValue = when {
            focused && filled -> ScreenLinkColors.AccentBlue
            focused -> ScreenLinkColors.FocusRing
            filled -> Color.Transparent
            danger -> ScreenLinkColors.AccentRed.copy(alpha = 0.45f)
            else -> ScreenLinkColors.ControlBorder
        },
        animationSpec = if (reduced) snap() else tween(160),
        label = "compactPillBorder"
    )
    val borderWidth by animateDpAsState(
        targetValue = when {
            focused -> 2.dp
            filled -> 0.dp
            else -> 1.dp
        },
        animationSpec = if (reduced) snap() else tween(160),
        label = "compactPillBorderWidth"
    )
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .then(
                if (borderWidth > 0.dp) {
                    Modifier.border(borderWidth, borderColor, RoundedCornerShape(999.dp))
                } else {
                    Modifier
                }
            )
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .glassPress(interactionSource, reduced)
            .padding(horizontal = 15.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MiniTextActionPill(
    label: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val reduced = rememberReducedMotionEnabled()
    val bgColor = when {
        !enabled -> ScreenLinkColors.SurfaceBar
        danger -> ScreenLinkColors.DangerContainer
        else -> ScreenLinkColors.ControlGraphite
    }
    val fgColor = when {
        !enabled -> ScreenLinkColors.TextDisabled
        danger -> ScreenLinkColors.AccentRed
        else -> ScreenLinkColors.TextPrimary
    }
    val borderColor = when {
        focused -> ScreenLinkColors.FocusRing
        !enabled -> ScreenLinkColors.HairlineSubtle
        danger -> ScreenLinkColors.AccentRed.copy(alpha = 0.45f)
        else -> ScreenLinkColors.ControlBorder
    }
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(999.dp))
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .glassPress(interactionSource, reduced)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = fgColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun openScreenLinkMediaFolder(context: Context): Boolean {
    val candidates = listOf(
        // 1. Direct DocumentsUI URI to Pictures/ScreenLink (Android 10–16 safe content:// URI)
        Intent(Intent.ACTION_VIEW).apply {
            val docUri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Pictures/ScreenLink"
            )
            setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
        // 2. Downloads / Files app
        Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
        // 3. System document picker
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
        // 4. System gallery
        Intent(Intent.ACTION_VIEW).apply {
            type = "image/*"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    )

    for (intent in candidates) {
        val launched = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (launched) return true
    }
    return false
}
