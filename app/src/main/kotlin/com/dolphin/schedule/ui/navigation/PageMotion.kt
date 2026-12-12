package com.dolphin.schedule.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.dolphin.schedule.ui.CalendarMode
import com.dolphin.schedule.ui.MainTab
import com.dolphin.schedule.ui.NativePage
import com.dolphin.schedule.ui.common.DolphinMotion

internal data class PageLocation(
    val tab: MainTab, val page: NativePage?, val depth: Int, val mode: CalendarMode,
    val welcome: Boolean = false,
)

@Composable
internal fun Transition<PageLocation>.PageMotion(
    instant: Boolean,
    content: @Composable (PageLocation, Boolean) -> Unit,
) {
    AnimatedContent(transitionSpec = {
        if (instant) (EnterTransition.None togetherWith ExitTransition.None).using(null)
        else {
            val nested = initialState.depth != targetState.depth ||
                initialState.tab == MainTab.SEARCH || targetState.tab == MainTab.SEARCH
            val direction = when {
                targetState.depth != initialState.depth -> targetState.depth.compareTo(initialState.depth)
                targetState.tab != initialState.tab -> targetState.tab.compareTo(initialState.tab)
                targetState.mode < initialState.mode -> -1
                else -> 1
            }
            val enter = slideInHorizontally(tween(DolphinMotion.PAGE,easing=DolphinMotion.enter)) {
                direction * it / if (nested) 5 else 12
            } + fadeIn(tween(190, delayMillis=45))
            val exit = slideOutHorizontally(tween(170,easing=DolphinMotion.standard)) {
                -direction * it / if (nested) 9 else 18
            } + fadeOut(tween(125))
            (enter togetherWith exit).using(null)
        }
    }) { route ->
        val outgoing = route != targetState
        // 已离场的内容仍会绘制几帧，不能再响应点击或被读屏选中。
        val modifier = if (!outgoing) Modifier else Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
        Column(modifier) { content(route,outgoing) }
    }
}
