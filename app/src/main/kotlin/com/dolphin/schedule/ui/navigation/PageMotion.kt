package com.dolphin.schedule.ui.navigation

import com.dolphin.schedule.ui.MainTab
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.ui.NativePage
import com.dolphin.schedule.ui.common.DolphinMotion
internal data class PageLocation(val tab: MainTab,val page: NativePage?,val depth: Int,val mode: String="")
private class PageMotionHistory(var location: PageLocation,var position: ()->Float={0f})

/** 只变换当前页面的图层，不保留另一份大课表，也不逐帧重排课程。 */
@Composable
internal fun rememberPageMotion(current: PageLocation,reduced: Boolean,previewCompleted: Boolean=false): Modifier {
    val history=remember { PageMotionHistory(current) }
    // 首帧直接使用新目的地的起点。旧动画随旧目的地一起取消。
    val offset=remember(current,reduced) {
        val previous=history.location
        val carried=history.position()
        Animatable(when {
            reduced || previewCompleted || previous==current -> 0f
            kotlin.math.abs(carried)>.001f -> carried
            current.depth!=previous.depth -> if(current.depth>previous.depth)1f else -1f
            current.tab.ordinal<previous.tab.ordinal -> -1f
            else -> 1f
        })
    }
    SideEffect { history.location=current;history.position={offset.value} }
    LaunchedEffect(offset) {
        if(offset.value!=0f)offset.animateTo(0f,tween(DolphinMotion.PAGE,easing=DolphinMotion.enter))
    }
    return Modifier.graphicsLayer {
        translationX=12.dp.toPx()*offset.value
        // 主标签只平移，避免整张课表在每帧混合时创建离屏缓冲。
        if(current.depth>0)alpha=1f-.12f*kotlin.math.abs(offset.value)
    }
}
