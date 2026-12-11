package com.parsleyj.vektor.samples

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.slotResolver

/** The `<rect>` id the z-order demo's slotResolver matches and replaces with a Button. */
internal const val SLOT_Z_TARGET_ID: String = "slot-target"

private const val SLOT_Z_CANVAS_HEIGHT_DP = 220
private const val SLOT_Z_CONTROL_GAP_DP = 12

/**
 * **Slot z-order** demo: a slot rect followed in document order by a
 * translucent circle. The circle comes after the slot, so it should be drawn
 * over the slotted button. The switch turns the slot on and off.
 */
@Composable
internal fun SlotZOrderDemo() {
    var isSlotActive by remember { mutableStateOf(value = false) }
    val resolver =
        remember(isSlotActive) {
            slotResolver(keys = isSlotActive) { node ->
                if (isSlotActive && node.id == SLOT_Z_TARGET_ID) {
                    { _ -> Button(onClick = {}, modifier = Modifier.fillMaxSize()) { Text("Slot button") } }
                } else {
                    null
                }
            }
        }
    Column(verticalArrangement = Arrangement.spacedBy(SLOT_Z_CONTROL_GAP_DP.dp)) {
        Row(
            modifier =
                Modifier.toggleable(
                    value = isSlotActive,
                    role = Role.Switch,
                    onValueChange = { isSlotActive = it },
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SLOT_Z_CONTROL_GAP_DP.dp),
        ) {
            Switch(checked = isSlotActive, onCheckedChange = null)
            Text("Slot active")
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(SLOT_Z_CANVAS_HEIGHT_DP.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline),
            contentAlignment = Alignment.Center,
        ) {
            Vektor(svg = SLOT_Z_ORDER_SVG, modifier = Modifier.fillMaxSize(), slotResolver = resolver)
        }
        Text(
            text = "The circle comes after the slot in the document, so it should be drawn over the button.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
