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

    // A valid zero-major step uses at most two bytes. It always satisfies
    // the one-byte length allowance against a nonempty opposite minor.
    if (leftEdge == Int.MAX_VALUE ||
        (right.major == 0L && rightEdge != Int.MAX_VALUE && keepZeroSide(right, left))
    ) {
        val step = adjacentStep(right, rightPivot, rightMinimal, leftEdge, fromLeft = false)
        return applyStep(right, step, rightPivot)
    }
    val leftStep = adjacentStep(left, leftPivot, leftMinimal, rightEdge, fromLeft = true)
    if (rightEdge == Int.MAX_VALUE || (left.major == 0L && keepZeroSide(left, right))) {
        return applyStep(left, leftStep, leftPivot)
    }
    val rightStep = adjacentStep(right, rightPivot, rightMinimal, leftEdge, fromLeft = false)
    val chooseLeft = chooseAdjacentSide(
        left = left,
        right = right,
        leftStep = leftStep,
        rightStep = rightStep,
        leftPivot = leftPivot,
        rightPivot = rightPivot,
        leftEdge = leftEdge,
        rightEdge = rightEdge,
    )
    return if (chooseLeft) {
        applyStep(left, leftStep, leftPivot)
    } else {
        applyStep(right, rightStep, rightPivot)
    }
}

private fun FractionalIndexGeneratorCore.applyStep(
    anchor: FractionalIndex,
    step: MinorStep,
    pivot: Int,
): FractionalIndex {
    if (anchor.major == 0L) return if (step.endsAtPivot) DEFAULT_INDEX else shortKey(step.value)
    if (pivot == 0 && step.endsAtPivot) return FractionalIndex.fromMajor(anchor.major)
    return anchor.withOwnedMinor(step.applyTo(anchor.minor, pivot))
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
): Boolean {
    val tightGap = boundaryPressure(zero.minor) >= TIGHT_GAP_PRESSURE_THRESHOLD &&
        boundaryPressure(other.minor) >= TIGHT_GAP_PRESSURE_THRESHOLD
    return !tightGap && zero.minor.size <= other.minor.size + 2
}

private fun FractionalIndexGeneratorCore.stepPressure(anchor: FractionalIndex, step: MinorStep, pivot: Int): Int =
    if (pivot == 0) abs(step.value - TERMINATOR_INT) else boundaryPressure(anchor.minor)

internal fun FractionalIndexGeneratorCore.adjacentStep(
    anchor: FractionalIndex,
    pivot: Int,
    minimal: MinorStep,
    opposite: Int,
    fromLeft: Boolean,
): MinorStep {
    val current = anchor.minor[pivot].toInt()
    val spread = if (fromLeft) spreadAfter(current) else spreadBefore(current)
    // If the pivot is followed only by a terminator, any wider gap
    // saves one byte, with no carry or compact boundary to score.
    if (anchor.major != 0L && anchor.minor.size == pivot + 2) {
        return if (abs(current - spread.value) > 1) spread else minimal
    }
    if (minimal == spread) return minimal
    if (anchor.major == 0L && spread.compactSizeOrNegative(pivot) < 0) return minimal

    // On a wide step the projected inner gap takes just one digit and
    // the terminator. A minimal step can only tie it by ending in the
    // next byte. At a compact boundary, check the opposite edge as well.
    val boundary = if (fromLeft) FractionalIndex.COMPACT_FIRST_MAX else FractionalIndex.COMPACT_FIRST_MIN
    if (pivot < anchor.minor.lastIndex && abs(current - spread.value) > 1 && spread.value != boundary) {
        val next = anchor.minor[pivot + 1].toInt()
        val minimalTies = if (fromLeft) next < TERMINATOR_INT else minimal.endsAtPivot && next > TERMINATOR_INT
        if (!minimalTies) return spread
    } else {
        val minimalProjected = projectedLength(anchor, minimal, opposite, fromLeft, pivot)
        val spreadProjected = projectedLength(anchor, spread, opposite, fromLeft, pivot)
        if (spreadProjected != minimalProjected) {
            return if (spreadProjected < minimalProjected) spread else minimal
        }
    }

    // Spread always adds a terminator. Equal-size steps with an unchanged first byte tie.
    if (minimal.endsAtPivot || pivot != 0) return minimal
    val gain = abs(spread.value - TERMINATOR_INT) - abs(minimal.value - TERMINATOR_INT)
    return if (gain >= SPREAD_PRESSURE_GAIN_THRESHOLD) spread else minimal
}
