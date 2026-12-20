package app.screenlink.android.ui.screens

import android.net.Uri
import android.os.Trace
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.screenlink.android.data.AccountScopePolicy
import app.screenlink.android.data.LocalMessageDatabase
import app.screenlink.android.model.AVATAR_PRESETS
import app.screenlink.android.model.AppUpdateUiState
import app.screenlink.android.model.FriendEntry
import app.screenlink.android.model.FriendRequestEntry
import app.screenlink.android.model.FriendsUiState
import app.screenlink.android.model.HomeTab
import app.screenlink.android.model.LocalConversation
import app.screenlink.android.model.PeerActivity
import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomInviteSendStatus
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.ui.components.AvatarBadge
import app.screenlink.android.ui.components.ScreenLinkBrandMark
import app.screenlink.android.ui.motion.GlassNavMotion
import app.screenlink.android.ui.motion.GlassHomePager
import app.screenlink.android.ui.motion.GlassEntryButtonLabel
import app.screenlink.android.ui.motion.GlassEntryNotice
import app.screenlink.android.ui.motion.GlassEntrySheetHandle
import app.screenlink.android.ui.motion.glassPressedArtwork
import app.screenlink.android.ui.motion.LocalScreenBackEnabled
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors
import java.text.SimpleDateFormat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private data class ChatInboxItem(
    val conversationId: String,
    val peerUserId: String,
    val displayName: String,
    val handle: String,
    val avatar: String,
    val online: Boolean,
    val lastMessageText: String,
    val lastMessageAt: Long,
    val unreadCount: Int
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LandingScreen(
    state: RoomUiState,
    onSelectHomeTab: (HomeTab) -> Unit,
    onOpenDirectChat: (peerUserId: String, displayName: String, handle: String, avatar: String) -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: (String) -> Unit,
    onResumeRoom: () -> Unit,
    onUpdateProfile: (name: String, avatar: String, status: String) -> Unit,
    onPickProfilePhoto: (Uri) -> Unit = {},
    onRemoveProfilePhoto: () -> Unit = {},
    onUpdateServerOrigin: (String) -> Unit,
    onSignIn: (email: String, password: String) -> Unit,
    onSignUp: (email: String, password: String, username: String) -> Unit,
    onSignOut: () -> Unit,
    onClearAuthMessages: () -> Unit,
    onCopyUsername: (String) -> Unit,
    onSendFriendRequest: (String) -> Unit,
    onAcceptFriendRequest: (String) -> Unit,
    onRemoveFriendship: (String) -> Unit,
    onInviteFriend: (String) -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onDownloadUpdate: () -> Unit = {},
    onDismissUpdateBanner: () -> Unit = {}
) {
    var profileSheetOpen by rememberSaveable { mutableStateOf(false) }
    var authSheetOpen by rememberSaveable { mutableStateOf(false) }
    var friendsSheetOpen by rememberSaveable { mutableStateOf(false) }
    var quickSheetOpen by rememberSaveable { mutableStateOf(false) }
    var joinCodeSheetOpen by rememberSaveable { mutableStateOf(false) }
    var speedDialExpanded by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var joinInput by rememberSaveable { mutableStateOf("") }
    var joinLocalError by rememberSaveable { mutableStateOf("") }
    val isJoining = state.mode == RoomMode.CONNECTING
    val effectiveJoinError = joinLocalError.ifBlank { state.errorMessage }
    val tabState = rememberSaveableStateHolder()
    val reducedMotion = rememberReducedMotionEnabled()
    val targetTabIndex = if (state.homeTab == HomeTab.CHATS) 0f else 1f
    val activeFraction = if (reducedMotion) rememberUpdatedState(targetTabIndex) else animateFloatAsState(
        targetValue = targetTabIndex,
        animationSpec = spring(dampingRatio = 1f, stiffness = 580f, visibilityThreshold = 0.001f),
        label = "homeNavActivePill"
    )
    // A predictive-back underlay can render Home without owning any separate modal windows.
    val homeInteractive = LocalScreenBackEnabled.current
    val inbox = rememberHomeInbox(
        signedIn = state.friendsState.signedIn,
        ownerId = state.friendsState.ownProfile?.id,
        conversations = state.conversations,
        friends = state.friendsState.friends
    )
    val filteredInbox = remember(inbox, searchQuery) { inbox?.let { filterHomeInbox(it, searchQuery) } }

    fun submitJoinCode() {
        if (isJoining) return
        val trimmed = joinInput.trim()
        if (trimmed.isEmpty()) {
            joinLocalError = "Digite um código ou link de sala."
            return
        }
        if (ScreenLinkProtocol.parseRoomEntry(trimmed) == null) {
            joinLocalError = "Cole um código (ex.: ABC234) ou link de sala válido."
            return
        }
        joinLocalError = ""
        onJoinRoom(trimmed)
    }

    if (homeInteractive && authSheetOpen && state.friendsState.signedIn) {
        authSheetOpen = false
    }
    if (state.homeTab != HomeTab.CALLS && speedDialExpanded) {
        speedDialExpanded = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenLinkColors.SurfaceTertiary)
    ) {
        // Minimal Top Bar (refined obsidian tonal separation, zero wireframe divider)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ScreenLinkColors.SurfaceBar)
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ScreenLinkBrandMark(size = 30.dp)
                    Text(
                        text = "ScreenLink",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ScreenLinkColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (state.homeTab != HomeTab.CALLS) {
                    IconButton(
                        onClick = { quickSheetOpen = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Nova ação",
                            tint = ScreenLinkColors.TextPrimary
                        )
                    }
                }

                IconButton(
                    onClick = { speedDialExpanded = false; onOpenSettings() },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Configurações",
                        tint = ScreenLinkColors.TextPrimary,
                        modifier = Modifier.size(21.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { speedDialExpanded = false; profileSheetOpen = true }
                        .semantics { contentDescription = "Abrir perfil" },
                    contentAlignment = Alignment.Center
                ) {
                    AvatarBadge(
                        avatarId = state.profile.avatar,
                        name = state.profile.name,
                        modifier = Modifier.clearAndSetSemantics {},
                        size = 32.dp
                    )
                }
            }
            HorizontalDivider(color = ScreenLinkColors.HairlineSubtle)
        }

        GlassHomePager(
            selected = state.homeTab, progress = activeFraction,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { shownTab ->
            tabState.SaveableStateProvider(shownTab.name) {
                Column(Modifier.fillMaxSize()) {
                    if (shownTab == HomeTab.CHATS) {
                        // The update banner travels as part of Conversations.
                        AnimatedVisibility(
                            visible = state.appUpdateState.available != null &&
                                !state.appUpdateState.checking && !state.appUpdateState.updateOfferUnverified &&
                                !state.appUpdateState.dismissed,
                            enter = fadeIn(tween(180)) + expandVertically(tween(200, easing = FastOutSlowInEasing)),
                            exit = fadeOut(tween(140)) + shrinkVertically(tween(160, easing = FastOutSlowInEasing))
                        ) {
                            AppUpdateBanner(
                                updateState = state.appUpdateState, onAction = onDownloadUpdate,
                                onDismiss = onDismissUpdateBanner
                            )
                        }
                    }
                    when (shownTab) {
                        HomeTab.CHATS -> ChatsTabContent(
                            signedIn = state.friendsState.signedIn,
                            incomingRequests = state.friendsState.incomingRequests,
                            peerActivities = state.peerActivities,
                            mutedConversationIds = state.mutedConversationIds,
                            inbox = inbox,
                            filteredItems = filteredInbox,
                            hasInboxSource = state.conversations.isNotEmpty() || state.friendsState.friends.isNotEmpty(),
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                            joinInput = joinInput,
                            joinErrorMessage = effectiveJoinError,
                            isJoining = isJoining,
                            onJoinInputChange = {
                                joinInput = it
                                joinLocalError = ""
                                if (state.errorMessage.isNotBlank()) onDismissError()
                            },
                            onOpenAuth = {
                                onClearAuthMessages()
                                authSheetOpen = true
                            },
                            onOpenFriendsSheet = { friendsSheetOpen = true },
                            onOpenDirectChat = onOpenDirectChat,
                            onAcceptFriendRequest = onAcceptFriendRequest,
                            onRemoveFriendship = onRemoveFriendship,
                            onCreateRoom = onCreateRoom,
                            onSubmitJoin = { submitJoinCode() }
                        )

                        HomeTab.CALLS -> CallsTabContent(
                            friendsState = state.friendsState,
                            hasSavedRoom = state.savedOwnerSession != null,
                            speedDialExpanded = speedDialExpanded,
                            onToggleSpeedDial = { speedDialExpanded = !speedDialExpanded },
                            onDismissSpeedDial = { speedDialExpanded = false },
                            onCreateRoom = {
                                speedDialExpanded = false
                                onCreateRoom()
                            },
                            onOpenJoinCodeSheet = {
                                speedDialExpanded = false
                                onDismissError()
                                joinCodeSheetOpen = true
                            },
                            onResumeRoom = onResumeRoom,
                            onInviteFriend = onInviteFriend,
                            onOpenAuth = {
                                onClearAuthMessages()
                                authSheetOpen = true
                            }
                        )
                    }
                }
            }
        }

        // Minimal Bottom Navigation Bar
        BottomHomeNavBar(
            selectedTab = state.homeTab,
            activeFraction = activeFraction,
            totalUnreadDms = state.totalUnreadDms,
            onSelectTab = onSelectHomeTab
        )
    }

    GlassEntryNotice(
        message = state.statusNotice,
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 82.dp),
        elevated = true
    )
    }

    if (homeInteractive && quickSheetOpen) {
        QuickActionsSheet(
            signedIn = state.friendsState.signedIn,
            onNewCall = {
                quickSheetOpen = false
                onCreateRoom()
            },
            onJoinWithCode = {
                quickSheetOpen = false
                onDismissError()
                joinCodeSheetOpen = true
            },
            onAddFriend = {
                quickSheetOpen = false
                if (state.friendsState.signedIn) {
                    friendsSheetOpen = true
                } else {
                    onClearAuthMessages()
                    authSheetOpen = true
                }
            },
            onDismiss = { quickSheetOpen = false }
        )
    }

    if (homeInteractive && joinCodeSheetOpen) {
        JoinCodeBottomSheet(
            value = joinInput,
            errorMessage = effectiveJoinError,
            isJoining = isJoining,
            onValueChange = {
                joinInput = it
                joinLocalError = ""
                if (state.errorMessage.isNotBlank()) onDismissError()
            },
            onSubmit = { submitJoinCode() },
            onDismiss = {
                joinLocalError = ""
                joinCodeSheetOpen = false
            }
        )
    }

    if (homeInteractive && friendsSheetOpen) {
        AddFriendAndAccountSheet(
            friendsState = state.friendsState,
            copiedUsername = state.copiedFeedback == "username",
            onCopyUsername = onCopyUsername,
            onSendFriendRequest = onSendFriendRequest,
            onRemoveFriendship = onRemoveFriendship,
            onSignOut = {
                friendsSheetOpen = false
                onSignOut()
            },
            onDismiss = { friendsSheetOpen = false }
        )
    }

    if (homeInteractive && authSheetOpen) {
        AuthBottomSheet(
            friendsState = state.friendsState,
            onSignIn = onSignIn,
            onSignUp = onSignUp,
            onClearMessages = onClearAuthMessages,
            onDismiss = { authSheetOpen = false }
        )
    }

    if (homeInteractive && profileSheetOpen) {
        ProfileSheet(
            profile = state.profile,
            serverOrigin = state.serverOrigin,
            showAdvancedServer = true,
            onDismiss = { profileSheetOpen = false },
            onPickProfilePhoto = onPickProfilePhoto,
            onRemoveProfilePhoto = onRemoveProfilePhoto,
            onSave = { name, avatar, status, origin ->
                onUpdateProfile(name, avatar, status)
                if (origin != null) onUpdateServerOrigin(origin)
                profileSheetOpen = false
            }
        )
    }
}

@Composable
private fun AppUpdateBanner(
    updateState: AppUpdateUiState,
    onAction: () -> Unit,
    onDismiss: () -> Unit
) {
    val available = updateState.available ?: return
    val hasDownloadedFile = remember(updateState.downloadedFilePath) {
        val path = updateState.downloadedFilePath
        !path.isNullOrBlank() && File(path).let { it.isFile && it.length() > 0L }
    }
    val reduce = rememberReducedMotionEnabled()
    val progress = updateState.progress.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    val visualProgress = animateFloatAsState(progress, if (reduce) snap() else tween(140),
        label = "verifiedDownloadProgress")
    val updatePress = remember { MutableInteractionSource() }
    val percent = (progress * 100f).roundToInt()
    val actionLabel = when {
        updateState.downloading -> "$percent%"
        hasDownloadedFile -> "Instalar"
        else -> "Atualizar"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ScreenLinkColors.SurfaceSecondary)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = ScreenLinkColors.TextPrimary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Nova versão v${available.version}",
                    style = MaterialTheme.typography.labelLarge,
                    color = ScreenLinkColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (updateState.downloading) {
                    Text(
                        text = "Baixando atualização…",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScreenLinkColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (hasDownloadedFile) {
                    Text(
                        text = "Pronta para instalar",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScreenLinkColors.AccentGreen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (updateState.updateOfferUnverified) {
                    Text(
                        text = "Sem nova confirmação",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScreenLinkColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (updateState.downloading) ScreenLinkColors.SurfaceFloatingHigh
                        else ScreenLinkColors.PrimarySolid
                    )
                    .clickable(enabled = !updateState.downloading, role = Role.Button, interactionSource = updatePress,
                        indication = LocalIndication.current, onClick = onAction)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (updateState.downloading) ScreenLinkColors.TextPrimary else ScreenLinkColors.PrimarySolidText,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.glassPressedArtwork(updatePress)
                )
            }
            if (!updateState.downloading) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(ScreenLinkColors.SurfaceFloatingHigh)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dispensar",
                        tint = ScreenLinkColors.TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        if (updateState.downloading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) }
                    .drawWithCache {
                        val radius = CornerRadius(size.height / 2f)
                        onDrawBehind {
                            drawRoundRect(ScreenLinkColors.SurfaceFloatingHigh, cornerRadius = radius)
                            val width = size.width * visualProgress.value.coerceIn(0f, 1f)
                            val start = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                            if (width > 0f) drawRoundRect(ScreenLinkColors.PrimarySolid, Offset(start, 0f),
                                Size(width, size.height), CornerRadius(minOf(width, size.height) / 2f))
                        }
                    }
            )
        }
    }
}

// Live snapshots update independently of the tab. Only keep a previous projection for the same owner.
@Composable
private fun rememberHomeInbox(
    signedIn: Boolean,
    ownerId: String?,
    conversations: List<LocalConversation>,
    friends: List<FriendEntry>
): List<ChatInboxItem>? = key(
    signedIn,
    ownerId,
    conversations.takeIf { ownerId == null },
    friends.takeIf { ownerId == null }
) {
    val projection by produceState<List<ChatInboxItem>?>(
        initialValue = if (conversations.isEmpty() && friends.isEmpty()) emptyList() else null,
        key1 = conversations,
        key2 = friends
    ) {
        value = if (!signedIn || (conversations.isEmpty() && friends.isEmpty())) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) {
                traceHome("ScreenLink.Home.InboxIndex") {
                    buildHomeInbox(ownerId, conversations, friends)
                }
            }
        }
    }
    projection
}

private fun buildHomeInbox(
    ownerId: String?,
    conversations: List<LocalConversation>,
    friends: List<FriendEntry>
): List<ChatInboxItem> {
    val ownAccountId = ownerId?.trim()?.takeIf { it.isNotEmpty() }
    val friendsById = friends.associateBy { it.profile.id }
    val map = LinkedHashMap<String, ChatInboxItem>()

    for (conv in conversations) {
        if (conv.kind != "dm") continue
        val peerId = conv.peerUserId ?: AccountScopePolicy.extractPeerUserIdFromConversationId(conv.id) ?: continue
        val friend = friendsById[peerId]
        map[peerId] = ChatInboxItem(
            conversationId = conv.id,
            peerUserId = peerId,
            displayName = friend?.profile?.displayName ?: conv.title,
            handle = friend?.profile?.username ?: conv.handle,
            avatar = friend?.profile?.avatar ?: conv.avatar,
            online = friend?.online ?: false,
            lastMessageText = conv.lastMessageText,
            lastMessageAt = conv.lastMessageAt,
            unreadCount = conv.unreadCount
        )
    }

    for (friend in friends) {
        if (!map.containsKey(friend.profile.id)) {
            val convId = if (ownAccountId != null) {
                AccountScopePolicy.scopedConversationId(ownAccountId, friend.profile.id)
            } else {
                LocalMessageDatabase.dmConversationId(friend.profile.id)
            }
            map[friend.profile.id] = ChatInboxItem(
                conversationId = convId,
                peerUserId = friend.profile.id,
                displayName = friend.profile.displayName,
                handle = friend.profile.username,
                avatar = friend.profile.avatar,
                online = friend.online,
                lastMessageText = "",
                lastMessageAt = 0L,
                unreadCount = 0
            )
        }
    }

    return map.values.sortedWith(
        compareByDescending<ChatInboxItem> { it.lastMessageAt }
            .thenByDescending { it.online }
            .thenBy { it.displayName.lowercase() }
    )
}

private fun filterHomeInbox(items: List<ChatInboxItem>, query: String): List<ChatInboxItem> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return items
    val handleQuery = q.removePrefix("@")
    return traceHome("ScreenLink.Home.FilterInbox") {
        items.filter {
            it.displayName.lowercase().contains(q) ||
                (handleQuery.isNotEmpty() && it.handle.removePrefix("@").lowercase().contains(handleQuery)) ||
                it.lastMessageText.lowercase().contains(q)
        }
    }
}

private inline fun <T> traceHome(name: String, block: () -> T): T {
    // Perfetto/FrameTimeline on the same 60 Hz device: compare 20 warm isolated taps and
    // 10 bursts of rapid reversals. Inspect each 300 ms after a Select*. Compare p95/p99 and
    // missed frame deadlines; verify last tap wins and no warm InboxIndex/FilterInbox unless data changes.
    Trace.beginSection(name)
    return try {
        block()
    } finally {
        Trace.endSection()
    }
}

@Composable
private fun ChatsTabContent(
    signedIn: Boolean,
    incomingRequests: List<FriendRequestEntry>,
    peerActivities: Map<String, PeerActivity>,
    mutedConversationIds: Set<String>,
    inbox: List<ChatInboxItem>?,
    filteredItems: List<ChatInboxItem>?,
    hasInboxSource: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    joinInput: String,
    joinErrorMessage: String,
    isJoining: Boolean,
    onJoinInputChange: (String) -> Unit,
    onOpenAuth: () -> Unit,
    onOpenFriendsSheet: () -> Unit,
    onOpenDirectChat: (peerUserId: String, displayName: String, handle: String, avatar: String) -> Unit,
    onAcceptFriendRequest: (String) -> Unit,
    onRemoveFriendship: (String) -> Unit,
    onCreateRoom: () -> Unit,
    onSubmitJoin: () -> Unit
) {
    if (!signedIn) {
        val accountPress = remember { MutableInteractionSource() }
        val callPress = remember { MutableInteractionSource() }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            ScreenLinkBrandMark(size = 56.dp)
            Text(
                text = "Entre para conversar com amigos",
                style = MaterialTheme.typography.titleLarge,
                color = ScreenLinkColors.TextPrimary,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onOpenAuth,
                interactionSource = accountPress,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.PrimarySolid,
                    contentColor = ScreenLinkColors.PrimarySolidText
                )
            ) {
                Text(
                    text = "Entrar ou criar conta",
                    modifier = Modifier.glassPressedArtwork(accountPress),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(
                color = ScreenLinkColors.BorderSubtle,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Text("Para criar ou entrar numa chamada, não precisa de conta.",
                style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextSecondary,
                textAlign = TextAlign.Center)

            Button(
                onClick = onCreateRoom,
                interactionSource = callPress,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.Surface,
                    contentColor = ScreenLinkColors.TextPrimary
                )
            ) {
                Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp).glassPressedArtwork(callPress))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Iniciar chamada",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            JoinCodeField(
                value = joinInput,
                errorMessage = joinErrorMessage,
                enabled = !isJoining,
                onValueChange = onJoinInputChange,
                onSubmit = onSubmitJoin
            )
            Button(
                onClick = onSubmitJoin,
                enabled = joinInput.isNotBlank() && !isJoining,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.PrimarySolid,
                    contentColor = ScreenLinkColors.PrimarySolidText,
                    disabledContainerColor = ScreenLinkColors.SoftSurface,
                    disabledContentColor = ScreenLinkColors.TextDisabled
                )
            ) {
                GlassEntryButtonLabel(if (isJoining) "Entrando…" else "Entrar", isJoining)
            }
        }
        return
    }

    var requestsExpanded by rememberSaveable {
        mutableStateOf(incomingRequests.size == 1)
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (requestsExpanded) 180f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "requestsChevronRotation"
    )

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact search bar + Add Friend icon button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (inbox?.isNotEmpty() ?: hasInboxSource) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.ControlGraphite)
                        .border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = ScreenLinkColors.IconSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Buscar",
                                modifier = Modifier.clearAndSetSemantics {},
                                style = MaterialTheme.typography.bodyMedium,
                                color = ScreenLinkColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = ScreenLinkColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(ScreenLinkColors.PrimarySolid),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Buscar conversas" }
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Limpar busca",
                                tint = ScreenLinkColors.IconSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(ScreenLinkColors.ControlGraphite)
                    .border(1.dp, ScreenLinkColors.ControlBorder, CircleShape)
                    .clickable(role = Role.Button, onClick = onOpenFriendsSheet),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PersonAdd,
                    contentDescription = "Adicionar amigo",
                    tint = ScreenLinkColors.IconPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (incomingRequests.isEmpty() && filteredItems?.isEmpty() == true) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "Nenhuma conversa encontrada" else "Adicione amigos para conversar",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScreenLinkColors.TextTertiary,
                        textAlign = TextAlign.Center
                    )
                    if (searchQuery.isBlank()) {
                        Button(
                            onClick = onOpenFriendsSheet,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ScreenLinkColors.Surface,
                                contentColor = ScreenLinkColors.TextPrimary
                            )
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Adicionar amigo", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // Collapsible incoming friend requests inside the SAME LazyColumn
                if (incomingRequests.isNotEmpty()) {
                    item(key = "friend_requests_header") {
                        val headerShape = if (requestsExpanded) {
                            RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
                        } else {
                            RoundedCornerShape(18.dp)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .heightIn(min = 48.dp)
                                .clip(headerShape)
                                .background(ScreenLinkColors.SurfaceSecondary)
                                .border(1.dp, ScreenLinkColors.HairlineSubtle, headerShape)
                                .clickable { requestsExpanded = !requestsExpanded }
                                .semantics(mergeDescendants = true) {
                                    stateDescription = if (requestsExpanded) "Expandido" else "Recolhido"
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Pedidos (${incomingRequests.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = ScreenLinkColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = ScreenLinkColors.TextSecondary,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer { rotationZ = chevronRotation }
                            )
                        }
                    }

                    if (requestsExpanded) {
                        items(
                            items = incomingRequests,
                            key = { "req_${it.friendshipId}" }
                        ) { req ->
                            val isLastRequest = req.friendshipId == incomingRequests.last().friendshipId
                            val rowShape = if (isLastRequest) {
                                RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
                            } else {
                                RoundedCornerShape(6.dp)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp)
                                    .clip(rowShape)
                                    .background(ScreenLinkColors.SurfaceSecondary)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AvatarBadge(req.profile.avatar, req.profile.displayName, size = 38.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = req.profile.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ScreenLinkColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "@${req.profile.username}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ScreenLinkColors.TextTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 40.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(ScreenLinkColors.PrimarySolid)
                                        .clickable { onAcceptFriendRequest(req.friendshipId) }
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Aceitar",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ScreenLinkColors.PrimarySolidText,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(ScreenLinkColors.ControlGraphite)
                                        .border(1.dp, ScreenLinkColors.ControlBorder, CircleShape)
                                        .clickable(role = Role.Button) { onRemoveFriendship(req.friendshipId) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Recusar pedido de ${req.profile.displayName}",
                                        tint = ScreenLinkColors.IconSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        item(key = "friend_requests_spacer") {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }

                if (filteredItems?.isEmpty() == true) {
                    item(key = "empty_conversations_inline") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (searchQuery.isNotBlank()) "Nenhuma conversa encontrada" else "Nenhuma conversa ainda",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ScreenLinkColors.TextTertiary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    itemsIndexed(filteredItems.orEmpty(), key = { _, item -> item.conversationId }) { _, item ->
                        ChatInboxRow(
                            item = item,
                            peerActivity = peerActivities[item.peerUserId],
                            isMuted = item.conversationId in mutedConversationIds,
                            onClick = {
                                onOpenDirectChat(
                                    item.peerUserId,
                                    item.displayName,
                                    item.handle,
                                    item.avatar
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatInboxRow(
    item: ChatInboxItem,
    peerActivity: PeerActivity? = null,
    isMuted: Boolean = false,
    onClick: () -> Unit
) {
    val timestampText = remember(item.lastMessageAt) {
        if (item.lastMessageAt > 0L) formatConversationTime(item.lastMessageAt) else ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box {
            AvatarBadge(
                avatarId = item.avatar,
                name = item.displayName,
                size = 46.dp
            )
            if (item.online) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(ScreenLinkColors.AccentGreen)
                        .border(2.dp, ScreenLinkColors.SurfaceTertiary, CircleShape)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (item.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                    color = ScreenLinkColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (timestampText.isNotEmpty()) {
                    Text(
                        text = timestampText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.unreadCount > 0) ScreenLinkColors.TextPrimary else ScreenLinkColors.TextTertiary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val hasActivity = peerActivity != null
                val preview = when {
                    peerActivity == PeerActivity.RECORDING -> "gravando áudio..."
                    peerActivity == PeerActivity.TYPING -> "digitando..."
                    item.lastMessageText.isNotBlank() -> item.lastMessageText
                    item.handle.isNotBlank() -> "@${item.handle}"
                    else -> if (item.online) "Online" else "Offline"
                }
                val previewColor by animateColorAsState(
                    targetValue = when {
                        hasActivity -> ScreenLinkColors.AccentGreen
                        item.unreadCount > 0 -> ScreenLinkColors.TextPrimary
                        else -> ScreenLinkColors.TextTertiary
                    },
                    animationSpec = tween(160),
                    label = "chatPreviewColor"
                )
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (hasActivity) FontWeight.Medium else FontWeight.Normal,
                    color = previewColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isMuted) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsOff,
                        contentDescription = "Conversa silenciada",
                        tint = ScreenLinkColors.TextTertiary,
                        modifier = Modifier.size(14.dp)
                    )
                }
                if (item.unreadCount > 0) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(ScreenLinkColors.PrimarySolid)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (item.unreadCount > 99) "99+" else item.unreadCount.toString(),
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = ScreenLinkColors.PrimarySolidText,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallsTabContent(
    friendsState: FriendsUiState,
    hasSavedRoom: Boolean,
    speedDialExpanded: Boolean,
    onToggleSpeedDial: () -> Unit,
    onDismissSpeedDial: () -> Unit,
    onCreateRoom: () -> Unit,
    onOpenJoinCodeSheet: () -> Unit,
    onResumeRoom: () -> Unit,
    onInviteFriend: (String) -> Unit,
    onOpenAuth: () -> Unit
) {
    val reduced = rememberReducedMotionEnabled()
    val menu = updateTransition(speedDialExpanded, label = "callActionsMorph")
    // One retargetable spring owns both pills, the + glyph and scrim, including reversal.
    val reveal = menu.animateFloat(
        transitionSpec = { if (reduced) snap() else spring(dampingRatio = 1f, stiffness = 650f) },
        label = "sourceToActions"
    ) { if (it) 1f else 0f }
    val stillPresent by remember(reveal) { derivedStateOf { reveal.value > 0.001f } }
    val endRight = LocalLayoutDirection.current == LayoutDirection.Ltr
    val fabInteraction = remember { MutableInteractionSource() }
    val fabFocusRequester = remember { FocusRequester() }
    val firstActionFocusRequester = remember { FocusRequester() }
    val keyboardInput = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val dismissSpeedDial by rememberUpdatedState(onDismissSpeedDial)
    fun dismissActions() {
        dismissSpeedDial()
        if (keyboardInput) fabFocusRequester.requestFocus()
    }
    BackHandler(enabled = speedDialExpanded && LocalScreenBackEnabled.current) {
        dismissActions()
    }

    val fabPressed by fabInteraction.collectIsPressedAsState()
    val fabScale = animateFloatAsState(
        targetValue = if (fabPressed && !reduced) 0.94f else 1f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.9f, stiffness = 780f),
        label = "callsFabScale"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (speedDialExpanded) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    }
                ),
            userScrollEnabled = !speedDialExpanded,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (hasSavedRoom) {
                item(key = "savedRoom") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(ScreenLinkColors.SurfaceSecondary)
                            .clickable(enabled = !speedDialExpanded, role = Role.Button, onClick = onResumeRoom)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(ScreenLinkColors.SoftSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = ScreenLinkColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Retomar última sala",
                            style = MaterialTheme.typography.labelLarge,
                            color = ScreenLinkColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = ScreenLinkColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                item(key = "savedRoomSpacing") { Spacer(Modifier.height(4.dp)) }
            }

            item(key = "friendsHeader") {
                Text(
                    text = "Amigos",
                    style = MaterialTheme.typography.labelMedium,
                    color = ScreenLinkColors.TextTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
            item(key = "friendsHeaderSpacing") { Spacer(Modifier.height(4.dp)) }

            if (!friendsState.signedIn) {
                item(key = "friendSignIn") {
                    Button(
                        onClick = onOpenAuth,
                        enabled = !speedDialExpanded,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp),
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ScreenLinkColors.Surface,
                            contentColor = ScreenLinkColors.TextPrimary
                        )
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Entrar para chamar amigos",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (friendsState.friends.isEmpty()) {
                item(key = "emptyFriends") {
                    Text(
                        text = "Nenhum amigo adicionado ainda.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScreenLinkColors.TextTertiary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                    )
                }
            } else {
                items(friendsState.friends, key = { "friend_${it.friendshipId}" }) { friend ->
                    val inviteStatus = friendsState.roomInviteSendStatus[friend.profile.id]
                    val inviteBusy = inviteStatus == RoomInviteSendStatus.SENDING || inviteStatus == RoomInviteSendStatus.SENT
                    val primaryCta = friend.online && !inviteBusy
                    val btnBg by animateColorAsState(
                        targetValue = if (primaryCta) ScreenLinkColors.PrimarySolid else ScreenLinkColors.ControlGraphite,
                        animationSpec = tween(160),
                        label = "callFriendBg"
                    )
                    val btnFg = if (primaryCta) ScreenLinkColors.PrimarySolidText else ScreenLinkColors.TextSecondary

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box {
                            AvatarBadge(friend.profile.avatar, friend.profile.displayName, size = 40.dp)
                            if (friend.online) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(11.dp)
                                        .clip(CircleShape)
                                        .background(ScreenLinkColors.AccentGreen)
                                        .border(2.dp, ScreenLinkColors.SurfaceTertiary, CircleShape)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = friend.profile.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = ScreenLinkColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (friend.online) "Online" else "@${friend.profile.username}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (friend.online) ScreenLinkColors.AccentGreen else ScreenLinkColors.TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(btnBg)
                                .then(
                                    if (!primaryCta) {
                                        Modifier.border(1.dp, ScreenLinkColors.ControlBorder, RoundedCornerShape(999.dp))
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable(enabled = !inviteBusy && !speedDialExpanded, role = Role.Button) {
                                    onInviteFriend(friend.profile.id)
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (inviteStatus) {
                                    RoomInviteSendStatus.SENDING -> "Enviando"
                                    RoomInviteSendStatus.SENT -> "Enviado"
                                    RoomInviteSendStatus.RETRY -> "Tentar de novo"
                                    null -> "Chamar"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = btnFg,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // Draw an inert dim, never a blur or a full-screen transparency layer.
        if (speedDialExpanded || stillPresent) {
            Spacer(Modifier.fillMaxSize().drawWithCache {
                onDrawBehind { drawRect(Color.Black, alpha = 0.52f * reveal.value.coerceIn(0f, 1f)) }
            }.then(if (speedDialExpanded) Modifier.pointerInput(keyboardInput) {
                detectTapGestures { dismissActions() }
            } else Modifier))
        }

        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (speedDialExpanded || stillPresent) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LaunchedEffect(speedDialExpanded, keyboardInput) {
                        if (speedDialExpanded && keyboardInput) firstActionFocusRequester.requestFocus()
                    }
                    SpeedDialActionPill(
                        label = "Código ou link", icon = Icons.Rounded.Link,
                        containerColor = ScreenLinkColors.ControlGraphite, contentColor = ScreenLinkColors.TextPrimary,
                        modifier = Modifier.focusRequester(firstActionFocusRequester)
                            .menuPillMotion(reveal, endRight, farther = true, enabled = speedDialExpanded),
                        enabled = speedDialExpanded, outlined = true, onClick = onOpenJoinCodeSheet
                    )
                    SpeedDialActionPill(
                        label = "Nova chamada", icon = Icons.Rounded.Call,
                        containerColor = ScreenLinkColors.PrimarySolid, contentColor = ScreenLinkColors.PrimarySolidText,
                        modifier = Modifier.menuPillMotion(reveal, endRight, farther = false, enabled = speedDialExpanded),
                        enabled = speedDialExpanded, onClick = onCreateRoom
                    )
                }
            }

            val fabFocused by fabInteraction.collectIsFocusedAsState()
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .focusRequester(fabFocusRequester)
                    .graphicsLayer {
                        scaleX = fabScale.value
                        scaleY = fabScale.value
                    }
                    .clip(CircleShape)
                    .background(ScreenLinkColors.PrimarySolid)
                    .then(
                        if (fabFocused) {
                            Modifier.border(2.dp, ScreenLinkColors.AccentBlue, CircleShape)
                        } else {
                            Modifier
                        }
                    )
                    .clickable(
                        role = Role.Button,
                        interactionSource = fabInteraction,
                        indication = LocalIndication.current,
                        onClick = { if (speedDialExpanded) dismissActions() else onToggleSpeedDial() }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = if (speedDialExpanded) "Fechar ações da chamada" else "Ações da chamada",
                    tint = ScreenLinkColors.PrimarySolidText,
                    modifier = Modifier
                        .size(26.dp)
                        .graphicsLayer { rotationZ = 45f * reveal.value.coerceIn(0f, 1f) }
                )
            }
        }
    }
}

private fun Modifier.menuPillMotion(
    reveal: State<Float>, endRight: Boolean, farther: Boolean, enabled: Boolean
): Modifier = this.graphicsLayer {
    val p = GlassNavMotion.materialize(reveal.value, farther)
    // Use the centre of the 56dp source FAB, mirrored in RTL.
    val inset = (28.dp.toPx() / size.width.coerceAtLeast(1f)).coerceIn(0f, 0.5f)
    transformOrigin = TransformOrigin(if (endRight) 1f - inset else inset, 1f)
    scaleX = 0.35f + 0.65f * p
    scaleY = 0.65f + 0.35f * p
    translationY = (1f - p) * (40.dp.toPx() + if (farther) size.height + 12.dp.toPx() else 0f)
    alpha = p
}.then(if (enabled) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() })

@Composable
private fun SpeedDialActionPill(
    label: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outlined: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .shadow(
                elevation = 3.dp,
                shape = RoundedCornerShape(999.dp),
                ambientColor = Color.Black.copy(alpha = 0.35f),
                spotColor = Color.Black.copy(alpha = 0.35f)
            )
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .then(
                when {
                    focused -> Modifier.border(2.dp, ScreenLinkColors.AccentBlue, CircleShape)
                    outlined -> Modifier.border(1.dp, ScreenLinkColors.ControlBorder, CircleShape)
                    else -> Modifier
                }
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = contentColor
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JoinCodeBottomSheet(
    value: String,
    errorMessage: String,
    isJoining: Boolean = false,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { GlassEntrySheetHandle() },
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Entrar com código ou link",
                style = MaterialTheme.typography.titleLarge,
                color = ScreenLinkColors.TextPrimary
            )
            JoinCodeField(
                value = value,
                errorMessage = errorMessage,
                enabled = !isJoining,
                onValueChange = onValueChange,
                onSubmit = onSubmit
            )
            Button(
                onClick = onSubmit,
                enabled = value.isNotBlank() && !isJoining,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.PrimarySolid,
                    contentColor = ScreenLinkColors.PrimarySolidText,
                    disabledContainerColor = ScreenLinkColors.SoftSurface,
                    disabledContentColor = ScreenLinkColors.TextDisabled
                )
            ) {
                GlassEntryButtonLabel(if (isJoining) "Entrando…" else "Entrar", isJoining)
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun JoinCodeField(
    value: String,
    errorMessage: String,
    enabled: Boolean = true,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Código ou link") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Link,
                    contentDescription = null,
                    tint = ScreenLinkColors.TextSecondary
                )
            },
            isError = errorMessage.isNotBlank(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (enabled) onSubmit() }),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                errorIndicatorColor = Color.Transparent,
                focusedContainerColor = ScreenLinkColors.Surface,
                unfocusedContainerColor = ScreenLinkColors.Surface,
                disabledContainerColor = ScreenLinkColors.Surface.copy(alpha = 0.6f),
                errorContainerColor = ScreenLinkColors.Surface,
                focusedTextColor = ScreenLinkColors.TextPrimary,
                unfocusedTextColor = ScreenLinkColors.TextPrimary,
                disabledTextColor = ScreenLinkColors.TextDisabled,
                cursorColor = ScreenLinkColors.PrimarySolid
            )
        )
        GlassEntryNotice(message = errorMessage, isError = true)
    }
}

@Composable
private fun BottomHomeNavBar(
    selectedTab: HomeTab,
    activeFraction: State<Float>,
    totalUnreadDms: Int,
    onSelectTab: (HomeTab) -> Unit
) {
    val tabGap = 8.dp

    Layout(
        modifier = Modifier
            .fillMaxWidth()
            // Keep the transparent system-navigation inset on the same AMOLED plane.
            .background(ScreenLinkColors.SurfaceAmoled)
            .navigationBarsPadding()
            .heightIn(min = 58.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        content = {
            Spacer(Modifier.drawWithCache {
                val stroke = 1.dp.toPx()
                val radius = minOf(size.width, size.height) / 2f
                val outerCorner = CornerRadius(radius)
                val innerCorner = CornerRadius((radius - stroke).coerceAtLeast(0f))
                val innerSize = Size(
                    (size.width - stroke * 2).coerceAtLeast(0f),
                    (size.height - stroke * 2).coerceAtLeast(0f)
                )
                val strokeInset = Offset(stroke, stroke)
                onDrawBehind {
                    if (innerSize.width > 0f && innerSize.height > 0f) {
                        drawRoundRect(color = ScreenLinkColors.ControlBorder, cornerRadius = outerCorner)
                        drawRoundRect(
                            color = ScreenLinkColors.ControlGraphite,
                            topLeft = strokeInset,
                            size = innerSize,
                            cornerRadius = innerCorner
                        )
                    }
                }
            })
            Row(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(tabGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomNavItem(
                    label = "Conversas",
                    icon = if (selectedTab == HomeTab.CHATS) Icons.Rounded.ChatBubble else Icons.Rounded.ChatBubbleOutline,
                    selected = selectedTab == HomeTab.CHATS,
                    badgeCount = totalUnreadDms,
                    onClick = { traceHome("ScreenLink.Home.SelectChats") { onSelectTab(HomeTab.CHATS) } },
                    modifier = Modifier.weight(1f)
                )
                BottomNavItem(
                    label = "Chamadas",
                    icon = Icons.Rounded.Call,
                    selected = selectedTab == HomeTab.CALLS,
                    badgeCount = 0,
                    onClick = { traceHome("ScreenLink.Home.SelectCalls") { onSelectTab(HomeTab.CALLS) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    ) { measurables, constraints ->
        val tabs = measurables[1].measure(constraints)
        val pillWidth = ((tabs.width - tabGap.roundToPx()) / 2).coerceAtLeast(0)
        val pill = measurables[0].measure(Constraints.fixed(pillWidth, tabs.height))
        val travelPx = (tabs.width - pillWidth).toFloat()
        val leftToRight = layoutDirection == LayoutDirection.Ltr
        layout(tabs.width, tabs.height) {
            pill.placeWithLayer(0, 0) {
                // The only per-frame read is a property of the pill's independent layer.
                // Tabs, touch targets and the drawing commands above remain stationary.
                val fraction = activeFraction.value.coerceIn(0f, 1f)
                val bridge = GlassNavMotion.bridge(fraction)
                scaleX = 1f + 0.085f * bridge
                scaleY = 1f - 0.055f * bridge
                translationX = (if (leftToRight) fraction else 1f - fraction) * travelPx
            }
            tabs.place(0, 0)
        }
    }
}

@Composable
private fun BottomNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val reduced = rememberReducedMotionEnabled()
    val press = animateFloatAsState(
        targetValue = if (pressed && !reduced) 0.9f else 1f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.9f, stiffness = 780f),
        label = "tabPress"
    )
    val contentColor = if (selected) ScreenLinkColors.IconPrimary else ScreenLinkColors.IconSecondary
    val tabDescription = when {
        badgeCount == 1 -> "$label, 1 não lida"
        badgeCount > 1 -> "$label, $badgeCount não lidas"
        else -> label
    }

    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .then(
                if (focused) {
                    Modifier.border(2.dp, ScreenLinkColors.FocusRing, CircleShape)
                } else {
                    Modifier
                }
            )
            .selectable(
                selected = selected,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                contentDescription = tabDescription
            }
            .padding(vertical = 6.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(21.dp).graphicsLayer { scaleX = press.value; scaleY = press.value }
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 8.dp, y = (-4).dp)
                        .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.PrimarySolid)
                        .border(1.5.dp, ScreenLinkColors.SurfaceAmoled, CircleShape)
                        .padding(horizontal = 4.dp)
                        .clearAndSetSemantics {},
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = ScreenLinkColors.PrimarySolidText,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.clearAndSetSemantics {},
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickActionsSheet(
    signedIn: Boolean,
    onNewCall: () -> Unit,
    onJoinWithCode: () -> Unit,
    onAddFriend: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { GlassEntrySheetHandle() },
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickActionRow(icon = Icons.Rounded.Call, label = "Nova chamada", onClick = onNewCall)
            QuickActionRow(icon = Icons.Rounded.Link, label = "Entrar com código ou link", onClick = onJoinWithCode)
            QuickActionRow(
                icon = Icons.Rounded.PersonAdd,
                label = if (signedIn) "Adicionar amigo" else "Entrar ou criar conta",
                onClick = onAddFriend
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun QuickActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ScreenLinkColors.Surface)
            .clickable(role = Role.Button, interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = ScreenLinkColors.TextPrimary, modifier = Modifier.size(20.dp).glassPressedArtwork(interaction))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = ScreenLinkColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddFriendAndAccountSheet(
    friendsState: FriendsUiState,
    copiedUsername: Boolean,
    onCopyUsername: (String) -> Unit,
    onSendFriendRequest: (String) -> Unit,
    onRemoveFriendship: (String) -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var addQuery by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { GlassEntrySheetHandle() },
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Adicionar amigo",
                style = MaterialTheme.typography.titleLarge,
                color = ScreenLinkColors.TextPrimary
            )

            TextField(
                value = addQuery,
                onValueChange = { addQuery = it.take(25) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "@usuario",
                        color = ScreenLinkColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.PersonAdd,
                        contentDescription = null,
                        tint = ScreenLinkColors.TextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                },
                trailingIcon = {
                    IconButton(
                        onClick = {
                            if (addQuery.isNotBlank()) {
                                onSendFriendRequest(addQuery)
                                addQuery = ""
                            }
                        },
                        enabled = addQuery.isNotBlank()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Enviar pedido",
                            tint = if (addQuery.isNotBlank()) ScreenLinkColors.PrimarySolid else ScreenLinkColors.TextDisabled
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (addQuery.isNotBlank()) {
                        onSendFriendRequest(addQuery)
                        addQuery = ""
                    }
                }),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedContainerColor = ScreenLinkColors.Surface,
                    unfocusedContainerColor = ScreenLinkColors.Surface,
                    focusedTextColor = ScreenLinkColors.TextPrimary,
                    unfocusedTextColor = ScreenLinkColors.TextPrimary,
                    cursorColor = ScreenLinkColors.PrimarySolid
                )
            )

            GlassEntryNotice(
                message = friendsState.requestFeedback,
                isError = friendsState.requestFeedbackIsError
            )

            if (friendsState.outgoingRequests.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Pedidos enviados",
                        style = MaterialTheme.typography.labelSmall,
                        color = ScreenLinkColors.TextTertiary
                    )
                    for (req in friendsState.outgoingRequests) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ScreenLinkColors.SurfaceSecondary)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AvatarBadge(req.profile.avatar, req.profile.displayName, size = 32.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = req.profile.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ScreenLinkColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${req.profile.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScreenLinkColors.TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onRemoveFriendship(req.friendshipId) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Cancelar",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ScreenLinkColors.TextSecondary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            friendsState.ownProfile?.let { own ->
                HorizontalDivider(color = ScreenLinkColors.BorderSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (copiedUsername) ScreenLinkColors.SurfaceElevatedSecondary
                                    else ScreenLinkColors.Surface
                                )
                                .clickable { onCopyUsername(own.username) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (copiedUsername) "Copiado" else "@${own.username}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = if (copiedUsername) FontFamily.Default else FontFamily.Monospace,
                                color = ScreenLinkColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = if (copiedUsername) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Copiar @usuario",
                                tint = ScreenLinkColors.TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(ScreenLinkColors.Surface)
                            .clickable(onClick = onSignOut)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Sair",
                            style = MaterialTheme.typography.labelMedium,
                            color = ScreenLinkColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

private fun formatConversationTime(timestampMs: Long): String {
    val msgCal = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val nowCal = Calendar.getInstance()
    val sameDay = msgCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
        msgCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
    if (sameDay) {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
    }
    nowCal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterday = msgCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
        msgCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
    if (yesterday) {
        return "Ontem"
    }
    return SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date(timestampMs))
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileSheet(
    profile: RoomProfile,
    serverOrigin: String = ScreenLinkProtocol.DEFAULT_SERVER_ORIGIN,
    showAdvancedServer: Boolean = false,
    onDismiss: () -> Unit,
    onPickProfilePhoto: (Uri) -> Unit = {},
    onRemoveProfilePhoto: () -> Unit = {},
    onSave: (name: String, avatar: String, status: String, serverOrigin: String?) -> Unit
) {
    val reduce = rememberReducedMotionEnabled()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable(profile.name) { mutableStateOf(profile.name) }
    var status by rememberSaveable(profile.status) { mutableStateOf(profile.status) }
    var avatar by rememberSaveable(profile.avatar) { mutableStateOf(profile.avatar) }
    var server by rememberSaveable(serverOrigin) { mutableStateOf(serverOrigin) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickProfilePhoto(uri)
        }
    }
    val hasCustomPhoto = avatar.startsWith("data:image/", ignoreCase = true)

    val chevronRotation = animateFloatAsState(
        targetValue = if (advancedExpanded) 180f else 0f,
        animationSpec = if (reduce) snap() else spring(dampingRatio = 1f, stiffness = 640f),
        label = "advancedChevron"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { GlassEntrySheetHandle() },
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Seu perfil", style = MaterialTheme.typography.titleLarge, color = ScreenLinkColors.TextPrimary)

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AvatarBadge(
                    avatarId = avatar,
                    name = name,
                    size = 64.dp,
                    isActive = hasCustomPhoto
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, ScreenLinkColors.Border),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = ScreenLinkColors.SurfaceSecondary,
                            contentColor = ScreenLinkColors.TextPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Escolher foto",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (hasCustomPhoto) {
                        OutlinedButton(
                            onClick = onRemoveProfilePhoto,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, ScreenLinkColors.Border),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = ScreenLinkColors.TextSecondary
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Remover foto",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                Text(
                    text = "Salva localmente · visível para amigos",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScreenLinkColors.TextTertiary,
                    textAlign = TextAlign.Center
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (preset in AVATAR_PRESETS) {
                    val selected = preset.id == avatar
                    val ringColor by animateColorAsState(
                        targetValue = if (selected) ScreenLinkColors.PrimarySolid else ScreenLinkColors.Border,
                        animationSpec = if (reduce) snap() else tween(160, easing = FastOutSlowInEasing),
                        label = "presetRing"
                    )
                    val scale = animateFloatAsState(
                        targetValue = if (selected && !reduce) 1.06f else 1f,
                        animationSpec = if (reduce) snap() else spring(dampingRatio = 0.95f, stiffness = 700f),
                        label = "presetScale"
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .selectable(selected = selected, role = Role.RadioButton) { avatar = preset.id }
                            .semantics { contentDescription = preset.label },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(Modifier.size(42.dp)
                            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(preset.colorStart), Color(preset.colorEnd))))
                            .border(if (selected) 2.5.dp else 1.dp, ringColor, CircleShape)
                            .clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                            Text(preset.label.take(1), color = Color(0xFF0D0D0D), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(28) },
                label = { Text("Nome") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ScreenLinkColors.BorderStrong,
                    unfocusedBorderColor = ScreenLinkColors.Border,
                    focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                    unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                    focusedLabelColor = ScreenLinkColors.TextSecondary,
                    focusedTextColor = ScreenLinkColors.TextPrimary,
                    unfocusedTextColor = ScreenLinkColors.TextPrimary,
                    cursorColor = ScreenLinkColors.PrimarySolid
                )
            )

            OutlinedTextField(
                value = status,
                onValueChange = { status = it.take(64) },
                label = { Text("Status") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ScreenLinkColors.BorderStrong,
                    unfocusedBorderColor = ScreenLinkColors.Border,
                    focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                    unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                    focusedLabelColor = ScreenLinkColors.TextSecondary,
                    focusedTextColor = ScreenLinkColors.TextPrimary,
                    unfocusedTextColor = ScreenLinkColors.TextPrimary,
                    cursorColor = ScreenLinkColors.PrimarySolid
                )
            )

            if (showAdvancedServer) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { advancedExpanded = !advancedExpanded }
                            .semantics { stateDescription = if (advancedExpanded) "Expandidas" else "Recolhidas" }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Opções avançadas",
                            style = MaterialTheme.typography.labelMedium,
                            color = ScreenLinkColors.TextTertiary
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = ScreenLinkColors.TextTertiary,
                            modifier = Modifier
                                .size(18.dp)
                                .graphicsLayer { rotationZ = chevronRotation.value }
                        )
                    }
                    AnimatedVisibility(
                        visible = advancedExpanded,
                        enter = if (reduce) androidx.compose.animation.EnterTransition.None else expandVertically(tween(180)) + fadeIn(tween(140)),
                        exit = if (reduce) androidx.compose.animation.ExitTransition.None else shrinkVertically(tween(150)) + fadeOut(tween(100))
                    ) {
                        OutlinedTextField(
                            value = server,
                            enabled = advancedExpanded,
                            onValueChange = { server = it },
                            label = { Text("Servidor personalizado") },
                            placeholder = { Text(ScreenLinkProtocol.DEFAULT_SERVER_ORIGIN) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().then(if (advancedExpanded) Modifier
                                else Modifier.clearAndSetSemantics { hideFromAccessibility() }),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ScreenLinkColors.BorderStrong,
                                unfocusedBorderColor = ScreenLinkColors.Border,
                                focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                                unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                                focusedLabelColor = ScreenLinkColors.TextSecondary,
                                focusedTextColor = ScreenLinkColors.TextPrimary,
                                unfocusedTextColor = ScreenLinkColors.TextPrimary,
                                cursorColor = ScreenLinkColors.PrimarySolid
                            )
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, ScreenLinkColors.Border)
                ) {
                    Text("Cancelar", color = ScreenLinkColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { onSave(name, avatar, status, if (showAdvancedServer) server else null) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ScreenLinkColors.PrimarySolid,
                        contentColor = ScreenLinkColors.PrimarySolidText
                    )
                ) {
                    Text("Salvar", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
