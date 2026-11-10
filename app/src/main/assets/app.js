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
poserFond();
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

function requete(lat, lon, r) {
  const a = `(around:${r},${lat},${lon})`;
  return `[out:json][timeout:25];
(
  nwr${a}["amenity"~"^(parcel_locker|post_office|parcel_pickup)$"];
  nwr${a}[~"^(post_office|parcel_pickup|parcel_mail_in)(:brand)?$"~"."];
  nwr${a}["brand"~"Mondial Relay|InPost|Vinted|Relais Colis|Pickup|Chronopost|UPS Access|DPD",i];
  nwr${a}["operator"~"Mondial Relay|InPost|Vinted|Relais Colis|Pickup|Chronopost|UPS|DPD",i];
  nwr${a}["name"~"Mondial Relay|Relais Colis|Relais Pickup|Point Relais|Relais Poste|Vinted Go|Locker|Consigne",i];
  nwr${a}["post_office"];
);
out center tags;`;
}

async function interroger(q) {
  let derniere;
  for (const url of SERVEURS) {
    const ctrl = new AbortController();
    const minuteur = setTimeout(() => ctrl.abort(), 30000);
    try {
      const rep = await fetch(url, {
        method: 'POST', signal: ctrl.signal,
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: 'data=' + encodeURIComponent(q)
      });
      clearTimeout(minuteur);
      if (!rep.ok) throw new Error('HTTP ' + rep.status);
      return await rep.json();
    } catch (e) { clearTimeout(minuteur); derniere = e; }
  }
  throw derniere;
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
    const data = await interroger(requete(centre.lat, centre.lng, prefs.rayon));
    const vus = new Set();
    points = [];
    for (const el of data.elements) {
      const lat = el.lat ?? el.center?.lat, lon = el.lon ?? el.center?.lon;
      if (lat == null) continue;
      const t = el.tags || {};
      if (t.amenity === 'post_box' || t.disused || t['disused:amenity']) continue;
      const cle = el.type + el.id;
      if (vus.has(cle)) continue;
      vus.add(cle);
      const cl = Transporteurs.classer(t);
      const sv = Transporteurs.services(t, cl.ids);
      const ty = Transporteurs.typeDe(t);
      points.push({
        services: sv, typeId: ty,
        id: cle, lat, lon, tags: t, ids: cl.ids, marques: cl.marques, alertes: cl.alertes,
        nom: nomDe(t, cl), adresse: adresseDe(t),
        horaires: Horaires.parse(t.opening_hours),
        type: TY.find(x => x.id === ty).nom
      });
    }
    if (!points.length && auto) {
      const plus = [2000, 5000, 10000, 20000].find(r => r > prefs.rayon);
      if (plus) {
        prefs.rayon = plus; sauver(); dessinerFiltres();
        statut(`Rien à proximité, élargissement à ${plus / 1000} km…`);
        return chercher(centre, true);
      }
    }
    afficher();
    $('#btnZone').hidden = true;
  } catch (e) {
    statut('⚠️ Serveur de cartes indisponible, réessaie dans un instant.');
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
    <p class="note" style="font-size:11px">Données OpenStreetMap — peuvent être incomplètes ou datées.</p>`;
  f.hidden = false;
  // Guidage vocal direct dans Google Maps (repli web géré côté Android)
  $('#fNavV').onclick = () => ouvrirLien(`google.navigation:q=${p.lat},${p.lon}&mode=d`);
  $('#fNavP').onclick = () => ouvrirLien(`google.navigation:q=${p.lat},${p.lon}&mode=w`);
  // geo: propose les applis installées (Waze lance directement le guidage)
  $('#fWaze').onclick = () => ouvrirLien(`geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}(${encodeURIComponent(p.nom)})`);
  $('#fGmaps').onclick = () => ouvrirLien(`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(p.nom + ' ' + (p.adresse || ''))}`);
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
    <h3>Compléter la recherche</h3>
    <p class="note">OpenStreetMap ne connaît pas tous les points relais. Ouvre la même zone dans Google Maps pour un transporteur :</p>
    ${liens.map((l, i) => `<button class="lien" data-i="${i}" style="--c:${l.t.couleur}">${esc(l.g)}</button>`).join('')}
    <p class="note" style="font-size:11px">Points Colis v0.7 — carte © OpenStreetMap</p>`;
  m.querySelectorAll('button.lien').forEach(b => {
    const l = liens[+b.dataset.i];
    b.onclick = () => ouvrirLien(`https://www.google.com/maps/search/${encodeURIComponent(l.g)}/@${c.lat.toFixed(5)},${c.lng.toFixed(5)},15z`);
  });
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
