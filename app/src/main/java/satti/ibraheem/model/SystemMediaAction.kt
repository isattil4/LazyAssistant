package satti.ibraheem.model

enum class SystemMediaAction(val endpoint: String, val displayName: String) {
    PLAY_PAUSE("play_pause", "Play / Pause"),
    NEXT_TRACK("next", "Next Track"),
    PREV_TRACK("previous", "Previous Track"),
    STOP("stop", "Stop Playback")
}
