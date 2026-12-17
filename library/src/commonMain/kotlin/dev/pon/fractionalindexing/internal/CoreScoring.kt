package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import kotlin.math.abs

internal fun FractionalIndex.lengthWithMinor(size: Int): Int = encodedLength - minor.size + size

// A candidate keeps the prefix before pivot and has at most a terminator
// after it. Apply the same length-boundary and midpoint rules as minimalBetween.
internal fun FractionalIndexGeneratorCore.projectedLength(
    anchor: FractionalIndex,
    candidate: MinorStep,
    opposite: Int,
    fromLeft: Boolean,
    pivot: Int,
): Int {
    val source = anchor.minor
    val tail = pivot + 1
    // Stepping into the candidate's tail replaces its lone terminator with
    // one data byte and a terminator. The anchor can have a longer tail.
    val extended = tail + 2
    val innerSize = when {
        candidate.endsAtPivot && !fromLeft -> beforeMinorSize(source, tail)
        pivot == source.lastIndex -> extended
        !candidate.endsAtPivot && abs(source[pivot].toInt() - candidate.value) > 1 -> tail + 1
        fromLeft -> afterMinorSize(source, tail)
        else -> extended
    }
    val inner = anchor.lengthWithMinor(innerSize)
    if (opposite <= inner) return inner

    // A further step fits within the inner gap except at a carry or at
    // the compact range boundary, where only the opposite side can fit.
    val value = candidate.value
    if (anchor.major == 0L) {
        val limit = if (fromLeft) FractionalIndex.COMPACT_FIRST_MAX else FractionalIndex.COMPACT_FIRST_MIN
        return if (value == limit) opposite else inner
    }
    if (value != (if (fromLeft) UBYTE_MAX_INT else 0)) return inner
    return maxOf(inner, minOf(anchor.lengthWithMinor(extended), opposite))
}

internal fun FractionalIndex.edgeLength(step: MinorStep, pivot: Int): Int {
    if (major != 0L) return lengthWithMinor(step.size(pivot))
    val length = step.compactSizeOrNegative(pivot)
    return if (length < 0) Int.MAX_VALUE else length
}

// All four keys share a major, so its encoded length and distance penalty cancel.
internal fun FractionalIndexGeneratorCore.compareSameMajorCandidates(
    left: FractionalIndex,
    right: FractionalIndex,
    leftCandidate: UByteArray,
    rightCandidate: UByteArray,
): Int {
    fun projectedSize(candidate: UByteArray) = maxOf(
        minimalBetweenMinorSize(left.minor, candidate),
        minimalBetweenMinorSize(candidate, right.minor),
    )

    val projected = projectedSize(leftCandidate).compareTo(projectedSize(rightCandidate))
    if (projected != 0) return projected
    val size = leftCandidate.size.compareTo(rightCandidate.size)
    if (size != 0) return size
    return boundaryPressure(leftCandidate).compareTo(boundaryPressure(rightCandidate))
}

internal fun FractionalIndexGeneratorCore.hasNonAdjacentMajorGap(
    leftMajor: Long,
    rightMajor: Long,
): Boolean {
    if (leftMajor >= rightMajor) {
        return false
    }
    // major minimum is Long.MIN_VALUE + 1, so (rightMajor - 1) is always safe.
    return leftMajor < (rightMajor - 1L)
}

internal fun FractionalIndexGeneratorCore.boundaryPressure(minor: UByteArray): Int {
    return abs(minor.first().toInt() - TERMINATOR_INT)
}

internal fun FractionalIndexGeneratorCore.majorDistancePenalty(major: Long): Int =
    abs(major).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
