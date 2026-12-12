package com.dolphin.schedule.ui.timetable

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.ui.common.DolphinMotion

private const val CARD_DELAY=500L
internal const val CARD_FILL=350

// 两段等待均允许父级滚动取消。进度环出现后松手，只取消本次长按。
internal suspend fun AwaitPointerEventScope.awaitCardHold(
    down: PointerInputChange, showRing: () -> Unit, tap: () -> Unit,
): PointerInputChange? {
    val released=withTimeoutOrNull(CARD_DELAY) {
        val up=waitForUpOrCancellation()
        if(up!=null) { up.consume();tap() }
        true
    }
    if(released==true)return null
    showRing()
    if(withTimeoutOrNull(CARD_FILL.toLong()) { waitForUpOrCancellation()?.consume();true }==true)return null
    return currentEvent.changes.firstOrNull { it.id==down.id && it.pressed }
}

@Composable
internal fun Modifier.courseHold(id: String,click: ()->Unit,hold: ()->Unit): Modifier {
    val currentClick by rememberUpdatedState(click)
    val currentHold by rememberUpdatedState(hold)
    val haptic=LocalHapticFeedback.current
    var pressed by remember(id) { mutableStateOf(false) }
    var ring by remember(id) { mutableStateOf(false) }
    val progress=rememberHoldProgress(ring,CARD_FILL)
    val colors=MaterialTheme.colorScheme
    return semantics(mergeDescendants=true) {
        onClick { currentClick();true }
        onLongClick("编辑课程") { currentHold();true }
        if(ring)stateDescription="长按确认中"
    }.pointerInput(id) {
        awaitEachGesture {
            val down=awaitFirstDown()
            down.consume()
            try {
                pressed=true
                if(awaitCardHold(down,{ring=true},currentClick)!=null) {
                    ring=false
                    pressed=false
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentHold()
                    do {
                        val event=awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while(event.changes.any { it.pressed })
                }
            } finally { pressed=false;ring=false }
        }
    }.coursePressScale(pressed).drawWithContent {
        drawContent()
        if(ring)drawCardRing(progress.value,colors.primary,colors.surface)
    }
}

internal fun DrawScope.drawCardRing(progress: Float,ink: Color,background: Color) {
    drawCircle(background.copy(alpha=.94f),minOf(19.dp.toPx(),size.minDimension*.48f),center)
    drawHoldProgress(progress,ink)
}

@Composable
internal fun rememberHoldProgress(pressed: Boolean,duration: Int=LocalViewConfiguration.current.longPressTimeoutMillis.toInt()): State<Float> {

    val progress=remember { Animatable(0f) }
    LaunchedEffect(pressed,duration) {
        progress.snapTo(0f)
        if(pressed)progress.animateTo(1f,tween(duration,easing=LinearEasing))
    }
    return progress.asState()
}

@Composable
internal fun Modifier.coursePressScale(pressed: Boolean): Modifier {
    val scale=animateFloatAsState(if(pressed).982f else 1f,tween(if(pressed)DolphinMotion.PRESS else DolphinMotion.RELEASE,easing=DolphinMotion.standard))
    return graphicsLayer { scaleX=scale.value;scaleY=scale.value }
}

internal fun DrawScope.drawHoldProgress(progress: Float,color: Color,point: Offset=center) {
    val radius=minOf(13.dp.toPx(),size.minDimension*.35f)
    if(radius<=0f)return
    val center=Offset(point.x.coerceIn(radius,size.width-radius),point.y.coerceIn(radius,size.height-radius))
    val stroke=Stroke(2.5.dp.toPx(),cap=StrokeCap.Round)
    drawCircle(color.copy(alpha=.3f),radius,center,style=stroke)
    drawArc(color,-90f,360f*progress,false,center-Offset(radius,radius),Size(radius*2,radius*2),style=stroke)
}
