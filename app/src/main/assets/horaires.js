// Lecture des horaires au format OpenStreetMap (opening_hours)
// ex. "Mo-Fr 09:00-12:00,14:00-19:00; Sa 09:00-12:00; Su off"
(function (root) {
  const JOURS = ['Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa', 'Su'];
  const NOMS = ['Lundi', 'Mardi', 'Mercredi', 'Jeudi', 'Vendredi', 'Samedi', 'Dimanche'];
  const COURTS = ['lun.', 'mar.', 'mer.', 'jeu.', 'ven.', 'sam.', 'dim.'];
  const MOIS = /\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\b|\bweek\b|\b(19|20)\d\d\b|easter|sunrise|sunset|dawn|dusk/i;
  const SEL_ITEM = '(?:Mo|Tu|We|Th|Fr|Sa|Su|PH|SH)(?:\\s*-\\s*(?:Mo|Tu|We|Th|Fr|Sa|Su))?(?:\\[[^\\]]*\\])?';
  const SEL = new RegExp('^(' + SEL_ITEM + '(?:\\s*,\\s*' + SEL_ITEM + ')*)(?:\\s*:)?\\s*(.*)$');

  function parse(str) {
    if (!str || typeof str !== 'string') return null;
    let s = str.trim().replace(/\s+/g, ' ');
    const week = [[], [], [], [], [], [], []];
    let partiel = false, connu = false;
    if (/^24\/7$/.test(s)) {
      return { week: week.map(() => [[0, 1440]]), partiel: false };
    }
    s = s.replace(/"[^"]*"/g, '')              // commentaires
         .replace(/\|\|/g, ';')                // règles de repli
         .replace(/(\d|off|closed)\s*,\s*(?=(Mo|Tu|We|Th|Fr|Sa|Su|PH)\b)/g, '$1;'); // règles additionnelles

    for (let regle of s.split(';')) {
      regle = regle.trim();
      if (!regle) continue;
      if (MOIS.test(regle)) { partiel = true; continue; }
      if (/^24\/7\b/.test(regle)) { for (let d = 0; d < 7; d++) week[d] = [[0, 1440]]; connu = true; continue; }

      let jours = null, reste = regle;
      const m = regle.match(SEL);
      if (m) {
        reste = m[2].trim();
        jours = new Set();
        let seulementFeries = true;
        for (const item of m[1].split(',')) {
          const it = item.trim();
          if (/^(PH|SH)$/.test(it)) continue;
          if (/\[/.test(it)) { partiel = true; seulementFeries = false; continue; }
          seulementFeries = false;
          const r = it.split('-').map(x => JOURS.indexOf(x.trim()));
          if (r.length === 1) jours.add(r[0]);
          else { let d = r[0]; for (let k = 0; k < 7; k++) { jours.add(d); if (d === r[1]) break; d = (d + 1) % 7; } }
        }
        if (seulementFeries) continue;   // ex. "PH off" : jours fériés non gérés
      } else {
        jours = new Set([0, 1, 2, 3, 4, 5, 6]);
      }

      let plages;
      if (reste === '' || /^open$/i.test(reste)) plages = [[0, 1440]];
      else if (/^(off|closed)$/i.test(reste)) plages = [];
      else {
        plages = [];
        let ok = true;
        for (const p of reste.replace(/\s*(open)\s*$/i, '').split(',')) {
          const t = p.trim().match(/^(\d{1,2}):(\d{2})\s*-\s*(\d{1,2}):(\d{2})\+?$/);
          if (!t) { ok = false; break; }
          const a = +t[1] * 60 + +t[2];
          let b = +t[3] * 60 + +t[4];
          if (b <= a) b += 1440;          // passe minuit
          plages.push([a, b]);
        }
        if (!ok) { partiel = true; continue; }
        plages.sort((x, y) => x[0] - y[0]);
      }
      for (const d of jours) week[d] = plages;
      connu = true;
    }
    return connu ? { week, partiel } : null;
  }

  const hhmm = m => { m = ((m % 1440) + 1440) % 1440; return String(Math.floor(m / 60)).padStart(2, '0') + ':' + String(m % 60).padStart(2, '0'); };

  // État à un instant donné : { ouvert, fermeBientot, texte }
  function etat(oh, date) {
    if (!oh) return { ouvert: null, texte: 'Horaires inconnus' };
    const j = (date.getDay() + 6) % 7;
    const min = date.getHours() * 60 + date.getMinutes();
    const veille = (j + 6) % 7;

    let finOuverture = null;
    for (const [a, b] of oh.week[j]) if (min >= a && min < b) finOuverture = b - min;
    for (const [a, b] of oh.week[veille]) if (b > 1440 && min < b - 1440) finOuverture = b - 1440 - min;

    if (finOuverture !== null) {
      // enchaîne les plages contiguës (ex. 24/7)
      let fin = min + finOuverture, garde = 0;
      while (garde++ < 14) {
        const jj = Math.floor(fin / 1440), r = fin % 1440, d = (j + jj) % 7;
        const suite = oh.week[d].find(([a]) => a === r);
        if (!suite || (jj === 0 && fin >= 1440)) break;
        fin = jj * 1440 + suite[1];
      }
      const reste = fin - min;
      if (reste >= 7 * 1440) return { ouvert: true, fermeBientot: false, texte: 'Ouvert 24 h/24' };
      const jourFin = Math.floor(fin / 1440);
      const quand = jourFin === 0 ? '' : (jourFin === 1 ? 'demain ' : COURTS[(j + jourFin) % 7] + ' ');
      return { ouvert: true, fermeBientot: reste <= 30, texte: 'Ouvert · ferme ' + quand + 'à ' + hhmm(fin) };
    }

    for (let k = 0; k <= 7; k++) {
      const d = (j + k) % 7;
      for (const [a] of oh.week[d]) {
        if (k === 0 && a <= min) continue;
        const quand = k === 0 ? "aujourd'hui" : (k === 1 ? 'demain' : COURTS[d]);
        return { ouvert: false, texte: 'Fermé · ouvre ' + quand + ' à ' + hhmm(a) };
      }
    }
    return { ouvert: false, texte: 'Fermé' };
  }

  function semaine(oh) {
    return NOMS.map((nom, d) => ({
      nom,
      plages: oh ? (oh.week[d].length ? oh.week[d].map(([a, b]) => (b - a >= 1440 ? '24 h/24' : hhmm(a) + ' – ' + hhmm(b))).join(', ') : 'Fermé') : '?'
    }));
  }

  const api = { parse, etat, semaine };
  if (typeof module !== 'undefined') module.exports = api; else root.Horaires = api;
})(this);
