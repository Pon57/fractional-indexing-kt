package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAroundSingleBytePivot(
    count: Int,
    window: RebalanceMinorWindow,
    depth: Int,
): List<FractionalIndex> {
    val direct = buildBalancedKeys(count, window, includeEndpoints = false)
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

internal fun buildBalancedKeys(
    count: Int,
    window: RebalanceMinorWindow,
    includeEndpoints: Boolean,
): List<FractionalIndex> {
    val major = window.lower.major
    val prefix = window.lower.minor
    val pivotIndex = window.prefixLength
    val left = window.leftByte.toUByte()
    val right = window.rightByte.toUByte()
    val generated = ArrayList<FractionalIndex>(if (includeEndpoints) count + 2 else count)
    if (includeEndpoints) generated.add(window.lower)
    val half = count / 2
    // These fresh, terminated minors keep the first byte of a compact bound
    // or use the pivot between the two compact first bytes.
    fun key(minor: UByteArray) = if (major == 0L) {
        FractionalIndex.fromCompactMinorUnsafe(minor)
    } else {
        FractionalIndex.fromMajorMinor(major, minor)
    }

    for (rank in 1..half) {
        generated.add(key(buildRankedMinor(prefix, pivotIndex, left, rank, after = true)))
    }
    if (count % 2 != 0) {
        generated.add(key(buildMinorAtPivot(prefix, pivotIndex, (left + 1u).toUByte())))
    }
    for (rank in half downTo 1) {
        generated.add(key(buildRankedMinor(prefix, pivotIndex, right, rank, after = false)))
    }
    if (includeEndpoints) generated.add(window.upper)
    return generated
}
