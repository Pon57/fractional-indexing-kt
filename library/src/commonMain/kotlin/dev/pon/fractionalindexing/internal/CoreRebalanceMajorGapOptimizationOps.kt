package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAcrossMajorGapOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex>? {
    if (!hasNonAdjacentMajorGap(lowerExclusive.major, upperExclusive.major)) {
        return null
    }

    val availableMajors = (upperExclusive.major.toULong() - lowerExclusive.major.toULong()) - 1uL
    if (availableMajors < count.toULong()) {
        return null
    }
    if (count == 0) return emptyList()
    if (count == 1) return listOf(betweenOrThrow(lowerExclusive, upperExclusive))

    return bestRebalanceCandidateOrThrow(lowerExclusive, upperExclusive) {
        consider(buildEvenlySpacedMajorRebalance(count, lowerExclusive, upperExclusive))
        consider(rebalanceAroundZeroMajorPivotOrNull(count, lowerExclusive, upperExclusive, depth))
        if (count <= RebalanceThresholds.MAJOR_GAP_EDGE_CANDIDATE) {
            // Fill the rest with the balanced fallback to avoid recursively exploring major edges.
            consider(rebalanceFromLowerMajorEdgeOrNull(count, lowerExclusive, upperExclusive))
            consider(rebalanceFromUpperMajorEdgeOrNull(count, lowerExclusive, upperExclusive))
        }
    }
}

private fun FractionalIndexGeneratorCore.rebalanceFromLowerMajorEdgeOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
): List<FractionalIndex>? {
    val first = after(lowerExclusive)
    if (first >= upperExclusive) return null

    return ArrayList<FractionalIndex>(count).apply {
        add(first)
        addAll(buildBalancedFallbackRebalance(count - 1, first, upperExclusive))
    }
}

private fun FractionalIndexGeneratorCore.rebalanceFromUpperMajorEdgeOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
): List<FractionalIndex>? {
    val last = before(upperExclusive)
    if (last <= lowerExclusive) return null

    return ArrayList<FractionalIndex>(count).apply {
        addAll(buildBalancedFallbackRebalance(count - 1, lowerExclusive, last))
        add(last)
    }
}

private fun FractionalIndexGeneratorCore.buildEvenlySpacedMajorRebalance(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
): List<FractionalIndex> {
    val generated = ArrayList<FractionalIndex>(count)
    val divisor = (count + 1).toULong()
    val gap = upperExclusive.major.toULong() - lowerExclusive.major.toULong()
    val quotient = gap / divisor
    val remainder = gap % divisor
    val lowerUnsignedMajor = lowerExclusive.major.toULong()

    repeat(count) { offset ->
        val step = (offset + 1).toULong()
        val delta = (quotient * step) + ((remainder * step) / divisor)
        val major = (lowerUnsignedMajor + delta).toLong()
        generated.add(
            FractionalIndex.fromMajorMinor(
                major = major,
                minor = DEFAULT_MINOR,
            ),
        )
    }

    return generated
}

private fun FractionalIndexGeneratorCore.rebalanceAroundZeroMajorPivotOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex>? {
    if (lowerExclusive.major >= 0L || upperExclusive.major <= 0L) {
        return null
    }

    val pivot = DEFAULT_INDEX
    val leftAvailable = (-lowerExclusive.major).toULong() - 1uL
    val rightAvailable = upperExclusive.major.toULong() - 1uL
    return chooseBestFixedPivotCandidateOrNull(
        count = count,
        lowerExclusive = lowerExclusive,
        pivot = pivot,
        upperExclusive = upperExclusive,
        leftAvailable = leftAvailable,
        rightAvailable = rightAvailable,
        depth = depth,
    )
}
