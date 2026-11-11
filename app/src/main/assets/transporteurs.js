// Reconnaissance du transporteur à partir des étiquettes OpenStreetMap
(function (root) {
  const TRANSPORTEURS = [
    { id: 'mondial', label: 'Mondial Relay / Vinted Go', court: 'MR', couleur: '#D6262E',
      re: /mondial ?relay|inpost|vinted/i, gmaps: ['Mondial Relay', 'Vinted Go'] },
    { id: 'laposte', label: 'Colissimo / La Poste', court: 'LP', couleur: '#E8B400',
      re: /la ?poste|colissimo|relais poste|agence postale|bureau de poste/i, gmaps: ['Point Colissimo La Poste'] },
    { id: 'chrono', label: 'Chronopost Shop2Shop (Pickup)', court: 'CP', couleur: '#0B5FB0',
      re: /chronopost|pickup|shop ?2 ?shop/i, gmaps: ['Relais Pickup', 'Chronopost Pickup'] },
    { id: 'relais', label: 'Relais Colis / UPS / DPD', court: 'RC', couleur: '#7A3FB8',
      re: /relais ?colis|\bups\b|dpd|access ?point/i, gmaps: ['Relais Colis', 'UPS Access Point', 'DPD Pickup'] },
    { id: 'autre', label: 'Autres', court: '?', couleur: '#7B8794', re: null, gmaps: [] }
  ];

  const CLES = /^(name|brand|operator|network|official_name|alt_name)$|brand|operator|post_office|parcel/;

  // Renvoie { ids: [...], marques: [...] }
  function classer(tags) {
    const textes = [];
    for (const [k, v] of Object.entries(tags || {})) {
      if (CLES.test(k) && v && !/^(yes|no)$/i.test(v)) textes.push(v);
    }
    const tout = textes.join(' | ');
    const ids = TRANSPORTEURS.filter(t => t.re && t.re.test(tout)).map(t => t.id);
    if (!ids.length && tags && tags.amenity === 'post_office') ids.push('laposte');
    if (!ids.length) ids.push('autre');

    const marques = new Set();
    for (const k of ['brand', 'operator', 'post_office:brand', 'parcel_pickup:brand', 'parcel_mail_in:brand', 'network']) {
      if (tags[k]) tags[k].split(/\s*;\s*/).forEach(x => marques.add(x));
    }
    // Avertissements utiles pour le dépôt
    const alertes = [];
    const estPickup = /pickup|shop ?2 ?shop/i.test(tout);
    if (/chronopost/i.test(tout) && !estPickup) {
      alertes.push('Agence Chronopost : réservée aux envois express, pas aux colis Shop2Shop.');
    }
    if (typeDe(tags) === 'poste' && !estPickup) {
      alertes.push('Guichet La Poste : ne pas y déposer un colis Chronopost Shop2Shop (risque de colis jamais scanné). Seule une consigne Pickup du bureau convient.');
    }
    if (estPickup && tags.amenity !== 'parcel_locker' && tags.parcel_mail_in !== 'yes') {
      alertes.push('Shop2Shop : tous les relais Pickup n\'acceptent pas les dépôts. Vérifie la mention « Envoi » (bouton Google Maps ou site Pickup).');
    }
    return { ids, marques: [...marques], alertes };
  }

  // Dépôt / retrait : 'oui' (confirmé), 'probable' (usage du réseau), '?' (à vérifier), 'non'
  // Les étiquettes OSM parcel_mail_in (dépôt) et parcel_pickup (retrait) priment toujours.
  function services(tags, ids) {
    const tout = Object.values(tags || {}).join(' | ');
    const lu = v => v === 'yes' ? 'oui' : v === 'no' ? 'non' : null;
    const amazon = /amazon/i.test(tout);
    const pickup = /pickup|shop ?2 ?shop/i.test(tout);
    const locker = tags.amenity === 'parcel_locker';

    let depot = lu(tags.parcel_mail_in);
    if (!depot) {
      if (amazon) depot = 'non';                                   // Amazon : retours Amazon seulement
      else if (pickup) depot = locker ? 'probable' : '?';           // tous les relais Pickup ne prennent pas les envois
      else if (tags.amenity === 'post_office') depot = 'oui';
      else if (locker && ids.some(i => i !== 'autre')) depot = 'probable';
      else if (ids.some(i => ['mondial', 'relais'].includes(i))) depot = 'probable';
      else depot = '?';
    }
    let retrait = lu(tags.parcel_pickup);
    if (!retrait) retrait = ids.includes('autre') && !amazon ? '?' : (tags.amenity === 'post_office' || locker || ids.length ? 'probable' : '?');
    return { depot, retrait };
  }

  // Type de point
  function typeDe(tags) {
    if (tags.amenity === 'parcel_locker') return 'consigne';
    if (tags.amenity === 'post_office' && !tags.post_office) return 'poste';
    if (tags.post_office === 'bureau_de_poste' || tags.post_office === 'post_annex') return 'poste';
    return 'commerce';
  }

  const TYPES = [
    { id: 'commerce', label: '🏪 Commerces relais', nom: 'Commerce relais' },
    { id: 'consigne', label: '▦ Consignes', nom: 'Consigne automatique' },
    { id: 'poste', label: '🏤 Bureaux de poste', nom: 'Bureau de poste' }
  ];

  const api = { TRANSPORTEURS, TYPES, classer, services, typeDe };
  if (typeof module !== 'undefined') module.exports = api; else root.Transporteurs = api;
})(this);
