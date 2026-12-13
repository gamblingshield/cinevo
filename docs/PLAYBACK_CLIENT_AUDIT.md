# Cinevo — audit complémentaire du client web

Statut : audit statique du code de la branche `main`, sans modification de production.

## 1. Catalogue et exposition des flux

Dans `js/app.js`, `syncCatalogFromSupabase()` appelle :

```js
cinevo_catalog?select=*&order=created_at.desc
```

Les lignes reçues sont ensuite recopiées dans `localStorage` via `saveCustomCatalog(deduped)`, puis utilisées pour alimenter `CATALOG`. Les données de lecture sont donc non seulement téléchargées par le navigateur, mais également mises en cache localement.

La collecte des sources lit directement les propriétés de l'objet catalogue :
- `streamUrl`
- `streamUrlVo`
- `streamBackup`
- les `episodes`, avec `streamUrl` et `streamUrlVo` par épisode
- les tableaux `sources`, si présents.

## 2. Contrôle de qualité côté client

`resolveStreamForPlan(raw, plan)` choisit une variante selon `state.user?.plan` :
- Ultra : `4k`
- Premium : `1080p`
- autre plan : `720p`

Si la valeur est une URL simple et non un objet de variantes, la même URL est renvoyée quel que soit le plan. Le plafonnement HLS est également calculé dans le navigateur à partir de `state.user.plan`.

Conclusion : ces mécanismes contrôlent l'interface et la qualité affichée, mais ne constituent pas une autorisation serveur. Les URLs restent accessibles dans les réponses catalogue et le stockage local.

## 3. Liaison du téléviseur

Le panneau de paramètres du site permet de saisir un code à six chiffres. Le gestionnaire `tvLinkConfirmBtn` :
- valide la longueur du code ;
- vérifie localement `hasPremiumFeatures(state.user)` ;
- affiche ensuite que l'association par code est temporairement suspendue et invite à utiliser la connexion e-mail sur le téléviseur.

Dans cette version du client web, ce gestionnaire ne réalise aucun appel réseau de validation du code. Le code TV ne doit donc pas être considéré comme un flux de liaison fonctionnel côté web à ce stade. Il faudra auditer séparément l'application Android TV et son éventuel endpoint de génération/validation.

## 4. Écritures d'administration

Les formulaires d'administration appellent `supabaseCatalogWrite()` directement depuis le navigateur pour créer et modifier les lignes de `cinevo_catalog`. Le code construit des objets contenant notamment les URLs de lecture et les épisodes. Certaines propriétés secondaires (`streamUrlVo`, `streamBackup`) sont retirées du payload dans certains chemins, mais `streamUrl` et `episodes` sont envoyés directement à la table publique.

La migration vers `cinevo_playback` devra déplacer ces écritures vers un endpoint serveur authentifié et réservé aux administrateurs, en séparant :
- métadonnées publiques du catalogue ;
- données privées de lecture.

## 5. Gestion des membres

`upsertMemberToSupabase(account)` tente des PATCH puis POST sur `cinevo_members`, en envoyant notamment `role` et `plan` depuis l'objet client. Les politiques RLS existantes constituent le contrôle effectif côté base, mais le client ne doit pas être considéré comme une autorité de gestion des abonnements. Les changements de rôle et de plan doivent être exécutés par une action serveur vérifiant l'identité et les droits administrateur.

## 6. Ordre de migration recommandé

1. Confirmer le modèle exact des droits Standard/Premium/Ultra.
2. Auditer le code Android TV, notamment l'authentification, les appels catalogue et la liaison TV.
3. Déployer en environnement de test un endpoint de lecture qui vérifie le JWT et relit le plan depuis la base.
4. Adapter le site pour charger les métadonnées publiques séparément, puis demander le flux au clic sur Lecture.
5. Adapter Android TV et l'administration sur le même contrat serveur.
6. Tester films, séries, épisodes, variantes, comptes et reprise de lecture.
7. Seulement après validation, retirer les anciennes données de lecture du catalogue public.

## 7. Limites de cet audit

- Audit statique du fichier `js/app.js` sur `main`.
- Aucun test d'exécution ou test de lecture n'a été lancé.
- Aucune migration n'a été appliquée à Supabase.
- Aucun déploiement Cloudflare ou Edge Function n'a été effectué.
- Le code Android TV n'a pas encore été localisé de façon fiable dans l'arborescence GitHub ; aucune conclusion supplémentaire n'est tirée sur son implémentation.
