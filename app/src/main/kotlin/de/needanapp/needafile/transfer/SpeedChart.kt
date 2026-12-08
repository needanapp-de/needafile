package de.needanapp.needafile.transfer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.createBitmap
import kotlin.math.max

/**
 * The area of the speed chart in a [width]×[height] box, as the transfer card and the notification draw it: as on
 * Windows it fills from the left as the work goes on ([fraction] done), its height the speed at that point. Without a
 * known total the samples spread over the whole width. Null while nothing is measured.
 */
fun TransferSpeed.chartPath(fraction: Float?, width: Float, height: Float): Path? {
    if (samples.isEmpty()) return null
    val byFraction = fraction != null && samples.all { it.fraction != null }
    val xs = samples.mapIndexed { index, sample ->
        when {
            byFraction -> sample.fraction!!
            samples.size == 1 -> 1f
            else -> index / (samples.size - 1f)
        }
    }
    val top = max(typicalTop(), 1f) * CHART_HEADROOM
    fun y(perSecond: Float) = height - (perSecond / top).coerceIn(0f, 1f) * height
    val end = if (byFraction) max(fraction!!, xs.last()) else xs.last()
    return Path().apply {
        moveTo(0f, height)
        lineTo(0f, y(samples.first().perSecond))
        samples.forEachIndexed { index, sample -> lineTo(xs[index] * width, y(sample.perSecond)) }
        lineTo(end * width, y(samples.last().perSecond))
        lineTo(end * width, height)
        close()
    }
}

/**
 * How high the chart reaches: the fastest sample but a few, so a single burst (buffers filling at the start) doesn't
 * flatten all the rest; what goes beyond is cut off at the top.
 */
private fun TransferSpeed.typicalTop(): Float {
    val sorted = samples.map { it.perSecond }.sorted()
    if (sorted.size < ROBUST_SAMPLES) return sorted.last()
    return sorted[((sorted.size - 1) * TOP_PERCENTILE).toInt()]
}

/**
 * The chart for the notification as alpha mask: the part still to come faint, the measured area solid. The
 * notification tints it, so it suits a light and a dark shade alike, and it stays small to send.
 */
fun TransferSpeed.chartMask(fraction: Float?, width: Int, height: Int): Bitmap? {
    val path = chartPath(fraction, width.toFloat(), height.toFloat()) ?: return null
    val bitmap = createBitmap(width, height, Bitmap.Config.ALPHA_8)
    val canvas = Canvas(bitmap)
    canvas.drawColor(TRACK_ALPHA shl 24)
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG))
    return bitmap
}

/** Room above the fastest sample, so the peak doesn't touch the top. */
private const val CHART_HEADROOM = 1.15f

/** From how many samples on the few fastest are left out of the height, and which share of them counts. */
private const val ROBUST_SAMPLES = 10
private const val TOP_PERCENTILE = 0.95f

/** How strongly the notification chart shows the part still to come, of 255. */
private const val TRACK_ALPHA = 0x40
