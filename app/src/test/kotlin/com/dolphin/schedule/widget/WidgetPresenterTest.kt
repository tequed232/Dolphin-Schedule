package com.dolphin.schedule.widget

import com.dolphin.schedule.domain.Course
import com.dolphin.schedule.domain.Term
import com.dolphin.schedule.domain.defaultSchedule
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPresenterTest {
    private val monday=LocalDate.parse("2026-09-07")
    private val course=Course(id="test",name="上午课程",day=1,start=1,end=2,weeks=listOf(1,3),room="A101")
    private val other=course.copy(id="other",name="周二课程",day=2,start=3,end=3)
    private val temporary=course.copy(id="temporary",name="临时课",day=7,temporary=true,specificDate="2026-09-13")
    private val schedule=defaultSchedule().copy(term=Term("合成学期",monday.toString(),3),courses=listOf(course,other,temporary))

    @Test fun nextEntryAndClockFollowTheCurrentCourseAndThenTheNextDate() {
        val before=monday.atTime(7,55)
        assertEquals("下一节课",widgetSnapshot(schedule,WidgetKind.NEXT,monday,before).heading)
        assertEquals(monday.atTime(8,0),nextWidgetRefresh(schedule,before))
        val during=monday.atTime(8,10)
        assertEquals("正在上课",widgetSnapshot(schedule,WidgetKind.NEXT,monday,during).heading)
        assertEquals(monday.atTime(9,40),nextWidgetRefresh(schedule,during))
        val after=monday.atTime(9,40)
        assertEquals(other.id,widgetSnapshot(schedule,WidgetKind.NEXT,monday,after).days.single().courses.single().id)
        assertEquals(monday.plusDays(1).atStartOfDay(),nextWidgetRefresh(schedule,after))
    }

    @Test fun dayAndWeekUseActualDatesAndIncludeTemporaryWeekendCourses() {
        val now=LocalDateTime.parse("2026-09-07T08:00")
        assertEquals(other.id,widgetSnapshot(schedule,WidgetKind.DAY,monday.plusDays(1),now).days.single().courses.single().id)
        val week=widgetSnapshot(schedule,WidgetKind.WEEK,monday.plusDays(2),now)
        assertEquals(1,week.teachingWeek)
        assertEquals(7,week.days.size)
        assertEquals(temporary.id,week.days.last().courses.single().id)
        assertTrue(widgetSnapshot(schedule,WidgetKind.WEEK,monday.plusDays(7),now).days.all { it.courses.isEmpty() })
    }
}
