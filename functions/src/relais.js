'use strict';
/*
 * Relais TURN Cloudflare des appels : logique pure (testée sans Firebase ni réseau, test/relais.test.js).
 *
 * L'appli ne contient aucun identifiant de relais. relaisAppel demande à Cloudflare un couple
 * identifiant / mot de passe TEMPORAIRE et le rend au téléphone :
 *   POST https://rtc.live.cloudflare.com/v1/turn/keys/{id}/credentials/generate-ice-servers
 *   Authorization: Bearer {jeton}   corps : {"ttl": secondes}   réponse 201 : {"iceServers": [...]}
 *   (https://developers.cloudflare.com/realtime/turn/generate-credentials/)
 *
 * Confidentialité : le champ facultatif customIdentifier n'est jamais envoyé (ni uid, ni condensé).
 * Les erreurs ne portent qu'un code : jamais l'identifiant de clé, le jeton ou la réponse de Cloudflare.
 */

const BASE = 'https://rtc.live.cloudflare.com/v1/turn/keys';
// 2 h : l'appli ne réutilise ces identifiants que 30 min (RelaisAppel.MARGE_MS), un appel garde donc au moins 1 h 30.
// À l'expiration, Cloudflare ferme aussi les connexions en cours : https://developers.cloudflare.com/realtime/turn/faq/
const TTL_S = 2 * 3600;
const DELAI_MS = 5000;
const MAX_URLS = 12;

// Au plus une demande par demi-heure d'usage ; 10 par heure laissent la place aux redémarrages de l'appli et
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

/** Port 53 (DNS) : proposé par Cloudflare, bloqué par beaucoup de réseaux, il ne fait que retarder l'appel. */
function urlUtile(u) {
  return typeof u === 'string' && u.length <= 200 && /^turns?:[a-z0-9.-]+(:\d+)?(\?transport=(udp|tcp))?$/i.test(u) && !/:53(\?|$)/.test(u);
}

/** Garde seulement les serveurs TURN complets (les STUN sont déjà dans l'appli). Lève si aucun. */
function serveursUtiles(reponse) {
  const liste = reponse && reponse.iceServers;
  const serveurs = [];
  for (const s of Array.isArray(liste) ? liste : [liste]) {
    if (!s || typeof s.username !== 'string' || !s.username || typeof s.credential !== 'string' || !s.credential) continue;
    const urls = (Array.isArray(s.urls) ? s.urls : [s.urls]).filter(urlUtile).slice(0, MAX_URLS);
    if (urls.length) serveurs.push({ urls, username: s.username, credential: s.credential });
  }
  if (!serveurs.length) throw new ErreurRelais('reponse');
  return serveurs;
}

/** Demande des identifiants temporaires. Rend { iceServers, ttl } ou lève une ErreurRelais. */
async function demanderRelais({ cle, jeton, fetch = globalThis.fetch, ttl = TTL_S, delaiMs = DELAI_MS }) {
  // Un secret collé dans Cloud Shell finit souvent par un retour à la ligne.
  const id = String(cle || '').trim();
  const secret = String(jeton || '').trim();
  if (!/^[\w-]{8,128}$/.test(id) || !/^[\x21-\x7e]{8,512}$/.test(secret)) throw new ErreurRelais('configuration');
  let corps;
  try {
    const r = await fetch(`${BASE}/${id}/credentials/generate-ice-servers`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${secret}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ ttl }),
      redirect: 'error',
      signal: AbortSignal.timeout(delaiMs),
    });
    if (!r.ok) throw new ErreurRelais(`http-${Number(r.status)}`);
    corps = await r.json();
  } catch (e) {
    // Le message d'origine peut contenir l'adresse, donc l'identifiant de clé : il est abandonné.
    throw e instanceof ErreurRelais ? e : new ErreurRelais(e && e.name === 'TimeoutError' ? 'delai' : 'reseau');
  }
  return { iceServers: serveursUtiles(corps), ttl };
}

module.exports = { demanderRelais, serveursUtiles, Quota, ErreurRelais, TTL_S, QUOTA_MAX, QUOTA_FENETRE_MS };
