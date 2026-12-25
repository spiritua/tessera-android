'use strict';
/*
 * Relais TURN des appels : logique pure (testée sans Firebase ni réseau, test/relais.test.js).
 *
 * L'appli ne connaît ni le fournisseur ni son adresse : elle reçoit { iceServers: [{ urls, username, credential }], ttl }.
 * Seul l'objet Metered ci-dessous est propre au fournisseur actuel (https://www.metered.ca/docs/turn-rest-api/).
 *
 * Contraintes de Metered : un identifiant neuf met jusqu'à 2 min à fonctionner, leur nombre est plafonné, et à
 * l'expiration les appels en cours sont coupés. Créer un identifiant par appel ou par compte est donc exclu : une petite
 * RÉSERVE commune aux comptes vérifiés est renouvelée d'avance toutes les 2 h et gardée dans relais/actuel (Firestore,
 * fermé à tous les clients par les règles).
 *
 * Confidentialité : Metered ne reçoit ni uid, ni pseudo, ni étiquette. Sa clé secrète voyage dans l'adresse (seule
 * méthode documentée) : aucune adresse, réponse ou erreur d'origine n'est donc journalisée, seulement un code.
 */

const VIE_S = 4 * 3600;
const RENOUVELLEMENT_MS = 2 * 3600_000;
// Reste minimal d'un identifiant servi : couvre RelaisAppel.MARGE_MS (1 h 30) de l'appli.
const RESTE_MIN_MS = 95 * 60_000;
const PROPAGATION_MS = 150_000;
// Entre deux tentatives : la tâche planifiée et les appels ne créent pas d'identifiants en double.
const PAUSE_MS = 5 * 60_000;
const DELAI_MS = 5000;
const MAX_URLS = 12;

// L'appli garde sa réponse au moins 30 min ; 10 demandes par heure laissent la place aux redémarrages de l'appli et
// aux appareils liés (même compte).
const QUOTA_MAX = 10;
const QUOTA_FENETRE_MS = 3600_000;
const MAX_COMPTES = 20_000;

/** Au plus [max] demandes par compte et par fenêtre glissante, en mémoire de l'instance (bornée). */
class Quota {
  constructor({ max = QUOTA_MAX, fenetreMs = QUOTA_FENETRE_MS, maxComptes = MAX_COMPTES, maintenant = () => Date.now() } = {}) {
    Object.assign(this, { max, fenetreMs, maxComptes, maintenant });
    this.comptes = new Map(); // uid -> heures des demandes (ms)
  }

  autoriser(uid) {
    const t = this.maintenant();
    const recentes = (this.comptes.get(uid) || []).filter((h) => t - h < this.fenetreMs);
    if (recentes.length >= this.max) return false;
    recentes.push(t);
    // Réinsertion en fin de Map : le premier compte est toujours le moins récemment servi.
    this.comptes.delete(uid);
    if (this.comptes.size >= this.maxComptes) this.comptes.delete(this.comptes.keys().next().value);
    this.comptes.set(uid, recentes);
    return true;
  }
}

class ErreurRelais extends Error {
  constructor(code) { super(code); this.name = 'ErreurRelais'; this.code = code; }
}

/** Port 53 (DNS) : bloqué par beaucoup de réseaux, il ne fait que retarder l'appel. */
function urlUtile(u) {
  return typeof u === 'string' && u.length <= 200 && /^turns?:[a-z0-9.-]+(:\d+)?(\?transport=(udp|tcp))?$/i.test(u) && !/:53(\?|$)/.test(u);
}

/** Garde seulement les serveurs TURN complets (les STUN sont déjà dans l'appli). Lève si aucun. */
function serveursUtiles(reponse) {
  const liste = Array.isArray(reponse) ? reponse : reponse && reponse.iceServers;
  const serveurs = [];
  for (const s of Array.isArray(liste) ? liste : [liste]) {
    if (!s || typeof s.username !== 'string' || !s.username || typeof s.credential !== 'string' || !s.credential) continue;
    const urls = (Array.isArray(s.urls) ? s.urls : [s.urls]).filter(urlUtile).slice(0, MAX_URLS);
    if (urls.length) serveurs.push({ urls, username: s.username, credential: s.credential });
  }
  if (!serveurs.length) throw new ErreurRelais('reponse');
  return serveurs;
}

/** Fournisseur actuel. Pour en changer : même interface (creer, epuise), rien à modifier dans l'appli. */
class Metered {
  constructor({ app, cle, fetch = globalThis.fetch, delaiMs = DELAI_MS }) {
    // Un secret collé dans Cloud Shell finit souvent par un retour à la ligne ; l'adresse entière est tolérée.
    const nom = String(app || '').trim().toLowerCase().replace(/^https?:\/\//, '').replace(/\.metered\.live\/?$/, '');
    const secret = String(cle || '').trim();
    if (!/^[a-z0-9][a-z0-9-]{0,62}$/.test(nom) || !/^[\x21-\x7e]{8,512}$/.test(secret)) throw new ErreurRelais('configuration');
    Object.assign(this, { base: `https://${nom}.metered.live/api/v1/turn`, secret, fetch, delaiMs });
  }

  async demander(chemin, cle, methode = 'GET', corps) {
    try {
      const r = await this.fetch(`${this.base}/${chemin}?${new URLSearchParams(cle)}`, {
        method: methode,
        headers: corps ? { 'Content-Type': 'application/json' } : {},
        body: corps && JSON.stringify(corps),
        redirect: 'error',
        signal: AbortSignal.timeout(this.delaiMs),
      });
      if (!r.ok) throw new ErreurRelais(`http-${Number(r.status)}`);
      return await r.json();
    } catch (e) {
      // Le message d'origine peut contenir l'adresse, donc la clé : il est abandonné.
      throw e instanceof ErreurRelais ? e : new ErreurRelais(e && e.name === 'TimeoutError' ? 'delai' : 'reseau');
    }
  }

  /** Identifiant valable [vieS] secondes ; rend ses serveurs. Refuse (et supprime) un identifiant sans expiration. */
  async creer(vieS) {
    const secretKey = this.secret;
    const c = await this.demander('credential', { secretKey }, 'POST', { expiryInSeconds: vieS });
    try {
      if (!c || typeof c.apiKey !== 'string' || !c.apiKey) throw new ErreurRelais('reponse');
      if (c.expiryInSeconds !== vieS) throw new ErreurRelais('sans-expiration');
      return serveursUtiles(await this.demander('credentials', { apiKey: c.apiKey }));
    } catch (e) {
      if (c && c.username) await this.demander('credential', { secretKey }, 'DELETE', { username: c.username }).catch(() => {});
      throw e;
    }
  }

  /** Quota mensuel consommé ? Faux si l'offre ne permet pas de le lire : le relais refusera alors de lui-même. */
  async epuise() {
    try {
      const u = await this.demander('current_usage', { secretKey: this.secret });
      return u.quotaInGB > 0 && u.usageInGB >= u.quotaInGB;
    } catch (_) {
      return false;
    }
  }
}

/** Réserve commune, dans un seul document Firestore : { ids: [{ s: serveurs, de, a }], tentative, epuise }. */
class Reserve {
  constructor(db, fournisseur, maintenant = () => Date.now()) {
    Object.assign(this, { db, fournisseur, maintenant, doc: db.doc('relais/actuel') });
  }

  /** Crée l'identifiant suivant si le plus récent a fait son temps ; sans effet sinon. Lève une ErreurRelais. */
  async renouveler() {
    const t = this.maintenant();
    const aMoi = await this.db.runTransaction(async (tx) => {
      const d = (await tx.get(this.doc)).data() || {};
      const recent = Math.max(0, ...(d.ids || []).map((i) => i.de));
      // 10 min de tolérance : la tâche planifiée ne part pas à la seconde près.
      if (t - recent < RENOUVELLEMENT_MS - 600_000 || t - (d.tentative || 0) < PAUSE_MS) return false;
      tx.set(this.doc, { ids: d.ids || [], tentative: t, epuise: d.epuise === true });
      return true;
    });
    if (!aMoi) return false;
    const epuise = await this.fournisseur().epuise();
    const s = epuise ? null : await this.fournisseur().creer(VIE_S);
    await this.db.runTransaction(async (tx) => {
      const d = (await tx.get(this.doc)).data() || {};
      const ids = (d.ids || []).filter((i) => i.a > t);
      if (s) ids.push({ s, de: t, a: t + VIE_S * 1000 });
      tx.set(this.doc, { ids, tentative: t, epuise });
    });
    if (epuise) throw new ErreurRelais('quota-epuise');
    return true;
  }

  /** Réponse à l'appli : l'identifiant prêt qui dure le plus longtemps. Lève si le relais est inutilisable. */
  async servir() {
    const t = this.maintenant();
    const d = (await this.doc.get()).data() || {};
    const pret = (d.ids || []).filter((i) => t - i.de >= PROPAGATION_MS && i.a - t >= RESTE_MIN_MS).sort((x, y) => y.a - x.a)[0];
    // Première demande, ou tâche planifiée en panne : la réserve est refaite ici.
    const recent = Math.max(0, ...(d.ids || []).map((i) => i.de));
    if (t - recent > RENOUVELLEMENT_MS + 600_000) {
      try { await this.renouveler(); } catch (e) { if (!pret || e.code === 'quota-epuise') throw e; }
    }
    if (d.epuise === true) throw new ErreurRelais('quota-epuise');
    // Un identifiant trop neuf échouerait : l'appel part en direct, l'appli redemandera.
    if (!pret) throw new ErreurRelais('preparation');
    return { iceServers: pret.s, ttl: Math.floor((pret.a - t) / 1000) };
  }
}

module.exports = {
  Metered, Reserve, serveursUtiles, Quota, ErreurRelais,
  VIE_S, RENOUVELLEMENT_MS, RESTE_MIN_MS, PROPAGATION_MS, PAUSE_MS, QUOTA_MAX, QUOTA_FENETRE_MS,
};
