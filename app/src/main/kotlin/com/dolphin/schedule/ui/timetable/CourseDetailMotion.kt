package com.dolphin.schedule.ui.timetable

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

internal data class CourseDetailOrigin(val bounds: Rect, val color: Color, val corner: Dp)

internal fun LayoutCoordinates?.courseDetailOrigin(color: Color, corner: Dp): CourseDetailOrigin? {
    if (this == null || !isAttached) return null
    val windowOrigin = localToScreen(Offset.Zero) - localToWindow(Offset.Zero)
    val bounds = boundsInWindow().translate(windowOrigin)
    return bounds.takeIf {
        it.width > 0 && it.height > 0 && it.left.isFinite() && it.top.isFinite()
    }?.let { CourseDetailOrigin(it, color, corner) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun courseDetailMotion(origin: CourseDetailOrigin, sheet: SheetState, surface: Color): Modifier {
    var screenPosition by remember(origin) { mutableStateOf(Offset.Unspecified) }
    val viewport = remember { SheetViewport() }
    return Modifier
        .onGloballyPositioned { screenPosition = it.localToScreen(Offset.Zero) }
        .layout { measurable, constraints ->
            viewport.height = constraints.maxHeight
            val panel = measurable.measure(constraints)
            layout(panel.width, panel.height) { panel.place(0, 0) }
        }
        .drawWithCache {
            val path = Path()
            val startCorner = origin.corner.toPx()
            val endCorner = 28.dp.toPx()
            onDrawWithContent {
                val screen = screenPosition
                if (screen == Offset.Unspecified || size.height <= 0f) return@onDrawWithContent
                val offset = sheet.requireOffset()
                val expandedTop = (viewport.height - size.height).coerceAtLeast(0f)
                val distance = viewport.height - expandedTop
                if (distance <= 0f) return@onDrawWithContent
                val progress = ((viewport.height - offset) / distance).coerceIn(0f, 1f)
                val source = origin.bounds.translate(-screen)
                val bounds = Rect(
                    lerp(source.left, 0f, progress),
                    lerp(source.top, expandedTop, progress),
                    lerp(source.right, size.width, progress),
                    lerp(source.bottom, viewport.height.toFloat(), progress),
                )
                val top = CornerRadius(lerp(startCorner, endCorner, progress))
                val bottom = CornerRadius(lerp(startCorner, 0f, progress))
                path.reset()
                path.addRoundRect(RoundRect(bounds, top, top, bottom, bottom))
                drawPath(path, lerp(origin.color, surface, progress), alpha = progress.coerceAtMost(.2f) * 5f)
                if (progress > .2f) clipPath(path) {
                    // The Material sheet positions its measured content below this drawing modifier.
                    translate(bounds.left, bounds.top - offset.roundToInt()) {
                        this@onDrawWithContent.drawContent()
                    }
                }
            }
        }
}

private class SheetViewport(var height: Int = 0)
