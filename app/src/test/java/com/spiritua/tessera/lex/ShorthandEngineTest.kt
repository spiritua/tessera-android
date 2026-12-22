package com.spiritua.tessera.lex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShorthandEngineTest {
    private val engine = ShorthandEngine(
        std = mapOf("bjr" to "bonjour", "cv" to "ça va", "jtm" to "je t’aime"),
        gen = mapOf("cm" to "comme", "bjr" to "ignoré"),
    )

    @Test fun expandsOnSpaceAndPunctuation() {
        assertEquals("bonjour ", engine.onTextChanged("bjr", "bjr "))
        assertEquals("Salut, ça va?", engine.onTextChanged("Salut, cv", "Salut, cv?"))
    }

    @Test fun stdHasPriorityAndCaseIsKept() {
        assertEquals("bonjour", engine.expand("bjr"))
        assertEquals("Bonjour", engine.expand("Bjr"))
    }

    @Test fun noExpansionWhenNotASeparatorOrUnknown() {
        assertNull(engine.onTextChanged("bj", "bjr"))
        assertNull(engine.onTextChanged("xyz", "xyz "))
        assertNull(engine.onTextChanged("bjr ", "bjr"))
    }

    @Test fun consultativeSearch() {
        assertTrue(engine.search("comme").any { it.shortcut == "cm" })
        assertTrue(engine.search("bj").any { it.shortcut == "bjr" })
        assertEquals(5, engine.size)
    }
}
