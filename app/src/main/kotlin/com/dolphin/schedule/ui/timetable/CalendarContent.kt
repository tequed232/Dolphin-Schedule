@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.dolphin.schedule.ui.timetable

import android.icu.util.ChineseCalendar
import android.icu.util.Calendar
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.CalendarMode
import com.dolphin.schedule.ui.DolphinViewModel
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

// 跨标签复用日期文字。日期换算固定使用上海时区，与课表和用户设置无关。
private val lunarLabels=object: android.util.LruCache<LocalDate,String>(128) {
    override fun create(key: LocalDate)=lunar(key)
}

private fun lunar(date: LocalDate): String {
    val cal=ChineseCalendar(android.icu.util.TimeZone.getTimeZone("Asia/Shanghai"))
    cal.timeInMillis=date.atTime(12,0).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
    val day=cal.get(Calendar.DAY_OF_MONTH)
    val month=cal.get(Calendar.MONTH)+1
    val festival=when(date.monthValue*100+date.dayOfMonth) {
        101 -> "元旦"
        501 -> "劳动节"
        1001 -> "国庆节"
        else -> null
    }
    if(festival!=null)return festival
    if(cal.get(Calendar.IS_LEAP_MONTH)==0)when(month*100+day) {
        101 -> return "春节"
        115 -> return "元宵"
        505 -> return "端午"
        815 -> return "中秋"
    }
    solarTerm(date)?.let { return it }
    return when(day) {
        1 -> "正二三四五六七八九十冬腊"[month-1]+"月"
        10 -> "初十"
        20 -> "二十"
        30 -> "三十"
        else -> listOf("初","十","廿")[day/10]+"十一二三四五六七八九"[day%10]
    }
}

@Composable
internal fun CalendarContent(data: AppData,model: DolphinViewModel,clearance: Dp) {
    val date=model.selectedDate
    val mode=model.calendarMode
    val monthly=mode==CalendarMode.MONTH
    val start=YearMonth.of(1900,1)
    val index=(date.year-1900)*12+date.monthValue-1
    val months=rememberLazyListState(index)
    var displayedIndex by remember(months) { mutableIntStateOf(index) }
    val visible=if(monthly)start.plusMonths(displayedIndex.toLong()) else YearMonth.from(date)
    val colors=MaterialTheme.colorScheme
    val week=weekOf(if(monthly && visible!=YearMonth.from(date))visible.atDay(1) else date,data.schedule.term.startDate)
    val days=remember(date) { val monday=firstMonday(date.toString());(0..6).map { monday.plusDays(it.toLong()) } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${visible.year}年${visible.monthValue}月",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                Text(mode.title+" · "+if(week in 1..data.schedule.term.weeks)"第 $week 周" else "学期外",style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
            }
            if(!monthly)ViewPicker(model)
            QuickTools(data,model)
        }
        if(monthly) {
            var anchor by rememberSaveable { mutableStateOf(date.toString()) }
            var request by rememberSaveable { mutableIntStateOf(model.todayRequest) }
            LaunchedEffect(date,model.todayRequest) {
                if(anchor!=date.toString() || request!=model.todayRequest) {
                    months.scrollToItem(index)
                    anchor=date.toString()
                    request=model.todayRequest
                }
                snapshotFlow { months.firstVisibleItemIndex }.collect { displayedIndex=it }
            }
            Row(Modifier.padding(horizontal=8.dp)) { WeekNames.forEach { Box(Modifier.weight(1f),contentAlignment=Alignment.Center) { Text(it,style=MaterialTheme.typography.labelMedium) } } }
            LazyColumn(Modifier.testTag("calendar-months"),state=months,contentPadding=PaddingValues(bottom=clearance)) {
                items((10000-1900)*12,key={it}) { n ->
                    val month=start.plusMonths(n.toLong())
                    Text("${month.monthValue}月",Modifier.padding(16.dp),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=if(month==YearMonth.now())colors.secondary else colors.onSurface)
                    HorizontalDivider()
                    val offset=month.atDay(1).dayOfWeek.value-1
                    repeat((offset+month.lengthOfMonth()+6)/7) { row ->
                        Row(Modifier.padding(horizontal=8.dp,vertical=4.dp)) {
                            repeat(7) { col ->
                                val num=row*7+col-offset+1
                                if(num !in 1..month.lengthOfMonth())Spacer(Modifier.weight(1f))
                                else DateCell(month.atDay(num),model,data,Modifier.weight(1f),true)
                            }
                        }
                    }
                }
            }
        } else {
            val weekly=mode==CalendarMode.WEEK
            Column(Modifier.fillMaxSize().pointerInput(date,mode) {
                var dx=0f
                detectHorizontalDragGestures(onDragStart={dx=0f},onDragEnd={
                    if(abs(dx)>54.dp.toPx())model.moveDate((if(dx<0)1L else -1L)*(if(weekly)7 else 1))
                }) { change,amount -> change.consume();dx+=amount }
            }) {
                Row(Modifier.padding(start=if(weekly)46.dp else 8.dp,end=8.dp,bottom=10.dp)) {
                    days.forEach { day ->
                        if(day.year>9999)Spacer(Modifier.weight(1f)) else Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(WeekNames[day.dayOfWeek.value-1].last().toString(),style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                            DateCell(day,model,data,Modifier.fillMaxWidth(),false)
                        }
                    }
                }
                when(mode) {
                    CalendarMode.WEEK,CalendarMode.TIME -> Timeline(data,model,if(weekly)days else listOf(date),clearance)
                    else -> Agenda(data,model,clearance,mode==CalendarMode.TASKS)
                }
            }
        }
    }
}

@Composable
private fun DateCell(day: LocalDate,model: DolphinViewModel,data: AppData,modifier: Modifier,month: Boolean) {
    val courses=remember(day,data.schedule) { coursesOn(data.schedule,day) }
    val tasks=remember(day,data.tasks) { data.tasks.count { it.date==day.toString() && !it.done } }
    val selected=model.selectedDate==day
    val colors=MaterialTheme.colorScheme
    Column(modifier.clickable { model.selectDate(day);if(month)model.showCalendar(CalendarMode.AGENDA) }.semantics {
        this.selected=selected
        contentDescription="$day · ${courses.size} 门课 · $tasks 项待办"
    },horizontalAlignment=Alignment.CenterHorizontally) {
        Column(Modifier.background(if(selected)colors.primaryContainer else Color.Transparent,CircleShape).sizeIn(minWidth=42.dp,minHeight=48.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
            Text(day.dayOfMonth.toString(),fontWeight=if(selected || day==LocalDate.now())FontWeight.Bold else FontWeight.Medium,fontSize=18.sp,color=when { selected -> colors.onPrimaryContainer;day==LocalDate.now() -> colors.secondary;else -> colors.onSurface })
            Text(lunarLabels.get(day).orEmpty(),fontSize=10.sp,lineHeight=13.sp,maxLines=1,color=if(selected)colors.onPrimaryContainer else colors.onSurfaceVariant)
        }
        val total=courses.size+tasks
        if(month) {
            val label=when { total==0 -> "";total>1 -> "还有${total}项";tasks>0 -> "待办";else -> courses.first().name }
            Box(Modifier.fillMaxWidth().padding(1.dp).background(if(total==0)Color.Transparent else colors.secondaryContainer,ContinuousCornerShape(6.dp)).padding(2.dp),contentAlignment=Alignment.Center) {
                Text(label,fontSize=9.sp,lineHeight=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSecondaryContainer)
            }
        } else Box(Modifier.padding(top=4.dp).size(5.dp).background(if(total>0)colors.secondary else Color.Transparent,CircleShape))
    }
}

private fun minutes(text: String)=text.takeIf { it.isNotBlank() }?.let { LocalTime.parse(it).toSecondOfDay()/60 }
private fun Course.times(s: Schedule): String {
    val first=s.periods[start-1].start
    val last=s.periods[end-1].end
    return if(first.isBlank() || last.isBlank())coursePeriod(this,s) else "$first – $last"
}

@Composable
private fun Timeline(data: AppData,model: DolphinViewModel,days: List<LocalDate>,clearance: Dp) {
    val schedule=data.schedule
    val now=rememberTimetableNow()
    val colors=MaterialTheme.colorScheme
    val weekly=days.size>1
    val scroll=rememberScrollState()
    val first=(schedule.periods.mapNotNull { minutes(it.start) }.minOrNull() ?: 480)/60
    val last=((schedule.periods.mapNotNull { minutes(it.end) }.maxOrNull() ?: 1320)+59)/60
    val start=minOf(8,first)*60
    val end=maxOf(20,last)*60
    val tasks=remember(data.tasks,days) { data.tasks.filter { task -> !task.done && days.any { it.toString()==task.date } } }
    if(tasks.isNotEmpty())Row(Modifier.padding(horizontal=8.dp)) {
        Text("全天",Modifier.width(38.dp),style=MaterialTheme.typography.labelSmall)
        days.forEach { day ->
            val items=tasks.filter { it.date==day.toString() }
            Text(if(items.size>1)"${items.size}项" else items.firstOrNull()?.title.orEmpty(),Modifier.weight(1f).clickable { if(day.year<=9999){model.selectDate(day);model.showCalendar(CalendarMode.TASKS)} },maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.secondary,style=MaterialTheme.typography.labelSmall)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal=8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(((end-start)*1.65f+24f).dp).testTag("calendar-timeline")) {
            val width=(maxWidth-38.dp)/days.size
            fun y(t: Int)=((t-start)*1.65f+12f).dp
            for(t in start..end step 60) {
                Text("%02d:00".format(t/60),Modifier.offset(y=y(t)-8.dp),fontSize=10.sp,lineHeight=16.sp,color=colors.onSurfaceVariant)
                HorizontalDivider(Modifier.offset(x=38.dp,y=y(t)).width(maxWidth-38.dp),color=colors.outlineVariant)
            }
            days.forEachIndexed { i,date ->
                val x=38.dp+width*i
                if(weekly)VerticalDivider(Modifier.offset(x=x),color=colors.outlineVariant)
                val placements=remember(schedule,date) { positionCourses(coursesOn(schedule,date)) }
                placements.forEach { p -> key(date,p.course.id) {
                    val c=p.course
                    val from=minutes(schedule.periods[c.start-1].start)
                    val to=minutes(schedule.periods[c.end-1].end)
                    if(from!=null && to!=null) {
                        val w=width/p.lanes
                        val where=Modifier.offset(x=x+w*p.lane,y=y(from)).width(w).height((y(to)-y(from)).coerceAtLeast(1.dp)).padding(1.dp)
                        EventTile(c,schedule,where,weekly,{model.show(c,date)},{model.startEdit(data,c,day=date,inline=true)})
                    }
                } }
            }
            val minute=now.hour*60+now.minute
            if(data.settings.showCurrentTimeLine && now.toLocalDate() in days && minute in start..end) {
                HorizontalDivider(Modifier.offset(y=y(minute)),thickness=2.dp,color=colors.secondary)
                Text(now.toLocalTime().toString().take(5),Modifier.offset(y=y(minute)-9.dp).background(colors.secondary,ContinuousCornerShape(6.dp)).padding(horizontal=2.dp),fontSize=10.sp,lineHeight=18.sp,color=colors.onSecondary)
            }
        }
        val missing=days.flatMap { day -> coursesOn(schedule,day).filter { schedule.periods[it.start-1].start.isBlank() || schedule.periods[it.end-1].end.isBlank() }.map { day to it } }
        missing.forEach { (date,c) -> TextButton({model.show(c,date)}) { Text("$date · ${c.name} · 时间待定") } }
        Spacer(Modifier.height(clearance))
    }
}

@Composable
private fun EventTile(course: Course,schedule: Schedule,modifier: Modifier,narrow: Boolean,click: ()->Unit,hold: ()->Unit) {
    val palette=coursePalette(course.color)
    val (title,detail,caption)=com.dolphin.schedule.ui.common.eventInk(palette.second)
    Surface(modifier.courseHold(course.id,click,hold),shape=ContinuousCornerShape(if(narrow)6.dp else 16.dp),color=palette.first,contentColor=palette.second) {
        Row(Modifier.padding(if(narrow)3.dp else 10.dp)) {
            if(!narrow)Box(Modifier.fillMaxHeight().width(3.dp).background(palette.second,CircleShape))
            Column(Modifier.padding(start=if(narrow)0.dp else 10.dp)) {
                Text(course.name,color=title,fontSize=if(narrow)11.sp else 16.sp,lineHeight=if(narrow)14.sp else 22.sp,fontWeight=FontWeight.SemiBold,maxLines=if(narrow)6 else 2,overflow=TextOverflow.Ellipsis)
                Text(course.times(schedule),color=detail,fontWeight=FontWeight.Medium,fontSize=if(narrow)10.sp else 13.sp,lineHeight=if(narrow)13.sp else 18.sp)
                if(course.room.isNotBlank())Text(course.room,color=caption,fontSize=if(narrow)10.sp else 13.sp,lineHeight=if(narrow)13.sp else 18.sp)
            }
        }
    }
}

@Composable
private fun Agenda(data: AppData,model: DolphinViewModel,clearance: Dp,tasksOnly: Boolean) {
    val date=model.selectedDate
    val schedule=data.schedule
    val courses=remember(schedule,date) { coursesOn(schedule,date) }
    val tasks=remember(data.tasks,date) { data.tasks.filter { it.date==date.toString() }.sortedBy { it.done } }
    val colors=MaterialTheme.colorScheme
    val now=rememberTimetableNow()
    var expanded by rememberSaveable { mutableStateOf(true) }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=clearance),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("${date.monthValue}月${date.dayOfMonth}日  ·  "+WeekNames[date.dayOfWeek.value-1],Modifier.weight(1f),fontWeight=FontWeight.Bold)
                if(!tasksOnly)TextButton({expanded=!expanded}) { Text(if(expanded)"当日安排  ⌃" else "当日安排  ⌄") }
            }
        }
        if(!tasksOnly && expanded)item {
            val spans=courses.mapNotNull { c ->
                val a=minutes(schedule.periods[c.start-1].start)
                val b=minutes(schedule.periods[c.end-1].end)
                if(a==null || b==null)null else a to b
            }
            val start=minOf(8,(spans.minOfOrNull { it.first } ?: 480)/60)
            val end=maxOf(18,((spans.maxOfOrNull { it.second } ?: 1080)+59)/60)
            Canvas(Modifier.fillMaxWidth().height(16.dp).padding(horizontal=6.dp)) {
                fun x(m: Int)=size.width*(m-start*60)/(60*(end-start))
                fun bar(a: Int,b: Int,color: Color)=drawLine(color,Offset(x(a),center.y),Offset(x(b),center.y),6.dp.toPx(),StrokeCap.Round)
                bar(start*60,end*60,colors.surfaceContainerHighest)
                spans.forEach { bar(it.first,it.second,colors.secondary) }
                val time=now.hour*60+now.minute
                if(date==now.toLocalDate() && time in start*60..end*60)drawLine(colors.primary,Offset(x(time),0f),Offset(x(time),size.height),2.dp.toPx())
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                repeat(6) { Text((start+(end-start)*it/5).toString(),style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant) }
            }
            Spacer(Modifier.height(12.dp))
        }
        if(!tasksOnly)items(courses,key={"course-"+it.id}) { c ->
            val past=date<now.toLocalDate() || (date==now.toLocalDate() && (minutes(schedule.periods[c.end-1].end) ?: 1440)<now.hour*60+now.minute)
            EventTile(c,schedule,Modifier.fillMaxWidth().height(IntrinsicSize.Min).graphicsLayer { alpha=if(past).65f else 1f },false,{model.show(c,date)},{model.startEdit(data,c,day=date,inline=true)})
        }
        items(tasks,key={"task-"+it.id}) { task ->
            Surface(Modifier.fillMaxWidth().combinedClickable(onClick={model.taskEdit=task},onLongClick={model.taskEdit=task}),shape=ContinuousCornerShape(20.dp)) {
                Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(task.done,{ done -> model.change { old -> old.copy(tasks=old.tasks.map { if(it.id==task.id)it.copy(done=done) else it }) } },enabled=!model.busy)
                    Text(task.title,color=if(task.done)colors.onSurfaceVariant else colors.onSurface)
                }
            }
        }
        if(tasks.isEmpty() && (tasksOnly || courses.isEmpty()))item {
            Text(if(tasksOnly)"这一天还没有待办" else "这一天还没有安排",Modifier.padding(vertical=24.dp),color=colors.onSurfaceVariant)
        }
    }
}
