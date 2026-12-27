package org.ligi.passandroid.imports.ocr

import ai.onnxruntime.OrtException
import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import timber.log.Timber
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Reads the text of a page image on the device, with the models in the assets. */
internal object DocumentOcr {

    private const val DETECTION_MODEL = "ocr/detection.onnx"
    private const val RECOGNITION_MODEL = "ocr/recognition.onnx"
    private const val CHARACTERS = "ocr/characters.txt"

    /** The import continues without text if the device cannot run the models. */
    fun read(context: Context, bitmap: Bitmap): RecognizedText = try {
        val assets = context.assets
        TextRecognizer(assets.map(DETECTION_MODEL), assets.map(RECOGNITION_MODEL), assets.lines(CHARACTERS))
            .use { it.read(bitmap.toColorImage()) }
    } catch (error: OrtException) {
        withoutText(error)
    } catch (error: IOException) {
        withoutText(error)
    } catch (error: OutOfMemoryError) {
        withoutText(error)
    } catch (error: LinkageError) {
        withoutText(error)
    }

    private fun withoutText(error: Throwable): RecognizedText {
        Timber.w(error, "Cannot read the text of the document")
        return RecognizedText.Empty
    }

    // The build does not compress the models, so the system can load them without a copy on the heap.
    // The stream of the descriptor itself corrects the offset on some Android versions, so this uses the plain file.
    private fun AssetManager.map(name: String): ByteBuffer = openFd(name).use { file ->
        FileInputStream(file.fileDescriptor).use {
            it.channel.map(FileChannel.MapMode.READ_ONLY, file.startOffset, file.length)
        }
    }

    private fun AssetManager.lines(name: String): List<String> = open(name).bufferedReader().use { it.readLines() }

    private fun Bitmap.toColorImage(): ColorImage {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return ColorImage(pixels, width, height)
    }
}
