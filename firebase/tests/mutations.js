'use strict';
/*
 * Test de mutation : on affaiblit volontairement les règles, une faille à la fois,
 * et on vérifie que la batterie d'attaques détecte chaque affaiblissement.
 * Une mutation « survivante » = un trou dans la batterie de tests.
 *   node tests/mutations.js
 */
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

const RULES = path.join(__dirname, '..', 'firestore.rules');
const original = fs.readFileSync(RULES, 'utf8');

const MUTATIONS = [
  ['vérification e-mail retirée', "request.auth.token.email_verified == true\n        && request.auth.token.firebase.sign_in_provider in ['password', 'google.com']", 'true'],
  ['liste des pseudos ouverte', "allow get: if verifie();\n      allow create: if verifie()\n        && h.matches", "allow read: if verifie();\n      allow create: if verifie()\n        && h.matches"],
  ['écriture des clés d\'autrui', "allow update: if estMoi(uid) && paquetValide()", 'allow update: if verifie() && paquetValide()'],
  ['ikAt libre', "|| (nouv().ik != anc().ik && nouv().ikAt == request.time));", '|| (nouv().ik != anc().ik));'],
  ['prékey sans unité', "allow delete: if estMoi(uid) || (verifie() && unite('k:' + uid + '/' + kid));", 'allow delete: if verifie();'],
  ['boîte lisible par tous', 'allow list: if estMoi(uid) && request.query.limit <= 200;', 'allow list: if verifie();'],
  ['clé d\'accès ignorée', '&& octets(nouv().ak, 32) && hashing.sha256(nouv().ak) == boite().akh', '&& octets(nouv().ak, 32)'],
  ['horodatage client accepté', "&& nouv().at == request.time && exp24(nouv().exp)\n          && nouv().st == 's'", "&& nouv().at is timestamp && exp24(nouv().exp)\n          && nouv().st == 's'"],
  ['padding non vérifié', 'x.size() in [256, 1024, 4096, 16384, 65536]', 'x.size() <= 1048576'],
  ['délai de retrait retiré', "&& vivant(anc().at, duration.value(5, 'm'))", ''],
  ['secret de retrait non vérifié', '&& octets(nouv().rr, 32) && hashing.sha256(nouv().rr) == anc().rh', '&& octets(nouv().rr, 32)'],
  ['retrait malgré lu masqué (destinataire)', '&& boite().rv == true && boite().rvAt <= anc().at', ''],
  ['retrait malgré lu masqué (expéditeur)', '&& moiBoite.rv == true && moiBoite.rvAt <= anc().at', ''],
  ['lecture après expiration', "allow get: if verifie() && vivant(anc().at, duration.value(24, 'h'));\n\n        // Envoi", 'allow get: if verifie();\n\n        // Envoi'],
  ['quota : plafond 10 min retiré', '&& nouv()[cpt] == anc()[cpt] + 1 && nouv()[cpt] <= max)', '&& nouv()[cpt] == anc()[cpt] + 1)'],
  ['quota : amplification par lot', 'return a.m == etiquette\n        && ', 'return '],
  ['quota : remise à zéro par suppression', '// Pas de suppression : supprimer puis recréer remettrait le compteur à zéro.', 'allow delete: if estMoi(uid);'],
  ['autorisation rejouable', '&& anc().u == false && nouv().u == true', '&& nouv().u == true'],
  ['autorisation élargissable', "&& changeSeulement(['u', 'mid']) && idAlea(nouv().mid)", '&& idAlea(nouv().mid)'],
  ['transfert sans consommer', '&& getAfter(g).data.u == true && getAfter(g).data.mid == mid', ''],
  ['coffre : composition modifiable', '&& seulement([\'m\', \'k\', \'env\', \'v\', \'at\']) && nouv().k == anc().k', "&& seulement(['m', 'k', 'env', 'v', 'at'])"],
  ['morceau d\'autrui', '&& entete().o == moi() && vivant(entete().at', '&& vivant(entete().at'],
  ['thésaurisation de pseudo', "allow delete: if estMoi(uid)\n        && !existsAfter(/databases/$(database)/documents/handles/$(anc().handle));", 'allow delete: if estMoi(uid);'],
  ['réglages de boîte publics', "allow get: if estMoi(uid);\n      allow create: if estMoi(uid) && seulement(['akh'", "allow get: if verifie();\n      allow create: if estMoi(uid) && seulement(['akh'"],
  ['signalements lisibles', 'match /reports/{rid} {', 'match /reports/{rid} {\n      allow read: if verifie();'],
  ['en-tête de blob supprimable par tous', 'allow delete: if verifie() && anc().o == moi();', 'allow delete: if verifie();'],
  ['morceau supprimable par tous', 'allow delete: if verifie() && entete().o == moi();', 'allow delete: if verifie();'],
  ['autorisation supprimable par tous', 'allow delete: if verifie() && moi() in [anc().a, anc().b];', 'allow delete: if verifie();'],
  ['demandes supprimables par tous', "allow delete: if estMoi(uid);\n    }\n\n    // ---------- Pièces jointes", "allow delete: if verifie();\n    }\n\n    // ---------- Pièces jointes"],
  ['ouvert malgré lu masqué', "&& changeSeulement(['st'])\n            && boite().rv == true;", "&& changeSeulement(['st']);"],
  ['demande vers un compte sans clés', "&& exists(/databases/$(database)/documents/keys/$(uid))\n", ''],
  ['demande par un compte sans clés', "&& exists(/databases/$(database)/documents/keys/$(request.auth.uid))\n", ''],
  ['demande par un compte sans boîte', "&& exists(/databases/$(database)/documents/mail/$(request.auth.uid))\n", ''],
  ['demande avec champs en clair', "&& seulement(['env', 'at', 'exp'])\n        && nouv().env is bytes && nouv().env.size() in [1024, 4096]", "&& nouv().env is bytes && nouv().env.size() in [1024, 4096]"],
  ['demandes lisibles par tous', "allow list: if estMoi(uid) && request.query.limit <= 50;\n      allow get: if estMoi(uid);", "allow list: if estMoi(uid) && request.query.limit <= 50;\n      allow get: if verifie();"],
];

let survivants = 0;
for (const [nom, de, vers] of MUTATIONS) {
  if (!original.includes(de)) { console.log(`?  ${nom} : motif introuvable (mutation à mettre à jour)`); survivants++; continue; }
  fs.writeFileSync(RULES, original.replace(de, vers));
  let tue = false;
  try { execFileSync(process.execPath, ['--test', '--test-concurrency=1', path.join(__dirname, 'attaques.test.js')], { stdio: 'pipe' }); }
  catch (_) { tue = true; }
  console.log(`${tue ? 'TUÉE     ' : 'SURVIVANTE'}  ${nom}`);
  if (!tue) survivants++;
}
fs.writeFileSync(RULES, original);
console.log(`\n${MUTATIONS.length - survivants}/${MUTATIONS.length} mutations détectées.`);
process.exit(survivants ? 1 : 0);
