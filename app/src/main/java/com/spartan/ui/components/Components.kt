package com.spartan.ui.components

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.spartan.R
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.Radius
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.onTodayColor
import com.spartan.ui.theme.rememberReducedMotion
import com.spartan.ui.theme.todayColor
import kotlin.math.roundToInt

/** Page gutter shared by every screen, so edges line up when switching tabs. */
val PageGutter = Spacing.xl

/**
 * For words inside something that already says them in its own sentence. TalkBack reads that sentence and
 * then any words left inside, so without this it says everything twice.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.saidAlready(): Modifier = semantics { invisibleToUser() }

/** Words and rows never run wider than this, however wide the window. */
val PageWidth = 600.dp

/** The gutter in px at [width]: a wide window centres the page and lets pictures run past it. */
internal fun Density.pageGutter(width: Float): Float =
    maxOf(PageGutter.toPx(), (width - PageWidth.toPx()) / 2 + PageGutter.toPx())

/**
 * Keeps content inside the page's gutters while anything drawn behind it spans the full width. An
 * [outdent] starts it that much further left, for a small mark centred in a larger touch target.
 */
internal fun Modifier.pageGutter(outdent: Dp = 0.dp): Modifier = layout { measurable, constraints ->
    val gutter = pageGutter(constraints.maxWidth.toFloat()).roundToInt()
    val start = gutter - outdent.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = -start - gutter))
    layout(placeable.width + start + gutter, placeable.height) { placeable.placeRelative(start, 0) }
}

/**
 * A quiet block of the page's own green, with no outline and no shadow. White with a shadow is kept
 * for the one thing to do next (Today's next step), so no other card ever competes with it.
 */
@Composable
fun SpartanCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    contentPadding: PaddingValues = PaddingValues(Spacing.xl),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.card)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, onClick = onClick) else Modifier),
        shape = shape,
        color = containerColor,
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

/** Rows that belong together: 2dp apart, rounded as one block on the outside. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/**
 * One row of a [RowGroup]: a title, a line under it that says how things stand now, and a control or
 * value at the end. The whole row is the target. [modifier] goes inside the fill, so a toggleable
 * row passes its toggleable there. Words wrap and are never cut off; at large text the icon goes
 * first, because it only repeats the title.
 */
@Composable
fun GroupRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .background(colors.surfaceContainer, RoundedCornerShape(4.dp))
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .then(modifier)
            .heightIn(min = 64.dp)
            .padding(horizontal = Spacing.xl, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        if (icon != null && LocalDensity.current.fontScale <= 1.3f) {
            Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
        trailing?.invoke()
    }
}

/** A [RowGroup] row that is one switch: the whole row turns it on and off, and it is read out once. */
@Composable
fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, subtitle: String? = null, icon: ImageVector? = null) {
    GroupRow(
        title, Modifier.toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange), subtitle, icon,
        trailing = { Switch(checked, onCheckedChange = null) },
    )
}

/**
 * A [RowGroup] row that opens in place. For what is worth having but not worth reading every day:
 * how a number is worked out, what a file holds. Closed until pressed.
 */
@Composable
fun DisclosureRow(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (open) R.string.daybreak_expanded else R.string.daybreak_collapsed)
    val colors = MaterialTheme.colorScheme
    val still = rememberReducedMotion()
    Column(Modifier.background(colors.surfaceContainer, RoundedCornerShape(4.dp))) {
        GroupRow(title, Modifier.semantics { stateDescription = state }, subtitle, onClick = { open = !open }, trailing = {
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = colors.onSurfaceVariant)
        })
        AnimatedVisibility(
            open,
            enter = if (still) EnterTransition.None else expandVertically(Motion.settle()) + fadeIn(Motion.settle()),
            exit = if (still) ExitTransition.None else shrinkVertically(Motion.settle()) + fadeOut(Motion.press()),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm), content = content,
            )
        }
    }
}

/** A choice in a set: picked shows as a check as well as the fill, never by colour alone. */
@Composable
fun CheckFilterChip(label: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        enabled = enabled,
        leadingIcon = if (selected) {
            { Icon(Icons.Filled.Done, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
    )
}

/**
 * The top of Insights, Progress and You. The tab's name is small because the bar already says it;
 * the [headline] is what the tab has to tell you today, in one short sentence without a full stop.
 * The label beside it says whose readings these are: the sample's own, or a [source] such as the last
 * import. It drops below the name when there is no room for both.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TabHeader(
    tab: String,
    headline: String,
    supporting: String? = null,
    onSampleData: (() -> Unit)? = null,
    source: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.sm)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            // As tall as the label beside it, so the headline stands at the same height on every tab.
            Text(
                tab, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(min = MinTouchTarget).wrapContentHeight().padding(end = Spacing.md),
            )
            onSampleData?.let { SampleLabel(it) }
            source?.invoke()
        }
        Text(
            headline,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        supporting?.let {
            Text(
                it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
    }
}

/**
 * Says the readings on this screen are not the person's own, on every screen that shows sample
 * readings: nobody may mistake them for theirs. Pressing it goes to where their own can be added.
 */
@Composable
fun SampleLabel(onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = MinTouchTarget),
        contentPadding = PaddingValues(0.dp),
    ) {
        Text(stringResource(R.string.checkin_sample_data), style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * Section title with an optional trailing text action ("See all"). When the two do not fit side by
 * side, the action moves below, so the title is never squeezed until it breaks inside a word.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    FlowRow(
        modifier.fillMaxWidth().padding(top = Spacing.section, bottom = Spacing.md),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.align(Alignment.CenterVertically).semantics { heading() },
        )
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) { Text(action, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** A 56dp pill at rest that squares up under the finger, so a press is felt before anything opens. */
@Composable
internal fun pressShape(interactions: InteractionSource): Shape {
    val pressed by interactions.collectIsPressedAsState()
    val corner by animateDpAsState(
        if (pressed && !rememberReducedMotion()) 14.dp else 28.dp,
        Motion.press(), label = "pressShape",
    )
    return RoundedCornerShape(corner)
}

/**
 * The one main thing to do on a screen: a 56dp teal pill. The label is centred, so one that wraps at
 * large text stays balanced. Disabled keeps a readable label: it is often the only explanation.
 */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val colors = MaterialTheme.colorScheme
    PillButton(text, onClick, modifier, enabled, icon, colors.primary, colors.onPrimary)
}

/** Any other action with a button of its own: the same pill in the pale teal. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val colors = MaterialTheme.colorScheme
    PillButton(text, onClick, modifier, enabled, icon, colors.primaryContainer, colors.onPrimaryContainer)
}

/**
 * For the one thing that brings today's readings in: the color that means today, and larger words, so
 * it cannot be taken for one more teal link.
 */
@Composable
fun TodayButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    PillButton(text, onClick, modifier, enabled, null, todayColor(), onTodayColor(), MaterialTheme.typography.titleLarge)

@Composable
private fun PillButton(
    text: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, icon: ImageVector?, container: Color, content: Color,
    style: TextStyle = MaterialTheme.typography.labelLarge,
) {
    val interactions = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 56.dp),
        shape = pressShape(interactions),
        colors = ButtonDefaults.buttonColors(
            containerColor = container, contentColor = content,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        interactionSource = interactions,
    ) {
        icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(Spacing.sm)) }
        Text(text, style = style, textAlign = TextAlign.Center)
    }
}

/**
 * Every bottom sheet: a title, a body that scrolls by itself, and [actions] that stay in reach under
 * it however long the body or large the text. Pass a [scroll] only to move it from outside.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpartanSheet(
    title: String,
    onDismiss: () -> Unit,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(), // a tall sheet stops under the clock, not behind it
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.imePadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(horizontal = PageGutter)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.semantics { heading() })
                content()
                if (actions == null) Spacer(Modifier.height(Spacing.xxl))
            }
            actions?.let { Column(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = Spacing.md), content = it) }
        }
    }
}

/**
 * Android's own clock for choosing a time of day, in minutes after midnight and on the device's 12 or
 * 24-hour setting. Where the dial would not fit (a short window or large text) it asks for digits.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClockDialog(title: String, minute: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(minute / 60, minute % 60, DateFormat.is24HourFormat(context))
    val dialFits = LocalConfiguration.current.screenHeightDp >= 560 && LocalDensity.current.fontScale <= 1.3f
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) {
            // The clock is 280dp wide, so 16dp a side is what a 320dp phone can spare.
            Column(Modifier.width(IntrinsicSize.Max).padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                // Material marks AM or PM in the amber no other part of Spartan uses.
                val colors = TimePickerDefaults.colors(
                    periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (dialFits) TimePicker(state, colors = colors) else TimeInput(state, colors = colors)
                Row(Modifier.align(Alignment.End)) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), style = MaterialTheme.typography.labelLarge) }
                    TextButton(onClick = { onPick(state.hour * 60 + state.minute) }) {
                        Text(stringResource(R.string.common_save), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

/**
 * Every pushed (non-tab) screen: a back arrow, the page title set large in the content, a scrolling
 * body, and an optional bottom bar for the page's one main action. [intro] is the one sentence that
 * says what the page is for. Once the large title has scrolled away the bar carries it, so a long
 * page never loses its name. Pages never draw their own title. A page showing sample readings gives
 * [onSampleData], which puts the same label in the bar that the tabs carry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScaffold(
    title: String,
    onBack: () -> Unit,
    bottomBar: (@Composable () -> Unit)? = null,
    intro: String? = null,
    onSampleData: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val listState = rememberLazyListState()
    val titleGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    if (titleGone) Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = { onSampleData?.let { SampleLabel(it, Modifier.padding(end = PageGutter)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (bottomBar != null) {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = PageWidth).padding(horizontal = PageGutter, vertical = Spacing.md)) { bottomBar() }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = PageWidth).fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = PageGutter, end = PageGutter, bottom = Spacing.section),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                item(key = "page-title") {
                    Column(Modifier.padding(bottom = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text(
                            title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        intro?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                content()
            }
        }
    }
}

/** A [DetailScaffold] whose body is one simple column — for forms and short settings pages. */
@Composable
fun DetailPage(title: String, onBack: () -> Unit, intro: String? = null, content: @Composable ColumnScope.() -> Unit) {
    DetailScaffold(title, onBack, intro = intro) {
        item { Column(verticalArrangement = Arrangement.spacedBy(Spacing.md), content = content) }
    }
}

/** Material sizes the slider's focus node from the thumb, independently of the outer padding. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpartanSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
) {
    val interactions = remember { MutableInteractionSource() }
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        modifier = modifier,
        enabled = enabled,
        steps = steps,
        interactionSource = interactions,
        thumb = {
            SliderDefaults.Thumb(
                interactionSource = interactions,
                enabled = enabled,
                thumbSize = DpSize(4.dp, MinTouchTarget),
            )
        },
    )
}
