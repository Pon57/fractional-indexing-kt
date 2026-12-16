package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAroundSingleBytePivotOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex>? {
    val gap = analyzeSingleBytePivotGapOrNull(
        lowerExclusive = lowerExclusive,
        upperExclusive = upperExclusive,
    ) ?: return null

    val direct = buildSingleBytePivotBalancedRebalance(
        count = count,
        major = gap.major,
        pivotIndex = gap.prefixLength,
        leftMinor = gap.leftMinor,
        rightMinor = gap.rightMinor,
        leftByte = gap.leftByte,
        rightByte = gap.rightByte,
    )
    if (count > RebalanceThresholds.SINGLE_BYTE_PIVOT_RECURSIVE_CANDIDATE) {
        return direct
    }

    val pivot = fractionalIndexFromOwnedMinor(
        major = gap.major,
        minor = buildMinorAtPivot(
            prefix = gap.leftMinor,
            prefixLength = gap.prefixLength,
            pivotByte = (gap.leftByte + 1).toUByte(),
        ),
    )
    val remaining = count - 1
    val half = remaining / 2
    val recursive = buildShortestFixedPivotCandidate(
        distributedCount = remaining,
        leftCounts = linkedSetOf(half, (remaining + 1) / 2, half - 1, 0, remaining).filter { it >= 0 },
        includePivot = true,
        lowerExclusive = lowerExclusive,
        pivot = pivot,
        upperExclusive = upperExclusive,
        depth = depth,
    )
    return bestRebalanceCandidateOrThrow(lowerExclusive, upperExclusive) {
        consider(direct)
        consider(recursive)
    }
}
