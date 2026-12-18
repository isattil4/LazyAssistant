package satti.ibraheem.model

import androidx.compose.runtime.Immutable

@Immutable
data class ConnectedClient(
    val deviceId: String,
    val name: String,
    val role: String = "guest",
    val lastSeen: Long = 0L,
    val ip: String = "",
    val isActive: Boolean = false
) {
    val isAdmin: Boolean get() = role.equals("admin", ignoreCase = true)
}

data class PairResult(
    val isSuccess: Boolean,
    val deviceId: String = "",
    val deviceName: String = "",
    val role: String = "guest",
    val token: String = "",
    val errorMessage: String? = null,
    val serverId: String = "",
    val discoveryKey: String = ""
)

data class SystemBroadcastEvent(
    val version: Long,
    val event: String,
    val volume: Int? = null,
    val muted: Boolean? = null,
    val brightness: Int? = null,
    val powerAction: String? = null,
    val powerDelaySeconds: Int? = null,
    val vlcEndAction: VlcEndActionState? = null,
    val sourceDeviceId: String? = null,
    val targetDeviceId: String? = null,
    val guestVlcOnly: Boolean? = null,
    val targetRole: String? = null
)
