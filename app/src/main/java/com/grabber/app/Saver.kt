package com.grabber.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File

object Saver {

    fun mimeOf(ext: String, audio: Boolean): String = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "opus", "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        else -> if (audio) "audio/mpeg" else "video/mp4"
    }

    fun usbReady(ctx: Context, treeUri: String): Boolean = try {
        val perm = ctx.contentResolver.persistedUriPermissions
            .any { it.uri.toString() == treeUri && it.isWritePermission }
        val d = DocumentFile.fromTreeUri(ctx, Uri.parse(treeUri))
        perm && d != null && d.exists() && d.canWrite()
    } catch (e: Exception) {
        false
    }

    fun save(ctx: Context, file: File, audio: Boolean, toUsb: Boolean, treeUri: String?): Uri {
        val mime = mimeOf(file.extension, audio)
        return if (toUsb) saveToTree(ctx, file, mime, treeUri) else saveToPhone(ctx, file, audio, mime)
    }

    private fun saveToTree(ctx: Context, file: File, mime: String, treeUri: String?): Uri {
        if (treeUri == null || !usbReady(ctx, treeUri)) {
            throw IllegalStateException("Флешка не найдена или нет доступа. Вставь её и выбери папку заново")
        }
        val tree = DocumentFile.fromTreeUri(ctx, Uri.parse(treeUri))
            ?: throw IllegalStateException("Папка на флешке недоступна")
        val doc = tree.createFile(mime, file.name)
            ?: throw IllegalStateException("Не удалось создать файл на флешке")
        if (doc.name != file.name) {
            try { doc.renameTo(file.name) } catch (_: Exception) {}
        }
        ctx.contentResolver.openOutputStream(doc.uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
        } ?: throw IllegalStateException("Не удалось записать на флешку")
        return doc.uri
    }

    private fun saveToPhone(ctx: Context, file: File, audio: Boolean, mime: String): Uri {
        val collection = if (audio)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val folder = (if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/Grabber"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Не удалось создать файл в памяти телефона")
        resolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
        } ?: throw IllegalStateException("Не удалось записать файл")
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }
}
