package com.karma.android.inference

import com.karma.android.inference.MotionRegionTracker.Region
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Finds the pictures on the screen, so that one without color can be classified at its own
 * scale. [find] is a port of the desktop `picture_regions`
 * (`crates/karma-ai/src/picture_region.rs`) with the same constants, run on the prepared frame
 * (longer edge at most 640 px).
 */
object PictureRegions {
    /**
     * The parts of a prepared frame (`0xAARRGGBB`, `width * height`) with continuous tones, such
     * as photos, video and shaded drawings, largest first. Text and other flat-colored interface
     * have none: their pixels gather around the few tones of their backgrounds.
     */
    fun find(pixels: IntArray, width: Int, height: Int): List<Region> {
        require(width > 0 && height > 0 && pixels.size >= width * height)
        val columns = width / CELL_EDGE
        val rows = height / CELL_EDGE
        val flat = flatLevels(pixels, width * height)
        val flatPixels = IntArray(columns * rows)
        for (y in 0 until rows * CELL_EDGE) {
            for (x in 0 until columns * CELL_EDGE) {
                if (flat[luma(pixels[y * width + x])]) flatPixels[y / CELL_EDGE * columns + x / CELL_EDGE]++
            }
        }
        val picture = BooleanArray(flatPixels.size) {
            flatPixels[it] * 100 <= CELL_EDGE * CELL_EDGE * MAXIMUM_FLAT_CELL_PERCENT
        }

        val visited = BooleanArray(picture.size)
        val pending = ArrayDeque<Int>()
        fun visit(index: Int) {
            if (picture[index] && !visited[index]) {
                visited[index] = true
                pending.addLast(index)
            }
        }
        val candidates = mutableListOf<Pair<Int, Region>>()
        for (start in picture.indices) {
            if (!picture[start] || visited[start]) continue
            visit(start)
            var left = start % columns
            var right = left
            var top = start / columns
            var bottom = top
            var cells = 0
            while (pending.isNotEmpty()) {
                val index = pending.removeLast()
                val column = index % columns
                val row = index / columns
                left = minOf(left, column)
                right = maxOf(right, column)
                top = minOf(top, row)
                bottom = maxOf(bottom, row)
                cells++
                if (column > 0) visit(index - 1)
                if (column + 1 < columns) visit(index + 1)
                if (row > 0) visit(index - columns)
                if (row + 1 < rows) visit(index + columns)
            }
            val across = right - left + 1
            val down = bottom - top + 1
            val region = Region(left * CELL_EDGE, top * CELL_EDGE, across * CELL_EDGE, down * CELL_EDGE)
            if (minOf(across, down) * CELL_EDGE >= MINIMUM_PICTURE_EDGE &&
                maxOf(across, down) <= minOf(across, down) * MAXIMUM_PICTURE_ASPECT_RATIO &&
                cells * 100 >= across * down * MINIMUM_PICTURE_FILL_PERCENT &&
                hasManyTones(pixels, width, region)
            ) {
                candidates += cells to region
            }
        }
        return candidates.sortedByDescending { it.first }.take(MAXIMUM_PICTURE_REGIONS).map { it.second }
    }

    /**
     * Whether [region] of a prepared frame shows no color, like everything on a grayscale screen
     * and black-and-white pictures on any other.
     */
    fun isMonochrome(pixels: IntArray, width: Int, region: Region): Boolean {
        var colored = 0
        for (y in region.y until region.y + region.height) {
            for (x in region.x until region.x + region.width) {
                val pixel = pixels[y * width + x]
                val red = (pixel ushr 16) and 0xFF
                val green = (pixel ushr 8) and 0xFF
                val blue = pixel and 0xFF
                if (maxOf(red, green, blue) - minOf(red, green, blue) > MAXIMUM_GRAY_CHROMA) colored++
            }
        }
        return colored * 100L <= region.width.toLong() * region.height * MAXIMUM_COLORED_PERCENT
    }

    /**
     * Gives a monochrome `width * height` picture a warm tone and mirrors it, in place: a second
     * view of the same picture. Without color the classifier misjudges some harmless photos of
     * people, but seldom in both views.
     */
    fun warmMirror(pixels: IntArray, width: Int, height: Int) {
        for (y in 0 until height) {
            var left = y * width
            var right = left + width - 1
            while (left <= right) {
                val first = WARM_TONES[luma(pixels[left])]
                pixels[left++] = WARM_TONES[luma(pixels[right])]
                pixels[right--] = first
            }
        }
    }

    /** Marks the luma levels of the frame's flat tones. */
    private fun flatLevels(pixels: IntArray, count: Int): BooleanArray {
        val histogram = IntArray(LEVELS)
        for (index in 0 until count) histogram[luma(pixels[index])]++
        fun around(level: Int, reach: Int) = maxOf(level - reach, 0)..minOf(level + reach, LEVELS - 1)
        val remaining = histogram.copyOf()
        val flat = BooleanArray(LEVELS)
        repeat(MAXIMUM_FLAT_TONES) {
            var peak = 0
            for (level in 1 until LEVELS) if (remaining[level] > remaining[peak]) peak = level
            val spike = around(peak, FLAT_TONE_SPIKE).sumOf { histogram[it] }
            if (spike * 100L < count.toLong() * MINIMUM_FLAT_TONE_PERCENT) return flat
            val surround = around(peak, FLAT_TONE_SURROUND).sumOf { histogram[it] }
            val sharp = spike * 100L >= surround.toLong() * MINIMUM_FLAT_TONE_SHARPNESS_PERCENT
            for (level in around(peak, FLAT_TONE_REACH)) {
                if (sharp) flat[level] = true
                remaining[level] = 0
            }
        }
        return flat
    }

    private fun hasManyTones(pixels: IntArray, width: Int, region: Region): Boolean {
        val histogram = IntArray(LEVELS)
        for (y in region.y until region.y + region.height) {
            for (x in region.x until region.x + region.width) histogram[luma(pixels[y * width + x])]++
        }
        val limit = region.width.toLong() * region.height * MAXIMUM_PICTURE_TONE_PERCENT
        return (0..LEVELS - TONE_BAND).all { start ->
            (start until start + TONE_BAND).sumOf { histogram[it] } * 100L <= limit
        }
    }

    private fun luma(pixel: Int): Int =
        (77 * ((pixel ushr 16) and 0xFF) + 150 * ((pixel ushr 8) and 0xFF) + 29 * (pixel and 0xFF)) ushr 8

    private const val LEVELS = 256

    /** Edge of a square cell, in prepared-frame pixels. */
    private const val CELL_EDGE = 8
    /** Flat tones looked for in one frame: pages, their canvas, toolbars, side bars and the like. */
    private const val MAXIMUM_FLAT_TONES = 8
    /** Share of the frame that a flat tone covers at least. */
    private const val MINIMUM_FLAT_TONE_PERCENT = 4
    /**
     * A flat tone is a spike: this share of the pixels within [FLAT_TONE_SURROUND] levels lies
     * within [FLAT_TONE_SPIKE] levels. The smooth shades of a photo spread over all of them.
     */
    private const val MINIMUM_FLAT_TONE_SHARPNESS_PERCENT = 70
    private const val FLAT_TONE_SPIKE = 1
    private const val FLAT_TONE_SURROUND = 6
    /** Pixels this close to a flat tone belong to it. */
    private const val FLAT_TONE_REACH = 10
    /** A cell with more flat pixels than this holds text or background rather than a picture. */
    private const val MAXIMUM_FLAT_CELL_PERCENT = 25
    /** Smaller pictures are mostly avatars, emoji and icons. */
    private const val MINIMUM_PICTURE_EDGE = 48
    /** Picture cells must fill this share of their bounds, which rejects sparse text. */
    private const val MINIMUM_PICTURE_FILL_PERCENT = 60
    /** Longer, thinner groups are toolbars and text lines rather than pictures. */
    private const val MAXIMUM_PICTURE_ASPECT_RATIO = 4
    /** A panel in one shade is no picture: no [TONE_BAND] neighboring levels may hold more than this. */
    private const val MAXIMUM_PICTURE_TONE_PERCENT = 60
    private const val TONE_BAND = 9
    /** Bounds the extra inferences that one frame can cost. */
    const val MAXIMUM_PICTURE_REGIONS = 2

    /** Largest difference between the channels of a gray pixel, with room for compressed images. */
    private const val MAXIMUM_GRAY_CHROMA = 12
    private const val MAXIMUM_COLORED_PERCENT = 2

    /** Black through skin tones to white, by luma. */
    private val WARM_TONES = IntArray(LEVELS) { level ->
        fun tone(gamma: Double) = (255 * (level / 255.0).pow(gamma)).roundToInt()
        (0xFF shl 24) or (tone(0.7) shl 16) or (level shl 8) or tone(1.3)
    }
}
