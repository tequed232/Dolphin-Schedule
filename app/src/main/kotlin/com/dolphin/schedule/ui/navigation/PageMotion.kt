package com.dolphin.schedule.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.testTag
import com.dolphin.schedule.ui.CalendarMode
import com.dolphin.schedule.ui.MainTab
import com.dolphin.schedule.ui.NativePage
import com.dolphin.schedule.ui.common.DolphinMotion

internal data class PageLocation(
    val tab: MainTab, val page: NativePage?, val depth: Int, val mode: CalendarMode,
    val welcome: Boolean = false,
)

private class Slide(val from: PageLocation?, val to: PageLocation, start: Float) {
    val progress = Animatable(start)
    val sign = if (from == null) 0 else direction(from, to)
}

private class History(var slide: Slide, var preview: PageLocation? = null)

private fun direction(from: PageLocation, to: PageLocation) = when {
    to.depth != from.depth -> if (to.depth > from.depth) 1 else -1
    // Enum.compareTo returns the ordinal gap. Even a jump across three tabs travels one viewport.
    to.tab != from.tab -> if (to.tab > from.tab) 1 else -1
    to.mode < from.mode -> -1
    else -> 1
}

// Only the active route and one neighbour may be mounted. The preview keeps
// its composition, scroll position and saveable state when it becomes current.
@Composable
internal fun PageMotion(
    current: PageLocation,
    instant: Boolean,
    preview: PageLocation? = null,
    foreground: Modifier = Modifier,
    destination: Modifier = Modifier,
    content: @Composable (PageLocation, Boolean) -> Unit,
) {
    val history = remember { History(Slide(null, current, 1f)) }
    val slide = remember(current) {
        val last = history.slide
        // A third tap before the first frame must not expose an unseen tab.
        val origin = if (last.from != null && last.progress.value == 0f) last.from else last.to
        val from = origin.takeUnless { instant || it == current || history.preview == current }
        // Reverse the same pair at its current position, including rapid Dock taps.
        val start = when {
            from == null -> 1f
            current == last.from -> 1f - last.progress.value
            else -> 0f
        }
        Slide(from, current, start)
    }
    SideEffect { history.slide = slide; history.preview = preview }
    val moving = !instant && preview == null && slide.from != null
    val nested = slide.from?.let { it.depth != current.depth || it.tab == MainTab.SEARCH || current.tab == MainTab.SEARCH } == true
    val pushing = slide.sign > 0
    val stackMotion = remember(slide) {
        cardMotion { if (pushing) 1f - slide.progress.value else slide.progress.value }
    }
    LaunchedEffect(slide, moving) {
        if (moving) slide.progress.animateTo(1f, tween(if (nested) 360 else DolphinMotion.PAGE, easing = DolphinMotion.standard))
        else slide.progress.snapTo(1f)
    }
    val finished by remember(slide) { derivedStateOf { slide.progress.value >= 1f } }
    val neighbour = preview ?: slide.from.takeIf { moving && !finished }
    Box(Modifier.clipToBounds()) {
        for (route in listOfNotNull(neighbour,current)) key(route) {
            val active = route == current
            val underneath = !active && preview != null
            val layer = if (active) foreground.testTag("page-content") else {
                (if (underneath) destination else Modifier).clearAndSetSemantics {
                    if (underneath) testTag = "back-preview"
                    hideFromAccessibility()
                }.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            }
            val transform = when {
                !moving || !nested || finished -> Modifier
                active == pushing -> Modifier.zIndex(1f).then(stackMotion.foreground)
                else -> stackMotion.destination
            }
            // Clearing an import draft can replace its entire LazyColumn during pop.
            // Retain the last drawn preview until the outgoing card leaves the viewport.
            val frame = if (route.page == NativePage.IMPORT || route.page == NativePage.FILE_IMPORT) {
                val snapshot = rememberGraphicsLayer()
                val exiting = !active && !underneath && !pushing
                Modifier.drawWithContent {
                    if (!exiting || snapshot.size != androidx.compose.ui.unit.IntSize(size.width.toInt(),size.height.toInt())) {
                        snapshot.record { this@drawWithContent.drawContent() }
                    }
                    drawLayer(snapshot)
                }
            } else Modifier
            Column(transform.then(layer).graphicsLayer {
                // A single clock keeps the two page edges flush.
                val position = if (active) 1f - slide.progress.value else -slide.progress.value
                translationX = if (moving && !nested) size.width * slide.sign * position else 0f
            }.then(frame)) { content(route,!active) }
        }
    }
}
