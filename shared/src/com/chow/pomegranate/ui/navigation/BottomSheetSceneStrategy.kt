package com.chow.pomegranate.ui.navigation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope

/** 将标记的导航目的地呈现为 Material3 底部弹层，保留下面的列表场景。 */
class BottomSheetSceneStrategy<T : Any>(private val listDetail: SceneStrategy<T>? = null) :
    SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        val entry = entries.lastOrNull() ?: return null
        val presentation = entry.metadata[BottomSheetMetadata] as? Presentation ?: return null
        if (presentation == Presentation.ListDetail) {
            listDetail?.let { strategy ->
                with(strategy) { calculateScene(entries) }?.let { return it }
            }
        }
        val previous = entries.dropLast(1)
        // 子页替换当前弹层的可见内容，返回时仍只弹出子页。
        val replacesSheet = presentation == Presentation.SheetPage && previous.size > 1 &&
            previous.last().metadata[BottomSheetMetadata] == Presentation.Sheet
        return BottomSheetScene(entry, previous, if (replacesSheet) previous.dropLast(1) else previous, onBack)
    }

    private enum class Presentation { Sheet, SheetPage, ListDetail }

    companion object {
        private const val BottomSheetMetadata = "pomegranate.bottomSheet"

        internal const val SheetWidthMetadata = "pomegranate.sheetMaxWidth"

        internal const val ScrollBottomInset = "pomegranate.scrollBottomInset"

        fun bottomSheet(maxWidth: Dp? = null, scrollBottomInset: Boolean = false): Map<String, Any> = buildMap {
            if (scrollBottomInset) put(ScrollBottomInset, true)
            put(BottomSheetMetadata, Presentation.Sheet)
            if (maxWidth != null) put(SheetWidthMetadata, maxWidth)
        }

        internal fun sheetPage(maxWidth: Dp? = null): Map<String, Any> = buildMap {
            put(BottomSheetMetadata, Presentation.SheetPage)
            if (maxWidth != null) put(SheetWidthMetadata, maxWidth)
        }

        fun adaptiveDetail(scrollBottomInset: Boolean = false): Map<String, Any> = buildMap {
            put(BottomSheetMetadata, Presentation.ListDetail)
            if (scrollBottomInset) put(ScrollBottomInset, true)
        }
    }
}

private val LocalSheetDragLock = compositionLocalOf<MutableState<Boolean>?> { null }

/** 列表中的竖向拖动只由列表处理，包括两次排序之间课程仍在移动时的触摸。 */
@Composable
internal fun Modifier.keepSheetStill(): Modifier {
    val locked = LocalSheetDragLock.current ?: return this
    return pointerInput(locked) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            locked.value = true
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
            } finally {
                locked.value = false
            }
        }
    }
}

/** 弹层本身是覆盖场景，不再嵌套普通 Dialog。 */
@OptIn(ExperimentalMaterial3Api::class)
private data class BottomSheetScene<T : Any>(
    private val entry: NavEntry<T>,
    override val previousEntries: List<NavEntry<T>>,
    override val overlaidEntries: List<NavEntry<T>>,
    private val onBack: () -> Unit,
) : OverlayScene<T> {
    override val key: Any = entry.contentKey
    override val entries: List<NavEntry<T>> = listOf(entry)
    override val content: @Composable () -> Unit = {
        val lifecycleOwner = rememberLifecycleOwner()
        val dragLock = remember { mutableStateOf(false) }
        ModalBottomSheet(
            onDismissRequest = onBack,
            sheetGesturesEnabled = !dragLock.value,
            sheetMaxWidth = entry.metadata[BottomSheetSceneStrategy.SheetWidthMetadata] as? Dp
                ?: BottomSheetDefaults.SheetMaxWidth,
            contentWindowInsets = {
                val insets = BottomSheetDefaults.modalWindowInsets
                if (entry.metadata[BottomSheetSceneStrategy.ScrollBottomInset] == true) {
                    insets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                } else insets
            },
            sheetState = rememberBottomSheetState(
                SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
            ),
        ) {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner, LocalSheetDragLock provides dragLock) {
                entry.Content()
            }
        }
    }
}
