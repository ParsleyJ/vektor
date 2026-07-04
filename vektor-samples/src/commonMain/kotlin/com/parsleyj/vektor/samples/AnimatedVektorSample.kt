package com.parsleyj.vektor.samples

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.AnimatedVektor
import com.parsleyj.vektor.compose.animate
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style

/**
 * Demonstrates [AnimatedVektor] (issue #166): Compose's animation runtime
 * drives a VeKTor document through *declared attribute bindings* instead
 * of a hand-written per-frame `doc.set(...)` fold (compare
 * [DashRevealSample], which shows the manual technique).
 *
 * One `rememberInfiniteTransition` progress value feeds two bindings:
 * - a **direct** binding pulsing the circle's radius through the
 *   `SvgCircle.R` lens, addressed by svg id;
 * - a **transform** binding fading the square's opacity through
 *   `Attributes.Style` (`copy` over the current style), addressed by
 *   svg id.
 *
 * The base document is built once in `remember`; the per-frame derived
 * document exists only inside AnimatedVektor (never in a
 * `mutableStateOf`), and structural sharing keeps every untouched node
 * reference-equal frame to frame.
 */
@Composable
fun AnimatedVektorSample() {
    val doc = remember { buildAnimatedBindingsDocument() }

    val transition = rememberInfiniteTransition(label = "animatedVektor")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "animatedVektorProgress",
    )

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVektor(
            document = doc,
            modifier = Modifier.fillMaxSize(),
        ) {
            animate("pulse", SvgCircle.R, 10f + 15f * progress)
            animate("fader", Attributes.Style) { style: Style -> style.copy(opacity = 0.15f + 0.85f * progress) }
        }
    }
}

/** The static base document: a pulsing circle and a fading square. */
private fun buildAnimatedBindingsDocument(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
            circle(
                cx = 32f,
                cy = 50f,
                r = 10f,
                style = Style(fill = Paint.Solid(Color.Resolved(0.16f, 0.43f, 0.69f, 1f))),
                id = "pulse",
            )
            rect(
                x = 58f,
                y = 36f,
                width = 28f,
                height = 28f,
                style = Style(fill = Paint.Solid(Color.Resolved(0.69f, 0.32f, 0.16f, 1f))),
                id = "fader",
            )
        }
    }
