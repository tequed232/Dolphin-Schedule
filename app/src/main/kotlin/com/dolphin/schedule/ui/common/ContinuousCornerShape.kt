package com.dolphin.schedule.ui.common

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Shapes
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** 圆角半径沿用设计尺寸，切线延长到半径的 1.4 倍，使直边自然过渡到曲线。 */
internal class ContinuousCornerShape(
    topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize,
) : CornerBasedShape(topStart,topEnd,bottomEnd,bottomStart) {
    constructor(radius: Dp): this(CornerSize(radius),CornerSize(radius),CornerSize(radius),CornerSize(radius))

    override fun copy(topStart: CornerSize,topEnd: CornerSize,bottomEnd: CornerSize,bottomStart: CornerSize) =
        ContinuousCornerShape(topStart,topEnd,bottomEnd,bottomStart)

    override fun createOutline(
        size: Size,topStart: Float,topEnd: Float,bottomEnd: Float,bottomStart: Float,layoutDirection: LayoutDirection,
    ): Outline {
        val rect=Rect(0f,0f,size.width,size.height)
        if(rect.isEmpty || maxOf(topStart,topEnd,bottomStart,bottomEnd)==0f)return Outline.Rectangle(rect)
        val path=Path()
        if(layoutDirection==LayoutDirection.Ltr)path.continuousRect(rect,topStart,topEnd,bottomEnd,bottomStart)
        else path.continuousRect(rect,topEnd,topStart,bottomStart,bottomEnd)
        return Outline.Generic(path)
    }

    override fun equals(other: Any?)=other is ContinuousCornerShape && topStart==other.topStart &&
        topEnd==other.topEnd && bottomStart==other.bottomStart && bottomEnd==other.bottomEnd
    override fun hashCode()=31*(31*(31*topStart.hashCode()+topEnd.hashCode())+bottomStart.hashCode())+bottomEnd.hashCode()
}

internal val DolphinShapes=Shapes(
    extraSmall=ContinuousCornerShape(6.dp),
    small=ContinuousCornerShape(12.dp),
    medium=ContinuousCornerShape(16.dp),
    large=ContinuousCornerShape(20.dp),
    extraLarge=ContinuousCornerShape(28.dp),
)

/** 顺时针绘制。每角由镜像的两段三次贝塞尔曲线构成。
 * 端点与相邻两控制点共线，接直边处曲率为零。对角线处切向和曲率相同。
 */
internal fun Path.continuousRect(bounds: Rect,tl: Float,tr: Float=tl,br: Float=tl,bl: Float=tl) {
    if(bounds.isEmpty)return
    val limit=minOf(bounds.width,bounds.height)/2f
    fun extent(r: Float)=(1.4f*r).coerceIn(0f,limit)
    val a=extent(tl)
    val b=extent(tr)
    val c=extent(br)
    val d=extent(bl)
    val l=bounds.left
    val t=bounds.top
    val r=bounds.right
    val bottom=bounds.bottom
    moveTo(l+a,t)
    lineTo(r-b,t)
    if(b>0f)corner(r,t,b,0f,0f,b)
    lineTo(r,bottom-c)
    if(c>0f)corner(r,bottom,0f,c,-c,0f)
    lineTo(l+d,bottom)
    if(d>0f)corner(l,bottom,-d,0f,0f,-d)
    lineTo(l,t+a)
    if(a>0f)corner(l,t,0f,-a,a,0f)
    close()
}

private fun Path.corner(x: Float,y: Float,ux: Float,uy: Float,vx: Float,vy: Float) {
    cubicTo(x-.68f*ux,y-.68f*uy,x-.42f*ux,y-.42f*uy,x+.21f*(vx-ux),y+.21f*(vy-uy))
    cubicTo(x+.42f*vx,y+.42f*vy,x+.68f*vx,y+.68f*vy,x+vx,y+vy)
}
