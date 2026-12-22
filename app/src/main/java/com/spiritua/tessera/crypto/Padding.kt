package com.spiritua.tessera.crypto

/**
 * Remplissage des contenus avant chiffrement : la taille du chiffré ne révèle que la tranche
 * (multiple de [BLOCK] octets), pas la longueur exacte du message.
 *
 * Schéma ISO/IEC 7816-4 : octet 0x80 puis des zéros jusqu'au multiple suivant (il y a toujours au
 * moins l'octet 0x80, donc un message déjà aligné prend un bloc de plus).
 */
object Padding {
    const val BLOCK = 160

    fun pad(data: ByteArray, block: Int = BLOCK): ByteArray {
        require(block in 2..65_536) { "taille de bloc invalide" }
        val total = ((data.size + 1 + block - 1) / block) * block
        val out = ByteArray(total)
        data.copyInto(out)
        out[data.size] = 0x80.toByte()
        return out
    }

    /** @throws IllegalArgumentException si le remplissage est absent ou corrompu. */
    fun unpad(padded: ByteArray): ByteArray {
        var i = padded.size - 1
        while (i >= 0 && padded[i] == 0.toByte()) i--
        require(i >= 0 && padded[i] == 0x80.toByte()) { "remplissage invalide" }
        return padded.copyOfRange(0, i)
    }
}
