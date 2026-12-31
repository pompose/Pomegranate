package com.chow.pomegranate.ui.screen.account

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.result.LocalResultEventBus
import com.chow.pomegranate.Res
import com.chow.pomegranate.edit_nickname
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.nickname
import com.chow.pomegranate.nickname_default_hint
import com.chow.pomegranate.nickname_hint
import com.chow.pomegranate.nickname_save_failed
import com.chow.pomegranate.nickname_account_removed
import com.chow.pomegranate.repository.AccountNicknameRepository
import com.chow.pomegranate.save
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.annotation.KoinViewModel

@Serializable
data class AccountNicknameRoute(
    val userId: String,
    val isDemo: Boolean = false,
    val nickname: String = "",
    val draftForLogin: Boolean = false,
) : NavKey

internal data class LoginNicknameDraft(val userId: String, val nickname: String)

@KoinViewModel
class AccountNicknameViewModel(
    private val repository: AccountNicknameRepository,
    private val session: SessionManager
) : ViewModel() {
    fun save(route: AccountNicknameRoute, nickname: String, onResult: (StringResource?) -> Unit) {
        viewModelScope.launch {
            try {
                if (session.accounts.value.none { it.userId == route.userId && it.isDemo == route.isDemo }) {
                    onResult(Res.string.nickname_account_removed)
                    return@launch
                }
                repository.save(route.userId, route.isDemo, nickname)
                onResult(null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onResult(Res.string.nickname_save_failed)
            }
        }
    }
}

@Composable
internal fun AccountNicknameSheet(
    route: AccountNicknameRoute,
    viewModel: AccountNicknameViewModel = koinViewModel()
) {
    val language = LocalAppLanguage.current
    val stack = LocalBackStack.current
    val results = LocalResultEventBus.current
    var name by rememberSaveable { mutableStateOf(route.nickname) }
    var saving by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val label = stringResource(Res.string.nickname)
    fun save() {
        if (saving) return
        saving = true
        if (route.draftForLogin) {
            results.sendResult(LoginNicknameDraft(route.userId, name.trim()))
            stack.removeLastOrNull()
            return
        }
        viewModel.save(route, name) { failure ->
            saving = false
            if (failure == null) stack.removeLastOrNull()
            else scope.launch {
                snackbar.showSnackbar(language.text(failure))
            }
        }
    }
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom))
                .padding(horizontal = 24.dp).padding(bottom = 20.dp),
        ) {
            Text(
                stringResource(Res.string.edit_nickname),
                modifier = Modifier.padding(bottom = 18.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            PomTextField(
                name,
                { name = it },
                Modifier.fillMaxWidth().revealFocusedField().semantics { contentDescription = label },
                inputTransformation = InputTransformation.maxLengthReject(24),
                placeholder = stringResource(
                    if (route.nickname.isBlank()) Res.string.nickname_hint else Res.string.nickname_default_hint
                ),
                trailingIcon = {
                    Text(
                        "${name.length}/24",
                        modifier = Modifier.padding(horizontal = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { save() },
                enabled = !saving,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = ::save,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(Res.string.save)) }
        }
        AppSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}
