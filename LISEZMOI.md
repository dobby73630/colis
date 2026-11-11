# Points Colis — v0.10

Carte des points relais autour de toi (GPS ou adresse), filtrables par transporteur,
colorés selon l'ouverture, avec les horaires au clic.

## Compiler l'APK via GitHub
1. Crée un dépôt GitHub (privé conseillé) et envoie tout le contenu de ce dossier,
   y compris le dossier caché `.github` et le fichier `app/pointscolis.jks`.
2. Onglet **Actions** → « Compiler l'APK » se lance tout seul (sinon *Run workflow*).
3. À la fin (~5 min), télécharge l'artefact **PointsColis-apk**, dézippe, installe l'APK
   sur le téléphone (autoriser « sources inconnues »).

## Clé de signature
`app/pointscolis.jks` est fixe : les futures versions s'installeront par-dessus.
**Garde-en une copie à part** (mot de passe : `***RETIRE***`).

## Filtres
- Sélecteur du haut : **📤 Déposer / 📥 Retirer / Tous**
  - masque les points qui ne font pas l'opération choisie
  - un point **pâle à contour pointillé** = possible mais non confirmé (à vérifier)
- Transporteurs, type de point (commerces relais, consignes, bureaux de poste), ouverts maintenant, rayon

## Recherche et navigation
- 📍 : points autour de ta position GPS
- Barre de recherche : adresse, ville ou code postal → la carte part sur ce secteur (repère 📌), tous les filtres s'appliquent
- Fiche d'un point : 🚗 Y aller / 🚶 À pied (guidage Google Maps), Waze / autre appli

## Couleurs
- Rond intérieur : vert = ouvert, orange = ferme dans moins de 30 min, rouge = fermé, gris = horaires inconnus
- Contour : transporteur (rouge Mondial Relay/Vinted Go, jaune La Poste, bleu Chronopost Shop2Shop (Pickup), violet Relais Colis/UPS/DPD)
- Symbole ▦ = consigne automatique (locker)

## Sources
- Points et horaires : OpenStreetMap (via Overpass), rayon élargi automatiquement jusqu'à 20 km si rien autour — gratuit mais incomplet
- Adresses : Nominatim (OpenStreetMap)
- Menu ⋮ : ouvre la même zone dans Google Maps pour chaque transporteur

## Données TomTom (recommandé, gratuit, sans carte bancaire)
Sans clé, l'appli n'affiche que les points connus d'OpenStreetMap (souvent incomplet).
Avec une clé TomTom, elle cherche aussi les relais Mondial Relay, Vinted Go, La Poste, Pickup,
Relais Colis, UPS, avec leurs horaires, sur un fond de carte TomTom.

### Créer la clé (une seule fois, ~5 min)
1. Va sur https://developer.tomtom.com → **Register** : e-mail + mot de passe, aucune carte bancaire.
2. Valide l'e-mail de confirmation.
3. Dans ton tableau de bord (**Dashboard → API Keys**), une clé est créée d'office : copie-la.
4. Dans l'appli : menu **⋮** → colle la clé → **Tester et enregistrer**.

### Consommation
- Chaque nouvelle zone (déplacement de plus de 3 km) = 6 recherches.
- Les résultats sont gardés 7 jours sur le téléphone.
- TomTom offre 2 500 recherches par mois (~400 nouvelles zones). Sans carte bancaire,
  rien ne peut t'être facturé : au pire la recherche s'arrête jusqu'au mois suivant.
  Le compteur du mois est affiché dans le menu ⋮.

## Liens du menu ⋮
Chaque transporteur peut être recherché dans la zone sur **DuckDuckGo Maps**, et le bouton
« Localiser La Poste » ouvre localiser.laposte.fr.
