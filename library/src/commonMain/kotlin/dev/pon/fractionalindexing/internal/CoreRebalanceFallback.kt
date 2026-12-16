package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.buildBalancedFallbackRebalance(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
): List<FractionalIndex> {
    if (count == 0) return emptyList()
    if (count == 1) return listOf(betweenOrdered(lowerExclusive, upperExclusive))
    val plan = FallbackRange(lowerExclusive, upperExclusive, count).full
    return ArrayList<FractionalIndex>(count).apply {
        plan.appendTo(this)
        check(size == count) { "fallback plan count must match requested count" }
    }
}

// A range always splits at the same center. For either n or n - 1 keys, each
// child needs only n / 2 or n / 2 - 1 keys. Cache these two plans on the range
// itself to reuse the center and avoid a map lookup for each subproblem.
private class FallbackRange(
    private val lower: FractionalIndex,
    private val upper: FractionalIndex,
    private val count: Int,
) {
    private val center = FractionalIndexGeneratorCore.betweenOrdered(lower, upper)
    private val left: FallbackRange? = if (count > 1) FallbackRange(lower, center, count / 2) else null
    private val right: FallbackRange? = if (count > 1) FallbackRange(center, upper, count / 2) else null
    val full: FallbackPlan = build(count)
    private var shorter: FallbackPlan? = null

    private fun plan(size: Int): FallbackPlan? = when (size) {
        0 -> null
        count -> full
        count - 1 -> shorter ?: build(size).also { shorter = it }
        else -> error("invalid fallback split")
    }

    private fun build(size: Int): FallbackPlan {
        if (size == 1) return FallbackPlan(lower, upper, null, center, null)
        val half = size / 2
        val leftPlan = left?.plan(half)
        val rightPlan = right?.plan(half)
        if (size % 2 != 0) return FallbackPlan(lower, upper, leftPlan, center, rightPlan)

        // For an even count, omit the center first, then replace one key on either side.
        val candidates = FallbackCandidates()
        candidates.consider(FallbackPlan(lower, upper, leftPlan, null, rightPlan))
        candidates.consider(FallbackPlan(lower, upper, leftPlan, center, right?.plan(half - 1)))
        candidates.consider(FallbackPlan(lower, upper, left?.plan(half - 1), center, rightPlan))
        return candidates.bestOrThrow()
    }
}

// A child always has the same endpoints. When its parent includes the center,
// the child's two outer gaps become an outer gap and an internal join.
private class FallbackPlan(
    lower: FractionalIndex,
    upper: FractionalIndex,
    private val left: FallbackPlan?,
    private val center: FractionalIndex?,
    private val right: FallbackPlan?,
) {
    val first: FractionalIndex = left?.first ?: checkNotNull(center)
    val last: FractionalIndex = right?.last ?: checkNotNull(center)
    val leading: Int = left?.leading ?: gap(lower, first)
    val trailing: Int = right?.trailing ?: gap(last, upper)
    val maxLength: Int = maxOf(left?.maxLength ?: 0, center?.encodedLength ?: 0, right?.maxLength ?: 0)
    val totalLength: Long = (left?.totalLength ?: 0L) + (center?.encodedLength ?: 0) + (right?.totalLength ?: 0L)
    val internalNextMaxLength: Int
    val internalNextTotalLength: Long

    init {
        val leftGap: Int
        val rightGap: Int
        if (center == null) {
            // Omitting the center replaces both child boundaries with a single join.
            leftGap = gap(checkNotNull(left).last, checkNotNull(right).first)
            rightGap = 0
        } else {
            leftGap = left?.trailing ?: 0
            rightGap = right?.leading ?: 0
        }
        internalNextMaxLength = maxOf(
            left?.internalNextMaxLength ?: 0,
            right?.internalNextMaxLength ?: 0,
            maxOf(leftGap, rightGap),
        )
        internalNextTotalLength = (left?.internalNextTotalLength ?: 0L) +
            (right?.internalNextTotalLength ?: 0L) + leftGap + rightGap
    }

    private fun gap(a: FractionalIndex, b: FractionalIndex): Int =
        FractionalIndexGeneratorCore.lengthBetweenOrdered(a, b)

    fun appendTo(destination: MutableList<FractionalIndex>) {
        left?.appendTo(destination)
        if (center != null) destination.add(center)
        right?.appendTo(destination)
    }
}

private class FallbackCandidates : RebalanceCandidates<FallbackPlan>() {
    override fun score(candidate: FallbackPlan): RebalanceProfileScore = with(candidate) {
        RebalanceProfileScore(
            maxLength = maxLength,
            totalLength = totalLength,
            nextMaxLength = maxOf(internalNextMaxLength, leading, trailing),
            nextTotalLength = internalNextTotalLength + leading + trailing,
        )
    }
}
