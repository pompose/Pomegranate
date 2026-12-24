package com.chow.pomegranate.ui.screen.electricity

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chow.pomegranate.Res
import com.chow.pomegranate.electricity_network_access
import com.chow.pomegranate.electricity_query
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.settings
import com.chow.pomegranate.ui.component.BackIconButton
import com.chow.pomegranate.ui.component.ErrorContent
import com.chow.pomegranate.ui.component.PomTopAppBar
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

@Composable
internal actual fun ElectricityAccess(content: @Composable () -> Unit) {
    val demo by koinInject<DemoModeRepository>().enabled.collectAsStateWithLifecycle()
    if (Build.VERSION.SDK_INT < 37 || demo == true) {
        content()
        return
    }
    val context = LocalContext.current
    fun allowed() = context.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var denied by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
    }
    LifecycleResumeEffect(context) {
        granted = allowed()
        onPauseOrDispose {}
    }
    if (granted) {
        content()
        return
    }
    val stack = LocalBackStack.current
    Scaffold(topBar = {
        PomTopAppBar(
            title = { Text(stringResource(Res.string.electricity_query)) },
            navigationIcon = { BackIconButton(onClick = { stack.popDestination() }) },
        )
    }) { padding ->
        ErrorContent(stringResource(Res.string.electricity_network_access), contentPadding = padding) {
            Button(onClick = {
                if (denied) {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
                } else request.launch(LOCAL_NETWORK)
            }) {
                Text(stringResource(if (denied) Res.string.settings else Res.string.electricity_query))
            }
        }
    }
}
