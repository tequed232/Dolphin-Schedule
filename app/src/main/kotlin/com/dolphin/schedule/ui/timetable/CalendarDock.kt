package com.dolphin.schedule.ui.timetable

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.*
import com.dolphin.schedule.ui.navigation.CapsuleNavigation

@Composable
internal fun CalendarDock(model: DolphinViewModel,reduced: Boolean) {
    CapsuleNavigation(model.tab,model::select,Modifier.fillMaxWidth(),reduced,onToday={
        if(model.tab==MainTab.SETTINGS || model.tab==MainTab.SEARCH)model.showCalendar(CalendarMode.DAY)
        model.returnToday()
    })
}

@Composable
internal fun ViewPicker(model: DolphinViewModel,enabled: Boolean=true) {
    var open by remember { mutableStateOf(false) }
    val current=model.calendarMode
    val label=when(current) {
        CalendarMode.DAY,CalendarMode.GRID -> "按节次"
        CalendarMode.TIME,CalendarMode.WEEK -> "按时间"
        CalendarMode.AGENDA -> "按日程"
        CalendarMode.TASKS -> "待办"
        CalendarMode.MONTH -> return
    }
    Box {
        TextButton(onClick={open=true},enabled=enabled,contentPadding=PaddingValues(horizontal=4.dp),
            modifier=Modifier.semantics { contentDescription="切换视图" }) {
            Text(label,maxLines=1)
            HomeSymbol(HomeIcon.NEXT,Modifier.size(18.dp).rotate(90f))
        }
        DropdownMenu(open,{open=false}) {
            CalendarMode.entries.filter { it.owner==current.owner }.forEach { mode ->
                DropdownMenuItem(text={Text(mode.title,color=if(mode==current)MaterialTheme.colorScheme.primary else LocalContentColor.current)},
                    onClick={open=false;model.showCalendar(mode)})
            }
        }
    }
}

@Composable
internal fun QuickTools(data: AppData,model: DolphinViewModel,enabled: Boolean=true) {
    val tasks=model.tab==MainTab.LIST && model.calendarMode==CalendarMode.TASKS
    IconButton(onClick={model.select(MainTab.SEARCH)},enabled=enabled,modifier=Modifier.semantics { contentDescription="搜索" }) {
        com.dolphin.schedule.ui.navigation.TabSymbol(MainTab.SEARCH,Modifier.size(23.dp))
    }
    FilledIconButton(onClick={
        if(tasks)model.taskEdit=DayTask(date=model.selectedDate.toString(),title="")
        else model.startEdit(data,inline=true)
    },enabled=enabled,modifier=Modifier.semantics { contentDescription=if(tasks)"添加待办" else "添加课程" }) {
        HomeSymbol(HomeIcon.ADD)
    }
}

@Composable
internal fun TaskDialog(task: DayTask,model: DolphinViewModel) {
    var title by androidx.compose.runtime.saveable.rememberSaveable(task.id) { mutableStateOf(task.title) }
    var deleting by remember { mutableStateOf(false) }
    fun close() { if(!model.busy)model.taskEdit=null }
    AlertDialog(onDismissRequest=::close,title={Text(if(deleting)"删除这条待办？" else "待办 · "+task.date)},text={
        if(deleting)Text(task.title) else Column {
            OutlinedTextField(title,{title=it.take(300)},label={Text("待办内容")})
            if(task.title.isNotEmpty())TextButton({deleting=true}) { Text("删除",color=MaterialTheme.colorScheme.error) }
        }
    },confirmButton={TextButton({
        model.change(after=::close) { data ->
            val others=data.tasks.filterNot { it.id==task.id }
            data.copy(tasks=if(deleting)others else others+task.copy(title=title.trim()))
        }
    },enabled=!model.busy && (deleting || title.isNotBlank())) { Text(if(deleting)"确认删除" else "完成") }},
        dismissButton={TextButton(::close) { Text("取消") }})
}
