package org.ligi.passandroid.imports

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.aztec.AztecReader
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader
import com.google.zxing.oned.MultiFormatOneDReader
import com.google.zxing.pdf417.PDF417Reader
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/** The dynamic range below which ZXing sees a block as one tone. */
private const val MIN_CONTRAST = 24

/** The luminance of an image, row by row. A grey image needs a quarter of the memory of an ARGB image. */
internal class PixelImage(val pixels: ByteArray, val width: Int, val height: Int) {

    /** A copy that is turned clockwise by [degrees], which is a multiple of 90. */
    fun turned(degrees: Int): PixelImage {
        if (degrees == 0) return this
        val quarter = degrees != 180
        val targetWidth = if (quarter) height else width
        val target = ByteArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = when (degrees) {
                    90 -> x * targetWidth + height - 1 - y
                    180 -> pixels.size - 1 - (y * width + x)
                    else -> (width - 1 - x) * targetWidth + y
                }
                target[index] = pixels[y * width + x]
            }
        }
        return PixelImage(target, targetWidth, if (quarter) width else height)
    }

    /** A square of [side] pixels from [left] and [top]. The part outside the image is white. */
    fun window(left: Int, top: Int, side: Int): PixelImage {
        val target = ByteArray(side * side) { -1 }
        val from = maxOf(left, 0)
        val to = minOf(left + side, width)
        for (y in maxOf(top, 0) until minOf(top + side, height)) {
            pixels.copyInto(target, (y - top) * side + from - left, y * width + from, y * width + to)
        }
        return PixelImage(target, side, side)
    }

    /** True if the square of [radius] around [x] and [y] is not one plain tone. */
    fun hasContrast(x: Int, y: Int, radius: Int): Boolean {
        var lowest = 255
        var highest = 0
        for (row in maxOf(y - radius, 0) until minOf(y + radius, height) step 2) {
            for (column in maxOf(x - radius, 0) until minOf(x + radius, width) step 2) {
                val level = pixels[row * width + column].toInt() and 0xFF
                lowest = minOf(lowest, level)
                highest = maxOf(highest, level)
                if (highest - lowest > MIN_CONTRAST) return true
            }
        }
        return false
    }

    /** Each [factor]th pixel of each [factor]th row. */
    fun reduced(factor: Int): PixelImage {
        if (factor == 1) return this
        val targetWidth = width / factor
        val targetHeight = height / factor
        val target = ByteArray(targetWidth * targetHeight) {
            pixels[(it / targetWidth) * factor * width + (it % targetWidth) * factor]
        }
        return PixelImage(target, targetWidth, targetHeight)
    }

    fun inverted() = PixelImage(ByteArray(pixels.size) { (255 - pixels[it]).toByte() }, width, height)

    fun source(): LuminanceSource = PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false)

    /** The pixels of row [y] from [left] until [right]. */
    fun row(y: Int, left: Int, right: Int): LuminanceSource =
        PlanarYUVLuminanceSource(pixels, width, height, left, y, right - left, 1, false)
}

/** Finds the barcodes of an image and their places. */
internal object CodeScanner {

    private const val MAX_WINDOW_SCAN_WIDTH = 1100
    private val ROTATIONS = intArrayOf(0, 90, 180, 270)

    /** The distances from the decoded row to the rows that can confirm it, as parts of the code width. */
    private val CONFIRMING_ROWS = listOf(0.02f, 0.04f, 0.06f, 0.08f).flatMap { listOf(-it, it) }

    /** The part of the code width on each side of a confirming row. UPC-E codes are lost with 0.15. */
    private const val CONFIRMING_MARGIN = 0.25f
    private val DECODE_HINTS: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to PassBarCodeFormat.entries.map { it.zxingBarCodeFormat() },
    )

    /**
     * Each code of [image] with its place. A code that shows the same message at two places comes twice, but two
     * equal codes that stand near each other can give one result. A code whose place is not known gets the full
     * image. [tiles] also scans overlapping windows, which finds more codes and takes more time. A scan with
     * [tiles] throws after an error of a reader, because it can miss codes. [beforeRead] runs before each read of a
     * reader. [checkCancelled] throws to stop the scan.
     */
    fun scan(
        image: PixelImage,
        pageIndex: Int,
        tiles: Boolean,
        beforeRead: () -> Unit = {},
        checkCancelled: () -> Unit = {},
    ): List<LocatedCode> {
        val reads = Reads(beforeRead)
        val found = mutableListOf<PlacedCode>()
        val unplaced = mutableListOf<LocatedCode>()
        fun add(result: Result, scanned: () -> PixelImage, place: ((PixelRect) -> PixelRect)?) {
            val format = passFormat(result) ?: return
            if (format.isOneDimensional() && !isConfirmed(result, scanned(), reads)) return
            if (place == null) {
                unplaced += LocatedCode(format, result.text, pageIndex, NormalizedRect.Full)
                return
            }
            val rect = place(codeRect(format, result, scanned))
            val bounds = CodeGeometry.normalize(rect, image.width, image.height)
            if (found.none { it.code.shows(format, result.text) && it.code.bounds.samePlace(bounds) }) {
                val line = result.pointBounds()?.let(place) ?: rect
                found += PlacedCode(LocatedCode(format, result.text, pageIndex, bounds), rect, line)
            }
        }
        scanTurns(image, reads, checkCancelled, ::add)
        if (tiles) scanWindows(image, reads, checkCancelled, ::add)
        reads.failure?.takeIf { tiles }?.let { throw it }
        val placed = withoutBarsInPdf417(found)
        return placed + unplaced.distinct().filter { code -> placed.none { it.shows(code.format, code.message) } }
    }

    /** A code with its rectangle and the bounds of its reader points, in pixels of the upright image. */
    private class PlacedCode(val code: LocatedCode, val rect: PixelRect, val line: PixelRect)

    /**
     * A PDF417 code can show bars that a reader of one-dimensional codes takes for a code. The rectangle of such
     * a code can be larger than the PDF417 code, but the line that the reader decoded is inside.
     */
    private fun withoutBarsInPdf417(codes: List<PlacedCode>): List<LocatedCode> {
        val pdf417 = codes.filter { it.code.format == PassBarCodeFormat.PDF_417 }
        return codes
            .filterNot { bars -> bars.code.format.isOneDimensional() && pdf417.any { it.rect.contains(bars.line) } }
            .map { it.code }
    }

    /**
     * True if a second row shows the same code. Text can look like a one-dimensional code in one row, but the bars
     * of a real code are equal in each row. A result without a known row stays.
     */
    private fun isConfirmed(result: Result, image: PixelImage, reads: Reads): Boolean {
        val line = result.pointBounds() ?: return true
        val width = line.right - line.left
        val left = (line.left - width * CONFIRMING_MARGIN).toInt().coerceAtLeast(0)
        val right = (line.right + width * CONFIRMING_MARGIN).toInt().coerceAtMost(image.width)
        return CONFIRMING_ROWS.any { distance ->
            val row = (line.top + width * distance).roundToInt()
            val other = if (row in 0 until image.height) reads.bars(image.row(row, left, right)) else null
            other?.barcodeFormat == result.barcodeFormat && other?.text == result.text
        }
    }

    /** The full image, upright and turned, with normal and inverted luminance. Only one turn is in memory. */
    private fun scanTurns(
        image: PixelImage,
        reads: Reads,
        checkCancelled: () -> Unit,
        add: (Result, () -> PixelImage, ((PixelRect) -> PixelRect)?) -> Unit,
    ) {
        for (degrees in ROTATIONS) {
            checkCancelled()
            val turned = image.turned(degrees)
            fun upright(rect: PixelRect) = CodeGeometry.unrotate(rect, degrees, image.width, image.height)
            fun addFrom(source: LuminanceSource, pixels: () -> PixelImage) {
                // The PDF417 reader can turn the image itself. It turns counterclockwise, and its points are
                // in the turned image.
                reads.pdf417(source).forEach { result ->
                    val readerDegrees = (360 - result.readerTurn()) % 360
                    add(result, pixels) {
                        upright(CodeGeometry.unrotate(it, readerDegrees, turned.width, turned.height))
                    }
                }
                // The turns by 180 and 270 degrees read the other codes again. Only PDF417 needs them.
                if (degrees >= 180) return
                reads.all(source).forEach { result ->
                    // The points of a turned read of a part of the image cannot be mapped back.
                    add(result, pixels, ::upright.takeIf { result.readerTurn() == 0 })
                }
            }
            addFrom(turned.source(), { turned })
            addFrom(turned.source().invert(), turned::inverted)
        }
    }

    /** How far the PDF417 reader turned the image for this result. */
    private fun Result.readerTurn(): Int =
        if (barcodeFormat != BarcodeFormat.PDF_417) 0 else resultMetadata?.get(ResultMetadataType.ORIENTATION) as? Int ?: 0

    private fun scanWindows(
        image: PixelImage,
        reads: Reads,
        checkCancelled: () -> Unit,
        add: (Result, () -> PixelImage, ((PixelRect) -> PixelRect)?) -> Unit,
    ) {
        // The windows scan a smaller copy of a large page, because this is much faster.
        val factor = (minOf(image.width, image.height) + MAX_WINDOW_SCAN_WIDTH - 1) / MAX_WINDOW_SCAN_WIDTH
        val small = image.reduced(factor)
        val half = minOf(small.width, small.height) / 2
        fun addAt(result: Result, window: PixelImage, left: Int, top: Int) {
            fun onPage(rect: PixelRect) = rect.movedBy(left, top).scaledBy(factor)
            add(result, { window }, ::onPage.takeIf { result.readerTurn() == 0 })
        }
        fun addAztec(window: PixelImage, left: Int, top: Int) {
            reads.aztec(window)?.let { addAt(it, window, left, top) }
        }
        // ZXing looks for an Aztec code only at the center of an image, so the windows are close together.
        windows(small, half, half / 4, checkCancelled, ::addAztec)
        // A larger Aztec code does not fit in a small window.
        windows(small, half * 2, half / 2, checkCancelled, ::addAztec)
        // A dense grid of codes, for example of PDF417, loses codes in the scan of the full image.
        windows(small, half, half / 2, checkCancelled) { window, left, top ->
            reads.all(window.source()).forEach { addAt(it, window, left, top) }
        }
    }

    /** Calls [scan] with each window whose center is on the image and is not blank. */
    private fun windows(
        image: PixelImage,
        side: Int,
        step: Int,
        checkCancelled: () -> Unit,
        scan: (window: PixelImage, left: Int, top: Int) -> Unit,
    ) {
        if (step < 1) return
        for (y in step / 2 until image.height step step) {
            for (x in step / 2 until image.width step step) {
                checkCancelled()
                if (image.hasContrast(x, y, step / 2)) {
                    val left = x - side / 2
                    val top = y - side / 2
                    scan(image.window(left, top, side), left, top)
                }
            }
        }
    }

    private fun PixelRect.movedBy(x: Int, y: Int) = PixelRect(left + x, top + y, right + x, bottom + y)

    private fun PixelRect.scaledBy(factor: Int) = PixelRect(left * factor, top * factor, right * factor, bottom * factor)

    private fun LocatedCode.shows(format: PassBarCodeFormat, message: String) =
        this.format == format && this.message == message

    /** Two results are one code if one rectangle holds the center of the other. */
    private fun NormalizedRect.samePlace(other: NormalizedRect) = holdsCenterOf(other) || other.holdsCenterOf(this)

    private fun NormalizedRect.holdsCenterOf(other: NormalizedRect) =
        (other.left + other.right) / 2 in left..right && (other.top + other.bottom) / 2 in top..bottom

    private fun PixelRect.contains(other: PixelRect) =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom

    private fun PassBarCodeFormat.isOneDimensional() = !isQuadratic() && this != PassBarCodeFormat.PDF_417

    /** PDF417 leaves the points of an unreadable guard empty. */
    private fun Result.points() = resultPoints.filterNotNull().map { it.x to it.y }

    private fun Result.pointBounds(): PixelRect? = points().takeIf { it.isNotEmpty() }?.let { points ->
        PixelRect(points.minOf { it.first }, points.minOf { it.second }, points.maxOf { it.first }, points.maxOf { it.second })
    }

    private fun codeRect(format: PassBarCodeFormat, result: Result, image: () -> PixelImage): PixelRect {
        val points = result.points()
        return when {
            points.isEmpty() -> image().let { PixelRect(0f, 0f, it.width.toFloat(), it.height.toFloat()) }
            format == PassBarCodeFormat.QR_CODE -> image().let { CodeGeometry.qrRect(it.pixels, it.width, it.height, points) }
            format.isQuadratic() || format == PassBarCodeFormat.PDF_417 -> CodeGeometry.cornerRect(format, points)
            else -> barRect(image(), points)
        }
    }

    private fun barRect(image: PixelImage, points: List<Pair<Float, Float>>) = CodeGeometry.barRect(
        image.pixels,
        image.width,
        image.height,
        points.minOf { it.first },
        points.maxOf { it.first },
        points.first().second,
    )

    /** The reads of one scan. It keeps the first error of a reader. "Not found" is not an error. */
    private class Reads(private val beforeRead: () -> Unit) {
        var failure: RuntimeException? = null
            private set

        /** A page can hold several barcodes; the multi reader finds all of them. */
        fun all(source: LuminanceSource): List<Result> = read(emptyList()) {
            val reader = MultiFormatReader().apply { setHints(DECODE_HINTS) }
            val binary = BinaryBitmap(HybridBinarizer(source))
            val multiple = GenericMultipleBarcodeReader(reader)
                .decodeMultiple(binary, DECODE_HINTS)
                .filter { passFormat(it) != null }
            multiple.ifEmpty { listOf(reader.decode(binary, DECODE_HINTS)) }
        }

        /** Reads the whole image, so the points of each result have a known place. */
        fun pdf417(source: LuminanceSource): List<Result> = read(emptyList()) {
            PDF417Reader().decodeMultiple(BinaryBitmap(HybridBinarizer(source)), DECODE_HINTS).toList()
        }

        /** Reads a one-dimensional code. */
        fun bars(source: LuminanceSource): Result? = read(null) {
            MultiFormatOneDReader(DECODE_HINTS).decode(BinaryBitmap(HybridBinarizer(source)), DECODE_HINTS)
        }

        fun aztec(image: PixelImage): Result? = read(null) {
            AztecReader().decode(BinaryBitmap(HybridBinarizer(image.source())))
        }

        private fun <T> read(nothing: T, block: () -> T): T = try {
            beforeRead()
            block()
        } catch (error: ReaderException) {
            nothing
        } catch (error: CancellationException) {
            throw error
        } catch (error: RuntimeException) {
            failure = failure ?: error
            nothing
        }
    }

    private fun passFormat(result: Result): PassBarCodeFormat? =
        PassBarCodeFormat.entries.firstOrNull { it.name == result.barcodeFormat.name }
}
