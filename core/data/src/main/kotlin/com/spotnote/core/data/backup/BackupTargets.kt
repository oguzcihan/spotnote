package com.spotnote.core.data.backup

import android.content.Context
import com.spotnote.core.data.db.SpotnoteDatabase
import com.spotnote.core.domain.backup.BackupFormat
import java.io.File

/**
 * Every place the app keeps user data, addressed by an archive key such as `db/spotnote.db`. The same
 * key names the file in the archive, in the restore staging directory and in the rollback directory.
 */
internal class BackupTargets(context: Context) {
    private val filesDir: File = context.filesDir
    private val dataDir: File = context.dataDir
    private val dbFile: File = context.getDatabasePath(SpotnoteDatabase.DATABASE_NAME)

    /** Not part of any archive; kept outside every replaced path. */
    val staging = File(filesDir, "restore-staging")
    val rollback = File(filesDir, "restore-rollback")
    val backups = File(filesDir, "backups")
    val resultFile = File(filesDir, "restore-result.txt")
    val cacheDir: File = context.cacheDir
    val filesRoot: File get() = filesDir

    /** Room's database and the side files SQLite may leave next to it. A stale `-wal` would corrupt a restored db. */
    val databaseKeys = listOf("", "-wal", "-shm", "-journal").map { BackupFormat.DATABASE_ENTRY + it }

    val datastoreKeys = DATASTORE_NAMES.map { "${BackupFormat.DATASTORE_PREFIX}$it.preferences_pb" }
    val prefsKeys = PREFS_NAMES.map { "${BackupFormat.PREFS_PREFIX}$it.xml" }
    val appDirKeys = APP_DIRS.map { BackupFormat.FILES_PREFIX + it }

    val allKeys: List<String> = databaseKeys + datastoreKeys + prefsKeys + appDirKeys

    fun targetFor(key: String): File = when {
        key.startsWith("db/") -> File(requireNotNull(dbFile.parentFile), key.removePrefix("db/spotnote.db").let { dbFile.name + it })
        key.startsWith(BackupFormat.DATASTORE_PREFIX) -> File(filesDir, "datastore/" + key.removePrefix(BackupFormat.DATASTORE_PREFIX))
        key.startsWith(BackupFormat.PREFS_PREFIX) -> File(dataDir, "shared_prefs/" + key.removePrefix(BackupFormat.PREFS_PREFIX))
        key.startsWith(BackupFormat.FILES_PREFIX) -> File(filesDir, key.removePrefix(BackupFormat.FILES_PREFIX))
        else -> throw IllegalArgumentException("Unknown backup key $key")
    }

    /** The key an archive entry is extracted to, or null for entries this version does not know. */
    fun keyForEntry(entry: String): String? = when {
        entry == BackupFormat.DATABASE_ENTRY -> entry
        entry in datastoreKeys || entry in prefsKeys -> entry
        entry.startsWith(BackupFormat.FILES_PREFIX) && entry.removePrefix(BackupFormat.FILES_PREFIX).substringBefore('/') in APP_DIRS -> entry
        else -> null
    }

    companion object {
        val DATASTORE_NAMES = listOf("tool_preferences", "stylus_preferences")
        val PREFS_NAMES = listOf("appearance")

        /** App-owned directories under `filesDir`; `documents` holds PDFs copied in by a restore. */
        val APP_DIRS = listOf("excerpts", "notebooks", "covers", "samples", "documents")
    }
}
