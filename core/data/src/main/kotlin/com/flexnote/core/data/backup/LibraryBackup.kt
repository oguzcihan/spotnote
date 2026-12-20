package com.flexnote.core.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.sqlite.db.SupportSQLiteDatabase
import com.flexnote.core.data.db.FLEXNOTE_SCHEMA_VERSION
import com.flexnote.core.data.saf.SafDocumentManager
import com.flexnote.core.domain.backup.BackupFormat
import com.flexnote.core.domain.backup.BackupManifest
import com.flexnote.core.domain.backup.BackupRejectedException
import com.flexnote.core.domain.backup.BackupSource
import com.flexnote.core.domain.backup.BackupValidator
import com.flexnote.core.domain.backup.SafetyBackups
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Writes and reads the single-ZIP library backup (see spec.md 3.15). Everything here blocks on file
 * I/O and streams in small buffers, so callers run it on `Dispatchers.IO`; PDFs can be ~100 MB.
 *
 * [database] is the live Room database, used only to take a consistent snapshot.
 */
class LibraryBackup(
    private val context: Context,
    private val database: () -> SupportSQLiteDatabase,
) {
    private val targets = BackupTargets(context)
    private val sources = SafDocumentManager(context)

    // --- Writing ---

    /**
     * Writes the archive to [output] and closes it. [onProgress] gets (done, total) steps.
     * A document whose PDF can no longer be read is kept with its annotations and listed in the manifest.
     */
    fun write(
        output: OutputStream,
        now: Long = System.currentTimeMillis(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): BackupManifest {
        val snapshot = File(targets.cacheDir, "backup-${UUID.randomUUID()}.db")
        try {
            snapshotDatabase(snapshot)
            val documents = readDocuments(snapshot)
            val strokeCount = countStrokes(snapshot)

            val files = BackupTargets.APP_DIRS.flatMap { dir ->
                File(targets.filesRoot, dir).walkTopDown().filter { it.isFile }.map { file ->
                    BackupFormat.FILES_PREFIX + file.relativeTo(targets.filesRoot).invariantSeparatorsPath to file
                }.toList()
            }
            val plain = targets.datastoreKeys.plus(targets.prefsKeys).mapNotNull { key ->
                targets.targetFor(key).takeIf { it.isFile }?.let { key to it }
            }
            val (copied, skipped) = classifySources(documents)
            val manifest = BackupManifest(
                createdAtEpochMs = now,
                appVersionName = packageInfo().versionName.orEmpty(),
                appVersionCode = packageInfo().longVersionCode,
                schemaVersion = FLEXNOTE_SCHEMA_VERSION,
                documentCount = documents.size,
                strokeCount = strokeCount,
                sources = copied.map { BackupSource(it.id, BackupFormat.sourceEntry(it.id)) },
                skippedDocuments = skipped.map { it.name },
            )

            val total = 1 + plain.size + files.size + copied.size
            var done = 0
            fun step() = onProgress(++done, total)

            ZipOutputStream(output).use { zip ->
                zip.setLevel(Deflater.BEST_SPEED) // PDFs and PNGs are compressed already
                zip.putText(BackupFormat.MANIFEST_ENTRY, manifest.toJson())
                zip.putFile(BackupFormat.DATABASE_ENTRY, snapshot).also { step() }
                for ((key, file) in plain) zip.putFile(key, file).also { step() }
                for ((entry, file) in files) zip.putFile(entry, file).also { step() }
                for (doc in copied) {
                    sources.openInputStream(Uri.parse(doc.uri)).use { zip.putStream(BackupFormat.sourceEntry(doc.id), it) }
                    step()
                }
            }
            return manifest
        } finally {
            snapshot.delete()
        }
    }

    /** Archives the current state into `filesDir/backups` before a restore replaces it; keeps the newest three. */
    fun writeSafetyBackup(now: Long = System.currentTimeMillis()): File {
        targets.backups.mkdirs()
        val file = File(targets.backups, SafetyBackups.fileName(now))
        val partial = File(targets.backups, file.name + ".part")
        try {
            partial.outputStream().buffered().use { write(it, now) }
            if (!partial.renameTo(file)) throw IOException("Could not store the safety backup")
        } finally {
            partial.delete()
        }
        pruneSafetyBackups()
        return file
    }

    fun pruneSafetyBackups() {
        val names = targets.backups.list().orEmpty().toList()
        SafetyBackups.namesToDelete(names).forEach { File(targets.backups, it).delete() }
    }

    private class DocumentRow(val id: String, val uri: String, val name: String)

    private fun snapshotDatabase(into: File) {
        val db = database()
        try {
            db.execSQL("VACUUM INTO '${into.path.replace("'", "''")}'")
        } catch (e: Exception) {
            // Older SQLite without VACUUM INTO: fold the WAL into the main file, then copy it.
            into.delete()
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            File(requireNotNull(db.path)).copyTo(into, overwrite = true)
        }
    }

    private fun readDocuments(snapshot: File): List<DocumentRow> = withReadableDb(snapshot) { db ->
        db.rawQuery("SELECT documentId, uriString, displayName FROM documents ORDER BY documentId", null).use { c ->
            buildList { while (c.moveToNext()) add(DocumentRow(c.getString(0), c.getString(1), c.getString(2))) }
        }
    }

    private fun countStrokes(snapshot: File): Int = withReadableDb(snapshot) { db ->
        db.rawQuery("SELECT COUNT(*) FROM page_strokes", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    private fun <T> withReadableDb(file: File, block: (SQLiteDatabase) -> T): T {
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    /**
     * Files already under the app's own directories travel with them. Every other document needs its PDF
     * copied, because a content URI permission does not survive a reinstall.
     */
    private fun classifySources(documents: List<DocumentRow>): Pair<List<DocumentRow>, List<DocumentRow>> {
        val copied = ArrayList<DocumentRow>()
        val skipped = ArrayList<DocumentRow>()
        for (doc in documents) {
            val uri = Uri.parse(doc.uri)
            if (uri.scheme == "file" && isInsideAppDirs(File(uri.path.orEmpty()))) continue
            if (isReadable(doc.uri)) copied += doc else skipped += doc
        }
        return copied to skipped
    }

    private fun isReadable(uri: String): Boolean =
        runCatching { sources.openInputStream(Uri.parse(uri)).use { it.read() >= -1 } }.getOrDefault(false)

    private fun isInsideAppDirs(file: File): Boolean {
        val path = file.canonicalPath
        return BackupTargets.APP_DIRS.any { path.startsWith(File(targets.filesRoot, it).canonicalPath + File.separator) }
    }

    private fun packageInfo() = context.packageManager.getPackageInfo(context.packageName, 0)

    private fun ZipOutputStream.putText(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun ZipOutputStream.putFile(name: String, file: File) {
        file.inputStream().use { putStream(name, it) }
    }

    private fun ZipOutputStream.putStream(name: String, input: InputStream) {
        putNextEntry(ZipEntry(name))
        input.copyTo(this, BUFFER_SIZE)
        closeEntry()
    }

    // --- Reading ---

    /** Copies a picked archive into the cache: a ZIP needs random access, a SAF stream does not give it. */
    fun copyToCache(input: InputStream): File {
        val file = File(targets.cacheDir, "restore-import.zip")
        file.outputStream().use { input.copyTo(it, BUFFER_SIZE) }
        return file
    }

    /** Checks [archive] without changing anything. @throws BackupRejectedException with a readable reason. */
    fun inspect(archive: File): BackupManifest {
        val zip = openZip(archive)
        zip.use {
            val names = it.entries().asSequence().map(ZipEntry::getName).toList()
            val manifestEntry = it.getEntry(BackupFormat.MANIFEST_ENTRY)
                ?: throw BackupRejectedException("This file is not a FlexNote backup.")
            val manifest = BackupManifest.parse(it.getInputStream(manifestEntry).use { s -> s.readBytes().toString(Charsets.UTF_8) })
            BackupValidator.validate(manifest, FLEXNOTE_SCHEMA_VERSION, names)
            return manifest
        }
    }

    /**
     * Extracts a validated archive into the staging directory and marks it ready. Nothing live is touched;
     * [RestoreApplier] moves it into place on the next process start.
     */
    fun stage(archive: File, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }) {
        val manifest = inspect(archive)
        val copiedIds = HashSet<String>()
        targets.staging.deleteRecursively()
        targets.rollback.deleteRecursively()
        try {
            openZip(archive).use { zip ->
                val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
                checkFreeSpace(entries)
                var done = 0
                for (entry in entries) {
                    val key = targets.keyForEntry(entry.name) ?: continue
                    extract(zip, entry, File(targets.staging, key))
                    onProgress(++done, entries.size)
                }
                // On the same device the original PDF usually still opens: keep using it instead of a copy.
                val originals = readDocuments(File(targets.staging, BackupFormat.DATABASE_ENTRY)).associate { it.id to it.uri }
                for (source in manifest.sources) {
                    if (originals[source.documentId]?.let(::isReadable) == true) continue
                    val entry = requireNotNull(zip.getEntry(source.entry))
                    extract(zip, entry, File(targets.staging, documentKey(source.documentId)))
                    copiedIds += source.documentId
                }
            }
            verifyAndRelocate(File(targets.staging, BackupFormat.DATABASE_ENTRY), copiedIds)
            val missing = targets.allKeys.filter { !File(targets.staging, it).exists() }
            val ready = File(targets.staging, "READY.tmp")
            ready.writeText(missing.joinToString("\n"))
            if (!ready.renameTo(File(targets.staging, "READY"))) throw IOException("Could not finish staging")
        } catch (e: Exception) {
            targets.staging.deleteRecursively()
            throw e
        }
    }

    fun discardStaging() {
        targets.staging.deleteRecursively()
    }

    /** Where a copied PDF is staged, relative to the archive root; its live path is `filesDir/documents/<name>`. */
    private fun documentKey(documentId: String) =
        "${BackupFormat.FILES_PREFIX}documents/" + BackupFormat.sourceEntry(documentId).removePrefix(BackupFormat.SOURCES_PREFIX)

    private fun openZip(archive: File): ZipFile = try {
        ZipFile(archive)
    } catch (e: IOException) {
        throw BackupRejectedException("This file is not a FlexNote backup (not a readable ZIP).")
    }

    private fun checkFreeSpace(entries: List<ZipEntry>) {
        val needed = entries.sumOf { it.size.coerceAtLeast(0) }
        // 0 also means "unknown" on some file systems; a really full disk then fails safely while extracting.
        val free = targets.filesRoot.usableSpace
        if (free > 0 && free < needed + FREE_SPACE_MARGIN) {
            throw BackupRejectedException("Not enough free storage to restore this backup.")
        }
    }

    private fun extract(zip: ZipFile, entry: ZipEntry, destination: File) {
        // Names were validated, but the resolved path is the last line of defence against zip slip.
        val root = targets.staging.canonicalPath + File.separator
        if (!destination.canonicalPath.startsWith(root)) throw BackupRejectedException("The backup contains an unsafe file name and was not restored.")
        destination.parentFile?.mkdirs()
        zip.getInputStream(entry).use { input -> destination.outputStream().use { input.copyTo(it, BUFFER_SIZE) } }
    }

    /**
     * Opens the staged database once: refuses a corrupt or newer one, points copied PDFs at their new files
     * and re-bases absolute app paths (another user profile has another data directory).
     */
    private fun verifyAndRelocate(staged: File, copiedIds: Set<String>) {
        val db = try {
            SQLiteDatabase.openDatabase(staged.path, null, SQLiteDatabase.OPEN_READWRITE)
        } catch (e: Exception) {
            throw BackupRejectedException("The library database inside the backup is damaged.")
        }
        try {
            db.rawQuery("PRAGMA quick_check", null).use { c ->
                if (!c.moveToFirst() || c.getString(0) != "ok") throw BackupRejectedException("The library database inside the backup is damaged.")
            }
            if (db.version > FLEXNOTE_SCHEMA_VERSION) {
                throw BackupRejectedException("This backup comes from a newer FlexNote. Update FlexNote to restore it.")
            }
            db.beginTransaction()
            try {
                val copied = copiedIds.associateWith { File(targets.filesRoot, documentKey(it).removePrefix(BackupFormat.FILES_PREFIX)) }
                for ((id, file) in copied) {
                    db.execSQL("UPDATE documents SET uriString = ? WHERE documentId = ?", arrayOf(Uri.fromFile(file).toString(), id))
                }
                relocate(db, "documents", "documentId", "uriString", asUri = true, skipIds = copied.keys)
                relocate(db, "note_blocks", "blockId", "snapshotPath", asUri = false, skipIds = emptySet())
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
    }

    private fun relocate(db: SQLiteDatabase, table: String, idColumn: String, column: String, asUri: Boolean, skipIds: Set<String>) {
        val updates = ArrayList<Pair<String, String>>()
        db.rawQuery("SELECT $idColumn, $column FROM $table WHERE $column IS NOT NULL", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                if (id in skipIds) continue
                val raw = c.getString(1)
                val path = if (asUri) Uri.parse(raw).takeIf { it.scheme == "file" }?.path else raw
                val match = path?.let { APP_PATH.matchEntire(it) } ?: continue
                val moved = File(targets.filesRoot, match.groupValues[1] + "/" + match.groupValues[2])
                val value = if (asUri) Uri.fromFile(moved).toString() else moved.path
                if (value != raw) updates += id to value
            }
        }
        for ((id, value) in updates) db.execSQL("UPDATE $table SET $column = ? WHERE $idColumn = ?", arrayOf(value, id))
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        const val FREE_SPACE_MARGIN = 64L * 1024 * 1024
        val APP_PATH = Regex("^.*/files/(excerpts|notebooks|samples|documents|covers)/(.+)$")
    }
}
