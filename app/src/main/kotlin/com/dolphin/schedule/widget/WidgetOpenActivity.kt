package com.dolphin.schedule.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.dolphin.schedule.NativeActivity
import java.time.LocalDate
import java.util.UUID

internal data class WidgetRoute(val id: Int,val date: LocalDate,val courseId: String?,val action: String)

internal fun parseWidgetRoute(uri: Uri?): WidgetRoute? {
    if(uri?.scheme!="dolphin-widget" || uri.authority!="open")return null
    val parts=uri.pathSegments
    if(parts.size!=3)return null
    val id=parts[0].toIntOrNull()?.takeIf { it>0 } ?: return null
    val date=runCatching { LocalDate.parse(parts[1]) }.getOrNull()?.takeIf { it in firstWidgetDate..lastWidgetDate } ?: return null
    val action=parts[2].takeIf { it in setOf("view","week","navigate") } ?: return null
    val course=uri.getQueryParameter("course")?.takeIf(String::isNotBlank)
    if((course?.length ?: 0)>200 || (course==null && action=="navigate"))return null
    return WidgetRoute(id,date,course,action)
}

internal object WidgetRoutes {
    const val TOKEN="widgetRoute"
    private var pending: Pair<String,WidgetRoute>?=null
    @Synchronized fun issue(route: WidgetRoute): String = UUID.randomUUID().toString().also { pending=it to route }
    @Synchronized fun consume(token: String): WidgetRoute? {
        val item=pending?.takeIf { it.first==token } ?: return null
        pending=null
        return item.second
    }
}

class WidgetOpenActivity: Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val route=parseWidgetRoute(intent.data)
        val provider=route?.let { AppWidgetManager.getInstance(this).getAppWidgetInfo(it.id)?.provider }
        if(route!=null && provider?.packageName==packageName) {
            startActivity(Intent(this,NativeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(WidgetRoutes.TOKEN,WidgetRoutes.issue(route)))
        }
        finish()
    }
}
