package com.dolphin.schedule.ui.timetable

import com.dolphin.schedule.ui.navigation.rememberPredictivePageBack
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import com.dolphin.schedule.ui.common.DolphinMotion
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.DolphinViewModel
import com.dolphin.schedule.ui.EditPlan
import com.dolphin.schedule.ui.books.BookCard
import com.dolphin.schedule.ui.common.SystemBarAppearance
import com.dolphin.schedule.ui.common.dolphinInsets
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetails(course: Course,data: AppData,model: DolphinViewModel,reducedMotion: Boolean=false) {
    var deleting by rememberSaveable(course.id) { mutableStateOf(false) }
    // 详情内容较长时直接展开，让滚动区域与屏幕内的实际可用高度一致。
    val sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    val windowSize = LocalWindowInfo.current.containerSize
    val initialWindowSize = remember { windowSize }
    val origin = model.detailOrigin.takeUnless { reducedMotion || windowSize != initialWindowSize }
    val surface = MaterialTheme.colorScheme.surface
    val motion = if (origin == null) Modifier else courseDetailMotion(origin, sheetState, surface)
    ModalBottomSheet(
        onDismissRequest={if (model.detailId == course.id) model.detailId=null},
        modifier=motion,
        shape=BottomSheetDefaults.ExpandedShape,
        sheetState=sheetState,
        containerColor=if (origin == null) surface else Color.Transparent,
        contentColor=MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=24.dp).padding(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text(course.name,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.SemiBold)
            DetailLine("时间",coursePeriod(course,data.schedule))
            val first=data.schedule.periods.getOrNull(course.start-1);val last=data.schedule.periods.getOrNull(course.end-1)
            if(first!=null && last!=null)DetailLine("作息","${first.start}—${last.end}")
            DetailLine("日期",course.specificDate ?: "周${"一二三四五六日"[course.day-1]} · 第 ${compactWeeks(course.weeks).ifBlank { "无" }} 周")
            if(course.teacher.isNotBlank())DetailLine("教师",course.teacher)
            if(course.room.isNotBlank())DetailLine("地点",course.room)
            val destination=remember(course.room) { navigationBuilding(course.room) }
            if(destination.isNotBlank()) {
                OutlinedButton(onClick={model.navigate(course)},enabled=!model.notifications.busy,modifier=Modifier.fillMaxWidth()) { Text("导航至$destination") }
                Text("导航到楼栋入口，完整教室号留在课表中。",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            } else OutlinedButton(onClick={model.startEdit(data,course)},modifier=Modifier.fillMaxWidth()) { Text(if(course.room.isBlank())"填写上课地点" else "补全楼栋信息") }
            if(course.notes.isNotBlank())DetailLine("备注",course.notes)
            Text("这门课的教材",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
            courseBook(data,course)?.let { book ->
                BookCard(book,Modifier.fillMaxWidth(),onClick={model.editBook(data,course)})
                TextButton(onClick={model.editBook(data,course)}) { Text("编辑教材") }
            } ?: OutlinedButton(onClick={model.editBook(data,course)},modifier=Modifier.fillMaxWidth()) { Text("填写教材与封面") }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick={model.startEdit(data,course)},modifier=Modifier.weight(1f)) { Text("编辑课程") }
                OutlinedButton(onClick={deleting=true},enabled=!model.busy) { Text("删除",color=MaterialTheme.colorScheme.error) }
            }
        }
    }
    if(deleting)AlertDialog(onDismissRequest={deleting=false},title={Text("删除这门课程？")},text={Text(course.name)},confirmButton={TextButton(enabled=!model.busy,onClick={model.deleteCourse(course);deleting=false}) { Text("删除") }},dismissButton={TextButton(onClick={deleting=false}) { Text("取消") }})
}

@Composable
private fun DetailLine(label: String,value: String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Text(label,Modifier.width(40.dp),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseEditor(plan: EditPlan,data: AppData,model: DolphinViewModel,reduced: Boolean=false, drawer: AnimatedVisibilityScope?=null) {
    val insets=dolphinInsets(data.settings)
    val seed=plan.seed
    var name by rememberSaveable { mutableStateOf(seed.name) }
    var teacher by rememberSaveable { mutableStateOf(seed.teacher) }
    var room by rememberSaveable { mutableStateOf(seed.room) }
    var notes by rememberSaveable { mutableStateOf(seed.notes) }
    var day by rememberSaveable { mutableIntStateOf(seed.day) }
    var start by rememberSaveable { mutableIntStateOf(seed.start) }
    var end by rememberSaveable { mutableIntStateOf(seed.end) }
    var weeks by rememberSaveable { mutableStateOf(seed.weeks.sorted().toIntArray()) }
    var temporary by rememberSaveable { mutableStateOf(seed.temporary) }
    var date by rememberSaveable { mutableStateOf(seed.specificDate ?: model.selectedDate.toString()) }
    var color by rememberSaveable { mutableStateOf(seed.color) }
    var fieldError by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val validDate=remember(date,data.schedule.term.startDate) {
        runCatching { LocalDate.parse(date.trim()).let { it.year in 1900..9999 && weekOf(it,data.schedule.term.startDate) in 1..999 } }.getOrDefault(false)
    }
    val dirty=name!=seed.name || teacher!=seed.teacher || room!=seed.room || notes!=seed.notes || day!=seed.day || start!=seed.start || end!=seed.end || weeks.toList()!=seed.weeks.sorted() || temporary!=seed.temporary || color!=seed.color || (temporary && date!=seed.specificDate)
    fun close() { if(model.busy)return;if(dirty)discard=true else model.cancelEdit() }
    val editor: @Composable (Modifier) -> Unit = { modifier ->
        val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        val focus=androidx.compose.ui.platform.LocalFocusManager.current
        Scaffold(
            modifier=modifier,containerColor=if(plan.inline) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.background,
            contentWindowInsets=if(plan.inline)WindowInsets(0,0,0,0) else insets,
            topBar={Row(Modifier.windowInsetsPadding(if(plan.inline)WindowInsets(0,0,0,0) else insets.only(WindowInsetsSides.Top+WindowInsetsSides.Horizontal)).fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={close()},enabled=!model.busy) { Text("取消") }
                Text(if(plan.original==null)"添加课程" else "编辑课程",Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                Button(enabled=!model.busy && name.isNotBlank() && (!temporary || validDate),onClick={
                    runCatching {
                        val parsedDate=if(temporary) LocalDate.parse(date.trim()).also { require(it.year in 1900..9999) { "日期超出范围" } } else null
                        val parsedWeeks=if(temporary)listOf(weekOf(parsedDate!!,data.schedule.term.startDate)).also { require(it.single() in 1..999) { "指定日期应在开学后的第 1～999 周内" } }
                            else weeks.toList()
                        val updated=seed.copy(name=name.trim(),teacher=teacher.trim(),room=room.trim(),notes=notes.trim(),day=parsedDate?.dayOfWeek?.value ?: day,start=start,end=end,weeks=parsedWeeks,color=color,temporary=temporary,specificDate=parsedDate?.toString())
                        validateSchedule(data.schedule.copy(courses=listOf(updated)))
                        keyboard?.hide()
                        focus.clearFocus()
                        fieldError=null;model.saveCourse(updated)
                    }.onFailure { fieldError=it.message ?: "请检查课程信息" }
                }) { Text(if(model.busy)"保存中" else if(plan.layoutFields)"应用" else "保存") }
            } },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(18.dp)) {
                val fields=TextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedContainerColor=MaterialTheme.colorScheme.surface,focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent)
                Surface(shape=ContinuousCornerShape(20.dp)) {
                    Column {
                        TextField(name,{name=it.take(300)},Modifier.fillMaxWidth(),label={Text("课程名称")},textStyle=MaterialTheme.typography.headlineSmall.copy(fontWeight=FontWeight.SemiBold),colors=fields,singleLine=true)
                        HorizontalDivider(Modifier.padding(horizontal=16.dp))
                        Row {
                            TextField(teacher,{teacher=it.take(500)},Modifier.weight(1f),label={Text("教师")},singleLine=true,colors=fields)
                            TextField(room,{room=it.take(500)},Modifier.weight(1f),label={Text("教室")},singleLine=true,colors=fields)
                        }
                    }
                }
                if(!plan.layoutFields) {
                Surface(shape=ContinuousCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Surface(shape=ContinuousCornerShape(20.dp),color=MaterialTheme.colorScheme.surface) {
                    Row(Modifier.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("指定日期",style=MaterialTheme.typography.titleSmall);Text("只在选定的一天上课",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant) };Switch(checked=temporary,onCheckedChange={temporary=it}) }
                }
                if(temporary) {
                    EditorField("上课日期 · YYYY-MM-DD",date,{date=it},10)
                    if(!validDate)Text("请输入开学后第 1–999 周内的日期",color=MaterialTheme.colorScheme.error)
                }
                else {
                    Text("上课星期",style=MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        (1..7).forEach { value -> Surface(selected=day==value,onClick={day=value},modifier=Modifier.weight(1f).height(48.dp).padding(horizontal=1.dp),shape=CircleShape,color=if(day==value)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                            Box(contentAlignment=Alignment.Center) { Text("一二三四五六日"[value-1].toString()) }
                        } }
                    }
                    WeekPicker(weeks.toList(),data.schedule.term.weeks) { weeks=it.toIntArray() }
                }
                HorizontalDivider()
                PeriodRange(data.schedule.periods,start,end) { a,b -> start=a;end=b }
                }
                }
                }
                Text("课程颜色",style=MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(12.dp)) { COURSE_COLORS.forEachIndexed { index,value ->
                    val palette=coursePalette(value)
                    Surface(selected=color==value,onClick={color=value},modifier=Modifier.size(48.dp).semantics { contentDescription=listOf("鼠尾草绿","薰衣草紫","蜜桃橙","雾蓝","玫瑰粉")[index] },color=palette.first,contentColor=palette.second,shape=CircleShape,border=if(color==value)BorderStroke(2.dp,MaterialTheme.colorScheme.primary) else null) { Box(contentAlignment=Alignment.Center) { if(color==value)Text("✓") } }
                } }
                TextField(notes,{notes=it.take(10000)},Modifier.fillMaxWidth(),label={Text("备注")},colors=fields,minLines=3,shape=ContinuousCornerShape(16.dp))
                fieldError?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            }
        }
        if(discard)AlertDialog(onDismissRequest={discard=false},title={Text("放弃这次修改？")},text={Text("尚未保存的内容会被丢弃。")},confirmButton={TextButton(onClick={discard=false;model.cancelEdit()}) { Text("放弃修改") }},dismissButton={TextButton(onClick={discard=false}) { Text("继续编辑") }})
    }
    if(plan.inline) {
        val back=rememberPredictivePageBack(enabled=!model.busy,route=plan.seed.id,reduced=reduced,sheet=true,preview=!dirty,hasLeft={model.edit==null}) { close() }
        val exitTime = if (reduced || back.progress() >= 1f) 0 else 240
        val panelExit = drawer?.run { Modifier.animateEnterExit(enter=EnterTransition.None,
            exit=slideOutVertically(tween(exitTime,easing=DolphinMotion.standard)) { it }) } ?: Modifier
        val scrimExit = drawer?.run { Modifier.animateEnterExit(enter=EnterTransition.None,
            exit=fadeOut(tween(exitTime))) } ?: Modifier
        var panelHeight by remember { mutableIntStateOf(0) }
        val active = !model.busy && !discard && model.edit != null
        val drag = rememberPanelDrag(panelHeight, active, dirty, ::close)
        val dragState = rememberDraggableState { drag.move(it) }
        val entrance=remember { Animatable(if(reduced)1f else 0f) }
        LaunchedEffect(entrance) { entrance.animateTo(1f,tween(DolphinMotion.SHEET,easing=DolphinMotion.enter)) }
        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        Box(Modifier.fillMaxSize().imePadding().testTag("inline-course-editor")) {
            Box(Modifier.matchParentSize().then(scrimExit).graphicsLayer { alpha=entrance.value*(1f-back.progress())*(1f-drag.fraction) }.background(MaterialTheme.colorScheme.scrim.copy(alpha=.32f)).clickable(onClickLabel="关闭课程编辑",onClick=::close))
            Surface(
                modifier=Modifier.align(Alignment.BottomCenter).then(panelExit).then(back.foreground)
                    .offset { IntOffset(0, drag.offset.toInt()) }
                    .nestedScroll(drag)
                    .draggable(dragState, Orientation.Vertical, enabled=active, onDragStopped={ drag.release(it) }).windowInsetsPadding(insets.only(WindowInsetsSides.Bottom))
                    .fillMaxWidth().fillMaxHeight(if (imeVisible) 1f else .83f).testTag("inline-course-panel")
                    .onSizeChanged { panelHeight = it.height }
                    .offset { IntOffset(0, if (imeVisible) 0 else (panelHeight * (1f - entrance.value)).toInt()) },

                shape=BottomSheetDefaults.ExpandedShape,
                color=MaterialTheme.colorScheme.surface,
            ) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    BottomSheetDefaults.DragHandle(Modifier.testTag("course-drag-handle"))
                    editor(Modifier.fillMaxSize())
                }
            }
        }
    } else Dialog(onDismissRequest={close()},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false,dismissOnBackPress=false)) {
        SystemBarAppearance()
        val back=rememberPredictivePageBack(enabled=!model.busy,route=plan.seed.id,reduced=reduced) { close() }
        editor(Modifier.fillMaxSize().imePadding().then(back.foreground))
    }
}

@Composable
internal fun EditorField(label: String,value: String,onChange: (String)->Unit,limit: Int,modifier: Modifier=Modifier) {
    OutlinedTextField(value,{onChange(it.take(limit))},modifier.fillMaxWidth(),label={Text(label)},singleLine=true,shape=ContinuousCornerShape(16.dp))
}


// Keep the editor in the activity window so the IME insets are applied only once.
@Composable
private fun rememberPanelDrag(height: Int, active: Boolean, dirty: Boolean, close: () -> Unit): PanelDrag {
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { 900.dp.toPx() }
    val latestClose by rememberUpdatedState(close)
    val drag = remember(scope,threshold) { PanelDrag(scope,threshold) { latestClose() } }
    SideEffect {
        drag.height = height
        drag.enabled = active
        drag.confirm = dirty
    }
    return drag
}

private class PanelDrag(
    val scope: kotlinx.coroutines.CoroutineScope,
    val threshold: Float,
    val close: () -> Unit,
) : NestedScrollConnection {
    var height = 0
    var enabled = true
    var confirm = false
    var offset by mutableFloatStateOf(0f)
        private set
    val fraction get() = offset / height.coerceAtLeast(1)
    private var settling: Job? = null

    fun move(delta: Float): Float {
        if (!enabled || height == 0) return 0f
        settling?.cancel()
        val before = offset
        offset = (before + delta).coerceIn(0f,height.toFloat())
        return offset - before
    }

    fun release(velocity: Float) {
        if (offset <= 0f) return
        if (enabled && (velocity > threshold || (fraction >= .35f && velocity > -threshold))) {
            close()
            if (!confirm) return
        }
        settling?.cancel()
        settling = scope.launch {
            animate(offset,0f,animationSpec=tween(190,easing=DolphinMotion.standard)) { v,_ -> offset=v }
        }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && available.y < 0f && offset > 0f)
            Offset(0f,move(available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && available.y > 0f)
            Offset(0f,move(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (offset <= 0f) return Velocity.Zero
        release(available.y)
        return Velocity(0f,available.y)
    }
}
