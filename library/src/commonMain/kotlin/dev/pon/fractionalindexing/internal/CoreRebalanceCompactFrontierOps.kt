package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAroundZeroMajorCompactFrontierOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
): List<FractionalIndex>? {
    if (count > RebalanceThresholds.ZERO_MAJOR_COMPACT_FRONTIER_CANDIDATE) {
        return null
    }
    if (lowerExclusive.major != 0L || upperExclusive.major != 0L) {
        return null
    }

    // Consume the short compact keys first, then insert into the best remaining gaps.
    val generated = ArrayList<FractionalIndex>(count)
    var current = lowerExclusive
    while (generated.size < count) {
        val next = after(current)
        if (!isShortZeroMajorCompactKey(next) || next >= upperExclusive) break
        generated.add(next)
        current = next
    }
    if (generated.isEmpty() || generated.size == count) return null

    // Only the gap just split changes, so reuse lengths across insertion steps.
    val immediateBetweenLengthCache = HashMap<RebalanceGapKey, Int>()
    while (generated.size < count) {
        val insertion = chooseBestCompactFrontierInsertion(
            lowerExclusive = lowerExclusive,
            upperExclusive = upperExclusive,
            generated = generated,
            immediateBetweenLengthCache = immediateBetweenLengthCache,
        )
        generated.add(insertion.insertIndex, insertion.candidate)
    }
    return bestWithBalancedFallback(count, lowerExclusive, upperExclusive, generated)
}

private class CompactFrontierInsertion(
    val insertIndex: Int,
    val candidate: FractionalIndex,
    lowerBound: FractionalIndex,
    upperBound: FractionalIndex,
) {
    private val shortBounds = shortCompactBoundCount(lowerBound, upperBound)
    private val maxBoundLength = maxOf(lowerBound.encodedLength, upperBound.encodedLength)
    var profileScore: RebalanceProfileScore? = null

    fun compareGapPriority(other: CompactFrontierInsertion): Int {
        // Prefer more short bounds, then shorter bounds and a shorter inserted key.
        if (shortBounds != other.shortBounds) return other.shortBounds.compareTo(shortBounds)
        if (maxBoundLength != other.maxBoundLength) return maxBoundLength.compareTo(other.maxBoundLength)
        return candidate.encodedLength.compareTo(other.candidate.encodedLength)
    }
}

private fun FractionalIndexGeneratorCore.chooseBestCompactFrontierInsertion(
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    generated: List<FractionalIndex>,
    immediateBetweenLengthCache: MutableMap<RebalanceGapKey, Int>,
): CompactFrontierInsertion {
    // Only tied gaps need a full profile. Reuse the winner's score until this insertion step ends.
    fun score(insertion: CompactFrontierInsertion): RebalanceProfileScore =
        insertion.profileScore ?: scoreRebalanceProfile(
            lowerExclusive = lowerExclusive,
            upperExclusive = upperExclusive,
            generated = ListWithInsertion(generated, insertion.insertIndex, insertion.candidate),
            immediateBetweenLengthCache = immediateBetweenLengthCache,
        ).also { insertion.profileScore = it }

    fun isBetter(a: CompactFrontierInsertion, b: CompactFrontierInsertion): Boolean {
        val gapOrder = a.compareGapPriority(b)
        if (gapOrder != 0) return gapOrder < 0

        val profileOrder = score(a).compareTo(score(b))
        if (profileOrder != 0) return profileOrder < 0

        val candidateOrder = compareCandidateScores(
            leftMajor = lowerExclusive.major,
            leftMinor = lowerExclusive.minor,
            rightMajor = upperExclusive.major,
            rightMinor = upperExclusive.minor,
            candidateAMajor = a.candidate.major,
            candidateAMinor = a.candidate.minor,
            candidateBMajor = b.candidate.major,
            candidateBMinor = b.candidate.minor,
        )
        if (candidateOrder != 0) return candidateOrder < 0
        return a.candidate < b.candidate
    }

    var best: CompactFrontierInsertion? = null
    var previous = lowerExclusive
    for (insertIndex in 0..generated.size) {
        val next = if (insertIndex < generated.size) generated[insertIndex] else upperExclusive
        for (insertion in buildCompactFrontierInsertionsForGap(insertIndex, previous, next)) {
            if (best == null || isBetter(insertion, best)) best = insertion
        }
        previous = next
    }
    return checkNotNull(best) { "no valid insertion found in compact frontier" }
}

private fun FractionalIndexGeneratorCore.buildCompactFrontierInsertionsForGap(
    insertIndex: Int,
    lowerBound: FractionalIndex,
    upperBound: FractionalIndex,
): List<CompactFrontierInsertion> {
    val insertions = ArrayList<CompactFrontierInsertion>(3)

    fun addCandidate(candidate: FractionalIndex) {
        if (candidate <= lowerBound || candidate >= upperBound) return
        if (insertions.none { it.candidate == candidate }) {
            insertions.add(CompactFrontierInsertion(insertIndex, candidate, lowerBound, upperBound))
        }
    }

    addCandidate(betweenOrThrow(lowerBound, upperBound))
    addCandidate(before(upperBound))
    addCandidate(after(lowerBound))
    return insertions
}

// Read-only view of [base] with [element] logically inserted at [insertIndex].
// Avoids copying the entire list for each candidate profile.
private class ListWithInsertion<T>(
    private val base: List<T>,
    private val insertIndex: Int,
    private val element: T,
) : AbstractList<T>() {
    override val size: Int get() = base.size + 1
    override fun get(index: Int): T = when {
        index < insertIndex -> base[index]
        index == insertIndex -> element
        else -> base[index - 1]
    }
}

private fun shortCompactBoundCount(
    lowerBound: FractionalIndex,
    upperBound: FractionalIndex,
): Int =
    (if (isShortZeroMajorCompactKey(lowerBound)) 1 else 0) +
        (if (isShortZeroMajorCompactKey(upperBound)) 1 else 0)
