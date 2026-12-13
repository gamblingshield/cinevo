/**
 * CINEVO — Configuration & Catalogue dynamique (Supabase + Studio Admin)
 */

window.NOCTURNE_AD_CONFIG = {
  // Mettez adsEnabled à true pour réactiver les coupures vidéo dans le lecteur
  adsEnabled: false,
  // Déverrouillage de la lecture (4 clics sur lien partenaire dans un nouvel onglet pour l'Offre Gratuite)
  adGateEnabled: true,
  adGateClicks: 4,
  // Renseignez vos liens directs partenaires / régie (ex: ['https://lien-partenaire-1...', 'https://...'])
  adGateLinks: [],
  // Identifiant éditeur Google AdSense (ex. "ca-pub-1234567890123456")
  adsenseClientId: '',
  // URL de tag VAST (Google Ad Manager / IMA) pour les coupures vidéo de l'Offre Gratuite
  vastTagUrl: '',
  minAdsFreePlan: 5,
  skipDelaySeconds: 5,
  // Flux de secours uniquement si aucune source n'est définie
  demoStreamUrl: ''
};

window.NOCTURNE_TMDB_CONFIG = {
  // Clé API TMDB (themoviedb.org) pour pré-remplir les fiches et bandes-annonces officielles
  apiKey: 'fb7f554719d35d6aaa90d0ff9259e0e0',
  language: 'fr-FR'
};

window.CINEVO_MAINTENANCE_API = 'https://snowy-sky-03d9cinevo-maintenance.laplucas71.workers.dev';

window.NOCTURNE_DB_CONFIG = {
  // Base de données Supabase (PostgreSQL + Auth + RLS)
  supabaseUrl: 'https://ubsvtzoitmlwdxtxenvn.supabase.co',
  supabaseAnonKey: 'sb_publishable_3FYWB64qv_PIRBcBWusr7g_YOk1Pr2A'
};

window.NOCTURNE_PAYMENT_CONFIG = {
  // Passez premiumAvailable à true et renseignez votre lien Stripe/PayPal en production le moment venu
  premiumAvailable: false,
  stripePremiumLink: ''
};

window.NOCTURNE_HOVOD_CONFIG = {
  // URL publique de votre instance Hovod (si utilisée)
  instanceUrl: '',
  apiProxyUrl: '',
  defaultQuality: 'auto'
};

// Catalogue de base vide : seuls vos vrais films et séries (Supabase / Studio Admin) sont affichés
window.NOCTURNE_CATALOG = [];
