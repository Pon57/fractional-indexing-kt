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

// Both ranked pivots and balanced plans know their output size. Reserve
// endpoint slots only for the public result, never for a recursive split.
internal inline fun buildKeyRange(
    count: Int,
    lower: FractionalIndex,
    upper: FractionalIndex,
    includeEndpoints: Boolean,
    fill: (Array<FractionalIndex?>, Int) -> Unit,
): List<FractionalIndex> {
    val start = if (includeEndpoints) 1 else 0
    val keys = arrayOfNulls<FractionalIndex>(count + 2 * start)
    if (includeEndpoints) {
        keys[0] = lower
        keys[keys.lastIndex] = upper
    }
    fill(keys, start)
    // Each writer fills exactly count interior slots before exposing the list.
    @Suppress("UNCHECKED_CAST")
    return (keys as Array<FractionalIndex>).asList()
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

    // All small windows compare with the same balanced fallback once, after
    // the optimized candidates so the existing first-wins rule is preserved.
    val interior = when {
        optimized == null -> return buildBalancedFallbackRebalance(count, lower, upper, includeEndpoints)
        count > RebalanceThresholds.OPTIMIZED_VS_BALANCED_FALLBACK -> optimized
        else -> bestRebalanceCandidateOrThrow(lower, upper) {
            consider(optimized)
            consider(buildBalancedFallbackRebalance(count, lower, upper))
        }
    }
    if (!includeEndpoints) return interior
    return buildKeyRange(count, lower, upper, includeEndpoints = true) { keys, start ->
        for (i in interior.indices) keys[start + i] = interior[i]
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
