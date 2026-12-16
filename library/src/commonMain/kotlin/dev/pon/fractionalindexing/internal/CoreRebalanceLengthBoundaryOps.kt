package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.rebalanceAcrossLengthBoundaryOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex>? {
    val boundary = analyzeLengthBoundaryWindowOrNull(
        lowerExclusive = lowerExclusive,
        upperExclusive = upperExclusive,
    ) ?: return null

    val evenlySpaced = buildEvenlySpacedMinorGapOrNull(
        count = count,
        major = boundary.major,
        prefix = boundary.boundaryMinor,
        prefixLength = boundary.prefixLength,
        leftByte = if (boundary.shorterLower) TERMINATOR_INT else boundary.boundaryByte,
        rightByte = if (boundary.shorterLower) boundary.boundaryByte else TERMINATOR_INT,
    )
    if (!boundary.shorterLower) return evenlySpaced

    return bestRebalanceCandidateOrNull(lowerExclusive, upperExclusive) {
        consider(evenlySpaced)
        consider(rebalanceFromExtendedLowerBoundaryOrNull(count, lowerExclusive, upperExclusive, depth))
    }
}

private fun FractionalIndexGeneratorCore.rebalanceFromExtendedLowerBoundaryOrNull(
    count: Int,
    lowerExclusive: FractionalIndex,
    upperExclusive: FractionalIndex,
    depth: Int,
): List<FractionalIndex>? {
    if (count == 0) {
        return emptyList()
    }

    val pivot = fractionalIndexFromOwnedMinor(
        major = lowerExclusive.major,
        minor = extendMinorWithTerminator(lowerExclusive.minor),
    )
    if (pivot <= lowerExclusive || pivot >= upperExclusive) {
        return null
    }

    // This candidate is intentionally one-sided: it exists to harvest the first
    // shorter key unlocked by extending the lower boundary. We only keep it when
    // that asymmetric profile beats the more balanced alternatives above.
    val generated = ArrayList<FractionalIndex>(count)
    generated.add(pivot)
    if (count > 1) {
        generated.addAll(
            rebalanceWithinExclusiveBounds(
                count = count - 1,
                lowerExclusive = pivot,
                upperExclusive = upperExclusive,
                depth = depth + 1,
            ),
        )
    }
    return generated
}
