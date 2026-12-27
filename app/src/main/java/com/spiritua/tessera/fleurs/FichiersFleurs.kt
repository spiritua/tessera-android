package com.spiritua.tessera.fleurs

import com.spiritua.tessera.media.VideoPrep
import java.io.File

/**
 * Photos et vidéos des pétales, gardées CHIFFRÉES sur le téléphone jusqu'à ce que la fleur fane : le serveur les efface
 * 24 h après l'envoi, une fleur vit plus longtemps. Les clés sont ailleurs, dans le magasin scellé ([FleursMoteur]).
 */
class FichiersFleurs(private val dossier: File) {
    private val nomSur = Regex("^[A-Za-z0-9_-]{22,40}$")

    private fun fichier(nom: String): File {
        require(nomSur.matches(nom)) { "nom de fichier refusé" }
        return File(dossier, nom)
    }

    fun ecrire(nom: String, chiffre: ByteArray) {
        dossier.mkdirs()
        val f = fichier(nom)
        val tmp = File(dossier, "$nom.tmp")
        tmp.writeBytes(chiffre)
        if (!tmp.renameTo(f)) { tmp.delete(); throw java.io.IOException("écriture impossible") }
    }

    fun lire(nom: String): ByteArray? = fichier(nom).takeIf { it.isFile }?.readBytes()

    fun existe(nom: String): Boolean = fichier(nom).isFile

    /** Efface tout ce que [gardes] ne cite pas (fleurs fanées, envois abandonnés). */
    fun garderSeulement(gardes: Set<String>) {
        dossier.listFiles()?.filter { it.name !in gardes }?.forEach { VideoPrep.secureDelete(it) }
    }

    /** Coffre fermé, on ne sait plus lire ce qui sert : tout ce qui a dépassé la durée de vie d'une fleur est effacé. */
    fun effacerAvant(ms: Long) {
        dossier.listFiles()?.filter { it.lastModified() < ms }?.forEach { VideoPrep.secureDelete(it) }
    }

    fun vider() = garderSeulement(emptySet())
}
