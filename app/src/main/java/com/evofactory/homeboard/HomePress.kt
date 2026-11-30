package com.evofactory.homeboard

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The remote's Home button, pressed while HomeBoard was the app in front (or its screensaver showed).
 * Only the Home button helper ([HomeOverrideService]) sees the button: Android never passes it to apps.
 *
 * Every dialog, menu, full screen camera and clip closes, every row and column scrolls back to its
 * start, and the launcher goes to its Home tab. Once it's all there already, Home does what Back
 * does, so pressing it again cycles the selection the same way. Home pressed in another app brings
 * HomeBoard back on the tab it was on, without this.
 */
object HomePress {
    var count by mutableIntStateOf(0)
        private set

    /** The last press found everything in place: it moves the selection as Back does */
    var stepsLikeBack = false
        private set

    /** Set by the launcher while its Home tab shows */
    var onHomeTab = false

    // Dialogs, menus and full screen pictures showing (CloseOnHomePress)
    private var open = 0
    private val scrolls = mutableListOf<HomeScroll>()

    /** [inLauncher] false when the screensaver showed: that press only ends it */
    fun press(inLauncher: Boolean = true) {
        val unmoved = scrolls.filterNot { it.atStart() }
        stepsLikeBack = inLauncher && onHomeTab && open == 0 && unmoved.isEmpty()
        count++
        AppLog.i(
            "HomeOverride",
            if (stepsLikeBack) {
                "Home pressed in HomeBoard, all in place: moving the selection as Back does"
            } else {
                "Home pressed in HomeBoard: closing $open open, scrolling back ${unmoved.size}, going to the Home tab"
            },
        )
    }

    /** Scrolls every row and column showing back to its start */
    suspend fun scrollBack() = coroutineScope { scrolls.toList().forEach { launch { it.reset() } } }

    private class HomeScroll(val atStart: () -> Boolean, val reset: suspend () -> Unit)

    @Composable
    internal fun Register(atStart: () -> Boolean, reset: suspend () -> Unit) {
        val currentAtStart by rememberUpdatedState(atStart)
        val currentReset by rememberUpdatedState(reset)
        DisposableEffect(Unit) {
            val entry = HomeScroll({ currentAtStart() }, { currentReset() })
            scrolls += entry
            onDispose { scrolls -= entry }
        }
    }

    @Composable
    internal fun RegisterOpen() {
        DisposableEffect(Unit) {
            open++
            onDispose { open-- }
        }
    }
}

/** Calls [onClose] once when Home is pressed after this was shown */
@Composable
fun CloseOnHomePress(onClose: () -> Unit) {
    HomePress.RegisterOpen()
    val shownAt = remember { HomePress.count }
    val close by rememberUpdatedState(onClose)
    if (HomePress.count != shownAt) LaunchedEffect(Unit) { close() }
}

/** Scrolled back to its start by Home; anywhere else, Home first does that */
@Composable
fun ScrollBackOnHomePress(atStart: () -> Boolean, reset: suspend () -> Unit) = HomePress.Register(atStart, reset)

@Composable
fun ScrollBackOnHomePress(state: ScrollState) = HomePress.Register({ state.value == 0 }, { state.animateScrollTo(0) })

@Composable
fun ScrollBackOnHomePress(state: LazyListState) = HomePress.Register(
    { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 },
    { state.animateScrollToItem(0) },
)
