package com.chow.pomegranate.repository

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.service.academic.affairs.api.AcademicAffairs
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.internal.CourseSystemImpl
import com.chow.pomegranate.service.academic.affairs.model.*
import com.chow.pomegranate.session.*
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.screen.feature.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.Url
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.io.path.deleteIfExists
import kotlin.test.*

class CourseSelectionWorkspaceTest {
    @Test
    fun favoriteMovesKeepDisplayOrderSeparateFromRegistrationOrderAcrossRestarts() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val key = w.state.value.key
            f.favoriteItems("a", "b", "c", "d")
            val pair = listOf("x", "y").map { id ->
                f.available.first().copy(id = id, courseId = "music", semesterId = null)
            }
            pair.forEach { w.toggleFavorite(it, CourseSelectCategory.General.name) }
            val auto = w.state.value.groups.single()
            val sports = CourseGroup(name = "体育", members = listOf("a", "b"))
            w.saveGroup(key, sports)
            val order = w.state.value.groups.reversed()
            w.moveFavorite(key, FavoriteMove.Groups(order.first().id, order.last().id))
            w.moveFavorite(key, FavoriteMove.Ungrouped("General:d", "General:c"))
            w.moveFavorite(key, FavoriteMove.Members(sports.id, "b", "a"))
            w.moveFavorite(key, FavoriteMove.Members(auto.id, "y", "x"))
            val restored = f.newWorkspace()
            restored.activate(f.overview)
            val work = restored.state.value
            assertEquals(order.map { it.id }, work.groups.map { it.id })
            assertEquals(listOf("b", "a"), work.groupByClass.getValue("a").members)
            assertEquals(listOf("y", "x"), work.groupByClass.getValue("x").members)
            assertTrue(work.groupByClass.getValue("x").automatic)
            val displayed = work.favoriteResults("").getValue(FavoriteFilter.All)
            assertEquals(listOf("d", "c"), displayed.takeLast(2).map { it.favorite.course.id })
            assertFailsWith<IllegalStateException> {
                restored.moveFavorite(key, FavoriteMove.Ungrouped("General:a", "General:c"))
            }
            assertFailsWith<IllegalStateException> {
                restored.moveFavorite("old", FavoriteMove.Groups(auto.id, sports.id))
            }
            assertFailsWith<IllegalStateException> {
                restored.moveFavorite(key, FavoriteMove.OutOfGroup(auto.id, "x"))
            }
            restored.moveFavorite(key, FavoriteMove.IntoGroup(sports.id, listOf("y", "x")))
            restored.moveFavorite(key, FavoriteMove.Members(sports.id, "y", "a"))
            restored.moveFavorite(key, FavoriteMove.OutOfGroup(sports.id, "x"))
            restored.moveFavorite(key, FavoriteMove.OutOfGroup(sports.id, "b"))
            val reopened = f.newWorkspace()
            reopened.activate(f.overview)
            val result = reopened.state.value
            assertEquals(listOf("a"), result.groups.single { it.id == sports.id }.members)
            assertEquals(listOf("y", "x"), result.groups.single { it.automatic }.members)
            assertNull(result.groupByClass["b"])
            assertEquals(work.favorites.map { it.key }, result.favorites.map { it.key })
        }
    }

    @Test
    fun crossSectionDropsPersistAtTheChosenAnchorAndRejectStaleTargets() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val key = w.state.value.key
            f.favoriteItems("a", "b", "c", "d", "e")
            val group = CourseGroup(name = "体育", members = listOf("a", "b"))
            w.saveGroup(key, group)
            val into = FavoriteMove.IntoGroup(group.id, listOf("e"), FavoriteInsertion("b", after = false))
            val out = FavoriteMove.OutOfGroup(group.id, "a", FavoriteInsertion("General:c", after = true))
            w.moveFavorite(key, into)
            w.moveFavorite(key, out)
            assertFailsWith<IllegalStateException> {
                w.moveFavorite(key, into.copy(ids = listOf("d"), insertion = FavoriteInsertion("a", after = false)))
            }
            assertFailsWith<IllegalStateException> {
                w.moveFavorite(key, out.copy(classId = "b", insertion = FavoriteInsertion("General:e", after = true)))
            }
            val reopened = f.newWorkspace()
            reopened.activate(f.overview)
            val work = reopened.state.value
            assertEquals(listOf("e", "b"), work.groups.single().members)
            val displayed = work.favoriteResults("").getValue(FavoriteFilter.All)
            assertEquals(listOf("e", "b", "c", "a", "d"), displayed.map { it.favorite.course.id })
        }
    }

    @Test
    fun demoAddsTwoSectionsOnceAndRespectsRemovalAndRealAccounts() = runBlocking {
        workspaceFixture { f ->
            val category = CourseSelectCategory.General
            val w = f.workspace
            val existing = f.available.first()
            w.toggleFavorite(existing, category.name)
            w.refreshFavorites(category, f.available, w.state.value.key)
            val favorites = w.state.value.favorites
            assertTrue(favorites.any { it.course.id == existing.id })
            val group = w.state.value.groups.single()
            assertTrue(group.automatic)
            val pair = favorites.filter { it.course.id in group.members }
            assertEquals(2, pair.size)
            assertEquals(2, pair.map { it.course.teacher }.distinct().size)
            val conflicts = FavoriteConflicts(requireNotNull(f.overview.selectedCourses))
            assertTrue(pair.all { conflicts.resolve(it.course).conflictDescription == null })
            val removed = pair.first().course
            w.toggleFavorite(removed, category.name)
            val reopened = f.newWorkspace()
            reopened.activate(f.overview)
            reopened.refreshFavorites(category, f.available, reopened.state.value.key)
            assertFalse(reopened.state.value.favorites.any { it.course.id == removed.id })
            f.mode.setEnabled(false)
            w.activate(f.overview)
            w.refreshFavorites(category, f.available, w.state.value.key)
            assertTrue(w.state.value.favorites.isEmpty())
        }
    }

    @Test
    fun removingBothMusicSectionsKeepsTheThirdFavoriteInTheNamedGroupAfterReopening() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val key = w.state.value.key
            val group = CourseGroup(name = "体育课")
            w.saveGroup(key, group)
            val category = CourseSelectCategory.General
            val other = f.available.single { it.id == "demo-select-2" }
            w.toggleFavorite(other, category.name)
            w.refreshFavorites(category, f.available, key)
            val choices = w.state.value.availableChoices(group.id, emptyList())
            val music = choices.single { it.size == 2 }.map { it.course.id }
            val all = choices.flatten().map { it.course.id }
            assertEquals(3, all.size)
            w.saveGroup(key, group.copy(members = all))
            val saved = w.state.value.groups.single()
            w.saveGroup(key, saved.copy(members = saved.members - music.toSet()))
            val reopened = f.newWorkspace()
            reopened.activate(f.overview)
            for (state in listOf(w.state.value, reopened.state.value)) {
                assertEquals(listOf(other.id), state.groups.single { it.id == group.id }.members)
                assertEquals(music, state.groups.single { it.automatic }.members)
                assertEquals(all.toSet(), state.favorites.map { it.course.id }.toSet())
            }
        }
    }

    @Test
    fun sameCourseGroupsDefaultToFavoriteOrderAndStopAfterSuccessAcrossRestarts() = runBlocking {
        workspaceFixture { f ->
            val category = CourseSelectCategory.General
            val courses = listOf("a", "b", "c", "d", "x", "y").map {
                f.available.first().copy(id = it, courseId = if (it in listOf("x", "y")) "B" else "A", semesterId = null)
            }
            val w = f.workspace
            courses.forEach { w.toggleFavorite(it, category.name) }
            val order = listOf("d", "b", "a", "c")
            val automatic = w.state.value.groups.first()
            assertEquals(listOf("a", "b", "c", "d"), automatic.members)
            assertEquals(3, automatic.rank("d"))
            w.saveGroup(w.state.value.key, automatic.copy(members = order))
            w.refreshFavorites(category, courses.map { it.copy(remaining = 5) }, w.state.value.key)
            val restored = f.newWorkspace()
            restored.activate(f.overview)
            val release = CompletableDeferred<Unit>()
            val finished = mutableListOf<String>()
            f.select = { id, _, _ ->
                release.await()
                yield()
                finished.add(id)
                CourseOperateResult(id != "d" && id != "b")
            }
            val batch = async { restored.submit(courses.map(f::item), false) }
            withTimeout(5_000) {
                while (f.selectCalls.size < 2) yield()
                assertEquals(setOf("d", "x"), f.selectCalls.map { it.first }.toSet())
                release.complete(Unit)
                val report = assertNotNull(batch.await())
                assertEquals(2, report.successCount)
                assertEquals(2, report.skippedCount)
                assertEquals(courses.map { it.id }, report.results.map { it.item.id })
            }
            assertEquals(order.take(3), finished.filter { it in order })
            assertTrue(f.selectCalls.all { it.third == null })
            assertEquals(order, restored.state.value.groups.first().members)
        }
    }

    @Test
    fun emptyNamedGroupCanBeRenamedExtendedAndDissolvedWithoutLosingFavorites() = runBlocking {
        workspaceFixture { f ->
            val key = f.workspace.state.value.key
            val empty = CourseGroup(name = "体育课")
            f.workspace.saveGroup(key, empty)
            val w = f.newWorkspace()
            w.activate(f.overview)
            assertEquals(empty, w.state.value.groups.single())
            val courses = listOf("a", "b", "c", "d").map {
                f.available.first().copy(id = it, courseId = if (it == "d") "b" else it, name = "课程$it")
            }
            courses.take(3).forEach { w.toggleFavorite(it, CourseSelectCategory.General.name) }
            w.saveGroup(key, empty.copy(members = listOf("c", "b")))
            w.saveGroup(key, empty.copy(name = "球类", members = listOf("c", "b", "a")))
            w.toggleFavorite(courses.last(), CourseSelectCategory.General.name)
            val group = w.state.value.groups.single()
            assertEquals("球类", group.name)
            assertEquals(listOf("c", "b", "a", "d"), group.members)
            assertEquals(listOf(0, 1, 2, 3), group.members.map(group::rank))
            val matches = w.state.value.favoriteResults("球类").getValue(FavoriteFilter.Register)
            assertEquals(group.members, matches.batchCourses().map { it.id })
            assertFailsWith<IllegalStateException> { w.saveGroup(key, CourseGroup(name = " 球类 ")) }
            assertFailsWith<IllegalStateException> { w.saveGroup("stale", group) }
            f.select = { id, _, _ -> CourseOperateResult(id == "a") }
            val report = w.submit(matches.batchCourses(), false)!!
            assertEquals(1, report.successCount)
            assertEquals(listOf("c", "b", "a"), f.selectCalls.map { it.first })
            w.saveGroup(key, group, remove = true)
            assertEquals(4, w.state.value.favorites.size)
            assertTrue(w.state.value.groups.single().automatic)
            assertEquals(listOf("b", "d"), w.state.value.groups.single().members)
        }
    }

    @Test
    fun legacyOrdersAndGroupsMigrateWithoutCombiningBlankCodesOrMatchingNames() = runBlocking {
        workspaceFixture { f ->
            val scope = requireNotNull(f.workspace.state.value.scope)
            val rows = listOf("A", "A", "B", "C", "", "").mapIndexed { i, code ->
                FavoriteCourse(
                    f.available.first().copy(id = "$i", courseId = code, name = "同名"),
                    CourseSelectCategory.General.name,
                    requestRank = if (i < 2) 1 - i else null,
                    choice = if (i in 2..3) CourseChoice("体育课", 3 - i) else null,
                )
            }
            f.preferences.set("course_favorites:${scope.key}", Json.encodeToString(rows))
            val w = f.newWorkspace()
            w.activate(f.overview)
            val groups = w.state.value.groups
            assertEquals(2, groups.size)
            assertEquals(listOf("1", "0"), groups.single { it.automatic }.members)
            assertEquals(listOf("3", "2"), groups.single { it.name == "体育课" }.members)
            val restored = f.newWorkspace()
            restored.activate(f.overview.copy(entrance = f.overview.entrance.copy(id = "later")))
            assertEquals(groups, restored.state.value.groups)
            f.session.userId.value = "another"
            restored.activate(f.overview)
            assertTrue(restored.state.value.groups.isEmpty())
        }
    }

    @Test
    fun oldPartialPrioritiesKeepAllFavoritesAndUseTheFullListOrder() = runBlocking {
        workspaceFixture { f ->
            val items = f.favoriteItems("a", "b", "c", "d")
            val state = f.workspace.state.value
            val oldData = """{"favorites":${Json.encodeToString(state.favorites)},"groups":[
                {"id":"sports","name":"体育","members":["d","c","b","a"],"priorityCount":2}
            ]}"""
            f.preferences.set("course_favorites:${requireNotNull(state.scope).key}", oldData)
            val restored = f.newWorkspace()
            restored.activate(f.overview)
            val group = restored.state.value.groups.single()
            assertEquals(listOf("d", "c", "b", "a"), group.members)
            assertEquals(listOf(0, 1, 2, 3), group.members.map(group::rank))
            f.select = { _, _, _ -> CourseOperateResult(false) }
            restored.submit(items, false)
            assertEquals(group.members, f.selectCalls.map { it.first })
        }
    }

    @Test
    fun sameCourseAlternativesUseASinglePreferenceSlot() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            w.setPreferenceMode(true)
            repeat(5) { index ->
                val course = f.available.first().copy(id = "section-$index", courseId = "PE")
                w.toggleFavorite(course, CourseSelectCategory.General.name)
                w.togglePending(f.item(course), false)
            }
            f.select = { id, _, _ -> CourseOperateResult(id == "section-3") }
            val report = w.submit(w.state.value.pendingSelect, false)!!
            assertEquals(1, report.successCount)
            assertEquals(1, report.skippedCount)
            assertEquals(4, f.selectCalls.size)
            assertTrue(f.selectCalls.all { it.third == CourseSelectPriority.First })
        }
    }

    @Test
    fun choiceGroupsPersistAndStopAtFirstSuccessWithoutBlockingOtherGroups() = runBlocking {
        workspaceFixture { f ->
            val favorites = f.favoriteItems("a", "b", "c", "x", "y", "z")
            val groups = mapOf("1" to listOf("b", "a", "c"), "2" to listOf("y", "x"))
            val w = f.workspace
            groups.forEach { (name, ids) -> w.saveGroup(w.state.value.key, CourseGroup(name = name, members = ids)) }
            w.refreshFavorites(CourseSelectCategory.General, w.state.value.favorites.map {
                it.course.copy(remaining = 7)
            }, w.state.value.key)
            val restored = f.newWorkspace()
            restored.activate(f.overview)
            assertEquals(groups, restored.state.value.groups.associate { it.name to it.members })
            assertEquals(3, restored.state.value.registrationLimit(favorites))
            assertEquals(1, restored.state.value.registrationLimit(favorites.take(2)))
            favorites.forEach { restored.togglePending(it, false) }
            val release = CompletableDeferred<Unit>()
            f.select = { id, _, _ ->
                release.await()
                CourseOperateResult(id != "b")
            }
            val batch = async { restored.submit(restored.state.value.pendingSelect, false) }
            withTimeout(5_000) {
                while (f.selectCalls.size < 3) yield()
                assertEquals(setOf("b", "y", "z"), f.selectCalls.map { it.first }.toSet())
                release.complete(Unit)
                val report = assertNotNull(batch.await())
                assertEquals(favorites, report.results.map { it.item })
                assertEquals(listOf("c", "x"), report.results.filter { it.skipped }.map { it.item.id })
                assertEquals("选课成功 3 门，失败 1 门，跳过 2 门", report.summaryText(AppLanguage.SimplifiedChinese))
            }
            assertEquals("a", f.selectCalls.last().first)
            assertEquals(6, restored.state.value.completed)
            assertTrue(restored.state.value.pendingSelect.isEmpty())
            assertTrue(restored.state.value.favoriteResults("").getValue(FavoriteFilter.Register).isEmpty())
            assertEquals(1, restored.submit(listOf(favorites[2]), false)!!.skippedCount)
            assertEquals(4, f.selectCalls.size)
            f.drop = { CourseOperateResult(true) }
            assertEquals(1, restored.submit(listOf(favorites.first()), true)!!.successCount)
            assertEquals(1, restored.submit(listOf(favorites[2]), false)!!.successCount)
            assertEquals("c", f.selectCalls.last().first)
        }
    }

    @Test
    fun groupPickerAndSaveRejectNewDroppableMembersAndTheirOtherSections() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val key = w.state.value.key
            f.favoriteItems("a", "b", "c", "d")
            w.toggleFavorite(f.available.first().copy(id = "b2", courseId = "b"), CourseSelectCategory.General.name)
            val group = CourseGroup(name = "体育课", members = listOf("a"))
            w.saveGroup(key, group)
            fun choices() = w.state.value.availableChoices(group.id, group.members).flatten().map { it.course.id }
            assertEquals(listOf("b", "b2", "c", "d"), choices())

            // 打开选择器后，刷新已选课程。旧草稿也不能把已选班或其同课班带入新组。
            w.updateSelected(listOf(
                SelectedCourse("b", "b", "篮球", 1.0, "", "", null, null),
                SelectedCourse("c", "c", "排球", 1.0, "", "", null, null),
            ))
            assertEquals(listOf("d"), choices())
            for (id in listOf("b", "b2", "c")) {
                assertFailsWith<IllegalStateException> { w.saveGroup(key, CourseGroup(name = "球类", members = listOf(id))) }
                assertFailsWith<IllegalStateException> { w.saveGroup(key, group.copy(members = listOf("a", id))) }
            }
            w.updateSelected(listOf(SelectedCourse("a", "a", "羽毛球", 1.0, "", "", null, null)))
            assertEquals(listOf("b", "b2", "c", "d"), choices())
            w.saveGroup(key, group.copy(name = "球类", members = listOf("a", "d")))
            assertEquals(setOf("a", "d"), w.state.value.filledChoiceIds)
        }
    }

    @Test
    fun aDroppableMemberBlocksBackupsUntilDropSucceedsWithoutAutoRegistering() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val items = f.favoriteItems("a", "b", "c")
            val group = CourseGroup(name = "体育课", members = listOf("c", "b", "a"))
            w.saveGroup(w.state.value.key, group)
            w.updateSelected(listOf(SelectedCourse("b", "b", "篮球", 1.0, "", "", null, null)))
            fun actions(drop: Boolean) = w.state.value.favoriteResults("").getValue(FavoriteFilter.All).batchCourses(drop)
            assertTrue(actions(false).isEmpty())
            val drops = actions(true)
            assertEquals(listOf("b"), drops.map { it.id })
            assertEquals(3, w.submit(items, false)!!.skippedCount)
            val calls = mutableListOf<String>()
            f.drop = { id -> calls.add(id); CourseOperateResult(calls.size > 1) }
            assertEquals(1, w.submit(drops, true)!!.failureCount)
            assertTrue(actions(false).isEmpty())
            assertEquals(1, w.submit(drops, true)!!.successCount)
            assertEquals(listOf("b", "b"), calls)
            assertTrue(actions(true).isEmpty())
            assertEquals(group.members, actions(false).map { it.id })
            assertTrue(f.selectCalls.isEmpty())
        }
    }

    @Test
    fun groupedRetryRespectsSubsetAndWaitsForConfirmationAfterUnknownReply() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val items = f.favoriteItems("a", "b", "c")
            w.saveGroup(w.state.value.key, CourseGroup(name = "体育", members = listOf("c", "b", "a")))
            items.take(2).forEach { w.togglePending(it, false) }
            f.select = { _, _, _ -> CourseOperateResult(false) }
            assertEquals(2, w.submit(w.state.value.pendingSelect, false)!!.failureCount)
            assertEquals(listOf("b", "a"), f.selectCalls.map { it.first })
            assertEquals(items.take(2), w.state.value.pendingSelect)
            f.select = { _, _, _ -> error("timeout") }
            val unknown = w.submit(w.state.value.pendingSelect, false)!!
            assertEquals(1, unknown.failureCount)
            assertEquals(1, unknown.skippedCount)
            assertEquals(3, w.submit(items, false)!!.skippedCount)
            assertEquals(3, f.selectCalls.size)
            w.updateSelected(listOf(SelectedCourse("b", "b", "b", 1.0, "", "", null, null)))
            assertTrue(w.state.value.pendingSelect.isEmpty())
            assertEquals(2, w.submit(listOf(items.first(), items.last()), false)!!.skippedCount)
            assertEquals(3, f.selectCalls.size)
        }
    }

    @Test
    fun restoredGroupsWaitForSelectedCoursesAndRecognizeReadOnlyRows() = runBlocking {
        workspaceFixture { f ->
            val items = f.favoriteItems("a", "b", "c")
            f.workspace.saveGroup(f.workspace.state.value.key, CourseGroup(name = "体育", members = listOf("a", "b")))
            val restored = f.newWorkspace()
            restored.activate(f.overview.copy(selectedCourses = null))
            val report = restored.submit(items, false)!!
            assertEquals(2, report.skippedCount)
            assertEquals(CourseSkipReason.CheckSelection, report.results.first().skipReason)
            assertEquals("c", f.selectCalls.single().first)
            restored.updateSelected(listOf(SelectedCourse("", "b", "b", 1.0, "", "", null, null)))
            val blocked = restored.submit(items.take(1), false)!!
            assertEquals(CourseSkipReason.GroupFilled, blocked.results.single().skipReason)
            assertEquals(1, f.selectCalls.size)
            restored.updateSelected(emptyList())
            assertEquals(1, restored.submit(items.take(2), false)!!.successCount)
            assertEquals(listOf("c", "a"), f.selectCalls.map { it.first })
        }
    }

    @Test
    fun groupsUseTeachingIdsAcrossCategoriesAndCleanUpWhenFavoritesAreRemoved() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            f.favoriteItems("a", "b", "c")
            val key = w.state.value.key
            val a = w.state.value.favorites.first().course
            w.toggleFavorite(a, CourseSelectCategory.Optional.name)
            w.saveGroup(key, CourseGroup(name = "体育", members = listOf("b", "a", "c")))
            assertFailsWith<IllegalStateException> {
                w.saveGroup(key, CourseGroup(name = "其他", members = listOf("b", "c")))
            }
            w.toggleFavorite(a, CourseSelectCategory.General.name)
            assertEquals(1, w.state.value.groups.single().rank("a"))
            w.toggleFavorite(a, CourseSelectCategory.Optional.name)
            assertEquals(listOf("b", "c"), w.state.value.groups.single().members)
            assertEquals(1, w.state.value.groups.single().rank("c"))
            w.toggleFavorite(w.state.value.favorites.first().course, CourseSelectCategory.General.name)
            assertEquals(listOf("c"), w.state.value.groups.single().members)
        }
    }

    @Test
    fun groupedPreferencesStopAfterAcceptanceAndDoNotClaimASeat() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val items = f.favoriteItems("a", "b")
            w.saveGroup(w.state.value.key, CourseGroup(name = "体育", members = listOf("b", "a")))
            w.setPreferenceMode(true)
            items.forEach { w.togglePending(it, false) }
            w.setPriority("b", 3)
            val report = w.submit(w.state.value.pendingSelect, false)!!
            assertEquals(1, report.skippedCount)
            assertEquals(Triple("b", CourseSelectCategory.General, CourseSelectPriority.Third), f.selectCalls.single())
            assertFalse("b" in w.state.value.selectedIds)
            w.updateSelected(emptyList())
            assertTrue(w.state.value.favoriteResults("").getValue(FavoriteFilter.Register).isEmpty())
        }
    }

    @Test
    fun favoriteConflictsFollowSelectedMeetingsAndSearchWithoutChangingSavedCourses() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val category = CourseSelectCategory.General
            val course = f.available.first().copy(
                schedule = "1-16单周 星期一 1-2节<br/>2-16双周 星期二 3-4节",
                schedules = null, conflictDescription = null, semesterId = null, isSelected = false,
            )
            w.toggleFavorite(course, category.name)
            fun displayed() = w.state.value.favoriteResults("").getValue(FavoriteFilter.All).single()
                .record.courseConflict
            val other = SelectedCourse("other", "other", "测试", 1.0, "", "", "2-16双周 星期一 1-4节", null)
            w.updateSelected(listOf(other))
            assertNull(displayed())
            w.updateSelected(listOf(other.copy(timeString = "4周 星期二 4-5节")))
            assertEquals(COURSE_TIME_CONFLICT, displayed())
            assertNull(w.state.value.favorites.single().course.conflictDescription)
            w.updateSelected(emptyList())
            assertNull(displayed())

            fun fresh(message: String?) = course.copy(conflictDescription = message, schedules = listOf(
                SelectableCourse.ClassSchedule(listOf("1", "3"), "1-4", 1, "1-2", ""),
            ))
            w.refreshFavorites(category, listOf(fresh(COURSE_TIME_CONFLICT)), w.state.value.key)
            w.updateSelected(listOf(other.copy(timeString = "待定")))
            assertEquals(COURSE_TIME_CONFLICT, displayed())
            w.updateSelected(listOf(other))
            assertNull(displayed())
            w.updateSelected(listOf(other.copy(timeString = "3周 星期一 2节")))
            assertEquals(COURSE_TIME_CONFLICT, displayed())
            w.updateSelected(listOf(other.copy(id = course.id, timeString = "3周 星期一 2节")))
            assertNull(displayed())
            w.refreshFavorites(category, listOf(fresh("教务提示")), w.state.value.key)
            assertEquals("教务提示", displayed())
        }
    }

    @Test
    fun favoriteQuickActionsOnlySubmitMatchingTeachingClassesOnceWithoutCheckingRows() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val (first, second, third) = f.available.take(3).mapIndexed { i, course ->
                course.copy(name = if (i == 2) "数学" else "英语", isSelected = i == 1, isDeleted = false)
            }
            val general = CourseSelectCategory.General.name
            for (course in listOf(first, second, third)) w.toggleFavorite(course, general)
            w.toggleFavorite(first, CourseSelectCategory.Optional.name)
            val matches = w.state.value.favoriteResults("英语")
            val all = matches.getValue(FavoriteFilter.All)
            val register = all.batchCourses(drop = false)
            val drop = all.batchCourses(drop = true)
            assertEquals(matches.getValue(FavoriteFilter.Register).batchCourses(), register)
            assertEquals(matches.getValue(FavoriteFilter.Drop).batchCourses(), drop)
            assertTrue(w.state.value.favoriteResults("数学").getValue(FavoriteFilter.All).batchCourses(drop = true).isEmpty())
            assertEquals(listOf(first.id), register.map { it.id })
            assertEquals(listOf(second.id), drop.map { it.id })
            assertTrue(w.state.value.pendingSelect.isEmpty())
            assertTrue(w.state.value.pendingDrop.isEmpty())
            val dropped = mutableListOf<String>()
            f.drop = { id -> dropped.add(id); CourseOperateResult(true) }
            assertEquals(1, w.submit(register, false)!!.successCount)
            assertEquals(1, w.submit(drop, true)!!.successCount)
            assertEquals(first.id, f.selectCalls.single().first)
            assertEquals(second.id, dropped.single())
        }
    }

    @Test
    fun favoriteFiltersRespectSearchAndOnlyOfferAvailableActions() = runBlocking {
        workspaceFixture { f ->
            val category = CourseSelectCategory.General.name
            fun favorite(id: String, deleted: Boolean = false) =
                FavoriteCourse(f.available.first().copy(
                    id = id, name = "课程$id", isDeleted = deleted, isSelected = false
                ), category)
            val work = f.workspace.state.value.copy(
                favorites = listOf(favorite("A"), favorite("B"), favorite("C", deleted = true),
                    favorite("D", deleted = true)),
                selectedIds = setOf("B"),
            )
            val results = work.favoriteResults("")
            fun CourseWorkspaceState.visibleIds(original: FavoriteFilter = FavoriteFilter.All) =
                results.getValue(pendingFavoriteAction ?: original).map { it.favorite.course.id }
            val register = results.getValue(FavoriteFilter.Register).single().record.detail.cartItem()!!
            val drop = results.getValue(FavoriteFilter.Drop).single().record.detail.cartItem()!!
            val w = f.workspace
            w.togglePending(drop, true)
            w.togglePending(register, false)
            val dropping = w.state.value
            assertTrue(dropping.pendingSelect.isEmpty())
            assertEquals(FavoriteFilter.Drop, dropping.pendingFavoriteAction)
            assertEquals(listOf("B"), dropping.visibleIds())
            w.togglePending(drop, true)
            val cleared = w.state.value
            assertNull(cleared.pendingFavoriteAction)
            assertEquals(listOf("A", "B", "C", "D"), cleared.visibleIds())
            assertEquals(listOf("B"), cleared.visibleIds(FavoriteFilter.Drop))
            w.togglePending(register, false)
            val registering = w.state.value
            assertEquals(FavoriteFilter.Register, registering.pendingFavoriteAction)
            assertEquals(listOf("A"), registering.visibleIds())
            w.togglePending(register, false)
            assertEquals(listOf("A", "B", "C", "D"), w.state.value.visibleIds())
            assertEquals(listOf("A"), w.state.value.visibleIds(FavoriteFilter.Register))
            assertTrue(work.favoriteResults("课程A").getValue(FavoriteFilter.Drop).isEmpty())
            val expired = work.copy(expired = true).favoriteResults("")
            assertTrue(expired.getValue(FavoriteFilter.Register).isEmpty())
            assertTrue(expired.getValue(FavoriteFilter.Drop).isEmpty())
            assertEquals(4, expired.getValue(FavoriteFilter.All).size)
        }
    }

    @Test
    fun favoriteSelectionOnlyKeepsFailedDropsVisibleAfterPartialSuccess() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val (first, second, third) = f.available.take(3).mapIndexed { i, course ->
                course.copy(name = "测试课程$i", courseId = "TEST-$i", isSelected = i != 1, isDeleted = false)
            }
            val category = CourseSelectCategory.General.name
            listOf(first, second, third).forEach { w.toggleFavorite(it, category) }
            val before = w.state.value
            val groups = before.favoriteResults("")
            assertEquals(listOf(second), groups.getValue(FavoriteFilter.Register).map { it.favorite.course })
            assertFalse(groups.getValue(FavoriteFilter.Register).single().record.detail.action!!.drop)
            val drops = groups.getValue(FavoriteFilter.Drop).map {
                val detail = it.record.detail
                assertTrue(detail.action!!.drop)
                assertNotNull(detail.cartItem())
            }
            assertEquals(listOf(first.id, third.id), drops.map { it.id })
            assertEquals(first, before.favoriteResults("测试课程0").getValue(FavoriteFilter.Drop).single().favorite.course)
            drops.forEach { w.togglePending(it, true) }
            f.drop = { CourseOperateResult(it == first.id) }
            assertEquals(1, w.submit(w.state.value.pendingDrop, true)!!.successCount)
            val after = w.state.value
            assertEquals(listOf(third.id), after.pendingDrop.map { it.id })
            assertTrue(after.pendingSelect.isEmpty())
            assertTrue(f.selectCalls.isEmpty())
            val updated = after.favoriteResults("")
            assertEquals(listOf(first.id, second.id), updated.getValue(FavoriteFilter.Register).map { it.favorite.course.id })
            assertEquals(third.id, updated.getValue(FavoriteFilter.Drop).single().favorite.course.id)
        }
    }

    @Test
    fun restoredCourseDetailCannotChangeFavoritesForAnotherAccount() = runBlocking {
        workspaceFixture { f ->
            val choice = f.available.first()
            val category = CourseSelectCategory.General
            val route = AdaptiveStudyDetailRoute(
                choice.record(category).detail,
                favoriteTarget = CourseFavoriteTarget(f.workspace.state.value.key, choice, category),
            )
            val restored = Json.decodeFromString<AdaptiveStudyDetailRoute>(Json.encodeToString(route))
            assertEquals(route, restored)
            val target = assertNotNull(restored.favoriteTarget)
            f.session.userId.value = "other"
            f.workspace.activate(f.overview)
            assertFailsWith<IllegalStateException> {
                f.workspace.toggleFavorite(target.course, target.category.name, target.ownerKey)
            }
            assertTrue(f.workspace.state.value.favorites.isEmpty())
        }
    }

    @Test
    fun favoritesPersistAcrossRoundsButStayIsolatedByAccountAndMode() = runBlocking {
        workspaceFixture { f ->
            val choice = f.available.first()
            f.workspace.toggleFavorite(choice, CourseSelectCategory.General.name)
            f.workspace.setPreferenceMode(true)
            val restored = f.newWorkspace()
            restored.activate(f.overview)
            assertEquals(listOf(choice), restored.state.value.favorites.map { it.course })
            assertTrue(restored.state.value.preferenceMode)
            f.session.userId.value = "other"
            restored.activate(f.overview)
            assertTrue(restored.state.value.favorites.isEmpty())
            f.session.userId.value = "demo"
            restored.activate(f.overview)
            assertEquals(1, restored.state.value.favorites.size)
            f.mode.setEnabled(false)
            restored.activate(f.overview)
            assertTrue(restored.state.value.favorites.isEmpty())
            f.mode.setEnabled(true)
            restored.activate(f.overview.copy(entrance = f.overview.entrance.copy(id = "another-round")))
            assertEquals(choice, restored.state.value.favorites.single().course)
            assertFalse(restored.state.value.preferenceMode)
            assertTrue(restored.state.value.archived.isEmpty())
        }
    }

    @Test
    fun preferenceModeIsRememberedOnlyForTheSameAccountSemesterAndRound() = runBlocking {
        workspaceFixture { f ->
            val first = f.overview
            val next = first.copy(entrance = first.entrance.copy(id = "next-round"))
            val anotherTerm = first.copy(entrance = first.entrance.copy(semester = first.entrance.semester.previous()))
            f.workspace.setPreferenceMode(true)
            val reopened = f.newWorkspace()
            reopened.activate(first)
            assertTrue(reopened.state.value.preferenceMode)
            reopened.activate(next)
            assertFalse(reopened.state.value.preferenceMode)
            reopened.activate(anotherTerm)
            assertFalse(reopened.state.value.preferenceMode)
            reopened.activate(first)
            assertTrue(reopened.state.value.preferenceMode)
            val user = f.session.userId.value
            f.session.userId.value = "other"
            reopened.activate(first)
            assertFalse(reopened.state.value.preferenceMode)
            f.session.userId.value = user
            reopened.activate(first)
            assertTrue(reopened.state.value.preferenceMode)
            reopened.setPreferenceMode(false)
            reopened.invalidate()
            reopened.activate(first)
            assertFalse(reopened.state.value.preferenceMode)
        }
    }

    @Test
    fun preselectionInDecemberAndRegistrationInFebruaryShareOnlyTargetSemesterFavorites() = runBlocking {
        workspaceFixture { f ->
            val category = CourseSelectCategory.General
            val course = f.available.first()
            val preselection = f.overview.copy(entrance = f.overview.entrance.copy(
                id = "preselection", endTime = kotlinx.datetime.LocalDateTime(2025, 12, 31, 12, 0)
            ))
            val registration = f.overview.copy(entrance = f.overview.entrance.copy(
                startTime = kotlinx.datetime.LocalDateTime(2026, 2, 18, 9, 0)
            ))
            val w = f.workspace
            w.activate(preselection)
            val old = course.copy(id = "previous-class")
            w.toggleFavorite(old, category.name)
            w.togglePending(f.item(old), false)
            w.setPreferenceMode(true)
            val oldKey = w.state.value.key
            val staleDetail = f.item(old).detail
            val stale = staleDetail.copy(action = staleDetail.action!!.copy(ownerKey = oldKey)).cartItem()!!
            assertEquals(0, w.clearExpiredFavorites())
            w.activate(registration)
            val pending = w.state.value
            assertNotEquals(oldKey, pending.key)
            assertTrue(pending.pendingSelect.isEmpty())
            assertFalse(pending.preferenceMode)
            assertTrue(pending.archived.isEmpty())
            assertFailsWith<IllegalStateException> { w.submit(listOf(stale), false) }
            assertTrue(f.selectCalls.isEmpty())
            val item = pending.favorites.single().record(pending).detail.cartItem()!!
            assertEquals(old.id, item.id)
            assertEquals(1, w.submit(listOf(item), false)!!.successCount)
            assertEquals(Triple(old.id, category, null), f.selectCalls.single())
            val restored = f.newWorkspace()
            restored.activate(registration)
            assertEquals(old.id, restored.state.value.favorites.single().course.id)
            restored.activate(registration.copy(entrance = registration.entrance.copy(semester = registration.entrance.semester.next())))
            assertTrue(restored.state.value.favorites.isEmpty())
            assertEquals(old.id, restored.state.value.archived.single().favorite.course.id)
        }
    }

    @Test
    fun twoLegacyRoundsMergeOnceAndRemovalSurvivesReopening() = runBlocking {
        workspaceFixture { f ->
            val owner = "true:demo"
            val current = f.workspace.state.value
            val scope = requireNotNull(current.scope)
            val old = scope.copy(key = Json.encodeToString(listOf(owner, scope.semester, "old")), roundId = "old")
            val general = FavoriteCourse(f.available.first(), CourseSelectCategory.General.name)
            val optional = general.copy(category = CourseSelectCategory.Optional.name)
            f.preferences.set("course_favorite_scopes:$owner", Json.encodeToString(listOf(old, scope.copy(key = current.key))))
            f.preferences.set("course_favorites:${old.key}", Json.encodeToString(listOf(general, optional)))
            f.preferences.set("course_favorites:${current.key}", Json.encodeToString(listOf(general)))
            val w = f.newWorkspace()
            w.activate(f.overview)
            assertEquals(listOf(general, optional), w.state.value.favorites)
            w.toggleFavorite(general.course, general.category)
            val restored = f.newWorkspace()
            restored.activate(f.overview)
            assertEquals(optional, restored.state.value.favorites.single())
            assertNull(f.preferences.get("course_favorites:${old.key}"))
            assertNull(f.preferences.get("course_favorites:${current.key}"))
        }
    }

    @Test
    fun newRoundReusesTeachingIdsWithoutSearchingAndIgnoresLegacyPendingFlags() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val general = CourseSelectCategory.General
            val old = f.available.first().copy(isSelected = true, remaining = 1)
            val key = "course_favorites:${requireNotNull(w.state.value.scope).key}"
            val saved = Json.encodeToString(listOf(FavoriteCourse(old, general.name)))
            f.preferences.set(key, saved.replaceFirst("{", """{"needsMatch":true,"""))
            var searches = 0
            f.search = { searches++; error("换轮次不应发起搜索") }
            val oldKey = w.state.value.key
            w.activate(f.overview.copy(entrance = f.overview.entrance.copy(id = "new")))
            val work = w.state.value
            val item = work.favoriteResults("").getValue(FavoriteFilter.Register).single().record.detail.cartItem()!!
            assertEquals(old.id, item.id)
            assertEquals(0, searches)
            val fresh = old.copy(remaining = 8, isSelected = false)
            w.refreshFavorites(general, listOf(fresh), oldKey)
            w.refreshFavorites(general, listOf(fresh.copy(semesterId = "2000-2001-1")), work.key)
            w.refreshFavorites(general, listOf(fresh.copy(id = "other")), work.key)
            assertEquals(1, w.state.value.favorites.single().course.remaining)
            w.refreshFavorites(general, listOf(fresh), work.key)
            assertEquals(8, w.state.value.favorites.single().course.remaining)
        }
    }

    @Test
    fun sameTeachingIdKeepsSeparateCategoriesButOnlyOneRequest() = runBlocking {
        workspaceFixture { f ->
            val general = CourseSelectCategory.General
            val optional = CourseSelectCategory.Optional
            val course = f.available.first()
            val w = f.workspace
            w.toggleFavorite(course, general.name)
            w.toggleFavorite(course, optional.name)
            w.refreshFavorites(optional, listOf(course.copy(remaining = 4)), w.state.value.key)
            val current = w.state.value
            assertEquals(listOf(course.remaining, 4), current.favorites.map { it.course.remaining })
            val records = current.favorites.map { it.record(current) }
            assertEquals(2, records.distinctBy { it.id }.size)
            w.setPreferenceMode(true)
            records.forEach { w.togglePending(it.detail.cartItem()!!, false) }
            val items = w.state.value.pendingSelect
            assertEquals(optional.name, items.single().category)
            assertEquals(1, w.submit(items, false)!!.successCount)
            assertEquals(Triple(course.id, optional, CourseSelectPriority.First), f.selectCalls.single())
            w.toggleFavorite(course, optional.name)
            assertEquals(general.name, w.state.value.favorites.single().category)
        }
    }

    @Test
    fun dropThenRefreshAnotherCategoryDoesNotRestoreStaleDropAction() = runBlocking {
        workspaceFixture { f ->
            val category = CourseSelectCategory.General
            val course = f.repository.searchPage("", category).items.first { it.isSelected }
            f.workspace.toggleFavorite(course, category.name)
            assertEquals(1, f.workspace.submit(listOf(f.item(course)), true)!!.successCount)
            val overview = f.overview.copy(selectedCourses = f.repository.getSelected())
            f.workspace.activate(overview)
            val basic = CourseSelectCategory.Basic
            f.workspace.refreshFavorites(basic, f.repository.searchPage("", basic).items, f.workspace.state.value.key)
            for (w in listOf(f.workspace, f.newWorkspace().also { it.activate(overview) })) {
                val work = w.state.value
                val detail = work.favorites.single().record(work).detail
                assertFalse(assertNotNull(detail.action).drop)
                assertEquals(category.name, detail.cartItem()!!.category)
            }
        }
    }

    @Test
    fun restoredFavoritesUseOriginalCategoryForSingleAndMixedPreferenceRequests() = runBlocking {
        val routes = mapOf(
            CourseSelectCategory.Basic to "bxxkOper",
            CourseSelectCategory.Optional to "xxxkOper",
            CourseSelectCategory.General to "ggxxkxkOper",
            CourseSelectCategory.Professional to "bxqjhxkOper",
            CourseSelectCategory.CrossGrade to "knjxkOper",
            CourseSelectCategory.Interprofessional to "fawxkOper",
        )
        assertEquals(CourseSelectCategory.entries.toSet(), routes.keys)
        for (batch in listOf(false, true)) workspaceFixture { f ->
            val requests = ConcurrentLinkedQueue<Url>()
            val client = HttpClient(MockEngine { request ->
                requests += request.url
                respond("""{"success":true,"message":"OK"}""")
            }) { defaultRequest { url("https://academic.example.test") } }
            try {
                val api = CourseSystemImpl(client, f.session.userId)
                f.select = { id, category, priority -> api.selectCourse(id, category, priority) }
                val choices = routes.keys.associateWith { category ->
                    f.repository.searchPage("", category).items.first { !it.isSelected && !it.isDeleted }
                        .copy(selectionCategory = null, selectionCategoryCode = null)
                }
                for ((category, course) in choices) f.workspace.toggleFavorite(course, category.name)
                val restored = f.newWorkspace()
                restored.activate(f.overview)
                restored.setPreferenceMode(batch)
                val work = restored.state.value
                for (favorite in work.favorites) {
                    val item = assertNotNull(favorite.record(work).detail.cartItem())
                    if (batch) {
                        restored.togglePending(item, false)
                        restored.setPriority(item.id, 2)
                    } else assertEquals(1, restored.submit(listOf(item), false)!!.successCount)
                }
                if (batch) {
                    val result = restored.submit(restored.state.value.pendingSelect, false)
                    assertEquals(routes.size, result?.successCount)
                }
                assertEquals(routes.size, requests.size)
                routes.forEach { (category, route) ->
                    val url = requests.single { it.encodedPath == "/jsxsd/xsxkkc/$route" }
                    assertEquals(choices.getValue(category).id, url.parameters["jx0404id"])
                    assertEquals(if (batch) "2" else "", url.parameters["xkzy"])
                }
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun missingDropLinksDoNotOverrideFreshSearchStatus() = runBlocking {
        workspaceFixture { f ->
            val w = f.workspace
            val course = f.repository.searchPage("").items.first { it.isSelected }
            w.toggleFavorite(course, CourseSelectCategory.General.name)
            w.updateSelected(requireNotNull(f.overview.selectedCourses).map { it.copy(id = "") })
            val work = w.state.value
            assertTrue(work.selectedIds.isEmpty())
            assertTrue(assertNotNull(work.favorites.single().record(work).detail.action).drop)
        }
    }

    @Test
    fun mixedBatchDeduplicatesAndKeepsOnlyFailedItemsForRetry() = runBlocking {
        workspaceFixture { f ->
            val (first, second) = f.available.take(2).map { f.item(it) }
            var fail = true
            f.select = { id, _, _ ->
                CourseOperateResult(
                    id != second.id || !fail,
                    if (id == second.id && fail) "名额已满" else "成功"
                )
            }
            f.workspace.togglePending(first, false); f.workspace.togglePending(second, false)
            val report = f.workspace.submit(listOf(first, first, second), false)!!
            assertEquals(1, report.successCount)
            assertEquals(2, f.selectCalls.size)
            assertEquals(listOf(second.id), f.workspace.state.value.pendingSelect.map { it.id })
            assertEquals("名额已满", report.results.last().message)
            assertEquals("名额已满", report.results.last().resultText(AppLanguage.English))
            assertEquals("选课成功 1 门，失败 1 门", report.summaryText(AppLanguage.SimplifiedChinese))
            assertEquals("選課成功 1 門，失敗 1 門", report.summaryText(AppLanguage.TraditionalChinese))
            assertEquals("Registration · 1 succeeded, 1 failed", report.summaryText(AppLanguage.English))
            val missingReply = CourseItemResult(first, false)
            assertEquals("Submission failed", missingReply.resultText(AppLanguage.English))
            fail = false
            f.workspace.submit(f.workspace.state.value.pendingSelect, false)
            assertTrue(f.workspace.state.value.pendingSelect.isEmpty())
            assertEquals(listOf(first.id, second.id, second.id), f.selectCalls.map { it.first })
        }
    }

    @Test
    fun availabilityFlagDoesNotChooseSubmissionModeOrHideServerRejection() = runBlocking {
        workspaceFixture { f ->
            val course = f.available.first().copy(isOpenForSelection = false)
            val category = CourseSelectCategory.General
            f.select = { _, _, priority -> CourseOperateResult(priority != null, if (priority == null) "本轮不接受选课" else "成功") }
            val single = assertNotNull(f.workspace.submit(listOf(f.item(course)), drop = false))
            assertFalse(single.preference)
            assertEquals(0, single.successCount)
            assertEquals("本轮不接受选课", single.results.single().message)
            assertNull(f.selectCalls.single().third)
            assertFalse(course.id in f.workspace.state.value.selectedIds)

            f.workspace.toggleFavorite(course, category.name)
            f.workspace.setPreferenceMode(true)
            val favorite = f.workspace.state.value.favorites.single()
            f.workspace.togglePending(f.item(favorite.course), drop = false)
            f.workspace.setPriority(course.id, 2)
            val batch = assertNotNull(f.workspace.submit(f.workspace.state.value.pendingSelect, drop = false))
            assertTrue(batch.preference)
            assertEquals(1, batch.successCount)
            assertEquals(Triple(course.id, category, CourseSelectPriority.Second), f.selectCalls.last())
            assertFalse(course.id in f.workspace.state.value.selectedIds)
        }
    }

    @Test
    fun priorityParametersReachApiWithoutPretendingToWinLottery() = runBlocking {
        workspaceFixture { f ->
            f.workspace.setPreferenceMode(true)
            val first = f.item(f.available[0]).copy(courseCode = "SAME")
            val second = f.item(f.available[1]).copy(courseCode = "SAME")
            f.workspace.togglePending(first, false); f.workspace.togglePending(second, false)
            assertEquals(listOf(1, 2), f.workspace.state.value.pendingSelect.map { it.priority })
            f.workspace.setPriority(second.id, 3)
            val before = f.workspace.state.value.selectedIds
            val report = f.workspace.submit(f.workspace.state.value.pendingSelect, false)!!
            assertTrue(report.preference)
            assertEquals(
                listOf(CourseSelectPriority.First, CourseSelectPriority.Third),
                f.selectCalls.map { it.third })
            assertEquals(before, f.workspace.state.value.selectedIds)
            assertEquals(2, f.workspace.state.value.submittedPreferences.size)
            assertFailsWith<IllegalArgumentException> {
                f.workspace.submit(listOf(first.copy(id = "another", priority = 1)), false)
            }
            assertEquals(2, f.selectCalls.size)
        }
    }

    @Test
    fun dropBatchKeepsFailedCourseAndConfirmedNavigationReturnsToList() = runBlocking {
        workspaceFixture { f ->
            val selected = requireNotNull(f.overview.selectedCourses).take(2)
            val items = selected.map { it.record().detail.cartItem()!! }
            f.drop = { id ->
                if (id == selected.last().id) CourseOperateResult(
                    false,
                    "退课时段未开放"
                ) else f.demo.courseSystem.dropCourse(id)
            }
            items.forEach { f.workspace.togglePending(it, true) }
            val report = f.workspace.submit(items, true)!!
            assertEquals(1, report.successCount)
            assertEquals(listOf(items.last()), f.workspace.state.value.pendingDrop)
            assertFalse(items.first().id in f.workspace.state.value.selectedIds)
            assertTrue(items.last().id in f.workspace.state.value.selectedIds)
            val detail = AdaptiveStudyDetailRoute(items.first().detail)
            val operation = CourseOperationRoute(
                CourseOperation.Drop,
                items.first().id,
                items.first().name,
                items = items,
                ownerKey = f.workspace.state.value.key
            )
            assertEquals(
                operation,
                Json.decodeFromString<CourseOperationRoute>(Json.encodeToString(operation))
            )
            val stack = mutableListOf<androidx.navigation3.runtime.NavKey>(
                CourseSelectionRoute,
                detail,
                operation
            )
            stack.removeLast() // 取消确认保留详情。
            assertEquals(detail, stack.last())
            stack.add(operation); stack.finishCourseOperation()
            assertEquals(listOf<androidx.navigation3.runtime.NavKey>(CourseSelectionRoute), stack)
        }
    }

    @Test
    fun semesterIsExplicitEvenWhenRoundIdsAreReusedAndExpiredFavoritesAreNotDeletedAutomatically() =
        runBlocking {
            workspaceFixture { f ->
                val past = f.overview.copy(
                    entrance = f.overview.entrance.copy(
                        semester = f.overview.entrance.semester.previous(),
                        endTime = kotlinx.datetime.LocalDateTime(2000, 1, 1, 0, 0)
                    )
                )
                f.workspace.activate(past)
                f.workspace.toggleFavorite(f.available[0], CourseSelectCategory.General.name)
                val oldKey = f.workspace.state.value.key
                assertTrue(f.workspace.state.value.expired)
                assertEquals(1, f.workspace.state.value.favorites.size)
                f.workspace.activate(f.overview)
                assertNotEquals(oldKey, f.workspace.state.value.key)
                assertTrue(f.workspace.state.value.favorites.isEmpty())
                assertEquals(1, f.workspace.state.value.archived.size)
                assertTrue(f.workspace.state.value.archived.single().scope.isExpired())
                assertFailsWith<IllegalStateException> {
                    f.workspace.submit(
                        listOf(f.item(f.available[0])),
                        false,
                        oldKey
                    )
                }
                assertTrue(f.selectCalls.isEmpty())
                assertEquals(1, f.workspace.clearExpiredFavorites())
                assertTrue(f.workspace.state.value.archived.isEmpty())
            }
        }

    @Test
    fun expiryBlocksOldTeachingIdsAndCleanupOnlyTouchesCurrentAccount() = runBlocking {
        workspaceFixture { f ->
            f.session.userId.value = "other"
            f.workspace.activate(f.overview)
            f.workspace.toggleFavorite(f.available[0], CourseSelectCategory.General.name)
            f.session.userId.value = "demo"
            f.workspace.activate(f.overview)
            f.workspace.toggleFavorite(f.available[1], CourseSelectCategory.General.name)
            f.workspace.activate(
                f.overview.copy(
                    entrance = f.overview.entrance.copy(
                        endTime = kotlinx.datetime.LocalDateTime(
                            2000,
                            1,
                            1,
                            0,
                            0
                        )
                    )
                )
            )
            assertTrue(f.workspace.state.value.expired)
            assertFailsWith<IllegalStateException> {
                f.workspace.submit(
                    listOf(f.item(f.available[1])),
                    false
                )
            }
            assertTrue(f.selectCalls.isEmpty())
            assertEquals(0, f.workspace.clearExpiredFavorites())
            assertEquals(f.available[1], f.workspace.state.value.favorites.single().course)
            f.session.userId.value = "other"
            f.workspace.activate(f.overview)
            assertEquals(1, f.workspace.state.value.favorites.size)
        }
    }

    @Test
    fun selectAndDropStartAllUniqueRequestsBeforeAnyReplyAndReportInInputOrder() = runBlocking {
        for (drop in listOf(false, true)) workspaceFixture { f ->
            withTimeout(5_000) {
                val items = List(10) { f.item(f.available.first()).copy(id = "class-$it") }
                val started = List(items.size) { CompletableDeferred<Unit>() }
                val release = List(items.size) { CompletableDeferred<Unit>() }
                suspend fun request(id: String): CourseOperateResult {
                    val index = items.indexOfFirst { it.id == id }
                    assertTrue(started[index].complete(Unit))
                    release[index].await()
                    if (index == 1) error("请求失败")
                    return CourseOperateResult(true)
                }
                f.select = { id, _, _ -> request(id) }
                f.drop = { request(it) }
                val batch = async { f.workspace.submit(items + items.first(), drop)!! }
                val _ = started.awaitAll()
                assertEquals(0, f.workspace.state.value.completed)
                release[1].complete(Unit)
                val _ = f.workspace.state.first { it.completed == 1 }
                release.forEach { it.complete(Unit) }
                val report = batch.await()
                assertEquals(items, report.results.map { it.item })
                assertEquals(items.indices.map { it != 1 }, report.results.map { it.success })
                val state = f.workspace.state.value
                assertEquals(items.size, state.completed)
                assertEquals(items.filterIndexed { i, _ -> i != 1 }.associate { it.id to !drop }, state.selectionOverrides)
            }
        }
    }

    @Test
    fun accountSwitchStopsRemainingRequestsAndResultsDoNotLeakToNewAccount() = runBlocking {
        workspaceFixture { f ->
            coroutineScope {
                val started = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                f.select = { _, _, _ ->
                    if (f.selectCalls.size == 5) {
                        f.session.userId.value = "other"
                        started.complete(Unit)
                    }
                    release.await()
                    CourseOperateResult(true, "成功")
                }
                val items = List(6) { f.item(f.available.first()).copy(id = "class-$it") }
                val batch = async { f.workspace.submit(items, false) }
                withTimeout(5_000) { started.await() }
                assertNull(f.workspace.submit(listOf(f.item(f.available[2])), false))
                f.workspace.activate(f.overview)
                release.complete(Unit)
                val report = assertNotNull(batch.await())
                assertEquals(5, f.selectCalls.size)
                assertFalse(report.results.last().success)
                assertTrue(f.workspace.state.value.selectionOverrides.isEmpty())
                assertNull(f.workspace.state.value.report)
                assertFalse(f.workspace.state.value.running)
            }
        }
    }
}

private class WorkspaceFixture(val db: AppDatabase) {
    val preferences = AppPreferenceRepository(db)
    val mode = DemoModeRepository(preferences)
    val session = WorkspaceSession()
    val demo = MockAcademicAffairs(0, 0)
    val selectCalls = mutableListOf<Triple<String, CourseSelectCategory, CourseSelectPriority?>>()
    var select: suspend (String, CourseSelectCategory, CourseSelectPriority?) -> CourseOperateResult =
        { _, _, _ -> CourseOperateResult(true, "成功") }
    var drop: suspend (String) -> CourseOperateResult = { demo.courseSystem.dropCourse(it) }
    var search: suspend (CourseSearchParam) -> CourseSearchResponse = { demo.courseSystem.searchCourses(it) }
    val service = object : AcademicAffairs by demo {
        override val courseSystem = object : AcademicAffairs.CourseSystem by demo.courseSystem {
            override suspend fun searchCourses(params: CourseSearchParam) = search(params)
            override suspend fun selectCourse(
                id: String,
                category: CourseSelectCategory,
                priority: CourseSelectPriority?
            ): CourseOperateResult {
                selectCalls.add(Triple(id, category, priority)); return select(
                    id,
                    category,
                    priority
                )
            }

            override suspend fun dropCourse(id: String) = drop(id)
        }
    }
    val repository = CourseSelectionRepository(service, session, memoryAcademicSnapshots())
    val workspace = newWorkspace()
    lateinit var overview: CourseSelectionOverview
    lateinit var available: List<SelectableCourse>
    fun newWorkspace() = CourseSelectionWorkspace(preferences, session, mode, repository)
    fun item(course: SelectableCourse) =
        course.record(CourseSelectCategory.General).detail.cartItem()!!

    suspend fun favoriteItems(vararg ids: String) = ids.map { id ->
        val course = available.first().copy(id = id, courseId = id, semesterId = null)
        workspace.toggleFavorite(course, CourseSelectCategory.General.name)
        item(course)
    }

    suspend fun initialize() {
        mode.setEnabled(true)
        overview = CourseSelectionOverview(repository.enterRound(), repository.getCredits(), repository.getSelected())
        available = repository.searchPage("").items.filter { !it.isSelected }
        check(available.size >= 3)
        workspace.activate(overview)
    }
}

private suspend fun workspaceFixture(block: suspend (WorkspaceFixture) -> Unit) {
    val file = Files.createTempFile("course-workspace-", ".db")
    val db = Room.databaseBuilder<AppDatabase>(file.toString()).setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO).build()
    try {
        val f = WorkspaceFixture(db); f.initialize(); block(f)
    } finally {
        db.close(); file.deleteIfExists()
    }
}

private class WorkspaceSession : SessionManager {
    override val userId = MutableStateFlow<String?>("demo")
    override val state = MutableStateFlow<SessionState>(SessionState.Active)
    override val accounts = MutableStateFlow(emptyList<Account>())
    override suspend fun awaitLogin() = false
    override suspend fun getCaptcha(): ByteArray = error("unused")
    override suspend fun signIn(request: LoginRequest) = SignInResult.Complete
    override suspend fun login(
        userId: String,
        password: String,
        secondClassroomPassword: String,
        captcha: String
    ) = Unit

    override suspend fun autoLogin() = Unit
    override suspend fun switchAccount(userId: String) = Unit
    override suspend fun deleteAccount(userId: String) = Unit
    override suspend fun refresh() = Unit
    override suspend fun logout() = Unit
}
