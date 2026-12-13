# Plan de migration des clients vers le playback privé

État : analyse statique uniquement — aucun client modifié dans ce commit.

## Android TV — constats et ordre de migration

Fichier principal : `android-tv/app/src/main/java/fr/cinevo/tv/SupabaseClient.kt`

1. `fetchCatalog()` lit actuellement `cinevo_catalog?select=*` et extrait `streamUrl` en clair, y compris les maps JSON de qualité. Le client garde ces URL dans `TvCatalogItem`.
2. `TvCatalogItem.streamForPlan()` choisit localement 4K/1080p/720p. Ce choix n'est pas une autorisation serveur.
3. `TvExoPlayerScreen` reçoit actuellement un `TvCatalogItem` déjà doté de l'URL et lance ExoPlayer immédiatement.
4. `registerTvLinkCode()` et `pollTvLinkCode()` tentent un accès direct à `cinevo_tv_codes`, alors que la table est protégée par une politique deny-all.
5. `incrementCatalogClick()` tente un PATCH direct du compteur catalogue.

Migration requise :
- Le catalogue public TV ne doit plus transporter les colonnes de lecture. Introduire une projection publique explicite (vue ou endpoint catalogue) qui retourne uniquement les métadonnées nécessaires.
- Au clic sur Lire, appeler `cinevo-tv-playback` avec le JWT de la session et `catalog_id`; vérifier le plan côté serveur et seulement ensuite construire l'URL ExoPlayer à partir de `playback_data`.
- En cas de 401/403/404/503, ne pas retomber sur les URL historiques, ne pas démarrer la lecture, afficher une erreur exploitable.
- Remplacer le pairage par code et le compteur par des fonctions dédiées avant de supprimer les appels directs.
- Retirer les URL des préférences/local caches et invalider les anciennes données locales au déploiement.

## Web — constats et périmètre distinct

Fichier principal : `js/app.js`

- `syncCatalogFromSupabase()` lit également `cinevo_catalog?select=*` et met les lignes en cache dans `localStorage`.
- `collectInitialSources()` et les fonctions de résolution exploitent `streamUrl`, les variantes, les sauvegardes et les sources d'épisodes.
- `handleWatchRequest()` autorise actuellement le lecteur selon l'état client et peut servir l'offre gratuite / ad-gate.
- Les écritures admin du catalogue utilisent `supabaseCatalogWrite()` depuis le navigateur.

La fonction actuelle `cinevo-tv-playback` est expressément TV-only et refuse les plans autres que Premium/Ultra. Elle ne peut donc pas être branchée telle quelle sur le lecteur web : le web possède un parcours d'accès gratuit/ad-gate distinct. Il faut définir une fonction web séparée qui reproduit les règles métier voulues côté serveur, sans accepter le plan ou l'URL fourni par le navigateur. Les écritures admin doivent également être déplacées vers une action serveur vérifiant le rôle.

## Blocages avant toute bascule

1. Migration additive `cinevo_playback` appliquée et vérifiée sur un projet de staging.
2. Fonction TV déployée sur staging et testée avec sessions expirées, comptes Free/Premium/Ultra, IDs inconnus et objets d'épisodes.
3. Projection catalogue publique sans champs de lecture, validée sur les deux clients.
4. Endpoint web distinct et endpoint admin définis/testés.
5. Version Android TV de transition testée sur téléviseur réel.
6. Plan de retour arrière documenté. Les anciennes colonnes ne sont retirées qu'après vérification de tous les clients et caches.

## Décision de sécurité

Ne pas remplacer maintenant `select=*` par une sélection partielle arbitraire : l'application utilise de nombreux champs de catalogue et cela pourrait casser l'affichage. Ne pas retirer les anciennes colonnes, ne pas ouvrir les politiques RLS et ne pas activer un fallback client. Tant que le nouveau backend n'est pas déployé, toute modification des clients vers le nouvel endpoint ferait échouer la lecture.

Aucune migration Supabase, aucun déploiement Edge Function, aucune modification Cloudflare et aucun changement sur `main` n'ont été effectués.
