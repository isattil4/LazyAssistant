package satti.ibraheem.model

data class DisplayMonitor(
    val id: String,
    val name: String,
    val brightness: Int
)

data class DisplayBrightnessState(
    val isSupported: Boolean = true,
    val currentBrightness: Int = 80,
    val selectedMonitorId: String? = null, // null means "All Displays"
    val monitors: List<DisplayMonitor> = emptyList(),
    val unsupportedReason: String? = null
) {
    val effectiveBrightness: Int
        get() {
            if (selectedMonitorId == null) return currentBrightness
            return monitors.find { it.id == selectedMonitorId }?.brightness ?: currentBrightness
        }
}
