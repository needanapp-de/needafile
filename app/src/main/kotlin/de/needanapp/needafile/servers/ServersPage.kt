package de.needanapp.needafile.servers

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import de.needanapp.design.components.ActionTile
import de.needanapp.design.components.BottomPillSpacer
import de.needanapp.design.components.EmptyState
import de.needanapp.design.components.MarqueeText
import de.needanapp.design.components.SignalButton
import de.needanapp.design.components.TileCard
import de.needanapp.design.components.scrollbar
import de.needanapp.design.theme.LocalDesignColors
import de.needanapp.design.theme.LocalDesignShapes
import de.needanapp.design.theme.emphasizedSpec
import de.needanapp.needafile.R
import de.needanapp.needafile.core.toast
import de.needanapp.needafile.exchange.rememberNeedaloadImport
import de.needanapp.needafile.remote.RemoteServer
import de.needanapp.needafile.remote.RemoteServersStore
import de.needanapp.needafile.remote.SERVER_TYPE_FTP
import de.needanapp.needafile.remote.SERVER_TYPE_SMB
import de.needanapp.needafile.remote.SERVER_TYPE_WEBDAV
import de.needanapp.needafile.remote.ServerCategoriesStore
import de.needanapp.needafile.remote.ServerCategory
import de.needanapp.needafile.remote.UNSORTED_SERVERS
import de.needanapp.needafile.settings.config
import kotlin.math.roundToInt

/**
 * The saved server connections. Without categories as status cards: name, protocol and address, below them open and
 * edit; a tap on the card browses the server in the files page, the info button shows the server as a card floating in
 * place of the pill. With categories (see [ServerCategory]) each is a bar, of which one at a time is open with its
 * servers below it: a tap on a server shows its info card, its button opens it, a long press drags it onto another
 * category's bar. A long press on a bar runs [onCategoryOptions]. Below them, connections can be taken over from
 * needaload when it is installed; [onServersAdded] then shows the new ones. [onServersChanged] follows a server moved
 * into another category; the server with the id [shownServerId] is marked, its info card being open.
 */
@Composable
fun ServersPage(
    version: Int,
    contentPadding: PaddingValues,
    nestedScrollConnection: NestedScrollConnection,
    onOpen: (RemoteServer) -> Unit,
    onEdit: (RemoteServer) -> Unit,
    onInfo: (RemoteServer) -> Unit,
    onAdd: () -> Unit,
    onServersAdded: () -> Unit,
    onCategoryOptions: (ServerCategory) -> Unit,
    onServersChanged: () -> Unit,
    shownServerId: String? = null,
) {
    val context = LocalContext.current
    val servers = remember(version) { RemoteServersStore.getServers(context) }
    val categories = remember(version) { ServerCategoriesStore.getCategories(context) }
    val takeOverFromNeedaload = rememberNeedaloadImport(onImported = onServersAdded)
    val listState = rememberLazyListState()
    val needaloadItem: LazyListScope.() -> Unit = {
        takeOverFromNeedaload?.let { start ->
            item(key = NEEDALOAD_KEY) {
                TileCard(null, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    line({ m, shape ->
                        ActionTile(
                            stringResource(R.string.needaload_import),
                            start,
                            shape,
                            m,
                            Icons.Outlined.Download,
                            summary = stringResource(R.string.needaload_import_summary),
                            inline = true,
                        )
                    })
                }
            }
        }
    }

    if (categories.isEmpty()) {
        StatusCardList(servers, listState, contentPadding, nestedScrollConnection, onOpen, onEdit, onInfo, onAdd, needaloadItem)
        return
    }

    // the servers of a category that's gone count as without one
    val unsortedName = stringResource(R.string.server_category_none)
    val groups = remember(servers, categories, unsortedName) {
        val known = categories.map { it.id }.toSet()
        val unsorted = servers.filter { it.category !in known }
        categories.map { category -> CategoryGroup(category.id, category.name, servers.filter { it.category == category.id }, category) } +
            if (unsorted.isNotEmpty()) listOf(CategoryGroup(UNSORTED_SERVERS, unsortedName, unsorted, null)) else emptyList()
    }
    // one category open at a time, remembered
    var open by remember(version) { mutableStateOf(context.config.openServerCategory) }
    fun toggle(key: String) {
        open = if (open == key) "" else key
        context.config.openServerCategory = open
    }

    val drag = remember { ServerDrag() }
    val shapes = LocalDesignShapes.current
    val groupOfServer = remember(groups) { groups.flatMap { group -> group.servers.map { it.id to group.key } }.toMap() }
    var pageHeight by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().onSizeChanged { pageHeight = it.height }) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = Modifier
                .fillMaxSize()
                .scrollbar(listState, contentPadding)
                .nestedScroll(nestedScrollConnection)
                .serverDrag(
                    drag = drag,
                    state = listState,
                    groupAt = { key ->
                        when (val k = key as? String) {
                            null -> null
                            else -> when {
                                k.startsWith(BAND_KEY) -> k.removePrefix(BAND_KEY)
                                k.startsWith(EMPTY_KEY) -> k.removePrefix(EMPTY_KEY)
                                k.startsWith(SERVER_KEY) -> groupOfServer[k.removePrefix(SERVER_KEY)]
                                else -> null
                            }
                        }
                    },
                    top = contentPadding.calculateTopPadding(),
                    bottom = contentPadding.calculateBottomPadding(),
                    onDrop = { server, target ->
                        RemoteServersStore.setCategory(context, setOf(server.id), if (target == UNSORTED_SERVERS) "" else target)
                        groups.firstOrNull { it.key == target }?.let { context.toast(context.getString(R.string.server_category_moved, it.name)) }
                        onServersChanged()
                    },
                    onHeld = onInfo,
                ),
        ) {
            groups.forEachIndexed { index, group ->
                val isOpen = group.key == open
                item(key = BAND_KEY + group.key) {
                    CategoryBand(
                        group = group,
                        isOpen = isOpen,
                        isTarget = drag.server != null && drag.hasMoved && drag.target == group.key && drag.source != group.key,
                        onClick = { toggle(group.key) },
                        onLongClick = group.category?.let { category -> { onCategoryOptions(category) } },
                        modifier = Modifier
                            .animateItem()
                            .padding(start = 16.dp, end = 16.dp, top = if (index == 0) 4.dp else 8.dp),
                    )
                }
                if (isOpen) {
                    if (group.servers.isEmpty()) {
                        item(key = EMPTY_KEY + group.key) {
                            Text(
                                stringResource(R.string.server_category_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .animateItem()
                                    .padding(start = 16.dp, end = 16.dp, top = shapes.rowGap)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(shapes.inner, shapes.inner, shapes.group, shapes.group))
                                    .background(LocalDesignColors.current.card)
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        }
                    }
                    group.servers.forEachIndexed { position, server ->
                        val isLast = position == group.servers.lastIndex
                        item(key = SERVER_KEY + server.id) {
                            ServerRow(
                                server = server,
                                shape = RoundedCornerShape(shapes.inner, shapes.inner, if (isLast) shapes.group else shapes.inner, if (isLast) shapes.group else shapes.inner),
                                isLifted = drag.server?.id == server.id,
                                isShown = server.id == shownServerId,
                                onClick = { onInfo(server) },
                                // the long click itself vibrates
                                onLongClick = { if (!drag.begin(server, group.key)) onInfo(server) },
                                onOpen = { onOpen(server) },
                                modifier = Modifier
                                    .animateItem()
                                    .padding(start = 16.dp, end = 16.dp, top = shapes.rowGap),
                            )
                        }
                    }
                }
            }
            item(key = SPACE_KEY) { Spacer(Modifier.heightIn(min = 8.dp)) }
            needaloadItem()
            item(key = PILL_SPACE_KEY) { BottomPillSpacer() }
        }

        // the server being dragged floats just below the finger, so the bar under it stays in sight, saying where it goes
        drag.server?.takeIf { drag.hasMoved }?.let { server ->
            var height by remember { mutableIntStateOf(0) }
            val targetName = groups.firstOrNull { it.key == drag.target && it.key != drag.source }?.name
            DraggedServer(
                server = server,
                targetName = targetName,
                modifier = Modifier
                    .onSizeChanged { height = it.height }
                    .offset {
                        val below = drag.position.y + DRAG_GAP.toPx()
                        IntOffset(0, below.coerceAtMost((pageHeight - height).toFloat()).roundToInt())
                    }
                    .padding(horizontal = 28.dp),
            )
        }
    }
}

/** A category with its servers as shown; [key] is the category's id or [UNSORTED_SERVERS], [category] null there. */
internal class CategoryGroup(val key: String, val name: String, val servers: List<RemoteServer>, val category: ServerCategory?)

/**
 * The bar of a category: its name, and closed the protocols of its servers and their number. Open it is in the accent
 * and its servers hang below it; while a server is dragged over it ([isTarget]) it lights up to take it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryBand(group: CategoryGroup, isOpen: Boolean, isTarget: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val designColors = LocalDesignColors.current
    val shapes = LocalDesignShapes.current
    val container by animateColorAsState(if (isOpen || isTarget) designColors.signal else colors.primaryContainer, emphasizedSpec(), label = "band")
    val content by animateColorAsState(if (isOpen || isTarget) designColors.onSignal else colors.onPrimaryContainer, emphasizedSpec(), label = "bandContent")
    val turn by animateFloatAsState(if (isOpen) 180f else 0f, emphasizedSpec(), label = "bandArrow")
    val shape = if (isOpen) RoundedCornerShape(shapes.group, shapes.group, shapes.inner, shapes.inner) else RoundedCornerShape(shapes.group)
    val count = pluralStringResource(R.plurals.server_category_count, group.servers.size, group.servers.size)
    val state = stringResource(if (isOpen) R.string.server_category_collapse else R.string.server_category_expand)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(container)
            .combinedClickable(
                onClickLabel = state,
                onLongClickLabel = if (onLongClick != null) stringResource(R.string.server_category_options) else null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .heightIn(min = BAND_HEIGHT)
            .padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
            .semantics {
                heading()
                stateDescription = count
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            MarqueeText(
                group.name,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = content,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isOpen) {
                Spacer(Modifier.width(10.dp))
                Text(count, style = MaterialTheme.typography.bodyMedium, color = content.copy(alpha = OPEN_COUNT_ALPHA))
            }
        }
        if (isTarget) {
            Text(stringResource(R.string.server_category_drop_here), style = MaterialTheme.typography.labelLarge, color = content, modifier = Modifier.padding(horizontal = 8.dp))
        } else if (!isOpen) {
            group.servers.take(MAX_BAND_ICONS).forEach { server ->
                Icon(protocolIcon(server.type), contentDescription = null, tint = content.copy(alpha = BAND_ICON_ALPHA), modifier = Modifier.padding(start = 4.dp).size(16.dp))
            }
            Text(
                group.servers.size.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = content,
                modifier = Modifier.padding(start = 10.dp, end = 4.dp),
            )
        }
        Icon(Icons.Outlined.ExpandMore, contentDescription = null, tint = content, modifier = Modifier.rotate(turn).size(24.dp))
    }
}

/**
 * A server below its open category: its protocol, name and address; a tap shows its info (marked while it is
 * [isShown]), the button opens it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServerRow(
    server: RemoteServer,
    shape: Shape,
    isLifted: Boolean,
    isShown: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (isShown) colors.secondaryContainer else LocalDesignColors.current.card, emphasizedSpec(), label = "serverRow")
    Row(
        modifier
            .fillMaxWidth()
            .alpha(if (isLifted) LIFTED_ALPHA else 1f)
            .clip(shape)
            .background(container)
            .combinedClickable(
                onClickLabel = stringResource(R.string.server_options),
                onLongClickLabel = stringResource(R.string.server_drag_to_category),
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .heightIn(min = ROW_HEIGHT)
            .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ServerTexts(server, null, colors.primary.copy(alpha = CIRCLE_ALPHA).compositeOver(container), Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        SignalButton(onClick = onOpen, contentPadding = PaddingValues(start = 12.dp, end = 14.dp)) {
            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.open_server))
        }
    }
}

/** The protocol's icon in a circle of [circle], beside it the name and below it the address or [instead]. */
@Composable
private fun ServerTexts(server: RemoteServer, instead: String?, circle: Color, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(circle), contentAlignment = Alignment.Center) {
            Icon(protocolIcon(server.type), contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            MarqueeText(server.getDisplayName(), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            Text(
                instead ?: stringResource(R.string.server_protocol_and_address, stringResource(protocolLabel(server.type)), server.getSummary()),
                style = MaterialTheme.typography.bodyMedium,
                color = if (instead != null) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** The dragged server, raised above the list; over another category it names it as where the server goes. */
@Composable
private fun DraggedServer(server: RemoteServer, targetName: String?, modifier: Modifier) {
    val designColors = LocalDesignColors.current
    val shape = RoundedCornerShape(LocalDesignShapes.current.group)
    ServerTexts(
        server = server,
        instead = targetName?.let { stringResource(R.string.server_category_move_to, it) },
        circle = MaterialTheme.colorScheme.primary.copy(alpha = CIRCLE_ALPHA).compositeOver(designColors.card),
        modifier = modifier
            .fillMaxWidth()
            .shadow(DRAG_ELEVATION, shape)
            .border(1.5.dp, designColors.signal, shape)
            .background(designColors.card, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Without categories: each server as a status card with open and edit, as before categories came. */
@Composable
private fun StatusCardList(
    servers: List<RemoteServer>,
    listState: LazyListState,
    contentPadding: PaddingValues,
    nestedScrollConnection: NestedScrollConnection,
    onOpen: (RemoteServer) -> Unit,
    onEdit: (RemoteServer) -> Unit,
    onInfo: (RemoteServer) -> Unit,
    onAdd: () -> Unit,
    needaloadItem: LazyListScope.() -> Unit,
) {
    val cardPadding = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    LazyColumn(
        state = listState,
        contentPadding = contentPadding,
        modifier = Modifier.fillMaxSize().scrollbar(listState, contentPadding).nestedScroll(nestedScrollConnection),
    ) {
        if (servers.isEmpty()) {
            item {
                EmptyState(
                    Icons.Outlined.Dns,
                    stringResource(R.string.servers_empty_title),
                    message = stringResource(R.string.servers_empty_placeholder),
                    action = { SignalButton(onClick = onAdd) { Text(stringResource(R.string.add_server)) } },
                )
            }
        }
        servers.forEach { server ->
            item(key = server.id) {
                TileCard(null, cardPadding) {
                    line({ m, shape ->
                        ActionTile(
                            server.getDisplayName(),
                            { onOpen(server) },
                            shape,
                            m,
                            protocolIcon(server.type),
                            summary = stringResource(R.string.server_protocol_and_address, stringResource(protocolLabel(server.type)), server.getSummary()),
                            inline = true,
                            trailing = {
                                IconButton(onClick = { onInfo(server) }) {
                                    Icon(Icons.Outlined.Info, stringResource(R.string.server_options), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                        )
                    })
                    line(
                        { m, shape ->
                            ActionTile(stringResource(R.string.open_server), { onOpen(server) }, shape, m, Icons.Outlined.FolderOpen, centered = true, inline = true, iconInCircle = false)
                        },
                        { m, shape ->
                            ActionTile(stringResource(R.string.edit), { onEdit(server) }, shape, m, Icons.Outlined.Edit, centered = true, inline = true, iconInCircle = false)
                        },
                    )
                }
            }
        }
        needaloadItem()
        item { BottomPillSpacer() }
    }
}

/** Each protocol's own icon: a terminal for SFTP, a network for SMB, a cloud for WebDAV, up and down for FTP. */
internal fun protocolIcon(type: String) = when (type) {
    SERVER_TYPE_SMB -> Icons.Outlined.Lan
    SERVER_TYPE_WEBDAV -> Icons.Outlined.Cloud
    SERVER_TYPE_FTP -> Icons.Outlined.SwapVert
    else -> Icons.Outlined.Terminal
}

private const val BAND_KEY = "band:"
private const val EMPTY_KEY = "empty:"
private const val SERVER_KEY = "server:"
private const val SPACE_KEY = "space"
private const val NEEDALOAD_KEY = "needaload"
private const val PILL_SPACE_KEY = "pill"
private val BAND_HEIGHT = 56.dp
private val ROW_HEIGHT = 64.dp
private val DRAG_ELEVATION = 10.dp
private val DRAG_GAP = 28.dp
private const val MAX_BAND_ICONS = 4
private const val BAND_ICON_ALPHA = 0.85f
private const val OPEN_COUNT_ALPHA = 0.8f
private const val LIFTED_ALPHA = 0.4f
private const val CIRCLE_ALPHA = 0.2f
