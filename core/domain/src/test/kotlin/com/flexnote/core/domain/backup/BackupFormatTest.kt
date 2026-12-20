package com.flexnote.core.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupFormatTest {

    private val manifest = BackupManifest(
        createdAtEpochMs = 1_766_000_000_000L,
        appVersionName = "0.1.0-mvp",
        appVersionCode = 1,
        schemaVersion = 3,
        documentCount = 2,
        strokeCount = 41,
        sources = listOf(BackupSource("abc123", "sources/abc123.pdf")),
        skippedDocuments = listOf("Gone \"quoted\".pdf"),
    )
    private val entries = listOf("manifest.json", BackupFormat.DATABASE_ENTRY, "sources/abc123.pdf")

    @Test
    fun manifestSurvivesAJsonRoundTrip() {
        assertEquals(manifest, BackupManifest.parse(manifest.toJson()))
    }

    @Test
    fun foreignJsonAndGarbageAreRejected() {
        for (text in listOf("not json", "[]", "{}", "{\"format\": \"other\"}", "{\"format\":\"flexnote-backup\"}")) {
            assertRejected { BackupManifest.parse(text) }
        }
    }

    @Test
    fun newerFormatOrSchemaIsRejectedButOlderPasses() {
        BackupValidator.validate(manifest, supportedSchemaVersion = 3, entryNames = entries)
        BackupValidator.validate(manifest.copy(schemaVersion = 1), supportedSchemaVersion = 3, entryNames = entries)
        assertRejected { BackupValidator.validate(manifest.copy(formatVersion = 2), 3, entries) }
        assertRejected { BackupValidator.validate(manifest.copy(schemaVersion = 4), 3, entries) }
    }

    @Test
    fun missingDatabaseOrListedPdfIsRejected() {
        assertRejected { BackupValidator.validate(manifest, 3, listOf("manifest.json", "sources/abc123.pdf")) }
        assertRejected { BackupValidator.validate(manifest, 3, listOf("manifest.json", BackupFormat.DATABASE_ENTRY)) }
    }

    @Test
    fun unsafeEntryNamesAreRejected() {
        for (bad in listOf("../evil", "files/../../evil", "/abs", "a//b", "a\\b", "C:/x", "files/./x", "", "a\u0000b")) {
            assertFalse(bad, BackupEntryNames.isSafe(bad))
            assertRejected { BackupValidator.validate(manifest, 3, entries + bad) }
        }
        for (good in listOf("files/excerpts/a.png", "files/excerpts/", "db/flexnote.db", "sources/ab-1_2.pdf")) {
            assertTrue(good, BackupEntryNames.isSafe(good))
        }
    }

    @Test
    fun sourceEntryNeverContainsAPath() {
        assertEquals("sources/a_b_c.pdf", BackupFormat.sourceEntry("a/b\\c"))
        assertTrue(BackupEntryNames.isSafe(BackupFormat.sourceEntry("../../x")))
    }

    @Test
    fun onlyTheNewestThreeSafetyBackupsStay() {
        val names = (1..5).map { SafetyBackups.fileName(1_700_000_000_000L + it * 1000) }
        val deleted = SafetyBackups.namesToDelete(names + "notes.zip")
        assertEquals(names.take(2).toSet(), deleted.toSet())
        assertTrue(SafetyBackups.namesToDelete(names.take(3)).isEmpty())
    }

    private fun assertRejected(block: () -> Unit) {
        try {
            block()
            fail("Expected BackupRejectedException")
        } catch (_: BackupRejectedException) {
        }
    }
}
