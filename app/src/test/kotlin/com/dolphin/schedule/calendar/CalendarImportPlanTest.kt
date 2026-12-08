package com.dolphin.schedule.calendar

import com.dolphin.schedule.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarImportPlanTest {
    @Test fun daylightSavingGapDoesNotSilentlyRescheduleACourse() {
        val date=LocalDate.parse("2026-03-08")
        val course=Course(name="合成课程",day=7,start=1,end=1,weeks=listOf(1),specificDate=date.toString(),temporary=true)
        val schedule=defaultSchedule().copy(courses=listOf(course),periods=listOf(Period("02:10","03:30")))
        val plan=planCalendarImport(schedule,CalendarScope.WEEK,date,ZoneId.of("America/New_York"))
        assertTrue(plan.occurrences.isEmpty())
        assertEquals(1,plan.skipped)
    }
    @Test fun appliesTermWeekAndDateScopesAndPreservesMultiPeriodTimes() {
        val date=LocalDate.parse("2026-09-07")
        val course=Course(id="regular",name="合成课程",day=1,start=1,end=2,weeks=listOf(1,1,3,6))
        val extra=course.copy(id="extra",specificDate="2026-09-09",temporary=true)
        val unknown=course.copy(id="unknown",start=3,end=3)
        val schedule=defaultSchedule().copy(
            term=Term("测试学期","2026-09-08",5),
            periods=listOf(Period("08:00","08:45"),Period("08:55","09:40"),Period("","")),
            courses=listOf(course,extra,unknown),
        )
        val zone=ZoneId.of("Asia/Shanghai")
        val term=planCalendarImport(schedule,CalendarScope.TERM,date,zone)
        assertEquals(listOf("regular","extra","regular"),term.occurrences.map { it.courseId })
        assertEquals(2,term.skipped)
        assertEquals(Instant.parse("2026-09-07T00:00:00Z").toEpochMilli(),term.occurrences.first().startMillis)
        assertEquals(Instant.parse("2026-09-07T01:40:00Z").toEpochMilli(),term.occurrences.first().endMillis)
        assertEquals(2,planCalendarImport(schedule,CalendarScope.WEEK,date,zone).occurrences.size)
        assertEquals(listOf("extra"),planCalendarImport(schedule,CalendarScope.COURSE,date,zone,"extra").occurrences.map { it.courseId })
    }
}
