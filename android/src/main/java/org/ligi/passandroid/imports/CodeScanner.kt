package org.ligi.passandroid.imports

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.Result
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

    fun inverted() = PixelImage(IntArray(pixels.size) { pixels[it] xor 0x00FFFFFF }, width, height)
}

/** Finds the barcodes of an image and their places. */
internal object CodeScanner {

    private val ROTATIONS = intArrayOf(0, 90, 180, 270)
    private val DECODE_HINTS: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to PassBarCodeFormat.entries.map { it.zxingBarCodeFormat() },
    )

    fun scan(image: PixelImage, pageIndex: Int): List<LocatedCode> {
        val found = LinkedHashMap<Pair<PassBarCodeFormat, String>, LocatedCode>()
        for (degrees in ROTATIONS) {
            val turned = image.turned(degrees)
            for (variant in listOf(turned, turned.inverted())) {
                decode(variant).forEach { result ->
                    val format = passFormat(result) ?: return@forEach
                    found.getOrPut(format to result.text) {
                        val rect = codeRect(format, result, variant)
                        val upright = CodeGeometry.unrotate(rect, degrees, image.width, image.height)
                        LocatedCode(format, result.text, pageIndex, CodeGeometry.normalize(upright, image.width, image.height))
                    }
                }
            }
        }
        return found.values.toList()
    }

    private fun codeRect(format: PassBarCodeFormat, result: Result, image: PixelImage): PixelRect {
        // PDF417 leaves the points of an unreadable guard empty.
        val points = result.resultPoints.filterNotNull().map { it.x to it.y }
        return when {
            points.isEmpty() -> PixelRect(0f, 0f, image.width.toFloat(), image.height.toFloat())
            format.isQuadratic() || format == PassBarCodeFormat.PDF_417 -> CodeGeometry.cornerRect(format, points)
            else -> CodeGeometry.barRect(
                image.pixels,
                image.width,
                image.height,
                points.minOf { it.first },
                points.maxOf { it.first },
                points.first().second,
            )
        }
    }

    /** A page can hold several barcodes; the multi reader finds all of them. */
    private fun decode(image: PixelImage): List<Result> {
        val reader = MultiFormatReader().apply { setHints(DECODE_HINTS) }
        return try {
            val source = RGBLuminanceSource(image.width, image.height, image.pixels)
            val binary = BinaryBitmap(HybridBinarizer(source))
            val multiple = GenericMultipleBarcodeReader(reader)
                .decodeMultiple(binary)
                .filter { passFormat(it) != null }
            if (multiple.isNotEmpty()) multiple else listOf(reader.decode(binary))
        } catch (error: ReaderException) {
            emptyList()
        } catch (error: RuntimeException) {
            emptyList()
        } finally {
            reader.reset()
        }
    }

    private fun passFormat(result: Result): PassBarCodeFormat? =
        PassBarCodeFormat.entries.firstOrNull { it.name == result.barcodeFormat.name }
}
