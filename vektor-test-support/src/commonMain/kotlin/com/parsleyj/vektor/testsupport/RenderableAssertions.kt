package com.parsleyj.vektor.testsupport

import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import kotlin.test.fail

/**
 * Narrow [node] to [Container], failing the test with the actual variant
 * name otherwise.
 *
 * The house rule forbids `as?` / `is` narrowing on a sealed hierarchy, so
 * every projection test that wanted a typed child wrote out the same
 * exhaustive `when` with four dead arms. These five functions are that `when`,
 * written once: adding a [Renderable] subtype breaks *here* at compile time
 * and nowhere else in the test sets.
 *
 * @param node the renderable to narrow.
 * @return [node] typed as [Container].
 */
public fun asContainer(node: Renderable): Container =
    when (node) {
        is Container -> node

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail(message = "expected Container, got ${node::class.simpleName}")
    }

/**
 * Narrow [node] to [PathLike] — see [asContainer].
 *
 * @param node the renderable to narrow.
 * @return [node] typed as [PathLike].
 */
public fun asPathLike(node: Renderable): PathLike =
    when (node) {
        is PathLike -> node

        is Container,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail(message = "expected PathLike, got ${node::class.simpleName}")
    }

/**
 * Narrow [node] to [ImageLike] — see [asContainer].
 *
 * @param node the renderable to narrow.
 * @return [node] typed as [ImageLike].
 */
public fun asImageLike(node: Renderable): ImageLike =
    when (node) {
        is ImageLike -> node

        is Container,
        is PathLike,
        is TextLike,
        is SlotMarker,
        -> fail(message = "expected ImageLike, got ${node::class.simpleName}")
    }

/**
 * Narrow [node] to [TextLike] — see [asContainer].
 *
 * @param node the renderable to narrow.
 * @return [node] typed as [TextLike].
 */
public fun asTextLike(node: Renderable): TextLike =
    when (node) {
        is TextLike -> node

        is Container,
        is PathLike,
        is ImageLike,
        is SlotMarker,
        -> fail(message = "expected TextLike, got ${node::class.simpleName}")
    }

/**
 * Narrow [node] to [SlotMarker] — see [asContainer].
 *
 * @param node the renderable to narrow.
 * @return [node] typed as [SlotMarker].
 */
public fun asSlotMarker(node: Renderable): SlotMarker =
    when (node) {
        is SlotMarker -> node

        is Container,
        is PathLike,
        is ImageLike,
        is TextLike,
        -> fail(message = "expected SlotMarker, got ${node::class.simpleName}")
    }
