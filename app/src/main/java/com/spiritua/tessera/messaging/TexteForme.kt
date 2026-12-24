package com.spiritua.tessera.messaging

import com.spiritua.tessera.R
import com.spiritua.tessera.data.Forme
import com.spiritua.tessera.i18n.Tr
import com.spiritua.tessera.position.Position

/** Message texte ouvert, tel que l'écran doit le montrer. */
sealed interface ContenuTexte {
    data class Texte(val texte: String) : ContenuTexte
    /** [connu] faux : code d'une version plus récente ; montrer [TexteForme.repli], jamais une image vide. */
    data class Autocollant(val code: String, val connu: Boolean) : ContenuTexte
    data class Lieu(val position: Position) : ContenuTexte
}

/** Codes « animal-tenue » du catalogue de l'appli (assets/animaux) ; branché par TesseraApp. */
object Autocollants {
    private val CODE = Regex("^[a-z]{2,20}-[a-z]{2,12}$")
    @Volatile var catalogue: () -> Set<String> = { emptySet() }

    fun bienForme(code: String): Boolean = CODE.matches(code)
    fun connu(code: String): Boolean = code in catalogue()
}

/**
 * Autocollants et positions voyagent comme un message « text » lisible : un libellé, puis une dernière ligne (code ou
 * geo:lat,lon) répétée dans stk ou pos. Une ancienne version affiche ce texte au lieu de perdre le message, et
 * l'engagement d'expéditeur, calculé sur le texte, couvre aussi le code ou la position.
 */
object TexteForme {
    fun autocollant(code: String): String = Tr.s(R.string.autocollant) + "\n" + code
    fun position(p: Position): String = Tr.s(R.string.position_partagee) + "\n" + p.geo()
    /** Texte à la place d'un autocollant inconnu de cette version. */
    fun repli(): String = Tr.s(R.string.autocollant_inconnu)

    /** Forme d'un contenu reçu : celle annoncée seulement si elle est valide et égale à la dernière ligne du texte. */
    fun de(c: SealedContent): Forme {
        if (c.kind != SealedContent.TEXT) return Forme.TEXTE
        return de(c.text.orEmpty(), c.stk, c.pos)
    }

    fun de(texte: String, stk: String?, pos: String?): Forme {
        val fin = texte.substringAfterLast('\n')
        return when {
            stk != null && stk == fin && Autocollants.bienForme(stk) -> Forme.AUTOCOLLANT
            pos != null && pos == fin && Position.lire(pos) != null -> Forme.POSITION
            else -> Forme.TEXTE
        }
    }

    fun lire(forme: Forme, texte: String): ContenuTexte {
        val fin = texte.substringAfterLast('\n')
        return when (forme) {
            Forme.AUTOCOLLANT -> ContenuTexte.Autocollant(fin, Autocollants.connu(fin))
            Forme.POSITION -> Position.lire(fin)?.let { ContenuTexte.Lieu(it) } ?: ContenuTexte.Texte(texte)
            Forme.TEXTE -> ContenuTexte.Texte(texte)
        }
    }
}
