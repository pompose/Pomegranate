package com.chow.pomegranate.service.academic.affairs.demo

import com.chow.pomegranate.service.academic.affairs.model.AcademicProgress
import com.chow.pomegranate.service.academic.affairs.model.AcademicProgressCourse
import com.chow.pomegranate.service.academic.affairs.model.AcademicProgressModule

/** 分类参考广财 2024 级计算机科学与技术培养方案。课程编号、修读情况均为演示数据。 */
internal fun demoAcademicProgress(owner: String, primary: Boolean): AcademicProgress {
    val modules = mutableListOf<AcademicProgressModule>()
    val courses = mutableListOf<AcademicProgressCourse>()
    var id = 0
    fun group(module: String, required: Double, vararg rows: DemoCourse, attribute: String = "必修") {
        for (row in rows) courses += AcademicProgressCourse(
            module, attribute, "DEMO-${++id}", row.name, row.credits, row.terms,
            null, required, row.earned,
        )
    }
    fun finish(name: String, required: Double) {
        modules += AcademicProgressModule(name, required, courses.sumOf { it.earnedCredits ?: 0.0 }, courses.toList())
        courses.clear()
    }

    if (primary) {
        group("思政一类", 18.0,
            DemoCourse("马克思主义基本原理", 3.0, "1"), DemoCourse("军事理论", 2.0, "1"),
            DemoCourse("思想道德与法治", 2.0, "2"), DemoCourse("中国近现代史纲要", 3.0, "4"),
            DemoCourse("习近平新时代中国特色社会主义思想概论", 3.0, "3"),
            DemoCourse("毛泽东思想和中国特色社会主义理论体系概论", 2.0, "3"),
            *(1..6).map { DemoCourse("形势与政策 $it", 0.5, it.toString()) }.toTypedArray(),
        )
        group("思政二类", 2.0,
            DemoCourse("党史", 2.0, "2"), DemoCourse("新中国史", 2.0, "2", 0.0),
            DemoCourse("改革开放史", 2.0, "2", 0.0), DemoCourse("社会主义发展史", 2.0, "2", 0.0),
        )
        group("综合类", 13.0,
            DemoCourse("国家安全教育", 1.0, "1"), DemoCourse("大学生心理健康教育", 2.0, "1"),
            DemoCourse("职业生涯与发展规划", 0.5, "1"), DemoCourse("大学语文", 2.0, "2"),
            DemoCourse("大学生劳动教育", 2.0, "3"), DemoCourse("体质健康教育", 1.0, "3,4"),
            DemoCourse("湾区财经概论", 2.0, "4"), DemoCourse("就业指导", 0.5, "5"),
            DemoCourse("创业基础", 2.0, "6"),
        )
        group("外语类", 10.0,
            DemoCourse("大学英语 II", 3.0, "1"), DemoCourse("大学英语 III", 3.0, "2"),
            DemoCourse("财经英语", 2.0, "3"), DemoCourse("职场英语", 2.0, "4"),
        )
        group("体育类", 8.0,
            DemoCourse("羽毛球 I", 2.0, "1"), DemoCourse("羽毛球 II", 2.0, "2"),
            DemoCourse("游泳 I", 2.0, "5"), DemoCourse("游泳 II", 2.0, "6"),
        )
        group("文学与艺术", 2.0, DemoCourse("音乐鉴赏", 2.0, "4"), attribute = "选修")
        group("通识选修", 8.0,
            DemoCourse("科学史", 2.0, "1,2"), DemoCourse("创新思维", 2.0, "3,4"),
            DemoCourse("演讲与表达", 2.0, "5"), DemoCourse("法律与生活", 2.0, "6", 0.0),
            DemoCourse("湾区文化", 2.0, "6", 0.0), attribute = "选修",
        )
        finish("通识课", 61.0)
    }

    group("数学课", if (primary) 17.0 else 13.0,
        DemoCourse("高等数学 I", 6.0, "1"), DemoCourse("高等数学 II", 4.0, "2"),
        DemoCourse("线性代数 a", 3.0, "3"),
    )
    if (primary) group("数学课", 17.0, DemoCourse("概率论与数理统计 b", 4.0, "4"))
    group("基础课", if (primary) 23.0 else 17.0,
        DemoCourse("程序设计基础", 3.0, "1"), DemoCourse("数据结构", 4.0, "3"),
        DemoCourse("计算机组成原理", 4.0, "3"), DemoCourse("操作系统", 3.0, "4"),
        DemoCourse("计算机网络", 3.0, "5"),
    )
    if (primary) group("基础课", 23.0, DemoCourse("大学物理", 3.0, "2"), DemoCourse("数据库原理", 3.0, "4"))
    finish("学科基础课", if (primary) 40.0 else 30.0)
    group("专业基础", if (primary) 28.0 else 15.0,
        DemoCourse("计算机科学导论", 1.0, "1"), DemoCourse("数字逻辑与系统设计", 3.0, "2"),
        DemoCourse("面向对象程序设计", 4.0, "2"), DemoCourse("离散数学", 4.0, "3"),
        DemoCourse("编译原理", 3.0, "4", 0.0),
    )
    if (primary) {
        group("专业基础", 28.0,
            DemoCourse("算法分析与设计", 3.0, "5"), DemoCourse("Linux 应用开发", 2.0, "5"),
            DemoCourse("软件工程", 3.0, "5"), DemoCourse("AI 处理器架构与编程", 2.0, "6"),
            DemoCourse("人工智能基础", 3.0, "6"),
        )
        group("综合运用", 23.0,
            DemoCourse("思想政治综合实践", 2.0, "2"), DemoCourse("编程拓展课程设计", 2.0, "3"),
            DemoCourse("湾区经济与社会实践调查 I", 1.0, "4"), DemoCourse("数据结构课程设计", 2.0, "4"),
            DemoCourse("综合课程设计 I", 2.0, "5"), DemoCourse("综合课程设计 II", 2.0, "6"),
            DemoCourse("湾区经济与社会实践调查 II", 1.0, "6"), DemoCourse("智能系统课程设计", 2.0, "6"),
            DemoCourse("毕业实习", 4.0, "7", 0.0), DemoCourse("毕业设计", 5.0, "8", 0.0),
        )
        group("专业任选", 8.0,
            DemoCourse("大数据分析与挖掘", 2.0, "5"), DemoCourse("网络规划与管理", 2.0, "5"),
            DemoCourse("移动应用开发", 3.0, "6"), DemoCourse("软件项目管理", 2.0, "6", 0.0),
            DemoCourse("计算机前沿技术专题", 1.0, "7", 0.0), attribute = "选修",
        )
    }
    finish("专业课", if (primary) 59.0 else 15.0)
    return AcademicProgress(owner, primary, modules)
}

private data class DemoCourse(
    val name: String,
    val credits: Double,
    val terms: String,
    val earned: Double? = credits,
)
