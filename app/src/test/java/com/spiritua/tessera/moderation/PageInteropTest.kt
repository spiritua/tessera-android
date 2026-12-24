package com.spiritua.tessera.moderation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.KeyFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Compatibilité appli ↔ pages hors ligne de Boris (tools/moderation/generer-cle.html, lire-signalement.html).
 * Vecteur fixe produit par tools/moderation/web/crypto.js : fichier de clé (PBKDF2-SHA256 + AES-256-GCM)
 * et preuves scellées par la logique des pages. L'appli doit les lire avec EvidenceSealer, et ce qu'elle
 * scelle pour la clé publique de ce fichier doit se rouvrir avec la clé privée qu'il contient.
 */
class PageInteropTest {
    private val b64 = Base64.getDecoder()
    private val pkcs8Prefix = byteArrayOf(0x30, 0x2e, 0x02, 0x01, 0x00, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x6e, 0x04, 0x22, 0x04, 0x20)

    @Test fun pageKeyFileAndEvidenceMatchTheApp() {
        val text = javaClass.getResourceAsStream("/moderation/page-vector.json")!!.use { it.readBytes() }.toString(Charsets.UTF_8)
        val root = Json.parseToJsonElement(text).jsonObject
        val kf: JsonObject = root["keyfile"]!!.jsonObject
        fun s(o: JsonObject, k: String) = o[k]!!.jsonPrimitive.content
        assertEquals("tessera-cle-moderation", s(kf, "format"))

        // Fichier de clé : PBKDF2-HMAC-SHA256(phrase NFC) → AES-256-GCM, aad = domaine ‖ pub base64.
        val phrase = Normalizer.normalize(s(root, "phrase"), Normalizer.Form.NFC)
        val kek = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(phrase.toCharArray(), b64.decode(s(kf, "salt")), kf["iterations"]!!.jsonPrimitive.int, 256)).encoded
        val raw = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, b64.decode(s(kf, "nonce"))))
            updateAAD(("tessera/cle-moderation/v1\n" + s(kf, "pub")).toByteArray(Charsets.UTF_8))
            doFinal(b64.decode(s(kf, "ct")))
        }
        assertEquals(32, raw.size)
        val priv = KeyFactory.getInstance("X25519", "SunEC").generatePrivate(PKCS8EncodedKeySpec(pkcs8Prefix + raw))
        val pub = b64.decode(s(kf, "pub"))
        assertEquals(EvidenceSealer.keyId(pub).joinToString("") { "%02x".format(it) }, s(kf, "k"))

        val sealer = EvidenceSealer(JdkAgreement)
        // Preuves scellées par la logique des pages : l'appli (EvidenceSealer.open) les lit à l'identique.
        val opened = sealer.open(priv, pub, b64.decode(s(root, "sealed")))
        assertEquals(s(root, "plain"), opened.toString(Charsets.UTF_8))
        // Et ce que l'appli scelle pour cette clé publique se rouvre avec la clé privée du fichier.
        val plain = "{\"reason\":\"harcelement\",\"comment\":\"é ✓\"}".toByteArray()
        assertArrayEquals(plain, sealer.open(priv, pub, sealer.seal(pub, plain)))
    }
}
