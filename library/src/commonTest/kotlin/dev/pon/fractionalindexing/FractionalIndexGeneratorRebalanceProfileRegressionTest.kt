package dev.pon.fractionalindexing

import kotlin.test.Test

class FractionalIndexGeneratorRebalanceProfileRegressionTest {
    private val count = 120
    private val lower = FractionalIndex.default().before()
    private val upper = FractionalIndex.default().after()

    private fun rebalanced() = FractionalIndexGenerator.rebalanceOrThrow(count, lower, upper)

    private fun hotspotStats(keys: List<FractionalIndex>) =
        intLengthStats(simulateHotspotInsertGeneratedLengths(keys, operations = 300))

    @Test
    fun rebalance_onRightSkewedEndpointRange_reducesLengthProfile() {
        val skewed = generateRightEndpointBiasedSequence(count, lower, upper)
        assertProfileImprovement(
            baseline = keyLengthStats(skewed),
            candidate = keyLengthStats(rebalanced()),
            scenario = "right-skewed endpoint rebalance",
        )
    }

    @Test
    fun rebalance_onRightSkewedEndpointRange_reducesHotspotInsertLengthProfile() {
        val skewed = generateRightEndpointBiasedSequence(count, lower, upper)
        assertProfileImprovement(
            baseline = hotspotStats(skewed),
            candidate = hotspotStats(rebalanced()),
            scenario = "right-skewed hotspot insert simulation",
        )
    }

    @Test
    fun rebalance_onLeftSkewedEndpointRange_reducesLengthProfile() {
        val skewed = generateLeftEndpointBiasedSequence(count, lower, upper)
        assertProfileImprovement(
            baseline = keyLengthStats(skewed),
            candidate = keyLengthStats(rebalanced()),
            scenario = "left-skewed endpoint rebalance",
        )
    }

    @Test
    fun rebalance_onLeftSkewedEndpointRange_reducesHotspotInsertLengthProfile() {
        val skewed = generateLeftEndpointBiasedSequence(count, lower, upper)
        assertProfileImprovement(
            baseline = hotspotStats(skewed),
            candidate = hotspotStats(rebalanced()),
            scenario = "left-skewed hotspot insert simulation",
        )
    }
}
