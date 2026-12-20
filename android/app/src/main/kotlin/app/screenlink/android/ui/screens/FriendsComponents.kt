package app.screenlink.android.ui.screens

import androidx.compose.foundation.text.LocalAutofillHighlightBrush
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PersonAdd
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.screenlink.android.model.FriendsUiState
import app.screenlink.android.model.IncomingRoomInvite
import app.screenlink.android.model.RoomInviteSendStatus
import app.screenlink.android.ui.components.SegmentedOptionRow
import app.screenlink.android.ui.components.AvatarBadge
import app.screenlink.android.ui.motion.GlassAuthModeSelector
import app.screenlink.android.ui.motion.GlassEntryButtonLabel
import app.screenlink.android.ui.motion.GlassEntryNotice
import app.screenlink.android.ui.motion.GlassEntrySheetHandle
import app.screenlink.android.ui.motion.rememberReducedMotionEnabled
import app.screenlink.android.ui.theme.ScreenLinkColors

@Composable
fun FriendsSectionCard(
    friendsState: FriendsUiState,
    inRoom: Boolean,
    copiedUsername: Boolean,
    onOpenAuth: () -> Unit,
    onSignOut: () -> Unit,
    onCopyUsername: (String) -> Unit,
    onSendFriendRequest: (String) -> Unit,
    onAcceptRequest: (String) -> Unit,
    onRemoveFriendship: (String) -> Unit,
    onInviteFriend: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var addQuery by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ScreenLinkColors.SurfaceSecondary)
            .border(1.dp, ScreenLinkColors.Border, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Amigos",
                style = MaterialTheme.typography.titleMedium,
                color = ScreenLinkColors.TextPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (friendsState.signedIn) {
                val onlineCount = friendsState.friends.count { it.online }
                Text(
                    text = "$onlineCount online",
                    style = MaterialTheme.typography.labelSmall,
                    color = ScreenLinkColors.TextTertiary,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                Text(
                    text = "Chame com 1 toque",
                    style = MaterialTheme.typography.labelSmall,
                    color = ScreenLinkColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!friendsState.signedIn) {
            Text(
                text = "Entre com e-mail e @usuario para adicionar amigos e convidar sem precisar enviar código.",
                style = MaterialTheme.typography.bodyMedium,
                color = ScreenLinkColors.TextSecondary
            )
            OutlinedButton(
                onClick = onOpenAuth,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, ScreenLinkColors.Border),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = ScreenLinkColors.SoftSurface,
                    contentColor = ScreenLinkColors.TextPrimary
                )
            ) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("Entrar ou criar conta", style = MaterialTheme.typography.labelLarge)
            }
            return@Column
        }

        // Signed-in handle + sign out
        friendsState.ownProfile?.let { own ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (copiedUsername) ScreenLinkColors.SurfaceElevatedSecondary else ScreenLinkColors.SurfaceTertiary)
                            .border(1.dp, if (copiedUsername) ScreenLinkColors.BorderStrong else ScreenLinkColors.Border, RoundedCornerShape(999.dp))
                            .clickable { onCopyUsername(own.username) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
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
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSignOut() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Sair",
                        style = MaterialTheme.typography.labelMedium,
                        color = ScreenLinkColors.TextTertiary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Add friend by @usuario (full-width input with trailing action to avoid cramping at large font sizes)
        OutlinedTextField(
            value = addQuery,
            onValueChange = { addQuery = it.take(25) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    "Adicionar por @usuario",
                    color = ScreenLinkColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = ScreenLinkColors.TextSecondary, modifier = Modifier.size(19.dp))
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
                        contentDescription = "Adicionar amigo",
                        tint = if (addQuery.isNotBlank()) ScreenLinkColors.PrimarySolid else ScreenLinkColors.TextDisabled
                    )
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = {
                if (addQuery.isNotBlank()) {
                    onSendFriendRequest(addQuery)
                    addQuery = ""
                }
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
            visible = friendsState.requestFeedback.isNotBlank(),
            enter = fadeIn(tween(160)) + expandVertically(tween(160)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(120))
        ) {
            Text(
                text = friendsState.requestFeedback,
                style = MaterialTheme.typography.bodySmall,
                color = if (friendsState.requestFeedbackIsError) ScreenLinkColors.AccentRed else ScreenLinkColors.TextSecondary
            )
        }

        // Incoming friend requests
        if (friendsState.incomingRequests.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Pedidos recebidos (${friendsState.incomingRequests.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = ScreenLinkColors.TextTertiary
                )
                for (req in friendsState.incomingRequests) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ScreenLinkColors.SurfaceTertiary)
                            .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AvatarBadge(req.profile.avatar, req.profile.displayName, size = 34.dp)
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
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(ScreenLinkColors.PrimarySolid)
                                .clickable { onAcceptRequest(req.friendshipId) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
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
                                .size(38.dp)
                                .clip(CircleShape)
                                .border(1.dp, ScreenLinkColors.Border, CircleShape)
                                .clickable { onRemoveFriendship(req.friendshipId) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Recusar", tint = ScreenLinkColors.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // Accepted friends list
        if (friendsState.friends.isEmpty()) {
            Text(
                text = "Adicione amigos pelo @usuario acima para chamar com 1 toque.",
                style = MaterialTheme.typography.bodySmall,
                color = ScreenLinkColors.TextTertiary
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (friend in friendsState.friends) {
                    val inviteStatus = friendsState.roomInviteSendStatus[friend.profile.id]
                    val inviteBusy = inviteStatus == RoomInviteSendStatus.SENDING || inviteStatus == RoomInviteSendStatus.SENT
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ScreenLinkColors.SurfaceTertiary)
                            .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box {
                            AvatarBadge(friend.profile.avatar, friend.profile.displayName, size = 34.dp)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (friend.online) ScreenLinkColors.PrimarySolid else ScreenLinkColors.TextDisabled)
                                    .border(2.dp, ScreenLinkColors.SurfaceTertiary, CircleShape)
                            )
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
                                text = "@${friend.profile.username} · ${if (friend.online) "Online" else "Offline"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScreenLinkColors.TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val primaryCta = friend.online && !inviteBusy
                        val btnBg by animateColorAsState(
                            targetValue = if (primaryCta) ScreenLinkColors.PrimarySolid else ScreenLinkColors.SurfaceElevated,
                            animationSpec = tween(180),
                            label = "inviteFriendBg"
                        )
                        val btnFg = if (primaryCta) ScreenLinkColors.PrimarySolidText else ScreenLinkColors.TextSecondary
                        Box(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(btnBg)
                                .border(
                                    width = if (primaryCta) 0.dp else 1.dp,
                                    color = if (primaryCta) Color.Transparent else ScreenLinkColors.Border,
                                    shape = RoundedCornerShape(999.dp)
                                )
                                .clickable(enabled = !inviteBusy) { onInviteFriend(friend.profile.id) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (inviteStatus) {
                                    RoomInviteSendStatus.SENDING -> "Enviando"
                                    RoomInviteSendStatus.SENT -> "Enviado"
                                    RoomInviteSendStatus.RETRY -> "Tentar de novo"
                                    null -> if (inRoom) "Convidar" else "Chamar"
                                },
                                style = MaterialTheme.typography.labelSmall,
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

        // Outgoing pending requests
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
                            .background(ScreenLinkColors.SurfaceTertiary)
                            .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AvatarBadge(req.profile.avatar, req.profile.displayName, size = 30.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = req.profile.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = ScreenLinkColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@${req.profile.username} · Pendente",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScreenLinkColors.TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthBottomSheet(
    friendsState: FriendsUiState,
    onSignIn: (email: String, password: String) -> Unit,
    onSignUp: (email: String, password: String, username: String) -> Unit,
    onClearMessages: () -> Unit,
    onDismiss: () -> Unit
) {
    val reduce = rememberReducedMotionEnabled()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isSignUp by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var revealPassword by remember(isSignUp) { mutableStateOf(false) }
    // Do not serialize the secret to the saved instance bundle.
    var password by remember { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isSignUp) "Criar conta" else "Entrar na conta",
                style = MaterialTheme.typography.titleLarge,
                color = ScreenLinkColors.TextPrimary
            )

            GlassAuthModeSelector(isSignUp, enabled = !friendsState.authBusy) { signUp ->
                if (isSignUp != signUp) {
                    isSignUp = signUp
                    onClearMessages()
                }
            }

            AnimatedVisibility(
                visible = isSignUp,
                enter = if (reduce) EnterTransition.None else expandVertically(tween(180)) + fadeIn(tween(125)),
                exit = if (reduce) ExitTransition.None else shrinkVertically(tween(140)) + fadeOut(tween(100))
            ) {
                OutlinedTextField(
                    value = username,
                    enabled = isSignUp && !friendsState.authBusy,
                    onValueChange = {
                        username = it.lowercase().replace(Regex("[^a-z0-9._]"), "").take(24)
                        onClearMessages()
                    },
                    label = { Text("@usuario") },
                    placeholder = { Text("ex.: mateus.silva") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().then(if (isSignUp) Modifier
                        else Modifier.clearAndSetSemantics { hideFromAccessibility() }),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ScreenLinkColors.BorderStrong,
                        unfocusedBorderColor = ScreenLinkColors.Border,
                        focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                        unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                        focusedTextColor = ScreenLinkColors.TextPrimary,
                        unfocusedTextColor = ScreenLinkColors.TextPrimary,
                        cursorColor = ScreenLinkColors.PrimarySolid
                    )
                )
            }

            val canSubmit = !friendsState.authBusy && email.isNotBlank() && password.length >= 6 && (!isSignUp || username.length >= 3)

            CompositionLocalProvider(LocalAutofillHighlightBrush provides SolidColor(Color.White.copy(alpha = 0.065f))) {
                OutlinedTextField(
                    value = email,
                    readOnly = friendsState.authBusy,
                    onValueChange = { email = it; onClearMessages() },
                    label = { Text("E-mail") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().semantics {
                        // Sign-in uses the email address, not the public @handle.
                        contentType = (if (isSignUp) ContentType.NewUsername else ContentType.Username) + ContentType.EmailAddress
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ScreenLinkColors.BorderStrong,
                        unfocusedBorderColor = ScreenLinkColors.Border,
                        focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                        unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                        focusedTextColor = ScreenLinkColors.TextPrimary,
                        unfocusedTextColor = ScreenLinkColors.TextPrimary,
                        cursorColor = ScreenLinkColors.PrimarySolid
                    )
                )

                OutlinedTextField(
                    value = password,
                    readOnly = friendsState.authBusy,
                    onValueChange = { password = it; onClearMessages() },
                    label = { Text("Senha") },
                    placeholder = { Text("Mínimo 6 caracteres") },
                    singleLine = true,
                    visualTransformation = if (revealPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { revealPassword = !revealPassword }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = if (revealPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (revealPassword) "Ocultar senha" else "Mostrar senha",
                                tint = ScreenLinkColors.IconSecondary, modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (canSubmit) {
                            if (isSignUp) onSignUp(email, password, username)
                            else onSignIn(email, password)
                        }
                    }),
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentType = if (isSignUp) ContentType.NewPassword else ContentType.Password
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ScreenLinkColors.BorderStrong,
                        unfocusedBorderColor = ScreenLinkColors.Border,
                        focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                        unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                        focusedTextColor = ScreenLinkColors.TextPrimary,
                        unfocusedTextColor = ScreenLinkColors.TextPrimary,
                        cursorColor = ScreenLinkColors.PrimarySolid
                    )
                )
            }

            GlassEntryNotice(friendsState.authError, isError = true)
            GlassEntryNotice(friendsState.authNotice)

            Button(
                onClick = {
                    if (isSignUp) onSignUp(email, password, username)
                    else onSignIn(email, password)
                },
                enabled = canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.PrimarySolid,
                    contentColor = ScreenLinkColors.PrimarySolidText
                )
            ) {
                GlassEntryButtonLabel(
                    if (friendsState.authBusy) {
                        if (isSignUp) "Criando conta…" else "Entrando…"
                    } else if (isSignUp) "Criar conta" else "Entrar",
                    friendsState.authBusy
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun IncomingInviteOverlay(
    invite: IncomingRoomInvite?,
    onAccept: (IncomingRoomInvite) -> Unit,
    onDecline: (IncomingRoomInvite) -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    joined: Boolean = false,
    error: String? = null
) {
    val reduce = rememberReducedMotionEnabled()
    var lastInvite by remember { mutableStateOf<IncomingRoomInvite?>(null) }
    if (invite != null) SideEffect { lastInvite = invite }
    val interactive = invite != null
    AnimatedVisibility(
        visible = interactive,
        enter = if (reduce) EnterTransition.None else
            slideInVertically(tween(210, easing = FastOutSlowInEasing)) { -it / 2 } + fadeIn(tween(130)),
        exit = if (reduce) ExitTransition.None else
            slideOutVertically(tween(165)) { -it / 3 } + fadeOut(tween(110)),
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        val rendered = invite ?: lastInvite
        if (rendered != null) {
            val senderName = rendered.senderProfile?.displayName ?: "Um amigo"
            val handle = rendered.senderProfile?.username?.let { "@$it" }.orEmpty()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (interactive) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() })
                    .clip(RoundedCornerShape(18.dp))
                    .background(ScreenLinkColors.SurfaceElevated)
                    .border(1.dp, ScreenLinkColors.BorderStrong, RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AvatarBadge(
                        avatarId = rendered.senderProfile?.avatar ?: "orbit",
                        name = senderName,
                        size = 38.dp,
                        isActive = true
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (handle.isNotBlank()) "$senderName · $handle" else senderName,
                            style = MaterialTheme.typography.labelLarge,
                            color = ScreenLinkColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Convidou você para uma chamada",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScreenLinkColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                GlassEntryNotice(error.orEmpty(), isError = true)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!joined) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .border(1.dp, ScreenLinkColors.Border, RoundedCornerShape(999.dp))
                                .clickable(enabled = interactive && !busy, role = Role.Button) { invite?.let(onDecline) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Recusar",
                                style = MaterialTheme.typography.labelMedium,
                                color = ScreenLinkColors.TextSecondary
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (busy) ScreenLinkColors.Surface else ScreenLinkColors.PrimarySolid)
                            .clickable(enabled = interactive && !busy, role = Role.Button) { invite?.let(onAccept) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when {
                                busy -> "Aguarde"
                                joined -> "Confirmar convite"
                                else -> "Entrar"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (busy) ScreenLinkColors.TextSecondary else ScreenLinkColors.PrimarySolidText
                        )
                    }
                }
            }
        }
    }
}
