package com.ledgerbook.net

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateSourcesTest {
    @Test fun latestReleaseApiHasMirrorsAndDirectFallback() {
        assertEquals(
            listOf(
                "https://ghproxy.net/https://api.github.com/repos/The-LiYu/LedgerApp/releases/latest",
                "https://ghfast.top/https://api.github.com/repos/The-LiYu/LedgerApp/releases/latest",
                "https://gh-proxy.com/https://api.github.com/repos/The-LiYu/LedgerApp/releases/latest",
                "https://api.github.com/repos/The-LiYu/LedgerApp/releases/latest"
            ),
            UpdateSources.latestReleaseApiUrls()
        )
    }

    @Test fun releaseAssetHasMirrorsAndDirectFallback() {
        assertEquals(
            listOf(
                "https://ghproxy.net/https://github.com/The-LiYu/LedgerApp/releases/download/v3.0.0/LedgerApp-v3.0.0.apk",
                "https://ghfast.top/https://github.com/The-LiYu/LedgerApp/releases/download/v3.0.0/LedgerApp-v3.0.0.apk",
                "https://gh-proxy.com/https://github.com/The-LiYu/LedgerApp/releases/download/v3.0.0/LedgerApp-v3.0.0.apk",
                "https://github.com/The-LiYu/LedgerApp/releases/download/v3.0.0/LedgerApp-v3.0.0.apk"
            ),
            UpdateSources.releaseAssetUrls(
                "https://github.com/The-LiYu/LedgerApp/releases/download/v3.0.0/LedgerApp-v3.0.0.apk"
            )
        )
    }

    @Test fun nonGitHubAssetIsNotRoutedThroughMirrors() {
        val url = "https://downloads.example.com/app.apk"
        assertEquals(listOf(url), UpdateSources.releaseAssetUrls(url))
    }
}
