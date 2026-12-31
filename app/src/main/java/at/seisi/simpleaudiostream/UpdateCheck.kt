package at.seisi.simpleaudiostream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub Releases for a newer SonosCast version.
 *
 * The app is sideloaded, so there is no store to update it; instead the main
 * screen shows a card linking to the release APK and the user installs it.
 * Only the public releases API is queried — no identifiers are sent.
 */
object UpdateCheck {
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/Picstory/SonosCast/releases/latest"

    /** A newer release than the running version. */
    data class Release(val version: String, val downloadUrl: String)

    sealed interface Result {
        data object UpToDate : Result
        data class UpdateAvailable(val release: Release) : Result
        data object Failed : Result
    }

    /** Fetches the latest release and compares it with [currentVersion]. Never throws. */
    suspend fun check(currentVersion: String): Result = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.setRequestProperty("User-Agent", "SonosCast/$currentVersion")
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching Result.Failed
                val json = conn.inputStream.bufferedReader().use { it.readText() }
                evaluate(json, currentVersion)
            } finally {
                conn.disconnect()
            }
        }.getOrElse { Result.Failed }
    }

    /** Decides the outcome from a releases/latest JSON body. Pure, for tests. */
    fun evaluate(json: String, currentVersion: String): Result {
        val tag = Regex(""""tag_name"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            ?: return Result.Failed
        val latest = parseVersion(tag) ?: return Result.Failed
        val current = parseVersion(currentVersion) ?: return Result.Failed
        if (compareVersions(latest, current) <= 0) return Result.UpToDate
        // Prefer the APK asset; fall back to the release page.
        val apkUrl = Regex(""""browser_download_url"\s*:\s*"([^"]+\.apk)"""")
            .find(json)?.groupValues?.get(1)
        val pageUrl = Regex(""""html_url"\s*:\s*"([^"]+)"""")
            .find(json)?.groupValues?.get(1)
        val url = apkUrl ?: pageUrl ?: return Result.Failed
        return Result.UpdateAvailable(Release(tag.removePrefix("v"), url))
    }

    /** "v1.11" -> [1, 11]. Null when there is no leading number. */
    fun parseVersion(version: String): List<Int>? {
        val parts = version.trim().removePrefix("v").split('.')
        val numbers = parts.map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
        }
        return numbers.takeIf { it.isNotEmpty() }
    }

    /** Numeric comparison, so 1.9 < 1.11. Missing parts count as 0. */
    fun compareVersions(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) {
            val diff = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (diff != 0) return diff
        }
        return 0
    }
}
