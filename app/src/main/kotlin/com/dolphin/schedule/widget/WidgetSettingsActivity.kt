package com.dolphin.schedule.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dolphin.schedule.domain.Preferences
import com.dolphin.schedule.ui.common.DolphinTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

internal enum class WidgetTheme(val title: String) { APP("跟随应用"), LIGHT("浅色"), DARK("深色") }
internal data class WidgetDisplayOptions(val theme: WidgetTheme=WidgetTheme.APP,val showRoom: Boolean=true,val showWeekend: Boolean=true)

/** Launcher 的配置入口，只能修改当前应用已有实例的显示选项。 */
class WidgetSettingsActivity: ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id=intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID)
        val response=Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
        setResult(RESULT_CANCELED,response)
        val provider=AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider
        val kind=WidgetUpdates.kindFor(this,provider)
        if(kind==null) { finish();return }
        val current=WidgetUpdates.options(this,id)
        enableEdgeToEdge()
        setContent {
            var theme by rememberSaveable { mutableStateOf(current.theme) }
            var showRoom by rememberSaveable { mutableStateOf(current.showRoom) }
            var showWeekend by rememberSaveable { mutableStateOf(current.showWeekend) }
            var saving by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf(false) }
            val scope=rememberCoroutineScope()
            BackHandler(enabled=saving) { }
            DolphinTheme(Preferences()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        Text("配置课表小组件",style=MaterialTheme.typography.headlineSmall)
                        Text("主题",style=MaterialTheme.typography.titleMedium)
                        Column(Modifier.selectableGroup()) {
                            WidgetTheme.entries.forEach { option ->
                                Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                                    .selectable(selected=theme==option,enabled=!saving,role=Role.RadioButton,onClick={theme=option}),
                                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    RadioButton(selected=theme==option,onClick=null,enabled=!saving)
                                    Text(option.title)
                                }
                            }
                        }
                        val weekly=kind==WidgetKind.WEEK
                        val visible=if(weekly)showWeekend else showRoom
                        Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                            .toggleable(value=visible,enabled=!saving,role=Role.Switch,
                                onValueChange={ if(weekly)showWeekend=it else showRoom=it }),verticalAlignment=Alignment.CenterVertically) {
                            Text(if(weekly)"显示周末" else "显示教室",Modifier.weight(1f))
                            Switch(checked=visible,enabled=!saving,onCheckedChange=null)
                        }
                        if(error)Text("无法保存配置，请检查小组件是否仍在桌面。",color=MaterialTheme.colorScheme.error)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                            TextButton(onClick={finish()},enabled=!saving) { Text("取消") }
                            Button(enabled=!saving,onClick={
                                saving=true;error=false
                                scope.launch {
                                    val saved=try {
                                        WidgetUpdates.saveOptions(this@WidgetSettingsActivity,id,WidgetDisplayOptions(theme,showRoom,showWeekend))
                                    } catch(cancelled: CancellationException) {
                                        throw cancelled
                                    } catch(_: Exception) {
                                        false
                                    }
                                    if(saved) {
                                        setResult(RESULT_OK,response)
                                        finish()
                                    } else {
                                        error=true;saving=false
                                    }
                                }
                            }) { Text("应用") }
                        }
                    }
                }
            }
        }
    }
}
