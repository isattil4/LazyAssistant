package satti.ibraheem.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.util.LocalSecretBox

@Entity(tableName = "pc_profiles")
data class PcProfileEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val host: String,
    val agentPort: Int = 5000,
    val vlcPort: Int = 8080,
    val vlcPassword: String = "",
    val macAddress: String = "",
    val isWolEnabled: Boolean = true,
    val osType: String = "WINDOWS",
    val isDefault: Boolean = false,
    val authToken: String = "",
    val useHttps: Boolean = true,
    val role: String = "admin",
    val subnetPrefixLength: Int = 24,
    val serverId: String = "",
    val discoveryKey: String = ""
) {
    fun toDomain(): PcProfile {
        val parsedOs = try {
            OsType.valueOf(osType.uppercase())
        } catch (_: Exception) {
            OsType.WINDOWS
        }
        return PcProfile(
            id = id,
            name = name,
            host = host,
            agentPort = agentPort,
            vlcPort = vlcPort,
            vlcPassword = LocalSecretBox.decrypt(vlcPassword),
            macAddress = macAddress,
            isWolEnabled = isWolEnabled,
            osType = parsedOs,
            isDefault = isDefault,
            authToken = LocalSecretBox.decrypt(authToken),
            useHttps = useHttps,
            role = role,
            subnetPrefixLength = subnetPrefixLength.coerceIn(1, 32),
            serverId = serverId,
            discoveryKey = LocalSecretBox.decrypt(discoveryKey)
        )
    }

    companion object {
        fun fromDomain(domain: PcProfile): PcProfileEntity {
            return PcProfileEntity(
                id = domain.id,
                name = domain.name,
                host = domain.host,
                agentPort = domain.agentPort,
                vlcPort = domain.vlcPort,
                vlcPassword = domain.vlcPassword,
                macAddress = domain.macAddress,
                isWolEnabled = domain.isWolEnabled,
                osType = domain.osType.name,
                isDefault = domain.isDefault,
                authToken = domain.authToken,
                useHttps = domain.useHttps,
                role = domain.role,
                subnetPrefixLength = domain.subnetPrefixLength.coerceIn(1, 32),
                serverId = domain.serverId,
                discoveryKey = domain.discoveryKey
            )
        }

        fun fromDomainEncrypted(domain: PcProfile): PcProfileEntity {
            return fromDomain(domain).copy(
                vlcPassword = LocalSecretBox.encrypt(domain.vlcPassword),
                authToken = LocalSecretBox.encrypt(domain.authToken),
                discoveryKey = LocalSecretBox.encrypt(domain.discoveryKey)
            )
        }
    }
}
