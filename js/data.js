/**
 * NOCTURNE — Catalogue de films et séries réels
 * Tous les programmes sont consultables librement sans inscription.
 */

window.NOCTURNE_AD_CONFIG = {
  // Mettez adsEnabled à true pour réactiver les coupures publicitaires sur l'Offre Gratuite
  adsEnabled: false,
  // Identifiant éditeur Google AdSense (ex. "ca-pub-1234567890123456")
  adsenseClientId: '',
  // URL de tag VAST (Google Ad Manager / IMA) pour les coupures vidéo de l'Offre Gratuite
  vastTagUrl: '',
  minAdsFreePlan: 5,
  skipDelaySeconds: 5,
  // Flux vidéo de démonstration libre de droits (remplacé par vos flux sous licence en production)
  demoStreamUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4'
};

window.NOCTURNE_TMDB_CONFIG = {
  // Renseignez une clé API TMDB (themoviedb.org) pour charger dynamiquement des milliers de films et séries réels
  apiKey: 'fb7f554719d35d6aaa90d0ff9259e0e0',
  language: 'fr-FR'
};

window.NOCTURNE_DB_CONFIG = {
  // Pour une vraie base de données sécurisée (PostgreSQL + Auth + RLS) :
  // Créez un projet gratuit sur supabase.com et renseignez votre URL et clé publique (anon)
  supabaseUrl: 'https://ubsvtzoitmlwdxtxenvn.supabase.co',
  supabaseAnonKey: 'sb_publishable_3FYWB64qv_PIRBcBWusr7g_YOk1Pr2A'
};

window.NOCTURNE_PAYMENT_CONFIG = {
  // Passez premiumAvailable à true et renseignez votre lien Stripe/PayPal en production le moment venu
  premiumAvailable: false,
  stripePremiumLink: ''
};

window.NOCTURNE_HOVOD_CONFIG = {
  // URL publique de votre instance Hovod (ex: https://vod.votre-domaine.com) ou laissez vide si vous collez des URLs complètes (/embed/{playbackId}, /watch/{playbackId} ou .m3u8)
  instanceUrl: '',
  // Endpoint proxy backend sécurisé (ex: Supabase Edge Function) pour appeler l'API privée Hovod (/v1/assets) sans jamais exposer votre clé secrète dans le navigateur
  apiProxyUrl: '',
  defaultQuality: 'auto'
};

window.NOCTURNE_CATALOG = [
  /* ==================== FILMS LIBRES DE DROITS (LECTURE RÉELLE) ==================== */
  {
    id: 'tears-of-steel',
    title: 'Tears of Steel',
    type: 'film',
    typeLabel: 'Film • Libre de droits (CC-BY)',
    year: 2012,
    duration: '12 min',
    rating: '12+',
    quality: '4K UHD • Libre de droits',
    genres: ['Science-Fiction', 'Action'],
    isNew: true,
    isTrending: true,
    director: 'Ian Hubert',
    cast: ['Derek de Lint', 'Sergio Hasselbaink', 'Vanja Rukavina'],
    poster: 'assets/posters/poster-abysse.jpg',
    backdrop: 'assets/posters/poster-abysse.jpg',
    streamUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4',
    synopsis:
      "À Amsterdam, dans un futur dystopique, un groupe de guerriers et de scientifiques tente de sauver le monde d'une armée de robots grâce à un souvenir décisif."
  },
  {
    id: 'sintel',
    title: 'Sintel',
    type: 'film',
    typeLabel: 'Film • Libre de droits (CC-BY)',
    year: 2010,
    duration: '15 min',
    rating: '10+',
    quality: '4K UHD • Libre de droits',
    genres: ['Fantastique', 'Action', 'Drame'],
    isNew: true,
    isTrending: true,
    director: 'Colin Levy',
    cast: ['Halina Reijn', 'Thom Hoffman'],
    poster: 'assets/posters/poster-couronne.jpg',
    backdrop: 'assets/posters/poster-couronne.jpg',
    streamUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4',
    synopsis:
      "Une jeune guerrière solitaire traverse montagnes et déserts à la recherche de Scales, un bébé dragon qu'elle a sauvé et perdu."
  },
  {
    id: 'elephants-dream',
    title: 'Elephants Dream',
    type: 'film',
    typeLabel: 'Film • Libre de droits (CC-BY)',
    year: 2006,
    duration: '11 min',
    rating: '12+',
    quality: '1080p Full HD',
    genres: ['Science-Fiction', 'Fantastique'],
    isNew: false,
    isTrending: false,
    director: 'Bassam Kurdali',
    cast: ['Cas Jansen', 'Tygo Gernandt'],
    poster: 'assets/posters/poster-opera.jpg',
    backdrop: 'assets/posters/poster-opera.jpg',
    streamUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4',
    synopsis:
      "Deux personnages explorent un monde mécanique labyrinthique et surréaliste où les frontières entre réalité et machine s'effacent."
  },
  /* ==================== FILMS RÉELS ==================== */
  {
    id: 'dune-deuxieme-partie',
    title: 'Dune : Deuxième Partie',
    type: 'film',
    typeLabel: 'Film',
    year: 2024,
    duration: '2h 46',
    rating: '12+',
    quality: '4K IMAX • Dolby Atmos',
    genres: ['Science-Fiction', 'Action', 'Drame'],
    isNew: true,
    isTrending: true,
    top10Rank: 1,
    continueProgress: 64,
    continueLabel: 'Il reste 59 min',
    director: 'Denis Villeneuve',
    cast: ['Timothée Chalamet', 'Zendaya', 'Rebecca Ferguson', 'Javier Bardem'],
    poster: 'assets/posters/poster-orbite.jpg',
    backdrop: 'assets/posters/poster-orbite.jpg',
    synopsis:
      "Paul Atréides s'unit à Chani et aux Fremen pour mener la révolte contre les conspirateurs qui ont détruit sa famille, tout en tentant d'empêcher un futur terrible que lui seul peut prévoir."
  },
  {
    id: 'oppenheimer',
    title: 'Oppenheimer',
    type: 'film',
    typeLabel: 'Film',
    year: 2023,
    duration: '3h 00',
    rating: '12+',
    quality: '4K HDR • IMAX',
    genres: ['Historique', 'Drame', 'Thriller'],
    isNew: true,
    isTrending: true,
    top10Rank: 2,
    continueProgress: 42,
    continueLabel: 'Il reste 1h 44',
    director: 'Christopher Nolan',
    cast: ['Cillian Murphy', 'Emily Blunt', 'Matt Damon', 'Robert Downey Jr.'],
    poster: 'assets/posters/poster-couronne.jpg',
    backdrop: 'assets/posters/poster-couronne.jpg',
    synopsis:
      "L'histoire vraie du physicien J. Robert Oppenheimer et de son rôle décisif dans le développement de la bombe atomique durant le projet Manhattan."
  },
  {
    id: 'john-wick-4',
    title: 'John Wick : Chapitre 4',
    type: 'film',
    typeLabel: 'Film',
    year: 2023,
    duration: '2h 49',
    rating: '16+',
    quality: '4K Dolby Vision • Atmos',
    genres: ['Action', 'Policier', 'Thriller'],
    isNew: true,
    isTrending: true,
    top10Rank: 3,
    director: 'Chad Stahelski',
    cast: ['Keanu Reeves', 'Donnie Yen', 'Bill Skarsgård', 'Laurence Fishburne'],
    poster: 'assets/posters/poster-cendre.jpg',
    backdrop: 'assets/posters/hero-eclipse.jpg',
    synopsis:
      "John Wick découvre un moyen de vaincre la Grande Table, mais avant de gagner sa liberté, il doit affronter un nouvel ennemi aux alliances planétaires."
  },
  {
    id: 'the-batman',
    title: 'The Batman',
    type: 'film',
    typeLabel: 'Film',
    year: 2022,
    duration: '2h 56',
    rating: '12+',
    quality: '4K HDR • Dolby Atmos',
    genres: ['Policier', 'Action', 'Thriller'],
    isNew: false,
    isTrending: true,
    top10Rank: 4,
    continueProgress: 75,
    continueLabel: 'Il reste 44 min',
    director: 'Matt Reeves',
    cast: ['Robert Pattinson', 'Zoë Kravitz', 'Paul Dano', 'Colin Farrell'],
    poster: 'assets/posters/hero-eclipse.jpg',
    backdrop: 'assets/posters/hero-eclipse.jpg',
    synopsis:
      "Lorsqu'un tueur s'en prend à l'élite de Gotham par une série d'énigmes macabres, Batman enquête dans les bas-fonds de la ville et découvre une corruption qui touche sa propre famille."
  },
  {
    id: 'parasite',
    title: 'Parasite',
    type: 'film',
    typeLabel: 'Film',
    year: 2019,
    duration: '2h 12',
    rating: '16+',
    quality: '4K HDR',
    genres: ['Thriller', 'Drame'],
    isNew: false,
    isTrending: true,
    top10Rank: 5,
    director: 'Bong Joon-ho',
    cast: ['Song Kang-ho', 'Lee Sun-kyun', 'Cho Yeo-jeong', 'Choi Woo-shik'],
    poster: 'assets/posters/poster-velours.jpg',
    backdrop: 'assets/posters/poster-velours.jpg',
    synopsis:
      "Toute la famille de Ki-taek est au chômage et s'intéresse de près au train de vie de la richissime famille Park, jusqu'à infiltrer leur demeure un par un."
  },
  {
    id: 'joker',
    title: 'Joker',
    type: 'film',
    typeLabel: 'Film',
    year: 2019,
    duration: '2h 02',
    rating: '16+',
    quality: '4K Dolby Vision',
    genres: ['Drame', 'Policier', 'Thriller'],
    isNew: false,
    isTrending: true,
    top10Rank: 6,
    director: 'Todd Phillips',
    cast: ['Joaquin Phoenix', 'Robert De Niro', 'Zazie Beetz'],
    poster: 'assets/posters/poster-opera.jpg',
    backdrop: 'assets/posters/poster-opera.jpg',
    synopsis:
      "Dans le Gotham des années 1980, Arthur Fleck, un comédien de stand-up raté et rejeté par la société, bascule peu à peu dans la folie et devient le Joker."
  },
  {
    id: 'blade-runner-2049',
    title: 'Blade Runner 2049',
    type: 'film',
    typeLabel: 'Film',
    year: 2017,
    duration: '2h 44',
    rating: '12+',
    quality: '4K HDR • Dolby Atmos',
    genres: ['Science-Fiction', 'Thriller'],
    isNew: false,
    isTrending: false,
    director: 'Denis Villeneuve',
    cast: ['Ryan Gosling', 'Harrison Ford', 'Ana de Armas'],
    poster: 'assets/posters/poster-abysse.jpg',
    backdrop: 'assets/posters/poster-abysse.jpg',
    synopsis:
      "En 2049, l'officier K, un Blade Runner, met au jour un secret enfoui depuis longtemps capable de plonger ce qu'il reste de la société dans le chaos."
  },
  {
    id: 'interstellar',
    title: 'Interstellar',
    type: 'film',
    typeLabel: 'Film',
    year: 2014,
    duration: '2h 49',
    rating: '10+',
    quality: '4K IMAX • HDR',
    genres: ['Science-Fiction', 'Drame'],
    isNew: false,
    isTrending: true,
    director: 'Christopher Nolan',
    cast: ['Matthew McConaughey', 'Anne Hathaway', 'Jessica Chastain'],
    poster: 'assets/posters/poster-orbite.jpg',
    backdrop: 'assets/posters/poster-orbite.jpg',
    synopsis:
      "Alors que la Terre devient inhabitable, un groupe d'explorateurs utilise une faille spatio-temporelle récemment découverte pour trouver une nouvelle planète pour l'humanité."
  },
  {
    id: 'inception',
    title: 'Inception',
    type: 'film',
    typeLabel: 'Film',
    year: 2010,
    duration: '2h 28',
    rating: '12+',
    quality: '4K HDR',
    genres: ['Science-Fiction', 'Action', 'Thriller'],
    isNew: false,
    isTrending: true,
    director: 'Christopher Nolan',
    cast: ['Leonardo DiCaprio', 'Marion Cotillard', 'Tom Hardy', 'Cillian Murphy'],
    poster: 'assets/posters/poster-neige.jpg',
    backdrop: 'assets/posters/poster-neige.jpg',
    synopsis:
      "Dom Cobb est un voleur expérimenté dans l'art périlleux de l'extraction : s'approprier les secrets les plus précieux enfouis au plus profond du subconscient."
  },
  {
    id: 'shutter-island',
    title: 'Shutter Island',
    type: 'film',
    typeLabel: 'Film',
    year: 2010,
    duration: '2h 18',
    rating: '12+',
    quality: '1080p Full HD',
    genres: ['Thriller', 'Policier', 'Drame'],
    isNew: false,
    isTrending: false,
    director: 'Martin Scorsese',
    cast: ['Leonardo DiCaprio', 'Mark Ruffalo', 'Ben Kingsley'],
    poster: 'assets/posters/poster-abysse.jpg',
    backdrop: 'assets/posters/poster-abysse.jpg',
    synopsis:
      "En 1954, le marshal Teddy Daniels et son coéquipier enquêtent sur la disparition d'une patiente dans un hôpital psychiatrique isolé sur une île."
  },

  /* ==================== SÉRIES RÉELLES ==================== */
  {
    id: 'severance',
    title: 'Severance',
    type: 'serie',
    typeLabel: 'Série',
    year: 2025,
    duration: '2 Saisons • 19 Épisodes',
    rating: '16+',
    quality: '4K Dolby Vision • Atmos',
    genres: ['Thriller', 'Science-Fiction', 'Drame'],
    isNew: true,
    isTrending: true,
    top10Rank: 7,
    continueProgress: 52,
    continueLabel: 'S2 E3 • Il reste 22 min',
    director: 'Ben Stiller',
    cast: ['Adam Scott', 'Britt Lower', 'Zach Cherry', 'John Turturro'],
    poster: 'assets/posters/poster-abysse.jpg',
    backdrop: 'assets/posters/poster-abysse.jpg',
    synopsis:
      "Chez Lumon Industries, les employés subissent une séparation chirurgicale entre leurs souvenirs professionnels et personnels. Mark découvre peu à peu la vérité sur son travail.",
    episodes: [
      { num: 'S2 • E1', title: 'Hello, Ms. Cobel', duration: '49 min' },
      { num: 'S2 • E2', title: 'Goodbye, Mrs. Selvig', duration: '47 min' },
      { num: 'S2 • E3', title: 'Who Is Alive?', duration: '52 min' }
    ]
  },
  {
    id: 'the-last-of-us',
    title: 'The Last of Us',
    type: 'serie',
    typeLabel: 'Série',
    year: 2025,
    duration: '2 Saisons • 16 Épisodes',
    rating: '16+',
    quality: '4K HDR • Dolby Atmos',
    genres: ['Drame', 'Action', 'Science-Fiction'],
    isNew: true,
    isTrending: true,
    top10Rank: 8,
    director: 'Craig Mazin & Neil Druckmann',
    cast: ['Pedro Pascal', 'Bella Ramsey', 'Gabriel Luna'],
    poster: 'assets/posters/poster-neige.jpg',
    backdrop: 'assets/posters/poster-neige.jpg',
    synopsis:
      "Vingt ans après la destruction de la civilisation moderne, Joel, un survivant endurci, est engagé pour escorter Ellie hors d'une zone de quarantaine oppressive.",
    episodes: [
      { num: 'S1 • E1', title: 'When You’re Lost in the Darkness', duration: '81 min' },
      { num: 'S1 • E2', title: 'Infected', duration: '53 min' },
      { num: 'S1 • E3', title: 'Long, Long Time', duration: '76 min' }
    ]
  },
  {
    id: 'house-of-the-dragon',
    title: 'House of the Dragon',
    type: 'serie',
    typeLabel: 'Série',
    year: 2024,
    duration: '2 Saisons • 18 Épisodes',
    rating: '16+',
    quality: '4K HDR • Dolby Atmos',
    genres: ['Historique', 'Fantastique', 'Drame'],
    isNew: true,
    isTrending: true,
    top10Rank: 9,
    director: 'Ryan Condal',
    cast: ['Emma D’Arcy', 'Matt Smith', 'Olivia Cooke', 'Rhys Ifans'],
    poster: 'assets/posters/poster-couronne.jpg',
    backdrop: 'assets/posters/poster-couronne.jpg',
    synopsis:
      "Deux cents ans avant les événements de Game of Thrones, la maison Targaryen est déchirée par une guerre de succession impitoyable pour le Trône de Fer.",
    episodes: [
      { num: 'S2 • E1', title: 'A Son for a Son', duration: '59 min' },
      { num: 'S2 • E2', title: 'Rhaenyra the Cruel', duration: '69 min' },
      { num: 'S2 • E3', title: 'The Burning Mill', duration: '66 min' }
    ]
  },
  {
    id: 'arcane',
    title: 'Arcane',
    type: 'serie',
    typeLabel: 'Série',
    year: 2024,
    duration: '2 Saisons • 18 Épisodes',
    rating: '12+',
    quality: '4K HDR • Dolby Atmos',
    genres: ['Action', 'Fantastique', 'Drame'],
    isNew: true,
    isTrending: true,
    top10Rank: 10,
    director: 'Christian Linke & Alex Yee',
    cast: ['Hailee Steinfeld', 'Ella Purnell', 'Kevin Alejandro'],
    poster: 'assets/posters/poster-velours.jpg',
    backdrop: 'assets/posters/poster-velours.jpg',
    synopsis:
      "Au milieu du conflit entre les cités jumelles de Piltover et Zaun, deux sœurs s'affrontent dans une guerre où s'opposent technologies magiques et convictions inconciliables.",
    episodes: [
      { num: 'S2 • E1', title: 'Heavy Is the Crown', duration: '41 min' },
      { num: 'S2 • E2', title: 'Watch It All Burn', duration: '40 min' }
    ]
  },
  {
    id: 'the-bear',
    title: 'The Bear',
    type: 'serie',
    typeLabel: 'Série',
    year: 2024,
    duration: '3 Saisons • 28 Épisodes',
    rating: '16+',
    quality: '4K HDR',
    genres: ['Drame'],
    isNew: false,
    isTrending: false,
    director: 'Christopher Storer',
    cast: ['Jeremy Allen White', 'Ayo Edebiri', 'Ebon Moss-Bachrach'],
    poster: 'assets/posters/poster-opera.jpg',
    backdrop: 'assets/posters/poster-opera.jpg',
    synopsis:
      "Un jeune chef issu de la haute gastronomie retourne à Chicago pour reprendre la sandwicherie familiale après le décès de son frère.",
    episodes: [
      { num: 'S3 • E1', title: 'Tomorrow', duration: '38 min' },
      { num: 'S3 • E2', title: 'Next', duration: '34 min' }
    ]
  },
  {
    id: 'succession',
    title: 'Succession',
    type: 'serie',
    typeLabel: 'Série',
    year: 2023,
    duration: '4 Saisons • 39 Épisodes',
    rating: '16+',
    quality: '4K HDR',
    genres: ['Drame'],
    isNew: false,
    isTrending: true,
    director: 'Jesse Armstrong',
    cast: ['Brian Cox', 'Jeremy Strong', 'Sarah Snook', 'Kieran Culkin'],
    poster: 'assets/posters/poster-couronne.jpg',
    backdrop: 'assets/posters/poster-couronne.jpg',
    synopsis:
      "La famille Roy contrôle l'un des plus grands conglomérats de médias au monde. Lorsque le patriarche envisage de se retirer, la lutte pour le pouvoir éclate.",
    episodes: [
      { num: 'S4 • E1', title: 'The Munsters', duration: '62 min' },
      { num: 'S4 • E2', title: 'Rehearsal', duration: '61 min' }
    ]
  },
  {
    id: 'stranger-things',
    title: 'Stranger Things',
    type: 'serie',
    typeLabel: 'Série',
    year: 2022,
    duration: '4 Saisons • 34 Épisodes',
    rating: '12+',
    quality: '4K Dolby Vision',
    genres: ['Science-Fiction', 'Fantastique', 'Thriller'],
    isNew: false,
    isTrending: true,
    director: 'Matt & Ross Duffer',
    cast: ['Millie Bobby Brown', 'Finn Wolfhard', 'David Harbour', 'Winona Ryder'],
    poster: 'assets/posters/poster-neige.jpg',
    backdrop: 'assets/posters/poster-neige.jpg',
    synopsis:
      "À Hawkins dans l'Indiana, la disparition d'un jeune garçon révèle un laboratoire gouvernemental secret, des forces surnaturelles et une jeune fille aux pouvoirs psychiques.",
    episodes: [
      { num: 'S4 • E1', title: 'The Hellfire Club', duration: '78 min' },
      { num: 'S4 • E2', title: 'Vecna’s Curse', duration: '77 min' }
    ]
  },
  {
    id: 'peaky-blinders',
    title: 'Peaky Blinders',
    type: 'serie',
    typeLabel: 'Série',
    year: 2022,
    duration: '6 Saisons • 36 Épisodes',
    rating: '16+',
    quality: '4K HDR',
    genres: ['Policier', 'Historique', 'Drame'],
    isNew: false,
    isTrending: false,
    director: 'Steven Knight',
    cast: ['Cillian Murphy', 'Paul Anderson', 'Helen McCrory'],
    poster: 'assets/posters/poster-cendre.jpg',
    backdrop: 'assets/posters/poster-cendre.jpg',
    synopsis:
      "Dans le Birmingham d'après-guerre, Tommy Shelby dirige le redoutable gang des Peaky Blinders et cherche à étendre son empire par tous les moyens.",
    episodes: [
      { num: 'S6 • E1', title: 'Black Day', duration: '58 min' },
      { num: 'S6 • E2', title: 'Black Shirt', duration: '57 min' }
    ]
  },
  {
    id: 'dark',
    title: 'Dark',
    type: 'serie',
    typeLabel: 'Série',
    year: 2020,
    duration: '3 Saisons • 26 Épisodes',
    rating: '16+',
    quality: '4K HDR',
    genres: ['Science-Fiction', 'Thriller', 'Drame'],
    isNew: false,
    isTrending: false,
    director: 'Baran bo Odar & Jantje Friese',
    cast: ['Louis Hofmann', 'Lisa Vicari', 'Oliver Masucci'],
    poster: 'assets/posters/poster-neige.jpg',
    backdrop: 'assets/posters/poster-neige.jpg',
    synopsis:
      "La disparition de deux enfants dans une petite ville allemande expose les doubles vies et les secrets enfouis de quatre familles liées à travers le temps.",
    episodes: [
      { num: 'S1 • E1', title: 'Secrets', duration: '51 min' },
      { num: 'S1 • E2', title: 'Mensonges', duration: '44 min' }
    ]
  },
  {
    id: 'breaking-bad',
    title: 'Breaking Bad',
    type: 'serie',
    typeLabel: 'Série',
    year: 2013,
    duration: '5 Saisons • 62 Épisodes',
    rating: '16+',
    quality: '4K UHD',
    genres: ['Policier', 'Drame', 'Thriller'],
    isNew: false,
    isTrending: true,
    director: 'Vince Gilligan',
    cast: ['Bryan Cranston', 'Aaron Paul', 'Anna Gunn', 'Bob Odenkirk'],
    poster: 'assets/posters/poster-cendre.jpg',
    backdrop: 'assets/posters/poster-cendre.jpg',
    synopsis:
      "Atteint d'un cancer du poumon inopérable, un professeur de chimie d'Albuquerque s'associe à un ancien élève pour assurer l'avenir financier de sa famille.",
    episodes: [
      { num: 'S1 • E1', title: 'Chute libre', duration: '58 min' },
      { num: 'S5 • E14', title: 'Ozymandias', duration: '47 min' }
    ]
  }
];
