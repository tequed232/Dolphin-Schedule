package com.dolphin.schedule.ui.navigation

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import com.dolphin.schedule.ui.common.continuousRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.ui.common.DolphinMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
    onBack: (previewCompleted: Boolean) -> Unit,
): PredictiveBackMotion {
    val progress=remember { Animatable(0f) }
    var edge by remember { mutableIntStateOf(0) }
    val latestBack by rememberUpdatedState(onBack)
    val latestRoute by rememberUpdatedState(route)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestPreview by rememberUpdatedState(preview)
    val scope=rememberCoroutineScope()
    val animate = !reduced && scope.coroutineContext[MotionDurationScale]?.scaleFactor != 0f
    val latestAnimate by rememberUpdatedState(animate)
    var settling by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(route,enabled) {
        settling?.cancel();progress.snapTo(0f)
    }
    PredictiveBackHandler(enabled=enabled) { events ->
        settling?.cancel()
        val origin=latestRoute
        var receivedProgress=false
        try {
            events.collect { event ->
                receivedProgress=true
                edge=event.swipeEdge
                if (latestEnabled && latestRoute==origin && latestAnimate) {
                    progress.snapTo(event.progress.coerceIn(0f,1f))
                }
            }
            if(receivedProgress && latestAnimate && latestEnabled && latestRoute==origin) {
                val remaining=((1f-progress.value)*DolphinMotion.BACK_COMPLETE).toInt()
                progress.animateTo(1f,tween(remaining,easing=DolphinMotion.standard))
            }
            if(latestEnabled && latestRoute==origin)latestBack(receivedProgress && latestAnimate && latestPreview)
            progress.snapTo(0f)
        } catch(cancelled: CancellationException) {
            settling=scope.launch {
                if(latestEnabled && latestRoute==origin) {
                    progress.animateTo(0f,tween(if(latestAnimate)DolphinMotion.BACK_RESTORE else 0,easing=DolphinMotion.standard))
                }
            }
            throw cancelled
        }
    }
    val distance=with(LocalDensity.current) { 16.dp.toPx() }
    val showPreview by remember(progress) { derivedStateOf { progress.value > 0f } }
    fun scale(value: Float) = 1f - .08f * value
    fun offset(value: Float, width: Float): Float {
        val slide = if (preview) width * value * (.44f + .56f * value) else 0f
        return (distance * value + slide) * if (edge == 0) 1f else -1f
    }
    val foreground = Modifier.graphicsLayer {
        val value=if(animate)progress.value else 0f
        scaleX=scale(value);scaleY=scaleX
        translationX=if(sheet) 0f else offset(value,size.width)
        translationY=if(sheet) size.height*value*(if(preview) .32f+.68f*value else .13f) else 0f
        alpha = if (preview) 1f - .12f * value else 1f
        transformOrigin=if(sheet) TransformOrigin(.5f,1f) else TransformOrigin(if(edge==0)1f else 0f,.5f)
        shape=ContinuousCornerShape((24f*value).dp);clip=value>0f
    }
    val destination = Modifier.drawWithContent {
        val value = progress.value
        val scale = scale(value)
        val dx = offset(value, size.width)
        val insetX = size.width * (1f - scale)
        val insetY = size.height * (1f - scale) / 2f
        val card = if (edge == 0) {
            Rect(insetX + dx, insetY, size.width + dx, size.height - insetY)
        } else {
            Rect(dx, insetY, size.width - insetX + dx, size.height - insetY)
        }
        // Leave the shared wallpaper visible between foreground cards.
        val exclusion = Path().apply {
            continuousRect(card,(24f * value).dp.toPx()*scale)
        }
        clipPath(exclusion, ClipOp.Difference) { this@drawWithContent.drawContent() }
    }.graphicsLayer {
        val value = progress.value
        alpha = .62f + .38f * value
        scaleX = .98f + .02f * value
        scaleY = scaleX
        translationX = distance * (1f - value) * if (edge == 0) -1f else 1f
    }
    return PredictiveBackMotion(foreground, destination, enabled && preview && animate && showPreview) { if(animate)progress.value else 0f }
}
