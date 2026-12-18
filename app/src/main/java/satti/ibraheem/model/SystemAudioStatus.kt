package satti.ibraheem.model

import androidx.compose.runtime.Immutable

@Immutable
data class SystemAudioStatus(
    val volume: Int = 50, // 0 - 100
    val isMuted: Boolean = false,
    val isConnected: Boolean = false,
    val errorMessage: String? = null
)
