package org.ligi.passandroid.imports

import org.ligi.passandroid.model.pass.PassBarCodeFormat

/** A code found in a document. [bounds] is normalized to the upright page or image. */
data class LocatedCode(
    val format: PassBarCodeFormat,
    val message: String,
    val pageIndex: Int,
    val bounds: NormalizedRect,
)

/**
 * The codes of a document. A page is not in [scannedPages] if it did not render or scan, or if it is above the
 * page limit. A scan cannot prove that a page has no other code.
 */
data class CodeScan(val codes: List<LocatedCode>, val scannedPages: Set<Int>)
