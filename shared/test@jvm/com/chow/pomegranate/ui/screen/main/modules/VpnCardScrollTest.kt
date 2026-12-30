package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.vpn.VpnSite
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VpnCardScrollTest {
    @Test
    fun headingFollowsScrollOnlyWhenAccountsOverflowAndSnapsOnRelease() {
        val count = mutableIntStateOf(1)
        lateinit var behavior: TopAppBarScrollBehavior
        lateinit var scope: CoroutineScope
        var height = 0
        ImageComposeScene(360, 400) {
            MaterialTheme(motionScheme = MotionScheme.expressive()) {
                val list = rememberLazyListState()
                scope = rememberCoroutineScope()
                behavior = rememberVpnCardScrollBehavior(list)
                SiteHeading(VpnSite(), behavior.state.collapsedFraction, Modifier.onSizeChanged { height = it.height })
                LazyColumn(state = list) {
                    items(count.intValue) { Spacer(Modifier.height(64.dp)) }
                }
            }
        }.use { scene ->
            var time = 0L
            fun advance(frames: Int = 2) {
                repeat(frames) {
                    time += 16_000_000L
                    scene.render(time).close()
                }
            }

            fun drag(fraction: Float) {
                val delta = Offset(0f, behavior.state.heightOffsetLimit * fraction)
                val connection = behavior.nestedScrollConnection
                val consumed = connection.onPreScroll(delta, NestedScrollSource.UserInput)
                connection.onPostScroll(Offset.Zero, delta - consumed, NestedScrollSource.UserInput)
                advance()
            }

            fun release() {
                scope.launch { behavior.nestedScrollConnection.onPostFling(Velocity.Zero, Velocity.Zero) }
                advance(50)
            }

            advance()
            val expanded = height
            drag(1f)
            assertEquals(0f, behavior.state.collapsedFraction, .001f)
            count.intValue = 16
            advance()
            drag(.65f)
            val partial = height
            assertEquals(.65f, behavior.state.collapsedFraction, .001f)
            drag(-.4f)
            assertTrue(height in (partial + 1) until expanded)
            release()
            assertEquals(0f, behavior.state.collapsedFraction, .001f)
            assertEquals(expanded, height)
            drag(.65f)
            release()
            assertEquals(1f, behavior.state.collapsedFraction, .001f)
            assertTrue(height in 1 until partial)
            drag(-1f)
            assertEquals(expanded, height)
        }
    }
}
