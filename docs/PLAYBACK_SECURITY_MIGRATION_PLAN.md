# Cinevo — plan de séparation du catalogue et des données de lecture

Statut : préparation uniquement. Cette branche ne change pas la production.

## Constat vérifié sur la version actuelle

- Le site web lit `cinevo_catalog?select=*` et utilise `streamUrl` et `episodes` pour ouvrir le lecteur.
- L'application Android TV lit également `cinevo_catalog?select=*` et extrait `streamUrl` pour construire son catalogue de lecture.
- La table `public.cinevo_catalog` est lisible par `anon` et `authenticated`.
- Cette table contient aussi `streamUrl`, `episodes`, `stream_sources`, `stream_format`, `stream_status` et `force_validation`.
- Aucune Supabase Edge Function n'est actuellement déployée sur le projet.
- Les tables `cinevo_members` et `cinevo_tv_codes` ne sont pas publiquement lisibles selon les contrôles RLS déjà effectués.

## Objectif

Conserver un catalogue public de métadonnées et déplacer les informations de lecture dans une zone privée, sans interrompre le site ni l'application TV.

## Architecture cible

1. `cinevo_catalog` reste la source publique des métadonnées : titre, type, année, durée, note, genres, affiche, backdrop, synopsis, distribution, identifiants TMDB et statistiques publiques.
2. Une nouvelle table privée `cinevo_playback` contient les URLs, les sources, les formats, les statuts techniques, les épisodes et les variantes de qualité.
3. Les clients ne lisent plus les flux par `select=*` sur le catalogue.
4. Un service serveur authentifie l'utilisateur, relit ses droits depuis `cinevo_members` et renvoie uniquement les données de lecture autorisées.
5. Le flux de liaison TV par code doit être migré vers ce service serveur : l'application ne doit jamais interroger directement `cinevo_tv_codes` avec la clé publique.
6. Les écritures d'administration du catalogue et des flux doivent être vérifiées côté serveur ; les rôles et plans ne doivent pas être accordés depuis le navigateur.

## Plan de migration sans coupure

### Phase 1 — préparer et valider
- Ajouter la nouvelle table privée et ses politiques, sans retirer ni modifier les colonnes existantes.
- Copier les données de lecture existantes vers la nouvelle table.
- Vérifier les correspondances par identifiant, les nombres d'éléments, les épisodes et les variantes.
- Garder l'ancien chemin de lecture actif tant que les nouveaux clients ne sont pas testés.

### Phase 2 — mettre en place le service serveur
- Créer une Edge Function avec validation JWT.
- Lire les droits réels depuis la base, et non depuis le stockage local ou un paramètre envoyé par le client.
- Prévoir un échange sécurisé pour les téléviseurs liés par code.
- Appliquer les règles d'accès Standard/Premium/Ultra côté serveur. Les règles actuelles côté navigateur ne suffisent pas à protéger les flux.

### Phase 3 — migrer les clients
- Site : charger les métadonnées publiquement, demander les données de lecture au moment où l'utilisateur lance un programme.
- Android TV : charger le catalogue public, puis demander les données de lecture avec le jeton de session.
- Adapter l'administration pour écrire les flux dans la table privée via le service autorisé.
- Tester films, séries, épisodes, variantes de qualité, reprise de lecture, mises à jour temps réel et comptes Standard/Premium/Ultra.

### Phase 4 — verrouiller
- Vérifier qu'un appel anonyme ne peut plus lire aucun champ de lecture.
- Vérifier qu'un compte non autorisé ne peut pas obtenir de flux.
- Retirer les colonnes de lecture de `cinevo_catalog` uniquement après validation complète des deux clients et de l'administration.
- Vérifier à nouveau le site et l'application TV en conditions réelles.

## Points de vigilance

- Ne pas révoquer maintenant le SELECT public sur `cinevo_catalog` : les deux applications en dépendent pour leur catalogue.
- Ne pas supprimer les anciennes colonnes de lecture avant la migration des clients.
- Le code actuel comporte des chemins de liaison TV par code et des contrôles de plan côté client ; ils doivent être intégrés à la migration, pas contournés.
- Les liens de lecture doivent correspondre à des contenus que Cinevo est autorisé à distribuer.

## Critères d'acceptation

- Le catalogue public reste consultable sans connexion.
- Les données de lecture ne sont plus récupérables par un visiteur anonyme.
- Les comptes reçoivent uniquement les flux correspondant à leurs droits.
- La liaison TV fonctionne sans accès direct public à `cinevo_tv_codes`.
- Les films et séries continuent de fonctionner sur le site et sur Android TV.
- Les anciennes données ne sont supprimées qu'après une période de validation concluante.


## Audit complémentaire du client web (branche de préparation)

Les points suivants ont été vérifiés dans `js/app.js` :

- `syncCatalogFromSupabase()` effectue une lecture `cinevo_catalog?select=*`. Les URLs et épisodes arrivent donc dans le navigateur dès la synchronisation du catalogue, avant même le clic sur « Lecture ».
- `collectInitialSources()` choisit les URLs selon `state.user.plan`, puis le lecteur les utilise directement. Le choix de qualité et les avantages Premium/Ultra sont donc des contrôles d'interface, pas une barrière de sécurité serveur.
- `openPlayerModal()` active la publicité et les fonctions Premium à partir du plan présent dans l'état client. Il faut conserver ces règles d'expérience utilisateur, mais ne jamais les considérer comme une autorisation d'accès aux flux.
- Le formulaire d'administration écrit les champs `streamUrl`, `streamUrlVo`, `streamBackup` et `episodes` directement dans `cinevo_catalog` via `supabaseCatalogWrite()`. Ces écritures devront être migrées vers le service serveur et la table privée.
- `upsertMemberToSupabase()` tente des PATCH/POST sur `cinevo_members` avec le rôle et le plan fournis par l'objet client. Les politiques RLS existantes limitent normalement les changements d'un membre à son profil de base, mais le client ne doit pas tenter de gérer les autorisations de cette manière. La gestion des plans doit devenir une action serveur réservée aux administrateurs.
- `syncMembersFromSupabase()` charge les membres lorsque l'utilisateur est connecté. Les règles RLS doivent rester la protection effective ; la simple présence d'un écran d'administration ou d'un rôle dans le stockage local ne constitue pas une protection.

## Périmètre restant à vérifier avant toute migration

- Le code source Android TV n'a pas encore pu être localisé de façon fiable dans l'arborescence GitHub pendant cet audit ; les dépendances Android mentionnées plus haut proviennent de l'inspection précédente. Il faut retrouver le chemin exact et vérifier le flux de liaison TV, les appels REST et le traitement des erreurs avant de modifier le client.
- Les règles commerciales exactes des offres Standard/Premium/Ultra doivent être confirmées dans le produit avant de coder les autorisations serveur. Le serveur devra reproduire les droits attendus, sans supposer que Standard n'a aucun accès à la lecture.
- Les écritures de catalogue, les codes TV et les opérations de gestion des membres doivent faire l'objet de tests d'intégration séparés.



## Préparation de la première Edge Function (2026-12-13)

- Source ajoutée : `supabase/functions/cinevo-tv-playback/index.ts`.
- Contrat et prérequis : `docs/TV_PLAYBACK_FUNCTION.md`.
- Le brouillon valide le JWT auprès de Supabase Auth, relit le plan courant dans `cinevo_members` avec une clé serveur, refuse les comptes autres que Premium/Ultra (règle TV actuelle), puis lit la table privée `cinevo_playback`.
- Le filtrage des variantes qualité retire les URL 4K pour Premium et conserve les variantes prévues pour Ultra. Le filtrage est récursif afin de couvrir les données d'épisodes imbriquées.
- Le endpoint est prévu pour `verify_jwt = true`.

**Non déployé et non testé contre la base.** La migration privée n'a pas été appliquée, les clients web/TV n'appellent pas encore cette fonction et l'ancienne lecture publique du catalogue reste inchangée. Avant déploiement, vérifier les formes réelles des données d'épisodes et les noms de clés de qualité sur une base de staging, puis tester les cas JWT expiré, compte Free, Premium, Ultra et identifiant inconnu.
