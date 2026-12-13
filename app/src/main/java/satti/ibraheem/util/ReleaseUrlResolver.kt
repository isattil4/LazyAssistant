package satti.ibraheem.util

object ReleaseUrlResolver {
    const val DEFAULT_RELEASES_REPO = "https://github.com/isattil4/LazyAssistant_Updates"
    private val GITHUB_REPO_REGEX = Regex(
        """^(https://github\.com/[^/]+/[^/]+)(?:/.*)?$""",
        RegexOption.IGNORE_CASE
    )

    fun buildDefaultApkUrl(
        versionName: String,
        repoBaseUrl: String = DEFAULT_RELEASES_REPO
    ): String {
        val cleanVer = versionName.trim().removePrefix("v").removePrefix("V")
        val base = repoBaseUrl.trimEnd('/')
        if (cleanVer.isBlank()) return "$base/releases/latest"
        return "$base/releases/download/v$cleanVer/LazyAssistant-v$cleanVer.apk"
    }

    /**
     * Resolves an update release URL for the Android client so "View Release" in the app
     * points directly to the `.apk` release asset rather than a Windows `.exe` or release page.
     *
     * Non-HTTP(S) URLs are always rejected (`null`).
     */
    fun resolveApkDownloadUrl(
        rawUrl: String?,
        versionName: String?,
        allowHttp: Boolean = false,
        fallbackToDefaultWhenBlank: Boolean = false
    ): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        val cleanVer = versionName?.trim()?.removePrefix("v")?.removePrefix("V").orEmpty()

        if (trimmed.isEmpty()) {
            return if (fallbackToDefaultWhenBlank && cleanVer.isNotEmpty()) {
                buildDefaultApkUrl(cleanVer)
            } else {
                null
            }
        }

        val isHttps = trimmed.startsWith("https://", ignoreCase = true)
        val isAllowedScheme = isHttps || (allowHttp && trimmed.startsWith("http://", ignoreCase = true))
        if (!isAllowedScheme) return null

        val pathWithoutQuery = trimmed.substringBefore('?').substringBefore('#')
        if (pathWithoutQuery.endsWith(".apk", ignoreCase = true)) {
            return trimmed
        }

        val ghMatch = GITHUB_REPO_REGEX.matchEntire(pathWithoutQuery)
        if (ghMatch != null && cleanVer.isNotEmpty()) {
            val repoBase = ghMatch.groupValues[1]
            val isKnownUpdatesRepo = repoBase.equals(DEFAULT_RELEASES_REPO, ignoreCase = true)
            val isBinaryOrReleaseAsset = pathWithoutQuery.endsWith(".exe", ignoreCase = true) ||
                pathWithoutQuery.contains("/releases/download/", ignoreCase = true)
            if (isKnownUpdatesRepo || isBinaryOrReleaseAsset) {
                return buildDefaultApkUrl(cleanVer, repoBase)
            }
        }

        if (pathWithoutQuery.endsWith(".exe", ignoreCase = true) && cleanVer.isNotEmpty()) {
            return buildDefaultApkUrl(cleanVer)
        }

        return trimmed
    }
}
