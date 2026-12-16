package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

// For equal majors, every direct pivot uses the same prefix. Stop at the first
// differing byte or the shorter minor's terminator, whichever comes first.
internal class RebalanceMinorWindow(
    val lower: FractionalIndex,
    val upper: FractionalIndex,
) {
    val prefixLength: Int
    val leftByte: Int
    val rightByte: Int
    val isLengthBoundary: Boolean
    val hasSingleBytePivot: Boolean

    init {
        val left = lower.minor
        val right = upper.minor
        val limit = minOf(left.lastIndex, right.lastIndex)
        var index = 0
        while (index < limit && left[index] == right[index]) index++

        prefixLength = index
        leftByte = left[index].toInt()
        rightByte = right[index].toInt()
        isLengthBoundary = index == limit
        hasSingleBytePivot = left.size == right.size && index == limit - 1 && rightByte - leftByte == 2

        // A lower terminator may also occur inside the longer upper minor.
        require(leftByte < rightByte || (leftByte == rightByte && index == left.lastIndex)) {
            FractionalIndexGeneratorCore.INVALID_BOUNDS_MESSAGE
        }
    }

    fun keyAt(pivotByte: Int): FractionalIndex = fractionalIndexFromOwnedMinor(
        major = lower.major,
        minor = buildMinorAtPivot(lower.minor, prefixLength, pivotByte.toUByte()),
    )

    fun evenlySpacedOrNull(count: Int): List<FractionalIndex>? {
        val gap = rightByte - leftByte
        if (gap - 1 < count) return null

        val divisor = count + 1
        return List(count) { offset -> keyAt(leftByte + gap * (offset + 1) / divisor) }
    }
}
