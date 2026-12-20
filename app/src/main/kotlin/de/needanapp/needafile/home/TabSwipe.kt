package de.needanapp.needafile.home

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import de.needanapp.design.theme.LocalDesignEffects
import de.needanapp.design.theme.NeedanappMotion
import de.needanapp.needafile.files.FileBrowserModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.min

/**
 * Changing the tab with a sideways swipe over the files or a tap on its chip: to the left the next one, to the right
 * the one before, and before the first one the places. Only the files move: while swiping they follow the finger, then
 * they slide out as a picture while the new tab's files, once loaded, come in right beside them; at either end they
 * give way only a little and spring back. While not [enabled] (another page, selecting, searching …) a swipe does
 * nothing, but still doesn't end as a tap on what is under the finger.
 */
@Stable
internal class TabSwipe(
    private val model: FileBrowserModel,
    private val haptics: HapticFeedback,
    private val density: Density,
    private val scope: CoroutineScope,
    private val layer: GraphicsLayer,
) {
    var enabled = false

    /** False when effects are reduced or the system turned animations off: the tab then changes without sliding. */
    var richMotion = true
    private var isSettling = false
    private val motion = MutatorMutex()

    // how far the files are moved sideways, in pixels
    private var offset by mutableFloatStateOf(0f)

    // the tab being left, as a picture, and how far it has moved
    private var leaving by mutableStateOf<ImageBitmap?>(null)
    private var leavingOffset by mutableFloatStateOf(0f)
    private var capture: Deferred<ImageBitmap?>? = null
    private var width = 0f

    val draggable = DraggableState { delta ->
        if (enabled && !isSettling) offset += delta * if (target(towards(offset + delta)) == null) EDGE_RESISTANCE else 1f
    }

    private val position get() = if (model.showsPlaces) -1 else model.activeTab

    /** Where the tab [towards] the next (1) or the one before (-1) lies, -1 standing for the places; null at an end. */
    private fun target(towards: Int): Int? = (position + towards).takeIf { it in -1..model.tabs.lastIndex }

    // the files moved to the left bring the next tab
    private fun towards(offset: Float) = if (offset < 0) 1 else -1

    /**
     * When a swipe starts: the tabs beside are listed ahead, so their files are there when it ends, and the files shown
     * are taken as a picture, to slide away beside the next tab.
     */
    fun prepare() {
        if (!enabled || isSettling) return
        model.listNeighbourTabs()
        if (richMotion) capture = scope.async { picture() }
    }

    /** After the finger lifted with [velocity]: on to the next tab or back, depending on how far or fast it went. */
    suspend fun settle(velocity: Float) = motion.mutate {
        isSettling = true
        try {
            val minVelocity = with(density) { FLING_VELOCITY.toPx() }
            val distance = min(width * SWITCH_SHARE, with(density) { SWITCH_DISTANCE.toPx() })
            val towards = when {
                !enabled || offset == 0f -> 0
                abs(velocity) > minVelocity -> if (velocity < 0) 1 else -1
                abs(offset) > distance -> towards(offset)
                else -> 0
            }
            val target = if (towards == 0) null else target(towards)
            val picture = capture
            capture = null
            if (target == null) {
                picture?.cancel()
                animate(offset, 0f, animationSpec = motion(spring())) { value, _ -> offset = value }
            } else {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                change(towards, target, picture?.await())
            }
        } finally {
            rest()
        }
    }

    /** Shows the tab at [target] (-1 the places), sliding like a swipe there, e.g. after a tap on its chip. */
    fun go(target: Int) {
        val from = position
        if (target == from) return
        if (!richMotion) {
            show(target)
            return
        }
        model.listTabAhead(target)
        scope.launch {
            motion.mutate {
                isSettling = true
                try {
                    change(if (target > from) 1 else -1, target, picture())
                } finally {
                    rest()
                }
            }
        }
    }

    private suspend fun change(towards: Int, target: Int, picture: ImageBitmap?) {
        if (!richMotion) {
            show(target)
            return
        }
        val start = offset
        if (picture == null) {
            // without a picture the files leave before the new ones come in
            animate(start, -towards * width, animationSpec = tween(OUT_MS)) { value, _ -> offset = value }
            if (target >= 0) withTimeoutOrNull(WAIT_MS) { model.awaitTabAhead(target) }
            show(target)
            waitForFiles()
            awaitFirstFrame()
            animate(towards * width, 0f, animationSpec = comeIn()) { value, _ -> offset = value }
            return
        }
        // the new tab opens once its files are listed, so tab, title and files change in one go
        if (target >= 0) withTimeoutOrNull(WAIT_MS) { model.awaitTabAhead(target) }
        // the picture takes the files' place, the new tab waits right beside it until its files are there
        leaving = picture
        leavingOffset = start
        offset = start + towards * width
        show(target)
        waitForFiles()
        awaitFirstFrame()
        animate(start, -towards * width, animationSpec = comeIn()) { value, _ ->
            leavingOffset = value
            offset = value + towards * width
        }
    }

    private fun show(target: Int) = when {
        target < 0 -> model.showPlaces()
        target == model.activeTab -> model.leavePlaces()
        else -> model.switchTab(target)
    }

    // a folder that takes longer slides in with its loading animation
    private suspend fun waitForFiles() {
        withTimeoutOrNull(WAIT_MS) {
            snapshotFlow { model.showsPlaces || (model.itemsPath == model.currentPath && !model.isLoading) }.first { it }
        }
    }

    // the first frame of a new tab takes long, its files are laid out anew; the slide starts after it, not in it
    private suspend fun awaitFirstFrame() {
        repeat(2) { withFrameNanos { } }
    }

    private fun rest() {
        leaving = null
        leavingOffset = 0f
        offset = 0f
        isSettling = false
    }

    private suspend fun picture(): ImageBitmap? = try {
        layer.toImageBitmap()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // e.g. not drawn yet: the files then just leave before the new ones come in
        null
    }

    private fun comeIn() = tween<Float>(NeedanappMotion.MEDIUM_DURATION, easing = NeedanappMotion.EmphasizedDecelerate)

    private fun motion(spec: AnimationSpec<Float>): AnimationSpec<Float> = if (richMotion) spec else snap()

    /** For the files: moved with the swipe, drawn beside the picture of the tab being left, measured for the way. */
    fun Modifier.followSwipe(): Modifier = onSizeChanged { width = it.width.toFloat() }.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        leaving?.let { picture -> translate(left = leavingOffset) { drawImage(picture) } }
        translate(left = offset) { drawLayer(layer) }
    }

    private companion object {
        const val EDGE_RESISTANCE = 0.2f
        const val SWITCH_SHARE = 0.25f
        val SWITCH_DISTANCE = 96.dp
        val FLING_VELOCITY = 700.dp
        const val OUT_MS = 120
        const val WAIT_MS = 300L
    }
}

@Composable
internal fun rememberTabSwipe(model: FileBrowserModel): TabSwipe {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val richMotion = LocalDesignEffects.current.richMotion
    return remember(model, haptics, density, layer) { TabSwipe(model, haptics, density, scope, layer) }.also { it.richMotion = richMotion }
}
