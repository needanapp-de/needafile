package de.needanapp.needafile.files

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.needanapp.design.components.FastScrollbar
import de.needanapp.design.components.RefreshBox
import de.needanapp.design.components.SelectionMark
import de.needanapp.design.components.SignalLinearProgressIndicator
import de.needanapp.design.theme.LocalDesignColors
import de.needanapp.needafile.R
import de.needanapp.needafile.core.FileEntry
import de.needanapp.needafile.core.Sorting
import de.needanapp.needafile.core.entryOrder
import de.needanapp.needafile.core.formatSize
import de.needanapp.needafile.core.timePattern
import java.util.Calendar
import java.util.Locale

/**
 * The open folder as a table (on trial, see [BrowserLayout.TABLE]): fixed columns for name, size and date, a tap on a
 * column title sorts by it. Every other row is lightly shaded, every file shows a sheet in the color of its kind with
 * its extension on a band. A tap opens, a long press or a tap on the symbol selects, dragging on selects more; below the rows how many folders and
 * files there are, their size and the free space.
 */
@Composable
fun TablePage(
    model: FileBrowserModel,
    contentPadding: PaddingValues,
    nestedScrollConnection: NestedScrollConnection,
    extraBottomSpace: Dp,
    onItemClick: (FileEntry) -> Unit,
    onItemLongClick: (FileEntry, List<FileEntry>) -> Unit,
) {
    val path = model.currentPath
    val top = contentPadding.calculateTopPadding()
    val bottom = contentPadding.calculateBottomPadding() + PillSpace + extraBottomSpace

    // there are no cards to open here, so a single selected entry shows the selection card
    DisposableEffect(model) {
        model.openCardOutOfView = true
        onDispose { model.openCardOutOfView = false }
    }

    val items = if (model.itemsPath == path) model.items else emptyList()
    val gone = model.deletionMarks?.gone.orEmpty()
    val rows = remember(items, gone, model.sorting) { items.filterNot { it.path in gone }.sortedWith(entryOrder(model.sorting)) }
    val listState = remember(path) { LazyListState() }
    val density = LocalDensity.current
    // the columns grow with the font size, so their numbers keep fitting
    val columns = with(density) { TableColumns(size = SIZE_COLUMN.toDp(), date = DATE_COLUMN.toDp()) }

    // a long press selects, with others selected everything in between; dragging on selects up to the finger
    val drag = remember { DragSelection() }
    val onLongClick: (FileEntry) -> Unit = { item ->
        onItemLongClick(item, rows)
        drag.begin(item, model.selection)
    }
    val coveredBelow = contentPadding.calculateBottomPadding() + PillArea + extraBottomSpace

    Box(Modifier.fillMaxSize()) {
        RefreshBox(
            isRefreshing = false,
            onRefresh = { model.refresh() },
            enabled = !model.isSelecting,
            indicatorTop = top,
            modifier = Modifier.fillMaxSize(),
        ) {
            val listPadding = PaddingValues(top = top, bottom = bottom)
            Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    contentPadding = listPadding,
                    modifier = Modifier
                        .fillMaxSize()
                        .dragSelection(drag, model::setSelection, rows, listState, listState::keyAt, top, coveredBelow)
                        .nestedScroll(nestedScrollConnection),
                ) {
                    topAnchor()
                    model.lockedVault?.let { location ->
                        item(key = "vault_banner") { LockedVaultBanner(onUnlock = { model.requestVaultUnlock(location) }) }
                    }
                    if (rows.isNotEmpty()) {
                        item(key = "header") { TableHeader(model.sorting, columns, onSort = model::sortBy) }
                    }
                    itemsIndexed(rows, key = { _, item -> item.path }) { index, item ->
                        TableRow(
                            item = item,
                            shaded = index % 2 == 1,
                            selected = item.path in model.selection,
                            isDeleting = model.deletionMarks?.markOf(item.path) != null,
                            columns = columns,
                            onClick = { onItemClick(item) },
                            onLongClick = { onLongClick(item) },
                            onIconClick = { model.toggleSelection(item) },
                        )
                    }
                    if (rows.isNotEmpty()) {
                        item(key = "summary") { TableSummary(model, rows) }
                    }
                    item(key = "footer") { StatusFooter(model, rows.isEmpty(), isSearching = false) }
                }
                FastScrollbar(listState, Modifier.matchParentSize(), listPadding)
            }
        }

        AnimatedVisibility(
            visible = model.isLoading && rows.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = top),
        ) {
            SignalLinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
        }
    }
}

private class TableColumns(val size: Dp, val date: Dp)

/** The column titles on a band: name on the left, size and date above their columns; a tap sorts. */
@Composable
private fun TableHeader(sorting: Int, columns: TableColumns, onSort: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = ROW_START - 4.dp, end = ROW_END - 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SortTitle(R.string.name, Sorting.BY_NAME, sorting, onSort, Modifier.weight(1f))
        SortTitle(R.string.size, Sorting.BY_SIZE, sorting, onSort, Modifier.width(columns.size + 8.dp), alignEnd = true)
        Spacer(Modifier.width(COLUMN_GAP - 8.dp))
        SortTitle(R.string.last_modified, Sorting.BY_DATE, sorting, onSort, Modifier.width(columns.date + 8.dp), alignEnd = true)
    }
}

/**
 * One file or folder: its symbol (a tap selects), the whole name, the size (the number of entries of a folder) and the
 * date over the time, the numbers right-aligned beneath each other.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TableRow(
    item: FileEntry,
    shaded: Boolean,
    selected: Boolean,
    isDeleting: Boolean,
    columns: TableColumns,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onIconClick: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val (day, time) = remember(item.modified) { dayAndTime(context, item.modified) }
    val size = remember(item) { describeItemShortTable(context, item) }
    val background = when {
        selected -> colors.secondaryContainer
        shaded -> colors.onSurface.copy(alpha = SHADE_ALPHA)
        else -> Color.Transparent
    }
    val textColor = if (selected) colors.onSecondaryContainer else colors.onSurface
    val detailColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (isDeleting) DELETING_ALPHA else 1f)
            .background(background)
            .combinedClickable(
                enabled = !isDeleting,
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .heightIn(min = 56.dp)
            .padding(start = ROW_START, end = ROW_END, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = !isDeleting, onClickLabel = stringResource(R.string.select_item), onClick = onIconClick)
                .size(ICON_SLOT),
            contentAlignment = Alignment.Center,
        ) {
            when {
                selected -> SelectionMark(Modifier.size(30.dp))
                item.isDirectory -> Icon(Icons.Filled.Folder, contentDescription = null, tint = folderColor(), modifier = Modifier.size(32.dp))
                else -> TableFileSymbol(item)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            breakableName(item.name),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(hyphens = Hyphens.None),
            fontWeight = if (item.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
        )
        Spacer(Modifier.width(COLUMN_GAP))
        Text(size, style = MaterialTheme.typography.labelMedium, color = textColor, textAlign = TextAlign.End, modifier = Modifier.width(columns.size))
        Spacer(Modifier.width(COLUMN_GAP))
        Column(Modifier.width(columns.date), horizontalAlignment = Alignment.End) {
            if (day.isNotEmpty()) Text(day, style = MaterialTheme.typography.labelMedium, color = textColor, maxLines = 1)
            if (time.isNotEmpty()) Text(time, style = MaterialTheme.typography.labelSmall, color = detailColor, maxLines = 1)
        }
    }
}

/** Size of files, the number of entries of folders (short, for the narrow column); nothing for server folders. */
private fun describeItemShortTable(context: Context, item: FileEntry): String = when {
    !item.isDirectory -> item.size.takeIf { it >= 0 }?.formatSize().orEmpty()
    item.path.isVirtualPath() -> ""
    else -> context.resources.getQuantityString(R.plurals.table_items, item.children, item.children)
}

/** The date in the format of the settings and the time below it; both empty when it isn't known. */
private fun dayAndTime(context: Context, modified: Long): Pair<String, String> {
    if (modified <= 0) return "" to ""
    val calendar = Calendar.getInstance(Locale.ENGLISH).apply { timeInMillis = modified }
    return columnDate(context, calendar) to DateFormat.format(context.timePattern(), calendar).toString()
}

/** The app's own icon for APK files on the phone, the sheet of the file's kind for everything else. */
@Composable
private fun TableFileSymbol(item: FileEntry) {
    val appIcon = rememberAppIcon(item, APP_ICON)
    if (appIcon != null) AppIconWithTag(appIcon, item.name, APP_ICON, Modifier.size(APP_ICON_BOX)) else FileSheet(item.name)
}

/**
 * A sheet of paper with a folded corner in the color of the file's kind: the kind's symbol on it and below its
 * extension on a band. Without an extension, the symbol alone fills the sheet.
 */
@Composable
private fun FileSheet(name: String) {
    // a calm color world draws the sheet in quiet grey and leaves the color to the band
    val quiet = LocalDesignColors.current.quietSymbols
    val tint = if (quiet) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = QUIET_SHEET_ALPHA) else typeTint(name)
    val band = shownTypeColor(name)
    val tag = remember(name) { typeTag(name) }
    val glyph = rememberVectorPainter(remember(name) { typeIcon(name) })
    val bandText = if (band.luminance() > BAND_TEXT_SWITCH) Color.Black else Color.White
    Box(Modifier.size(SHEET_WIDTH, SHEET_HEIGHT)) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = 1.5.dp.toPx()
            val fold = 8.dp.toPx()
            val corner = 2.5.dp.toPx()
            val half = stroke / 2
            val right = size.width - half
            val bottom = size.height - half
            val sheet = Path().apply {
                moveTo(half + corner, half)
                lineTo(right - fold, half)
                lineTo(right, half + fold)
                lineTo(right, bottom - corner)
                quadraticTo(right, bottom, right - corner, bottom)
                lineTo(half + corner, bottom)
                quadraticTo(half, bottom, half, bottom - corner)
                lineTo(half, half + corner)
                quadraticTo(half, half, half + corner, half)
                close()
            }
            drawPath(sheet, tint.copy(alpha = SHEET_FILL_ALPHA))
            drawPath(sheet, tint, style = Stroke(stroke))
            val flap = Path().apply {
                moveTo(right - fold, half)
                lineTo(right - fold, half + fold)
                lineTo(right, half + fold)
                close()
            }
            drawPath(flap, tint.copy(alpha = FLAP_ALPHA))
            drawPath(flap, tint, style = Stroke(stroke))
            val glyphSize = (if (tag.isEmpty()) 16.dp else 12.dp).toPx()
            val glyphTop = if (tag.isEmpty()) (size.height - glyphSize) / 2 + 2.dp.toPx() else 5.dp.toPx()
            translate(left = (size.width - glyphSize) / 2 - 1.dp.toPx(), top = glyphTop) {
                with(glyph) { draw(Size(glyphSize, glyphSize), colorFilter = ColorFilter.tint(tint)) }
            }
            if (tag.isNotEmpty()) {
                val bandHeight = BAND_HEIGHT.toPx()
                drawRoundRect(
                    band,
                    topLeft = Offset(0f, size.height - bandHeight - 2.dp.toPx()),
                    size = Size(size.width, bandHeight),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
        if (tag.isNotEmpty()) {
            // part of the symbol, so it keeps its size at any font size
            val letters = with(LocalDensity.current) { (if (tag.length > 3) 7.dp else 8.dp).toSp() }
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).size(SHEET_WIDTH, BAND_HEIGHT),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    tag,
                    color = bandText,
                    fontSize = letters,
                    lineHeight = letters,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Below the rows, as in a status bar: how many folders and files, the size of the files and the free space with a
 * bar; while entries are selected, how many of them and their size.
 */
@Composable
private fun TableSummary(model: FileBrowserModel, rows: List<FileEntry>) {
    val colors = MaterialTheme.colorScheme
    val selected = rows.filter { it.path in model.selection }
    val folders = rows.count { it.isDirectory }
    val files = rows.size - folders
    val text = if (selected.isNotEmpty()) {
        stringResource(R.string.dual_marked_summary, selected.size, rows.size, selected.sumOf { it.size.coerceAtLeast(0L) }.formatSize())
    } else {
        listOfNotNull(
            pluralStringResource(R.plurals.count_folders, folders, folders).takeIf { folders > 0 },
            pluralStringResource(R.plurals.count_files, files, files).takeIf { files > 0 },
            rows.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }.formatSize().takeIf { files > 0 },
        ).joinToString(SUMMARY_SEPARATOR)
    }
    val path = model.currentPath
    val space = when (model.locationKind(path)) {
        LocationKind.PHONE, LocationKind.SD_CARD -> rememberStorageSpace(model.locationRoot(path), model.transferRunning)
        else -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surfaceContainer)
            .padding(horizontal = ROW_START, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected.isEmpty()) colors.onSurfaceVariant else colors.primary,
            modifier = Modifier.weight(1f),
        )
        if (space != null) {
            Box(Modifier.width(SPACE_BAR).height(5.dp).clip(RoundedCornerShape(3.dp)).background(colors.outlineVariant)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(space.usedShare.coerceIn(0f, 1f)).background(colors.primary))
            }
            Text(stringResource(R.string.storage_free, space.free.formatSize()), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
}

private val ROW_START = 12.dp
private val ROW_END = 14.dp
private val ICON_SLOT = 40.dp
private val COLUMN_GAP = 10.dp
private val SHEET_WIDTH = 28.dp
private val APP_ICON = 30.dp
private val APP_ICON_BOX = 34.dp
private val SHEET_HEIGHT = 34.dp
private val BAND_HEIGHT = 11.dp
private val SPACE_BAR = 44.dp

/** In sp, so the columns grow with the font size. */
private val SIZE_COLUMN = 64.sp
private val DATE_COLUMN = 70.sp

private const val SHADE_ALPHA = 0.045f
private const val SHEET_FILL_ALPHA = 0.10f
private const val FLAP_ALPHA = 0.30f

/** Above this luminance black letters contrast more with a band than white ones. */
private const val BAND_TEXT_SWITCH = 0.179f
private const val QUIET_SHEET_ALPHA = 0.6f
private const val SUMMARY_SEPARATOR = " · "
