package com.dolphin.schedule.widget

import android.accessibilityservice.AccessibilityServiceInfo
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dolphin.schedule.NativeActivity
import com.dolphin.schedule.R
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.Course
import com.dolphin.schedule.domain.Term
import com.dolphin.schedule.domain.defaultSchedule
import com.dolphin.schedule.domain.firstMonday
import com.dolphin.schedule.ui.DolphinViewModel
import java.io.FileInputStream
import java.io.File
import java.time.LocalDate
import java.util.concurrent.FutureTask
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TimetableWidgetTest {
    @Test fun independentWidgetInstancesRefreshFromCommittedDataAndValidateCourseLinks() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        check(InstrumentationRegistry.getArguments().getString("allowNativeDataTests")=="true")
        check(Build.HARDWARE in listOf("ranchu","goldfish") && Build.MODEL.startsWith("sdk_"))
        val context=instrumentation.targetContext
        fun <T> onMain(block: ()->T): T {
            val task=FutureTask(block)
            instrumentation.runOnMainSync(task)
            return task.get()
        }
        fun await(label: String,condition: ()->Boolean) {
            val deadline=SystemClock.uptimeMillis()+10_000
            while(!condition()) {
                check(SystemClock.uptimeMillis()<deadline) { label }
                SystemClock.sleep(50)
            }
        }
        fun binding(command: String) {
            val output=instrumentation.uiAutomation.executeShellCommand("appwidget $command --package ${context.packageName} --user 0").use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).bufferedReader().readText()
            }
            check(!output.contains("[ERROR]")) { output }
        }
        binding("grantbind")
        val repository=NativeRepository.get(context)
        val original=runBlocking { (repository.initialize() as RepositoryState.Ready).snapshot.data }
        val today=LocalDate.now()
        val tomorrow=today.plusDays(1)
        val course=Course(id="today-widget",name="合成今日课",room="A101",day=today.dayOfWeek.value,start=1,end=2,weeks=listOf(1),specificDate=today.toString(),temporary=true)
        val next=course.copy(id="tomorrow-widget",name="合成明日课",day=tomorrow.dayOfWeek.value,specificDate=tomorrow.toString())
        val schedule=defaultSchedule().copy(term=Term("小组件学期",firstMonday(today.toString()).toString(),3),courses=listOf(course,next))
        runBlocking { repository.update { it.copy(onboarded=true,schedule=schedule,settings=it.settings.copy(mode="dark",dynamicColor=false)) } }
        val manager=AppWidgetManager.getInstance(context)
        val activity=instrumentation.startActivitySync(Intent(context,NativeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as NativeActivity
        val model=onMain { ViewModelProvider(activity)[DolphinViewModel::class.java] }
        var host=onMain { AppWidgetHost(activity,23467).apply { startListening() } }
        fun bind(provider: Class<*>,height: Int,width: Int=300): AppWidgetHostView = onMain {
            val id=host.allocateAppWidgetId()
            val info=ComponentName(context,provider)
            val options=Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,width)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,height)
            }
            assertTrue(manager.bindAppWidgetIdIfAllowed(id,info,options))
            val infoFromProvider=requireNotNull(manager.getAppWidgetInfo(id))
            assertEquals(WidgetSettingsActivity::class.java.name,infoFromProvider.configure.className)
            host.createView(activity,id,infoFromProvider)
        }
        fun titles(view: View): List<String> = when(view) {
            is TextView -> listOf(view.text.toString())
            is ViewGroup -> (0 until view.childCount).flatMap { titles(view.getChildAt(it)) }
            else -> emptyList()
        }
        fun includes(view: View,title: String)=onMain { title in titles(view) }
        val automation=instrumentation.uiAutomation
        val services=automation.serviceInfo
        val previousFlags=services.flags
        services.flags=previousFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo=services
        fun findText(node: AccessibilityNodeInfo?,label: String): AccessibilityNodeInfo? {
            node ?: return null
            if(node.text?.toString()==label || node.contentDescription?.toString()==label)return node
            for(index in 0 until node.childCount)findText(node.getChild(index),label)?.let { return it }
            return null
        }
        fun clickSetting(label: String) {
            await("没有找到小组件配置项：$label") {
                val labelNode=findText(automation.rootInActiveWindow,label)
                    ?: automation.windows.firstNotNullOfOrNull { findText(it.root,label) } ?: return@await false
                var button: AccessibilityNodeInfo?=labelNode
                while(button!=null && !button.isClickable)button=button.parent
                if(button?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true)true
                else {
                    val bounds=android.graphics.Rect()
                    labelNode.getBoundsInScreen(bounds)
                    if(bounds.isEmpty)false
                    else {
                        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(SystemClock.uptimeMillis(),SystemClock.uptimeMillis(),
                            android.view.MotionEvent.ACTION_DOWN,bounds.exactCenterX(),bounds.exactCenterY(),0))
                        instrumentation.sendPointerSync(android.view.MotionEvent.obtain(SystemClock.uptimeMillis(),SystemClock.uptimeMillis(),
                            android.view.MotionEvent.ACTION_UP,bounds.exactCenterX(),bounds.exactCenterY(),0))
                        true
                    }
                }
            }
        }
        fun widgetColor(view: AppWidgetHostView)=onMain { view.findViewById<TextView>(R.id.widget_title).currentTextColor }
        fun capture(view: View,name: String,widthDp: Int,heightDp: Int)=onMain {
            val density=context.resources.displayMetrics.density
            val width=(widthDp*density).toInt()
            val height=(heightDp*density).toInt()
            view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            view.layout(0,0,width,height)
            val image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
            try {
                view.draw(Canvas(image))
                File(context.cacheDir,"widget-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
            } finally { image.recycle() }
        }
        try {
            val dayA=bind(DayScheduleWidget::class.java,160)
            val dayB=bind(DayScheduleWidget::class.java,160)
            val week=bind(WeekScheduleWidget::class.java,300)
            val nextCard=bind(NextCourseWidget::class.java,150,146)
            await("已绑定的小组件没有显示课表") { includes(dayA,course.name) && includes(dayB,course.name) && includes(week,course.name) &&
                (includes(nextCard,"下一节课") || includes(nextCard,"正在上课")) }
            assertTrue(onMain { titles(nextCard).any { it.endsWith("\nA101") } })
            capture(nextCard,"next",146,150)
            capture(dayA,"day",300,160)
            capture(week,"week",300,300)
            onMain { assertTrue(dayA.findViewById<View>(R.id.widget_settings).performClick()) }
            clickSetting("浅色")
            clickSetting("显示教室")
            clickSetting("应用")
            await("单独配置的小组件未切换到浅色") { widgetColor(dayA)==Color.rgb(0,92,99) }
            assertEquals(Color.rgb(145,220,223),widgetColor(dayB))
            assertFalse(onMain { titles(dayA).any { it.contains("A101") } })
            assertTrue(onMain { titles(dayB).any { it.contains("A101") } })
            onMain { assertTrue(week.findViewById<View>(R.id.widget_settings).performClick()) }
            clickSetting("显示周末")
            clickSetting("应用")
            await("周视图没有隐藏周末") {
                onMain { week.findViewById<View>(R.id.widget_week_6).visibility==View.GONE && week.findViewById<View>(R.id.widget_week_7).visibility==View.GONE }
            }
            // 周末执行时，今天的课程就在隐藏列。先验证恢复周末，再检查改名刷新。
            onMain { assertTrue(week.findViewById<View>(R.id.widget_settings).performClick()) }
            clickSetting("显示周末")
            clickSetting("应用")
            await("周视图没有恢复周末及课程") {
                onMain { week.findViewById<View>(R.id.widget_week_6).visibility==View.VISIBLE &&
                    week.findViewById<View>(R.id.widget_week_7).visibility==View.VISIBLE } && includes(week,course.name)
            }
            onMain { assertTrue(dayA.findViewById<View>(R.id.widget_next).performClick()) }
            await("日课表未切换到明天") { includes(dayA,next.name) }
            assertTrue(includes(dayB,course.name))
            assertFalse(includes(dayB,next.name))
            val renamed=course.copy(name="已提交课程")
            runBlocking { repository.update { it.copy(schedule=schedule.copy(courses=listOf(renamed,next))) } }
            await("课表提交后日视图和周视图未刷新") { includes(dayB,renamed.name) && includes(week,renamed.name) }
            assertTrue(includes(dayA,next.name))
            val savedLink=onMain { dayB.findViewById<View>(R.id.widget_course_row) }
            onMain { assertTrue(savedLink.performClick()) }
            await("点击课程未打开指定日期的详情") { onMain { model.detailId==course.id && model.selectedDate==today } }
            onMain { model.detailId=null }
            runBlocking { repository.update { it.copy(schedule=schedule.copy(courses=listOf(next))) } }
            await("删除课程后小组件仍显示旧内容") { includes(dayB,"当天无课") && !includes(dayB,renamed.name) }
            onMain { model.selectDate(tomorrow);assertTrue(savedLink.performClick()) }
            await("失效链接未回退到对应日期") { onMain { model.selectedDate==today && model.detailId==null } }
            val id=dayA.appWidgetId
            val replacementHostView=onMain {
                host.stopListening()
                host=AppWidgetHost(activity,23467).apply { startListening() }
                host.createView(activity,id,requireNotNull(manager.getAppWidgetInfo(id)))
            }
            await("宿主重建后没有恢复日期和显示配置") { includes(replacementHostView,next.name) && widgetColor(replacementHostView)==Color.rgb(0,92,99) }
            assertFalse(onMain { titles(replacementHostView).any { it.contains("A101") } })
            onMain { host.deleteAppWidgetId(id) }
            await("删除小组件后仍保留实例的日期或显示配置") {
                val saved=context.getSharedPreferences("timetable-widgets",0)
                listOf("date","theme","room","weekend").none { saved.contains("$it-$id") }
            }
        } finally {
            onMain { host.stopListening();host.deleteHost();activity.finishAndRemoveTask() }
            services.flags=previousFlags
            automation.serviceInfo=services
            binding("revokebind")
            runBlocking { repository.update { original } }
        }
    }
}
