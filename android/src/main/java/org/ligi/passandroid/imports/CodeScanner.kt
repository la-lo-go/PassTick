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
import org.ligi.passandroid.model.pass.PassBarCodeFormat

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
}

/** Finds the barcodes of an image and their places. */
internal object CodeScanner {

    private const val MAX_WINDOW_SCAN_WIDTH = 1100
    private val ROTATIONS = intArrayOf(0, 90, 180, 270)
    private val DECODE_HINTS: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to PassBarCodeFormat.entries.map { it.zxingBarCodeFormat() },
    )

    private val PDF_417_HINTS = DECODE_HINTS + (DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.PDF_417))

    /**
     * Each code of [image] with its place. A code that shows the same message at two places comes twice.
     * [tiles] also scans overlapping windows, which finds more codes and takes more time.
     * [checkCancelled] throws to stop the scan.
     */
    fun scan(
        image: PixelImage,
        pageIndex: Int,
        tiles: Boolean,
        checkCancelled: () -> Unit = {},
    ): List<LocatedCode> {
        val found = mutableListOf<LocatedCode>()
        fun add(result: Result, scanned: () -> PixelImage, place: (PixelRect) -> PixelRect) {
            val format = passFormat(result) ?: return
            // The PDF417 reader can turn the image itself. Its points are then in the turned image. One of the
            // four turns of this scan reads the same code upright.
            val readerTurn = result.resultMetadata?.get(ResultMetadataType.ORIENTATION) ?: 0
            if (format == PassBarCodeFormat.PDF_417 && readerTurn != 0) return
            val rect = place(codeRect(format, result, scanned))
            val bounds = CodeGeometry.normalize(rect, image.width, image.height)
            // Two results for one place are the same code.
            if (found.none { it.format == format && it.message == result.text && it.bounds.samePlace(bounds) }) {
                found += LocatedCode(format, result.text, pageIndex, bounds)
            }
        }
        scanTurns(image, checkCancelled, ::add)
        if (tiles) scanWindows(image, checkCancelled, ::add)
        return found
    }

    /** The full image, upright and turned, with normal and inverted luminance. Only one turn is in memory. */
    private fun scanTurns(
        image: PixelImage,
        checkCancelled: () -> Unit,
        add: (Result, () -> PixelImage, (PixelRect) -> PixelRect) -> Unit,
    ) {
        for (degrees in ROTATIONS) {
            checkCancelled()
            val turned = image.turned(degrees)
            // The turns by 180 and 270 degrees read the other codes again. Only the PDF417 reader needs them.
            val hints = if (degrees < 180) DECODE_HINTS else PDF_417_HINTS
            fun addFrom(source: LuminanceSource, pixels: () -> PixelImage) = decode(source, hints).forEach { result ->
                add(result, pixels) { CodeGeometry.unrotate(it, degrees, image.width, image.height) }
            }
            addFrom(turned.source(), { turned })
            addFrom(turned.source().invert(), turned::inverted)
        }
    }

    private fun scanWindows(
        image: PixelImage,
        checkCancelled: () -> Unit,
        add: (Result, () -> PixelImage, (PixelRect) -> PixelRect) -> Unit,
    ) {
        // The windows scan a smaller copy of a large page, because this is much faster.
        val factor = (minOf(image.width, image.height) + MAX_WINDOW_SCAN_WIDTH - 1) / MAX_WINDOW_SCAN_WIDTH
        val small = image.reduced(factor)
        val half = minOf(small.width, small.height) / 2
        fun addAt(result: Result, window: PixelImage, left: Int, top: Int) = add(result, { window }) { rect ->
            val moved = rect.movedBy(left, top)
            PixelRect(moved.left * factor, moved.top * factor, moved.right * factor, moved.bottom * factor)
        }
        fun addAztec(window: PixelImage, left: Int, top: Int) {
            decodeAztec(window)?.let { addAt(it, window, left, top) }
        }
        // ZXing looks for an Aztec code only at the center of an image, so the windows are close together.
        windows(small, half, half / 4, checkCancelled, ::addAztec)
        // A larger Aztec code does not fit in a small window.
        windows(small, half * 2, half / 2, checkCancelled, ::addAztec)
        // A dense grid of codes, for example of PDF417, loses codes in the scan of the full image.
        windows(small, half, half / 2, checkCancelled) { window, left, top ->
            decode(window.source()).forEach { addAt(it, window, left, top) }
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

    /** Two results are one code if one rectangle holds the center of the other. */
    private fun NormalizedRect.samePlace(other: NormalizedRect) = holdsCenterOf(other) || other.holdsCenterOf(this)

    private fun NormalizedRect.holdsCenterOf(other: NormalizedRect) =
        (other.left + other.right) / 2 in left..right && (other.top + other.bottom) / 2 in top..bottom

    private fun codeRect(format: PassBarCodeFormat, result: Result, image: () -> PixelImage): PixelRect {
        // PDF417 leaves the points of an unreadable guard empty.
        val points = result.resultPoints.filterNotNull().map { it.x to it.y }
        return when {
            points.isEmpty() -> image().let { PixelRect(0f, 0f, it.width.toFloat(), it.height.toFloat()) }
            format == PassBarCodeFormat.QR_CODE -> image().let { CodeGeometry.qrRect(it.pixels, it.width, it.height, points) }
            format.isQuadratic() || format == PassBarCodeFormat.PDF_417 -> CodeGeometry.cornerRect(format, points)
            else -> barRect(image(), points)
        }
    }

    private fun barRect(image: PixelImage, points: List<Pair<Float, Float>>): PixelRect {
        val width = points.maxOf { it.first } - points.minOf { it.first }
        val height = points.maxOf { it.second } - points.minOf { it.second }
        // The reader turns the image to read a turned code. Its line of points is then vertical.
        if (height > width) {
            val turned = points.map { (x, y) -> image.height - 1 - y to x }
            return CodeGeometry.unrotate(barRect(image.turned(90), turned), 90, image.width, image.height)
        }
        return CodeGeometry.barRect(
            image.pixels,
            image.width,
            image.height,
            points.minOf { it.first },
            points.maxOf { it.first },
            points.first().second,
        )
    }

    /** A page can hold several barcodes; the multi reader finds all of them. */
    private fun decode(source: LuminanceSource, hints: Map<DecodeHintType, Any> = DECODE_HINTS): List<Result> {
        val reader = MultiFormatReader().apply { setHints(hints) }
        return try {
            val binary = BinaryBitmap(HybridBinarizer(source))
            val multiple = GenericMultipleBarcodeReader(reader)
                .decodeMultiple(binary, hints)
                .filter { passFormat(it) != null }
            if (multiple.isNotEmpty()) multiple else listOf(reader.decode(binary, hints))
        } catch (error: ReaderException) {
            emptyList()
        } catch (error: RuntimeException) {
            emptyList()
        } finally {
            reader.reset()
        }
    }

    private fun decodeAztec(image: PixelImage): Result? = try {
        AztecReader().decode(BinaryBitmap(HybridBinarizer(image.source())))
    } catch (error: ReaderException) {
        null
    } catch (error: RuntimeException) {
        null
    }

    private fun passFormat(result: Result): PassBarCodeFormat? =
        PassBarCodeFormat.entries.firstOrNull { it.name == result.barcodeFormat.name }
}
