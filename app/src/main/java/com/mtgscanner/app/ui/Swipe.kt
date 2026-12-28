package com.mtgscanner.app.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlin.math.abs

/** The pages that go with [Tabs]. Swiping moves between them, and [onPick] hears of it. */
@Composable
internal fun SwipePages(
    selected: Int, count: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier,
    /** Off while leaving the page would lose something. Swiping does nothing at all then. */
    enabled: Boolean = true,
    content: @Composable ColumnScope.(page: Int) -> Unit,
) {
    val page = selected.coerceIn(0, count - 1)
    val pager = rememberPagerState(page) { count }
    val pick by rememberUpdatedState(onPick)
    // A swipe that's past halfway has picked its page already, so there's nothing left to do for that one.
    LaunchedEffect(page, count) { if (pager.targetPage != page) pager.animateScrollToPage(page) }
    LaunchedEffect(pager) { snapshotFlow { pager.targetPage }.drop(1).collect { pick(it) } }
    HorizontalPager(
        pager, (if (enabled) modifier else modifier.draggable(rememberDraggableState {}, Orientation.Horizontal)).fillMaxSize(),
        verticalAlignment = Alignment.Top, userScrollEnabled = enabled,
    ) { Column(Modifier.fillMaxSize()) { content(it) } }
}

/**
 * Calls [onSwipe] with 1 for a swipe to what's next and -1 for one to what's before. What's inside comes first: only a
 * swipe that starts where it can't scroll any further counts.
 */
@Composable
internal fun Modifier.onSwipe(enabled: Boolean = true, onSwipe: (Int) -> Unit): Modifier {
    if (!enabled) return this
    val act by rememberUpdatedState(onSwipe)
    val density = LocalDensity.current
    val swipe = remember(density) { with(density) { Swipe(64.dp.toPx(), 500.dp.toPx()) { act(it) } } }
    return nestedScroll(swipe).draggable(
        rememberDraggableState { swipe.moved += it }, Orientation.Horizontal,
        onDragStarted = { swipe.start() }, onDragStopped = { swipe.end(it) },
    )
}

private class Swipe(val far: Float, val fast: Float, val act: (Int) -> Unit) : NestedScrollConnection {
    var moved = 0f
    private var scrolled = false

    fun start() { moved = 0f; scrolled = false }

    fun end(speed: Float) {
        val by = moved
        val counts = !scrolled && (abs(by) > far || abs(speed) > fast && speed * by > 0)
        start()
        if (counts) act(if (by < 0) 1 else -1)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) {
            if (consumed.x != 0f) scrolled = true
            moved += available.x
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity { end(available.x); return Velocity.Zero }
}
