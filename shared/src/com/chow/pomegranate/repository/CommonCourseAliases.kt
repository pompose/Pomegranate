package com.chow.pomegranate.repository

/** 广财培养方案和教务处通知用于核对正式课名，不把课程简称当作教务系统的课名。 */
internal val commonCourseAliases = buildList {
    val politics = "https://law.gdufe.edu.cn/2026/0402/c8287a236910/page.htm"
    val previous = "https://wy.gdufe.edu.cn/2020/0707/c1408a120331/pagem.htm"
    val math = "https://jwc.gdufe.edu.cn/2025/1125/c4133a230839/page.htm"

    fun alias(id: String, source: String, short: String, url: String) {
        add(
            ClassroomReplacementRule(
                "builtin-course-$id",
                source,
                short,
                sourceUrl = url,
                target = NameReplacementTarget.Course
            )
        )
    }
    alias("maogai", "毛泽东思想和中国特色社会主义理论体系概论", "毛概", politics)
    alias("mayuan-old", "马克思主义基本原理概论", "马原", previous)
    alias("mayuan", "马克思主义基本原理", "马原", politics)
    alias("shigang", "中国近现代史纲要", "近现代史", politics)
    alias("sixiu", "思想道德修养与法律基础", "思修", previous)
    alias("xingce", "形势与政策", "形策", politics)
    alias("defa", "思想道德与法治", "德法", politics)
    alias(
        "xigai",
        "习近平新时代中国特色社会主义思想概论",
        "习概",
        "https://sxzz.gdufe.edu.cn/2025/1116/c4931a230348/page.htm"
    )
    alias("gaoshu", "高等数学", "高数", math)
    alias("xiandai", "线性代数", "线代", math)
    alias("gaitong", "概率论与数理统计", "概统", math)
}
