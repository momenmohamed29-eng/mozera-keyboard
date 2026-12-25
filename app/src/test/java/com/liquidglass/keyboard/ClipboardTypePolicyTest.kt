package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardTypePolicyTest {
    @Test
    fun imageDetection() {
        assertTrue(ClipboardTypePolicy.isImage("image/png"))
        assertFalse(ClipboardTypePolicy.isImage("text/plain"))
    }

    @Test
    fun textDetection() {
        assertTrue(ClipboardTypePolicy.isText("text/plain"))
        assertTrue(ClipboardTypePolicy.isText(null))
        assertFalse(ClipboardTypePolicy.isText("image/png"))
    }

    @Test
    fun typeLabels() {
        assertEquals("text", ClipboardTypePolicy.typeLabel(ClipboardRetentionPolicy.Type.TEXT))
        assertEquals("image", ClipboardTypePolicy.typeLabel(ClipboardRetentionPolicy.Type.IMAGE))
        assertEquals("other", ClipboardTypePolicy.typeLabel(ClipboardRetentionPolicy.Type.OTHER))
        assertEquals("unknown", ClipboardTypePolicy.typeLabel(ClipboardTypePolicy.ContentType.UNKNOWN))
    }

    @Test
    fun contentTypeMapping() {
        assertEquals(
            ClipboardTypePolicy.ContentType.TEXT,
            ClipboardTypePolicy.contentTypeOf("text/plain")
        )
        assertEquals(
            ClipboardTypePolicy.ContentType.IMAGE,
            ClipboardTypePolicy.contentTypeOf("image/jpeg")
        )
        assertEquals(
            ClipboardTypePolicy.ContentType.OTHER,
            ClipboardTypePolicy.contentTypeOf("application/pdf")
        )
        assertEquals(
            ClipboardTypePolicy.ContentType.UNKNOWN,
            ClipboardTypePolicy.contentTypeOf(null)
        )
        assertEquals(
            ClipboardTypePolicy.ContentType.UNKNOWN,
            ClipboardTypePolicy.contentTypeOf("   ")
        )
    }

    @Test
    fun deleteKeyIncludesType() {
        assertEquals("image:foo.png", ClipboardTypePolicy.deleteKey("foo.png", ClipboardRetentionPolicy.Type.IMAGE))
    }

    @Test
    fun textDeletionAllowedForStoredExactText() {
        assertEquals(
            ClipboardTypePolicy.DeleteDecision.ALLOWED,
            ClipboardTypePolicy.deleteDecision(
                ClipboardTypePolicy.ContentType.TEXT,
                "hello",
                storedTextEntries = listOf("hello", "hello!"),
                storedImageNames = emptySet()
            )
        )
    }

    @Test
    fun textDeletionRejectsMissingBlankAndSimilarText() {
        assertEquals(
            ClipboardTypePolicy.DeleteDecision.INVALID_IDENTIFIER,
            ClipboardTypePolicy.deleteDecision(
                ClipboardTypePolicy.ContentType.TEXT,
                null,
                storedTextEntries = listOf("hello"),
                storedImageNames = emptySet()
            )
        )
        assertEquals(
            ClipboardTypePolicy.DeleteDecision.INVALID_IDENTIFIER,
            ClipboardTypePolicy.deleteDecision(
                ClipboardTypePolicy.ContentType.TEXT,
                "  ",
                storedTextEntries = listOf("hello"),
                storedImageNames = emptySet()
            )
        )
        assertEquals(
            ClipboardTypePolicy.DeleteDecision.NOT_STORED,
            ClipboardTypePolicy.deleteDecision(
                ClipboardTypePolicy.ContentType.TEXT,
                "hello",
                storedTextEntries = listOf("hello!"),
                storedImageNames = emptySet()
            )
        )
    }

    @Test
    fun textDeletionCannotTargetAStoredImageName() {
        assertEquals(
            ClipboardTypePolicy.DeleteDecision.INVALID_IDENTIFIER,
            ClipboardTypePolicy.deleteDecision(
                ClipboardTypePolicy.ContentType.TEXT,
                "mozera_1.png",
                storedTextEntries = listOf("mozera_1.png"),
                storedImageNames = setOf("mozera_1.png")
            )
        )
    }

    @Test
    fun imageDeletionAllowedOnlyForSafeStoredImageName() {
        assertEquals(
            ClipboardTypePolicy.DeleteDecision.ALLOWED,
            ClipboardTypePolicy.deleteDecision(
                ClipboardTypePolicy.ContentType.IMAGE,
                "mozera_1.png",
                storedTextEntries = emptyList(),
                storedImageNames = setOf("mozera_1.png")
            )
        )
        assertEquals(
            ClipboardTypePolicy.DeleteDecision.NOT_STORED,
            ClipboardTypePolicy.deleteDecision(
                ClipboardTypePolicy.ContentType.IMAGE,
                "other.png",
                storedTextEntries = listOf("other.png"),
                storedImageNames = setOf("mozera_1.png")
            )
        )
    }

    @Test
    fun imageDeletionRejectsUnsafeIdentifiers() {
        val unsafe = listOf(null, "", "  ", ".", "..", "../x.png", "a/b.png", "a\\b.png", "bad\u0000name", "x".repeat(256))
        unsafe.forEach { name ->
            assertFalse("Expected unsafe: $name", ClipboardTypePolicy.isSafeImageName(name))
            assertEquals(
                ClipboardTypePolicy.DeleteDecision.INVALID_IDENTIFIER,
                ClipboardTypePolicy.deleteDecision(
                    ClipboardTypePolicy.ContentType.IMAGE,
                    name,
                    storedTextEntries = emptyList(),
                    storedImageNames = setOfNotNull(name)
                )
            )
        }
        assertTrue(ClipboardTypePolicy.isSafeImageName("mozera_1.png"))
    }

    @Test
    fun unsupportedAndUnknownTypesAreRejectedExplicitly() {
        listOf(ClipboardTypePolicy.ContentType.OTHER, ClipboardTypePolicy.ContentType.UNKNOWN).forEach { type ->
            assertEquals(
                ClipboardTypePolicy.DeleteDecision.UNSUPPORTED_TYPE,
                ClipboardTypePolicy.deleteDecision(
                    type,
                    "anything",
                    storedTextEntries = listOf("anything"),
                    storedImageNames = setOf("anything")
                )
            )
        }
    }
}
