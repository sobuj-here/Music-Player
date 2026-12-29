package com.musicplayer.app.settings

/**
 * Central configuration for GitHub Release update checks.
 * Update [GITHUB_OWNER] and [GITHUB_REPO] to point to a different repository.
 */
object UpdateConfig {
    const val GITHUB_OWNER = "sobuj-here"
    const val GITHUB_REPO = "Music-Player"

    const val REPOSITORY_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"
    const val RELEASES_PAGE_URL = "$REPOSITORY_URL/releases"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
}
