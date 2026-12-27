package org.ligi.passandroid.imports.ocr

import kotlin.math.hypot

/** ARGB pixels, row by row. It has no Android type, so the JVM can test the text recognition. */
internal class ColorImage(val pixels: IntArray, val width: Int, val height: Int) {

    /**
     * The part of the image in [box], scaled to [targetWidth] by [targetHeight], as planes of blue, green, and red.
     * The models learned from images in this order. The planes are [paddedWidth] wide, with zeros after the image.
     */
    fun toPlanes(
        box: TextBox,
        targetWidth: Int,
        targetHeight: Int,
        scaling: ChannelScaling,
        paddedWidth: Int = targetWidth,
    ): FloatArray {
        val planes = FloatArray(CHANNELS * paddedWidth * targetHeight)
        for (y in 0 until targetHeight) {
            val down = (y + 0.5f) / targetHeight * box.height
            for (x in 0 until targetWidth) {
                val along = (x + 0.5f) / targetWidth * box.width
                val sourceX = box.left + along * box.directionX - down * box.directionY - 0.5f
                val sourceY = box.top + along * box.directionY + down * box.directionX - 0.5f
                for (channel in 0 until CHANNELS) {
                    planes[(channel * targetHeight + y) * paddedWidth + x] =
                        scaling.scale(channel, sample(sourceX, sourceY, channel * BITS_PER_CHANNEL))
                }
            }
        }
        return planes
    }

    private fun sample(x: Float, y: Float, shift: Int): Float {
        val clampedX = x.coerceIn(0f, width - 1f)
        val clampedY = y.coerceIn(0f, height - 1f)
        val left = clampedX.toInt()
        val top = clampedY.toInt()
        val right = minOf(left + 1, width - 1)
        val bottom = minOf(top + 1, height - 1)
        val weightX = clampedX - left
        val weightY = clampedY - top
        val upper = level(left, top, shift) * (1 - weightX) + level(right, top, shift) * weightX
        val lower = level(left, bottom, shift) * (1 - weightX) + level(right, bottom, shift) * weightX
        return upper * (1 - weightY) + lower * weightY
    }

    private fun level(x: Int, y: Int, shift: Int): Int = pixels[y * width + x] shr shift and 0xFF

    companion object {
        const val CHANNELS = 3
        private const val BITS_PER_CHANNEL = 8
    }
}

/** Changes a level of 0..255 to the range that a model expects. The channels are blue, green, and red. */
internal class ChannelScaling(private val means: FloatArray, private val deviations: FloatArray) {
    fun scale(channel: Int, level: Float): Float = (level / 255f - means[channel]) / deviations[channel]
}

/** A rectangle that can be tilted. [directionX] and [directionY] are the unit vector along the text. */
internal data class TextBox(
    val left: Float,
    val top: Float,
    val directionX: Float,
    val directionY: Float,
    val width: Float,
    val height: Float,
) {
    val centerX: Float get() = left + (width * directionX - height * directionY) / 2
    val centerY: Float get() = top + (width * directionY + height * directionX) / 2

    fun grown(margin: Float) = copy(
        left = left - margin * (directionX - directionY),
        top = top - margin * (directionY + directionX),
        width = width + 2 * margin,
        height = height + 2 * margin,
    )

    /** The box on an image that is [scaleX] times as wide and [scaleY] times as high. */
    fun scaled(scaleX: Float, scaleY: Float): TextBox {
        val length = hypot(directionX * scaleX, directionY * scaleY)
        return TextBox(
            left = left * scaleX,
            top = top * scaleY,
            directionX = directionX * scaleX / length,
            directionY = directionY * scaleY / length,
            width = width * length,
            height = height * hypot(directionY * scaleX, directionX * scaleY),
        )
    }

    /** The same rectangle, read from its bottom left corner up. */
    fun turnedUp() = TextBox(
        left = left - height * directionY,
        top = top + height * directionX,
        directionX = directionY,
        directionY = -directionX,
        width = height,
        height = width,
    )

    companion object {
        fun whole(image: ColorImage) = TextBox(0f, 0f, 1f, 0f, image.width.toFloat(), image.height.toFloat())
    }
}
