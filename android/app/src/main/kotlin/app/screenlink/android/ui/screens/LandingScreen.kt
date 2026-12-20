package app.screenlink.android.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.screenlink.android.data.AccountScopePolicy
import app.screenlink.android.data.LocalMessageDatabase
import app.screenlink.android.model.AVATAR_PRESETS
import app.screenlink.android.model.AppUpdateUiState
import app.screenlink.android.model.FriendsUiState
import app.screenlink.android.model.HomeTab
import app.screenlink.android.model.PeerActivity
import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.ui.components.AvatarBadge
import app.screenlink.android.ui.components.ScreenLinkBrandMark
import app.screenlink.android.ui.theme.ScreenLinkColors
import java.text.SimpleDateFormat
import java.io.File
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

    fun submitJoinCode() {
        if (isJoining) return
        val trimmed = joinInput.trim()
        if (trimmed.isEmpty()) {
            joinLocalError = "Digite um código ou link de sala."
            return
        }
        if (ScreenLinkProtocol.parseRoomEntry(trimmed) == null) {
            joinLocalError = "Cole um código (ex.: ABC123) ou link de sala válido."
            return
        }
        joinLocalError = ""
        onJoinRoom(trimmed)
    }

    if (authSheetOpen && state.friendsState.signedIn) {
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
                    onClick = onOpenSettings,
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
                        .clickable { profileSheetOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    AvatarBadge(
                        avatarId = state.profile.avatar,
                        name = state.profile.name,
                        size = 32.dp
                    )
                }
            }
        }

        // Compact update banner pill on Conversas tab
        AnimatedVisibility(
            visible = state.homeTab == HomeTab.CHATS &&
                state.appUpdateState.available != null &&
                !state.appUpdateState.dismissed,
            enter = fadeIn(tween(180)) + expandVertically(tween(200, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(140)) + shrinkVertically(tween(160, easing = FastOutSlowInEasing))
        ) {
            AppUpdateBanner(
                updateState = state.appUpdateState,
                onAction = onDownloadUpdate,
                onDismiss = onDismissUpdateBanner
            )
        }

        // Active Tab Body with smooth directional slide + fade
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AnimatedContent(
                targetState = state.homeTab,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val enter = slideInHorizontally(
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        initialOffsetX = { width -> if (forward) width / 6 else -width / 6 }
                    ) + fadeIn(tween(180))
                    val exit = slideOutHorizontally(
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                        targetOffsetX = { width -> if (forward) -width / 6 else width / 6 }
                    ) + fadeOut(tween(140))
                    enter togetherWith exit
                },
                label = "homeTabTransition",
                modifier = Modifier.fillMaxSize()
            ) { tab ->
                when (tab) {
                    HomeTab.CHATS -> ChatsTabContent(
                        state = state,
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
                        state = state,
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

        // Minimal Bottom Navigation Bar
        BottomHomeNavBar(
            selectedTab = state.homeTab,
            totalUnreadDms = state.totalUnreadDms,
            onSelectTab = onSelectHomeTab
        )
    }

    AnimatedVisibility(
        visible = state.statusNotice.isNotBlank(),
        enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 2 },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 82.dp)
    ) {
        Box(
            modifier = Modifier
                .shadow(
                    elevation = 12.dp,
                    shape = RoundedCornerShape(999.dp),
                    ambientColor = Color.Black.copy(alpha = 0.6f),
                    spotColor = Color.Black.copy(alpha = 0.6f)
                )
                .clip(RoundedCornerShape(999.dp))
                .background(ScreenLinkColors.SurfaceFloatingHigh)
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

    if (quickSheetOpen) {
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

    if (joinCodeSheetOpen) {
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

    if (friendsSheetOpen) {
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

    if (authSheetOpen) {
        AuthBottomSheet(
            friendsState = state.friendsState,
            onSignIn = onSignIn,
            onSignUp = onSignUp,
            onClearMessages = onClearAuthMessages,
            onDismiss = { authSheetOpen = false }
        )
    }

    if (profileSheetOpen) {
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
    val percent = (updateState.progress * 100f).roundToInt().coerceIn(0, 100)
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
                    .heightIn(min = 34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (updateState.downloading) ScreenLinkColors.SurfaceFloatingHigh
                        else ScreenLinkColors.PrimarySolid
                    )
                    .clickable(enabled = !updateState.downloading, onClick = onAction)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (updateState.downloading) ScreenLinkColors.TextPrimary else ScreenLinkColors.PrimarySolidText,
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (!updateState.downloading) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(ScreenLinkColors.SurfaceFloatingHigh)
                        .clickable(onClick = onDismiss),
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
                    .clip(RoundedCornerShape(999.dp))
                    .background(ScreenLinkColors.SurfaceFloatingHigh)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(updateState.progress.coerceIn(0.02f, 1f))
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.PrimarySolid)
                )
            }
        }
    }
}

@Composable
private fun ChatsTabContent(
    state: RoomUiState,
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
    if (!state.friendsState.signedIn) {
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

            Button(
                onClick = onCreateRoom,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.Surface,
                    contentColor = ScreenLinkColors.TextPrimary
                )
            ) {
                Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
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
                Text(
                    text = if (isJoining) "Entrando…" else "Entrar",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        return
    }

    val inboxItems = remember(state.conversations, state.friendsState.friends, state.friendsState.ownProfile?.id) {
        val ownAccountId = state.friendsState.ownProfile?.id?.trim()?.takeIf { it.isNotEmpty() }
        val friendsById = state.friendsState.friends.associateBy { it.profile.id }
        val map = LinkedHashMap<String, ChatInboxItem>()

        for (conv in state.conversations) {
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

        for (friend in state.friendsState.friends) {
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

        map.values.sortedWith(
            compareByDescending<ChatInboxItem> { it.lastMessageAt }
                .thenByDescending { it.online }
                .thenBy { it.displayName.lowercase() }
        )
    }

    val filteredItems = remember(inboxItems, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) inboxItems
        else inboxItems.filter {
            it.displayName.lowercase().contains(q) ||
                it.handle.lowercase().contains(q) ||
                it.lastMessageText.lowercase().contains(q)
        }
    }

    val incomingRequests = state.friendsState.incomingRequests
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
            if (inboxItems.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.Surface)
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = ScreenLinkColors.TextTertiary,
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
                                style = MaterialTheme.typography.bodyMedium,
                                color = ScreenLinkColors.TextTertiary,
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
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Limpar busca",
                                tint = ScreenLinkColors.TextSecondary,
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
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(ScreenLinkColors.Surface)
                    .clickable(onClick = onOpenFriendsSheet),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PersonAdd,
                    contentDescription = "Adicionar amigo",
                    tint = ScreenLinkColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (incomingRequests.isEmpty() && filteredItems.isEmpty()) {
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
                                        .background(ScreenLinkColors.SurfaceFloatingHigh)
                                        .clickable { onRemoveFriendship(req.friendshipId) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Recusar pedido de ${req.profile.displayName}",
                                        tint = ScreenLinkColors.TextSecondary,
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

                if (filteredItems.isEmpty()) {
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
                    itemsIndexed(filteredItems, key = { _, item -> item.conversationId }) { _, item ->
                        ChatInboxRow(
                            item = item,
                            peerActivity = state.peerActivities[item.peerUserId],
                            isMuted = item.conversationId in state.mutedConversationIds,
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
    state: RoomUiState,
    speedDialExpanded: Boolean,
    onToggleSpeedDial: () -> Unit,
    onDismissSpeedDial: () -> Unit,
    onCreateRoom: () -> Unit,
    onOpenJoinCodeSheet: () -> Unit,
    onResumeRoom: () -> Unit,
    onInviteFriend: (String) -> Unit,
    onOpenAuth: () -> Unit
) {
    val fabRotation by animateFloatAsState(
        targetValue = if (speedDialExpanded) 45f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "callsFabRotation"
    )
    val fabInteraction = remember { MutableInteractionSource() }
    val fabPressed by fabInteraction.collectIsPressedAsState()
    val fabScale by animateFloatAsState(
        targetValue = if (fabPressed) 0.92f else 1f,
        animationSpec = tween(110, easing = FastOutSlowInEasing),
        label = "callsFabScale"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.savedOwnerSession != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(ScreenLinkColors.SurfaceSecondary)
                        .clickable(onClick = onResumeRoom)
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

            Text(
                text = "Amigos",
                style = MaterialTheme.typography.labelMedium,
                color = ScreenLinkColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )

            if (!state.friendsState.signedIn) {
                Button(
                    onClick = onOpenAuth,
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
            } else if (state.friendsState.friends.isEmpty()) {
                Text(
                    text = "Nenhum amigo adicionado ainda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ScreenLinkColors.TextTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    state.friendsState.friends.forEach { friend ->
                        val invited = friend.profile.id in state.friendsState.invitedFriendIds
                        val primaryCta = friend.online && !invited
                        val btnBg by animateColorAsState(
                            targetValue = if (primaryCta) ScreenLinkColors.PrimarySolid else ScreenLinkColors.SurfaceFloatingHigh,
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
                                    .heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(btnBg)
                                    .clickable(enabled = !invited) { onInviteFriend(friend.profile.id) }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (invited) "Enviado" else "Chamar",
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
        }

        // Subtle dark scrim when speed-dial is expanded
        AnimatedVisibility(
            visible = speedDialExpanded,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissSpeedDial
                    )
            )
        }

        // Bottom-right Speed-Dial actions + rotating '+' FAB
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(
                visible = speedDialExpanded,
                enter = slideInVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    initialOffsetY = { it / 2 }
                ) + fadeIn(tween(150, delayMillis = 45)),
                exit = slideOutVertically(
                    animationSpec = tween(140, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 2 }
                ) + fadeOut(tween(100))
            ) {
                SpeedDialActionPill(
                    label = "Código ou link",
                    icon = Icons.Rounded.Link,
                    containerColor = ScreenLinkColors.SurfaceElevated,
                    contentColor = ScreenLinkColors.TextPrimary,
                    onClick = onOpenJoinCodeSheet
                )
            }

            AnimatedVisibility(
                visible = speedDialExpanded,
                enter = slideInVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    initialOffsetY = { it / 2 }
                ) + fadeIn(tween(150)),
                exit = slideOutVertically(
                    animationSpec = tween(120, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 2 }
                ) + fadeOut(tween(90))
            ) {
                SpeedDialActionPill(
                    label = "Nova chamada",
                    icon = Icons.Rounded.Call,
                    containerColor = ScreenLinkColors.PrimarySolid,
                    contentColor = ScreenLinkColors.PrimarySolidText,
                    onClick = onCreateRoom
                )
            }

            Box(
                modifier = Modifier
                    .size(56.dp)
                    .graphicsLayer {
                        scaleX = fabScale
                        scaleY = fabScale
                    }
                    .clip(CircleShape)
                    .background(ScreenLinkColors.PrimarySolid)
                    .clickable(
                        interactionSource = fabInteraction,
                        indication = null,
                        onClick = onToggleSpeedDial
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = if (speedDialExpanded) "Fechar ações" else "Nova chamada ou código",
                    tint = ScreenLinkColors.PrimarySolidText,
                    modifier = Modifier
                        .size(26.dp)
                        .graphicsLayer { rotationZ = fabRotation }
                )
            }
        }
    }
}

@Composable
private fun SpeedDialActionPill(
    label: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .heightIn(min = 46.dp)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(999.dp),
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.55f)
            )
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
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
            color = contentColor,
            maxLines = 1,
            softWrap = false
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
        containerColor = ScreenLinkColors.SurfaceElevated,
        contentColor = ScreenLinkColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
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
                Text(
                    text = if (isJoining) "Entrando…" else "Entrar",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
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
            placeholder = {
                Text(
                    text = "Código ou link",
                    color = ScreenLinkColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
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
        AnimatedVisibility(
            visible = errorMessage.isNotBlank(),
            enter = fadeIn(tween(160)) + expandVertically(tween(160)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(120))
        ) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = ScreenLinkColors.AccentRed,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun BottomHomeNavBar(
    selectedTab: HomeTab,
    totalUnreadDms: Int,
    onSelectTab: (HomeTab) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ScreenLinkColors.SurfaceBar)
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .heightIn(min = 58.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomNavItem(
                label = "Conversas",
                icon = if (selectedTab == HomeTab.CHATS) Icons.Rounded.ChatBubble else Icons.Rounded.ChatBubbleOutline,
                selected = selectedTab == HomeTab.CHATS,
                badgeCount = totalUnreadDms,
                onClick = { onSelectTab(HomeTab.CHATS) },
                modifier = Modifier.weight(1f)
            )
            BottomNavItem(
                label = "Chamadas",
                icon = Icons.Rounded.Call,
                selected = selectedTab == HomeTab.CALLS,
                badgeCount = 0,
                onClick = { onSelectTab(HomeTab.CALLS) },
                modifier = Modifier.weight(1f)
            )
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
    val pillColor by animateColorAsState(
        targetValue = if (selected) ScreenLinkColors.SoftSurface else Color.Transparent,
        animationSpec = tween(160),
        label = "navPillBg"
    )
    val contentColor = if (selected) ScreenLinkColors.TextPrimary else ScreenLinkColors.TextTertiary
    val tabDescription = when {
        badgeCount == 1 -> "$label, 1 não lida"
        badgeCount > 1 -> "$label, $badgeCount não lidas"
        else -> label
    }

    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(pillColor)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                contentDescription = tabDescription
            }
            .padding(vertical = 6.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(21.dp)
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 8.dp, y = (-4).dp)
                        .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.PrimarySolid)
                        .border(1.5.dp, ScreenLinkColors.SurfaceBar, RoundedCornerShape(999.dp))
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ScreenLinkColors.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = ScreenLinkColors.TextPrimary, modifier = Modifier.size(20.dp))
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

            AnimatedVisibility(
                visible = friendsState.requestFeedback.isNotBlank(),
                enter = fadeIn(tween(150)) + expandVertically(tween(150)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(120))
            ) {
                Text(
                    text = friendsState.requestFeedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (friendsState.requestFeedbackIsError) ScreenLinkColors.AccentRed else ScreenLinkColors.TextSecondary
                )
            }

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

    val chevronRotation by animateFloatAsState(
        targetValue = if (advancedExpanded) 180f else 0f,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "advancedChevron"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
                        modifier = Modifier.heightIn(min = 38.dp),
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
                            modifier = Modifier.heightIn(min = 38.dp),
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (preset in AVATAR_PRESETS) {
                    val selected = preset.id == avatar
                    val ringColor by animateColorAsState(
                        targetValue = if (selected) ScreenLinkColors.PrimarySolid else ScreenLinkColors.Border,
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                        label = "presetRing"
                    )
                    val scale by animateFloatAsState(
                        targetValue = if (selected) 1.08f else 1f,
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                        label = "presetScale"
                    )
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(preset.colorStart), Color(preset.colorEnd))))
                            .border(if (selected) 2.5.dp else 1.dp, ringColor, CircleShape)
                            .clickable { avatar = preset.id },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = preset.label.take(1),
                            color = Color(0xFF0D0D0D),
                            fontWeight = FontWeight.Bold
                        )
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
                            .clickable { advancedExpanded = !advancedExpanded }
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
                                .graphicsLayer { rotationZ = chevronRotation }
                        )
                    }
                    AnimatedVisibility(
                        visible = advancedExpanded,
                        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                        exit = fadeOut(tween(140)) + shrinkVertically(tween(160))
                    ) {
                        OutlinedTextField(
                            value = server,
                            onValueChange = { server = it },
                            label = { Text("Servidor personalizado") },
                            placeholder = { Text(ScreenLinkProtocol.DEFAULT_SERVER_ORIGIN) },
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
