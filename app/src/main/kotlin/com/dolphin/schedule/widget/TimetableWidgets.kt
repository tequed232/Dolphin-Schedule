package com.dolphin.schedule.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.dolphin.schedule.R
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.domain.AppData
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class NextCourseWidget: TimetableWidget(WidgetKind.NEXT)
class DayScheduleWidget: TimetableWidget(WidgetKind.DAY)
class WeekScheduleWidget: TimetableWidget(WidgetKind.WEEK)

abstract class TimetableWidget internal constructor(private val kind: WidgetKind): AppWidgetProvider() {
    override fun onUpdate(context: Context,manager: AppWidgetManager,ids: IntArray) {
        render(context,ids)
    }

    override fun onAppWidgetOptionsChanged(context: Context,manager: AppWidgetManager,id: Int,options: Bundle) {
        render(context,intArrayOf(id))
    }

    override fun onDeleted(context: Context,ids: IntArray) {
        WidgetUpdates.run(goAsync()) {
            val edit=WidgetUpdates.preferences(context).edit()
            ids.forEach { edit.remove("date-$it").remove("theme-$it").remove("room-$it").remove("weekend-$it") }
            edit.apply()
            WidgetUpdates.refreshClock(context,WidgetUpdates.read(context))
        }
    }

    override fun onReceive(context: Context,intent: Intent) {
        if(intent.action!=WidgetUpdates.NAVIGATE) {
            super.onReceive(context,intent)
            return
        }
        val id=intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID)
        val direction=intent.getStringExtra("direction") ?: return
        if(direction !in setOf("previous","next","today","refresh"))return
        render(context,intArrayOf(id),direction)
    }

    private fun render(context: Context,ids: IntArray,direction: String="refresh") {
        WidgetUpdates.run(goAsync()) {
            val provider=ComponentName(context,javaClass)
            val manager=AppWidgetManager.getInstance(context)
            val data=WidgetUpdates.read(context)
            val now=LocalDateTime.now()
            ids.forEach { id ->
                if(manager.getAppWidgetInfo(id)?.provider!=provider)return@forEach
                WidgetUpdates.changeDate(context,id,kind,direction,now.toLocalDate())
                WidgetUpdates.render(context,manager,provider,id,kind,data,now)
            }
            WidgetUpdates.refreshClock(context,data)
        }
    }
}

class WidgetRefreshReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        WidgetUpdates.run(goAsync()) { WidgetUpdates.refreshAll(context) }
    }
}

internal object WidgetUpdates {
    const val NAVIGATE="com.dolphin.schedule.widget.NAVIGATE"
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val lock=Mutex()
    private val providers=listOf(WidgetKind.NEXT to NextCourseWidget::class.java,WidgetKind.DAY to DayScheduleWidget::class.java,WidgetKind.WEEK to WeekScheduleWidget::class.java)
    private val columns=listOf(R.id.widget_week_1,R.id.widget_week_2,R.id.widget_week_3,R.id.widget_week_4,R.id.widget_week_5,R.id.widget_week_6,R.id.widget_week_7)

    fun run(pending: BroadcastReceiver.PendingResult?,block: suspend ()->Unit) {
        scope.launch {
            try { lock.withLock { block() } }
            catch(failure: Exception) { android.util.Log.w("DolphinWidget","小组件刷新未完成",failure) }
            finally { pending?.finish() }
        }
    }

    fun preferences(context: Context)=context.getSharedPreferences("timetable-widgets",Context.MODE_PRIVATE)

    fun kindFor(context: Context,provider: ComponentName?): WidgetKind? =
        providers.firstOrNull { (_,type) -> ComponentName(context,type)==provider }?.first

    fun options(context: Context,id: Int): WidgetDisplayOptions {
        val store=preferences(context)
        val theme=WidgetTheme.entries.firstOrNull { it.name==store.getString("theme-$id",null) } ?: WidgetTheme.APP
        return WidgetDisplayOptions(theme,store.getBoolean("room-$id",true),store.getBoolean("weekend-$id",true))
    }

    suspend fun saveOptions(context: Context,id: Int,options: WidgetDisplayOptions): Boolean=withContext(Dispatchers.IO) {
        lock.withLock {
            val manager=AppWidgetManager.getInstance(context)
            val provider=manager.getAppWidgetInfo(id)?.provider ?: return@withLock false
            val kind=kindFor(context,provider) ?: return@withLock false
            if(!preferences(context).edit().putString("theme-$id",options.theme.name)
                .putBoolean("room-$id",options.showRoom).putBoolean("weekend-$id",options.showWeekend).commit())return@withLock false
            val data=read(context)
            render(context,manager,provider,id,kind,data,LocalDateTime.now())
            refreshClock(context,data)
            true
        }
    }

    suspend fun read(context: Context)=runCatching { NativeRepository.get(context).widgetData() }.getOrNull()

    fun changeDate(context: Context,id: Int,kind: WidgetKind,direction: String,today: LocalDate) {
        val store=preferences(context)
        val key="date-$id"
        if(kind==WidgetKind.NEXT || direction=="refresh")return
        val date=pinnedDate(context,id,kind,today)
        when(direction) {
            "today" -> store.edit().remove(key).apply()
            "previous","next" -> {
                val offset=if(direction=="previous")-kind.step else kind.step
                val changed=date.plusDays(offset).coerceIn(firstWidgetDate,lastWidgetDate)
                store.edit().putString(key,widgetDate(kind,changed).toString()).apply()
            }
        }
    }

    private fun pinnedDate(context: Context,id: Int,kind: WidgetKind,today: LocalDate): LocalDate {
        val saved=preferences(context).getString("date-$id",null)
        val date=if(kind==WidgetKind.NEXT || saved==null)today else runCatching { LocalDate.parse(saved) }.getOrDefault(today)
        return widgetDate(kind,date.coerceIn(firstWidgetDate,lastWidgetDate))
    }

    suspend fun refreshAll(context: Context) {
        val manager=AppWidgetManager.getInstance(context)
        val active=providers.map { (kind,provider) -> kind to ComponentName(context,provider) }
            .map { (kind,provider) -> Triple(kind,provider,manager.getAppWidgetIds(provider)) }
        if(active.all { it.third.isEmpty() }) { updateAlarm(context,null);return }
        val data=read(context)
        val now=LocalDateTime.now()
        active.forEach { (kind,provider,ids) -> ids.forEach { render(context,manager,provider,it,kind,data,now) } }
        refreshClock(context,data)
    }

    fun refreshClock(context: Context,data: AppData?=null) {
        val manager=AppWidgetManager.getInstance(context)
        val hasNext=manager.getAppWidgetIds(ComponentName(context,NextCourseWidget::class.java)).isNotEmpty()
        val hasAny=hasNext || providers.any { (_,provider) -> manager.getAppWidgetIds(ComponentName(context,provider)).isNotEmpty() }
        val now=LocalDateTime.now()
        val next=when {
            !hasAny -> null
            data!=null && hasNext -> nextWidgetRefresh(data.schedule,now)
            else -> now.toLocalDate().plusDays(1).atStartOfDay()
        }
        updateAlarm(context,next)
    }

    private fun updateAlarm(context: Context,next: LocalDateTime?) {
        val alarm=context.getSystemService(AlarmManager::class.java)
        val pending=PendingIntent.getBroadcast(context,0,Intent(context,WidgetRefreshReceiver::class.java).setAction("widget-clock"),PendingIntent.FLAG_IMMUTABLE)
        if(next==null)alarm.cancel(pending)
        else alarm.set(AlarmManager.RTC,next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),pending)
    }

    fun render(context: Context,manager: AppWidgetManager,provider: ComponentName,id: Int,kind: WidgetKind,data: AppData?,now: LocalDateTime) {
        val date=pinnedDate(context,id,kind,now.toLocalDate())
        val options=options(context,id)
        val dimensions=manager.getAppWidgetOptions(id)
        val compactNext=kind==WidgetKind.NEXT && dimensions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,140)<172
        val palette=palette(context,data,options.theme)
        val snapshot=data?.let { widgetSnapshot(it.schedule,kind,date,now) }
        val views=RemoteViews(context.packageName,R.layout.widget_timetable)
        views.removeAllViews(R.id.widget_content)
        views.setViewVisibility(R.id.widget_bottom,if(compactNext)View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_navigation,View.GONE)
        views.setViewVisibility(R.id.widget_settings,if(compactNext)View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_small_settings,if(compactNext)View.VISIBLE else View.GONE)
        views.setInt(R.id.widget_surface,"setBackgroundResource",if(palette.dark)R.drawable.widget_background_dark else R.drawable.widget_background)
        views.setTextViewText(R.id.widget_title,snapshot?.heading ?: "海豚课表")
        for(view in intArrayOf(R.id.widget_title,R.id.widget_refresh,R.id.widget_settings,R.id.widget_small_settings,R.id.widget_date,R.id.widget_previous,R.id.widget_next,R.id.widget_navigation))views.setTextColor(view,palette.accent)
        views.setOnClickPendingIntent(R.id.widget_title,open(context,id,date,week=kind==WidgetKind.WEEK))
        views.setOnClickPendingIntent(R.id.widget_refresh,action(context,provider,id,"refresh"))
        val settings=Intent(context,WidgetSettingsActivity::class.java).setData(Uri.parse("dolphin-widget://settings/$id"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
        val configure=PendingIntent.getActivity(context,0,settings,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        views.setOnClickPendingIntent(R.id.widget_settings,configure)
        views.setOnClickPendingIntent(R.id.widget_small_settings,configure)
        views.setViewVisibility(R.id.widget_date_controls,if(kind==WidgetKind.NEXT)View.GONE else View.VISIBLE)
        if(kind!=WidgetKind.NEXT) {
            val end=if(kind==WidgetKind.WEEK)"–${date.plusDays(6).coerceAtMost(lastWidgetDate).let { "${it.monthValue}/${it.dayOfMonth}" }}" else ""
            val teaching=snapshot?.teachingWeek?.let { " · 第 ${it} 周" }.orEmpty()
            views.setTextViewText(R.id.widget_date,"${date.monthValue}/${date.dayOfMonth}$end$teaching")
            val step=if(kind==WidgetKind.WEEK)"周" else "天"
            views.setContentDescription(R.id.widget_previous,"上一$step")
            views.setContentDescription(R.id.widget_next,"下一$step")
            views.setContentDescription(R.id.widget_date,"回到"+if(kind==WidgetKind.WEEK)"本周" else "今天")
            views.setOnClickPendingIntent(R.id.widget_previous,action(context,provider,id,"previous"))
            views.setOnClickPendingIntent(R.id.widget_next,action(context,provider,id,"next"))
            views.setOnClickPendingIntent(R.id.widget_date,action(context,provider,id,"today"))
        }
        val height=dimensions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,if(kind==WidgetKind.WEEK)240 else 120)
        when {
            snapshot==null -> views.addView(R.id.widget_content,row(context,palette,"打开海豚课表","课表将在首次保存后显示",target=open(context,id,date)))
            kind==WidgetKind.NEXT -> {
                val course=snapshot.days.firstOrNull()?.courses?.singleOrNull()
                if(course==null)views.addView(R.id.widget_content,row(context,palette,"暂时没有课程","",target=open(context,id,date)))
                else {
                    val day=if(course.date==date)"" else "${course.date.monthValue}/${course.date.dayOfMonth} "
                    views.addView(R.id.widget_content,row(context,palette,course.name,listOf(day+course.time,course.room.takeIf { options.showRoom }.orEmpty()).filter(String::isNotBlank).joinToString("\n"),target=open(context,id,course.date,course.id),expanded=true))
                    if(course.room.isNotBlank()) {
                        views.setViewVisibility(R.id.widget_bottom,View.VISIBLE)
                        views.setViewVisibility(R.id.widget_navigation,View.VISIBLE)
                        views.setOnClickPendingIntent(R.id.widget_navigation,open(context,id,course.date,course.id,navigate=true))
                    }
                }
            }
            kind==WidgetKind.DAY -> {
                val courses=snapshot.days.single().courses
                val limit=((height-80)/34).coerceIn(1,8)
                if(courses.isEmpty())views.addView(R.id.widget_content,row(context,palette,"当天无课","",target=open(context,id,date)))
                courses.take(limit).forEach { course ->
                    views.addView(R.id.widget_content,row(context,palette,course.name,listOf(course.time,course.room.takeIf { options.showRoom }.orEmpty()).filter(String::isNotBlank).joinToString(" · "),target=open(context,id,date,course.id)))
                }
                if(courses.size>limit)views.addView(R.id.widget_content,row(context,palette,"另有 ${courses.size-limit} 门","",target=open(context,id,date),compact=true))
            }
            else -> {
                val week=RemoteViews(context.packageName,R.layout.widget_week)
                val limit=((height-108)/29).coerceIn(2,8)
                snapshot.days.forEachIndexed { index,day ->
                    val column=columns[index]
                    if(!options.showWeekend && day.date.dayOfWeek.value>5) {
                        week.setViewVisibility(column,View.GONE)
                        return@forEachIndexed
                    }
                    week.addView(column,row(context,palette,day.label.substringBefore(' '),day.label.substringAfter(' '),
                        target=open(context,id,day.date),compact=true))
                    day.courses.take(limit).forEach { course ->
                        week.addView(column,row(context,palette,course.name,course.time.substringBefore('—'),target=open(context,id,day.date,course.id),compact=true))
                    }
                    if(day.courses.size>limit)week.addView(column,row(context,palette,"+${day.courses.size-limit}","",target=open(context,id,day.date),compact=true))
                }
                views.addView(R.id.widget_content,week)
            }
        }
        manager.updateAppWidget(id,views)
    }

    private fun action(context: Context,provider: ComponentName,id: Int,direction: String): PendingIntent {
        val intent=Intent(NAVIGATE).setComponent(provider).setData(Uri.parse("dolphin-widget://change/$id/$direction"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id).putExtra("direction",direction)
        return PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun open(context: Context,id: Int,date: LocalDate,course: String?=null,navigate: Boolean=false,week: Boolean=false): PendingIntent {
        val uri=Uri.Builder().scheme("dolphin-widget").authority("open").appendPath(id.toString())
            .appendPath(date.toString()).appendPath(if(navigate)"navigate" else if(week)"week" else "view")
            .appendQueryParameter("course",course.orEmpty()).build()
        return PendingIntent.getActivity(context,0,Intent(context,WidgetOpenActivity::class.java).setData(uri),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun row(
        context: Context,palette: WidgetPalette,label: String,meta: String,target: PendingIntent,compact: Boolean=false,expanded: Boolean=false,
    ): RemoteViews =
        RemoteViews(context.packageName,if(expanded)R.layout.widget_course_expanded else R.layout.widget_course).apply {
            setTextViewText(R.id.widget_course_title,label)
            setTextViewText(R.id.widget_course_meta,meta)
            setTextColor(R.id.widget_course_title,palette.text)
            setTextColor(R.id.widget_course_meta,palette.accent)
            setViewVisibility(R.id.widget_course_meta,if(meta.isBlank())View.GONE else View.VISIBLE)
            if(compact)setTextViewTextSize(R.id.widget_course_title,android.util.TypedValue.COMPLEX_UNIT_SP,11f)
            setContentDescription(R.id.widget_course_row,listOf(label,meta).filter(String::isNotBlank).joinToString("，"))
            setOnClickPendingIntent(R.id.widget_course_row,target)
        }

    private data class WidgetPalette(val dark: Boolean,val text: Int,val accent: Int)
    private fun palette(context: Context,data: AppData?,theme: WidgetTheme): WidgetPalette {
        val mode=if(theme==WidgetTheme.APP)data?.settings?.mode else theme.name.lowercase(java.util.Locale.ROOT)
        val dark=when(mode) {
            "dark" -> true
            "light" -> false
            else -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        }
        val accent=if(Build.VERSION.SDK_INT>=31 && theme==WidgetTheme.APP && data?.settings?.dynamicColor==true)
            context.getColor(if(dark)android.R.color.system_accent1_200 else android.R.color.system_accent1_800)
        else if(dark)Color.rgb(145,220,223) else Color.rgb(0,92,99)
        return WidgetPalette(dark,if(dark)Color.rgb(235,247,248) else Color.rgb(20,49,54),accent)
    }
}
