package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex

// Number of distinct after-ranks that fit in a single suffix byte (TERMINATOR+1 .. 0xFF).
// TERMINATOR is 0x80 (128), so 0xFF - 0x80 = 127.
private const val AFTER_RANK_STRIDE = 127

// Number of distinct before-ranks that fit in a single suffix byte (0x00 .. TERMINATOR-1).
// TERMINATOR is 0x80 (128).
private const val BEFORE_RANK_STRIDE = 128

internal fun isShortZeroMajorCompactKey(index: FractionalIndex): Boolean =
    index.major == 0L && index.minor.size <= 2

internal fun extendMinorWithTerminator(
    minor: UByteArray,
): UByteArray {
    val extended = UByteArray(minor.size + 1)
    minor.copyInto(extended)
    extended[extended.lastIndex] = FractionalIndex.TERMINATOR
    return extended
}

internal fun buildMinorAtPivot(
    prefix: UByteArray,
    prefixLength: Int,
    pivotByte: UByte,
): UByteArray {
    val size = prefixLength + if (pivotByte == FractionalIndex.TERMINATOR) 1 else 2
    return newPivotMinor(prefix, prefixLength, pivotByte, size)
}

internal fun buildPivotMinorWithAfterRank(
    prefix: UByteArray,
    prefixLength: Int,
    pivotByte: UByte,
    rank: Int,
): UByteArray = buildRankedMinor(prefix, prefixLength, pivotByte, rank, AFTER_RANK_STRIDE, UByte.MAX_VALUE) { offset ->
    (FractionalIndex.TERMINATOR.toInt() + offset).toUByte()
}

internal fun buildPivotMinorWithBeforeRank(
    prefix: UByteArray,
    prefixLength: Int,
    pivotByte: UByte,
    rank: Int,
): UByteArray = buildRankedMinor(prefix, prefixLength, pivotByte, rank, BEFORE_RANK_STRIDE, UByte.MIN_VALUE) { offset ->
    (FractionalIndex.TERMINATOR.toInt() - offset).toUByte()
}

// Each full stride adds one extreme byte. The remaining 1-based offset fits
// in the final byte before the terminator.
private inline fun buildRankedMinor(
    prefix: UByteArray,
    prefixLength: Int,
    pivotByte: UByte,
    rank: Int,
    stride: Int,
    extreme: UByte,
    finalByte: (Int) -> UByte,
): UByteArray {
    check(rank > 0) { "rank must be positive" }
    val repeats = (rank - 1) / stride
    val offset = (rank - 1) % stride + 1
    val suffixStart = prefixLength + 1
    val minor = newPivotMinor(prefix, prefixLength, pivotByte, suffixStart + repeats + 2)
    // Before-ranks already have their zero padding in the fresh array.
    if (repeats > 0 && extreme != UByte.MIN_VALUE) minor.fill(extreme, suffixStart, suffixStart + repeats)
    minor[suffixStart + repeats] = finalByte(offset)
    return minor
}

private fun newPivotMinor(
    prefix: UByteArray,
    prefixLength: Int,
    pivotByte: UByte,
    size: Int,
): UByteArray {
    val minor = UByteArray(size)
    if (prefixLength > 0) prefix.copyInto(minor, endIndex = prefixLength)
    minor[prefixLength] = pivotByte
    minor[minor.lastIndex] = FractionalIndex.TERMINATOR
    return minor
}
