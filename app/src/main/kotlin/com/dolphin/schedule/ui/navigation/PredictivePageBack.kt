package com.dolphin.schedule.ui.navigation

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.ui.common.DolphinMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.compose.animation.core.CubicBezierEasing
import kotlinx.coroutines.launch

internal class PredictiveBackMotion(
    val foreground: Modifier,
    val destination: Modifier,
    val previewVisible: Boolean,
    val progress: () -> Float,
)

@Composable
internal fun rememberPredictivePageBack(
    enabled: Boolean,
    route: Any?,
    reduced: Boolean = false,
    preview: Boolean = false,
    sheet: Boolean = false,
    confirmBeforeLeaving: Boolean = false,
    hasLeft: () -> Boolean = { false },
    onBack: (previewCompleted: Boolean) -> Unit,
): PredictiveBackMotion {
    val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
    val progress = remember(route,enabled) { mutableFloatStateOf(0f) }
    var edge by remember(route,enabled) { mutableIntStateOf(0) }
    val latestBack by rememberUpdatedState(onBack)
    val latestPreview by rememberUpdatedState(preview)
    val confirm by rememberUpdatedState(confirmBeforeLeaving)
    val left by rememberUpdatedState(hasLeft)
    val scope = rememberCoroutineScope()
    val animationsAllowed = !reduced && scope.coroutineContext[MotionDurationScale]?.scaleFactor != 0f
    val motionEnabled by rememberUpdatedState(animationsAllowed)
    // Keep the callback on the same dispatcher for start, progress, cancel and commit.
    DisposableEffect(dispatcher,progress) {
        if (!enabled) return@DisposableEffect onDispose {}
        var settling: Job? = null
        var committing = false
        var tracking = false
        var hasProgress = false
        var offset = 0f
        var previewSpeed = 0f
        fun settle(end: Float, duration: Int, done: () -> Unit = {}) {
            settling?.cancel()
            // Match the preview velocity at release, then ease out at the edge.
            val easing = if (end == 1f && !hasProgress) {
                val slope = previewSpeed * duration / (1f-progress.floatValue).coerceAtLeast(.001f)
                CubicBezierEasing(.28f,(.28f*slope).coerceIn(0f,.8f),.46f,1f)
            } else DolphinMotion.standard
            settling = scope.launch {
                animate(progress.floatValue,end,animationSpec=tween(duration,easing=easing)) { v,_ ->
                    progress.floatValue=v
                }
                done()
            }
        }
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                if (committing) return
                settling?.cancel()
                tracking=true
                hasProgress=false
                previewSpeed=0f
                edge=backEvent.swipeEdge
                // Some system gestures only send zero progress between start and commit.
                // Give live input priority, then reveal the parent without navigating.
                if (motionEnabled && latestPreview) {
                    settling=scope.launch {
                        delay(40)
                        if (!tracking || hasProgress || !motionEnabled) return@launch
                        val start=progress.floatValue
                        val range=((if (confirm) .30f else if (sheet) .55f else .82f)-start).coerceAtLeast(0f)
                        val epoch=withFrameNanos { it }
                        // No fixed detent. Continue revealing while the system owns the gesture.
                        while (tracking && !hasProgress && motionEnabled) {
                            val ms=withFrameNanos { it-epoch } / 1_000_000f
                            val denominator=ms+460f
                            progress.floatValue=start+range*ms/denominator
                            previewSpeed=range*460f/(denominator*denominator)
                        }
                    }
                }
            }
            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                if (!tracking || committing || !motionEnabled) return
                val value=backEvent.progress.coerceIn(0f,1f)
                if (!hasProgress) {
                    if (value==0f) return
                    settling?.cancel()
                    // A late first sample must not snap the revealed card back to zero.
                    offset=if (progress.floatValue>value) progress.floatValue else 0f
                    hasProgress=true
                }
                edge=backEvent.swipeEdge
                val limit=if (confirm) .35f else 1f
                progress.floatValue=offset+(limit-offset)*value
            }
            override fun handleOnBackCancelled() {
                tracking=false
                if (!committing) settle(0f,if (motionEnabled) DolphinMotion.BACK_RESTORE else 0)
            }
            override fun handleOnBackPressed() {
                if (committing) return
                tracking=false
                settling?.cancel()
                committing=true
                val complete=motionEnabled && latestPreview && !confirm && progress.floatValue>0f
                fun finish() {
                    latestBack(complete)
                    if (!complete || !left()) {
                        committing=false
                        progress.floatValue=0f
                    }
                }
                when {
                    complete -> {
                        val remaining=1f-progress.floatValue
                        val duration=if (hasProgress) remaining*DolphinMotion.BACK_COMPLETE else 110f+remaining*135f
                        settle(1f,duration.toInt(),::finish)
                    }
                    motionEnabled && progress.floatValue>0f -> settle(0f,DolphinMotion.BACK_RESTORE,::finish)
                    else -> finish()
                }
            }
        }
        dispatcher.addCallback(callback)
        onDispose { callback.remove(); settling?.cancel() }
    }
    val showCard by remember(progress) { derivedStateOf { progress.floatValue>0f } }
    if(preview && !sheet && animationsAllowed && enabled && showCard) return cardMotion { progress.floatValue }
    val distance=with(LocalDensity.current) { 16.dp.toPx() }
    val foreground = Modifier.graphicsLayer {
        val value=if(animationsAllowed)progress.floatValue else 0f
        scaleX=if (sheet) 1f else 1f - .08f * value
        scaleY=scaleX
        translationX=if(sheet) 0f else distance * value * (if (edge == 0) 1f else -1f)
        translationY=if(sheet) size.height*value*(if(preview) 1f else .13f) else 0f
        alpha = 1f
        transformOrigin=if(sheet) TransformOrigin(.5f,1f) else TransformOrigin(if(edge==0)1f else 0f,.5f)
        shape=ContinuousCornerShape((24f*value).dp);clip=!sheet && value>0f
    }
    return PredictiveBackMotion(foreground, Modifier, false) { if(animationsAllowed)progress.floatValue else 0f }
}
