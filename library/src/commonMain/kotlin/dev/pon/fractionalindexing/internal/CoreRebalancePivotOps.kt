package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.chooseBestFixedPivotCandidateOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    pivot: FractionalIndex,
    upperExclusive: FractionalIndex,
    leftAvailable: ULong,
    rightAvailable: ULong,
    depth: Int,
    exhaustive: Boolean = false,
): List<FractionalIndex>? {
    fun bestSplit(includePivot: Boolean): List<FractionalIndex>? {
        val distributedCount = if (includePivot) count - 1 else count
        val leftCounts = candidateLeftCountsOrNull(
            distributedCount = distributedCount,
            leftAvailable = leftAvailable,
            rightAvailable = rightAvailable,
            includePivot = includePivot,
            exhaustive = exhaustive,
        ) ?: return null
        return buildShortestFixedPivotCandidate(
            distributedCount = distributedCount,
            leftCounts = leftCounts,
            includePivot = includePivot,
            lowerExclusive = lowerExclusive,
            pivot = pivot,
            upperExclusive = upperExclusive,
            depth = depth,
        )
    }

    // Keep the split without the pivot first so it wins profile ties.
    return bestRebalanceCandidateOrNull(lowerExclusive, upperExclusive) {
        consider(bestSplit(includePivot = false))
        if (count > 0) consider(bestSplit(includePivot = true))
    }
}

private fun candidateLeftCountsOrNull(
    distributedCount: Int,
    leftAvailable: ULong,
    rightAvailable: ULong,
    includePivot: Boolean,
    exhaustive: Boolean,
): Iterable<Int>? {
    check(distributedCount >= 0) { "distributedCount must be non-negative" }
    val total = distributedCount.toULong()
    val totalAvailable = leftAvailable + rightAvailable
    if (totalAvailable < total) return null

    // The right side must hold every key not assigned to the left.
    val minLeft = distributedCount - minOf(rightAvailable, total).toInt()
    val maxLeft = minOf(leftAvailable, total).toInt()
    if (exhaustive) return minLeft..maxLeft

    val half = distributedCount / 2
    if (!includePivot) return listOf(half.coerceIn(minLeft, maxLeft))

    val preferred = proportionalLeftCount(total, leftAvailable, totalAvailable).coerceIn(minLeft, maxLeft)
    return distinctSplits(
        minLeft,
        maxLeft,
        preferred,
        half,
        (distributedCount + 1) / 2,
        preferred - 1,
        preferred + 1,
        minLeft,
        maxLeft,
        0,
        distributedCount,
    )
}

// At most nine proposed splits. Preserve their order without a hash table.
internal fun distinctSplits(min: Int, max: Int, vararg proposals: Int): List<Int> =
    ArrayList<Int>(proposals.size).apply {
        for (split in proposals) if (split in min..max && split !in this) add(split)
    }

private fun proportionalLeftCount(total: ULong, leftAvailable: ULong, totalAvailable: ULong): Int {
    if (total == 0uL) return 0
    return if (leftAvailable <= ULong.MAX_VALUE / total) {
        ((total * leftAvailable) / totalAvailable).toInt()
    } else {
        // Divide first to avoid overflow. A rounding difference of one is fine for this hint.
        (leftAvailable / (totalAvailable / total)).coerceAtMost(total).toInt()
    }
}

internal fun FractionalIndexGeneratorCore.buildShortestFixedPivotCandidate(
    distributedCount: Int,
    leftCounts: Iterable<Int>,
    includePivot: Boolean,
    lowerExclusive: FractionalIndex,
    pivot: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex> {
    return bestRebalanceCandidateOrThrow(lowerExclusive, upperExclusive) {
        for (leftCount in leftCounts) {
            consider(
                buildFixedPivotRebalanceCandidate(
                    leftCount = leftCount,
                    includePivot = includePivot,
                    rightCount = distributedCount - leftCount,
                    lowerExclusive = lowerExclusive,
                    pivot = pivot,
                    upperExclusive = upperExclusive,
                    depth = depth,
                ),
            )
        }
    }
}

internal fun FractionalIndexGeneratorCore.buildFixedPivotRebalanceCandidate(
    leftCount: Int,
    includePivot: Boolean,
    rightCount: Int,
    lowerExclusive: FractionalIndex,
    pivot: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex> {
    check(leftCount >= 0) { "leftCount must be non-negative" }
    check(rightCount >= 0) { "rightCount must be non-negative" }

    val generated = ArrayList<FractionalIndex>(leftCount + rightCount + if (includePivot) 1 else 0)
    if (leftCount > 0) {
        generated.addAll(rebalanceRange(leftCount, lowerExclusive, pivot, depth + 1))
    }
    if (includePivot) generated.add(pivot)
    if (rightCount > 0) {
        generated.addAll(rebalanceRange(rightCount, pivot, upperExclusive, depth + 1))
    }
    return generated
}
