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
                    title = "Frame over photo",
                    description =
                        "AC1, R6, R21: slots sit at their template element's place in the paint order, so decor " +
                            "painted above a photo covers it, and still never blocks its taps.",
                    content = { FrameOverPhotoDemo() },
                ),
                CustomExample(
                    title = "Gutter shading",
                    description =
                        "AC2, R7: a template gradient with multiply " +
                            "blend shades the slot beneath it.",
                    content = { GutterShadingDemo() },
                ),
                CustomExample(
                    title = "Clip corners",
                    description =
                        "AC3, R17-R20: irregular clip corners apply to slot content with smooth edges at any zoom; " +
                            "clipping None lifts them.",
                    content = { ClipCornersDemo() },
                ),
                CustomExample(
                    title = "Runtime sticker",
                    description =
                        "AC4, R2, R8: a slot with no template element, placed Top, Below, " +
                            "Above or TopOfGroup of a named template node.",
                    content = { RuntimeStickerDemo() },
                ),
                CustomExample(
                    title = "Reorder",
                    description =
                        "AC5, R9, R10: changing slot order restacks them " +
                            "without reloading the template.",
                    content = { ReorderDemo() },
                ),
                CustomExample(
                    title = "Drag six photos",
                    description =
                        "AC6, R26-R28, R31: moving a slot changes only its layer; no " +
                            "slot content recomposes and the frame rate holds.",
                    content = { DragSixPhotosDemo() },
                ),
                CustomExample(
                    title = "Zoom alignment",
                    description =
                        "AC7, R11-R16: slot geometry queries follow zoom, pan and rotation " +
                            "exactly, so chrome drawn from them stays glued.",
                    content = { ZoomAlignmentDemo() },
                ),
                CustomExample(
                    title = "Slot parity",
                    description =
                        "AC8, R32: a slotted spread is pixel-equal to the same " +
                            "spread drawn by the template alone.",
                    content = { ParityToggleDemo() },
                ),
                CustomExample(
                    title = "Overlap input",
                    description =
                        "AC9, R22, R24: overlapping slots take taps top first; unconsumed " +
                            "taps fall through; input targets report their id.",
                    content = { OverlapInputDemo() },
                ),
                CustomExample(
                    title = "Spread scroller",
                    description =
                        "AC10, R29, R30: sixty spreads of eight slots each; slots are " +
                            "released as pages leave, heap and load time stay flat.",
                    content = { SpreadScrollerDemo() },
                ),
            ),
    )
