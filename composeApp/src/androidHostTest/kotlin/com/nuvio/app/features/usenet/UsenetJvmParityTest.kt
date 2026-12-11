package com.nuvio.app.features.usenet

import java.io.StringReader
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

/** Fixture-only parity for staged date and XML helpers; no runtime parser switch. */
class UsenetJvmParityTest {
    /** Collects every difference, so one run shows them all; fails listing the first few. */
    private class Differences {
        private val found = mutableListOf<String>()

        fun check(expected: Any?, actual: Any?, input: String) {
            if (expected != actual) found += "$input\n    JVM:    $expected\n    common: $actual"
        }

        fun add(difference: String) {
            found += difference
        }

        fun assertNone() = assertTrue(found.isEmpty(), "${found.size} differences:\n" + found.distinct().take(12).joinToString("\n"))
    }

    // Dates

    @Test fun `indexer dates are read as java time read them`() {
        val random = Random(1123)
        val differences = Differences()
        repeat(5_000) {
            val instant = Instant.ofEpochSecond(random.nextLong(946_684_800, 1_924_992_000))
            val offset = ZoneOffset.ofTotalSeconds(random.nextInt(-72, 73) * 900)
            val rfc = DateTimeFormatter.RFC_1123_DATE_TIME.format(instant.atOffset(offset))
            differences.check(jvmDate(rfc), NewznabDates.parse(rfc), rfc)
            val withoutDay = rfc.substringAfter(", ")
            differences.check(jvmDate(withoutDay), NewznabDates.parse(withoutDay), withoutDay)
            val iso = instant.plusMillis(random.nextLong(0, 1_000)).toString()
            differences.check(jvmDate(iso), NewznabDates.parse(iso), iso)
        }
        differences.assertNone()
    }

    @Test fun `air dates are read as java time read them`() {
        val random = Random(8601)
        val differences = Differences()
        repeat(5_000) {
            val day = String.format(Locale.ROOT, "%04d-%02d-%02d", random.nextInt(1900, 2100), random.nextInt(0, 14), random.nextInt(0, 33))
            val jvm = runCatching { LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
            differences.check(jvm, NewznabDates.day(day), day)
        }
        differences.assertNone()
    }

    private fun jvmDate(value: String): Long? =
        runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()

    // XML

    @Test fun `indexer answers are read as DOM read them`() {
        val random = Random(2010)
        val differences = Differences()
        repeat(400) { index ->
            val xml = feed(random, crlf = index % 3 == 0)
            // The JVM parser refused a byte order mark in text; the common reader skips it.
            try {
                assertSameTree(jvmDocument(xml.removePrefix("﻿")), UsenetXml.parse(xml), "document $index")
            } catch (e: AssertionError) {
                differences.add(e.message.orEmpty())
            }
        }
        differences.assertNone()
    }

    private fun jvmDocument(xml: String): Element = DocumentBuilderFactory.newInstance()
        .apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "")
            setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "")
        }
        .newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement

    private fun assertSameTree(dom: Element, common: UsenetXmlElement, path: String) {
        val here = "$path/${dom.tagName}"
        assertEquals(dom.tagName, common.qualifiedName, here)
        assertEquals(dom.textContent, common.textContent, "$here text")
        val attributes = dom.attributes
        for (i in 0 until attributes.length) {
            val attribute = attributes.item(i)
            if (attribute.nodeName == "xmlns" || attribute.nodeName.startsWith("xmlns:")) continue
            assertEquals(attribute.nodeValue, common.attribute(attribute.nodeName), "$here@${attribute.nodeName}")
        }
        assertEquals("", common.attribute("absent"), "$here@absent")
        val domChildren = (0 until dom.childNodes.length).map { dom.childNodes.item(it) }
            .filter { it.nodeType == Node.ELEMENT_NODE }.map { it as Element }
        val commonChildren = common.nodes.filterIsInstance<UsenetXmlElement>()
        assertEquals(domChildren.map { it.tagName }, commonChildren.map { it.qualifiedName }, "$here children")
        domChildren.zip(commonChildren).forEach { (d, c) -> assertSameTree(d, c, here) }
    }

    /** A Newznab answer with the markup indexers send: entities, CDATA, comments, both quote styles. */
    private fun feed(random: Random, crlf: Boolean): String {
        val newline = if (crlf) "\r\n" else "\n"
        fun text(): String = buildString {
            repeat(random.nextInt(1, 6)) {
                append(listOf("Title", "Ünïcödé", "日本語", "A.B-C_D", "  spaced  ", "tab\there", "😀").random(random))
                append(listOf(" ", ".", "&amp;", "&lt;", "&gt;", "&quot;", "&apos;", "&#233;", "&#x1F600;", newline,
                    "<![CDATA[<b>&raw</b>]]>", "<!-- note -->", "<?pi data?>").random(random))
            }
        }
        fun value(quote: Char): String = buildString {
            repeat(random.nextInt(0, 5)) {
                append(listOf("https://x.test/get?id=1&amp;r=key", "100", "Ab Cd", "&#233;", "&#10;", "&#9;", "&lt;b&gt;",
                    if (quote == '"') "it's" else "say \"hi\"", "space  twice").random(random))
            }
        }
        fun attribute(name: String): String {
            val quote = if (random.nextBoolean()) '"' else '\''
            return " $name=$quote${value(quote)}$quote"
        }
        return buildString {
            if (random.nextBoolean()) append('﻿')
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>").append(newline)
            if (random.nextBoolean()) append("<!-- indexer -->").append(newline)
            append("<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\"")
            append(" xmlns:newznab=\"http://www.newznab.com/DTD/2010/feeds/attributes/\">").append(newline)
            append("  <channel>").append(newline)
            append("    <atom:link").append(attribute("href")).append(" rel=\"self\"/>").append(newline)
            append("    <newznab:response offset=\"0\"").append(attribute("total")).append("/>").append(newline)
            repeat(random.nextInt(0, 6)) {
                append("    <item>").append(newline)
                append("      <title>").append(text()).append("</title>").append(newline)
                append("      <guid isPermaLink=\"true\">").append(text()).append("</guid>").append(newline)
                append("      <link>").append(text()).append("</link>").append(newline)
                append("      <pubDate>").append(text()).append("</pubDate>").append(newline)
                append("      <enclosure").append(attribute("url")).append(attribute("length"))
                    .append(" type=\"application/x-nzb\"/>").append(newline)
                repeat(random.nextInt(0, 4)) {
                    append("      <newznab:attr").append(attribute("name")).append(attribute("value")).append(" />").append(newline)
                }
                if (random.nextBoolean()) append("      <description>").append(text()).append("</description>").append(newline)
                append("    </item>").append(newline)
            }
            append("  </channel>").append(newline).append("</rss>")
            if (random.nextBoolean()) append(newline)
        }
    }
}
