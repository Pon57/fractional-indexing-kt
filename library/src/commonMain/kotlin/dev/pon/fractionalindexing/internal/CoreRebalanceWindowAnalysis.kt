package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

// For equal majors, every direct pivot uses the same prefix.
internal class RebalanceMinorWindow(
    val lower: FractionalIndex,
    val upper: FractionalIndex,
) {
    val prefixLength: Int = minorPivotIndex(lower.minor, upper.minor)
    val leftByte: Int = lower.minor[prefixLength].toInt()
    val rightByte: Int = upper.minor[prefixLength].toInt()
    val isLengthBoundary: Boolean = prefixLength == minOf(lower.minor.lastIndex, upper.minor.lastIndex)
    val hasSingleBytePivot: Boolean = lower.minor.size == upper.minor.size &&
        prefixLength == lower.minor.lastIndex - 1 && rightByte - leftByte == 2

    init {
        require(leftByte < rightByte || (leftByte == rightByte && lower.minor.size < upper.minor.size)) {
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
