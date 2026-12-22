package org.ligi.passandroid.imports

import org.ligi.passandroid.model.pass.PassBarCodeFormat

/** A code found in a document. [bounds] is normalized to the upright page or image. */
data class LocatedCode(
    val format: PassBarCodeFormat,
    val message: String,
    val pageIndex: Int,
    val bounds: NormalizedRect,
)
