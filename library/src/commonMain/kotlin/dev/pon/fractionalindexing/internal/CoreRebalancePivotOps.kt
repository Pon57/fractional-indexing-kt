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
    return linkedSetOf(
        preferred,
        half,
        (distributedCount + 1) / 2,
        preferred - 1,
        preferred + 1,
        minLeft,
        maxLeft,
        0,
        distributedCount,
    ).filter { it in minLeft..maxLeft }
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

private fun FractionalIndexGeneratorCore.buildFixedPivotRebalanceCandidate(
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
        generated.addAll(rebalanceWithinExclusiveBounds(leftCount, lowerExclusive, pivot, depth + 1))
    }
    if (includePivot) generated.add(pivot)
    if (rightCount > 0) {
        generated.addAll(rebalanceWithinExclusiveBounds(rightCount, pivot, upperExclusive, depth + 1))
    }
    return generated
}

internal fun FractionalIndexGeneratorCore.buildSingleBytePivotBalancedRebalance(
    count: Int,
    major: Long,
    pivotIndex: Int,
    leftMinor: UByteArray,
    rightMinor: UByteArray,
    leftByte: Int,
    rightByte: Int,
): List<FractionalIndex> {
    val generated = ArrayList<FractionalIndex>(count)
    val leftCount = count / 2
    val includePivot = (count % 2) != 0
    val rightCount = count / 2
    val buildIndex: (UByteArray) -> FractionalIndex = { minor ->
        fractionalIndexFromOwnedMinor(
            major = major,
            minor = minor,
        )
    }

    for (offset in 1..leftCount) {
        generated.add(
            buildIndex(
                buildPivotMinorWithAfterRank(
                    prefix = leftMinor,
                    prefixLength = pivotIndex,
                    pivotByte = leftByte.toUByte(),
                    rank = offset,
                ),
            ),
        )
    }

    if (includePivot) {
        generated.add(
            buildIndex(
                buildMinorAtPivot(
                    prefix = leftMinor,
                    prefixLength = pivotIndex,
                    pivotByte = (leftByte + 1).toUByte(),
                ),
            ),
        )
    }

    for (offset in rightCount downTo 1) {
        generated.add(
            buildIndex(
                buildPivotMinorWithBeforeRank(
                    prefix = rightMinor,
                    prefixLength = pivotIndex,
                    pivotByte = rightByte.toUByte(),
                    rank = offset,
                ),
            ),
        )
    }

    return generated
}

internal fun FractionalIndexGeneratorCore.extraCompactSuccessorCapacityOrZero(
    pivot: FractionalIndex,
    upperExclusive: FractionalIndex,
): ULong {
    if (pivot != DEFAULT_INDEX) {
        return 0uL
    }

    val compactSuccessor = after(pivot)
    return if (compactSuccessor < upperExclusive) 1uL else 0uL
}
