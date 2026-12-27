package com.chow.pomegranate.ui.screen.contact

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.chow.pomegranate.*
import com.chow.pomegranate.service.foundation.Campus
import org.jetbrains.compose.resources.stringResource

internal enum class ContactType { Phone, Email, Website, WeChat, QQ, Location }

internal data class ContactMethod(
    val type: ContactType,
    val value: String,
    val label: String? = null,
) {
    val uri: String?
        get() = when (type) {
            ContactType.Phone -> "tel:${value.replace("-", "")}"
            ContactType.Email -> "mailto:$value"
            ContactType.Website -> value
            ContactType.WeChat, ContactType.QQ, ContactType.Location -> null
        }
}

internal enum class EmergencyLine { Medical, Security }

internal data class CampusContact(
    val id: String,
    val name: String,
    val icon: ImageVector,
    val methods: List<ContactMethod>,
    val hours: String? = null,
    val emergency: EmergencyLine? = null,
)

internal data class ContactGroup(
    val title: String,
    val contacts: List<CampusContact>,
)

private fun String.searchKey() = filterNot { it.isWhitespace() || it == '-' }.lowercase()

private fun ContactMethod.matches(key: String) =
    key in value.searchKey() || key in label.orEmpty().searchKey()

/** 结果摘要与详情页的默认渠道使用同一次匹配规则。 */
internal fun CampusContact.matchingMethod(query: String): ContactMethod? {
    val key = query.searchKey()
    return if (key.isEmpty()) null else methods.firstOrNull { it.matches(key) }
}

internal fun List<ContactGroup>.searchContacts(query: String): List<ContactGroup> {
    val key = query.searchKey()
    if (key.isEmpty()) return this
    return mapNotNull { group ->
        if (key in group.title.searchKey()) return@mapNotNull group
        val matches = group.contacts.filter { contact ->
            key in contact.name.searchKey() || contact.methods.any { it.matches(key) }
        }
        if (matches.isEmpty()) null else group.copy(contacts = matches)
    }
}

/** 第一页是全部服务，后续各页顺序与分类标签一致。 */
internal fun List<ContactGroup>.contactsForPage(page: Int, query: String): List<CampusContact> {
    val groups = if (page == 0) this else listOf(this[page - 1])
    return groups.searchContacts(query).flatMap { it.contacts }
}

private fun phone(value: String, label: String? = null) = ContactMethod(ContactType.Phone, value, label)

/**
 * 紧急求助保留原版校内抄录的号码。公众号使用微信可搜索的原名。
 * 公开来源和冲突记录见 docs/campus-contacts.md。更新时优先核对部门的业务页。
 */
@Composable
internal fun campusDirectory(campus: Campus): List<ContactGroup> {
    val canton = campus == Campus.Canton
    val weChat = stringResource(Res.string.contact_wechat_account)
    val emergency = buildList {
        // https://mzb.gdufe.edu.cn/main.htm
        // https://kjxy.gdufe.edu.cn/2026/0429/c4611a238387/page.htm
        add(
            CampusContact(
                "clinic-emergency", stringResource(Res.string.outpatient_department), Icons.Rounded.LocalHospital,
                listOf(phone(if (canton) "13112234297" else "18566890063")),
                emergency = EmergencyLine.Medical,
            )
        )
        // https://bw.gdufe.edu.cn/12022/list.htm
        add(
            CampusContact(
                "security", stringResource(Res.string.campus_alarm), Icons.Rounded.LocalPolice,
                listOf(phone(if (canton) "020-84096060" else "0757-87828110")),
                emergency = EmergencyLine.Security,
            )
        )
        if (canton) {
            // 广州校区现场抄录，沿用原版 EmergencyContact.Canton 的号码和工作时间。
            add(
                CampusContact(
                    "campus-police", stringResource(Res.string.campus_police_station), Icons.Rounded.LocalPolice,
                    listOf(phone("020-84096110")), hours = "08:30–17:30",
                    emergency = EmergencyLine.Security,
                )
            )
            // https://www.haizhu.gov.cn/gzhzgz/gkmlpt/content/10/10067/mpost_10067629.html
            add(
                CampusContact(
                    "guanzhou", stringResource(Res.string.guanzhou_police_station), Icons.Rounded.LocalPolice,
                    listOf(phone("020-84092782")),
                    emergency = EmergencyLine.Security,
                )
            )
        }
    }
    // https://xxb.gdufe.edu.cn/11507/list.htm
    // https://xxb.gdufe.edu.cn/2018/0202/c11504a195546/page.htm
    // https://rlzy.gdufe.edu.cn/2025/1018/c7285a228962/page.htm
    val life = buildList {
        add(
            CampusContact(
                "network", stringResource(Res.string.contact_network), Icons.Rounded.Wifi,
                listOf(
                    phone(if (canton) "020-84096450" else "0757-87828200"),
                    ContactMethod(ContactType.WeChat, "广东财经大学校园网", weChat),
                    ContactMethod(
                        ContactType.Location,
                        stringResource(if (canton) Res.string.contact_network_gz else Res.string.contact_network_fs),
                    ),
                ),
                hours = stringResource(if (canton) Res.string.contact_hours_gz else Res.string.contact_hours_fs),
            )
        )
        add(
            CampusContact(
                "card", stringResource(Res.string.contact_card), Icons.Rounded.CreditCard,
                if (canton) listOf(phone("020-84096239"), phone("020-84096230")) else listOf(phone("0757-87828325")),
            )
        )
        add(
            CampusContact(
                "it", stringResource(Res.string.contact_it), Icons.Rounded.Dns,
                listOf(
                    phone("020-84096911", stringResource(Res.string.contact_vpn)),
                    phone("020-84096255", stringResource(Res.string.contact_portal)),
                ),
            )
        )
        // https://hqc.gdufe.edu.cn/
        // https://ss.gdufe.edu.cn/2024/1213/c4776a214439/page.htm
        if (canton) {
            add(
                CampusContact(
                    "housing", stringResource(Res.string.contact_repairs), Icons.Rounded.Apartment,
                    listOf(
                        phone("020-84096382", stringResource(Res.string.contact_property)),
                        phone("020-84096731", stringResource(Res.string.contact_dorm)),
                    ),
                )
            )
            add(
                CampusContact(
                    "dining", stringResource(Res.string.contact_dining), Icons.Rounded.Restaurant,
                    listOf(
                        phone("020-84096778"),
                        phone("020-84096010", stringResource(Res.string.contact_dining_supervision)),
                    ),
                )
            )
        } else {
            add(
                CampusContact(
                    "maintenance", stringResource(Res.string.contact_logistics), Icons.Rounded.Build,
                    listOf(
                        phone("0757-87828965", stringResource(Res.string.contact_repairs_help)),
                        ContactMethod(ContactType.WeChat, "广东财经大学佛山校区", weChat),
                    ),
                )
            )
        }
        // https://hqc.gdufe.edu.cn/2026/1216/c295a246869/page.htm
        add(
            CampusContact(
                "shuttle", stringResource(Res.string.contact_shuttle), Icons.Rounded.DirectionsBus,
                listOf(phone("020-84096968", stringResource(Res.string.contact_lost))),
            )
        )
    }
    val academics = listOf(
        // https://lib.gdufe.edu.cn/xmtfw/list.htm
        CampusContact(
            "library", stringResource(Res.string.library), Icons.Rounded.LocalLibrary,
            listOf(
                phone("020-84096918", stringResource(Res.string.contact_loans)),
                phone("020-84096780", stringResource(Res.string.contact_resources)),
                phone("020-84096916", stringResource(Res.string.contact_tech)),
                phone("020-84096193", stringResource(Res.string.contact_faculty)),
                ContactMethod(ContactType.WeChat, "广东财经大学图书馆服务号", weChat),
            ),
        ),
        // https://jwc.gdufe.edu.cn/4141/list.htm
        // https://jwc.gdufe.edu.cn/2026/1216/c4133a246900/page.htm
        CampusContact(
            "courses", stringResource(Res.string.contact_courses), Icons.Rounded.School,
            listOf(
                phone(if (canton) "020-84096839" else "0757-87828203", stringResource(Res.string.contact_course_duty)),
            ),
        ),
        // https://jwc.gdufe.edu.cn/4142/list.htm
        CampusContact(
            "records", stringResource(Res.string.contact_records), Icons.Rounded.Badge,
            listOf(phone("020-84096837")),
        ),
    )
    val students = buildList {
        // https://cw.gdufe.edu.cn/2026/1204/c568a246326/page.htm
        // https://jwc.gdufe.edu.cn/2026/1216/c4133a246900/page.htm
        val qq = stringResource(Res.string.contact_qq_group)
        add(
            CampusContact(
                "fees", stringResource(Res.string.contact_fees), Icons.Rounded.Payments,
                listOf(
                    phone("020-84096865"),
                    ContactMethod(ContactType.QQ, "603131828", qq),
                    ContactMethod(ContactType.QQ, "460380551", qq),
                    ContactMethod(
                        ContactType.WeChat, "广东财经大学财务部", stringResource(Res.string.contact_payment_mobile),
                    ),
                    ContactMethod(
                        ContactType.Website, "https://cwsfxt.gdufe.edu.cn", stringResource(Res.string.contact_payment_site),
                    ),
                ),
            )
        )
        // https://xgb.gdufe.edu.cn/2026/0304/c8331a233629/page.htm
        add(
            CampusContact(
                "aid", stringResource(Res.string.contact_aid), Icons.Rounded.VolunteerActivism,
                listOf(
                    phone("020-84096418", stringResource(Res.string.contact_aid_review)),
                    ContactMethod(ContactType.Email, "gczx@gdufe.edu.cn"),
                ),
            )
        )
        // https://www.gdufe.edu.cn/ （页脚总机）
        add(
            CampusContact(
                "switchboard", stringResource(Res.string.contact_switchboard), Icons.Rounded.Call,
                listOf(phone("020-84096114")),
            )
        )
        // https://bw.gdufe.edu.cn/12022/list.htm
        add(
            CampusContact(
                "registration", stringResource(Res.string.contact_registration), Icons.Rounded.Home,
                listOf(phone("020-84096869")),
            )
        )
    }
    val health = listOf(
        // https://mzb.gdufe.edu.cn/main.htm
        CampusContact(
            "clinic", stringResource(Res.string.contact_clinic), Icons.Rounded.MedicalServices,
            if (canton) listOf(phone("020-84096721"), phone("020-84096874")) else listOf(phone("0757-87828210")),
        ),
        // https://yjsc.gdufe.edu.cn/2026/0427/c7798a238212/page.htm
        // https://kjxy.gdufe.edu.cn/2026/0429/c4611a238387/page.htm
        CampusContact(
            "counselling", stringResource(Res.string.contact_counselling), Icons.Rounded.Psychology,
            listOf(ContactMethod(ContactType.QQ, "755794407", stringResource(Res.string.contact_booking))),
        ),
    )
    val feedback = buildList {
        // https://jwc.gdufe.edu.cn/main.htm
        // https://xgb.gdufe.edu.cn/
        // https://www.gdufe.edu.cn/gejdwfzryx/list.htm
        // https://mzb.gdufe.edu.cn/main.htm
        add(
            CampusContact(
                "mailboxes", stringResource(Res.string.contact_feedback_mail), Icons.Rounded.Email,
                listOf(
                    ContactMethod(ContactType.Email, "jwccz@gdufe.edu.cn", stringResource(Res.string.contact_academics)),
                    ContactMethod(ContactType.Email, "xgbbz@gdufe.edu.cn", stringResource(Res.string.contact_affairs)),
                    ContactMethod(ContactType.Email, "mzb@gdufe.edu.cn", stringResource(Res.string.contact_clinic_feedback)),
                ),
            )
        )
        // https://hqc.gdufe.edu.cn/
        if (canton) {
            add(
                CampusContact(
                    "complaints", stringResource(Res.string.contact_complaints), Icons.Rounded.SupportAgent,
                    listOf(phone("020-84096146")),
                )
            )
        }
    }
    return listOf(
        ContactGroup(stringResource(Res.string.contact_urgent), emergency),
        ContactGroup(stringResource(Res.string.contact_life), life),
        ContactGroup(stringResource(Res.string.contact_study), academics),
        ContactGroup(stringResource(Res.string.contact_student), students),
        ContactGroup(stringResource(Res.string.contact_health), health),
        ContactGroup(stringResource(Res.string.contact_feedback), feedback),
    )
}
