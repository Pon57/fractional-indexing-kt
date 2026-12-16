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
    return prefix.withTerminatedByte(prefixLength, pivotByte.toInt(), size)
}

// Each full stride adds one extreme byte. The final offset is one-based.
internal fun buildRankedMinor(
    prefix: UByteArray,
    prefixLength: Int,
    pivotByte: UByte,
    rank: Int,
    after: Boolean,
): UByteArray {
    check(rank > 0) { "rank must be positive" }
    val stride = if (after) AFTER_RANK_STRIDE else BEFORE_RANK_STRIDE
    val repeats = if (rank <= stride) 0 else (rank - 1) / stride
    val offset = rank - repeats * stride
    val delta = if (after) offset else -offset
    val suffix = (FractionalIndex.TERMINATOR.toInt() + delta).toUByte()
    if (repeats == 0) {
        when (prefixLength) {
            0 -> return ubyteArrayOf(pivotByte, suffix, FractionalIndex.TERMINATOR)
            1 -> return ubyteArrayOf(prefix[0], pivotByte, suffix, FractionalIndex.TERMINATOR)
        }
    }
    val suffixStart = prefixLength + 1
    val last = suffixStart + repeats
    val minor = UByteArray(last + 2)
    when {
        prefixLength == 1 -> minor[0] = prefix[0]
        prefixLength > 1 -> prefix.copyInto(minor, endIndex = prefixLength)
    }
    minor[prefixLength] = pivotByte
    // Before-ranks already have their zero padding in the fresh array.
    if (after && repeats > 0) minor.fill(UByte.MAX_VALUE, suffixStart, last)
    minor[last] = suffix
    minor[last + 1] = FractionalIndex.TERMINATOR
    return minor
}
