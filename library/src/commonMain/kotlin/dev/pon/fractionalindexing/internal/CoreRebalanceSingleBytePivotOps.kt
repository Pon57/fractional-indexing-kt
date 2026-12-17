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
        leftCounts = distinctSplits(0, remaining, half, (remaining + 1) / 2, half - 1, 0, remaining),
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
    fun key(minor: UByteArray) = if (major == 0L) {
        FractionalIndex.fromCompactMinorUnsafe(minor)
    } else {
        FractionalIndex.fromMajorMinor(major, minor)
    }

    val prefix = window.lower.minor
    val pivotIndex = window.prefixLength
    val left = window.leftByte.toUByte()
    val right = window.rightByte.toUByte()
    return buildKeyRange(count, window.lower, window.upper, includeEndpoints) { keys, start ->
        val half = count / 2
        // For a one-byte prefix, both ranks fit in four bytes through the
        // shorter (after) stride. Hoist the shared byte and skip per-rank sizing.
        val direct = if (pivotIndex == 1) minOf(half, AFTER_RANK_STRIDE) else 0
        if (direct > 0) {
            val first = prefix[0]
            val end = FractionalIndex.TERMINATOR
            for (rank in 1..direct) {
                keys[start + rank - 1] = key(ubyteArrayOf(first, left, (end.toInt() + rank).toUByte(), end))
                keys[start + count - rank] = key(ubyteArrayOf(first, right, (end.toInt() - rank).toUByte(), end))
            }
        }
        for (rank in direct + 1..half) {
            keys[start + rank - 1] = key(buildRankedMinor(prefix, pivotIndex, left, rank, after = true))
            keys[start + count - rank] = key(buildRankedMinor(prefix, pivotIndex, right, rank, after = false))
        }
        if (count % 2 != 0) {
            keys[start + half] = key(buildMinorAtPivot(prefix, pivotIndex, (left + 1u).toUByte()))
        }
    }
}
