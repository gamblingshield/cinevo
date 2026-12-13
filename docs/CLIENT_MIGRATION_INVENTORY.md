# Inventaire des clients — migration lecture sécurisée

Statut : audit de code sur `security/playback-separation-draft`. Aucun changement de comportement client n'est inclus dans ce document.

## Fichiers vérifiés

- Site : `js/app.js` (290 857 caractères au moment de l'audit).
- Android TV : `android-tv/app/src/main/java/fr/cinevo/tv/SupabaseClient.kt`.
- Écrans TV : `android-tv/app/src/main/java/fr/cinevo/tv/MainActivity.kt`.

## Site web — points de migration

1. `syncCatalogFromSupabase()` lit actuellement `cinevo_catalog?select=*&order=created_at.desc`. Cette lecture récupère donc également les colonnes de lecture si elles sont exposées par la table.
2. `resolveStreamForPlan()` et `collectInitialSources()` choisissent les URLs selon le plan dans le navigateur. Cette sélection côté client ne constitue pas un contrôle d'accès.
3. `handleWatchRequest()` ouvre le parcours de publicité récompensée à partir de `NOCTURNE_AD_CONFIG` pour les comptes Free. Le compteur de clics local ne doit jamais être considéré comme une preuve publicitaire.
4. Le lecteur et les sources secondaires doivent être migrés ensemble : VF, VO, secours, sources personnalisées et épisodes. Aucun repli silencieux vers les anciennes colonnes ne devra subsister après bascule.

## Android TV — points de migration

1. `SupabaseClient.kt` contient `fetchCatalog()` et le chargement direct du catalogue. Il faut remplacer la réponse `select=*` par une projection de métadonnées sans URL de lecture.
2. `TvCatalogItem.streamForPlan()` choisit actuellement la qualité depuis les champs locaux `streamUrl`, `stream720`, `stream1080`, `stream4k`. La sélection doit être faite après réponse authentifiée de `cinevo-tv-playback`, et non depuis un objet catalogue public.
3. `registerTvLinkCode()` écrit directement dans `cinevo_tv_codes`; `pollTvLinkCode()` lit directement cette table. Les deux opérations doivent passer par le futur endpoint de pairage.
4. `incrementCatalogClick()` envoie un PATCH direct sur `cinevo_catalog`. Il faut le déplacer vers un endpoint dédié ou le retirer si ce compteur n'est pas nécessaire.
5. Le parcours de connexion e-mail/mot de passe est distinct du pairage par code et doit rester disponible comme solution de secours, conformément à la décision produit.

## Ordre sûr de migration

1. Ajouter une projection publique de métadonnées et les endpoints serveur manquants (pairage, web playback, écriture admin et compteur si conservé).
2. Ajouter des tests de contrat pour les réponses et erreurs de chaque endpoint.
3. Migrer le site puis l'application TV sur cette branche, en conservant la connexion TV e-mail/mot de passe.
4. Construire l'APK et exécuter les tests automatisés. Tester les parcours réels sur environnement de test avant toute bascule.
5. Seulement après validation complète et approbation explicite : appliquer la migration additive en production, puis basculer les clients.
6. Supprimer les anciennes colonnes et accès directs dans une phase ultérieure, après preuve que toutes les versions actives des clients ont migré.

## Blocages connus

- Le projet Supabase actuel ne dispose pas de branche de développement gratuite. Ne pas en créer : elle engendrerait un coût.
- La migration SQL et la fonction Edge restent des brouillons non déployés.
- Les accès RLS actuels à `cinevo_tv_codes` refusent les clients anon/authenticated : le pairage direct existant est donc incompatible avec les politiques en place.
- Les contenus pour lesquels le propriétaire ne dispose pas d'autorisation de diffusion ne doivent pas être rendus accessibles ni monétisés par ce chantier.

## Garde-fous

- Budget supplémentaire : 0 €.
- Aucun déploiement, aucune migration de production, aucun changement RLS dans cette phase.
- Ne jamais envoyer de clé `service_role` dans le site ou l'APK.
- Ne jamais réintroduire un accès direct client aux URLs privées comme solution de secours.


## Mise à jour — projection publique (2026-12-13)

Une migration additive a été ajoutée sur cette branche :
- Fichier : `supabase/migrations/20261213210000_create_public_catalog_projection.sql`.
- Vue : `public.cinevo_catalog_public`.
- Champs exposés : métadonnées uniquement (`id,title,type,typeLabel,year,duration,rating,quality,genres,isNew,isTrending,director,cast,poster,backdrop,synopsis,created_at,tmdb_id`).
- Champs explicitement absents : `streamUrl,episodes,stream_sources,stream_format,stream_status,force_validation`.
- La vue utilise `security_invoker = true`; elle ne contourne donc pas les droits/RLS de la table source.
- Cette migration n'a pas été appliquée à Supabase et ne change aucun comportement du site ou de l'APK.

### Condition avant utilisation

Le site et Android TV doivent d'abord basculer leurs lectures de catalogue vers cette vue. La table historique ne doit pas perdre ses droits tant que les clients ne sont pas migrés. Les compteurs, les écritures administrateur et l'association TV restent à traiter séparément.


## Mise à jour — Android TV, lecture du catalogue (2026-12-13)

- `SupabaseClient.fetchCatalog()` lit désormais explicitement `cinevo_catalog_public` avec une liste blanche de colonnes de métadonnées ; il n'utilise plus `select=*` sur `cinevo_catalog`.
- Les objets `TvCatalogItem` construits par cette lecture ont des champs de lecture vides. `streamForPlan()` ne renvoie plus d'URL locale.
- Le compteur de clics reste local à l'appareil ; le PATCH direct vers `cinevo_catalog` a été retiré.
- Conséquence attendue : l'application peut afficher les métadonnées, mais la lecture reste indisponible tant que les droits et une passerelle serveur autorisée ne sont pas validés.
- Non traité dans ce commit : pairage TV par code (les appels directs à `cinevo_tv_codes` restent incompatibles avec les politiques de production), abonnement Realtime, compilation APK et tests sur téléviseur.


## Mise à jour — site web, lecture du catalogue (2026-12-13)

- `syncCatalogFromSupabase()` lit désormais `cinevo_catalog_public` avec une liste blanche explicite de métadonnées ; il ne demande plus `select=*` sur `cinevo_catalog`.
- Les entrées fusionnées dans le catalogue local sont normalisées avec les champs de lecture vides (`streamUrl`, variantes de qualité, `episodes`, `stream_sources`). Les anciennes données de lecture éventuellement présentes dans le cache local sont ainsi supprimées lors de la synchronisation.
- La lecture reste volontairement indisponible : aucune URL vidéo privée n'est reconstruite ni utilisée comme solution de secours.
- L'abonnement Realtime reste sur la table source uniquement pour déclencher une nouvelle lecture de la projection ; le client n'utilise pas les données d'événement pour construire le catalogue.
- Vérification automatisée du JavaScript et test de chargement réel sur environnement restent à effectuer avant toute publication.


## Mise à jour — Android TV, pairage QR (2026-12-13)

- L'écran de connexion ne présente plus de QR/code temporaire qui reposait sur des accès directs à `cinevo_tv_codes` désormais refusés par RLS.
- Le pairage QR est explicitement signalé comme temporairement désactivé ; la connexion e-mail/mot de passe reste disponible.
- Aucun endpoint de pairage serveur n'est déployé à ce stade. Le pairage ne sera réactivé qu'après implémentation et tests d'un flux serveur authentifié.


## Mise à jour — écritures web et lectures explicites (2026-12-13)

- Synchronisation des membres : projection explicite `email,name,role,plan,created_at`, au lieu de `select=*`.
- Synchronisation des bannières : colonnes explicitement listées.
- Écritures administrateur du catalogue : liste blanche de métadonnées uniquement ; les champs de lecture (URL, épisodes et variantes) sont écartés avant tout appel REST.
- Les accès de lecture du catalogue restent dirigés vers `cinevo_catalog_public`.
- Validation CI lancée sur le commit de cette mise à jour ; tests runtime et parcours administrateur encore à confirmer.
