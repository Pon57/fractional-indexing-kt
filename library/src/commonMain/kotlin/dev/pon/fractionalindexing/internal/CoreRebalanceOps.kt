package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

// Maximum recursion depth for the optimization pipeline. When exceeded,
// rebalanceWithinExclusiveBounds skips optimization and falls back to balanced
// binary splitting, which has O(log count) depth on its own and does not
// re-enter the pipeline.
//
// Depth consumption varies by strategy:
//  - Binary pivot splits (buildFixedPivotRebalanceCandidate): O(log count),
//    each side increments depth by 1 and halves the remaining count.
//  - Linear boundary extension (rebalanceFromExtendedLowerBoundaryOrNull):
//    O(depth) — each call consumes one key and increments depth by 1, so
//    the limit directly caps how many extensions can chain before fallback.
//
// 12 covers binary splits up to count ≈ 4096 and allows up to 12 chained
// boundary extensions before forcing the balanced fallback.
private const val MAX_REBALANCE_OPTIMIZATION_DEPTH = 12

private data class FallbackRebalanceState(
    val remaining: Int,
    val lower: FractionalIndex,
    val upper: FractionalIndex,
)

// A fallback candidate is kept as a tree with composable profile aggregates.
// This lets every recursive state compare the same scores as the flattened-list
// implementation while only materializing the winning root plan once.
private sealed interface FallbackRebalancePlan {
    val count: Int
    val firstOrNull: FractionalIndex?
    val lastOrNull: FractionalIndex?
    val maxLength: Int
    val totalLength: Long
    val internalNextMaxLength: Int
    val internalNextTotalLength: Long

    fun appendTo(destination: MutableList<FractionalIndex>)
}

private object EmptyFallbackRebalancePlan : FallbackRebalancePlan {
    override val count: Int = 0
    override val firstOrNull: FractionalIndex? = null
    override val lastOrNull: FractionalIndex? = null
    override val maxLength: Int = 0
    override val totalLength: Long = 0L
    override val internalNextMaxLength: Int = 0
    override val internalNextTotalLength: Long = 0L

    override fun appendTo(destination: MutableList<FractionalIndex>) = Unit
}

private class SingletonFallbackRebalancePlan(
    private val index: FractionalIndex,
) : FallbackRebalancePlan {
    override val count: Int = 1
    override val firstOrNull: FractionalIndex = index
    override val lastOrNull: FractionalIndex = index
    override val maxLength: Int = index.encodedLength
    override val totalLength: Long = index.encodedLength.toLong()
    override val internalNextMaxLength: Int = 0
    override val internalNextTotalLength: Long = 0L

    override fun appendTo(destination: MutableList<FractionalIndex>) {
        destination.add(index)
    }
}

private class CompositeFallbackRebalancePlan(
    private val left: FallbackRebalancePlan,
    private val centerOrNull: FractionalIndex?,
    private val right: FallbackRebalancePlan,
    override val count: Int,
    override val firstOrNull: FractionalIndex,
    override val lastOrNull: FractionalIndex,
    override val maxLength: Int,
    override val totalLength: Long,
    override val internalNextMaxLength: Int,
    override val internalNextTotalLength: Long,
) : FallbackRebalancePlan {
    override fun appendTo(destination: MutableList<FractionalIndex>) {
        left.appendTo(destination)
        if (centerOrNull != null) {
            destination.add(centerOrNull)
        }
        right.appendTo(destination)
    }
}

private class FallbackRebalancePlanAccumulator(
    private val core: FractionalIndexGeneratorCore,
    private val lowerExclusive: FractionalIndex,
    private val upperExclusive: FractionalIndex,
    private val immediateBetweenLengthCache: MutableMap<RebalanceGapKey, Int>,
) {
    private var bestPlan: FallbackRebalancePlan? = null
    private var bestScore: RebalanceProfileScore? = null

    fun consider(plan: FallbackRebalancePlan) {
        val score = core.scoreFallbackRebalancePlan(
            plan = plan,
            lowerExclusive = lowerExclusive,
            upperExclusive = upperExclusive,
            immediateBetweenLengthCache = immediateBetweenLengthCache,
        )
        val currentBestScore = bestScore
        if (currentBestScore == null || score < currentBestScore) {
            bestPlan = plan
            bestScore = score
        }
    }

    fun bestOrThrow(): FallbackRebalancePlan =
        checkNotNull(bestPlan) { "fallback candidates must not be empty" }
}

internal fun FractionalIndexGeneratorCore.rebalanceKeys(
    count: Int,
    lowerEndpoint: FractionalIndex?,
    upperEndpoint: FractionalIndex?,
): Result<List<FractionalIndex>> = invalidArgumentToResult {
    validateRebalanceArgumentsOrThrow(count, lowerEndpoint, upperEndpoint)
}.map {
    // Only validation errors belong in the Result. Generation errors must propagate.
    when {
        count == 0 -> emptyList()
        upperEndpoint == null -> rebalanceFrom(count, lowerEndpoint ?: DEFAULT_INDEX)
        lowerEndpoint == null -> rebalanceTo(count, upperEndpoint)
        count == 1 -> listOf(lowerEndpoint)
        else -> rebalanceWithinEndpoints(count, lowerEndpoint, upperEndpoint)
    }
}

private fun FractionalIndexGeneratorCore.validateRebalanceArgumentsOrThrow(
    count: Int,
    lowerEndpoint: FractionalIndex?,
    upperEndpoint: FractionalIndex?,
) {
    require(count >= 0) { NON_NEGATIVE_COUNT_MESSAGE }
    if (count == 0 || lowerEndpoint == null || upperEndpoint == null) return

    val endpointOrder = lowerEndpoint.compareTo(upperEndpoint)
    when {
        endpointOrder > 0 -> throw IllegalArgumentException(INVALID_ENDPOINT_ORDER_MESSAGE)
        endpointOrder == 0 -> require(count == 1) { INVALID_ENDPOINT_COUNT_RANGE_MESSAGE }
        else -> require(count >= 2) { INVALID_ENDPOINT_COUNT_RANGE_MESSAGE }
    }
}

private fun FractionalIndexGeneratorCore.rebalanceFrom(
    count: Int,
    lowerEndpoint: FractionalIndex,
): List<FractionalIndex> {
    val generated = ArrayList<FractionalIndex>(count)
    var current = lowerEndpoint
    generated.add(current)

    repeat(count - 1) {
        current = after(current)
        generated.add(current)
    }
    return generated
}

private fun FractionalIndexGeneratorCore.rebalanceTo(
    count: Int,
    upperEndpoint: FractionalIndex,
): List<FractionalIndex> {
    val generated = MutableList(count) { upperEndpoint }
    var current = upperEndpoint
    for (index in count - 2 downTo 0) {
        current = before(current)
        generated[index] = current
    }
    return generated
}

private fun FractionalIndexGeneratorCore.rebalanceWithinEndpoints(
    count: Int,
    lowerEndpoint: FractionalIndex,
    upperEndpoint: FractionalIndex,
): List<FractionalIndex> {
    if (count == 2) {
        return listOf(lowerEndpoint, upperEndpoint)
    }

    val interior = rebalanceWithinExclusiveBounds(
        count = count - 2,
        lowerExclusive = lowerEndpoint,
        upperExclusive = upperEndpoint,
    )
    return ArrayList<FractionalIndex>(count).apply {
        add(lowerEndpoint)
        addAll(interior)
        add(upperEndpoint)
    }
}

internal fun FractionalIndexGeneratorCore.rebalanceWithinExclusiveBounds(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int = 0,
): List<FractionalIndex> {
    if (count == 0) return emptyList()

    val optimized = optimizedRebalanceOrNull(count, lowerExclusive, upperExclusive, depth)
        ?: return buildBalancedFallbackRebalance(count, lowerExclusive, upperExclusive)
    if (count > RebalanceThresholds.OPTIMIZED_VS_BALANCED_FALLBACK) return optimized

    return bestWithBalancedFallback(count, lowerExclusive, upperExclusive, optimized)
}

private fun FractionalIndexGeneratorCore.optimizedRebalanceOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex>? {
    if (depth >= MAX_REBALANCE_OPTIMIZATION_DEPTH) return null

    // First applicable strategy wins. Compact keys can span lengths the minor gap cannot see.
    return rebalanceAcrossMajorGapOrNull(count, lowerExclusive, upperExclusive, depth)
        ?: rebalanceAroundSingleBytePivotOrNull(count, lowerExclusive, upperExclusive, depth)
        ?: rebalanceAroundZeroMajorCompactFrontierOrNull(count, lowerExclusive, upperExclusive)
        ?: rebalanceAcrossMinorGapOrNull(count, lowerExclusive, upperExclusive, depth)
        ?: rebalanceAcrossLengthBoundaryOrNull(count, lowerExclusive, upperExclusive, depth)
}

internal fun FractionalIndexGeneratorCore.bestWithBalancedFallback(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    candidate: List<FractionalIndex>?,
): List<FractionalIndex> = bestRebalanceCandidateOrThrow(lowerExclusive, upperExclusive) {
    consider(candidate)
    consider(buildBalancedFallbackRebalance(count, lowerExclusive, upperExclusive))
}

internal fun FractionalIndexGeneratorCore.buildBalancedFallbackRebalance(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
): List<FractionalIndex> {
    val cache = HashMap<FallbackRebalanceState, FallbackRebalancePlan>()

    fun buildBalancedPlan(
        remaining: Int,
        lower: FractionalIndex,
        upper: FractionalIndex,
    ): FallbackRebalancePlan = cache.getOrPut(
        FallbackRebalanceState(
            remaining = remaining,
            lower = lower,
            upper = upper,
        ),
    ) {
        if (remaining == 0) {
            return@getOrPut EmptyFallbackRebalancePlan
        }

        val center = betweenOrThrow(lower, upper)
        if (remaining == 1) {
            return@getOrPut SingletonFallbackRebalancePlan(center)
        }

        fun buildCandidate(
            leftCount: Int,
            includeCenter: Boolean,
            immediateBetweenLengthCache: MutableMap<RebalanceGapKey, Int>?,
        ): FallbackRebalancePlan {
            val rightCount = remaining - leftCount - if (includeCenter) 1 else 0
            return buildCompositeFallbackRebalancePlan(
                left = buildBalancedPlan(leftCount, lower, center),
                centerOrNull = center.takeIf { includeCenter },
                right = buildBalancedPlan(rightCount, center, upper),
                immediateBetweenLengthCache = immediateBetweenLengthCache,
            )
        }

        val half = remaining / 2
        if (remaining % 2 != 0) {
            return@getOrPut buildCandidate(half, includeCenter = true, immediateBetweenLengthCache = null)
        }

        // For even counts, try an equal split first, then put the center on either side.
        val gapLengths = HashMap<RebalanceGapKey, Int>()
        val candidates = FallbackRebalancePlanAccumulator(this, lower, upper, gapLengths)
        candidates.consider(buildCandidate(half, includeCenter = false, gapLengths))
        candidates.consider(buildCandidate(half, includeCenter = true, gapLengths))
        candidates.consider(buildCandidate(half - 1, includeCenter = true, gapLengths))
        candidates.bestOrThrow()
    }

    val plan = buildBalancedPlan(
        remaining = count,
        lower = lowerExclusive,
        upper = upperExclusive,
    )
    check(plan.count == count) { "fallback plan count must match requested count" }
    // Plans explored only for scoring are no longer needed while the winner is materialized.
    cache.clear()
    return ArrayList<FractionalIndex>(count).apply {
        plan.appendTo(this)
    }
}

private fun FractionalIndexGeneratorCore.buildCompositeFallbackRebalancePlan(
    left: FallbackRebalancePlan,
    centerOrNull: FractionalIndex?,
    right: FallbackRebalancePlan,
    immediateBetweenLengthCache: MutableMap<RebalanceGapKey, Int>?,
): FallbackRebalancePlan {
    val first = left.firstOrNull ?: centerOrNull ?: right.firstOrNull
    val last = right.lastOrNull ?: centerOrNull ?: left.lastOrNull
    checkNotNull(first) { "composite fallback plan must not be empty" }
    checkNotNull(last) { "composite fallback plan must not be empty" }

    var internalNextMaxLength = maxOf(
        left.internalNextMaxLength,
        right.internalNextMaxLength,
    )
    var internalNextTotalLength =
        left.internalNextTotalLength + right.internalNextTotalLength
    var previous = left.lastOrNull

    if (centerOrNull != null) {
        val previousIndex = previous
        if (previousIndex != null) {
            val length = fallbackImmediateBetweenLength(
                lowerBound = previousIndex,
                upperBound = centerOrNull,
                immediateBetweenLengthCache = immediateBetweenLengthCache,
            )
            internalNextMaxLength = maxOf(internalNextMaxLength, length)
            internalNextTotalLength += length.toLong()
        }
        previous = centerOrNull
    }

    val rightFirst = right.firstOrNull
    if (previous != null && rightFirst != null) {
        val length = fallbackImmediateBetweenLength(
            lowerBound = previous,
            upperBound = rightFirst,
            immediateBetweenLengthCache = immediateBetweenLengthCache,
        )
        internalNextMaxLength = maxOf(internalNextMaxLength, length)
        internalNextTotalLength += length.toLong()
    }

    val centerLength = centerOrNull?.encodedLength ?: 0
    return CompositeFallbackRebalancePlan(
        left = left,
        centerOrNull = centerOrNull,
        right = right,
        count = left.count + right.count + if (centerOrNull == null) 0 else 1,
        firstOrNull = first,
        lastOrNull = last,
        maxLength = maxOf(left.maxLength, centerLength, right.maxLength),
        totalLength = left.totalLength + centerLength.toLong() + right.totalLength,
        internalNextMaxLength = internalNextMaxLength,
        internalNextTotalLength = internalNextTotalLength,
    )
}

private fun FractionalIndexGeneratorCore.scoreFallbackRebalancePlan(
    plan: FallbackRebalancePlan,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    immediateBetweenLengthCache: MutableMap<RebalanceGapKey, Int>,
): RebalanceProfileScore {
    val first = plan.firstOrNull
    if (first == null) {
        val nextLength = immediateBetweenLength(
            lowerBound = lowerExclusive,
            upperBound = upperExclusive,
            immediateBetweenLengthCache = immediateBetweenLengthCache,
        )
        return RebalanceProfileScore(
            maxLength = 0,
            totalLength = 0L,
            nextMaxLength = nextLength,
            nextTotalLength = nextLength.toLong(),
        )
    }

    val leadingLength = immediateBetweenLength(
        lowerBound = lowerExclusive,
        upperBound = first,
        immediateBetweenLengthCache = immediateBetweenLengthCache,
    )
    val trailingLength = immediateBetweenLength(
        lowerBound = checkNotNull(plan.lastOrNull),
        upperBound = upperExclusive,
        immediateBetweenLengthCache = immediateBetweenLengthCache,
    )
    return RebalanceProfileScore(
        maxLength = plan.maxLength,
        totalLength = plan.totalLength,
        nextMaxLength = maxOf(
            plan.internalNextMaxLength,
            leadingLength,
            trailingLength,
        ),
        nextTotalLength = plan.internalNextTotalLength +
            leadingLength.toLong() +
            trailingLength.toLong(),
    )
}

private fun FractionalIndexGeneratorCore.fallbackImmediateBetweenLength(
    lowerBound: FractionalIndex,
    upperBound: FractionalIndex,
    immediateBetweenLengthCache: MutableMap<RebalanceGapKey, Int>?,
): Int {
    return if (immediateBetweenLengthCache == null) {
        betweenOrThrow(lowerBound, upperBound).encodedLength
    } else {
        immediateBetweenLength(
            lowerBound = lowerBound,
            upperBound = upperBound,
            immediateBetweenLengthCache = immediateBetweenLengthCache,
        )
    }
}
