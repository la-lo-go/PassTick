package org.ligi.passandroid.imports

import org.ligi.passandroid.model.pass.PassBarCodeFormat
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** A rectangle in the pixels of an image or a view. */
internal data class PixelRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Turns the result points of the barcode reader into rectangles that cover the visible code. */
internal object CodeGeometry {

    // A QR result holds the finder centers. They are 3.5 modules inside the edge of at least 21 modules.
    private const val QR_PADDING = 0.25f
    private const val CORNER_PADDING = 0.06f
    // The half width of a finder pattern is at most a quarter of the side, plus room for the change after it.
    private const val FINDER_REACH = 0.35f
    private const val MIN_SIZE = 0.05f
    private const val MIN_BAR_ASPECT = 0.15f
    private const val MAX_ROW_MISMATCH = 0.2f

    /** The rectangle of a two-dimensional code from the points near its corners. */
    fun cornerRect(format: PassBarCodeFormat, points: List<Pair<Float, Float>>): PixelRect {
        val left = points.minOf { it.first }
        val top = points.minOf { it.second }
        val right = points.maxOf { it.first }
        val bottom = points.maxOf { it.second }
        val padding = if (format == PassBarCodeFormat.QR_CODE) QR_PADDING else CORNER_PADDING
        val dx = (right - left) * padding
        val dy = (bottom - top) * padding
        return PixelRect(left - dx, top - dy, right + dx, bottom + dy)
    }

    /**
     * The rectangle of a QR code. The first three points are the centers of the finder patterns, and one of them
     * is the top left one. The centers grow by the measured half width of a finder pattern, which is 3.5 modules.
     */
    fun qrRect(pixels: ByteArray, width: Int, height: Int, points: List<Pair<Float, Float>>): PixelRect {
        val finders = points.take(3)
        // The longest distance is the diagonal. A shorter one is a side, at least 14 modules.
        val side = finders.flatMap { a -> finders.map { b -> hypot(a.first - b.first, a.second - b.second) } }
            .maxOrNull()?.div(sqrt(2f)) ?: 0f
        val halves = finders.flatMap { (x, y) ->
            listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1).mapNotNull { (dx, dy) ->
                val line = (0..(side * FINDER_REACH).toInt()).map { step ->
                    val column = (x.toInt() + dx * step).coerceIn(0, width - 1)
                    val row = (y.toInt() + dy * step).coerceIn(0, height - 1)
                    luminance(pixels[row * width + column])
                }
                finderEdge(line)
            }
        }.sorted()
        if (halves.isEmpty()) return cornerRect(PassBarCodeFormat.QR_CODE, points)
        val half = halves[halves.size / 2]
        return PixelRect(
            points.minOf { it.first } - half,
            points.minOf { it.second } - half,
            points.maxOf { it.first } + half,
            points.maxOf { it.second } + half,
        )
    }

    /** The distance from a finder center to its outer edge: the third change between dark and light. */
    private fun finderEdge(line: List<Int>): Float? {
        if (line.isEmpty()) return null
        val threshold = (line.min() + line.max()) / 2
        val changes = (1 until line.size).filter { (line[it] < threshold) != (line[it - 1] < threshold) }
        return changes.getOrNull(2)?.toFloat()
    }

    /**
     * The rectangle of a one-dimensional code from the horizontal line that the reader decoded. The ends grow to
     * the quiet zone. The rows above and below belong to the code while they show the same bars.
     */
    fun barRect(pixels: ByteArray, width: Int, height: Int, x1: Float, x2: Float, y: Float): PixelRect {
        val row = y.toInt().coerceIn(0, height - 1)
        val start = x1.toInt().coerceIn(0, width - 1)
        val end = x2.toInt().coerceIn(start, width - 1)
        val levels = (start..end).map { luminance(pixels[row * width + it]) }
        val threshold = (levels.min() + levels.max()) / 2
        fun dark(x: Int, atRow: Int) = luminance(pixels[atRow * width + x]) < threshold

        // A space inside a code has at most 4 modules, a quiet zone about 10.
        var longestSpace = 0
        var space = 0
        for (x in start..end) {
            space = if (dark(x, row)) 0 else space + 1
            longestSpace = maxOf(longestSpace, space)
        }
        val maxSpace = maxOf(longestSpace * 2, 2)
        fun edge(from: Int, step: Int): Int {
            var x = from
            var lastBar = from
            while (x in 0 until width && abs(x - lastBar) <= maxSpace) {
                if (dark(x, row)) lastBar = x
                x += step
            }
            return lastBar
        }
        val left = edge(start, -1)
        val right = edge(end, 1) + 1

        fun sameBars(atRow: Int): Boolean =
            (left until right).count { dark(it, atRow) != dark(it, row) } <= (right - left) * MAX_ROW_MISMATCH
        var top = row
        while (top > 0 && sameBars(top - 1)) top--
        var bottom = row + 1
        while (bottom < height && sameBars(bottom)) bottom++

        // A tilted or damaged code stops the rows early.
        val missing = ((right - left) * MIN_BAR_ASPECT - (bottom - top)).coerceAtLeast(0f)
        return PixelRect(left.toFloat(), top - missing / 2, right.toFloat(), bottom + missing / 2)
    }

    private fun luminance(pixel: Byte): Int = pixel.toInt() and 0xFF

    /**
     * Maps a rectangle from a scan that was turned clockwise by [degrees] back to the upright image of
     * [width] x [height] pixels.
     */
    fun unrotate(rect: PixelRect, degrees: Int, width: Int, height: Int): PixelRect = when (degrees) {
        90 -> PixelRect(rect.top, height - rect.right, rect.bottom, height - rect.left)
        180 -> PixelRect(width - rect.right, height - rect.bottom, width - rect.left, height - rect.top)
        270 -> PixelRect(width - rect.bottom, rect.left, width - rect.top, rect.right)
        else -> rect
    }

    fun normalize(rect: PixelRect, width: Int, height: Int): NormalizedRect {
        val (left, right) = span(rect.left / width, rect.right / width)
        val (top, bottom) = span(rect.top / height, rect.bottom / height)
        return NormalizedRect(left, top, right, bottom)
    }

    /** Clamps to 0..1 and keeps at least [MIN_SIZE]. */
    private fun span(from: Float, to: Float): Pair<Float, Float> {
        val low = from.coerceIn(0f, 1f)
        val high = to.coerceIn(0f, 1f)
        if (high - low >= MIN_SIZE) return low to high
        val start = ((low + high - MIN_SIZE) / 2).coerceIn(0f, 1f - MIN_SIZE)
        return start to start + MIN_SIZE
    }

    /**
     * The place of [bounds] in a view that shows the image with `ContentScale.Fit`, then scales it around the
     * view center and moves it by [pan].
     */
    fun placeOnView(
        bounds: NormalizedRect,
        image: Pair<Int, Int>,
        view: Pair<Int, Int>,
        scale: Float,
        pan: Pair<Float, Float>,
    ): PixelRect {
        val fit = minOf(view.first.toFloat() / image.first, view.second.toFloat() / image.second)
        val width = image.first * fit * scale
        val height = image.second * fit * scale
        val left = (view.first - width) / 2 + pan.first
        val top = (view.second - height) / 2 + pan.second
        return PixelRect(
            left + bounds.left * width,
            top + bounds.top * height,
            left + bounds.right * width,
            top + bounds.bottom * height,
        )
    }
}
