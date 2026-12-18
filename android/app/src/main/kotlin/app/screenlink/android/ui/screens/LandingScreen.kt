package app.screenlink.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.screenlink.android.model.AVATAR_PRESETS
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.ui.components.AvatarBadge
import app.screenlink.android.ui.components.ScreenLinkBrandMark
import app.screenlink.android.ui.theme.ScreenLinkColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LandingScreen(
    state: RoomUiState,
    onCreateRoom: () -> Unit,
    onJoinRoom: (String) -> Unit,
    onResumeRoom: () -> Unit,
    onUpdateProfile: (name: String, avatar: String, status: String) -> Unit,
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
    onDismissError: () -> Unit
) {
    var joinInput by rememberSaveable { mutableStateOf("") }
    var profileSheetOpen by rememberSaveable { mutableStateOf(false) }
    var authSheetOpen by rememberSaveable { mutableStateOf(false) }

    if (authSheetOpen && state.friendsState.signedIn) {
        authSheetOpen = false
    }

    val primaryInteraction = remember { MutableInteractionSource() }
    val primaryPressed by primaryInteraction.collectIsPressedAsState()
    val primaryScale by animateFloatAsState(
        targetValue = if (primaryPressed) 0.98f else 1f,
        animationSpec = tween(120, easing = FastOutSlowInEasing),
        label = "createRoomScale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenLinkColors.Surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Minimal Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ScreenLinkBrandMark(size = 34.dp)
                Text(
                    text = "ScreenLink",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ScreenLinkColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.SurfaceSecondary)
                        .border(1.dp, ScreenLinkColors.Border, RoundedCornerShape(999.dp))
                        .clickable { profileSheetOpen = true }
                        .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AvatarBadge(
                        avatarId = state.profile.avatar,
                        name = state.profile.name,
                        size = 24.dp
                    )
                    Text(
                        text = state.profile.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = ScreenLinkColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Clean Consumer Hero
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ScreenLinkBrandMark(size = 64.dp)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Inicie uma chamada",
                style = MaterialTheme.typography.headlineMedium,
                color = ScreenLinkColors.TextPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Crie uma sala ou entre com um código para conversar e compartilhar sua tela.",
                style = MaterialTheme.typography.bodyMedium,
                color = ScreenLinkColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onCreateRoom,
                interactionSource = primaryInteraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .graphicsLayer {
                        scaleX = primaryScale
                        scaleY = primaryScale
                    },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.PrimarySolid,
                    contentColor = ScreenLinkColors.PrimarySolidText
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Icon(Icons.Rounded.Groups, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Iniciar chamada",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (state.savedOwnerSession != null) {
                OutlinedButton(
                    onClick = onResumeRoom,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, ScreenLinkColors.Border),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = ScreenLinkColors.SoftSurface,
                        contentColor = ScreenLinkColors.TextPrimary
                    )
                ) {
                    Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Retomar sua última sala", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Clean Join Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(ScreenLinkColors.SurfaceSecondary)
                .border(1.dp, ScreenLinkColors.Border, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Entrar em uma chamada",
                    style = MaterialTheme.typography.titleMedium,
                    color = ScreenLinkColors.TextPrimary
                )
                Text(
                    text = "Código ou link de convite",
                    style = MaterialTheme.typography.labelSmall,
                    color = ScreenLinkColors.TextTertiary
                )
            }

            OutlinedTextField(
                value = joinInput,
                onValueChange = {
                    joinInput = it
                    if (state.errorMessage.isNotBlank()) onDismissError()
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        "Código ou link da sala",
                        color = ScreenLinkColors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Link, contentDescription = null, tint = ScreenLinkColors.TextSecondary)
                },
                trailingIcon = {
                    IconButton(
                        onClick = { if (joinInput.isNotBlank()) onJoinRoom(joinInput) },
                        enabled = joinInput.isNotBlank()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Entrar",
                            tint = if (joinInput.isNotBlank()) ScreenLinkColors.PrimarySolid else ScreenLinkColors.TextDisabled
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    if (joinInput.isNotBlank()) onJoinRoom(joinInput)
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ScreenLinkColors.BorderStrong,
                    unfocusedBorderColor = ScreenLinkColors.Border,
                    focusedContainerColor = ScreenLinkColors.SurfaceTertiary,
                    unfocusedContainerColor = ScreenLinkColors.SurfaceTertiary,
                    focusedTextColor = ScreenLinkColors.TextPrimary,
                    unfocusedTextColor = ScreenLinkColors.TextPrimary,
                    cursorColor = ScreenLinkColors.PrimarySolid
                )
            )

            AnimatedVisibility(
                visible = state.errorMessage.isNotBlank(),
                enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(140))
            ) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ScreenLinkColors.AccentRed
                )
            }
        }

        FriendsSectionCard(
            friendsState = state.friendsState,
            inRoom = false,
            copiedUsername = state.copiedFeedback == "username",
            onOpenAuth = {
                onClearAuthMessages()
                authSheetOpen = true
            },
            onSignOut = onSignOut,
            onCopyUsername = onCopyUsername,
            onSendFriendRequest = onSendFriendRequest,
            onAcceptRequest = onAcceptFriendRequest,
            onRemoveFriendship = onRemoveFriendship,
            onInviteFriend = onInviteFriend
        )

        Spacer(modifier = Modifier.height(12.dp))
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
            onSave = { name, avatar, status, origin ->
                onUpdateProfile(name, avatar, status)
                if (origin != null) onUpdateServerOrigin(origin)
                profileSheetOpen = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileSheet(
    profile: RoomProfile,
    serverOrigin: String = ScreenLinkProtocol.DEFAULT_SERVER_ORIGIN,
    showAdvancedServer: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (name: String, avatar: String, status: String, serverOrigin: String?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable(profile.name) { mutableStateOf(profile.name) }
    var status by rememberSaveable(profile.status) { mutableStateOf(profile.status) }
    var avatar by rememberSaveable(profile.avatar) { mutableStateOf(profile.avatar) }
    var server by rememberSaveable(serverOrigin) { mutableStateOf(serverOrigin) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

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
