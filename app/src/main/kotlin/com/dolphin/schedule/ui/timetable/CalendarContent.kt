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
import androidx.compose.ui.graphics.Color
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

private fun chineseCalendar(date: LocalDate): ChineseCalendar {
    val cal=ChineseCalendar(android.icu.util.TimeZone.getTimeZone("Asia/Shanghai"))
    cal.timeInMillis=date.atTime(12,0).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
    return cal
}

private fun lunar(date: LocalDate): String {
    val cal=chineseCalendar(date)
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
    return if(day==1)lunarMonth(cal) else lunarDay(day)
}

private fun lunarMonth(cal: ChineseCalendar): String =
    (if(cal.get(Calendar.IS_LEAP_MONTH)==1)"闰" else "") +
        listOf("正","二","三","四","五","六","七","八","九","十","十一","腊")[cal.get(Calendar.MONTH)]+"月"

private fun lunarDay(day: Int)=when(day) {
    10 -> "初十"
    20 -> "二十"
    30 -> "三十"
    else -> listOf("初","十","廿")[day/10]+"十一二三四五六七八九"[day%10]
}

internal fun lunarDate(date: LocalDate): String {
    val cal=chineseCalendar(date)
    return "农历"+lunarMonth(cal)+lunarDay(cal.get(Calendar.DAY_OF_MONTH))
}

@Composable
internal fun CalendarContent(data: AppData,model: DolphinViewModel,clearance: Dp,mode: CalendarMode) {
    val date=model.selectedDate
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
            if(!monthly)ViewPicker(model,current=mode)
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

            Column(Modifier.fillMaxSize().pointerInput(date,mode) {
                var dx=0f
                detectHorizontalDragGestures(onDragStart={dx=0f},onDragEnd={
                    if(abs(dx)>54.dp.toPx())model.moveDate((if(dx<0)1L else -1L)*7)
                }) { change,amount -> change.consume();dx+=amount }
            }) {
                Row(Modifier.padding(start=46.dp,end=8.dp,bottom=10.dp)) {
                    days.forEach { day ->
                        if(day.year>9999)Spacer(Modifier.weight(1f)) else Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(WeekNames[day.dayOfWeek.value-1].last().toString(),style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                            DateCell(day,model,data,Modifier.fillMaxWidth(),false)
                        }
                    }
                }
                Timeline(data,model,days,clearance)
            }
        }
    }
}

@Composable
private fun DateCell(day: LocalDate,model: DolphinViewModel,data: AppData,modifier: Modifier,month: Boolean) {
    val courses=remember(day,data.schedule) { coursesOn(data.schedule,day) }

    val selected=model.selectedDate==day
    val colors=MaterialTheme.colorScheme
    Column(modifier.clickable { model.selectDate(day);if(month)model.showCalendar(CalendarMode.DAY) }.semantics {
        this.selected=selected
        contentDescription="$day · ${courses.size} 门课"
    },horizontalAlignment=Alignment.CenterHorizontally) {
        Column(Modifier.background(if(selected)colors.primaryContainer else Color.Transparent,CircleShape).sizeIn(minWidth=42.dp,minHeight=48.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
            Text(day.dayOfMonth.toString(),fontWeight=if(selected || day==LocalDate.now())FontWeight.Bold else FontWeight.Medium,fontSize=18.sp,color=when { selected -> colors.onPrimaryContainer;day==LocalDate.now() -> colors.secondary;else -> colors.onSurface })
            Text(lunarLabels.get(day).orEmpty(),fontSize=10.sp,lineHeight=13.sp,maxLines=1,color=if(selected)colors.onPrimaryContainer else colors.onSurfaceVariant)
        }
        val total=courses.size
        if(month) {
            val label=when { total==0 -> "";total>1 -> "还有${total}项";else -> courses.first().name }
            Box(Modifier.fillMaxWidth().padding(1.dp).background(if(total==0)Color.Transparent else colors.secondaryContainer,ContinuousCornerShape(6.dp)).padding(2.dp),contentAlignment=Alignment.Center) {
                Text(label,fontSize=9.sp,lineHeight=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSecondaryContainer)
            }
        } else Box(Modifier.padding(top=4.dp).size(5.dp).background(if(total>0)colors.secondary else Color.Transparent,CircleShape))
    }
}

internal fun minutes(text: String)=text.takeIf { it.isNotBlank() }?.let { LocalTime.parse(it).toSecondOfDay()/60 }
internal fun Course.times(s: Schedule): String {
    val first=s.periods[start-1].start
    val last=s.periods[end-1].end
    return if(first.isBlank() || last.isBlank())coursePeriod(this,s) else "$first – $last"
}

@Composable
private fun Timeline(data: AppData,model: DolphinViewModel,days: List<LocalDate>,clearance: Dp) {
    val schedule=data.schedule
    val now=rememberTimetableNow()
    val colors=MaterialTheme.colorScheme

    val scroll=rememberScrollState()
    val first=(schedule.periods.mapNotNull { minutes(it.start) }.minOrNull() ?: 480)/60
    val last=((schedule.periods.mapNotNull { minutes(it.end) }.maxOrNull() ?: 1320)+59)/60
    val start=minOf(8,first)*60
    val end=maxOf(20,last)*60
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
                VerticalDivider(Modifier.offset(x=x),color=colors.outlineVariant)
                val placements=remember(schedule,date) { positionCourses(coursesOn(schedule,date)) }
                placements.forEach { p -> key(date,p.course.id) {
                    val c=p.course
                    val from=minutes(schedule.periods[c.start-1].start)
                    val to=minutes(schedule.periods[c.end-1].end)
                    if(from!=null && to!=null) {
                        val w=width/p.lanes
                        val where=Modifier.offset(x=x+w*p.lane,y=y(from)).width(w).height((y(to)-y(from)).coerceAtLeast(1.dp)).padding(1.dp)
                        EventTile(c,schedule,where,{model.show(c,date)},{model.startEdit(data,c,day=date,inline=true)})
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
private fun EventTile(course: Course,schedule: Schedule,modifier: Modifier,click: ()->Unit,hold: ()->Unit) {
    val palette=coursePalette(course.color)
    val (title,detail,caption)=com.dolphin.schedule.ui.common.eventInk(palette.second)
    Surface(modifier.courseHold(course.id,click,hold),shape=ContinuousCornerShape(6.dp),color=palette.first,contentColor=palette.second) {
        Row(Modifier.padding(3.dp)) {

            Column(Modifier.padding(start=0.dp)) {
                Text(course.name,color=title,fontSize=11.sp,lineHeight=14.sp,fontWeight=FontWeight.SemiBold,maxLines=6,overflow=TextOverflow.Ellipsis)
                Text(course.times(schedule),color=detail,fontWeight=FontWeight.Medium,fontSize=10.sp,lineHeight=13.sp)
                if(course.room.isNotBlank())Text(course.room,color=caption,fontSize=10.sp,lineHeight=13.sp)
            }
        }
    }
}
