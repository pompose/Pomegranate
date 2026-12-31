package com.chow.pomegranate.ui.screen.login

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chow.pomegranate.*
import com.chow.pomegranate.ui.component.ExpansionArrow
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoginField(
    state: TextFieldState,
    modifier: Modifier,
    size: LoginFieldSize,
    label: String,
    placeholder: String,
    enabled: Boolean,
    keyboardOptions: KeyboardOptions,
    trailingIcon: @Composable () -> Unit,
    alwaysShowHint: Boolean = false,
    autofill: ContentType? = null,
    inputTransformation: InputTransformation? = null,
    onKeyboardAction: KeyboardActionHandler? = null,
    secure: Boolean = false,
    visible: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        disabledContainerColor = Color.Transparent,
        unfocusedBorderColor = colors.outlineVariant,
        unfocusedLabelColor = colors.onSurfaceVariant,
        unfocusedPlaceholderColor = colors.onSurfaceVariant.copy(alpha = .78f),
    )
    val input = modifier.heightIn(min = size.height)
        .semantics { if (autofill != null) contentType = autofill }
    val position = TextFieldLabelPosition.Cutout(isAlwaysMinimized = alwaysShowHint)
    val title: @Composable TextFieldLabelScope.() -> Unit = {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val hint: @Composable () -> Unit = {
        Text(placeholder, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    if (secure) {
        OutlinedSecureTextField(
            state = state, modifier = input, enabled = enabled,
            label = title, labelPosition = position, placeholder = hint,
            trailingIcon = trailingIcon,
            textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
            keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction,
            shape = MaterialTheme.shapes.large, colors = fieldColors, contentPadding = padding,
        )
    } else {
        OutlinedTextField(
            state = state, modifier = input, enabled = enabled,
            label = title, labelPosition = position, placeholder = hint,
            trailingIcon = trailingIcon,
            lineLimits = TextFieldLineLimits.SingleLine, inputTransformation = inputTransformation,
            keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction,
            shape = MaterialTheme.shapes.large, colors = fieldColors, contentPadding = padding,
        )
    }
}

@Composable
internal fun LoginOptionsButton(expanded: Boolean, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        enabled = enabled,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 6.dp),
    ) {
        Text(stringResource(Res.string.login_options), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(4.dp))
        ExpansionArrow(expanded, Modifier.size(18.dp))
    }
}
