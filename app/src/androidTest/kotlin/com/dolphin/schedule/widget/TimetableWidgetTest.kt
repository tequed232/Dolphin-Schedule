package com.dolphin.schedule.widget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
        runBlocking { repository.update { it.copy(onboarded=true,schedule=schedule) } }
        val manager=AppWidgetManager.getInstance(context)
        val activity=instrumentation.startActivitySync(Intent(context,NativeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as NativeActivity
        val model=onMain { ViewModelProvider(activity)[DolphinViewModel::class.java] }
        val host=onMain { AppWidgetHost(activity,23467).apply { startListening() } }
        fun bind(provider: Class<*>,height: Int): AppWidgetHostView = onMain {
            val id=host.allocateAppWidgetId()
            val info=ComponentName(context,provider)
            val options=Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,300)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,height)
            }
            assertTrue(manager.bindAppWidgetIdIfAllowed(id,info,options))
            host.createView(activity,id,requireNotNull(manager.getAppWidgetInfo(id)))
        }
        fun titles(view: View): List<String> = when(view) {
            is TextView -> listOf(view.text.toString())
            is ViewGroup -> (0 until view.childCount).flatMap { titles(view.getChildAt(it)) }
            else -> emptyList()
        }
        fun includes(view: View,title: String)=onMain { title in titles(view) }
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
            val nextCard=bind(NextCourseWidget::class.java,150)
            await("已绑定的小组件没有显示课表") { includes(dayA,course.name) && includes(dayB,course.name) && includes(week,course.name) &&
                (includes(nextCard,"下一节课") || includes(nextCard,"正在上课")) }
            assertTrue(onMain { titles(nextCard).any { it.endsWith("\nA101") } })
            capture(nextCard,"next",146,150)
            capture(dayA,"day",300,160)
            capture(week,"week",300,300)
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
            onMain {
                val id=dayA.appWidgetId
                assertNotNull(context.getSharedPreferences("timetable-widgets",0).getString("date-$id",null))
                host.deleteAppWidgetId(id)
            }
            await("删除小组件后仍保留实例日期") { !context.getSharedPreferences("timetable-widgets",0).contains("date-${dayA.appWidgetId}") }
        } finally {
            onMain { host.stopListening();host.deleteHost();activity.finishAndRemoveTask() }
            binding("revokebind")
            runBlocking { repository.update { original } }
        }
    }
}
