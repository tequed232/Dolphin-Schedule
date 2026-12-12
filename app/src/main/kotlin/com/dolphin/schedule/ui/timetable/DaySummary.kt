package com.dolphin.schedule.ui.timetable

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dolphin.schedule.R
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.DolphinViewModel
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

@Composable
internal fun DaySummary(date: LocalDate,now: LocalDateTime,courses: List<Course>,data: AppData) {
    val colors=MaterialTheme.colorScheme
    val delta=ChronoUnit.DAYS.between(now.toLocalDate(),date)
    val relative=when(delta) {
        0L -> "今天"
        1L -> "明天"
        -1L -> "昨天"
        else -> if(delta>0)"$delta 天后" else "${-delta} 天前"
    }
    val lunar=remember(date) { lunarDate(date) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    Column(Modifier.fillMaxWidth().padding(horizontal=6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=44.dp).clickable { expanded=!expanded }
            .semantics { stateDescription=if(expanded)"已展开" else "已收起" },
            verticalAlignment=Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("$relative ${date.monthValue}月${date.dayOfMonth}日",style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold)
                Text(lunar,style=MaterialTheme.typography.labelLarge,color=colors.onSurfaceVariant)
            }
            Text(if(delta==0L)"今日安排" else "当日安排",style=MaterialTheme.typography.labelLarge,color=colors.onSurfaceVariant)
            HomeSymbol(HomeIcon.NEXT,Modifier.size(18.dp).rotate(if(expanded)-90f else 90f),colors.onSurfaceVariant)
        }
        if(expanded) {
            val spans=remember(courses,data.schedule.periods) {
                courses.mapNotNull { c ->
                    val from=minutes(data.schedule.periods[c.start-1].start) ?: return@mapNotNull null
                    val to=minutes(data.schedule.periods[c.end-1].end) ?: return@mapNotNull null
                    from to to
                }
            }
            val first=minOf(8,(spans.minOfOrNull { it.first } ?: 480)/60)
            val last=maxOf(22,((spans.maxOfOrNull { it.second } ?: 1320)+59)/60)
            val step=if(last-first>16)3 else 2
            val end=first+((last-first+step-1)/step)*step
            Column(Modifier.testTag("day-occupancy").padding(bottom=6.dp)) {
                Canvas(Modifier.fillMaxWidth().height(16.dp).padding(horizontal=10.dp)) {
                    fun x(m: Int)=size.width*(m-first*60)/(60*(end-first))
                    fun bar(a: Int,b: Int,color: androidx.compose.ui.graphics.Color) {
                        val inset=minOf(3.dp.toPx(),(x(b)-x(a))/2)
                        drawLine(color,Offset(x(a)+inset,center.y),Offset(x(b)-inset,center.y),6.dp.toPx(),StrokeCap.Round)
                    }
                    bar(first*60,end*60,colors.onSurface.copy(alpha=.13f))
                    spans.forEach { (a,b) -> bar(a,b,colors.secondary) }
                    val minute=now.hour*60+now.minute
                    if(delta==0L && data.settings.showCurrentTimeLine && minute in first*60..end*60) {
                        drawLine(colors.surface,Offset(x(minute),1.dp.toPx()),Offset(x(minute),size.height-1.dp.toPx()),4.dp.toPx())
                        drawLine(colors.primary,Offset(x(minute),1.dp.toPx()),Offset(x(minute),size.height-1.dp.toPx()),2.dp.toPx())
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    for(hour in first..end step step) Box(Modifier.width(20.dp),contentAlignment=Alignment.Center) {
                        if(hour<=24)Text(hour.toString(),fontSize=11.sp,lineHeight=15.sp,color=colors.onSurfaceVariant,maxLines=1)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DayCourseRow(course: Course,date: LocalDate,data: AppData,model: DolphinViewModel) {
    val colors=MaterialTheme.colorScheme
    val background=colors.surfaceContainerHigh
    var bounds by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val time=if(data.settings.showTimes)course.times(data.schedule) else coursePeriod(course,data.schedule)
    Surface(Modifier.fillMaxWidth().onGloballyPositioned { bounds=it }.courseHold(course.id,
        { model.show(course,date,bounds.courseDetailOrigin(background,20.dp)) },
        { model.startEdit(data,course,day=date,inline=true) }),
        shape=ContinuousCornerShape(20.dp),color=background) {
        Row(Modifier.height(IntrinsicSize.Min).padding(horizontal=14.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxHeight().width(3.dp).background(colors.secondary,CircleShape))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(course.name,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,
                    maxLines=2,overflow=TextOverflow.Ellipsis,color=colors.onSurface)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(time,style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
                    if(course.room.isNotBlank())Text(course.room,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,
                        maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSurfaceVariant)
                    Image(painterResource(R.drawable.app_icon),null,Modifier.size(14.dp).clip(ContinuousCornerShape(4.dp)))
                }
            }
        }
    }
}
