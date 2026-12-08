package com.dolphin.schedule.calendar

import com.dolphin.schedule.domain.Schedule
import com.dolphin.schedule.domain.courseDates
import com.dolphin.schedule.domain.firstMonday
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal enum class CalendarScope(val title: String) {
    COURSE("单门课程"), WEEK("本周课程"), TERM("整个学期")
}

internal data class CalendarOccurrence(
    val courseId: String,val date: LocalDate,val title: String,val location: String,val description: String,
    val startMillis: Long,val endMillis: Long,val zone: ZoneId,
)

internal data class CalendarImportPlan(val occurrences: List<CalendarOccurrence>,val skipped: Int)

internal fun planCalendarImport(
    schedule: Schedule,scope: CalendarScope,today: LocalDate,zone: ZoneId,courseId: String?=null,
): CalendarImportPlan {
    val monday=firstMonday(today.toString())
    val weekEnd=monday.plusDays(6)
    val termStart=firstMonday(schedule.term.startDate)
    val termEnd=termStart.plusWeeks(schedule.term.weeks.toLong()).minusDays(1)
    var skipped=0
    val occurrences=buildList {
        schedule.courses.asSequence().filter { scope!=CalendarScope.COURSE || it.id==courseId }.forEach { course ->
            val dates=courseDates(course,schedule).asSequence().filter { date ->
                (course.specificDate!=null || date in termStart..termEnd) && when(scope) {
                    CalendarScope.COURSE -> true
                    CalendarScope.WEEK -> date in monday..weekEnd
                    CalendarScope.TERM -> date in termStart..termEnd
                }
            }
            val start=schedule.periods.getOrNull(course.start-1)?.start?.takeIf(String::isNotBlank)?.let(LocalTime::parse)
            val end=schedule.periods.getOrNull(course.end-1)?.end?.takeIf(String::isNotBlank)?.let(LocalTime::parse)
            val description=listOf(course.teacher,course.notes).filter(String::isNotBlank).joinToString("\n")
            dates.forEach { date ->
                if(start==null || end==null)skipped++
                else {
                    val from=calendarInstant(date,start,zone)
                    val to=calendarInstant(date,end,zone)
                    if(from==null || to==null || to<=from)skipped++
                    else add(CalendarOccurrence(course.id,date,course.name,course.room,description,from,to,zone))
                }
            }
        }
    }.sortedBy { it.startMillis }
    return CalendarImportPlan(occurrences,skipped)
}

private fun calendarInstant(date: LocalDate,time: LocalTime,zone: ZoneId): Long? {
    val local=date.atTime(time)
    val offset=zone.rules.getValidOffsets(local).firstOrNull() ?: return null
    return local.toInstant(offset).toEpochMilli()
}
