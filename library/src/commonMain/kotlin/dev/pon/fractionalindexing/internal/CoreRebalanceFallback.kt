package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.buildBalancedFallbackRebalance(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    includeEndpoints: Boolean = false,
): List<FractionalIndex> {
    if (count == 0) return if (includeEndpoints) listOf(lowerExclusive, upperExclusive) else emptyList()
    if (count == 1) {
        val key = betweenOrdered(lowerExclusive, upperExclusive)
        return if (includeEndpoints) listOf(lowerExclusive, key, upperExclusive) else listOf(key)
    }
    val plan = FallbackRange(lowerExclusive, upperExclusive, count).full
    return buildKeyRange(count, lowerExclusive, upperExclusive, includeEndpoints) { keys, start ->
        check(plan.writeTo(keys, start) == start + count) { "fallback plan count must match requested count" }
    }
}

// A parent requests only n or n - 1 keys from a child. Compute both
// together when needed, sharing the same center and child plans.
private class FallbackRange(
    lower: FractionalIndex,
    upper: FractionalIndex,
    count: Int,
    needShorter: Boolean = false,
) {
    val full: FallbackPlan
    val shorter: FallbackPlan?

    init {
        val center = FractionalIndexGeneratorCore.betweenOrdered(lower, upper)
        val half = count / 2
        val even = count % 2 == 0
        val needEvenPlan = even || needShorter
        val left = if (half > 0) FallbackRange(lower, center, half, needEvenPlan) else null
        val right = if (half > 0) FallbackRange(center, upper, half, needEvenPlan) else null

        // The even plan omits the center first, then replaces a key on either side.
        val evenPlan = if (needEvenPlan && left != null && right != null) {
            val omitted = FallbackPlan(lower, upper, left.full, null, right.full)
            val shorterRight = FallbackPlan(lower, upper, left.full, center, right.shorter)
            val shorterLeft = FallbackPlan(lower, upper, left.shorter, center, right.full)
            val best = if (shorterRight < omitted) shorterRight else omitted
            if (shorterLeft < best) shorterLeft else best
        } else null

        if (even) {
            full = checkNotNull(evenPlan)
            shorter = if (needShorter) FallbackPlan(lower, upper, left?.shorter, center, right?.shorter) else null
        } else {
            full = FallbackPlan(lower, upper, left?.full, center, right?.full)
            shorter = evenPlan
        }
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
    private val internalNextMaxLength: Int
    private val internalNextTotalLength: Long
    val nextMaxLength: Int get() = maxOf(internalNextMaxLength, leading, trailing)
    val nextTotalLength: Long get() = internalNextTotalLength + leading + trailing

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

    operator fun compareTo(other: FallbackPlan): Int = compareProfiles(
        maxLength, other.maxLength, totalLength, other.totalLength,
    ) {
        compareLengthTotals(nextMaxLength, other.nextMaxLength, nextTotalLength, other.nextTotalLength)
    }

    private fun gap(a: FractionalIndex, b: FractionalIndex): Int =
        FractionalIndexGeneratorCore.lengthBetweenOrdered(a, b)

    fun writeTo(keys: Array<FractionalIndex?>, start: Int): Int {
        var i = left?.writeTo(keys, start) ?: start
        if (center != null) keys[i++] = center
        return right?.writeTo(keys, i) ?: i
    }
}
