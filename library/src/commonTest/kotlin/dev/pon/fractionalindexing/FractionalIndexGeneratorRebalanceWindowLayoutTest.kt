package dev.pon.fractionalindexing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FractionalIndexGeneratorRebalanceWindowLayoutTest {
    @Test
    fun rebalance_preservesExactKeysWhenComparingOptimizedLayouts() {
        // Length profiles alone cannot detect a change in which tied candidate wins.
        val layouts = listOf(
            listOf("2080", "2880", "3080", "3880", "80", "c480", "c980"), // major gap
            listOf("7fa080", "7fa180", "7fa1bf80", "7fa280"), // single-byte pivot
            listOf("7f80", "80", "807f80", "8080", "80bf80", "8180", "81bf80", "8280", "82bf80"), // compact frontier
            listOf("4080", "80", "9580", "aa80", "bf80"), // terminator pivot
            listOf("3b6080", "3b6680", "3b6c80", "3b7380", "3b7980", "3b80"), // shorter upper bound
            listOf("3b80", "3b8880", "3b9080", "3b9980", "3ba180", "3baa80"), // shorter lower bound
            listOf("7fa080", "7fa09f80", "7fa14080", "7fa180", "7fa1bf80", "7fa24080"), // unequal tails
        )
        for (expected in layouts) {
            val generated = FractionalIndexGenerator.rebalanceOrThrow(
                count = expected.size,
                lowerEndpoint = FractionalIndex.fromHexStringOrThrow(expected.first()),
                upperEndpoint = FractionalIndex.fromHexStringOrThrow(expected.last()),
            )
            assertEquals(expected, generated.map(FractionalIndex::toHexString))
        }
    }

    @Test
    fun rebalance_singleBytePivot_preservesBothRankBoundaries() {
        val lower = FractionalIndex.fromHexStringOrThrow("7fa080")
        val upper = FractionalIndex.fromHexStringOrThrow("7fa280")

        // After-ranks grow at 128, before-ranks at 129. Only odd counts include the pivot.
        val odd = FractionalIndexGenerator.rebalanceOrThrow(259, lower, upper)
        assertEquals(
            listOf("7fa0ff80", "7fa0ff8180", "7fa180", "7fa20080", "7fa20180"),
            odd.subList(127, 132).map(FractionalIndex::toHexString),
        )
        val even = FractionalIndexGenerator.rebalanceOrThrow(260, lower, upper)
        assertEquals(
            listOf("7fa0ff8180", "7fa0ff8280", "7fa2007f80", "7fa20080"),
            even.subList(128, 132).map(FractionalIndex::toHexString),
        )
    }

    @Test
    fun rebalance_directPivot_includesEndpointsOnceAndProducesDecodableKeys() {
        for ((a, b) in listOf("4080" to "4280", "bd80" to "bf80", "7fa080" to "7fa280", "c07f80" to "c08180")) {
            val lower = FractionalIndex.fromHexStringOrThrow(a)
            val upper = FractionalIndex.fromHexStringOrThrow(b)
            for (count in listOf(35, 36, 259, 260)) {
                val keys = FractionalIndexGenerator.rebalanceOrThrow(count, lower, upper)
                assertEquals(count, keys.size)
                assertEquals(lower, keys.first())
                assertEquals(upper, keys.last())
                assertStrictlySorted(keys)
                for (key in keys) {
                    val decoded = FractionalIndex.fromByteArrayOrThrow(key.toByteArray())
                    assertEquals(lower.major, decoded.major)
                    assertEquals(key, decoded)
                }
            }
        }
    }

    @Test
    fun rebalance_withBothEndpoints_includesEndpointsAndKeepsOrder() {
        val lower = FractionalIndex.default().before()
        val upper = FractionalIndex.default().after()

        val generated = FractionalIndexGenerator.rebalance(
            count = 30,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        ).getOrThrow()

        assertEquals(30, generated.size)
        assertEquals(lower, generated.first())
        assertEquals(upper, generated.last())
        assertStrictlySorted(generated)
    }

    @Test
    fun rebalance_tightEndpointWindow_consumesShortestTiersBeforeFallingBackToLongerKeys() {
        val lower = FractionalIndex.default().before()
        val upper = FractionalIndex.default().after().after()

        val generated = FractionalIndexGenerator.rebalanceOrThrow(
            count = 7,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        )
        val interior = generated.subList(1, generated.lastIndex)

        assertEquals(lower, generated.first())
        assertEquals(upper, generated.last())
        assertTrue(
            interior.any { it == FractionalIndex.default() },
            "Expected rebalance to keep using the compact default pivot in a tight endpoint window.",
        )
        assertTrue(
            interior.any { it.toHexString() == "8080" },
            "Expected rebalance to consume the remaining 2-byte compact slot before emitting more 3-byte keys.",
        )
        assertEquals(12, interior.sumOf { it.encodedLength })
    }

    @Test
    fun rebalance_tightEndpointWindow_evenCount_usesShortestAvailableLengthProfile() {
        val lower = FractionalIndex.default().before()
        val upper = FractionalIndex.default().after().after()

        val generated = FractionalIndexGenerator.rebalanceOrThrow(
            count = 4,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        )

        assertEquals(
            listOf("7f80", "80", "8080", "8180"),
            generated.map { it.toHexString() },
        )
    }

    @Test
    fun rebalance_acrossMinorGap_collapsesTerminatorPivotToShortestKey() {
        val lower = FractionalIndex.fromHexString("7f80").getOrThrow()
        val upper = FractionalIndex.fromHexString("8380").getOrThrow()

        val generated = FractionalIndexGenerator.rebalanceOrThrow(
            count = 5,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        )

        assertEquals(FractionalIndex.default(), generated[1])
        assertEquals(1, generated[1].encodedLength)
    }

    @Test
    fun rebalance_acrossLengthBoundaryGap_restoresCompactSequentialKeys() {
        val lower = FractionalIndex.default()
        val upper = FractionalIndex.fromHexString("8580").getOrThrow()

        val generated = FractionalIndexGenerator.rebalanceOrThrow(
            count = 6,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        )
        val interior = generated.subList(1, generated.lastIndex)

        assertEquals(lower, generated.first())
        assertEquals(upper, generated.last())
        assertTrue(
            interior.all { it.encodedLength == 2 },
            "generated=${generated.map { it.toHexString() }}",
        )
        assertEquals(
            8,
            interior.sumOf { it.encodedLength },
            "generated=${generated.map { it.toHexString() }}",
        )
    }

    @Test
    fun rebalance_acrossLengthBoundaryGap_exhaustingDirectGap_keepsCompactSequentialKeys() {
        val lower = FractionalIndex.default()
        val upper = FractionalIndex.fromHexString("8580").getOrThrow()

        val generated = FractionalIndexGenerator.rebalanceOrThrow(
            count = 7,
            lowerEndpoint = lower,
            upperEndpoint = upper,
        )

        assertEquals(
            listOf("80", "8080", "8180", "8280", "8380", "8480", "8580"),
            generated.map { it.toHexString() },
        )
    }

    @Test
    fun rebalance_withTerminatorBoundaryIntervals_acceptsValidLengthBoundaryRanges() {
        val scenarios = listOf(
            "80" to "8080",
            "80" to "807f80",
            "7f80" to "7f8080",
            "8080" to "808080",
        )

        scenarios.forEach { (lowerHex, upperHex) ->
            val lower = FractionalIndex.fromHexString(lowerHex).getOrThrow()
            val upper = FractionalIndex.fromHexString(upperHex).getOrThrow()

            val generated = FractionalIndexGenerator.rebalanceOrThrow(
                count = 3,
                lowerEndpoint = lower,
                upperEndpoint = upper,
            )

            assertEquals(lower, generated.first(), "lower=$lowerHex upper=$upperHex")
            assertEquals(upper, generated.last(), "lower=$lowerHex upper=$upperHex")
            assertStrictlySorted(generated)
        }
    }
}
