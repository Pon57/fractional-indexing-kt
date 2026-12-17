package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import kotlin.math.abs

// Stop at the first difference or the shorter minor's terminator. The lower
// terminator can also occur inside a longer upper minor.
internal fun minorPivotIndex(left: UByteArray, right: UByteArray): Int {
    val a = left.asByteArray()
    val b = right.asByteArray()
    val limit = minOf(a.size, b.size) - 1
    var i = 0
    while (i < limit && a[i] == b[i]) i++
    return i
}

internal fun FractionalIndexGeneratorCore.betweenSameMajorOrNull(
    first: FractionalIndex,
    second: FractionalIndex,
): FractionalIndex? {
    if (first.major == 0L) {
        val firstByte = first.minor[0].toInt()
        val secondByte = second.minor[0].toInt()
        // Only 80 and 8080 share their first byte with three bytes in total.
        if (firstByte == secondByte && first.minor.size + second.minor.size == 3) return defaultSuccessorMidpoint
        if (abs(firstByte - secondByte) > 1) return shortKey((firstByte + secondByte) / 2)
    }

    val a = first.minor
    val b = second.minor
    val pivot = minorPivotIndex(a, b)
    val x = a[pivot].toInt()
    val y = b[pivot].toInt()
    // Both orders have the same prefix. Even at a terminator the midpoint
    // is at least as short as either tail step and wins length ties.
    if (abs(x - y) > 1) {
        val midpoint = (x + y) / 2
        return first.withOwnedMinor(a.withTerminatedByte(pivot, midpoint))
    }
    val start = pivot + 1
    if (x == y) {
        // Both minors ended, or the shorter one is a prefix of the longer one.
        if (a.size == b.size) return null
        val longer = if (a.size > b.size) a else b
        return first.withOwnedMinor(lowerTail(longer, start))
    }
    val lower = if (x < y) first else second
    val upper = if (x < y) second else first
    if (isDefaultGap(lower, upper)) return DEFAULT_INDEX
    val minor = when {
        start == lower.minor.size -> lowerTail(upper.minor, start)
        start == upper.minor.size -> upperTail(lower.minor, start)
        else -> betweenAdjacentBytes(lower, upper, start)
    }
    return lower.withOwnedMinor(minor)
}

private fun FractionalIndexGeneratorCore.lowerTail(source: UByteArray, start: Int): UByteArray {
    val i = source.decrementIndex(start)
    val byte = source[i].toInt()
    val step = if (start == 1 || byte > TERMINATOR_INT) minimalBefore(byte) else spreadBefore(byte)
    return step.applyTo(source, i)
}

private fun FractionalIndexGeneratorCore.upperTail(source: UByteArray, start: Int): UByteArray {
    val i = source.incrementIndex(start)
    val byte = source[i].toInt()
    val step = if (start == 1 || byte < TERMINATOR_INT) minimalAfter(byte) else spreadAfter(byte)
    return step.applyTo(source, i)
}

// Called after ruling out a midpoint at the pivot. The only adjacent
// two-byte predecessor of 0x8080 is then 0x7f80.
private fun isDefaultGap(lower: FractionalIndex, upper: FractionalIndex): Boolean =
    lower.major == 0L && lower.minor.size == 2 && upper.minor.size == 2 && upper.minor[0] == FractionalIndex.TERMINATOR

// Ties only affect the chosen bytes. At adjacent interior bytes the left
// step may terminate early, while the right spread always appends a terminator.
internal fun FractionalIndexGeneratorCore.sameMajorLength(lower: FractionalIndex, upper: FractionalIndex): Int {
    val left = lower.minor
    val right = upper.minor
    val pivot = minorPivotIndex(left, right)
    val start = pivot + 1
    val size = when {
        right[pivot].toInt() - left[pivot].toInt() > 1 -> pivot + 2
        isDefaultGap(lower, upper) -> 1
        pivot == left.lastIndex -> beforeMinorSize(right, start)
        pivot == right.lastIndex -> afterMinorSize(left, start)
        else -> {
            val index = firstStepIndex(left, right, start)
            index + if (left[index] < FractionalIndex.TERMINATOR) 1 else 2
        }
    }
    return lower.lengthWithMinor(size)
}

internal fun FractionalIndexGeneratorCore.minimalBetweenMinorSize(left: UByteArray, right: UByteArray): Int {
    val pivot = minorPivotIndex(left, right)
    return when {
        pivot == left.lastIndex -> beforeMinorSize(right, pivot + 1)
        pivot == right.lastIndex || right[pivot].toInt() - left[pivot].toInt() == 1 -> afterMinorSize(left, pivot + 1)
        else -> pivot + 2
    }
}

// The first side that can step has the shorter spread. Every valid
// minor ends in 0x80, which stops both carry runs.
private fun firstStepIndex(left: UByteArray, right: UByteArray, start: Int): Int {
    var index = start
    while (left[index] == UByte.MAX_VALUE && right[index] == UByte.MIN_VALUE) index++
    return index
}

private fun FractionalIndexGeneratorCore.betweenAdjacentBytes(
    left: FractionalIndex,
    right: FractionalIndex,
    start: Int,
): UByteArray {
    val index = firstStepIndex(left.minor, right.minor, start)
    val leftByte = left.minor[index].toInt()
    if (leftByte == UBYTE_MAX_INT) return spreadBefore(right.minor[index].toInt()).applyTo(right.minor, index)

    // The minimal left step wins only when it can stop a byte earlier.
    if (leftByte < TERMINATOR_INT) return MinorStep.END.applyTo(left.minor, index)
    val after = spreadAfter(leftByte)
    // On equal carry runs the first tail byte is 0xff vs 0x00, so the
    // left is closer to 0x80 (distance 127 vs 128).
    val rightByte = right.minor[start].toInt()
    if (rightByte == 0) return after.applyTo(left.minor, index)
    return chooseTail(left, right, start, after, spreadBefore(rightByte))
}

private fun FractionalIndexGeneratorCore.chooseTail(
    left: FractionalIndex,
    right: FractionalIndex,
    start: Int,
    after: MinorStep,
    before: MinorStep,
): UByteArray {
    val leftCost = abs(after.value - TERMINATOR_INT)
    val rightCost = abs(before.value - TERMINATOR_INT)
    if (leftCost != rightCost) {
        return if (leftCost < rightCost) after.applyTo(left.minor, start) else before.applyTo(right.minor, start)
    }
    if (left.minor.size != right.minor.size) {
        return if (left.minor.size < right.minor.size) {
            after.applyTo(left.minor, start)
        } else {
            before.applyTo(right.minor, start)
        }
    }
    val leftCandidate = after.applyTo(left.minor, start)
    val rightCandidate = before.applyTo(right.minor, start)
    val cmp = compareSameMajorCandidates(left, right, leftCandidate, rightCandidate)
    return if (cmp <= 0) leftCandidate else rightCandidate
}
