package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAcrossMinorGapOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex>? {
    val gap = analyzeSameMajorGapOrNull(
        lowerExclusive = lowerExclusive,
        upperExclusive = upperExclusive,
    ) ?: return null

    return bestRebalanceCandidateOrNull(lowerExclusive, upperExclusive) {
        consider(
            buildEvenlySpacedMinorGapOrNull(
                count = count,
                major = gap.major,
                prefix = gap.leftMinor,
                prefixLength = gap.prefixLength,
                leftByte = gap.leftByte,
                rightByte = gap.rightByte,
            ),
        )
        consider(rebalanceAroundTerminatorMinorPivotOrNull(count, lowerExclusive, upperExclusive, gap, depth))
        if (bestOrNull() != null && count <= RebalanceThresholds.MINOR_GAP_BALANCED_CANDIDATE) {
            consider(buildBalancedFallbackRebalance(count, lowerExclusive, upperExclusive))
        }
    }
}

internal fun buildEvenlySpacedMinorGapOrNull(
    count: Int,
    major: Long,
    prefix: UByteArray,
    prefixLength: Int,
    leftByte: Int,
    rightByte: Int,
): List<FractionalIndex>? {
    val byteGap = rightByte - leftByte
    if (byteGap - 1 < count) return null

    val generated = ArrayList<FractionalIndex>(count)
    val divisor = count + 1
    for (step in 1..count) {
        val pivotByte = (leftByte + (byteGap * step) / divisor).toUByte()
        val minor = buildMinorAtPivot(prefix, prefixLength, pivotByte)
        generated.add(fractionalIndexFromOwnedMinor(major, minor))
    }
    return generated
}

private fun FractionalIndexGeneratorCore.rebalanceAroundTerminatorMinorPivotOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    gap: RebalanceSameMajorGapWindow,
    depth: Int,
): List<FractionalIndex>? {
    if (TERMINATOR_INT !in (gap.leftByte + 1)..<gap.rightByte) {
        return null
    }

    val pivot = fractionalIndexFromOwnedMinor(
        major = gap.major,
        minor = buildMinorAtPivot(
            prefix = gap.leftMinor,
            prefixLength = gap.prefixLength,
            pivotByte = FractionalIndex.TERMINATOR,
        ),
    )
    val leftAvailable = (TERMINATOR_INT - gap.leftByte - 1).toULong()
    val rightAvailable = (gap.rightByte - TERMINATOR_INT - 1).toULong()
    val effectiveRightAvailable = rightAvailable + extraCompactSuccessorCapacityOrZero(
        pivot = pivot,
        upperExclusive = upperExclusive,
    )
    val exhaustive = count <= RebalanceThresholds.TERMINATOR_PIVOT_SPLIT_CANDIDATE
    val bestFixedPivot = chooseBestFixedPivotCandidateOrNull(
        count = count,
        lowerExclusive = lowerExclusive,
        pivot = pivot,
        upperExclusive = upperExclusive,
        leftAvailable = leftAvailable,
        rightAvailable = effectiveRightAvailable,
        depth = depth,
        exhaustive = exhaustive,
    )
    if (!exhaustive) {
        return bestFixedPivot
    }
    return bestWithBalancedFallback(count, lowerExclusive, upperExclusive, bestFixedPivot)
}
