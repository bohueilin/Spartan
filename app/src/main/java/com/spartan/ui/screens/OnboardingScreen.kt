package com.spartan.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.RecoveryZone
import com.spartan.ui.components.Landscape
import com.spartan.ui.components.PageGutter
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.dayScene

private val SunRadius = 58.dp

/** Less than this and the sun has no sky to rise into. */
private val LeastPicture = 190.dp

/**
 * The first screen: a morning, what Spartan makes of it, and three ways to begin. Nothing is asked
 * and nothing is assumed: sample data is a choice of its own, never what happens without a file.
 */
@Composable
fun OnboardingScreen(
    state: MainUiState,
    onImport: () -> Unit,
    onDismissImport: () -> Unit,
    onContinue: (sample: Boolean) -> Unit,
) {
    val scene = dayScene(RecoveryZone.YELLOW)
    val scroll = rememberScrollState()
    val words: @Composable () -> Unit = { Welcome(state, onImport, onDismissImport, onContinue) }
    Surface(Modifier.fillMaxSize(), color = scene.page) {
        BoxWithConstraints {
            // The words and the three choices need about 420dp at normal text. The picture takes what
            // is left above them, so nobody has to scroll to find a way in.
            val window = maxHeight
            val bar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val room = window - bar - 420.dp * LocalDensity.current.fontScale
            if (room < LeastPicture && maxWidth > window) {
                Row {
                    Landscape(scene, window, Modifier.weight(1f).fillMaxHeight(), SunRadius) {}
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.verticalScroll(scroll)) { words() }
                    }
                }
            } else {
                val picture = minOf(maxOf(room, LeastPicture), window * 0.45f)
                Column(Modifier.verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
                    Landscape(scene, picture, sunRadius = SunRadius) { Spacer(Modifier.height(picture)) }
                    Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) { words() }
                }
                // Words never run into the clock: the page's colour fills in behind it before they get there.
                Box(
                    Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).drawBehind {
                        drawRect(scene.page, alpha = ((scroll.value - picture.toPx()) / 24.dp.toPx() + 3f).coerceIn(0f, 1f))
                    },
                )
            }
        }
    }
}

@Composable
private fun Welcome(
    state: MainUiState,
    onImport: () -> Unit,
    onDismissImport: () -> Unit,
    onContinue: (sample: Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val importing = state.whoopImport?.inProgress == true
    Column(Modifier.widthIn(max = 540.dp).fillMaxWidth().padding(horizontal = PageGutter, vertical = Spacing.lg)) {
        Text(
            stringResource(R.string.onboarding_tagline), Modifier.semantics { heading() },
            // Two even lines, never one word left alone on the second.
            style = MaterialTheme.typography.displaySmall.copy(lineBreak = LineBreak.Heading), color = colors.onSurface,
        )
        Text(
            stringResource(R.string.onboarding_intro), Modifier.padding(top = Spacing.md, bottom = Spacing.xxl),
            style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant,
        )
        state.whoopImport?.let {
            WhoopImportResultCard(it, onDismissImport)
            Spacer(Modifier.height(Spacing.md))
        }
        PrimaryButton(stringResource(R.string.onboarding_import), onImport, Modifier.fillMaxWidth(), enabled = !importing)
        // A build that can sign in to WHOOP has a real source, so it never offers the sample.
        if (!state.whoopSignInAvailable) {
            SecondaryButton(
                stringResource(R.string.onboarding_sample), { onContinue(true) },
                Modifier.padding(top = Spacing.md).fillMaxWidth(), enabled = !importing,
            )
        }
        TextButton(
            onClick = { onContinue(false) }, enabled = !importing,
            colors = ButtonDefaults.textButtonColors(disabledContentColor = colors.onSurfaceVariant),
            modifier = Modifier.padding(top = Spacing.xs).fillMaxWidth().heightIn(min = MinTouchTarget),
        ) {
            Text(stringResource(R.string.onboarding_skip), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
        Text(
            stringResource(R.string.wellness_disclaimer), Modifier.padding(top = Spacing.lg, bottom = Spacing.lg),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        )
    }
}
