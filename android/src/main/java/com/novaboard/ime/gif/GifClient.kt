package com.novaboard.ime.gif

import android.util.Log
import com.novaboard.ime.AppConfig
import com.novaboard.ime.BuildConfig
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
        cache[cacheKey]?.let {
            Log.d(TAG, "GifClient cache HIT query='${query.take(40)}' page=$page")
            return it
        }
        val apiKey = BuildConfig.KLIPY_API_KEY.trim()
        if (apiKey.isEmpty()) {
            Log.w(TAG, "GifClient load skipped: KLIPY_API_KEY not configured")
            throw GifClientException.NotConfigured
        }
        val base =
            if (query.isBlank()) {
                "/api/v1/$apiKey/gifs/trending"
            } else {
                "/api/v1/$apiKey/gifs/search?q=${URLEncoder.encode(query.trim(), "UTF-8")}"
            }
        val separator = if (base.contains("?")) "&" else "?"
        val endpoint =
            "$base${separator}per_page=$AppConfig.GIF_PER_PAGE" +
                if (page > 1) "&page=$page" else ""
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
                    Log.w(TAG, "GifClient rate limited (HTTP 429)")
                    throw GifClientException.RateLimited
                }
                code !in 200..299 -> {
                    Log.w(TAG, "GifClient HTTP failure code=$code")
                    throw GifClientException.HttpFailure(code)
                }
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val result =
                try {
                    parse(body)
                } catch (e: JSONException) {
                    Log.w(TAG, "GifClient invalid JSON response (len=${body.length})")
                    throw GifClientException.InvalidResponse
                }
            cache[cacheKey] = result
            Log.d(
                TAG,
                "GifClient loaded items=${result.items.size} hasMore=${result.hasMore} (cached)",
            )
            return result
        } finally {
            connection.disconnect()
        }
    }

    private fun cacheKey(query: String, page: Int) = "${query.take(64)}#$page"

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
                val preview =
                    medium.optJSONObject("webp")?.optString("url").orEmpty().ifBlank {
                        medium.optJSONObject("jpg")?.optString("url").orEmpty()
                    }
                val content = medium.optJSONObject("gif")?.optString("url").orEmpty()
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
