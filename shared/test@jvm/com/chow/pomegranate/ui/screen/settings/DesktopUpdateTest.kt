package com.chow.pomegranate.ui.screen.settings

import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.chow.pomegranate.Res
import com.chow.pomegranate.already_up_to_date
import com.chow.pomegranate.update_release_info_failed
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.open_installer_file
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.service.update.AppUpdates
import com.chow.pomegranate.service.update.DesktopDistribution
import com.chow.pomegranate.service.update.PROJECT_URL
import com.chow.pomegranate.service.update.SelfUpdate
import com.chow.pomegranate.service.update.UPDATE_API
import com.chow.pomegranate.service.update.UpdateInstaller
import com.chow.pomegranate.service.update.UpdatePackage
import com.chow.pomegranate.service.update.UpdateTarget
import com.chow.pomegranate.update_install_failed
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.io.files.Path

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopUpdateTest {
    @Test
    fun checkingInSettingsOnlyOpensDetailsForAnAvailableUpdate() = runTest {
        withUpdater(UpdateTarget.MacArm64) {
            releaseStatus = HttpStatusCode.Forbidden
            val model = start()
            assertEquals(Res.string.update_release_info_failed, model.checkFromSettings(this))
            assertNull(model.state.value)
            releaseStatus = HttpStatusCode.NotFound
            assertEquals(Res.string.already_up_to_date, model.checkFromSettings(this))
            assertNull(model.state.value)
            releaseStatus = HttpStatusCode.OK
            assertNull(model.checkFromSettings(this))
            assertIs<AppUpdateState.Available>(model.state.value)
            assertFalse(model.takeStartupPrompt())
            assertTrue(requests.isEmpty())
        }
    }

    @Test
    fun startupOnlyPromptsAndDownloadAndReplacementRequireSeparateActions() = runTest {
        for (distribution in DesktopDistribution.entries) {
            withUpdater(distribution.target) {
                val model = start()
                assertTrue(model.takeStartupPrompt())
                assertTrue(requests.isEmpty())
                model.openUpdate(this)
                assertTrue(requests.isEmpty())
                download(model)
                val ready = model.state.filterIsInstance<AppUpdateState.Ready>().first()
                assertTrue(model.takeInstallPrompt())
                assertEquals(listOf(ready.asset.url), requests)
                assertTrue(ready.asset.name.endsWith(target.packageSuffixes.first()))
                assertFalse(restarted)
                model.openInstaller(this, restart = true)
                restartSignal.await()
                assertTrue(restarted)

                // A failed installation can restart the old version, but must never loop.
                restarted = false
                val restored = start()
                assertEquals(Res.string.update_install_failed, assertIs<AppUpdateState.Ready>(restored.state.value).error)
                assertFalse(restarted)
                assertEquals(1, requests.size)
            }
        }
    }

    @Test
    fun disablingOrSkippingSuppressesThePrompt() = runTest {
        withUpdater(UpdateTarget.MacArm64) {
            for ((key, value) in listOf(
                PreferenceKeys.STARTUP_UPDATE_PROMPTS to "false",
                PreferenceKeys.SKIPPED_UPDATE_VERSIONS to VERSION,
            )) {
                preferences.set(key, value)
                val model = start()
                assertIs<AppUpdateState.Available>(model.state.value)
                assertFalse(model.takeStartupPrompt())
                assertTrue(requests.isEmpty())
                preferences.remove(key)
            }
        }
    }

    @Test
    fun laterKeepsThePackageWithoutInstallingOrDownloadingItAgain() = runTest {
        withUpdater(UpdateTarget.WindowsPortableX64) {
            val model = start()
            download(model)
            val ready = model.state.filterIsInstance<AppUpdateState.Ready>().first()
            val dismissed = CompletableDeferred<Unit>()
            model.postponeStartupPrompt(skipVersion = false) { dismissed.complete(Unit) }
            dismissed.await()
            val restored = start()
            assertFalse(restored.takeStartupPrompt())
            assertEquals(ready.path, assertIs<AppUpdateState.Ready>(restored.state.value).path)
            assertEquals(1, requests.size)
            assertFalse(restarted)
        }
    }

    @Test
    fun explicitPauseSurvivesRestartAndCancelDoesNotDownloadAgain() = runTest {
        withUpdater(UpdateTarget.MacArm64) {
            holdDownload = true
            val model = start()
            download(model)
            requestStarted.await()
            model.pauseDownload(this)
            val _ = model.state.filterIsInstance<AppUpdateState.Paused>().first()
            val restored = start()
            assertIs<AppUpdateState.Paused>(restored.state.value)
            restored.cancelDownload(this)
            val _ = restored.state.filterIsInstance<AppUpdateState.Available>().first()
            assertIs<AppUpdateState.Available>(start().state.value)
            assertEquals(1, requests.size)
        }
    }

    @Test
    fun changedFileCannotBeInstalled() = runTest {
        withUpdater(UpdateTarget.LinuxX64) {
            val model = start()
            download(model)
            val ready = model.state.filterIsInstance<AppUpdateState.Ready>().first()
            java.io.File(ready.path.toString()).writeText("wrong")
            model.openInstaller(this, restart = true)
            val _ = model.state.filterIsInstance<AppUpdateState.Available>().first()
            assertFalse(restarted)
        }
    }

    private suspend fun TestScope.withUpdater(target: UpdateTarget, block: suspend Fixture.() -> Unit) {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val db = Room.inMemoryDatabaseBuilder<AppDatabase>()
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(dispatcher)
            .build()
        val fixture = Fixture(target, AppPreferenceRepository(db))
        try {
            fixture.block()
        } finally {
            fixture.close()
            db.close()
            Dispatchers.resetMain()
        }
    }

    private class Fixture(
        override val target: UpdateTarget,
        val preferences: AppPreferenceRepository,
    ) : UpdateInstaller, SelfUpdate {
        private val folder = Files.createTempDirectory("desktop-update").toFile()
        override val directory = Path(folder.path)
        override val packageSuffix = target.packageSuffixes.first()
        override val selfUpdate get() = this
        override val openLabel = Res.string.open_installer_file
        var releaseStatus = HttpStatusCode.OK
        var holdDownload = false
        val requestStarted = CompletableDeferred<Unit>()
        val restartSignal = CompletableDeferred<Unit>()
        var restarted = false
        val requests = mutableListOf<String>()
        private val models = mutableListOf<AppUpdateViewModel>()
        private val bytes = "valid".encodeToByteArray()
        private val digest = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        private val assets = DesktopDistribution.entries.joinToString { distribution ->
            val name = "Pomegranate-$VERSION-${distribution.target.packageSuffixes.first()}"
            val url = "$PROJECT_URL/releases/download/v$VERSION/$name"
            """{"name":"$name","size":5,"digest":"sha256:$digest","browser_download_url":"$url"}"""
        }
        private val updates = AppUpdates(HttpClient(MockEngine) {
            engine {
                addHandler {
                    val url = it.url.toString()
                    if (url == UPDATE_API) {
                        respond("""{"tag_name":"v$VERSION","assets":[$assets]}""", status = releaseStatus)
                    } else {
                        requests += url
                        requestStarted.complete(Unit)
                        if (holdDownload) awaitCancellation()
                        respond(bytes)
                    }
                }
            }
        })

        suspend fun start(): AppUpdateViewModel {
            val model = AppUpdateViewModel(preferences, updates)
            models += model
            model.checkAtStartup(this)
            val _ = model.latestResolved.first { it }
            return model
        }

        fun download(model: AppUpdateViewModel) {
            val available = assertIs<AppUpdateState.Available>(model.state.value)
            model.download(available.update.packages.first(), this)
        }

        override suspend fun restart(path: Path, asset: UpdatePackage) {
            restarted = true
            restartSignal.complete(Unit)
        }

        override suspend fun open(path: Path) = error("Unexpected manual installation")

        fun close() {
            models.forEach { it.viewModelScope.cancel() }
            updates.close()
            folder.deleteRecursively()
        }
    }

    private companion object {
        const val VERSION = "200.0.0"
    }
}
