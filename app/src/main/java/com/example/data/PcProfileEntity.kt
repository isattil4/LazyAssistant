package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.model.OsType
import com.example.model.PcProfile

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
    val osType: String = "WINDOWS",
    val isDefault: Boolean = false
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
            osType = parsedOs,
            isDefault = isDefault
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
                osType = domain.osType.name,
                isDefault = domain.isDefault
            )
        }
    }
}
