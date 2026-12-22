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
// Toutes les batteries : attaques.test.js et attaques-<agent>.test.js.
const FICHIERS = fs.readdirSync(__dirname).filter(f => /^attaques.*\.test\.js$/.test(f)).sort().map(f => path.join(__dirname, f));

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
  ['quota : remise à zéro par suppression', 'allow delete: if estMoi(uid) && compteurNeutre();', 'allow delete: if estMoi(uid);'],
  ['autorisation rejouable', '&& anc().u == false && nouv().u == true', '&& nouv().u == true'],
  ['autorisation élargissable', "&& changeSeulement(['u', 'mid']) && idAlea(nouv().mid)", '&& idAlea(nouv().mid)'],
  ['transfert sans consommer', '&& getAfter(g).data.u == true && getAfter(g).data.mid == mid', ''],
  ['coffre : composition modifiable', '&& seulement([\'m\', \'k\', \'env\', \'v\', \'at\']) && nouv().k == anc().k', "&& seulement(['m', 'k', 'env', 'v', 'at'])"],
  ['morceau d\'autrui', '&& enteteApres().o == moi() && vivant(enteteApres().at', '&& vivant(enteteApres().at'],
  ['thésaurisation de pseudo', "allow delete: if estMoi(uid)\n        && !existsAfter(/databases/$(database)/documents/handles/$(anc().handle));", 'allow delete: if estMoi(uid);'],
  ['réglages de boîte publics', "allow get: if estMoi(uid);\n      allow create: if estMoi(uid) && seulement(['akh'", "allow get: if verifie();\n      allow create: if estMoi(uid) && seulement(['akh'"],
  ['signalements lisibles', 'match /reports/{rid} {', 'match /reports/{rid} {\n      allow read: if verifie();'],
  ['en-tête de blob supprimable par tous', 'allow delete: if verifie() && anc().o == moi();', 'allow delete: if verifie();'],
  ['morceau supprimable par tous', 'allow delete: if verifie() && entete().o == moi()\n', 'allow delete: if verifie() && true\n'],
  ['autorisation supprimable par tous', 'allow delete: if verifie() && moi() in [anc().a, anc().b];', 'allow delete: if verifie();'],
  ['demandes supprimables par tous', "allow delete: if estMoi(uid);\n    }\n\n    // ---------- Pièces jointes", "allow delete: if verifie();\n    }\n\n    // ---------- Pièces jointes"],
  ['ouvert malgré lu masqué', "&& changeSeulement(['st'])\n            && boite().rv == true;", "&& changeSeulement(['st']);"],
  ['demande vers un compte sans clés', "&& exists(/databases/$(database)/documents/keys/$(uid))\n", ''],
  ['demande par un compte sans clés', "&& exists(/databases/$(database)/documents/keys/$(request.auth.uid))\n", ''],
  ['demande par un compte sans boîte', "&& exists(/databases/$(database)/documents/mail/$(request.auth.uid))\n", ''],
  ['demande avec champs en clair', "&& seulement(['env', 'at', 'exp'])\n        && nouv().env is bytes && nouv().env.size() in [1024, 4096]", "&& nouv().env is bytes && nouv().env.size() in [1024, 4096]"],
  ['demandes lisibles par tous', "allow list: if estMoi(uid) && request.query.limit <= 50;\n      allow get: if estMoi(uid);", "allow list: if estMoi(uid) && request.query.limit <= 50;\n      allow get: if verifie();"],
  // ===== vidéo et compte =====
  ['vidéo : en-tête sans réservation de volume', '&& unite(\'b:\' + bid) && reserveMorceaux(nouv().n);', '&& unite(\'b:\' + bid);'],
  ['vidéo : réservation inexacte', '&& a.cn == get(p).data.cn + k)', '&& a.cn >= get(p).data.cn + 1)'],
  ['vidéo : plafond journalier du volume retiré', '&& nouv().cn >= 0 && nouv().cn <= 768', '&& nouv().cn >= 0'],
  ['vidéo : volume effaçable', "return (!('cs' in nouv()) && !('cs' in anc()))", "return (!('cs' in nouv()))"],
  ['vidéo : nouvelle fenêtre de volume anticipée', "&& (!('cs' in anc()) || request.time >= anc().cs + duration.value(24, 'h')))));", ')));'],
  ['vidéo : réservation de plus de 64 d\'un coup', '&& nouv().cn > anc().cn && nouv().cn <= anc().cn + 64)))', '&& nouv().cn > anc().cn)))'],
  ['vidéo : volume décrémentable', '&& nouv().cn > anc().cn && nouv().cn <= anc().cn + 64)))', '&& nouv().cn <= anc().cn + 64)))'],
  ['vidéo : compteur créé gonflé', "&& (!('cs' in nouv()) || (nouv().cs == request.time && nouv().cn <= 64));", ";"],
  ['vidéo : morceau supprimable seul', '&& entete().o == moi()\n          && !existsAfter(/databases/$(database)/documents/blobs/$(bid));', '&& entete().o == moi();'],
  ['vidéo : morceau sur en-tête supprimé', 'function enteteApres() { return getAfter(', 'function enteteApres() { return get('],
  ['compte : compteur actif supprimable (10 min)', "return request.time >= anc().ws + duration.value(10, 'm')\n        && ", 'return '],
  ['compte : compteur actif supprimable (24 h)', "&& request.time >= anc().ds + duration.value(24, 'h')\n        && (!('cs' in anc())", "&& (!('cs' in anc())"],
  ['compte : compteur actif supprimable (volume)', "&& (!('cs' in anc()) || request.time >= anc().cs + duration.value(24, 'h'));\n    }", ';\n    }'],
  // ===== appareils (agent « appareils et modération ») =====
  ['appareils : liste d\'autrui modifiable', 'allow update: if estMoi(uid) && listeAppareils() && nouv().v == anc().v + 1;', 'allow update: if verifie() && listeAppareils() && nouv().v == anc().v + 1;'],
  ['appareils : version de liste libre', 'listeAppareils() && nouv().v == anc().v + 1;', 'listeAppareils();'],
  ['appareils : création à une version arbitraire', 'listeAppareils() && nouv().v == 1;', 'listeAppareils();'],
  ['appareils : liste sans horodatage serveur', "&& nouv().v is int && nouv().at == request.time;", '&& nouv().v is int;'],
  ['appareils : liste de forme libre', "return seulement(['l', 'sig', 'v', 'at'])\n        && nouv().l is bytes", 'return nouv().l is bytes'],
  ['appareils : paquet d\'appareil chez autrui', "allow create, update: if estMoi(uid) && d.matches('^[2-5]$')", "allow create, update: if verifie() && d.matches('^[2-5]$')"],
  ['appareils : identifiant d\'appareil libre', "d.matches('^[2-5]$')", 'd.size() > 0'],
  ['appareils : copie sans clé d\'accès', '&& octets(nouv().ak, 32) && hashing.sha256(nouv().ak) == boiteCompte().akh', '&& octets(nouv().ak, 32)'],
  ['appareils : copie sans unité', "&& unite('d:' + uid + '/' + box + '/' + mid);", ';'],
  ['appareils : boîte d\'appareil arbitraire', "function boiteAppareil() { return box.matches('^d[2-5]$'); }", 'function boiteAppareil() { return true; }'],
  ['appareils : boîte d\'appareil lisible par tous', 'allow list: if estMoi(uid) && boiteAppareil()', 'allow list: if verifie() && boiteAppareil()'],
  ['appareils : copie lisible après 24 h', "allow get: if verifie() && boiteAppareil() && vivant(anc().at, duration.value(24, 'h'));", 'allow get: if verifie() && boiteAppareil();'],
  ['appareils : retrait de copie sans délai', "&& vivant(anc().at, duration.value(5, 'm'))\n          && boiteCompte()", '\n          && boiteCompte()'],
  ['appareils : retrait de copie sans secret', "&& octets(nouv().rr, 32) && hashing.sha256(nouv().rr) == anc().rh\n          && nouv().env.size() == 0\n          && vivant(anc().at, duration.value(5, 'm'))\n          && boiteCompte()", "&& octets(nouv().rr, 32)\n          && nouv().env.size() == 0\n          && vivant(anc().at, duration.value(5, 'm'))\n          && boiteCompte()"],
  ['appareils : retrait de copie malgré « lu » masqué', '&& boiteCompte().rv == true && boiteCompte().rvAt <= anc().at', ''],
  ['appareils : retrait de copie malgré « lu » masqué (expéditeur)', "&& moiBoite.rv == true && moiBoite.rvAt <= anc().at;\n      }\n      function repondreCopie", ";\n      }\n      function repondreCopie"],
  ['appareils : copie ouverte malgré « lu » masqué', "&& changeSeulement(['st'])\n          && boiteCompte().rv == true;", "&& changeSeulement(['st']);"],
  ['appareils : accusé de copie par un tiers', "return moi() == uid && anc().st == 'r' && nouv().st in ['x', 'n']\n          && changeSeulement(['st', 'ack'])", "return anc().st == 'r' && nouv().st in ['x', 'n']\n          && changeSeulement(['st', 'ack'])"],
  ['appareils : liaison d\'autrui', "allow update: if estMoi(uid) && vivant(anc().at, duration.value(10, 'm')) && (", 'allow update: if verifie() && ('],
  ['appareils : réponse de liaison réécrite', "(!('r' in anc()) && changeSeulement(['r'])", "(changeSeulement(['r'])"],
  ['appareils : réponse principale réécrite', "('r' in anc() && !('a' in anc()) && changeSeulement(['a'])", "(changeSeulement(['a'])"],
  ['appareils : liaison lisible après 10 min', "allow get: if estMoi(uid) && vivant(anc().at, duration.value(10, 'm'));", 'allow get: if estMoi(uid);'],
  ['appareils : liaison lisible par tous', "allow get: if estMoi(uid) && vivant(anc().at, duration.value(10, 'm'));", "allow get: if verifie() && vivant(anc().at, duration.value(10, 'm'));"],
  ['modération : signalement sans plafond', "&& unite('r:' + rid)\n        && plafondSignalements('r:' + rid);", "&& unite('r:' + rid);"],
  ['modération : plafond porté à l\'infini', "avance('ds', 'dn', duration.value(24, 'h'), 10)", "avance('ds', 'dn', duration.value(24, 'h'), 1000000)"],
  ['modération : plafond actif supprimable', "allow delete: if estMoi(uid) && request.time >= anc().ds + duration.value(24, 'h');", 'allow delete: if estMoi(uid);'],
  ['modération : plafond d\'autrui supprimable', "allow delete: if estMoi(uid) && request.time >= anc().ds + duration.value(24, 'h');", "allow delete: if verifie() && request.time >= anc().ds + duration.value(24, 'h');"],
  ['modération : preuve de taille libre', '&& nouv().ev.size() in [16384, 65536, 262144, 786432] && octets(nouv().k, 8)', '&& octets(nouv().k, 8)'],
  ['modération : champ en clair dans un signalement', "&& (seulement(['by', 't', 'r', 'at']) || seulement(['by', 't', 'r', 'at', 'ev', 'k']))", ''],
  ['modération : signalement au nom d\'autrui', "&& nouv().by == moi() && idUid(nouv().t) && nouv().t != moi()\n        && nouv().r in", "&& idUid(nouv().t) && nouv().t != moi()\n        && nouv().r in"],
  // ===== cercles =====
  ['cercle : composition lisible par tous', 'allow get: if verifie() && (moi() in anc().m || moi() in anc().inv);', 'allow get: if verifie();'],
  ['cercle : messages listables par tous', "allow list: if verifie() && moi() in cercleDe(cid).m && request.query.limit <= 200;", 'allow list: if verifie();'],
  ['cercle : messages lisibles par un exclu', "allow get: if verifie() && moi() in cercleDe(cid).m && vivant(anc().at, duration.value(24, 'h'));", "allow get: if verifie() && vivant(anc().at, duration.value(24, 'h'));"],
  ['cercle : écriture par un non-membre', "allow create: if verifie() && idAlea(mid) && moi() in cercleDe(cid).m\n", "allow create: if verifie() && idAlea(mid)\n"],
  ['cercle : exemplaires libres (r)', '&& nouv().r == cercleDe(cid).m\n', '&& nouv().r is list\n'],
  ['cercle : taille non vérifiée', "&& nouv().env is bytes && nouv().env.size() == nouv().s * nouv().r.size()", '&& nouv().env is bytes'],
  ['cercle : rejoindre sans invitation', "return moi() in anc().inv && changeSeulement(['m', 'inv'])", "return changeSeulement(['m', 'inv'])"],
  ['cercle : rejoindre en ajoutant d\'autres', '&& nouv().m == anc().m.concat([moi()]) && nouv().inv == anc().inv.removeAll([moi()]);', '&& nouv().inv == anc().inv.removeAll([moi()]);'],
  ['cercle : tout membre invite', "return moi() == anc().o && changeSeulement(['inv'])", "return moi() in anc().m && changeSeulement(['inv'])"],
  ['cercle : tout membre exclut', "return moi() == anc().o && changeSeulement(['m'])\n          && sansDoublon(nouv().m)", "return moi() in anc().m && changeSeulement(['m'])\n          && sansDoublon(nouv().m)"],
  ['cercle : plus de 8 personnes', '&& anc().m.size() + nouv().inv.size() <= 8;', ';'],
  ['cercle : création à 2', '&& sansDoublon(nouv().inv) && nouv().inv.size() >= 2 && nouv().inv.size() <= 7', '&& sansDoublon(nouv().inv) && nouv().inv.size() <= 7'],
  ['cercle : membres imposés à la création', "&& nouv().o == moi() && nouv().m == [moi()]", "&& nouv().o == moi() && moi() in nouv().m"],
  ['cercle : départ qui exclut', "&& nouv().m == anc().m.removeAll([moi()]);\n      }\n      function passerLaMain", "&& anc().m.hasAll(nouv().m);\n      }\n      function passerLaMain"],
  ['cercle : messages effaçables par tous', "&& (!vivant(anc().at, duration.value(24, 'h')) || moi() == cercleDe(cid).o);", ';'],
  ['coffre : part au nom d\'un autre', 'allow create: if verifie() && moi() == uid && moi() in coffreDe(vid).m', 'allow create: if verifie() && moi() in coffreDe(vid).m'],
  ['coffre : part réécrite (rejeu)', "allow delete: if verifie() && (moi() == uid || ouverture().by == moi());", "allow update: if verifie() && moi() == uid;\n        allow delete: if verifie() && (moi() == uid || ouverture().by == moi());"],
  ['coffre : part après le délai', "&& ouverture().by != moi() && request.time < ouverture().exp", '&& ouverture().by != moi()'],
  ['coffre : parts lisibles par tous les membres', "allow get: if verifie() && ouverture().by == moi() && request.time < ouverture().exp;", 'allow get: if verifie() && moi() in coffreDe(vid).m;'],
  ['coffre : parts lisibles après le délai', "allow list: if verifie() && ouverture().by == moi() && request.time < ouverture().exp\n", "allow list: if verifie() && ouverture().by == moi()\n"],
  ['coffre : délai d\'ouverture libre', "&& nouv().exp <= request.time + duration.value(10, 'm')\n        && unite('w:'", "&& unite('w:'"],
  ['coffre : ouverture au nom d\'un autre', "&& nouv().by == moi() && nouv().at == request.time", '&& nouv().at == request.time'],
  ['coffre : ouverture par un non-membre', "allow create: if verifie() && idAlea(oid) && moi() in coffreDe(vid).m", 'allow create: if verifie() && idAlea(oid)'],
];

let survivants = 0;
for (const [nom, de, vers] of MUTATIONS) {
  if (!original.includes(de)) { console.log(`?  ${nom} : motif introuvable (mutation à mettre à jour)`); survivants++; continue; }
  fs.writeFileSync(RULES, original.replace(de, vers));
  let tue = false;
  try { execFileSync(process.execPath, ['--test', '--test-concurrency=1', ...FICHIERS], { stdio: 'pipe' }); }
  catch (_) { tue = true; }
  console.log(`${tue ? 'TUÉE     ' : 'SURVIVANTE'}  ${nom}`);
  if (!tue) survivants++;
}
fs.writeFileSync(RULES, original);
console.log(`\n${MUTATIONS.length - survivants}/${MUTATIONS.length} mutations détectées.`);
process.exit(survivants ? 1 : 0);
