package com.dolphin.schedule

import android.content.Intent
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dolphin.schedule.academic.AcademicActivity
import com.dolphin.schedule.academic.AcademicPolicy
import com.dolphin.schedule.academic.LegacyAcademicActivity
import androidx.webkit.WebViewFeature
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.coursesOn
import com.dolphin.schedule.notifications.Notifications
import com.dolphin.schedule.ui.DolphinApp
import com.dolphin.schedule.ui.DolphinViewModel
import com.dolphin.schedule.ui.MainTab
import com.dolphin.schedule.widget.WidgetRoutes
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 正式启动入口；教务浏览通过独立 Activity 返回识别结果。 */
class SchedulePageActivity : NativeActivity()

open class NativeActivity: ComponentActivity() {
    private val child=registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode==RESULT_OK && result.data!=null) {
            if (this is SchedulePageActivity) {
                setResult(RESULT_OK,result.data)
                finish()
            } else {
                result.data?.getStringExtra("date")?.let { model.selectDate(java.time.LocalDate.parse(it)) }
                model.select(if (result.data?.getBooleanExtra("grid",false)==true) MainTab.GRID else MainTab.LIST)
            }
        }
    }

    private val model: DolphinViewModel by viewModels()
    private val academic=registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.academicResult(it.resultCode,it.data) }
    private val dataChanged=object: android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context,intent: Intent) { lifecycleScope.launch { model.repository.refresh() } }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.content.ContextCompat.registerReceiver(this,dataChanged,android.content.IntentFilter(packageName+".DATA_CHANGED"),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        Notifications.channels(this)
        enableEdgeToEdge()
        if (this is SchedulePageActivity) {
            if (model.pages.isEmpty()) model.open(com.dolphin.schedule.ui.NativePage.valueOf(requireNotNull(intent.getStringExtra("page"))))
            model.finishPage={ finish() }
            lifecycleScope.launch {
                androidx.compose.runtime.snapshotFlow { model.pages.isEmpty() }.first { it }
                setResult(RESULT_OK,Intent().putExtra("date",model.selectedDate.toString()).putExtra("grid",model.tab==MainTab.GRID))
                finish()
            }
        }
        // Let the system own the gesture and both window surfaces on realme.
        if (Build.VERSION.SDK_INT>=34 && Build.BRAND.equals("realme",true)) {
            model.launchPage={ page ->
                if (lifecycle.currentState==Lifecycle.State.RESUMED && !isFinishing) {
                    child.launch(Intent(this,SchedulePageActivity::class.java).putExtra("page",page.name))
                }
            }
        }
        setContent { DolphinApp(model,onExit={finish()},onAcademic={ clear ->
            model.prepareAcademicRequest(clear)?.let { id ->
                try {
                    val multiProfile=WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                    val target=if(AcademicPolicy.useLegacyBrowser(multiProfile,Build.VERSION.SDK_INT))LegacyAcademicActivity::class.java else AcademicActivity::class.java
                    academic.launch(Intent(this,target).putExtra("requestId",id).putExtra("clearOnly",clear))
                }
                catch(_: Exception) { model.academicLaunchFailed() }
            }
        }) }
        handleIntent(intent)
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { model.repository.refresh();model.state.filterIsInstance<RepositoryState.Ready>().first();model.notifications.resume() } }
    }
    override fun onDestroy() { model.launchPage=null;model.finishPage=null;unregisterReceiver(dataChanged);super.onDestroy() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent);setIntent(intent);handleIntent(intent) }
    private fun handleIntent(source: Intent) {
        val widget=source.getStringExtra(WidgetRoutes.TOKEN)?.let(WidgetRoutes::consume)
        source.removeExtra(WidgetRoutes.TOKEN)
        if(widget!=null) {
            lifecycleScope.launch {
                model.repository.refresh()
                val data=model.state.filterIsInstance<RepositoryState.Ready>().first().snapshot.data
                model.select(if(widget.action=="week")MainTab.GRID else MainTab.LIST)
                model.selectDate(widget.date)
                model.detailId=null
                val course=widget.courseId?.let { id -> coursesOn(data.schedule,widget.date).firstOrNull { it.id==id } }
                if(course!=null) {
                    if(widget.action=="navigate")model.navigate(course) else model.show(course,widget.date)
                }
            }
            return
        }
        val id=source.getStringExtra("courseId")
        source.removeExtra("courseId")
        if(id.isNullOrBlank())return
        lifecycleScope.launch {
            val data=model.state.filterIsInstance<RepositoryState.Ready>().first().snapshot.data
            if(!id.isNullOrBlank()) {
                val course=data.schedule.courses.find { it.id==id }
                if(course==null)model.message("这门课程已从课表移除，请重新选择")
                else model.show(course)
            }
        }
    }
}
