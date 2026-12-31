package com.chow.pomegranate.ui.screen.login

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.network.CasVerificationMethod
import com.chow.pomegranate.ui.component.CasVerificationForm
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LoginLayoutTest {
    @Test
    fun webVpnSheetKeepsTheFormAndCanBeDismissedWhenIdle() {
        val busy = mutableStateOf(true)
        var cancelled = false
        val messages = SnackbarHostState()
        var form = Rect.Zero
        var verification = Rect.Zero
        ImageComposeScene(390, 844) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { form = it.boundsInRoot() })
                    WebVpnVerificationSheet(busy.value, messages, { cancelled = true }) {
                        CasVerificationForm(
                            method = CasVerificationMethod.Sms, methods = listOf(CasVerificationMethod.Sms),
                            image = null, enabled = !busy.value, canResend = false,
                            onMethod = {}, onRefresh = {}, onSendCode = {}, onVerify = {}, onCancel = {},
                            modifier = Modifier.onGloballyPositioned { verification = it.boundsInRoot() },
                        )
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun settle() = repeat(15) { scene.render(time).close(); time += 80_000_000L }
            fun tapOutside() {
                for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(type, Offset(180f, 65f), type = PointerType.Touch)
                }
                settle()
            }
            settle()
            assertEquals(844f, form.height)
            assertTrue(verification.height > 150f && verification.bottom <= form.bottom)
            tapOutside()
            assertTrue(!cancelled)
            busy.value = false
            settle()
            tapOutside()
            assertTrue(cancelled)
        }
    }

    @Test
    fun avatarOutlineMovesWithoutRotatingThePortraitAndSettlesOnSuccess() {
        val success = mutableStateOf(0f)
        for (compact in listOf(false, true)) {
            val side = if (compact) 80 else 132
            ImageComposeScene(side, side) {
                MaterialTheme { LoginAvatar(compact, success, null, true) {} }
            }.use { scene ->
                fun frame(ms: Long) = scene.render(ms * 1_000_000).use { image ->
                    Bitmap.makeFromImage(image).use { bitmap ->
                        IntArray(side * side) { bitmap.getColor(it % side, it / side) }
                    }
                }
                success.value = 0f
                frame(0)
                val initial = frame(0)
                val moving = frame(800)
                val held = frame(2000)
                val circle = frame(3200)
                assertTrue(!initial.contentEquals(moving))
                assertTrue(!initial.contentEquals(circle))
                // 旋转期间七瓣轮廓围成的面积稳定，收圆后面积增大。
                fun outlineArea(pixels: IntArray) = (0 until side).sumOf { row ->
                    val line = row * side until (row + 1) * side
                    val left = line.firstOrNull { pixels[it] ushr 24 > 0 } ?: return@sumOf 0
                    line.last { pixels[it] ushr 24 > 0 } - left + 1
                }
                assertTrue(kotlin.math.abs(outlineArea(held) - outlineArea(initial)) < side)
                assertTrue(outlineArea(circle) > outlineArea(held))
                for (pixels in listOf(moving, held, circle)) {
                    for (y in side / 4 until side * 3 / 4) {
                        for (x in side / 4 until side * 3 / 4) {
                            assertEquals(initial[y * side + x], pixels[y * side + x])
                        }
                    }
                    assertEquals(0, pixels[0] ushr 24)
                }
                // 同样回到七瓣轮廓时，朝向仍应随时间变化。
                assertTrue(!initial.contentEquals(frame(4400)))
                success.value = 1f
                val finish = frame(6800)
                assertTrue(circle.contentEquals(finish))
                assertTrue(finish.contentEquals(frame(7400)))
            }
        }
    }

    @Test
    fun floatingLabelsKeepTheFormInPlaceWhenSwitchingFields() {
        for (size in LoginFieldSize.entries) {
            val requesters = List(2) { FocusRequester() }
            val bounds = MutableList(2) { Rect.Zero }
            ImageComposeScene(340, 200) {
                MaterialTheme {
                    Column {
                        requesters.forEachIndexed { index, requester ->
                            if (index > 0) Spacer(Modifier.height(size.gap))
                            LoginField(
                                rememberTextFieldState(),
                                Modifier.fillMaxWidth().focusRequester(requester)
                                    .onGloballyPositioned { bounds[index] = it.boundsInRoot() },
                                size, "Label", "Placeholder", true, KeyboardOptions.Default,
                                {}, secure = index == 1,
                            )
                        }
                    }
                }
            }.use { scene ->
                scene.render(0L).close()
                val initial = bounds.toList()
                assertTrue(initial.all { it.height >= size.height.value })
                requesters.forEachIndexed { index, requester ->
                    assertTrue(requester.requestFocus())
                    repeat(8) { frame ->
                        scene.render((index * 8 + frame + 1) * 50_000_000L).close()
                        assertEquals(initial, bounds, "size=$size field=$index frame=$frame")
                    }
                }
            }
        }
    }

    @Test
    fun openingAndReversingOptionsMovesTheWholeFormWithoutOverlappingFields() {
        for (split in listOf(false, true)) {
            val expanded = mutableStateOf(false)
            var form = Rect.Zero
            var more = Rect.Zero
            var options = Rect.Zero
            var submit = Rect.Zero
            var captchaTop = 0f
            var passwordTop = 0f
            val height = if (split) 412 else 844
            ImageComposeScene(if (split) 864 else 390, height) {
                MaterialTheme(motionScheme = MotionScheme.expressive()) {
                    LoginLayout(height.dp, split, {}, true, {}, Modifier.fillMaxSize()) { size ->
                        item(key = "credentials") {
                            Column(Modifier.onGloballyPositioned { form = it.boundsInRoot() }) {
                                Spacer(Modifier.size(120.dp, 64.dp))
                                LoginExtraFields(expanded.value, 6.dp) {
                                    Spacer(Modifier.size(120.dp, 58.dp).onGloballyPositioned {
                                        captchaTop = it.positionInRoot().y
                                    })
                                    Spacer(Modifier.size(120.dp, 58.dp).onGloballyPositioned {
                                        passwordTop = it.positionInRoot().y
                                    })
                                }
                                if (!split) Spacer(Modifier.size(120.dp, 48.dp).onGloballyPositioned {
                                    more = it.boundsInRoot()
                                })
                                Spacer(Modifier.size(120.dp, 48.dp).onGloballyPositioned { options = it.boundsInRoot() })
                            }
                        }
                        item(key = "submit") {
                            Spacer(Modifier.size(120.dp, 54.dp).onGloballyPositioned { submit = it.boundsInRoot() })
                        }
                    }
                }
            }.use { scene ->
                scene.render(0L).close()
                val gap = submit.top - options.bottom
                assertEquals(if (split) 4f else 8f, gap)
                val collapsedHeight = if (split) 64f else 112f
                assertEquals(collapsedHeight, options.top - form.top)
                var intermediate = false
                for (frame in 1..130) {
                    if (frame in listOf(1, 8, 14, 72)) expanded.value = !expanded.value
                    scene.render(frame * 16_000_000L).close()
                    val context = "split=$split frame=$frame"
                    assertEquals(form.bottom, options.bottom, context)
                    assertEquals(gap, submit.top - options.bottom, context)
                    if (!split) assertEquals(more.bottom, options.top, context)
                    val revealed = options.top - form.top - collapsedHeight
                    if (revealed in 1f..127f) {
                        intermediate = true
                        assertEquals(64f, passwordTop - captchaTop, context)
                    }
                    if (frame == 70) {
                        assertEquals(128f, revealed, context)
                        assertEquals(passwordTop + 58f, if (split) options.top else more.top, context)
                    }
                }
                assertTrue(intermediate)
                assertEquals(collapsedHeight, options.top - form.top)
            }
        }
    }

    @Test
    fun portraitKeyboardKeepsVisibleFieldsAndTitleInPlace() {
        val available = mutableStateOf(728)
        val success = mutableStateOf(0f)
        val requesters = List(2) { FocusRequester() }
        val bounds = MutableList(3) { Rect.Zero }
        ImageComposeScene(390, 728) {
            MaterialTheme {
                Box {
                    LoginLayout(
                        windowHeight = 844.dp,
                        split = false,
                        back = {},
                        showHeader = true,
                        header = { compact ->
                            LoginAvatar(compact, success, null, true) {}
                            Text("Title", Modifier.onGloballyPositioned { bounds[0] = it.boundsInRoot() })
                        },
                        modifier = Modifier.fillMaxWidth().height(available.value.dp),
                    ) { size ->
                        item {
                            Column {
                                requesters.forEachIndexed { i, requester ->
                                    if (i > 0) Spacer(Modifier.height(size.field.gap))
                                    LoginField(
                                        rememberTextFieldState(),
                                        Modifier.fillMaxWidth().focusRequester(requester)
                                            .onGloballyPositioned { bounds[i + 1] = it.boundsInRoot() },
                                        size.field, "Label", "Hint", true, KeyboardOptions.Default,
                                        {}, secure = i == 1,
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(126.dp)) }
                    }
                }
            }
        }.use { scene ->
            scene.render(0L).close()
            val initial = bounds.toList()
            assertTrue(initial.all { it.height > 0 && it.bottom <= 380f })
            var time = 0L
            for ((i, height) in listOf(530, 415, 380, 728).withIndex()) {
                assertTrue(requesters[if (i == 0) 0 else 1].requestFocus())
                available.value = height
                repeat(6) {
                    time += 60_000_000L
                    scene.render(time).close()
                    assertEquals(initial, bounds, "available height = $height")
                }
            }
        }
    }

    @Test
    fun landscapeAvatarKeepsItsSizeWhenKeyboardOpensAndCloses() {
        val available = mutableStateOf(360)
        var avatar = IntSize.Zero
        var avatarBottom = 0f
        val success = mutableStateOf(0f)
        ImageComposeScene(864, 360) {
            MaterialTheme {
                Box {
                    LoginLayout(
                        windowHeight = 412.dp,
                        split = true,
                        back = {},
                        showHeader = true,
                        header = { compact ->
                            LoginAvatar(
                                compact, success, null, true,
                                modifier = Modifier.onGloballyPositioned {
                                    avatar = it.size
                                    avatarBottom = it.positionInRoot().y + it.size.height
                                },
                            ) {}
                            Text("Title", Modifier.loginHeaderDetail())
                            Spacer(Modifier.loginHeaderDetail().height(48.dp))
                        },
                        modifier = Modifier.fillMaxWidth().height(available.value.dp),
                    ) {}
                }
            }
        }.use { scene ->
            // 直接检查头像布局，轮廓变形和视口裁剪都不应改变其尺寸。
            for ((index, height) in listOf(360, 230, 160, 106, 360).withIndex()) {
                available.value = height
                scene.render(index * 600_000_000L).close()
                assertEquals(IntSize(132, 132), avatar, "available height = $height")
                assertTrue(avatarBottom <= height, "avatar bottom = $avatarBottom, available height = $height")
            }
        }
    }

    @Test
    fun phoneAndTabletPlaceHeaderBesideTheFormAndKeepSubmitVisible() {
        checkLayout(568, 320, fields = 2)
        checkLayout(640, 360, fields = 3)
        checkLayout(864, 412, fields = 4)
        checkLayout(1180, 820, fields = 4)
    }

    @Test
    fun portraitKeepsTitleAboveTheFormAndFullWidthButton() {
        checkLayout(390, 844, fields = 2)
        checkLayout(412, 766, fields = 4)
        checkLayout(390, 844, fields = 4)
        checkLayout(412, 915, fields = 4)
    }

    private fun checkLayout(width: Int, height: Int, fields: Int) {
        val landscape = width > height
        val available = height - if (landscape) 52 else 116
        var avatar = Rect.Zero
        var title = Rect.Zero
        var input = Rect.Zero
        var button = Rect.Zero
        ImageComposeScene(width, available) {
            MaterialTheme {
                LoginLayout(
                    windowHeight = height.dp,
                    split = landscape,
                    back = {},
                    showHeader = true,
                    header = { compact ->
                        Spacer(Modifier.size(if (compact) 80.dp else 132.dp)
                            .onGloballyPositioned { avatar = it.boundsInRoot() })
                        Spacer(Modifier.height(loginTitleGap(compact, landscape)))
                        Text("Academic Affairs", Modifier.onGloballyPositioned { title = it.boundsInRoot() },
                            style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(50.dp))
                    },
                    modifier = Modifier.fillMaxSize(),
                ) { size ->
                    item {
                        Column {
                            repeat(fields) { index ->
                                if (index > 0) Spacer(Modifier.height(size.field.gap))
                                LoginField(
                                    rememberTextFieldState(),
                                    Modifier.fillMaxWidth().onGloballyPositioned {
                                        if (index == 0) input = it.boundsInRoot()
                                    },
                                    size.field, "Student ID", "Enter student ID", true,
                                    KeyboardOptions.Default, {},
                                )
                            }
                            if (size.field != LoginFieldSize.Short) {
                                LoginOptionsButton(expanded = fields > 2, enabled = true) {}
                            }
                            Spacer(Modifier.fillMaxWidth().height(48.dp + size.spaceBelowOptions))
                        }
                    }
                    item {
                        Spacer(Modifier.fillMaxWidth().height(54.dp).onGloballyPositioned {
                            button = it.boundsInRoot()
                        })
                    }
                }
            }
        }.use { scene ->
            repeat(4) { scene.render(it * 100_000_000L).close() }
            val description = "${width}x$height title=$title field=$input submit=$button"
            assertTrue(input.height >= 56 && title.height > 0, description)
            assertEquals(54f, button.height, description)
            if (landscape) {
                assertTrue(title.right < input.left, description)
                assertEquals(if (avatar.height == 80f) 6f else 14f, title.top - avatar.bottom, description)
            } else {
                assertTrue(avatar.top >= 14f, description)
                assertEquals(if (avatar.height == 80f) 16f else 24f, title.top - avatar.bottom, description)
                assertTrue(title.bottom < input.top, description)
            }
            assertEquals(input.width, button.width, description)
        }
    }
}
