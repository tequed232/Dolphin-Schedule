package com.dolphin.schedule.domain

import java.text.Normalizer

// Group only the colour. Time, room, teacher and identity belong to each meeting.
internal fun List<Course>.withImportedColors(existing: List<Course>): List<Course> {
    val spaces = Regex("\\s+")
    fun key(course: Course) = Normalizer.normalize(course.name, Normalizer.Form.NFKC)
        .trim().replace(spaces, " ")

    val names = map(::key)
    val colors = mutableMapOf<String, String>()
    // Explicit file colours take priority, then the user's previous palette.
    for (course in asSequence() + existing.asSequence()) {
        if (course.color in COURSE_COLORS) colors.putIfAbsent(key(course), course.color)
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
