package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import dev.pon.fractionalindexing.FractionalIndexGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CoreRebalanceInvariantTest {
    @Test
    fun distinctSplits_keepTheFirstValidOccurrenceInProposalOrder() {
        assertEquals(listOf(3, 1, 4, 2), distinctSplits(1, 4, 3, 0, 3, 1, 4, 5, 2, 1))
        assertEquals(listOf(0), distinctSplits(0, 0, 0, 0, -1, 0))
        assertEquals(listOf(200, 199), distinctSplits(100, 200, 200, 199, 200))
    }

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

    @Test
    fun scoredGapLengths_matchGeneratedKeys() {
        val core = FractionalIndexGeneratorCore
        val keys = listOf(
            "00800000000000000080", "16ff80", "1780", "3e80", "3f80", "4080", "7f80", "80", "8080", "8180",
            "bf80", "c080", "c180", "e880", "e90080", "f8ff80", "f9102a80", "ff7fffffffffffffff80",
        ).map { FractionalIndex.fromHexStringOrThrow(it) }
        fun checkGap(left: FractionalIndex, right: FractionalIndex) {
            val actual = FractionalIndexGenerator.betweenOrThrow(left, right)
            assertEquals(actual.encodedLength, core.lengthBetweenOrdered(left, right))
        }
        for (left in keys) {
            for (right in keys) if (left < right) checkGap(left, right)
        }

        // Exercise both length boundaries, unequal carry runs and every pivot byte.
        val tails = listOf("80", "0080", "7f80", "8080", "8180", "ff80", "0000ff80", "ffff0080")
        for (major in listOf(0L, -42L, 65536L)) {
            val minors = tails.map { tail ->
                FractionalIndex.fromMajorMinor(major, ("80" + tail).hexToUByteArray())
            }
            for (left in minors) {
                for (right in minors) if (left < right) checkGap(left, right)
            }
            for (byte in 0..254) {
                val left = ubyteArrayOf(128u, byte.toUByte(), 255u, (255 - byte).toUByte(), 128u)
                val right = ubyteArrayOf(128u, (byte + 1).toUByte(), 0u, byte.toUByte(), 128u)
                checkGap(FractionalIndex.fromMajorMinor(major, left), FractionalIndex.fromMajorMinor(major, right))
            }
        }
    }

    @Test
    fun fallbackPlans_matchDirectSplitsWithAndWithoutEndpoints() {
        val core = FractionalIndexGeneratorCore
        fun direct(count: Int, lower: FractionalIndex, upper: FractionalIndex): List<FractionalIndex> {
            if (count == 0) return emptyList()
            val center = FractionalIndexGenerator.betweenOrThrow(lower, upper)
            val half = count / 2
            val left = direct(half, lower, center)
            val right = direct(half, center, upper)
            if (count % 2 != 0) return left + center + right

            return core.bestRebalanceCandidateOrThrow(lower, upper) {
                consider(left + right)
                consider(left + center + direct(half - 1, center, upper))
                consider(direct(half - 1, lower, center) + center + right)
            }
        }

        for ((a, b) in listOf("7f80" to "8080", "c0ffff80" to "c1000080", "2080" to "c980")) {
            val lower = FractionalIndex.fromHexStringOrThrow(a)
            val upper = FractionalIndex.fromHexStringOrThrow(b)
            for (count in 0..33) {
                val expected = direct(count, lower, upper)
                assertEquals(
                    expected,
                    core.buildBalancedFallbackRebalance(count, lower, upper),
                    "count=$count bounds=($a, $b)",
                )
                assertEquals(
                    listOf(lower) + expected + upper,
                    core.buildBalancedFallbackRebalance(count, lower, upper, includeEndpoints = true),
                    "count=$count including bounds=($a, $b)",
                )
            }
        }
    }
}
