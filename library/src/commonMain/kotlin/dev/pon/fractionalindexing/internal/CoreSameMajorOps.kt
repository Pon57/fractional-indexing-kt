package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import kotlin.math.abs

// Stop at the first difference or the shorter minor's terminator. The lower
// terminator can also occur inside a longer upper minor.
internal fun minorPivotIndex(left: UByteArray, right: UByteArray): Int {
    val limit = minOf(left.size, right.size) - 1
    var index = 0
    while (index < limit && left[index] == right[index]) index++
    return index
}

internal fun FractionalIndexGeneratorCore.betweenSameMajorOrNull(
    first: FractionalIndex,
    second: FractionalIndex,
): FractionalIndex? {
    val a = first.minor
    val b = second.minor
    if (first.major == 0L && (a.size == 1 || b.size == 1)) {
        val other = if (a.size == 1) b else a
        if (other.size == 2 && other[0] == FractionalIndex.TERMINATOR) return defaultSuccessorMidpoint
    }
    val pivot = minorPivotIndex(a, b)
    val x = a[pivot].toInt()
    val y = b[pivot].toInt()
    // Both orders have the same prefix. Even at a terminator the midpoint
    // is at least as short as either tail step and wins length ties.
    if (abs(x - y) > 1) {
        val midpoint = (x + y) / 2
        if (first.major == 0L && pivot == 0) return shortKey(midpoint)
        return fractionalIndexFromOwnedMinor(first.major, a.withTerminatedByte(pivot, midpoint))
    }
    val order = if (x == y) a.size - b.size else x - y
    if (order == 0) return null
    val lower = if (order < 0) first else second
    val upper = if (order < 0) second else first
    val left = lower.minor
    val right = upper.minor
    val start = pivot + 1
    // The default key itself fits between its two compact neighbors.
    if (isDefaultGap(lower, upper)) {
        return DEFAULT_INDEX
    }
    val minor = when {
        left.size == 1 -> beforeMinor(right, start)
        right.size == 1 -> afterMinor(left, start)
        pivot == left.lastIndex -> {
            val i = right.decrementIndex(start)
            val current = right[i].toInt()
            val step = if (current > TERMINATOR_INT) MinorStep.END else spreadBefore(current)
            step.applyTo(right, i)
        }
        pivot == right.lastIndex -> {
            val i = left.incrementIndex(start)
            val current = left[i].toInt()
            val step = if (current < TERMINATOR_INT) MinorStep.END else spreadAfter(current)
            step.applyTo(left, i)
        }
        else -> betweenAdjacentBytes(lower, upper, start)
    }
    return fractionalIndexFromOwnedMinor(lower.major, minor)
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
    val rightByte = right.minor[index].toInt()
    if (leftByte == UBYTE_MAX_INT) return spreadBefore(rightByte).applyTo(right.minor, index)

    // The minimal left step wins only when it can stop a byte earlier.
    if (leftByte < TERMINATOR_INT) return MinorStep.END.applyTo(left.minor, index)
    val after = spreadAfter(leftByte)
    // On equal carry runs the first tail byte is 0xff vs 0x00, so the
    // left is closer to 0x80 (distance 127 vs 128).
    if (rightByte == 0 || index > start) return after.applyTo(left.minor, index)
    val before = spreadBefore(rightByte)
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
