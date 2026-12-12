package com.dolphin.schedule.ui.timetable

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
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

@Composable
internal fun rememberHoldProgress(pressed: Boolean): State<Float> {
    val duration=LocalViewConfiguration.current.longPressTimeoutMillis.toInt()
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
