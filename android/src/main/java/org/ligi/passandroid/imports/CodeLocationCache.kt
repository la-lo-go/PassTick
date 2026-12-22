package org.ligi.passandroid.imports

import org.json.JSONArray
import org.json.JSONObject
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import java.io.File

/** Stores the codes of one document. [read] returns null when a new scan is necessary. */
internal object CodeLocationCache {

    fun read(file: File, sourceKey: String): List<LocatedCode>? = runCatching {
        val json = JSONObject(file.readText())
        if (json.getString("key") != sourceKey) return null
        val codes = json.getJSONArray("codes")
        List(codes.length()) { index ->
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
    }.getOrNull()

    /** A failed write only costs a new scan later. */
    fun write(file: File, sourceKey: String, codes: List<LocatedCode>) {
        val array = JSONArray()
        codes.forEach { code ->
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
            file.writeText(JSONObject().put("key", sourceKey).put("codes", array).toString())
        }
    }
}
