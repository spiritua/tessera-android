package com.spiritua.tessera.transport

/**
 * Chemins et champs Firestore, alignés sur firebase/firestore.rules (écrit par l'agent sécurité).
 * Toute modification ici doit être reportée dans les règles, et inversement.
 *
 * Forfait Spark : pas de Cloud Functions ni de Cloud Storage. Les pièces jointes chiffrées passent par
 * Firestore (blobs/{bid}/c/{i}, morceaux de 256 Kio). Chaque création coûteuse consomme une « unité »
 * de quota (rate/{uid}) dans la même transaction.
 */
object Schema {
    const val USERS = "users"          // users/{uid} : handle, age15, createdAt
    const val HANDLES = "handles"      // handles/{h} : uid
    const val KEYS = "keys"            // keys/{uid} : ik, ikAt, spk, spkId, spkSig, pq, pqId, pqSig, reg
    const val OTPK = "otpk"            // keys/{uid}/otpk/{kid} : pk (X25519, 33 octets)
    const val OTPQ = "otpq"            // keys/{uid}/otpq/{kid} : pk (Kyber, 1568/1569 octets), sig (64)
    const val MAIL = "mail"            // mail/{uid} : akh, rv, rvAt
    const val ITEMS = "items"          // mail/{uid}/items/{mid} : env, ak, rh, at, exp, st [, g, rr, ack]
    const val REQ = "req"              // req/{uid}/items/{rid} : env, at, exp
    const val BLOBS = "blobs"          // blobs/{bid} : o, n, r, at, exp ; blobs/{bid}/c/{i} : d, at, exp
    const val CHUNKS = "c"
    const val GRANTS = "grants"        // grants/{gid} : a, b, c, fp, sig, at, exp, u [, mh = SHA-256(mid)]
    const val VAULTS = "vaults"        // vaults/{vid} : m, k, env, v, at
    const val REPORTS = "reports"      // reports/{rid} : by, t, r, at [, ev]
    const val RATE = "rate"            // rate/{uid} : ws, n, ds, dn, m
    // QR à usage unique (docs/SECURITE.md § 16) : qrt/{uid}/t/{0..2} : h = SHA-256 hex du jeton, at, exp.
    // Demande par QR : req/{uid}/items/{h} : env, at, exp, q (jeton), s (emplacement).
    const val QR_TOKENS = "qrt"
    const val QR_TOKEN_SLOTS = "t"

    // Sauvegarde chiffrée (docs/SECURITE.md § 21) : sauvegardes/{uid} : env (vide = supprimée), v, at.
    const val SAUVEGARDES = "sauvegardes"

    // « En train d'écrire » (docs/SECURITE.md § 22) : frappe/{f} : c (64 octets), exp ; fcap/{uid} : ws, n, ds, dn, m.
    const val FRAPPE = "frappe"
    const val FRAPPE_CAP = "fcap"
    const val FRAPPE_10_MIN = 30
    const val FRAPPE_JOUR = 150

    object Item {
        const val ENV = "env"
        const val ACCESS_KEY = "ak"
        const val RETRACT_HASH = "rh"
        const val RETRACT_SECRET = "rr"
        const val AT = "at"
        const val EXP = "exp"
        const val STATE = "st"
        const val GRANT = "g"
        const val ACK = "ack"
    }

    /** États d'un message dans la boîte : scellé, ouvert, retrait demandé, retiré, retrait refusé. */
    object State {
        const val SEALED = "s"
        const val OPENED = "o"
        const val RETRACT_REQUESTED = "r"
        const val RETRACTED = "x"
        const val RETRACT_REFUSED = "n"
    }

    /** Tailles autorisées pour une enveloppe scellée (remplissage anti-métadonnées). */
    val ENVELOPE_SIZES = intArrayOf(256, 1024, 4096, 16384, 65536)
    val REQUEST_SIZES = intArrayOf(1024, 4096)

    /** Prékeys à usage unique : kid de 0 à 999 (règle ^[0-9]{1,3}$). */
    const val ONE_TIME_MAX_ID = 999
    val KYBER_PUBLIC_SIZES = intArrayOf(1568, 1569)
    const val SIGNATURE_SIZE = 64
    const val IDENTITY_KEY_SIZE = 33

    const val CHUNK_SIZE = 262_144
    const val MAX_CHUNKS = 64
    /** Lecteurs déclarés d'une pièce jointe (règle blobs : lecteurs, 12 au plus) ; fixe aussi la taille d'un Cercle. */
    const val MAX_BLOB_READERS = 12
    const val INBOX_LIMIT = 200L
    /** Liste des demandes de contact : limite imposée par les règles (req/{uid}/items). */
    const val REQUEST_LIST_LIMIT = 50L

    /** Raisons de signalement acceptées par les règles. */
    val REPORT_REASONS = listOf("spam", "harcelement", "contenu_illegal", "usurpation", "mineur", "autre")

    /** Pseudo : 3 à 20 caractères a-z, 0-9, _ (règle handles/{h}). */
    val HANDLE_REGEX = Regex("^[a-z0-9_]{3,20}$")

    /** Étiquettes de quota (champ m de rate/{uid}), identiques aux règles. */
    object Quota {
        fun otpk(ownerUid: String, kid: String) = "k:$ownerUid/$kid"
        fun otpq(ownerUid: String, kid: String) = "j:$ownerUid/$kid"
        fun message(toUid: String, mid: String) = "m:$toUid/$mid"
        fun request(toUid: String, rid: String) = "q:$toUid/$rid"
        fun blob(bid: String) = "b:$bid"
        fun chunk(bid: String, i: Int) = "c:$bid/$i"
        fun grant(gid: String) = "g:$gid"
        fun vault(vid: String) = "v:$vid"
        fun report(rid: String) = "r:$rid"
        // Corrections serveur (audit AUD-01) : toute écriture répétable coûte une unité.
        fun profile(uid: String) = "h:$uid"
        fun keys(uid: String) = "y:$uid"
        fun deviceKeys(uid: String, d: Int) = "y:$uid/$d"
        fun mailbox(uid: String) = "a:$uid"
        fun deviceList(uid: String) = "l:$uid"
        fun link(uid: String) = "L:$uid"
        fun circle(cid: String) = "i:$cid"
        fun vaultLeave(vid: String) = "e:$vid"
        fun blobReaders(bid: String) = "R:$bid"
        fun sauvegarde(uid: String) = "sv:$uid"
        fun qrToken(uid: String, slot: Int) = "Q:$uid/$slot"
    }

    /** Lecteur déclaré d'une pièce jointe : SHA-256(uid + "/" + bid) (règle blobs : lecteurDe). */
    fun blobReader(uid: String, bid: String): ByteArray =
        java.security.MessageDigest.getInstance("SHA-256").digest("$uid/$bid".toByteArray(Charsets.UTF_8))

    /** Message transféré désigné dans l'autorisation : SHA-256(mid) (règle grants : mh, audit X07). */
    fun grantMessageHash(mid: String): ByteArray =
        java.security.MessageDigest.getInstance("SHA-256").digest(mid.toByteArray(Charsets.UTF_8))

    /** Messages de Cercle : borne basse de la requête (règle : at > maintenant - 24 h), marge d'horloge 15 min. */
    const val LIST_WINDOW_MS = 23L * 3_600_000 + 45 * 60_000
}
