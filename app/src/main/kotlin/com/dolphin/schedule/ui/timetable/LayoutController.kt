package com.dolphin.schedule.ui.timetable

import androidx.compose.runtime.*
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.domain.*
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

data class LayoutDraft(val baseline: Schedule,val original: Course?,val date: LocalDate,val seed: Course,val next: Course=seed)

/** 松手保留预览，完成时才在同一事务内复核课程、作息与冲突。 */
class LayoutController(private val repository: NativeRepository,private val scope: CoroutineScope,private val message: (String)->Unit,private val onMoved: (Course,LocalDate)->Unit={_,_->}) {
    private data class Gesture(val before: Course,val date: LocalDate,val edge: LayoutEdge,val openedDraft: Boolean)

    var draft by mutableStateOf<LayoutDraft?>(null);private set
    val selectedId get()=draft?.seed?.id
    private var gesture by mutableStateOf<Gesture?>(null)
    val dragEdge get()=gesture?.edge
    val placement get()=gesture?.before ?: draft?.next
    var conflicts by mutableStateOf<List<Course>?>(null);private set
    var busy by mutableStateOf(false);private set
    var error by mutableStateOf<String?>(null);private set
    var confirmDiscard by mutableStateOf(false);private set
    var confirmDelete by mutableStateOf(false);private set

    fun begin(schedule: Schedule,course: Course,date: LocalDate,edge: LayoutEdge): Boolean {
        if(busy || gesture!=null || conflicts!=null || error!=null)return false
        val previous=draft
        if(previous!=null && previous.seed.id!=course.id)return false
        val current=previous ?: LayoutDraft(schedule,course,date,course).also { draft=it }
        val positionDate=current.next.specificDate?.let(LocalDate::parse)
            ?: firstMonday(current.date.toString()).plusDays((current.next.day-1).toLong())
        gesture=Gesture(current.next,positionDate,edge,previous==null)
        return true
    }

    fun startTemporary(schedule: Schedule,date: LocalDate,period: Int): Boolean {
        if(draft!=null || busy)return false
        val week=weekOf(date,schedule.term.startDate)
        if(week !in 1..999) {
            message("指定日期应在开学后的第 1～999 周内")
            return false
        }
        val seed=Course(name="",day=date.dayOfWeek.value,start=period,end=period,weeks=listOf(week),temporary=true,specificDate=date.toString())
        draft=LayoutDraft(schedule,null,date,seed)
        return true
    }

    fun preview(dayDelta: Int,verticalDelta: Float,rows: List<TimetableRow>) {
        val current=draft ?: return
        val active=gesture ?: return
        val next=layoutCandidate(current.baseline,active.before,active.date,active.edge,dayDelta,verticalDelta,rows)
        if(next!=current.next)draft=current.copy(next=next)
    }

    fun cancelGesture() {
        val active=gesture ?: return
        gesture=null
        draft=if(active.openedDraft)null else draft?.copy(next=active.before)
    }

    fun finishGesture() { gesture=null }

    fun updateFields(course: Course): Boolean {
        val current=draft ?: return false
        if(busy || gesture!=null || current.next.id!=course.id)return false
        draft=current.copy(next=course)
        return true
    }

    fun requestExit() {
        if(busy)return
        cancelGesture()
        val current=draft ?: return
        if(current.next==current.original)exit() else confirmDiscard=true
    }

    fun keepEditing() { confirmDiscard=false }

    fun exit() {
        if(busy)return
        gesture=null
        draft=null
        conflicts=null
        error=null
        confirmDiscard=false
        confirmDelete=false
    }

    fun requestDelete() {
        val current=draft ?: return
        if(busy || gesture!=null)return
        if(current.original==null)exit() else confirmDelete=true
    }

    fun cancelDelete() { confirmDelete=false }

    fun delete() {
        val original=draft?.original ?: return
        confirmDelete=false
        update("课程已删除") { schedule ->
            require(schedule.courses.find { it.id==original.id }==original) { "课程已更新，请重新打开后删除" }
            schedule.copy(courses=schedule.courses.filterNot { it.id==original.id })
        }
    }

    fun commit() {
        val current=draft ?: return
        if(busy || gesture!=null)return
        if(current.next==current.original)exit() else save(current)
    }

    fun confirmConflict() {
        val current=draft ?: return
        val approved=conflicts ?: return
        save(current,approved)
    }

    fun cancelPending() { if(!busy) { conflicts=null;error=null } }

    private fun save(current: LayoutDraft,approved: List<Course>?=null) {
        if(current.next.name.isBlank()) {
            message("请先编辑课程名称")
            return
        }
        val course=current.next
        update("已保存第 ${course.start}—${course.end} 节",after={ onMoved(course,current.date) }) { schedule ->
            applyCourseDraft(schedule,current.baseline,current.original,course,approved)
        }
    }

    private fun update(success: String,after: ()->Unit={},transform: (Schedule)->Schedule) {
        if(busy)return
        busy=true
        error=null
        conflicts=null
        scope.launch {
            var committed=false
            try {
                repository.update { data -> data.copy(schedule=transform(data.schedule)) }
                committed=true
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(collision: LayoutConflict) {
                conflicts=collision.overlaps
            } catch(failure: Exception) {
                error=failure.message ?: "调整未保存，原课程保留"
            } finally {
                busy=false
            }
            if(committed) {
                exit()
                after()
                message(success)
            }
        }
    }
}
