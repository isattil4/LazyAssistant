package satti.ibraheem.model

enum class AppThemeMode(
    val displayName: String,
    val description: String
) {
    SYSTEM(
        displayName = "System Default",
        description = "Follows phone settings automatically"
    ),
    LIGHT(
        displayName = "Light Mode",
        description = "Clean, high-visibility daytime theme"
    ),
    DARK(
        displayName = "Dark Mode",
        description = "Deep command center night theme"
    )
}
