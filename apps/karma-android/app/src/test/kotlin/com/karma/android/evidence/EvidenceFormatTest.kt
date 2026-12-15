package com.karma.android.evidence

import java.time.ZoneOffset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EvidenceFormatTest {
    private val key = ByteArray(32) { it.toByte() }
    private val jpeg = ByteArray(1000) { (it * 7).toByte() }
    private val metadata = EvidenceFormat.Metadata(1_765_800_000_123, "com.android.chrome", "IMAGE_IMMEDIATE", 973)

    @Test
    fun sealedEvidenceOpensWithItsKey() {
        val opened = EvidenceFormat.open(key, EvidenceFormat.seal(key, metadata, jpeg))
        assertEquals(metadata, opened.metadata)
        assertArrayEquals(jpeg, opened.jpeg)
    }

    @Test
    fun sealedFileDoesNotContainTheImageOrPackage() {
        val sealed = EvidenceFormat.seal(key, metadata, jpeg)
        val text = String(sealed, Charsets.ISO_8859_1)
        assertFalse(text.contains("com.android.chrome"))
        assertFalse(text.contains(String(jpeg.copyOfRange(0, 32), Charsets.ISO_8859_1)))
    }

    @Test
    fun missingScoreRoundTrips() {
        val sealed = EvidenceFormat.seal(key, metadata.copy(scoreMillis = null), jpeg)
        assertNull(EvidenceFormat.open(key, sealed).metadata.scoreMillis)
    }

    @Test(expected = EvidenceFormat.InvalidEvidence::class)
    fun changedFileIsRejected() {
        val sealed = EvidenceFormat.seal(key, metadata, jpeg)
        sealed[sealed.size / 2] = (sealed[sealed.size / 2].toInt() xor 1).toByte()
        EvidenceFormat.open(key, sealed)
    }

    @Test(expected = EvidenceFormat.InvalidEvidence::class)
    fun otherKeyIsRejected() {
        val sealed = EvidenceFormat.seal(key, metadata, jpeg)
        EvidenceFormat.open(ByteArray(32), sealed)
    }

    @Test(expected = EvidenceFormat.InvalidEvidence::class)
    fun truncatedFileIsRejected() {
        EvidenceFormat.open(key, "KEV1".toByteArray())
    }

    @Test
    fun fileNamesSortByTime() {
        val earlier = EvidenceFormat.fileName(999)
        val later = EvidenceFormat.fileName(1_000)
        assertTrue(earlier < later)
        assertTrue(later.endsWith(EvidenceFormat.SUFFIX))
    }

    @Test
    fun exportNamesUseLocalTimeAndPackage() {
        val name = EvidenceFormat.entryName(metadata, ZoneOffset.ofHours(8))
        assertEquals("20251215-200000-123_com.android.chrome.jpg", name)
        assertEquals(
            "$name,2025-12-15T20:00:00.123+08:00,com.android.chrome,IMAGE_IMMEDIATE,97.3",
            EvidenceFormat.indexRow(name, metadata, ZoneOffset.ofHours(8)),
        )
    }

    @Test
    fun pruneDropsOldestUntilWithinLimits() {
        val files = listOf("c" to 10L, "a" to 10L, "b" to 10L, "d" to 10L)
        assertEquals(listOf("a", "b"), EvidenceFormat.prune(files, maxItems = 2, maxBytes = 100))
        assertEquals(listOf("a", "b", "c"), EvidenceFormat.prune(files, maxItems = 10, maxBytes = 15))
        assertEquals(emptyList<String>(), EvidenceFormat.prune(files, maxItems = 4, maxBytes = 40))
    }
}
