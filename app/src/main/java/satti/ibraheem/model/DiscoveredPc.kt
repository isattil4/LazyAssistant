package satti.ibraheem.model

data class DiscoveredPc(
    val ip: String,
    val hostname: String,
    val osType: OsType,
    val port: Int = 5000,
    val isAuthenticated: Boolean = false,
    val isE2eeEnabled: Boolean = false,
    val discoveredAt: Long = System.currentTimeMillis()
)
