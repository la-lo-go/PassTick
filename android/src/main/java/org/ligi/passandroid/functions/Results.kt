package org.ligi.passandroid.functions

import kotlin.coroutines.cancellation.CancellationException

/** [runCatching] for suspend calls: a cancellation goes on to the caller. */
inline fun <T> resultOf(block: () -> T): Result<T> = runCatching(block).onFailure { if (it is CancellationException) throw it }
