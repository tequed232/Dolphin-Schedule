package com.dolphin.schedule.ui.importing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.domain.Schedule
import com.dolphin.schedule.domain.Course
import com.dolphin.schedule.domain.sectionDescription
import com.dolphin.schedule.domain.weekdayLabel
import com.dolphin.schedule.ui.timetable.HomeIcon
import com.dolphin.schedule.ui.timetable.HomeSymbol
import java.time.LocalDate
import java.time.temporal.ChronoField

private val firstComparisonDate=LocalDate.of(1900,1,1)
private val lastComparisonDate=LocalDate.of(9999,12,31)

internal fun comparisonDates(date: LocalDate,byWeek: Boolean): List<LocalDate> {
    if(!byWeek)return listOf(date)
    val monday=date.with(ChronoField.DAY_OF_WEEK,1)
    return (0L..6L).map(monday::plusDays).filter { it in firstComparisonDate..lastComparisonDate }
}

@Composable
internal fun ComparisonDateNavigation(
    selected: LocalDate,days: List<LocalDate>,byWeek: Boolean,onPickDate: ()->Unit,onNavigate: (LocalDate)->Unit,
) {
    val step=if(byWeek)7L else 1L
    val unit=if(byWeek)"周" else "日"
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        IconButton(
            onClick={onNavigate(selected.minusDays(step).coerceAtLeast(firstComparisonDate))},
            enabled=days.first()>firstComparisonDate,
            modifier=Modifier.semantics { contentDescription="上一$unit" },
        ) { HomeSymbol(HomeIcon.BACK) }
        TextButton(onClick=onPickDate,modifier=Modifier.weight(1f).testTag("schedule-comparison-date")) {
            Text(if(byWeek)"${days.first()} 至 ${days.last()}" else selected.toString(),textAlign=TextAlign.Center)
        }
        IconButton(
            onClick={onNavigate(selected.plusDays(step).coerceAtMost(lastComparisonDate))},
            enabled=days.last()<lastComparisonDate,
            modifier=Modifier.semantics { contentDescription="下一$unit" },
        ) { HomeSymbol(HomeIcon.NEXT) }
    }
}

internal data class ScheduleComparisonDay(val date: LocalDate,val before: List<Course>,val after: List<Course>)

internal fun LazyListScope.scheduleDayComparison(day: ScheduleComparisonDay,before: Schedule,after: Schedule) {
    val date=day.date
    item(key="date-$date") {
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(
                "${date.monthValue}月${date.dayOfMonth}日 · ${weekdayLabel(date.dayOfWeek.value)}",
                modifier=Modifier.semantics { heading() },
                style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,
            )
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ComparisonColumnTitle("更新前",Modifier.weight(1f))
                ComparisonColumnTitle("更新后",Modifier.weight(1f))
            }
        }
    }
    items(maxOf(1,day.before.size,day.after.size),key={ index -> "date-$date-course-$index" }) { index ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            ComparisonCourse(day.before.getOrNull(index),before,Modifier.weight(1f).testTag("comparison-before-$date-$index"),index==0)
            ComparisonCourse(day.after.getOrNull(index),after,Modifier.weight(1f).testTag("comparison-after-$date-$index"),index==0)
        }
    }
}

@Composable
private fun ComparisonColumnTitle(title: String,modifier: Modifier) {
    Text(title,modifier.semantics { heading() },style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
}

@Composable
private fun ComparisonCourse(course: Course?,schedule: Schedule,modifier: Modifier,firstRow: Boolean) {
    if(course==null) {
        Box(modifier) {
            if(firstRow)Text("当天无课",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    Surface(modifier,shape=ContinuousCornerShape(12.dp),color=MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(course.name,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
            Text(sectionDescription(course,schedule),style=MaterialTheme.typography.bodySmall)
            if(course.room.isNotBlank())Text(course.room,style=MaterialTheme.typography.bodySmall)
            if(course.teacher.isNotBlank())Text(course.teacher,style=MaterialTheme.typography.bodySmall)
            if(course.temporary)Text("临时课程",style=MaterialTheme.typography.labelSmall)
        }
    }
}
