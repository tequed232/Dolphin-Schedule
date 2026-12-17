package com.dolphin.schedule.ui

import androidx.activity.BackEventCompat
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.dolphin.schedule.NativeActivity
import com.dolphin.schedule.data.AcademicCodec
import com.dolphin.schedule.data.AcademicDraft
import com.dolphin.schedule.data.AcademicDraftStore
import com.dolphin.schedule.data.NativeRepository
import com.dolphin.schedule.data.RepositoryState
import com.dolphin.schedule.domain.*
import com.dolphin.schedule.ui.MainTab
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.ExternalResource

/** 使用合成的网页提取结果验证原生流程，不冒充学校实际联网登录测试。 */
class NativeAcademicImportTest {
    @get:Rule(order=0) val emulatorOnly=object: ExternalResource() {
        override fun before() {
            check(InstrumentationRegistry.getArguments().getString("allowNativeDataTests")=="true")
            check(Build.HARDWARE in listOf("ranchu","goldfish") && Build.MODEL.startsWith("sdk_")) { "禁止在用户真机写入合成课表" }
        }
    }
    @get:Rule(order=1) val compose=createAndroidComposeRule<NativeActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var repository: NativeRepository
    private lateinit var model: DolphinViewModel
    private lateinit var original: AppData
    private lateinit var baseline: AppData

    @Before fun prepare() {
        repository=NativeRepository.get(context)
        runBlocking {
            original=(repository.initialize() as RepositoryState.Ready).snapshot.data
            val schedule=defaultSchedule().let { it.copy(term=it.term.copy(startDate="2026-09-07"),courses=listOf(Course(id="before-academic",name="原有手动课程",day=1,start=1,end=2,weeks=listOf(1,2)))) }
            baseline=AppData(schedule=schedule,books=mapOf("before-academic" to Book(title="保留的教材",cover="data:image/png;base64,AA==")),settings=Preferences(mode="light",dynamicColor=false,school="合成学校"),onboarded=true)
            repository.update { baseline }
        }
        compose.activityRule.scenario.onActivity { model=ViewModelProvider(it)[DolphinViewModel::class.java];model.open(NativePage.IMPORT) }
        compose.waitUntil(5_000) { !model.busy && !model.academicBusy }
    }
    @After fun restoreEmulator() {
        if(::model.isInitialized) {
            compose.runOnUiThread { model.confirmDiscardAcademic() }
            compose.waitUntil(5_000) { !model.academicBusy }
        }
        if(::original.isInitialized)runBlocking { repository.update { original } }
    }
    private fun snapshot(date: Boolean=false): String {
        val periods=defaultSchedule().periods.toMutableList().apply { add(4,Period("11:50","12:35","中午1"));add(5,Period("12:45","13:30","中午2")) }
        var ordinary=0
        val rows=JSONArray(periods.mapIndexed { index,p -> JSONObject().put("label",p.label ?: (++ordinary).toString()).put("start",p.start).put("end",p.end)
            .put("cells",JSONArray((0..6).map { day -> JSONArray(if(day==0 && index in 0..1)listOf(JSONObject().put("name","教务合成课程").put("teacher","合成教师").put("room","A101").put("weeks","1-21")) else if(day==1 && index==4)listOf(JSONObject().put("name","午间实践").put("teacher","合成教师").put("room","--").put("weeks","1-21双")) else emptyList<JSONObject>()) })) })
        return JSONObject().put("schema",1).put("school","gdcmxy").put("term","2026-2027-1").put("startWeek",1).put("endWeek",21).put("rows",rows).also { if(date)it.put("termStartDate","2026-09-01") }.toString()
    }
    private fun deliver(raw: String): String {
        var id=""
        compose.runOnUiThread { id=requireNotNull(model.prepareAcademicRequest()) }
        File(context.cacheDir,"academic-$id.json").writeText(raw)
        compose.runOnUiThread { model.academicResult(Activity.RESULT_OK,Intent().putExtra("requestId",id)) }
        compose.waitUntil(10_000) { !model.academicBusy }
        return id
    }
    private fun scrollTo(text: String) { compose.onNodeWithTag("academic-import-list").performScrollToNode(hasText(text,substring=false)) }
    private fun data()=(repository.state.value as RepositoryState.Ready).snapshot.data
    private fun committed()=data().copy(pendingAcademic=null,academicCheck=AcademicCheckState())

    @Test fun missingDateComesFirstThenAcknowledgedImportAndUndoKeepBooksAndPreferences() {
        val id=deliver(snapshot())
        compose.onNodeWithText("先设置开学日期").assertIsDisplayed()
        compose.onNodeWithText("确认导入").assertDoesNotExist()
        assertEquals(baseline,committed())
        compose.onNodeWithText("确认日期并预览").performClick()
        compose.waitUntil(5_000) { model.academicPreview!=null && !model.academicBusy }
        assertEquals(14,model.academicPreview!!.periods.size)
        assertEquals(listOf("中午1","中午2","5"),model.academicPreview!!.periods.subList(4,7).map { it.label })
        assertEquals("2026-09-07",model.academicPreview!!.term.startDate)

        AcademicDraftStore(context).delete(id)
        val fresh=DolphinViewModel(context.applicationContext as Application,SavedStateHandle(mapOf("academicDraft" to id,"pages" to arrayListOf("IMPORT"))))
        val store=ViewModelStore().apply { put("restored",fresh) }
        try { compose.waitUntil(5_000) { !fresh.academicBusy };assertEquals(model.academicDraft,fresh.academicDraft);assertEquals(model.academicPreview,fresh.academicPreview);assertFalse(fresh.academicAcknowledged) } finally { store.clear() }

        scrollTo("确认导入");compose.onNodeWithText("确认导入").assertIsNotEnabled()
        compose.runOnUiThread { model.applyAcademicImport() }
        assertEquals(baseline,committed())
        val acknowledgment="我已核对日期、课程与作息，同意替换当前课表。教材和外观保留。"
        scrollTo(acknowledgment);compose.onNodeWithText(acknowledgment).performClick()
        assertTrue(model.academicAcknowledged)
        saveScreen("academic-native-preview.png")
        scrollTo("确认导入");compose.onNodeWithText("确认导入").performClick()
        compose.waitUntil(10_000) { data().academicImport!=null && !model.busy }
        assertEquals(2,data().schedule.courses.size);assertEquals(14,data().schedule.periods.size)
        assertEquals(baseline.books,data().books);assertEquals(baseline.settings,data().settings)
        assertEquals(baseline.schedule,data().academicImport!!.before)
        assertNull(model.academicDraft)
        compose.onNodeWithContentDescription("设置").performClick()
        assertEquals(MainTab.SETTINGS,model.tab)
        compose.onNodeWithText("导入课表").performClick()
        scrollTo("撤销上次教务导入");compose.onNodeWithText("撤销上次教务导入").performClick()
        compose.onNodeWithText("确认恢复课表").performClick()
        compose.waitUntil(10_000) { data().academicImport==null && !model.busy }
        assertEquals(baseline.schedule,data().schedule);assertEquals(baseline.books,data().books);assertEquals(baseline.settings,data().settings)
    }
    @Test fun edgeBackPreviewsParentWithoutLosingTheRecognizedSchedule() {
        deliver(snapshot(date=true))
        val draft=requireNotNull(model.academicDraft)
        val back=compose.activity.onBackPressedDispatcher
        fun drag() {
            compose.runOnIdle {
                back.dispatchOnBackStarted(BackEventCompat(0f,600f,0f,BackEventCompat.EDGE_LEFT))
                back.dispatchOnBackProgressed(BackEventCompat(240f,600f,.6f,BackEventCompat.EDGE_LEFT))
            }
            compose.onNodeWithTag("back-preview",useUnmergedTree=true).assertExists()
            assertEquals(draft,model.academicDraft)
        }
        drag()
        compose.runOnUiThread { back.dispatchOnBackCancelled() }
        compose.onNodeWithTag("back-preview",useUnmergedTree=true).assertDoesNotExist()
        compose.onNodeWithText("放弃这次识别？").assertDoesNotExist()
        drag()
        compose.runOnUiThread { back.onBackPressed() }
        compose.onNodeWithText("放弃这次识别？").assertIsDisplayed()
        compose.onNodeWithText("继续核对").performClick()
        compose.runOnIdle { assertEquals(draft,model.academicDraft) }
    }

    @Test fun changedScheduleBlocksSaveAndBackKeepsRecognizedDraftUntilExplicitDiscard() {
        deliver(snapshot(date=true))
        assertNotNull(model.academicPreview)
        compose.runOnUiThread { model.acknowledgeAcademic(true);model.updateAcademicDate("2026-09-07") }
        compose.waitUntil(5_000) { !model.academicBusy }
        assertFalse(model.academicAcknowledged)
        assertEquals("2026-09-07",model.academicPreview!!.term.startDate)
        runBlocking { repository.update { it.copy(schedule=it.schedule.copy(term=it.schedule.term.copy(name="其他窗口已更新"))) } }
        val changed=data()
        compose.runOnUiThread { model.acknowledgeAcademic(true);model.applyAcademicImport() }
        compose.waitUntil(5_000) { !model.busy }
        assertEquals(changed,data());assertNotNull(model.academicDraft)
        assertNotNull(model.error)
        compose.onNodeWithText("知道了").performClick()
        compose.runOnUiThread { model.back() }
        compose.onNodeWithText("放弃这次识别？").assertIsDisplayed()
        compose.onNodeWithText("继续核对").performClick()
        assertNotNull(model.academicDraft)
        compose.runOnUiThread { model.back() }
        compose.onNodeWithText("放弃识别").performClick()
        compose.waitUntil(5_000) { !model.academicBusy && data().pendingAcademic==null }
        assertNull(model.academicDraft);assertEquals(changed.schedule,data().schedule)
    }
    @Test fun failedDiscardRetainsThePreviewAndStaleSavedStateCannotRestoreADiscardedDraft() {
        val id=deliver(snapshot(date=true))
        val draft=requireNotNull(model.academicDraft)
        val preview=model.academicPreview
        val pending=data().pendingAcademic
        SQLiteDatabase.openDatabase(context.getDatabasePath("dolphin-native.db").path,null,SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("CREATE TRIGGER test_deny_discard BEFORE UPDATE ON app_state BEGIN SELECT RAISE(ABORT, 'forced discard failure'); END")
            try {
                compose.runOnUiThread { model.requestDiscardAcademic();model.confirmDiscardAcademic() }
                compose.waitUntil(5_000) { !model.academicBusy }
                assertEquals(draft,model.academicDraft)
                assertEquals(preview,model.academicPreview)
                assertEquals(pending,data().pendingAcademic)
                assertEquals(baseline,committed())
                compose.onNodeWithText("待确认记录未能移除，请重试；课表保留").assertIsDisplayed()
                compose.onNodeWithText("知道了").performClick()
            } finally {
                db.execSQL("DROP TRIGGER test_deny_discard")
            }
        }
        compose.runOnUiThread { model.requestDiscardAcademic();model.confirmDiscardAcademic() }
        compose.waitUntil(5_000) { !model.academicBusy && data().pendingAcademic==null }
        assertNull(model.academicDraft)
        assertEquals("dismissed",data().academicCheck.status)
        assertEquals(baseline,committed())

        val files=AcademicDraftStore(context)
        val residualFile=File(context.filesDir,"academic-drafts/$id.json")
        compose.waitUntil(5_000) { !residualFile.exists() }
        files.save(draft)
        assertTrue(residualFile.exists())
        val restoredState=SavedStateHandle(mapOf("academicDraft" to id,"pages" to arrayListOf("IMPORT")))
        val fresh=DolphinViewModel(context.applicationContext as Application,restoredState)
        val store=ViewModelStore().apply { put("stale",fresh) }
        try {
            compose.waitUntil(5_000) { !fresh.academicBusy }
            assertNull(fresh.academicDraft)
            assertNull(restoredState.get<String>("academicDraft"))
            assertNull(data().pendingAcademic)
            assertTrue(residualFile.exists())
            assertEquals(baseline,committed())
        } finally {
            store.clear()
            files.delete(id)
        }
    }
    @Test fun inspectingChangesDoesNotAcknowledgeOrWriteThePreview() {
        deliver(snapshot(date=true))
        scrollTo("查看变更明细");compose.onNodeWithText("查看变更明细").performClick()
        compose.onNodeWithTag("schedule-difference-list").performScrollToNode(hasText("原有手动课程"))
        compose.onNodeWithText("原有手动课程").assertIsDisplayed()
        assertEquals(baseline,committed());assertFalse(model.academicAcknowledged)
        compose.onNodeWithTag("schedule-difference-list").performScrollToNode(hasText("返回核对"))
        compose.onNodeWithText("返回核对").performClick()
        compose.onNodeWithTag("schedule-difference-list").assertDoesNotExist()
        assertEquals(baseline,committed());assertNotNull(model.academicDraft);assertFalse(model.academicAcknowledged)
        scrollTo("确认导入");compose.onNodeWithText("确认导入").assertIsNotEnabled()
    }
    @Test fun firstUpgradeMigratesAnOlderDraftReferencedBySavedState() {
        val id=UUID.randomUUID().toString()
        val raw=snapshot(date=true)
        val files=AcademicDraftStore(context)
        val marker=context.getSharedPreferences("academic-upgrade",Context.MODE_PRIVATE)
        val hadMigrated=marker.getBoolean("pendingMigrated",false)
        files.save(AcademicDraft(id,baseline.schedule,raw,AcademicCodec.decode(raw)))
        marker.edit().remove("pendingMigrated").commit()
        val saved=SavedStateHandle(mapOf("academicDraft" to id,"pages" to arrayListOf("IMPORT")))
        val fresh=DolphinViewModel(context.applicationContext as Application,saved)
        val store=ViewModelStore().apply { put("legacy",fresh) }
        try {
            compose.waitUntil(5_000) { !fresh.academicBusy }
            assertEquals(id,data().pendingAcademic?.id)
            assertEquals(id,fresh.academicDraft?.id)
            assertNotNull(fresh.academicPreview)
            assertFalse(fresh.academicAcknowledged)
            assertTrue(marker.getBoolean("pendingMigrated",false))
            assertEquals(baseline,committed())
        } finally {
            store.clear()
            files.delete(id)
            marker.edit().putBoolean("pendingMigrated",hadMigrated).commit()
        }
    }
    @Test fun invalidOrEmptyResultAndUnmatchedRequestsNeverTouchSavedSchedule() {
        val raw=JSONObject(snapshot()).put("rows",JSONArray()).toString()
        deliver(raw)
        assertEquals(baseline,data());assertNull(model.academicDraft);assertNotNull(model.academicError)
        compose.runOnUiThread {
            val id=requireNotNull(model.prepareAcademicRequest())
            model.academicResult(Activity.RESULT_OK,Intent().putExtra("requestId",id.reversed()))
        }
        compose.waitUntil(5_000) { !model.academicBusy }
        assertEquals(baseline,data());assertNull(model.academicDraft)
    }
    @Test fun sessionClearCallbackDoesNotCreateAnEmptyCourseImport() {
        compose.runOnUiThread {
            val id=requireNotNull(model.prepareAcademicRequest(clear=true))
            model.academicResult(Activity.RESULT_OK,Intent().putExtra("requestId",id).putExtra("cleared",true))
        }
        compose.waitUntil(5_000) { !model.academicBusy }
        assertEquals(baseline,committed());assertNull(model.academicDraft);assertNull(model.academicPending);assertNull(model.academicError)
    }
    @Test fun postponedCandidateSurvivesWithoutSavedStateAndRebasesBeforeConfirming() {
        deliver(snapshot(date=true))
        val pending=requireNotNull(data().pendingAcademic)
        compose.runOnUiThread { model.postponeAcademic() }
        assertNull(model.academicDraft);assertEquals(pending,data().pendingAcademic)
        val fresh=DolphinViewModel(context.applicationContext as Application,SavedStateHandle())
        val store=ViewModelStore().apply { put("restarted",fresh) }
        try {
            compose.waitUntil(5_000) { fresh.state.value is RepositoryState.Ready }
            compose.runOnUiThread { fresh.openAcademicUpdate() }
            compose.waitUntil(5_000) { !fresh.academicBusy && fresh.academicDraft!=null }
            assertEquals(pending.id,fresh.academicDraft!!.id);assertFalse(fresh.academicAcknowledged)
            runBlocking { repository.update { it.copy(schedule=it.schedule.copy(courses=it.schedule.courses.map { c->c.copy(notes="新备注") })) } }
            compose.runOnUiThread { fresh.rebaseAcademicUpdate() }
            compose.waitUntil(5_000) { !fresh.academicBusy }
            assertEquals(data().schedule,fresh.academicDraft!!.baseline);assertFalse(fresh.academicAcknowledged)
            assertEquals("新备注",data().schedule.courses.single().notes)
        } finally { store.clear() }
    }
    @Test fun keepingManualCoursesRequiresSeparateConflictConfirmationAndUndoRestoresBoth() {
        // 使用与教务相同的学期和逐节作息，以验证冲突而非学期映射错误。
        val school=AcademicImporter.convert(com.dolphin.schedule.data.AcademicCodec.decode(snapshot(date=true)),baseline.schedule)
        val manual=school.courses.first().copy(id="manual-conflict",name="手动冲突课程",source="manual")
        runBlocking { repository.update { it.copy(schedule=school.copy(courses=listOf(manual))) } }
        val before=data().schedule
        deliver(snapshot(date=true))
        compose.runOnUiThread { model.keepAcademicManual(true) }
        assertEquals(3,model.academicPreview!!.courses.size);assertEquals(1,model.academicConflicts.size)
        compose.runOnUiThread { model.acknowledgeAcademic(true);model.applyAcademicImport() }
        assertEquals(before,data().schedule)
        compose.runOnUiThread { model.acknowledgeAcademicConflicts(true);model.acknowledgeAcademic(true);model.applyAcademicImport() }
        compose.waitUntil(10_000) { !model.busy && data().pendingAcademic==null }
        assertTrue(data().settings.keepManualOnAcademic);assertEquals(3,data().schedule.courses.size)
        runBlocking { repository.update { AcademicImporter.undo(it,it.schedule) } }
        assertEquals(before,data().schedule)
    }
    private fun saveScreen(name: String) {
        compose.mainClock.advanceTimeBy(600);compose.waitForIdle();android.os.SystemClock.sleep(350)
        val bitmap=compose.onRoot().captureToImage().asAndroidBitmap()
        File(context.cacheDir,name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
    }
}
