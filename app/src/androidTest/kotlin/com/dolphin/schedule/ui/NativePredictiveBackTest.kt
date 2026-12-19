package com.dolphin.schedule.ui

import android.os.Build
import android.view.KeyEvent
import android.view.inspector.WindowInspector
import androidx.activity.BackEventCompat
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dolphin.schedule.NativeActivity
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.AppData
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.ExternalResource
import java.io.File

@OptIn(ExperimentalTestApi::class)
class NativePredictiveBackTest {
    @get:Rule(order=0) val emulatorOnly=object: ExternalResource() {
        override fun before() {
            check(InstrumentationRegistry.getArguments().getString("allowNativeDataTests")=="true")
            check(Build.HARDWARE in listOf("ranchu","goldfish") && Build.MODEL.startsWith("sdk_"))
        }
    }
    private val motionScale=object: MotionDurationScale {
        override var scaleFactor by mutableFloatStateOf(1f)
    }
    @get:Rule(order=1) val compose=createAndroidComposeRule<NativeActivity>(effectContext=motionScale)
    private lateinit var model: DolphinViewModel
    private lateinit var repository: NativeRepository
    private lateinit var original: AppData
    @Before fun prepare() {
        repository=NativeRepository.get(compose.activity)
        runBlocking {
            original=(repository.initialize() as RepositoryState.Ready).snapshot.data
            repository.update { it.copy(onboarded=true,settings=it.settings.copy(performance="high")) }
        }
        compose.activityRule.scenario.onActivity { model=ViewModelProvider(it)[DolphinViewModel::class.java] }
        compose.waitForIdle()
    }
    @After fun restore() {
        if(::original.isInitialized)runBlocking { repository.update { original } }
    }
    private fun dispatcher()=WindowInspector.getGlobalWindowViews().lastOrNull { it.hasWindowFocus() }
        ?.findViewTreeOnBackPressedDispatcherOwner()?.onBackPressedDispatcher ?: compose.activity.onBackPressedDispatcher
    private fun startGesture(progress: Float,edge: Int=BackEventCompat.EDGE_LEFT) {
        compose.runOnUiThread {
            val dispatcher=dispatcher()
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f,600f,0f,edge))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(180f,600f,progress,edge))
        }
        compose.waitForIdle()
    }
    @Test fun horizontalSwipeDoesNotNavigate() {
        compose.runOnIdle { model.select(MainTab.SETTINGS) }
        val page=compose.onNodeWithTag("page-content")
        fun swipeInsidePage() {
            page.performTouchInput { swipe(center,center.copy(x=width*.94f),400) }
            compose.waitForIdle()
            page.performTouchInput { swipe(center,center.copy(x=width*.06f),400) }
            compose.waitForIdle()
        }
        swipeInsidePage()
        compose.runOnIdle {
            assertEquals(MainTab.SETTINGS,model.tab)
            model.open(NativePage.APPEARANCE)
            model.open(NativePage.SAFE_AREA)
        }
        swipeInsidePage()
        compose.runOnIdle { assertEquals(listOf(NativePage.APPEARANCE,NativePage.SAFE_AREA),model.pages.toList()) }
    }
    @Test fun zeroProgressSystemGesturePreviewsCancelsAndPopsOnlyOnce() {
        compose.runOnIdle { model.open(NativePage.APPEARANCE); model.open(NativePage.SAFE_AREA) }
        val page=compose.onNodeWithTag("page-content")
        val width=page.fetchSemanticsNode().boundsInRoot.width
        compose.mainClock.autoAdvance=false
        startGesture(0f)
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithTag("back-preview",useUnmergedTree=true).assertExists()
        val revealed=page.fetchSemanticsNode().boundsInRoot.width
        assertTrue(revealed>width/2 && revealed<width)
        compose.mainClock.advanceTimeBy(450)
        assertTrue(page.fetchSemanticsNode().boundsInRoot.width<revealed)
        compose.mainClock.autoAdvance=true
        compose.runOnUiThread { dispatcher().dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertEquals(width,page.fetchSemanticsNode().boundsInRoot.width,1f)
        assertEquals(NativePage.SAFE_AREA,model.pages.last())
        compose.mainClock.autoAdvance=false
        startGesture(0f,BackEventCompat.EDGE_RIGHT)
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithTag("back-preview",useUnmergedTree=true).assertExists()
        compose.runOnUiThread { dispatcher().onBackPressed() }
        compose.mainClock.autoAdvance=true
        compose.runOnIdle { assertEquals(listOf(NativePage.APPEARANCE),model.pages.toList()) }
    }
    @Test fun cancellationRestoresPageAndCompletionPopsExactlyOneLevel() {
        compose.runOnUiThread { model.open(NativePage.APPEARANCE);model.open(NativePage.SAFE_AREA) }
        compose.waitForIdle()
        val baseline=(repository.state.value as RepositoryState.Ready).snapshot.data
        val width=compose.onNodeWithTag("page-content").fetchSemanticsNode().boundsInRoot.width
        startGesture(.65f)
        compose.onNodeWithTag("back-preview", useUnmergedTree=true).assertExists()
        compose.onNodeWithText("深浅模式").assertDoesNotExist()
        val draggedWidth=compose.onNodeWithTag("page-content").fetchSemanticsNode().boundsInRoot.width
        assertTrue(draggedWidth<width)
        val image=requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        File(compose.activity.cacheDir,"predictive-back-progress.png").outputStream().use {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
        }
        image.recycle()
        compose.runOnUiThread {
            dispatcher().dispatchOnBackProgressed(BackEventCompat(70f,600f,.2f,BackEventCompat.EDGE_LEFT))
        }
        val reversedWidth=compose.onNodeWithTag("page-content").fetchSemanticsNode().boundsInRoot.width
        assertTrue(reversedWidth>draggedWidth && reversedWidth<width)
        assertEquals(2,model.pages.size)
        compose.runOnUiThread { dispatcher().dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertEquals(NativePage.SAFE_AREA,model.pages.last())
        compose.onNodeWithTag("back-preview", useUnmergedTree=true).assertDoesNotExist()
        assertEquals(width,compose.onNodeWithTag("page-content").fetchSemanticsNode().boundsInRoot.width,1f)
        startGesture(.9f,BackEventCompat.EDGE_RIGHT)
        compose.runOnUiThread { dispatcher().onBackPressed() }
        compose.waitUntil(5_000) { model.pages.size==1 }
        assertEquals(NativePage.APPEARANCE,model.pages.last())
        assertEquals(baseline,(repository.state.value as RepositoryState.Ready).snapshot.data)
    }

    @Test fun searchReturnsToItsOriginalCalendarOnlyOnCommit() {
        compose.runOnIdle { model.showCalendar(CalendarMode.WEEK) }
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNodeWithText("搜索").assertIsDisplayed()
        startGesture(.55f)
        compose.onNodeWithTag("back-preview",useUnmergedTree=true).assertExists()
        compose.runOnUiThread { dispatcher().dispatchOnBackCancelled() }
        compose.runOnIdle { assertEquals(MainTab.SEARCH,model.tab) }
        startGesture(.8f,BackEventCompat.EDGE_RIGHT)
        compose.runOnUiThread { dispatcher().onBackPressed() }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(CalendarMode.WEEK,model.calendarMode) }
        compose.onNodeWithTag("calendar-timeline").assertIsDisplayed()
    }

    @Test fun dragHandleReboundsOnShortPullAndClosesOnLongPull() {
        val data=(repository.state.value as RepositoryState.Ready).snapshot.data
        compose.runOnIdle { model.startEdit(data) }
        val panel=compose.onNodeWithTag("inline-course-panel")
        val bounds=panel.fetchSemanticsNode().boundsInRoot
        fun pull(distance: Float) {
            panel.performTouchInput {
                swipe(topCenter.copy(y=12f),topCenter.copy(y=distance),durationMillis=600)
            }
            compose.waitForIdle()
        }
        pull(bounds.height*.10f)
        assertEquals(bounds.top,panel.fetchSemanticsNode().boundsInRoot.top,1f)
        pull(bounds.height*.60f)
        panel.assertDoesNotExist()
    }

    @Test fun inlinePanelMovesWithGestureAndRestoresOnCancel() {
        val data=(repository.state.value as RepositoryState.Ready).snapshot.data
        compose.runOnIdle { model.startEdit(data,inline=true) }
        val panel=compose.onNodeWithTag("inline-course-panel")
        val top=panel.fetchSemanticsNode().boundsInRoot.top
        startGesture(.55f)
        assertTrue(panel.fetchSemanticsNode().boundsInRoot.top>top+5f)
        compose.runOnUiThread { dispatcher().dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertEquals(top,panel.fetchSemanticsNode().boundsInRoot.top,1f)
        startGesture(.75f)
        compose.runOnUiThread { dispatcher().onBackPressed() }
        compose.waitForIdle()
        panel.assertDoesNotExist()
    }

    @Test fun backToTabPreviewsAndRestoresSavedSettingsScroll() {
        compose.runOnUiThread { model.select(MainTab.SETTINGS) }
        // 给悬浮 Dock 留出可点空间。
        compose.onNodeWithText("同步与备份").performScrollTo()
        val row=compose.onNodeWithText("外观").assertIsDisplayed()
        val before=row.fetchSemanticsNode().boundsInRoot.top
        row.performClick()
        compose.onNodeWithText("深浅模式").assertIsDisplayed()
        startGesture(.4f)
        compose.runOnUiThread { dispatcher().dispatchOnBackCancelled() }
        compose.onNodeWithText("深浅模式").assertIsDisplayed()
        startGesture(.7f)
        compose.onNodeWithTag("back-preview", useUnmergedTree=true).assertExists()
        compose.onNodeWithText("系统日历").assertDoesNotExist()
        compose.runOnUiThread { dispatcher().onBackPressed() }
        compose.waitUntil(5_000) { model.pages.isEmpty() }
        compose.onNodeWithTag("back-preview", useUnmergedTree=true).assertDoesNotExist()
        row.assertIsDisplayed()
        assertEquals(before,row.fetchSemanticsNode().boundsInRoot.top,1f)
    }
    @Test fun dirtyCourseEditorKeepsItsDraftOnCancelledOrCompletedGesture() {
        val baseline=(repository.state.value as RepositoryState.Ready).snapshot.data
        compose.runOnUiThread { model.startEdit(baseline) }
        compose.onNodeWithText("课程名称").performTextInput("预测返回草稿")
        val editorWindow=compose.runOnUiThread {
            WindowInspector.getGlobalWindowViews().last { it.hasWindowFocus() }.also { view ->
                ViewCompat.getWindowInsetsController(view)?.hide(WindowInsetsCompat.Type.ime())
            }
        }
        compose.waitUntil(5_000) {
            compose.runOnUiThread {
                ViewCompat.getRootWindowInsets(editorWindow)?.isVisible(WindowInsetsCompat.Type.ime())==false
            }
        }
        startGesture(.55f)
        compose.runOnUiThread { dispatcher().dispatchOnBackCancelled() }
        compose.waitForIdle()
        compose.onNodeWithText("放弃这次修改？").assertDoesNotExist()
        compose.onNodeWithText("预测返回草稿").assertExists()
        startGesture(.85f)
        compose.runOnUiThread { dispatcher().onBackPressed() }
        val discardTitle="放弃这次修改？"
        compose.onNodeWithText(discardTitle).assertIsDisplayed()
        compose.waitUntil(5_000) {
            compose.runOnUiThread {
                WindowInspector.getGlobalWindowViews().any { view ->
                    view!==editorWindow && view!==compose.activity.window.decorView && view.hasWindowFocus()
                }
            }
        }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntilDoesNotExist(hasText(discardTitle),5_000)
        compose.onNodeWithText("预测返回草稿").assertExists()
        assertEquals(baseline,(repository.state.value as RepositoryState.Ready).snapshot.data)
    }

    @Test fun disabledMotionHidesGestureTransformAndStillCommitsOnlyOnePage() {
        compose.runOnUiThread { model.open(NativePage.APPEARANCE);model.open(NativePage.SAFE_AREA) }
        val page=compose.onNodeWithTag("page-content")
        val width=page.fetchSemanticsNode().boundsInRoot.width
        startGesture(.65f)
        assertTrue(page.fetchSemanticsNode().boundsInRoot.width<width)

        compose.runOnUiThread { motionScale.scaleFactor=0f }
        assertEquals(width,page.fetchSemanticsNode().boundsInRoot.width,1f)
        compose.onNodeWithTag("back-preview", useUnmergedTree=true).assertDoesNotExist()
        compose.runOnUiThread { dispatcher().dispatchOnBackCancelled() }
        compose.runOnIdle { assertEquals(NativePage.SAFE_AREA,model.pages.last()) }

        startGesture(.75f,BackEventCompat.EDGE_RIGHT)
        assertEquals(width,page.fetchSemanticsNode().boundsInRoot.width,1f)
        compose.runOnUiThread { dispatcher().onBackPressed() }
        compose.runOnIdle { assertEquals(listOf(NativePage.APPEARANCE),model.pages.toList()) }
    }
}
