package satti.ibraheem.model

enum class PowerAction(
    val title: String,
    val description: String,
    val confirmationRequired: Boolean,
    val supportsTimer: Boolean
) {
    SHUTDOWN(
        title = "Shutdown",
        description = "Power down the computer safely",
        confirmationRequired = true,
        supportsTimer = true
    ),
    HIBERNATE(
        title = "Hibernate",
        description = "Save open sessions to disk and power off",
        confirmationRequired = true,
        supportsTimer = false
    ),
    SLEEP(
        title = "Sleep",
        description = "Put computer into low-power standby mode",
        confirmationRequired = true,
        supportsTimer = false
    ),
    RESTART(
        title = "Restart",
        description = "Reboot the operating system",
        confirmationRequired = true,
        supportsTimer = false
    ),
    LOCK(
        title = "Lock PC",
        description = "Lock the user session immediately",
        confirmationRequired = false,
        supportsTimer = false
    ),
    SCREEN_OFF(
        title = "Screen Off",
        description = "Turn off monitor while PC stays awake",
        confirmationRequired = false,
        supportsTimer = false
    ),
    SCREEN_ON(
        title = "Screen On",
        description = "Wake monitor display while PC is awake",
        confirmationRequired = false,
        supportsTimer = false
    ),
    WAKE_ON_LAN(
        title = "Wake-on-LAN",
        description = "Send magic packet to turn on the PC",
        confirmationRequired = false,
        supportsTimer = false
    )
}
