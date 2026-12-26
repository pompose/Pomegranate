package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.chow.pomegranate.Res
import com.chow.pomegranate.login
import com.chow.pomegranate.login_required
import org.jetbrains.compose.resources.stringResource

/**
 * 未登录提示。
 *
 * 需要登录的页面在未登录时用它替代内容，避免请求受保护接口。
 *
 * @param onLogin 前往登录
 */
@Composable
fun NotLoggedInContent(
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues.Zero,
    message: String = stringResource(Res.string.login_required),
    buttonLabel: String = stringResource(Res.string.login),
) {
    EmptyContent(
        modifier = modifier,
        contentPadding = contentPadding,
        message = message,
    ) {
        Button(onClick = onLogin) { Text(buttonLabel) }
    }
}
