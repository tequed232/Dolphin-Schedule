package com.dolphin.schedule.ui

import android.os.Build
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dolphin.schedule.NativeActivity
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.ExternalResource

/** 同名教务课程保留独立安排，且可以从各自的教室打开详情。 */
class NativeCourseGroupingTest {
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
    private lateinit var imported: Schedule

    @Before fun prepare() {
        repository=NativeRepository.get(InstrumentationRegistry.getInstrumentation().targetContext)
        runBlocking {
            original=(repository.initialize() as RepositoryState.Ready).snapshot.data
            val first=AcademicBlock("合成工程课","1-8","合成教师","合成教室 A")
            val second=first.copy(room="合成教室 B")
            val rows=listOf(AcademicRow("1","08:00","08:45",
                listOf(listOf(first),listOf(second),emptyList(),emptyList(),emptyList(),emptyList(),emptyList())))
            val snapshot=AcademicSnapshot("2026-2027-1",1,8,rows,"2026-12-14")
            imported=AcademicImporter.convert(snapshot,defaultSchedule())
            check(imported.courses.size==2)
            repository.update { AppData(schedule=imported,onboarded=true,settings=Preferences(mode="dark",dynamicColor=false)) }
        }
        compose.activityRule.scenario.onActivity { model=ViewModelProvider(it)[DolphinViewModel::class.java] }
        compose.waitForIdle()
    }

    @After fun restore() {
        if(::original.isInitialized)runBlocking { repository.update { original } }
    }

    @Test fun sameNameShowsOneCourseAndOpensTheSelectedMeeting() {
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithText("1 门").assertIsDisplayed()
        compose.onNodeWithText("课表管理").performClick()
        compose.onAllNodesWithText("合成工程课").assertCountEquals(1)
        compose.onNodeWithText("合成教室 A").assertIsDisplayed()
        compose.onNodeWithText("合成教室 B").assertIsDisplayed().performClick()
        val expected=imported.courses.single { it.room=="合成教室 B" }
        compose.waitUntil(5_000) { model.detailId==expected.id }
        compose.runOnIdle { assertEquals(expected.id,model.detailId) }
        compose.onNode(hasText("合成教室 B") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5_000) { model.detailId==null }
        compose.onNodeWithText("合成教室 A").performClick()
        compose.waitUntil(5_000) { model.detailId==imported.courses.single { it.room=="合成教室 A" }.id }
    }
}
