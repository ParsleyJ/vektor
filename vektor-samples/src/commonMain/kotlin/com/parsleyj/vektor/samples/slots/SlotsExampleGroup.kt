package com.parsleyj.vektor.samples.slots

import com.parsleyj.vektor.samples.CustomExample
import com.parsleyj.vektor.samples.ExampleGroup
import kotlinx.collections.immutable.persistentListOf

/** The catalog's "Slots" group: ten demos, each provable by hand. */
internal val SLOTS_EXAMPLE_GROUP: ExampleGroup =
    ExampleGroup(
        name = "Slots",
        entries =
            persistentListOf(
                CustomExample(
                    title = "Ring over tile",
                    description =
                        "Slots sit at their template element's place in the paint order, so decor " +
                            "painted above a tile covers it, and still never blocks its taps.",
                    content = { RingOverTileDemo() },
                ),
                CustomExample(
                    title = "Multiply shading",
                    description =
                        "A template gradient with multiply " +
                            "blend shades the slot beneath it.",
                    content = { MultiplyShadingDemo() },
                ),
                CustomExample(
                    title = "Clip corners",
                    description =
                        "Irregular clip corners apply to slot content with smooth edges at any zoom; " +
                            "clipping None lifts them.",
                    content = { ClipCornersDemo() },
                ),
                CustomExample(
                    title = "Runtime badge",
                    description =
                        "A slot with no template element, placed Top, Below, " +
                            "Above or TopOfGroup of a named template node.",
                    content = { RuntimeBadgeDemo() },
                ),
                CustomExample(
                    title = "Reorder",
                    description =
                        "Changing slot order restacks them " +
                            "without reloading the template.",
                    content = { ReorderDemo() },
                ),
                CustomExample(
                    title = "Drag six tiles",
                    description =
                        "Moving a slot changes only its layer; no " +
                            "slot content recomposes and the frame rate holds.",
                    content = { DragSixTilesDemo() },
                ),
                CustomExample(
                    title = "Zoom alignment",
                    description =
                        "Slot geometry queries follow zoom, pan and rotation " +
                            "exactly, so chrome drawn from them stays glued.",
                    content = { ZoomAlignmentDemo() },
                ),
                CustomExample(
                    title = "Slot parity",
                    description =
                        "A slotted board is pixel-equal to the same " +
                            "board drawn by the template alone.",
                    content = { ParityToggleDemo() },
                ),
                CustomExample(
                    title = "Overlap input",
                    description =
                        "Overlapping slots take taps top first; unconsumed " +
                            "taps fall through; input targets report their id.",
                    content = { OverlapInputDemo() },
                ),
                CustomExample(
                    title = "Board scroller",
                    description =
                        "Sixty boards of eight slots each; slots are " +
                            "released as boards leave, heap and load time stay flat.",
                    content = { BoardScrollerDemo() },
                ),
            ),
    )
