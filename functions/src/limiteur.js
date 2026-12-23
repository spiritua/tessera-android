'use strict';
/*
 * Limiteur de réveils par destinataire (pur JavaScript, testé sans Firebase : test/limiteur.test.js).
 *
 * Règle : au plus UN réveil par fenêtre de 10 s, par cible (compte + appareil) et par instance. Les
 * créations qui tombent dans la fenêtre sont regroupées dans le réveil déjà envoyé, SANS attente côté
 * serveur (une attente garderait l'instance active : temps de calcul facturé). C'est le téléphone qui,
 * après chaque réveil, refait une relève environ 12 s plus tard (notify/PushWake) et récupère ainsi tout
 * ce qui est arrivé pendant la fenêtre. Un expéditeur ne peut donc pas faire sonner quelqu'un plus de
 * 6 fois par minute et par instance, quel que soit son rythme d'envoi (les règles Firestore le bornent
 * déjà à 60 messages / 10 min).
 *
 * L'état vit en mémoire de l'instance : après un redémarrage à froid il repart de zéro (au pire un
 * réveil de plus, jamais un de moins). Mémoire bornée (MAX_CIBLES).
 */

const FENETRE_MS = 10_000;
const MAX_CIBLES = 20_000;

class Limiteur {
  constructor({ fenetreMs = FENETRE_MS, maintenant = () => Date.now() } = {}) {
    this.fenetreMs = fenetreMs;
    this.maintenant = maintenant;
    this.cibles = new Map(); // cle -> heure du dernier réveil (ms)
  }

  /** Vrai si un réveil peut partir maintenant pour [cle] (il est alors compté comme parti). */
  autoriser(cle) {
    const t = this.maintenant();
    const dernier = this.cibles.get(cle);
    if (dernier !== undefined && t - dernier < this.fenetreMs) return false;
    if (this.cibles.size >= MAX_CIBLES) this._elaguer(t);
    this.cibles.set(cle, t);
    return true;
  }

  _elaguer(t) {
    for (const [k, d] of this.cibles) if (t - d >= this.fenetreMs) this.cibles.delete(k);
    // Encore plein (20 000 cibles distinctes en 10 s) : on oublie tout plutôt que de grossir.
    if (this.cibles.size >= MAX_CIBLES) this.cibles.clear();
  }
}

module.exports = { Limiteur, FENETRE_MS, MAX_CIBLES };
