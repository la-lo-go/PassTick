package org.ligi.passandroid.imports

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset.offset
import org.junit.Test
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import java.util.Random
import kotlin.coroutines.cancellation.CancellationException

/**
 * Failures covered: a 1D code away from the middle row, several 1D codes, a grid, an Aztec code away from the
 * center, Aztec beside QR, a PDF417 grid, a wrong rectangle for a turned 1D code, one result for two places,
 * two results for one place, a tile scan in the import, a scan that does not stop, a code that is read from text or
 * from a PDF417 code, a real code that is lost because it has short bars.
 */
class CodeScannerTest {

    private class Drawn(
        val message: String,
        val format: BarcodeFormat,
        val x: Int,
        val y: Int,
        width: Int,
        height: Int = width,
        val turn: Int = 0,
        dark: Byte = BLACK,
        light: Byte = WHITE,
    ) {
        private val dark = dark
        private val matrix = MultiFormatWriter().encode(message, format, width, height, mapOf(EncodeHintType.MARGIN to 0))
        private val image = PixelImage(
            ByteArray(matrix.width * matrix.height) { if (matrix[it % matrix.width, it / matrix.width]) dark else light },
            matrix.width,
            matrix.height,
        ).turned(turn)

        fun draw(page: PixelImage) {
            for (row in 0 until image.height) {
                image.pixels.copyInto(page.pixels, (y + row) * page.width + x, row * image.width, (row + 1) * image.width)
            }
        }

        /** The area of the bars or modules on the page. */
        fun bounds(page: PixelImage): NormalizedRect {
            val dark = image.pixels.indices.filter { image.pixels[it] == this.dark }
            return NormalizedRect(
                (x + dark.minOf { it % image.width }).toFloat() / page.width,
                (y + dark.minOf { it / image.width }).toFloat() / page.height,
                (x + dark.maxOf { it % image.width } + 1).toFloat() / page.width,
                (y + dark.maxOf { it / image.width } + 1).toFloat() / page.height,
            )
        }
    }

    private fun page(vararg codes: Drawn, width: Int = 800, height: Int = 1100, background: Byte = WHITE): PixelImage {
        val page = PixelImage(ByteArray(width * height) { background }, width, height)
        codes.forEach { it.draw(page) }
        return page
    }

    /** Lines of digits in a font of 5 x 7 pixels. */
    private fun digits(seed: Long): PixelImage {
        val random = Random(seed)
        val page = page()
        var top = 40
        while (top < 1000) {
            val scale = 2 + random.nextInt(5)
            for (left in 40 until 760 - 6 * scale step 6 * scale) {
                page.drawDigit(DIGITS[random.nextInt(DIGITS.size)], left, top, scale)
            }
            top += 11 * scale
        }
        return page
    }

    private fun PixelImage.drawDigit(glyph: String, left: Int, top: Int, scale: Int) {
        for (y in 0 until 7 * scale) {
            val row = glyph.substring(y / scale * 2, y / scale * 2 + 2).toInt(16)
            for (x in 0 until 5 * scale) {
                if (row shr (4 - x / scale) and 1 == 1) pixels[(top + y) * width + left + x] = BLACK
            }
        }
    }

    private fun bar(message: String, x: Int, y: Int, width: Int = 320, turn: Int = 0) =
        Drawn(message, BarcodeFormat.CODE_128, x, y, width, 90, turn)

    private fun assertFinds(codes: List<LocatedCode>, page: PixelImage, vararg drawn: Drawn) {
        assertThat(codes.map { it.message }).containsExactlyInAnyOrder(*drawn.map { it.message }.toTypedArray())
        drawn.forEach { expected ->
            val actual = codes.single { it.message == expected.message }.bounds
            val bounds = expected.bounds(page)
            assertThat(actual.left).describedAs("left of %s", expected.message).isCloseTo(bounds.left, offset(0.03f))
            assertThat(actual.top).describedAs("top of %s", expected.message).isCloseTo(bounds.top, offset(0.03f))
            assertThat(actual.right).describedAs("right of %s", expected.message).isCloseTo(bounds.right, offset(0.03f))
            assertThat(actual.bottom).describedAs("bottom of %s", expected.message).isCloseTo(bounds.bottom, offset(0.03f))
        }
    }

    private fun assertScan(tiles: Boolean, vararg drawn: Drawn) {
        val page = page(*drawn)
        assertFinds(CodeScanner.scan(page, 0, tiles), page, *drawn)
    }

    @Test
    fun aBarCodeInTheUpperQuarterIsFound() = assertScan(false, bar("UPPER-128", 240, 150))

    @Test
    fun barCodesAtOneQuarterAndThreeQuartersAreFound() =
        assertScan(false, bar("FIRST-128", 240, 230), bar("SECOND-128", 240, 780))

    @Test
    fun aGridOfBarCodesIsFound() = assertScan(
        false,
        bar("A-128", 40, 200),
        bar("B-128", 440, 200),
        bar("C-128", 40, 750),
        bar("D-128", 440, 750),
    )

    @Test
    fun aTurnedBarCodeHasItsOwnRectangle() = assertScan(false, bar("TURNED-128", 150, 300, turn = 90))

    @Test
    fun anAztecCodeAwayFromTheCenterIsFound() {
        val corner = Drawn("aztec-corner", BarcodeFormat.AZTEC, 50, 60, 110)

        assertScan(true, corner)
        assertThat(CodeScanner.scan(page(corner), 0, false)).isEmpty()
    }

    @Test
    fun aLargeAztecCodeAwayFromTheCenterIsFound() = assertScan(true, Drawn("aztec-large", BarcodeFormat.AZTEC, 60, 620, 380))

    @Test
    fun aQrCodeAndAnAztecCodeAreBothFound() = assertScan(
        true,
        Drawn("qr-beside", BarcodeFormat.QR_CODE, 80, 120, 220),
        Drawn("aztec-beside", BarcodeFormat.AZTEC, 500, 800, 160),
    )

    @Test
    fun aPdf417GridIsFound() {
        val codes = listOf(40 to 100, 440 to 100, 40 to 480, 440 to 480, 40 to 860, 440 to 860)
            .mapIndexed { index, (x, y) -> Drawn("PDF417-TICKET-$index", BarcodeFormat.PDF_417, x, y, 300, 100) }

        assertScan(true, *codes.toTypedArray())
    }

    @Test
    fun aCodeOfALargePageKeepsItsPlace() {
        val aztec = Drawn("aztec-wide-page", BarcodeFormat.AZTEC, 150, 200, 300)
        val page = page(aztec, width = 2048, height = 2896)

        assertFinds(CodeScanner.scan(page, 0, true), page, aztec)
    }

    @Test
    fun aTurnedPdf417CodeComesOnce() =
        assertScan(true, Drawn("PDF417-TURNED", BarcodeFormat.PDF_417, 200, 300, 300, 100, turn = 90))

    @Test
    fun theSameMessageAtTwoPlacesStaysTwoCodes() {
        val page = page(
            Drawn("twice", BarcodeFormat.QR_CODE, 80, 120, 220),
            Drawn("twice", BarcodeFormat.QR_CODE, 480, 800, 220),
        )

        val codes = CodeScanner.scan(page, 0, true)

        assertThat(codes).hasSize(2)
        assertThat(codes.map { it.bounds.top }.sorted()).satisfies({ tops -> assertThat(tops[1] - tops[0]).isGreaterThan(0.5f) })
    }

    @Test
    fun eachFormatIsReadAtEachTurn() {
        val messages = mapOf(
            BarcodeFormat.QR_CODE to "ticket-1",
            BarcodeFormat.AZTEC to "ticket-1",
            BarcodeFormat.DATA_MATRIX to "ticket-1",
            BarcodeFormat.PDF_417 to "ticket-1",
            BarcodeFormat.CODE_128 to "ticket-1",
            BarcodeFormat.CODE_39 to "TICKET1",
            BarcodeFormat.CODE_93 to "TICKET1",
            BarcodeFormat.CODABAR to "1234567",
            BarcodeFormat.ITF to "12345678",
            BarcodeFormat.EAN_8 to "96385074",
            BarcodeFormat.EAN_13 to "5901234123457",
            BarcodeFormat.UPC_A to "036000291452",
            BarcodeFormat.UPC_E to "01234565",
        )
        val missed = messages.flatMap { (format, message) ->
            val square = format in setOf(BarcodeFormat.QR_CODE, BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX)
            listOf(0, 90, 180, 270).filter { turn ->
                val drawn = Drawn(message, format, 200, 300, 330, if (square) 330 else 110, turn)
                CodeScanner.scan(page(drawn), 0, false).none { it.message.trim('A', 'B', 'C', 'D').contains(message) }
            }.map { "$format at $it" }
        }

        assertThat(missed).isEmpty()
    }

    // The counts for a scan without tiles are those of the scan at 400de669.
    @Test
    fun severalPdf417CodesAreReadAtEachTurn() {
        val column = List(3) { 300 to 150 + it * 700 }
        val grid = List(6) { 100 + it % 2 * 750 to 150 + it / 2 * 700 }
        val cases = listOf(column to listOf(3, 3, 3, 3), grid to listOf(6, 6, 6, 5))

        cases.forEach { (places, minimum) ->
            listOf(0, 90, 180, 270).forEachIndexed { index, turn ->
                val codes = places.mapIndexed { i, (x, y) ->
                    Drawn("PDF417-TICKET-$i", BarcodeFormat.PDF_417, x, y, 500, 170, turn)
                }
                val page = page(*codes.toTypedArray(), width = 1600, height = 2264)
                val name = "${places.size} codes at $turn"
                val fast = CodeScanner.scan(page, 0, false)
                val full = CodeScanner.scan(page, 0, true)

                assertThat(fast.map { it.message }.distinct().size).describedAs(name).isGreaterThanOrEqualTo(minimum[index])
                assertThat(full.map { it.message }).describedAs(name)
                    .containsExactlyInAnyOrder(*codes.map { it.message }.toTypedArray())
                codes.forEach { drawn ->
                    val bounds = full.single { it.message == drawn.message }.bounds
                    val expected = drawn.bounds(page)
                    assertThat((bounds.left + bounds.right) / 2).describedAs("$name x")
                        .isBetween(expected.left, expected.right)
                    assertThat((bounds.top + bounds.bottom) / 2).describedAs("$name y")
                        .isBetween(expected.top, expected.bottom)
                    assertThat(bounds.width * bounds.height).describedAs("$name size")
                        .isLessThan(2 * expected.width * expected.height)
                }
            }
        }
    }

    @Test
    fun aGreyAztecCodeAwayFromTheCenterIsFound() =
        assertScan(true, Drawn("aztec-grey", BarcodeFormat.AZTEC, 60, 80, 110, dark = 140.toByte()))

    @Test
    fun anAztecCodeOnADarkPageIsFound() {
        val aztec = Drawn("aztec-dark", BarcodeFormat.AZTEC, 60, 80, 220, dark = 20, light = 120)
        val page = page(aztec, background = 120)

        assertFinds(CodeScanner.scan(page, 0, true), page, aztec)
    }

    @Test
    fun aReaderErrorFailsAFullScanAndKeepsTheCodesOfAFastScan() {
        val page = page(Drawn("kept", BarcodeFormat.QR_CODE, 200, 300, 300))
        var reads = 0
        val failLater = { if (++reads == 3) throw IllegalStateException("reader") }

        assertThat(CodeScanner.scan(page, 0, false, beforeRead = failLater).map { it.message }).containsExactly("kept")
        reads = 0
        assertThat(runCatching { CodeScanner.scan(page, 0, true, beforeRead = failLater) }.isFailure).isTrue()
    }

    @Test
    fun equalDenseQrCodesCloseToEachOtherStayTwoCodes() {
        val message = "https://tickets.example.com/validate?order=1234567890&seat=A12&token=".padEnd(200, 'x')

        listOf(20, 60, 100).forEach { gap ->
            val codes = listOf(100, 600 + gap).map { Drawn(message, BarcodeFormat.QR_CODE, it, 400, 500) }
            val page = page(*codes.toTypedArray(), width = 1600, height = 2264)

            val found = CodeScanner.scan(page, 0, true).sortedBy { it.bounds.left }

            assertThat(found).describedAs("gap $gap").hasSize(2)
            found.zip(codes).forEach { (code, drawn) ->
                assertThat(code.bounds.left).describedAs("gap $gap").isCloseTo(drawn.bounds(page).left, offset(0.01f))
                assertThat(code.bounds.right).describedAs("gap $gap").isCloseTo(drawn.bounds(page).right, offset(0.01f))
            }
        }
    }

    @Test
    fun aBarCodeReadInAPdf417CodeIsDropped() {
        val pdf417 = Drawn("T1-PDF417", BarcodeFormat.PDF_417, 300, 400, 500, 170)
        val beside = bar("BAR-BESIDE", 1000, 440, 450)

        listOf(arrayOf(pdf417), arrayOf(pdf417, beside)).forEach { drawn ->
            val page = page(*drawn, width = 1600, height = 2264)
            listOf(false, true).forEach { tiles ->
                assertThat(CodeScanner.scan(page, 0, tiles).map { it.message }).describedAs("tiles $tiles")
                    .containsExactlyInAnyOrder(*drawn.map { it.message }.toTypedArray())
            }
        }
    }

    // Each of these pages gave a code when one row of a one-dimensional code was sufficient.
    @Test
    fun textIsNotACode() {
        listOf(12L, 27L, 28L, 59L).forEach { seed ->
            listOf(false, true).forEach { tiles ->
                assertThat(CodeScanner.scan(digits(seed), 0, tiles)).describedAs("page $seed, tiles $tiles").isEmpty()
            }
        }
    }

    @Test
    fun aBarCodeWithShortBarsIsFound() = listOf(14, 18, 24, 30).forEach { height ->
        assertScan(false, Drawn("SHORT-128", BarcodeFormat.CODE_128, 240, 503, 320, height))
    }

    @Test
    fun aBarCodeBesideAPdf417CodeStays() {
        val page = page(Drawn("PDF417-BESIDE", BarcodeFormat.PDF_417, 100, 150, 500, 170), bar("BAR-BESIDE", 240, 700))

        assertThat(CodeScanner.scan(page, 0, true).map { it.message })
            .containsExactlyInAnyOrder("PDF417-BESIDE", "BAR-BESIDE")
    }

    @Test
    fun aCancelledScanStops() {
        var checks = 0

        val result = runCatching {
            CodeScanner.scan(page(), 0, true) { if (++checks == 3) error("cancelled") }
        }

        assertThat(result.isFailure).isTrue()
        assertThat(checks).isEqualTo(3)
    }

    @Test
    fun aCancelledReadIsNotAReaderError() {
        var reads = 0

        val result = runCatching {
            CodeScanner.scan(page(), 0, false, beforeRead = { reads++; throw CancellationException() })
        }

        assertThat(result.exceptionOrNull()).isInstanceOf(CancellationException::class.java)
        assertThat(reads).isEqualTo(1)
    }

    private companion object {
        const val BLACK: Byte = 0
        const val WHITE: Byte = -1

        /** The digits 0 to 9: seven rows, two hexadecimal characters for each row. */
        val DIGITS = listOf(
            "0E11131519110E", "040C040404040E", "0E11010204081F", "1F02040201110E", "02060A121F0202",
            "1F101E0101110E", "0608101E11110E", "1F010204080808", "0E11110E11110E", "0E11110F01020C",
        )
    }
}
