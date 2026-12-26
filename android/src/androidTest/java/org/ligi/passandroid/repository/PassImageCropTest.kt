package org.ligi.passandroid.repository

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.ligi.passandroid.TestApp
import org.ligi.passandroid.imports.ImportSource
import org.ligi.passandroid.imports.NormalizedRect
import org.ligi.passandroid.injections.FixedPassListPassStore
import org.ligi.passandroid.model.pass.PassImpl
import org.ligi.passandroid.model.pass.PassType
import java.io.File

/** A save crops the stored or selected images. Each test image is red on the left and blue on the right. */
class PassImageCropTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val rightHalf = NormalizedRect(0.5f, 0f, 1f, 1f)

    private fun directory(name: String) = File(context.cacheDir, "crop-$name").apply {
        deleteRecursively()
        mkdirs()
    }

    private fun File.paint(width: Int = 200, height: Int = 100): File = apply {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        Canvas(bitmap).drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = Color.BLUE })
        val format = if (extension == "jpg") Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
        outputStream().use { bitmap.compress(format, 100, it) }
    }

    private fun save(
        directory: File,
        source: ImportSource? = ImportSource.IMAGE,
        crops: Map<PassArtworkKind, NormalizedRect> = mapOf(PassArtworkKind.STRIP to rightHalf),
        updates: List<PassArtworkUpdate> = emptyList(),
    ) {
        val pass = PassImpl("crop").apply { importSource = source }
        val store = FixedPassListPassStore(listOf(pass)).apply { pathForId = directory }
        val update = PassUpdate(
            description = "Photo",
            creator = "",
            type = PassType.EVENT,
            accentColor = 0,
            fields = emptyList(),
            artworkUpdates = updates,
            artworkCrops = crops,
        )
        runBlocking { FilePassRepository(context, store, TestApp.tracker).update(pass.id, update) }
    }

    private fun File.assertBlueImage(width: Int, height: Int) {
        val bitmap = BitmapFactory.decodeFile(path)
        assertThat(bitmap.width to bitmap.height).isEqualTo(width to height)
        val pixel = bitmap.getPixel(2, height / 2)
        assertThat(Color.blue(pixel)).isGreaterThan(200)
        assertThat(Color.red(pixel)).isLessThan(60)
    }

    private fun File.isJpeg() = readBytes().take(2) == listOf(0xFF.toByte(), 0xD8.toByte())

    @Test
    fun cropKeepsTheJpegType() {
        val directory = directory("jpeg")
        val strip = File(directory, "strip.jpg").paint()

        save(directory)

        strip.assertBlueImage(100, 100)
        assertThat(strip.isJpeg()).isTrue()
        assertThat(directory.list()).containsExactly("strip.jpg")
    }

    @Test
    fun cropReplacesTheDensityVariantThatTheAppShows() {
        val directory = directory("density")
        File(directory, "strip.png").paint(60, 30)
        File(directory, "strip@2x.png").paint(400, 200)

        save(directory, source = null)

        assertThat(bestArtworkFile(directory, PassArtworkKind.STRIP)).isEqualTo(File(directory, "strip.png"))
        File(directory, "strip.png").assertBlueImage(200, 200)
        assertThat(directory.list()).containsExactly("strip.png")
    }

    @Test
    fun fullFrameDoesNotWriteTheFile() {
        val directory = directory("full")
        val strip = File(directory, "strip.png").paint()
        val thumbnail = File(directory, "thumbnail.png").paint(20, 10)
        strip.setLastModified(1_000_000L)
        thumbnail.setLastModified(1_000_000L)

        save(directory, crops = mapOf(PassArtworkKind.STRIP to NormalizedRect.Full))

        assertThat(strip.lastModified()).isEqualTo(1_000_000L)
        assertThat(thumbnail.lastModified()).isEqualTo(1_000_000L)
    }

    @Test
    fun croppedPhotoMakesTheThumbnailAgain() {
        val directory = directory("thumbnail")
        File(directory, "strip.jpg").paint(1000, 500)
        val thumbnail = File(directory, "thumbnail.png").paint(384, 192)

        save(directory, source = ImportSource.CAMERA)

        thumbnail.assertBlueImage(THUMBNAIL_MAX_DIMENSION, THUMBNAIL_MAX_DIMENSION)
    }

    @Test
    fun aPassThatIsNoPhotoKeepsItsThumbnail() {
        val directory = directory("archive")
        File(directory, "strip.png").paint()
        val thumbnail = File(directory, "thumbnail.png").paint(20, 10)
        val before = thumbnail.readBytes()

        save(directory, source = null)

        assertThat(thumbnail.readBytes()).isEqualTo(before)
    }

    @Test
    fun aThumbnailThatTheUserChangedStays() {
        val directory = directory("own-thumbnail")
        File(directory, "strip.png").paint()
        File(directory, "thumbnail.png").paint(20, 10)
        val selected = File(directory("own-thumbnail-source"), "new.png").paint(40, 20)

        save(directory, updates = listOf(PassArtworkUpdate(PassArtworkKind.THUMBNAIL, Uri.fromFile(selected))))

        assertThat(BitmapFactory.decodeFile(File(directory, "thumbnail.png").path).width).isEqualTo(40)
    }

    @Test
    fun cropAppliesToANewlySelectedImage() {
        val directory = directory("selected")
        File(directory, "strip.jpg").paint(20, 10)
        val selected = File(directory("selected-source"), "new.png").paint()

        save(directory, updates = listOf(PassArtworkUpdate(PassArtworkKind.STRIP, Uri.fromFile(selected))))

        File(directory, "strip.png").assertBlueImage(100, 100)
        assertThat(directory.list()).containsExactly("strip.png")
    }

    @Test
    fun aFailedCropKeepsTheOldImage() {
        val directory = directory("broken")
        val strip = File(directory, "strip.png").apply { writeText("not an image") }

        assertThat(runCatching { save(directory) }.isFailure).isTrue()

        assertThat(strip.readText()).isEqualTo("not an image")
        assertThat(directory.list()).containsExactly("strip.png")
    }
}
