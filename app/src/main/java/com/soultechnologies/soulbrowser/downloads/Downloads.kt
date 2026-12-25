package com.soultechnologies.soulbrowser.downloads

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import java.net.URLDecoder

/**
 * Everything the app does with the system download manager.
 *
 * The cookies and the referer of the page are handed to the download on purpose: without them
 * most sites answer the download with a login page or a 403 instead of the file.
 */
object Downloads {

    const val STATUS_RUNNING = "running"
    const val STATUS_DONE = "done"
    const val STATUS_FAILED = "failed"
    const val STATUS_CANCELLED = "cancelled"

    fun enqueue(
        context: Context,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        referer: String?
    ): Long? {
        return try {
            val name = fileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url))
            request.setMimeType(mimeType)
            if (!userAgent.isNullOrEmpty()) request.addRequestHeader("User-Agent", userAgent)
            if (!referer.isNullOrEmpty()) request.addRequestHeader("Referer", referer)
            val cookie = CookieManager.getInstance().getCookie(url)
            if (!cookie.isNullOrEmpty()) request.addRequestHeader("Cookie", cookie)
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = manager.enqueue(request)
            DownloadStore(context).add(
                DownloadRecord(
                    id = id,
                    url = url,
                    name = name,
                    mime = mimeType ?: "",
                    size = -1L,
                    createdAt = System.currentTimeMillis()
                )
            )
            id
        } catch (e: Throwable) {
            null
        }
    }

    fun progress(context: Context, id: Long): Progress {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val cursor = try {
            manager.query(DownloadManager.Query().setFilterById(id))
        } catch (e: Throwable) {
            null
        } ?: return Progress(0, -1, STATUS_FAILED, "")
        cursor.use {
            if (!it.moveToFirst()) return Progress(0, -1, STATUS_FAILED, "")
            val bytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            val state = when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> STATUS_DONE
                DownloadManager.STATUS_FAILED -> STATUS_FAILED
                DownloadManager.STATUS_PAUSED -> STATUS_RUNNING
                else -> STATUS_RUNNING
            }
            return Progress(bytes, total, state, reasonText(status, reason))
        }
    }

    fun open(context: Context, id: Long): Boolean {
        return try {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val uri = manager.getUriForDownloadedFile(id) ?: return false
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
            intent.setDataAndType(uri, manager.getMimeTypeForDownloadedFile(id) ?: "*/*")
            intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (e: Throwable) {
            false
        }
    }

    fun share(context: Context, id: Long): Boolean {
        return try {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val uri = manager.getUriForDownloadedFile(id) ?: return false
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
            intent.type = manager.getMimeTypeForDownloadedFile(id) ?: "*/*"
            intent.putExtra(android.content.Intent.EXTRA_STREAM, uri)
            intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(android.content.Intent.createChooser(intent, null))
            true
        } catch (e: Throwable) {
            false
        }
    }

    fun cancel(context: Context, id: Long) {
        runCatching {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.remove(id)
        }
    }

    /** A name that keeps the site's own file name when it gave one. */
    fun fileName(url: String, contentDisposition: String?, mimeType: String?): String {
        val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
        if (guessed.isNotBlank() && guessed != "downloadfile") return guessed
        val last = Uri.parse(url).lastPathSegment
        if (!last.isNullOrBlank()) {
            val decoded = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
            if (decoded.isNotBlank()) return decoded
        }
        return "soulbrowser-" + System.currentTimeMillis()
    }

    private fun reasonText(status: Int, reason: Int): String = when (status) {
        DownloadManager.STATUS_FAILED -> when (reason) {
            DownloadManager.ERROR_INSUFFICIENT_SPACE -> "no_space"
            DownloadManager.ERROR_FILE_ERROR -> "file_error"
            DownloadManager.ERROR_HTTP_DATA_ERROR -> "network"
            DownloadManager.ERROR_CANNOT_RESUME -> "cannot_resume"
            DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "too_many_redirects"
            DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "http_error"
            DownloadManager.ERROR_UNKNOWN -> "unknown"
            else -> "http_" + reason
        }
        else -> ""
    }

    data class Progress(val bytes: Long, val total: Long, val status: String, val reason: String)
}
