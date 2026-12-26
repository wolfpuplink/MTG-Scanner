package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Layouts for tablets, in particular held sideways. A phone's screen is always upright.

/** Whether there's more room beside things than below them. */
@Composable
internal fun isSideways() = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp && it.screenWidthDp >= 600 }

/** Keeps a page of text and fields from being stretched across a tablet. */
internal fun Modifier.readable() = fillMaxWidth().wrapContentWidth().widthIn(max = 720.dp).fillMaxWidth()

/** A list that goes on in more columns where there's room for them. */
@Composable
internal fun WideList(
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    gap: Dp = 0.dp,
    columns: GridCells = GridCells.Adaptive(360.dp),
    content: LazyGridScope.() -> Unit,
) = LazyVerticalGrid(
    columns, modifier, state, contentPadding,
    verticalArrangement = Arrangement.spacedBy(gap), horizontalArrangement = Arrangement.spacedBy(gap), content = content,
)

/** Something that takes a whole line, such as a heading. */
internal fun LazyGridScope.line(key: Any? = null, content: @Composable () -> Unit) = item(key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** Two boxes side by side on a phone, and more where there's room. */
@Composable
internal fun boxColumns() = if (LocalConfiguration.current.screenWidthDp < 600) GridCells.Fixed(2) else GridCells.Adaptive(230.dp)
