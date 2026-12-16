package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAcrossMinorGapOrNull(
    count: Int,
    window: RebalanceMinorWindow,
    depth: Int,
): List<FractionalIndex>? = bestRebalanceCandidateOrNull(window.lower, window.upper) {
    consider(window.evenlySpacedOrNull(count))
    consider(rebalanceAroundTerminatorMinorPivotOrNull(count, window, depth))
    if (bestOrNull() != null && count <= RebalanceThresholds.MINOR_GAP_BALANCED_CANDIDATE) {
        consider(buildBalancedFallbackRebalance(count, window.lower, window.upper))
    }
}

private fun FractionalIndexGeneratorCore.rebalanceAroundTerminatorMinorPivotOrNull(
    count: Int,
    window: RebalanceMinorWindow,
    depth: Int,
): List<FractionalIndex>? {
    if (TERMINATOR_INT !in (window.leftByte + 1)..<window.rightByte) return null

    val pivot = window.keyAt(TERMINATOR_INT)
    // The compact successor of the default key adds a slot beyond the byte gap.
    val extra = if (pivot == DEFAULT_INDEX && after(pivot) < window.upper) 1uL else 0uL
    val exhaustive = count <= RebalanceThresholds.TERMINATOR_PIVOT_SPLIT_CANDIDATE
    val best = chooseBestFixedPivotCandidateOrNull(
        count = count,
        lowerExclusive = window.lower,
        pivot = pivot,
        upperExclusive = window.upper,
        leftAvailable = (TERMINATOR_INT - window.leftByte - 1).toULong(),
        rightAvailable = (window.rightByte - TERMINATOR_INT - 1).toULong() + extra,
        depth = depth,
        exhaustive = exhaustive,
    )
    if (!exhaustive) return best
    return bestWithBalancedFallback(count, window.lower, window.upper, best)
}
