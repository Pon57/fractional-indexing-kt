package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAroundSingleBytePivot(
    count: Int,
    window: RebalanceMinorWindow,
    depth: Int,
): List<FractionalIndex> {
    val direct = buildBalancedKeys(
        count = count,
        major = window.lower.major,
        prefix = window.lower.minor,
        pivotIndex = window.prefixLength,
        left = window.leftByte.toUByte(),
        right = window.rightByte.toUByte(),
    )
    if (count > RebalanceThresholds.SINGLE_BYTE_PIVOT_RECURSIVE_CANDIDATE) return direct

    return bestRebalanceCandidateOrThrow(window.lower, window.upper) {
        consider(direct)
        consider(buildRecursiveKeys(count, window, depth))
    }
}

private fun FractionalIndexGeneratorCore.buildRecursiveKeys(
    count: Int,
    window: RebalanceMinorWindow,
    depth: Int,
): List<FractionalIndex> {
    val remaining = count - 1
    val half = remaining / 2
    return buildShortestFixedPivotCandidate(
        distributedCount = remaining,
        leftCounts = linkedSetOf(half, (remaining + 1) / 2, half - 1, 0, remaining).filter { it >= 0 },
        includePivot = true,
        lowerExclusive = window.lower,
        pivot = window.keyAt(window.leftByte + 1),
        upperExclusive = window.upper,
        depth = depth,
    )
}

// Pass the shared prefix and pivot bytes directly so the JVM can eliminate
// the window allocation when this path skips recursive candidates.
private fun buildBalancedKeys(
    count: Int,
    major: Long,
    prefix: UByteArray,
    pivotIndex: Int,
    left: UByte,
    right: UByte,
): List<FractionalIndex> {
    val generated = ArrayList<FractionalIndex>(count)
    val half = count / 2
    fun key(minor: UByteArray) = fractionalIndexFromOwnedMinor(major, minor)

    for (rank in 1..half) {
        generated.add(key(buildPivotMinorWithAfterRank(prefix, pivotIndex, left, rank)))
    }
    if (count % 2 != 0) {
        generated.add(key(buildMinorAtPivot(prefix, pivotIndex, (left + 1u).toUByte())))
    }
    for (rank in half downTo 1) {
        generated.add(key(buildPivotMinorWithBeforeRank(prefix, pivotIndex, right, rank)))
    }
    return generated
}
