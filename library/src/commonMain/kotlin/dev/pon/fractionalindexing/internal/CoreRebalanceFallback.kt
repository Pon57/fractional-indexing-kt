package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

private data class FallbackState(
    val count: Int,
    val lower: FractionalIndex,
    val upper: FractionalIndex,
)

internal fun FractionalIndexGeneratorCore.buildBalancedFallbackRebalance(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
): List<FractionalIndex> {
    val cache = HashMap<FallbackState, FallbackPlan>()

    fun build(remaining: Int, lower: FractionalIndex, upper: FractionalIndex): FallbackPlan? {
        if (remaining == 0) return null
        return cache.getOrPut(FallbackState(remaining, lower, upper)) {
            val center = betweenOrThrow(lower, upper)
            if (remaining == 1) return@getOrPut FallbackPlan(null, center, null)

            val half = remaining / 2
            val left = build(half, lower, center)
            val right = build(half, center, upper)
            if (remaining % 2 != 0) return@getOrPut FallbackPlan(left, center, right)

            // For an even count, omit the center first, then replace one key on either side.
            val candidates = FallbackCandidates(lower, upper)
            val gaps = candidates.gapLengths
            candidates.consider(FallbackPlan(left, null, right, gaps))
            candidates.consider(FallbackPlan(left, center, build(half - 1, center, upper), gaps))
            candidates.consider(FallbackPlan(build(half - 1, lower, center), center, right, gaps))
            candidates.bestOrThrow()
        }
    }

    val plan = build(count, lowerExclusive, upperExclusive)
    // Release losing plans before flattening the winner.
    cache.clear()
    return ArrayList<FractionalIndex>(count).apply {
        plan?.appendTo(this)
        check(size == count) { "fallback plan count must match requested count" }
    }
}

// A nonempty subtree stores the lengths of its keys and internal gaps. A missing child
// contributes no keys or gaps. Only the joins between the parts need new measurements.
private class FallbackPlan(
    private val left: FallbackPlan?,
    private val center: FractionalIndex?,
    private val right: FallbackPlan?,
    gapLengths: MutableMap<RebalanceGapKey, Int>? = null,
) {
    val first: FractionalIndex = left?.first ?: checkNotNull(center)
    val last: FractionalIndex = right?.last ?: checkNotNull(center)
    val maxLength: Int = maxOf(left?.maxLength ?: 0, center?.encodedLength ?: 0, right?.maxLength ?: 0)
    val totalLength: Long = (left?.totalLength ?: 0L) + (center?.encodedLength ?: 0) + (right?.totalLength ?: 0L)
    val internalNextMaxLength: Int
    val internalNextTotalLength: Long

    init {
        // Without a center the only new gap runs directly from left to right.
        val leftGap = gapLengthOrZero(left?.last, center, gapLengths)
        val rightGap = gapLengthOrZero(center ?: left?.last, right?.first, gapLengths)
        internalNextMaxLength = maxOf(
            left?.internalNextMaxLength ?: 0,
            right?.internalNextMaxLength ?: 0,
            maxOf(leftGap, rightGap),
        )
        internalNextTotalLength = (left?.internalNextTotalLength ?: 0L) +
            (right?.internalNextTotalLength ?: 0L) + leftGap + rightGap
    }

    fun appendTo(destination: MutableList<FractionalIndex>) {
        left?.appendTo(destination)
        if (center != null) destination.add(center)
        right?.appendTo(destination)
    }
}

private fun gapLengthOrZero(
    lower: FractionalIndex?,
    upper: FractionalIndex?,
    gapLengths: MutableMap<RebalanceGapKey, Int>?,
): Int = when {
    lower == null || upper == null -> 0
    gapLengths == null -> FractionalIndexGeneratorCore.betweenOrThrow(lower, upper).encodedLength
    else -> FractionalIndexGeneratorCore.immediateBetweenLength(lower, upper, gapLengths)
}

private class FallbackCandidates(
    lower: FractionalIndex,
    upper: FractionalIndex,
) : RebalanceCandidates<FallbackPlan>(lower, upper) {
    override fun score(candidate: FallbackPlan): RebalanceProfileScore {
        // The two outer gaps depend on the current bounds, not just the subtree.
        val leading = FractionalIndexGeneratorCore.immediateBetweenLength(lower, candidate.first, gapLengths)
        val trailing = FractionalIndexGeneratorCore.immediateBetweenLength(candidate.last, upper, gapLengths)
        return RebalanceProfileScore(
            maxLength = candidate.maxLength,
            totalLength = candidate.totalLength,
            nextMaxLength = maxOf(candidate.internalNextMaxLength, leading, trailing),
            nextTotalLength = candidate.internalNextTotalLength + leading + trailing,
        )
    }
}
