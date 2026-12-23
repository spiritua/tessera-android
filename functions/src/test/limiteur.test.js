'use strict';
const { describe, it } = require('node:test');
const assert = require('node:assert/strict');
const { Limiteur, MAX_CIBLES } = require('../limiteur');

function horloge() { const h = { t: 1_000_000 }; h.maintenant = () => h.t; return h; }

describe('limiteur : au plus 1 réveil / 10 s / destinataire', () => {
  it('premier réveil accordé, les suivants regroupés pendant 10 s, puis de nouveau accordé', () => {
    const h = horloge();
    const l = new Limiteur({ maintenant: h.maintenant });
    assert.equal(l.autoriser('bob/1'), true);
    for (const dt of [1, 2000, 5000, 9999]) { h.t = 1_000_000 + dt; assert.equal(l.autoriser('bob/1'), false, `+${dt} ms`); }
    h.t = 1_000_000 + 10_000;
    assert.equal(l.autoriser('bob/1'), true);
  });

  it('rafale de 600 créations en 1 minute (1 toutes les 100 ms) : 6 réveils', () => {
    const h = horloge();
    const l = new Limiteur({ maintenant: h.maintenant });
    let n = 0;
    for (let i = 0; i < 600; i++) { if (l.autoriser('bob/1')) n++; h.t += 100; }
    assert.equal(n, 6);
  });

  it('destinataires et appareils indépendants', () => {
    const h = horloge();
    const l = new Limiteur({ maintenant: h.maintenant });
    for (const k of ['bob/1', 'bob/2', 'carol/1']) assert.equal(l.autoriser(k), true, k);
    assert.equal(l.autoriser('bob/1'), false);
  });

  it('mémoire bornée : jamais plus de MAX_CIBLES cibles retenues', () => {
    const h = horloge();
    const l = new Limiteur({ maintenant: h.maintenant });
    for (let i = 0; i < MAX_CIBLES + 500; i++) l.autoriser(`u${i}/1`);
    assert.ok(l.cibles.size <= MAX_CIBLES);
    h.t += 10_000;
    for (let i = 0; i < 10; i++) l.autoriser(`v${i}/1`);
    assert.ok(l.cibles.size <= MAX_CIBLES);
  });
});
