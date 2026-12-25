package com.spiritua.tessera.calls

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelaisAppelTest {
    @Volatile private var t = 1_000L
    @Volatile private var demandes = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ttlS = 2 * 3600 // le moins que donne la réserve en marche normale (functions/src/relais.js)

    private fun reponse(ttl: Any? = ttlS, urls: List<String> = listOf("turn:relais.exemple.org:3478?transport=udp")) =
        mapOf("ttl" to ttl, "iceServers" to listOf(mapOf("urls" to urls, "username" to "u", "credential" to "secret")))

    private fun relais(fixe: List<ServeurIce> = emptyList(), demander: suspend () -> Any?) =
        RelaisAppel({ demandes++; demander() }, fixe, scope) { t }

    @Test fun `un appel qui commence au dernier moment garde plus d'une heure`() = runBlocking {
        val r = relais { reponse() }
        assertFalse(r.disponible.value)
        assertEquals("u", r.obtenir().single().username)
        assertTrue(r.disponible.value)
        assertTrue("sonnerie et connexion comprises", RelaisAppel.MARGE_MS >= 3_600_000L + 5 * 60_000L)
        assertTrue("resservent au moins 20 min", ttlS * 1000L - RelaisAppel.MARGE_MS >= 20 * 60_000L)
        t = 1_000L + ttlS * 1000L - RelaisAppel.MARGE_MS - 1
        r.obtenir()
        assertEquals(1, demandes)
        t += 1
        assertEquals(1, r.obtenir().size)
        assertEquals(2, demandes)
    }

    /** Le fournisseur se change côté serveur : aucun nom d'hôte de relais, aucune règle propre à l'un d'eux dans l'appli. */
    @Test fun `tout fournisseur convient et aucun n'est nomme dans l'appli`() {
        val urls = listOf("turn:a.exemple.org:80", "turn:b.exemple.net:80?transport=tcp", "turns:c.exemple.com:443?transport=tcp")
        assertEquals(urls, RelaisAppel.lire(reponse(urls = urls))!!.serveurs.single().urls)
        val dossier = listOf(java.io.File("src/main"), java.io.File("app/src/main")).first { it.isDirectory }
        val sources = dossier.walkTopDown().filter { it.extension == "kt" || it.name == "strings.xml" }
        val nommes = sources.filter { f -> Regex("metered|openrelay|turn\\.cloudflare", RegexOption.IGNORE_CASE).containsMatchIn(f.readText()) }
        assertEquals(emptyList<String>(), nommes.map { it.name }.toList())
        assertTrue("les STUN restent", CallConfig.STUN_URLS.any { "stun.cloudflare.com" in it })
    }

    @Test fun `serveurs perimes et demande en echec - plus de relais`() = runBlocking {
        var panne = false
        val r = relais { if (panne) error("hors ligne") else reponse() }
        r.obtenir()
        panne = true
        t += ttlS * 1000L
        assertTrue(r.obtenir().isEmpty())
        assertFalse(r.disponible.value)
    }

    @Test fun `apres un echec, courte pause puis nouvel essai`() = runBlocking {
        val r = relais { error("fonction absente") }
        assertTrue(r.obtenir().isEmpty())
        assertTrue(r.obtenir().isEmpty())
        assertEquals(1, demandes)
        t += RelaisAppel.PAUSE_ECHEC_MS
        r.obtenir()
        assertEquals(2, demandes)
    }

    @Test fun `attente bornee, la reponse tardive sert a l'appel suivant`() = runBlocking {
        val porte = CompletableDeferred<Any?>()
        val r = relais { porte.await() }
        assertTrue(r.obtenir(50).isEmpty())
        porte.complete(reponse())
        assertEquals(1, r.obtenir(5_000).size)
        assertEquals(1, demandes)
    }

    @Test fun `demandes simultanees regroupees`() = runBlocking {
        val porte = CompletableDeferred<Any?>()
        val r = relais { porte.await() }
        val tous = List(5) { async { r.obtenir(5_000) } }
        kotlinx.coroutines.delay(50)
        porte.complete(reponse())
        assertTrue(tous.awaitAll().all { it.size == 1 })
        assertEquals(1, demandes)
    }

    @Test fun `oublier efface les identifiants`() = runBlocking {
        val r = relais { reponse() }
        r.obtenir()
        r.oublier()
        assertFalse(r.disponible.value)
        r.obtenir()
        assertEquals(2, demandes)
    }

    @Test fun `relais fixe utilise a defaut seulement`() = runBlocking {
        val fixe = listOf(ServeurIce(listOf("turn:fixe:3478"), "f", "f"))
        assertEquals("f", relais(fixe) { null }.obtenir().single().username)
        assertEquals("u", relais(fixe) { reponse() }.obtenir().single().username)
    }

    @Test fun `le port 53 et les reponses inutilisables sont ecartes`() {
        val bonnes = listOf("turn:a.b:3478?transport=udp", "turns:a.b:5349?transport=tcp", "turns:a.b:443?transport=tcp")
        val mauvaises = listOf("turn:a.b:53?transport=udp", "turn:a.b:53", "stun:a.b:3478", "http://a.b")
        assertEquals(bonnes, RelaisAppel.lire(reponse(urls = bonnes + mauvaises))!!.serveurs.single().urls)
        assertNull(RelaisAppel.lire(reponse(urls = mauvaises)))
        assertNull(RelaisAppel.lire(null))
        assertNull(RelaisAppel.lire("texte"))
        for (ttl in listOf(null, 0, -5, 999_999, "3600")) assertNull(RelaisAppel.lire(reponse(ttl = ttl)))
        assertNull(RelaisAppel.lire(mapOf("ttl" to 3600, "iceServers" to listOf(mapOf("urls" to bonnes)))))
    }

    @Test fun `toujours relayer sans relais - appel refuse, jamais en direct`() {
        assertNull(RelaisAppel.plan(emptyList(), relaisSeulement = true))
        val turn = listOf(ServeurIce(listOf("turn:a.b:3478"), "u", "c"))
        val seul = RelaisAppel.plan(turn, relaisSeulement = true)!!
        assertTrue(seul.relaisSeulement)
        assertTrue(seul.serveurs.flatMap { it.urls }.none { it.startsWith("stun:") })
    }

    @Test fun `sans l'option, l'appel continue avec STUN quand le relais manque`() {
        val sans = RelaisAppel.plan(emptyList(), relaisSeulement = false)
        assertNotNull(sans)
        assertFalse(sans!!.avecRelais)
        assertEquals(CallConfig.STUN_URLS, sans.serveurs.single().urls)
        val avec = RelaisAppel.plan(listOf(ServeurIce(listOf("turn:a.b:3478"), "u", "c")), relaisSeulement = false)!!
        assertTrue(avec.avecRelais)
        assertFalse(avec.relaisSeulement)
        assertEquals(2, avec.serveurs.size)
    }

    @Test fun `controle du SDP - uniquement des candidats relayes`() {
        val relaye = "a=candidate:1 1 udp 1 192.0.2.1 5000 typ relay raddr 0.0.0.0 rport 0"
        val direct = "a=candidate:2 1 udp 1 198.51.100.7 5000 typ srflx raddr 0.0.0.0 rport 0"
        val hote = "a=candidate:3 1 udp 1 10.0.0.2 5000 typ host"
        assertTrue(RelaisAppel.relayeSeulement("v=0\r\n$relaye\r\n"))
        assertFalse(RelaisAppel.relayeSeulement("v=0\r\n$relaye\r\n$direct\r\n"))
        assertFalse(RelaisAppel.relayeSeulement("v=0\r\n$hote\r\n"))
        assertFalse(RelaisAppel.relayeSeulement("v=0\r\n"))
    }

    @Test fun `les identifiants n'apparaissent pas dans les textes`() {
        assertFalse("secret" in ServeurIce(listOf("turn:a.b:3478"), "u", "secret").toString())
    }
}
