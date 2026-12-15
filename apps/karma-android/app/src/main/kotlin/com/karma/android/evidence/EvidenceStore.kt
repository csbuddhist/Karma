package com.karma.android.evidence

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.ZoneId
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import com.karma.android.security.KeystoreKeys

/**
 * Frames that closed an app for an image reason, sealed with the evidence key in
 * `noBackupFilesDir/evidence`. Only the administrator can export them, as a ZIP of JPEGs.
 */
object EvidenceStore {
    private const val DIRECTORY = "evidence"
    private const val PREFERENCES = "karma.evidence"
    private const val ENABLED = "enabled"
    /** Longest edge of a saved image; enough to read text on the screen. */
    private const val MAX_EDGE = 1600
    private const val JPEG_QUALITY = 85
    const val MAX_ITEMS = 500
    const val MAX_BYTES = 200L * 1024 * 1024

    private val lock = Any()

    data class Summary(val count: Int, val bytes: Long)

    data class ExportResult(val exported: Int, val unreadable: Int)

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
    }

    private fun directory(context: Context) = File(context.noBackupFilesDir, DIRECTORY)

    private fun files(context: Context): List<File> =
        directory(context).listFiles { file -> file.isFile && file.name.endsWith(EvidenceFormat.SUFFIX) }
            ?.sortedBy { it.name }
            .orEmpty()

    fun summary(context: Context): Summary {
        val files = files(context)
        return Summary(files.size, files.sumOf { it.length() })
    }

    /**
     * Encodes the first `width * height` of [pixels] (`0xAARRGGBB`, row stride [width]) as a
     * JPEG, seals it and drops the oldest files beyond the limits. Leaves [pixels] intact.
     */
    fun save(context: Context, pixels: IntArray, width: Int, height: Int, metadata: EvidenceFormat.Metadata) {
        val jpeg = encode(pixels, width, height)
        val key = KeystoreKeys.evidenceKey(context)
        val sealed = try {
            EvidenceFormat.seal(key, metadata, jpeg)
        } finally {
            key.fill(0)
            jpeg.fill(0)
        }
        synchronized(lock) {
            val directory = directory(context)
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("evidence directory")
            val file = AtomicFile(File(directory, EvidenceFormat.fileName(System.currentTimeMillis())))
            val stream = file.startWrite()
            try {
                stream.write(sealed)
                file.finishWrite(stream)
            } catch (error: Throwable) {
                file.failWrite(stream)
                throw error
            }
            val existing = files(context)
            val doomed = EvidenceFormat.prune(existing.map { it.name to it.length() }, MAX_ITEMS, MAX_BYTES).toSet()
            existing.filter { it.name in doomed }.forEach { it.delete() }
        }
    }

    private fun encode(pixels: IntArray, width: Int, height: Int): ByteArray {
        val full = Bitmap.createBitmap(pixels, 0, width, width, height, Bitmap.Config.ARGB_8888)
        val scale = MAX_EDGE.toFloat() / maxOf(width, height)
        val image = if (scale < 1f) {
            Bitmap.createScaledBitmap(full, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true)
                .also { full.recycle() }
        } else {
            full
        }
        try {
            val out = ByteArrayOutputStream(256 * 1024)
            if (!image.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) throw IOException("jpeg")
            return out.toByteArray()
        } finally {
            image.recycle()
        }
    }

    /**
     * Writes every readable item to [output] as a ZIP: one JPEG per item plus `index.csv`
     * (time, package, reason, risk). The caller must have verified the administrator.
     */
    fun exportZip(context: Context, output: OutputStream, zone: ZoneId = ZoneId.systemDefault()): ExportResult {
        val key = KeystoreKeys.evidenceKey(context)
        var exported = 0
        var unreadable = 0
        val index = StringBuilder(EvidenceFormat.INDEX_HEADER).append('\n')
        val used = HashSet<String>()
        try {
            ZipOutputStream(output).use { zip ->
                // JPEGs do not shrink further; storing them keeps the export fast.
                zip.setLevel(Deflater.NO_COMPRESSION)
                for (file in files(context)) {
                    // A file pruned or deleted after the listing is simply skipped.
                    val sealed = try { file.readBytes() } catch (error: IOException) { continue }
                    val evidence = try {
                        EvidenceFormat.open(key, sealed)
                    } catch (error: IOException) {
                        unreadable++
                        continue
                    }
                    try {
                        var name = EvidenceFormat.entryName(evidence.metadata, zone)
                        var n = 2
                        while (!used.add(name)) name = name.removeSuffix(".jpg") + "-${n++}.jpg"
                        zip.putNextEntry(ZipEntry(name).apply { time = evidence.metadata.capturedAtMs })
                        zip.write(evidence.jpeg)
                        zip.closeEntry()
                        index.append(EvidenceFormat.indexRow(name, evidence.metadata, zone)).append('\n')
                        exported++
                    } finally {
                        evidence.jpeg.fill(0)
                    }
                }
                zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                zip.putNextEntry(ZipEntry("index.csv"))
                zip.write(index.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        } finally {
            key.fill(0)
        }
        return ExportResult(exported, unreadable)
    }

    /** Deletes every saved item; returns how many were deleted. */
    fun deleteAll(context: Context): Int = synchronized(lock) {
        files(context).count { it.delete() }
    }
}
