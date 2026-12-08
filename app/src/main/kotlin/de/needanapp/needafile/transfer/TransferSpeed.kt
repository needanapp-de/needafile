package de.needanapp.needafile.transfer

/** One point of the speed chart: how far the work had come ([fraction], null while the total is unknown) and how fast it went then. */
data class SpeedSample(val fraction: Float?, val perSecond: Float)

/**
 * How fast the running work goes, as [TransferSpeedMeter] measured it: bytes a second, for a deletion files and folders.
 * [current] is smoothed over the last few seconds; time paused or waiting for the connection doesn't count.
 */
data class TransferSpeed(
    val samples: List<SpeedSample> = emptyList(),
    val current: Float = 0f,
) {
    val isMeasured get() = samples.isNotEmpty()

    /** How long the rest of [total] takes at the current speed; null while that can't be told. */
    fun remainingMillis(done: Long, total: Long): Long? =
        if (isMeasured && current > 0f && total > done) ((total - done) / current * 1000f).toLong() else null
}

/**
 * Takes a sample of the work's speed every second while it runs. Used on the main thread only. The first second after
 * starting or going on isn't sampled: buffers fill then, it would show a peak that isn't there. Work going back (a file
 * sent anew after a pause, or uploading what was downloaded into the staging folder first) cuts the chart back to there.
 */
internal class TransferSpeedMeter {
    private var samples = ArrayList<SpeedSample>()
    private val recent = ArrayDeque<Float>()
    private var hasStarted = false
    private var isRunning = false
    private var isWarmingUp = false
    private var windowStart = 0L
    private var windowAmount = 0L
    private var amount = 0L
    private var fraction: Float? = null

    /** Read by the notification off the main thread as well. */
    @Volatile
    var speed = TransferSpeed()
        private set

    fun reset() {
        samples = ArrayList()
        recent.clear()
        hasStarted = false
        isRunning = false
        isWarmingUp = false
        amount = 0L
        fraction = null
        speed = TransferSpeed()
    }

    /** The work came to [amount] of its total, which is [fraction] done. Measuring starts with the first of these. */
    fun onProgress(amount: Long, fraction: Float?, now: Long) {
        if (amount < this.amount) {
            goBack(fraction, now)
        }
        this.amount = amount
        this.fraction = fraction
        if (!hasStarted) {
            hasStarted = true
            isRunning = true
            isWarmingUp = true
            windowStart = now
            windowAmount = amount
        } else if (amount < windowAmount) {
            windowAmount = amount
        }
    }

    /** The work went back to [fraction]: what the chart showed beyond it is done again, it measures on from [now]. */
    private fun goBack(fraction: Float?, now: Long) {
        samples = if (fraction == null) ArrayList() else samples.filterTo(ArrayList()) { (it.fraction ?: 1f) <= fraction }
        windowStart = now
        isWarmingUp = true
        speed = speed.copy(samples = samples.toList())
    }

    /** Paused or waiting for the connection: that time doesn't count. */
    fun stop() {
        isRunning = false
    }

    /** Going on after a pause, measuring anew from [now]. */
    fun resume(now: Long) {
        if (!hasStarted || isRunning) return
        isRunning = true
        isWarmingUp = true
        windowStart = now
        windowAmount = amount
    }

    /** Takes a sample once a second has passed; returns whether it did. */
    fun tick(now: Long): Boolean {
        val elapsed = now - windowStart
        if (!isRunning || elapsed < SAMPLE_INTERVAL_MS) return false

        val moved = amount - windowAmount
        val perSecond = moved * 1000f / elapsed
        windowStart = now
        windowAmount = amount
        if (isWarmingUp) {
            isWarmingUp = false
            return false
        }
        recent.addLast(perSecond)
        if (recent.size > SMOOTHING) recent.removeFirst()
        samples.add(SpeedSample(fraction, perSecond))
        if (samples.size > MAX_SAMPLES) {
            // long work: two neighbours become one, the chart keeps its shape with half the points
            samples = samples.chunked(2) { pair -> SpeedSample(pair.last().fraction, pair.sumOf { it.perSecond.toDouble() }.toFloat() / pair.size) }
                .toCollection(ArrayList())
        }
        speed = TransferSpeed(samples.toList(), recent.average().toFloat())
        return true
    }

    companion object {
        const val SAMPLE_INTERVAL_MS = 1000L

        /** How many of the last samples the shown speed and the time left are averaged over. */
        private const val SMOOTHING = 4
        private const val MAX_SAMPLES = 240
    }
}
