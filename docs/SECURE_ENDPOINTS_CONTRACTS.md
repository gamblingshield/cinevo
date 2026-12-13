# Contrats des endpoints serveur Cinevo — brouillon

Statut : spécification technique, non déployée. Ces contrats ne changent aucun comportement en production.

## 1. `cinevo-tv-playback` (fonction existante sur la branche)

- Méthode : `POST`
- Authentification : JWT Supabase obligatoire.
- Entrée : `{ "catalog_id": "..." }`
- Le serveur relit le plan depuis `cinevo_members`; le plan transmis par le client n'est jamais accepté.
- Plans TV autorisés selon la règle actuelle : Premium et Ultra.
- Données : `cinevo_playback`, jamais le catalogue public.
- Erreurs attendues : 400 entrée invalide, 401 session invalide, 403 abonnement requis, 404 flux absent, 503 dépendance indisponible.
- En-têtes : `Cache-Control: no-store`.

À compléter avant production : URL média signée ou durée de validité courte, limitation de débit, journalisation sans URL ni jeton, validation du schéma des données de lecture et tests d'intégration sur staging.

## 2. `cinevo-tv-link` (à créer)

Un seul endpoint doit remplacer les accès directs de l'application à `cinevo_tv_codes`.

Actions proposées :
- `create` : appareil TV authentifié ou session d'appareil dédiée demande un code aléatoire court, à usage unique et à expiration courte.
- `claim` : utilisateur connecté sur le site confirme le code. Le serveur lie le code à l'identifiant Auth du compte, pas à une adresse ou un plan fourni par le navigateur.
- `poll` : appareil vérifie le code avec un secret d'appareil / jeton de liaison dédié. Le résultat ne renvoie qu'un jeton de session d'appareil échangeable, jamais le plan fourni par le client.
- Code consommé après échange, tentatives limitées, expiration, réponses génériques et aucun accès direct à la table.

Décision produit confirmée : conserver l'authentification par e-mail/mot de passe déjà présente sur TV comme solution de secours au code d'association. Ne pas coder le pairage avant d'avoir défini la durée de vie et le stockage sécurisé du jeton d'appareil.

## 3. `cinevo-web-playback` (à créer séparément)

Le endpoint TV ne doit pas être réutilisé sur le site : il bloque actuellement les comptes Free et ne connaît pas la logique d'accès web.

Entrée proposée : `{ "catalog_id": "...", "episode_id": "..."? }`. L'utilisateur est identifié exclusivement par son JWT. Le serveur lit le plan et les données de lecture privées et applique les règles d'accès côté serveur.

**Décision produit confirmée :** le compte Free conserve un parcours de lecture après publicité récompensée. Cependant, le propriétaire a confirmé ne pas disposer actuellement des licences/autorisation écrites pour les films et séries du catalogue. Ce parcours publicitaire ne peut donc être activé que pour des contenus dont les droits de diffusion et de monétisation auront été obtenus. Aucun événement publicitaire ne doit débloquer les contenus actuels non autorisés. Le serveur devra émettre un droit temporaire uniquement après validation d'un événement fiable de la régie; un clic ou compteur JavaScript ne constitue pas une preuve.

Ne pas accepter `plan`, `streamUrl`, qualité autorisée ou statut publicitaire dans le corps comme preuve d'autorisation. Le serveur choisit les URLs depuis `cinevo_playback`.

## 4. `cinevo-admin-catalog` (à créer)

- JWT Supabase obligatoire.
- L'identité est vérifiée avec Supabase Auth.
- Autorisation admin vérifiée côté serveur avec une liste d'identifiants Auth configurée côté serveur (pas avec un rôle envoyé par le navigateur).
- Actions explicites : création, mise à jour, suppression d'un titre.
- Validation stricte des champs et tailles JSON ; séparation métadonnées / données de lecture.
- Les modifications de rôle et de plan ne doivent pas être permises par cet endpoint.
- Journal d'audit : acteur, action, identifiant catalogue, horodatage; jamais les secrets ou URLs complètes.

Les identifiants admin actuellement codés dans les politiques RLS doivent être migrés vers des secrets/configuration serveur après vérification par le propriétaire du projet. Ne pas dupliquer ces UUID dans le JavaScript public.

## 5. `cinevo-catalog` (projection publique)

Créer une vue ou un endpoint explicite contenant uniquement les métadonnées réellement consommées par le site et Android TV. Ne pas utiliser `select=*`.

Champs candidats observés dans le schéma : `id,title,type,typeLabel,year,duration,rating,quality,genres,isNew,isTrending,director,cast,poster,backdrop,synopsis,created_at,clicks,tmdb_id`.

La liste finale doit être comparée aux usages réels du site et de l'application avant activation. Exclure systématiquement `streamUrl,episodes,stream_sources,stream_format,stream_status,force_validation`.

## Ordre de réalisation

1. Définir les règles web Free / publicité et la durée de vie du pairage.
2. Implémenter et tester les endpoints sur un projet Supabase de staging.
3. Migrer les clients sur une branche dédiée, avec erreurs explicites et sans fallback vers les anciennes URL.
4. Valider TV réelle + navigateur + parcours admin.
5. Appliquer la migration additive en production seulement après approbation explicite.
6. Retirer les anciennes colonnes et droits uniquement après confirmation que tous les clients ont migré.

## Sécurité / limites

Aucun endpoint de ce document n'est déployé. Aucun secret n'est ajouté au dépôt. Aucune politique RLS de production n'est modifiée. Les flux doivent être détenus ou distribués avec autorisation ; cette architecture protège les accès, elle ne contourne pas les DRM ni les restrictions des plateformes tierces.
