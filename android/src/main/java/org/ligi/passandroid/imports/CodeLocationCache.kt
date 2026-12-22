package org.ligi.passandroid.imports

import kotlin.coroutines.cancellation.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Stores the codes of one document. [read] returns null when a new scan is necessary. */
internal object CodeLocationCache {

    /**
     * The stored pages of [sourceKey], then a scan of the pages that are left. [onPage] gets the stored pages
     * first and then the scan after each new page. A page fails if [scanPage] returns null or throws, also
     * without memory. A failed page is not scanned, so the next call tries it again. The scan throws if
     * [isCurrent] is false after a page, because the pages are then of an old source or a deleted pass.
     */
    suspend fun load(
        file: File,
        sourceKey: String,
        pageCount: Int,
        isCurrent: () -> Boolean,
        onPage: suspend (CodeScan) -> Unit = {},
        scanPage: suspend (Int) -> List<LocatedCode>?,
    ): CodeScan {
        var scan = read(file, sourceKey) ?: CodeScan(emptyList(), emptySet())
        onPage(scan)
        for (page in 0 until minOf(pageCount, DocumentImportProcessor.MAX_DETECTION_PAGES)) {
            if (page in scan.scannedPages) continue
            val codes = codesOrNull(page, scanPage)
            check(isCurrent()) { "The pass source changed during the scan" }
            if (codes == null) continue
            scan = CodeScan((scan.codes + codes).sortedBy { it.pageIndex }, scan.scannedPages + page)
            write(file, sourceKey, scan)
            onPage(scan)
        }
        return scan
    }

    private suspend fun codesOrNull(page: Int, scanPage: suspend (Int) -> List<LocatedCode>?): List<LocatedCode>? =
        try {
            scanPage(page)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        } catch (error: OutOfMemoryError) {
            null
        }

    fun read(file: File, sourceKey: String): CodeScan? = runCatching {
        val json = JSONObject(file.readText())
        if (json.getString("key") != sourceKey) return null
        val codes = json.getJSONArray("codes")
        val pages = json.getJSONArray("pages")
        val list = List(codes.length()) { index ->
            val code = codes.getJSONObject(index)
            val bounds = code.getJSONArray("bounds")
            fun bound(i: Int) = bounds.getDouble(i).toFloat()
            LocatedCode(
                PassBarCodeFormat.valueOf(code.getString("format")),
                code.getString("message"),
                code.getInt("page"),
                NormalizedRect(bound(0), bound(1), bound(2), bound(3)),
            )
        }
        CodeScan(list, List(pages.length()) { pages.getInt(it) }.toSet())
    }.getOrNull()

    /** A failed write only costs a new scan later. */
    fun write(file: File, sourceKey: String, scan: CodeScan) {
        val array = JSONArray()
        scan.codes.forEach { code ->
            val bounds = code.bounds
            array.put(
                JSONObject()
                    .put("format", code.format.name)
                    .put("message", code.message)
                    .put("page", code.pageIndex)
                    .put(
                        "bounds",
                        JSONArray()
                            .put(bounds.left.toDouble())
                            .put(bounds.top.toDouble())
                            .put(bounds.right.toDouble())
                            .put(bounds.bottom.toDouble()),
                    ),
            )
        }
        runCatching {
            file.parentFile?.mkdirs()
            val json = JSONObject().put("key", sourceKey).put("codes", array).put("pages", JSONArray(scan.scannedPages.toList()))
            // A reader never sees a half written file.
            val temporary = File.createTempFile(file.name, null, file.parentFile)
            try {
                temporary.writeText(json.toString())
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                // After the move there is nothing to delete.
                temporary.delete()
            }
        }
    }
}
