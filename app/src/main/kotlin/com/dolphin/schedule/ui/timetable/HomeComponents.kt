package com.dolphin.schedule.ui.timetable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.draw.rotate
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dolphin.schedule.R
import com.dolphin.schedule.ui.common.DolphinSymbol
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.DolphinViewModel
import java.time.*
import java.time.format.DateTimeFormatter

internal val WeekNames=listOf("周一","周二","周三","周四","周五","周六","周日")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeHeader(data: AppData,model: DolphinViewModel,weekly: Boolean) {
    var calendar by rememberSaveable { mutableStateOf(false) }
    val date=model.selectedDate
    val week=weekOf(date,data.schedule.term.startDate)
    val browsingEnabled=!weekly || model.layout.selectedId==null
    val colors=MaterialTheme.colorScheme
    Surface(color=if(weekly)colors.surface else androidx.compose.ui.graphics.Color.Transparent,shape=ContinuousCornerShape(24.dp),modifier=Modifier.fillMaxWidth().testTag("home-header")) {
        Column(Modifier.padding(if(weekly)8.dp else 0.dp),verticalArrangement=Arrangement.spacedBy(if(weekly)0.dp else 4.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                TextButton(onClick={calendar=true},enabled=browsingEnabled,modifier=Modifier.weight(1f).semantics { contentDescription="选择日期" },shape=ContinuousCornerShape(0.dp),contentPadding=PaddingValues(vertical=6.dp),colors=ButtonDefaults.textButtonColors(contentColor=colors.onSurface)) {
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            if(!weekly)Image(
                                painter=painterResource(R.drawable.app_icon),
                                contentDescription=null,
                                modifier=Modifier.size(28.dp).clip(ContinuousCornerShape(8.dp)),
                            )
                            Text(if(weekly)(if(week in 1..data.schedule.term.weeks)"第 $week 周" else "学期外")+" ${WeekNames[date.dayOfWeek.value-1]}" else date.format(DateTimeFormatter.ofPattern("M月d日")),fontSize=if(weekly)20.sp else 30.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(if(weekly)date.format(DateTimeFormatter.ofPattern("yyyy/M/d")) else "星期${"一二三四五六日"[date.dayOfWeek.value-1]} · ${coursesOn(data.schedule,date).size} 门课程",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                            HomeSymbol(HomeIcon.NEXT,Modifier.size(14.dp).rotate(90f),colors.onSurfaceVariant)
                        }
                    }
                }
                QuickTools(data,model,browsingEnabled)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                ViewPicker(model,browsingEnabled)
                Spacer(Modifier.weight(1f))
                IconButton(onClick={model.moveDate(-7)},enabled=browsingEnabled,modifier=Modifier.semantics { contentDescription="上一周" }) { HomeSymbol(HomeIcon.BACK) }
                val monday=firstMonday(date.toString())
                val sunday=monday.plusDays(6)
                val range=DateTimeFormatter.ofPattern("M/d")
                Text("${monday.format(range)} – ${sunday.format(range)}",style=MaterialTheme.typography.labelMedium,
                    color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                IconButton(onClick={model.moveDate(7)},enabled=browsingEnabled,modifier=Modifier.semantics { contentDescription="下一周" }) { HomeSymbol(HomeIcon.NEXT) }
            }
        }
    }
    if(calendar) {
        val picker=rememberDatePickerState(initialSelectedDateMillis=date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),yearRange=1900..9999)
        DatePickerDialog(onDismissRequest={calendar=false},confirmButton={TextButton(onClick={picker.selectedDateMillis?.let { model.selectDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) };calendar=false}) { Text("选择日期") }},dismissButton={TextButton(onClick={calendar=false}) { Text("取消") }}) { DatePicker(picker) }
    }
}

@Composable
internal fun HomeDateStrip(data: AppData,model: DolphinViewModel) {
    val date=model.selectedDate
    val range=remember(data.settings.showWeekend,date.dayOfWeek.value>5) { DateStripRange(data.settings.showWeekend || date.dayOfWeek.value>5) }
    val columns=if(range.showWeekend)7 else 5
    val week=range.indexOf(date)/columns
    val pager=rememberPagerState(initialPage=week,pageCount={ (range.size+columns-1)/columns })
    LaunchedEffect(week,range,model.todayRequest) {
        if(pager.currentPage!=week) {
            if(kotlin.math.abs(pager.currentPage-week)==1)pager.animateScrollToPage(week)
            else pager.scrollToPage(week)
        }
        snapshotFlow { pager.settledPage }.collect { page ->
            if(page!=week) {
                val weekday=model.selectedDate.dayOfWeek.value-1
                model.selectDate(range.dateAt((page*columns+weekday).coerceAtMost(range.size-1)))
            }
        }
    }
    Surface(shape=ContinuousCornerShape(24.dp),color=MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth().testTag("home-date-panel")) {
        Column(Modifier.padding(horizontal=6.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text("${date.year} 年 ${date.monthValue} 月",Modifier.padding(start=8.dp),fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleMedium)
            HorizontalPager(pager,Modifier.fillMaxWidth().testTag("home-date-strip")) { page ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(columns) { column ->
                        val i=page*columns+column
                        if(i>=range.size) {
                            Spacer(Modifier.weight(1f))
                            return@repeat
                        }
                        val day=range.dateAt(i)
                        val selected=day==date
                        Surface(selected=selected,onClick={model.selectDate(day)},
                            modifier=Modifier.weight(1f).padding(horizontal=1.dp).heightIn(min=56.dp).semantics {
                                contentDescription="${day.year}年${day.monthValue}月${day.dayOfMonth}日 ${WeekNames[column]}"
                            },shape=ContinuousCornerShape(16.dp),
                            color=if(selected)MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                            contentColor=if(selected)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) {
                            BoxWithConstraints(contentAlignment=Alignment.Center) {
                                val available=maxWidth.value/LocalDensity.current.fontScale
                                val number=minOf(20f,available*.72f)
                                val label=minOf(12f,available*.46f)
                                Column(Modifier.padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally,
                                    verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                    Text(WeekNames[column],fontSize=label.sp,lineHeight=(label+3).sp,maxLines=1)
                                    Text(day.dayOfMonth.toString().padStart(2,'0'),fontSize=number.sp,lineHeight=(number+2).sp,
                                        maxLines=1,fontWeight=FontWeight.SemiBold,color=if(selected)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                                    val dot=if(selected)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                                    val hasCourse=remember(data.schedule,day) { coursesOn(data.schedule,day).isNotEmpty() }
                                    Canvas(Modifier.size(4.dp)) { if(hasCourse)drawCircle(dot) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NextCourseCard(value: HomeCourse,data: AppData,model: DolphinViewModel) {
    val c=value.course
    val color=MaterialTheme.colorScheme.primaryContainer
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Surface(
        onClick={model.show(c,null,coordinates.courseDetailOrigin(color,24.dp))},
        shape=ContinuousCornerShape(24.dp),
        color=color,
        modifier=Modifier.fillMaxWidth().onGloballyPositioned { coordinates=it }.testTag("home-next-course"),
    ) {
        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Surface(shape=ContinuousCornerShape(16.dp),color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.primary) { Box(Modifier.size(40.dp),contentAlignment=Alignment.Center) { HomeSymbol(HomeIcon.CLOCK) } }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text(value.title,color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.labelMedium)
                Text(c.name,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.onSurface,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(c.room.ifBlank { "教室待填写" },style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if(data.settings.showTimes)Text(data.schedule.periods[c.start-1].start,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.onPrimaryContainer)
                Text("查看详情",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

internal enum class HomeIcon { ADD,CALENDAR,CLOCK,BACK,NEXT,NAVIGATE }

/** 首页和设置共用同一套 24dp 圆角 Material Symbols。 */
@Composable
internal fun HomeSymbol(icon: HomeIcon,modifier: Modifier=Modifier,color: androidx.compose.ui.graphics.Color=LocalContentColor.current) {
    val resource=when(icon) {
        HomeIcon.ADD->R.drawable.ms_add
        HomeIcon.CLOCK->R.drawable.ms_schedule
        HomeIcon.CALENDAR->R.drawable.ms_calendar_month
        HomeIcon.BACK->R.drawable.ms_chevron_left
        HomeIcon.NEXT->R.drawable.ms_chevron_right
        HomeIcon.NAVIGATE->R.drawable.ms_near_me
    }
    DolphinSymbol(resource,modifier,color)
}
