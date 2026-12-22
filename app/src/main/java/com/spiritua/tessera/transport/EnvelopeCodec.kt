package com.spiritua.tessera.transport

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Format interne d'une enveloppe (avant le scellement HPKE) : expéditeur + message Signal.
 * Le tout est rempli à une taille EXACTE pour que l'enveloppe scellée tombe sur une des tailles
 * autorisées par les règles (256, 1024, 4096, 16384, 65536 octets). Code pur (testé en JVM).
 */
object EnvelopeCodec {
    private const val VERSION = 1

    data class Inner(val senderUid: String, val senderDevice: Int, val signalType: Int, val body: ByteArray) {
        override fun equals(other: Any?): Boolean = other is Inner && senderUid == other.senderUid &&
            senderDevice == other.senderDevice && signalType == other.signalType && body.contentEquals(other.body)
        override fun hashCode(): Int = senderUid.hashCode() * 31 + body.contentHashCode()
    }

    fun encode(inner: Inner): ByteArray {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { out ->
            out.writeByte(VERSION)
            out.writeUTF(inner.senderUid)
            out.writeByte(inner.senderDevice)
            out.writeByte(inner.signalType)
            out.writeInt(inner.body.size)
            out.write(inner.body)
        }
        return bos.toByteArray()
    }

    fun decode(bytes: ByteArray): Inner = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
        val v = input.readUnsignedByte()
        require(v == VERSION) { "version d'enveloppe inconnue : $v" }
        val sender = input.readUTF()
        val device = input.readUnsignedByte()
        val type = input.readUnsignedByte()
        val len = input.readInt()
        require(len in 0..(bytes.size)) { "longueur invalide" }
        val body = ByteArray(len)
        input.readFully(body)
        Inner(sender, device, type, body)
    }

    /**
     * Remplit [data] à exactement [size] octets : données, 0x80, zéros.
     * @throws IllegalArgumentException si les données ne tiennent pas.
     */
    fun padExact(data: ByteArray, size: Int): ByteArray {
        require(data.size + 1 <= size) { "contenu trop grand pour la taille visée" }
        val out = ByteArray(size)
        data.copyInto(out)
        out[data.size] = 0x80.toByte()
        return out
    }

    fun unpadExact(padded: ByteArray): ByteArray {
        var i = padded.size - 1
        while (i >= 0 && padded[i] == 0.toByte()) i--
        require(i >= 0 && padded[i] == 0x80.toByte()) { "remplissage invalide" }
        return padded.copyOfRange(0, i)
    }

    /**
     * Taille intérieure à viser : plus petite taille autorisée S telle que S - [overhead] >= len + 1.
     * @return la taille intérieure (S - overhead), ou -1 si le contenu est trop grand.
     */
    fun innerTarget(len: Int, overhead: Int, sizes: IntArray = Schema.ENVELOPE_SIZES): Int {
        for (s in sizes) {
            val inner = s - overhead
            if (inner >= len + 1) return inner
        }
        return -1
    }
}
