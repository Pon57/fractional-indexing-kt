package dev.pon.fractionalindexing

import java.lang.ref.Reference
import java.util.Collections
import java.util.Locale
import kotlin.random.Random
import kotlin.system.measureNanoTime
import kotlin.test.Test
import kotlin.test.assertTrue

class FractionalIndexGeneratorPerformanceRegressionTest {
    private data class MoveSelection(
        val from: Int,
        val to: Int,
    )

    private data class GenerationRequest(
        val left: FractionalIndex?,
        val right: FractionalIndex?,
    )

    private data class Timing(
        val metric: String,
        val nanos: Double,
        val budget: Double?,
    )

    private data class RebalanceRequest(
        val count: Int,
        val lower: FractionalIndex?,
        val upper: FractionalIndex?,
        val iterations: Int,
    )

    private data class MemoryWorkloadObservation(
        val peakUsedBytes: Long,
        val retainedUsedBytes: Long,
    )

    private data class MemoryObservation(
        val baselineUsedBytes: Long,
        val randomInsert: MemoryWorkloadObservation,
        val edgeToInnerMove: MemoryWorkloadObservation,
    )

    @Test
    fun performanceRegression_absoluteBudget_staysWithinBudget() {
        val timings = measureThroughputProfile()
        logMemoryObservation(measureMemoryObservation())

        // The confirmation runner enforces the same limits, with its own measurements.
        val failures = timings.filterNot { it.budget == null || it.nanos <= it.budget }
        assertTrue(failures.isEmpty(), "JVM performance budgets exceeded: $failures")
    }

    private fun measureThroughputProfile(): List<Timing> {
        // Build evolving-list scenarios outside the timed blocks so list shifts and setup do not
        // get attributed to FractionalIndex generation.
        val randomInsertRequests = buildRandomInsertRequests(
            steps = INSERT_STEPS,
            initialSize = INSERT_INITIAL_SIZE,
            seed = 7,
        )
        val edgeToInnerMoveRequests = buildEdgeToInnerMoveRequests(
            steps = MOVE_STEPS,
            initialSize = MOVE_INITIAL_SIZE,
        )

        repeat(6) {
            runAppendAfter(steps = APPEND_STEPS)
            runAdjacentBetween(steps = ADJACENT_STEPS)
            runGenerationRequests(randomInsertRequests)
            runGenerationRequests(edgeToInnerMoveRequests)
            runBoundedRebalance(count = REBALANCE_COUNT)
        }

        val appendNs = medianNanos(SAMPLE_COUNT) {
            runAppendAfter(steps = APPEND_STEPS)
        }
        val adjacentNs = medianNanos(SAMPLE_COUNT) {
            runAdjacentBetween(steps = ADJACENT_STEPS)
        }
        val randomInsertNs = medianNanos(SAMPLE_COUNT) {
            runGenerationRequests(randomInsertRequests)
        }
        val edgeToInnerMoveNs = medianNanos(SAMPLE_COUNT) {
            runGenerationRequests(edgeToInnerMoveRequests)
        }
        val rebalanceNs = medianNanos(SAMPLE_COUNT) {
            runBoundedRebalance(count = REBALANCE_COUNT)
        }

        // Measure mixed counts last so the extra warm-up does not affect earlier timings.
        val adjacentMajors = measureAdjacentMajors()
        val singlePivot = measureSinglePivot()
        val mixedZero = measureMixedZeroRebalance()

        val appendPerOp = appendNs.toDouble() / APPEND_STEPS
        val adjacent = adjacentNs.toDouble() / (ADJACENT_STEPS * 2.0)
        val random = randomInsertNs.toDouble() / INSERT_STEPS
        val move = edgeToInnerMoveNs.toDouble() / MOVE_STEPS
        // Calibrated on 05790c9 with ten Performance Observation runs and local JVM profiles.
        // A null budget records the timing without enforcing a limit.
        val timings = listOf(
            Timing("append_ns_per_op", appendPerOp, 125.0),
            Timing("adjacent_ns_per_op", adjacent, 1_200.0),
            Timing("random_insert_ns_per_op", random, 220.0),
            Timing("edge_move_ns_per_op", move, 250.0),
            Timing("bounded_rebalance_ns_per_key", rebalanceNs.toDouble() / REBALANCE_COUNT, 550.0),
            Timing("adjacent_majors_ns_per_op", adjacentMajors, 250.0),
            Timing("single_pivot_ns_per_key", singlePivot, 100.0),
            Timing("mixed_zero_rebalance_ns_per_op", mixedZero, null),
        )

        println(
            buildString {
                append("PERF_PROFILE")
                for (timing in timings) append(" ${timing.metric}=${formatDecimal(timing.nanos)}")
                append(" adjacent_vs_append=${formatDecimal(adjacent / appendPerOp)}")
                append(" random_insert_vs_append=${formatDecimal(random / appendPerOp)}")
                append(" adjacent_vs_random_insert=${formatDecimal(adjacent / random)}")
                append(" append_vs_random_insert=${formatDecimal(appendPerOp / random)}")
                append(" move_vs_random_insert=${formatDecimal(move / random)}")
            },
        )
        for (timing in timings) {
            val limit = timing.budget?.let(::formatDecimal) ?: "observe"
            println("PERF_METRIC ${timing.metric} ${formatDecimal(timing.nanos)} $limit")
        }
        return timings
    }

    private fun measureAdjacentMajors(): Double {
        // runAdjacentBetween stays within major zero. Cross from major 1 to 2
        // with all possible first minor bytes on each side.
        val requests = List(256) { i ->
            GenerationRequest(
                FractionalIndex.fromMajorMinor(1L, ubyteArrayOf(i.toUByte(), FractionalIndex.TERMINATOR)),
                FractionalIndex.fromMajorMinor(2L, ubyteArrayOf((77 * i + 13).toUByte(), FractionalIndex.TERMINATOR)),
            )
        }
        val batches = 128
        fun runBatch() = repeat(batches) { runGenerationRequests(requests) }
        repeat(6) { runBatch() }
        return medianNanos(SAMPLE_COUNT) { runBatch() }.toDouble() / (batches * requests.size)
    }

    private fun measureSinglePivot(): Double {
        val lower = FractionalIndex.fromHexStringOrThrow("7fa080")
        val upper = FractionalIndex.fromHexStringOrThrow("7fa280")
        val count = 260 // Cross both single-byte rank boundaries.
        val batches = 100
        fun runBatch() = repeat(batches) {
            val keys = FractionalIndexGenerator.rebalanceOrThrow(count, lower, upper)
            blackhole = blackhole xor keys[count / 2].encodedLength.toLong()
        }
        repeat(6) { runBatch() }
        return medianNanos(SAMPLE_COUNT) { runBatch() }.toDouble() / (batches * count)
    }

    private fun measureMixedZeroRebalance(): Double {
        // A zero-only loop can hide regressions in how the JVM compiles the shared call site.
        val lower = FractionalIndex.fromHexStringOrThrow("7f80")
        val upper = FractionalIndex.fromHexStringOrThrow("8080")
        val center = FractionalIndex.default()
        val empty = RebalanceRequest(0, upper, lower, 16_384) // Reversed bounds must be ignored.
        val requests = arrayListOf(
            empty,
            RebalanceRequest(1, center, center, 16_384),
            RebalanceRequest(2, lower, upper, 16_384),
            RebalanceRequest(1, null, null, 8_192),
            RebalanceRequest(64, null, null, 128),
            RebalanceRequest(64, lower, null, 128),
            RebalanceRequest(64, null, upper, 128),
            RebalanceRequest(REBALANCE_COUNT, null, null, 1),
            RebalanceRequest(REBALANCE_COUNT, lower, null, 1),
            RebalanceRequest(REBALANCE_COUNT, null, upper, 1),
        )
        // Reuse a power-of-two buffer to keep results observable without retaining every list.
        val sink = arrayOfNulls<List<FractionalIndex>>(128)
        val samples = LongArray(31)
        for (round in -180 until samples.size) {
            Collections.rotate(requests, 1)
            for (request in requests) {
                val nanos = measureNanoTime {
                    repeat(request.iterations) { i ->
                        sink[i and sink.lastIndex] = FractionalIndexGenerator.rebalanceOrThrow(
                            request.count, request.lower, request.upper,
                        )
                    }
                }
                check(sink[0]?.size == request.count) { "Unexpected rebalance size for $request" }
                if (round >= 0 && request === empty) samples[round] = nanos
                sink.fill(null)
            }
        }
        samples.sort()
        return samples[samples.size / 2].toDouble() / empty.iterations
    }

    private fun logMemoryObservation(observation: MemoryObservation) {
        println(
            buildString {
                append("PERF_MEMORY ")
                append("baseline_used_bytes=")
                append(observation.baselineUsedBytes)
                append(" random_insert_peak_bytes=")
                append(observation.randomInsert.peakUsedBytes)
                append(" random_insert_retained_bytes=")
                append(observation.randomInsert.retainedUsedBytes)
                append(" edge_move_peak_bytes=")
                append(observation.edgeToInnerMove.peakUsedBytes)
                append(" edge_move_retained_bytes=")
                append(observation.edgeToInnerMove.retainedUsedBytes)
            },
        )
    }

    private fun formatDecimal(value: Double): String =
        String.format(Locale.US, "%.3f", value)

    private fun measureMemoryObservation(): MemoryObservation {
        forceGc()
        val baseline = usedMemoryBytes()

        val randomInsert = observeMemoryForRandomInsert(
            steps = INSERT_STEPS,
            initialSize = INSERT_INITIAL_SIZE,
            seed = 7,
        )
        val edgeToInnerMove = observeMemoryForEdgeToInnerMove(
            steps = MOVE_STEPS,
            initialSize = MOVE_INITIAL_SIZE,
        )

        return MemoryObservation(
            baselineUsedBytes = baseline,
            randomInsert = randomInsert,
            edgeToInnerMove = edgeToInnerMove,
        )
    }

    private fun observeMemoryForRandomInsert(
        steps: Int,
        initialSize: Int,
        seed: Int,
    ): MemoryWorkloadObservation {
        forceGc()
        var peak = usedMemoryBytes()

        val ordered = buildSequentialList(initialSize)
        val random = Random(seed)
        repeat(steps) { step ->
            val insertAt = random.nextInt(ordered.size + 1)
            val generated = when {
                insertAt == 0 -> FractionalIndexGenerator.before(ordered.first())
                insertAt == ordered.size -> FractionalIndexGenerator.after(ordered.last())
                else -> FractionalIndexGenerator.between(ordered[insertAt - 1], ordered[insertAt]).getOrThrow()
            }
            ordered.add(insertAt, generated)

            if (step % MEMORY_SAMPLE_INTERVAL == 0) {
                peak = maxOf(peak, usedMemoryBytes())
            }
        }

        forceGc()
        val retained = usedMemoryBytes()
        blackhole = blackhole xor ordered.size.toLong()
        Reference.reachabilityFence(ordered)
        return MemoryWorkloadObservation(
            peakUsedBytes = maxOf(peak, retained),
            retainedUsedBytes = retained,
        )
    }

    private fun observeMemoryForEdgeToInnerMove(
        steps: Int,
        initialSize: Int,
    ): MemoryWorkloadObservation {
        forceGc()
        var peak = usedMemoryBytes()

        val ordered = buildSequentialList(initialSize)
        repeat(steps) { step ->
            val selection = if (step % 2 == 0) {
                MoveSelection(from = 0, to = minOf(4, ordered.lastIndex))
            } else {
                MoveSelection(from = ordered.lastIndex, to = (ordered.size - 5).coerceAtLeast(0))
            }

            val from = selection.from.coerceIn(0, ordered.lastIndex)
            ordered.removeAt(from)

            val to = selection.to.coerceIn(0, ordered.size)
            val generated = when {
                to == 0 -> FractionalIndexGenerator.before(ordered.first())
                to == ordered.size -> FractionalIndexGenerator.after(ordered.last())
                else -> FractionalIndexGenerator.between(ordered[to - 1], ordered[to]).getOrThrow()
            }

            ordered.add(to, generated)

            if (step % MEMORY_SAMPLE_INTERVAL == 0) {
                peak = maxOf(peak, usedMemoryBytes())
            }
        }

        forceGc()
        val retained = usedMemoryBytes()
        blackhole = blackhole xor ordered.size.toLong()
        Reference.reachabilityFence(ordered)
        return MemoryWorkloadObservation(
            peakUsedBytes = maxOf(peak, retained),
            retainedUsedBytes = retained,
        )
    }

    private fun usedMemoryBytes(): Long {
        val runtime = Runtime.getRuntime()
        return runtime.totalMemory() - runtime.freeMemory()
    }

    private fun forceGc() {
        repeat(2) {
            System.gc()
            System.runFinalization()
            Thread.sleep(20L)
        }
    }

    private fun runAppendAfter(steps: Int): Int {
        var current = FractionalIndex.default()
        var checksum = 0
        repeat(steps) {
            current = FractionalIndexGenerator.after(current)
            checksum = checksum xor current.encodedLength
        }
        blackhole = blackhole xor checksum.toLong()
        return checksum
    }

    private fun runAdjacentBetween(steps: Int): Int {
        var left = FractionalIndex.default()
        var right = FractionalIndexGenerator.after(left)
        var checksum = 0
        repeat(steps) {
            left = FractionalIndexGenerator.between(left, right).getOrThrow()
            right = FractionalIndexGenerator.between(left, right).getOrThrow()
            checksum = checksum xor left.encodedLength xor right.encodedLength
        }
        blackhole = blackhole xor checksum.toLong()
        return checksum
    }

    private fun buildRandomInsertRequests(
        steps: Int,
        initialSize: Int,
        seed: Int,
    ): List<GenerationRequest> {
        val ordered = buildSequentialList(initialSize)
        val random = Random(seed)
        val requests = ArrayList<GenerationRequest>(steps)

        repeat(steps) {
            val insertAt = random.nextInt(ordered.size + 1)
            val request = generationRequestAt(ordered, insertAt)
            requests += request
            ordered.add(insertAt, request.generate())
        }

        return requests
    }

    private fun buildEdgeToInnerMoveRequests(
        steps: Int,
        initialSize: Int,
    ): List<GenerationRequest> {
        val ordered = buildSequentialList(initialSize)
        val requests = ArrayList<GenerationRequest>(steps)

        repeat(steps) { step ->
            val selection = if (step % 2 == 0) {
                MoveSelection(from = 0, to = minOf(4, ordered.lastIndex))
            } else {
                MoveSelection(from = ordered.lastIndex, to = (ordered.size - 5).coerceAtLeast(0))
            }

            val from = selection.from.coerceIn(0, ordered.lastIndex)
            ordered.removeAt(from)

            val to = selection.to.coerceIn(0, ordered.size)
            val request = generationRequestAt(ordered, to)
            requests += request
            ordered.add(to, request.generate())
        }

        return requests
    }

    private fun generationRequestAt(
        ordered: List<FractionalIndex>,
        index: Int,
    ): GenerationRequest = when (index) {
        0 -> GenerationRequest(left = null, right = ordered.first())
        ordered.size -> GenerationRequest(left = ordered.last(), right = null)
        else -> GenerationRequest(left = ordered[index - 1], right = ordered[index])
    }

    private fun GenerationRequest.generate(): FractionalIndex = when {
        left == null -> FractionalIndexGenerator.before(requireNotNull(right))
        right == null -> FractionalIndexGenerator.after(requireNotNull(left))
        else -> FractionalIndexGenerator.between(left, right).getOrThrow()
    }

    private fun runGenerationRequests(requests: List<GenerationRequest>): Int {
        var checksum = 0
        for (request in requests) {
            checksum = checksum xor request.generate().encodedLength
        }

        blackhole = blackhole xor checksum.toLong()
        return checksum
    }

    private fun runBoundedRebalance(count: Int): Int {
        val default = FractionalIndex.default()
        val generated = FractionalIndexGenerator.rebalanceOrThrow(
            count = count,
            lowerEndpoint = FractionalIndexGenerator.before(default),
            upperEndpoint = FractionalIndexGenerator.after(default),
        )
        val checksum = generated.first().encodedLength xor generated.last().encodedLength xor generated.size
        blackhole = blackhole xor checksum.toLong()
        return checksum
    }

    private fun buildSequentialList(size: Int): MutableList<FractionalIndex> {
        val ordered = mutableListOf(FractionalIndex.default())
        repeat(size - 1) {
            ordered += FractionalIndexGenerator.after(ordered.last())
        }
        return ordered
    }

    private fun medianNanos(samples: Int, block: () -> Any): Long {
        val values = LongArray(samples) {
            measureNanoTime {
                block()
            }
        }
        values.sort()
        return values[samples / 2]
    }

    private companion object {
        private const val SAMPLE_COUNT = 9

        private const val APPEND_STEPS = 10_000
        private const val ADJACENT_STEPS = 5_000
        private const val INSERT_STEPS = 2_500
        private const val INSERT_INITIAL_SIZE = 64
        private const val MOVE_STEPS = 3_000
        private const val MOVE_INITIAL_SIZE = 256
        private const val REBALANCE_COUNT = 10_000

        private const val MEMORY_SAMPLE_INTERVAL = 64

        @Volatile
        private var blackhole: Long = 0L
    }
}
