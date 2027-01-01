package de.needanapp.needafile.files

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.needanapp.design.components.FastScrollbar
import de.needanapp.design.components.SignalCircularProgressIndicator
import de.needanapp.needafile.R
import de.needanapp.needafile.archive.archiveRootPath
import de.needanapp.needafile.archive.isArchiveFile
import de.needanapp.needafile.archive.isArchivePath
import de.needanapp.needafile.base.BaseActivity
import de.needanapp.needafile.core.FileEntry
import de.needanapp.needafile.core.Sorting
import de.needanapp.needafile.core.entryOrder
import de.needanapp.needafile.core.formatSize
import de.needanapp.needafile.errors.describeError
import de.needanapp.needafile.remote.NeedsTrustDecision
import de.needanapp.needafile.remote.findTrustDecision
import de.needanapp.needafile.settings.config
import de.needanapp.needafile.vault.isVaultPath

/**
 * Two folders above each other, side by side when the screen is wider than high (on trial, see [BrowserLayout.DUAL]):
 * the upper one is the open tab, the lower one a folder of its own. The pane touched last is the active one; what is
 * marked in it is copied or moved into the other one, renamed, packed or deleted with the bars between and below.
 * Side by side the screen is low, so the panes take its whole height: copying, moving and swapping stand in a narrow
 * column between them, the other functions to the left and right of the pill, the counts in the panes' heads. With
 * [headerHidden] the screen's header has made way too and the search moves into the left pane's head ([onSearch]).
 */
@Composable
fun DualPanePage(
    model: FileBrowserModel,
    operations: FileOperations,
    contentPadding: PaddingValues,
    extraBottomSpace: Dp,
    headerHidden: Boolean,
    onSearch: () -> Unit,
    onOpenItem: (FileEntry) -> Unit,
    onOpenFile: (FileEntry, List<FileEntry>) -> Unit,
    onShowInfo: (List<FileEntry>) -> Unit,
    show: (FileDialog) -> Unit,
) {
    val activity = LocalActivity.current as? BaseActivity ?: return
    val lower = remember(activity) { PaneState(activity, activity.config.secondPanePath) }
    val upperMarks = remember { mutableStateMapOf<String, FileEntry>() }
    var active by rememberSaveable { mutableIntStateOf(0) }

    val upperPath = model.currentPath
    val upperItems = if (model.itemsPath == upperPath) model.items else emptyList()
    LaunchedEffect(upperPath) { upperMarks.clear() }
    LaunchedEffect(upperItems) { upperMarks.keys.retainAll(upperItems.mapTo(HashSet()) { it.path }) }
    // the lower folder is read anew with the upper one, which every change and every finished copy reloads
    LaunchedEffect(model.items, model.transferRunning) {
        if (!model.transferRunning) lower.load { model.trustPrompt = it }
    }

    val marks = if (active == 0) upperMarks else lower.marks
    val activePath = if (active == 0) upperPath else lower.path
    val otherPath = if (active == 0) lower.path else upperPath
    val activeItems = if (active == 0) upperItems else lower.items
    val marked = activeItems.filter { it.path in marks }
    val available = if (marked.isEmpty()) emptyList() else operations.availableActions(marked)

    BackHandler(enabled = marks.isNotEmpty()) { marks.clear() }
    val lowerUp = model.upFrom(lower.path)
    BackHandler(enabled = marks.isEmpty() && active == 1 && lowerUp != null) { lowerUp?.let(lower::open) }

    fun pickPlace(pane: Int) {
        val start = if (pane == 0) upperPath else lower.path
        show(FileDialog.PickFolder(FolderPick(R.string.dual_pick_place, R.string.dual_open_here, start, allowServers = true) { folder ->
            if (pane == 0) model.open(folder) else lower.open(folder)
        }))
    }

    fun transfer(isCopy: Boolean) {
        operations.copyMoveInto(marked, otherPath, isCopy)
        marks.clear()
    }

    fun swap() {
        val upper = upperPath
        upperMarks.clear()
        model.open(lower.path)
        lower.open(upper)
    }

    // without the header only the status bar stays above the panes
    val top = if (headerHidden) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else contentPadding.calculateTopPadding()
    // the pill floats this far above the bottom
    val pillBottom = contentPadding.calculateBottomPadding() + PILL_GAP
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideBySide = maxWidth > maxHeight
        // beside the pill, if there is room: with labels, as symbols only, or else below the panes as when above each other
        val besidePill = (maxWidth - PILL_WIDTH) / 2 - SIDE_MARGIN
        val sideButton = ((besidePill - SIDE_GAP * (SIDE_LEFT - 1)) / SIDE_LEFT).coerceAtMost(SIDE_BUTTON_MAX)
        val sideButtons = sideButton.takeIf { sideBySide && it >= SIDE_ICON_BUTTON }
        val bottom = if (sideButtons != null) pillBottom + PILL_HEIGHT + 8.dp + extraBottomSpace else contentPadding.calculateBottomPadding() + PillSpace + extraBottomSpace
        val upperWeight by animateFloatAsState(if (active == 0) ACTIVE_WEIGHT else 1f, label = "upper")
        val lowerWeight by animateFloatAsState(if (active == 1) ACTIVE_WEIGHT else 1f, label = "lower")

        @Composable
        fun UpperPane(modifier: Modifier) = Pane(
            model = model,
            path = upperPath,
            entries = upperItems,
            sorting = model.sorting,
            marks = upperMarks,
            isActive = active == 0,
            isLoading = model.isLoading,
            onActivate = { active = 0 },
            onOpen = onOpenItem,
            onUp = { model.goUp() },
            onSort = model::sortBy,
            onPickPlace = { pickPlace(0) },
            empty = { UpperStatus(model) },
            compact = sideBySide,
            onSearch = onSearch.takeIf { headerHidden },
            modifier = modifier,
        )

        @Composable
        fun LowerPane(modifier: Modifier) = Pane(
            model = model,
            path = lower.path,
            entries = if (lower.itemsPath == lower.path) lower.items else emptyList(),
            sorting = lower.sorting,
            marks = lower.marks,
            isActive = active == 1,
            isLoading = lower.isLoading,
            onActivate = { active = 1 },
            onOpen = { item ->
                when {
                    item.isDirectory -> lower.open(item.path)
                    item.path.isArchiveFile() -> lower.open(archiveRootPath(item.path))
                    else -> onOpenFile(item, lower.items)
                }
            },
            onUp = { lowerUp?.let(lower::open) },
            onSort = lower::sortBy,
            onPickPlace = { pickPlace(1) },
            empty = { LowerStatus(lower) },
            compact = sideBySide,
            onSearch = null,
            modifier = modifier,
        )

        val canMove = marked.isNotEmpty() && FileAction.CUT in available
        val functions = listOf(
            PaneFunction(Icons.Outlined.CreateNewFolder, R.string.dual_new_folder, enabled = !activePath.isArchivePath()) {
                show(FileDialog.NewItem(isFolder = true, parentPath = activePath))
            },
            PaneFunction(Icons.Outlined.DriveFileRenameOutline, R.string.rename, enabled = FileAction.RENAME in available) {
                operations.perform(FileAction.RENAME, marked)
            },
            PaneFunction(Icons.Outlined.Inventory2, R.string.dual_pack, enabled = FileAction.COMPRESS in available) {
                operations.perform(FileAction.COMPRESS, marked)
            },
            PaneFunction(Icons.Outlined.Delete, R.string.delete, enabled = FileAction.DELETE in available, isDestructive = true) {
                operations.perform(FileAction.DELETE, marked)
            },
            PaneFunction(Icons.Outlined.MoreHoriz, R.string.more_actions, enabled = marked.isNotEmpty()) { onShowInfo(marked) },
        )
        Column(Modifier.fillMaxSize().padding(top = top + 4.dp, bottom = bottom)) {
            if (sideBySide) {
                Row(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    UpperPane(Modifier.weight(upperWeight))
                    TransferColumn(marked.isNotEmpty(), canMove, towards = if (active == 0) Icons.AutoMirrored.Filled.ArrowForward else Icons.AutoMirrored.Filled.ArrowBack, onCopy = { transfer(isCopy = true) }, onMove = { transfer(isCopy = false) }, onSwap = ::swap)
                    LowerPane(Modifier.weight(lowerWeight))
                }
            } else {
                UpperPane(Modifier.weight(upperWeight).padding(horizontal = 8.dp))
                TransferBar(marked.isNotEmpty(), canMove, towards = if (active == 0) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward, onCopy = { transfer(isCopy = true) }, onMove = { transfer(isCopy = false) }, onSwap = ::swap)
                LowerPane(Modifier.weight(lowerWeight).padding(horizontal = 8.dp))
            }
            if (sideButtons == null) {
                FunctionBar { functions.forEach { FunctionButton(it) } }
            }
        }
        if (sideButtons != null) {
            // new, rename and pack to the left of the pill, delete and more to its right, on its height
            Row(Modifier.align(Alignment.BottomStart).padding(start = SIDE_MARGIN, bottom = pillBottom), horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
                functions.take(SIDE_LEFT).forEach { SideFunctionButton(it, sideButtons) }
            }
            Row(Modifier.align(Alignment.BottomEnd).padding(end = SIDE_MARGIN, bottom = pillBottom), horizontalArrangement = Arrangement.spacedBy(SIDE_GAP)) {
                functions.drop(SIDE_LEFT).forEach { SideFunctionButton(it, sideButtons) }
            }
        }
    }
}

/** One of the functions for what is marked in the active pane. */
private class PaneFunction(val icon: ImageVector, @StringRes val label: Int, val enabled: Boolean, val isDestructive: Boolean = false, val onClick: () -> Unit)

/**
 * The lower pane's folder: read the way the browser reads its own, sorted by the folder's sorting, with its marked
 * entries. The folder is remembered for the next start, unless it lies in a vault, whose names stay out of the settings.
 */
private class PaneState(private val activity: BaseActivity, start: String) {
    var path by mutableStateOf(start)
        private set
    var items by mutableStateOf<List<FileEntry>>(emptyList())
        private set
    var itemsPath by mutableStateOf<String?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var sorting by mutableIntStateOf(activity.config.getFolderSorting(start))
        private set
    val marks = mutableStateMapOf<String, FileEntry>()
    private var generation = 0

    fun open(newPath: String) {
        val clean = newPath.trimEnd('/').ifEmpty { "/" }
        if (clean != path) marks.clear()
        path = clean
        if (!clean.isVaultPath()) activity.config.secondPanePath = clean
        load()
    }

    fun load(onTrustNeeded: (NeedsTrustDecision) -> Unit = {}) {
        val folder = path
        val current = ++generation
        isLoading = true
        error = null
        sorting = activity.config.getFolderSorting(folder)
        FileLoader(activity).load(
            path = folder,
            showHidden = activity.config.showHidden,
            wantedMimeTypes = listOf(""),
            withChildCounts = !folder.isVirtualPath(),
            onLoaded = { loaded ->
                if (current == generation) {
                    items = loaded.sortedWith(entryOrder(sorting))
                    itemsPath = folder
                    isLoading = false
                    marks.keys.retainAll(items.mapTo(HashSet()) { it.path })
                }
            },
            onChildCounts = { counts ->
                if (current == generation) items = items.map { item -> counts[item.path]?.let { item.copy(children = it) } ?: item }
            },
            onError = { failure ->
                if (current == generation) {
                    isLoading = false
                    val trust = failure.findTrustDecision()
                    if (trust != null) onTrustNeeded(trust) else error = activity.describeError(failure)
                }
            },
        )
    }

    /** As the browser's column titles do: by another key, or the other way round by the same. */
    fun sortBy(kind: Int) {
        val config = activity.config
        val newSorting = if (sorting and kind != 0) sorting xor Sorting.DESCENDING else kind or (sorting and Sorting.NUMBERS_BY_VALUE)
        if (config.hasCustomSorting(path)) config.saveCustomSorting(path, newSorting) else config.sorting = newSorting
        sorting = newSorting
        items = items.sortedWith(entryOrder(newSorting))
    }
}

/**
 * One of the two panes: where it is with its free space and a button to pick another place, the column titles, the
 * entries (the parent folder first) and below them how many there are or are marked. Touching it makes it the active
 * one, outlined in the accent color.
 */
@Composable
private fun Pane(
    model: FileBrowserModel,
    path: String,
    entries: List<FileEntry>,
    sorting: Int,
    marks: SnapshotStateMap<String, FileEntry>,
    isActive: Boolean,
    isLoading: Boolean,
    onActivate: () -> Unit,
    onOpen: (FileEntry) -> Unit,
    onUp: () -> Unit,
    onSort: (Int) -> Unit,
    onPickPlace: () -> Unit,
    empty: @Composable () -> Unit,
    compact: Boolean,
    onSearch: (() -> Unit)?,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val activate by rememberUpdatedState(onActivate)
    val gone = model.deletionMarks?.gone.orEmpty()
    val shown = if (gone.isEmpty()) entries else entries.filterNot { it.path in gone }
    val canGoUp = model.upFrom(path) != null
    Column(
        modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    activate()
                }
            }
            .border(if (isActive) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant), shape)
            .clip(shape)
            .background(colors.surfaceContainerLow),
    ) {
        // when the screen is low, the head says how many entries there are or are marked, in place of the line below
        val summary = if (compact) paneSummary(model, path, shown, marks) else placeSubtitle(model, path)
        PaneHeader(model, path, summary, onSearch, onPickPlace)
        BoxWithConstraints(Modifier.weight(1f)) {
            val isNarrow = maxWidth < NARROW_PANE
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp + BADGE_SPACE, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SortTitle(R.string.name, Sorting.BY_NAME, sorting, onSort, Modifier.weight(1f))
                    if (isNarrow) {
                        SortTitle(R.string.size, Sorting.BY_SIZE, sorting, onSort, alignEnd = true)
                        SortTitle(R.string.sort_date, Sorting.BY_DATE, sorting, onSort, alignEnd = true)
                    } else {
                        SortTitle(R.string.size, Sorting.BY_SIZE, sorting, onSort, Modifier.width(SIZE_COLUMN), alignEnd = true)
                        SortTitle(R.string.sort_date, Sorting.BY_DATE, sorting, onSort, Modifier.width(DATE_COLUMN), alignEnd = true)
                    }
                }
                val listState = remember(path) { LazyListState() }
                // the entry marked last: a long press on another one marks everything in between, dragging on marks more
                var anchor by remember(path) { mutableStateOf<String?>(null) }
                val drag = remember { DragSelection() }
                val mark: (FileEntry) -> Unit = { item ->
                    marks.toggle(item)
                    if (item.path in marks) anchor = item.path
                }
                Box(Modifier.weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().dragSelection(drag, marks::setTo, shown, listState, listState::keyAt, top = 0.dp, bottom = 0.dp),
                    ) {
                        topAnchor()
                        if (canGoUp) {
                            item(key = "up") { UpRow(onUp) }
                        }
                        items(shown, key = { it.path }) { item ->
                            PaneRow(
                                item = item,
                                marked = item.path in marks,
                                isNarrow = isNarrow,
                                isDeleting = model.deletionMarks?.markOf(item.path) != null,
                                onClick = { if (marks.isNotEmpty()) mark(item) else onOpen(item) },
                                onMark = { mark(item) },
                                onLongClick = {
                                    rangeTo(item, anchor, marks.keys, shown).forEach { marks[it.path] = it }
                                    anchor = item.path
                                    drag.begin(item, marks)
                                },
                            )
                        }
                        if (shown.isEmpty()) {
                            item(key = "empty") { if (isLoading) PaneLoading() else empty() }
                        }
                    }
                    FastScrollbar(listState, Modifier.matchParentSize())
                }
            }
        }
        if (!compact) PaneFooter(shown, marks)
    }
}

private fun SnapshotStateMap<String, FileEntry>.toggle(item: FileEntry) {
    if (remove(item.path) == null) put(item.path, item)
}

/** Marks [before] and [range], nothing else. */
private fun SnapshotStateMap<String, FileEntry>.setTo(before: Map<String, FileEntry>, range: List<FileEntry>) {
    val wanted = before + range.associateBy { it.path }
    keys.retainAll(wanted.keys)
    wanted.forEach { (path, item) -> if (path !in this) put(path, item) }
}

/** For the head of a pane on a low screen: how many entries are marked and their size, else the place and how many entries. */
@Composable
private fun paneSummary(model: FileBrowserModel, path: String, entries: List<FileEntry>, marks: SnapshotStateMap<String, FileEntry>): String? {
    val marked = entries.filter { it.path in marks }
    if (marked.isNotEmpty()) {
        return stringResource(R.string.dual_marked_summary, marked.size, entries.size, marked.sumOf { it.size.coerceAtLeast(0L) }.formatSize())
    }
    val place = placeSubtitle(model, path)
    val count = pluralStringResource(R.plurals.items, entries.size, entries.size)
    return if (place != null) stringResource(R.string.dual_pane_summary, place, count) else count
}

/** The place's symbol, the last folders of the path and below them [subtitle]; then the search if asked for, and the button to pick another place. */
@Composable
private fun PaneHeader(model: FileBrowserModel, path: String, subtitle: String?, onSearch: (() -> Unit)?, onPickPlace: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val crumbs = model.breadcrumbs(path).map { it.first }
    val shownCrumbs = if (crumbs.size > MAX_CRUMBS) listOf(ELLIPSIS) + crumbs.takeLast(MAX_CRUMBS - 1) else crumbs
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainer).padding(start = 12.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(locationIcon(model.locationKind(path)), contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                shownCrumbs.joinToString(PATH_SEPARATOR),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (onSearch != null) {
            IconButton(onClick = onSearch) {
                Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.dual_search))
            }
        }
        IconButton(onClick = onPickPlace) {
            Icon(Icons.Outlined.FolderOpen, contentDescription = stringResource(R.string.dual_pick_place))
        }
    }
}

/** The way up, as the first entry. */
@Composable
private fun UpRow(onUp: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onUp).heightIn(min = 44.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(BADGE_SPACE - 10.dp), contentAlignment = Alignment.CenterStart) {
            Icon(Icons.Filled.ArrowUpward, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp).size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.dual_parent_folder), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

/**
 * An entry of a pane: its badge (tap marks), the whole name and size and date in columns; on narrow panes size over
 * date. A marked entry is tinted; while something is marked, a tap marks or unmarks, otherwise it opens.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaneRow(item: FileEntry, marked: Boolean, isNarrow: Boolean, isDeleting: Boolean, onClick: () -> Unit, onMark: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val columns = remember(item) { detailColumns(context, item, isWide = false) }
    val textColor = if (marked) colors.onSecondaryContainer else colors.onSurface
    val detailColor = if (marked) colors.onSecondaryContainer else colors.onSurfaceVariant
    val markLabel = stringResource(R.string.select_item)
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (isDeleting) DELETING_ALPHA else 1f)
            .background(if (marked) colors.secondaryContainer else Color.Transparent)
            .combinedClickable(
                enabled = !isDeleting,
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .heightIn(min = 44.dp)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TypeBadge(
            item,
            marked,
            Modifier
                .clip(RoundedCornerShape(7.dp))
                .clickable(enabled = !isDeleting, onClickLabel = markLabel, onClick = onMark)
                .semantics { contentDescription = typeTag(item.name).ifEmpty { item.name } },
        )
        Spacer(Modifier.width(10.dp))
        Text(
            breakableName(item.name),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(hyphens = Hyphens.None),
            fontWeight = if (item.isDirectory) FontWeight.Medium else FontWeight.Normal,
            color = textColor,
        )
        if (isNarrow) {
            Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                if (columns.size.isNotEmpty()) Text(columns.size, style = MaterialTheme.typography.labelMedium, color = textColor, maxLines = 1)
                if (columns.date.isNotEmpty()) Text(columns.date, style = MaterialTheme.typography.labelSmall, color = detailColor, maxLines = 1)
            }
        } else {
            Text(columns.size, style = MaterialTheme.typography.labelMedium, color = textColor, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(SIZE_COLUMN))
            Text(columns.date, style = MaterialTheme.typography.labelSmall, color = detailColor, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(DATE_COLUMN))
        }
    }
}

/** How many entries the folder has and their size, or how many of them are marked and the size of those. */
@Composable
private fun PaneFooter(entries: List<FileEntry>, marks: SnapshotStateMap<String, FileEntry>) {
    val colors = MaterialTheme.colorScheme
    val marked = entries.filter { it.path in marks }
    val size = (if (marked.isEmpty()) entries else marked).sumOf { it.size.coerceAtLeast(0L) }.formatSize()
    val text = if (marked.isEmpty()) {
        stringResource(R.string.dual_pane_summary, pluralStringResource(R.plurals.items, entries.size, entries.size), size)
    } else {
        stringResource(R.string.dual_marked_summary, marked.size, entries.size, size)
    }
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = if (marked.isEmpty()) colors.onSurfaceVariant else colors.primary,
        maxLines = 1,
        modifier = Modifier.fillMaxWidth().background(colors.surfaceContainer).padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

@Composable
private fun PaneLoading() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { SignalCircularProgressIndicator(Modifier.size(28.dp)) }
}

/** The upper pane is empty: why, and what can be done, as compactly as the pane needs it. */
@Composable
private fun UpperStatus(model: FileBrowserModel) {
    val lockedVault = model.lockedVault
    when {
        lockedVault != null -> PaneNote(stringResource(R.string.vault_locked_banner), Icons.Outlined.Lock) {
            TextButton(onClick = { model.requestVaultUnlock(lockedVault) }) { Text(stringResource(R.string.vault_unlock)) }
        }

        model.isRestrictedFolder -> PaneNote(stringResource(R.string.folder_restricted_title), Icons.Outlined.Lock)
        model.loadError != null -> PaneNote(model.loadError.orEmpty(), null, isError = true) {
            TextButton(onClick = { model.refresh() }) { Text(stringResource(R.string.folder_try_again)) }
        }

        model.waitsForAnswer -> Unit
        else -> PaneNote(stringResource(R.string.folder_empty), null)
    }
}

@Composable
private fun LowerStatus(pane: PaneState) {
    val error = pane.error
    if (error != null) {
        PaneNote(error, null, isError = true) {
            TextButton(onClick = { pane.load() }) { Text(stringResource(R.string.folder_try_again)) }
        }
    } else {
        PaneNote(stringResource(R.string.folder_empty), null)
    }
}

@Composable
private fun PaneNote(text: String, icon: ImageVector?, isError: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (icon != null) Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodySmall, color = if (isError) colors.error else colors.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

/** Between the panes: copying and moving the marked entries towards the other pane, and swapping the two. */
@Composable
private fun TransferBar(hasMarks: Boolean, canMove: Boolean, towards: ImageVector, onCopy: () -> Unit, onMove: () -> Unit, onSwap: () -> Unit) {
    val padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(onClick = onCopy, enabled = hasMarks, contentPadding = padding, modifier = Modifier.weight(1f).heightIn(min = 40.dp)) {
            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.dual_copy), maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Icon(towards, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        OutlinedButton(onClick = onMove, enabled = canMove, contentPadding = padding, modifier = Modifier.weight(1f).heightIn(min = 40.dp)) {
            Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.dual_move), maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Icon(towards, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        FilledTonalIconButton(onClick = onSwap) {
            Icon(Icons.Outlined.SwapVert, contentDescription = stringResource(R.string.dual_swap))
        }
    }
}

/** Below the panes, above the pill: what can be done in the active pane. */
@Composable
private fun FunctionBar(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        content = content,
    )
}

@Composable
private fun RowScope.FunctionButton(function: PaneFunction) {
    val color = functionColor(function)
    Column(
        Modifier
            .weight(1f)
            .clickable(enabled = function.enabled, onClick = function.onClick)
            .heightIn(min = 52.dp)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(function.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Text(stringResource(function.label), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A function beside the pill, as high as the pill: with its name when [width] allows, else its symbol alone. */
@Composable
private fun SideFunctionButton(function: PaneFunction, width: Dp) {
    val color = functionColor(function)
    val label = stringResource(function.label)
    val withLabel = width >= SIDE_BUTTON
    Column(
        Modifier
            .size(width, PILL_HEIGHT)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(enabled = function.enabled, onClickLabel = label, onClick = function.onClick)
            .semantics { if (!withLabel) contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(function.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        if (withLabel) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp),
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
private fun functionColor(function: PaneFunction): Color {
    val colors = MaterialTheme.colorScheme
    return when {
        !function.enabled -> colors.onSurface.copy(alpha = DISABLED_ALPHA)
        function.isDestructive -> colors.error
        else -> colors.onSurface
    }
}

/**
 * Between panes side by side: copying and moving the marked entries towards the other pane, the arrow pointing there,
 * and swapping the two.
 */
@Composable
private fun TransferColumn(hasMarks: Boolean, canMove: Boolean, towards: ImageVector, onCopy: () -> Unit, onMove: () -> Unit, onSwap: () -> Unit) {
    val copy = stringResource(R.string.dual_copy)
    val move = stringResource(R.string.dual_move)
    Column(
        Modifier.fillMaxHeight().width(TRANSFER_COLUMN),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FilledTonalButton(
            onClick = onCopy,
            enabled = hasMarks,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(TRANSFER_COLUMN, 56.dp).semantics { contentDescription = copy },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(20.dp))
                Icon(towards, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
        OutlinedButton(
            onClick = onMove,
            enabled = canMove,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(TRANSFER_COLUMN, 56.dp).semantics { contentDescription = move },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null, modifier = Modifier.size(20.dp))
                Icon(towards, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
        FilledTonalIconButton(onClick = onSwap) {
            Icon(Icons.Outlined.SwapHoriz, contentDescription = stringResource(R.string.dual_swap))
        }
    }
}

/** The active pane takes this much more room than the other. */
private const val ACTIVE_WEIGHT = 1.55f
private const val DISABLED_ALPHA = 0.38f
private const val MAX_CRUMBS = 3
private const val ELLIPSIS = "…"
private const val PATH_SEPARATOR = " › "
private val NARROW_PANE = 420.dp
private val SIZE_COLUMN = 64.dp
private val DATE_COLUMN = 80.dp

/** Where the names start: the badge and the gap after it. */
private val BADGE_SPACE = 46.dp

/** The pill as the design package draws it: this high, this far above the navigation bar, about this wide. */
private val PILL_HEIGHT = 52.dp
private val PILL_GAP = 16.dp
private val PILL_WIDTH = 330.dp
private val SIDE_MARGIN = 12.dp
private val SIDE_GAP = 4.dp
/** From this width a button beside the pill shows its name too; it grows up to the maximum, as there is room. */
private val SIDE_BUTTON = 64.dp
private val SIDE_BUTTON_MAX = 80.dp
private val SIDE_ICON_BUTTON = 48.dp

/** New, rename and pack go to the left of the pill, the rest to its right. */
private const val SIDE_LEFT = 3
private val TRANSFER_COLUMN = 48.dp
