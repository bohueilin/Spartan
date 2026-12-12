package com.spartan.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import com.spartan.R
import com.spartan.ui.theme.Daybreak
import com.spartan.ui.theme.Radius
import com.spartan.ui.theme.Spacing

/** Keep all information on solid sky. The valley can shrink independently of scaled text. */
@Composable
fun DaybreakHero(
    modifier: Modifier = Modifier,
    dusk: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val sky = when {
        dark && dusk -> Daybreak.duskDark
        dark -> Daybreak.dawnDark
        dusk -> Daybreak.dusk
        else -> Daybreak.dawn
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = sky,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(Radius.hero),
    ) {
        Column {
            Column(
                Modifier.fillMaxWidth().padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.xl),
                content = content,
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val largeType = LocalDensity.current.fontScale > 1.3f
                val landscapeHeight = if (largeType) {
                    maxOf(Daybreak.compactLandscapeHeight, maxWidth * 0.26f)
                } else minOf(maxWidth * 0.4f, Daybreak.maxLandscapeHeight)
                Image(
                    painterResource(if (dusk) R.drawable.daybreak_dusk else R.drawable.daybreak_dawn),
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().height(landscapeHeight).drawWithCache {
                        // A wide crop can start below the transparent edge of the illustration.
                        val fade = Brush.verticalGradient(
                            listOf(sky, sky.copy(alpha = 0f)), endY = size.height * 0.18f,
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(fade)
                        }
                    },
                    alignment = BiasAlignment(0f, -0.56f),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}
