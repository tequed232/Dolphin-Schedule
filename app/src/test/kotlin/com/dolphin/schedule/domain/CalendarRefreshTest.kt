package com.dolphin.schedule.domain

import com.dolphin.schedule.calendar.CalendarTarget
import com.dolphin.schedule.calendar.resolveCalendar
import com.dolphin.schedule.data.AppDataCodec
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarRefreshTest {
    private val local=CalendarTarget(3,"本地日历","phone","LOCAL")
    private val dedicated=CalendarTarget(4,"Dolphin Schedule","app","LOCAL","dolphin_schedule")
    private val cloud=dedicated.copy(id=1,accountType="cloud")

    @Test fun onlyWritableLocalCalendarsAreFallbacks() {
        var attempts=0
        assertEquals(local,resolveCalendar("app",{ listOf(cloud,local) }) { attempts++ })
        assertEquals(1,attempts)
        assertThrows(IllegalStateException::class.java) {
            resolveCalendar("app",{ listOf(cloud,local.copy(writable=false)) }) {}
        }
        assertEquals(local,resolveCalendar("app",{ listOf(dedicated.copy(writable=false),local) }) { fail() })
        assertEquals(dedicated,resolveCalendar("app",{ listOf(local,dedicated) }) { fail() })
    }

    @Test fun missingCalendarIsRecreatedAndQueriedAgain() {
        val available=mutableListOf(cloud,local)
        fun resolve()=resolveCalendar("app",{available}) { name ->
            assertEquals("dolphin_schedule",name)
            available.add(dedicated)
        }
        assertEquals(dedicated,resolve())
        assertEquals(dedicated,resolve())
        assertEquals(3,available.size)
        available.remove(dedicated)
        assertEquals(dedicated,resolve())
    }

    @Test fun taskBackupPreservesDoneAndOldBackupsStartEmpty() {
        val data=AppData(tasks=listOf(DayTask(date="2026-12-12",title="整理讲义",done=true)))
        assertEquals(data.tasks,AppDataCodec.decode(AppDataCodec.encode(data,false)).tasks)
        assertTrue(AppDataCodec.decode(AppDataCodec.encode(AppData())).tasks.isEmpty())
    }

    @Test fun winterTermsAndAdjacentDays() {
        assertEquals("大雪",solarTerm(LocalDate.of(2026,12,7)))
        assertNull(solarTerm(LocalDate.of(2026,12,8)))
        assertEquals("冬至",solarTerm(LocalDate.of(2026,12,22)))
        assertEquals("春分",solarTerm(LocalDate.of(2026,3,20)))
    }
}
