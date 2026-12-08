package com.dolphin.schedule.calendar

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray

internal data class CalendarTarget(val id: Long,val name: String,val account: String,val accountType: String)
internal data class CalendarImportResult(val inserted: Int,val existing: Int)

/** 安装专属的标记写入系统事件，便于在应用进程中断后识别已完成的批次。 */
internal class CalendarEventLedger(private val context: Context) {
    private val storage=context.getSharedPreferences("system-calendar-ledger",Context.MODE_PRIVATE)
    private val resolver=context.contentResolver

    fun calendars(): List<CalendarTarget> {
        val columns=arrayOf(Calendars._ID,Calendars.CALENDAR_DISPLAY_NAME,Calendars.ACCOUNT_NAME,Calendars.ACCOUNT_TYPE)
        return requireNotNull(resolver.query(
            Calendars.CONTENT_URI,columns,"${Calendars.CALENDAR_ACCESS_LEVEL}>=?",
            arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),Calendars.CALENDAR_DISPLAY_NAME,
        )) { "无法读取系统日历" }.use { cursor ->
            buildList {
                while(cursor.moveToNext())add(CalendarTarget(cursor.getLong(0),cursor.getString(1).orEmpty(),cursor.getString(2).orEmpty(),cursor.getString(3).orEmpty()))
            }
        }
    }

    fun insertMissing(target: CalendarTarget,occurrences: List<CalendarOccurrence>): CalendarImportResult = synchronized(writeLock) {
        require(calendars().any { it.id==target.id && it.account==target.account && it.accountType==target.accountType }) { "目标日历已变化，请重新选择" }
        val owner=storage.getString("installation",null) ?: UUID.randomUUID().toString().also {
            check(storage.edit().putString("installation",it).commit()) { "无法保存日历同步标记" }
        }
        val prefix="dolphin-schedule://calendar/$owner/"
        val existing=existingEvents(target,prefix)
        var seen=0
        var inserted=0
        occurrences.chunked(40).forEach { batch ->
            val edit=storage.edit()
            val pending=batch.mapNotNull { event ->
                val key=digest(target.id,target.account,target.accountType,event.courseId,event.date)
                val marker=prefix+key
                val eventId=existing[marker]
                if(eventId==null)Triple(key,marker,event)
                else {
                    seen++
                    // 重试时保留写入前记录的原始指纹，不信任日历中的外部修改。
                    val previous=storage.getString(key,null)?.let(::JSONArray)
                    if(previous==null)edit.putString(key,record(target,eventId,marker,null,"unverified"))
                    else if(previous.optString(6)=="pending")edit.putString(key,previous.put(1,eventId).put(6,"written").toString())
                    null
                }
            }
            if(pending.isNotEmpty()) {
                val journal=storage.edit()
                pending.forEach { (key,marker,event) ->
                    journal.putString(key,record(target,-1,marker,fingerprint(event),"pending"))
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
                val results=resolver.applyBatch(CalendarContract.AUTHORITY,operations)
                pending.zip(results.asList()).forEach { (entry,result) ->
                    val (key,marker,event)=entry
                    val id=ContentUris.parseId(requireNotNull(result.uri))
                    edit.putString(key,record(target,id,marker,fingerprint(event),"written"))
                }
                inserted+=pending.size
            }
            check(edit.commit()) { "系统日历已处理部分事件，重新导入可继续核对" }
        }
        CalendarImportResult(inserted,seen)
    }

    private fun existingEvents(target: CalendarTarget,prefix: String): Map<String,Long> {
        val columns=arrayOf(Events._ID,Events.CUSTOM_APP_URI)
        return requireNotNull(resolver.query(
            Events.CONTENT_URI,columns,
            "${Events.CALENDAR_ID}=? AND ${Events.CUSTOM_APP_PACKAGE}=? AND ${Events.CUSTOM_APP_URI} LIKE ? AND ${Events.DELETED}=0",
            arrayOf(target.id.toString(),context.packageName,"$prefix%"),null,
        )) { "无法核对既有日历事件" }.use { cursor ->
            buildMap { while(cursor.moveToNext())put(cursor.getString(1),cursor.getLong(0)) }
        }
    }

    private fun record(target: CalendarTarget,id: Long,owner: String,fingerprint: String?,status: String): String =
        JSONArray().put(target.id).put(id).put(target.account).put(target.accountType).put(owner)
            .put(fingerprint).put(status).toString()

    private fun fingerprint(event: CalendarOccurrence): String =
        digest(event.title,event.location,event.description,event.startMillis,event.endMillis,event.zone.id)

    private fun digest(vararg values: Any): String = MessageDigest.getInstance("SHA-256")
        .digest(JSONArray(values.map(Any::toString)).toString().toByteArray())
        .joinToString("") { "%02x".format(it) }

    private companion object { val writeLock=Any() }
}
