package com.dolphin.schedule.domain

import java.text.Normalizer

private val spaces = Regex("\\s+")
internal fun courseNameKey(name: String) = Normalizer.normalize(name, Normalizer.Form.NFKC).trim().replace(spaces, " ")

internal data class CourseGroup(val key: String, val meetings: List<Course>) {
    val name = meetings.first().name
    val color = meetings.first().color
}

internal fun List<Course>.groupByCourse(): List<CourseGroup> =
    sortedWith(compareBy<Course> { it.day }.thenBy { it.start }.thenBy { it.name })
        .groupBy { courseNameKey(it.name) }
        .map { (key, meetings) -> CourseGroup(key, meetings) }

internal fun List<Course>.withImportedColors(existing: List<Course>): List<Course> {
    val names = map { courseNameKey(it.name) }
    val colors = mutableMapOf<String, String>()
    // Explicit file colours take priority, then the user's previous palette.
    for (course in asSequence() + existing.asSequence()) {
        if (course.color in COURSE_COLORS) colors.putIfAbsent(courseNameKey(course.name), course.color)
    }
    val usage = COURSE_COLORS.associateWith { 0 }.toMutableMap()
    val groups = names.toSortedSet()
    for (name in groups) colors[name]?.let { usage[it] = usage.getValue(it) + 1 }
    for (name in groups) if (name !in colors) {
        val color = COURSE_COLORS.minBy { usage.getValue(it) }
        colors[name] = color
        usage[color] = usage.getValue(color) + 1
    }
    return mapIndexed { index, course -> course.copy(color = colors.getValue(names[index])) }
}
