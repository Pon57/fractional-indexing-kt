package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CoreEdgeOpsCompactSizeTest {
    private val core = FractionalIndexGeneratorCore

    /**
     * Edge bytes covering all compact-range boundaries:
     * 0x3F (just below compact), 0x40 (compact min), 0x7F, 0x80 (terminator),
     * 0xBF (compact max), 0xC0 (just above compact), 0xFE, 0xFF.
     */
    private val edgeBytes = intArrayOf(0x3F, 0x40, 0x7F, 0x80, 0xBF, 0xC0, 0xFE, 0xFF)

    @Test
    fun compactEdges_matchMaterializedStepsAcrossTheWholeRange() {
        val end = FractionalIndex.TERMINATOR
        for (first in FractionalIndex.COMPACT_FIRST_MIN..FractionalIndex.COMPACT_FIRST_MAX) {
            val digit = first.toUByte()
            for (minor in listOf(ubyteArrayOf(digit, end), ubyteArrayOf(digit, 0u, 255u, end))) {
                val key = FractionalIndex.fromMajorMinor(0L, minor)
                val before = core.beforeMinor(minor)
                val after = core.afterMinor(minor)
                val expectedBefore = when {
                    digit == end && minor.size == 2 -> FractionalIndex.default()
                    FractionalIndex.isCompactMinor(before) -> FractionalIndex.fromMajorMinor(0L, before)
                    else -> FractionalIndex.fromMajor(-1L)
                }
                val expectedAfter = if (FractionalIndex.isCompactMinor(after)) {
                    FractionalIndex.fromMajorMinor(0L, after)
                } else {
                    FractionalIndex.fromMajor(1L)
                }
                assertEquals(expectedBefore, core.before(key))
                assertEquals(expectedAfter, core.after(key))
            }
        }
    }

    @Test
    fun edgeSteps_matchAllocatedCompactSizes() {
        for (first in edgeBytes) {
            checkSizes(ubyteArrayOf(first.toUByte(), FractionalIndex.TERMINATOR))
            for (second in edgeBytes) {
                checkSizes(ubyteArrayOf(first.toUByte(), second.toUByte(), FractionalIndex.TERMINATOR))
            }
        }
    }

    private fun checkSizes(minor: UByteArray) {
        val after = minor.incrementIndex(0)
        val before = minor.decrementIndex(0)
        assertEquals(
            compactSizeOrNegative(core.afterMinor(minor)),
            core.minimalAfter(minor[after].toInt()).compactSizeOrNegative(after),
            "after ${minor.contentToString()}",
        )
        assertEquals(
            compactSizeOrNegative(core.beforeMinor(minor)),
            core.minimalBefore(minor[before].toInt()).compactSizeOrNegative(before),
            "before ${minor.contentToString()}",
        )
    }

    @Test
    fun edgeSteps_matchAllocatedSizesAfterLeadingMaxBytes() {
        // 0xFF causes afterMinor scan to continue (not < TERMINATOR, not < 0xFF).
        // These test scan positions i=2 and i=3.
        val deepMinors = listOf(
            ubyteArrayOf(0xFFu, 0xFFu, 0x80u, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0xFFu, 0xFFu, 0xFEu, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0xFFu, 0xFFu, 0x40u, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0xFFu, 0xFFu, 0xFFu, 0x80u, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0xFFu, 0xFFu, 0xFFu, 0x7Fu, FractionalIndex.TERMINATOR),
            // Compact first byte with deep scan
            ubyteArrayOf(0x80u, 0xFFu, 0xFFu, 0x40u, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0xBFu, 0xFFu, 0x7Fu, FractionalIndex.TERMINATOR),
            // Non-compact first byte with deep scan
            ubyteArrayOf(0xC0u, 0xFFu, 0xFFu, 0x40u, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0x3Fu, 0xFFu, 0x7Fu, FractionalIndex.TERMINATOR),
        )
        deepMinors.forEach(::checkSizes)
    }

    @Test
    fun edgeSteps_matchAllocatedSizesAfterLeadingZeros() {
        // 0x00 causes beforeMinor scan to continue (not > TERMINATOR, not > 0).
        // These test scan positions i=2 and i=3.
        val deepMinors = listOf(
            ubyteArrayOf(0x00u, 0x00u, 0x80u, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0x00u, 0x00u, 0x01u, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0x00u, 0x00u, 0xBFu, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0x00u, 0x00u, 0x00u, 0x80u, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0x00u, 0x00u, 0x00u, 0x81u, FractionalIndex.TERMINATOR),
            // Compact first byte with deep scan
            ubyteArrayOf(0x80u, 0x00u, 0x00u, 0xBFu, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0x40u, 0x00u, 0x81u, FractionalIndex.TERMINATOR),
            // Non-compact first byte with deep scan
            ubyteArrayOf(0xC0u, 0x00u, 0x00u, 0xBFu, FractionalIndex.TERMINATOR),
            ubyteArrayOf(0x3Fu, 0x00u, 0x81u, FractionalIndex.TERMINATOR),
        )
        deepMinors.forEach(::checkSizes)
    }

    // --- Malformed input equivalence ---

    @Test
    fun afterStep_throwsOnMalformedInput() {
        // All 0xFF bytes — no valid increment point, same as afterMinor
        val malformed = ubyteArrayOf(0xFFu, 0xFFu, 0xFFu)
        assertFailsWith<IllegalStateException> {
            core.afterMinor(malformed)
        }
        assertFailsWith<IllegalStateException> {
            malformed.incrementIndex(0)
        }
    }

    @Test
    fun beforeStep_throwsOnMalformedInput() {
        // All 0x00 bytes — no valid decrement point, same as beforeMinor
        val malformed = ubyteArrayOf(0x00u, 0x00u, 0x00u)
        assertFailsWith<IllegalStateException> {
            core.beforeMinor(malformed)
        }
        assertFailsWith<IllegalStateException> {
            malformed.decrementIndex(0)
        }
    }

    @Test
    fun selectEdge_skipsCandidateAllocationWhenFallbackIsShorter() {
        val index = FractionalIndex.fromMajorMinor(
            major = 1L,
            minor = ubyteArrayOf(FractionalIndex.TERMINATOR),
        )
        val generated = core.selectEdge(index, fallbackMajor = 2L, compactSize = 2) {
            error("fallback should skip candidate allocation")
        }
        assertEquals(2L, generated.major)
    }

    @Test
    fun rootSteps_extendOnlyWhenTheNextMagnitudeNeedsAWiderHeader() {
        val boundaries = listOf(41L, 4137L) + (16..56 step 8).map { (1L shl it) - 1 }
        for (magnitude in boundaries) {
            val positive = FractionalIndex.fromMajor(magnitude)
            val negative = FractionalIndex.fromMajor(-magnitude)
            assertEquals(FractionalIndex.fromMajor(magnitude - 1), core.before(positive))
            assertEquals(FractionalIndex.fromMajor(1 - magnitude), core.after(negative))
            assertEquals(FractionalIndex.fromMajorMinor(magnitude, ubyteArrayOf(0x81u, 0x80u)), core.after(positive))
            assertEquals(FractionalIndex.fromMajorMinor(-magnitude, ubyteArrayOf(0x7fu, 0x80u)), core.before(negative))
        }
    }

    @Test
    fun edgeInsert_keepsTheMajorOnLengthTiesAndAtLongLimits() {
        // Moving from magnitude 41 to 42 would add a header byte.
        assertEquals("e88180", core.after(FractionalIndex.fromHexStringOrThrow("e880")).toHexString())
        assertEquals("177f80", core.before(FractionalIndex.fromHexStringOrThrow("1780")).toHexString())

        val largest = FractionalIndex.fromHexStringOrThrow("ff7fffffffffffffffffff80")
        val smallest = FractionalIndex.fromHexStringOrThrow("008000000000000000000080")
        assertEquals("ff7fffffffffffffffffff8180", core.after(largest).toHexString())
        assertEquals("00800000000000000000007f80", core.before(smallest).toHexString())
    }

    private fun compactSizeOrNegative(minor: UByteArray): Int =
        if (FractionalIndex.isEncodableMinorForMajor(0L, minor)) minor.size else -1
}
