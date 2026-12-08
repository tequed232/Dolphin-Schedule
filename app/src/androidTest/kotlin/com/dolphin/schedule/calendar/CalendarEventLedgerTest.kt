package com.dolphin.schedule.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.os.Build
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dolphin.schedule.NativeActivity
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.Course
import com.dolphin.schedule.domain.defaultSchedule
import com.dolphin.schedule.ui.DolphinViewModel
import com.dolphin.schedule.ui.NativePage
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CalendarEventLedgerTest {
    @get:Rule val compose=createAndroidComposeRule<NativeActivity>()

    @Test fun repeatedImportLeavesAnUnmarkedEventUntouched() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        check(InstrumentationRegistry.getArguments().getString("allowNativeDataTests")=="true")
        check(Build.HARDWARE in listOf("ranchu","goldfish") && Build.MODEL.startsWith("sdk_"))
        org.junit.Assume.assumeTrue(Build.VERSION.SDK_INT>=28)
        val context=instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.READ_CALENDAR)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.WRITE_CALENDAR)
        val resolver=context.contentResolver
        val account="dolphin-test-${UUID.randomUUID()}"
        val adapter=Calendars.CONTENT_URI.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER,"true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME,account).appendQueryParameter(Calendars.ACCOUNT_TYPE,CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val values=ContentValues().apply {
            put(Calendars.ACCOUNT_NAME,account);put(Calendars.ACCOUNT_TYPE,CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME,account);put(Calendars.CALENDAR_DISPLAY_NAME,"Dolphin 测试日历")
            put(Calendars.CALENDAR_ACCESS_LEVEL,Calendars.CAL_ACCESS_OWNER);put(Calendars.OWNER_ACCOUNT,account)
            put(Calendars.CALENDAR_TIME_ZONE,"UTC");put(Calendars.VISIBLE,1);put(Calendars.SYNC_EVENTS,1)
        }
        val id=ContentUris.parseId(requireNotNull(resolver.insert(adapter,values)))
        val repository=NativeRepository.get(context)
        val original=runBlocking { (repository.initialize() as RepositoryState.Ready).snapshot.data }
        try {
            val ledger=CalendarEventLedger(context)
            val target=ledger.calendars().single { it.id==id && it.account==account }
            val course=Course(id="test-course",name="合成课程",room="A101",teacher="合成老师",day=1,start=1,end=2,weeks=listOf(1))
            val schedule=defaultSchedule().copy(courses=listOf(course))
            val event=planCalendarImport(schedule,CalendarScope.COURSE,LocalDate.now(),ZoneId.systemDefault(),course.id).occurrences.single()
            resolver.insert(Events.CONTENT_URI,ContentValues().apply {
                put(Events.CALENDAR_ID,id);put(Events.TITLE,event.title)
                put(Events.DTSTART,event.startMillis);put(Events.DTEND,event.endMillis);put(Events.EVENT_TIMEZONE,event.zone.id)
            })
            runBlocking { repository.update { it.copy(onboarded=true,schedule=schedule) } }
            compose.activityRule.scenario.onActivity { activity ->
                ViewModelProvider(activity)[DolphinViewModel::class.java].open(NativePage.CALENDAR)
            }
            compose.onNodeWithText("选择目标日历").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText(target.name).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(target.name).performClick()
            compose.onNodeWithText("单门课程").performClick()
            compose.onNodeWithText(course.name).performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("预览日历导入").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("确认导入").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("已新增 1 个事件，0 个已存在。").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(CalendarImportResult(0,1),CalendarEventLedger(context).insertMissing(target,listOf(event)))
            requireNotNull(resolver.query(Events.CONTENT_URI,arrayOf(Events.CUSTOM_APP_PACKAGE,Events.TITLE),
                "${Events.CALENDAR_ID}=? AND ${Events.DELETED}=0",arrayOf(id.toString()),null)).use { cursor ->
                assertEquals(2,cursor.count)
                val packages=buildList { while(cursor.moveToNext()) { assertEquals(event.title,cursor.getString(1));add(cursor.getString(0)) } }
                assertEquals(setOf(null,context.packageName),packages.toSet())
            }
        } finally {
            resolver.delete(adapter,"${Calendars._ID}=?",arrayOf(id.toString()))
            runBlocking { repository.update { original } }
        }
    }
}
