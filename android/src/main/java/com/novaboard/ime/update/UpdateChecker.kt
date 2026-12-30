package com.novaboard.ime.update

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/** Latest published release as reported by the GitHub API. */
data class LatestRelease(
    val version: String,
    val pageUrl: String,
    val apkUrl: String?,
)

/**
 * Real update check against the public GitHub repo: fetch the latest release,
 * compare its tag with the running version, and let the user download/install
 * themselves. Nothing is downloaded or installed automatically.
 */
object UpdateChecker {

    /** Numeric dotted-version compare; a leading "v" and any "-suffix" are ignored. */
    fun isNewer(latest: String, current: String): Boolean {
        fun parts(v: String): List<Int> =
            v.trim().removePrefix("v").substringBefore('-').substringBefore('+')
                .split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Blocking network call; run off the main thread. Null on any failure. */
    fun fetchLatest(releasePageUrl: String): LatestRelease? {
        // https://github.com/OWNER/REPO/releases -> api.github.com/repos/OWNER/REPO/...
        val repoPath = releasePageUrl.removeSuffix("/releases").substringAfter("github.com/")
        if (repoPath.isBlank() || !repoPath.contains('/')) return null
        var conn: HttpURLConnection? = null
        return try {
            conn =
                (URL("https://api.github.com/repos/$repoPath/releases/latest")
                        .openConnection() as HttpURLConnection)
                    .apply {
                        connectTimeout = 10_000
                        readTimeout = 10_000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("User-Agent", "NovaBoard")
                    }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name").removePrefix("v")
            if (tag.isBlank()) return null
            var apkUrl: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk")) {
                        apkUrl = asset.optString("browser_download_url").ifBlank { null }
                        break
                    }
                }
            }
            LatestRelease(
                version = tag,
                pageUrl = json.optString("html_url").ifBlank { releasePageUrl },
                apkUrl = apkUrl,
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
