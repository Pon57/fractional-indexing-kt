package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import dev.pon.fractionalindexing.FractionalIndexGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CoreRebalanceInvariantTest {
    @Test
    fun emptyCandidateAccumulator_isInternalStateFailure() {
        val lower = FractionalIndex.default()
        val upper = FractionalIndexGenerator.after(lower)
        assertFailsWith<IllegalStateException> {
            FractionalIndexGeneratorCore.bestRebalanceCandidateOrThrow(lower, upper) {}
        }
    }

    @Test
    fun equalProfiles_keepTheFirstCandidateInEitherOrder() {
        val lower = FractionalIndex.fromHexStringOrThrow("6080")
        val upper = FractionalIndex.fromHexStringOrThrow("7080")
        val a = listOf(FractionalIndex.fromHexStringOrThrow("6480"))
        val b = listOf(FractionalIndex.fromHexStringOrThrow("6c80"))

        fun choose(first: List<FractionalIndex>, second: List<FractionalIndex>) =
            FractionalIndexGeneratorCore.bestRebalanceCandidateOrThrow(lower, upper) {
                consider(first)
                consider(second)
            }

        assertEquals(a, choose(a, b))
        assertEquals(b, choose(b, a))
    }
}
