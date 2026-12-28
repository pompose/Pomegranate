package com.chow.pomegranate.ui.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.chow.pomegranate.Res
import com.chow.pomegranate.clipboard_copy_failed
import com.chow.pomegranate.copy_link
import com.chow.pomegranate.link_copied
import com.chow.pomegranate.share_link
import com.chow.pomegranate.share_link_failed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal expect fun rememberLinkSharer(): suspend (String) -> Unit

@Composable
internal fun ShareLinkButton(url: String, modifier: Modifier = Modifier) {
    val share = rememberLinkSharer()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbarHostState.current
    val copied = stringResource(Res.string.link_copied)
    val failed = stringResource(if (shareViaClipboard) Res.string.clipboard_copy_failed else Res.string.share_link_failed)
    IconButton(
        onClick = {
            scope.launch {
                try {
                    share(url)
                    if (shareViaClipboard) snackbar.showSnackbar(copied)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    snackbar.showSnackbar(failed)
                }
            }
        },
        modifier = modifier,
        enabled = url.isNotBlank(),
    ) {
        Icon(
            imageVector = if (shareViaClipboard) Icons.Rounded.ContentCopy else Icons.Rounded.Share,
            contentDescription = stringResource(if (shareViaClipboard) Res.string.copy_link else Res.string.share_link),
        )
    }
}
