package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import dev.pon.fractionalindexing.FractionalIndex.Companion.TERMINATOR
import kotlin.jvm.JvmInline

// The unchanged prefix is followed by either a single terminator or a byte
// and a terminator. A literal 0x80 byte must remain distinct from stopping.
@JvmInline
internal value class MinorStep(private val digit: Int) {
    val endsAtPivot: Boolean get() = digit == END.digit
    val value: Int get() = if (endsAtPivot) TERMINATOR.toInt() else digit
    fun size(pivot: Int): Int = pivot + if (endsAtPivot) 1 else 2
    fun applyTo(source: UByteArray, pivot: Int): UByteArray = source.withTerminatedByte(pivot, value, size(pivot))

    fun compactSizeOrNegative(pivot: Int): Int {
        // Any skipped byte is 0x00 or 0xff, outside the compact range.
        return if (pivot == 0 && value in FractionalIndex.COMPACT_FIRST_MIN..FractionalIndex.COMPACT_FIRST_MAX) {
            size(pivot)
        } else {
            -1
        }
    }

    companion object {
        val END = MinorStep(-1)
    }
}

internal fun FractionalIndexGeneratorCore.minimalBefore(current: Int): MinorStep =
    if (current > TERMINATOR_INT) MinorStep.END else MinorStep(current - 1)

internal fun FractionalIndexGeneratorCore.minimalAfter(current: Int): MinorStep =
    if (current < TERMINATOR_INT) MinorStep.END else MinorStep(current + 1)

internal fun FractionalIndexGeneratorCore.spreadBefore(current: Int): MinorStep {
    val lower = if (current > TERMINATOR_INT) TERMINATOR_INT else 0
    return MinorStep(lower + (current - lower) / 2)
}

internal fun FractionalIndexGeneratorCore.spreadAfter(current: Int): MinorStep {
    val upper = if (current < TERMINATOR_INT) TERMINATOR_INT else UBYTE_MAX_INT
    return MinorStep(current + maxOf(1, (upper - current) / 2))
}

internal fun FractionalIndexGeneratorCore.beforeMinor(bytes: UByteArray, start: Int = 0): UByteArray {
    val pivot = bytes.decrementIndex(start)
    return minimalBefore(bytes[pivot].toInt()).applyTo(bytes, pivot)
}

internal fun FractionalIndexGeneratorCore.afterMinor(bytes: UByteArray, start: Int = 0): UByteArray {
    val pivot = bytes.incrementIndex(start)
    return minimalAfter(bytes[pivot].toInt()).applyTo(bytes, pivot)
}

internal fun FractionalIndexGeneratorCore.beforeMinorSize(bytes: UByteArray, start: Int): Int {
    val pivot = bytes.decrementIndex(start)
    return minimalBefore(bytes[pivot].toInt()).size(pivot)
}

internal fun FractionalIndexGeneratorCore.afterMinorSize(bytes: UByteArray, start: Int): Int {
    val pivot = bytes.incrementIndex(start)
    return minimalAfter(bytes[pivot].toInt()).size(pivot)
}

internal fun UByteArray.decrementIndex(start: Int): Int {
    for (i in start until size) if (this[i] != UByte.MIN_VALUE) return i
    error("Invalid fractional index: missing valid decrement point")
}

internal fun UByteArray.incrementIndex(start: Int): Int {
    for (i in start until size) if (this[i] != UByte.MAX_VALUE) return i
    error("Invalid fractional index: missing valid increment point")
}

// The terminator may replace the changed byte, immediately follow it,
// or leave room for a ranked suffix in the new array.
internal fun UByteArray.withTerminatedByte(index: Int, value: Int, size: Int = index + 2): UByteArray {
    val out = UByteArray(size)
    when {
        index == 1 -> out[0] = this[0]
        index > 1 -> copyInto(out, endIndex = index)
    }
    out[index] = value.toUByte()
    out[size - 1] = TERMINATOR
    return out
}
