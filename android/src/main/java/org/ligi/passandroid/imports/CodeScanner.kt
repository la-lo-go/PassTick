package org.ligi.passandroid.imports

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.aztec.AztecReader
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader
import org.ligi.passandroid.model.pass.PassBarCodeFormat

/** ARGB pixels, row by row. */
internal class PixelImage(val pixels: IntArray, val width: Int, val height: Int) {

    /** A copy that is turned clockwise by [degrees], which is a multiple of 90. */
    fun turned(degrees: Int): PixelImage {
        if (degrees == 0) return this
        val quarter = degrees != 180
        val targetWidth = if (quarter) height else width
        val target = IntArray(pixels.size)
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
        val target = IntArray(side * side) { -1 }
        val from = maxOf(left, 0)
        val to = minOf(left + side, width)
        for (y in maxOf(top, 0) until minOf(top + side, height)) {
            pixels.copyInto(target, (y - top) * side + from - left, y * width + from, y * width + to)
        }
        return PixelImage(target, side, side)
    }

    /** True if the square of [radius] around [x] and [y] holds dark and light pixels. */
    fun hasContrast(x: Int, y: Int, radius: Int): Boolean {
        var dark = false
        var light = false
        for (row in maxOf(y - radius, 0) until minOf(y + radius, height) step 2) {
            for (column in maxOf(x - radius, 0) until minOf(x + radius, width) step 2) {
                if ((pixels[row * width + column] shr 8) and 0xFF < 128) dark = true else light = true
                if (dark && light) return true
            }
        }
        return false
    }

    fun inverted() = PixelImage(IntArray(pixels.size) { pixels[it] xor 0x00FFFFFF }, width, height)
}

/** Finds the barcodes of an image and their places. */
internal object CodeScanner {

    private val ROTATIONS = intArrayOf(0, 90, 180, 270)
    private val DECODE_HINTS: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to PassBarCodeFormat.entries.map { it.zxingBarCodeFormat() },
    )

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
        fun add(result: Result, scanned: PixelImage, place: (PixelRect) -> PixelRect) {
            val format = passFormat(result) ?: return
            // The PDF417 reader can turn the image itself. Its points are then in the turned image. One of the
            // four turns of this scan reads the same code upright.
            val readerTurn = result.resultMetadata?.get(ResultMetadataType.ORIENTATION) ?: 0
            if (format == PassBarCodeFormat.PDF_417 && readerTurn != 0) return
            val rect = place(codeRect(format, result, scanned))
            val bounds = CodeGeometry.normalize(rect, image.width, image.height)
            // Two results for one place are the same code.
            if (found.none { it.format == format && it.message == result.text && it.bounds.intersects(bounds) }) {
                found += LocatedCode(format, result.text, pageIndex, bounds)
            }
        }
        for (degrees in ROTATIONS) {
            checkCancelled()
            val turned = image.turned(degrees)
            for (variant in listOf(turned, turned.inverted())) {
                decode(variant).forEach { result ->
                    add(result, variant) { CodeGeometry.unrotate(it, degrees, image.width, image.height) }
                }
            }
        }
        if (tiles) {
            val half = minOf(image.width, image.height) / 2
            // ZXing looks for an Aztec code only at the center of an image, so the windows are close together.
            windows(image, half, half / 4, checkCancelled) { window, left, top ->
                decodeAztec(window)?.let { add(it, window) { rect -> rect.movedBy(left, top) } }
            }
            // A larger Aztec code does not fit in a small window.
            windows(image, half * 2, half / 2, checkCancelled) { window, left, top ->
                decodeAztec(window)?.let { add(it, window) { rect -> rect.movedBy(left, top) } }
            }
            // A dense grid of codes, for example of PDF417, loses codes in the scan of the full image.
            windows(image, half, half / 2, checkCancelled) { window, left, top ->
                decode(window).forEach { add(it, window) { rect -> rect.movedBy(left, top) } }
            }
        }
        return found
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

    private fun NormalizedRect.intersects(other: NormalizedRect) =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    private fun codeRect(format: PassBarCodeFormat, result: Result, image: PixelImage): PixelRect {
        // PDF417 leaves the points of an unreadable guard empty.
        val points = result.resultPoints.filterNotNull().map { it.x to it.y }
        return when {
            points.isEmpty() -> PixelRect(0f, 0f, image.width.toFloat(), image.height.toFloat())
            format.isQuadratic() || format == PassBarCodeFormat.PDF_417 -> CodeGeometry.cornerRect(format, points)
            else -> barRect(image, points)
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
    private fun decode(image: PixelImage): List<Result> {
        val reader = MultiFormatReader().apply { setHints(DECODE_HINTS) }
        return try {
            val source = RGBLuminanceSource(image.width, image.height, image.pixels)
            val binary = BinaryBitmap(HybridBinarizer(source))
            val multiple = GenericMultipleBarcodeReader(reader)
                .decodeMultiple(binary, DECODE_HINTS)
                .filter { passFormat(it) != null }
            if (multiple.isNotEmpty()) multiple else listOf(reader.decode(binary, DECODE_HINTS))
        } catch (error: ReaderException) {
            emptyList()
        } catch (error: RuntimeException) {
            emptyList()
        } finally {
            reader.reset()
        }
    }

    private fun decodeAztec(image: PixelImage): Result? = try {
        val source = RGBLuminanceSource(image.width, image.height, image.pixels)
        AztecReader().decode(BinaryBitmap(HybridBinarizer(source)))
    } catch (error: ReaderException) {
        null
    } catch (error: RuntimeException) {
        null
    }

    private fun passFormat(result: Result): PassBarCodeFormat? =
        PassBarCodeFormat.entries.firstOrNull { it.name == result.barcodeFormat.name }
}
