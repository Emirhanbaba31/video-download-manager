package com.vdm.mobile.engine

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.vdm.mobile.data.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class ExportedMedia(
    val contentUri: String,
    val displayName: String,
    val relativePath: String,
    val fileSizeBytes: Long,
    val extension: String
)

class MediaStoreExporter(private val context: Context) {

    fun availableSpaceBytes(dir: File = context.noBackupFilesDir): Long {
        return runCatching {
            val stat = StatFs(dir.absolutePath)
            stat.availableBytes
        }.getOrDefault(Long.MAX_VALUE)
    }

    fun hasEnoughSpace(estimatedBytes: Long = 150L * 1024L * 1024L): Boolean {
        val needed = (estimatedBytes * 2.2).toLong().coerceAtLeast(150L * 1024L * 1024L)
        return availableSpaceBytes() >= needed
    }

    suspend fun exportToPublicStorage(
        sourceFile: File,
        desiredTitle: String,
        mediaType: MediaType
    ): ExportedMedia = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw IOException("İndirilen dosya bulunamadı: ${sourceFile.name}")
        }
        val ext = sourceFile.extension.lowercase().ifBlank {
            if (mediaType == MediaType.AUDIO) "mp3" else "mp4"
        }
        val mime = mimeTypeFor(ext, mediaType)
        val safeBase = ProgressParser.sanitizeFileName(
            desiredTitle.ifBlank { sourceFile.nameWithoutExtension }
        )
        val displayName = "$safeBase.$ext"
        val fileSize = sourceFile.length()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportMediaStoreApi29Plus(sourceFile, displayName, ext, mime, mediaType, fileSize)
        } else {
            exportLegacyApi26To28(sourceFile, displayName, ext, mime, mediaType, fileSize)
        }
    }

    private fun exportMediaStoreApi29Plus(
        sourceFile: File,
        displayName: String,
        ext: String,
        mime: String,
        mediaType: MediaType,
        fileSize: Long
    ): ExportedMedia {
        val resolver = context.contentResolver
        val (collection, relativeDir) = when (mediaType) {
            MediaType.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                "${Environment.DIRECTORY_MOVIES}/VDM"
            MediaType.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                "${Environment.DIRECTORY_MUSIC}/VDM"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values)
            ?: throw IOException("MediaStore kaydı oluşturulamadı ($relativeDir)")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IOException("Çıktı akışı açılamadı: $uri")

            val commitValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, commitValues, null, null)

            return ExportedMedia(
                contentUri = uri.toString(),
                displayName = displayName,
                relativePath = "$relativeDir/$displayName",
                fileSizeBytes = fileSize,
                extension = ext
            )
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun exportLegacyApi26To28(
        sourceFile: File,
        displayName: String,
        ext: String,
        mime: String,
        mediaType: MediaType,
        fileSize: Long
    ): ExportedMedia {
        val baseDirName = if (mediaType == MediaType.VIDEO) {
            Environment.DIRECTORY_MOVIES
        } else {
            Environment.DIRECTORY_MUSIC
        }
        val targetDir = File(Environment.getExternalStoragePublicDirectory(baseDirName), "VDM")
        if (!targetDir.exists()) targetDir.mkdirs()

        var destFile = File(targetDir, displayName)
        var suffix = 1
        while (destFile.exists()) {
            val base = displayName.substringBeforeLast('.')
            destFile = File(targetDir, "${base}_$suffix.$ext")
            suffix++
        }

        sourceFile.inputStream().use { input ->
            destFile.outputStream().use { out ->
                input.copyTo(out, bufferSize = 64 * 1024)
            }
        }

        MediaScannerConnection.scanFile(
            context,
            arrayOf(destFile.absolutePath),
            arrayOf(mime),
            null
        )

        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile)
        }.getOrElse { Uri.fromFile(destFile) }

        return ExportedMedia(
            contentUri = uri.toString(),
            displayName = destFile.name,
            relativePath = "$baseDirName/VDM/${destFile.name}",
            fileSizeBytes = fileSize,
            extension = ext
        )
    }

    suspend fun deleteMedia(uriString: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                val f = File(uri.path ?: return@runCatching false)
                !f.exists() || f.delete()
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.onFailure {
            Log.w(TAG, "Failed to delete media $uriString: ${it.message}")
        }.getOrDefault(false)
    }

    suspend fun exists(uriString: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                File(uri.path ?: return@runCatching false).exists()
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }
        }.getOrDefault(false)
    }

    fun mimeTypeFor(ext: String, mediaType: MediaType): String {
        return when (ext.lowercase()) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "ts" -> "video/mp2t"
            "webm" -> if (mediaType == MediaType.AUDIO) "audio/webm" else "video/webm"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "opus", "ogg" -> "audio/ogg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            else -> if (mediaType == MediaType.AUDIO) "audio/*" else "video/*"
        }
    }

    companion object {
        private const val TAG = "MediaStoreExporter"
    }
}
