'use strict';
const T = Transporteurs.TRANSPORTEURS;
const TY = Transporteurs.TYPES;
const $ = s => document.querySelector(s);

// ---------- Préférences ----------
const PREF_CLE = 'pointscolis.prefs';
let prefs = { actifs: ['mondial', 'laposte', 'chrono', 'relais'], types: ['commerce', 'consigne', 'poste'], mode: 'tous', ouvertsSeuls: false, rayon: 2000 };
try { Object.assign(prefs, JSON.parse(localStorage.getItem(PREF_CLE) || '{}')); } catch (e) {}
const sauver = () => { try { localStorage.setItem(PREF_CLE, JSON.stringify(prefs)); } catch (e) {} };

// ---------- Carte ----------
const carte = L.map('carte', { zoomControl: false }).setView([46.6, 2.4], 6);
const FONDS = [
  { url: 'https://{s}.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png', opt: { subdomains: 'abc', maxZoom: 19, attribution: '© OpenStreetMap France' } },
  { url: 'https://tile.openstreetmap.org/{z}/{x}/{y}.png', opt: { maxZoom: 19, attribution: '© OpenStreetMap' } }
];
let fondIdx = 0, fond = null, erreursFond = 0;
function poserFond() {
  if (fond) fond.remove();
  erreursFond = 0;
  fond = L.tileLayer(FONDS[fondIdx].url, FONDS[fondIdx].opt).addTo(carte);
  fond.on('tileerror', () => {
    if (++erreursFond >= 4 && fondIdx < FONDS.length - 1) { fondIdx++; poserFond(); }
  });
}
function fondTomTom() {
  if (!TomTom.cle) return false;
  if (fond) fond.remove();
  erreursFond = 0;
  fond = L.tileLayer(TomTom.urlTuiles(), { maxZoom: 20, attribution: '© TomTom' }).addTo(carte);
  fond.on('tileerror', () => { if (++erreursFond >= 6) { fondIdx = 0; poserFond(); } });
  return true;
}
if (!fondTomTom()) poserFond();
const calque = L.layerGroup().addTo(carte);
let marqueurMoi = null, cercle = null;
let points = [];          // points chargés
let centreRecherche = null;
let maPosition = null;

// ---------- Filtres ----------
function dessinerFiltres() {
  document.querySelectorAll('#mode button').forEach(b => {
    b.classList.toggle('on', b.dataset.m === prefs.mode);
    b.onclick = () => { prefs.mode = b.dataset.m; sauver(); dessinerFiltres(); afficher(); };
  });
  const f = $('#filtres');
  f.innerHTML = '';
  const sep = () => { const d = document.createElement('span'); d.className = 'sep'; f.appendChild(d); };
  for (const t of T) {
    const b = document.createElement('button');
    b.className = 'puce' + (prefs.actifs.includes(t.id) ? ' on' : '');
    b.style.setProperty('--c', t.couleur);
    b.textContent = t.label;
    b.onclick = () => {
      prefs.actifs = prefs.actifs.includes(t.id) ? prefs.actifs.filter(x => x !== t.id) : [...prefs.actifs, t.id];
      sauver(); dessinerFiltres(); afficher();
    };
    f.appendChild(b);
  }
  sep();
  for (const ty of TY) {
    const b = document.createElement('button');
    b.className = 'puce' + (prefs.types.includes(ty.id) ? ' on' : '');
    b.style.setProperty('--c', '#4B5563');
    b.textContent = ty.label;
    b.onclick = () => {
      prefs.types = prefs.types.includes(ty.id) ? prefs.types.filter(x => x !== ty.id) : [...prefs.types, ty.id];
      sauver(); dessinerFiltres(); afficher();
    };
    f.appendChild(b);
  }
  sep();
  const o = document.createElement('button');
  o.className = 'puce' + (prefs.ouvertsSeuls ? ' on' : '');
  o.style.setProperty('--c', '#16A34A');
  o.textContent = '🟢 Ouverts maintenant';
  o.onclick = () => { prefs.ouvertsSeuls = !prefs.ouvertsSeuls; sauver(); dessinerFiltres(); afficher(); };
  f.appendChild(o);

  const r = document.createElement('button');
  r.className = 'puce rayon';
  r.textContent = '⭕ ' + (prefs.rayon / 1000) + ' km';
  r.onclick = () => {
    const choix = [1000, 2000, 5000, 10000, 20000];
    prefs.rayon = choix[(choix.indexOf(prefs.rayon) + 1) % choix.length];
    sauver(); dessinerFiltres();
    if (centreRecherche) chercher(centreRecherche, false);
  };
  f.appendChild(r);
}

// ---------- Données OpenStreetMap (Overpass) ----------
const SERVEURS = [
  'https://overpass-api.de/api/interpreter',
  'https://overpass.private.coffee/api/interpreter',
  'https://maps.mail.ru/osm/tools/overpass/api/interpreter'
];

// Une seule requête large (20 km), filtrée ensuite sur le téléphone : changer de rayon est instantané
const RAYON_MAX = 20000;
function bbox(lat, lon, r) {
  const dLat = r / 111320, dLon = r / (111320 * Math.cos(lat * Math.PI / 180));
  return [lat - dLat, lon - dLon, lat + dLat, lon + dLon].map(x => x.toFixed(5)).join(',');
}
function requete(lat, lon) {
  return `[out:json][timeout:90][bbox:${bbox(lat, lon, RAYON_MAX)}];
(
  nwr["amenity"="post_office"];
  nwr["amenity"="parcel_locker"];
  nwr["post_office"];
  nwr["parcel_pickup"];
  nwr["parcel_mail_in"];
  nwr["brand"~"Mondial Relay|InPost|Vinted|Relais Colis|Pickup|Chronopost|UPS|DPD|Colissimo"];
  nwr["shop"]["name"~"Relais|Relay|Pickup|Vinted|Colis|Poste"];
  nwr["amenity"]["name"~"Relais Colis|Relais Pickup|Mondial Relay|Relais Poste|Vinted"];
);
out center tags;`;
}

let diag = { serveur: '-', brut: 0, pro: 0, gardes: 0, erreur: '', heure: '' };

async function interroger(q) {
  const erreurs = [];
  for (const url of SERVEURS) {
    const ctrl = new AbortController();
    const minuteur = setTimeout(() => ctrl.abort(), 60000);
    const hote = new URL(url).hostname;
    try {
      const rep = await fetch(url, {
        method: 'POST', signal: ctrl.signal,
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: 'data=' + encodeURIComponent(q)
      });
      clearTimeout(minuteur);
      if (!rep.ok) throw new Error('HTTP ' + rep.status);
      const data = await rep.json();
      // Overpass peut répondre « OK » avec une erreur cachée (délai dépassé, mémoire…)
      if (data.remark && /error|timed out|out of memory/i.test(data.remark)) throw new Error(data.remark.slice(0, 80));
      diag.serveur = hote;
      return data;
    } catch (e) {
      clearTimeout(minuteur);
      erreurs.push(hote + ' : ' + (e.name === 'AbortError' ? 'délai dépassé' : e.message));
    }
  }
  throw new Error(erreurs.join(' | '));
}

// Garde seulement les vrais points colis (évite « Rue de la Poste », « Le Relais du lac »…)
function pertinent(t) {
  if (t.highway || t.building && !t.shop && !t.amenity) return false;
  if (t.amenity === 'post_box' || t.disused || t['disused:amenity']) return false;
  if (t.amenity === 'post_office' || t.amenity === 'parcel_locker') return true;
  if (t.post_office || t.parcel_pickup || t.parcel_mail_in || t['post_office:brand'] || t['parcel_pickup:brand'] || t['parcel_mail_in:brand']) return true;
  const ids = Transporteurs.classer(t).ids;
  return !ids.includes('autre') && /relais|relay|pickup|vinted|colis|inpost|chronopost|ups|dpd|poste/i.test([t.name, t.brand, t.operator].join(' '));
}

let zone = { centre: null, cle: '', points: [] };

function pointOSM(el) {
  const lat = el.lat ?? el.center?.lat, lon = el.lon ?? el.center?.lon;
  if (lat == null) return null;
  const t = el.tags || {};
  if (!pertinent(t)) return null;
  const cl = Transporteurs.classer(t);
  const ty = Transporteurs.typeDe(t);
  return {
    source: 'osm', id: el.type + el.id, lat, lon, tags: t, ids: cl.ids, marques: cl.marques, alertes: cl.alertes,
    services: Transporteurs.services(t, cl.ids), typeId: ty, type: TY.find(x => x.id === ty).nom,
    nom: nomDe(t, cl), adresse: adresseDe(t), horaires: Horaires.parse(t.opening_hours)
  };
}

const MARQUE = { mondial: 'Mondial Relay', laposte: 'La Poste', chrono: 'Pickup', relais: 'Relais Colis' };
function pointTT(e) {
  const x = e.x, nom = e.nom;
  const consigne = /locker|consigne|vinted go|pickup station|casier/i.test(nom);
  const poste = !consigne && e.posteCat && !/relais|pickup|mondial|colis/i.test(nom);
  const t = { name: nom, 'post_office:brand': [...e.trs].map(k => MARQUE[k]).concat(e.marques).join(';') };
  if (consigne) t.amenity = 'parcel_locker';
  else if (poste) t.amenity = 'post_office';
  else t.post_office = 'post_partner';
  const cl = Transporteurs.classer(t);
  const ids = [...new Set([...e.trs, ...cl.ids.filter(k => k !== 'autre')])];
  const ty = Transporteurs.typeDe(t);
  return {
    source: 'tomtom', id: 't' + x.id, lat: x.position.lat, lon: x.position.lon, tags: t, ids,
    marques: cl.marques, alertes: cl.alertes, services: Transporteurs.services(t, ids), typeId: ty, type: TY.find(k => k.id === ty).nom,
    nom, adresse: (x.address && x.address.freeformAddress) || '', horaires: TomTom.horaires(x.poi && x.poi.openingHours)
  };
}

async function chargerZone(centre) {
  const res = [];
  const erreurs = [];
  const tG = TomTom.cle
    ? TomTom.chercher(centre.lat, centre.lng, RAYON_MAX, ['mondial', 'laposte', 'chrono', 'relais'])
        .then(r => { diag.pro = r.points.length; if (r.erreurs.length) erreurs.push(r.erreurs[0]); return r.points.map(pointTT); })
        .catch(e => { erreurs.push(e.message); diag.pro = 0; return []; })
    : Promise.resolve([]);
  const tO = interroger(requete(centre.lat, centre.lng))
    .then(d => { diag.brut = (d.elements || []).length; return (d.elements || []).map(pointOSM).filter(Boolean); })
    .catch(e => { erreurs.push(e.message); return []; });
  const [g, o] = await Promise.all([tG, tO]);
  res.push(...g);
  // OpenStreetMap en complément : on garde ce que TomTom n'a pas déjà (à plus de 60 m)
  for (const p of o) {
    const doublon = g.some(q => L.latLng(q.lat, q.lon).distanceTo([p.lat, p.lon]) < 60);
    if (!doublon) res.push(p);
  }
  diag.erreur = erreurs.join(' | ');
  if (!res.length && erreurs.length) throw new Error(diag.erreur);
  return res;
}

function adresseDe(t) {
  const rue = [t['addr:housenumber'], t['addr:street']].filter(Boolean).join(' ');
  const ville = [t['addr:postcode'], t['addr:city']].filter(Boolean).join(' ');
  return [rue, ville].filter(Boolean).join(', ');
}

function nomDe(t, cl) {
  if (t.name) return t.name;
  if (t.amenity === 'parcel_locker') return 'Consigne ' + (cl.marques[0] || 'à colis');
  if (t.amenity === 'post_office') return 'La Poste';
  return cl.marques[0] || 'Point relais';
}

let marqueurLieu = null, nomSecteur = '';
function allerA(lat, lon, nom) {
  const c = L.latLng(lat, lon);
  if (marqueurLieu) marqueurLieu.remove();
  marqueurLieu = L.marker(c, { icon: L.divIcon({ className: '', html: '<div class="lieu">📌</div>', iconSize: [28, 28], iconAnchor: [14, 26] }), zIndexOffset: 900, interactive: false }).addTo(carte);
  nomSecteur = nom;
  $('#adresse').value = nom;
  chercher(c);
}

let derniereRecherche = 0;
async function chercher(centre, auto = true) {
  centreRecherche = centre;
  derniereRecherche = Date.now();
  $('#btnZone').hidden = true;
  fermerFiche();
  statut('Recherche des points relais…');
  if (cercle) cercle.remove();
  cercle = L.circle(centre, { radius: prefs.rayon, color: '#2563EB', weight: 1, fillOpacity: 0.04, interactive: false }).addTo(carte);
  carte.fitBounds(cercle.getBounds(), { padding: [10, 10], animate: false });
  try {
    // Nouvelle recherche seulement si on a bougé de plus de 3 km (ou changé de source)
    const cleSrc = TomTom.cle ? 't' : 'o';
    if (!zone.centre || zone.cle !== cleSrc || zone.centre.distanceTo(centre) > 3000) {
      zone = { centre, cle: cleSrc, points: await chargerZone(centre) };
    }
    points = zone.points.filter(p => centre.distanceTo(L.latLng(p.lat, p.lon)) <= prefs.rayon);
    diag.gardes = points.length; diag.heure = new Date().toLocaleTimeString('fr-FR');
    if (!points.length && auto) {
      const plus = [2000, 5000, 10000, 20000].find(r => r > prefs.rayon);
      if (plus) {
        prefs.rayon = plus; sauver(); dessinerFiltres();
        return chercher(centre, true);
      }
    }
    afficher();
    $('#btnZone').hidden = true;
  } catch (e) {
    diag.erreur = e.message; diag.heure = new Date().toLocaleTimeString('fr-FR');
    statut('⚠️ Serveurs de points relais injoignables. Réessaie avec 🔄 ou 📍 (détail dans ⋮).');
  }
}

// ---------- Affichage ----------
function couleurEtat(e) {
  if (e.ouvert === null) return 'var(--inconnu)';
  if (!e.ouvert) return 'var(--ferme)';
  return e.fermeBientot ? 'var(--bientot)' : 'var(--ouvert)';
}

function afficher() {
  calque.clearLayers();
  const now = new Date();
  let n = 0, ouverts = 0;
  for (const p of points) {
    if (!p.ids.some(id => prefs.actifs.includes(id))) continue;
    if (!prefs.types.includes(p.typeId)) continue;
    const sv = prefs.mode === 'tous' ? null : p.services[prefs.mode];
    if (sv === 'non') continue;
    const pale = sv === '?';           // possible mais non confirmé : affiché en pâle
    p.etat = Horaires.etat(p.horaires, now);
    if (prefs.ouvertsSeuls && !p.etat.ouvert) continue;
    n++; if (p.etat.ouvert) ouverts++;
    const t = T.find(x => x.id === p.ids.find(id => prefs.actifs.includes(id)));
    const icone = L.divIcon({
      className: '', iconSize: [30, 30], iconAnchor: [15, 15],
      html: `<div class="pin${pale ? ' pale' : ''}" style="--c:${t.couleur};--s:${couleurEtat(p.etat)}">${p.tags.amenity === 'parcel_locker' ? '▦' : t.court}</div>`
    });
    L.marker([p.lat, p.lon], { icon: icone, zIndexOffset: pale ? -500 : 0 }).on('click', () => ouvrirFiche(p)).addTo(calque);
  }
  const quoi = prefs.mode === 'depot' ? ' pour déposer' : prefs.mode === 'retrait' ? ' pour retirer' : '';
  if (!points.length) statut('Aucun point trouvé dans ce rayon. Agrandis le rayon (⭕) ou complète via ⋮.');
  else statut(`${nomSecteur ? '📌 ' + nomSecteur + ' · ' : ''}${n} point${n > 1 ? 's' : ''}${quoi} · ${ouverts} ouvert${ouverts > 1 ? 's' : ''} maintenant${prefs.mode !== 'tous' ? ' · pâle = à vérifier' : ''}`);
}

function statut(txt) { $('#statut').textContent = txt; }

function distance(a, b) {
  const R = 6371000, r = Math.PI / 180;
  const d = Math.sin((b.lat - a.lat) * r / 2) ** 2 + Math.cos(a.lat * r) * Math.cos(b.lat * r) * Math.sin((b.lon - a.lon) * r / 2) ** 2;
  const m = 2 * R * Math.asin(Math.sqrt(d));
  return m < 1000 ? Math.round(m / 10) * 10 + ' m' : (m / 1000).toFixed(1).replace('.', ',') + ' km';
}

const esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));

function ouvrirFiche(p) {
  $('#menu').hidden = true;
  const e = Horaires.etat(p.horaires, new Date());
  const auj = (new Date().getDay() + 6) % 7;
  const badges = p.ids.map(id => T.find(t => t.id === id)).map(t => `<span class="badge" style="--c:${t.couleur}">${esc(t.label)}</span>`).join('');
  const lignes = Horaires.semaine(p.horaires).map((j, d) => `<tr class="${d === auj ? 'auj' : ''}"><td>${j.nom}</td><td>${j.plages}</td></tr>`).join('');
  const dist = maPosition ? ` · à ${distance(maPosition, p)} de toi` : '';
  const f = $('#fiche');
  f.innerHTML = `
    <button class="fermer" onclick="fermerFiche()">✕</button>
    <h2>${esc(p.nom)}</h2>
    <div class="badges">${badges}</div>
    <div class="note">${p.type}${dist}${p.marques.length ? ' · ' + esc(p.marques.join(', ')) : ''}</div>
    <div class="etat" style="color:${couleurEtat(e)}">● ${e.texte}</div>
    ${p.adresse ? `<div class="adresse">📍 ${esc(p.adresse)}</div>` : ''}
    <div class="note">📤 Dépôt : <b>${libSv(p.services.depot)}</b> · 📥 Retrait : <b>${libSv(p.services.retrait)}</b></div>
    ${p.alertes.map(a => `<p class="alerte">⚠️ ${esc(a)}</p>`).join('')}
    ${p.horaires ? `<table>${lignes}</table>` : '<p class="note">Horaires non renseignés pour ce point. Vérifie sur Google Maps ou sur le site du transporteur.</p>'}
    ${p.horaires && p.horaires.partiel ? '<p class="note">⚠️ Horaires particuliers (saisonniers, jours fériés…) non pris en compte.</p>' : ''}
    <div class="actions">
      <button class="principal" id="fNavV">🚗 Y aller</button>
      <button class="principal" id="fNavP">🚶 À pied</button>
      <button id="fWaze">Waze / autre appli</button>
      <button id="fGmaps">Fiche Google Maps</button>
    </div>
    <p class="note" style="font-size:11px">${p.source === 'tomtom' ? 'Données TomTom' : 'Données OpenStreetMap'} — peuvent être incomplètes ou datées.</p>`;
  f.hidden = false;
  // Guidage vocal direct dans Google Maps (repli web géré côté Android)
  $('#fNavV').onclick = () => ouvrirLien(`google.navigation:q=${p.lat},${p.lon}&mode=d`);
  $('#fNavP').onclick = () => ouvrirLien(`google.navigation:q=${p.lat},${p.lon}&mode=w`);
  // geo: propose les applis installées (Waze lance directement le guidage)
  $('#fWaze').onclick = () => ouvrirLien(`geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}(${encodeURIComponent(p.nom)})`);
  $('#fGmaps').onclick = () => ouvrirLien(p.gmaps || `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(p.nom + ' ' + (p.adresse || ''))}`);
}

const libSv = v => ({ oui: 'oui', probable: 'oui en principe', '?': 'à vérifier', non: 'non' }[v]);

function fermerFiche() { $('#fiche').hidden = true; }
function ouvrirLien(url) { window.location.href = url; }

// Bouton retour Android
window.handleBack = function () {
  if (!$('#fiche').hidden) { fermerFiche(); return true; }
  if (!$('#menu').hidden) { $('#menu').hidden = true; return true; }
  if (!$('#suggestions').hidden) { $('#suggestions').hidden = true; return true; }
  return false;
};

// ---------- Menu « compléter » ----------
$('#btnMenu').onclick = () => {
  fermerFiche();
  const c = carte.getCenter();
  const m = $('#menu');
  const liens = T.filter(t => t.gmaps.length).flatMap(t => t.gmaps.map(g => ({ t, g })));
  m.innerHTML = `<button class="fermer" onclick="document.querySelector('#menu').hidden=true">✕</button>
    <h3>Données TomTom</h3>
    ${TomTom.cle
      ? `<p class="note">✅ Clé enregistrée · ${TomTom.utilises()} recherche${TomTom.utilises() > 1 ? 's' : ''} ce mois-ci (2 500 gratuites par mois).</p>
         <div class="actions"><button id="gChanger">Changer la clé</button><button id="gRafraichir">Rafraîchir la zone</button></div>`
      : `<p class="note">Sans clé, seuls les points connus d'OpenStreetMap s'affichent (souvent incomplet). Colle ta clé TomTom gratuite ici :</p>`}
    <div id="gSaisie" ${TomTom.cle ? 'hidden' : ''}>
      <input id="gCle" class="champ" placeholder="Clé TomTom" autocomplete="off" spellcheck="false">
      <div class="actions"><button class="principal" id="gValider">Tester et enregistrer</button></div>
      <p class="note" id="gMsg"></p>
    </div>
    <h3 style="margin-top:14px">Compléter la recherche</h3>
    <p class="note">Chercher dans cette zone sur DuckDuckGo Maps ou chez La Poste :</p>
    ${liens.map((l, i) => `<button class="lien" data-i="${i}" style="--c:${l.t.couleur}">${esc(l.g)}</button>`).join('')}
    <button class="lien" id="lienLaPoste" style="--c:#E8B400">Localiser La Poste (bureaux, relais, Pickup)</button>
    <h3 style="margin-top:14px">Diagnostic</h3>
    <p class="note" style="font-size:12px">Dernière recherche : ${esc(diag.heure || '—')} · serveur ${esc(diag.serveur)}<br>
    TomTom : ${TomTom.cle ? diag.pro + ' points' : 'pas de clé'} · OpenStreetMap : ${diag.brut} éléments · retenus : ${diag.gardes}${diag.erreur ? '<br>Erreur : ' + esc(diag.erreur) : ''}</p>
    <p class="note" style="font-size:11px">Points Colis v0.10</p>`;
  m.querySelectorAll('button.lien').forEach(b => {
    const l = liens[+b.dataset.i];
    b.onclick = async () => {
      const ville = nomSecteur || await villeDe(c.lat, c.lng);
      ouvrirLien(`https://duckduckgo.com/?q=${encodeURIComponent(l.g + (ville ? ' ' + ville : ''))}&ia=maps&iaxm=maps`);
    };
  });
  $('#lienLaPoste').onclick = () => ouvrirLien('https://localiser.laposte.fr/liste');
  const gc = $('#gChanger'); if (gc) gc.onclick = () => { $('#gSaisie').hidden = false; };
  const gr = $('#gRafraichir'); if (gr) gr.onclick = () => { TomTom.viderCache(); zone.centre = null; m.hidden = true; if (centreRecherche) chercher(centreRecherche, false); };
  $('#gValider').onclick = async () => {
    const cle = $('#gCle').value.trim();
    if (!cle) { $('#gMsg').textContent = 'Colle d\'abord la clé.'; return; }
    $('#gMsg').textContent = 'Test en cours…';
    const r = await TomTom.tester(cle);
    if (r !== 'ok') { $('#gMsg').textContent = '❌ ' + r; return; }
    TomTom.definirCle(cle);
    $('#gMsg').textContent = '✅ Clé valide, enregistrée.';
    zone.centre = null;
    fondTomTom();
    m.hidden = true;
    if (centreRecherche) chercher(centreRecherche, true); else localiser();
  };
  m.hidden = false;
};

// ---------- GPS ----------
function localiser() {
  if (!navigator.geolocation) { statut('GPS indisponible : cherche une adresse.'); return; }
  statut('Recherche de ta position…');
  navigator.geolocation.getCurrentPosition(pos => {
    const c = L.latLng(pos.coords.latitude, pos.coords.longitude);
    maPosition = { lat: c.lat, lon: c.lng };
    nomSecteur = '';
    if (marqueurLieu) { marqueurLieu.remove(); marqueurLieu = null; }
    $('#adresse').value = '';
    if (marqueurMoi) marqueurMoi.remove();
    marqueurMoi = L.marker(c, { icon: L.divIcon({ className: '', html: '<div class="moi"></div>', iconSize: [18, 18], iconAnchor: [9, 9] }), zIndexOffset: 1000, interactive: false }).addTo(carte);
    chercher(c);
  }, () => statut('Position introuvable (GPS coupé ?). Cherche une adresse ou réessaie 📍.'),
  { enableHighAccuracy: true, timeout: 15000, maximumAge: 60000 });
}
$('#btnGps').onclick = localiser;

// ---------- Recherche d'adresse (Nominatim) ----------
async function villeDe(lat, lon) {
  try {
    const r = await fetch(`https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=10&accept-language=fr&lat=${lat}&lon=${lon}`);
    const a = (await r.json()).address || {};
    return a.city || a.town || a.village || a.municipality || '';
  } catch (e) { return ''; }
}
function nomCourt(r) {
  const a = r.address || {};
  const ville = a.city || a.town || a.village || a.municipality || '';
  const rue = [a.house_number, a.road].filter(Boolean).join(' ');
  return [rue, ville].filter(Boolean).join(', ') || r.display_name.split(',').slice(0, 2).join(',');
}
$('#recherche').onsubmit = async ev => {
  ev.preventDefault();
  const q = $('#adresse').value.trim();
  if (!q) return;
  $('#adresse').blur();
  statut('Recherche de l\'adresse…');
  try {
    const rep = await fetch('https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&countrycodes=fr&limit=5&accept-language=fr&q=' + encodeURIComponent(q));
    const res = await rep.json();
    if (!res.length) { statut('Adresse introuvable.'); return; }
    if (res.length === 1) { allerA(+res[0].lat, +res[0].lon, nomCourt(res[0])); return; }
    const ul = $('#suggestions');
    ul.innerHTML = '';
    for (const r of res) {
      const li = document.createElement('li');
      li.textContent = r.display_name;
      li.onclick = () => { ul.hidden = true; allerA(+r.lat, +r.lon, nomCourt(r)); };
      ul.appendChild(li);
    }
    ul.hidden = false;
    statut('Choisis le bon résultat.');
  } catch (e) { statut('⚠️ Recherche d\'adresse impossible (connexion ?).'); }
};

// ---------- Divers ----------
carte.on('click', () => { fermerFiche(); $('#menu').hidden = true; $('#suggestions').hidden = true; });
carte.on('moveend', () => {
  if (!centreRecherche) return;
  if (Date.now() - derniereRecherche < 1500) return;
  $('#btnZone').hidden = carte.getCenter().distanceTo(centreRecherche) < prefs.rayon * 0.6;
});
$('#btnZone').onclick = () => {
  nomSecteur = '';
  if (marqueurLieu) { marqueurLieu.remove(); marqueurLieu = null; }
  chercher(carte.getCenter());
};
setInterval(() => { if (points.length) afficher(); }, 60000);   // couleurs à jour chaque minute

dessinerFiltres();
localiser();
