// Test de la sauvegarde de la clé par QR code (node tools/moderation/tests/test_qr.mjs).
// Chaîne : clé créée par la logique des pages → texte compacté → QR → décodage par zbar (comme un téléphone)
// → texte collé (morceaux dans le désordre) → clé rouverte avec la phrase → même clé publique ;
// puis la vraie page dans Chrome headless (Playwright) : capture d'écran du QR décodée depuis l'image.
// Outils de test seulement : pyzbar/libzbar + Pillow (Python) et Playwright ; les pages n'en dépendent pas.
import { readFileSync, writeFileSync, mkdtempSync, rmSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { createRequire } from "node:module";
import { tmpdir } from "node:os";
import { join, dirname } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import vm from "node:vm";
import assert from "node:assert/strict";

const ICI = dirname(fileURLToPath(import.meta.url));
const MOD = join(ICI, "..");
const PHRASE = "luciole verger cadran ficelle orage 17";
const PY = process.env.PYTHON || "python3";
let n = 0;
const ok = (msg) => { n++; console.log("  ✓ " + msg); };

function bloc(page, id) {
  const html = readFileSync(join(MOD, page), "utf8");
  const m = new RegExp(`<script id="${id}">\\n([\\s\\S]*?)<\\/script>`).exec(html);
  assert.ok(m, `bloc ${id} introuvable dans ${page}`);
  return m[1];
}
const qrCode = bloc("generer-cle.html", "luciole-qr");
assert.equal(qrCode, bloc("lire-signalement.html", "luciole-qr"), "les deux pages doivent embarquer le même qr.js");
assert.ok(qrCode.includes(readFileSync(join(MOD, "web", "qr.js"), "utf8")), "pages pas à jour : lancer web/construire.py");
const ctx = vm.createContext({ crypto: globalThis.crypto, TextEncoder, TextDecoder, btoa, atob, Uint8Array, BigInt, JSON, Date, Math, Number, String, Array, Error, RegExp, Object });
vm.runInContext(bloc("generer-cle.html", "tessera-crypto") + "\n" + qrCode + "\n;globalThis.TM = TM; globalThis.QR = QR;", ctx);
const { TM, QR } = ctx;

const dir = mkdtempSync(join(tmpdir(), "luciole-qr-"));
const py = (...args) => execFileSync(PY, ["-I", join(ICI, "decoder_qr.py"), ...args], { encoding: "utf8" }).trim();
const decoderMatrices = (textes, niveau = "M", vmax = QR.VERSION_MAX) => {
  const mats = textes.map((t) => QR.encoder(t, niveau, vmax).modules.map((r) => r.map(Number)));
  writeFileSync(join(dir, "m.json"), JSON.stringify(mats));
  return JSON.parse(py("matrices", join(dir, "m.json")));
};
const melanger = (a) => a.map((x, i) => [((i * 7919) % 13), x]).sort((p, q) => p[0] - q[0]).map((p) => p[1]);

try {
  // 1. Générateur QR seul : textes de longueurs et versions variées, niveaux M et Q.
  const essais = [["A", "M"], ["Luciole 🌟 é", "Q"], ["x".repeat(QR.capacite(9, "M")), "M"], ["0123456789".repeat(40), "Q"], ["{}".repeat(250), "M"]];
  for (const [t, niv] of essais) assert.deepEqual(decoderMatrices([t], niv, 40), [t], `QR ${niv} de ${t.length} caractères`);
  ok("générateur QR : mode octets UTF-8, niveaux M et Q, versions 1 à " + QR.encoder("{}".repeat(250), "M").version + " décodées par zbar");

  // 2. Clé créée comme dans la page (1 000 000 itérations) → texte compacté → QR.
  const { priv, pub } = await TM.generateKeyPair();
  const fichier = await TM.makeKeyFile(priv, PHRASE);
  writeFileSync(join(dir, "cle.json"), fichier);
  const compact = QR.compacter(fichier);
  assert.ok(/^[\x20-\x7e]+$/.test(compact), "texte compacté 100 % ASCII");
  assert.deepEqual(JSON.parse(compact), JSON.parse(fichier), "compactage sans perte");
  const parts = Array.from(QR.sauvegarde(fichier));
  assert.equal(parts.length, 1, "la clé tient dans un seul QR");
  const q = QR.encoder(parts[0], "M", QR.VERSION_MAX);
  ok(`clé compactée : ${fichier.length} → ${compact.length} octets, 1 QR version ${q.version} (${q.taille}×${q.taille}, niveau M)`);
  const [lu] = decoderMatrices(parts);
  assert.equal(lu, parts[0]);
  const relu = await TM.openKeyFile(QR.recoller("\n  " + lu + "\n"), PHRASE);
  assert.equal(TM.b64(relu.pub), TM.b64(pub));
  writeFileSync(join(dir, "colle.txt"), QR.recoller(lu));
  assert.equal(py("cle", join(dir, "colle.txt"), PHRASE), TM.b64(pub));
  ok("QR décodé → texte collé → clé rouverte avec la phrase (page ET tessera_cle.py) → même clé publique");

  // 3. Découpage en 2 ou 3 QR numérotés quand c'est trop long (forcé ici avec une version max basse).
  for (const vmax of [13, 10]) {
    const morceaux = Array.from(QR.sauvegarde(fichier, vmax));
    assert.ok(morceaux.length >= 2 && morceaux.length <= 3, `${morceaux.length} morceaux`);
    morceaux.forEach((m, i) => assert.ok(m.startsWith(`LUCIOLE-CLE ${i + 1}/${morceaux.length}\n`)));
    const decodes = decoderMatrices(morceaux, "M", vmax);
    assert.deepEqual(decodes, morceaux);
    const colle = melanger(decodes).join("\n\n") + "\n";
    const r = await TM.openKeyFile(QR.recoller(colle), PHRASE);
    assert.equal(TM.b64(r.pub), TM.b64(pub));
    assert.equal(QR.recoller(decodes.join("")), compact, "morceaux collés sans séparateur");
    assert.equal(QR.recoller(decodes.map((d) => d.replace("\n", "\r\n")).reverse().join("\r\n")), compact, "retours Windows");
    if (vmax === 10) {
      assert.throws(() => QR.recoller(decodes.slice(1).join("\n")), /il manque le\(s\) morceau\(x\) 1\//);
      assert.throws(() => QR.recoller("bonjour\n" + decodes.join("\n")), /texte inattendu/);
      assert.throws(() => QR.recoller(decodes.join("\n") + "\nLUCIOLE-CLE 1/2\nxyz"), /incohérents|deux fois/);
    }
    ok(`découpage en ${morceaux.length} QR « 1/${morceaux.length} … » (version ≤ ${vmax}) → recollés dans le désordre → même clé`);
  }
  await assert.rejects(TM.openKeyFile(QR.recoller(lu), PHRASE + "x"), /incorrecte/);
  assert.throws(() => QR.compacter("n'importe quoi"), /pas une clé/);
  ok("mauvaise phrase et texte qui n'est pas une clé refusés");

  // 4. La vraie page dans Chrome headless : création, capture d'écran, décodage depuis l'image.
  const require = createRequire(import.meta.url);
  let playwright;
  try { playwright = require("playwright"); } catch (e) { playwright = require(process.env.PLAYWRIGHT_MODULE || "playwright"); }
  const nav = await playwright.chromium.launch();
  try {
    const page = await (await nav.newContext({ acceptDownloads: true, viewport: { width: 1000, height: 1100 } })).newPage();
    const requetes = [];
    page.on("request", (r) => requetes.push(r.url()));
    const erreurs = [];
    page.on("pageerror", (e) => erreurs.push(e.message));
    await page.goto(pathToFileURL(join(MOD, "generer-cle.html")).href);
    assert.match(await page.title(), /^Luciole/);
    for (const c of await page.$$(".pre")) await c.check();
    await page.fill("#p1", PHRASE); await page.fill("#p2", PHRASE);
    const [telechargement] = await Promise.all([page.waitForEvent("download"), page.click("#generer")]);
    await page.waitForSelector("#sauvegarde:not(.cache) canvas", { timeout: 60000 });
    const nom = telechargement.suggestedFilename();
    const k = await page.textContent("#k");
    assert.equal(nom, `cle-moderation-luciole-${k}.json`);
    const fichierPage = readFileSync(await telechargement.path(), "utf8");
    const pubPage = (await page.textContent("#pub")).trim();
    await page.locator("#qrs").scrollIntoViewIfNeeded();
    await page.screenshot({ path: join(dir, "page.png") });
    const vus = JSON.parse(py("image", join(dir, "page.png")));
    assert.equal(vus.length, 1, "un QR visible sur la capture");
    assert.equal(vus[0], QR.compacter(fichierPage), "le QR de la capture contient le fichier téléchargé compacté");
    const rp = await TM.openKeyFile(QR.recoller(vus[0]), PHRASE);
    assert.equal(TM.b64(rp.pub), pubPage);
    ok(`page (Chromium ${nav.version()}) : ${nom} ; capture d'écran décodée → clé rouverte → clé publique affichée`);

    // « J'ai déjà un fichier de clé » : texte collé en 3 morceaux (dans le désordre) → vérifié → QR affiché.
    const trois = QR.sauvegarde(fichierPage, 10);
    await page.fill("#texteExist", melanger(trois).join("\n"));
    await page.fill("#pExist", PHRASE);
    await page.click("#verifExist");
    await page.waitForFunction(() => /OK|Erreur/.test(document.getElementById("etatExist").textContent), null, { timeout: 60000 });
    assert.match(await page.textContent("#etatExist"), new RegExp(`OK.*${k}`));
    await page.locator("#qrs").screenshot({ path: join(dir, "qrs.png") });
    assert.deepEqual(JSON.parse(py("image", join(dir, "qrs.png"))), [QR.compacter(fichierPage)]);
    // … et avec le fichier lui-même.
    await page.setInputFiles("#fExist", join(dir, "cle.json"));
    await page.fill("#pExist", PHRASE);
    await page.click("#verifExist");
    await page.waitForFunction((pk) => document.getElementById("etatExist").textContent.includes(pk), TM.b64(pub), { timeout: 60000 });
    ok("page : « J'ai déjà un fichier de clé » accepte le texte collé (3 morceaux) et le fichier, puis affiche le QR");

    // lire-signalement.html : clé collée en morceaux.
    await page.goto(pathToFileURL(join(MOD, "lire-signalement.html")).href);
    assert.match(await page.title(), /^Luciole/);
    await page.fill("#texteCle", melanger(QR.sauvegarde(fichierPage, 13)).join("\n"));
    await page.fill("#phrase", PHRASE);
    await page.click("#ouvrirCle");
    await page.waitForFunction(() => /ouverte|Erreur/.test(document.getElementById("etatCle").textContent), null, { timeout: 60000 });
    assert.equal(await page.textContent("#etatCle"), `Clé ouverte (repère ${k}).`);
    assert.equal(await page.inputValue("#texteCle"), "", "texte de la clé effacé après ouverture");
    ok("lire-signalement : clé collée en morceaux ouverte");

    assert.deepEqual(erreurs, []);
    const reseau = requetes.filter((u) => !/^(file|data|blob):/.test(u));
    assert.deepEqual(reseau, [], "aucune requête réseau");
    ok("aucune erreur JavaScript, aucune requête réseau");
  } finally {
    await nav.close();
  }
} finally {
  rmSync(dir, { recursive: true, force: true });
}
console.log(`OK : ${n} vérifications (sauvegarde de la clé par QR code)`);
