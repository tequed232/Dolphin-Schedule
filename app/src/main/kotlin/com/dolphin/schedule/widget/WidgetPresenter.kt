package com.dolphin.schedule.widget

import com.dolphin.schedule.domain.Course
import com.dolphin.schedule.domain.Schedule
import com.dolphin.schedule.domain.courseDates
import com.dolphin.schedule.domain.coursePeriod
import com.dolphin.schedule.domain.coursesOn
import com.dolphin.schedule.domain.firstMonday
import com.dolphin.schedule.domain.homeCourse
import com.dolphin.schedule.domain.weekOf
import com.dolphin.schedule.domain.weekdayLabel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

internal enum class WidgetKind(val step: Long) { NEXT(0), DAY(1), WEEK(7) }
internal val firstWidgetDate: LocalDate=LocalDate.of(1900,1,1)
internal val lastWidgetDate: LocalDate=LocalDate.of(9999,12,31)
internal data class WidgetCourse(val id: String,val name: String,val room: String,val time: String,val date: LocalDate)
internal data class WidgetDay(val date: LocalDate,val label: String,val courses: List<WidgetCourse>)
internal data class WidgetSnapshot(val heading: String,val teachingWeek: Int?,val days: List<WidgetDay>)

internal fun widgetDate(kind: WidgetKind,date: LocalDate): LocalDate =
    if(kind==WidgetKind.WEEK)firstMonday(date.toString()) else date

internal fun widgetSnapshot(schedule: Schedule,kind: WidgetKind,date: LocalDate,now: LocalDateTime): WidgetSnapshot {
    fun present(course: Course,on: LocalDate): WidgetCourse {
        val start=schedule.periods.getOrNull(course.start-1)?.start.orEmpty()
        val end=schedule.periods.getOrNull(course.end-1)?.end.orEmpty()
        val time=if(start.isBlank() || end.isBlank())coursePeriod(course,schedule) else "$start—$end"
        return WidgetCourse(course.id,course.name,course.room,time,on)
    }
    val monday=widgetDate(kind,date)
    val week=weekOf(monday,schedule.term.startDate).takeIf { it in 1..schedule.term.weeks }
    if(kind==WidgetKind.NEXT) {
        val today=now.toLocalDate()
        val active=homeCourse(schedule,today,now)
        if(active!=null)return WidgetSnapshot(active.title,week,listOf(WidgetDay(today,"",listOf(present(active.course,today)))))
        val future=schedule.courses.asSequence()
            .filter { it.start in 1..schedule.periods.size && it.end in it.start..schedule.periods.size }
            .mapNotNull { course ->
                val next=courseDates(course,schedule).firstOrNull { it>today && it<=lastWidgetDate }
                next?.let { it to course }
            }.minWithOrNull(compareBy({it.first},{it.second.start},{it.second.id}))
        return if(future==null)WidgetSnapshot("下一节课",week,emptyList())
        else WidgetSnapshot("下一节课",week,listOf(WidgetDay(future.first,"",listOf(present(future.second,future.first)))))
    }
    val days=(0L..if(kind==WidgetKind.WEEK)6L else 0L).map(monday::plusDays)
        .filter { it<=lastWidgetDate }.map { on ->
            WidgetDay(on,"${weekdayLabel(on.dayOfWeek.value)} ${on.monthValue}/${on.dayOfMonth}",coursesOn(schedule,on).map { present(it,on) })
        }
    return WidgetSnapshot(if(kind==WidgetKind.WEEK)"周课表" else "日课表",week,days)
}

internal fun nextWidgetRefresh(schedule: Schedule,now: LocalDateTime): LocalDateTime {
    val startOfTomorrow=now.toLocalDate().plusDays(1).atStartOfDay()
    val boundaries=coursesOn(schedule,now.toLocalDate()).flatMap { course ->
        listOf(schedule.periods[course.start-1].start,schedule.periods[course.end-1].end)
    }
    return boundaries.asSequence().filter(String::isNotBlank).map(LocalTime::parse)
        .map { now.toLocalDate().atTime(it) }.filter { it>now }.minOrNull() ?: startOfTomorrow
}
