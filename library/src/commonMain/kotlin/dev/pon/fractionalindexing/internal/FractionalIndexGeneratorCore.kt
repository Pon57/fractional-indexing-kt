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
        if (index.major != 0L) return nonZeroEdge(index, forward = false)
        val first = index.minor[0].toInt()
        if (first > TERMINATOR_INT || (first == TERMINATOR_INT && index.minor.size == 2)) return DEFAULT_INDEX
        return if (first > FractionalIndex.COMPACT_FIRST_MIN) shortKey(first - 1) else FractionalIndex.fromMajor(-1L)
    }

    fun after(index: FractionalIndex): FractionalIndex {
        if (index.major != 0L) return nonZeroEdge(index, forward = true)
        if (index.minor.size == 1) return successor
        val first = index.minor[0].toInt()
        if (first < TERMINATOR_INT) return DEFAULT_INDEX
        return if (first < FractionalIndex.COMPACT_FIRST_MAX) shortKey(first + 1) else FractionalIndex.fromMajor(1L)
    }

    fun between(first: FractionalIndex, second: FractionalIndex): Result<FractionalIndex> {
        val index = betweenOrNull(first, second)
            ?: return Result.failure(IllegalArgumentException(DISTINCT_BOUNDS_MESSAGE))
        return Result.success(index)
    }

    fun betweenOrThrow(first: FractionalIndex, second: FractionalIndex): FractionalIndex =
        betweenOrNull(first, second) ?: throw IllegalArgumentException(DISTINCT_BOUNDS_MESSAGE)

    internal fun betweenOrdered(left: FractionalIndex, right: FractionalIndex): FractionalIndex =
        checkNotNull(betweenOrNull(left, right)) { INVALID_BOUNDS_MESSAGE }

    private fun betweenOrNull(first: FractionalIndex, second: FractionalIndex): FractionalIndex? {
        val a = first.major
        val b = second.major
        if (a == b) return betweenSameMajorOrNull(first, second)
        if (a == -b) return DEFAULT_INDEX
        if (a == b - 1L) return betweenAdjacentMajors(first, second)
        if (b == a - 1L) return betweenAdjacentMajors(second, first)
        val midpoint = if (a < b) midpointMajor(a, b) else midpointMajor(b, a)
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
}
