package com.dolphin.schedule.ui.navigation

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import com.dolphin.schedule.ui.common.continuousRect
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
        alpha=.52f+.48f*abs(fraction)
        translationX=(if(fraction<0f)1 else -1)*size.width*.22f*(1f-abs(fraction))
    }
    return PredictiveBackMotion(foreground,destination,true,progress)
}
