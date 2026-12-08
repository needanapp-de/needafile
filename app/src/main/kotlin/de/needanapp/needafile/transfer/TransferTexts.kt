package de.needanapp.needafile.transfer

import android.content.Context
import de.needanapp.needafile.R
import de.needanapp.needafile.core.formatSize
import java.text.NumberFormat
import kotlin.math.roundToInt

/** How fast [kind] goes at [perSecond], for the transfer card and the notification: "6,2 MB/s", "40 entries/s". */
fun Context.formatSpeed(kind: TransferKind, perSecond: Float): String = if (kind.countsEntries) {
    val entries = perSecond.roundToInt()
    resources.getQuantityString(R.plurals.transfer_speed_entries, entries, NumberFormat.getIntegerInstance().format(entries))
} else {
    getString(R.string.transfer_speed, perSecond.toLong().formatSize())
}

/** About how long [millis] is: seconds, minutes and seconds up to ten minutes, then minutes, then hours. */
fun Context.formatDuration(millis: Long): String {
    val seconds = ((millis + 999) / 1000).toInt()
    return when {
        seconds < 60 -> getString(R.string.duration_seconds, seconds)
        seconds < 600 -> getString(R.string.duration_minutes_seconds, seconds / 60, seconds % 60)
        seconds < 3600 -> getString(R.string.duration_minutes, (seconds + 59) / 60)
        else -> getString(R.string.duration_hours_minutes, seconds / 3600, seconds % 3600 / 60)
    }
}
