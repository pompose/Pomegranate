package com.chow.pomegranate.ui.screen.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.navigation3.runtime.NavKey
import com.chow.pomegranate.*
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.session.LoginTarget
import com.chow.pomegranate.ui.screen.login.PasswordUpdateRoute
import com.chow.pomegranate.ui.component.PomSettingRow
import com.chow.pomegranate.ui.screen.main.me.AvatarSheet
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountActionsSheet(
    userId: String,
    account: Account?,
    nickname: String,
    currentId: String?,
    snackbar: SnackbarHostState,
    onDismiss: () -> Unit,
    onSwitch: () -> Unit,
    onNavigate: (NavKey) -> Unit,
) {
    val current = currentId == userId
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        sheetMaxWidth = 560.dp,
        containerColor = colors.surface,
    ) {
        AvatarSheet(
            onSaved = onDismiss,
            snackbar = snackbar,
            headerAction = {
                if (account != null) IconButton(
                    onClick = { onNavigate(AccountConfirmRoute(userId, account.isDemo)) },
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(Res.string.delete_account),
                        tint = colors.error,
                    )
                }
            },
            identity = {
                Text(
                    nickname.ifBlank { userId }, style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (nickname.isNotBlank() && nickname != userId) {
                    Text(userId, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                if (account != null) Text(
                    account.target.serviceLabel(), Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.labelMedium, color = colors.primary,
                )
            },
            onEditNickname = account?.let {
                { onNavigate(AccountNicknameRoute(userId, it.isDemo, nickname)) }
            },
            actions = {
                if (account != null) Spacer(Modifier.height(16.dp))
                if (!current && account != null) {
                    Button(onClick = onSwitch, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(
                            stringResource(if (currentId == null) Res.string.login else Res.string.switch_account),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                } else if (current && account?.isActive == true) {
                    AccountPasswordActions(account, onNavigate)
                }
                // 未保存的临时账号也可以退出。
                if (current) {
                    Spacer(Modifier.height(16.dp))
                    AccountLogoutButton(
                        onClick = { onNavigate(AccountConfirmRoute()) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    )
                }
            },
        )
    }
}

@Composable
internal fun AccountPasswordActions(account: Account, onNavigate: (NavKey) -> Unit, room: Float = 0f) {
    val row = Modifier.heightIn(min = lerp(64.dp, 84.dp, room))
    Column(verticalArrangement = Arrangement.spacedBy(lerp(8.dp, 16.dp, room))) {
        if (account.target.academic) PomSettingRow(
            stringResource(Res.string.update_academic_password), Icons.Rounded.School, 0, row,
        ) {
            onNavigate(PasswordUpdateRoute(account.userId, LoginTarget.Academic, account.isDemo))
        }
        if (account.target.secondClassroom) PomSettingRow(
            stringResource(Res.string.update_second_classroom_password), Icons.Rounded.Groups, 2, row,
        ) {
            onNavigate(PasswordUpdateRoute(account.userId, LoginTarget.SecondClassroom, account.isDemo))
        }
    }
}

@Composable
internal fun AccountLogoutButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
        border = BorderStroke(1.dp, if (enabled) colors.error.copy(alpha = .55f) else colors.outlineVariant),
    ) {
        Text(stringResource(Res.string.logout), style = MaterialTheme.typography.titleMedium)
    }
}
