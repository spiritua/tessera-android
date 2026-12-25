package com.spiritua.tessera.partage

import com.spiritua.tessera.circles.CircleEngine
import com.spiritua.tessera.data.Kind
import com.spiritua.tessera.domain.ReadMode
import com.spiritua.tessera.media.VideoPrep
import com.spiritua.tessera.messaging.Messenger

/** Un contenu partagé suit exactement le chemin d'un message ordinaire (vérification de clé, scellement, quota). */
class EnvoiLuzelle(private val messenger: () -> Messenger, private val cercles: () -> CircleEngine) : EnvoiPartage {
    override suspend fun texte(d: Destination, texte: String, mode: ReadMode) = when (d) {
        is Destination.Contact -> messenger().sendText(d.uid, texte, mode)
        is Destination.Cercle -> cercles().sendText(d.id, texte, mode)
    }.getOrThrow()

    override suspend fun piece(d: Destination, kind: Kind, octets: ByteArray, mime: String, nom: String, mode: ReadMode) = when (d) {
        is Destination.Contact -> messenger().sendMedia(d.uid, kind, octets, mime, nom, mode)
        is Destination.Cercle -> cercles().sendMedia(d.id, kind, octets, mime, nom, mode)
    }.getOrThrow()

    override suspend fun video(d: Destination, video: VideoPrep.Prepared, mode: ReadMode) = when (d) {
        is Destination.Contact -> messenger().sendVideo(d.uid, video, mode)
        is Destination.Cercle -> cercles().sendVideo(d.id, video, mode)
    }.getOrThrow()
}
