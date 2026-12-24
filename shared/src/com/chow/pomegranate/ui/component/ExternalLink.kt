package com.chow.pomegranate.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import com.chow.pomegranate.Res
import com.chow.pomegranate.browser_open_failed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun rememberExternalLinkOpener(): (String) -> Unit {
    val handler = LocalUriHandler.current
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val message = stringResource(Res.string.browser_open_failed)
    return remember(handler, snackbar, scope, message) {
        { url ->
            try {
                handler.openUri(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                scope.launch { snackbar.showSnackbar(message) }
            }
        }
    }
}
