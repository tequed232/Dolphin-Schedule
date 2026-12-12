package com.dolphin.schedule.ui.timetable

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.lazy.grid.*
import com.dolphin.schedule.ui.common.ContinuousCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.domain.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PeriodRange(periods: List<Period>,start: Int,end: Int,change: (Int,Int)->Unit) {
    val haptic=LocalHapticFeedback.current
    val count=periods.size
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        listOf(start,end).forEachIndexed { index,n ->
            val period=periods.getOrNull(n-1)
            Column(Modifier.weight(1f),horizontalAlignment=if(index==0)Alignment.Start else Alignment.End) {
                Text(if(index==0)"开始节次" else "结束节次",style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                Text((if(index==0)period?.start else period?.end).orEmpty().ifBlank { "—" },style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
                Text("第 "+(period?.let { periodLabel(it,n-1) } ?: n.toString())+" 节",style=MaterialTheme.typography.titleSmall,color=colors.primary)
            }
        }
    }
    if(end>count) {
        Text("原节次超出当前作息，可保留或重新选择。",color=colors.error)
        TextButton({change(1,1)}) { Text("重新选择") }
    } else if(count>1) {
        val thumb: @Composable (RangeSliderState)->Unit={
            Box(Modifier.size(22.dp).background(colors.primary,CircleShape).border(2.dp,colors.surface,CircleShape))
        }
        RangeSlider(startThumb=thumb,endThumb=thumb,track={
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val step=size.width/(count-1)
                fun at(index: Int)=Offset((index-1)*step,center.y)
                drawLine(colors.outlineVariant,at(1),at(count),5.dp.toPx(),StrokeCap.Round)
                drawLine(colors.primary,at(start),at(end),5.dp.toPx(),StrokeCap.Round)
                for(i in 1..count)drawCircle(if(i in start..end)colors.onPrimary else colors.onSurfaceVariant,1.dp.toPx(),at(i))
            }
        },value=start.toFloat()..end.toFloat(),onValueChange={ range ->
            val a=range.start.roundToInt().coerceIn(1,count)
            val b=range.endInclusive.roundToInt().coerceIn(a,count)
            if(a!=start || b!=end) {
                change(a,b)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        },valueRange=1f..count.toFloat(),steps=count-2,modifier=Modifier.fillMaxWidth().testTag("course-range"))
    }
}

@Composable
internal fun WeekPicker(weeks: List<Int>,total: Int,apply: (List<Int>)->Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(intArrayOf()) }
    val all=(1..total).toList()
    val options=listOf("整学期" to all,"单周" to all.filter { it%2==1 },"双周" to all.filter { it%2==0 })
    val summary=options.firstOrNull { it.second==weeks && weeks.isNotEmpty() }?.first
        ?: compactWeeks(weeks).ifBlank { "未选择" }
    Surface(onClick={open=true},color=MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("上课周次",fontWeight=FontWeight.Medium)
            Spacer(Modifier.width(16.dp))
            Text(summary,Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.primary)
            Text("更改 ›",color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        options.forEach { (label,values) ->
            FilterChip(weeks==values && values.isNotEmpty(),{apply(values)},label={Text(label)},enabled=values.isNotEmpty())
        }
    }
    if(open)AlertDialog(onDismissRequest={open=false},title={Text("上课周次")},text={
        Column {
            options.forEach { (label,values) ->
                TextButton({apply(values);open=false},Modifier.fillMaxWidth(),enabled=values.isNotEmpty()) { Text(label) }
            }
            TextButton({draft=weeks.toIntArray();custom=true;open=false},Modifier.fillMaxWidth()) { Text("自定义") }
        }
    },confirmButton={TextButton({open=false}) { Text("取消") }})
    if(custom) {
        val selected=remember(draft) { draft.toSet() }
        AlertDialog(onDismissRequest={custom=false},title={Text("已选 ${selected.size} 周")},text={
            Column {
                Row {
                    TextButton({draft=all.toIntArray()}) { Text("全选") }
                    TextButton({draft=intArrayOf()}) { Text("清空") }
                }
                Text(compactWeeks(selected.toList()).ifBlank { "请选择上课周次" },maxLines=2,overflow=TextOverflow.Ellipsis)
                LazyVerticalGrid(GridCells.Adaptive(48.dp),Modifier.heightIn(max=320.dp).padding(top=8.dp),
                    horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    items(maxOf(total,weeks.maxOrNull() ?: 0)) { index ->
                        val n=index+1
                        val active=n in selected
                        val colors=MaterialTheme.colorScheme
                        Surface(selected=active,onClick={draft=(if(active)selected-n else selected+n).toIntArray()},
                            modifier=Modifier.height(48.dp).semantics { contentDescription="第 ${n} 周" },
                            shape=ContinuousCornerShape(12.dp),color=if(active)colors.primary else colors.surfaceContainerHighest,
                            contentColor=if(active)colors.onPrimary else colors.onSurface) {
                            Box(contentAlignment=Alignment.Center) { Text(n.toString().padStart(2,'0'),fontWeight=if(active)FontWeight.Bold else FontWeight.Normal) }
                        }
                    }
                }
            }
        },confirmButton={TextButton({apply(selected.sorted());custom=false},enabled=selected.isNotEmpty()) { Text("确认") }},
            dismissButton={TextButton({custom=false}) { Text("取消") }})
    }
}
