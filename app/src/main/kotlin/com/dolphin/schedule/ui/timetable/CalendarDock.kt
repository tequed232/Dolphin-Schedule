package com.dolphin.schedule.ui.timetable

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.R
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.*
import com.dolphin.schedule.ui.common.*
import com.dolphin.schedule.ui.navigation.TabSymbol

@Composable
internal fun CalendarDock(model: DolphinViewModel,data: AppData,reduced: Boolean) {
    val grid=model.tab==MainTab.GRID
    val tasks=!grid && model.calendarMode==CalendarMode.TASKS
    var menu by remember { mutableStateOf(false) }
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().testTag("capsule-navigation"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        val alternate=if(grid)MainTab.LIST else MainTab.GRID
        Surface(onClick={ if(grid)model.showCalendar(CalendarMode.DAY) else model.select(MainTab.GRID) },
            modifier=Modifier.size(56.dp).semantics { contentDescription=alternate.title },shape=CircleShape,color=colors.surfaceContainer,shadowElevation=3.dp) {
            Box(contentAlignment=Alignment.Center) { TabSymbol(alternate,Modifier.size(25.dp)) }
        }
        Surface(Modifier.weight(1f).height(60.dp),shape=CircleShape,color=colors.surfaceContainer,shadowElevation=3.dp) {
            Row(Modifier.padding(4.dp)) {
                listOf(false,true).forEach { task ->
                    val active=task==tasks
                    val tint by animateColorAsState(if(active)colors.primary else colors.onSurfaceVariant,tween(if(reduced)0 else DolphinMotion.SELECTION))
                    Surface(selected=active,onClick={
                        when {
                            task -> model.showCalendar(CalendarMode.TASKS)
                            tasks -> model.returnToCalendar()
                            else -> menu=true
                        }
                    },modifier=Modifier.weight(1f).fillMaxHeight().semantics {
                        contentDescription=if(task)"待办" else if(grid)"平铺" else "列表"
                        role=Role.Tab
                    },shape=CircleShape,color=if(active)colors.primaryContainer else Color.Transparent,contentColor=tint) {
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            DolphinSymbol(if(task)R.drawable.ms_event_note else R.drawable.ms_calendar_month,Modifier.size(21.dp))
                            Text(if(task)"待办" else "日历 ▾",style=MaterialTheme.typography.labelSmall,maxLines=1)
                        }
                    }
                }
            }
            DropdownMenu(menu,{menu=false}) {
                CalendarMode.entries.filter { it!=CalendarMode.TASKS }.forEach { mode ->
                    DropdownMenuItem(text={Text(mode.title)},onClick={menu=false;model.showCalendar(mode)})
                }
                DropdownMenuItem(text={Text("平铺排课")},onClick={menu=false;model.select(MainTab.GRID)})
            }
        }
        Surface(onClick={
            if(tasks)model.taskEdit=DayTask(date=model.selectedDate.toString(),title="")
            else model.startEdit(data,inline=true)
        },modifier=Modifier.size(56.dp).semantics { contentDescription=if(tasks)"添加待办" else "添加课程" },
            shape=CircleShape,color=colors.primary,contentColor=colors.onPrimary,shadowElevation=3.dp) {
            Box(contentAlignment=Alignment.Center) { HomeSymbol(HomeIcon.ADD,Modifier.size(28.dp)) }
        }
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
