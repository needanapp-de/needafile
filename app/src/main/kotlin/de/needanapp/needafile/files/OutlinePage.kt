package de.needanapp.needafile.files

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.needanapp.design.components.FastScrollbar
import de.needanapp.design.components.RefreshBox
import de.needanapp.design.components.SignalCircularProgressIndicator
import de.needanapp.design.components.SignalLinearProgressIndicator
import de.needanapp.needafile.R
import de.needanapp.needafile.base.BaseActivity
import de.needanapp.needafile.core.FileEntry
import de.needanapp.needafile.core.Sorting
import de.needanapp.needafile.core.entryOrder
import de.needanapp.needafile.errors.describeError
import de.needanapp.needafile.settings.config
import kotlinx.coroutines.delay

/**
 * The open folder as a tree (on trial, see [BrowserLayout.OUTLINE]): a tap on a folder opens it in place, below its row;
 * a tap on a file shows its info card with the actions ([onShowInfo]), a second tap opens it. Size and date stand on the
 * right of every row, names wrap instead of being cut. A long press selects as in the other layouts.
 */
@Composable
fun OutlinePage(
    model: FileBrowserModel,
    contentPadding: PaddingValues,
    nestedScrollConnection: NestedScrollConnection,
    extraBottomSpace: Dp,
    infoPaths: Set<String>,
    infoCardHeight: Dp,
    onItemClick: (FileEntry) -> Unit,
    onItemLongClick: (FileEntry, List<FileEntry>) -> Unit,
    onShowInfo: (FileEntry) -> Unit,
) {
    val activity = LocalActivity.current as? BaseActivity ?: return
    val path = model.currentPath
    val tree = remember(path) { OutlineTree() }
    val top = contentPadding.calculateTopPadding()
    // the info card floats in place of the pill and the list leaves room for it, so even the last file can move above it
    val bottom = maxOf(contentPadding.calculateBottomPadding() + PillSpace + extraBottomSpace, infoCardHeight + CARD_GAP)

    // the folders opened in place are read anew whenever the folder itself is, e.g. after a copy or a rename
    LaunchedEffect(tree, model.items) {
        tree.expanded.keys.toList().forEach { tree.load(activity, it) }
    }
    // there are no cards to open here, so a single selected entry shows the selection card
    DisposableEffect(model) {
        model.openCardOutOfView = true
        onDispose { model.openCardOutOfView = false }
    }

    val items = if (model.itemsPath == path) model.items else emptyList()
    val gone = model.deletionMarks?.gone.orEmpty()
    val rows = tree.rows(items, entryOrder(model.sorting), gone)
    val listState = remember(path) { LazyListState() }

    // a long press selects, with others selected everything in between; dragging on selects up to the finger
    val drag = remember { DragSelection() }
    val order = remember(rows) { rows.filterIsInstance<OutlineRow.Entry>().map { it.entry } }
    val onLongClick: (FileEntry) -> Unit = { item ->
        onItemLongClick(item, order)
        drag.begin(item, model.selection)
    }
    val coveredBelow = maxOf(contentPadding.calculateBottomPadding() + PillArea + extraBottomSpace, infoCardHeight)

    // the file whose info card shows moves up right above the card when the card covers it, again as the card grows
    val focusPath = infoPaths.singleOrNull()
    val density = LocalDensity.current
    LaunchedEffect(listState, focusPath, infoCardHeight) {
        if (focusPath == null || infoCardHeight <= 0.dp) return@LaunchedEffect
        delay(CARD_SETTLE_MILLIS)
        val layout = listState.layoutInfo
        val row = layout.visibleItemsInfo.firstOrNull { it.key == focusPath } ?: return@LaunchedEffect
        val overshoot = row.offset + row.size - (layout.viewportEndOffset - with(density) { (infoCardHeight + CARD_GAP).roundToPx() })
        if (overshoot > 0) listState.animateScrollBy(overshoot.toFloat())
    }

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
                        .dragSelection(drag, model::setSelection, order, listState, listState::keyAt, top, coveredBelow)
                        .nestedScroll(nestedScrollConnection),
                ) {
                    topAnchor()
                    model.lockedVault?.let { location ->
                        item(key = "vault_banner") { LockedVaultBanner(onUnlock = { model.requestVaultUnlock(location) }) }
                    }
                    if (rows.isNotEmpty()) {
                        item(key = "header") {
                            OutlineHeader(model.sorting, canCollapse = tree.expanded.isNotEmpty(), onSort = model::sortBy, onCollapseAll = tree::collapseAll)
                        }
                    }
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            is OutlineRow.Entry -> {
                                val item = row.entry
                                OutlineEntryRow(
                                    row = row,
                                    selected = item.path in model.selection,
                                    focused = item.path in infoPaths,
                                    isDeleting = model.deletionMarks?.markOf(item.path) != null,
                                    onClick = {
                                        when {
                                            model.isSelecting -> onItemClick(item)
                                            item.isDirectory -> tree.toggle(activity, item.path)
                                            // the second tap on a file whose info shows opens it
                                            item.path in infoPaths -> onItemClick(item)
                                            else -> onShowInfo(item)
                                        }
                                    },
                                    onLongClick = { onLongClick(item) },
                                    onIconClick = { model.toggleSelection(item) },
                                    onEnter = { model.open(item.path) },
                                )
                            }

                            is OutlineRow.Note -> OutlineNoteRow(row)
                        }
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

/** What the tree has opened in place and read so far; belongs to one folder and is left with it. */
private class OutlineTree {
    /** The folders opened in place, by path. */
    val expanded = mutableStateMapOf<String, Boolean>()
    private val children = mutableStateMapOf<String, List<FileEntry>>()
    private val errors = mutableStateMapOf<String, String>()
    private val generations = HashMap<String, Int>()

    fun toggle(activity: BaseActivity, path: String) {
        if (path in expanded) {
            // the folders opened inside close with it
            expanded.keys.removeAll { it == path || it.startsWith("$path/") }
        } else {
            expanded[path] = true
            load(activity, path)
        }
    }

    fun collapseAll() = expanded.clear()

    fun load(activity: BaseActivity, path: String) {
        val generation = (generations[path] ?: 0) + 1
        generations[path] = generation
        val isCurrent = { generations[path] == generation }
        FileLoader(activity).load(
            path = path,
            showHidden = activity.config.showHidden,
            wantedMimeTypes = listOf(""),
            withChildCounts = !path.isVirtualPath(),
            onLoaded = { loaded ->
                if (isCurrent()) {
                    children[path] = loaded
                    errors.remove(path)
                }
            },
            onChildCounts = { counts ->
                if (isCurrent()) children[path] = children[path].orEmpty().map { entry -> counts[entry.path]?.let { entry.copy(children = it) } ?: entry }
            },
            onError = { error -> if (isCurrent()) errors[path] = activity.describeError(error) },
        )
    }

    /** The rows to show: [top] in [order], each opened folder followed by its content one step further in. */
    fun rows(top: List<FileEntry>, order: Comparator<FileEntry>, gone: Set<String>): List<OutlineRow> {
        val rows = ArrayList<OutlineRow>()
        fun walk(entries: List<FileEntry>, depth: Int) {
            entries.filterNot { it.path in gone }.sortedWith(order).forEach { entry ->
                val isOpen = entry.isDirectory && entry.path in expanded
                rows.add(OutlineRow.Entry(entry, depth, isOpen))
                if (isOpen) {
                    val inside = children[entry.path]
                    val error = errors[entry.path]
                    when {
                        error != null -> rows.add(OutlineRow.Note(entry.path, depth + 1, NoteKind.ERROR, error))
                        inside == null -> rows.add(OutlineRow.Note(entry.path, depth + 1, NoteKind.LOADING))
                        inside.isEmpty() -> rows.add(OutlineRow.Note(entry.path, depth + 1, NoteKind.EMPTY))
                        else -> walk(inside, depth + 1)
                    }
                }
            }
        }
        walk(top, 0)
        return rows
    }
}

private sealed interface OutlineRow {
    val key: String

    class Entry(val entry: FileEntry, val depth: Int, val isOpen: Boolean) : OutlineRow {
        override val key get() = entry.path
    }

    /** In place of an opened folder's content while it loads, when it is empty or could not be read. */
    class Note(val parent: String, val depth: Int, val kind: NoteKind, val text: String? = null) : OutlineRow {
        override val key get() = "note:$parent"
    }
}

private enum class NoteKind { LOADING, EMPTY, ERROR }

/** Sorting by name on the left, by size and date on the right where those stand; then closing every opened folder. */
@Composable
private fun OutlineHeader(sorting: Int, canCollapse: Boolean, onSort: (Int) -> Unit, onCollapseAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp + CHEVRON + 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SortTitle(R.string.name, Sorting.BY_NAME, sorting, onSort, Modifier.weight(1f))
        SortTitle(R.string.size, Sorting.BY_SIZE, sorting, onSort, alignEnd = true)
        Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        SortTitle(R.string.sort_date, Sorting.BY_DATE, sorting, onSort, alignEnd = true)
        IconButton(onClick = onCollapseAll, enabled = canCollapse) {
            Icon(Icons.Outlined.UnfoldLess, contentDescription = stringResource(R.string.outline_collapse_all))
        }
    }
}

/**
 * A file or folder of the tree: guide lines for its depth, the arrow of a folder, its symbol (tap selects), the whole
 * name and on the right size (number of entries for folders) over the date. An opened folder offers to go into it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OutlineEntryRow(
    row: OutlineRow.Entry,
    selected: Boolean,
    focused: Boolean,
    isDeleting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onIconClick: () -> Unit,
    onEnter: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val item = row.entry
    val depth = row.depth.coerceAtMost(MAX_INDENT_STEPS)
    val guideColor = colors.outlineVariant
    val focusColor = colors.primary
    val columns = remember(item) { detailColumns(context, item, isWide = false) }
    val arrowTurn by animateFloatAsState(if (row.isOpen) 90f else 0f, label = "arrow")
    val background = when {
        selected -> colors.secondaryContainer
        focused -> colors.primary.copy(alpha = FOCUS_ALPHA)
        else -> Color.Transparent
    }
    val textColor = if (selected) colors.onSecondaryContainer else colors.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (isDeleting) DELETING_ALPHA else 1f)
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .combinedClickable(
                enabled = !isDeleting,
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .drawBehind {
                // one guide line per level, down the middle of the arrows above
                val stroke = 1.dp.toPx()
                for (level in 0 until depth) {
                    val x = (ROW_START + INDENT * level + CHEVRON / 2).toPx()
                    drawLine(guideColor, Offset(x, 0f), Offset(x, size.height), stroke)
                }
                // the file whose info shows gets a bar on its left as well
                if (focused && !selected) {
                    val inset = FOCUS_BAR_INSET.toPx()
                    val width = FOCUS_BAR_WIDTH.toPx()
                    drawRoundRect(focusColor, Offset(0f, inset), Size(width, size.height - 2 * inset), CornerRadius(width / 2))
                }
            }
            .heightIn(min = 48.dp)
            .padding(start = ROW_START + INDENT * depth, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(CHEVRON), contentAlignment = Alignment.Center) {
            if (item.isDirectory) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.rotate(arrowTurn),
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        val iconShape = RoundedCornerShape(6.dp)
        val iconModifier = Modifier
            .clip(iconShape)
            .clickable(enabled = !isDeleting, onClickLabel = stringResource(R.string.select_item), onClick = onIconClick)
        when {
            selected || !item.isDirectory -> FileIcon(item, selected, ICON, iconShape, iconModifier, tint = typeTint(item.name))
            else -> Box(iconModifier.size(ICON), contentAlignment = Alignment.Center) {
                Icon(if (row.isOpen) Icons.Outlined.FolderOpen else Icons.Outlined.Folder, contentDescription = null, tint = folderColor())
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            breakableName(item.name),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(hyphens = Hyphens.None),
            fontWeight = if (item.isDirectory) FontWeight.Medium else FontWeight.Normal,
            color = textColor,
        )
        Spacer(Modifier.width(8.dp))
        val detailColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
        Column(horizontalAlignment = Alignment.End) {
            if (columns.size.isNotEmpty()) Text(columns.size, style = MaterialTheme.typography.labelMedium, color = textColor, maxLines = 1)
            if (columns.date.isNotEmpty()) Text(columns.date, style = MaterialTheme.typography.labelSmall, color = detailColor, maxLines = 1)
        }
        if (row.isOpen) {
            IconButton(onClick = onEnter) {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = stringResource(R.string.outline_enter_folder), tint = colors.primary)
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
    }
}

/** Below an opened folder: its content is being read, it is empty or could not be read. */
@Composable
private fun OutlineNoteRow(row: OutlineRow.Note) {
    val colors = MaterialTheme.colorScheme
    val depth = row.depth.coerceAtMost(MAX_INDENT_STEPS)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .drawBehind {
                val stroke = 1.dp.toPx()
                for (level in 0 until depth) {
                    val x = (ROW_START + INDENT * level + CHEVRON / 2).toPx()
                    drawLine(colors.outlineVariant, Offset(x, 0f), Offset(x, size.height), stroke)
                }
            }
            .heightIn(min = 40.dp)
            .padding(start = ROW_START + INDENT * depth + CHEVRON + 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (row.kind) {
            NoteKind.LOADING -> {
                SignalCircularProgressIndicator(Modifier.size(18.dp))
                Text(stringResource(R.string.outline_loading), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }

            NoteKind.EMPTY -> Text(stringResource(R.string.folder_empty), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            NoteKind.ERROR -> Text(row.text.orEmpty(), style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
    }
}

private val ROW_START = 4.dp
private val CHEVRON = 24.dp
private val INDENT = 20.dp
private val ICON = 28.dp

/** Deeper levels stop moving in, so the names keep their room. */
private const val MAX_INDENT_STEPS = 6
private const val FOCUS_ALPHA = 0.12f
private val FOCUS_BAR_WIDTH = 4.dp
private val FOCUS_BAR_INSET = 10.dp

/** Between the info card and the file above it. */
private val CARD_GAP = 8.dp

/** The info card has slid in and measured itself by then. */
private const val CARD_SETTLE_MILLIS = 150L
