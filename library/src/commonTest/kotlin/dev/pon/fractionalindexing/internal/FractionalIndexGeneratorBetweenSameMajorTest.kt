package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import dev.pon.fractionalindexing.FractionalIndexGenerator
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FractionalIndexGeneratorBetweenSameMajorTest {
    private val fractionalIndexArb = FractionalIndexGeneratorTestFixtures.fractionalIndexArb

    @Test
    fun shortCompactKeys_areUnaffectedByMutatingExportedBytes() {
        fun key(first: Int) = FractionalIndex.fromMajorMinor(0L, ubyteArrayOf(first.toUByte(), 0x80u))
        fun generate(first: Int) = when (first) {
            0x40 -> FractionalIndexGenerator.before(key(0x41))
            0xbf -> FractionalIndexGenerator.after(key(0xbe))
            else -> FractionalIndexGenerator.betweenOrThrow(key(first + 1), key(first - 1))
        }

        for (first in 0x40..0xbf) {
            val generated = generate(first)
            generated.toByteArray().fill(0)
            assertEquals(key(first), generated)
            assertEquals(key(first), generate(first))
        }
    }

    @Test
    fun between_defaultNeighbors_matchesDecodedBoundsInEitherOrder() {
        assertBetween("80", "8080", "807f80")
        assertBetween("7f80", "8080", "80")
        assertBetween("7f80", "8180", "8080")
        assertBetween("c080", "c08080", "c0807f80")
        assertBetween("c07f80", "c08080", "c07fbf80")
    }

    @Test
    fun between_atEitherTerminator_usesTheByteGapOrStepsIntoTheLongerTail() {
        assertBetween("800080", "8080", "804080")
        assertBetween("8080", "8082ff80", "808180")
        assertBetween("807f80", "8080", "807fbf80")
        assertBetween("8080", "8081000080", "808100004080")
        assertBetween("8080", "808080", "80804080")
    }

    @Test
    fun between_adjacentBytes_preservesRunsOfExtremeBytes() {
        assertBetween("807fffff80", "8080000080", "807fffffbf80")
        assertBetween("807fffff0180", "80800000fe80", "807fffff80")
        assertBetween("807fffff80", "808080", "80804080")
    }

    @Test
    fun between_sameMajorAtPositiveBoundary_staysInsideBounds() {
        val maxMajorRoot = FractionalIndex.fromHexString("ff7fffffffffffffff80").getOrThrow()
        val lower = FractionalIndexGenerator.after(maxMajorRoot)
        val upper = FractionalIndexGenerator.after(lower)

        val mid = FractionalIndexGenerator.between(lower, upper).getOrThrow()

        assertTrue(lower < mid, "mid should be greater than lower")
        assertTrue(mid < upper, "mid should be smaller than upper")
    }

    @Test
    fun between_withIdenticalBounds_returnsFailure() {
        val index = FractionalIndex.default()

        val result = FractionalIndexGenerator.between(index, index)

        assertTrue(
            result.isFailure,
            "Expected between() with identical bounds to fail",
        )
        assertIs<IllegalArgumentException>(result.exceptionOrNull())
        assertEquals(
            "bounds must be distinct",
            result.exceptionOrNull()?.message,
        )
    }

    @Test
    fun betweenOrThrow_withIdenticalBounds_throws() {
        val index = FractionalIndex.default()

        assertFailsWith<IllegalArgumentException> {
            FractionalIndexGenerator.betweenOrThrow(index, index)
        }
    }

    @Test
    fun between_withSameMajorBounds_producesValueStrictlyInsideBounds() {
        runTest {
            checkAll(fractionalIndexArb, fractionalIndexArb) { a, b ->
                if (a == b || a.major != b.major) return@checkAll

                val lower = minOf(a, b)
                val upper = maxOf(a, b)
                val generated = FractionalIndexGenerator.between(lower, upper).getOrThrow()

                assertTrue(
                    generated > lower,
                    "Expected generated > lower, generated=$generated lower=$lower",
                )
                assertTrue(
                    generated < upper,
                    "Expected generated < upper, generated=$generated upper=$upper",
                )
            }
        }
    }
}
