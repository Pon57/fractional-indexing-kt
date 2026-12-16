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

internal data class RebalanceGapKey(
    val lowerBound: FractionalIndex,
    val upperBound: FractionalIndex,
)

internal abstract class RebalanceCandidates<T : Any>(
    protected val lower: FractionalIndex,
    protected val upper: FractionalIndex,
) {
    val gapLengths = HashMap<RebalanceGapKey, Int>()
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
    lower: FractionalIndex,
    upper: FractionalIndex,
) : RebalanceCandidates<List<FractionalIndex>>(lower, upper) {
    override fun score(candidate: List<FractionalIndex>): RebalanceProfileScore =
        FractionalIndexGeneratorCore.scoreRebalanceProfile(lower, upper, candidate, gapLengths)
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
    immediateBetweenLengthCache: MutableMap<RebalanceGapKey, Int>,
): RebalanceProfileScore {
    var maxLength = 0
    var totalLength = 0L
    var nextMaxLength = 0
    var nextTotalLength = 0L
    var previous = lowerExclusive
    for (index in generated) {
        maxLength = maxOf(maxLength, index.encodedLength)
        totalLength += index.encodedLength

        val gap = immediateBetweenLength(previous, index, immediateBetweenLengthCache)
        nextMaxLength = maxOf(nextMaxLength, gap)
        nextTotalLength += gap
        previous = index
    }
    val trailing = immediateBetweenLength(previous, upperExclusive, immediateBetweenLengthCache)
    return RebalanceProfileScore(
        maxLength = maxLength,
        totalLength = totalLength,
        nextMaxLength = maxOf(nextMaxLength, trailing),
        nextTotalLength = nextTotalLength + trailing,
    )
}

internal fun FractionalIndexGeneratorCore.immediateBetweenLength(
    lowerBound: FractionalIndex,
    upperBound: FractionalIndex,
    immediateBetweenLengthCache: MutableMap<RebalanceGapKey, Int>,
): Int = immediateBetweenLengthCache.getOrPut(RebalanceGapKey(lowerBound, upperBound)) {
    betweenOrThrow(lowerBound, upperBound).encodedLength
}
