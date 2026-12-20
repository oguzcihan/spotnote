package com.spotnote.core.data.saf

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Offline-first Storage Access Framework (SAF) URI helper.
 * Supports both persistable `content://` grants and app-private `file://` sample documents.
 */
class SafDocumentManager(private val context: Context) {

    fun takePersistableReadPermission(uri: Uri) {
        if (uri.scheme != "content") return
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    fun resolveDisplayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return File(uri.path ?: "document.pdf").name
        }
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) {
                    val name = cursor.getString(index)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "document.pdf"
    }

    /** Size in bytes from metadata only (never reads content); null when the provider does not report it. */
    fun querySizeBytes(uri: Uri): Long? {
        if (uri.scheme == "file") {
            val file = File(uri.path ?: return null)
            return if (file.isFile) file.length() else null
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index < 0 || cursor.isNull(index)) null else cursor.getLong(index).takeIf { it >= 0 }
            }
        }.getOrNull()
    }

    fun openReadOnlyFileDescriptor(uri: Uri): ParcelFileDescriptor {
        return when (uri.scheme) {
            "file" -> ParcelFileDescriptor.open(File(requireNotNull(uri.path)), ParcelFileDescriptor.MODE_READ_ONLY)
            else -> requireNotNull(context.contentResolver.openFileDescriptor(uri, "r")) {
                "Unable to open read-only ParcelFileDescriptor for $uri"
            }
        }
    }

    fun openInputStream(uri: Uri): InputStream {
        return when (uri.scheme) {
            "file" -> File(requireNotNull(uri.path)).inputStream()
            else -> requireNotNull(context.contentResolver.openInputStream(uri)) {
                "Unable to open InputStream for $uri"
            }
        }
    }

    fun openOutputStream(uri: Uri): OutputStream {
        return when (uri.scheme) {
            "file" -> File(requireNotNull(uri.path)).outputStream()
            else -> requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) {
                "Unable to open OutputStream for $uri"
            }
        }
    }

    /** Removes a half-written destination file; best effort, providers may refuse. */
    fun deleteQuietly(uri: Uri) {
        runCatching {
            if (uri.scheme == "file") File(requireNotNull(uri.path)).delete() else DocumentsContract.deleteDocument(context.contentResolver, uri)
        }
    }

    /** Generates a deterministic local document ID from the URI string. */
    fun deriveDocumentId(uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
