package com.chow.pomegranate.ui.screen.settings

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigation3.scene.SinglePaneSceneStrategy
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.update.AppRelease
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class VersionTimelineTest {
    @Test
    fun narrowDetailsOverlayTheListAndWideWindowsUseListDetail() {
        val scope = SceneStrategyScope<NavKey>()
        val routes = listOf(SettingsRoute, VersionHistoryRoute, VersionDetailsRoute("v1.4.0"))
        val entries = routes.map(entryProvider<NavKey> { settingsEntry(null) })
        with(BottomSheetSceneStrategy<NavKey>()) {
            val sheet = assertIs<OverlayScene<NavKey>>(scope.calculateScene(entries))
            assertEquals(entries.dropLast(1), sheet.overlaidEntries)
            assertEquals(sheet.previousEntries, sheet.overlaidEntries)
            assertEquals(true, sheet.entries.single().metadata[BottomSheetSceneStrategy.ScrollBottomInset])
        }
        val wideScene = with(SinglePaneSceneStrategy<NavKey>()) { scope.calculateScene(entries) }
        val wide = object : SceneStrategy<NavKey> {
            override fun SceneStrategyScope<NavKey>.calculateScene(entries: List<NavEntry<NavKey>>) = wideScene
        }
        with(BottomSheetSceneStrategy(wide)) {
            assertSame(wideScene, scope.calculateScene(entries))
        }
    }

    @Test
    fun releaseSectionsKeepTheSummaryVisibleAndCommitLinksInTheDisclosure() {
        val commits = (1..120).joinToString("\n") { "- Commit [$it](https://github.com/pompose/Pomegranate/commit/$it)" }
        val notes = "## 更新内容\r\n\r\n<details>\n<summary>原始提交记录</summary>\n\n$commits\n</details>\n\n## 下载说明"
        assertEquals(
            listOf(ReleaseSection(null, "## 更新内容"), ReleaseSection("原始提交记录", commits), ReleaseSection(null, "## 下载说明")),
            releaseSections(notes),
        )
        val unfinished = "<details>\n<summary>原始提交记录</summary>\n$commits"
        assertEquals(listOf(ReleaseSection(null, unfinished)), releaseSections(unfinished))
    }

    @Test
    fun appCardChecksForUpdatesFromTheLogoLabelAndTrailingEdge() {
        val status = mutableStateOf<String?>(null)
        var clicks = 0
        ImageComposeScene(380, 125) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme { AppInfo(status.value) { clicks++ } }
            }
        }.use { scene ->
            for ((index, label) in listOf(null, "有新版本", "继续下载").withIndex()) {
                status.value = label
                scene.render(index * 160_000_000L).close()
                for (point in listOf(Offset(30f, 32f), Offset(143f, 44f), Offset(357f, 30f))) {
                    for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                        scene.sendPointerEvent(type, point, type = PointerType.Touch)
                    }
                }
                assertEquals((index + 1) * 3, clicks)
            }
        }
    }

    @Test
    fun onlyTheUpdateButtonStartsTheDownload() {
        val releases = listOf("v2.0.0", "v1.3.0").map { tag ->
            AppRelease(tag, "- Example", "2026-12-15T00:00:00Z", false)
        }
        for (selected in listOf(null, releases.last().tag)) {
            val list = LazyListState()
            val events = mutableListOf<String>()
            val update = VersionUpdateAction(releases.first().tag, "下载更新") { events.add("update") }
            ImageComposeScene(390, 700) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        VersionTimeline(releases, list, selected, update) {
                            events.add(it)
                        }
                    }
                }
            }.use { scene ->
                scene.render(0L).close()
                scene.render(160_000_000L).close()
                fun tap(x: Float, y: Float) {
                    for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                        scene.sendPointerEvent(type, Offset(x, y), type = PointerType.Touch)
                    }
                }
                val (latest, older) = list.layoutInfo.visibleItemsInfo
                val top = list.layoutInfo.beforeContentPadding
                tap(310f, top + latest.offset + latest.size - 44f)
                tap(334f, top + older.offset + 38f)
                tap(130f, top + latest.offset + 38f)
                assertEquals(listOf("update", releases.last().tag, releases.first().tag), events)
            }
        }
    }

    @Test
    fun switchingTheDetailPaneKeepsEveryRowInPlace() {
        val releases = listOf("v1.4.0", "v1.3.9").map { tag ->
            AppRelease(tag, "- Example", "2026-12-15T00:00:00Z", false)
        }
        val selected = mutableStateOf(releases.first().tag)
        val list = LazyListState()
        ImageComposeScene(324, 520) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    val update = VersionUpdateAction(releases.first().tag, "下载更新") {}
                    VersionTimeline(releases, list, selected.value, update) {}
                }
            }
        }.use { scene ->
            scene.render(0L).close()
            val positions = list.layoutInfo.visibleItemsInfo.map { it.offset to it.size }
            selected.value = releases.last().tag
            scene.render(16_000_000L).close()
            scene.render(320_000_000L).close()
            assertEquals(positions, list.layoutInfo.visibleItemsInfo.map { it.offset to it.size })
        }
    }

    @Test
    fun previewsKeepOriginalBulletTextWithoutPlatformPrefixes() {
        val notes = """
            ### 新增功能
            #### 桌面端
            - 新增 MCP 服务。
            ### 问题修复
            - 修复教学通知的图片缩放问题。
        """.trimIndent()
        assertEquals(listOf("新增 MCP 服务。", "修复教学通知的图片缩放问题。"), releaseHighlights(notes))
        assertEquals(
            listOf("修复闪退。", "Android 支持新功能。"),
            releaseHighlights("#### iOS\n- 修复闪退。\n#### Android\n- Android 支持新功能。"),
        )
    }

    @Test
    fun previewsOnlyShowUserFacingChanges() {
        val notes = """
            ## 更新内容
            ### 新增功能
            - **课程**支持[搜索](https://example.org/search)
            ### 问题修复
            * 修复 `GPA` 显示
            - 第三项
            [查看完整改动](https://example.org)
            <details>
            <summary>原始提交记录</summary>
            - commit
            </details>
        """.trimIndent()
        assertEquals(listOf("课程支持搜索", "修复 GPA 显示"), releaseHighlights(notes))
        assertEquals(listOf("优化登录"), releaseHighlights("## 更新内容\r\n优化登录\r\n<details>\n- internal"))
        assertTrue(releaseHighlights("## 下载说明\n- Windows 安装包").isEmpty())
        assertTrue(releaseHighlights("## 更新内容\n[查看完整改动](https://example.org)\n<details>\n- commit").isEmpty())
        assertTrue(releaseHighlights("").isEmpty())
    }

    @Test
    fun narrowAndWideListsOpenTheRightVersionIncludingWithLargeText() {
        val releases = listOf(
            AppRelease("v2.0.0-beta.11", "- First\n- Second", "2026-12-15T00:00:00Z", true),
            AppRelease("v1.4.0", "", null, false),
            AppRelease("v1.3.0", "Minor improvements", "invalid", false),
        )
        for ((width, scale) in listOf(280 to 1.65f, 420 to 1f, 820 to 1f)) {
            val list = LazyListState()
            val opened = mutableListOf<String>()
            ImageComposeScene(width, 1100, density = Density(1f, scale)) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        val selected = if (width > 600) releases[1].tag else null
                        VersionTimeline(releases, list, selected, null) {
                            opened.add(it)
                        }
                    }
                }
            }.use { scene ->
                scene.render(0L).close()
                scene.render(160_000_000L).close()
                assertEquals(0, list.layoutInfo.afterContentPadding)
                for (item in list.layoutInfo.visibleItemsInfo.take(releases.size)) {
                    for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                        scene.sendPointerEvent(type, Offset(140f, item.offset + item.size / 2f), type = PointerType.Touch)
                    }
                }
                assertEquals(releases.map { it.tag }, opened)
            }
        }
    }
}
