package com.spartan.ui.screens

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.view.WindowCompat
import androidx.window.core.layout.WindowWidthSizeClass
import com.spartan.ui.components.SampleLabel
import com.spartan.ui.components.saidAlready
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.TodayColors

/** The page under every tab: plain white, so the block of color above it is the loudest thing there. */
@Composable
internal fun tabPage(): Color = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface

/**
 * A tab that opens on a block of color with its rows below. A wide window stands the block beside the rows,
 * from top to bottom, so the answer stays in sight and the page is not one phone column in an empty room.
 * [poster] paints itself, because on a phone more than the block can scroll with it. [modifier] is for the rows.
 */
@Composable
internal fun PosterPage(
    block: TodayColors,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    spacing: Arrangement.Vertical = Arrangement.Top,
    poster: @Composable () -> Unit,
    rows: LazyListScope.() -> Unit,
) {
    val page = tabPage()
    val wide = isWideWindow()
    Box(Modifier.fillMaxSize()) {
        Row {
            if (wide) {
                Column(
                    Modifier.weight(0.42f).fillMaxHeight().background(block.fill).semantics { isTraversalGroup = true }
                        .verticalScroll(rememberScrollState()).navigationBarsPadding(),
                ) { poster() }
            }
            LazyColumn(
                Modifier.weight(0.58f).fillMaxHeight().background(page).then(modifier).semantics { isTraversalGroup = true },
                listState, verticalArrangement = spacing,
            ) {
                item(key = "poster") { if (wide) Spacer(Modifier.statusBarsPadding().height(Spacing.md)) else poster() }
                rows()
            }
        }
        StatusStrip(block, page, listState)
    }
}

/** Room for two columns: a tablet, or a large phone on its side. */
@Composable
internal fun isWideWindow(): Boolean =
    currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass == WindowWidthSizeClass.EXPANDED

/** The end of a tab's rows. Beside a rail nothing else keeps them clear of the gesture bar. */
internal fun LazyListScope.pageEnd() = item(key = "end") { Spacer(Modifier.navigationBarsPadding().height(Spacing.section)) }

/** How much smaller the answer and the score are drawn on a page narrower than 360dp, so a small phone still shows the action. */
internal fun posterScale(width: Dp): Float = (width / 360.dp).coerceAtMost(1f)

/** A tab's one answer, as large as its longest word allows: a word is never broken, however large the text setting.
 * [said] when what holds it already says it. */
@Composable
internal fun LoudText(text: String, style: TextStyle, size: Dp = 54.dp, said: Boolean = false) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = Spacing.lg, bottom = Spacing.md)) {
        val measurer = rememberTextMeasurer()
        val fitted = with(LocalDensity.current) {
            val wanted = size.toPx() * posterScale(maxWidth) * fontScale.coerceIn(1f, 1.3f)
            val widest = text.split(' ').maxOf { measurer.measure(it, style.copy(fontSize = wanted.toSp()), softWrap = false).size.width }
            (wanted * minOf(1f, constraints.maxWidth / (widest + 1f))).toSp()
        }
        Text(text, if (said) Modifier.saidAlready() else Modifier.semantics { heading() }, style = style.copy(fontSize = fitted, lineHeight = 1.em))
    }
}

/** The tab's name, and whose readings these are when they are the sample's. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PosterTop(tab: String, onSampleData: (() -> Unit)?) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(tab, Modifier.heightIn(min = MinTouchTarget).wrapContentHeight().padding(end = Spacing.md), style = MaterialTheme.typography.titleSmall)
        onSampleData?.let { SampleLabel(it, Modifier.background(MaterialTheme.colorScheme.surface, CircleShape).padding(horizontal = Spacing.md)) }
    }
}

/** The strip that last set the clock's color, so one that is leaving never undoes the next one's. */
private var statusOwner: Any? = null

/** The clock shares the block only on a full-width phone. A rail or two panes need one neutral strip, and so does a tab with no block. */
@Composable
internal fun StatusStrip(block: TodayColors?, page: Color, listState: LazyListState) {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window
    val compact = currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass == WindowWidthSizeClass.COMPACT
    val onBlock by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    val behind = block?.takeIf { compact && onBlock && window != null }
    if (behind != null && window != null) {
        val darkIcons = behind.ink.luminance() < 0.5f
        val pageIcons = !isSystemInDarkTheme()
        DisposableEffect(window, view, darkIcons, pageIcons) {
            val controller = WindowCompat.getInsetsController(window, view)
            val me = Any()
            statusOwner = me
            controller.isAppearanceLightStatusBars = darkIcons
            // While tabs cross-fade the next one has already set its own, and that must stand.
            onDispose { if (statusOwner === me) controller.isAppearanceLightStatusBars = pageIcons }
        }
    }
    Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(behind?.fill ?: page))
}
