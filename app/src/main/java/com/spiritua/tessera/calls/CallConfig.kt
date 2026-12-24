package com.spiritua.tessera.calls

import com.spiritua.tessera.BuildConfig
import org.webrtc.PeerConnection

/**
 * Serveurs ICE des appels.
 *
 * - STUN publics et gratuits : ils servent seulement à découvrir son adresse publique ; aucun son ni
 *   aucune image n'y passe. Le pair-à-pair fonctionne derrière la plupart des box et des réseaux Wi-Fi.
 * - TURN (relais, pour la 4G à NAT symétrique et les réseaux qui bloquent l'UDP) : identifiants temporaires
 *   demandés avant l'appel, voir [RelaisAppel]. Un relais ne voit que des paquets SRTP chiffrés de bout en bout.
 * - À défaut, relais FACULTATIF fixé à la compilation : secrets GitHub TS_TURN_URLS (virgules), TS_TURN_USERNAME,
 *   TS_TURN_PASSWORD ; ces identifiants statiques sont extractibles de l'APK.
 */
object CallConfig {
    val STUN_URLS = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302",
        "stun:stun.cloudflare.com:3478",
    )

    val relaisFixe: List<ServeurIce> by lazy {
        val urls = BuildConfig.TURN_URLS.split(',').map { it.trim() }.filter(RelaisAppel::urlUtile)
        if (urls.isEmpty()) emptyList() else listOf(ServeurIce(urls, BuildConfig.TURN_USERNAME, BuildConfig.TURN_PASSWORD))
    }

    fun iceServers(plan: PlanIce): List<PeerConnection.IceServer> = plan.serveurs.map {
        PeerConnection.IceServer.builder(it.urls).setUsername(it.username).setPassword(it.credential).createIceServer()
    }
}
