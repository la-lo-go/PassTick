package org.ligi.passandroid.imports.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Reads the text of an image with the PP-OCRv6 small models of PaddleOCR: one model finds the lines, the other
 * model reads each line. The models are large, so close the recognizer when the document is done.
 */
internal class TextRecognizer(
    detectionModel: ByteBuffer,
    recognitionModel: ByteBuffer,
    characters: List<String>,
) : AutoCloseable {

    private val environment = OrtEnvironment.getEnvironment()
    private val detection = session(detectionModel)
    private val recognition = session(recognitionModel)

    // The model gives the blank at 0 and the space after the last character.
    private val symbols = listOf("") + characters + " "

    fun read(image: ColorImage): RecognizedText {
        val lines = findBoxes(image).mapNotNull { box -> readLine(image, box) }
        return RecognizedText.of(lines)
    }

    private fun session(model: ByteBuffer): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(minOf(Runtime.getRuntime().availableProcessors(), MAX_THREADS))
        environment.createSession(model, options)
    }

    private fun findBoxes(image: ColorImage): List<TextBox> {
        val scale = minOf(1f, MAX_DETECTION_SIDE / maxOf(image.width, image.height))
        val width = sideForModel(image.width * scale)
        val height = sideForModel(image.height * scale)
        val planes = image.toPlanes(TextBox.whole(image), width, height, DETECTION_SCALING)
        val map = run(detection, planes, width, height) { output, _ -> FloatArray(output.remaining()).also(output::get) }
        return TextBoxFinder(map, width, height).boxes()
            .map { it.scaled(image.width.toFloat() / width, image.height.toFloat() / height) }
    }

    private fun readLine(image: ColorImage, box: TextBox): TextLine? {
        val level = if (box.height >= box.width * UPRIGHT_RATIO) box.turnedUp() else box
        val width = ceil(LINE_HEIGHT * level.width / level.height).toInt().coerceIn(1, MAX_LINE_WIDTH)
        val paddedWidth = maxOf(width, MIN_LINE_WIDTH)
        val planes = image.toPlanes(level, width, LINE_HEIGHT, RECOGNITION_SCALING, paddedWidth)
        val text = run(recognition, planes, paddedWidth, LINE_HEIGHT) { output, shape ->
            decode(output, shape.last().toInt())
        }
        return text?.let { TextLine(it, box) }
    }

    /** Keeps the best symbol of each step. The model repeats a symbol while it lasts, with a blank between equal symbols. */
    private fun decode(output: FloatBuffer, symbolCount: Int): String? {
        val text = StringBuilder()
        var certainty = 0f
        var count = 0
        var previous = 0
        val step = FloatArray(symbolCount)
        while (output.remaining() >= symbolCount) {
            output.get(step)
            val best = step.indices.maxBy { step[it] }
            if (best != 0 && best != previous) {
                text.append(symbols.getOrElse(best) { "" })
                certainty += step[best]
                count++
            }
            previous = best
        }
        return text.toString().trim().takeIf { it.isNotEmpty() && certainty / count >= MIN_CERTAINTY }
    }

    private fun <T> run(
        session: OrtSession,
        planes: FloatArray,
        width: Int,
        height: Int,
        use: (FloatBuffer, LongArray) -> T,
    ): T {
        val shape = longArrayOf(1, ColorImage.CHANNELS.toLong(), height.toLong(), width.toLong())
        return OnnxTensor.createTensor(environment, FloatBuffer.wrap(planes), shape).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { result ->
                val output = result[0] as OnnxTensor
                use(output.floatBuffer, output.info.shape)
            }
        }
    }

    private fun sideForModel(side: Float): Int = maxOf((side / SIDE_STEP).roundToInt(), 1) * SIDE_STEP

    override fun close() {
        detection.close()
        recognition.close()
    }

    private companion object {
        const val MAX_THREADS = 4
        const val MAX_DETECTION_SIDE = 1600f
        /** The detection model accepts only sides that are a multiple of this value. */
        const val SIDE_STEP = 32
        const val LINE_HEIGHT = 48
        const val MIN_LINE_WIDTH = 320
        const val MAX_LINE_WIDTH = 3200
        const val UPRIGHT_RATIO = 1.5f
        const val MIN_CERTAINTY = 0.5f
        val DETECTION_SCALING = ChannelScaling(floatArrayOf(0.485f, 0.456f, 0.406f), floatArrayOf(0.229f, 0.224f, 0.225f))
        val RECOGNITION_SCALING = ChannelScaling(floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f))
    }
}
