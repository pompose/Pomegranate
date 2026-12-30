package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.result.LocalResultEventBus
import com.chow.pomegranate.Res
import com.chow.pomegranate.cancel
import com.chow.pomegranate.delete
import com.chow.pomegranate.edit
import com.chow.pomegranate.meter_account_add
import com.chow.pomegranate.meter_account_edit
import com.chow.pomegranate.meter_account_in_use
import com.chow.pomegranate.meter_account_invalid
import com.chow.pomegranate.meter_account_remove
import com.chow.pomegranate.meter_accounts
import com.chow.pomegranate.meter_accounts_empty
import com.chow.pomegranate.meter_advanced
import com.chow.pomegranate.meter_host
import com.chow.pomegranate.meter_pick_account
import com.chow.pomegranate.meter_port
import com.chow.pomegranate.meter_remove_message
import com.chow.pomegranate.meter_secret
import com.chow.pomegranate.meter_sender
import com.chow.pomegranate.meter_verify_save
import com.chow.pomegranate.service.electricity.MeterAccount
import com.chow.pomegranate.service.electricity.electricityRoomFor
import com.chow.pomegranate.service.electricity.isElectricityEmailValid
import com.chow.pomegranate.ui.component.*
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun MeterAccountsSheet(route: MeterAccountsRoute, model: MeterSettingsViewModel = koinViewModel()) {
    val stack = LocalBackStack.current
    val results = LocalResultEventBus.current
    val pick = route.room != null
    val settings = model.settings
    val config = model.config ?: return PomLoadingIndicator(size = 24.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 640.dp)) {
        val inset = maxWidth.sheetInset()
        AnimatedLazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = inset, end = inset, bottom = inset),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("title") {
                Text(
                    stringResource(if (pick) Res.string.meter_pick_account else Res.string.meter_accounts),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            model.feedback?.let { item("error") { Text(stringResource(it), color = MaterialTheme.colorScheme.error) } }
            if (config.accounts.isEmpty()) item("empty") {
                EmptyMessage(stringResource(Res.string.meter_accounts_empty), icon = null)
            }
            items(config.accounts, key = { it.id }) { account ->
                val active = account.id == settings?.accountId
                val rooms = config.roomsUsing(account.id)
                val colors = MaterialTheme.colorScheme
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = {
                            if (stack.lastOrNull() == route) {
                                if (pick) {
                                    val current = settings ?: return@Surface
                                    val updated = current.selectAccount(account, config.account(current.accountId))
                                    stack.popDestination()
                                    results.sendResult(MeterMailChange(updated))
                                } else stack.add(MeterAccountRoute(account.id))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.large,
                        color = if (active) colors.secondaryContainer else colors.surfaceContainerLow,
                    ) {
                        Row(
                            Modifier.heightIn(min = 56.dp).padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (pick) RadioButton(active, onClick = null) else Icon(Icons.Rounded.Email, null)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(account.sender, style = MaterialTheme.typography.bodyLarge)
                                if (rooms.isNotEmpty()) {
                                    val labels = rooms.map { electricityRoomFor(null, it.room)?.label() ?: it.room }
                                    Text(labels.joinToString(" / "), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (!pick) Icon(Icons.Rounded.Edit, stringResource(Res.string.edit))
                        }
                    }
                    if (!pick && rooms.isEmpty()) {
                        IconButton(onClick = { stack.add(MeterRemoveAccountRoute(account.id)) }) {
                            Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete))
                        }
                    }
                }
            }
            item("add") {
                FilledTonalButton(onClick = { stack.add(MeterAccountRoute()) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.meter_account_add))
                }
            }
        }
    }
}

@Composable
internal fun MeterRemoveAccountDialog(route: MeterRemoveAccountRoute, model: MeterSettingsViewModel = koinViewModel()) {
    val stack = LocalBackStack.current
    val account = model.config?.account(route.id)
    fun dismiss() {
        if (stack.lastOrNull() == route) stack.popDestination()
    }
    AlertDialog(
        onDismissRequest = { if (!model.busy) dismiss() },
        title = { Text(stringResource(Res.string.meter_account_remove)) },
        text = {
            val error = model.feedback
            when {
                error != null -> Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                account == null -> PomLoadingIndicator(size = 24.dp)
                else -> Text(stringResource(Res.string.meter_remove_message, account.sender))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !model.busy && account != null,
                onClick = { model.removeAccount(route.id, ::dismiss) },
            ) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(enabled = !model.busy, onClick = ::dismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable
internal fun MeterAccountEditor(route: MeterAccountRoute, model: MeterSettingsViewModel = koinViewModel()) {
    val stack = LocalBackStack.current
    val config = model.config ?: return PomLoadingIndicator(size = 24.dp)
    val initial = config.account(route.id)
    val used = initial != null && config.roomsUsing(initial.id).isNotEmpty()
    val disabled = model.busy
    // 授权码仅在当前编辑过程中驻留内存，禁止写入导航参数或可恢复状态。
    var settings by remember(route) { mutableStateOf((initial ?: MeterAccount()).copy(secret = "")) }
    val secret = remember(route) { TextFieldState(initial?.secret.orEmpty()) }
    val draft = settings.copy(secret = secret.text.toString())
    var invalid by remember(draft.secret.isBlank()) { mutableStateOf(false) }
    fun update(account: MeterAccount) {
        if (settings.sender != account.sender) secret.clearText()
        settings = account.copy(secret = "")
        invalid = false
    }
    val title = if (initial == null) Res.string.meter_account_add else Res.string.meter_account_edit
    ElectricityEditor(stringResource(title)) {
        if (used) SettingsNote(stringResource(Res.string.meter_account_in_use))
        PomTextField(
            draft.sender, { update(draft.changeSender(it)) }, Modifier.fillMaxWidth(),
            inputTransformation = InputTransformation.byValue { _, text -> text.trim() },
            label = stringResource(Res.string.meter_sender), enabled = !disabled && !used,
            isError = invalid && !isElectricityEmailValid(draft.sender),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        PomStateTextField(
            secret, Modifier.fillMaxWidth(),
            label = stringResource(Res.string.meter_secret), enabled = !disabled,
            isError = invalid && !model.demo && draft.secret.isBlank(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            secure = true,
        )
        MailServerSettings(draft, disabled, invalid, allowEmptyHost = model.demo, update = ::update)
        val error = if (invalid) Res.string.meter_account_invalid else model.feedback
        error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                invalid = !draft.validServer(allowEmptyHost = model.demo) || (!model.demo && draft.secret.isBlank())
                val account = if (model.demo) draft.copy(secret = "") else draft
                if (!invalid) model.saveAccount(account) {
                    if (stack.lastOrNull() == route) stack.popDestination()
                }
            },
            enabled = !disabled && draft != initial,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (model.busy) PomLoadingIndicator(size = 20.dp)
            else Text(stringResource(Res.string.meter_verify_save))
        }
    }
}

@Composable
private fun MailServerSettings(
    options: MeterAccount,
    disabled: Boolean,
    invalid: Boolean,
    allowEmptyHost: Boolean,
    update: (MeterAccount) -> Unit,
) {
    val preset = smtpHostFor(options.sender)
    val needsServer = preset.isEmpty() && isElectricityEmailValid(options.sender)
    var expanded by remember(options.sender) {
        mutableStateOf(options.host != preset || options.port != "465")
    }
    Column {
        if (!needsServer) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(Res.string.meter_advanced))
                ExpansionArrow(expanded)
            }
        }
        ExpandableContent(needsServer || expanded) {
            Column(
                modifier = Modifier.padding(top = if (needsServer) 0.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                PomTextField(
                    options.host, { update(options.copy(host = it)) }, Modifier.fillMaxWidth(),
                    inputTransformation = InputTransformation.byValue { _, text -> text.trim() },
                    label = stringResource(Res.string.meter_host), placeholder = "smtp.example.com", enabled = !disabled,
                    isError = invalid && !options.validHost(allowEmptyHost),
                )
                PomTextField(
                    options.port, { update(options.copy(port = it)) },
                    Modifier.fillMaxWidth(),
                    inputTransformation = InputTransformation.byValue { _, text -> text.filter(Char::isDigit).take(5) },
                    label = stringResource(Res.string.meter_port), enabled = !disabled,
                    isError = invalid && options.port.toIntOrNull() !in 1..65535,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
    }
}
