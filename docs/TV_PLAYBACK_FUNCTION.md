# Edge Function — cinevo-tv-playback

Draft source for `supabase/functions/cinevo-tv-playback/index.ts`.

## Contract

- Method: `POST`
- JWT verification: enabled (`verify_jwt = true`)
- Body: `{"catalog_id":"<cinevo_catalog.id>"}`
- Caller: signed-in Cinevo TV account.
- Authorization: validates the bearer token against Supabase Auth, then reads the current `cinevo_members.plan` using the server-side service key.
- Allowed plans: `premium` and `ultra`, matching the current Android TV `isTvAllowed` rule.
- Data: reads `cinevo_playback.playback_data` and strips 4K URLs for Premium while preserving 1080p/720p fallback; Ultra may receive all three quality variants. Filtering is recursive for nested episode objects.

## Required environment

Supabase Edge Function runtime variables: `SUPABASE_URL`, `SUPABASE_ANON_KEY`, and `SUPABASE_SERVICE_ROLE_KEY`. The service key is server-side only and must never be embedded in the web app or APK.

## Deployment prerequisites — not completed

1. Apply and verify the additive `cinevo_playback` migration in a staging environment.
2. Confirm the real `episodes` JSON shape and quality-map key names against staging data.
3. Add `[functions.cinevo-tv-playback]` with `verify_jwt = true` to project config.
4. Deploy this function to a staging project, test expired/missing JWT, free/Premium/Ultra users, unknown catalog IDs, and nested episode quality filtering.
5. Update web and Android TV clients to call this endpoint before removing their direct reads of legacy playback columns.

## Important scope

This first endpoint is TV-only because the current TV client explicitly restricts TV access to Premium/Ultra. It does not implement web playback, TV code pairing, admin writes, click counters, rate limiting, or signed/short-lived media URLs. It must not be deployed as a complete migration. Direct reads of `cinevo_catalog?select=*` remain active until all clients are migrated.

Source is a draft on the GitHub security branch only. It has not been deployed or run against production.

## Vérification de structure (lecture seule, production, 2026-12-13)

La requête d'introspection n'a retourné que des statistiques et noms de clés, aucune URL :
- 3 lignes dans le catalogue au moment du contrôle.
- 0 ligne avec des épisodes dans le champ `episodes`.
- 2 lignes avec les clés `4k`, `1080p` et `720p` dans `stream_sources`.
- 2 lignes ont un `streamUrl` dont le contenu commence par un objet JSON.
- Une autre ligne utilise donc un format différent (URL simple ou autre valeur).

Conséquence : la fonction a été renforcée pour analyser également les chaînes contenant un objet JSON avant de filtrer les qualités. Sans cela, une chaîne JSON aurait pu contourner le filtrage Premium. Les épisodes ne sont pas représentés dans les trois lignes actuelles ; la forme future des épisodes reste donc à tester sur des données de staging.

Cette introspection est un instantané de production et peut changer à mesure que le catalogue évolue. Aucun contenu de lecture n'a été affiché ni modifié.
