package com.dolphin.schedule.calendar

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import com.dolphin.schedule.domain.Schedule
import com.dolphin.schedule.domain.firstMonday
import com.dolphin.schedule.domain.weekOf
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal data class CalendarTarget(val id: Long,val name: String,val account: String,val accountType: String,val internalName: String="",val writable: Boolean=true)
internal fun resolveCalendar(
    account: String,
    read: ()->List<CalendarTarget>,
    create: (String)->Unit,
): CalendarTarget {
    val name="dolphin_schedule"
    fun owned(target: CalendarTarget)=target.accountType==CalendarContract.ACCOUNT_TYPE_LOCAL &&
        target.account==account && target.internalName==name
    var calendars=read()
    calendars.firstOrNull { owned(it) && it.writable }?.let { return it }
    if(calendars.none(::owned)) {
        create(name)
        calendars=read()
        calendars.firstOrNull { owned(it) && it.writable }?.let { return it }
    }
    return calendars.filter { it.writable && it.accountType==CalendarContract.ACCOUNT_TYPE_LOCAL }.minByOrNull { it.id }
        ?: error("无法创建专用日历，也没有可写的本地日历。请在系统日历中启用本地账户后重试。")
}

internal data class CalendarImportResult(val inserted: Int,val existing: Int)
internal data class CalendarEventRow(val id: Long,val marker: String,val values: List<String?>) {
    val title get()=values[0].orEmpty()
    val startMillis get()=values[3]?.toLongOrNull()
}
internal data class CalendarChange(val original: CalendarEventRow,val replacement: CalendarOccurrence?)
internal data class CalendarChangePreview(val changes: List<CalendarChange>,val conflicts: List<CalendarEventRow>)
internal data class CalendarEventHistory(val row: CalendarEventRow,val courseId: String?,val verified: Boolean)

/** 安装专属的标记写入系统事件，便于在应用进程中断后识别已完成的批次。 */
internal class CalendarEventLedger(private val context: Context) {
    private val storage=context.getSharedPreferences("system-calendar-ledger",Context.MODE_PRIVATE)
    private val resolver=context.contentResolver

    fun calendars()=availableCalendars().filter { it.writable }

    // 本地专用账户不借用用户的云端同步身份。先查只读条目，避免重复创建。
    fun resolveTarget(): CalendarTarget = synchronized(writeLock) {
        val account=context.packageName
        val local=CalendarContract.ACCOUNT_TYPE_LOCAL
        resolveCalendar(account,::availableCalendars) { name ->
            val uri=Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER,"true")
                .appendQueryParameter(Calendars.ACCOUNT_NAME,account)
                .appendQueryParameter(Calendars.ACCOUNT_TYPE,local).build()
            val values=ContentValues().apply {
                put(Calendars.ACCOUNT_NAME,account)
                put(Calendars.ACCOUNT_TYPE,local)
                put(Calendars.OWNER_ACCOUNT,account)
                put(Calendars.NAME,name)
                put(Calendars.CALENDAR_DISPLAY_NAME,"Dolphin Schedule")
                put(Calendars.CALENDAR_COLOR,0xFF39C5BB.toInt())
                put(Calendars.CALENDAR_ACCESS_LEVEL,Calendars.CAL_ACCESS_OWNER)
                put(Calendars.CALENDAR_TIME_ZONE,java.util.TimeZone.getDefault().id)
                put(Calendars.VISIBLE,1)
                put(Calendars.SYNC_EVENTS,1)
            }
            try { resolver.insert(uri,values) }
            catch(failure: RuntimeException) {
                if(context.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR)!=android.content.pm.PackageManager.PERMISSION_GRANTED)throw failure
            }
        }
    }

    private fun availableCalendars(): List<CalendarTarget> {
        val columns=arrayOf(Calendars._ID,Calendars.CALENDAR_DISPLAY_NAME,Calendars.ACCOUNT_NAME,Calendars.ACCOUNT_TYPE,Calendars.NAME,Calendars.CALENDAR_ACCESS_LEVEL)
        return requireNotNull(resolver.query(
            Calendars.CONTENT_URI,columns,"${Calendars.DELETED}=0",null,Calendars.CALENDAR_DISPLAY_NAME,
        )) { "无法读取系统日历" }.use { cursor ->
            buildList {
                while(cursor.moveToNext())add(CalendarTarget(cursor.getLong(0),cursor.getString(1).orEmpty(),cursor.getString(2).orEmpty(),cursor.getString(3).orEmpty(),cursor.getString(4).orEmpty(),cursor.getInt(5)>=Calendars.CAL_ACCESS_CONTRIBUTOR))
            }
        }
    }

    fun insertMissing(target: CalendarTarget,occurrences: List<CalendarOccurrence>): CalendarImportResult = synchronized(writeLock) {
        verifyTarget(target)
        val owner=storage.getString("installation",null) ?: UUID.randomUUID().toString().also {
            check(storage.edit().putString("installation",it).commit()) { "无法保存日历同步标记" }
        }
        val prefix="dolphin-schedule://calendar/$owner/"
        val rows=ownedRows(target)
        val existing=rows.associateBy(CalendarEventRow::marker)
        val aliases=rows.mapNotNull { row -> recordedOccurrence(target,row)?.let { it to row } }.toMap()
        var seen=0
        var inserted=0
        occurrences.chunked(40).forEach { batch ->
            val edit=storage.edit()
            val pending=batch.mapNotNull { event ->
                val key=eventKey(target,event)
                val marker=prefix+key
                val known=existing[marker] ?: aliases[event.courseId to event.date]
                if(known==null)Triple(key,marker,event)
                else {
                    val eventId=known.id
                    seen++
                    // 重试时保留写入前记录的原始指纹，不信任日历中的外部修改。
                    val actualKey=known.marker.substringAfterLast('/')
                    val previous=storage.getString(actualKey,null)?.let(::JSONArray)
                    if(previous==null)edit.putString(actualKey,record(target,eventId,marker,null,"unverified",event))
                    else if(previous.optString(6)=="pending")edit.putString(actualKey,previous.put(1,eventId).put(6,"written").toString())
                    null
                }
            }
            if(pending.isNotEmpty()) {
                val journal=storage.edit()
                pending.forEach { (key,marker,event) ->
                    journal.putString(key,record(target,-1,marker,fingerprint(event),"pending",event))
                }
                check(journal.commit()) { "无法记录待写入的日历事件" }
                val operations=ArrayList(pending.map { (_,marker,event) ->
                    ContentProviderOperation.newInsert(Events.CONTENT_URI)
                        .withValue(Events.CALENDAR_ID,target.id)
                        .withValue(Events.TITLE,event.title)
                        .withValue(Events.EVENT_LOCATION,event.location)
                        .withValue(Events.DESCRIPTION,event.description)
                        .withValue(Events.DTSTART,event.startMillis)
                        .withValue(Events.DTEND,event.endMillis)
                        .withValue(Events.EVENT_TIMEZONE,event.zone.id)
                        .withValue(Events.CUSTOM_APP_PACKAGE,context.packageName)
                        .withValue(Events.CUSTOM_APP_URI,marker)
                        .build()
                })
                val results=try { resolver.applyBatch(CalendarContract.AUTHORITY,operations) }
                catch(e: Exception) {
                    if(e is SecurityException)throw e
                    throw IllegalStateException("已新增 $inserted 个事件，后续写入中断。请重试，已写入的课程会自动跳过。",e)
                }
                pending.zip(results.asList()).forEach { (entry,result) ->
                    val (key,marker,event)=entry
                    val id=ContentUris.parseId(requireNotNull(result.uri))
                    edit.putString(key,record(target,id,marker,fingerprint(event),"written",event))
                }
                inserted+=pending.size
            }
            check(edit.commit()) { "系统日历已处理部分事件，重新导入可继续核对" }
        }
        CalendarImportResult(inserted,seen)
    }

    fun history(target: CalendarTarget): List<CalendarEventHistory> = synchronized(writeLock) {
        verifyTarget(target)
        ownedRows(target).map { row ->
            val saved=verifiedRecord(target,row)
            CalendarEventHistory(row,saved?.optString(7)?.takeIf(String::isNotBlank),saved!=null)
        }
    }

    fun previewUpdates(target: CalendarTarget,occurrences: List<CalendarOccurrence>,schedule: Schedule): CalendarChangePreview = synchronized(writeLock) {
        verifyTarget(target)
        val owner=storage.getString("installation",null) ?: return@synchronized CalendarChangePreview(emptyList(),emptyList())
        val desired=occurrences.associateBy { "dolphin-schedule://calendar/$owner/"+eventKey(target,it) }
        val byWeek=occurrences.groupBy { it.courseId to firstMonday(it.date.toString()) }
        val courses=schedule.courses.associateBy { it.id }
        val rows=ownedRows(target)
        val aliases=rows.mapNotNull { row -> recordedOccurrence(target,row)?.let { it to row.id } }.toMap()
        val markers=rows.associate { it.marker to it.id }
        val changes=mutableListOf<CalendarChange>()
        val conflicts=mutableListOf<CalendarEventRow>()
        rows.forEach { row ->
            val previous=recordedOccurrence(target,row)
            val next=if(previous==null)desired[row.marker] else byWeek[previous.first to firstMonday(previous.second.toString())]
                ?.singleOrNull()?.takeIf { event ->
                    val claimedBy=aliases[event.courseId to event.date] ?: markers["dolphin-schedule://calendar/$owner/"+eventKey(target,event)]
                    claimedBy==null || claimedBy==row.id
                }
            val cancelled=previous?.let { (courseId,date) ->
                val course=courses[courseId]
                if(course==null)true
                else course.specificDate?.let { firstMonday(it)!=firstMonday(date.toString()) }
                    ?: (weekOf(date,schedule.term.startDate) !in course.weeks)
            } ?: false
            if(next==null && !cancelled)return@forEach
            if(verifiedRecord(target,row)==null)conflicts+=row
            else if(next==null || providerFingerprint(row)!=fingerprint(next))changes+=CalendarChange(row,next)
        }
        CalendarChangePreview(changes,conflicts)
    }

    fun previewDeletion(target: CalendarTarget,courseId: String?=null,eventId: Long?=null): CalendarChangePreview = synchronized(writeLock) {
        verifyTarget(target)
        val changes=mutableListOf<CalendarChange>()
        val conflicts=mutableListOf<CalendarEventRow>()
        ownedRows(target).forEach { row ->
            if(eventId!=null && row.id!=eventId)return@forEach
            if(courseId!=null && savedRecord(row)?.optString(7)!=courseId)return@forEach
            if(verifiedRecord(target,row)==null)conflicts+=row else changes+=CalendarChange(row,null)
        }
        CalendarChangePreview(changes,conflicts)
    }

    fun applyChanges(target: CalendarTarget,changes: List<CalendarChange>): Int = synchronized(writeLock) {
        verifyTarget(target)
        var processed=0
        changes.chunked(40).forEach { batch ->
            verifyTarget(target)
            val current=ownedRows(target).associateBy(CalendarEventRow::id)
            val journal=storage.edit()
            val records=batch.map { (original,replacement) ->
                require(current[original.id]==original) { "日历事件在预览后发生变化，请重新核对" }
                val saved=requireNotNull(verifiedRecord(target,original)) { "日历事件归属或内容已变化，请重新核对" }
                val key=original.marker.substringAfterLast('/')
                journal.putString(key,saved.put(6,if(replacement==null)"deleting" else "updating")
                    .put(8,replacement?.let(::fingerprint)).put(10,replacement?.date?.toString()).toString())
                key
            }
            check(journal.commit()) { "无法保存待处理的日历操作" }
            val operations=ArrayList(batch.map { (original,replacement) -> mutation(target,original,replacement) })
            try { resolver.applyBatch(CalendarContract.AUTHORITY,operations) }
            catch(e: Exception) {
                if(e is SecurityException)throw e
                throw IllegalStateException("已处理 $processed 个事件。请重新预览后重试。",e)
            }
            val finished=storage.edit()
            batch.zip(records).forEach { (change,key) ->
                val replacement=change.replacement
                if(replacement==null)finished.remove(key)
                else finished.putString(key,record(target,change.original.id,change.original.marker,fingerprint(replacement),"written",replacement))
            }
            check(finished.commit()) { "部分事件已处理，请重新核对同步记录" }
            processed+=batch.size
        }
        processed
    }

    private fun verifyTarget(target: CalendarTarget) {
        require(calendars().any { it.id==target.id && it.account==target.account && it.accountType==target.accountType && it.internalName==target.internalName }) { "目标日历已变化，请重试" }
    }

    private fun ownedRows(target: CalendarTarget): List<CalendarEventRow> {
        val owner=storage.getString("installation",null) ?: return emptyList()
        val columns=arrayOf(Events._ID,Events.CUSTOM_APP_URI,*eventColumns)
        return requireNotNull(resolver.query(
            Events.CONTENT_URI,columns,
            "${Events.CALENDAR_ID}=? AND ${Events.CUSTOM_APP_PACKAGE}=? AND ${Events.CUSTOM_APP_URI} LIKE ? AND ${Events.DELETED}=0",
            arrayOf(target.id.toString(),context.packageName,"dolphin-schedule://calendar/$owner/%"),Events.DTSTART,
        )) { "无法核对系统日历事件" }.use { cursor ->
            buildList {
                while(cursor.moveToNext())add(CalendarEventRow(cursor.getLong(0),cursor.getString(1),eventColumns.indices.map { cursor.getString(it+2) }))
            }
        }
    }

    private fun savedRecord(row: CalendarEventRow): JSONArray?=
        storage.getString(row.marker.substringAfterLast('/'),null)?.let(::JSONArray)

    private fun ownedRecord(target: CalendarTarget,row: CalendarEventRow): JSONArray? {
        val saved=savedRecord(row) ?: return null
        if(saved.optLong(0,-1)!=target.id || saved.optLong(1,-1)!=row.id || saved.optString(2)!=target.account ||
            saved.optString(3)!=target.accountType || saved.optString(4)!=row.marker)return null
        return saved
    }

    private fun recordedOccurrence(target: CalendarTarget,row: CalendarEventRow): Pair<String,LocalDate>? {
        val saved=ownedRecord(target,row) ?: return null
        val courseId=saved.optString(7).takeIf(String::isNotBlank) ?: return null
        val dateIndex=if(saved.optString(6)=="updating" && saved.optString(8)==providerFingerprint(row))10 else 9
        val date=saved.optString(dateIndex).takeIf(String::isNotBlank) ?: return null
        return courseId to LocalDate.parse(date)
    }

    private fun verifiedRecord(target: CalendarTarget,row: CalendarEventRow): JSONArray? {
        val saved=ownedRecord(target,row) ?: return null
        if(row.values[6]!="0" || row.values.subList(7,12).any { !it.isNullOrBlank() } ||
            row.values[12]==Events.STATUS_CANCELED.toString())return null
        val actual=providerFingerprint(row)
        if(saved.optString(6)=="updating" && saved.optString(8)==actual) {
            saved.put(5,actual).put(6,"written").put(8,JSONObject.NULL).put(9,saved.optString(10)).put(10,JSONObject.NULL)
        }
        return saved.takeIf { it.optString(5)==actual && it.optString(6) in setOf("written","updating","deleting") }
    }

    private fun mutation(target: CalendarTarget,row: CalendarEventRow,replacement: CalendarOccurrence?): ContentProviderOperation {
        val builder=if(replacement==null)ContentProviderOperation.newDelete(Events.CONTENT_URI)
            else ContentProviderOperation.newUpdate(Events.CONTENT_URI)
                .withValue(Events.TITLE,replacement.title).withValue(Events.EVENT_LOCATION,replacement.location)
                .withValue(Events.DESCRIPTION,replacement.description).withValue(Events.DTSTART,replacement.startMillis)
                .withValue(Events.DTEND,replacement.endMillis).withValue(Events.EVENT_TIMEZONE,replacement.zone.id)
        val expected=listOf(
            Events._ID to row.id.toString(),Events.CALENDAR_ID to target.id.toString(),
            Events.CUSTOM_APP_PACKAGE to context.packageName,Events.CUSTOM_APP_URI to row.marker,Events.DELETED to "0",
        )+eventColumns.zip(row.values)
        val selection=expected.joinToString(" AND ") { (column,value) -> if(value==null)"$column IS NULL" else "$column=?" }
        return builder.withSelection(selection,expected.mapNotNull { it.second }.toTypedArray()).withExpectedCount(1).build()
    }

    private fun record(target: CalendarTarget,id: Long,owner: String,fingerprint: String?,status: String,event: CalendarOccurrence): String =
        JSONArray().put(target.id).put(id).put(target.account).put(target.accountType).put(owner)
            .put(fingerprint).put(status).put(event.courseId).put(JSONObject.NULL).put(event.date.toString()).toString()

    private fun providerFingerprint(row: CalendarEventRow): String =
        digest(*row.values.take(6).map { it.orEmpty() }.toTypedArray())

    private fun eventKey(target: CalendarTarget,event: CalendarOccurrence): String =
        digest(target.id,target.account,target.accountType,event.courseId,event.date)

    private fun fingerprint(event: CalendarOccurrence): String =
        digest(event.title,event.location,event.description,event.startMillis,event.endMillis,event.zone.id)

    private fun digest(vararg values: Any): String = MessageDigest.getInstance("SHA-256")
        .digest(JSONArray(values.map(Any::toString)).toString().toByteArray())
        .joinToString("") { "%02x".format(it) }

    private companion object {
        val writeLock=Any()
        val eventColumns=arrayOf(Events.TITLE,Events.EVENT_LOCATION,Events.DESCRIPTION,Events.DTSTART,Events.DTEND,Events.EVENT_TIMEZONE,
            Events.ALL_DAY,Events.RRULE,Events.RDATE,Events.EXRULE,Events.EXDATE,Events.DURATION,Events.STATUS)
    }
}
