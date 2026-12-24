package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.result.ResultEffect
import com.chow.pomegranate.Res
import com.chow.pomegranate.cancel
import com.chow.pomegranate.confirm
import com.chow.pomegranate.delete
import com.chow.pomegranate.meter_add_recipient
import com.chow.pomegranate.meter_channel_blocked
import com.chow.pomegranate.meter_confirm
import com.chow.pomegranate.meter_continue
import com.chow.pomegranate.meter_limit
import com.chow.pomegranate.meter_limit_invalid
import com.chow.pomegranate.meter_mail
import com.chow.pomegranate.meter_mail_invalid
import com.chow.pomegranate.meter_mail_settings
import com.chow.pomegranate.meter_need_recipient
import com.chow.pomegranate.meter_notification_blocked
import com.chow.pomegranate.meter_notification_reason
import com.chow.pomegranate.meter_notification_settings
import com.chow.pomegranate.meter_recipient
import com.chow.pomegranate.meter_report_time
import com.chow.pomegranate.meter_send_self
import com.chow.pomegranate.meter_system
import com.chow.pomegranate.meter_threshold
import com.chow.pomegranate.meter_time_custom
import com.chow.pomegranate.meter_time_default
import com.chow.pomegranate.restore_default
import com.chow.pomegranate.service.electricity.MeterOptions
import com.chow.pomegranate.service.electricity.MeterRecipient
import com.chow.pomegranate.service.electricity.isElectricityEmailValid
import com.chow.pomegranate.service.electricity.validMail
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.utils.timeFormat
import com.chow.pomegranate.ui.component.PomTextField
import com.chow.pomegranate.ui.component.sheetInset
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MeterNotificationDialog(route: MeterNotificationRoute, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val message = when {
        route.channel -> Res.string.meter_channel_blocked
        route.settings -> Res.string.meter_notification_blocked
        else -> Res.string.meter_notification_reason
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.meter_system)) },
        text = { Text(stringResource(message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(if (route.settings) Res.string.meter_notification_settings else Res.string.meter_continue))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
internal fun MeterLimitSheet(initial: String, onConfirm: (String) -> Unit) {
    var threshold by rememberSaveable { mutableStateOf(initial) }
    val valid = threshold.toDoubleOrNull()?.let { it.isFinite() && it > 0 } == true
    ElectricityEditor(stringResource(Res.string.meter_threshold)) {
        PomTextField(
            threshold, { threshold = it }, Modifier.fillMaxWidth(),
            inputTransformation = InputTransformation.byValue { _, text -> text.take(8) },
            label = stringResource(Res.string.meter_limit),
            supportingText = if (valid) null else stringResource(Res.string.meter_limit_invalid),
            isError = !valid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            onKeyboardAction = { if (valid) onConfirm(threshold) },
        )
        Button(onClick = { onConfirm(threshold) }, enabled = valid, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.confirm))
        }
    }
}

@Composable
internal fun MeterConfirmMailDialog(options: MeterOptions, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.meter_mail)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.meter_confirm))
                options.recipients.forEach { Text(it.address, style = MaterialTheme.typography.bodyLarge) }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(Res.string.confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
internal fun MeterMailSheet(initial: MeterOptions, sender: String, onConfirm: (MeterOptions) -> Unit) {
    var draft by remember { mutableStateOf(initial.mailDraft(sender)) }
    ResultEffect<RecipientTimeSelection> { selection ->
        val options = draft.options
        draft = draft.copy(options = options.copy(recipients = options.recipients.map {
            if (it.id == selection.id) it.copy(reportTime = selection.time) else it
        }))
    }
    var invalid by remember { mutableStateOf(false) }
    var revealId by remember { mutableStateOf<String?>(null) }
    fun addRecipient() {
        val recipient = MeterRecipient()
        draft = draft.copy(options = draft.options.copy(recipients = draft.options.recipients + recipient))
        invalid = false
        revealId = recipient.id
    }
    fun confirm() {
        val options = draft.confirmedOptions()
        if (options.validMail()) {
            onConfirm(options)
        } else {
            invalid = true
            revealId = options.recipients.firstOrNull { !isElectricityEmailValid(it.address) }?.id
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().imePadding()) {
        val inset = maxWidth.sheetInset()
        val compact = maxHeight < 360.dp
        Column(
            Modifier.fillMaxWidth().padding(horizontal = inset).padding(bottom = if (compact) 4.dp else inset),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp),
        ) {
            if (!compact) Text(stringResource(Res.string.meter_mail_settings), style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (compact) Text(stringResource(Res.string.meter_mail_settings), style = MaterialTheme.typography.titleLarge)
                MailFields(draft, invalid, revealId, onRevealed = { revealId = null }) {
                    draft = it
                    invalid = false
                }
            }
            if (invalid) {
                Text(
                    stringResource(if (draft.options.recipients.isEmpty()) Res.string.meter_need_recipient else Res.string.meter_mail_invalid),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            RecipientActions(compact, ::addRecipient, ::confirm)
        }
    }
}

@Composable
private fun RecipientActions(compact: Boolean, onAdd: () -> Unit, onConfirm: () -> Unit) {
    val add: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedButton(onClick = onAdd, modifier = modifier) {
            Icon(Icons.Rounded.Add, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.meter_add_recipient))
        }
    }
    val confirm: @Composable (Modifier) -> Unit = { modifier ->
        Button(onClick = onConfirm, modifier = modifier) { Text(stringResource(Res.string.confirm)) }
    }
    if (compact) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            add(Modifier.weight(1.8f))
            confirm(Modifier.weight(1f))
        }
    } else {
        add(Modifier.fillMaxWidth())
        confirm(Modifier.fillMaxWidth())
    }
}

@Composable
private fun MailFields(
    draft: MeterMailDraft,
    invalid: Boolean,
    revealId: String?,
    onRevealed: () -> Unit,
    onChange: (MeterMailDraft) -> Unit,
) {
    val options = draft.options
    val recipients = options.recipients
    val self = recipients.firstOrNull { it.id == draft.selfId }
    fun update(value: MeterOptions) = onChange(draft.copy(options = value))
    fun edit(value: MeterRecipient) {
        update(options.copy(recipients = recipients.map { if (it.id == value.id) value else it }))
    }
    val others = recipients.filterNot { it.id == draft.selfId }
    val label = stringResource(Res.string.meter_recipient)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (recipients.any { it.reportTime == null }) {
            Text(
                stringResource(Res.string.meter_time_default, timeFormat.format(options.reportTime)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).toggleable(
                        value = self != null, role = Role.Checkbox,
                        onValueChange = { onChange(draft.sendToSelf(it)) },
                    ).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(checked = self != null, onCheckedChange = null)
                    Text(stringResource(Res.string.meter_send_self))
                }
                if (self != null) RecipientTimeButton(self, options)
            }
            if (self != null) CustomRecipientTime(self, ::edit)
        }
        if (others.isNotEmpty()) {
            Text(label, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge)
        }
        others.forEachIndexed { index, recipient ->
            key(recipient.id) {
                val position = remember { BringIntoViewRequester() }
                val focus = remember { FocusRequester() }
                if (recipient.id == revealId) {
                    val ime = WindowInsets.ime
                    val density = LocalDensity.current
                    LaunchedEffect(recipient.id) {
                        withFrameNanos { }
                        if (ime.getBottom(density) > 0) focus.requestFocus()
                        position.bringIntoView()
                        onRevealed()
                    }
                }
                Column {
                    PomTextField(
                        recipient.address, { edit(recipient.copy(address = it)) },
                        Modifier.fillMaxWidth().bringIntoViewRequester(position).focusRequester(focus)
                            .semantics { contentDescription = "$label ${index + 1}" },
                        inputTransformation = InputTransformation.byValue { _, text -> text.trim() },
                        placeholder = "name@example.com",
                        isError = invalid && !isElectricityEmailValid(recipient.address),
                        trailingIcon = {
                            Row {
                                RecipientTimeButton(recipient, options)
                                IconButton(onClick = { update(options.copy(recipients = recipients - recipient)) }) {
                                    Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete))
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    CustomRecipientTime(recipient, ::edit)
                }
            }
        }
    }
}

@Composable
private fun RecipientTimeButton(recipient: MeterRecipient, options: MeterOptions) {
    val stack = LocalBackStack.current
    val time = recipient.reportTime ?: options.reportTime
    val title = stringResource(Res.string.meter_report_time)
    IconButton(onClick = { stack.add(MeterTimeRoute(time, recipient.id)) }) {
        Icon(
            Icons.Rounded.Schedule,
            "$title ${recipient.address} ${timeFormat.format(time)}",
            tint = if (recipient.reportTime == null) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun CustomRecipientTime(recipient: MeterRecipient, edit: (MeterRecipient) -> Unit) {
    val time = recipient.reportTime ?: return
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.meter_time_custom, timeFormat.format(time)),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        TextButton(onClick = { edit(recipient.copy(reportTime = null)) }) {
            Text(stringResource(Res.string.restore_default))
        }
    }
}
