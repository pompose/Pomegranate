package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chow.pomegranate.*
import com.chow.pomegranate.ui.component.AccountSuggestions
import com.chow.pomegranate.ui.component.ExpressiveIconBadge
import com.chow.pomegranate.ui.component.PomTextField
import com.chow.pomegranate.ui.component.PomStateTextField
import com.chow.pomegranate.ui.component.VisibilityIconButton
import com.chow.pomegranate.vpn.VpnAccount
import com.chow.pomegranate.vpn.VpnForm
import com.chow.pomegranate.vpn.VpnSite
import com.chow.pomegranate.vpn.campusDefaults
import com.chow.pomegranate.vpn.parseVpnRules
import org.jetbrains.compose.resources.stringResource

// Drafts belong to the sheet's Navigation 3 entry. Never put a password in the route.
internal class AccountDraft(form: VpnForm, route: CampusVpnAccountRoute) : ViewModel() {
    val original = form.accounts.firstOrNull { it.site.address == route.address && it.user == route.user }
    val initialSite = original?.site ?: form.profiles.site
    var expanded by mutableStateOf(false)
    var name by mutableStateOf(initialSite.name)
    var host by mutableStateOf(initialSite.host)
        private set
    var port by mutableStateOf(initialSite.port.toString())
        private set
    var editingRules by mutableStateOf(false)
    var rulesText by mutableStateOf(initialSite.rules.joinToString("\n"))
    val rules by derivedStateOf { parseVpnRules(rulesText) }
    val site get() = VpnSite.parse(name, host, port)?.copy(rules = rules.orEmpty())
    val saved = original?.takeIf { it in form.profiles.accounts }
    var user by mutableStateOf(original?.user.orEmpty())
        private set
    val password = TextFieldState(
        if (original?.matches(form.profiles.site, form.user) == true) form.password.text.toString()
        else original?.let(form::passwordFor).orEmpty(),
    )
    var rememberPassword by mutableStateOf(
        when {
            route.user == null -> true
            route.forConnection -> false
            else -> saved?.password != null && password.text.isNotEmpty()
        },
    )

    private fun clearPassword() {
        if (password.text.isEmpty()) return
        password.clearText()
        rememberPassword = false
    }

    fun changeUser(value: String) {
        if (value.trim() != user.trim()) clearPassword()
        user = value
    }

    fun changeEndpoint(address: String, number: String) {
        if (address != host || number != port) clearPassword()
        host = address
        port = number
    }

    fun resetSite() {
        val defaults = VpnSite()
        name = defaults.name
        changeEndpoint(defaults.host, defaults.port.toString())
    }

    override fun onCleared() = password.clearText()
}

@Composable
internal fun VpnAccountSheet(form: VpnForm, route: CampusVpnAccountRoute, dismiss: () -> Unit) {
    if (form.loading) return
    val draft = viewModel { AccountDraft(form, route) }
    val original = draft.original
    val passwordOnly = route.forConnection && original != null
    if (route.address != draft.initialSite.address || (route.user != null && original == null)) {
        LaunchedEffect(route) { dismiss() }
        return
    }
    var deleting by remember { mutableStateOf(false) }
    val saved = draft.saved
    if (deleting && saved != null) {
        AlertDialog(
            onDismissRequest = { if (!form.saving) deleting = false },
            title = { Text(stringResource(Res.string.delete_account)) },
            text = { Text(stringResource(Res.string.confirm_delete_account, saved.user) + "\n" + saved.site.address) },
            confirmButton = {
                TextButton(enabled = !form.saving, onClick = { deleting = false; form.delete(saved, dismiss) }) {
                    Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !form.saving, onClick = { deleting = false }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
    val site = draft.site
    val user = draft.user.trim()
    val hasPassword = draft.password.text.isNotEmpty()
    val reusable = !passwordOnly && site != null && form.isAcademicAccount(site, user)
    val duplicate = site != null && form.profiles.accounts.any { it !== saved && it.matches(site, user) }
    var visible by remember(user) { mutableStateOf(false) }
    fun save() {
        if (form.saving) return
        val issue = when {
            user.isBlank() -> Res.string.username_required
            user.encodeToByteArray().size > 256 || user.any(Char::isISOControl) ||
                draft.password.text.toString().encodeToByteArray().size > 1024 || '\u0000' in draft.password.text ->
                Res.string.vpn_invalid
            route.forConnection && !hasPassword && !reusable -> Res.string.password_required
            draft.name.isBlank() || draft.name.trim().length > 64 || draft.name.any(Char::isISOControl) ->
                Res.string.vpn_invalid_name
            site == null -> Res.string.vpn_invalid_site
            draft.rules == null -> Res.string.vpn_rules_invalid
            duplicate -> Res.string.vpn_duplicate
            else -> null
        }
        if (issue != null) return form.connection.message(issue)
        form.connection.message(null)
        val secret = draft.password.text.toString()
        if (route.forConnection && original != null) {
            form.supplyPassword(original, secret, draft.rememberPassword, dismiss)
        } else {
            val account = VpnAccount(checkNotNull(site), user, secret.takeIf { hasPassword && draft.rememberPassword })
            form.save(account, secret, original) {
                dismiss()
                if (route.forConnection) form.requestConnection(account)
            }
        }
    }
    val title = when {
        passwordOnly -> Res.string.vpn_enter_password
        original == null -> Res.string.add_account
        else -> Res.string.vpn_edit_account
    }
    val colors = MaterialTheme.colorScheme
    val passwordLabel = stringResource(Res.string.vpn_portal_password)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom))
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveIconBadge(
                if (original == null) Icons.Rounded.PersonAdd else Icons.Rounded.VpnKey,
                0, false, Modifier.size(40.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (passwordOnly) {
                    Text(
                        "$user · ${draft.initialSite.address}", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (saved != null && !route.forConnection) {
                IconButton(onClick = { deleting = true }, enabled = !form.saving) {
                    Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete_named_account, saved.user),
                        tint = colors.error)
                }
            }
        }
        if (!passwordOnly) {
            AccountField(draft, form.suggestions(user), !form.saving, duplicate) { id ->
                val existing = form.profiles.accounts.firstOrNull { site != null && it.matches(site, id) }
                if (original == null && site == draft.initialSite && existing != null) {
                    form.choose(existing)
                    dismiss()
                } else draft.changeUser(id)
            }
        }
        PomStateTextField(
            draft.password, secure = true, visible = visible, enabled = !form.saving,
            modifier = Modifier.revealFocusedField().semantics { contentDescription = passwordLabel },
            leadingIcon = { Icon(Icons.Rounded.Lock, null, Modifier.size(20.dp)) },
            placeholder = if (reusable) stringResource(Res.string.use_current_account_password) else passwordLabel,
            trailingIcon = { VisibilityIconButton(visible, { visible = it }) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            onKeyboardAction = { save() },
        )
        AccountSettings(draft, enabled = !form.saving, showSite = !passwordOnly)
        Button(
            onClick = { save() }, enabled = !form.saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        ) {
            val action = when {
                passwordOnly -> Res.string.vpn_connect
                route.forConnection -> Res.string.vpn_save_and_connect
                else -> Res.string.save
            }
            Text(stringResource(action))
        }
    }
}

// Request the whole field after the viewport changes. The editor itself only reveals the cursor.
@Composable
private fun Modifier.revealFocusedField(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    if (focused) {
        val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
        LaunchedEffect(imeBottom) {
            if (imeBottom == 0) return@LaunchedEffect
            withFrameNanos { }
            requester.bringIntoView()
        }
    }
    return bringIntoViewRequester(requester).onFocusChanged { focused = it.hasFocus }
}

@Composable
private fun AccountField(
    draft: AccountDraft, ids: List<String>, enabled: Boolean, duplicate: Boolean, choose: (String) -> Unit,
) {
    val label = stringResource(Res.string.vpn_portal_account)
    AccountSuggestions(draft.user, ids, enabled, choose) { anchor, arrow ->
        PomTextField(
            draft.user, draft::changeUser,
            modifier = anchor.revealFocusedField().semantics { contentDescription = label },
            placeholder = label, leadingIcon = { Icon(Icons.Rounded.PersonOutline, null) },
            trailingIcon = arrow, enabled = enabled, isError = duplicate,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
    }
}

@Composable
private fun AccountSettings(draft: AccountDraft, enabled: Boolean, showSite: Boolean) {
    val colors = MaterialTheme.colorScheme
    val site = draft.site
    val checked = draft.rememberPassword
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerHigh) {
        Column {
            Row(
                Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch) {
                    draft.rememberPassword = it
                }.padding(horizontal = 16.dp).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.vpn_remember), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked, onCheckedChange = null, enabled = enabled)
            }
            if (showSite) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant.copy(alpha = .55f))
                SettingsHeader(
                    title = stringResource(Res.string.vpn_site),
                    summary = site?.address ?: "",
                    invalid = site == null, expanded = draft.expanded, enabled = enabled,
                ) {
                    draft.expanded = !draft.expanded
                    draft.editingRules = false
                }
                AnimatedVisibility(draft.expanded) { SiteFields(draft, enabled) }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant.copy(alpha = .55f))
                RuleFields(draft, enabled)
            }
        }
    }
}

@Composable
private fun SettingsHeader(
    title: String, summary: String, invalid: Boolean, expanded: Boolean, enabled: Boolean, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            Modifier.weight(1f).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyLarge)
            Text(
                summary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = if (invalid) colors.error else colors.onSurfaceVariant,
            )
        }
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun SiteFields(draft: AccountDraft, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PomTextField(
            draft.name, { draft.name = it }, enabled = enabled, label = stringResource(Res.string.vpn_site_name),
            modifier = Modifier.revealFocusedField(),
            isError = draft.name.isBlank() || draft.name.trim().length > 64 || draft.name.any(Char::isISOControl),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        BoxWithConstraints {
            val host: @Composable (Modifier) -> Unit = { modifier ->
                PomTextField(
                    draft.host, { draft.changeEndpoint(it, draft.port) }, modifier.revealFocusedField(), enabled = enabled,
                    label = stringResource(Res.string.vpn_host),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                )
            }
            val port: @Composable (Modifier) -> Unit = { modifier ->
                PomTextField(
                    draft.port, { draft.changeEndpoint(draft.host, it) }, modifier.revealFocusedField(), enabled = enabled,
                    label = stringResource(Res.string.vpn_port),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                )
            }
            if (maxWidth < 288.dp || LocalDensity.current.fontScale > 1.25f) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    host(Modifier.fillMaxWidth())
                    port(Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    host(Modifier.weight(1f))
                    port(Modifier.width(92.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.vpn_trust_site),
                Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            TextButton(enabled = enabled, onClick = draft::resetSite) { Text(stringResource(Res.string.reset)) }
        }
    }
}

@Composable
private fun RuleFields(draft: AccountDraft, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val rules = draft.rules
    val title = stringResource(Res.string.vpn_rules)
    SettingsHeader(
        title = title,
        summary = when (rules) {
            null -> ""
            campusDefaults -> stringResource(Res.string.vpn_rules_school)
            else -> stringResource(Res.string.vpn_rules_custom, rules.size)
        },
        invalid = rules == null, expanded = draft.editingRules, enabled = enabled,
    ) {
        draft.editingRules = !draft.editingRules
        draft.expanded = false
    }
    AnimatedVisibility(draft.editingRules) {
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.vpn_rules_hint), Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
            PomTextField(
                draft.rulesText, { draft.rulesText = it }, enabled = enabled, singleLine = false,
                modifier = Modifier.heightIn(min = 96.dp, max = 168.dp).revealFocusedField()
                    .semantics { contentDescription = title },
                isError = rules == null, placeholder = "jwxt.gdufe.edu.cn\n192.0.2.0/24",
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = enabled, onClick = { draft.rulesText = campusDefaults.joinToString("\n") }) {
                    Text(stringResource(Res.string.reset))
                }
            }
        }
    }
}
