# Famille

Appli Android (téléphone + montre Wear OS) pour les listes de courses et l'agenda partagés à deux, synchronisés par Dropbox.

## Télécharger

Chaque envoi sur `main` compile les applis (onglet **Actions**) et publie une **Release** :
- `Famille-vX.Y.apk` : téléphone ;
- `Famille-montre-vX.Y.apk` : montre Wear OS.

## Fonctions

- **Listes** : Bio (Satoriz, Biocoop, Biofrais), Picard, Supermarché (Leclerc, Carrefour), Choses à faire, et autant de listes que voulu (autre magasin ou tâches).
- Articles rangés **par rayon**, dans l'ordre du magasin (menu ⋮ › Ordre des rayons).
- Un article coché descend tout en bas ; **Nettoyer** retire les articles cochés.
- Appui long sur un article : renommer, rayon, quantité, note, photo, **récurrence toutes les X semaines**, **transfert vers une autre liste**, suppression.
- Saisie prédictive : base de produits par type de magasin + historique de vos achats (« Souvent achetés »).
- **Distance et temps de trajet** jusqu'au magasin le plus proche de chaque liste (OpenStreetMap + OSRM, sans clé).
- **Agenda partagé** : rendez-vous attribués à l'un, à l'autre ou aux deux, répétitions, rappels multiples, notification quand l'autre attribue ou modifie un rendez-vous.
- Thème clair, sombre ou automatique.
- **Montre** : voir les listes et cocher, même sans le téléphone (4G).

## Dropbox (une seule fois)

1. Sur <https://www.dropbox.com/developers/apps> : **Create app** › *Scoped access* › *App folder* › nom au choix (ex. `Famille-Courses`).
2. Onglet **Permissions** : cocher `files.content.read` et `files.content.write`, puis **Submit**.
3. Onglet **Settings** : copier l'**App key**.
4. Dans l'appli : Réglages › Dropbox › Option B › coller l'App key › *Autoriser dans Dropbox* › copier le code affiché › *Valider*.
5. Réglages › *Copier le code*, puis le coller sur l'autre téléphone (Option A).
6. Sur chaque téléphone : *Envoyer la connexion à la montre*.

Les données sont dans `Applications/<nom de l'appli Dropbox>/famille.json` (photos dans `photos/`). Chaque appareil garde une copie locale : l'appli fonctionne hors connexion et fusionne les modifications à la synchro suivante. Appli ouverte, les changements de l'autre arrivent en quelques secondes ; appli fermée, une synchro tourne toutes les 15 min environ.

## Installer l'appli montre

1. Montre : Paramètres › À propos de la montre › Logiciel › appuyer 7 fois sur « Version du logiciel ».
2. Paramètres › Options de développement : activer « Débogage ADB » et « Déboguer via Wi-Fi » (montre et téléphone sur le même Wi-Fi). Noter l'adresse IP:port.
3. Avec un PC : `adb connect IP:port` puis `adb install -r Famille-montre-vX.Y.apk`. Sans PC : une appli comme « Bugjaeger » sur le téléphone fait la même chose.

## Clé de signature

La clé est fixe (`app/keystore/`) : les mises à jour s'installent par-dessus. **Garde une copie de ce dossier ailleurs**, et laisse le dépôt **privé**.
