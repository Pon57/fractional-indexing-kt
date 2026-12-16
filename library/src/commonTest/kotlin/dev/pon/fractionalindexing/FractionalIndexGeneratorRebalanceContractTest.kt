package dev.pon.fractionalindexing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FractionalIndexGeneratorRebalanceContractTest {

    private data class InvalidCase(
        val count: Int,
        val lowerEndpoint: FractionalIndex?,
        val upperEndpoint: FractionalIndex?,
        val expectedMessage: String,
    )

    private val invalidCases: List<InvalidCase> by lazy {
        val lower = FractionalIndex.default().before()
        val upper = FractionalIndex.default().after()
        val default = FractionalIndex.default()
        listOf(
            InvalidCase(12, upper, lower, "lowerEndpoint must be before upperEndpoint"),
            InvalidCase(3, default, default, "lowerEndpoint and upperEndpoint must define a valid range for count"),
            InvalidCase(1, lower, upper, "lowerEndpoint and upperEndpoint must define a valid range for count"),
            InvalidCase(-1, null, null, "count must be non-negative"),
        )
    }

    @Test
    fun rebalance_withInvalidInputs_returnsFailure() {
        for (case in invalidCases) {
            val result = FractionalIndexGenerator.rebalance(
                count = case.count,
                lowerEndpoint = case.lowerEndpoint,
                upperEndpoint = case.upperEndpoint,
            )
            assertTrue(result.isFailure, "Expected failure for $case")
            assertIs<IllegalArgumentException>(result.exceptionOrNull(), "Wrong failure type for $case")
            assertEquals(case.expectedMessage, result.exceptionOrNull()?.message, "Wrong message for $case")
        }
    }

    @Test
    fun rebalanceOrThrow_withInvalidInputs_throws() {
        for (case in invalidCases) {
            val error = assertFailsWith<IllegalArgumentException>("Expected throw for $case") {
                FractionalIndexGenerator.rebalanceOrThrow(
                    count = case.count,
                    lowerEndpoint = case.lowerEndpoint,
                    upperEndpoint = case.upperEndpoint,
                )
            }
            assertEquals(case.expectedMessage, error.message, "Wrong message for $case")
        }
    }

    @Test
    fun rebalance_andRebalanceOrThrow_withValidInputs_returnSameSequence() {
        val lower = FractionalIndex.default().before()
        val upper = FractionalIndex.default().after()

        assertRebalanceParity(16, lower, upper)
        assertRebalanceParity(16, lower, null)
        assertRebalanceParity(16, null, upper)
        assertRebalanceParity(16, null, null)
        assertRebalanceParity(1, lower, lower)
        assertRebalanceParity(0, lower, upper)
    }

    @Test
    fun rebalance_withOnlyEndpoints_preservesListOrderAndBounds() {
        val lower = FractionalIndex.default().before()
        val upper = FractionalIndex.default().after()
        val keys = FractionalIndexGenerator.rebalanceOrThrow(2, lower, upper)

        assertEquals(listOf(lower, upper), keys)
        assertEquals(keys, FractionalIndexGenerator.rebalance(2, lower, upper).getOrThrow())
        assertFailsWith<IndexOutOfBoundsException> { keys[-1] }
        assertFailsWith<IndexOutOfBoundsException> { keys[2] }
    }

    @Test
    fun openRanges_matchRepeatedEdgeInsertion() {
        val start = FractionalIndex.default()
        for (count in listOf(1, 2, 64, 130)) {
            val forward = generateSequence(start) { it.after() }.take(count).toList()
            val backward = generateSequence(start) { it.before() }.take(count).toList().asReversed()
            assertEquals(forward, FractionalIndexGenerator.rebalanceOrThrow(count, null, null))
            assertEquals(forward, FractionalIndexGenerator.rebalanceOrThrow(count, start, null))
            assertEquals(backward, FractionalIndexGenerator.rebalanceOrThrow(count, null, start))
        }
    }

    @Test
    fun rebalance_withLargeCount_keepsOrderAndEndpoints() {
        val lower = FractionalIndex.default().before()
        val upper = FractionalIndex.default().after()
        val count = 10_000

        val generated = FractionalIndexGenerator.rebalanceOrThrow(
            count = count,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        )

        assertEquals(count, generated.size)
        assertEquals(lower, generated.first())
        assertEquals(upper, generated.last())
        assertStrictlySorted(generated)
    }

    @Test
    fun rebalance_withSameInputs_isDeterministic() {
        val lower = FractionalIndex.default().before()
        val upper = FractionalIndex.default().after()
        val count = 180

        val firstRebalanced = FractionalIndexGenerator.rebalanceOrThrow(
            count = count,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        )
        val secondRebalanced = FractionalIndexGenerator.rebalanceOrThrow(
            count = count,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        )

        assertEquals(firstRebalanced, secondRebalanced)
    }

    @Test
    fun rebalance_withIdenticalEndpointsAndCountOne_returnsSingleEndpoint() {
        val index = FractionalIndex.default()

        val result = FractionalIndexGenerator.rebalance(
            count = 1,
            lowerEndpoint = index,
            upperEndpoint = index,
        ).getOrThrow()

        assertEquals(listOf(index), result)
    }

    @Test
    fun rebalance_withLowerOnly_generatesSortedKeysStartingAtLower() {
        val lower = FractionalIndex.default()

        val generated = FractionalIndexGenerator.rebalance(
            count = 10,
            lowerEndpoint = lower,
            upperEndpoint = null,
        ).getOrThrow()

        assertEquals(10, generated.size)
        assertEquals(lower, generated.first())
        assertStrictlySorted(generated)
    }

    @Test
    fun rebalance_withUpperOnly_generatesSortedKeysEndingAtUpper() {
        val upper = FractionalIndex.default()

        val generated = FractionalIndexGenerator.rebalance(
            count = 10,
            lowerEndpoint = null,
            upperEndpoint = upper,
        ).getOrThrow()

        assertEquals(10, generated.size)
        assertEquals(upper, generated.last())
        assertStrictlySorted(generated)
    }

    @Test
    fun rebalance_withoutEndpoints_startsFromDefaultAndAscending() {
        val generated = FractionalIndexGenerator.rebalance(
            count = 5,
            lowerEndpoint = null,
            upperEndpoint = null,
        ).getOrThrow()

        assertEquals(5, generated.size)
        assertEquals(FractionalIndex.default(), generated.first())
        assertStrictlySorted(generated)
    }

    @Test
    fun rebalance_withZeroCount_returnsEmptyList() {
        val generated = FractionalIndexGenerator.rebalance(
            count = 0,
            lowerEndpoint = FractionalIndex.default(),
            upperEndpoint = null,
        ).getOrThrow()

        assertTrue(generated.isEmpty())
    }

    @Test
    fun zeroCount_ignoresReversedEndpointsInBothApis() {
        val lower = FractionalIndex.default().after()
        val upper = FractionalIndex.default().before()

        assertTrue(FractionalIndexGenerator.rebalance(0, lower, upper).getOrThrow().isEmpty())
        assertTrue(FractionalIndexGenerator.rebalanceOrThrow(0, lower, upper).isEmpty())
    }

    @Test
    fun rebalance_withZeroCountAndIdenticalEndpoints_returnsEmptyList() {
        val index = FractionalIndex.default()
        val result = FractionalIndexGenerator.rebalance(
            count = 0,
            lowerEndpoint = index,
            upperEndpoint = index,
        ).getOrThrow()

        assertTrue(result.isEmpty())
    }

    @Test
    fun rebalanceOrThrow_withZeroCountAndIdenticalEndpoints_returnsEmptyList() {
        val index = FractionalIndex.default()
        val result = FractionalIndexGenerator.rebalanceOrThrow(
            count = 0,
            lowerEndpoint = index,
            upperEndpoint = index,
        )

        assertTrue(result.isEmpty())
    }
}
