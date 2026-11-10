# Points Colis — v0.7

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
