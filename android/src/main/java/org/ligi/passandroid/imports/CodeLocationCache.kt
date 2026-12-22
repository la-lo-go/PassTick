package org.ligi.passandroid.imports

import kotlin.coroutines.cancellation.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import java.io.File

/** Stores the codes of one document. [read] returns null when a new scan is necessary. */
internal object CodeLocationCache {

    /**
     * The stored scan of [sourceKey], or else a new scan. A page fails if [scanPage] returns null or throws, also
     * without memory. Only a scan without a failed page is stored, and only while the pass exists.
     */
    suspend fun load(
        file: File,
        sourceKey: String,
        pageCount: Int,
        passExists: () -> Boolean,
        scanPage: suspend (Int) -> List<LocatedCode>?,
    ): CodeScan {
        read(file, sourceKey)?.let { return it }
        val pages = (0 until minOf(pageCount, DocumentImportProcessor.MAX_DETECTION_PAGES)).associateWith { page ->
            try {
                scanPage(page)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                null
            } catch (error: OutOfMemoryError) {
                null
            }
        }
        val scanned = pages.mapNotNull { (index, codes) -> codes?.let { index to it } }.toMap()
        val scan = CodeScan(scanned.values.flatten(), scanned.keys)
        if (scanned.size == pages.size && passExists()) write(file, sourceKey, scan)
        return scan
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
            file.writeText(json.toString())
        }
    }
}
