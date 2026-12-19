package de.needanapp.needafile.home

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.math.abs
import kotlin.math.min

/**
 * A sideways swipe over the files changes the tab, like a tap on its chip: to the left the next one, to the right the
 * one before, and before the first one the places. The files follow the finger and the new tab slides in from the
 * side it lies on; at either end they give way only a little and spring back. While not [enabled] (another page,
 * selecting, searching …) a swipe does nothing, but still doesn't end as a tap on what is under the finger.
 */
@Stable
internal class TabSwipe(private val model: FileBrowserModel, private val haptics: HapticFeedback, private val density: Density) {
    var enabled = false

    /** False when effects are reduced or the system turned animations off: the tab then changes without sliding. */
    var richMotion = true
    private var isSettling = false

    /** How far the files are moved sideways, in pixels. */
    var offset by mutableFloatStateOf(0f)
        private set
    private var width = 0f

    val draggable = DraggableState { delta ->
        if (enabled && !isSettling) offset += delta * if (target(towards(offset + delta)) == null) EDGE_RESISTANCE else 1f
    }

    /** Where the tab [towards] the next (1) or the one before (-1) lies, -1 standing for the places; null at an end. */
    private fun target(towards: Int): Int? {
        val position = (if (model.showsPlaces) -1 else model.activeTab) + towards
        return position.takeIf { it in -1..model.tabs.lastIndex }
    }

    // the files moved to the left bring the next tab
    private fun towards(offset: Float) = if (offset < 0) 1 else -1

    /** After the finger lifted with [velocity]: on to the next tab or back, depending on how far or fast it went. */
    suspend fun settle(velocity: Float) {
        isSettling = true
        try {
            slide(velocity)
        } finally {
            isSettling = false
        }
    }

    private suspend fun slide(velocity: Float) {
        val minVelocity = with(density) { FLING_VELOCITY.toPx() }
        val distance = min(width * SWITCH_SHARE, with(density) { SWITCH_DISTANCE.toPx() })
        val towards = when {
            !enabled || offset == 0f -> 0
            abs(velocity) > minVelocity -> if (velocity < 0) 1 else -1
            abs(offset) > distance -> towards(offset)
            else -> 0
        }
        val target = if (towards == 0) null else target(towards)
        if (target == null) {
            animate(offset, 0f, animationSpec = motion(spring())) { value, _ -> offset = value }
            return
        }
        animate(offset, -towards * width * OUT_SHARE, animationSpec = motion(tween(OUT_MS))) { value, _ -> offset = value }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        when {
            target < 0 -> model.showPlaces()
            target == model.activeTab -> model.leavePlaces()
            else -> model.switchTab(target)
        }
        // the new tab comes in from the side the finger left free
        val comeIn = tween<Float>(NeedanappMotion.MEDIUM_DURATION, easing = NeedanappMotion.EmphasizedDecelerate)
        animate(if (richMotion) towards * width * IN_SHARE else 0f, 0f, animationSpec = motion(comeIn)) { value, _ -> offset = value }
    }

    private fun motion(spec: AnimationSpec<Float>): AnimationSpec<Float> = if (richMotion) spec else snap()

    /** For the files: moved and faded with the swipe, measured for how far it has to go. */
    fun Modifier.followSwipe(): Modifier = onSizeChanged { width = it.width.toFloat() }.graphicsLayer {
        translationX = offset
        alpha = 1f - if (width > 0f) min(abs(offset) / width, 1f) * FADE else 0f
    }

    private companion object {
        const val EDGE_RESISTANCE = 0.2f
        const val SWITCH_SHARE = 0.25f
        val SWITCH_DISTANCE = 96.dp
        val FLING_VELOCITY = 700.dp
        const val OUT_SHARE = 0.5f
        const val IN_SHARE = 0.35f
        const val OUT_MS = 110
        const val FADE = 0.7f
    }
}

@Composable
internal fun rememberTabSwipe(model: FileBrowserModel): TabSwipe {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val richMotion = LocalDesignEffects.current.richMotion
    return remember(model, haptics, density) { TabSwipe(model, haptics, density) }.also { it.richMotion = richMotion }
}
