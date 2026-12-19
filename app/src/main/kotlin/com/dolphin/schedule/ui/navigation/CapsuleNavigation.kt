package com.dolphin.schedule.ui.navigation

import com.dolphin.schedule.ui.MainTab
import com.dolphin.schedule.R
import com.dolphin.schedule.ui.common.DolphinMotion
import com.dolphin.schedule.ui.common.DolphinSymbol
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp


internal val dockTabs=listOf(MainTab.LIST,MainTab.GRID,MainTab.OVERVIEW,MainTab.SETTINGS)

@Composable
fun CapsuleNavigation(
    selected: MainTab,
    onSelect: (MainTab)->Unit,
    modifier: Modifier=Modifier,
    reduced: Boolean=false,
    onToday: ()->Unit={},
) {
    val colors=MaterialTheme.colorScheme
    val edge=BorderStroke(0.5.dp,colors.onSurface.copy(alpha=.10f))
    val duration=if(reduced)0 else DolphinMotion.SELECTION
    Row(modifier.widthIn(max=320.dp).height(56.dp).testTag("capsule-navigation"),
        horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        Surface(onClick=onToday,modifier=Modifier.size(52.dp).semantics { contentDescription="回到今天" },
            shape=CircleShape,color=colors.surfaceContainerHigh,border=edge,contentColor=colors.primary,shadowElevation=4.dp) {
            Box(contentAlignment=Alignment.Center) { Text("今",fontSize=20.sp,fontWeight=FontWeight.SemiBold) }
        }
        Surface(Modifier.weight(1f).fillMaxHeight(),shape=CircleShape,color=colors.surfaceContainerHigh,border=edge,shadowElevation=4.dp) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
                val density=LocalDensity.current
                val unit=(maxWidth/4.6f).coerceAtLeast(48.dp)
                val expanded=maxWidth-unit*3
                val activeIndex=dockTabs.indexOf(selected)
                val left=unit*activeIndex.coerceAtLeast(0)
                val target=with(density) { Rect(left.toPx(),0f,(left+expanded).toPx(),48.dp.toPx()) }
                val indicator=animateRectAsState(target,tween(duration,easing=DolphinMotion.standard),label="选中背景")
                if(activeIndex>=0)Canvas(Modifier.fillMaxSize()) {
                    val bounds=indicator.value
                    drawRoundRect(colors.primaryContainer,bounds.topLeft,bounds.size,CornerRadius(bounds.height/2))
                }
                val selection=updateTransition(selected,label="导航选择")
                Row(Modifier.fillMaxSize().selectableGroup()) {
                    dockTabs.forEach { tab ->
                        val active=tab==selected
                        val fraction by selection.animateFloat(
                            transitionSpec={ tween(duration,easing=DolphinMotion.standard) },
                            label=tab.title
                        ) { if(it==tab) 1f else 0f }
                        val interaction=remember(tab) { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()
                        val scale=animateFloatAsState(if(pressed && !reduced).95f else 1f,tween(if(reduced)0 else DolphinMotion.PRESS),label="按压")
                        val tint=if(active)colors.onPrimaryContainer else colors.onSurfaceVariant
                        Surface(selected=active,onClick={onSelect(tab)},interactionSource=interaction,
                            modifier=Modifier.weight(unit.value+(expanded.value-unit.value)*fraction).fillMaxHeight()
                                .semantics { contentDescription=tab.title;role=Role.Tab }
                                .graphicsLayer { scaleX=scale.value;scaleY=scale.value },
                            shape=CircleShape,color=Color.Transparent,contentColor=tint) {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                                TabSymbol(tab,Modifier.size(21.dp),selected=active)
                                if(fraction>0f)Text(tab.title,Modifier
                                    .layout { measurable, _ ->
                                        val label=measurable.measure(Constraints())
                                        layout((label.width*fraction).roundToInt(),label.height) {
                                            label.placeRelative(0,0)
                                        }
                                    }
                                    .graphicsLayer { alpha=(2*fraction-1f).coerceIn(0f,1f) }
                                    .padding(start=4.dp),softWrap=false,style=MaterialTheme.typography.labelLarge,
                                    fontSize=(14f.coerceAtMost((expanded.value-34f)/(2*density.fontScale))).coerceAtLeast(10f).sp,
                                    fontWeight=FontWeight.SemiBold,maxLines=1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TabSymbol(tab: MainTab,modifier: Modifier=Modifier,selected: Boolean=false) {
    val resource=when(tab) {
        MainTab.LIST->if(selected)R.drawable.ms_view_agenda_filled else R.drawable.ms_view_agenda
        MainTab.GRID->if(selected)R.drawable.ms_view_week_filled else R.drawable.ms_view_week
        MainTab.OVERVIEW->R.drawable.ms_calendar_month
        MainTab.SEARCH->R.drawable.ms_search
        MainTab.SETTINGS->if(selected)R.drawable.ms_account_circle_filled else R.drawable.ms_account_circle
    }
    DolphinSymbol(resource,modifier)
}
