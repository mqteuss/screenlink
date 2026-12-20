package app.screenlink.android.viewmodel

import app.screenlink.android.model.RoomInviteSendStatus
import app.screenlink.android.model.RoomMode

internal object SocialRoomInvitePolicy {
    fun canJoin(mode: RoomMode, hasSession: Boolean): Boolean =
        mode == RoomMode.LANDING && !hasSession

    fun canSend(status: RoomInviteSendStatus?): Boolean =
        status == null || status == RoomInviteSendStatus.RETRY

    fun sendResult(confirmed: Boolean): RoomInviteSendStatus =
        if (confirmed) RoomInviteSendStatus.SENT else RoomInviteSendStatus.RETRY
}

internal data class PendingSocialInviteJoin(
    val inviteId: String,
    private val roomId: String,
    private val accountId: String,
    private val accountEpoch: Long,
    private val sessionGeneration: Long
) {
    fun matches(accountId: String, accountEpoch: Long, sessionGeneration: Long, roomId: String): Boolean =
        this.accountId == accountId && this.accountEpoch == accountEpoch &&
            this.sessionGeneration == sessionGeneration && this.roomId == roomId
}
