package com.dolphin.schedule.domain

import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.sin

private val terms=listOf(
    "春分","清明","谷雨","立夏","小满","芒种","夏至","小暑","大暑","立秋","处暑","白露",
    "秋分","寒露","霜降","立冬","小雪","大雪","冬至","小寒","大寒","立春","雨水","惊蛰",
)

// USNO 太阳视黄经近似公式，按北京时间零点区分节气日期，供日历标注。
// https://aa.usno.navy.mil/faq/sun_approx
internal fun solarTerm(date: LocalDate): String? {
    if(date.year !in 1900..2100)return null
    fun sector(days: Double): Int {
        val anomaly=Math.toRadians(357.529+0.98560028*days)
        val longitude=280.459+0.98564736*days+1.915*sin(anomaly)+0.020*sin(2*anomaly)
        return floor(longitude/15).toInt()
    }
    val days=date.toEpochDay()-10957.5-8.0/24
    val next=sector(days+1)
    return if(sector(days)==next)null else terms[Math.floorMod(next,24)]
}
