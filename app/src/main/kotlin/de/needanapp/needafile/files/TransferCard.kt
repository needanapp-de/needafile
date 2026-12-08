package de.needanapp.needafile.files

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import de.needanapp.design.components.MarqueeText
import de.needanapp.design.theme.LocalDesignColors
import de.needanapp.needafile.R
import de.needanapp.needafile.core.formatSize
import de.needanapp.needafile.errors.describeError
import de.needanapp.needafile.transfer.TransferKind
import de.needanapp.needafile.transfer.TransferManager
import de.needanapp.needafile.transfer.TransferManager.TransferState
import de.needanapp.needafile.transfer.TransferSpeed
import de.needanapp.needafile.transfer.chartPath
import de.needanapp.needafile.transfer.formatDuration
import de.needanapp.needafile.transfer.formatSpeed
import java.text.NumberFormat
import java.util.Date

/**
 * The bar above the pill unfolded: how fast the running work goes (its speed over the work done as chart, as on
 * Windows), from where to where, how much is left, the file at hand; "Smaller" folds it again. The files stay in view
 * above it.
 */
@Composable
internal fun TransferCard(
    model: FileBrowserModel,
    onCollapse: () -> Unit,
    onCancel: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    val context = LocalContext.current
    val design = LocalDesignColors.current
    val colors = MaterialTheme.colorScheme
    val kind = model.transferKind
    val progress = model.transferProgress
    val speed = model.transferSpeed
    val state = model.transferState
    val problem = model.transferProblem
    val fraction = kind.fraction(progress)
    val isDeleting = kind == TransferKind.DELETE
    // deleting fills in red, as its bar does
    val fill = if (isDeleting) colors.errorContainer else design.signal
    val target = TransferManager.targetPath
    val source = if (isDeleting) target else model.transferSourceFolder ?: target

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                MarqueeText(
                    stringResource(kind.details, model.placeName(target)),
                    style = MaterialTheme.typography.labelLarge,
                    color = design.onPillVariant,
                )
                val isMeasuring = state == TransferState.RUNNING && progress != null && speed.isMeasured
                val headline = when {
                    state == TransferState.WAITING -> stringResource(R.string.transfer_waiting)
                    state == TransferState.PAUSED && problem != null -> stringResource(R.string.transfer_paused_no_connection)
                    state == TransferState.PAUSED -> stringResource(R.string.transfer_paused)
                    progress == null -> stringResource(R.string.transfer_preparing)
                    !speed.isMeasured -> stringResource(R.string.transfer_measuring)
                    else -> context.formatSpeed(kind, speed.current)
                }
                Text(
                    headline,
                    style = if (isMeasuring) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                // why a copy waits or paused, and until when it keeps trying
                val note = when {
                    state == TransferState.WAITING ->
                        stringResource(R.string.transfer_waiting_until, DateFormat.getTimeFormat(context).format(Date(model.transferWaitingUntil)))
                    state == TransferState.PAUSED && problem != null -> context.describeError(problem)
                    else -> null
                }
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = design.onPillVariant) }
            }
            fraction?.let {
                Text(
                    stringResource(R.string.transfer_percent, (it * 100).toInt()),
                    Modifier.background(colors.primaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onPrimaryContainer,
                )
            }
        }

        SpeedChart(speed, fraction, fill, Modifier.fillMaxWidth().height(CHART_HEIGHT.dp))

        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val showsTarget = target != source
            PlaceRow(model, source, if (showsTarget) stringResource(R.string.transfer_from) else null)
            if (showsTarget) PlaceRow(model, target, stringResource(R.string.transfer_to))
            if (progress != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    val remaining = speed.remainingMillis(kind.amount(progress), kind.total(progress))
                        ?.takeIf { state == TransferState.RUNNING }
                    if (remaining != null) {
                        Text(stringResource(R.string.transfer_remaining, context.formatDuration(remaining)), style = MaterialTheme.typography.labelLarge)
                    }
                    if (!isDeleting && progress.bytesTotal > 0) {
                        Text(
                            stringResource(R.string.transfer_amount, progress.bytesDone.formatSize(), progress.bytesTotal.formatSize()),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Description,
                            contentDescription = stringResource(R.string.transfer_files),
                            modifier = Modifier.size(16.dp),
                            tint = design.onPillVariant,
                        )
                        val count = NumberFormat.getIntegerInstance()
                        Text(
                            stringResource(R.string.transfer_amount, count.format(progress.fileIndex), count.format(progress.fileCount)),
                            Modifier.padding(start = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                if (progress.fileName.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Outlined.InsertDriveFile,
                            contentDescription = stringResource(R.string.transfer_current_file),
                            modifier = Modifier.size(16.dp),
                            tint = design.onPillVariant,
                        )
                        // never shortened, a long name scrolls through
                        MarqueeText(progress.fileName, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        val line = LocalContentColor.current.copy(alpha = DIVIDER_ALPHA)
        HorizontalDivider(color = line)
        // as high as its keys, the lines between them alike
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            CardKey(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.transfer_details_hide), onCollapse)
            when {
                state == TransferState.PAUSED -> {
                    VerticalDivider(color = line)
                    CardKey(Icons.Outlined.PlayArrow, stringResource(R.string.transfer_resume), onResume)
                }

                state == TransferState.WAITING -> {
                    VerticalDivider(color = line)
                    CardKey(Icons.Outlined.Refresh, stringResource(R.string.transfer_retry_now), onResume)
                }

                TransferManager.canPause -> {
                    VerticalDivider(color = line)
                    CardKey(Icons.Outlined.Pause, stringResource(R.string.transfer_pause), onPause)
                }
            }
            VerticalDivider(color = line)
            CardKey(Icons.Outlined.Close, stringResource(R.string.cancel), onCancel, colors.error)
        }
    }
}

/** A place of the transfer: its location's icon, then the folders down to it; [label] says whether it is source or target. */
@Composable
private fun PlaceRow(model: FileBrowserModel, path: String, label: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            locationIcon(model.locationKind(path)),
            contentDescription = label,
            modifier = Modifier.size(16.dp),
            tint = LocalDesignColors.current.onPillVariant,
        )
        MarqueeText(
            model.placeTrail(path),
            Modifier.weight(1f).padding(start = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignColors.current.onPillVariant,
        )
    }
}

@Composable
private fun RowScope.CardKey(icon: ImageVector, label: String, onClick: () -> Unit, color: Color = Color.Unspecified) {
    val tint = if (color == Color.Unspecified) LocalContentColor.current else color
    Row(
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint)
        Text(label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
    }
}

/**
 * The speed over the work done, as on Windows: the area fills from the left as the work goes on, its height the speed
 * at that point; the rest of the strip is what is still to come. Without a known total it shows the samples over time.
 */
@Composable
private fun SpeedChart(speed: TransferSpeed, fraction: Float?, fill: Color, modifier: Modifier) {
    val track = fill.copy(alpha = TRACK_ALPHA)
    val description = stringResource(R.string.transfer_chart)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier.background(track)) {
        Canvas(Modifier.fillMaxWidth().fillMaxHeight().semantics { contentDescription = description }) {
            scale(scaleX = if (isRtl) -1f else 1f, scaleY = 1f) {
                val path = speed.chartPath(fraction, size.width, size.height)
                when {
                    path != null -> drawPath(path.asComposePath(), fill)
                    // nothing measured yet: filled as the bar was
                    fraction != null -> drawRect(fill, size = Size(size.width * fraction, size.height))
                }
            }
        }
    }
}

private const val CHART_HEIGHT = 64

/** How much of the fill color the part of the chart still to come shows. */
private const val TRACK_ALPHA = 0.18f
private const val DIVIDER_ALPHA = 0.12f
