package com.liquidglass.keyboard

import android.content.SharedPreferences
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * JVM integration tests for production clipboard image cleanup/deletion
 * orchestration ([ClipboardImagePersistence.cleanupExpired] and
 * [ClipboardImagePersistence.deleteImage]) using real temporary files and an
 * in-memory [SharedPreferences] implementation. Android's real
 * SharedPreferences/disk commit path and UI remain device/instrumentation
 * concerns.
 */
class ClipboardImageCleanupTest {
    private val hour = ClipboardRetentionPolicy.MILLIS_PER_HOUR

    private lateinit var root: File
    private lateinit var directory: File
    private lateinit var prefs: FakeSharedPreferences

    private val pngBytes: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAbElEQVR4Xg3JQQEAMAgDMZzgBCf1cQ+c1Emd4GbLN1VFF1Oo2MJFiiuqmm6mUbONmzTXP4YeZtCwg4cMNz9EixESKywiTj+WXmbRsouXLLc/TJsxMmtsYs4/QocJChscEi4/jj7m0LGHjxx3PHVMVEEmSd0YAAAAAElFTkSuQmCC"
    )

    @Before
    fun setUp() {
        root = Files.createTempDirectory("mozera-clipboard-cleanup-test").toFile()
        directory = File(root, "clipboard-images").apply { mkdirs() }
        prefs = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun createImage(name: String, modifiedMs: Long, bytes: ByteArray = pngBytes): File {
        val file = File(directory, name).apply { writeBytes(bytes) }
        assertTrue("Could not set mtime for $name", file.setLastModified(modifiedMs))
        assertEquals(modifiedMs, file.lastModified())
        return file
    }

    private fun expectedKey(file: File): String {
        val bytes = file.readBytes()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        return "${bytes.size}:$sha"
    }

    private fun storedSet(
        key: String,
        source: FakeSharedPreferences = prefs
    ): Set<String> =
        source.getStringSet(key, mutableSetOf()).orEmpty().toSet()

    private fun migrations(
        source: FakeSharedPreferences = prefs
    ): Map<String, Long> =
        ClipboardImagePersistence.parseTimestampMigrations(
            source.getStringSet(ClipboardImagePersistence.KEY_TIMESTAMP_MIGRATIONS, mutableSetOf<String>())
        )

    private fun failingWriter(file: File, timestampMs: Long): Boolean = false

    private fun reloadPrefs(): FakeSharedPreferences = FakeSharedPreferences().also {
        it.values.putAll(prefs.values)
    }

    private fun cleanup(
        nowMs: Long,
        durationHours: Int,
        protectedNames: Set<String> = emptySet(),
        timestampWriter: (File, Long) -> Boolean = { file, timestampMs ->
            file.setLastModified(timestampMs)
        },
        targetPrefs: FakeSharedPreferences = prefs
    ): ClipboardImagePersistence.CleanupOutcome =
        ClipboardImagePersistence.cleanupExpired(
            targetPrefs,
            directory,
            nowMs,
            durationHours,
            protectedNames,
            timestampWriter
        )

    @Test
    fun validImageIsKeptAndCleanupDoesNotRewritePreferences() {
        val now = 10_000 * hour
        val valid = createImage("valid.png", now - 10 * hour)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(valid.name)
        prefs.values[ClipboardImagePersistence.KEY_PINNED] = setOf(valid.name)

        val outcome = cleanup(now, 168)

        assertFalse(outcome.changed)
        assertTrue(outcome.removedImages.isEmpty())
        assertTrue(valid.exists())
        assertEquals(0, prefs.commitCount)
        assertEquals(setOf(valid.name), storedSet(ClipboardImagePersistence.KEY_IMAGES))

        // A second pass still performs no write.
        val second = cleanup(now, 168)
        assertFalse(second.changed)
        assertEquals(0, prefs.commitCount)
    }

    @Test
    fun expiredImageIsRemovedFromAllPreferencesAndDisk() {
        val now = 10_000 * hour
        val expired = createImage("expired.png", now - 200 * hour)
        val valid = createImage("valid.png", now - 1 * hour, pngBytes + byteArrayOf(0))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(expired.name, valid.name)
        prefs.values[ClipboardImagePersistence.KEY_PINNED] = setOf(expired.name)
        prefs.values[ClipboardImagePersistence.KEY_BINDINGS] = setOf(
            "${expired.name}|${expectedKey(expired)}",
            "${valid.name}|${expectedKey(valid)}"
        )
        prefs.values[ClipboardImagePersistence.KEY_HASHES] = setOf(expectedKey(expired), expectedKey(valid))
        prefs.values[ClipboardImagePersistence.KEY_LAST_URI] = "content://media/external/images/1"

        val outcome = cleanup(now, 168)

        assertEquals(setOf(expired.name), outcome.removedImages)
        assertTrue(outcome.changed)
        assertFalse(expired.exists())
        assertTrue(valid.exists())
        assertEquals(1, prefs.commitCount)
        val images = storedSet(ClipboardImagePersistence.KEY_IMAGES)
        assertEquals(setOf(valid.name), images)
        val pinned = storedSet(ClipboardImagePersistence.KEY_PINNED)
        assertEquals(emptySet<String>(), pinned)
        val bindings = ClipboardImageHashPolicy.parseBindings(
            storedSet(ClipboardImagePersistence.KEY_BINDINGS)
        )
        assertEquals(setOf(valid.name), bindings.keys)
        assertEquals(expectedKey(valid), bindings[valid.name])
        assertEquals(
            setOf(expectedKey(valid)),
            storedSet(ClipboardImagePersistence.KEY_HASHES)
        )
        assertFalse(prefs.contains(ClipboardImagePersistence.KEY_LAST_URI))
    }

    @Test
    fun pinnedExpiredImageCannotSurviveExpiration() {
        val now = 10_000 * hour
        val expiredPinned = createImage("pinned-old.png", now - 200 * hour)
        val validPinned = createImage("pinned-new.png", now - 1 * hour, pngBytes + byteArrayOf(1))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(expiredPinned.name, validPinned.name)
        prefs.values[ClipboardImagePersistence.KEY_PINNED] = setOf(expiredPinned.name, validPinned.name)

        val outcome = cleanup(now, 168)

        assertEquals(setOf(expiredPinned.name), outcome.removedImages)
        assertFalse(expiredPinned.exists())
        assertTrue(validPinned.exists())
        assertEquals(
            setOf(validPinned.name),
            storedSet(ClipboardImagePersistence.KEY_IMAGES)
        )
        assertEquals(
            setOf(validPinned.name),
            storedSet(ClipboardImagePersistence.KEY_PINNED)
        )
    }

    @Test
    fun protectedInUseImageIsSkippedThenRemovedLater() {
        val now = 10_000 * hour
        val inUse = createImage("in-use.png", now - 200 * hour)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(inUse.name)

        val first = cleanup(now, 168, protectedNames = setOf(inUse.name))
        assertTrue(first.removedImages.isEmpty())
        assertFalse(first.changed)
        assertTrue(inUse.exists())
        assertEquals(0, prefs.commitCount)
        assertEquals(
            setOf(inUse.name),
            storedSet(ClipboardImagePersistence.KEY_IMAGES)
        )

        val second = cleanup(now + hour, 168)
        assertEquals(setOf(inUse.name), second.removedImages)
        assertFalse(inUse.exists())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_IMAGES).isNullOrEmpty())
    }

    @Test
    fun missingFileReferenceIsRemovedSafely() {
        val now = 10_000 * hour
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf("ghost.png")

        val outcome = cleanup(now, 168)

        assertEquals(setOf("ghost.png"), outcome.removedImages)
        assertTrue(outcome.changed)
        assertEquals(1, prefs.commitCount)
        assertTrue(storedSet(ClipboardImagePersistence.KEY_IMAGES).isNullOrEmpty())
    }

    @Test
    fun stalePinnedReferenceIsRemovedWithoutTouchingValidFiles() {
        val now = 10_000 * hour
        val valid = createImage("valid.png", now - 1 * hour)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(valid.name)
        prefs.values[ClipboardImagePersistence.KEY_PINNED] = setOf("ghost.png")

        val outcome = cleanup(now, 168)

        assertTrue(outcome.removedImages.isEmpty())
        assertTrue(outcome.changed)
        assertTrue(valid.exists())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_PINNED).isNullOrEmpty())
        assertEquals(
            setOf(valid.name),
            storedSet(ClipboardImagePersistence.KEY_IMAGES)
        )
    }

    @Test
    fun legacyZeroTimestampIsStampedOnceThenExpiresNormally() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        assertEquals(0L, legacy.lastModified())
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)

        val first = cleanup(now, 168)
        assertTrue(first.removedImages.isEmpty())
        assertTrue(legacy.exists())
        assertEquals(now, legacy.lastModified())
        assertEquals(0, prefs.commitCount)

        val later = cleanup(now + 169 * hour, 168)
        assertEquals(setOf(legacy.name), later.removedImages)
        assertFalse(legacy.exists())
    }

    @Test
    fun corruptFutureTimestampIsStampedToNow() {
        val now = 10_000 * hour
        val future = createImage("future.png", now + 30 * 24 * hour)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(future.name)

        val first = cleanup(now, 168)
        assertTrue(first.removedImages.isEmpty())
        assertTrue(future.exists())
        assertEquals(now, future.lastModified())
        assertEquals(0, prefs.commitCount)

        val later = cleanup(now + 169 * hour, 168)
        assertEquals(setOf(future.name), later.removedImages)
        assertFalse(future.exists())
    }

    @Test
    fun zeroDurationNeverExpiresImages() {
        val now = 10_000 * hour
        val old = createImage("old.png", now - 999 * hour)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(old.name)

        val outcome = cleanup(now, 0)

        assertTrue(outcome.removedImages.isEmpty())
        assertFalse(outcome.changed)
        assertTrue(old.exists())
        assertEquals(0, prefs.commitCount)
    }

    @Test
    fun sharedHashRemainsWhileRetainedImageStillUsesIt() {
        val now = 10_000 * hour
        val old = createImage("old.png", now - 200 * hour)
        val fresh = createImage("fresh.png", now - 1 * hour)
        val sharedKey = expectedKey(fresh)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(old.name, fresh.name)
        prefs.values[ClipboardImagePersistence.KEY_BINDINGS] = setOf(
            "${old.name}|$sharedKey",
            "${fresh.name}|$sharedKey"
        )
        prefs.values[ClipboardImagePersistence.KEY_HASHES] = setOf(sharedKey)

        val outcome = cleanup(now, 168)

        assertEquals(setOf(old.name), outcome.removedImages)
        assertFalse(old.exists())
        assertTrue(fresh.exists())
        val bindings = ClipboardImageHashPolicy.parseBindings(
            storedSet(ClipboardImagePersistence.KEY_BINDINGS)
        )
        assertEquals(mapOf(fresh.name to sharedKey), bindings)
        assertEquals(
            setOf(sharedKey),
            storedSet(ClipboardImagePersistence.KEY_HASHES)
        )
    }

    @Test
    fun unsafeStoredNameIsRemovedWithoutDeletingOutsideFile() {
        val now = 10_000 * hour
        val outside = File(root, "evil.png").apply { writeBytes(pngBytes) }
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf("../evil.png")

        val outcome = cleanup(now, 168)

        assertEquals(setOf("../evil.png"), outcome.removedImages)
        assertTrue(outside.exists())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_IMAGES).isNullOrEmpty())
    }

    @Test
    fun deleteImageRejectsTraversalAndRemovesValidEntryPersistence() {
        val now = 10_000 * hour
        val outside = File(root, "evil.png").apply { writeBytes(pngBytes) }
        val valid = createImage("valid.png", now - hour)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(valid.name)
        prefs.values[ClipboardImagePersistence.KEY_PINNED] = setOf(valid.name)
        prefs.values[ClipboardImagePersistence.KEY_BINDINGS] = setOf("${valid.name}|${expectedKey(valid)}")
        prefs.values[ClipboardImagePersistence.KEY_HASHES] = setOf(expectedKey(valid))

        assertFalse(
            ClipboardImagePersistence.deleteImage(prefs, directory, "../evil.png")
        )
        assertTrue(outside.exists())
        assertEquals(0, prefs.commitCount)

        assertTrue(ClipboardImagePersistence.deleteImage(prefs, directory, valid.name))
        assertFalse(valid.exists())
        assertEquals(1, prefs.commitCount)
        assertTrue(storedSet(ClipboardImagePersistence.KEY_IMAGES).isNullOrEmpty())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_PINNED).isNullOrEmpty())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_BINDINGS).isNullOrEmpty())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_HASHES).isNullOrEmpty())
    }

    @Test
    fun failedCommitKeepsExpiredFileAndPreferences() {
        val now = 10_000 * hour
        val expired = createImage("expired.png", now - 200 * hour)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(expired.name)
        prefs.commitResult = false

        val outcome = cleanup(now, 168)

        assertTrue(outcome.removedImages.isEmpty())
        assertFalse(outcome.changed)
        assertTrue(expired.exists())
        assertEquals(setOf(expired.name), storedSet(ClipboardImagePersistence.KEY_IMAGES))
    }

    @Test
    fun successfulFileMigrationPersistsTimestampWithoutFallbackMetadata() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)

        val outcome = cleanup(now, 168)

        assertTrue(outcome.changed)
        assertTrue(outcome.removedImages.isEmpty())
        assertEquals(now, legacy.lastModified())
        assertTrue(migrations().isEmpty())
        assertEquals(0, prefs.commitCount)
    }

    @Test
    fun failedSetLastModifiedMigrationUsesDurableMetadata() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)

        val outcome = cleanup(now, 168, timestampWriter = ::failingWriter)

        assertTrue(outcome.changed)
        assertTrue(outcome.removedImages.isEmpty())
        assertTrue(legacy.exists())
        assertEquals(0L, legacy.lastModified())
        assertEquals(mapOf(legacy.name to now), migrations())
        assertEquals(
            setOf("${legacy.name}|$now"),
            storedSet(ClipboardImagePersistence.KEY_TIMESTAMP_MIGRATIONS)
        )
        assertEquals(1, prefs.commitCount)
    }

    @Test
    fun writerReportingSuccessWithoutPersistingFallsBackToMetadata() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)

        val outcome = cleanup(now, 168, timestampWriter = { _, _ -> true })

        assertTrue(outcome.changed)
        assertEquals(0L, legacy.lastModified())
        assertEquals(mapOf(legacy.name to now), migrations())
    }

    @Test
    fun repeatedCleanupDoesNotRenewFallbackTimestamp() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)
        cleanup(now, 168, timestampWriter = ::failingWriter)
        assertEquals(1, prefs.commitCount)

        val second = cleanup(now + 10 * hour, 168, timestampWriter = ::failingWriter)

        assertFalse(second.changed)
        assertTrue(second.removedImages.isEmpty())
        assertTrue(legacy.exists())
        assertEquals(1, prefs.commitCount)
        assertEquals(mapOf(legacy.name to now), migrations())
    }

    @Test
    fun fallbackTimestampSurvivesRestartAndExpiresFromOriginalTime() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)
        cleanup(now, 168, timestampWriter = ::failingWriter)

        val reloaded = reloadPrefs()
        val beforeExpiry = cleanup(
            now + 167 * hour, 168, timestampWriter = ::failingWriter, targetPrefs = reloaded
        )

        assertFalse(beforeExpiry.changed)
        assertTrue(legacy.exists())
        assertEquals(mapOf(legacy.name to now), migrations(reloaded))

        val afterExpiry = cleanup(
            now + 169 * hour, 168, timestampWriter = ::failingWriter, targetPrefs = reloaded
        )

        assertEquals(setOf(legacy.name), afterExpiry.removedImages)
        assertFalse(legacy.exists())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_IMAGES, reloaded).isNullOrEmpty())
        assertTrue(migrations(reloaded).isEmpty())
    }

    @Test
    fun stableTimestampAfterRestartWhenMigrationStillCannotWriteFile() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)
        cleanup(now, 168, timestampWriter = ::failingWriter)

        val reloaded = reloadPrefs()
        val outcome = cleanup(
            now + 5 * hour, 168, timestampWriter = ::failingWriter, targetPrefs = reloaded
        )

        assertFalse(outcome.changed)
        assertEquals(mapOf(legacy.name to now), migrations(reloaded))
        assertEquals(0, reloaded.commitCount)
        assertTrue(legacy.exists())
    }

    @Test
    fun expiredMigratedLegacyImageStaysRemovedOnRepeatedCleanup() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)
        cleanup(now, 168, timestampWriter = ::failingWriter)

        val first = cleanup(now + 169 * hour, 168)

        assertEquals(setOf(legacy.name), first.removedImages)
        assertFalse(legacy.exists())
        assertTrue(migrations().isEmpty())
        val commitsAfterRemoval = prefs.commitCount

        val second = cleanup(now + 200 * hour, 168)

        assertTrue(second.removedImages.isEmpty())
        assertFalse(second.changed)
        assertEquals(commitsAfterRemoval, prefs.commitCount)
        assertTrue(storedSet(ClipboardImagePersistence.KEY_IMAGES).isNullOrEmpty())
    }

    @Test
    fun validLegacyImageIsKeptWhenBothTimestampWritesFail() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)
        prefs.commitResult = false

        val outcome = cleanup(now, 168, timestampWriter = ::failingWriter)

        assertFalse(outcome.changed)
        assertTrue(outcome.removedImages.isEmpty())
        assertTrue(legacy.exists())
        assertTrue(migrations().isEmpty())
        assertEquals(setOf(legacy.name), storedSet(ClipboardImagePersistence.KEY_IMAGES))
        assertEquals(0, prefs.commitCount)
    }

    @Test
    fun retryAfterFailedMetadataCommitKeepsSameNormalizedTimestamp() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)
        prefs.commitResult = false
        cleanup(now, 168, timestampWriter = ::failingWriter)

        val retry = cleanup(now + 10 * hour, 168, timestampWriter = ::failingWriter)

        assertFalse(retry.changed)
        assertTrue(migrations().isEmpty())
        assertTrue(legacy.exists())

        prefs.commitResult = true
        val recovered = cleanup(now + 20 * hour, 168, timestampWriter = ::failingWriter)

        assertTrue(recovered.changed)
        assertEquals(mapOf(legacy.name to now), migrations())
        assertTrue(legacy.exists())
    }

    @Test
    fun fallbackMetadataIsRemovedWhenImageIsDeleted() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        val valid = createImage("valid.png", now - hour, pngBytes + byteArrayOf(1))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name, valid.name)
        cleanup(now, 168, timestampWriter = ::failingWriter)
        assertEquals(setOf(legacy.name), migrations().keys)

        assertTrue(ClipboardImagePersistence.deleteImage(prefs, directory, legacy.name))

        assertFalse(legacy.exists())
        assertTrue(migrations().isEmpty())
        assertEquals(
            setOf(valid.name),
            storedSet(ClipboardImagePersistence.KEY_IMAGES)
        )
    }

    @Test
    fun pinnedMigratedLegacyImageStillExpires() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)
        prefs.values[ClipboardImagePersistence.KEY_PINNED] = setOf(legacy.name)
        cleanup(now, 168, timestampWriter = ::failingWriter)

        val outcome = cleanup(now + 169 * hour, 168)

        assertEquals(setOf(legacy.name), outcome.removedImages)
        assertFalse(legacy.exists())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_PINNED).isNullOrEmpty())
        assertTrue(migrations().isEmpty())
    }

    @Test
    fun protectedMigratedLegacyImageIsKeptThenRemovedWithMetadata() {
        val now = 10_000 * hour
        val legacy = File(directory, "legacy.png").apply { writeBytes(pngBytes) }
        assertTrue(legacy.setLastModified(0L))
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(legacy.name)
        cleanup(now, 168, timestampWriter = ::failingWriter)

        val protectedOutcome = cleanup(
            now + 169 * hour, 168, protectedNames = setOf(legacy.name)
        )

        assertFalse(protectedOutcome.changed)
        assertTrue(protectedOutcome.removedImages.isEmpty())
        assertTrue(legacy.exists())
        assertEquals(mapOf(legacy.name to now), migrations())

        val finalOutcome = cleanup(now + 170 * hour, 168)

        assertEquals(setOf(legacy.name), finalOutcome.removedImages)
        assertFalse(legacy.exists())
        assertTrue(migrations().isEmpty())
    }

    @Test
    fun cleanupWhilePreviewDecodeIsActiveProtectsImageThenRemovesItWhenExpired() {
        val now = 10_000 * hour
        val expired = createImage("expired.png", now - 200 * hour)
        prefs.values[ClipboardImagePersistence.KEY_IMAGES] = setOf(expired.name)
        val pending = ArrayDeque<Runnable>()
        val orchestrator = PreviewDecodeOrchestrator<String>(
            executor = { task -> pending.addLast(task) },
            probe = { name ->
                val file = File(directory, name)
                val exists = file.isFile
                PreviewFileIdentity(
                    exists = exists,
                    sizeBytes = if (exists) file.length() else 0L,
                    lastModifiedMs = if (exists) file.lastModified() else 0L
                )
            },
            decoder = { _, _ -> "bitmap" },
            releaser = {},
            isUsable = { it != null && it != "invalid" },
            deliver = { action -> action() }
        )

        var decodeResult: String? = "unset"
        orchestrator.request(expired.name, 96) { decodeResult = it }
        val activeDuringDecode = orchestrator.activeFileNames()
        assertEquals(setOf(expired.name), activeDuringDecode)

        // Cleanup while the preview decode is active must protect the image.
        val during = cleanup(now, 168, protectedNames = activeDuringDecode)
        assertFalse(during.changed)
        assertTrue(during.removedImages.isEmpty())
        assertTrue(expired.exists())
        assertEquals(setOf(expired.name), storedSet(ClipboardImagePersistence.KEY_IMAGES))

        pending.removeFirst().run()
        assertEquals("bitmap", decodeResult)
        assertTrue(orchestrator.activeFileNames().isEmpty())

        // Once no preview decode is active, the same expired image is removed.
        val after = cleanup(now, 168, protectedNames = orchestrator.activeFileNames())
        assertEquals(setOf(expired.name), after.removedImages)
        assertFalse(expired.exists())
        assertTrue(storedSet(ClipboardImagePersistence.KEY_IMAGES).isNullOrEmpty())
    }

    /** In-memory SharedPreferences used only to exercise production persistence logic. */
    private class FakeSharedPreferences : SharedPreferences {
        val values = mutableMapOf<String, Any?>()
        var commitResult = true
        var commitCount = 0

        private fun raw(key: String?): Any? = if (key == null) null else values[key]

        override fun getAll(): MutableMap<String, *> = HashMap(values)

        override fun getString(key: String?, defValue: String?): String? =
            when (val v = raw(key)) {
                is String -> v
                else -> defValue
            }

        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            if (key == null || !values.containsKey(key)) return defValues
            val v = values[key]
            return (v as? Set<*>)?.filterIsInstance<String>()?.toMutableSet()
        }

        override fun getInt(key: String?, defValue: Int): Int =
            (raw(key) as? Int) ?: defValue

        override fun getLong(key: String?, defValue: Long): Long =
            (raw(key) as? Long) ?: defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            (raw(key) as? Float) ?: defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (raw(key) as? Boolean) ?: defValue

        override fun contains(key: String?): Boolean = key != null && values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = FakeEditor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val puts = LinkedHashMap<String, Any?>()
            private val removals = LinkedHashSet<String>()
            private var cleared = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) puts[key] = value
                return this
            }

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?
            ): SharedPreferences.Editor {
                if (key != null) puts[key] = values?.toMutableSet()
                return this
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                if (key != null) puts[key] = value
                return this
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                if (key != null) puts[key] = value
                return this
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                if (key != null) puts[key] = value
                return this
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                if (key != null) puts[key] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) {
                    puts.remove(key)
                    removals.add(key)
                }
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                cleared = true
                puts.clear()
                removals.clear()
                return this
            }

            private fun applyPending() {
                if (cleared) values.clear()
                removals.forEach { values.remove(it) }
                values.putAll(puts)
            }

            override fun commit(): Boolean {
                if (!commitResult) return false
                commitCount++
                applyPending()
                return true
            }

            override fun apply() {
                applyPending()
            }
        }
    }
}
