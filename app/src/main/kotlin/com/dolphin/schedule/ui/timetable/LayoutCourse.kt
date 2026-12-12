package com.dolphin.schedule.ui.timetable

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.DolphinViewModel
import com.dolphin.schedule.ui.common.DolphinMotion
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

/** 像素移动仅保存在手势对象；只有吸附目标变化时才更新 Compose 预览。 */
internal class BoardDragState {
    var active by mutableStateOf(false);private set
    var delta=Offset.Zero;private set
    var pointer=Offset.Unspecified;private set
    var viewport=Rect.Zero
    private var refresh: (Offset)->Unit={}
    fun begin(point: Offset,update: (Offset)->Unit) { delta=Offset.Zero;pointer=point;refresh=update;active=true }
    fun move(amount: Offset,point: Offset) { if(active){delta+=amount;pointer=point;refresh(delta)} }
    fun scrolled(amount: Offset) { if(active){delta+=amount;refresh(delta)} }
    fun stop() { active=false;pointer=Offset.Unspecified }
}

@Composable
internal fun LayoutCourse(course: Course,schedule: Schedule,date: LocalDate,rows: List<TimetableRow>,columnWidthPixels: Float,model: DolphinViewModel,drag: BoardDragState,modifier: Modifier,reducedMotion: Boolean) {
    val controller=model.layout
    val selected=controller.selectedId==course.id
    val shown=controller.draft?.takeIf { it.seed.id==course.id }?.next ?: course
    val lift=remember { Animatable(if(selected && controller.draft?.original!=null)1f else 0f) }
    LaunchedEffect(selected,reducedMotion) {
        val target=if(selected)1f else 0f
        if(reducedMotion)lift.snapTo(target)
        else if(lift.value!=target)lift.animateTo(target,tween(DolphinMotion.EDIT_LIFT,easing=DolphinMotion.standard))
    }
    val density=LocalDensity.current
    val haptic=LocalHapticFeedback.current
    var pressing by remember { mutableStateOf(false) }
    val holdProgress=rememberHoldProgress(pressing)
    val ringColor=MaterialTheme.colorScheme.primary
    val courseColor=coursePalette(course.color).first
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    fun window(point: Offset)=coordinates?.takeIf { it.isAttached }?.localToWindow(point) ?: Offset.Unspecified
    fun begin(edge: LayoutEdge,point: Offset,global: Offset=window(point)): Boolean {
        if(controller.begin(schedule,course,date,edge)) {
            drag.begin(global) { offset -> controller.preview((offset.x/columnWidthPixels).roundToInt(),with(density) { offset.y.toDp().value },rows) }
            return true
        }
        return false
    }
    fun end() { if(drag.active){drag.stop();controller.finishGesture()} }
    fun cancel() { if(drag.active){drag.stop();controller.cancelGesture()} }
    fun activate() {
        if(controller.selectedId==course.id)model.editLayoutFields()
        else if(controller.selectedId==null)model.show(course,date,coordinates.courseDetailOrigin(courseColor,16.dp))
    }
    fun step(edge: LayoutEdge,day: Int,vertical: Float): Boolean {
        if(!controller.begin(schedule,course,date,edge))return false
        controller.preview(day,vertical,rows);controller.finishGesture();return true
    }
    fun stepDistance(direction: Int): Float {
        val index=if(direction<0)(shown.start-2).coerceAtLeast(0) else (shown.end).coerceAtMost(rows.lastIndex)
        return rows[index].height.coerceAtLeast(84f)*direction
    }
    val move=Modifier.pointerInput(course,date,rows) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            try {
                pressing=true
                val held=awaitLongPressOrCancellation(down.id)
                pressing=false
                if(held!=null && begin(LayoutEdge.MOVE,held.position)) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val finished=drag(held.id) { change ->
                        if(drag.active) { drag.move(change.positionChange(),window(change.position));change.consume() }
                    }
                    if(finished) { currentEvent.changes.forEach { if(it.changedToUp())it.consume() };end() } else cancel()
                } else if(held==null) {
                    // 未长按且父级未消费的抬手才是点击；快速滑动仍交给课表滚动。
                    val up=currentEvent.changes.firstOrNull { it.id==down.id }
                    if(up!=null && up.changedToUp()) { up.consume();activate() }
                }
            } catch(cancelled: CancellationException) { cancel();throw cancelled }
            finally { pressing=false }
        }
    }
    Box(modifier.onGloballyPositioned { coordinates=it }.then(move).zIndex(if(selected)2f else 0f).testTag("layout-course-${course.id}").semantics {
        onClick { activate();true }
        onLongClick("调整课程位置") { step(LayoutEdge.MOVE,0,0f) }
        customActions=listOf(
            CustomAccessibilityAction("向前一天移动") { step(LayoutEdge.MOVE,-1,0f) },
            CustomAccessibilityAction("向后一天移动") { step(LayoutEdge.MOVE,1,0f) },
            CustomAccessibilityAction("向上一节移动") { step(LayoutEdge.MOVE,0,stepDistance(-1)) },
            CustomAccessibilityAction("向下一节移动") { step(LayoutEdge.MOVE,0,stepDistance(1)) },
        )
    }) {
        val shape=ContinuousCornerShape((16f+4f*lift.value).dp)
        CourseCard(if(shown.name.isBlank())shown.copy(name="临时课程草稿") else shown,schedule,{ activate() },Modifier.fillMaxSize().coursePressScale(pressing).graphicsLayer {
            // 只抬升绘制内容，触点与吸附计算仍使用原始课表坐标。
            this.shape=shape
            shadowElevation=8.dp.toPx()*lift.value
            translationY=-2.dp.toPx()*lift.value
        }.drawWithContent {
            drawContent()
            if(pressing)drawHoldProgress(holdProgress.value,ringColor)
        }.then(if(selected)Modifier.border(2.dp,MaterialTheme.colorScheme.primary,shape) else Modifier),compact=true,interactive=false,contentPadding=PaddingValues(horizontal=6.dp,vertical=if(selected)22.dp else 8.dp),shape=shape)
        if(selected && !controller.busy) {
            listOf(LayoutEdge.START,LayoutEdge.END).forEach { edge ->
                val start=edge==LayoutEdge.START
                var handleCoordinates by remember(course.id,edge) { mutableStateOf<LayoutCoordinates?>(null) }
                fun handleWindow(point: Offset)=handleCoordinates?.takeIf { it.isAttached }?.localToWindow(point) ?: Offset.Unspecified
                Box(Modifier.align(if(start)Alignment.TopCenter else Alignment.BottomCenter).offset(y=if(start)(-12).dp else 12.dp).size(48.dp).testTag(if(start)"layout-start" else "layout-end").semantics {
                    contentDescription=course.name+if(start)"开始节次拖动" else "结束节次拖动"
                    customActions=listOf(
                        CustomAccessibilityAction("提前一节") { step(edge,0,stepDistance(-1)) },
                        CustomAccessibilityAction("推后一节") { step(edge,0,stepDistance(1)) },
                    )
                }.onGloballyPositioned { handleCoordinates=it }.pointerInput(course,date,rows,edge) {
                    detectDragGestures(onDragStart={begin(edge,it,handleWindow(it))},onDragEnd=::end,onDragCancel=::cancel) { change,amount ->
                        if(drag.active){change.consume();drag.move(amount,handleWindow(change.position))}
                    }
                },contentAlignment=Alignment.Center) {
                    Box(Modifier.size(28.dp,8.dp).graphicsLayer {
                        alpha=lift.value
                        translationY=(if(start)5.dp else (-5).dp).toPx()*(1f-lift.value) - 2.dp.toPx()*lift.value
                    }.background(MaterialTheme.colorScheme.primary,ContinuousCornerShape(8.dp)))
                }
            }
        }
    }
}

@Composable
internal fun LayoutEditToolbar(controller: LayoutController,onEditFields: ()->Unit) {
    val enabled=!controller.busy && controller.dragEdge==null
    Surface(shape=ContinuousCornerShape(28.dp),color=MaterialTheme.colorScheme.surfaceContainer,shadowElevation=4.dp) {
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
            val padding=PaddingValues(horizontal=4.dp)
            TextButton(controller::exit,Modifier.weight(1f),enabled=enabled,contentPadding=padding) { Text("取消") }
            TextButton(controller::requestDelete,Modifier.weight(1f),enabled=enabled,contentPadding=padding) {
                Text("删除",color=if(enabled)MaterialTheme.colorScheme.error else LocalContentColor.current)
            }
            TextButton(onEditFields,Modifier.weight(1.2f),enabled=enabled,contentPadding=padding) { Text("编辑字段") }
            FilledTonalButton(controller::commit,Modifier.weight(1f).testTag("layout-done"),enabled=enabled,contentPadding=padding) { Text("完成") }
        }
    }
}

@Composable
internal fun LayoutDialogs(controller: LayoutController) {
    controller.conflicts?.let { collisions -> AlertDialog(onDismissRequest=controller::cancelPending,title={Text("调整后与其他课程重叠")},text={Text(collisions.joinToString("\n") { it.name }+"\n\n仍要保存这个位置吗？")},confirmButton={TextButton(enabled=!controller.busy,onClick=controller::confirmConflict) { Text("仍然保存") }},dismissButton={TextButton(enabled=!controller.busy,onClick=controller::cancelPending) { Text("取消调整") }}) }
    controller.error?.let { error -> AlertDialog(onDismissRequest=controller::cancelPending,title={Text("位置未保存")},text={Text(error)},confirmButton={TextButton(enabled=!controller.busy,onClick=controller::cancelPending) { Text("知道了") }}) }
    if(controller.confirmDiscard)AlertDialog(
        onDismissRequest=controller::keepEditing,title={Text("放弃平铺课表的修改？")},
        confirmButton={TextButton(onClick=controller::exit) { Text("放弃修改") }},
        dismissButton={TextButton(onClick=controller::keepEditing) { Text("继续编辑") }},
    )
    if(controller.confirmDelete)AlertDialog(
        onDismissRequest=controller::cancelDelete,title={Text("删除这门课程？")},
        text={Text(controller.draft?.original?.name.orEmpty())},
        confirmButton={TextButton(onClick=controller::delete) { Text("确认删除") }},
        dismissButton={TextButton(onClick=controller::cancelDelete) { Text("取消删除") }},
    )
}
