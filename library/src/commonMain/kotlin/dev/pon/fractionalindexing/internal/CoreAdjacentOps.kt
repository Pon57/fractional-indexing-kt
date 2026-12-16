package dev.pon.fractionalindexing.internal

import dev.pon.fractionalindexing.FractionalIndex
import kotlin.math.abs

internal fun FractionalIndexGeneratorCore.betweenAdjacentMajors(
    left: FractionalIndex,
    right: FractionalIndex,
): FractionalIndex {
    // Both variants on a side change the same byte. Score the changes first
    // and copy the unchanged prefix only for the selected key.
    val leftPivot = left.minor.incrementIndex(0)
    val rightPivot = right.minor.decrementIndex(0)
    val leftMinimal = minimalAfter(left.minor[leftPivot].toInt())
    val rightMinimal = minimalBefore(right.minor[rightPivot].toInt())
    val leftEdge = left.edgeLength(leftMinimal, leftPivot)
    val rightEdge = right.edgeLength(rightMinimal, rightPivot)
    check(leftEdge != Int.MAX_VALUE || rightEdge != Int.MAX_VALUE) { INVALID_FORMAT_MESSAGE }

    val leftStep = adjacentStep(left, leftPivot, leftMinimal, rightEdge, fromLeft = true)
    val rightStep = adjacentStep(right, rightPivot, rightMinimal, leftEdge, fromLeft = false)
    val chooseLeft = when {
        leftEdge == Int.MAX_VALUE -> false
        rightEdge == Int.MAX_VALUE -> true
        else -> chooseAdjacentSide(
            left = left,
            right = right,
            leftStep = leftStep,
            rightStep = rightStep,
            leftPivot = leftPivot,
            rightPivot = rightPivot,
            leftEdge = leftEdge,
            rightEdge = rightEdge,
        )
    }
    return if (chooseLeft) {
        fractionalIndexFromOwnedMinor(left.major, leftStep.applyTo(left.minor, leftPivot))
    } else {
        fractionalIndexFromOwnedMinor(right.major, rightStep.applyTo(right.minor, rightPivot))
    }
}

private fun FractionalIndexGeneratorCore.chooseAdjacentSide(
    left: FractionalIndex,
    right: FractionalIndex,
    leftStep: MinorStep,
    rightStep: MinorStep,
    leftPivot: Int,
    rightPivot: Int,
    leftEdge: Int,
    rightEdge: Int,
): Boolean {
    val leftSize = leftStep.size(leftPivot)
    val rightSize = rightStep.size(rightPivot)
    if (left.major == 0L && keepZeroSide(left, right, leftSize, rightSize)) return true
    if (right.major == 0L && keepZeroSide(right, left, rightSize, leftSize)) return false

    val leftLength = left.lengthWithMinor(leftSize)
    val rightLength = right.lengthWithMinor(rightSize)
    if (leftLength != rightLength) return leftLength < rightLength
    if (left.encodedLength != right.encodedLength) return left.encodedLength < right.encodedLength
    if (leftSize != rightSize) return leftSize < rightSize

    val leftPressure = boundaryPressure(left.minor)
    val rightPressure = boundaryPressure(right.minor)
    if (leftPressure != rightPressure) return leftPressure < rightPressure

    val leftProjected = projectedLength(left, leftStep, rightEdge, fromLeft = true, pivot = leftPivot)
    val rightProjected = projectedLength(right, rightStep, leftEdge, fromLeft = false, pivot = rightPivot)
    if (leftProjected != rightProjected) return leftProjected < rightProjected

    val leftPenalty = majorDistancePenalty(left.major)
    val rightPenalty = majorDistancePenalty(right.major)
    if (leftPenalty != rightPenalty) return leftPenalty < rightPenalty
    return stepPressure(left, leftStep, leftPivot) <= stepPressure(right, rightStep, rightPivot)
}

private fun FractionalIndexGeneratorCore.keepZeroSide(
    zero: FractionalIndex,
    other: FractionalIndex,
    zeroSize: Int,
    otherSize: Int,
): Boolean {
    val tightGap = boundaryPressure(zero.minor) >= TIGHT_GAP_PRESSURE_THRESHOLD &&
        boundaryPressure(other.minor) >= TIGHT_GAP_PRESSURE_THRESHOLD
    return !tightGap && zeroSize <= otherSize + 1 && zero.minor.size <= other.minor.size + 2
}

private fun FractionalIndexGeneratorCore.stepPressure(anchor: FractionalIndex, step: MinorStep, pivot: Int): Int =
    if (pivot == 0) abs(step.value - TERMINATOR_INT) else boundaryPressure(anchor.minor)

private fun FractionalIndexGeneratorCore.adjacentStep(
    anchor: FractionalIndex,
    pivot: Int,
    minimal: MinorStep,
    opposite: Int,
    fromLeft: Boolean,
): MinorStep {
    val current = anchor.minor[pivot].toInt()
    val spread = if (fromLeft) spreadAfter(current) else spreadBefore(current)
    if (anchor.major == 0L && spread.compactSizeOrNegative(pivot) < 0) return minimal

    val minimalProjected = projectedLength(anchor, minimal, opposite, fromLeft, pivot)
    val spreadProjected = projectedLength(anchor, spread, opposite, fromLeft, pivot)
    if (spreadProjected != minimalProjected) {
        return if (spreadProjected < minimalProjected) spread else minimal
    }

    // Spread always adds a terminator. Equal-size steps with an unchanged first byte tie.
    if (minimal.endsAtPivot || pivot != 0) return minimal
    val gain = abs(spread.value - TERMINATOR_INT) - abs(minimal.value - TERMINATOR_INT)
    return if (gain >= SPREAD_PRESSURE_GAIN_THRESHOLD) spread else minimal
}
