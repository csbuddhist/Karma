package com.karma.android.inference

import com.karma.android.inference.MotionRegionTracker.Region
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.karma_mobile_ffi.ClassifierProbabilities

/** The screens and expected regions of the desktop `picture_region` tests. */
class PictureRegionsTest {
    private val width = 640
    private val height = 360

    private fun gray(value: Int) = (0xFF shl 24) or (value shl 16) or (value shl 8) or value

    private fun screen(shade: (Int, Int) -> Int) =
        IntArray(width * height) { gray(shade(it % width, it / width)) }

    /** Text lines on a page between a toolbar and a side bar. */
    private fun document(x: Int, y: Int): Int {
        val noise = (x * 7919 + y * 104_729 + x * y * 31) % 11
        return when {
            y < 40 -> 60
            x < 120 -> 208
            y % 9 < 5 && noise < 4 -> intArrayOf(0, 40, 90, 150)[noise]
            else -> 255
        }
    }

    /** The soft shades of a photo. */
    private fun photo(x: Int, y: Int): Int = 80 + (x * 3 + y * 5) / 8 % 90 + (x * 13 + y * 7) % 23

    private fun photoInDocument(x: Int, y: Int): Int =
        if (x in 200 until 440 && y in 80 until 240) photo(x, y) else document(x, y)

    @Test
    fun documentsHaveNoPicture() {
        assertTrue(PictureRegions.find(screen(::document), width, height).isEmpty())
        assertTrue(PictureRegions.find(screen { x, y -> 255 - document(x, y) }, width, height).isEmpty())
    }

    @Test
    fun blankAndSingleShadePanelsHaveNoPicture() {
        assertTrue(PictureRegions.find(screen { _, _ -> 255 }, width, height).isEmpty())
        assertTrue(PictureRegions.find(screen { x, _ -> x / 107 * 40 }, width, height).isEmpty())
    }

    @Test
    fun photosAreFoundAtTheirPlace() {
        assertEquals(
            listOf(Region(200, 80, 240, 160)),
            PictureRegions.find(screen(::photoInDocument), width, height),
        )
        assertEquals(listOf(Region(0, 0, width, height)), PictureRegions.find(screen(::photo), width, height))
    }

    @Test
    fun tinyFramesHaveNoPicture() {
        assertTrue(PictureRegions.find(IntArray(6) { gray(90) }, 3, 2).isEmpty())
    }

    @Test
    fun onlyPicturesWithoutColorAreMonochrome() {
        val region = Region(200, 80, 240, 160)
        val pixels = screen(::photoInDocument)
        assertTrue(PictureRegions.isMonochrome(pixels, width, region))

        // Color elsewhere on the screen, such as a status bar icon, does not matter.
        for (x in 0 until 100) pixels[x] = 0xFF1060E0.toInt()
        assertTrue(PictureRegions.isMonochrome(pixels, width, region))

        for (y in 80 until 100) for (x in 200 until 440) pixels[y * width + x] = 0xFFD09878.toInt()
        assertFalse(PictureRegions.isMonochrome(pixels, width, region))
    }

    @Test
    fun warmMirrorFlipsEachRowAndKeepsBlackAndWhite() {
        val pixels = intArrayOf(gray(0), gray(128), gray(255), gray(255), gray(0), gray(0))

        PictureRegions.warmMirror(pixels, 3, 2)

        assertArrayEquals(
            intArrayOf(gray(255), 0xFF9D8068.toInt(), gray(0), gray(0), gray(0), gray(255)),
            pixels,
        )
    }

    @Test
    fun averageStaysAProbabilityVector() {
        val average = ImageClassifier.average(
            ClassifierProbabilities(normal = 0.1f, hentai = 0.2f, porn = 0.6f, sexy = 0.1f, drawing = 0f),
            ClassifierProbabilities(normal = 0.5f, hentai = 0f, porn = 0.2f, sexy = 0.1f, drawing = 0.2f),
        )

        assertEquals(0.4f, average.porn, 1e-6f)
        assertEquals(1f, average.run { normal + hentai + porn + sexy + drawing }, 1e-6f)
    }
}
