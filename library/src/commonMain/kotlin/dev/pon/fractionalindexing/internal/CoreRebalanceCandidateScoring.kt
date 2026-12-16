package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal data class RebalanceProfileScore(
    val maxLength: Int,
    val totalLength: Long,
    val nextMaxLength: Int,
    val nextTotalLength: Long,
) : Comparable<RebalanceProfileScore> {
    override fun compareTo(other: RebalanceProfileScore): Int {
        if (maxLength != other.maxLength) return maxLength.compareTo(other.maxLength)
        if (totalLength != other.totalLength) return totalLength.compareTo(other.totalLength)
        if (nextMaxLength != other.nextMaxLength) return nextMaxLength.compareTo(other.nextMaxLength)
        return nextTotalLength.compareTo(other.nextTotalLength)
    }
}

internal abstract class RebalanceCandidates<T : Any> {
    private var best: T? = null
    private var bestScore: RebalanceProfileScore? = null

    protected abstract fun score(candidate: T): RebalanceProfileScore

    fun consider(candidate: T?) {
        if (candidate == null) return
        val candidateScore = score(candidate)
        val currentBest = bestScore
        // Candidate order breaks ties for both generated lists and fallback plans.
        if (currentBest == null || candidateScore < currentBest) {
            best = candidate
            bestScore = candidateScore
        }
    }

    fun bestOrNull(): T? = best

    fun bestOrThrow(): T = checkNotNull(best) { "candidates must not be empty" }
}

internal class RebalanceListCandidates(
    private val lower: FractionalIndex,
    private val upper: FractionalIndex,
) : RebalanceCandidates<List<FractionalIndex>>() {
    override fun score(candidate: List<FractionalIndex>): RebalanceProfileScore =
        FractionalIndexGeneratorCore.scoreRebalanceProfile(lower, upper, candidate)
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
    for (index in generated) {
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
