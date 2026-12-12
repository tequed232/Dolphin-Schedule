package com.dolphin.schedule.ui

import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dolphin.schedule.NativeActivity
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.appearance.decodeSavedBackground
import com.dolphin.schedule.ui.MainTab
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.ExternalResource

/** 还原主界面时验证真实导航与日期状态；合成数据仅允许写入隔离模拟器。 */
class NativeHomeStyleTest {
    @get:Rule(order=0) val emulatorOnly=object: ExternalResource() {
        override fun before() {
            check(InstrumentationRegistry.getArguments().getString("allowNativeDataTests")=="true")
            check(Build.HARDWARE in listOf("ranchu","goldfish") && Build.MODEL.startsWith("sdk_"))
        }
    }
    @get:Rule(order=1) val compose=createAndroidComposeRule<NativeActivity>()
    private lateinit var repository: NativeRepository
    private lateinit var original: AppData
    private lateinit var model: DolphinViewModel
    private val date=LocalDate.now().plusDays(1)
    @Before fun prepare() {
        repository=NativeRepository.get(InstrumentationRegistry.getInstrumentation().targetContext)
        runBlocking {
            val state=repository.initialize() as RepositoryState.Ready;original=state.snapshot.data
            val schedule=defaultSchedule().let { it.copy(term=it.term.copy(name="原生样式验收",startDate=firstMonday(date.toString()).toString()),courses=listOf(
                Course(id="style-english",name="大学英语（一）",teacher="合成教师",room="27栋305号教室",day=date.dayOfWeek.value,start=1,end=2,weeks=(1..20).toList(),color="blue"),
                Course(id="style-finance",name="智慧财经素养",teacher="合成导师",room="16栋203号教室",day=date.dayOfWeek.value,start=3,end=4,weeks=(1..20).toList(),color="lavender"),
            )) }
            repository.update { AppData(schedule=schedule,onboarded=true,settings=Preferences(mode="dark",dynamicColor=false)) }
        }
        compose.activityRule.scenario.onActivity { model=ViewModelProvider(it)[DolphinViewModel::class.java];model.selectDate(date);model.select(MainTab.LIST) }
        compose.waitForIdle()
    }
    @After fun restore() { if(::original.isInitialized)runBlocking { repository.update { original } } }

    @Test fun groupedSettingsAndTodayShortcut() {
        compose.onNodeWithContentDescription("设置").performClick().assertIsSelected()
        compose.onNodeWithText("课程与学期").assertIsDisplayed()
        saveScreen("settings-top.png")
        compose.onNodeWithText("关于").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("应用信息").assertIsDisplayed()
        compose.onRoot().performTouchInput { swipeUp(durationMillis=300) }
        compose.waitForIdle()
        saveScreen("settings-bottom.png")
        compose.onNodeWithContentDescription("回到今天").performClick()
        compose.onNodeWithContentDescription("列表").assertIsSelected()
        compose.runOnIdle { assertEquals(LocalDate.now(),model.selectedDate) }
    }

    @Test fun originalHomeSectionsKeepActionsAndDateState() {
        compose.onNodeWithTag("home-date-panel").assertIsDisplayed()
        compose.onNodeWithTag("home-next-course").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { compose.onNodeWithText("编辑课程").isDisplayed() }
        compose.onNodeWithText("编辑课程").assertIsDisplayed()
        compose.runOnIdle {
            val origin = checkNotNull(model.detailOrigin)
            assertTrue(origin.bounds.width > 0f && origin.bounds.height > 0f)
        }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { model.detailId == null }
        compose.onNodeWithTag("home-next-course").assertIsDisplayed()
        compose.runOnIdle { assertEquals(date, model.selectedDate) }
        val heading=compose.onNodeWithText("日课表").captureToImage().toPixelMap()
        assertTrue("深色界面标题应使用浅色文字",(0 until heading.width).any { x -> (0 until heading.height).any { y -> heading[x,y].let { it.red>.8f && it.green>.8f && it.blue>.8f } } })
        saveScreen("native-preserved-home-dark.png")
        compose.onNodeWithContentDescription("平铺").performClick()
        compose.onNodeWithText("合成教师").assertIsDisplayed()
        compose.onNodeWithText("课表管理").assertDoesNotExist()
        compose.onNodeWithContentDescription("导入课表").assertDoesNotExist()
        saveScreen("native-preserved-grid-dark.png")
        compose.onNodeWithContentDescription("列表").performClick()
        compose.onNodeWithContentDescription("下一周").performClick()
        compose.runOnIdle { assertEquals(date.plusWeeks(1),model.selectedDate) }
        compose.activityRule.scenario.recreate()
        compose.runOnIdle { model=ViewModelProvider(compose.activity)[DolphinViewModel::class.java];assertEquals(date.plusWeeks(1),model.selectedDate) }
        compose.onNodeWithContentDescription("选择日期").performClick()
        compose.onNodeWithText("选择日期").assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithText("导入课表").performClick()
        compose.runOnIdle { assertEquals(NativePage.IMPORT,model.pages.last()) }
    }

    @Test fun dateStripUsesSchoolWeekUntilAWeekendIsExplicitlySelected() {
        runBlocking { repository.update { it.copy(settings=it.settings.copy(showWeekend=false)) } }
        val friday=LocalDate.of(2027,1,1)
        compose.runOnUiThread { model.selectDate(friday) }
        compose.onNodeWithContentDescription("2026年12月28日 周一").assertIsDisplayed()
        compose.onNodeWithContentDescription("2027年1月1日 周五").assertIsSelected()
        compose.onNodeWithContentDescription("2027年1月2日 周六").assertDoesNotExist()
        saveScreen("weekdays.png")
        compose.runOnUiThread { model.selectDate(friday.plusDays(1)) }
        compose.onNodeWithContentDescription("2027年1月2日 周六").assertIsSelected()
        compose.onNodeWithContentDescription("2027年1月3日 周日").assertIsDisplayed()
        compose.onNodeWithContentDescription("2027年1月1日 周五").performClick()
        compose.onNodeWithContentDescription("2027年1月2日 周六").assertDoesNotExist()
    }

    @Test fun lightLargeTypeAndWeekendSelectionRemainUsable() {
        runBlocking { repository.update { it.copy(settings=it.settings.copy(mode="light",scale=1.3f,showWeekend=false)) } }
        val saturday=firstMonday(date.toString()).plusDays(5)
        compose.activityRule.scenario.onActivity { model.selectDate(saturday) }
        compose.onNodeWithContentDescription("${saturday.year}年${saturday.monthValue}月${saturday.dayOfMonth}日 周六").assertIsSelected()
        compose.onNodeWithTag("home-date-strip").performTouchInput { swipeLeft(durationMillis=400) }
        val sunday=saturday.plusDays(1)
        compose.waitUntil(5000) { model.selectedDate==saturday.plusWeeks(1) }
        compose.onNodeWithContentDescription("上一周").performClick()
        compose.waitForIdle()
        val monday=saturday.minusDays(5)
        (0..6).forEach { n ->
            val day=monday.plusDays(n.toLong())
            compose.onNodeWithContentDescription("${day.year}年${day.monthValue}月${day.dayOfMonth}日 周${"一二三四五六日"[n]}").assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("${sunday.year}年${sunday.monthValue}月${sunday.dayOfMonth}日 周日").performClick()
        compose.runOnIdle { assertEquals(sunday,model.selectedDate) }
        compose.onNodeWithContentDescription("添加课程").performClick()
        compose.onNodeWithText("添加课程").assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithText("课表管理").performClick()
        compose.runOnIdle { assertEquals(NativePage.MANAGE,model.pages.last()) }
        compose.onNodeWithText("返回",useUnmergedTree=false).assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(model.pages.isEmpty());model.selectDate(date) }
        compose.onNodeWithContentDescription("列表").performClick()
        saveScreen("native-preserved-home-light-large.png")
        runBlocking { repository.update { it.copy(settings=it.settings.copy(showWeekend=true)) } }
        compose.onNodeWithContentDescription("平铺").performClick()
        compose.onNodeWithText("合成教师").assertIsDisplayed()
        saveScreen("native-preserved-grid-light-large.png")
    }

    @Test fun ringAppearsAfterHalfASecondAndReleaseCancelsEditing() {
        val card=compose.onNode(hasText("大学英语（一）") and hasAnyAncestor(hasTestTag("timetable-board")))
        card.performScrollTo()
        compose.mainClock.autoAdvance=false
        try {
            card.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(450)
            compose.onNode(hasStateDescription("长按确认中")).assertDoesNotExist()
            compose.mainClock.advanceTimeBy(230)
            compose.onNode(hasStateDescription("长按确认中")).assertIsDisplayed()
            compose.waitForIdle()
            val screen=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(compose.activity.cacheDir,"hold-ring.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG,100,it) }
            card.performTouchInput { up() }
            compose.mainClock.advanceTimeBy(450)
            compose.onNode(hasStateDescription("长按确认中")).assertDoesNotExist()
            compose.runOnIdle { assertNull(model.edit);assertNull(model.detailId) }
        } finally { compose.mainClock.autoAdvance=true }
    }

    @Test fun longPressOpensLocalEditorAndDiscardKeepsDateAndOriginalCourse() {
        val course=compose.onNode(hasText("大学英语（一）") and hasAnyAncestor(hasTestTag("timetable-board")))
        course.performScrollTo()
        compose.onNodeWithTag("inline-course-editor").assertDoesNotExist()
        course.performTouchInput { longClick(durationMillis=950) }
        compose.onNodeWithTag("inline-course-editor").assertIsDisplayed()
        compose.onNodeWithText("课程名称").performTextReplacement("编辑未保存")
        compose.onNode(hasText("编辑课程") and hasAnyAncestor(hasTestTag("inline-course-editor"))).assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("放弃这次修改？").assertIsDisplayed()
        compose.onNodeWithText("放弃修改").performClick()
        compose.onNodeWithTag("inline-course-editor").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(date,model.selectedDate)
            val data=(repository.state.value as RepositoryState.Ready).snapshot.data
            assertEquals("大学英语（一）",data.schedule.courses.first { it.id=="style-english" }.name)
        }
    }

    @Test fun emptyPeriodLongPressSavesTemporaryCourseForTheSelectedDate() {
        val emptyDate=date.plusDays(1)
        compose.runOnUiThread { model.selectDate(emptyDate) }
        val period=compose.onNodeWithTag("period-0").performScrollTo().fetchSemanticsNode().boundsInRoot
        val board=compose.onNodeWithTag("timetable-board").fetchSemanticsNode().boundsInRoot
        val root=compose.onRoot()
        val origin=root.fetchSemanticsNode().boundsInRoot.topLeft
        val emptySlot=Offset(board.center.x,period.center.y)-origin

        root.performTouchInput { click(emptySlot) }
        compose.onNodeWithTag("inline-course-editor").assertDoesNotExist()
        root.performTouchInput { longClick(emptySlot) }
        compose.onNodeWithTag("inline-course-editor").assertIsDisplayed()
        val name="合成临时课程"
        compose.onNodeWithText("课程名称").performTextInput(name)
        compose.onNodeWithText("保存").performClick()
        compose.waitUntil(5_000) { model.edit==null }
        compose.runOnIdle {
            val schedule=(repository.state.value as RepositoryState.Ready).snapshot.data.schedule
            val course=schedule.courses.single { it.name==name }
            assertTrue(course.temporary)
            assertEquals(emptyDate.toString(),course.specificDate)
            assertEquals(1,course.start)
            assertEquals(1,course.end)
            assertEquals(emptyDate,model.selectedDate)
            assertTrue(course in coursesOn(schedule,emptyDate))
        }
    }

    @Test fun savedBackgroundIsLocalBoundedAndNeverBundled() {
        assertNull(decodeSavedBackground("https://example.invalid/image.jpg",10))
        assertNull(decodeSavedBackground("data:image/svg+xml;base64,PHN2Zz4=",10))
        assertNull(decodeSavedBackground("data:image/png;base64,broken",10))
        compose.onNodeWithTag("saved-background").assertDoesNotExist()
        val bitmap=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
        val bytes=ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }.toByteArray();bitmap.recycle()
        val url="data:image/png;base64,"+Base64.encodeToString(bytes,Base64.NO_WRAP)
        val decoded=decodeSavedBackground(url,12)!!;assertEquals(64,decoded.width);decoded.recycle()
        runBlocking { repository.update { it.copy(background=Background(url,"合成背景",64,64,64,64),settings=it.settings.copy(backgroundEnabled=true,backgroundBlur=12)) } }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("saved-background").fetchSemanticsNodes().size==1 }
        compose.onNodeWithContentDescription("添加课程").assertIsDisplayed()
        runBlocking { repository.update { it.copy(settings=it.settings.copy(backgroundEnabled=false)) } }
        compose.onNodeWithTag("saved-background").assertDoesNotExist()
    }

    @Test fun interruptedNavigationAndRepeatedHoldsKeepOneEditor() {
        compose.mainClock.autoAdvance=false
        try {
            repeat(20) { i ->
                compose.runOnIdle { model.select(if(i%2==0)MainTab.GRID else MainTab.LIST) }
                compose.mainClock.advanceTimeBy(32)
            }
            compose.mainClock.advanceTimeBy(400)
        } finally { compose.mainClock.autoAdvance=true }
        val card=compose.onNode(hasText("大学英语（一）") and hasAnyAncestor(hasTestTag("timetable-board")))
        card.performScrollTo()
        repeat(3) {
            card.performTouchInput { longClick(durationMillis=950) }
            compose.onAllNodesWithTag("inline-course-editor").assertCountEquals(1)
            compose.onNodeWithText("取消").performClick()
            compose.runOnIdle { assertNull(model.edit);assertNull(model.detailId);assertEquals(date,model.selectedDate) }
        }
        card.performClick()
        compose.runOnIdle { assertEquals("style-english",model.detailId) }
    }

    @Test fun sliderAllowsASingleLesson() {
        compose.runOnIdle {
            val data=(repository.state.value as RepositoryState.Ready).snapshot.data
            model.startEdit(data,data.schedule.courses.first(),inline=true)
        }
        compose.onNodeWithTag("course-range").performScrollTo().performTouchInput {
            swipe(Offset(width*.12f,center.y),Offset(1f,center.y),400)
        }
        compose.onNode(hasText("08:45") and hasAnyAncestor(hasTestTag("inline-course-editor"))).assertIsDisplayed()
        compose.onNodeWithText("保存").performClick()
        compose.waitUntil(5000) { model.edit==null }
        val saved=(repository.state.value as RepositoryState.Ready).snapshot.data.schedule.courses.single { it.id=="style-english" }
        assertEquals(1,saved.start)
        assertEquals(1,saved.end)
    }

    @Test fun calendarModesKeepSelectionAndRestoreAgenda() {
        compose.onNodeWithContentDescription("切换视图").performClick()
        compose.onNodeWithText("日程列表").performClick()
        compose.onNodeWithText("大学英语（一）").assertIsDisplayed()
        saveScreen("agenda.png")
        compose.onNodeWithContentDescription("平铺").performClick()
        compose.onNodeWithContentDescription("切换视图").performClick()
        compose.onNodeWithText("日时间轴").assertDoesNotExist()
        compose.onNodeWithText("周时间轴").performClick()
        compose.onNodeWithContentDescription("平铺").assertIsSelected()
        saveScreen("WEEK.png")
        compose.onNodeWithContentDescription("列表").performClick()
        compose.runOnIdle { assertEquals(CalendarMode.AGENDA,model.calendarMode) }
        compose.onNodeWithContentDescription("切换视图").performClick()
        compose.onNodeWithText("周时间轴").assertDoesNotExist()
        compose.onNodeWithText("日时间轴").performClick()
        saveScreen("TIME.png")
        compose.onNodeWithContentDescription("总览").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("切换视图").assertDoesNotExist()
        compose.runOnIdle { assertEquals(CalendarMode.MONTH,model.calendarMode);assertEquals(date,model.selectedDate) }
        saveScreen("MONTH.png")
        val monthIndex=(date.year-1900)*12+date.monthValue-1
        compose.onNodeWithTag("calendar-months").performScrollToIndex(monthIndex+2)
        val later=date.plusMonths(2)
        compose.onNodeWithText("${later.year}年${later.monthValue}月").assertIsDisplayed()
        compose.onNodeWithContentDescription("列表").performClick()
        compose.onNodeWithContentDescription("切换视图").performClick()
        compose.onNodeWithText("待办").performClick()
        compose.onNodeWithContentDescription("添加待办").performClick()
        compose.onNodeWithText("待办内容").performTextInput("整理讲义")
        compose.onNodeWithText("完成").performClick()
        compose.waitUntil(5000) { model.taskEdit==null }
        compose.onNodeWithText("整理讲义").assertIsDisplayed()
        compose.onNodeWithContentDescription("总览").performClick()
        compose.runOnIdle { assertEquals(CalendarMode.MONTH,model.calendarMode);assertEquals(date,model.selectedDate) }
        compose.onNodeWithText("${later.year}年${later.monthValue}月").assertIsDisplayed()
        compose.onNodeWithText("今").performClick()
        val today=LocalDate.now()
        compose.onNodeWithText("${today.year}年${today.monthValue}月").assertIsDisplayed()
        compose.runOnIdle { assertEquals(today,model.selectedDate) }
    }

    @Test fun rangeAndCustomWeeksSaveThenReopen() {
        compose.runOnIdle { model.startEdit((repository.state.value as RepositoryState.Ready).snapshot.data,
            (repository.state.value as RepositoryState.Ready).snapshot.data.schedule.courses.first(),inline=true) }
        compose.onNodeWithTag("course-range").performScrollTo()
        saveScreen("editor.png")
        compose.onNodeWithTag("course-range").performTouchInput { swipe(Offset(width*.115f,center.y),Offset(width*.43f,center.y),400) }
        compose.onNodeWithText("上课周次").performScrollTo().performClick()
        compose.onNodeWithText("自定义").performClick()
        compose.onNodeWithText("清空").performClick()
        listOf(1,3,4).forEach { compose.onNodeWithContentDescription("第 $it 周").performClick() }
        saveScreen("weeks.png")
        compose.onNodeWithText("确认").performClick()
        compose.onNodeWithText("1;3-4").assertIsDisplayed()
        compose.onNodeWithText("保存").performClick()
        compose.onNodeWithText("仍然保存").performClick()
        compose.waitUntil(5000) { model.edit==null }
        compose.runOnIdle {
            val data=(repository.state.value as RepositoryState.Ready).snapshot.data
            val course=data.schedule.courses.single { it.id=="style-english" }
            assertEquals(listOf(1,3,4),course.weeks)
            assertTrue(course.end>2)
            model.startEdit(data,course,inline=true)
        }
        compose.onNodeWithText("上课周次").performScrollTo().performClick()
        compose.onNodeWithText("自定义").performClick()
        compose.onNodeWithContentDescription("第 3 周").assertIsSelected()
        compose.onNodeWithText("全选").performClick()
        compose.onNode(hasText("取消") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("1;3-4").assertIsDisplayed()
    }

    private fun saveScreen(name: String) {
        compose.mainClock.advanceTimeBy(800);compose.waitForIdle();android.os.SystemClock.sleep(300)
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
}
