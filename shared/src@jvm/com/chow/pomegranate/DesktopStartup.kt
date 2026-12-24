package com.chow.pomegranate

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.ui.component.PomLoadingIndicator
import com.chow.pomegranate.ui.screen.electricity.RoomPicker
import org.jetbrains.compose.resources.stringResource

/** Exercise Compose, Skiko, text and resources without opening a database or contacting a server. */
fun trainDesktopStartup() {
    ImageComposeScene(800, 600) {
        ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
            MaterialTheme {
                Column {
                    Text(stringResource(Res.string.app_name))
                    PomLoadingIndicator()
                    RoomPicker(emptyList(), null, false, {}, {}, {})
                }
            }
        }
    }.use { scene -> scene.render().close() }
}
