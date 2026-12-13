# Cinevo — publicités réelles et monétisation

## Décisions produit confirmées
- Le compte Free conserve l'accès à la lecture après une publicité.
- Sur Android TV, conserver la connexion e-mail/mot de passe comme solution de secours au code d'association.
- Ne jamais demander à l'utilisateur de cliquer sur une publicité pour débloquer la lecture. Le déblocage doit dépendre d'un événement publicitaire valide (par exemple une vidéo publicitaire récompensée terminée et confirmée par le fournisseur), jamais d'un clic.

## Objectif
Intégrer de vraies campagnes fournies par une régie publicitaire, avec mesure d'impressions et revenus éditeur. Aucun revenu n'est garanti : il dépend de l'acceptation du site/app, des droits sur les vidéos, du trafic réel, du remplissage publicitaire, des pays et des tarifs annonceurs.

## Piste recommandée à étudier en premier
### Web — Google Ad Manager / IMA SDK
- Pour les publicités vidéo avant lecture (pre-roll) et éventuellement les formats compatibles, étudier Google Interactive Media Ads (IMA) avec le lecteur web.
- Le lecteur doit demander une annonce à la régie, jouer le média publicitaire, puis reprendre le contenu.
- Pour les emplacements display du site, étudier séparément les produits display disponibles après validation du compte éditeur.
- L'intégration doit respecter les instructions officielles Google et les politiques éditeur.
- Ne pas supposer que l'inscription ou l'inventaire sera accepté : Google demande notamment des contenus conformes et, pour les annonces vidéo, des droits de monétisation détenus ou une autorisation écrite du titulaire des droits.

## Décisions et limites confirmées le 13/12/2026
- Le propriétaire indique ne pas disposer actuellement de licences/autorisation écrites pour les films et séries du catalogue.
- En conséquence, aucune publicité ne doit être demandée, affichée ou comptabilisée sur les pages de lecture, les fiches liées à ces contenus ou les flux vidéo concernés. Aucun tag publicitaire ne doit être injecté dans le lecteur ni dans l'application TV pour ce catalogue.
- Le parcours Free avec publicité récompensée est conservé comme objectif produit uniquement pour des contenus dont Cinevo aura préalablement obtenu les droits de diffusion ET de monétisation. Tant que cette condition n'est pas satisfaite, aucun déblocage de lecture ne doit être conditionné à une publicité sur les contenus actuels.
- La connexion Android TV par e-mail/mot de passe est conservée comme solution de secours au code d'association.
- Une monétisation séparée pourra être étudiée uniquement sur des pages éditoriales originales et légales, sans intégrer ni promouvoir des flux non autorisés. Aucune page de ce type n'a encore été validée.

## Conditions bloquantes avant activation
1. Confirmer que chaque film, épisode, bande-annonce ou vidéo est détenu par Cinevo ou couvert par une licence/autorisation écrite autorisant explicitement la monétisation publicitaire. Un lien de lecture accessible ne constitue pas une autorisation.
2. Préparer les pages publiques indispensables : présentation du service, contact, politique de confidentialité, politique cookies, conditions d'utilisation et informations éditeur.
3. Mettre en place une CMP/gestion du consentement adaptée à la France et au RGPD avant tout traceur publicitaire non essentiel. Conserver la preuve du choix de consentement et respecter le refus.
4. Créer le compte éditeur au nom de l'exploitant réel, compléter les informations de paiement et soumettre le domaine à la régie.
5. Tester en environnement de développement avec les tags de test officiels avant toute diffusion réelle.

## Règles anti-fraude
- Ne jamais cliquer sur ses propres annonces, demander aux proches de cliquer, acheter du trafic, simuler des impressions ou rémunérer les clics.
- Ne jamais promettre une récompense en échange d'un clic publicitaire.
- Le compteur de récompense doit être côté serveur, idempotent, limité en fréquence et déclenché uniquement par une preuve/notification fiable de la régie lorsque le format le permet.
- Ne jamais exposer de secrets de régie dans le JavaScript public ou dans l'application Android.
- Mesurer séparément les demandes d'annonces, impressions valides, lectures terminées, erreurs, remplissage et revenus rapportés par la régie. Ne pas inventer un revenu à partir du nombre de clics.

## Architecture proposée (à implémenter après validation éditeur)
- Web : module d'annonces isolé du lecteur, intégration IMA/VAST selon le produit effectivement accordé par la régie.
- API serveur : vérification des événements de récompense, protection contre le rejeu, plafonds de fréquence et journalisation minimale.
- Entitlements : le serveur accorde une fenêtre de lecture Free après validation de la récompense; l'interface ne peut pas s'accorder elle-même l'accès.
- Android TV : traiter séparément la compatibilité des SDK publicitaires TV et les conditions de la régie; ne pas réutiliser aveuglément le SDK web.
- Admin : tableau de bord des statistiques importées depuis la régie, sans jamais fabriquer les montants.

## Hors périmètre / non fait
- Aucun compte publicitaire créé, aucun contrat accepté, aucun identifiant de régie ni tag publicitaire ajouté.
- Aucun script publicitaire injecté dans le site, aucune publicité réelle diffusée.
- Aucun droit de monétisation n'ayant été confirmé pour le catalogue actuel, aucune publicité ne sera intégrée à ses pages/lecteurs.
- Aucun changement déployé en production.
- Ne pas retirer les anciennes URLs de lecture ni modifier les règles RLS pour ce chantier.

## Sources officielles à vérifier lors de l'intégration
- Google Ad Manager Partner Guidelines: https://support.google.com/admanager/answer/9059370
- Google IMA SDK: https://developers.google.com/interactive-media-ads
- Google Ad Exchange video eligibility: https://support.google.com/admanager/answer/2554762
- AdSense eligibility: https://support.google.com/adsense/answer/9724
- CNIL cookies and trackers: https://www.cnil.fr/fr/cookies-et-autres-traceurs/regles/cookies
