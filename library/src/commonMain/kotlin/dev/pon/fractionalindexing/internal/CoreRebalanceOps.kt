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
        else -> rebalanceRange(count - 2, lowerEndpoint, upperEndpoint, depth = 0, includeEndpoints = true)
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

// count always describes the interior. Only the outermost call includes the endpoints.
internal fun FractionalIndexGeneratorCore.rebalanceRange(
    count: Int,
    lower: FractionalIndex,
    upper: FractionalIndex,
    depth: Int,
    includeEndpoints: Boolean = false,
): List<FractionalIndex> {
    if (count == 0) return if (includeEndpoints) listOf(lower, upper) else emptyList()

    val optimized = when {
        depth >= MAX_REBALANCE_OPTIMIZATION_DEPTH -> null
        lower.major != upper.major -> rebalanceAcrossMajorGapOrNull(count, lower, upper, depth)
        else -> {
            val window = RebalanceMinorWindow(lower, upper)
            // When no scoring is needed, write the final list in one pass.
            if (window.hasSingleBytePivot && count > RebalanceThresholds.SINGLE_BYTE_PIVOT_RECURSIVE_CANDIDATE &&
                count > RebalanceThresholds.OPTIMIZED_VS_BALANCED_FALLBACK
            ) {
                return buildBalancedKeys(count, window, includeEndpoints)
            }
            optimizedMinorRebalanceOrNull(count, window, depth)
        }
    }

    val interior = when {
        optimized == null -> buildBalancedFallbackRebalance(count, lower, upper)
        count > RebalanceThresholds.OPTIMIZED_VS_BALANCED_FALLBACK -> optimized
        else -> bestWithBalancedFallback(count, lower, upper, optimized)
    }
    if (!includeEndpoints) return interior
    return ArrayList<FractionalIndex>(count + 2).apply {
        add(lower)
        addAll(interior)
        add(upper)
    }
}

private fun FractionalIndexGeneratorCore.optimizedMinorRebalanceOrNull(
    count: Int,
    window: RebalanceMinorWindow,
    depth: Int,
): List<FractionalIndex>? {
    if (window.hasSingleBytePivot) return rebalanceAroundSingleBytePivot(count, window, depth)

    // Compact keys can span lengths the minor gap cannot see, so try them first.
    val compact = rebalanceAroundZeroMajorCompactFrontierOrNull(count, window.lower, window.upper)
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
