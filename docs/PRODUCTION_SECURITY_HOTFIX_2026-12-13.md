# Addendum de sécurité production — 13 décembre 2026

## Correction appliquée

Migration Supabase appliquée : `restrict_catalog_select_to_public_metadata`.

- Retrait du privilège SELECT global sur `public.cinevo_catalog` pour `anon` et `authenticated`.
- Attribution du SELECT uniquement aux colonnes de métadonnées publiques :
  `id,title,type,typeLabel,year,duration,rating,quality,genres,isNew,isTrending,director,cast,poster,backdrop,synopsis,created_at,tmdb_id`.
- Les colonnes `streamUrl`, `episodes` et `stream_sources` ne sont plus lisibles par les rôles `anon` et `authenticated`.
- Vérification SQL post-migration : 0 colonne de lecture accordée en SELECT aux deux rôles.

## Impact client

Les versions web et Android TV qui utilisent encore `select=*` sur `cinevo_catalog` doivent être migrées vers `cinevo_catalog_public` avant réouverture. Les requêtes directes de lecture historiques ne doivent pas être rétablies.

## État restant

- La vue de métadonnées `cinevo_catalog_public` est appliquée en production.
- La maintenance reste activée.
- La passerelle de lecture et la table privée restent non déployées.
- Les droits de diffusion du catalogue ne sont pas documentés ni vérifiés.
- La PR #8 reste un brouillon non fusionné.
- Les migrations des clients, les endpoints d'administration et de pairage, ainsi que les tests d'intégration restent à terminer.

Cette correction protège l'API de lecture des sources, mais ne constitue pas une validation complète de la sécurité ni une autorisation de réouverture.
