package com.spiritua.tessera.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Français (res/values, langue par défaut) et anglais (res/values-en) doivent rester alignés :
 * mêmes clés <string> et <plurals>, mêmes paramètres (%1$s, %2$d…) des deux côtés.
 */
class StringsParityTest {

    private data class Res(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>)

    private fun resDir(): File =
        listOf(File("src/main/res"), File("app/src/main/res")).firstOrNull { it.isDirectory }
            ?: error("Dossier res introuvable depuis ${File(".").absolutePath}")

    private fun load(folder: String): Res {
        val file = File(resDir(), "$folder/strings.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = LinkedHashMap<String, String>()
        val plurals = LinkedHashMap<String, Map<String, String>>()
        val root = doc.documentElement
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i) as? Element ?: continue
            if (n.getAttribute("translatable") == "false") continue
            when (n.tagName) {
                "string" -> {
                    val name = n.getAttribute("name")
                    assertTrue("$folder : clé « $name » en double", strings.put(name, n.textContent) == null)
                }
                "plurals" -> {
                    val items = LinkedHashMap<String, String>()
                    val children = n.getElementsByTagName("item")
                    for (j in 0 until children.length) {
                        val item = children.item(j) as Element
                        items[item.getAttribute("quantity")] = item.textContent
                    }
                    plurals[n.getAttribute("name")] = items
                }
            }
        }
        return Res(strings, plurals)
    }

    /** Paramètres de format, ex. {"1$s", "2$d"} ; « %% » (pourcentage échappé) ignoré. */
    private fun placeholders(text: String): Set<String> =
        Regex("%(\\d+\\$)?[sdf]").findAll(text.replace("%%", "")).map { it.value }.toSet()

    private val fr by lazy { load("values") }
    private val en by lazy { load("values-en") }

    @Test fun sameStringKeys() {
        assertEquals("Clés absentes de values-en", emptySet<String>(), fr.strings.keys - en.strings.keys)
        assertEquals("Clés absentes de values (français)", emptySet<String>(), en.strings.keys - fr.strings.keys)
    }

    @Test fun samePluralKeys() {
        assertEquals("Pluriels absents de values-en", emptySet<String>(), fr.plurals.keys - en.plurals.keys)
        assertEquals("Pluriels absents de values (français)", emptySet<String>(), en.plurals.keys - fr.plurals.keys)
    }

    @Test fun stringPlaceholdersMatch() {
        val bad = fr.strings.keys.intersect(en.strings.keys).filter { k ->
            placeholders(fr.strings.getValue(k)) != placeholders(en.strings.getValue(k))
        }
        assertEquals("Paramètres différents entre FR et EN", emptyList<String>(), bad)
    }

    @Test fun pluralPlaceholdersMatch() {
        val bad = ArrayList<String>()
        for (k in fr.plurals.keys.intersect(en.plurals.keys)) {
            val all = fr.plurals.getValue(k).values + en.plurals.getValue(k).values
            val ref = placeholders(en.plurals.getValue(k)["other"] ?: "")
            if (all.any { placeholders(it) != ref }) bad += k
        }
        assertEquals("Paramètres différents dans les pluriels", emptyList<String>(), bad)
    }

    @Test fun pluralsHaveOneAndOther() {
        for ((name, res) in listOf("values" to fr, "values-en" to en)) {
            for ((k, items) in res.plurals) {
                assertTrue("$name : « $k » sans quantité one/other", "one" in items && "other" in items)
            }
        }
    }

    @Test fun nothingLeftEmpty() {
        val empty = (fr.strings.filterValues { it.isBlank() }.keys.map { "values/$it" } +
            en.strings.filterValues { it.isBlank() }.keys.map { "values-en/$it" })
        assertEquals("Textes vides", emptyList<String>(), empty)
    }
}
