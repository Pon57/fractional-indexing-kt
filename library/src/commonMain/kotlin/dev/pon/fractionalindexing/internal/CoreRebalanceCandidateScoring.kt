package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal class RebalanceProfileScore(
    val maxLength: Int,
    val totalLength: Long,
    val nextMaxLength: Int,
    val nextTotalLength: Long,
) : Comparable<RebalanceProfileScore> {
    override fun compareTo(other: RebalanceProfileScore): Int = compareProfiles(
        maxLength, other.maxLength, totalLength, other.totalLength,
    ) {
        compareLengthTotals(nextMaxLength, other.nextMaxLength, nextTotalLength, other.nextTotalLength)
    }
}

internal inline fun compareProfiles(
    maxA: Int, maxB: Int, totalA: Long, totalB: Long,
    compareNext: () -> Int,
): Int {
    val direct = compareLengthTotals(maxA, maxB, totalA, totalB)
    return if (direct == 0) compareNext() else direct
}

internal fun compareLengthTotals(maxA: Int, maxB: Int, totalA: Long, totalB: Long): Int =
    if (maxA != maxB) maxA.compareTo(maxB) else totalA.compareTo(totalB)

internal class RebalanceListCandidates(
    private val lower: FractionalIndex,
    private val upper: FractionalIndex,
) {
    private var best: List<FractionalIndex>? = null
    private var bestScore: RebalanceProfileScore? = null

    fun consider(candidate: List<FractionalIndex>?) {
        if (candidate == null) return
        val candidateScore = FractionalIndexGeneratorCore.scoreRebalanceProfile(lower, upper, candidate)
        val currentBest = bestScore
        // Candidate order breaks ties for both generated lists and fallback plans.
        if (currentBest == null || candidateScore < currentBest) {
            best = candidate
            bestScore = candidateScore
        }
    }

    fun bestOrNull(): List<FractionalIndex>? = best

    fun bestOrThrow(): List<FractionalIndex> = checkNotNull(best) { "candidates must not be empty" }
}

internal inline fun FractionalIndexGeneratorCore.bestRebalanceCandidateOrThrow(
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    block: RebalanceListCandidates.() -> Unit,
): List<FractionalIndex> = RebalanceListCandidates(lowerExclusive, upperExclusive)
    .apply(block).bestOrThrow()

internal inline fun FractionalIndexGeneratorCore.bestRebalanceCandidateOrNull(
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    block: RebalanceListCandidates.() -> Unit,
): List<FractionalIndex>? = RebalanceListCandidates(lowerExclusive, upperExclusive)
    .apply(block).bestOrNull()

internal fun FractionalIndexGeneratorCore.scoreRebalanceProfile(
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    generated: List<FractionalIndex>,
): RebalanceProfileScore {
    var maxLength = 0
    var totalLength = 0L
    var nextMaxLength = 0
    var nextTotalLength = 0L
    var previous = lowerExclusive
    for (i in generated.indices) {
        val index = generated[i]
        maxLength = maxOf(maxLength, index.encodedLength)
        totalLength += index.encodedLength

        val gap = lengthBetweenOrdered(previous, index)
        nextMaxLength = maxOf(nextMaxLength, gap)
        nextTotalLength += gap
        previous = index
    }
    val trailing = lengthBetweenOrdered(previous, upperExclusive)
    return RebalanceProfileScore(
        maxLength = maxLength,
        totalLength = totalLength,
        nextMaxLength = maxOf(nextMaxLength, trailing),
        nextTotalLength = nextTotalLength + trailing,
    )
}
