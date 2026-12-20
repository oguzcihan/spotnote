package com.flexnote.core.data.backup

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * Moves a staged restore into place. Runs at the very start of `Application.onCreate`, before Room,
 * DataStore or SharedPreferences touch their files, so nothing replaces a database that is open.
 *
 * Each replaced path is first moved to the rollback directory, then the staged copy is renamed in.
 * On failure everything moved so far goes back. A crash half way is resumed by the next start: the
 * marker file stays until every item is done, and finished items no longer exist in staging.
 */
object RestoreApplier {

    private const val READY = "READY"

    /** @return true when a staged restore was applied. A failure is reported through [consumeResult]. */
    fun applyIfStaged(context: Context): Boolean {
        val targets = BackupTargets(context)
        val ready = File(targets.staging, READY)
        if (!ready.isFile) {
            // Staging that never became ready is an interrupted extraction: nothing was replaced.
            if (targets.staging.exists()) targets.staging.deleteRecursively()
            return false
        }
        val clearOnly = ready.readLines().filter { it.isNotBlank() }
        return try {
            applyItems(targets, clearOnly)
            ready.delete()
            targets.rollback.deleteRecursively()
            targets.staging.deleteRecursively()
            targets.resultFile.writeText("OK")
            true
        } catch (e: Exception) {
            targets.resultFile.writeText("FAILED: ${e.message ?: e.javaClass.simpleName}")
            ready.delete()
            targets.staging.deleteRecursively()
            false
        }
    }

    /** One-shot message about the last restore for the UI, or null. */
    fun consumeResult(context: Context): String? {
        val file = BackupTargets(context).resultFile
        if (!file.isFile) return null
        val text = file.readText()
        file.delete()
        return if (text == "OK") {
            "Library restored from backup"
        } else {
            "Restore failed, your previous library was kept (${text.removePrefix("FAILED: ")})"
        }
    }

    private fun applyItems(targets: BackupTargets, clearOnly: List<String>) {
        val staged = targets.allKeys.filter { File(targets.staging, it).exists() }
        val moved = ArrayList<Pair<String, Boolean>>() // key, whether the staged copy is now in place
        try {
            for (key in staged + clearOnly) {
                val target = targets.targetFor(key)
                val saved = File(targets.rollback, key)
                if (target.exists()) {
                    saved.parentFile?.mkdirs()
                    move(target, saved)
                    moved += key to false
                }
                val source = File(targets.staging, key)
                if (source.exists()) {
                    target.parentFile?.mkdirs()
                    move(source, target)
                    moved += key to true
                }
            }
        } catch (e: Exception) {
            undo(targets, moved)
            throw e
        }
    }

    private fun undo(targets: BackupTargets, moved: List<Pair<String, Boolean>>) {
        for ((key, stagedInPlace) in moved.asReversed()) {
            val target = targets.targetFor(key)
            if (stagedInPlace) {
                target.deleteRecursively()
            } else {
                val saved = File(targets.rollback, key)
                if (saved.exists()) move(saved, target)
            }
        }
    }

    private fun move(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Could not move ${from.name}")
    }
}
