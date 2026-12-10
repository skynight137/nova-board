package com.novaboard.ime.gif

import android.content.ClipDescription
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.Toast
import androidx.core.net.toUri
import com.novaboard.ime.AppConfig
import com.novaboard.ime.util.AppLog
import com.novaboard.ime.R
import com.novaboard.ime.editor.isConversationEditorInputType
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executor

/**
 * Owns the GIF insertion pipeline: editor capability check, background download into
 * the cache dir, commitContent delivery through the share provider, and the plain-link
 * fallback used whenever rich content is unavailable or fails. Extracted from
 * NovaBoardService; every service effect arrives through a narrow lambda.
 */
class GifInsertionController(
    private val context: Context,
    /** Background executor for the download (the service owns its lifecycle). */
    private val executor: Executor,
    /** Handler for returning commit work to the main thread. */
    private val mainHandler: Handler,
    private val inputConnection: () -> InputConnection?,
    private val editorInfo: () -> EditorInfo?,
    private val isFullscreenMode: () -> Boolean,
    private val sessionToken: () -> Long,
    private val isSessionCurrent: (Long) -> Boolean,
    /** Closes the GIF panel before insertion begins. */
    private val dismissPanel: () -> Unit,
) {

    fun insert(item: GifItem) {
        dismissPanel()
        val connection = inputConnection() ?: return
        val info = editorInfo()
        if (
            isFullscreenMode() ||
                (info?.inputType?.let(::isConversationEditorInputType) != true &&
                    !supportsGifContent(info?.contentMimeTypes))
        ) {
            if (isFullscreenMode()) {
                AppLog.i("GifInsertion", "GIF falls back to link in fullscreen editor")
            }
            sendLinkFallback(item, connection)
            return
        }
        Toast.makeText(context, context.getString(R.string.gif_preparing), Toast.LENGTH_SHORT)
            .show()
        runCatching {
                val session = sessionToken()
                executor.execute {
                    runCatching { download(item) }
                        .onSuccess { file ->
                            mainHandler.post {
                                runCatching {
                                        if (isSessionCurrent(session)) {
                                            commitFile(item, file)
                                        } else {
                                            file.delete()
                                        }
                                    }
                                    .onFailure { error ->
                                        AppLog.w("GifInsertion", "GIF commit failed", error)
                                        runCatching { sendLinkFallback(item, connection) }
                                        file.delete()
                                    }
                            }
                        }
                        .onFailure { error ->
                            AppLog.w("GifInsertion", "GIF download failed", error)
                            mainHandler.post {
                                if (isSessionCurrent(session)) {
                                    Toast.makeText(
                                            context,
                                            context.getString(R.string.gif_download_failed),
                                            Toast.LENGTH_SHORT,
                                        )
                                        .show()
                                }
                            }
                        }
                }
            }
            .onFailure { error -> AppLog.w("GifInsertion", "GIF insertion was cancelled", error) }
    }

    /** Downloads [item] into the GIF cache dir, pruning expired files first. */
    internal fun download(item: GifItem): File {
        val root = File(context.cacheDir, AppConfig.GIF_CACHE_DIRECTORY).apply { mkdirs() }
        val expirationTime = System.currentTimeMillis() - AppConfig.GIF_RETENTION_MS
        root
            .listFiles()
            ?.filter { it.isFile && it.lastModified() < expirationTime }
            ?.forEach(File::delete)
        val destination = File(root, "${UUID.randomUUID()}.gif")
        val connection =
            (URL(item.contentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                requestMethod = "GET"
                setRequestProperty("Accept", "image/gif")
            }
        try {
            check(connection.responseCode in 200..299) {
                "GIF download returned HTTP ${connection.responseCode}"
            }
            check(
                connection.contentLengthLong <= AppConfig.MAX_GIF_BYTES ||
                    connection.contentLengthLong < 0
            ) {
                "GIF exceeds the temporary share size limit"
            }
            FileOutputStream(destination).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(AppConfig.DOWNLOAD_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= AppConfig.MAX_GIF_BYTES) {
                            "GIF exceeds the temporary share size limit"
                        }
                        output.write(buffer, 0, count)
                    }
                }
            }
            return destination
        } catch (error: Exception) {
            destination.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun commitFile(item: GifItem, file: File) {
        runCatching {
                val gifUri = "content://${AppConfig.GIF_SHARE_AUTHORITY}/${file.name}".toUri()
                val connection = inputConnection()
                if (connection == null) {
                    file.delete()
                    return@runCatching
                }
                val inserted =
                    runCatching {
                            val contentInfo =
                                InputContentInfo(
                                    gifUri,
                                    ClipDescription(item.title, arrayOf("image/gif")),
                                    null,
                                )
                            contentInfo.requestPermission()
                            connection.commitContent(
                                contentInfo,
                                InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                                null,
                            )
                        }
                        .getOrDefault(false)
                if (inserted) {
                    mainHandler.postDelayed({ file.delete() }, AppConfig.GIF_RETENTION_MS)
                } else {
                    file.delete()
                    sendLinkFallback(item, connection)
                }
            }
            .onFailure { error ->
                AppLog.w("GifInsertion", "GIF commit crashed; falling back to link", error)
                inputConnection()?.let { runCatching { sendLinkFallback(item, it) } }
                file.delete()
            }
    }

    private fun sendLinkFallback(item: GifItem, connection: InputConnection) {
        val fallbackSent =
            runCatching { connection.commitText(item.contentUrl, 1) }.getOrDefault(false)
        Toast.makeText(
                context,
                context.getString(
                    if (fallbackSent) R.string.gif_link_fallback
                    else R.string.gif_editor_unsupported
                ),
                Toast.LENGTH_SHORT,
            )
            .show()
    }
}
