package com.chow.pomegranate.ui.screen.contact

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.tool.clipboard.readPlainText
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.theme.DEFAULT_PRIMARY_COLOR
import com.materialkolor.DynamicMaterialExpressiveTheme
import com.materialkolor.rememberDynamicMaterialThemeState
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CampusDirectoryTest {
    @Test
    fun bothCampusesKeepEmergencyPriorityAndSearchableLocalServices() {
        for (language in AppLanguage.entries) {
            ImageComposeScene(320, 600) {
                ProvideAppLanguage(language) {
                    for (campus in Campus.entries) {
                        val groups = campusDirectory(campus)
                        val canton = campus == Campus.Canton
                        assertTrue(groups.first().contacts.all { it.emergency != null })
                        assertEquals(
                            if (canton) listOf("tel:13112234297", "tel:02084096060", "tel:02084096110", "tel:02084092782")
                            else listOf("tel:18566890063", "tel:075787828110"),
                            groups.first().contacts.map { it.methods.single().uri },
                        )
                        val police = groups.contactsForPage(1, "020 8409-6110")
                        assertEquals(if (canton) "08:30–17:30" else null, police.singleOrNull()?.hours)
                        assertEquals(if (canton) 1 else 0, groups.contactsForPage(0, "84092782").size)
                        val contacts = groups.flatMap { it.contacts }
                        assertEquals(contacts.size, contacts.map { it.id }.distinct().size)
                        assertEquals(contacts, groups.contactsForPage(0, ""))
                        groups.forEachIndexed { index, group ->
                            assertEquals(group.contacts, groups.contactsForPage(index + 1, ""))
                        }
                        assertEquals("it", groups.contactsForPage(0, "vpn").single().id)
                        assertTrue(groups.contactsForPage(1, "vpn").isEmpty())
                        val methods = contacts.flatMap { it.methods }
                        assertTrue(methods.filter { it.type == ContactType.Phone }.all {
                            it.value.matches(Regex("1[0-9]{10}|(020|0757)-[0-9]{8}"))
                        })
                        val copyOnly = setOf(ContactType.QQ, ContactType.WeChat, ContactType.Location)
                        assertTrue(methods.filter { it.type in copyOnly }.all { it.uri == null })
                        assertTrue(methods.filter { it.type == ContactType.Email }.all { it.uri == "mailto:${it.value}" })
                        assertTrue(methods.filter { it.type == ContactType.Website }.all { it.uri == it.value })
                        assertEquals("mailboxes", groups.searchContacts("MZB@").single().contacts.single().id)
                        assertEquals("it", groups.searchContacts("vpn").single().contacts.single().id)
                        val network = when (language) {
                            AppLanguage.SimplifiedChinese -> "校园网报修"
                            AppLanguage.TraditionalChinese -> "校園網路報修"
                            AppLanguage.English -> "Network support"
                        }
                        assertEquals("network", groups.searchContacts(network).single().contacts.single().id)
                        assertEquals(canton, groups.searchContacts("020 8409-6450").isNotEmpty())
                        assertEquals(!canton, groups.searchContacts("075787828200").isNotEmpty())
                        assertEquals("mzb@gdufe.edu.cn", contacts.single { it.id == "mailboxes" }.matchingMethod("MZB@")?.value)
                        assertEquals("020-84096911", contacts.single { it.id == "it" }.matchingMethod("vpn")?.value)
                        assertEquals("020-84096780", contacts.single { it.id == "library" }.matchingMethod("8409 6780")?.value)
                        assertEquals(groups, groups.searchContacts(" "))
                        assertTrue(groups.searchContacts("00000000").isEmpty())
                    }
                }
            }.use { it.render().close() }
        }
    }

    @Test
    fun tuitionChannelsAndCampusSpecificPhoneNumbersFollowPublishedNotices() {
        for (language in AppLanguage.entries) {
            ImageComposeScene(360, 420) {
                ProvideAppLanguage(language) {
                    for (campus in Campus.entries) {
                        val canton = campus == Campus.Canton
                        val contacts = campusDirectory(campus).flatMap { it.contacts }.associateBy { it.id }
                        fun values(id: String, type: ContactType) =
                            contacts.getValue(id).methods.filter { it.type == type }.map { it.value }

                        assertEquals(listOf("603131828", "460380551"), values("fees", ContactType.QQ))
                        assertEquals(listOf("020-84096865"), values("fees", ContactType.Phone))
                        assertEquals(listOf("广东财经大学财务部"), values("fees", ContactType.WeChat))
                        assertEquals(listOf("https://cwsfxt.gdufe.edu.cn"), values("fees", ContactType.Website))
                        assertEquals(
                            listOf(if (canton) "020-84096839" else "0757-87828203"),
                            values("courses", ContactType.Phone),
                        )
                        assertEquals(
                            if (canton) listOf("020-84096239", "020-84096230") else listOf("0757-87828325"),
                            values("card", ContactType.Phone),
                        )
                        assertEquals(
                            if (canton) listOf("020-84096721", "020-84096874") else listOf("0757-87828210"),
                            values("clinic", ContactType.Phone),
                        )
                        assertTrue(values("network", ContactType.Location).single().endsWith(if (canton) "602" else "111"))
                        assertEquals(canton, "complaints" in contacts)
                        assertEquals(!canton, "maintenance" in contacts)
                    }
                }
            }.use { it.render().close() }
        }
    }

    @Test
    fun phoneCardsStayCompactAtDefaultFontSize() {
        val actions = ContactActions(open = {}, copy = {})
        for (language in AppLanguage.entries) {
            var emergencyHeight = 0
            var networkHeight = 0
            ImageComposeScene(358, 480) {
                ProvideAppLanguage(language) {
                    val directory = campusDirectory(Campus.Canton)
                    val network = directory.flatMap { it.contacts }.single { it.id == "network" }
                    MaterialTheme {
                        Column {
                            Column(Modifier.onSizeChanged { emergencyHeight = it.height }) {
                                EmergencyRows(directory.first().contacts, actions)
                            }
                            Column(Modifier.onSizeChanged { networkHeight = it.height }) {
                                ServiceRow(network, "") {}
                            }
                        }
                    }
                }
            }.use { it.render().close() }
            assertTrue(emergencyHeight in 104..184, "$language two emergency rows: $emergencyHeight")
            assertTrue(networkHeight in 48..68, "$language network card: $networkHeight")
        }
    }

    @Test
    fun lastContactClearsTheNavigationBarByOneStandardMargin() {
        val actions = ContactActions(open = {}, copy = {})
        for (inset in listOf(0, 24, 48)) {
            val grid = LazyGridState()
            ImageComposeScene(390, 650) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        val contacts = campusDirectory(Campus.Canton).contactsForPage(0, "")
                        ContactGrid(contacts, "", grid, inset.dp, actions) {}
                    }
                }
            }.use { scene ->
                scene.render(0).close()
                runBlocking { grid.scroll { scrollBy(10000f) } }
                scene.render(500_000_000L).close()
                val layout = grid.layoutInfo
                val last = layout.visibleItemsInfo.last()
                assertEquals(layout.totalItemsCount - 1, last.index)
                assertEquals(650, layout.viewportSize.height)
                assertEquals(16 + inset, layout.viewportEndOffset - last.offset.y - last.size.height)
            }
        }
    }

    @Test
    fun clickingEmergencyCardCopiesOnceAndDialButtonOnlyOpens() {
        for (type in listOf(PointerType.Touch, PointerType.Mouse)) {
            val copies = mutableListOf<String>()
            val opened = mutableListOf<String>()
            val actions = ContactActions(open = { opened.add(it.value) }, copy = { copies.add(it) })
            ImageComposeScene(360, 180) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme { EmergencyCard(campusDirectory(Campus.Foshan).first().contacts.first(), actions) }
                }
            }.use { scene ->
                scene.render().close()
                fun click(x: Float, y: Float) {
                    val button = if (type == PointerType.Mouse) PointerButton.Primary else null
                    val point = Offset(x, y)
                    scene.sendPointerEvent(PointerEventType.Press, point, type = type, button = button)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = type, button = button)
                    scene.render().close()
                }
                click(280f, 34f)
                click(55f, 60f)
                assertEquals(listOf("18566890063", "18566890063"), copies, type.toString())
                assertTrue(opened.isEmpty())
                click(330f, 24f)
                assertEquals(listOf("18566890063"), opened)
                assertEquals(2, copies.size)
            }
        }
    }

    @Test
    fun draggingPhoneTextSelectsWithoutTriggeringCardActions() {
        checkPhoneSelection(emergency = true, number = "18566890063", start = Offset(24f, 60f))
        checkPhoneSelection(emergency = false, number = "020-84096450", start = Offset(40f, 158f))
    }

    @OptIn(InternalComposeUiApi::class)
    private fun checkPhoneSelection(emergency: Boolean, number: String, start: Offset) {
        val clipboard = object : Clipboard {
            private var value: ClipEntry? = null
            override suspend fun getClipEntry() = value
            override suspend fun setClipEntry(clipEntry: ClipEntry?) { value = clipEntry }
        }
        val actions = ContactActions(open = { error("Unexpected launch") }, copy = { error("Unexpected copy") })
        ImageComposeScene(360, 360) {
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        if (emergency) EmergencyCard(campusDirectory(Campus.Foshan).first().contacts.first(), actions)
                        else ContactDetails(campusDirectory(Campus.Canton)[1].contacts.first(), actions) {}
                    }
                }
            }
        }.use { scene ->
            scene.render().close()
            scene.sendPointerEvent(PointerEventType.Move, start)
            scene.sendPointerEvent(PointerEventType.Press, start, button = PointerButton.Primary)
            scene.render().close()
            scene.sendPointerEvent(PointerEventType.Move, start + Offset(8f, 0f))
            scene.render().close()
            scene.sendPointerEvent(PointerEventType.Move, start + Offset(88f, 0f))
            scene.sendPointerEvent(PointerEventType.Release, start + Offset(88f, 0f), button = PointerButton.Primary)
            scene.render().close()
            val mac = System.getProperty("os.name").startsWith("Mac")
            val modifierKey = if (mac) Key.MetaLeft else Key.CtrlLeft
            scene.sendKeyEvent(KeyEvent(modifierKey, KeyEventType.KeyDown))
            val copied = scene.sendKeyEvent(KeyEvent(Key.C, KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(Key.C, KeyEventType.KeyUp))
            scene.sendKeyEvent(KeyEvent(modifierKey, KeyEventType.KeyUp))
            assertTrue(copied)
            scene.render().close()
            val selected = runBlocking { clipboard.readPlainText() }.orEmpty()
            assertTrue(selected.isNotEmpty() && selected != number && selected in number, "Selection: $selected")
        }
    }

    @Test
    fun phoneRowsCopyTheirOwnNumberOnceAndKeepDialingSeparate() {
        for (type in listOf(PointerType.Touch, PointerType.Mouse)) {
            val copies = mutableListOf<String>()
            val opened = mutableListOf<String>()
            val actions = ContactActions(open = { opened.add(it.value) }, copy = { copies.add(it) })
            ImageComposeScene(360, 360) {
                ProvideAppLanguage(AppLanguage.English) {
                    val service = campusDirectory(Campus.Canton).contactsForPage(0, "vpn").single()
                    MaterialTheme { ContactDetails(service, actions) {} }
                }
            }.use { scene ->
                scene.render().close()
                fun click(x: Float, y: Float) {
                    val point = Offset(x, y)
                    val button = if (type == PointerType.Mouse) PointerButton.Primary else null
                    scene.sendPointerEvent(PointerEventType.Press, point, type = type, button = button)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = type, button = button)
                    scene.render().close()
                }
                click(64f, 100f) // 第一行号码
                click(210f, 95f) // 第一行空白
                click(64f, 163f) // 第二行号码
                click(266f, 153f) // 第二行复制按钮
                assertTrue(opened.isEmpty())
                click(314f, 153f) // 第二行拨号按钮
                assertEquals(listOf("020-84096255"), opened)
                assertEquals(listOf("020-84096911", "020-84096911", "020-84096255", "020-84096255"), copies)
            }
        }
    }

    @Test
    fun onlyThePhoneIconOpensTheDialer() {
        for (emergency in listOf(true, false)) {
            val opened = mutableListOf<String>()
            val actions = ContactActions(open = { opened.add(it.value) }, copy = {})
            ImageComposeScene(360, 400) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    val directory = campusDirectory(Campus.Canton)
                    MaterialTheme {
                        if (emergency) EmergencyCard(directory.first().contacts.first(), actions)
                        else ContactDetails(directory[1].contacts.first(), actions) {}
                    }
                }
            }.use { scene ->
                fun tap(x: Float, y: Float) {
                    val point = Offset(x, y)
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                    scene.render().close()
                }
                scene.render().close()
                val y = if (emergency) 24f else 158f
                tap(65f, 24f)
                tap(60f, if (emergency) 58f else y)
                tap(210f, y)
                tap(280f, y)
                assertTrue(opened.isEmpty())
                tap(330f, y)
                assertEquals(listOf(if (emergency) "13112234297" else "020-84096450"), opened)
            }
        }
    }

    @Test
    fun matchingQqNumberOpensOnlyTheQqChannelAndTabsSwitchToPhone() {
        val copies = mutableListOf<String>()
        val actions = ContactActions(open = { error("Unexpected launch") }, copy = { copies.add(it) })
        ImageComposeScene(360, 400) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                val fees = campusDirectory(Campus.Canton).contactsForPage(0, "603131828").single()
                MaterialTheme { ContactDetails(fees, actions, query = "603131828") {} }
            }
        }.use { scene ->
            fun tap(x: Float, y: Float) {
                val point = Offset(x, y)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                scene.render().close()
            }
            scene.render().close()
            tap(80f, 162f)
            tap(80f, 221f)
            assertEquals(listOf("603131828", "460380551"), copies)
            tap(60f, 80f)
            tap(280f, 136f)
            assertEquals("020-84096865", copies.last())
        }
    }

    @Test
    fun tappingServiceNameOpensDetails() {
        val selected = mutableListOf<String>()
        ImageComposeScene(360, 360) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                val network = campusDirectory(Campus.Canton)[1].contacts.first()
                MaterialTheme { ServiceRow(network, "") { selected.add(network.id) } }
            }
        }.use { scene ->
            scene.render().close()
            val point = Offset(95f, 26f)
            scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
            assertEquals(listOf("network"), selected)
        }
    }

    @Test
    fun narrowDetailsRenderForEveryChannel() {
        val actions = ContactActions(open = { error("Unexpected launch") }, copy = { error("Unexpected copy") })
        for (language in AppLanguage.entries) {
            for (id in listOf("network", "fees", "mailboxes")) {
                ImageComposeScene(320, 460, density = Density(1f, 2f)) {
                    ProvideAppLanguage(language) {
                        val contacts = campusDirectory(Campus.Canton).flatMap { it.contacts }
                        MaterialTheme { ContactDetails(contacts.single { it.id == id }, actions) {} }
                    }
                }.use { it.render().close() }
            }
        }
    }

    @Test
    fun selectingCampusLifeAndReturningToAllRestoresTheList() {
        ImageComposeScene(390, 860) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
                    MaterialTheme { ContactContent(Campus.Canton) }
                }
            }
        }.use { scene ->
            fun render() = scene.render().use { image -> checkNotNull(image.encodeToData()).use { it.bytes } }
            fun tapChip(x: Float) {
                val point = Offset(x, 136f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                scene.render().close()
            }
            val all = render()
            tapChip(220f)
            val life = render()
            assertFalse(all.contentEquals(life))
            tapChip(45f)
            assertFalse(life.contentEquals(render()))
        }
    }

    @Test
    fun campusTabsAndAnimatedSearchKeepTheTitleAndRestoreTheSelectedCategory() {
        ImageComposeScene(390, 860) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
                    MaterialTheme { ContactContent(Campus.Canton) }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frame(ms: Long = 16): BufferedImage {
                time += ms
                return scene.render(time * 1_000_000L).use { image ->
                    checkNotNull(image.encodeToData()).use {
                        ImageIO.read(it.bytes.inputStream())
                    }
                }
            }
            fun tap(x: Float, y: Float) {
                val point = Offset(x, y)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                frame()
                frame()
            }
            fun BufferedImage.region(y: Int, height: Int) =
                getRGB(0, y, 310, height, null, 0, 310)

            frame()
            val canton = frame(800)
            tap(290f, 88f)
            val foshan = frame(800)
            assertFalse(canton.region(180, 60).contentEquals(foshan.region(180, 60)))
            tap(220f, 136f)
            val life = frame(800)
            tap(360f, 32f)
            val entering = frame(40)
            frame(800)
            val open = frame()
            assertTrue(life.region(0, 108).contentEquals(open.region(0, 108)))
            assertFalse(entering.region(116, 110).contentEquals(open.region(116, 110)))
            tap(360f, 32f)
            val leaving = frame(40)
            frame(800)
            val closed = frame()
            assertFalse(leaving.region(116, 110).contentEquals(closed.region(116, 110)))
            assertTrue(life.region(160, 550).contentEquals(closed.region(160, 550)))
        }
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Test
    fun directoryRendersInAllLanguagesOnNarrowLandscapeAndWideScreens() {
        val sizes = listOf(
            Triple(320, 700, 1.5f),
            Triple(320, 900, 2f),
            Triple(390, 860, 1f),
            Triple(740, 350, 1f),
            Triple(1024, 960, 1f),
        )
        for (language in AppLanguage.entries) {
            for ((width, height, scale) in sizes) {
                fun render(campus: Campus) = ImageComposeScene(width, height, density = Density(1f, scale)) {
                    ProvideAppLanguage(language) {
                        CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
                            DynamicMaterialExpressiveTheme(
                                state = rememberDynamicMaterialThemeState(
                                    primary = DEFAULT_PRIMARY_COLOR,
                                    isDark = scale == 1.5f,
                                ),
                            ) {
                                ContactContent(campus)
                            }
                        }
                    }
                }.use { scene ->
                    scene.render().use { image ->
                        checkNotNull(image.encodeToData()).use { it.bytes }
                    }
                }
                assertFalse(render(Campus.Canton).contentEquals(render(Campus.Foshan)))
            }
        }
    }
}
