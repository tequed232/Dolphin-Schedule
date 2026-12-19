package com.dolphin.schedule.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.dolphin.schedule.academic.AcademicPolicy
import com.dolphin.schedule.data.AcademicCodec
import com.dolphin.schedule.data.AcademicDraft
import com.dolphin.schedule.data.AcademicDraftStore
import com.dolphin.schedule.data.AppDataCodec
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.importing.FileImportController
import com.dolphin.schedule.ui.appearance.BackgroundController
import com.dolphin.schedule.ui.books.BookController
import com.dolphin.schedule.ui.MainTab
import com.dolphin.schedule.ui.notifications.NotificationController
import com.dolphin.schedule.ui.support.SupportController
import com.dolphin.schedule.ui.timetable.CourseDetailOrigin
import com.dolphin.schedule.ui.timetable.LayoutController
import com.dolphin.schedule.ui.timetable.PeriodEditPlan
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class NativePage(val title: String) {
    MANAGE("课表管理"),IMPORT("导入课表"),FILE_IMPORT("从文件导入"),TERM("学期与节次"),TIMES("上课时间"),BOOKS("教材"),
    HOME("主页显示"),APPEARANCE("外观"),BACKGROUND("背景图片"),SAFE_AREA("屏幕安全区"),NOTIFICATIONS("实时通知"),
    NAVIGATION("导航与学校"),UPDATES("应用更新"),DATA("数据与备份"),CALENDAR("系统日历"),ABOUT("关于")
}
data class EditPlan(val original: Course?,val baseline: Schedule,val seed: Course,val inline: Boolean=false,val layoutFields: Boolean=false)
class CourseCollision(val course: Course,val collisions: List<Course>): IllegalArgumentException("课程时间冲突")
internal data class AppNotice(val text: String,val calendarAction: Boolean=false)
private data class CourseDetailRequest(val id: String, val origin: CourseDetailOrigin? = null)

internal enum class CalendarMode(val title: String,val owner: MainTab) {
    DAY("日课表",MainTab.LIST), GRID("周课表",MainTab.GRID), WEEK("周时间轴",MainTab.GRID),
    MONTH("月历",MainTab.OVERVIEW)
}

class DolphinViewModel(application: Application,private val saved: SavedStateHandle): AndroidViewModel(application) {
    val repository=NativeRepository.get(application)
    val state=repository.state
    private val mutableMessages=MutableSharedFlow<AppNotice>(extraBufferCapacity=8)
    private val modeUpdates=Channel<String>(Channel.CONFLATED)
    internal val messages=mutableMessages.asSharedFlow()
    var selectedDate by mutableStateOf(saved.get<String>("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now());private set
    var tab by mutableStateOf(saved.get<String>("tab")?.let { runCatching { MainTab.valueOf(it) }.getOrNull() } ?: MainTab.LIST);private set
    private var gridMode by mutableStateOf(saved.get<CalendarMode>("gridMode") ?: CalendarMode.GRID)
    internal val calendarMode: CalendarMode
        get()=modeFor(tab)
    internal fun modeFor(tab: MainTab)=when(tab) {
            MainTab.GRID -> gridMode
            MainTab.OVERVIEW -> CalendarMode.MONTH
            else -> CalendarMode.DAY
        }
    internal var todayRequest by mutableStateOf(0)
        private set
    internal fun returnToday() { selectDate(LocalDate.now());todayRequest++ }
    internal fun showCalendar(mode: CalendarMode) {
        when(mode.owner) {
            MainTab.GRID -> { gridMode=mode; saved["gridMode"]=mode }
            else -> Unit
        }
        select(mode.owner)
    }
    val pages=mutableStateListOf<NativePage>()
    var periodEdit by mutableStateOf<PeriodEditPlan?>(null)
    fun openPeriod(schedule: Schedule,index: Int) { layout.exit();if(index in schedule.periods.indices)periodEdit=PeriodEditPlan(schedule,index) }
    private var detail by mutableStateOf<CourseDetailRequest?>(null)
    var detailId: String?
        get() = detail?.id
        set(id) { detail = id?.let { CourseDetailRequest(it) } }
    internal val detailOrigin get() = detail?.origin
    var edit by mutableStateOf<EditPlan?>(null);private set
    var collision by mutableStateOf<CourseCollision?>(null)
    var busy by mutableStateOf(false);private set
    var error by mutableStateOf<String?>(null)
    private val academicStore=AcademicDraftStore(application)
    private val academicUpgrade=application.getSharedPreferences("academic-upgrade",Application.MODE_PRIVATE)
    var academicPending by mutableStateOf(saved.get<String>("academicPending"));private set
    var academicDraft by mutableStateOf<AcademicDraft?>(null);private set
    var academicPreview by mutableStateOf<Schedule?>(null);private set
    var academicError by mutableStateOf<String?>(null);private set
    var academicBusy by mutableStateOf(saved.get<String>("academicDraft")!=null);private set
    var academicAcknowledged by mutableStateOf(false);private set
    var academicKeepManual by mutableStateOf(false);private set
    var academicConflicts by mutableStateOf<List<Pair<Course,Course>>>(emptyList());private set
    var academicConflictsAcknowledged by mutableStateOf(false);private set
    var discardAcademic by mutableStateOf(false)
    private var leaveAfterDiscard=false
    private var initialized=false
    val books=BookController(application,repository,viewModelScope,saved,onClosed={ id -> detailId=id },message=::message)
    val background=BackgroundController(application,repository,viewModelScope,saved,message=::message)
    val layout=LayoutController(repository,viewModelScope,::message) { course,date -> selectDate(date.minusDays((date.dayOfWeek.value-1).toLong()).plusDays((course.day-1).toLong())) }
    val notifications=NotificationController(application,repository,viewModelScope,saved,::message)
    val support=SupportController(viewModelScope)
    var showGuide by mutableStateOf(saved.get<Boolean>("showGuide")==true);private set
    fun openGuide() { showGuide=true;saved["showGuide"]=true }
    fun finishGuide(next: String="home") {
        change(after={
            showGuide=false;saved["showGuide"]=false
            val value=(state.value as RepositoryState.Ready).snapshot.data
            if(next=="import")open(NativePage.IMPORT) else if(next=="manual")startEdit(value)
        }) { it.copy(onboarded=true) }
    }
    fun navigate(course: Course) {
        val data=(state.value as? RepositoryState.Ready)?.snapshot?.data ?: return
        if(data.settings.school.isBlank()) { detailId=null;open(NativePage.NAVIGATION);message("请先填写学校名称，才能准确导航到楼栋");return }
        notifications.navigate(course)
    }
    fun editBook(data: AppData,course: Course) { detailId=null;books.start(data,course=course,returnToCourse=true) }
    val files=FileImportController(application,repository,viewModelScope,saved,onSaved={ text,changed ->
        pages.clear();savePages();val value=(repository.state.value as RepositoryState.Ready).snapshot.data
        selectDate(firstMonday(value.schedule.term.startDate));select(if(value.settings.timetableMode=="grid")MainTab.GRID else MainTab.LIST)
        mutableMessages.tryEmit(AppNotice(text,calendarAction=changed))
    },onLeave={back()})

    init {
        saved.get<ArrayList<String>>("pages")?.mapNotNull { runCatching { NativePage.valueOf(it) }.getOrNull() }?.let(pages::addAll)
        saved.get<String>("edit")?.let { raw -> runCatching {
            val obj=JSONObject(raw);val baseline=AppDataCodec.decodeSchedule(obj.getJSONObject("base"))
            val draft=obj.getJSONObject("seed");val fields=draft.getJSONArray("courses").getJSONObject(0);val name=fields.getString("name")
            if(name.isBlank())fields.put("name","未命名课程")
            val seed=AppDataCodec.decodeSchedule(draft).courses.single().copy(name=name)
            edit=EditPlan(baseline.courses.firstOrNull(),baseline,seed,obj.optBoolean("inline"))
        }.onFailure { error="上次课程草稿无法恢复；已保存的课程保留" } }
        val restoredAcademicId=saved.get<String>("academicDraft")
        reload()
        restoredAcademicId?.let { id -> viewModelScope.launch {
            academicBusy=true
            try {
                val ready=state.first { it !is RepositoryState.Loading } as? RepositoryState.Ready
                    ?: error("本地数据暂未读取，稍后重新打开应用")
                val current=ready.snapshot.data
                val pending=if(current.pendingAcademic==null && !academicUpgrade.getBoolean("pendingMigrated",false)) {
                    val legacy=withContext(Dispatchers.IO) { academicStore.load(id) }
                    repository.update { restoreLegacyAcademic(it,legacy) }.data.pendingAcademic
                } else current.pendingAcademic
                if(!academicUpgrade.getBoolean("pendingMigrated",false))academicUpgrade.edit().putBoolean("pendingMigrated",true).commit()
                if(pending?.id!=id) {
                    saved.remove<String>("academicDraft")
                    return@launch
                }
                academicDraft=withContext(Dispatchers.IO) { AcademicDraft(pending.id,pending.baseline,pending.raw,AcademicCodec.decode(pending.raw),pending.confirmedDate) }
                academicKeepManual=current.settings.keepManualOnAcademic;rebuildAcademicPreview()
            }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(failure: Exception) { academicError=failure.message ?: "上次识别结果无法恢复，请重新识别";saved.remove<String>("academicDraft") }
            finally { academicBusy=false }
        } }
        viewModelScope.launch { repository.warning.collect { if(it!=null)message(it) } }
        viewModelScope.launch {
            modeUpdates.receiveAsFlow().collectLatest { mode ->
                delay(350)
                if((repository.state.value as? RepositoryState.Ready)?.snapshot?.data?.settings?.timetableMode!=mode)try {
                    repository.update { if(it.settings.timetableMode==mode)it else it.copy(settings=it.settings.copy(timetableMode=mode)) }
                } catch(cancelled: CancellationException) { throw cancelled }
                catch(failure: Exception) { message(failure.message ?: "显示模式未保存，请重试") }
            }
        }
    }
    fun reload() { viewModelScope.launch {
        val result=repository.initialize()
        if(!initialized && result is RepositoryState.Ready) { initialized=true;if(saved.get<String>("tab")==null)tab=if(result.snapshot.data.settings.timetableMode=="grid") MainTab.GRID else MainTab.LIST }
        if(result is RepositoryState.Ready && !academicBusy && !academicUpgrade.getBoolean("pendingMigrated",false)) {
            val migrated=runCatching {
                if(result.snapshot.data.pendingAcademic==null) {
                    val legacy=withContext(Dispatchers.IO) { academicStore.latestLegacyDraft() }
                    if(legacy!=null)repository.update { restoreLegacyAcademic(it,legacy) }
                }
                true
            }.getOrElse { if(it is CancellationException)throw it;message("旧识别结果暂未恢复，稍后重新打开应用重试");false }
            if(migrated)academicUpgrade.edit().putBoolean("pendingMigrated",true).commit()
        }
    } }
    private fun restoreLegacyAcademic(current: AppData,legacy: AcademicDraft): AppData {
        if(current.pendingAcademic!=null)return current
        fun withoutSource(schedule: Schedule)=schedule.copy(courses=schedule.courses.map { it.copy(source="") })
        val baseline=if(withoutSource(legacy.baseline)==withoutSource(current.schedule))current.schedule else legacy.baseline
        return current.copy(pendingAcademic=PendingAcademicUpdate(legacy.id,legacy.raw,baseline,java.time.Instant.now().toString(),legacy.confirmedDate))
    }
    fun selectDate(date: LocalDate) { require(date.year in 1900..9999);if(firstMonday(date.toString())!=firstMonday(selectedDate.toString()))layout.exit();selectedDate=date;saved["date"]=date.toString() }
    fun moveDate(days: Long) { runCatching { selectDate(selectedDate.plusDays(days)) }.onFailure { message("已到可选日期边界") } }
    internal val searchOrigin get()=saved.get<MainTab>("searchOrigin") ?: MainTab.LIST
    internal fun leaveSearch() = select(searchOrigin)
    fun select(tab: MainTab) {
        if(this.tab==tab && pages.isEmpty())return
        layout.exit()
        if(tab==MainTab.SEARCH && this.tab!=MainTab.SEARCH)saved["searchOrigin"]=this.tab
        this.tab=tab;saved["tab"]=tab.name;pages.clear();savePages()
        if(tab==MainTab.LIST || tab==MainTab.GRID)modeUpdates.trySend(tab.name.lowercase(java.util.Locale.ROOT))
    }
    internal var launchPage: ((NativePage) -> Unit)? = null
    internal var finishPage: (() -> Unit)? = null
    internal val systemPage get() = finishPage != null
    fun open(page: NativePage) {
        layout.exit()
        if (pages.lastOrNull()==page) return
        val launch=launchPage
        if (launch!=null && academicDraft==null && !files.dirty && !showGuide) {
            launch(page)
        } else {
            pages+=page
            savePages()
        }
    }
    fun canPreviewPageBack(page: NativePage): Boolean = !busy && !academicBusy && when (page) {
        NativePage.BACKGROUND -> !background.busy && background.previewBlur == null
        NativePage.FILE_IMPORT -> !files.dirty
        NativePage.IMPORT -> academicDraft == null
        else -> true
    }
    fun back(): Boolean {
        if(pages.isEmpty())return false
        if(pages.last()==NativePage.BACKGROUND) {
            if(background.busy)return true
            if(background.previewBlur!=null) { background.saveBlur { if(pages.lastOrNull()==NativePage.BACKGROUND)popPage() };return true }
            background.clearPreview()
        }
        if(pages.last()==NativePage.FILE_IMPORT && files.dirty) { files.requestDiscard(true);return true }
        if(pages.last()==NativePage.IMPORT && academicDraft!=null) { requestDiscardAcademic(true);return true }
        if(academicBusy || busy)return true
        popPage();return true
    }
    private fun popPage() {
        if (systemPage && pages.size==1) { finishPage?.invoke(); return }
        pages.removeAt(pages.lastIndex)
        savePages()
    }
    private fun savePages() { saved["pages"]=ArrayList(pages.map { it.name }) }
    fun show(course: Course,date: LocalDate?=null) = show(course,date,null)
    internal fun show(course: Course,date: LocalDate?,origin: CourseDetailOrigin?) {
        layout.exit()
        date?.let(::selectDate)
        detail = CourseDetailRequest(course.id, origin)
    }
    fun startEdit(data: AppData,course: Course?=null,temporary: Boolean=false,start: Int=1,day: LocalDate=selectedDate,inline: Boolean=true) {
        layout.exit()
        detailId=null
        val week=weekOf(day,data.schedule.term.startDate).coerceIn(1,data.schedule.term.weeks)
        val seed=course ?: Course(name="",day=day.dayOfWeek.value,start=start,end=if(temporary) start else minOf(start+1,data.schedule.periods.size),weeks=if(temporary)listOf(week) else (1..data.schedule.term.weeks).toList(),temporary=temporary,specificDate=if(temporary)day.toString() else null)
        val baseline=data.schedule.copy(courses=course?.let(::listOf) ?: emptyList())
        edit=EditPlan(course,baseline,seed,inline)
        saved["edit"]=JSONObject().put("base",AppDataCodec.encodeSchedule(baseline)).put("seed",AppDataCodec.encodeSchedule(baseline.copy(courses=listOf(seed)))).put("inline",inline).toString()
    }
    fun cancelEdit() { if(!busy){edit=null;collision=null;saved.remove<String>("edit")} }
    fun editLayoutFields() {
        val draft=layout.draft ?: return
        if(busy || layout.busy || layout.dragEdge!=null)return
        edit=EditPlan(draft.original,draft.baseline,draft.next,inline=true,layoutFields=true)
    }
    fun saveCourse(course: Course,allowConflict: Boolean=false) {
        val plan=edit ?: return
        if(plan.layoutFields) {
            require(layout.updateFields(course)) { "课程草稿已关闭，请重新编辑" }
            cancelEdit()
            return
        }
        change("课程已保存",after={cancelEdit()}) { data ->
            val original=data.schedule.courses.find { it.id==course.id }
            require(original==plan.original && data.schedule.term==plan.baseline.term && data.schedule.periods==plan.baseline.periods) { "课程或作息已变化，请保留草稿并重新核对" }
            val overlaps=data.schedule.courses.filter { coursesConflict(course,it,data.schedule) }
            if(overlaps.isNotEmpty() && !allowConflict)throw CourseCollision(course,overlaps)
            data.copy(schedule=validateSchedule(data.schedule.copy(courses=data.schedule.courses.filterNot { it.id==course.id }+course.copy(source="manual"))))
        }
    }
    fun deleteCourse(course: Course) { change("课程已删除",after={detailId=null;cancelEdit()}) { data ->
        require(data.schedule.courses.find { it.id==course.id }==course) { "课程已更新，请重新打开后删除" }
        data.copy(schedule=data.schedule.copy(courses=data.schedule.courses.filterNot { it.id==course.id }))
    } }
    fun prepareAcademicRequest(clear: Boolean=false): String? {
        if(busy || academicBusy || academicPending!=null || academicDraft!=null)return null
        if(!clear && (state.value as? RepositoryState.Ready)?.snapshot?.data?.pendingAcademic!=null) { openAcademicUpdate();return null }
        val id=UUID.randomUUID().toString();academicPending=id;saved["academicPending"]=id;saved["academicClear"]=clear;academicError=null
        return id
    }
    fun academicLaunchFailed() { academicPending=null;saved.remove<String>("academicPending");saved.remove<Boolean>("academicClear");academicError="无法打开教务页面，请稍后重试" }
    fun academicResult(resultCode: Int,result: Intent?) {
        val id=academicPending ?: return
        val clear=saved.get<Boolean>("academicClear")==true
        academicPending=null;saved.remove<String>("academicPending");saved.remove<Boolean>("academicClear")
        if(!AcademicPolicy.requestId(id))return
        viewModelScope.launch {
            academicBusy=true
            try {
                if(resultCode==Activity.RESULT_CANCELED)return@launch
                require(resultCode==Activity.RESULT_OK && result?.getStringExtra("requestId")==id) { "教务结果不匹配，请重新识别；原课表保留" }
                if(clear) {
                    require(result.getBooleanExtra("cleared",false)) { "登录清理未完成，请重试" }
                    repository.update { it.copy(settings=it.settings.copy(academicCheckHours=0),academicCheck=AcademicCheckState("login",java.time.Instant.now().toString(),"教务登录已清除，周期检查已关闭")) }
                    message("教务登录已清除");return@launch
                }
                require(!result.getBooleanExtra("cleared",false)) { "未收到课表，请重新识别" }
                val current=(repository.state.value as? RepositoryState.Ready)?.snapshot?.data ?: error("本地课表尚未读取完成")
                val draft=withContext(Dispatchers.IO) {
                    val file=File(getApplication<Application>().cacheDir,"academic-$id.json")
                    require(file.length() in 1..AcademicPolicy.MAX_BYTES.toLong()) { "识别结果已失效，请重新识别；原课表保留" }
                    val raw=file.readText(Charsets.UTF_8)
                    AcademicDraft(id,current.schedule,raw,AcademicCodec.decode(raw)).also { academicStore.save(it);file.delete() }
                }
                repository.update(current.schedule) {
                    require(it.pendingAcademic==null) { "已有一份待确认更新，请先核对或放弃；原课表保留" }
                    it.copy(pendingAcademic=PendingAcademicUpdate(id,draft.raw,draft.baseline,java.time.Instant.now().toString()),academicCheck=AcademicCheckState("pending",java.time.Instant.now().toString(),"识别结果已暂存，等待核对"))
                }
                academicDraft=draft;saved["academicDraft"]=id;academicKeepManual=current.settings.keepManualOnAcademic;academicAcknowledged=false;rebuildAcademicPreview()
                if(pages.lastOrNull()!=NativePage.IMPORT)open(NativePage.IMPORT)
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(failure: Exception) { academicError=failure.message ?: "教务结果读取失败，原课表保留" }
            finally {
                withContext(NonCancellable+Dispatchers.IO) { File(getApplication<Application>().cacheDir,"academic-$id.json").delete() }
                academicBusy=false
            }
        }
    }
    private fun rebuildAcademicPreview() {
        academicAcknowledged=false;academicConflictsAcknowledged=false;academicConflicts=emptyList()
        val draft=academicDraft ?: return
        if(draft.confirmedDate==null && draft.snapshot.termStartDate==null) { academicPreview=null;academicError=null;return }
        runCatching { academicMerge(draft.baseline,AcademicImporter.convert(draft.snapshot,draft.baseline,draft.confirmedDate),academicKeepManual) }
            .onSuccess { academicPreview=it.schedule;academicConflicts=it.conflicts;academicError=null }.onFailure { academicPreview=null;academicError=it.message ?: "课表内容无法识别" }
    }
    fun acknowledgeAcademic(checked: Boolean) { academicAcknowledged=checked && academicPreview!=null && !academicBusy && (academicConflicts.isEmpty() || academicConflictsAcknowledged) }
    fun keepAcademicManual(value: Boolean) { if(!busy && !academicBusy) { academicKeepManual=value;rebuildAcademicPreview() } }
    fun acknowledgeAcademicConflicts(value: Boolean) { academicConflictsAcknowledged=value;academicAcknowledged=false }
    fun invalidateAcademicAcknowledgment() { academicAcknowledged=false }
    fun updateAcademicDate(date: String) {
        val draft=academicDraft ?: return
        if(academicBusy || busy)return
        academicAcknowledged=false
        viewModelScope.launch {
            academicBusy=true
            try {
                require(runCatching { LocalDate.parse(date).year in 1900..9999 }.getOrDefault(false)) { "请选择有效的开学日期" }
                val changed=draft.copy(confirmedDate=date)
                repository.update {
                    require(it.pendingAcademic?.id==draft.id) { "待确认更新已变化，请重新打开核对" }
                    it.copy(pendingAcademic=it.pendingAcademic!!.copy(confirmedDate=date))
                }
                withContext(Dispatchers.IO) { academicStore.save(changed) }
                academicDraft=changed;rebuildAcademicPreview()
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(failure: Exception) { academicError=failure.message ?: "日期保存失败，识别结果保留" }
            finally { academicBusy=false }
        }
    }
    fun applyAcademicImport() {
        val draft=academicDraft ?: return;val preview=academicPreview ?: return
        if(!academicAcknowledged || academicBusy)return
        change(expected=draft.baseline,after={
            clearAcademicDraft();pages.clear();savePages();selectDate(firstMonday(preview.term.startDate))
            val preferences=(repository.state.value as RepositoryState.Ready).snapshot.data.settings
            select(if(preferences.timetableMode=="grid")MainTab.GRID else MainTab.LIST)
            mutableMessages.tryEmit(AppNotice("课表已导入",calendarAction=true))
        }) {
            require(it.pendingAcademic?.id==draft.id) { "待确认更新已变化，请重新打开核对" }
            val merged=academicMerge(it.schedule,AcademicImporter.convert(draft.snapshot,it.schedule,draft.confirmedDate),academicKeepManual)
            require(merged.schedule==preview && (merged.conflicts.isEmpty() || academicConflictsAcknowledged)) { "保留课程的冲突需要重新核对" }
            AcademicImporter.apply(it,preview).copy(settings=it.settings.copy(keepManualOnAcademic=academicKeepManual),academicCheck=AcademicCheckState("applied",java.time.Instant.now().toString(),"教务更新已确认保存"))
        }
    }
    fun requestDiscardAcademic(leave: Boolean=false) { if(!busy && !academicBusy) { leaveAfterDiscard=leave;discardAcademic=true } }
    fun confirmDiscardAcademic() {
        val id=academicDraft?.id ?: return
        if(busy || academicBusy)return
        val leave=leaveAfterDiscard
        academicBusy=true
        viewModelScope.launch {
            try {
                repository.update {
                    if(it.pendingAcademic?.id==id)it.copy(pendingAcademic=null,academicCheck=AcademicCheckState("dismissed",java.time.Instant.now().toString(),"已放弃本次待确认更新"))
                    else it
                }
                clearAcademicDraft()
                if(leave && pages.lastOrNull()==NativePage.IMPORT)popPage()
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(failure: Exception) { error="待确认记录未能移除，请重试；课表保留" }
            finally { discardAcademic=false;academicBusy=false }
        }
    }
    fun openAcademicUpdate() {
        val data=(state.value as? RepositoryState.Ready)?.snapshot?.data ?: return
        val pending=data.pendingAcademic ?: return
        if(busy || academicBusy)return
        academicBusy=true
        viewModelScope.launch {
            try {
                val draft=withContext(Dispatchers.IO) {
                    AcademicDraft(pending.id,pending.baseline,pending.raw,AcademicCodec.decode(pending.raw),pending.confirmedDate).also { academicStore.save(it) }
                }
                academicDraft=draft;saved["academicDraft"]=draft.id;academicKeepManual=data.settings.keepManualOnAcademic;rebuildAcademicPreview();open(NativePage.IMPORT)
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(failure: Exception) { academicError=failure.message ?: "待确认更新无法读取，原课表保留" }
            finally { academicBusy=false }
        }
    }
    fun postponeAcademic() {
        if(!busy && !academicBusy) { academicDraft=null;academicPreview=null;academicAcknowledged=false;saved.remove<String>("academicDraft");if(pages.lastOrNull()==NativePage.IMPORT)popPage();message("教务结果已保留，可稍后核对") }
    }
    fun rebaseAcademicUpdate() {
        val draft=academicDraft ?: return
        val current=(state.value as? RepositoryState.Ready)?.snapshot?.data ?: return
        if(busy || academicBusy)return
        academicBusy=true
        viewModelScope.launch {
            try {
                val updated=draft.copy(baseline=current.schedule)
                repository.update(current.schedule) { require(it.pendingAcademic?.id==draft.id) { "更新记录已变化" };it.copy(pendingAcademic=it.pendingAcademic!!.copy(baseline=current.schedule)) }
                withContext(Dispatchers.IO) { academicStore.save(updated) };academicDraft=updated;rebuildAcademicPreview()
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(failure: Exception) { academicError=failure.message ?: "重新核对失败，原课表保留" }
            finally { academicBusy=false }
        }
    }
    private fun clearAcademicDraft() {
        val id=academicDraft?.id;academicDraft=null;academicPreview=null;academicError=null;academicAcknowledged=false;saved.remove<String>("academicDraft")
        if(id!=null)viewModelScope.launch(Dispatchers.IO) { runCatching { academicStore.delete(id) } }
    }
    fun change(successMessage: String?=null,expected: Schedule?=null,after: ()->Unit={},transform: (AppData)->AppData) {
        if(busy)return
        busy=true
        viewModelScope.launch {
            try { repository.update(expected,transform);busy=false;after();if(successMessage!=null)message(successMessage) }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(conflict: CourseCollision) { collision=conflict }
            catch(failure: Exception) { error=failure.message ?: "保存未完成，原数据保留" }
            finally { busy=false }
        }
    }
    fun message(text: String) { mutableMessages.tryEmit(AppNotice(text)) }
}
