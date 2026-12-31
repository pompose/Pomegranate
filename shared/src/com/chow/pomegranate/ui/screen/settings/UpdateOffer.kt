package com.chow.pomegranate.ui.screen.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.BuildConfig
import com.chow.pomegranate.Res
import com.chow.pomegranate.current_version_short
import com.chow.pomegranate.download_update
import com.chow.pomegranate.download_windows_portable
import com.chow.pomegranate.later
import com.chow.pomegranate.new_version_title
import com.chow.pomegranate.service.update.AppUpdate
import com.chow.pomegranate.service.update.UpdatePackage
import com.chow.pomegranate.skip_version
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import com.chow.pomegranate.view_release_page
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun UpdateOffer(
    update: AppUpdate,
    automatic: Boolean,
    onPostpone: (skipVersion: Boolean) -> Unit,
    onOpenRelease: (String) -> Unit,
    onDownload: ((UpdatePackage) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val short = height < 500.dp * density.fontScale
    val asset = update.packages.firstOrNull()?.takeIf { onDownload != null }
    val portable = update.packages.drop(1).firstOrNull { it.portable }
    val inlineActions = short && automatic && with(density) {
        LocalWindowInfo.current.containerSize.width.toDp() >= 500.dp * fontScale
    }
    Column(
        modifier.fillMaxWidth().heightIn(max = height * if (short) .9f else .8f)
            .padding(horizontal = 22.dp).padding(bottom = if (automatic && !inlineActions) 4.dp else 12.dp),
    ) {
        UpdateOfferHeader(update.release.tag, asset?.let { updateSize(it.bytes) }, short)
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
        ) {
            ReleaseNotes(update.release.notes, onOpenRelease)
            if (portable != null && onDownload != null) {
                TextButton(onClick = { onDownload(portable) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(Res.string.download_windows_portable))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = if (short) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (inlineActions) PostponeButtons(onPostpone, Modifier.weight(1.2f))
            Button(
                onClick = {
                    if (asset != null && onDownload != null) onDownload(asset)
                    else onOpenRelease(update.release.page)
                },
                modifier = Modifier.weight(1f).heightIn(min = if (short) 44.dp else 52.dp),
            ) {
                Icon(
                    if (asset != null) Icons.Rounded.Download else Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null, modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(if (asset != null) Res.string.download_update else Res.string.view_release_page),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        if (automatic && !inlineActions) PostponeButtons(onPostpone, Modifier.fillMaxWidth())
    }
}

@Composable
private fun PostponeButtons(onPostpone: (Boolean) -> Unit, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onPostpone(true) }, modifier = Modifier.weight(1f)) {
            Text(stringResource(Res.string.skip_version), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { onPostpone(false) }, modifier = Modifier.weight(1f)) {
            Text(stringResource(Res.string.later))
        }
    }
}

@Composable
private fun UpdateOfferHeader(tag: String, size: String?, short: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(bottom = if (short) 6.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressiveIconBadge(
            Icons.Rounded.RocketLaunch, variant = 3, pressed = false, modifier = Modifier.size(if (short) 42.dp else 60.dp),
            iconSize = if (short) 22.dp else 30.dp, containerColor = colors.primary, contentColor = colors.onPrimary,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tag, modifier = Modifier.semantics { heading() },
                    style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Surface(shape = CircleShape, color = colors.primaryContainer) {
                    Text(
                        stringResource(Res.string.new_version_title),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Text(
                listOfNotNull(stringResource(Res.string.current_version_short, BuildConfig.versionName), size)
                    .joinToString(" · "),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
