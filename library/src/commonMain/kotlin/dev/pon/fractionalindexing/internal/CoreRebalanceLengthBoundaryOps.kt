package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAcrossLengthBoundaryOrNull(
    count: Int,
    window: RebalanceMinorWindow,
    depth: Int,
): List<FractionalIndex>? {
    val evenlySpaced = window.evenlySpacedOrNull(count)
    if (window.lower.minor.size > window.upper.minor.size) return evenlySpaced

    return bestRebalanceCandidateOrNull(window.lower, window.upper) {
        consider(evenlySpaced)
        consider(rebalanceFromExtendedLowerBoundaryOrNull(count, window, depth))
    }
}

private fun FractionalIndexGeneratorCore.rebalanceFromExtendedLowerBoundaryOrNull(
    count: Int,
    window: RebalanceMinorWindow,
    depth: Int,
): List<FractionalIndex>? {
    val pivot = fractionalIndexFromOwnedMinor(
        major = window.lower.major,
        minor = extendMinorWithTerminator(window.lower.minor),
    )
    if (pivot <= window.lower || pivot >= window.upper) return null

    // Use the newly available short key first, then distribute the rest to its right.
    return buildFixedPivotRebalanceCandidate(
        leftCount = 0,
        includePivot = true,
        rightCount = count - 1,
        lowerExclusive = window.lower,
        pivot = pivot,
        upperExclusive = window.upper,
        depth = depth,
    )
}
