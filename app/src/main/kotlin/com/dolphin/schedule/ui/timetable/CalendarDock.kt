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
internal fun CalendarDock(model: DolphinViewModel,reduced: Boolean,selected: MainTab=model.tab) {
    CapsuleNavigation(selected,model::select,Modifier.fillMaxWidth(),reduced,onToday={
        if(model.tab==MainTab.SETTINGS || model.tab==MainTab.SEARCH)model.showCalendar(CalendarMode.DAY)
        model.returnToday()
    })
}

@Composable
internal fun ViewPicker(model: DolphinViewModel,enabled: Boolean=true,current: CalendarMode=model.calendarMode) {
    var open by remember { mutableStateOf(false) }
    val label=when(current) {
        CalendarMode.GRID -> "按节次"
        CalendarMode.WEEK -> "按时间"
        else -> return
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
    IconButton(onClick={model.select(MainTab.SEARCH)},enabled=enabled,modifier=Modifier.semantics { contentDescription="搜索" }) {
        com.dolphin.schedule.ui.navigation.TabSymbol(MainTab.SEARCH,Modifier.size(23.dp))
    }
    FilledIconButton(onClick={
        model.startEdit(data,inline=true)
    },enabled=enabled,modifier=Modifier.semantics { contentDescription="添加课程" }) {
        HomeSymbol(HomeIcon.ADD)
    }
}
