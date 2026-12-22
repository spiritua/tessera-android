package com.spiritua.tessera.calls

import com.spiritua.tessera.BuildConfig
import org.webrtc.PeerConnection

/**
 * Serveurs ICE des appels.
 *
 * - STUN publics et gratuits : ils servent seulement à découvrir son adresse publique ; aucun son ni
 *   aucune image n'y passe. Le pair-à-pair fonctionne derrière la plupart des box et des réseaux Wi-Fi.
 * - Pas de TURN gratuit fiable : sans relais, certains réseaux (4G à NAT symétrique, Wi-Fi d'entreprise
 *   ou d'hôtel qui bloquent l'UDP) ne pourront PAS se connecter. L'appel échoue alors avec un message clair.
 * - TURN FACULTATIF : secrets GitHub TS_TURN_URLS (virgules), TS_TURN_USERNAME, TS_TURN_PASSWORD, injectés
 *   à la compilation (BuildConfig). Un relais TURN ne voit que des paquets SRTP chiffrés de bout en bout ;
 *   ses identifiants statiques sont extractibles de l'APK (à limiter en débit côté serveur TURN).
 */
object CallConfig {
    val STUN_URLS = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302",
        "stun:stun.cloudflare.com:3478",
    )

    val turnUrls: List<String> by lazy {
        BuildConfig.TURN_URLS.split(',').map { it.trim() }
            .filter { it.startsWith("turn:") || it.startsWith("turns:") }
    }

    val hasTurn: Boolean get() = turnUrls.isNotEmpty()

    fun iceServers(): List<PeerConnection.IceServer> {
        val servers = mutableListOf(PeerConnection.IceServer.builder(STUN_URLS).createIceServer())
        if (hasTurn) {
            servers += PeerConnection.IceServer.builder(turnUrls)
                .setUsername(BuildConfig.TURN_USERNAME)
                .setPassword(BuildConfig.TURN_PASSWORD)
                .createIceServer()
        }
        return servers
    }
}
