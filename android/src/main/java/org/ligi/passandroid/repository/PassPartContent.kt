package org.ligi.passandroid.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import net.lingala.zip4j.ZipFile
import org.ligi.passandroid.R
import org.ligi.passandroid.export.PartPlan
import org.ligi.passandroid.export.PassPart
import org.ligi.passandroid.export.exportBaseName
import org.ligi.passandroid.export.isFreeOf
import org.ligi.passandroid.export.namingDescription
import org.ligi.passandroid.imports.BoardingPassCode
import org.ligi.passandroid.imports.DocumentImportProcessor
import org.ligi.passandroid.model.createPassMoshi
import org.ligi.passandroid.model.pass.BarCode
import org.ligi.passandroid.model.pass.PassField
import org.ligi.passandroid.model.pass.PassImpl
import org.ligi.passandroid.model.pass.PassLocation
import java.io.File
import java.util.UUID

private val IMAGE_EXTENSIONS = setOf("png", "jpg")

/** The page that a part shows. [sizePt] is the size of a PDF page. A photo has none. */
internal class PartPage(val image: ByteArray, val sizePt: Pair<Int, Int>?)

/** The pass of one part. Every export of the part takes its content from here. */
internal class PartContent(val pass: PassSnapshot, val page: PartPage?)

internal fun loadPartPage(directory: File, pageIndex: Int): PartPage {
    val pdf = File(directory, DOCUMENT_FILE_NAME)
    if (pdf.isFile) {
        val page = checkNotNull(DocumentImportProcessor.renderPdfPageForPrint(pdf, pageIndex)) {
            "Cannot render the document page"
        }
        return PartPage(DocumentImportProcessor.encodePng(page.bitmap), page.widthPt to page.heightPt)
    }
    val strip = checkNotNull(bestArtworkFile(directory, PassArtworkKind.STRIP)) { "Cannot read the pass image" }
    return PartPage(strip.readBytes(), null)
}

/**
 * The images in the archive that the pass came from. An archive with a main.json can be an export of this app, which
 * holds the images that the user set, so it has no issuer images.
 */
internal fun issuerImages(directory: File): List<ByteArray> {
    val original = File(directory, ORIGINAL_SOURCE_FILE_NAME)
    val archive = ZipFile(original)
    if (!original.isFile || !archive.isValidZipFile) return emptyList()
    val entries = archive.fileHeaders
    if (entries.any { it.fileName == "main.json" }) return emptyList()
    return entries.filter { it.fileName.substringAfterLast('.') in IMAGE_EXTENSIONS }
        .map { entry -> archive.getInputStream(entry).use { it.readBytes() } }
}

/**
 * Keeps only what [plan] permits, under a new id. The user can put any picture into a stored image, so only an image
 * of [issuerImages] stays.
 */
internal fun partContent(source: PassSnapshot, plan: PartPlan, page: PartPage?, issuerImages: List<ByteArray>): PartContent {
    val kept = source.artwork.filter { artwork ->
        !source.followsPhotoRule && issuerImages.any { it.contentEquals(artwork.bytes) }
    }
    val pageArtwork = page?.let {
        val image = checkNotNull(BitmapFactory.decodeByteArray(it.image, 0, it.image.size)) { "Cannot read the pass image" }
        val thumbnail = DocumentImportProcessor.scaleToMaxDimension(image, THUMBNAIL_MAX_DIMENSION)
        listOf(
            PassArtworkSnapshot(PassArtworkKind.STRIP, it.image),
            PassArtworkSnapshot(PassArtworkKind.THUMBNAIL, DocumentImportProcessor.encodePng(thumbnail)),
        )
    }.orEmpty()
    val first = plan.codes.firstOrNull()
    val outside = source.barcodes.filterNot { it in plan.codes }
    // The import stores the data of one boarding pass as fields, and the other passengers do not get it.
    val otherPassengers = outside.boardingPassData() - plan.codes.boardingPassData()
    fun isSafe(text: String) = text !in otherPassengers && isFreeOf(text, outside, plan.codes)
    val pass = source.copy(
        id = UUID.randomUUID().toString(),
        barcodeFormat = first?.format,
        barcodeMessage = first?.message,
        barcodeAlternativeText = first?.alternativeText,
        barcodes = plan.codes,
        artwork = kept + pageArtwork,
        importSource = source.importSource.takeIf { page != null },
        hasDocument = page?.sizePt != null,
        documentPageCount = if (source.isImportedDocument && page != null) 1 else 0,
        // Free text can tell the codes of the other tickets.
        notes = "",
        description = source.description.takeIf(::isSafe).orEmpty(),
        fields = source.fields.filter { listOfNotNull(it.key, it.label, it.value, it.hint).all(::isSafe) },
        creator = source.creator?.takeIf(::isSafe),
        locations = source.locations.map { location -> location.copy(name = location.name?.takeIf(::isSafe)) },
    )
    return PartContent(pass, page)
}

private fun List<PassBarcodeSnapshot>.boardingPassData(): Set<String> = mapNotNull { BoardingPassCode.parse(it.message.orEmpty()) }
    .flatMap { listOfNotNull(it.passenger, it.bookingReference, it.seat, it.flight) }
    .toSet()

private val PassSnapshot.isImportedDocument: Boolean get() = importSource != null || hasDocument

/** True when a part can take a page or photo of the pass: only one where the code scan finds nothing but its code. */
internal val PassSnapshot.followsPhotoRule: Boolean get() = isImportedDocument || isAppMade

/**
 * Writes the files of a part pass into the empty [directory]. It writes only these files, so no file of the original
 * pass can reach the part. [pass] is a copy of the original pass data; the identifiers of the original go away here.
 */
internal fun writePartDirectory(directory: File, pass: PassImpl, content: PartContent) {
    val part = content.pass
    val codes = part.barcodes.map { code ->
        BarCode(checkNotNull(code.format), code.message.orEmpty()).apply { alternativeText = code.alternativeText }
    }
    pass.description = part.description
    pass.creator = part.creator
    pass.locations = part.locations.map { location ->
        PassLocation().apply {
            name = location.name
            lat = location.latitude
            lon = location.longitude
        }
    }
    pass.fields = part.fields.map { PassField(it.key, it.label, it.value, it.hidden, it.hint) }.toMutableList()
    pass.barCode = codes.firstOrNull()
    pass.barCodes = codes.drop(1).toMutableList()
    pass.importSource = part.importSource
    pass.documentPageCount = part.documentPageCount
    pass.serial = null
    pass.passIdent = null
    pass.authToken = null
    pass.webServiceURL = null
    File(directory, "main.json").writeText(createPassMoshi().adapter(PassImpl::class.java).toJson(pass))
    part.artwork.forEach { artwork ->
        val extension = if (artwork.bytes.isPng()) PassImpl.FILETYPE_IMAGES else PassImpl.FILETYPE_IMAGES_JPEG
        File(directory, artwork.kind.fileName + extension).writeBytes(artwork.bytes)
    }
    val page = content.page
    page?.sizePt?.let { (width, height) -> writePagePdf(File(directory, DOCUMENT_FILE_NAME), page.image, width, height) }
}

/** A new document that holds the page only as an image, so no text of another page remains. */
private fun writePagePdf(target: File, image: ByteArray, widthPt: Int, heightPt: Int) {
    val bitmap = checkNotNull(BitmapFactory.decodeByteArray(image, 0, image.size))
    val document = PdfDocument()
    try {
        val page = document.startPage(PdfDocument.PageInfo.Builder(widthPt, heightPt, 1).create())
        page.canvas.drawBitmap(bitmap, null, RectF(0f, 0f, widthPt.toFloat(), heightPt.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        document.finishPage(page)
        target.outputStream().use(document::writeTo)
    } finally {
        document.close()
        bitmap.recycle()
    }
}

/** "Code 2" or "Page 3". The whole pass has no name. */
fun Context.partName(part: PassPart): String? = when (part) {
    PassPart.Whole -> null
    is PassPart.Code -> getString(R.string.export_part_code, part.index + 1)
    is PassPart.Page -> getString(R.string.export_part_page, part.index + 1)
}

/** The file name of a part, without an extension. Give [codes] when [description] is the one of the whole pass. */
fun Context.partFileName(description: String?, part: PassPart, codes: List<PassBarcodeSnapshot> = emptyList()): String =
    listOfNotNull(exportBaseName(namingDescription(description.orEmpty(), codes, part)), partName(part)).joinToString(" ")
