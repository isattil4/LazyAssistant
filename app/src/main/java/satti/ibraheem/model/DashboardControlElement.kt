package satti.ibraheem.model

/**
 * Represents control sections on the Dashboard panel.
 * All standard control elements support vertical drag-and-drop reordering.
 * Note: The Power Control Section is a fixed exception that remains completely
 * static and locked in its designated position (not included in reorderable list).
 */
enum class DashboardControlElement(
    val id: String,
    val title: String,
    val subtitle: String
) {
    SYSTEM_VOLUME(
        id = "system_volume",
        title = "SYSTEM VOLUME",
        subtitle = "Master audio output and mute controls"
    ),
    UNIVERSAL_MEDIA(
        id = "universal_media",
        title = "UNIVERSAL MEDIA CONTROLS",
        subtitle = "System-wide controls for Spotify, YouTube, browsers, & music"
    ),
    DISPLAY_BRIGHTNESS(
        id = "display_brightness",
        title = "DISPLAY BRIGHTNESS",
        subtitle = "Monitor backlight and illumination controls"
    ),
    VLC_PLAYER(
        id = "vlc_player",
        title = "VLC MEDIA PLAYER",
        subtitle = "Control movies and audio tracks playing on VLC"
    );

    companion object {
        val DEFAULT_REORDERABLE_CONTROLS = listOf(
            SYSTEM_VOLUME,
            UNIVERSAL_MEDIA,
            DISPLAY_BRIGHTNESS,
            VLC_PLAYER
        )

        fun fromId(id: String): DashboardControlElement? =
            values().firstOrNull { it.id == id }
    }
}
