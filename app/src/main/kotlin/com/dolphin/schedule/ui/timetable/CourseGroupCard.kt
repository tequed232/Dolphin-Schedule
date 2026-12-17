package com.dolphin.schedule.ui.timetable

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.common.ContinuousCornerShape

@Composable
internal fun CourseGroupCard(group: CourseGroup, schedule: Schedule, open: ((Course) -> Unit)? = null) {
    val (background, ink) = coursePalette(group.color)
    val first = group.meetings.first()
    Surface(Modifier.fillMaxWidth(), shape = ContinuousCornerShape(20.dp), color = background, contentColor = ink) {
        Column {
            val header = if (open != null && group.meetings.size == 1) Modifier.clickable { open(first) } else Modifier
            Row(header.fillMaxWidth().padding(start=16.dp, end=16.dp, top=14.dp, bottom=6.dp)) {
                Text(group.name, Modifier.weight(1f), style=MaterialTheme.typography.titleMedium, fontWeight=FontWeight.Bold)
                if (group.meetings.size > 1) Text("${group.meetings.size} 条安排", style=MaterialTheme.typography.labelMedium)
            }
            group.meetings.forEachIndexed { index, meeting ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal=16.dp), color=ink.copy(alpha=.16f))
                val row = if (open == null) Modifier else Modifier.clickable { open(meeting) }
                Column(row.fillMaxWidth().padding(horizontal=16.dp, vertical=10.dp), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    val day = meeting.specificDate ?: "周${"一二三四五六日"[meeting.day-1]}"
                    Text("$day · ${coursePeriod(meeting, schedule)}", style=MaterialTheme.typography.bodyMedium, fontWeight=FontWeight.SemiBold)
                    if (meeting.specificDate == null) Text("第 ${compactWeeks(meeting.weeks).ifBlank { "无" }} 周", style=MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text(meeting.room.ifBlank { "地点待补充" }, Modifier.weight(1f), style=MaterialTheme.typography.bodyMedium)
                        if (meeting.teacher.isNotBlank()) Text(meeting.teacher, Modifier.widthIn(max=120.dp), style=MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
