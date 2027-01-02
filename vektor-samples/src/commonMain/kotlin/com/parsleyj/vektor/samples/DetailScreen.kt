package com.parsleyj.vektor.samples

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor

private const val DETAIL_BODY_INSET_DP = 16
private const val DETAIL_SECTION_GAP_DP = 16
private const val TOP_BAR_INSET_DP = 4
private const val TOP_BAR_TITLE_GAP_DP = 8
private const val SVG_PREVIEW_HEIGHT_DP = 280
private const val SOURCE_TOGGLE_INSET_DP = 8
private const val SOURCE_PANEL_MAX_HEIGHT_DP = 240
private const val SOURCE_PANEL_INSET_DP = 8

/**
 * The detail view for one [Example]: a top bar (back button + title) over
 * the entry's body. Branches exhaustively on the sealed [Example]:
 *  - [SvgExample] → renders its inline SVG in a bordered box, shows the
 *    description, and offers a collapsible raw-source view;
 *  - [CustomExample] → runs the entry's own composable, then the description.
 *
 * [onBack] returns to the catalog list.
 */
@Composable
internal fun DetailScreen(
    example: Example,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        DetailTopBar(title = example.title, onBack = onBack)
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(state = rememberScrollState())
                    .padding(all = DETAIL_BODY_INSET_DP.dp),
            verticalArrangement = Arrangement.spacedBy(space = DETAIL_SECTION_GAP_DP.dp),
        ) {
            when (example) {
                is SvgExample -> SvgExampleBody(example = example)
                is CustomExample -> CustomExampleBody(example = example)
            }
        }
    }
}

/** The detail top bar: a back [TextButton] and the example [title]. */
@Composable
private fun DetailTopBar(
    title: String,
    onBack: () -> Unit,
) {
    Surface(tonalElevation = 2.dp) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TOP_BAR_INSET_DP.dp, vertical = TOP_BAR_INSET_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text(text = "‹ Back")
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = TOP_BAR_TITLE_GAP_DP.dp),
            )
        }
    }
}

/**
 * Renders an [SvgExample]: renders its inline SVG in a bordered box, then the
 * description and a collapsible "Show source" panel.
 */
@Composable
private fun SvgExampleBody(example: SvgExample) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(height = SVG_PREVIEW_HEIGHT_DP.dp)
                .border(width = 1.dp, color = MaterialTheme.colorScheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        Vektor(
            svg = example.svg,
            modifier = Modifier.fillMaxSize(),
            onIssue = {},
        )
    }
    Text(
        text = example.description,
        style = MaterialTheme.typography.bodyMedium,
    )
    SourceSection(source = { example.svg })
}

/** Renders a [CustomExample]: its own composable body, then the description. */
@Composable
private fun CustomExampleBody(example: CustomExample) {
    example.content()
    Text(
        text = example.description,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/**
 * A collapsible "Show source" panel. Tapping the header reveals the raw SVG
 * text returned by [source] in a scrollable monospace block. [source] is only
 * invoked while the panel is expanded, so a collapsed panel costs nothing even
 * when the text is expensive to produce (e.g. a live document serialisation).
 */
@Composable
internal fun SourceSection(source: () -> String) {
    var expanded by remember { mutableStateOf(value = false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text =
                if (expanded) {
                    "▾ Hide source"
                } else {
                    "▸ Show source"
                },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = SOURCE_TOGGLE_INSET_DP.dp),
        )
        if (expanded) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = source(),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier =
                        Modifier
                            .heightIn(max = SOURCE_PANEL_MAX_HEIGHT_DP.dp)
                            .verticalScroll(state = rememberScrollState())
                            .horizontalScroll(state = rememberScrollState())
                            .padding(all = SOURCE_PANEL_INSET_DP.dp),
                )
            }
        }
    }
}
