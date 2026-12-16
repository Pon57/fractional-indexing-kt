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
    require(count > 0) { NON_NEGATIVE_COUNT_MESSAGE }
    if (lowerEndpoint != null && upperEndpoint != null) {
        val order = lowerEndpoint.compareTo(upperEndpoint)
        when {
            order > 0 -> throw IllegalArgumentException(INVALID_ENDPOINT_ORDER_MESSAGE)
            order == 0 -> require(count == 1) { INVALID_ENDPOINT_COUNT_RANGE_MESSAGE }
            else -> require(count >= 2) { INVALID_ENDPOINT_COUNT_RANGE_MESSAGE }
        }
    }
}.map {
    // Only validation errors belong in the Result. Generation errors must propagate.
    when {
        count == 1 -> listOf(lowerEndpoint ?: upperEndpoint ?: DEFAULT_INDEX)
        lowerEndpoint == null || upperEndpoint == null -> {
            val start = upperEndpoint ?: lowerEndpoint ?: DEFAULT_INDEX
            val keys = arrayOfNulls<FractionalIndex>(count)
            keys[if (upperEndpoint == null) 0 else count - 1] = start
            var current = start
            if (upperEndpoint == null) {
                for (i in 1 until count) {
                    current = after(current)
                    keys[i] = current
                }
            } else {
                for (i in count - 2 downTo 0) {
                    current = before(current)
                    keys[i] = current
                }
            }
            // The endpoint and the loop fill every slot before the array becomes visible.
            @Suppress("UNCHECKED_CAST")
            (keys as Array<FractionalIndex>).asList()
        }
        count == 2 -> RebalanceEndpoints(lowerEndpoint, upperEndpoint)
        else -> rebalanceRange(count - 2, lowerEndpoint, upperEndpoint, depth = 0, includeEndpoints = true)
    }
}

// Store the two endpoints directly, avoiding a separate array for a range with no interior.
private class RebalanceEndpoints(
    private val lower: FractionalIndex,
    private val upper: FractionalIndex,
) : AbstractList<FractionalIndex>(), RandomAccess {
    override val size: Int get() = 2

    override fun get(index: Int): FractionalIndex = when (index) {
        0 -> lower
        1 -> upper
        else -> throw IndexOutOfBoundsException("index: $index, size: $size")
    }
}

// Callers handle empty interiors. Only the outermost call includes the endpoints.
internal fun FractionalIndexGeneratorCore.rebalanceRange(
    count: Int,
    lower: FractionalIndex,
    upper: FractionalIndex,
    depth: Int,
    includeEndpoints: Boolean = false,
): List<FractionalIndex> {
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
