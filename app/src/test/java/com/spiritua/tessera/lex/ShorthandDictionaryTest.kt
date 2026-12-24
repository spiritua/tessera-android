package com.spiritua.tessera.lex

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Le vrai dictionnaire embarqué se charge, se consulte et transforme un raccourci. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF) // sinon le fournisseur crypto de Robolectric fausse les tests JDK suivants
class ShorthandDictionaryTest {
    @Test fun dictionnaireEmbarque() = runBlocking {
        val e = ShorthandDictionary(ApplicationProvider.getApplicationContext()).get()
        assertTrue("${e.size} raccourcis", e.size > 20_000)
        assertEquals("bonjour ", e.onTextChanged("bnjr", "bnjr "))
        assertTrue(e.search("").isNotEmpty())
        assertTrue(e.search("merci").isNotEmpty())
    }

    @Test fun nomNonRenommeParAndroid() = assertFalse(ShorthandDictionary.ASSET.endsWith(".gz"))
}
