package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal object FractionalIndexGeneratorCore {
    internal const val DISTINCT_BOUNDS_MESSAGE = "bounds must be distinct"
    internal const val NON_NEGATIVE_COUNT_MESSAGE = "count must be non-negative"
    internal const val INVALID_ENDPOINT_ORDER_MESSAGE =
        "lowerEndpoint must be before upperEndpoint"
    internal const val INVALID_ENDPOINT_COUNT_RANGE_MESSAGE =
        "lowerEndpoint and upperEndpoint must define a valid range for count"
    internal const val INVALID_FORMAT_MESSAGE = "invalid fractional index format"
    internal const val INVALID_BOUNDS_MESSAGE = "lower bound must be smaller than upper bound"

    // chooseAdjacentSide tuning thresholds.
    // TIGHT_GAP_PRESSURE_THRESHOLD: when both sides' first minor byte is this far
    // from TERMINATOR (0x80), the gap is considered "tight" and we skip the
    // zero-major preference heuristic, falling through to length-based comparison.
    internal const val TIGHT_GAP_PRESSURE_THRESHOLD = 24

    // SPREAD_PRESSURE_GAIN_THRESHOLD: minimum pressure gain required to prefer
    // the spread variant over the minimal variant in adjacent-major selection.
    internal const val SPREAD_PRESSURE_GAIN_THRESHOLD = 32

    internal const val MIN_MAJOR: Long = Long.MIN_VALUE + 1
    internal const val MAX_MAJOR: Long = Long.MAX_VALUE

    internal val TERMINATOR_INT = FractionalIndex.TERMINATOR.toInt()
    internal val UBYTE_MAX_INT = UByte.MAX_VALUE.toInt()
    internal val DEFAULT_INDEX = FractionalIndex.default()

    private val successor = FractionalIndex.fromCompactMinorUnsafe(
        ubyteArrayOf(FractionalIndex.TERMINATOR, FractionalIndex.TERMINATOR),
    )

    // Keep the default edge independent of the table. Initialize the fixed
    // two-byte domain only when a compact step or midpoint first needs it.
    private object CompactKeys {
        val keys = Array(FractionalIndex.COMPACT_FIRST_MAX - FractionalIndex.COMPACT_FIRST_MIN + 1) { i ->
            val first = (FractionalIndex.COMPACT_FIRST_MIN + i).toUByte()
            if (first == FractionalIndex.TERMINATOR) successor
            else FractionalIndex.fromCompactMinorUnsafe(ubyteArrayOf(first, FractionalIndex.TERMINATOR))
        }
        val midpoint = FractionalIndex.fromCompactMinorUnsafe(beforeMinor(successor.minor, 1))
    }

    internal fun shortKey(firstByte: Int): FractionalIndex =
        CompactKeys.keys[firstByte - FractionalIndex.COMPACT_FIRST_MIN]

    internal val defaultSuccessorMidpoint: FractionalIndex get() = CompactKeys.midpoint

    fun before(index: FractionalIndex): FractionalIndex {
        if (index.major == 0L && index.minor.size == 2 && index.minor[0] == FractionalIndex.TERMINATOR) {
            return DEFAULT_INDEX
        }
        return edgeInsert(index, forward = false)
    }

    fun after(index: FractionalIndex): FractionalIndex {
        if (index.major == 0L && index.minor.size == 1) return successor
        return edgeInsert(index, forward = true)
    }

    fun between(first: FractionalIndex, second: FractionalIndex): Result<FractionalIndex> {
        val index = betweenOrNull(first, second)
            ?: return Result.failure(IllegalArgumentException(DISTINCT_BOUNDS_MESSAGE))
        return Result.success(index)
    }

    fun betweenOrThrow(first: FractionalIndex, second: FractionalIndex): FractionalIndex =
        betweenOrNull(first, second) ?: throw IllegalArgumentException(DISTINCT_BOUNDS_MESSAGE)

    private fun betweenOrNull(first: FractionalIndex, second: FractionalIndex): FractionalIndex? = when {
        first.major == second.major -> betweenSameMajorOrNull(first, second)
        // Distinct opposite majors have a non-adjacent gap centered on zero.
        first.major == -second.major -> DEFAULT_INDEX
        first.major < second.major -> betweenDifferentMajors(first, second)
        else -> betweenDifferentMajors(second, first)
    }

    internal fun betweenOrdered(left: FractionalIndex, right: FractionalIndex): FractionalIndex =
        if (left.major == right.major) {
            checkNotNull(betweenSameMajorOrNull(left, right)) { INVALID_BOUNDS_MESSAGE }
        } else {
            betweenDifferentMajors(left, right)
        }

    private fun betweenDifferentMajors(left: FractionalIndex, right: FractionalIndex): FractionalIndex {
        if (left.major == right.major - 1L) return betweenAdjacentMajors(left, right)
        val midpoint = midpointMajor(left.major, right.major)
        return if (midpoint == 0L) DEFAULT_INDEX else FractionalIndex.fromMajor(midpoint)
    }

    // Exact size of the key between ordered bounds. Only adjacent majors need
    // side selection to determine the header.
    internal fun lengthBetweenOrdered(left: FractionalIndex, right: FractionalIndex): Int = when {
        left.major == right.major -> sameMajorLength(left, right)
        left.major == right.major - 1L -> betweenAdjacentMajors(left, right).encodedLength
        else -> FractionalIndex.encodedLength(midpointMajor(left.major, right.major), 1)
    }

    private fun midpointMajor(low: Long, high: Long): Long =
        if (low < 0L && high >= 0L) (low + high) / 2 else low + (high - low) / 2

    fun rebalance(
        count: Int,
        lowerEndpoint: FractionalIndex?,
        upperEndpoint: FractionalIndex?,
    ): Result<List<FractionalIndex>> = rebalanceKeys(count, lowerEndpoint, upperEndpoint)

    fun rebalanceOrThrow(
        count: Int,
        lowerEndpoint: FractionalIndex?,
        upperEndpoint: FractionalIndex?,
    ): List<FractionalIndex> = rebalance(count, lowerEndpoint, upperEndpoint).getOrThrow()
}

// Callers transfer ownership of a freshly allocated minor.
internal fun fractionalIndexFromOwnedMinor(
    major: Long,
    minor: UByteArray,
): FractionalIndex {
    return if (major == 0L && FractionalIndex.isCompactMinor(minor)) {
        FractionalIndex.fromCompactMinorUnsafe(minor)
    } else {
        FractionalIndex.fromMajorMinor(major, minor)
    }
}
