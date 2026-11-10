package satti.ibraheem.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile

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
    val isE2eeEnabled: Boolean = false,
    val encryptionKey: String = "",
    val useHttps: Boolean = false,
    val role: String = "admin"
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
            vlcPassword = vlcPassword,
            macAddress = macAddress,
            isWolEnabled = isWolEnabled,
            osType = parsedOs,
            isDefault = isDefault,
            authToken = authToken,
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey,
            useHttps = useHttps,
            role = role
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
                isE2eeEnabled = domain.isE2eeEnabled,
                encryptionKey = domain.encryptionKey,
                useHttps = domain.useHttps,
                role = domain.role
            )
        }
    }
}
