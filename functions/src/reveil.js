'use strict';
/*
 * Réveil des téléphones par FCM (testé sans Firebase : test/reveil.test.js, Firestore et FCM simulés).
 *
 * Le message envoyé est « data-only », de haute priorité, et ne contient RIEN d'autre que { t: 'w' }
 * (« réveille-toi ») : ni contenu, ni expéditeur, ni type (message, appel ou demande : le serveur ne sait
 * pas les distinguer, tout est scellé). Le téléphone relève ensuite lui-même sa boîte chiffrée.
 *
 * Jetons : push/{uid}/tok/{d}, d = numéro d'appareil (1 = principal, 2 à 5 = appareils liés), champ t.
 *   mail/{uid}/items       → appareil 1 (la boîte principale n'est lue que par lui) ;
 *   dmail/{uid}/d{n}/…     → appareil n ;
 *   req/{uid}/items        → tous les appareils du compte.
 * Un jeton refusé par FCM (désinstallation, jeton périmé) est supprimé.
 *
 * Cache des jetons en mémoire (10 min, 2 min pour « pas de jeton ») : une conversation active ne coûte
 * pas une lecture Firestore par message. Un jeton mis en cache puis remplacé (rotation) est détecté au
 * premier refus de FCM : relecture du document et nouvel essai avec le jeton à jour.
 */

const DONNEES = Object.freeze({ t: 'w' });
const JETON_MORT = new Set([
  'messaging/registration-token-not-registered',
  'messaging/invalid-registration-token',
]);
const CACHE_MS = 10 * 60 * 1000;
const CACHE_ABSENT_MS = 2 * 60 * 1000;
const CACHE_MAX = 20_000;

function message(token) {
  return {
    token,
    data: DONNEES,
    android: {
      priority: 'high',
      ttl: 3600 * 1000, // un réveil vieux d'une heure ne sert plus : le filet de 15 min a pris le relais
      collapseKey: 'w', // téléphone hors ligne : un seul réveil en attente, pas une pile
    },
  };
}

/** Cible d'une création à [chemin] : { uid, appareils } ou null si le chemin ne réveille personne. */
function appareilsCibles(chemin) {
  const s = chemin.split('/');
  if (s.length !== 4) return null;
  const [col, uid, sous] = s;
  if (!/^[A-Za-z0-9]{6,128}$/.test(uid)) return null;
  if (col === 'mail' && sous === 'items') return { uid, appareils: ['1'] };
  if (col === 'dmail' && /^d[2-5]$/.test(sous)) return { uid, appareils: [sous.slice(1)] };
  if (col === 'req' && sous === 'items') return { uid, appareils: ['1', '2', '3', '4', '5'] };
  return null;
}

const codeErreur = (e) => (e && (e.code || (e.errorInfo && e.errorInfo.code))) || '';

class Reveilleur {
  /** [db] : Firestore Admin ; [fcm] : Messaging Admin. */
  constructor(db, fcm, { maintenant = () => Date.now() } = {}) {
    this.db = db;
    this.fcm = fcm;
    this.maintenant = maintenant;
    this.cache = new Map(); // 'uid/d' -> { t: jeton | null, exp: ms }
  }

  async _lire(uid, d) {
    const snap = await this.db.doc(`push/${uid}/tok/${d}`).get();
    const t = snap.exists ? snap.get('t') : null;
    const jeton = typeof t === 'string' && t.length >= 32 ? t : null;
    if (this.cache.size >= CACHE_MAX) this.cache.clear();
    this.cache.set(`${uid}/${d}`, { t: jeton, exp: this.maintenant() + (jeton ? CACHE_MS : CACHE_ABSENT_MS) });
    return jeton;
  }

  async _jeton(uid, d) {
    const c = this.cache.get(`${uid}/${d}`);
    if (c && c.exp > this.maintenant()) return c.t;
    return this._lire(uid, d);
  }

  async _supprimerSiInchange(uid, d, jeton) {
    const ref = this.db.doc(`push/${uid}/tok/${d}`);
    await this.db.runTransaction(async (tx) => {
      const cur = await tx.get(ref);
      if (cur.exists && cur.get('t') === jeton) tx.delete(ref);
    }).catch(() => {});
  }

  /** Envoie un réveil à l'appareil [d] du compte [uid]. Résultat : true si un réveil est parti. */
  async reveiller(uid, d) {
    let jeton = await this._jeton(uid, d);
    for (let essai = 0; essai < 2 && jeton; essai++) {
      try {
        await this.fcm.send(message(jeton));
        return true;
      } catch (e) {
        const code = codeErreur(e);
        if (!JETON_MORT.has(code)) { console.warn('réveil non envoyé', code || String(e)); return false; }
        const relu = await this._lire(uid, d);
        if (relu === jeton) { await this._supprimerSiInchange(uid, d, jeton); this.cache.delete(`${uid}/${d}`); return false; }
        jeton = relu; // jeton remplacé entre-temps : nouvel essai avec le jeton à jour
      }
    }
    return false;
  }
}

module.exports = { message, appareilsCibles, Reveilleur, DONNEES };
