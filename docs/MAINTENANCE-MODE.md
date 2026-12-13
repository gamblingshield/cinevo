# Mode maintenance centralisé CINEVO

Le site web et Cinevo TV lisent le même statut public via le Worker Cloudflare. Seul le Worker peut modifier le statut, après vérification d'une session Supabase Auth dont `app_metadata.role` ou `app_metadata.cinevo_role` vaut `admin`.

## Déploiement Cloudflare

Le namespace KV existant est référencé dans `wrangler.toml`. Vérifier qu'il appartient bien au compte Cloudflare connecté avant tout déploiement.

```bash
npx wrangler login
npx wrangler secret put SUPABASE_PUBLISHABLE_KEY
npx wrangler deploy
```

Utiliser la clé publishable du projet Supabase. Ne jamais utiliser la clé `service_role`.

URL Worker configurée pour le site et l'application TV :
`https://snowy-sky-03d9cinevo-maintenance.laplucas71.workers.dev`

## Administrateur Supabase

Dans Supabase Dashboard → Authentication → Users, ouvrir le compte administrateur et définir dans les métadonnées `app_metadata` (pas `user_metadata`) :

```json
{"role":"admin"}
```

Reconnecter le compte sur Cinevo afin d'obtenir un jeton actualisé.

## Tests obligatoires après déploiement

1. Ouvrir `/status` sur l'URL Worker : le statut initial doit rester activé.
2. Depuis le compte administrateur, ouvrir Studio Admin et vérifier que le panneau de maintenance est disponible.
3. Activer la maintenance avec un message de test : le site public et Cinevo TV doivent afficher le même message.
4. Désactiver la maintenance : le site et la TV doivent reprendre leur fonctionnement.
5. Tester une session non administrateur : elle ne doit pas pouvoir modifier le statut.
6. Tester un Worker indisponible : le site et la TV restent bloqués par sécurité.

## Sécurité et limites

- Le Worker valide le jeton avec Supabase Auth et n'accepte jamais un rôle transmis dans le corps de la requête.
- Le navigateur et l'APK ne contiennent aucun secret service-role.
- Le statut est stocké dans Cloudflare KV, pas dans la base de données des membres. Le champ `version: 2` évite qu’un ancien Worker soit pris pour la nouvelle API : tant que le Worker n’est pas mis à jour, le site et la TV restent en maintenance.
- En l'absence de valeur KV, le Worker renvoie une maintenance activée par défaut pour éviter une réouverture accidentelle.
- Le fichier statique `maintenance.json` reste un secours activé.
- Le rôle administrateur doit être attribué côté Supabase, dans `app_metadata`.
