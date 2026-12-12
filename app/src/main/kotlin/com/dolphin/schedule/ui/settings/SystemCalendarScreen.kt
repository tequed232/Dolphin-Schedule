package com.dolphin.schedule.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.calendar.*
import com.dolphin.schedule.domain.Schedule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CalendarMaintenance(val preview: CalendarChangePreview,val baseline: Schedule?=null)

@Composable
internal fun SystemCalendarScreen(schedule: Schedule) {
    val context=LocalContext.current
    val ledger=remember(context.applicationContext) { CalendarEventLedger(context.applicationContext) }
    val scope=rememberCoroutineScope()
    val latestSchedule by rememberUpdatedState(schedule)
    var selected by remember { mutableStateOf<CalendarTarget?>(null) }
    var pending by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<CalendarScope?>(null) }
    var choosingCourse by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Pair<Schedule,CalendarImportPlan>?>(null) }
    var maintenance by remember { mutableStateOf<CalendarMaintenance?>(null) }
    var history by remember { mutableStateOf<List<CalendarEventHistory>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val permissions=arrayOf(Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR)

    fun perform(fallback: String,block: suspend ()->Unit) {
        if(busy)return
        busy=true;status=null
        scope.launch {
            try { block() }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(failure: SecurityException) { selected=null;status="请在应用设置中允许读写日历，然后重试。" }
            catch(failure: Exception) { selected=null;status=failure.message ?: fallback }
            finally { busy=false }
        }
    }
    fun readCalendars()=perform("无法读取系统日历") {
        val target=withContext(Dispatchers.IO) { ledger.resolveTarget() }
        selected=target
        val kind=pending
        pending=null
        if(kind==CalendarScope.COURSE)choosingCourse=true
        else if(kind!=null) {
            val baseline=latestSchedule
            preview=baseline to withContext(Dispatchers.Default) { planCalendarImport(baseline,kind,LocalDate.now(),ZoneId.systemDefault()) }
        }
    }
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if(permissions.all { result[it]==true })readCalendars()
        else status="需要读取和写入日历权限才能导入。"
    }
    fun prepare(kind: CalendarScope,courseId: String?=null)=perform("无法生成日历预览") {
        val baseline=latestSchedule
        val plan=withContext(Dispatchers.Default) { planCalendarImport(baseline,kind,LocalDate.now(),ZoneId.systemDefault(),courseId) }
        preview=baseline to plan
    }
    fun prepareUpdate(target: CalendarTarget)=perform("无法核对已导入的事件") {
        val baseline=latestSchedule
        val changes=withContext(Dispatchers.IO) {
            val desired=planCalendarImport(baseline,CalendarScope.TERM,LocalDate.now(),ZoneId.systemDefault())
            ledger.previewUpdates(target,desired.occurrences,baseline)
        }
        maintenance=CalendarMaintenance(changes,baseline)
    }
    fun prepareDelete(target: CalendarTarget,event: CalendarEventHistory?=null)=perform("无法核对要删除的事件") {
        history=null
        val changes=withContext(Dispatchers.IO) {
            ledger.previewDeletion(target,courseId=event?.courseId,eventId=event?.takeIf { it.courseId==null }?.row?.id)
        }
        maintenance=CalendarMaintenance(changes)
    }
    val dateTime=DateTimeFormatter.ofPattern("M月d日 HH:mm").withZone(ZoneId.systemDefault())
    fun whenStarts(value: Long?)=value?.let { dateTime.format(Instant.ofEpochMilli(it)) }.orEmpty()

    fun connect(kind: CalendarScope?) {
        pending=kind
        if(permissions.all { context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED })readCalendars()
        else request.launch(permissions)
    }
    SettingsContent {
        Text("导入系统日历",style=MaterialTheme.typography.titleLarge)
        Text("课程会写入 Dolphin Schedule 专用日历。系统无法创建时，使用可写的本地日历。")
        CalendarScope.entries.forEach { kind ->
            OutlinedButton(enabled=!busy && schedule.courses.isNotEmpty(),onClick={connect(kind)},modifier=Modifier.fillMaxWidth()) { Text(kind.title) }
        }
        if(selected==null)TextButton(enabled=!busy,onClick={connect(null)}) { Text(if(status==null)"管理已导入课程" else "重试") }
        if(status!=null && permissions.any { context.checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED }) {
            TextButton(onClick={ context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+context.packageName))) }) { Text("打开应用设置") }
        }
        selected?.let { target ->
            Text("当前日历 · "+target.name.ifBlank { target.account })
            HorizontalDivider()
            OutlinedButton(enabled=!busy,onClick={prepareUpdate(target)},modifier=Modifier.fillMaxWidth()) { Text("更新已导入课程") }
            OutlinedButton(enabled=!busy,onClick={perform("无法读取日历记录") {
                history=withContext(Dispatchers.IO) { ledger.history(target) }
            }},modifier=Modifier.fillMaxWidth()) { Text("查看同步记录") }
            TextButton(enabled=!busy,onClick={prepareDelete(target)},modifier=Modifier.fillMaxWidth()) {
                Text("删除此日历的全部 Dolphin 事件",color=MaterialTheme.colorScheme.error)
            }
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        status?.let { Text(it,style=MaterialTheme.typography.bodyMedium) }
    }
    if(choosingCourse)AlertDialog(
        onDismissRequest={choosingCourse=false},title={Text("选择课程")},
        text={ LazyColumn(Modifier.heightIn(max=340.dp)) {
            items(schedule.courses,key={it.id}) { course ->
                ListItem(headlineContent={Text(course.name)},supportingContent={Text(com.dolphin.schedule.domain.coursePeriod(course,schedule))},
                    modifier=Modifier.clickable { choosingCourse=false;prepare(CalendarScope.COURSE,course.id) })
            }
        } },confirmButton={TextButton(onClick={choosingCourse=false}) { Text("取消") }},
    )
    val target=selected
    history?.let { entries ->
        val calendar=requireNotNull(target)
        AlertDialog(
            onDismissRequest={history=null},title={Text("同步记录")},
            text={ LazyColumn(Modifier.heightIn(max=360.dp)) {
                item { Text(calendar.name) }
                if(entries.isEmpty())item { Text("此日历没有 Dolphin 事件。") }
                items(entries,key={it.row.id}) { entry ->
                    ListItem(headlineContent={Text(entry.row.title)},
                        supportingContent={ Text(listOf(whenStarts(entry.row.startMillis),if(entry.verified)"已核对" else "内容或身份有变化").joinToString(" · ")) },
                        trailingContent={ if(entry.verified)TextButton(onClick={prepareDelete(calendar,entry)}) {
                            Text(if(entry.courseId==null)"删除事件" else "删除课程事件")
                        } },
                    )
                }
            } },confirmButton={TextButton(onClick={history=null}) { Text("关闭") }},
        )
    }
    maintenance?.let { request ->
        val calendar=requireNotNull(target)
        val updating=request.baseline!=null
        val plan=request.preview
        val action=if(updating)"更新" else "删除"
        AlertDialog(
            onDismissRequest={maintenance=null},title={Text("预览日历$action")},
            text={ LazyColumn(Modifier.heightIn(max=360.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                item {
                    val deleted=plan.changes.count { it.replacement==null }
                    val updated=plan.changes.size-deleted
                    Text(if(updating)"${calendar.name} · 更新 $updated 个，删除 $deleted 个" else "${calendar.name} · 删除 $deleted 个事件")
                }
                if(plan.conflicts.isNotEmpty())item {
                    Text("保留 ${plan.conflicts.size} 个有外部修改或无法核对的事件。",color=MaterialTheme.colorScheme.error)
                }
                items(plan.changes,key={it.original.id}) { change ->
                    val next=change.replacement
                    Text("${whenStarts(change.original.startMillis)} · ${change.original.title}")
                    if(next!=null)Text("更新后 ${whenStarts(next.startMillis)} · ${next.title}${next.location.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()}")
                    else if(updating)Text("课程已移除 · 删除事件")
                }
                items(plan.conflicts,key={it.id}) { conflict -> Text("保留 ${whenStarts(conflict.startMillis)} · ${conflict.title}") }
            } },
            confirmButton={TextButton(enabled=plan.changes.isNotEmpty(),onClick={
                maintenance=null
                if(updating && latestSchedule!=request.baseline)status="课表已变化，请重新生成预览。"
                else perform("操作未完成，请重新核对同步记录") {
                    val count=withContext(Dispatchers.IO) { ledger.applyChanges(calendar,plan.changes) }
                    status=if(updating)"已处理 $count 个事件。" else "已删除 $count 个事件。"
                }
            }) { Text("确认$action") }},
            dismissButton={TextButton(onClick={maintenance=null}) { Text("取消") }},
        )
    }
    preview?.takeIf { target!=null }?.let { (baseline,plan) ->
        val calendar=requireNotNull(target)
        val formatter=DateTimeFormatter.ofPattern("M月d日 HH:mm")
        val timeFormatter=DateTimeFormatter.ofPattern("HH:mm")
        AlertDialog(
            onDismissRequest={preview=null},title={Text("预览日历导入")},
            text={ LazyColumn(Modifier.heightIn(max=340.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                item {
                    Text("${calendar.name} · ${plan.occurrences.size} 个课程实例")
                    Text("时区 ${plan.occurrences.firstOrNull()?.zone ?: ZoneId.systemDefault()} · 写入课程名、时间、教室、教师和备注",
                        style=MaterialTheme.typography.bodySmall)
                }
                if(plan.skipped>0)item { Text("${plan.skipped} 个实例缺少有效时间，已跳过。") }
                items(plan.occurrences.take(8)) { event ->
                    val start=formatter.withZone(event.zone).format(Instant.ofEpochMilli(event.startMillis))
                    val end=timeFormatter.withZone(event.zone).format(Instant.ofEpochMilli(event.endMillis))
                    Text("$start—$end · ${event.title}")
                }
                if(plan.occurrences.size>8)item { Text("另有 ${plan.occurrences.size-8} 个实例") }
            } },
            confirmButton={TextButton(enabled=plan.occurrences.isNotEmpty(),onClick={
                preview=null
                if(latestSchedule!=baseline)status="课表已变化，请重新生成预览。"
                else perform("日历导入未完成，可重新导入已选范围") {
                    val result=withContext(Dispatchers.IO) { ledger.insertMissing(calendar,plan.occurrences) }
                    status="已新增 ${result.inserted} 个事件，${result.existing} 个已存在。"
                }
            }) { Text("确认导入") }},
            dismissButton={TextButton(onClick={preview=null}) { Text("取消") }},
        )
    }
}
