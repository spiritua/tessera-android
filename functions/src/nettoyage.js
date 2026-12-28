'use strict';
/*
 * Nettoyage quotidien (testé sans Firebase : test/nettoyage.test.js, Firestore simulé).
 *
 *  1) Compteurs orphelins : rate/{uid}, rcap/{uid} et fcap/{uid} dont le profil users/{uid} n'existe plus (compte
 *     supprimé alors que le compteur servait encore : les règles en refusent alors la suppression par le
 *     client, pour qu'on ne remette pas son quota à zéro). On ne supprime qu'un compteur NEUTRE (toutes
 *     ses fenêtres échues) : cette tâche ne peut donc jamais servir à remettre un quota à zéro.
 *     Seuls les compteurs dont la fenêtre de 24 h est échue depuis plus d'une heure sont lus
 *     (requête ds < maintenant − 25 h) : les comptes actifs ne coûtent aucune lecture.
 *  2) Signalements de plus de 12 mois (reports/{rid}.at), durée annoncée dans les pages légales.
 *  3) Jetons de notification non renouvelés depuis 60 jours (push/{uid}/tok/{d}.at) : l'appli les
 *     republie au moins tous les 30 jours ; au-delà, le téléphone n'utilise plus Luzelle.
 *  4) Filet de sécurité du TTL : documents dont exp est dépassé depuis plus d'une heure (le TTL de
 *     Firestore supprime en général sous 24 h, sans garantie). Requêtes de groupe sur exp : index
 *     « groupe de collections » déclarés dans firebase/firestore.indexes.json.
 *
 * Coût borné : au plus PLAFOND_SUPPRESSIONS suppressions et PLAFOND_LECTURES lectures par exécution ;
 * le reste attend le lendemain (journal « plafond atteint »).
 */

const H = 3600 * 1000;
const J = 24 * H;
const PAGE = 300;
const PLAFOND_SUPPRESSIONS = 5000;
const PLAFOND_LECTURES = 15000;

// Groupes de collections purgés par le TTL (tools/ttl/activer-ttl.sh) : même liste.
const GROUPES_TTL = ['items', 'blobs', 'c', 'grants', 'msgs', 'd2', 'd3', 'd4', 'd5', 'opens', 'parts', 'links', 't', 'frappe'];

const ms = (v) => (v && typeof v.toMillis === 'function' ? v.toMillis() : null);

class Budget {
  constructor() { this.lectures = 0; this.suppressions = 0; }
  peutLire() { return this.lectures < PLAFOND_LECTURES; }
  peutSupprimer() { return this.suppressions < PLAFOND_SUPPRESSIONS; }
}

/** Compteur rate/rcap/fcap neutre à l'heure [t] : toutes ses fenêtres (10 min, 24 h, volume) sont échues. */
function compteurNeutre(data, t) {
  const ws = ms(data.ws), ds = ms(data.ds), cs = ms(data.cs);
  if (ds === null || t < ds + J) return false;
  if (data.ws !== undefined && (ws === null || t < ws + 10 * 60 * 1000)) return false;
  if (data.cs !== undefined && (cs === null || t < cs + J)) return false;
  return true;
}

async function supprimer(db, refs, budget) {
  let n = 0;
  for (let i = 0; i < refs.length && budget.peutSupprimer(); i += 400) {
    const part = refs.slice(i, i + Math.min(400, PLAFOND_SUPPRESSIONS - budget.suppressions));
    const b = db.batch();
    part.forEach((r) => b.delete(r));
    await b.commit();
    budget.suppressions += part.length;
    n += part.length;
  }
  return n;
}

/** Parcourt une requête page par page (curseur = dernier document) dans la limite du budget. */
async function* pages(requete, budget) {
  let apres = null;
  while (budget.peutLire() && budget.peutSupprimer()) {
    let q = requete.limit(PAGE);
    if (apres) q = q.startAfter(apres);
    const snap = await q.get();
    budget.lectures += Math.max(1, snap.size);
    if (snap.empty) return;
    yield snap.docs;
    if (snap.size < PAGE) return;
    apres = snap.docs[snap.docs.length - 1];
  }
}

async function compteursOrphelins(db, Timestamp, t, budget) {
  let total = 0;
  for (const col of ['rate', 'rcap', 'fcap']) {
    const q = db.collection(col).where('ds', '<', Timestamp.fromMillis(t - 25 * H)).orderBy('ds');
    for await (const docs of pages(q, budget)) {
      const neutres = docs.filter((d) => compteurNeutre(d.data(), t));
      if (!neutres.length) continue;
      const profils = await db.getAll(...neutres.map((d) => db.doc(`users/${d.id}`)));
      budget.lectures += profils.length;
      const orphelins = neutres.filter((_, i) => !profils[i].exists).map((d) => d.ref);
      total += await supprimer(db, orphelins, budget);
    }
  }
  return total;
}

async function plusVieuxQue(db, requete, budget) {
  let total = 0;
  for await (const docs of pages(requete, budget)) total += await supprimer(db, docs.map((d) => d.ref), budget);
  return total;
}

async function nettoyer(db, Timestamp, t = Date.now()) {
  const budget = new Budget();
  const bilan = { compteurs: 0, signalements: 0, jetons: 0, expires: {}, erreurs: [] };
  const etape = async (nom, fn) => {
    try { return await fn(); } catch (e) { bilan.erreurs.push(`${nom} : ${e && (e.message || e)}`); return 0; }
  };

  bilan.signalements = await etape('signalements', () => plusVieuxQue(db,
    db.collection('reports').where('at', '<', Timestamp.fromMillis(t - 365 * J)).orderBy('at'), budget));
  bilan.jetons = await etape('jetons', () => plusVieuxQue(db,
    db.collectionGroup('tok').where('at', '<', Timestamp.fromMillis(t - 60 * J)).orderBy('at'), budget));
  for (const g of GROUPES_TTL) {
    const n = await etape(`ttl ${g}`, () => plusVieuxQue(db,
      db.collectionGroup(g).where('exp', '<', Timestamp.fromMillis(t - H)).orderBy('exp'), budget));
    if (n) bilan.expires[g] = n;
  }
  // En dernier : les compteurs des comptes inactifs, relus chaque nuit, ne doivent pas affamer les autres purges.
  bilan.compteurs = await etape('compteurs', () => compteursOrphelins(db, Timestamp, t, budget));
  bilan.lectures = budget.lectures;
  bilan.suppressions = budget.suppressions;
  bilan.plafondAtteint = !budget.peutLire() || !budget.peutSupprimer();
  return bilan;
}

module.exports = { nettoyer, compteurNeutre, GROUPES_TTL, PLAFOND_SUPPRESSIONS, PLAFOND_LECTURES };
