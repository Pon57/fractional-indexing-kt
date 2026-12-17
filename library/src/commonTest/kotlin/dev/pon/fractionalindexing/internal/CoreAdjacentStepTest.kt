package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import dev.pon.fractionalindexing.FractionalIndex.Companion.TERMINATOR
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class CoreAdjacentStepTest {
    private val core = FractionalIndexGeneratorCore

    @Test
    fun stoppingAndWritingALiteralTerminator_produceDifferentMinors() {
        val source = ubyteArrayOf(0x81u, TERMINATOR)
        assertContentEquals(ubyteArrayOf(TERMINATOR), core.minimalBefore(129).applyTo(source, 0))
        assertContentEquals(ubyteArrayOf(TERMINATOR, TERMINATOR), core.spreadBefore(129).applyTo(source, 0))
    }

    @Test
    fun projectedLengths_matchMaterializedCandidates() {
        checkSteps(0L, ubyteArrayOf(TERMINATOR))
        for (byte in 0..255) {
            val value = byte.toUByte()
            checkSteps(1L, ubyteArrayOf(value, TERMINATOR))
            checkSteps(-42L, ubyteArrayOf(0u, 0u, value, TERMINATOR))
            checkSteps(42L, ubyteArrayOf(255u, 255u, value, TERMINATOR))
            checkSteps(-42L, ubyteArrayOf(0u, 0u, value, 0u, 0u, TERMINATOR))
            checkSteps(42L, ubyteArrayOf(255u, 255u, value, 255u, 255u, TERMINATOR))
            if (byte in FractionalIndex.COMPACT_FIRST_MIN..FractionalIndex.COMPACT_FIRST_MAX) {
                checkSteps(0L, ubyteArrayOf(value, 0u, 255u, TERMINATOR))
            }
        }
    }

    private fun checkSteps(major: Long, source: UByteArray) {
        val anchor = FractionalIndex.fromMajorMinor(major, source)
        val after = source.incrementIndex(0)
        val before = source.decrementIndex(0)
        val left = source[after].toInt()
        val right = source[before].toInt()
        checkScore(anchor, after, core.minimalAfter(left), fromLeft = true)
        checkScore(anchor, after, core.spreadAfter(left), fromLeft = true)
        checkScore(anchor, before, core.minimalBefore(right), fromLeft = false)
        checkScore(anchor, before, core.spreadBefore(right), fromLeft = false)
        checkChoice(anchor, after, core.minimalAfter(left), core.spreadAfter(left), fromLeft = true)
        checkChoice(anchor, before, core.minimalBefore(right), core.spreadBefore(right), fromLeft = false)
    }

    private fun checkChoice(
        anchor: FractionalIndex,
        pivot: Int,
        minimal: MinorStep,
        spread: MinorStep,
        fromLeft: Boolean,
    ) {
        if (anchor.edgeLength(minimal, pivot) == Int.MAX_VALUE) return
        for (opposite in intArrayOf(1, 2, 3, 8, Int.MAX_VALUE)) {
            val gain = abs(spread.value - core.TERMINATOR_INT) - abs(minimal.value - core.TERMINATOR_INT)
            val expected = if (anchor.edgeLength(spread, pivot) == Int.MAX_VALUE) {
                minimal
            } else {
                val small = core.projectedLength(anchor, minimal, opposite, fromLeft, pivot)
                val wide = core.projectedLength(anchor, spread, opposite, fromLeft, pivot)
                when {
                    wide < small -> spread
                    wide > small || minimal.endsAtPivot || pivot > 0 -> minimal
                    gain >= core.SPREAD_PRESSURE_GAIN_THRESHOLD -> spread
                    else -> minimal
                }
            }
            assertEquals(expected, core.adjacentStep(anchor, pivot, minimal, opposite, fromLeft))
        }
    }

    private fun checkScore(anchor: FractionalIndex, pivot: Int, step: MinorStep, fromLeft: Boolean) {
        val candidate = step.applyTo(anchor.minor, pivot)
        val major = anchor.major
        fun length(minor: UByteArray): Int = if (FractionalIndex.isEncodableMinorForMajor(major, minor)) {
            FractionalIndex.encodedLength(major, minor.size)
        } else {
            Int.MAX_VALUE
        }
        assertEquals(length(candidate), anchor.edgeLength(step, pivot))
        if (length(candidate) == Int.MAX_VALUE) return

        val innerSize = if (fromLeft) {
            core.minimalBetweenMinorSize(anchor.minor, candidate)
        } else {
            core.minimalBetweenMinorSize(candidate, anchor.minor)
        }
        val inner = FractionalIndex.encodedLength(major, innerSize)
        val edge = length(if (fromLeft) core.afterMinor(candidate) else core.beforeMinor(candidate))
        for (opposite in intArrayOf(1, inner, inner + 1, Int.MAX_VALUE)) {
            assertEquals(
                maxOf(inner, minOf(edge, opposite)),
                core.projectedLength(anchor, step, opposite, fromLeft, pivot),
                "major=$major fromLeft=$fromLeft pivot=$pivot candidate=${candidate.toHexString()} opposite=$opposite",
            )
        }
    }
}
