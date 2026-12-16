package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

internal fun FractionalIndexGeneratorCore.edgeInsert(index: FractionalIndex, forward: Boolean): FractionalIndex {
    val minor = index.minor
    if (index.major == 0L) {
        // The first byte is compact and cannot carry. Its step needs at most
        // two bytes, so it wins against the two-byte fallback whenever valid.
        val first = minor[0].toInt()
        val step = if (forward) minimalAfter(first) else minimalBefore(first)
        if (step.endsAtPivot) return DEFAULT_INDEX
        if (step.compactSizeOrNegative(0) > 0) return shortKey(step.value)
        return FractionalIndex.fromMajor(if (forward) 1L else -1L)
    }
    val boundary = if (forward) MAX_MAJOR else MIN_MAJOR
    if (index.major == boundary) {
        val next = if (forward) afterMinor(minor) else beforeMinor(minor)
        return FractionalIndex.fromMajorMinor(index.major, next)
    }

    val fallbackMajor = if (forward) index.major + 1 else index.major - 1
    if (minor.size == 1) {
        // Extending the terminator adds one byte. Keep it if the next major grows too.
        return selectEdge(index, fallbackMajor, compactSize = 2) {
            if (forward) afterMinor(minor) else beforeMinor(minor)
        }
    }

    val pivot = if (forward) minor.incrementIndex(0) else minor.decrementIndex(0)
    val current = minor[pivot].toInt()
    val step = if (forward) minimalAfter(current) else minimalBefore(current)

    return selectEdge(index, fallbackMajor, step.compactSizeOrNegative(pivot)) {
        step.applyTo(minor, pivot)
    }
}

internal inline fun FractionalIndexGeneratorCore.selectEdge(
    index: FractionalIndex,
    fallbackMajor: Long,
    compactSize: Int,
    buildMinor: () -> UByteArray,
): FractionalIndex {
    val header = FractionalIndex.majorSize(fallbackMajor)
    if (compactSize >= 0 && index.lengthWithMinor(compactSize) <= header + 1) {
        return fractionalIndexFromOwnedMinor(index.major, buildMinor())
    }
    return FractionalIndex.fromMajor(fallbackMajor, header)
}
