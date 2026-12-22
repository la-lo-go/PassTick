package org.ligi.passandroid.imports

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset.offset
import org.junit.Test
import org.ligi.passandroid.model.pass.PassBarCodeFormat

/**
 * Failures covered: wrong back-mapping from a rotated scan, QR finder centers that cut the code, a 1D line
 * without height or ends, growth into neighbour content, bounds outside 0..1, unusable small bounds, a highlight
 * that does not follow letterbox, zoom, or pan.
 */
class CodeGeometryTest {

    // A 100 x 200 upright image. The rectangle 10,20..30,60 appears at another place in each rotated scan.
    @Test
    fun rotatedRectanglesMapBackToTheUprightImage() {
        val upright = PixelRect(10f, 20f, 30f, 60f)

        assertThat(CodeGeometry.unrotate(upright, 0, 100, 200)).isEqualTo(upright)
        assertThat(CodeGeometry.unrotate(PixelRect(140f, 10f, 180f, 30f), 90, 100, 200)).isEqualTo(upright)
        assertThat(CodeGeometry.unrotate(PixelRect(70f, 140f, 90f, 180f), 180, 100, 200)).isEqualTo(upright)
        assertThat(CodeGeometry.unrotate(PixelRect(20f, 70f, 60f, 90f), 270, 100, 200)).isEqualTo(upright)
    }

    @Test
    fun qrFinderCentersGrowToTheOuterEdge() {
        val rect = CodeGeometry.cornerRect(
            PassBarCodeFormat.QR_CODE,
            listOf(100f to 100f, 200f to 100f, 100f to 200f),
        )

        assertThat(rect).isEqualTo(PixelRect(75f, 75f, 225f, 225f))
    }

    @Test
    fun aMatrixCodeWithCornerPointsGrowsOnlyALittle() {
        val rect = CodeGeometry.cornerRect(PassBarCodeFormat.AZTEC, listOf(100f to 100f, 200f to 200f))

        assertThat(rect.left).isCloseTo(94f, offset(0.5f))
        assertThat(rect.bottom).isCloseTo(206f, offset(0.5f))
    }

    @Test
    fun aBarCodeLineGrowsToTheBarsAndStopsAtTheQuietZone() {
        val image = Canvas(400, 200)
        // Bars 4 px wide with 4 px spaces from x=100 to x=296, rows 40 until 120.
        for (x in 100 until 300) if ((x - 100) / 4 % 2 == 0) for (y in 40 until 120) image.paint(x, y)
        // Other content beyond the quiet zone and below the code must stay outside.
        for (x in 360 until 390) for (y in 40 until 120) image.paint(x, y)
        for (x in 100 until 300) for (y in 140 until 150) image.paint(x, y)

        val rect = CodeGeometry.barRect(image.pixels, 400, 200, 120f, 270f, 80f)

        assertThat(rect).isEqualTo(PixelRect(100f, 40f, 296f, 120f))
    }

    @Test
    fun aBarCodeWithoutHeightGetsAProportionalHeight() {
        val image = Canvas(400, 200)
        for (x in 100 until 300) if ((x - 100) / 4 % 2 == 0) image.paint(x, 80)

        val rect = CodeGeometry.barRect(image.pixels, 400, 200, 100f, 295f, 80f)

        assertThat(rect.bottom - rect.top).isCloseTo(0.15f * (rect.right - rect.left), offset(0.01f))
    }

    @Test
    fun pointsOutsideTheImageDoNotFail() {
        val image = Canvas(10, 10)

        CodeGeometry.barRect(image.pixels, 10, 10, -5f, 50f, 50f)
    }

    @Test
    fun boundsStayInsideTheImage() {
        val bounds = CodeGeometry.normalize(PixelRect(-20f, -20f, 500f, 500f), 100, 200)

        assertThat(bounds).isEqualTo(NormalizedRect.Full)
    }

    @Test
    fun aTinyCodeAtTheEdgeGetsAUsableSizeInsideTheImage() {
        val bounds = CodeGeometry.normalize(PixelRect(99f, 0f, 100f, 1f), 100, 100)

        assertThat(bounds.width).isCloseTo(0.05f, offset(0.001f))
        assertThat(bounds.height).isCloseTo(0.05f, offset(0.001f))
        assertThat(bounds.right).isEqualTo(1f)
        assertThat(bounds.top).isEqualTo(0f)
    }

    @Test
    fun aHighlightFollowsTheLetterbox() {
        // A 100 x 100 image in a 200 x 400 view is 200 x 200 with 100 px bars above and below.
        val rect = CodeGeometry.placeOnView(NormalizedRect(0f, 0f, 0.5f, 0.5f), 100 to 100, 200 to 400, 1f, 0f to 0f)

        assertThat(rect).isEqualTo(PixelRect(0f, 100f, 100f, 200f))
    }

    @Test
    fun aHighlightFollowsZoomAndPan() {
        val rect = CodeGeometry.placeOnView(NormalizedRect(0f, 0f, 0.5f, 0.5f), 100 to 100, 200 to 400, 2f, 10f to -5f)

        assertThat(rect).isEqualTo(PixelRect(-90f, -5f, 110f, 195f))
    }

    private class Canvas(private val width: Int, height: Int) {
        val pixels = IntArray(width * height) { 0xFFFFFFFF.toInt() }

        fun paint(x: Int, y: Int) {
            pixels[y * width + x] = 0xFF000000.toInt()
        }
    }
}
