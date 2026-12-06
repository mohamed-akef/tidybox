package app.tidybox

import android.app.DownloadManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal enum class GemmaDownloadStatus { IDLE, ACTIVE, WAITING, COMPLETE, VERIFYING, FAILED }

internal data class GemmaDownloadProgress(
    val status: GemmaDownloadStatus,
    val downloadedBytes: Long = 0,
) {
    val fraction: Float get() = (downloadedBytes.toDouble() / GemmaTransactionModel.MODEL_BYTES).coerceIn(0.0, 1.0).toFloat()
}

private const val DOWNLOAD_TITLE = "Tidy Box Gemma 4 E2B"
private const val DOWNLOAD_NAME = "gemma-4-E2B-it.2e12bfd.download"
private const val DOWNLOAD_AUTHORITY_SUFFIX = ".gemma-download"
private const val START = "start"
private const val STATUS = "status"
private const val CANCEL = "cancel"
private const val RESULT = "result"
private const val DOWNLOADED_BYTES = "bytes"

/** The inbox asks the private provider to manage only the fixed model transfer. */
internal class GemmaModelDownload(private val context: Context, private val model: GemmaTransactionModel) {
    private val provider = Uri.parse("content://${context.packageName}$DOWNLOAD_AUTHORITY_SUFFIX")

    suspend fun progress(): GemmaDownloadProgress = withContext(Dispatchers.IO) {
        try {
            val response = call(STATUS) ?: return@withContext GemmaDownloadProgress(GemmaDownloadStatus.FAILED)
            val status = GemmaDownloadStatus.entries[response.getInt(RESULT)]
            GemmaDownloadProgress(status, response.getLong(DOWNLOADED_BYTES))
        } catch (_: Exception) {
            GemmaDownloadProgress(GemmaDownloadStatus.FAILED)
        }
    }

    suspend fun start(): Boolean = command(START)
    suspend fun cancel(): Boolean = command(CANCEL)

    private suspend fun command(method: String): Boolean = withContext(Dispatchers.IO) {
        try {
            call(method)?.getBoolean(RESULT) == true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun finish(): Boolean = withContext(Dispatchers.IO) {
        installLock.withLock {
            if (model.installed()) return@withLock true
            try {
                if (progress().status != GemmaDownloadStatus.COMPLETE) return@withLock false
                val file = context.getExternalFilesDir(null)?.let { File(it, DOWNLOAD_NAME) } ?: return@withLock false
                val installed = model.install(file)
                cancel()
                installed
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                model.installed()
            }
        }
    }

    private fun call(method: String): Bundle? = context.contentResolver.call(provider, method, null, null)

    companion object {
        private val installLock = Mutex()
    }
}

/** Android requires INTERNET on the caller's process to access Download Manager. */
internal class GemmaDownloadProvider : ContentProvider() {
    override fun onCreate() = true

    // This non-exported provider does not accept a URL, a filename, or any inbox data.
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle = synchronized(this) {
        val ctx = requireNotNull(context)
        val manager = ctx.getSystemService(DownloadManager::class.java)
        val download = current(manager)
        when (method) {
            STATUS -> Bundle().apply {
                putInt(RESULT, (download?.progress?.status ?: GemmaDownloadStatus.IDLE).ordinal)
                putLong(DOWNLOADED_BYTES, download?.progress?.downloadedBytes ?: 0)
            }
            START -> Bundle().apply {
                putBoolean(RESULT, start(ctx, manager, download))
            }
            CANCEL -> Bundle().apply {
                putBoolean(RESULT, download == null || manager.remove(download.id) != 0)
            }
            else -> throw UnsupportedOperationException(method)
        }
    }

    private fun start(context: Context, manager: DownloadManager, previous: Download?): Boolean {
        if (previous != null) {
            if (previous.progress.status != GemmaDownloadStatus.FAILED) return true
            manager.remove(previous.id)
        }
        val file = context.getExternalFilesDir(null)?.let { File(it, DOWNLOAD_NAME) } ?: return false
        if (file.exists() && !file.delete()) return false
        manager.enqueue(
            DownloadManager.Request(Uri.parse(GemmaTransactionModel.DOWNLOAD_URL))
                .setTitle(DOWNLOAD_TITLE)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(context, null, DOWNLOAD_NAME),
        )
        return true
    }

    private data class Download(val id: Long, val progress: GemmaDownloadProgress)

    private fun current(manager: DownloadManager): Download? = manager.query(DownloadManager.Query())?.use { cursor ->
        val title = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
        val status = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
        val bytes = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
        val id = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
        while (cursor.moveToNext()) {
            if (cursor.getString(title) != DOWNLOAD_TITLE) continue
            val state = when (cursor.getInt(status)) {
                DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING -> GemmaDownloadStatus.ACTIVE
                DownloadManager.STATUS_PAUSED -> GemmaDownloadStatus.WAITING
                DownloadManager.STATUS_SUCCESSFUL -> GemmaDownloadStatus.COMPLETE
                else -> GemmaDownloadStatus.FAILED
            }
            return@use Download(cursor.getLong(id), GemmaDownloadProgress(state, cursor.getLong(bytes)))
        }
        null
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
