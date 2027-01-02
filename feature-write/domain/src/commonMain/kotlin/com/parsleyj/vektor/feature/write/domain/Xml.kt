package com.parsleyj.vektor.feature.write.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.document.model.internal.domain.asGroupOrNull
import com.parsleyj.vektor.document.projection.internal.domain.nestedViewportOf
import com.parsleyj.vektor.document.projection.internal.domain.rootViewportOf
import com.parsleyj.vektor.document.projection.internal.domain.viewportInside

/** A named attribute in the writer's ordered XML output. */
@InternalVektorApi
public data class XmlAttribute(
    val name: String,
    val value: String,
)

/** A node of the small XML tree the writer builds before serialising it. */
@InternalVektorApi
public sealed interface XmlNode {
    /** An element with ordered [attributes] and [children]. */
    public data class Element(
        val name: String,
        val attributes: List<XmlAttribute>,
        val children: List<XmlNode> = emptyList(),
    ) : XmlNode

    /** Character data, escaped on output. */
    public data class Text(
        val content: String,
    ) : XmlNode
}

/**
 * Where the writer is in the tree, and its issues (ADR-0027 §1).
 *
 * @property useTargets the elements a `<use>` names.
 * @property viewport the size of the viewport around the elements being written, which the percentages
 *   of a `transform-origin` measure; `null` when it is not known.
 */
@InternalVektorApi
public class WriteScope private constructor(
    internal val useTargets: Set<NodeId>,
    internal val viewport: Size?,
    private val isOnlyViewport: Boolean,
    private val issues: MutableList<SvgIssue>,
) {
    /** A scope for writing [doc], with the elements a `<use>` names. */
    public constructor(doc: SvgDocument, useTargets: Set<NodeId>) : this(
        useTargets = useTargets,
        viewport = rootViewportOf(root = doc.root),
        isOnlyViewport = !doc.root.hasInnerViewport(),
        issues = mutableListOf(),
    )

    /** The scope for [node]: a copy of what a `<use>` names can stand in any viewport of the document. */
    internal fun at(node: SvgNode): WriteScope =
        if (isOnlyViewport || node.nodeId !in useTargets) {
            this
        } else {
            around(viewport = null)
        }

    /** The scope for the children of [node]. */
    internal fun inside(node: SvgNode): WriteScope {
        val group = node.asGroupOrNull()
        val groupViewport = group?.viewport
        return if (group != null && group.nodeId in useTargets && groupViewport != null &&
            groupViewport.viewBox == null
        ) {
            around(viewport = null)
        } else {
            around(viewport = viewportInside(node = node, around = viewport))
        }
    }

    /** The issues raised so far, in order. */
    public fun issuesSnapshot(): List<SvgIssue> = issues.toList()

    /** Report that [what] on [element] was left out of the output. */
    internal fun unsupported(
        element: String,
        id: String?,
        what: String,
    ) {
        val label =
            if (id == null) {
                "<$element>"
            } else {
                "<$element $ID_ATTRIBUTE=\"${id.issueValue()}\">"
            }
        issues += SvgIssue(severity = Severity.Warning, message = "writeSvg: $label $what", source = null)
    }

    private fun around(viewport: Size?): WriteScope =
        WriteScope(useTargets = useTargets, viewport = viewport, isOnlyViewport = isOnlyViewport, issues = issues)
}

/** Whether an element below this one sets up a viewport for its content, as a nested `<svg>` and a `<symbol>` do. */
private fun SvgNode.hasInnerViewport(): Boolean =
    when (this) {
        is SvgSymbol -> {
            true
        }

        is SvgContainer -> {
            nestedViewportOf(node = this) != null || children.any { it.hasInnerViewport() }
        }

        is SvgPattern -> {
            tile.any { it.hasInnerViewport() }
        }

        is SvgGraphic, is SvgUse, is SvgText, is SvgGradient, is SvgSolidColor, is SvgFilter, is SvgView,
        is SvgTitle, is SvgDesc, is SvgMetadata,
        -> {
            false
        }
    }

/**
 * Serialise [root] to one line of well-formed markup. The last guard before
 * output: an attribute whose name is not a valid XML name (a `data-*` key
 * set through the edit API) or whose value holds a non-finite number is
 * dropped, and characters outside the XML 1.0 `Char` production become
 * U+FFFD; each is reported to [scope].
 */
@InternalVektorApi
public fun serialize(
    root: XmlNode,
    scope: WriteScope,
): String = StringBuilder().also { appendNode(sb = it, node = root, parent = root.name(), scope = scope) }.toString()

private fun appendNode(
    sb: StringBuilder,
    node: XmlNode,
    parent: String,
    scope: WriteScope,
) {
    when (node) {
        is XmlNode.Text -> {
            sb.append(escapeText(s = xmlChars(s = node.content, element = parent, where = TEXT_LABEL, scope = scope)))
        }

        is XmlNode.Element -> {
            sb.append('<').append(node.name)
            for (entry in node.attributes) {
                val name = entry.name
                val value = entry.value
                if (!writable(element = node.name, name = name, value = value, scope = scope)) {
                    continue
                }
                sb
                    .append(' ')
                    .append(name)
                    .append("=\"")
                    .append(escapeAttribute(s = xmlChars(s = value, element = node.name, where = name, scope = scope)))
                    .append('"')
            }
            if (node.children.isEmpty()) {
                sb.append("/>")
            } else {
                sb.append('>')
                node.children.forEach { appendNode(sb = sb, node = it, parent = node.name, scope = scope) }
                sb
                    .append("</")
                    .append(node.name)
                    .append('>')
            }
        }
    }
}

/** `data-` keys are non-empty and ASCII-only: letters, digits, `.`, `_`, `-` (ADR-0027 §2). */
private const val DATA_KEY_PATTERN: String = "[A-Za-z0-9._-]+"
private val DATA_KEY = Regex(pattern = DATA_KEY_PATTERN)
private const val TEXT_LABEL: String = "text"

private fun writable(
    element: String,
    name: String,
    value: String,
    scope: WriteScope,
): Boolean {
    val problem =
        when {
            name.startsWith(
                prefix = DATA_ATTRIBUTE_PREFIX,
            ) &&
                !DATA_KEY.matches(
                    input = name.removePrefix(prefix = DATA_ATTRIBUTE_PREFIX),
                )
            -> "is not an ASCII XML name"

            NON_FINITE_MARK in value -> "holds a non-finite number"

            else -> null
        }
    problem?.let {
        scope.unsupported(element = element, id = null, what = "drops attribute '${name.issueValue()}': it $it")
    }
    return problem == null
}

private fun isXmlChar(c: Char): Boolean =
    c == '\t' || c == '\n' || c == '\r' || c in ' '..'\uD7FF' || c in '\uE000'..'\uFFFD'

/**
 * [s] with every character outside the XML 1.0 `Char` production replaced
 * by U+FFFD (an unpaired surrogate included; a valid pair is kept),
 * reported once per string.
 */
private fun xmlChars(
    s: String,
    element: String,
    where: String,
    scope: WriteScope,
): String {
    val out = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        val pair = c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()
        when {
            pair -> out.append(c).append(s[i + 1]).also { i++ }
            isXmlChar(c = c) -> out.append(c)
            else -> out.append('\uFFFD')
        }
        i++
    }
    val clean = out.toString()
    if (clean != s) {
        scope.unsupported(
            element = element,
            id = null,
            what = "replaces characters outside XML 1.0 in '${where.issueValue()}' with U+FFFD",
        )
    }
    return clean
}

private fun XmlNode.name(): String =
    when (this) {
        is XmlNode.Element -> name
        is XmlNode.Text -> TEXT_LABEL
    }

internal fun escapeText(s: String): String =
    s
        .replace(
            oldValue = "&",
            newValue = "&amp;",
        ).replace(oldValue = "<", newValue = "&lt;")
        .replace(oldValue = ">", newValue = "&gt;")

/** Escapes `"` too, and the whitespace an XML reader would otherwise normalise to a space. */
internal fun escapeAttribute(s: String): String =
    escapeText(s = s)
        .replace(oldValue = "\"", newValue = "&quot;")
        .replace(oldValue = "\n", newValue = "&#10;")
        .replace(oldValue = "\r", newValue = "&#13;")
        .replace(oldValue = "\t", newValue = "&#9;")

/** Append `name="value"` unless [value] is null. */
internal fun MutableList<XmlAttribute>.attr(
    name: String,
    value: String?,
) {
    if (value != null) {
        add(element = XmlAttribute(name = name, value = value))
    }
}
