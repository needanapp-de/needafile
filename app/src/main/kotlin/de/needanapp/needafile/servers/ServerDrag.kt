package de.needanapp.needafile.servers

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import de.needanapp.needafile.files.EDGE_ZONE
import de.needanapp.needafile.files.MAX_SCROLL_SPEED
import de.needanapp.needafile.files.NANOS_PER_SECOND
import de.needanapp.needafile.files.ScrollEdges
import de.needanapp.needafile.files.keyAt
import de.needanapp.needafile.remote.RemoteServer
import kotlinx.coroutines.flow.collectLatest

/**
 * Moving a server into another category by dragging it: a long press on its row picks it up (the row's own long click
 * calls [begin]); while the finger stays down, the server floats along with it, and the category under the finger is
 * the [target]. Lifting the finger there sorts it in.
 */
@Stable
internal class ServerDrag {
    /** The server being dragged, null while none is. */
    var server by mutableStateOf<RemoteServer?>(null)
        private set

    /** The key of the category the server came from (see [CategoryGroup.key]). */
    var source by mutableStateOf<String?>(null)
        private set

    /** The key of the category under the finger, null over anything else. */
    var target by mutableStateOf<String?>(null)
        private set

    /** Where the finger is, in the list's coordinates. */
    var position by mutableStateOf(Offset.Zero)
        private set

    /** The finger moved on after the long press; lifting it then doesn't show the server's info. */
    var hasMoved by mutableStateOf(false)
        private set

    /** How fast the list scrolls along near its top or bottom, in pixels per second; negative is upwards. */
    var scrollSpeed by mutableFloatStateOf(0f)
        private set

    private var isHolding = false

    /** [server] of the category [from] was long-pressed; returns whether it is picked up, i.e. a finger holds it. */
    fun begin(server: RemoteServer, from: String): Boolean {
        // a long click without a finger on the list (TalkBack) has nothing to drag
        if (!isHolding) return false
        this.server = server
        source = from
        target = from
        return true
    }

    internal fun onPointerDown() {
        isHolding = true
    }

    internal fun onMoved() {
        hasMoved = true
    }

    /** Returns whether the finger came over another category. */
    internal fun onMove(position: Offset, target: String?, speed: Float): Boolean {
        this.position = position
        scrollSpeed = speed
        val changed = target != this.target
        this.target = target
        return changed && target != null
    }

    internal fun onPointerUp() {
        isHolding = false
        hasMoved = false
        server = null
        source = null
        target = null
        scrollSpeed = 0f
    }
}

/**
 * Lets [drag] move servers over the list this is set on: [groupAt] gives the key of the category whose bar, row or
 * hint lies at a point of the list. [top] and [bottom] are covered by the header and the pill; near them the list
 * scrolls along. A drag lifted over another category than its own ends in [onDrop]; a long press lifted without moving
 * in [onHeld]. It watches before the list does, so once a long press picked a server up, the list doesn't scroll by
 * itself and lifting the finger taps nothing.
 */
@Composable
internal fun Modifier.serverDrag(
    drag: ServerDrag,
    state: LazyListState,
    groupAt: (key: Any?) -> String?,
    top: Dp,
    bottom: Dp,
    onDrop: (server: RemoteServer, target: String) -> Unit,
    onHeld: (server: RemoteServer) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val currentGroupAt by rememberUpdatedState(groupAt)
    val currentOnDrop by rememberUpdatedState(onDrop)
    val currentOnHeld by rememberUpdatedState(onHeld)
    val edges by rememberUpdatedState(with(density) { ScrollEdges(top.toPx(), bottom.toPx(), EDGE_ZONE.toPx(), MAX_SCROLL_SPEED.toPx()) })
    var height by remember { mutableIntStateOf(0) }

    fun follow(position: Offset) {
        val target = currentGroupAt(state.keyAt(position))
        if (drag.onMove(position, target, edges.speedAt(position.y, height)) && target != drag.source) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    // near the header or the pill the list moves on by itself, under the finger
    LaunchedEffect(drag, state) {
        snapshotFlow { drag.scrollSpeed != 0f }.collectLatest { isScrolling ->
            if (!isScrolling) return@collectLatest
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                state.scrollBy(drag.scrollSpeed * (now - last) / NANOS_PER_SECOND)
                last = now
                follow(drag.position)
            }
        }
    }

    return onSizeChanged { height = it.height }.pointerInput(drag) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            drag.onPointerDown()
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (drag.server != null) {
                        event.changes.firstOrNull { it.id == down.id }?.let { change ->
                            if (!drag.hasMoved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop * MOVE_SLOPS) {
                                drag.onMoved()
                            }
                            if (change.positionChanged()) follow(change.position)
                        }
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
                // lifted: into the category under the finger, or the info when it was only held
                val server = drag.server
                val target = drag.target
                when {
                    server == null -> Unit
                    !drag.hasMoved -> currentOnHeld(server)
                    target != null && target != drag.source -> currentOnDrop(server, target)
                }
            } finally {
                drag.onPointerUp()
            }
        }
    }
}

/** How many touch slops the finger goes after a long press before it counts as dragging. */
private const val MOVE_SLOPS = 2
