package knotary.buildlogic

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.SAXException
import java.io.File
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

/** Reads the parts of a POM that FV-05 needs: its license elements and its parent. */
internal object PomReader {
    private val WHITESPACE: Regex = Regex(pattern = "\\s+")

    /** The parent coordinate that [pom] names, or null when it has none. */
    fun parentCoordinate(pom: File): String? {
        val document = readXml(pom = pom) ?: return null
        return parentOf(document = document)
    }

    fun parentOf(document: Document): String? {
        val project = document.documentElement ?: return null
        val parent = children(element = project, name = "parent").firstOrNull() ?: return null
        val group = textOf(element = parent, name = "groupId")
        val artifact = textOf(element = parent, name = "artifactId")
        val version = textOf(element = parent, name = "version")
        if (group.isEmpty() || artifact.isEmpty() || version.isEmpty()) {
            return null
        }
        return "$group:$artifact:$version"
    }

    fun readXml(pom: File): Document? =
        try {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = false
            factory.isValidating = false
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            factory.newDocumentBuilder().parse(pom)
        } catch (failure: SAXException) {
            null.also { System.err.println("FV-05: can't read ${pom.path}: ${failure.message.orEmpty()}") }
        } catch (failure: IOException) {
            null.also { System.err.println("FV-05: can't read ${pom.path}: ${failure.message.orEmpty()}") }
        } catch (failure: ParserConfigurationException) {
            null.also { System.err.println("FV-05: can't read ${pom.path}: ${failure.message.orEmpty()}") }
        }

    fun children(
        element: Element,
        name: String,
    ): List<Element> {
        val nodes = element.childNodes
        return (0 until nodes.length)
            .mapNotNull { index -> nodes.item(index) as? Element }
            .filter { it.tagName == name }
    }

    fun textOf(
        element: Element,
        name: String,
    ): String =
        children(element = element, name = name)
            .firstOrNull()
            ?.textContent
            ?.replace(regex = WHITESPACE, replacement = " ")
            ?.trim()
            .orEmpty()
}
