// Test de bout en bout des pages hors ligne de modération (node tools/moderation/tests/test_pages.mjs).
// La logique testée est EXACTEMENT celle embarquée dans generer-cle.html et lire-signalement.html.
// Chaîne : clé créée par la page → lue par Python → preuves scellées comme l'appli (engagements XEdDSA,
// format TSV1) → ouvertes et vérifiées par la page ; plus les formats PEM et Python, et l'inverse.
import { readFileSync, writeFileSync, mkdtempSync, rmSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { tmpdir } from "node:os";
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import vm from "node:vm";
import assert from "node:assert/strict";

const ICI = dirname(fileURLToPath(import.meta.url));
const MOD = join(ICI, "..");
const PHRASE = "cheval agrafe nuage boussole tilleul 42";
const PY = process.env.PYTHON || "python3";

function extraire(page) {
  const html = readFileSync(join(MOD, page), "utf8");
  const m = /<script id="tessera-crypto">\n([\s\S]*?)<\/script>/.exec(html);
  assert.ok(m, `bloc crypto introuvable dans ${page}`);
  assert.ok(!/\b(src|href)=["']https?:/i.test(html) && !/@import|url\(http/i.test(html), `${page} : ressource externe interdite`);
  return m[1];
}
const code = extraire("generer-cle.html");
assert.equal(code, extraire("lire-signalement.html"), "les deux pages doivent embarquer la même cryptographie");
assert.ok(code.includes(readFileSync(join(MOD, "web", "crypto.js"), "utf8")), "pages pas à jour : lancer web/construire.py");
// Bac à sable « navigateur » minimal : seulement ce qu'offre une page (pas de require, pas de fs).
const ctx = vm.createContext({ crypto: globalThis.crypto, TextEncoder, TextDecoder, btoa, atob, Uint8Array, BigInt, JSON, Date, Math, Number, String, Array, Error });
vm.runInContext(code + "\n;globalThis.TM = TM;", ctx);
const TM = ctx.TM;
const h = (s) => Uint8Array.from(Buffer.from(s, "hex"));
let n = 0;
const ok = (msg) => { n++; console.log("  ✓ " + msg); };

// 1. Vecteurs officiels.
assert.equal(TM.hex(TM.x25519(h("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"), h("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"))), "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552");
assert.equal(TM.hex(TM.publicFromPrivate(h("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))), "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a");
ok("X25519 : vecteurs RFC 7748");
const edPub = h("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c");
const edSig = h("92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00");
assert.equal(await TM.ed25519Verify(edPub, h("72"), edSig), true);
assert.equal(await TM.ed25519Verify(edPub, h("73"), edSig), false);
ok("Ed25519 : vecteur RFC 8032 (test 2) et message altéré");

// 2. La page crée la clé (vraies valeurs : 1 000 000 itérations).
const dir = mkdtempSync(join(tmpdir(), "tessera-mod-"));
try {
  const { priv, pub } = await TM.generateKeyPair();
  const t0 = Date.now();
  const fichier = await TM.makeKeyFile(priv, PHRASE);
  const j = JSON.parse(fichier);
  assert.equal(j.iterations, 1000000); assert.equal(TM.unb64(j.salt).length, 16); assert.ok(!fichier.includes(TM.b64(priv)));
  assert.equal(j.pub, TM.b64(pub)); assert.equal(TM.unb64(j.pub).length, 32);
  writeFileSync(join(dir, "cle.json"), fichier);
  writeFileSync(join(dir, "pub.txt"), TM.b64(pub));
  ok(`page : paire X25519 + fichier chiffré PBKDF2 1 M + AES-GCM (${Date.now() - t0} ms)`);
  await assert.rejects(TM.openKeyFile(fichier, PHRASE + " "), /phrase de passe incorrecte/);
  const altere = JSON.parse(fichier); altere.pub = TM.b64(TM.publicFromPrivate(new Uint8Array(32).fill(7)));
  await assert.rejects(TM.openKeyFile(JSON.stringify(altere), PHRASE), /incorrecte|modifié/);
  ok("page : mauvaise phrase et clé publique substituée refusées");
  // La forme NFD d'une phrase accentuée ouvre la même clé (normalisation NFC, comme Python).
  const acc = await TM.makeKeyFile(priv, "éléphant façade noël où çà-et-là", 100000);
  assert.equal(TM.hex((await TM.openKeyFile(acc, "éléphant façade noël où çà-et-là".normalize("NFD"))).priv), TM.hex(priv));
  ok("page : phrase accentuée normalisée (NFC)");

  // 3. Python lit la clé de la page et scelle des preuves comme l'appli.
  console.log("  " + execFileSync(PY, ["-I", join(ICI, "aide_python.py"), "preparer", dir], { encoding: "utf8" }).trim());
  ok("Python : clé de la page lue (tessera_cle.charger), preuves scellées (TSV1) et engagements signés");

  // 4. La page ouvre le signalement et vérifie les engagements.
  const attendu = JSON.parse(readFileSync(join(dir, "attendu.json"), "utf8"));
  const cle = await TM.openKeyFile(readFileSync(join(dir, "cle.json"), "utf8"), PHRASE);
  assert.equal(cle.k, TM.hex(await TM.keyId(pub)));
  const sealed = new Uint8Array(readFileSync(join(dir, "rapport.bin")));
  const r = await TM.readReport(cle.priv, sealed);
  for (const champ of ["reporter", "reporterHandle", "target", "targetHandle", "targetIdentity", "reason", "comment", "createdAt", "franking"]) assert.deepEqual(r.doc[champ], attendu.doc[champ], champ);
  assert.deepEqual(Array.from(r.messages, (m) => m.engagement), attendu.engagements);
  assert.equal(r.messages[0].text, attendu.doc.messages[0].text);
  assert.equal(TM.b64(r.messages[2].mediaBytes), attendu.medias.m3);
  assert.equal(TM.b64(r.messages[3].mediaBytes), attendu.medias.m4);
  ok("page : signalement ouvert ; engagements " + attendu.engagements.join(" / "));

  // 5. Refus : altération, autre clé.
  const t = Uint8Array.from(sealed); t[5000] ^= 1;
  await assert.rejects(TM.readReport(cle.priv, t), /altéré/);
  const t2 = Uint8Array.from(sealed); t2[6] ^= 1;
  await assert.rejects(TM.readReport(cle.priv, t2), /AUTRE clé/);
  await assert.rejects(TM.readReport(cle.priv, new Uint8Array(200)), /TSV1/);
  const autre = await TM.openKeyFile(readFileSync(join(dir, "ancienne.pem"), "utf8"), PHRASE);
  await assert.rejects(TM.readReport(autre.priv, sealed), /AUTRE clé/);
  ok("page : signalement altéré, repère modifié, mauvais format et autre clé refusés");

  // 6. Anciens formats : PEM de l'ancien generer_cle.py, JSON écrit par Python.
  assert.equal((await TM.readReport(autre.priv, new Uint8Array(readFileSync(join(dir, "ancienne.bin"))))).doc.reason, "spam");
  await assert.rejects(TM.openKeyFile(readFileSync(join(dir, "ancienne.pem"), "utf8"), "faux"), /incorrecte/);
  const py = await TM.openKeyFile(readFileSync(join(dir, "py_cle.json"), "utf8"), PHRASE);
  assert.equal((await TM.readReport(py.priv, new Uint8Array(readFileSync(join(dir, "py.bin"))))).doc.reason, "autre");
  ok("page : clé PEM PKCS#8 (PBES2) et clé JSON écrite par Python");

  // 7. Inverse : la logique des pages scelle (comme l'appli), Python ouvre.
  const texte = JSON.stringify({ v: 1, reason: "spam", comment: "ça marche dans l'autre sens ✓", messages: [] });
  const js = await TM.sealEvidence(pub, new TextEncoder().encode(texte));
  assert.equal(js.length, 16384);
  writeFileSync(join(dir, "js.bin"), js); writeFileSync(join(dir, "js.txt"), texte);
  console.log("  " + execFileSync(PY, ["-I", join(ICI, "aide_python.py"), "ouvrir", dir], { encoding: "utf8" }).trim());
  ok("Python ouvre des preuves scellées par la logique des pages");
} finally {
  rmSync(dir, { recursive: true, force: true });
}
console.log(`OK : ${n} vérifications (outils de modération hors ligne)`);
