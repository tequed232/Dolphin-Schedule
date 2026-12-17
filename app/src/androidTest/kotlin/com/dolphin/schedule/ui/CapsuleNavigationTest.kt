package com.dolphin.schedule.ui

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.test.platform.app.InstrumentationRegistry
import com.dolphin.schedule.domain.Preferences
import com.dolphin.schedule.ui.common.DolphinTheme
import com.dolphin.schedule.ui.navigation.CapsuleNavigation
import com.dolphin.schedule.ui.navigation.dockTabs
import com.dolphin.schedule.ui.navigation.PageLocation
import com.dolphin.schedule.ui.MainTab
import com.dolphin.schedule.ui.navigation.PageMotion
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue

class CapsuleNavigationTest {
    @get:Rule val compose=createComposeRule()
    @Test fun todayAndThreeTabsStayAtLeast48DpAndOnlySelectedCaptionExpands() {
        compose.setContent {
            var selected by remember { mutableStateOf(MainTab.LIST) }
            DolphinTheme(Preferences(dynamicColor=false)) { CapsuleNavigation(selected,{selected=it}) }
        }
        dockTabs.forEach { tab -> compose.onNodeWithContentDescription(tab.title).assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp) }
        compose.onNodeWithContentDescription("列表").assertIsSelected()
        compose.onNodeWithText("列表").assertIsDisplayed()
        compose.onNodeWithText("平铺").assertDoesNotExist()
        compose.onNodeWithContentDescription("搜索").assertDoesNotExist()
        compose.onNodeWithContentDescription("回到今天").assertWidthIsAtLeast(48.dp).assertHasClickAction()
        compose.onNodeWithContentDescription("平铺").performClick().assertIsSelected()
        compose.onNodeWithText("平铺").assertIsDisplayed()
        compose.onNodeWithText("列表").assertDoesNotExist()
        saveCapsule("capsule-light.png")
    }
    @Test fun darkCapsuleStaysCompactAndOperableWithLargeText() {
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.35f)) {
                var selected by remember { mutableStateOf(MainTab.GRID) }
                DolphinTheme(Preferences(mode="dark",dynamicColor=false)) { Box(Modifier.width(288.dp)) { CapsuleNavigation(selected,{selected=it}) } }
            }
        }
        dockTabs.forEach { tab -> compose.onNodeWithContentDescription(tab.title).assertWidthIsAtLeast(48.dp).performClick().assertIsSelected() }
        compose.onNodeWithText("设置").assertIsDisplayed()
        saveCapsule("capsule-dark.png")
    }
    @Test fun rapidSelectionsInterruptMotionAndKeepLatestPageAndTouchTargets() {
        compose.setContent {
            var selected by remember { mutableStateOf(MainTab.LIST) }
            DolphinTheme(Preferences(dynamicColor=false)) {
                Column {
                    PageMotion(PageLocation(selected,null,0,CalendarMode.DAY),false) { route,_ ->
                        Text("当前页面：${route.tab.title}")
                    }
                    CapsuleNavigation(selected,{selected=it})
                }
            }
        }
        compose.mainClock.autoAdvance=false
        try {
            listOf(MainTab.GRID,MainTab.SETTINGS,MainTab.LIST,MainTab.SETTINGS).forEach { tab ->
                compose.onNodeWithContentDescription(tab.title).performClick()
                compose.mainClock.advanceTimeBy(32)
                compose.onNodeWithContentDescription(tab.title).assertIsSelected()
                dockTabs.forEach { target -> compose.onNodeWithContentDescription(target.title).assertWidthIsAtLeast(48.dp).assertHasClickAction() }
                compose.onAllNodesWithText("当前页面：${tab.title}").assertCountEquals(1)
            }
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithText("当前页面：设置").assertIsDisplayed()
            compose.onNodeWithText("当前页面：列表").assertDoesNotExist()
        } finally { compose.mainClock.autoAdvance=true }
    }
    @Test fun dockSlidesBothWaysWithoutMovingTheControls() {
        val positions = mutableMapOf<MainTab, Float>()
        compose.setContent {
            var selected by remember { mutableStateOf(MainTab.LIST) }
            DolphinTheme(Preferences(dynamicColor=false)) {
                Column {
                    Box(Modifier.size(200.dp).testTag("motion-viewport")) {
                        PageMotion(PageLocation(selected,null,0,CalendarMode.DAY),false) { route,_ ->
                            Box(Modifier.size(200.dp).background(if (route.tab==MainTab.LIST) Color.Red else Color.Blue)
                                .onGloballyPositioned { positions[route.tab] = it.positionInRoot().x }
                                .testTag("tab-"+route.tab.name))
                        }
                    }
                    CapsuleNavigation(selected,{selected=it})
                }
            }
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val dock = bounds("capsule-navigation")
        val width = bounds("motion-viewport").width
        compose.mainClock.autoAdvance=false
        try {
            for (tab in listOf(MainTab.SETTINGS, MainTab.LIST)) {
                compose.onNodeWithContentDescription(tab.title).performClick()
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                compose.mainClock.advanceTimeBy(80)
                compose.waitForIdle()
                compose.runOnIdle {
                    val list = checkNotNull(positions[MainTab.LIST])
                    val settings = checkNotNull(positions[MainTab.SETTINGS])
                    assertTrue("Missing transition for $tab: list=$list settings=$settings", list < 0f && settings > 0f && settings < width)
                    assertTrue("Page edges must remain flush: $list $settings width=$width", kotlin.math.abs(list + width - settings) <= 1f)
                }
                assertTrue(bounds("capsule-navigation")==dock)
                compose.mainClock.advanceTimeBy(400)
                assertTrue(bounds("tab-"+tab.name).width==width)
            }
        } finally { compose.mainClock.autoAdvance=true }
    }

    @Test fun reversingAnUnfinishedPageTransitionDoesNotJumpToTheOppositeOrigin() {
        val selected=mutableStateOf(MainTab.LIST)
        compose.setContent {
            DolphinTheme(Preferences(dynamicColor=false)) {
                Box(Modifier.width(300.dp)) {
                    PageMotion(PageLocation(selected.value,null,0,CalendarMode.DAY),false) { route,_ ->
                        Box(Modifier.size(48.dp).testTag("moving-"+route.tab.name))
                    }
                }
            }
        }
        compose.mainClock.autoAdvance=false
        try {
            compose.runOnIdle { selected.value=MainTab.GRID }
            compose.mainClock.advanceTimeBy(64)
            val before=compose.onNodeWithTag("moving-GRID",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.left
            compose.mainClock.advanceTimeByFrame()
            val previous=compose.onNodeWithTag("moving-GRID",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.left
            assertTrue("第一段移动应已开始",previous>0f)
            compose.runOnIdle { selected.value=MainTab.LIST }
            compose.mainClock.advanceTimeBy(16)
            val reversed=compose.onNodeWithTag("moving-GRID",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.left
            assertTrue("反向切换应延续当前绘制位置 $previous -> $reversed",reversed>0f && reversed<=previous+1f && previous-reversed<=before-previous+1f)
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithTag("moving-GRID",useUnmergedTree=true).assertDoesNotExist()
            assertTrue(compose.onNodeWithTag("moving-LIST").fetchSemanticsNode().boundsInRoot.left<1f)
        } finally { compose.mainClock.autoAdvance=true }
    }
    @Test fun previewBecomesCurrentWithoutRecreatingOrDrawingAnotherRoute() {
        val settings=PageLocation(MainTab.SETTINGS,null,0,CalendarMode.DAY)
        val child=settings.copy(page=NativePage.APPEARANCE,depth=1)
        val active=mutableStateOf(child)
        val preview=mutableStateOf<PageLocation?>(null)
        val mounted=mutableMapOf<PageLocation,Any>()
        compose.setContent {
            PageMotion(active.value,active.value==settings,preview.value) { route,_ ->
                val token=remember { Any() }
                androidx.compose.runtime.DisposableEffect(route) {
                    mounted[route]=token
                    onDispose { mounted.remove(route) }
                }
                Box(Modifier.size(120.dp).testTag("screen-"+route.depth))
            }
        }
        compose.runOnIdle { preview.value=settings }
        val original=compose.runOnIdle { checkNotNull(mounted[settings]) }
        compose.mainClock.autoAdvance=false
        try {
            compose.runOnUiThread { active.value=settings;preview.value=null }
            repeat(20) {
                compose.mainClock.advanceTimeByFrame()
                compose.runOnIdle {
                    assertTrue(mounted.keys==setOf(settings))
                    org.junit.Assert.assertSame(original,mounted[settings])
                }
                compose.onNodeWithTag("screen-0").assertIsDisplayed()
            }
        } finally { compose.mainClock.autoAdvance=true }
    }

    private fun saveCapsule(name: String) {
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        // Android 原生波纹由 RenderThread 驱动，不随 Compose 测试时钟前进。
        android.os.SystemClock.sleep(600)
        val bitmap=compose.onNodeWithTag("capsule-navigation").captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
    }
}
