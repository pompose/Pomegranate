package com.chow.pomegranate

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.DatabaseFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.currentKoinScope

/** 语言、主题和账号都依赖数据库。先完成一次只读访问，失败时不启动下游订阅。 */
@Composable
internal fun DatabaseStartup(onFailureShown: () -> Unit, content: @Composable () -> Unit) {
    if (LocalInspectionMode.current) {
        content()
        return
    }
    val scope = currentKoinScope()
    var attempt by remember(scope) { mutableIntStateOf(0) }
    var ready by remember(scope) { mutableStateOf(false) }
    var failure by remember(scope, attempt) { mutableStateOf<DatabaseFailure?>(null) }
    LaunchedEffect(scope, attempt) {
        try {
            withContext(Dispatchers.Default) {
                scope.get<AppDatabase>().preferenceDao().checkReady()
            }
            ready = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = DatabaseFailure.classify(error)
        }
    }
    if (ready) {
        content()
        return
    }
    val reason = failure ?: return
    SideEffect(onFailureShown)
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(Res.string.database_unavailable), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(when (reason) {
                    DatabaseFailure.Storage -> Res.string.database_storage
                    DatabaseFailure.Busy -> Res.string.database_busy
                    DatabaseFailure.Migration -> Res.string.database_migration
                    DatabaseFailure.Corrupt -> Res.string.database_corrupt
                    DatabaseFailure.Unknown -> Res.string.database_unknown
                }))
                Button(onClick = { attempt++ }) { Text(stringResource(Res.string.retry)) }
            }
        }
    }
}
