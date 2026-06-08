package com.parsleyj.vektor.poc.parse

import com.parsleyj.vektor.poc.dom.SvgCircle
import com.parsleyj.vektor.poc.dom.SvgClipPath
import com.parsleyj.vektor.poc.dom.SvgContainerNode
import com.parsleyj.vektor.poc.dom.SvgDefs
import com.parsleyj.vektor.poc.dom.SvgDocument
import com.parsleyj.vektor.poc.dom.SvgEllipse
import com.parsleyj.vektor.poc.dom.SvgGroup
import com.parsleyj.vektor.poc.dom.SvgImage
import com.parsleyj.vektor.poc.dom.SvgLine
import com.parsleyj.vektor.poc.dom.SvgLinearGradient
import com.parsleyj.vektor.poc.dom.SvgNode
import com.parsleyj.vektor.poc.dom.SvgPath
import com.parsleyj.vektor.poc.dom.SvgPolygon
import com.parsleyj.vektor.poc.dom.SvgPolyline
import com.parsleyj.vektor.poc.dom.SvgRadialGradient
import com.parsleyj.vektor.poc.dom.SvgRect
import com.parsleyj.vektor.poc.dom.SvgStop
import com.parsleyj.vektor.poc.dom.SvgSvg
import com.parsleyj.vektor.poc.dom.SvgText
import com.parsleyj.vektor.poc.dom.SvgTspan
import com.parsleyj.vektor.poc.dom.SvgUnknown
import com.parsleyj.vektor.poc.dom.SvgUse

class SvgParseException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

object SvgParser {

    fun parse(xml: String, strict: Boolean = false): ParseResult {
        val issues = mutableListOf<SvgIssue>()
        val rootSvg = try {
            buildTree(XmlPull(xml), issues, strict)
        } catch (t: SvgParseException) {
            throw t
        } catch (t: Throwable) {
            throw SvgParseException("XML is not well-formed: ${t.message}", t)
        }
        val doc = SvgDocument(rootSvg)
        return ParseResult(doc, issues)
    }

    private fun buildTree(reader: XmlPull, issues: MutableList<SvgIssue>, strict: Boolean): SvgSvg {
        var rootSvg: SvgSvg? = null
        val stack = ArrayDeque<SvgContainerNode>()
        var textBuffer = StringBuilder()

        loop@ while (true) {
            when (reader.next()) {
                XmlEvent.START -> {
                    flushText(stack, textBuffer)
                    textBuffer = StringBuilder()
                    val name = stripNamespace(reader.name)
                    val node = factory(name, issues, strict)
                    val rawAttrs = HashMap<String, String>(reader.attributeCount)
                    for (i in 0 until reader.attributeCount) {
                        rawAttrs[stripNamespace(reader.attributeName(i))] = reader.attributeValue(i)
                    }
                    val styleAttrs = Coercion.parseStyle(rawAttrs["style"])
                    for ((k, v) in styleAttrs) {
                        if (k !in rawAttrs) rawAttrs[k] = v
                    }
                    for ((k, v) in rawAttrs) node.attributes.setSilently(k, v)

                    if (node is SvgSvg && rootSvg == null) rootSvg = node
                    if (stack.isNotEmpty()) stack.last().appendChildSilently(node)

                    if (node is SvgContainerNode) stack.addLast(node)
                }
                XmlEvent.END -> {
                    flushText(stack, textBuffer)
                    textBuffer = StringBuilder()
                    val endName = stripNamespace(reader.name)
                    if (stack.isNotEmpty() && stack.last().tag == endName) {
                        stack.removeLast()
                    }
                }
                XmlEvent.TEXT -> textBuffer.append(reader.text)
                XmlEvent.EOF -> break@loop
            }
        }
        return rootSvg ?: throw SvgParseException("no <svg> root element found")
    }

    private fun stripNamespace(qname: String): String {
        val colon = qname.indexOf(':')
        return if (colon < 0) qname else qname.substring(colon + 1)
    }

    private fun flushText(stack: ArrayDeque<SvgContainerNode>, buf: StringBuilder) {
        if (buf.isEmpty()) return
        val text = buf.toString()
        if (text.isBlank()) return
        when (val parent = stack.lastOrNull()) {
            is SvgText -> parent.content = (parent.content ?: "") + text
            is SvgTspan -> parent.content = (parent.content ?: "") + text
            else -> Unit
        }
    }

    private fun factory(localName: String, issues: MutableList<SvgIssue>, strict: Boolean): SvgNode = when (localName) {
        "svg" -> SvgSvg()
        "g" -> SvgGroup()
        "defs" -> SvgDefs()
        "clipPath" -> SvgClipPath()
        "rect" -> SvgRect()
        "circle" -> SvgCircle()
        "ellipse" -> SvgEllipse()
        "line" -> SvgLine()
        "polygon" -> SvgPolygon()
        "polyline" -> SvgPolyline()
        "path" -> SvgPath()
        "use" -> SvgUse()
        "linearGradient" -> SvgLinearGradient()
        "radialGradient" -> SvgRadialGradient()
        "stop" -> SvgStop()
        "text" -> SvgText()
        "tspan" -> SvgTspan()
        "image" -> SvgImage()
        else -> {
            val issue = SvgIssue(Severity.Warning, "unknown element <$localName>; preserved as SvgUnknown")
            issues += issue
            if (strict) throw SvgParseException(issue.message)
            SvgUnknown(localName)
        }
    }
}
