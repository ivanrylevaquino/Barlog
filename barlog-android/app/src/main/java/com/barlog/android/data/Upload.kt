package com.barlog.android.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.IOException

object VideoUploader {
    private const val MAX_BYTES = 100L * 1024L * 1024L
    private val ALLOWED_TYPES = setOf("video/mp4", "video/quicktime", "video/webm")

    suspend fun uploadForSet(
        context: Context,
        api: BarLogApi,
        setId: Long,
        uri: Uri,
        onStage: (String) -> Unit = {}
    ): VideoDto = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var fileName = "workout_${System.currentTimeMillis()}.mp4"
        var sizeBytes = -1L

        resolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
            }
        }

        if (sizeBytes <= 0L) {
            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length > 0) sizeBytes = afd.length
            }
        }

        if (sizeBytes <= 0L) throw ApiException("Selected video is empty.")
        if (sizeBytes > MAX_BYTES) throw ApiException("Video must be 100 MB or smaller.")

        val rawMime = resolver.getType(uri) ?: guessMime(fileName)
        val contentType = if (rawMime in ALLOWED_TYPES) rawMime else "video/mp4"

        val durationSeconds = extractDurationSeconds(context, uri)

        onStage("Preparing upload...")
        val presigned = api.getUploadUrl(
            setId,
            UploadUrlRequest(
                fileName = fileName,
                contentType = contentType,
                sizeBytes = sizeBytes
            )
        )

        onStage("Uploading video...")
        val body = object : RequestBody() {
            override fun contentType() = contentType.toMediaTypeOrNull()
            override fun contentLength(): Long = sizeBytes
            override fun writeTo(sink: BufferedSink) {
                resolver.openInputStream(uri)?.use { input ->
                    sink.writeAll(input.source())
                } ?: throw IOException("Could not read selected video.")
            }
        }

        val putBuilder = Request.Builder()
            .url(presigned.uploadUrl)
            .put(body)

        presigned.headers.forEach { (k, v) ->
            putBuilder.header(k, v)
        }

        val putResponse = try {
            api.client.newCall(putBuilder.build()).execute()
        } catch (e: IOException) {
            throw ApiException("Upload failed: could not reach video storage.")
        }

        putResponse.use { resp ->
            if (!resp.isSuccessful) {
                throw ApiException("Video storage rejected upload (HTTP ${resp.code}).", resp.code)
            }
        }

        onStage("Confirming...")
        api.confirmVideo(
            setId,
            ConfirmVideoRequest(
                key = presigned.key,
                fileName = fileName,
                durationSeconds = durationSeconds
            )
        )
    }

    private fun guessMime(fileName: String): String = when {
        fileName.endsWith(".mov", ignoreCase = true) -> "video/quicktime"
        fileName.endsWith(".webm", ignoreCase = true) -> "video/webm"
        else -> "video/mp4"
    }

    private fun extractDurationSeconds(context: Context, uri: Uri): Int? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ms?.let { (it / 1000L).toInt().coerceAtLeast(1) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
