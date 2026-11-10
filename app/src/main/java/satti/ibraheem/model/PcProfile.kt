package satti.ibraheem.model

enum class OsType {
    WINDOWS,
    LINUX,
    MACOS
}

data class PcProfile(
    val id: Long = 0,
    val name: String,
    val host: String,
    val agentPort: Int = 5000,
    val vlcPort: Int = 8080,
    val vlcPassword: String = "",
    val macAddress: String = "",
    val isWolEnabled: Boolean = true,
    val osType: OsType = OsType.WINDOWS,
    val isDefault: Boolean = false,
    val isReachable: Boolean = false,
    val latencyMs: Long? = null,
    val authToken: String = "",
    val isE2eeEnabled: Boolean = false,
    val encryptionKey: String = "",
    val useHttps: Boolean = true,
    val role: String = "admin"
) {
    val isGuest: Boolean get() = role.equals("guest", ignoreCase = true)
    val isAdmin: Boolean get() = !isGuest
}
