# Cinevo — état de publication et critères de réouverture

Dernière vérification : 13 décembre 2026.

## Publié / appliqué en production
- La maintenance du site reste activée.
- La migration additive `create_public_catalog_projection` est appliquée.
- La vue `public.cinevo_catalog_public` expose uniquement les métadonnées du catalogue (18 colonnes) et ne contient aucun champ de lecture.
- La vue retourne actuellement 3 lignes.

## Préparé, mais non publié en production
- La branche `security/playback-separation-draft` contient les travaux de séparation de lecture et les tests.
- La PR #8 reste en brouillon et n'est pas fusionnée.
- La passerelle Edge Function de lecture n'est pas déployée.
- La table privée `cinevo_playback` n'est pas créée.

## Blocage juridique — en attente
Aucun justificatif de licence ou d'autorisation de diffusion n'a été vérifié pour le catalogue actuel. En conséquence :
- ne pas créer/copier les URL de lecture dans une table privée ;
- ne pas déployer ni activer la passerelle de lecture ;
- ne pas réactiver la lecture sur le site ou l'application TV ;
- conserver la maintenance.

Le statut « en attente » ne vaut pas autorisation de diffusion.

## Travaux techniques restant à terminer avant toute réouverture
1. Obtenir et vérifier les autorisations écrites couvrant les œuvres, territoires, supports et périodes concernés.
2. Migrer le site web et l'application TV vers la vue de métadonnées, sans exposer de source de lecture.
3. Remplacer les écritures administrateur directes par des opérations serveur authentifiées et contrôlées.
4. Reconcevoir l'association TV et le suivi des clics côté serveur, puis tester les politiques RLS.
5. Vérifier les permissions REST de `cinevo_catalog` : la table historique expose encore des colonnes de lecture via l'API publique. La vue publique seule ne supprime pas cette exposition.
6. Effectuer les tests d'intégration web, Android TV et appareils réels.
7. Après validation juridique et technique seulement : créer la table privée, déployer la passerelle et organiser la réouverture.

## Règle de publication
Aucun déploiement de fonctionnalité qui délivre ou facilite la lecture du catalogue ne doit avoir lieu avant validation documentée des droits. Les changements de sécurité indépendants de la lecture peuvent être publiés séparément après tests de non-régression.
