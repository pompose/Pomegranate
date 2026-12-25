package com.chow.pomegranate.ui.screen.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import com.chow.pomegranate.*
import com.chow.pomegranate.repository.AccountNicknameRepository
import com.chow.pomegranate.repository.accountNicknameKey
import com.chow.pomegranate.session.Account
import com.chow.pomegranate.ui.navigation.LocalBackStack
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Serializable
internal data class AccountBatchDeleteRoute(val ids: List<String>, val isDemo: Boolean) : NavKey

internal data class AccountDeleteResult(val count: Int, val failed: List<String>)

internal fun selectableAccountIds(accounts: List<Account>, currentId: String?, isDemo: Boolean): Set<String> =
    accounts.filter { !it.isActive && it.userId != currentId && it.isDemo == isDemo }
        .mapTo(linkedSetOf()) { it.userId }

@Composable
internal fun AccountBatchDeleteDialog(
    route: AccountBatchDeleteRoute,
    viewModel: AccountViewModel = koinViewModel(),
) {
    val stack = LocalBackStack.current
    val results = LocalResultEventBus.current
    val deleting by viewModel.deleting.collectAsState()
    val nicknames by koinInject<AccountNicknameRepository>().names.collectAsState(initial = emptyMap())
    val ids = remember(route) { route.ids.distinct() }
    fun dismiss() {
        if (!viewModel.deleting.value && stack.lastOrNull() == route) stack.removeLastOrNull()
    }

    AlertDialog(
        onDismissRequest = ::dismiss,
        properties = DialogProperties(dismissOnBackPress = !deleting, dismissOnClickOutside = !deleting),
        icon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(Res.string.delete_selected_accounts)) },
        text = {
            Column(
                Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(
                    if (route.isDemo) Res.string.confirm_delete_demo_accounts else Res.string.confirm_delete_saved_accounts,
                    ids.size,
                ))
                for (id in ids) {
                    val nickname = nicknames[accountNicknameKey(id, route.isDemo)]
                    Text(if (nickname.isNullOrBlank() || nickname == id) id else "$nickname · $id",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !deleting && ids.isNotEmpty(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = {
                    viewModel.deleteSelected(route) { result ->
                        if (stack.lastOrNull() == route) {
                            results.sendResult(result)
                            stack.removeLastOrNull()
                        }
                    }
                },
            ) { Text(stringResource(if (deleting) Res.string.processing else Res.string.delete)) }
        },
        dismissButton = {
            TextButton(enabled = !deleting, onClick = ::dismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
