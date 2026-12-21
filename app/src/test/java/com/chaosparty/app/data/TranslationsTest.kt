package com.chaosparty.app.data

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Every translatable UI string exists in Tamil and Hindi with the same placeholders. */
class TranslationsTest {
    private fun strings(dir: String): Map<String, String> {
        val f = listOf(File("src/main/res/$dir/strings.xml"), File("app/src/main/res/$dir/strings.xml")).first { it.exists() }
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) }
            .filter { it.attributes.getNamedItem("translatable")?.nodeValue != "false" }
            .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
    }
    private fun placeholders(s: String) = Regex("%\\d\\$[sd]").findAll(s).map { it.value }.sorted().toList()

    @Test fun `tamil and hindi cover every string with matching placeholders`() {
        val en = strings("values")
        listOf("values-ta" to ('஀'..'௿'), "values-hi" to ('ऀ'..'ॿ')).forEach { (dir, script) ->
            val tr = strings(dir)
            assertEquals("$dir missing", emptySet<String>(), en.keys - tr.keys)
            assertEquals("$dir extra", emptySet<String>(), tr.keys - en.keys)
            en.forEach { (k, v) ->
                assertEquals("$dir/$k placeholders", placeholders(v), placeholders(tr.getValue(k)))
                assertTrue("$dir/$k not in script", tr.getValue(k).any { it in script })
            }
        }
    }
}
