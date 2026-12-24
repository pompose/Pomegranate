package com.chow.pomegranate.repository

import kotlin.test.*

class NameReplacementPriorityTest {
    @Test
    fun serverQueriesExpandEnabledCourseAliasesOnlyOnce() {
        val custom = ClassroomReplacementRule("user", "大学体育", "大体", target = NameReplacementTarget.Course)
        val names = ClassroomReplacements(
            commonCourseAliases + custom + custom.copy(id = "off", replacement = "运动", enabled = false) +
                ClassroomReplacementRule("room", "教学楼", "教楼"),
            NameReplacementTarget.Course,
        )
        val filters = CourseSearchFilters(courseName = "大体 高数A 运动 教楼")
        assertEquals("大学体育 高等数学A 运动 教楼", filters.serverQuery(names))
        assertEquals(filters.courseName, filters.copy(expandAliases = false).serverQuery(names))
        assertEquals("马克思主义基本原理", names.expandCourseName("马原"))
        assertEquals("近现代史", names.format("中国近现代史纲要"))
        for (name in listOf("近现代史", "史纲", "中国近现代史纲要")) {
            assertEquals("中国近现代史纲要", names.expandCourseName(name))
        }
        val override = custom.copy(replacement = "高数")
        val overridden = ClassroomReplacements(commonCourseAliases + override, NameReplacementTarget.Course)
        assertEquals("大学体育", overridden.expandCourseName("高数"))
    }

    @Test
    fun gdufeAliasesFormatTitlesAndExpandStandaloneQueries() {
        val names = ClassroomReplacements(commonCourseAliases, NameReplacementTarget.Course)
        assertTrue(commonCourseAliases.all { it.sourceUrl?.substringAfter("https://")?.substringBefore("/")?.endsWith(".gdufe.edu.cn") == true })
        for (rule in commonCourseAliases) {
            assertEquals(rule.replacement, names.format(rule.source))
            val expected = if (rule.replacement == "马原") "马克思主义基本原理" else rule.source
            assertEquals(expected, names.expandCourseName(rule.replacement))
            assertTrue(names.matches(rule.source, rule.replacement))
        }
        for (title in listOf(
            "思想政治综合实践（毛概、德法各1学分）", "中国近现代史", "近现代史纲要", "中国近现代史纲要",
            "德法兼修", "近现代史研究", "形势与政策（走在前列的广东实践）1",
        )) {
            assertEquals(title, names.expandCourseName(title))
        }
        assertEquals("形策（走在前列的广东实践）1", names.format("形势与政策（走在前列的广东实践）1"))
        assertEquals("形势与政策Ⅱ", names.expandCourseName("形策Ⅱ"))
        assertEquals("线性代数a", names.expandCourseName("线代a"))
        assertEquals("毛泽东思想和中国特色社会主义理论体系概论（上）", names.expandCourseName("毛概（上）"))
    }

    @Test
    fun courseOverridesWinOverCustomRulesAndThenBuiltinsWithoutChangingTheSource() {
        val raw = "毛泽东思想和中国特色社会主义理论体系概论（上）"
        val builtin = ClassroomReplacements(commonCourseAliases, NameReplacementTarget.Course)
        assertEquals("毛概（上）", builtin.format(raw))
        val custom = ClassroomReplacementRule(
            "user",
            "毛泽东思想和中国特色社会主义理论体系概论",
            "我的思政课",
            target = NameReplacementTarget.Course
        )
        val rules =
            ClassroomReplacements(commonCourseAliases + custom, NameReplacementTarget.Course)
        assertEquals("我的思政课（上）", rules.format(raw))
        assertEquals("毛泽东思想复习课", rules.format(raw, "毛泽东思想复习课"))
        assertEquals(
            "毛概（上）",
            ClassroomReplacements(
                commonCourseAliases + custom.copy(enabled = false),
                NameReplacementTarget.Course
            ).format(raw)
        )
        assertEquals("毛泽东思想和中国特色社会主义理论体系概论（上）", raw)
    }

    @Test
    fun classroomOverridesBypassAllGlobalRulesAndTheTwoTargetsStaySeparate() {
        val raw = "乐学楼503"
        val custom = ClassroomReplacementRule("user", "乐学楼", "我的教学楼")
        val rules = ClassroomReplacements(builtinNameRules + custom)
        assertEquals("我的教学楼503", rules.format(raw))
        assertEquals("乐学楼701", rules.format(raw, "乐学楼701"))
        assertEquals("高等数学A（下）", rules.format("高等数学A（下）"))
        assertEquals(
            "高数A（下）",
            ClassroomReplacements(
                builtinNameRules,
                NameReplacementTarget.Course
            ).format("高等数学A（下）")
        )
    }
}
