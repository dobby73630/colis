// Données TomTom (Search API + fond de carte) — compte gratuit, sans carte bancaire
(function (root) {
  const CLE_STOCK = 'pointscolis.tomtom';
  let conf = { cle: '', compteur: {} };
  try { Object.assign(conf, JSON.parse(localStorage.getItem(CLE_STOCK) || '{}')); } catch (e) {}
  const sauver = () => { try { localStorage.setItem(CLE_STOCK, JSON.stringify(conf)); } catch (e) {} };

  // ---------- Pont natif (ou fetch en secours, pour les tests sur PC) ----------
  const attente = {};
  let seq = 0;
  root.__reponseNative = (id, code, b64) => {
    const r = attente[id]; if (!r) return;
    delete attente[id];
    const txt = new TextDecoder().decode(Uint8Array.from(atob(b64), c => c.charCodeAt(0)));
    r({ code, txt });
  };
  function get(url) {
    if (root.Natif) {
      return new Promise(res => {
        const id = 'r' + (++seq);
        attente[id] = res;
        root.Natif.requete(id, 'GET', url, '{}', '');
      });
    }
    return fetch(url).then(async r => ({ code: r.status, txt: await r.text() })).catch(e => ({ code: 0, txt: String(e) }));
  }

  // ---------- Compteur mensuel (2 500 recherches gratuites / mois) ----------
  const mois = () => new Date().toISOString().slice(0, 7);
  function compter() { const m = mois(); conf.compteur = { [m]: (conf.compteur[m] || 0) + 1 }; sauver(); }
  const utilises = () => conf.compteur[mois()] || 0;

  // ---------- Recherches par transporteur ----------
  const REQUETES = {
    mondial: ['Mondial Relay', 'Vinted Go'],
    laposte: ['La Poste'],
    chrono: ['Relais Pickup'],
    relais: ['Relais Colis', 'UPS Access Point']
  };

  const CACHE = 'pointscolis.cacheTT.';
  const JOURS7 = 7 * 24 * 3600 * 1000;
  function cacheLire(k) {
    try { const v = JSON.parse(localStorage.getItem(CACHE + k)); if (v && Date.now() - v.t < JOURS7) return v.d; } catch (e) {}
    return null;
  }
  function viderCache() {
    try { Object.keys(localStorage).filter(x => x.startsWith(CACHE)).forEach(x => localStorage.removeItem(x)); } catch (e) {}
  }
  function cacheEcrire(k, d) {
    try { localStorage.setItem(CACHE + k, JSON.stringify({ t: Date.now(), d })); }
    catch (e) { viderCache(); }
  }

  async function texte(q, lat, lon, rayon) {
    const k = [q, lat.toFixed(2), lon.toFixed(2), rayon].join('|');
    const c = cacheLire(k);
    if (c) return c;
    const url = `https://api.tomtom.com/search/2/search/${encodeURIComponent(q)}.json?key=${encodeURIComponent(conf.cle)}`
      + `&lat=${lat.toFixed(5)}&lon=${lon.toFixed(5)}&radius=${rayon}&limit=100&countrySet=FR&language=fr-FR&idxSet=POI&openingHours=nextSevenDays`;
    const r = await get(url);
    compter();
    let data;
    try { data = JSON.parse(r.txt); } catch (e) { throw new Error('TomTom : réponse illisible (' + r.code + ')'); }
    if (r.code !== 200) throw new Error('TomTom ' + r.code + ' : ' + String((data.errorText || data.detailedError && data.detailedError.message) || r.txt).slice(0, 140));
    const res = data.results || [];
    cacheEcrire(k, res);
    return res;
  }

  // ---------- Horaires TomTom (7 prochains jours) → format interne (lundi = 0) ----------
  function horaires(oh) {
    if (!oh || !oh.timeRanges || !oh.timeRanges.length) return null;
    const week = [[], [], [], [], [], [], []];
    const absolu = t => {
      const d = new Date(t.date + 'T00:00:00');
      const j = (d.getDay() + 6) % 7;
      return { j, base: Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 60000, m: (t.hour || 0) * 60 + (t.minute || 0) };
    };
    for (const tr of oh.timeRanges) {
      if (!tr.startTime || !tr.endTime) continue;
      const a = absolu(tr.startTime), b = absolu(tr.endTime);
      let debut = a.m, fin = (b.base - a.base) + b.m;   // minutes depuis minuit du jour d'ouverture
      if (fin <= debut) fin += 1440;
      let j = a.j;
      while (debut < fin) {
        const f = Math.min(fin, 1440);
        week[j].push([debut, f]);
        debut = 0; fin -= 1440; j = (j + 1) % 7;
        if (fin <= 0) break;
      }
    }
    for (const j of week) j.sort((x, y) => x[0] - y[0]);
    return { week, partiel: false };
  }

  // ---------- Recherche complète ----------
  const PERTINENT = /relais|relay|pickup|vinted|colis|poste|chronopost|ups|dpd|inpost|locker|consigne|access point/i;
  async function chercher(lat, lon, rayon, actifs) {
    const parId = new Map();
    const erreurs = [];
    const taches = [];
    for (const [tr, qs] of Object.entries(REQUETES)) {
      if (!actifs.includes(tr)) continue;
      for (const q of qs) taches.push(texte(q, lat, lon, rayon).then(pl => ({ tr, pl })).catch(e => { erreurs.push(e.message); return null; }));
    }
    for (const r of await Promise.all(taches)) {
      if (!r) continue;
      for (const x of r.pl) {
        const poi = x.poi || {};
        const nom = poi.name || 'Point relais';
        const marques = (poi.brands || []).map(b => b.name);
        const cats = (poi.categories || []).join(' ') + ' ' + (poi.classifications || []).map(c => c.code).join(' ');
        if (/banque postale/i.test(nom)) continue;
        const posteCat = /post_office|post office|bureau de poste/i.test(cats);
        if (!PERTINENT.test(nom + ' ' + marques.join(' ')) && !posteCat) continue;
        const e = parId.get(x.id) || { x, nom, marques, posteCat, trs: new Set() };
        e.trs.add(r.tr);
        parId.set(x.id, e);
      }
    }
    if (!parId.size && erreurs.length) throw new Error(erreurs[0]);
    return { points: [...parId.values()], erreurs };
  }

  // ---------- Fond de carte TomTom ----------
  const urlTuiles = () => `https://api.tomtom.com/map/1/tile/basic/main/{z}/{x}/{y}.png?key=${encodeURIComponent(conf.cle)}&language=fr-FR`;

  async function tester(cle) {
    const r = await get(`https://api.tomtom.com/search/2/search/${encodeURIComponent('La Poste Chambéry')}.json?key=${encodeURIComponent(cle)}&limit=1&countrySet=FR`);
    if (r.code === 200) return 'ok';
    if (r.code === 403 || r.code === 401) return 'clé refusée par TomTom (vérifie le copier-coller)';
    return 'erreur ' + r.code + ' ' + String(r.txt).slice(0, 80);
  }

  root.TomTom = {
    get cle() { return conf.cle; },
    definirCle(c) { conf.cle = (c || '').trim(); sauver(); viderCache(); },
    utilises, chercher, horaires, urlTuiles, tester, viderCache
  };
})(window);
