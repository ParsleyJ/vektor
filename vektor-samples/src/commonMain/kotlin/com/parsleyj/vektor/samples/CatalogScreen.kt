package com.parsleyj.vektor.samples

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList

/**
 * The catalog list: every [ExampleGroup] rendered as a section header
 * followed by a clickable row per [Example]. Tapping a row reports the
 * chosen entry's [Catalog.exampleId] through [onSelect], which the host
 * ([App]) turns into navigation to the detail screen.
 *
 * A single scrolling [LazyColumn] holds all groups; later catalog tasks add
 * entries by appending to [Catalog.groups], no screen changes needed.
 * Scroll position is saveable state, so the host's navigation restores it
 * when returning from a detail screen.
 */
@Composable
internal fun CatalogScreen(
    groups: ImmutableList<ExampleGroup>,
    onSelect: (exampleId: String) -> Unit,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (group in groups) {
            item(key = "header:${group.name}") {
                GroupHeader(name = group.name)
            }
            items(items = group.entries, key = { Catalog.exampleId(group, it) }) { entry ->
                ExampleRow(example = entry, onClick = { onSelect(Catalog.exampleId(group, entry)) })
            }
        }
    }
}

/** A section header naming an [ExampleGroup], drawn above its rows. */
@Composable
private fun GroupHeader(name: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

/**
 * One clickable catalog row: the entry's [Example.title] on the left and a
 * `›` chevron affordance on the right. Tapping the whole row invokes
 * [onClick].
 */
@Composable
private fun ExampleRow(
    example: Example,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = example.title,
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = "›",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
