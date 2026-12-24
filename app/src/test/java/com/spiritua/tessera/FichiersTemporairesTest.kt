package com.spiritua.tessera

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Android et Java refusent un préfixe de moins de 3 lettres : avec « v », aucune vidéo ne partait. */
class FichiersTemporairesTest {
    @Test fun prefixesAssezLongs() {
        val racine = listOf("src/main/java", "app/src/main/java").map(::File).first { it.exists() }
        val fautes = racine.walk().filter { it.extension == "kt" }.flatMap { f ->
            Regex("createTempFile\\(\"([^\"]*)\"").findAll(f.readText()).filter { it.groupValues[1].length < 3 }.map { "${f.name} : ${it.value}" }
        }.toList()
        assertTrue(fautes.toString(), fautes.isEmpty())
    }
}
