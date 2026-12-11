package com.nuvio.app.features.usenet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UsenetXmlBoundedTest {
    @Test
    fun readsNamespacedRssAndMixedContent() {
        val root = UsenetXml.parse(
            """<rss xmlns:n="urn:newznab"><channel><item><title>A &amp; B &#x1F600; <![CDATA[<raw>]]></title><n:attr name="size" value="123"/><enclosure url="https://x.test/get?a=1&amp;b=2"/></item></channel></rss>""",
        )
        val item = root.elementsNamed("item").single()
        assertEquals("A & B 😀 <raw>", item.elementsNamed("title").single().textContent)
        assertEquals("123", item.elementsLocallyNamed("attr").single().attribute("value"))
        assertEquals("https://x.test/get?a=1&b=2", item.elementsNamed("enclosure").single().attribute("url"))
    }

    @Test
    fun rejectsMalformedAndDtd() {
        for (xml in listOf("", "<a>", "<a></b>", "<a/><b/>", "<!DOCTYPE a><a/>", "<a>&unknown;</a>", "<a x='1' x='2'/>", "<a x='<x'/>")) {
            assertFailsWith<IllegalArgumentException> { UsenetXml.parse(xml) }
        }
    }

    @Test
    fun boundsDepthIncludingEmptyElements() {
        val limit = 128
        val atLimit = UsenetXml.parse("<a>".repeat(limit - 1) + "<a/>" + "</a>".repeat(limit - 1))
        assertEquals(limit - 1, atLimit.elementsNamed("a").size)
        assertEquals("", atLimit.textContent)
        assertFailsWith<IllegalArgumentException> {
            UsenetXml.parse("<a>".repeat(limit) + "<a/>" + "</a>".repeat(limit))
        }
    }

    @Test
    fun boundsTotalElementsAndInputLength() {
        assertFailsWith<IllegalArgumentException> {
            UsenetXml.parse("<rss>" + "<a/>".repeat(100_000) + "</rss>")
        }
        assertFailsWith<IllegalArgumentException> {
            UsenetXml.parse(" ".repeat(4 * 1024 * 1024) + "<a/>")
        }
    }

    @Test
    fun readsManyAdjacentAttributesAndTextNodes() {
        val root = UsenetXml.parse("<a " + (0 until 500).joinToString(" ") { "k" + it + "='v'" } + ">" + "<b>x</b>".repeat(500) + "</a>")
        assertEquals("v", root.attribute("k499"))
        assertEquals("x".repeat(500), root.textContent)
    }
}
