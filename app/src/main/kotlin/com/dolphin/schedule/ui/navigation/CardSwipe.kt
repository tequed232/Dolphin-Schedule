package com.dolphin.schedule.ui.navigation

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import com.dolphin.schedule.ui.common.DolphinMotion
import com.dolphin.schedule.ui.common.continuousRect
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

// Draw the destination only where the sliding card has uncovered it.
// This also keeps a user wallpaper visible through the card.
internal fun cardMotion(progress: () -> Float): PredictiveBackMotion {
    val foreground=Modifier.graphicsLayer {
        val fraction=progress()
        translationX=size.width*fraction
        clip=fraction!=0f
        shape=ContinuousCornerShape((24f*(abs(fraction)*5).coerceAtMost(1f)).dp)
    }
    val destination=Modifier.drawWithContent {
        val fraction=progress()
        val dx=size.width*fraction
        val mask=Path().apply {
            continuousRect(Rect(dx,0f,dx+size.width,size.height),24.dp.toPx()*(abs(fraction)*5).coerceAtMost(1f))
        }
        clipPath(mask,ClipOp.Difference) { this@drawWithContent.drawContent() }
    }.graphicsLayer {
        val fraction=progress()
        alpha=.65f+.35f*abs(fraction)
        translationX=(if(fraction<0f)1 else -1)*size.width*.08f*(1f-abs(fraction))
    }
    return PredictiveBackMotion(foreground,destination,true,progress)
}

internal class CardSwipe(val input: Modifier,val target: PageLocation?,val motion: PredictiveBackMotion)

@Composable
internal fun rememberCardSwipe(
    current: PageLocation,
    enabled: Boolean,
    reduced: Boolean,
    resolve: (Int)->PageLocation?,
    commit: (PageLocation)->Unit,
): CardSwipe = key(current,enabled) {
    val scope=rememberCoroutineScope()
    val animateMotion=!reduced && scope.coroutineContext[MotionDurationScale]?.scaleFactor!=0f
    val latestResolve by rememberUpdatedState(resolve)
    val latestCommit by rememberUpdatedState(commit)
    var target by remember { mutableStateOf<PageLocation?>(null) }
    var fraction by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    val motion=remember { cardMotion { fraction } }
    val input=if(!enabled) Modifier else Modifier.pointerInput(current, animateMotion) {
        var distance=0f
        fun finish(cancelled: Boolean) {
            val next=target ?: return
            val complete=!cancelled && abs(distance)>=.28f
            val end=if(!complete)0f else if(distance>0)1f else -1f
            settling=scope.launch {
                if(animateMotion) animate(fraction,end,animationSpec=tween(
                    if(complete)220 else DolphinMotion.BACK_RESTORE,easing=DolphinMotion.standard
                )) { value,_ -> fraction=value }
                if(complete) latestCommit(next)
                else target=null
            }
        }
        // Main pass: pagers, sliders and the week grid have first refusal.
        detectHorizontalDragGestures(
            onDragStart={ settling?.cancel();distance=fraction },
            onDragCancel={finish(true)},
            onDragEnd={finish(false)},
        ) { change,dx ->
            val proposed=(distance+dx/size.width.coerceAtLeast(1)).coerceIn(-1f,1f)
            val next = if (proposed == 0f) null else latestResolve(if (proposed > 0) -1 else 1)
            distance=if(next==null)0f else proposed
            target=next
            fraction=if(animateMotion)distance else 0f
            if(next!=null)change.consume()
        }
    }
    CardSwipe(input,if(animateMotion)target else null,motion)
}
