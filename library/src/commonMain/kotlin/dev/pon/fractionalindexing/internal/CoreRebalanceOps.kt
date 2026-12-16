package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

// Twelve levels cover balanced splits of about 4096 keys and cap one-sided
// extensions, which may consume only one key per level. The balanced fallback
// has its own logarithmic recursion and never re-enters the optimization pipeline.
private const val MAX_REBALANCE_OPTIMIZATION_DEPTH = 12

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

    if (lowerExclusive.major != upperExclusive.major) {
        return rebalanceAcrossMajorGapOrNull(count, lowerExclusive, upperExclusive, depth)
    }

    val window = RebalanceMinorWindow(lowerExclusive, upperExclusive)
    if (window.hasSingleBytePivot) return rebalanceAroundSingleBytePivot(count, window, depth)

    // Compact keys can span lengths the minor gap cannot see, so try them first.
    val compact = rebalanceAroundZeroMajorCompactFrontierOrNull(count, lowerExclusive, upperExclusive)
    if (compact != null) return compact

    return if (window.isLengthBoundary) {
        rebalanceAcrossLengthBoundaryOrNull(count, window, depth)
    } else {
        rebalanceAcrossMinorGapOrNull(count, window, depth)
    }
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
