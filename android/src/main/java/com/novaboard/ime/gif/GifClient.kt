package com.novaboard.ime.gif

import android.util.Log
import com.novaboard.ime.AppConfig
import com.novaboard.ime.BuildConfig
import com.novaboard.ime.util.AppLog
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.LinkedHashMap
import org.json.JSONException
import org.json.JSONObject

data class GifItem(
    val slug: String,
    val title: String,
    val previewUrl: String,
    val contentUrl: String,
    val width: Int,
    val height: Int,
)

data class GifResult(
    val items: List<GifItem>,
    val hasMore: Boolean,
)

class GifClient {
    private val cache =
        object :
            LinkedHashMap<String, GifResult>(AppConfig.GIF_CACHE_MAX_ENTRIES + 1, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, GifResult>
            ): Boolean = size > AppConfig.GIF_CACHE_MAX_ENTRIES
        }

    fun load(query: String, page: Int = 1): GifResult {
        val cacheKey = cacheKey(query, page)
        // The access-order LRU mutates on every read, and panel loads run on a small thread
        // pool, so all cache access is synchronized.
        synchronized(cache) { cache[cacheKey] }
            ?.let {
                Log.d(TAG, "GifClient cache HIT query='${query.take(40)}' page=$page")
                return it
            }
        val apiKey = BuildConfig.KLIPY_API_KEY.trim()
        if (apiKey.isEmpty()) {
            AppLog.w(TAG, "GifClient load skipped: KLIPY_API_KEY not configured")
            throw GifClientException.NotConfigured
        }
        val endpoint = endpoint(query, page, apiKey)
        Log.d(TAG, "GifClient load query='${query.take(40)}' page=$page (key redacted)")
        val connection =
            (URL("https://api.klipy.com$endpoint").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
        try {
            val code = connection.responseCode
            Log.d(
                TAG,
                "GifClient response code=$code ratelimit=" +
                    "${connection.getHeaderField("x-ratelimit-remaining")}" +
                    "/${connection.getHeaderField("x-ratelimit-limit")}",
            )
            when {
                code == 429 -> {
                    AppLog.w(TAG, "GifClient rate limited (HTTP 429)")
                    throw GifClientException.RateLimited
                }
                code !in 200..299 -> {
                    // Log a bounded, redacted slice of the error body plus the Cloudflare edge
                    // identity: Klipy JSON errors, edge/WAF rejections, and intermediary block
                    // pages (carrier proxies, DNS filters) need different fixes. The read itself
                    // is capped (hostile error bodies must not be materialized in full), and the
                    // key is redacted before truncation so a cut cannot orphan a key fragment.
                    val detail =
                        runCatching {
                                connection.errorStream?.bufferedReader()?.use { reader ->
                                    val sample = CharArray(ERROR_BODY_SAMPLE_CHARS)
                                    val count = reader.read(sample, 0, sample.size)
                                    if (count > 0) String(sample, 0, count) else ""
                                }
                            }
                            .getOrNull()
                            .orEmpty()
                            .replace(apiKey, "<redacted>")
                            .take(200)
                            .ifBlank { "<empty>" }
                    val cfRay = connection.getHeaderField("cf-ray").orEmpty().take(48)
                    val cfCache = connection.getHeaderField("cf-cache-status").orEmpty().take(16)
                    val url = "https://api.klipy.com$endpoint".replace(apiKey, "<redacted>")
                    AppLog.w(
                        TAG,
                        "GifClient HTTP failure code=$code url=$url cf-ray=$cfRay " +
                            "cf-cache=$cfCache body=$detail",
                    )
                    throw GifClientException.HttpFailure(code)
                }
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val result =
                try {
                    parse(body)
                } catch (e: JSONException) {
                    AppLog.w(TAG, "GifClient invalid JSON response (len=${body.length})")
                    throw GifClientException.InvalidResponse
                }
            synchronized(cache) { cache[cacheKey] = result }
            Log.d(
                TAG,
                "GifClient loaded items=${result.items.size} hasMore=${result.hasMore} (cached)",
            )
            return result
        } catch (e: IOException) {
            // Connection-level failures (DNS, timeout, TLS, reset) never reach the HTTP-code
            // checks; record the cause in the exportable app log before surfacing the error.
            AppLog.w(TAG, "GifClient network failure: ${e.javaClass.simpleName}: ${e.message}")
            throw e
        } finally {
            connection.disconnect()
        }
    }

    private fun cacheKey(query: String, page: Int) = "${query.take(64)}#$page"

    internal fun endpoint(query: String, page: Int, apiKey: String): String {
        val base =
            if (query.isBlank()) {
                "/api/v1/$apiKey/gifs/trending"
            } else {
                "/api/v1/$apiKey/gifs/search?q=${URLEncoder.encode(query.trim(), "UTF-8")}"
            }
        val separator = if (base.contains("?")) "&" else "?"
        return "$base${separator}per_page=${AppConfig.GIF_PER_PAGE}" +
            if (page > 1) "&page=$page" else ""
    }

    internal fun parse(body: String): GifResult {
        val root = JSONObject(body)
        if (!root.optBoolean("result")) throw GifClientException.InvalidResponse
        val data = root.optJSONObject("data") ?: return GifResult(emptyList(), false)
        val items = data.optJSONArray("data") ?: return GifResult(emptyList(), false)
        val list = buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val file = item.optJSONObject("file") ?: continue
                val medium = file.optJSONObject("md") ?: file.optJSONObject("sm") ?: continue
                val webp = medium.optJSONObject("webp")
                val previewVariant =
                    if (webp != null && webp.optString("url").isNotBlank()) {
                        webp
                    } else {
                        medium.optJSONObject("jpg")
                    }
                val preview = previewVariant?.optString("url").orEmpty()
                val content = medium.optJSONObject("gif")?.optString("url").orEmpty()
                // Klipy reports width/height per file variant; the panel uses them to render
                // each tile at its native aspect ratio instead of center-cropping.
                val width = previewVariant?.optInt("width") ?: 0
                val height = previewVariant?.optInt("height") ?: 0
                if (
                    item.optString("slug").isNotBlank() &&
                        preview.isNotBlank() &&
                        content.isNotBlank()
                ) {
                    add(
                        GifItem(
                            slug = item.optString("slug"),
                            title = item.optString("title").ifBlank { "GIF" },
                            previewUrl = preview,
                            contentUrl = content,
                            width = width,
                            height = height,
                        )
                    )
                }
            }
        }
        // KLIPY reports paging inside the data envelope (Laravel paginator), but to stay
        // robust against envelope differences we also fall back to a full-page heuristic:
        // a page that came back completely full very likely has more pages to follow.
        val nextPageUrl = data.opt("next_page_url")
        val currentPage = data.optInt("current_page", 1)
        val lastPage = data.optInt("last_page", 1)
        val total = data.optInt("total", -1)
        val explicitMore =
            (nextPageUrl != null && nextPageUrl != JSONObject.NULL) ||
                (lastPage > 1 && currentPage < lastPage) ||
                (total > 0 && currentPage * AppConfig.GIF_PER_PAGE < total)
        val hasMore = explicitMore || list.size >= AppConfig.GIF_PER_PAGE
        return GifResult(list, hasMore)
    }
}

sealed class GifClientException : Exception() {
    data object NotConfigured : GifClientException()

    data object InvalidResponse : GifClientException()

    data object RateLimited : GifClientException()

    data class HttpFailure(val code: Int) : GifClientException()
}

private const val TAG = "NovaBoardGif"

private const val ERROR_BODY_SAMPLE_CHARS = 4096
