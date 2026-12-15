package com.karma.android.evidence

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The sealed evidence file: `KEV1` | 12-byte nonce | AES-256-GCM ciphertext, with the
 * magic as associated data. The plaintext holds the metadata and then the JPEG, so the
 * file name reveals only when the image was saved.
 */
object EvidenceFormat {
    const val SUFFIX = ".kev"
    private val MAGIC = "KEV1".toByteArray(Charsets.US_ASCII)
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val NO_SCORE = -1
    /** Far above any JPEG Karma writes; a larger length means the file is not one. */
    private const val MAX_IMAGE_BYTES = 64 * 1024 * 1024

    data class Metadata(
        val capturedAtMs: Long,
        val packageName: String,
        /** The decision reason's enum name, such as `IMAGE_IMMEDIATE`. */
        val reason: String,
        /** Risk score `0..=1000`, when the core reported one. */
        val scoreMillis: Int?,
    )

    class Evidence(val metadata: Metadata, val jpeg: ByteArray)

    class InvalidEvidence : IOException()

    fun seal(key: ByteArray, metadata: Metadata, jpeg: ByteArray, random: SecureRandom = SecureRandom()): ByteArray {
        val plain = ByteArrayOutputStream(jpeg.size + 256)
        DataOutputStream(plain).use { out ->
            out.writeLong(metadata.capturedAtMs)
            out.writeInt(metadata.scoreMillis ?: NO_SCORE)
            out.writeUTF(metadata.reason)
            out.writeUTF(metadata.packageName)
            out.writeInt(jpeg.size)
            out.write(jpeg)
        }
        val plaintext = plain.toByteArray()
        try {
            val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(MAGIC)
            return MAGIC + nonce + cipher.doFinal(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    /** Authenticates and opens a sealed file; any change to it throws [InvalidEvidence]. */
    fun open(key: ByteArray, sealed: ByteArray): Evidence {
        val header = MAGIC.size + NONCE_BYTES
        if (sealed.size <= header || !sealed.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw InvalidEvidence()
        val plaintext = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(TAG_BITS, sealed, MAGIC.size, NONCE_BYTES),
            )
            cipher.updateAAD(MAGIC)
            cipher.doFinal(sealed, header, sealed.size - header)
        } catch (error: java.security.GeneralSecurityException) {
            throw InvalidEvidence()
        }
        try {
            DataInputStream(ByteArrayInputStream(plaintext)).use { input ->
                val capturedAtMs = input.readLong()
                val score = input.readInt()
                val reason = input.readUTF()
                val packageName = input.readUTF()
                val length = input.readInt()
                if (length < 0 || length > MAX_IMAGE_BYTES) throw InvalidEvidence()
                val jpeg = ByteArray(length)
                input.readFully(jpeg)
                return Evidence(
                    Metadata(capturedAtMs, packageName, reason, score.takeIf { it != NO_SCORE }),
                    jpeg,
                )
            }
        } catch (error: java.io.EOFException) {
            throw InvalidEvidence()
        } finally {
            plaintext.fill(0)
        }
    }

    /** `<13-digit ms>-<16 hex>.kev`: names sort by time and never collide. */
    fun fileName(savedAtMs: Long, random: SecureRandom = SecureRandom()): String {
        val suffix = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        return "%013d-%s%s".format(savedAtMs, suffix, SUFFIX)
    }

    private val entryTime = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")

    /** The JPEG's name in an export, such as `20261215-143005-123_com.android.chrome.jpg`. */
    fun entryName(metadata: Metadata, zone: ZoneId): String {
        val time = entryTime.format(Instant.ofEpochMilli(metadata.capturedAtMs).atZone(zone))
        val packageName = metadata.packageName.filter { it.isLetterOrDigit() || it == '.' || it == '_' }.ifEmpty { "unknown" }
        return "${time}_$packageName.jpg"
    }

    /** One `index.csv` row; every field is a time, package name, enum name or number, so none needs quoting. */
    fun indexRow(entry: String, metadata: Metadata, zone: ZoneId): String {
        val time = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(Instant.ofEpochMilli(metadata.capturedAtMs).atZone(zone))
        val score = metadata.scoreMillis?.let { "%.1f".format(java.util.Locale.ROOT, it / 10.0) } ?: ""
        return "$entry,$time,${metadata.packageName},${metadata.reason},$score"
    }

    const val INDEX_HEADER = "file,captured_at,package,reason,risk_percent"

    /**
     * The files to delete so at most [maxItems] remain within [maxBytes], oldest first.
     * [files] are (name, size) pairs; names sort chronologically.
     */
    fun prune(files: List<Pair<String, Long>>, maxItems: Int, maxBytes: Long): List<String> {
        val sorted = files.sortedBy { it.first }
        var count = sorted.size
        var bytes = sorted.sumOf { it.second }
        val doomed = mutableListOf<String>()
        for ((name, size) in sorted) {
            if (count <= maxItems && bytes <= maxBytes) break
            doomed += name
            count--
            bytes -= size
        }
        return doomed
    }
}
