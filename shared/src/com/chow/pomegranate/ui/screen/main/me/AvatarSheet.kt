package com.chow.pomegranate.ui.screen.main.me

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.chow.pomegranate.*
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.ui.component.LocalAppCoroutineScope
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.annotation.KoinViewModel

@Composable
internal fun AvatarSheet(
    onSaved: () -> Unit,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    headerAction: (@Composable () -> Unit)? = null,
    identity: (@Composable () -> Unit)? = null,
    onEditNickname: (() -> Unit)? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val avatar by rememberLocalAvatar()
    val editor = rememberAvatarEditor(snackbar, onSaved = onSaved)
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                AvatarPortrait(avatar, Modifier.size(120.dp).avatarClick(!editor.saving, editor.pick))
                if (headerAction != null) Box(Modifier.align(Alignment.TopEnd)) { headerAction() }
            }
            if (identity != null) {
                Spacer(Modifier.height(12.dp))
                identity()
            }
            Spacer(Modifier.height(if (identity == null) 24.dp else 18.dp))
            AvatarEditButtons(editor, avatar != null, onEditNickname)
            actions?.invoke(this)
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

@KoinViewModel
class AvatarEditorViewModel(private val preferenceRepository: AppPreferenceRepository) : ViewModel() {
    fun saveAvatar(uri: String?, onResult: (Throwable?) -> Unit) {
        viewModelScope.launch {
            val result = com.chow.pomegranate.utils.runSuspendCatching {
                val previous = preferenceRepository.get(PreferenceKeys.LOCAL_AVATAR_URI)
                preferenceRepository.set(PreferenceKeys.LOCAL_AVATAR_URI, uri)
                if (previous != null && previous != uri) deleteLocalAvatar(previous)
            }
            onResult(result.exceptionOrNull())
        }
    }
}

internal class AvatarEditor(val saving: Boolean, val pick: () -> Unit, val restore: () -> Unit)

@Composable
internal fun rememberAvatarEditor(
    snackbar: SnackbarHostState,
    onSaved: () -> Unit = {},
    successHost: SnackbarHostState = LocalSnackbarHostState.current,
    viewModel: AvatarEditorViewModel = koinViewModel(),
): AvatarEditor {
    val scope = rememberCoroutineScope()
    val feedback = LocalAppCoroutineScope.current ?: scope
    val changed = stringResource(Res.string.avatar_changed)
    val restored = stringResource(Res.string.avatar_restored)
    val failed = stringResource(Res.string.avatar_save_failed)
    var saving by remember { mutableStateOf(false) }

    fun reportError(message: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }

    fun save(uri: String?) {
        if (saving) return
        saving = true
        viewModel.saveAvatar(uri) { failure ->
            saving = false
            if (failure != null) {
                reportError(failed)
            } else {
                onSaved()
                feedback.launch { successHost.showSnackbar(if (uri == null) restored else changed) }
            }
        }
    }

    val picker = rememberAvatarPicker { result ->
        when (result) {
            is AvatarPickResult.Selected -> save(result.localUri)
            is AvatarPickResult.Failed -> reportError(result.message)
            is AvatarPickResult.Unavailable -> reportError(result.message)
        }
    }
    return AvatarEditor(saving, picker, restore = { save(null) })
}

@Composable
internal fun AvatarEditButtons(
    editor: AvatarEditor,
    hasAvatar: Boolean,
    onEditNickname: (() -> Unit)?,
    minHeight: Dp = 50.dp,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 312.dp || LocalDensity.current.fontScale > 1.25f
        val buttons: @Composable (Modifier) -> Unit = { modifier ->
            Button(
                onClick = editor.pick, enabled = !editor.saving,
                modifier = modifier.heightIn(min = minHeight),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.change_avatar))
            }
            if (onEditNickname != null) FilledTonalButton(
                onClick = onEditNickname, enabled = !editor.saving,
                modifier = modifier.heightIn(min = minHeight),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.edit_nickname))
            }
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons(Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            buttons(Modifier.weight(1f))
        }
    }
    if (hasAvatar) {
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = editor.restore, enabled = !editor.saving, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.restore_default_avatar))
        }
    }
}

@Composable
internal fun rememberLocalAvatar(): State<String?> {
    val preferences = koinInject<AppPreferenceRepository>()
    return remember(preferences) { preferences.observe(PreferenceKeys.LOCAL_AVATAR_URI) }
        .collectAsState(initial = null)
}

@Composable
internal fun AvatarPortrait(avatar: String?, modifier: Modifier = Modifier) {
    val logo = painterResource(Res.drawable.ic_logo)
    AsyncImage(
        model = avatar,
        contentDescription = stringResource(Res.string.avatar),
        fallback = logo,
        error = logo,
        placeholder = logo,
        contentScale = ContentScale.Crop,
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .13f), CircleShape)
            .padding(4.dp).clip(CircleShape),
    )
}

@Composable
internal fun Modifier.avatarClick(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) .94f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "Avatar press",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(
        interactionSource = interactions,
        indication = null,
        enabled = enabled,
        role = Role.Button,
        onClickLabel = stringResource(Res.string.change_avatar),
        onClick = onClick,
    )
}
