package com.dolphin.schedule.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.common.DolphinTheme
import com.dolphin.schedule.ui.importing.SchedulePreviewSummary
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** 只在内存展示合成预览；没有仓库、保存或学校会话。 */
class ScheduleDifferencePreviewTest {
    @get:Rule val compose=createComposeRule()
    private val course=Course(id="old",name="差异课程",teacher="原教师",room="1栋101",day=1,start=1,end=2,weeks=listOf(1,3))
    private val before=defaultSchedule().copy(term=Term("合成学期","2026-09-01",20),courses=listOf(course))
    private fun detailsScroll(text: String) {
        compose.onNodeWithTag("schedule-difference-list").performScrollToNode(hasText(text))
        compose.onNodeWithText(text).assertIsDisplayed()
    }
    @Test fun changedRoomShowsBeforeAfterAndClosingNeverChangesTheSchedules() {
        val after=before.copy(courses=listOf(course.copy(id="new",room="2栋201")))
        compose.setContent { DolphinTheme(Preferences(mode="light",dynamicColor=false,scale=1.35f)) { SchedulePreviewSummary(before,after) } }
        compose.onNodeWithText("新增 0 · 修改 1 · 移除 0").assertIsDisplayed()
        compose.onNodeWithText("查看变更明细").performClick()
        detailsScroll("原来：1栋101");detailsScroll("现在：2栋201")
        compose.onNodeWithTag("schedule-difference-list").performScrollToNode(hasText("返回核对"))
        compose.onNodeWithText("返回核对").performClick()
        compose.onNodeWithTag("schedule-difference-list").assertDoesNotExist()
        assertEquals("1栋101",before.courses.single().room);assertEquals("2栋201",after.courses.single().room)
    }
    @Test fun unchangedPreviewHasNoFalseChangePrompt() {
        compose.setContent { DolphinTheme(Preferences(dynamicColor=false)) { SchedulePreviewSummary(before,before.copy(courses=listOf(course.copy(id="other")))) } }
        compose.onNodeWithText("课程、学期与作息没有变化").assertIsDisplayed()
        compose.onNodeWithText("查看变更明细").assertDoesNotExist()
    }
    @Test fun timeOnlyCourseChangeCanBeFilteredAndShowsBothTimes() {
        val after=before.copy(periods=before.periods.mapIndexed { index,period ->
            if(index==0)period.copy(start="08:10") else period
        })
        compose.setContent { DolphinTheme(Preferences(dynamicColor=false)) { SchedulePreviewSummary(before,after) } }
        compose.onNodeWithText("新增 0 · 修改 1 · 移除 0").assertIsDisplayed()
        compose.onNodeWithText("查看变更明细").performClick()
        compose.onNodeWithText("修改").performClick()
        detailsScroll("修改课程 · 1 项")
        val oldTime="原来："+sectionDescription(course,before)
        val newTime="现在："+sectionDescription(course,after)
        detailsScroll(oldTime)
        detailsScroll(newTime)
        compose.onNodeWithText("作息变化 · 1 项").assertDoesNotExist()
        detailsScroll("作息")
        compose.onNodeWithText("作息").performClick()
        detailsScroll("作息变化 · 1 项")
        compose.onNodeWithText("差异课程").assertDoesNotExist()
    }
    @Test fun longChangeListCanScrollToLastRemovalAndTermAndTimesHaveOldAndNewValues() {
        val old=before.copy(courses=(1..120).map { course.copy(id="old-$it",name="移除课程$it") })
        val after=before.copy(term=before.term.copy(weeks=21),periods=before.periods.mapIndexed { index,p -> if(index==0)p.copy(start="08:05") else p },courses=emptyList())
        compose.setContent { DolphinTheme(Preferences(mode="dark",dynamicColor=false)) { SchedulePreviewSummary(old,after) } }
        compose.onNodeWithText("查看变更明细").performClick()
        detailsScroll("原来：20 周");detailsScroll("现在：21 周")
        detailsScroll("原来：第 1 节 08:00—08:45");detailsScroll("现在：第 1 节 08:05—08:45")
        detailsScroll("移除课程120")
    }
    @Test fun dayAndWeekCompareTheSameCalendarDatesIncludingTemporaryCourses() {
        val old=before.copy(courses=listOf(course.copy(weeks=listOf(2),room="原教室")))
        val moved=course.copy(weeks=listOf(1),room="新教室")
        val temporary=course.copy(id="temp",name="临时补课",day=7,start=1,end=1,specificDate="2026-09-13",temporary=true)
        val after=old.copy(
            term=old.term.copy(startDate="2026-09-07"),
            courses=listOf(moved,temporary),
            periods=old.periods.mapIndexed { index,period -> if(index==0)period.copy(start="08:10") else period },
        )
        compose.setContent { DolphinTheme(Preferences(dynamicColor=false)) { SchedulePreviewSummary(old,after) } }
        compose.onNodeWithText("查看变更明细").performClick()
        compose.onNodeWithText("日课表").performClick()
        compose.onNodeWithTag("schedule-comparison-date").assertTextEquals("2026-09-07")
        val originalColumn=hasAnyAncestor(hasTestTag("comparison-before-2026-09-07-0"))
        val updatedColumn=hasAnyAncestor(hasTestTag("comparison-after-2026-09-07-0"))
        compose.onNode(hasText("原教室") and originalColumn).assertIsDisplayed()
        compose.onNode(hasText("新教室") and updatedColumn).assertIsDisplayed()
        compose.onNode(hasText(sectionDescription(course,old)) and originalColumn).assertIsDisplayed()
        compose.onNode(hasText(sectionDescription(moved,after)) and updatedColumn).assertIsDisplayed()
        saveComparisonScreen("schedule-day-comparison.png")
        compose.onNodeWithContentDescription("下一日").performClick()
        compose.onNodeWithTag("schedule-comparison-date").assertTextEquals("2026-09-08")
        assertEquals(2,compose.onAllNodesWithText("当天无课").fetchSemanticsNodes().size)
        compose.onNodeWithTag("schedule-comparison-date").performClick()
        compose.onNodeWithText("确认日期").assertIsDisplayed().performClick()
        compose.onNodeWithText("周课表").performClick()
        compose.onNodeWithTag("schedule-comparison-date").assertTextEquals("2026-09-07 至 2026-09-13")
        detailsScroll("临时补课")
        compose.onNode(hasText("临时补课") and hasAnyAncestor(hasTestTag("comparison-after-2026-09-13-0")))
            .assertIsDisplayed()
        saveComparisonScreen("schedule-week-comparison.png")
        compose.onNodeWithTag("schedule-difference-list").performScrollToNode(hasContentDescription("下一周"))
        compose.onNodeWithContentDescription("下一周").performClick()
        compose.onNodeWithTag("schedule-comparison-date").assertTextEquals("2026-09-14 至 2026-09-20")
        compose.onNodeWithText("临时补课").assertDoesNotExist()
        detailsScroll("返回核对")
        compose.onNodeWithText("返回核对").performClick()
        compose.onNodeWithTag("schedule-difference-list").assertDoesNotExist()
        assertEquals("原教室",old.courses.single().room)
    }

    private fun saveComparisonScreen(name: String) {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val screenshot=instrumentation.uiAutomation.takeScreenshot() ?: return
        try {
            File(instrumentation.targetContext.cacheDir,name).outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG,100,it) }
        } finally {
            screenshot.recycle()
        }
    }
}
