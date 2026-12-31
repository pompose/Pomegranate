package com.chow.pomegranate.ui.screen.login

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.result.LocalResultEventBus
import com.chow.pomegranate.*
import com.chow.pomegranate.i18n.LocalAppLanguage
import com.chow.pomegranate.i18n.text
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.session.SessionExpiredException
import com.chow.pomegranate.ui.component.AppSnackbarHost
import com.chow.pomegranate.ui.component.VisibilityIconButton
import com.chow.pomegranate.ui.component.revealFocusedField
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.screen.account.AccountViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun PasswordUpdateSheet(
    route: PasswordUpdateRoute,
    viewModel: AccountViewModel = koinViewModel(),
) {
    val language = LocalAppLanguage.current
    val stack = LocalBackStack.current
    val results = LocalResultEventBus.current
    val focus = LocalFocusManager.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val password = remember(route) { TextFieldState() }
    var visible by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val academic = route.target.academic

    fun save() {
        if (saving || password.text.isBlank()) return
        saving = true
        visible = false
        focus.clearFocus()
        snackbar.currentSnackbarData?.dismiss()
        val owner = LocalAccount(route.userId, route.isDemo)
        viewModel.updateSavedPassword(owner, route.target, password.text.toString()) { failure ->
            if (stack.lastOrNull() != route) return@updateSavedPassword
            if (failure == null) {
                password.clearText()
                results.sendResult(PasswordUpdated)
                stack.popDestination()
            } else {
                saving = false
                val message = if (failure is SessionExpiredException) Res.string.session_expired else Res.string.save_failed
                scope.launch { snackbar.showSnackbar(language.text(message), withDismissAction = true) }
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
                stringResource(if (academic) Res.string.update_academic_password else Res.string.update_second_classroom_password),
                modifier = Modifier.padding(bottom = 18.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            LoginField(
                state = password,
                modifier = Modifier.fillMaxWidth().revealFocusedField(),
                size = LoginFieldSize.Compact,
                label = stringResource(if (academic) Res.string.sso_password else Res.string.extracurricular_password),
                placeholder = stringResource(Res.string.vpn_enter_password),
                secure = true,
                visible = visible,
                enabled = !saving,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                onKeyboardAction = { save() },
                trailingIcon = { VisibilityIconButton(visible, { visible = it }) },
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = ::save,
                enabled = !saving && password.text.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(Res.string.save)) }
        }
        AppSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}
