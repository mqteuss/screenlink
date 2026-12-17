package app.screenlink.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import app.screenlink.android.ui.components.AvatarBadge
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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Amigos",
                style = MaterialTheme.typography.titleMedium,
                color = ScreenLinkColors.TextPrimary
            )
            if (friendsState.signedIn) {
                val onlineCount = friendsState.friends.count { it.online }
                Text(
                    text = "$onlineCount online",
                    style = MaterialTheme.typography.labelSmall,
                    color = ScreenLinkColors.TextTertiary
                )
            } else {
                Text(
                    text = "Chame com 1 toque",
                    style = MaterialTheme.typography.labelSmall,
                    color = ScreenLinkColors.TextTertiary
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
                    .height(44.dp),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, ScreenLinkColors.Border),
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (copiedUsername) ScreenLinkColors.SurfaceElevatedSecondary else ScreenLinkColors.SurfaceTertiary)
                        .border(1.dp, if (copiedUsername) ScreenLinkColors.BorderStrong else ScreenLinkColors.Border, RoundedCornerShape(999.dp))
                        .clickable { onCopyUsername(own.username) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (copiedUsername) "Copiado" else "@${own.username}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = if (copiedUsername) FontFamily.Default else FontFamily.Monospace,
                        color = ScreenLinkColors.TextPrimary
                    )
                    Icon(
                        imageVector = if (copiedUsername) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "Copiar @usuario",
                        tint = ScreenLinkColors.TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = "Sair",
                    style = MaterialTheme.typography.labelMedium,
                    color = ScreenLinkColors.TextTertiary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSignOut() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Add friend by @usuario
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = addQuery,
                onValueChange = { addQuery = it.take(25) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Adicionar por @usuario", color = ScreenLinkColors.TextTertiary) },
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
                    cursorColor = ScreenLinkColors.PrimarySolid
                )
            )
            Button(
                onClick = {
                    if (addQuery.isNotBlank()) {
                        onSendFriendRequest(addQuery)
                        addQuery = ""
                    }
                },
                enabled = addQuery.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier.height(50.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.SurfaceElevated,
                    contentColor = ScreenLinkColors.TextPrimary
                )
            ) {
                Text("Adicionar", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }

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
                            Text(req.profile.displayName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("@${req.profile.username}", style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(ScreenLinkColors.PrimarySolid)
                                .clickable { onAcceptRequest(req.friendshipId) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Aceitar", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = ScreenLinkColors.PrimarySolidText)
                        }
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .border(1.dp, ScreenLinkColors.Border, CircleShape)
                                .clickable { onRemoveFriendship(req.friendshipId) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Recusar", tint = ScreenLinkColors.TextSecondary, modifier = Modifier.size(15.dp))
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
                    val invited = friend.profile.id in friendsState.invitedFriendIds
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
                            Text(friend.profile.displayName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "@${friend.profile.username} · ${if (friend.online) "Online" else "Offline"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScreenLinkColors.TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val btnBg by animateColorAsState(
                            targetValue = if (invited) ScreenLinkColors.SurfaceElevated else ScreenLinkColors.PrimarySolid,
                            animationSpec = tween(180),
                            label = "inviteFriendBg"
                        )
                        val btnFg = if (invited) ScreenLinkColors.TextSecondary else ScreenLinkColors.PrimarySolidText
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(btnBg)
                                .clickable(enabled = !invited) { onInviteFriend(friend.profile.id) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (invited) "Enviado" else if (inRoom) "Convidar" else "Chamar",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = btnFg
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
                            Text(req.profile.displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("@${req.profile.username} · Pendente", style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextTertiary)
                        }
                        Text(
                            text = "Cancelar",
                            style = MaterialTheme.typography.labelSmall,
                            color = ScreenLinkColors.TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onRemoveFriendship(req.friendshipId) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isSignUp by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isSignUp) "Criar conta" else "Entrar na conta",
                style = MaterialTheme.typography.titleLarge
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ScreenLinkColors.SurfaceSecondary)
                    .border(1.dp, ScreenLinkColors.BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                for ((signupTab, title) in listOf(false to "Entrar", true to "Criar conta")) {
                    val selected = isSignUp == signupTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (selected) ScreenLinkColors.SurfaceElevated else Color.Transparent)
                            .clickable {
                                isSignUp = signupTab
                                onClearMessages()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) ScreenLinkColors.TextPrimary else ScreenLinkColors.TextSecondary
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isSignUp,
                enter = fadeIn(tween(160)) + expandVertically(tween(180)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(140))
            ) {
                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it.lowercase().replace(Regex("[^a-z0-9._]"), "").take(24)
                        onClearMessages()
                    },
                    label = { Text("@usuario") },
                    placeholder = { Text("ex.: mateus.silva") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ScreenLinkColors.BorderStrong,
                        unfocusedBorderColor = ScreenLinkColors.Border,
                        focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                        unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                        cursorColor = ScreenLinkColors.PrimarySolid
                    )
                )
            }

            OutlinedTextField(
                value = email,
                onValueChange = { email = it; onClearMessages() },
                label = { Text("E-mail") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ScreenLinkColors.BorderStrong,
                    unfocusedBorderColor = ScreenLinkColors.Border,
                    focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                    unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                    cursorColor = ScreenLinkColors.PrimarySolid
                )
            )

            OutlinedTextField(
                value = password,
                onValueChange = { password = it; onClearMessages() },
                label = { Text("Senha") },
                placeholder = { Text("Mínimo 6 caracteres") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ScreenLinkColors.BorderStrong,
                    unfocusedBorderColor = ScreenLinkColors.Border,
                    focusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                    unfocusedContainerColor = ScreenLinkColors.SurfaceSecondary,
                    cursorColor = ScreenLinkColors.PrimarySolid
                )
            )

            if (friendsState.authError.isNotBlank()) {
                Text(friendsState.authError, style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.AccentRed)
            }
            if (friendsState.authNotice.isNotBlank()) {
                Text(friendsState.authNotice, style = MaterialTheme.typography.bodySmall, color = ScreenLinkColors.TextSecondary)
            }

            Button(
                onClick = {
                    if (isSignUp) onSignUp(email, password, username)
                    else onSignIn(email, password)
                },
                enabled = !friendsState.authBusy && email.isNotBlank() && password.length >= 6 && (!isSignUp || username.length >= 3),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScreenLinkColors.PrimarySolid,
                    contentColor = ScreenLinkColors.PrimarySolidText
                )
            ) {
                Text(
                    text = if (friendsState.authBusy) "Aguarde…" else if (isSignUp) "Criar conta" else "Entrar",
                    fontWeight = FontWeight.SemiBold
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
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = invite != null,
        enter = fadeIn(tween(200)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { -it },
        exit = fadeOut(tween(150)) + slideOutVertically(tween(160)) { -it },
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        if (invite != null) {
            val senderName = invite.senderProfile?.displayName ?: "Um amigo"
            val handle = invite.senderProfile?.username?.let { "@$it" }.orEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ScreenLinkColors.SurfaceElevated)
                    .border(1.dp, ScreenLinkColors.BorderStrong, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AvatarBadge(
                    avatarId = invite.senderProfile?.avatar ?: "orbit",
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
                        color = ScreenLinkColors.TextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .border(1.dp, ScreenLinkColors.Border, CircleShape)
                        .clickable { onDecline(invite) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Recusar", tint = ScreenLinkColors.TextSecondary, modifier = Modifier.size(16.dp))
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(ScreenLinkColors.PrimarySolid)
                        .clickable { onAccept(invite) }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "Entrar",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ScreenLinkColors.PrimarySolidText
                    )
                }
            }
        }
    }
}
