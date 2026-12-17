package com.dolphin.schedule.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.AppData
import com.dolphin.schedule.domain.Preferences
import com.dolphin.schedule.domain.homeCourse
import com.dolphin.schedule.ui.appearance.SavedBackground
import com.dolphin.schedule.ui.books.NativeBookEditor
import com.dolphin.schedule.ui.common.DolphinTheme
import com.dolphin.schedule.ui.common.DolphinMotion
import com.dolphin.schedule.ui.common.SystemBarAppearance
import com.dolphin.schedule.ui.common.dolphinInsets
import com.dolphin.schedule.ui.common.observeDolphinPerformance
import com.dolphin.schedule.ui.common.rememberNativePerformance
import com.dolphin.schedule.ui.navigation.PageLocation
import com.dolphin.schedule.ui.navigation.rememberCardSwipe
import com.dolphin.schedule.ui.navigation.dockTabs
import com.dolphin.schedule.ui.navigation.PageMotion
import com.dolphin.schedule.ui.navigation.rememberPredictivePageBack
import com.dolphin.schedule.ui.notifications.NativeNotificationPermission
import com.dolphin.schedule.ui.settings.NativeSettingsPage
import com.dolphin.schedule.ui.settings.NativeSettingsScreen
import com.dolphin.schedule.ui.support.NativeWelcomeScreen
import com.dolphin.schedule.ui.timetable.CalendarDock
import com.dolphin.schedule.ui.timetable.CalendarContent
import com.dolphin.schedule.ui.timetable.CourseDetails
import com.dolphin.schedule.ui.timetable.CourseEditor
import com.dolphin.schedule.ui.timetable.HomeIcon
import com.dolphin.schedule.ui.timetable.HomeSymbol
import com.dolphin.schedule.ui.timetable.LayoutDialogs
import com.dolphin.schedule.ui.timetable.LayoutEditToolbar
import com.dolphin.schedule.ui.timetable.NativeDayScreen
import com.dolphin.schedule.ui.timetable.NativeSearchScreen
import com.dolphin.schedule.ui.timetable.NativeWeekScreen
import com.dolphin.schedule.ui.timetable.PeriodEditor
import com.dolphin.schedule.ui.timetable.rememberTimetableNow

/** 原生业务入口，界面与课程规则均由 Kotlin 实现。 */
@Composable
fun DolphinApp(model: DolphinViewModel,onExit: ()->Unit,onAcademic: (Boolean)->Unit={}) {
    NativeNotificationPermission(model.notifications)
    val state by model.state.collectAsStateWithLifecycle()
    val data=(state as? RepositoryState.Ready)?.snapshot?.data
    val preferences=data?.settings ?: Preferences()
    val density=LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density,density.fontScale*preferences.scale)) {
        DolphinTheme(preferences) {
            SystemBarAppearance()
            val snack=remember { SnackbarHostState() }
            LaunchedEffect(model) {
                model.messages.collect { notice ->
                    val action=if(notice.calendarAction)"系统日历" else null
                    if(snack.showSnackbar(notice.text,actionLabel=action,duration=SnackbarDuration.Short)==SnackbarResult.ActionPerformed)
                        model.open(NativePage.CALENDAR)
                }
            }
            val stack=model.pages.toList()
            val page=stack.lastOrNull()
            val performance=rememberNativePerformance(preferences.performance)
            val location = PageLocation(model.tab,page,stack.size,model.calendarMode,data?.onboarded==false || model.showGuide)
            val searching=page==null && model.tab==MainTab.SEARCH
            val backTab=if(searching)model.searchOrigin else model.tab
            var previewCompletedAt by remember { mutableStateOf<PageLocation?>(null) }
            val previewCompleted = remember(location) { previewCompletedAt == location }
            SideEffect { previewCompletedAt = null }
            val savedTabs=rememberSaveableStateHolder()
            val settingsScroll=rememberScrollState()
            val months = rememberSaveable(model.selectedDate, model.todayRequest, saver = LazyListState.Saver) {
                LazyListState((model.selectedDate.year - 1900) * 12 + model.selectedDate.monthValue - 1)
            }
            val safeInsets=dolphinInsets(preferences)
            val safeBottom=with(LocalDensity.current) { safeInsets.getBottom(this).toDp() }
            val keyboard=WindowInsets.ime.getBottom(LocalDensity.current)>0
            val layoutEditing=page==null && model.tab==MainTab.GRID && model.layout.selectedId!=null
            val predictiveBack=rememberPredictivePageBack(
                enabled=(page!=null || layoutEditing || searching) && model.edit==null && model.detailId==null && !model.books.open && model.periodEdit==null && !model.showGuide,
                route=if (page != null || searching) location else model.layout.selectedId,
                reduced=false,
                confirmBeforeLeaving=page!=null && !model.canPreviewPageBack(page),
                hasLeft={ model.tab!=location.tab || model.pages.size<location.depth },
                preview=searching || page!=null,
            ) { completed ->
                if (layoutEditing) {
                    model.layout.requestExit()
                } else {
                    val depth = model.pages.size
                    if(searching)model.leaveSearch() else model.back()
                    if (completed && (searching || model.pages.size < depth)) {
                        previewCompletedAt = PageLocation(model.tab,model.pages.lastOrNull(),model.pages.size,model.calendarMode)
                    }
                }
            }
            val parentRoute=PageLocation(backTab,stack.getOrNull(stack.size-2),
                (stack.size-1).coerceAtLeast(0),model.modeFor(backTab))
            val swipe=rememberCardSwipe(
                current=location,
                enabled=!location.welcome && !layoutEditing && !keyboard && !predictiveBack.previewVisible &&
                    model.edit==null && model.detailId==null && !model.books.open && model.periodEdit==null &&
                    (page==null || model.canPreviewPageBack(page)),
                reduced=performance.reduced,
                resolve={ step ->
                    if(page!=null || searching) parentRoute.takeIf { step<0 }
                    else dockTabs.getOrNull(dockTabs.indexOf(location.tab)+step)?.let {
                        PageLocation(it,null,0,model.modeFor(it))
                    }
                },
                commit={ target ->
                    when {
                        page!=null -> model.back()
                        searching -> model.leaveSearch()
                        else -> model.select(target.tab)
                    }
                    if(model.tab==target.tab && model.pages.size==target.depth)previewCompletedAt=target
                },
            )
            val guideBack=rememberPredictivePageBack(model.showGuide,location,performance.reduced) { model.finishGuide() }
            val performanceObserver=if(data?.background!=null && preferences.backgroundEnabled)Modifier.observeDolphinPerformance(performance) else Modifier
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).then(performanceObserver)) {
            data?.let { SavedBackground(it,blurOverride=model.background.previewBlur,reduced=performance.reduced) }
            Scaffold(
                containerColor=androidx.compose.ui.graphics.Color.Transparent,
                contentColor=MaterialTheme.colorScheme.onBackground,
                contentWindowInsets=if(!keyboard)safeInsets.only(WindowInsetsSides.Top+WindowInsetsSides.Horizontal) else safeInsets,
                snackbarHost={SnackbarHost(snack,Modifier.padding(bottom=if(page==null && !keyboard)72.dp else 0.dp))},
            ) { insets ->
                Box(Modifier.fillMaxSize().padding(insets).then(swipe.input)) {
                    when(val current=state) {
                        RepositoryState.Loading -> Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {
                            CircularProgressIndicator();Text("正在读取本地课表")
                        }
                        is RepositoryState.Failed -> Column(Modifier.align(Alignment.Center).padding(28.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {
                            Text("课表暂时无法读取",style=MaterialTheme.typography.titleLarge)
                            Text(current.message);Button(onClick=model::reload) { Text("重试") };TextButton(onClick=onExit) { Text("返回") }
                        }
                        is RepositoryState.Ready -> {
                            val value=current.snapshot.data
                            val welcome=!value.onboarded || model.showGuide
                            val preview=if(predictiveBack.previewVisible)parentRoute else swipe.target
                            val motion=when {
                                model.showGuide -> guideBack
                                predictiveBack.previewVisible -> predictiveBack
                                swipe.target!=null -> swipe.motion
                                else -> predictiveBack
                            }
                            PageMotion(
                                current=location,
                                instant=performance.reduced || previewCompleted,
                                preview=preview,
                                foreground=motion.foreground,
                                destination=motion.destination,
                            ) { route,inactive ->
                                Box(Modifier.fillMaxSize()) {
                                    val bottom=if(route.page!=null && !keyboard)safeBottom else 0.dp
                                    Column(Modifier.fillMaxSize().padding(bottom=bottom)) {
                                        if(route.welcome)NativeWelcomeScreen(model.busy,{model.finishGuide("import")},{model.finishGuide("manual")},{model.finishGuide()})
                                        else DestinationContent(route.page,value,model,savedTabs,settingsScroll,months,safeBottom,keyboard,performance.reduced,onAcademic,
                                            preview=inactive,tab=route.tab,mode=route.mode)
                                    }
                                    if(page!=null && route==preview && route.page==null && !keyboard && !searching) {
                                        Box(Modifier.align(Alignment.BottomCenter).padding(start=16.dp,end=16.dp,top=8.dp,bottom=8.dp+safeBottom).widthIn(max=320.dp).fillMaxWidth()) {
                                            CalendarDock(model,true,route.tab)
                                        }
                                    }
                                }
                            }
                            val dockTime=if(performance.reduced || previewCompleted || keyboard)0 else DolphinMotion.SELECTION
                            AnimatedVisibility(
                                visible=!welcome && page==null && (!keyboard || (layoutEditing && model.edit==null)) && !model.books.open,
                                modifier=Modifier.align(Alignment.BottomCenter).padding(start=16.dp,end=16.dp,top=8.dp,bottom=8.dp+(if(keyboard)0.dp else safeBottom)).widthIn(max=320.dp).fillMaxWidth(),
                                enter=fadeIn(tween(dockTime))+slideInVertically(tween(dockTime)) { it/3 },
                                exit=fadeOut(tween(dockTime))+slideOutVertically(tween(dockTime)) { it/3 },
                            ) {
                                Crossfade(
                                    targetState=layoutEditing,
                                    animationSpec=tween(if(performance.reduced)0 else DolphinMotion.SELECTION),
                                    label="课表编辑工具栏",
                                ) { editing ->
                                    if(editing)LayoutEditToolbar(model.layout,model::editLayoutFields)
                                    else CalendarDock(model,performance.reduced,if(searching)backTab else model.tab)
                                }
                            }
                            if(!welcome && page==null && !keyboard && model.tab in listOf(MainTab.LIST,MainTab.GRID) && value.settings.showNavigation && model.layout.selectedId==null) {
                                val now=rememberTimetableNow()
                                homeCourse(value.schedule,model.selectedDate,now)?.let { next ->
                                    SmallFloatingActionButton(onClick={model.navigate(next.course)},modifier=Modifier.align(Alignment.BottomEnd).padding(end=20.dp,bottom=80.dp+safeBottom).semantics { contentDescription="导航课程" },containerColor=MaterialTheme.colorScheme.primaryContainer) { HomeSymbol(HomeIcon.NAVIGATE) }
                                }
                            }
                            model.detailId?.let { id -> value.schedule.courses.find { it.id==id }?.let {
                                key(id) { CourseDetails(it,value,model,performance.reduced) }
                            } }
                            val inline = model.edit?.takeIf { it.inline }
                            var retained by remember { mutableStateOf<EditPlan?>(null) }
                            SideEffect { if (inline != null) retained = inline }
                            AnimatedVisibility(
                                visible=inline != null,
                                enter=EnterTransition.None,
                                exit=ExitTransition.None,
                            ) {
                                val plan = inline ?: retained ?: return@AnimatedVisibility
                                key(plan.seed.id) {
                                    Box(Modifier.fillMaxSize().consumeWindowInsets(insets)) {
                                        CourseEditor(plan,value,model,performance.reduced,this@AnimatedVisibility)
                                    }
                                }
                            }
                            model.edit?.takeUnless { it.inline }?.let { plan ->
                                key(plan.seed.id) { CourseEditor(plan,value,model,performance.reduced) }
                            }
                            model.periodEdit?.let { plan -> key(plan.index) { PeriodEditor(plan,model) } }
                            if(model.books.open)NativeBookEditor(model.books,value.settings)
                        }
                    }
                }
            }
            }
            model.error?.let { message -> AlertDialog(onDismissRequest={model.error=null},title={Text("操作未完成")},text={Text(message)},confirmButton={TextButton(onClick={model.error=null}) { Text("知道了") }}) }
            LayoutDialogs(model.layout)
            model.notifications.info?.let { text -> AlertDialog(onDismissRequest={model.notifications.info=null},title={Text("通知状态")},text={Text(text)},confirmButton={TextButton(onClick={model.notifications.info=null}) { Text("知道了") }}) }
            if(model.discardAcademic)AlertDialog(
                onDismissRequest={if(!model.academicBusy)model.discardAcademic=false},
                title={Text("放弃这次识别？")},text={Text("识别结果尚未导入，已保存的课表不会改变。")},
                confirmButton={TextButton(onClick=model::confirmDiscardAcademic,enabled=!model.academicBusy) { Text("放弃识别") }},
                dismissButton={TextButton(onClick={model.discardAcademic=false},enabled=!model.academicBusy) { Text("继续核对") }},
            )
            model.collision?.let { collision -> AlertDialog(
                onDismissRequest={model.collision=null},title={Text("与现有课程时间重叠")},
                text={Text(collision.collisions.joinToString("\n") { it.name }+"\n\n仍要保留这门课程吗？")},
                confirmButton={TextButton(enabled=!model.busy,onClick={model.collision=null;model.saveCourse(collision.course,true)}) { Text("仍然保存") }},
                dismissButton={TextButton(onClick={model.collision=null}) { Text("继续编辑") }},
            ) }
        }
    }
}

@Composable
private fun DestinationContent(
    page: NativePage?,
    data: AppData,
    model: DolphinViewModel,
    savedTabs: SaveableStateHolder,
    settingsScroll: ScrollState,
    months: LazyListState,
    safeBottom: Dp,
    keyboard: Boolean,
    reduced: Boolean,
    onAcademic: (Boolean) -> Unit,
    preview: Boolean,
    tab: MainTab,
    mode: CalendarMode,
) {
    if (page != null) {
        NativeSettingsPage(page, data, model, onAcademic, reduced, preview)
        return
    }
    if (data.pendingAcademic != null) {
        com.dolphin.schedule.ui.importing.AcademicPendingBanner(model::openAcademicUpdate)
    }
    val clearance = (if(tab==MainTab.SETTINGS || tab==MainTab.SEARCH || tab==MainTab.OVERVIEW)76.dp else 128.dp) + safeBottom
    savedTabs.SaveableStateProvider(if(tab==MainTab.LIST || tab==MainTab.GRID)mode.name else tab) {
        when (tab) {
            MainTab.LIST -> NativeDayScreen(data,model,clearance)
            MainTab.GRID -> if(mode==CalendarMode.GRID)NativeWeekScreen(data, model, clearance, reducedMotion = reduced) else CalendarContent(data,model,clearance,mode,months)
            MainTab.OVERVIEW -> CalendarContent(data,model,clearance,mode,months)
            MainTab.SEARCH -> NativeSearchScreen(data, model, if (keyboard) 0.dp else clearance)
            MainTab.SETTINGS -> NativeSettingsScreen(data, model, settingsScroll, clearance)
        }
    }
}
