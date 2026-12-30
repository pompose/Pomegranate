package com.chow.pomegranate.ui.screen.contact

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chow.pomegranate.*
import com.chow.pomegranate.ui.component.ExpressiveActionCard
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import com.chow.pomegranate.ui.component.FitLabelSize
import com.chow.pomegranate.ui.component.StudyTabs
import org.jetbrains.compose.resources.stringResource

private val EmergencyNameSize = FitLabelSize(11.sp, 14.sp)
private val EmergencyNumberSize = FitLabelSize(11.sp, 20.sp)
private val PhoneNumberSize = FitLabelSize(11.sp, 16.sp)

@Composable
internal fun EmergencyRows(contacts: List<CampusContact>, actions: ContactActions) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = when {
            maxWidth >= 642.dp * scale -> 4
            maxWidth >= 316.dp * scale -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            contacts.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { contact ->
                        EmergencyCard(contact, actions, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

@Composable
internal fun EmergencyCard(contact: CampusContact, actions: ContactActions, modifier: Modifier = Modifier) {
    val method = contact.methods.single()
    val colors = MaterialTheme.colorScheme
    val medical = contact.emergency == EmergencyLine.Medical
    val accent = if (medical) colors.error else colors.primary
    val copyLabel = stringResource(Res.string.contact_copy, method.value)
    Surface(
        onClick = { actions.copy(method.value) },
        modifier = modifier.fillMaxWidth().semantics { onClick(label = copyLabel, action = null) },
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
        border = BorderStroke(.5.dp, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(
                        contact.name,
                        color = accent,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        autoSize = EmergencyNameSize,
                    )
                    contact.hours?.let { hours ->
                        val description = stringResource(Res.string.contact_hours, hours)
                        Row(
                            Modifier.clearAndSetSemantics { contentDescription = description },
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Schedule, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                            Text(hours, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
                DialButton(method, actions, contact.name, medical)
            }
            PhoneNumber(method.value, actions.copy, Modifier.padding(end = 8.dp), emergency = true)
        }
    }
}

@Composable
private fun PhoneNumber(
    value: String,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    emergency: Boolean = false,
) {
    val copy by rememberUpdatedState(onCopy)
    // 让文字先处理单击，避免外层可点击区域在鼠标按下时抢走选区的键盘焦点。
    SelectionContainer(modifier.pointerInput(value) { detectTapGestures(onTap = { copy(value) }) }) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            autoSize = if (emergency) EmergencyNumberSize else PhoneNumberSize,
        )
    }
}

@Composable
private fun DialButton(
    method: ContactMethod,
    actions: ContactActions,
    name: String = method.value,
    medical: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = { actions.open(method) }, modifier = Modifier.size(48.dp)) {
        Surface(
            modifier = Modifier.size(34.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = if (medical) colors.errorContainer else colors.primaryContainer,
            contentColor = if (medical) colors.onErrorContainer else colors.onPrimaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Call, stringResource(Res.string.contact_dial, name), Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ContactType.label() = when (this) {
    ContactType.Phone -> stringResource(Res.string.phone)
    ContactType.Email -> stringResource(Res.string.email)
    ContactType.WeChat -> stringResource(Res.string.wechat)
    ContactType.QQ -> "QQ"
    ContactType.Website -> stringResource(Res.string.contact_website)
    ContactType.Location -> stringResource(Res.string.location)
}

@Composable
internal fun ServiceRow(contact: CampusContact, query: String, onClick: () -> Unit) {
    val infoLabel = stringResource(Res.string.contact_info)
    ExpressiveActionCard(
        onClick = onClick,
        modifier = Modifier.semantics { onClick(label = infoLabel, action = null) },
    ) { pressed ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveIconBadge(
                contact.icon, contact.id.hashCode().and(Int.MAX_VALUE), pressed,
                Modifier.size(32.dp), iconSize = 20.dp,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(contact.name, style = MaterialTheme.typography.titleMedium)
                val match = contact.matchingMethod(query)
                val subtitle = if (match == null) contact.subtitle else match.office
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (match != null) {
                    val channel = match.label?.takeIf { match.type == ContactType.Location } ?: match.type.label()
                    Text(
                        "$channel · ${match.value.removePrefix("https://")}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContactDetailsSheet(contact: CampusContact, query: String, onDismiss: () -> Unit) {
    val sheet = rememberBottomSheetState(
        SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        val snackbar = remember { SnackbarHostState() }
        Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth()) {
            ContactDetails(contact, contactActions(snackbar), query, onDismiss)
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
internal fun ContactDetails(
    contact: CampusContact,
    actions: ContactActions,
    query: String = "",
    onDismiss: () -> Unit,
) {
    val channels = remember(contact.methods) { contact.methods.groupBy { it.type } }
    val types = channels.keys.toList()
    var selected by rememberSaveable(contact.id, query) {
        mutableIntStateOf(types.indexOf(contact.matchingMethod(query)?.type).coerceAtLeast(0))
    }
    val methods = channels.getValue(types[selected])
    val sharedLabel = methods.first().label?.takeIf { label ->
        methods.size > 1 && methods.all { it.label == label }
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(contact.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(Res.string.close)) }
        }
        contact.hours?.let { hours ->
            val description = stringResource(Res.string.contact_hours, hours)
            val style = MaterialTheme.typography.bodySmall
            val lineHeight = with(LocalDensity.current) { style.lineHeight.toDp() }
            Row(
                Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp)
                    .clearAndSetSemantics { contentDescription = description },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.Schedule, null,
                    Modifier.height(lineHeight).wrapContentHeight().size(16.dp),
                    tint = colors.onSurfaceVariant,
                )
                // 避免大字号下将同一时段的起止时间拆到两行。
                Text(hours.replace("–", "\u2060–\u2060"), style = style, color = colors.onSurfaceVariant)
            }
        }
        if (types.size > 1) {
            StudyTabs(labels = types.map { it.label() }, selected = selected) { selected = it }
        }
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp)) {
            if (sharedLabel != null) {
                Text(
                    sharedLabel, Modifier.padding(start = 4.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier.clip(MaterialTheme.shapes.large),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                methods.forEach { method -> MethodRow(method, actions, showLabel = sharedLabel == null) }
            }
        }
    }
}

@Composable
private fun MethodRow(method: ContactMethod, actions: ContactActions, showLabel: Boolean) {
    val colors = MaterialTheme.colorScheme
    val phone = method.type == ContactType.Phone
    val copyOnly = method.uri == null
    val label = when (method.type) {
        ContactType.Email -> stringResource(Res.string.contact_mail, method.value)
        ContactType.Website -> stringResource(Res.string.website_open, method.label ?: method.value)
        else -> stringResource(Res.string.contact_copy, method.value)
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall)
            .background(colors.surfaceContainerLow)
            .clickable(role = Role.Button, onClickLabel = label) {
                if (phone || copyOnly) actions.copy(method.value) else actions.open(method)
            }
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
    ) {
        val actionsWidth = if (copyOnly) 48.dp else 96.dp
        val minTextWidth = if (phone) 132.dp else 166.dp
        val stack = !copyOnly && maxWidth < actionsWidth + minTextWidth * LocalDensity.current.fontScale
        val details: @Composable () -> Unit = {
            Column(Modifier.padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (showLabel) method.label?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                method.office?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                when (method.type) {
                    ContactType.Phone -> PhoneNumber(method.value, actions.copy)
                    ContactType.Email, ContactType.Website -> Text(
                        method.value.removePrefix("https://"),
                        style = if (stack) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    )
                    else -> Text(method.value, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        val buttons: @Composable () -> Unit = {
            if (!copyOnly) CopyButton(method.value, actions)
            if (phone) {
                DialButton(method, actions)
            } else {
                val icon = when (method.type) {
                    ContactType.Email -> Icons.Rounded.Email
                    ContactType.Website -> Icons.AutoMirrored.Rounded.OpenInNew
                    else -> Icons.Rounded.ContentCopy
                }
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(20.dp), tint = colors.primary)
                }
            }
        }
        if (stack) {
            Column(Modifier.fillMaxWidth()) {
                details()
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) { buttons() }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { details() }
                buttons()
            }
        }
    }
}

@Composable
private fun CopyButton(value: String, actions: ContactActions) {
    IconButton(onClick = { actions.copy(value) }) {
        Icon(
            Icons.Rounded.ContentCopy, stringResource(Res.string.contact_copy, value),
            Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
