package com.spotnote.core.domain.backup

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Thrown for an archive that must not be restored. The message is shown to the user as is. */
class BackupRejectedException(message: String) : Exception(message)

/** Names and limits of the backup archive, shared by writer, reader and tests. */
object BackupFormat {
    const val FORMAT_ID = "spotnote-backup"
    const val FORMAT_VERSION = 1
    const val MANIFEST_ENTRY = "manifest.json"
    const val DATABASE_ENTRY = "db/spotnote.db"
    const val DATASTORE_PREFIX = "datastore/"
    const val PREFS_PREFIX = "prefs/"
    const val FILES_PREFIX = "files/"
    const val SOURCES_PREFIX = "sources/"

    /** `sources/<id>.pdf`; ids are hashes or UUIDs, anything else is flattened so it cannot form a path. */
    fun sourceEntry(documentId: String): String =
        SOURCES_PREFIX + documentId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".pdf"

    /** `Spotnote-backup-2026-12-19.zip` */
    fun defaultFileName(epochMs: Long): String =
        "Spotnote-backup-" + DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.systemDefault()).format(Instant.ofEpochMilli(epochMs)) + ".zip"
}

/** A document whose PDF was copied into the archive. */
data class BackupSource(val documentId: String, val entry: String)

data class BackupManifest(
    val format: String = BackupFormat.FORMAT_ID,
    val formatVersion: Int = BackupFormat.FORMAT_VERSION,
    val createdAtEpochMs: Long,
    val appVersionName: String,
    val appVersionCode: Long,
    val schemaVersion: Int,
    val documentCount: Int,
    val strokeCount: Int,
    /** Documents whose PDF is inside the archive, so it opens after a reinstall. */
    val sources: List<BackupSource> = emptyList(),
    /** Names of documents whose PDF could not be read (permission lost); only their annotations are kept. */
    val skippedDocuments: List<String> = emptyList(),
) {
    fun toJson(): String = buildString {
        append("{\n")
        append("  \"format\": ${MiniJson.quote(format)},\n")
        append("  \"formatVersion\": $formatVersion,\n")
        append("  \"createdAtEpochMs\": $createdAtEpochMs,\n")
        append("  \"appVersionName\": ${MiniJson.quote(appVersionName)},\n")
        append("  \"appVersionCode\": $appVersionCode,\n")
        append("  \"schemaVersion\": $schemaVersion,\n")
        append("  \"documentCount\": $documentCount,\n")
        append("  \"strokeCount\": $strokeCount,\n")
        append("  \"sources\": [")
        append(
            sources.joinToString(",") {
                "\n    {\"documentId\": ${MiniJson.quote(it.documentId)}, \"entry\": ${MiniJson.quote(it.entry)}}"
            },
        )
        append(if (sources.isEmpty()) "],\n" else "\n  ],\n")
        append("  \"skippedDocuments\": [${skippedDocuments.joinToString(", ") { MiniJson.quote(it) }}]\n")
        append("}\n")
    }

    companion object {
        /** @throws BackupRejectedException when [json] is not a Spotnote manifest at all. */
        fun parse(json: String): BackupManifest {
            val root = try {
                MiniJson.parse(json) as? Map<*, *>
            } catch (e: IllegalArgumentException) {
                null
            } ?: throw BackupRejectedException("This file is not a Spotnote backup (unreadable manifest).")
            val format = root["format"] as? String
            if (format != BackupFormat.FORMAT_ID) {
                throw BackupRejectedException("This file is not a Spotnote backup.")
            }
            fun long(key: String) = (root[key] as? Number)?.toLong()
                ?: throw BackupRejectedException("The backup manifest is incomplete ($key).")
            val sources = (root["sources"] as? List<*>).orEmpty().map { item ->
                val map = item as? Map<*, *> ?: throw BackupRejectedException("The backup manifest is damaged (sources).")
                BackupSource(
                    documentId = map["documentId"] as? String ?: throw BackupRejectedException("The backup manifest is damaged (sources)."),
                    entry = map["entry"] as? String ?: throw BackupRejectedException("The backup manifest is damaged (sources)."),
                )
            }
            return BackupManifest(
                format = format,
                formatVersion = long("formatVersion").toInt(),
                createdAtEpochMs = long("createdAtEpochMs"),
                appVersionName = root["appVersionName"] as? String ?: "",
                appVersionCode = long("appVersionCode"),
                schemaVersion = long("schemaVersion").toInt(),
                documentCount = long("documentCount").toInt(),
                strokeCount = long("strokeCount").toInt(),
                sources = sources,
                skippedDocuments = (root["skippedDocuments"] as? List<*>).orEmpty().filterIsInstance<String>(),
            )
        }
    }
}

/** Decides whether this app can restore an archive, before anything is touched. */
object BackupValidator {

    /** @throws BackupRejectedException with a user-facing reason. */
    fun validate(manifest: BackupManifest, supportedSchemaVersion: Int, entryNames: Collection<String>) {
        if (manifest.formatVersion < 1 || manifest.formatVersion > BackupFormat.FORMAT_VERSION) {
            throw BackupRejectedException(
                "This backup uses a newer format (version ${manifest.formatVersion}). Update Spotnote to restore it.",
            )
        }
        if (manifest.schemaVersion > supportedSchemaVersion) {
            throw BackupRejectedException(
                "This backup comes from a newer Spotnote (database version ${manifest.schemaVersion}). Update Spotnote to restore it.",
            )
        }
        entryNames.firstOrNull { !BackupEntryNames.isSafe(it) }?.let {
            throw BackupRejectedException("The backup contains an unsafe file name and was not restored.")
        }
        if (BackupFormat.DATABASE_ENTRY !in entryNames) {
            throw BackupRejectedException("The backup has no library database.")
        }
        for (source in manifest.sources) {
            if (!BackupEntryNames.isSafe(source.entry) || source.entry !in entryNames) {
                throw BackupRejectedException("The backup is incomplete: a PDF listed in it is missing.")
            }
        }
    }
}

object BackupEntryNames {
    private const val MAX_LENGTH = 512

    /** False for absolute paths, `..` or empty segments, backslashes, drive letters and control characters. */
    fun isSafe(name: String): Boolean {
        if (name.isEmpty() || name.length > MAX_LENGTH) return false
        if (name.startsWith("/") || '\\' in name || ':' in name) return false
        if (name.any { it < ' ' }) return false
        val segments = name.removeSuffix("/").split('/')
        return segments.none { it.isEmpty() || it == "." || it == ".." }
    }
}

/** Keeps the automatic "before restore" archives from filling the tablet. */
object SafetyBackups {
    const val KEEP = 3
    private const val PREFIX = "before-restore-"
    private const val SUFFIX = ".zip"
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC)

    fun fileName(epochMs: Long): String = PREFIX + STAMP.format(Instant.ofEpochMilli(epochMs)) + SUFFIX

    fun isSafetyBackup(name: String) = name.startsWith(PREFIX) && name.endsWith(SUFFIX)

    /** Names to delete so that only the newest [keep] safety backups remain; other names are never listed. */
    fun namesToDelete(names: Collection<String>, keep: Int = KEEP): List<String> =
        names.filter(::isSafetyBackup).sortedDescending().drop(keep)
}
