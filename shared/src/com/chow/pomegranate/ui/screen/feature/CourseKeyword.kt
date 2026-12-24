package com.chow.pomegranate.ui.screen.feature

import com.chow.pomegranate.repository.ClassroomReplacements
import com.chow.pomegranate.service.academic.affairs.model.SelectableCourse
import com.chow.pomegranate.service.academic.affairs.model.SelectedCourse
import com.chow.pomegranate.service.foundation.Campus

private val wordBoundary = Regex("""\s+""")

/** 每个词在单个字段中按顺序匹配，空格分开的多个词可以命中不同字段。 */
internal class CourseKeyword(
    query: String,
    private val names: ClassroomReplacements? = null,
    private val campus: Campus? = null,
) {
    private val terms = query.trim().split(wordBoundary).filter { it.isNotEmpty() }

    fun matches(course: SelectableCourse): Boolean = (campus == null || course.campus == campus) && terms.all { term ->
        term.fits(course.name) || term.fits(course.teacher) || term.fits(course.courseId) ||
            term.fits(course.classroom) || term.fits(course.department) ||
            course.schedules.orEmpty().any { term.fits(it.classroom) } ||
            term.fits(names?.format(course.name))
    }

    fun matches(course: SelectedCourse): Boolean = terms.all { term ->
        term.fits(course.name) || term.fits(course.teacher) || term.fits(course.courseId) ||
            term.fits(course.classroom)
    }

    fun matches(fields: List<String>): Boolean = terms.all { term -> fields.any { term.fits(it) } }

    private fun String.fits(field: String?): Boolean {
        if (field == null || length > field.length) return false
        var next = 0
        for (char in field) {
            if (!char.equals(this[next], ignoreCase = true)) continue
            next++
            if (next == length) return true
        }
        return false
    }
}
