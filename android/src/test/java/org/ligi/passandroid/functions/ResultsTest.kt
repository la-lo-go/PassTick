package org.ligi.passandroid.functions

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

class ResultsTest {
    @Test
    fun aCancellationIsNotAResult() {
        assertThatThrownBy { resultOf { throw CancellationException("gone") } }.isInstanceOf(CancellationException::class.java)
    }

    @Test
    fun aValueAndAFailureAreResults() {
        assertThat(resultOf { 1 }.getOrNull()).isEqualTo(1)
        assertThat(resultOf<Int> { error("broken") }.exceptionOrNull()).hasMessage("broken")
    }
}
