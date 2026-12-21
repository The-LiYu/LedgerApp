package com.ledgerbook.net

internal object UpdateSources {
    private const val GITHUB_RELEASES_API =
        "https://api.github.com/repos/The-LiYu/LedgerApp/releases/latest"
    private val MIRROR_PREFIXES = listOf(
        "https://ghproxy.net/",
        "https://ghfast.top/",
        "https://gh-proxy.com/"
    )

    fun latestReleaseApiUrls(): List<String> =
        MIRROR_PREFIXES.map { it + GITHUB_RELEASES_API } + GITHUB_RELEASES_API

    fun releaseAssetUrls(url: String): List<String> {
        if (!url.startsWith("https://github.com/")) return listOf(url)
        return MIRROR_PREFIXES.map { it + url } + url
    }
}
