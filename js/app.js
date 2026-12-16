/**
 * NOCTURNE — Application SPA Streaming
 * 4 étapes cohérentes : Accueil, Découverte, Inscription/Lecture, Choix de l'offre.
 */

(function () {
  const CUSTOM_CATALOG_KEY = 'cinevo_custom_catalog_v1';

  function loadCustomCatalog() {
    try {
      const raw = localStorage.getItem(CUSTOM_CATALOG_KEY);
      return raw ? JSON.parse(raw) : [];
    } catch {
      return [];
    }
  }

  function saveCustomCatalog(items) {
    try {
      localStorage.setItem(CUSTOM_CATALOG_KEY, JSON.stringify(items));
    } catch {
      // Ignore storage errors
    }
  }

  const CATALOG = [...loadCustomCatalog(), ...(window.NOCTURNE_CATALOG || [])];
  let releaseOrderIds = [];
  async function releaseDateRequest(method, payload, id) {
    const sb = getSupabaseConfig(); if (!sb) return null;
    const headers = { apikey: sb.key, 'Content-Type': 'application/json' };
    if (state.user?.accessToken) headers.Authorization = 'Bearer ' + state.user.accessToken;
    try {
      const base = sb.url + '/functions/v1/cinevo-release-dates';
      const url = method === 'GET' ? base + '?id=' + encodeURIComponent(id) : base;
      const res = await fetch(url, { method, headers, ...(payload ? { body: JSON.stringify(payload) } : {}) });
      const data = await res.json().catch(() => ({})); return res.ok ? data : null;
    } catch { return null; }
  }
  async function syncReleaseOrder() {
    const sb = getSupabaseConfig(); if (!sb) return;
    try {
      const res = await fetch(sb.url + '/functions/v1/cinevo-release-dates?action=order', { headers: { apikey: sb.key } });
      if (!res.ok) return; const data = await res.json();
      if (Array.isArray(data.ids)) { releaseOrderIds = data.ids; CATALOG.sort((a,b) => {
        const ai = releaseOrderIds.indexOf(a.id), bi = releaseOrderIds.indexOf(b.id);
        return (ai < 0 ? 999999 : ai) - (bi < 0 ? 999999 : bi);
      }); if (['decouverte','films','series'].includes(state.route)) renderPage(); }
    } catch { /* classement facultatif */ }
  }

  function getSupabaseConfig() {
    const cfg = window.NOCTURNE_DB_CONFIG || {};
    if (cfg.supabaseUrl && cfg.supabaseAnonKey) {
      return { url: cfg.supabaseUrl.replace(/\/+$/, ''), key: cfg.supabaseAnonKey };
    }
    return null;
  }

  async function supabaseRequestRaw(path, options = {}) {
    const sb = getSupabaseConfig();
    if (!sb) return { ok: false, status: 0, data: null, errorText: 'Configuration Supabase absente' };
    const headers = {
      apikey: sb.key,
      'Content-Type': 'application/json',
      Prefer: 'return=representation',
      ...(options.headers || {})
    };
    if (state.user?.accessToken) {
      headers.Authorization = `Bearer ${state.user.accessToken}`;
    } else if (sb.key.startsWith('eyJ')) {
      headers.Authorization = `Bearer ${sb.key}`;
    }
    try {
      const res = await fetch(`${sb.url}/rest/v1/${path}`, {
        ...options,
        headers
      });
      const text = await res.text();
      let data = null;
      try { data = text ? JSON.parse(text) : null; } catch { data = null; }
      return { ok: res.ok, status: res.status, data, errorText: text };
    } catch (err) {
      return { ok: false, status: 0, data: null, errorText: String(err?.message || err || 'Network error') };
    }
  }

  async function supabaseRequest(path, options = {}) {
    const res = await supabaseRequestRaw(path, options);
    return res.ok ? res.data : null;
  }

  function isMissingExtendedColumnError(res) {
    if (!res || (res.status !== 400 && res.status !== 404)) return false;
    const msg = String(res.errorText || '').toLowerCase();
    return (msg.includes('tmdb_id') || msg.includes('episodes'))
      && (msg.includes('does not exist') || msg.includes('pgrst204') || msg.includes('could not find') || msg.includes('unknown column'));
  }

  async function supabaseCatalogWrite(path, method, payload) {
    const res = await supabaseRequestRaw(path, {
      method,
      headers: { Prefer: 'return=representation' },
      body: JSON.stringify(payload)
    });
    if (res.ok) return res.data;
    if (isMissingExtendedColumnError(res) && ('episodes' in payload || 'tmdb_id' in payload)) {
      const { episodes: _e, tmdb_id: _t, ...fallback } = payload;
      const retry = await supabaseRequestRaw(path, {
        method,
        headers: { Prefer: 'return=representation' },
        body: JSON.stringify(fallback)
      });
      return retry.ok ? retry.data : null;
    }
    return null;
  }

  async function supabaseAuth(endpoint, payload) {
    const sb = getSupabaseConfig();
    if (!sb) return null;
    try {
      const res = await fetch(`${sb.url}/auth/v1/${endpoint}`, {
        method: 'POST',
        headers: {
          apikey: sb.key,
          'Content-Type': 'application/json'
        },
        body: JSON.stringify(payload)
      });
      const data = await res.json();
      return { ok: res.ok, data };
    } catch {
      return null;
    }
  }

  const LEGACY_TEST_IDS = new Set([
    'custom-1796822585789',
    'custom-1796823414297',
    'custom-1796824268555',
    'custom-1796824782062',
    'custom-1796825236983',
    'custom-1796825288825',
    'custom-1796825456185',
    'custom-1796825564611'
  ]);

  try {
    localStorage.removeItem('cinevo_deleted_ids_v1');
  } catch {
    // Ignore storage errors
  }

  let catalogSyncInFlight = false;
  async function syncCatalogFromSupabase() {
    if (catalogSyncInFlight) return;
    catalogSyncInFlight = true;
    try {
      const cleanedLocal = loadCustomCatalog().filter((c) => !LEGACY_TEST_IDS.has(c.id));
      const rows = await supabaseRequest('cinevo_catalog_public?select=*&order=created_at.desc');
      const seenKeys = new Set();
      const deduped = [];
      const addUnique = (item) => {
        if (!item || !item.title || LEGACY_TEST_IDS.has(item.id)) return;
        const key = `${String(item.title).trim().toLowerCase()}::${item.type || 'film'}`;
        if (seenKeys.has(key)) return;
        seenKeys.add(key);
        deduped.push(item);
      };

      if (Array.isArray(rows)) {
        const localById = new Map(cleanedLocal.map((i) => [i.id, i]));
        const prevSig = cleanedLocal.map((i) => `${i.id}:${i.title}:${i.streamUrl || ''}:${(i.episodes || []).length}:${i.clicks || 0}`).join('|');
        rows.forEach((row) => {
          const prev = localById.get(row.id);
          if ((row.episodes === undefined || row.episodes === null) && Array.isArray(prev?.episodes) && prev.episodes.length) {
            row.episodes = prev.episodes;
          }
          addUnique(row);
        });
        const nextSig = deduped.map((i) => `${i.id}:${i.title}:${i.streamUrl || ''}:${(i.episodes || []).length}:${i.clicks || 0}`).join('|');
        saveCustomCatalog(deduped);
        CATALOG.length = 0;
        CATALOG.push(...deduped, ...(window.NOCTURNE_CATALOG || []));
        if (prevSig !== nextSig) renderPage();
      } else {
        cleanedLocal.forEach(addUnique);
        saveCustomCatalog(deduped);
        CATALOG.length = 0;
        CATALOG.push(...deduped, ...(window.NOCTURNE_CATALOG || []));
      }
    } finally {
      catalogSyncInFlight = false;
    }
  }

  function startCatalogRealtime() {
    const sb = getSupabaseConfig();
    if (!sb || typeof WebSocket === 'undefined') return;
    let ws = null;
    let hbTimer = null;
    let debounceTimer = null;
    let refCounter = 1;

    const triggerSync = () => {
      clearTimeout(debounceTimer);
      debounceTimer = setTimeout(() => {
        syncCatalogFromSupabase().then(syncReleaseOrder);
      }, 120);
    };

    const connect = () => {
      try {
        const wsBase = sb.url.replace(/^http/, 'ws');
        ws = new WebSocket(`${wsBase}/realtime/v1/websocket?apikey=${encodeURIComponent(sb.key)}&vsn=1.0.0`);
        ws.onopen = () => {
          ws.send(JSON.stringify({
            topic: 'realtime:public:cinevo_catalog',
            event: 'phx_join',
            payload: {
              config: {
                broadcast: { self: false },
                presence: { key: '' },
                postgres_changes: [{ event: '*', schema: 'public', table: 'cinevo_catalog' }]
              }
            },
            ref: String(refCounter++)
          }));
          clearInterval(hbTimer);
          hbTimer = setInterval(() => {
            if (ws && ws.readyState === WebSocket.OPEN) {
              ws.send(JSON.stringify({ topic: 'phoenix', event: 'heartbeat', payload: {}, ref: String(refCounter++) }));
            }
          }, 25000);
          syncCatalogFromSupabase().then(syncReleaseOrder);
        };
        ws.onmessage = (evt) => {
          try {
            const msg = JSON.parse(evt.data);
            if (msg.event === 'postgres_changes') {
              triggerSync();
            }
          } catch {
            // Ignore malformed socket frames
          }
        };
        ws.onclose = () => {
          clearInterval(hbTimer);
          setTimeout(connect, 3000);
        };
        ws.onerror = () => {
          try { ws.close(); } catch {}
        };
      } catch {
        setTimeout(connect, 5000);
      }
    };

    connect();

    // Sur mobile et tablette, les navigateurs suspendent fréquemment les WebSockets
    // en arrière-plan. Un rafraîchissement périodique visible garantit la fraîcheur du catalogue.
    const isTouchLayout = () =>
      (window.matchMedia && (
        window.matchMedia('(pointer: coarse)').matches ||
        window.matchMedia('(max-width: 1024px)').matches
      ));

    let mobileSyncTimer = null;
    let mobileSyncInFlight = false;
    const refreshMobileContent = async () => {
      if (!isTouchLayout() || document.hidden || mobileSyncInFlight) return;
      mobileSyncInFlight = true;
      try {
        await syncCatalogFromSupabase();
        await syncReleaseOrder();
        await syncBannersFromSupabase();
      } catch (error) {
        console.warn('[Cinevo] Synchronisation mobile différée :', error);
      } finally {
        mobileSyncInFlight = false;
      }
    };

    const startMobileSync = () => {
      if (!isTouchLayout()) return;
      clearInterval(mobileSyncTimer);
      refreshMobileContent();
      mobileSyncTimer = setInterval(refreshMobileContent, 45000);
    };

    document.addEventListener('visibilitychange', () => {
      if (!document.hidden) {
        refreshMobileContent();
        if (ws && ws.readyState !== WebSocket.OPEN && ws.readyState !== WebSocket.CONNECTING) connect();
      }
    });
    window.addEventListener('pageshow', refreshMobileContent);
    window.addEventListener('focus', refreshMobileContent);
    window.addEventListener('online', () => {
      refreshMobileContent();
      if (!ws || ws.readyState === WebSocket.CLOSED) connect();
    });
    startMobileSync();
  }

  let supabaseMembersTableReady = true;
  const MEMBERS_SQL_SETUP = `CREATE TABLE IF NOT EXISTS public.cinevo_members (
  email TEXT PRIMARY KEY,
  name TEXT,
  role TEXT DEFAULT 'member',
  plan TEXT DEFAULT 'free',
  created_at TIMESTAMPTZ DEFAULT now()
);
ALTER TABLE public.cinevo_members ENABLE ROW LEVEL SECURITY;
CREATE POLICY "Allow anon read members" ON public.cinevo_members FOR SELECT USING (true);
CREATE POLICY "Allow anon insert members" ON public.cinevo_members FOR INSERT WITH CHECK (true);
CREATE POLICY "Allow anon update members" ON public.cinevo_members FOR UPDATE USING (true);
CREATE POLICY "Allow anon delete members" ON public.cinevo_members FOR DELETE USING (true);
INSERT INTO public.cinevo_members (email, name, role, plan, created_at)
SELECT email, COALESCE(raw_user_meta_data->>'name', split_part(email, '@', 1)), 'member', 'free', created_at
FROM auth.users
ON CONFLICT (email) DO NOTHING;`;

  async function upsertMemberToSupabase(account) {
    if (!account?.email || !supabaseMembersTableReady) return false;
    const sb = getSupabaseConfig();
    if (!sb) return false;
    const emailKey = String(account.email).trim().toLowerCase();
    const payload = {
      email: emailKey,
      name: account.name || emailKey.split('@')[0],
      role: account.role || 'member',
      plan: account.plan || 'free'
    };
    const hdrs = {
      apikey: sb.key,
      Authorization: `Bearer ${sb.key}`,
      'Content-Type': 'application/json',
      Prefer: 'return=representation'
    };
    try {
      const patchRes = await fetch(`${sb.url}/rest/v1/cinevo_members?email=eq.${encodeURIComponent(emailKey)}`, {
        method: 'PATCH',
        headers: hdrs,
        body: JSON.stringify({ name: payload.name, role: payload.role, plan: payload.plan })
      });
      if (patchRes.ok) {
        const patched = await patchRes.json().catch(() => []);
        if (Array.isArray(patched) && patched.length > 0) return true;
      }
      const postRes = await fetch(`${sb.url}/rest/v1/cinevo_members`, {
        method: 'POST',
        headers: { ...hdrs, Prefer: 'resolution=merge-duplicates,return=representation' },
        body: JSON.stringify(payload)
      });
      return postRes.ok;
    } catch {
      return false;
    }
  }

  async function syncMembersFromSupabase() {
    const sb = getSupabaseConfig();
    if (!sb) return;
    try {
      const res = await fetch(`${sb.url}/rest/v1/cinevo_members?select=*&order=created_at.desc`, {
        headers: {
          apikey: sb.key,
          Authorization: `Bearer ${sb.key}`
        }
      });
      if (res.status === 404) {
        supabaseMembersTableReady = false;
        return;
      }
      if (!res.ok) return;
      supabaseMembersTableReady = true;
      const rows = await res.json();
      if (!Array.isArray(rows)) return;
      const local = loadAccounts();
      const map = new Map();
      local.forEach((a) => {
        if (a?.email) map.set(a.email.toLowerCase(), a);
      });
      rows.forEach((r) => {
        if (!r?.email) return;
        const key = String(r.email).trim().toLowerCase();
        const prev = map.get(key) || {};
        map.set(key, {
          ...prev,
          email: key,
          name: r.name || prev.name || key.split('@')[0],
          role: key === DEFAULT_PREMIUM_ACCOUNT.email ? 'admin' : (r.role || prev.role || 'member'),
          plan: r.plan || prev.plan || (key === DEFAULT_PREMIUM_ACCOUNT.email ? 'premium' : 'free')
        });
      });
      localStorage.setItem(ACCOUNTS_KEY, JSON.stringify([...map.values()]));
      if (state.user?.email) {
        const syncedSelf = map.get(String(state.user.email).trim().toLowerCase());
        if (syncedSelf && (syncedSelf.plan !== state.user.plan || syncedSelf.role !== state.user.role)) {
          state.user = ensureUserProfiles({ ...state.user, plan: syncedSelf.plan, role: syncedSelf.role });
          try {
            localStorage.setItem(STORAGE_KEY, JSON.stringify(state.user));
          } catch {
            // Ignore storage errors
          }
          renderAuthHeader();
          if (state.route !== 'comptes') renderPage();
        }
      }
      if (state.route === 'comptes') renderAccountsAdminPage();
    } catch {
      // Ignore network errors
    }
  }

  async function hashPassword(pwd) {
    try {
      if (window.crypto?.subtle) {
        const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(pwd));
        return Array.from(new Uint8Array(buf))
          .map((b) => b.toString(16).padStart(2, '0'))
          .join('');
      }
    } catch {
      // Fallback if subtle crypto unavailable
    }
    return `h_${btoa(pwd)}`;
  }

  const STORAGE_KEY = 'nocturne_user_v1';
  const ACCOUNTS_KEY = 'nocturne_accounts_v1';
  const TRACKER_KEY = 'nocturne_tracker_v1';

  const DEFAULT_PREMIUM_ACCOUNT = {
    name: 'Lucas',
    email: 'premium@cinevo.fr',
    password: 'cinevo2026',
    role: 'admin',
    plan: 'ultra',
    screens: ['Cet appareil (Navigateur actif)'],
    profiles: [
      { id: 'p1', name: 'Lucas', color: 'linear-gradient(135deg, #e01b24, #5e0e1e)', wallpaper: 'eclipse' },
      { id: 'p2', name: 'Camille', color: 'linear-gradient(135deg, #9b1b30, #2b0710)', wallpaper: 'abysse' }
    ],
    activeProfileId: 'p1'
  };

  function loadAccounts() {
    let list = [];
    try {
      const raw = localStorage.getItem(ACCOUNTS_KEY);
      if (raw) list = JSON.parse(raw);
    } catch {
      list = [];
    }
    list = list
      .filter((a) => a.email.toLowerCase() !== 'premium@nocturne.fr')
      .map((a) =>
        a.email.toLowerCase() === DEFAULT_PREMIUM_ACCOUNT.email ? { ...a, role: 'admin' } : a
      );
    if (!list.some((a) => a.email.toLowerCase() === DEFAULT_PREMIUM_ACCOUNT.email)) {
      list = [DEFAULT_PREMIUM_ACCOUNT, ...list];
    }
    return list;
  }

  function saveAccountRecord(account) {
    const accounts = loadAccounts();
    const idx = accounts.findIndex((a) => a.email.toLowerCase() === account.email.toLowerCase());
    if (idx >= 0) accounts[idx] = { ...accounts[idx], ...account };
    else accounts.push(account);
    try {
      localStorage.setItem(ACCOUNTS_KEY, JSON.stringify(accounts));
    } catch {
      // Ignore storage errors
    }
    upsertMemberToSupabase(account);
  }

  function loadTracker() {
    try {
      const raw = localStorage.getItem(TRACKER_KEY);
      if (raw) return JSON.parse(raw);
    } catch {
      // Ignore storage errors
    }
    return {
      visits: 0,
      pageViews: 0,
      watchClicks: 0,
      titleHits: {
        'Dune : Deuxième Partie': 14,
        Oppenheimer: 11,
        'The Batman': 9,
        Severance: 7,
        'Breaking Bad': 5
      }
    };
  }

  function saveTracker(data) {
    try {
      localStorage.setItem(TRACKER_KEY, JSON.stringify(data));
    } catch {
      // Ignore storage errors
    }
  }

  const tracker = loadTracker();
  tracker.visits += 1;
  tracker.pageViews += 1;
  saveTracker(tracker);

  function trackEvent(type, itemTitle) {
    if (type === 'page') tracker.pageViews += 1;
    if (type === 'watch') tracker.watchClicks += 1;
    if (itemTitle) {
      tracker.titleHits[itemTitle] = (tracker.titleHits[itemTitle] || 0) + 1;
    }
    saveTracker(tracker);
  }

  function getTopTrackedList(limit = 5) {
    const entries = Object.entries(tracker.titleHits || {});
    entries.sort((a, b) => b[1] - a[1]);
    return entries.slice(0, limit).map(([title, count]) => {
      const item = CATALOG.find((c) => c.title === title) || CATALOG[0];
      return { item, title, count };
    });
  }

  const state = {
    route: 'accueil', // 'accueil' | 'films' | 'series' | 'decouverte'
    discoverKind: 'all', // 'all' | 'film' | 'serie' | 'new' | 'trending'
    discoverGenre: 'Tous',
    discoverPlatform: 'Toutes',
    discoverSort: 'recent', // 'recent' | 'rating' | 'alpha'
    user: loadUser(),
    pendingWatchItem: null,
    isPlaying: false
  };

  const STREAMING_PLATFORMS = [
    { id: 'Netflix', label: 'Netflix', logo: 'assets/platforms/netflix.png' },
    { id: 'Prime Video', label: 'Prime Video', logo: 'assets/platforms/prime.png' },
    { id: 'Disney+', label: 'Disney+', logo: 'assets/platforms/disney.png' },
    { id: 'Apple TV+', label: 'Apple TV+', logo: 'assets/platforms/appletv.png' },
    { id: 'Max (HBO)', label: 'Max', logo: 'assets/platforms/max.png' },
    { id: 'Paramount+', label: 'Paramount+', logo: 'assets/platforms/paramount.png' },
    { id: 'Canal+', label: 'Canal+', logo: 'assets/platforms/canal.png' },
    { id: 'OCS', label: 'OCS', logo: 'assets/platforms/ocs.png' },
    { id: 'TF1+', label: 'TF1+', logo: 'assets/platforms/tf1plus.png' },
    { id: 'M6+', label: 'M6+', logo: 'assets/platforms/m6plus.png' },
    { id: 'France.tv', label: 'France.tv', logo: 'assets/platforms/francetv.png' },
    { id: 'Arte', label: 'Arte', logo: 'assets/platforms/arte.png' },
    { id: 'Crunchyroll', label: 'Crunchyroll', logo: 'assets/platforms/crunchyroll.png' },
    { id: 'Anime Digital Network', label: 'ADN', logo: 'assets/platforms/adn.png' },
    { id: 'MUBI', label: 'MUBI', logo: 'assets/platforms/mubi.png' },
    { id: 'Rakuten TV', label: 'Rakuten TV', logo: 'assets/platforms/rakuten.png' },
    {
      id: 'Cinevo Original',
      label: 'Cinevo',
      logo: 'assets/cinevo-logo.svg'
    }
  ];

  function getItemPlatform(item) {
    return String(item?.typeLabel || '').split('•')[1]?.trim() || 'Cinevo Original';
  }

  function renderPlatformMark(platformName) {
    const p = STREAMING_PLATFORMS.find((x) => x.id.toLowerCase() === String(platformName || '').toLowerCase());
    if (p?.logo) {
      return `<span class="platform-mark"><img src="${p.logo}" alt="${escapeHtml(p.label)}" loading="lazy" /></span>`;
    }
    if (p?.svg) {
      return `<span class="platform-mark" style="background:#E01B24; color:#fff;">${p.svg}</span>`;
    }
    const abbr = (platformName || 'C').slice(0, 2).toUpperCase();
    return `<span class="platform-mark" style="background:#E01B24; color:#ffffff;">${escapeHtml(abbr)}</span>`;
  }

  function renderPlatformHubHtml(activePlatform) {
    return `
      <section class="platform-hub-section">
        <div class="row-header" style="margin-bottom:0.75rem;">
          <h2 class="row-title" style="font-size:1.15rem;"><span class="row-title-accent"></span>Plateformes de streaming</h2>
          ${activePlatform !== 'Toutes' ? `<button type="button" class="btn btn-ghost btn-sm" data-platform-pick="Toutes" style="font-size:0.82rem;">Tout afficher</button>` : ''}
        </div>
        <div class="platform-hub-track">
          <button type="button" class="platform-logo-pill ${activePlatform === 'Toutes' ? 'active' : ''}" data-platform-pick="Toutes">
            <span class="platform-mark" style="background:linear-gradient(135deg, #E01B24, #6b0f1a); color:#fff;">★</span>
            <span>Toutes</span>
          </button>
          ${STREAMING_PLATFORMS.map(
            (p) => `
            <button type="button" class="platform-logo-pill ${activePlatform === p.id ? 'active' : ''}" data-platform-pick="${escapeHtml(p.id)}">
              ${p.logo ? `<span class="platform-mark"><img src="${p.logo}" alt="${escapeHtml(p.label)}" loading="lazy" /></span>` : `<span class="platform-mark" style="background:#E01B24; color:#fff;">${p.svg}</span>`}
              <span>${escapeHtml(p.label)}</span>
            </button>
          `
          ).join('')}
        </div>
      </section>
    `;
  }

  function loadUser() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) return null;
      const parsed = JSON.parse(raw);
      if (parsed?.email?.toLowerCase() === DEFAULT_PREMIUM_ACCOUNT.email) {
        parsed.role = 'admin';
      }
      return parsed;
    } catch {
      return null;
    }
  }

  const PROFILE_COLORS = [
    'linear-gradient(135deg, #e01b24, #5e0e1e)',
    'linear-gradient(135deg, #9b1b30, #2b0710)',
    'linear-gradient(135deg, #c84b31, #4a151b)',
    'linear-gradient(135deg, #7c1d3a, #1d1128)',
    'linear-gradient(135deg, #b91c2c, #181822)'
  ];

  function ensureUserProfiles(user) {
    if (!user) return null;
    if (!Array.isArray(user.profiles) || !user.profiles.length) {
      const baseName = user.name || (user.email ? user.email.split('@')[0] : 'Membre');
      user.profiles = [{ id: 'p1', name: baseName, color: PROFILE_COLORS[0] }];
    }
    if (!user.activeProfileId || !user.profiles.some((p) => p.id === user.activeProfileId)) {
      user.activeProfileId = user.profiles[0].id;
    }
    return user;
  }

  function getActiveProfile() {
    if (!state.user) return null;
    ensureUserProfiles(state.user);
    return state.user.profiles.find((p) => p.id === state.user.activeProfileId) || state.user.profiles[0];
  }

  function saveUser(user) {
    state.user = ensureUserProfiles(user);
    try {
      if (state.user) {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(state.user));
        saveAccountRecord(state.user);
      } else {
        localStorage.removeItem(STORAGE_KEY);
      }
    } catch {
      // Ignore storage quota errors
    }
    renderAuthHeader();
  }

  const appRoot = document.getElementById('appRoot');
  const modalRoot = document.getElementById('modalRoot');
  const siteHeader = document.getElementById('siteHeader');
  const searchOverlay = document.getElementById('searchOverlay');
  const searchInput = document.getElementById('searchInput');
  const searchResults = document.getElementById('searchResults');
  const mobileNavDrawer = document.getElementById('mobileNavDrawer');
  const mobileMenuBtn = document.getElementById('mobileMenuBtn');

  /* ========================================================================
     Navigation & Header Scroll
     ======================================================================== */

  window.addEventListener('scroll', () => {
    siteHeader.classList.toggle('scrolled', window.scrollY > 24);
  });

  function setRoute(route) {
    const allowed = ['accueil', 'films', 'series', 'tvlive', 'favoris', 'notifications', 'profil', 'parametres', 'admin', 'comptes'];
    state.route = allowed.includes(route) ? route : 'accueil';
    if (['profil', 'parametres', 'admin', 'comptes'].includes(state.route) && !state.user) {
      state.route = 'accueil';
      openAuthModal('login');
      return;
    }
    if ((state.route === 'admin' || state.route === 'comptes') && state.user?.role !== 'admin') {
      state.route = 'accueil';
    }
    trackEvent('page');
    if (state.route === 'films') state.discoverKind = 'film';
    else if (state.route === 'series') state.discoverKind = 'serie';

    document.querySelectorAll('[data-nav]').forEach((el) => {
      el.classList.toggle('active', el.getAttribute('data-nav') === route);
    });

    if (!mobileNavDrawer.hidden) {
      mobileNavDrawer.hidden = true;
      mobileMenuBtn.setAttribute('aria-expanded', 'false');
    }

    window.scrollTo({ top: 0, behavior: 'smooth' });
    renderPage();
  }

  document.addEventListener('click', (e) => {
    const navEl = e.target.closest('[data-nav]');
    if (navEl) {
      e.preventDefault();
      setRoute(navEl.getAttribute('data-nav'));
      return;
    }

    const favBtn = e.target.closest('[data-toggle-fav]');
    if (favBtn) {
      e.stopPropagation();
      const itemId = favBtn.getAttribute('data-toggle-fav');
      if (itemId) {
        toggleFavorite(itemId);
        renderPage();
      }
      return;
    }

    const removeCwBtn = e.target.closest('[data-remove-cw]');
    if (removeCwBtn) {
      e.stopPropagation();
      const itemId = removeCwBtn.getAttribute('data-remove-cw');
      const epNum = removeCwBtn.getAttribute('data-remove-cw-ep') || null;
      if (itemId) {
        removeWatchHistoryEntry(itemId, epNum);
        renderPage();
      }
      return;
    }

    const cardEl = e.target.closest('[data-item-id]');
    if (cardEl && !e.target.closest('[data-quick-watch]') && !e.target.closest('[data-toggle-fav]')) {
      if (cardEl.closest('[data-was-dragged="1"]')) return;
      const item = CATALOG.find((i) => i.id === cardEl.getAttribute('data-item-id'));
      if (item) openDetailModal(item);
      return;
    }

    const watchBtn = e.target.closest('[data-quick-watch]');
    if (watchBtn) {
      if (watchBtn.closest('[data-was-dragged="1"]')) return;
      e.stopPropagation();
      const item = CATALOG.find((i) => i.id === watchBtn.getAttribute('data-quick-watch'));
      const resumeEpNum = watchBtn.getAttribute('data-resume-ep');
      const epObj = resumeEpNum && Array.isArray(item?.episodes)
        ? item.episodes.find((ep) => ep.num === resumeEpNum) || null
        : (item?.episodes?.[0] || null);
      if (item) handleWatchRequest(item, epObj);
    }
  });

  mobileMenuBtn.addEventListener('click', () => {
    const isOpen = !document.body.classList.contains('sidebar-open');
    document.body.classList.toggle('sidebar-open', isOpen);
    mobileMenuBtn.setAttribute('aria-expanded', String(isOpen));
  });

  document.getElementById('sidebarBackdrop')?.addEventListener('click', () => {
    document.body.classList.remove('sidebar-open');
    mobileMenuBtn.setAttribute('aria-expanded', 'false');
  });

  document.getElementById('sidebar')?.addEventListener('click', (e) => {
    if (e.target.closest('[data-nav], button')) {
      document.body.classList.remove('sidebar-open');
      mobileMenuBtn.setAttribute('aria-expanded', 'false');
    }
  });

  /* Boutons Se connecter / Inscription (aucun abonnement requis) */

  /* ========================================================================
     Header Auth Slot
     ======================================================================== */

  function getProfileAvatarStyle(profile) {
    if (profile?.customPhoto) {
      return `background-image: url('${profile.customPhoto}'); background-size: cover; background-position: center;`;
    }
    if (profile?.wallpaper) {
      const wp = PROFILE_WALLPAPERS.find((w) => w.id === profile.wallpaper);
      if (wp) return `background-image: url('${wp.src}'); background-size: cover; background-position: center;`;
    }
    return `background: ${profile?.color || 'var(--crimson)'};`;
  }

  function hasPremiumFeatures() {
    return Boolean(state.user);
  }

  function hasUltraFeatures() {
    return Boolean(state.user);
  }

  function hasProfileImage(profile) {
    return Boolean(profile?.customPhoto || profile?.wallpaper);
  }

  function renderAuthHeader() {
    const slot = document.getElementById('authHeaderSlot');
    if (!state.user) {
      slot.innerHTML = `
        <div class="auth-header-btns">
          <button class="btn btn-ghost btn-sm" id="headerLoginBtn">Se connecter</button>
          <button class="btn btn-primary btn-sm" id="headerRegisterBtn">Inscription</button>
        </div>
      `;
      document.getElementById('headerLoginBtn').addEventListener('click', () => {
        state.pendingWatchItem = null;
        openAuthModal('login');
      });
      document.getElementById('headerRegisterBtn').addEventListener('click', () => {
        state.pendingWatchItem = null;
        openAuthModal('register');
      });
    } else {
      ensureUserProfiles(state.user);
      const activeProfile = getActiveProfile();
      const displayName = activeProfile?.name || state.user.name || 'Membre';
      const initial = displayName.charAt(0).toUpperCase();
      const planLabel = state.user.role === 'admin' ? 'Admin' : 'Membre';
      const avatarStyle = getProfileAvatarStyle(activeProfile);
      const otherProfiles = state.user.profiles.filter((p) => p.id !== activeProfile.id);

      slot.innerHTML = `
        <div class="user-menu-wrap" id="userMenuWrap">
          <button class="user-pill" id="userAccountBtn" aria-expanded="false" title="Menu du profil">
            <span class="user-avatar" style="${avatarStyle}">${hasProfileImage(activeProfile) ? '' : escapeHtml(initial)}</span>
            <span class="user-meta">
              <span class="user-name">${escapeHtml(displayName)}</span>
              <span class="user-plan-tag">${planLabel}</span>
            </span>
            <svg class="user-pill-chevron" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">
              <polyline points="6 9 12 15 18 9"></polyline>
            </svg>
          </button>

          <div class="user-dropdown" id="userDropdown" hidden>
            <div class="user-dd-header">
              <span class="user-avatar" style="width:36px; height:36px; font-size:0.95rem; ${avatarStyle}">${hasProfileImage(activeProfile) ? '' : escapeHtml(initial)}</span>
              <div style="min-width:0;">
                <div style="font-family:var(--font-display); font-weight:700; font-size:0.92rem; color:#fff; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escapeHtml(displayName)}</div>
                <div style="font-size:0.74rem; color:var(--text-muted); white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escapeHtml(state.user.email)}</div>
              </div>
            </div>
            <div class="user-dropdown-divider"></div>
            ${
              otherProfiles.length
                ? `
              <div class="user-dd-section-label">Changer de profil</div>
              ${otherProfiles
                .map(
                  (p) => `
                <button class="user-dropdown-item" data-dd-switch="${p.id}">
                  <span class="user-avatar" style="width:24px; height:24px; font-size:0.7rem; ${getProfileAvatarStyle(p)}">${hasProfileImage(p) ? '' : escapeHtml(p.name.charAt(0).toUpperCase())}</span>
                  <span>${escapeHtml(p.name)}</span>
                </button>
              `
                )
                .join('')}
              <div class="user-dropdown-divider"></div>
            `
                : ''
            }
            <button class="user-dropdown-item" data-dd-route="profil">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/></svg>
              <span>Mon Profil</span>
            </button>
            <button class="user-dropdown-item" data-dd-route="parametres">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 0 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 0 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 0 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 0 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>
              <span>Paramètres</span>
            </button>
            ${
              state.user.role === 'admin'
                ? `
            <button class="user-dropdown-item" data-dd-route="admin" style="color:#ffd984;">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="3" width="18" height="18" rx="2"/><line x1="12" y1="8" x2="12" y2="16"/><line x1="8" y1="12" x2="16" y2="12"/></svg>
              <span>Studio Admin (Ajouter)</span>
            </button>
            <button class="user-dropdown-item" data-dd-route="comptes" style="color:#ffd984;">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
              <span>Comptes inscrits</span>
            </button>
            `
                : ''
            }
            <div class="user-dropdown-divider"></div>
            <button class="user-dropdown-item" id="ddLogoutBtn" style="color:#ff8596;">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><polyline points="16 17 21 12 16 7"/><line x1="21" y1="12" x2="9" y2="12"/></svg>
              <span>Se déconnecter</span>
            </button>
          </div>
        </div>
      `;

      const accountBtn = document.getElementById('userAccountBtn');
      const dropdown = document.getElementById('userDropdown');

      accountBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        const isHidden = dropdown.hidden;
        dropdown.hidden = !isHidden;
        accountBtn.setAttribute('aria-expanded', String(isHidden));
      });

      document.addEventListener(
        'click',
        (e) => {
          const wrap = document.getElementById('userMenuWrap');
          const dd = document.getElementById('userDropdown');
          if (wrap && dd && !dd.hidden && !wrap.contains(e.target)) {
            dd.hidden = true;
            accountBtn.setAttribute('aria-expanded', 'false');
          }
        },
        { once: false }
      );

      slot.querySelectorAll('[data-dd-switch]').forEach((btn) => {
        btn.addEventListener('click', () => {
          saveUser({ ...state.user, activeProfileId: btn.getAttribute('data-dd-switch') });
          if (state.route === 'profil') renderProfilePage();
        });
      });

      slot.querySelectorAll('[data-dd-route]').forEach((btn) => {
        btn.addEventListener('click', () => {
          dropdown.hidden = true;
          setRoute(btn.getAttribute('data-dd-route'));
        });
      });

      document.getElementById('ddLogoutBtn').addEventListener('click', () => {
        saveUser(null);
        setRoute('accueil');
      });
    }
  }

  /* ========================================================================
     Netflix-Style Expandable Search Bar
     ======================================================================== */

  const netflixSearch = document.getElementById('netflixSearch');
  const searchToggleBtn = document.getElementById('searchToggleBtn');
  const searchCloseBtn = document.getElementById('searchCloseBtn');
  const searchResultsLabel = document.getElementById('searchResultsLabel');

  function openSearchBar() {
    netflixSearch.classList.add('open');
    searchCloseBtn.hidden = false;
    searchInput.focus();
  }

  function closeSearchBar() {
    netflixSearch.classList.remove('open');
    searchInput.value = '';
    searchCloseBtn.hidden = true;
    searchOverlay.hidden = true;
  }

  searchToggleBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    if (!netflixSearch.classList.contains('open')) {
      openSearchBar();
    } else {
      searchInput.focus();
    }
  });

  searchCloseBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    closeSearchBar();
  });

  document.addEventListener('click', (e) => {
    if (
      netflixSearch.classList.contains('open') &&
      !netflixSearch.contains(e.target) &&
      !searchOverlay.contains(e.target) &&
      !searchInput.value.trim()
    ) {
      closeSearchBar();
    }
  });

  searchInput.addEventListener('input', (e) => {
    const val = e.target.value;
    if (!val.trim()) {
      searchOverlay.hidden = true;
      return;
    }
    searchOverlay.hidden = false;
    renderSearchResults(val);
  });

  function normalizeSearch(str) {
    return String(str ?? '')
      .normalize('NFD')
      .replace(/[\u0300-\u036f]/g, '')
      .toLowerCase()
      .trim();
  }

  function renderSearchResults(query) {
    const q = normalizeSearch(query);
    if (!q) {
      searchOverlay.hidden = true;
      searchResults.innerHTML = '';
      return;
    }

    const matches = CATALOG.filter((item) => {
      if (!item || typeof item !== 'object') return false;
      const genres = Array.isArray(item.genres)
        ? item.genres
        : (typeof item.genres === 'string' ? item.genres.split(/[,|]/) : []);
      const searchableFields = [
        item.title,
        item.original_title,
        item.name,
        item.director,
        item.overview,
        item.description,
        item.year,
        item.type,
        ...genres
      ];
      return searchableFields.some((value) => normalizeSearch(value).includes(q));
    }).sort((a, b) => (Number(b.year) || 0) - (Number(a.year) || 0));

    searchResultsLabel.textContent = matches.length
      ? `${matches.length} résultat${matches.length > 1 ? 's' : ''} pour « ${query.trim()} »`
      : `Aucun résultat pour « ${query.trim()} »`;

    if (!matches.length) {
      searchResults.innerHTML = `<div class="search-empty">Aucun film ou série ne correspond à « ${escapeHtml(query)} ».</div>`;
      return;
    }

    searchResults.innerHTML = matches.map((item) => renderPosterCard(item)).join('');
  }

  /* ========================================================================
     Page Rendering: Accueil & Découverte
     ======================================================================== */

  function renderPage() {
    if (state.route === 'profil') {
      renderProfilePage();
    } else if (state.route === 'parametres') {
      renderSettingsPage();
    } else if (state.route === 'tvlive') {
      renderTvLivePage();
    } else if (state.route === 'notifications') {
      renderNotificationsPage();
    } else if (state.route === 'admin') {
      renderAdminPage();
    } else if (state.route === 'comptes') {
      renderAccountsAdminPage();
    } else if (state.route === 'favoris') {
      renderFavoritesPage();
    } else if (state.route === 'accueil') {
      renderHomePage();
    } else {
      renderDiscoverPage();
    }
    startTop10AutoGlide();
    initCarouselInteraction();
  }

  function initCarouselInteraction() {
    const tracks = Array.from(appRoot.querySelectorAll('.carousel-track, .platform-hub-track'));
    tracks.forEach((track) => {
      // 1. Envelopper la piste pour ajouter les flèches souris Gauche / Droite sur PC
      if (!track.parentElement?.classList.contains('carousel-wrap')) {
        const wrap = document.createElement('div');
        wrap.className = 'carousel-wrap';
        track.parentNode.insertBefore(wrap, track);
        wrap.appendChild(track);

        const prevBtn = document.createElement('button');
        prevBtn.type = 'button';
        prevBtn.className = 'carousel-arrow-btn prev';
        prevBtn.setAttribute('aria-label', 'Défiler à gauche');
        prevBtn.innerHTML = '‹';

        const nextBtn = document.createElement('button');
        nextBtn.type = 'button';
        nextBtn.className = 'carousel-arrow-btn next';
        nextBtn.setAttribute('aria-label', 'Défiler à droite');
        nextBtn.innerHTML = '›';

        const syncArrows = () => {
          const hasOverflow = track.scrollWidth > track.clientWidth + 8;
          prevBtn.style.display = hasOverflow && track.scrollLeft > 8 ? 'grid' : 'none';
          nextBtn.style.display = hasOverflow && track.scrollLeft + track.clientWidth < track.scrollWidth - 8 ? 'grid' : 'none';
        };

        prevBtn.addEventListener('click', (e) => {
          e.stopPropagation();
          const step = Math.max(260, Math.round(track.clientWidth * 0.75));
          track.scrollBy({ left: -step, behavior: 'smooth' });
        });
        nextBtn.addEventListener('click', (e) => {
          e.stopPropagation();
          const step = Math.max(260, Math.round(track.clientWidth * 0.75));
          track.scrollBy({ left: step, behavior: 'smooth' });
        });

        track.addEventListener('scroll', syncArrows, { passive: true });
        window.addEventListener('resize', syncArrows);
        wrap.appendChild(prevBtn);
        wrap.appendChild(nextBtn);
        requestAnimationFrame(syncArrows);
      }

      // 2. Glisser-déposer à la souris sur PC (Click & Drag)
      if (track.dataset.dragBound) return;
      track.dataset.dragBound = '1';
      let isDown = false;
      let startX = 0;
      let scrollStart = 0;
      let moved = false;

      track.addEventListener('mousedown', (e) => {
        if (e.button !== 0 || e.target.closest('button, a, input, select')) return;
        isDown = true;
        moved = false;
        startX = e.pageX;
        scrollStart = track.scrollLeft;
        track.classList.add('is-dragging');
      });

      window.addEventListener('mousemove', (e) => {
        if (!isDown) return;
        const dx = e.pageX - startX;
        if (Math.abs(dx) > 6) moved = true;
        track.scrollLeft = scrollStart - dx;
      });

      window.addEventListener('mouseup', () => {
        if (!isDown) return;
        isDown = false;
        track.classList.remove('is-dragging');
        if (moved) {
          track.setAttribute('data-was-dragged', '1');
          setTimeout(() => track.removeAttribute('data-was-dragged'), 80);
        }
      });
    });
  }

  function startTop10AutoGlide() {
    if (window._top10GlideRaf) {
      cancelAnimationFrame(window._top10GlideRaf);
      window._top10GlideRaf = null;
    }
    if (window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    if (window.matchMedia && window.matchMedia('(pointer: coarse)').matches) return;
    if (window.innerWidth >= 1600) return;
    const tracks = Array.from(appRoot.querySelectorAll('[data-top10-marquee]'));
    if (!tracks.length) return;

    const states = tracks.map((track) => {
      const s = { track, dir: 1, paused: false };
      track.addEventListener('mouseenter', () => { s.paused = true; });
      track.addEventListener('mouseleave', () => { s.paused = false; });
      track.addEventListener('touchstart', () => { s.paused = true; }, { passive: true });
      track.addEventListener('touchend', () => { s.paused = false; }, { passive: true });
      return s;
    });

    const tick = () => {
      let anyAlive = false;
      states.forEach((s) => {
        if (!document.body.contains(s.track)) return;
        anyAlive = true;
        if (s.paused) return;
        const maxScroll = s.track.scrollWidth - s.track.clientWidth;
        if (maxScroll <= 4) return;
        s.track.scrollLeft += 0.55 * s.dir;
        if (s.track.scrollLeft >= maxScroll - 1) s.dir = -1;
        else if (s.track.scrollLeft <= 0) s.dir = 1;
      });
      if (anyAlive) {
        window._top10GlideRaf = requestAnimationFrame(tick);
      }
    };
    window._top10GlideRaf = requestAnimationFrame(tick);
  }

  const WATCH_HISTORY_KEY = 'cinevo_watch_history_v1';
  const FAVORITES_KEY = 'cinevo_favorites_v1';

  function loadFavorites() {
    try {
      const raw = localStorage.getItem(FAVORITES_KEY);
      const list = raw ? JSON.parse(raw) : [];
      return Array.isArray(list) ? list : [];
    } catch {
      return [];
    }
  }

  function isFavorite(itemId) {
    return loadFavorites().includes(itemId);
  }

  function toggleFavorite(itemId) {
    const list = loadFavorites();
    const idx = list.indexOf(itemId);
    if (idx >= 0) list.splice(idx, 1);
    else list.unshift(itemId);
    try {
      localStorage.setItem(FAVORITES_KEY, JSON.stringify(list));
    } catch {
      // Ignore storage errors
    }
    return idx < 0;
  }

  function removeWatchHistoryEntry(itemId, episodeNum = null) {
    const list = loadWatchHistory().filter(
      (h) => !(h.id === itemId && (!episodeNum || (h.episodeNum || null) === episodeNum))
    );
    try {
      localStorage.setItem(WATCH_HISTORY_KEY, JSON.stringify(list));
    } catch {
      // Ignore storage errors
    }
  }

  function loadWatchHistory() {
    try {
      const raw = localStorage.getItem(WATCH_HISTORY_KEY);
      const list = raw ? JSON.parse(raw) : [];
      return Array.isArray(list) ? list : [];
    } catch {
      return [];
    }
  }

  function getWatchHistoryEntry(itemId, episodeNum = null) {
    return loadWatchHistory().find(
      (h) => h.id === itemId && (!episodeNum || !h.episodeNum || h.episodeNum === episodeNum)
    ) || null;
  }

  function saveWatchProgress(item, episodeObj = null, currentTime = 0, duration = 0) {
    if (!item || item.isTrailer) return;
    const list = loadWatchHistory();
    const epNum = episodeObj?.num || null;
    const existingIdx = list.findIndex((h) => h.id === item.id && (h.episodeNum || null) === epNum);
    const prev = existingIdx >= 0 ? list[existingIdx] : null;
    const t = Number(currentTime) || prev?.currentTime || 0;
    const d = Number(duration) || prev?.duration || 0;
    const pct = d > 0 ? Math.min(98, Math.max(5, Math.round((t / d) * 100))) : (prev?.progressPct || 12);
    const remainingMin = d > 0 ? Math.max(1, Math.round((d - t) / 60)) : null;
    const entry = {
      id: item.id,
      episodeNum: epNum,
      episodeTitle: episodeObj?.title || null,
      currentTime: t,
      duration: d,
      progressPct: pct,
      remainingLabel: remainingMin ? `Il reste ${remainingMin} min` : (epNum ? `${epNum} • En cours` : 'En cours'),
      updatedAt: Date.now()
    };
    if (existingIdx >= 0) list.splice(existingIdx, 1);
    list.unshift(entry);
    try {
      localStorage.setItem(WATCH_HISTORY_KEY, JSON.stringify(list.slice(0, 15)));
    } catch {
      // Ignore storage errors
    }
  }

  const TMDB_BACKDROP_CACHE_KEY = 'cinevo_tmdb_backdrops_v1';
  let tmdbBackdropMem = {};
  try {
    tmdbBackdropMem = JSON.parse(localStorage.getItem(TMDB_BACKDROP_CACHE_KEY) || '{}') || {};
  } catch {
    tmdbBackdropMem = {};
  }

  const BANNERS_STORAGE_KEY = 'cinevo_banners_v1';
  let customBanners = (() => {
    try {
      const raw = JSON.parse(localStorage.getItem(BANNERS_STORAGE_KEY) || '[]');
      return Array.isArray(raw) ? raw : [];
    } catch {
      return [];
    }
  })();

  function saveLocalBanners(list) {
    customBanners = Array.isArray(list) ? list : [];
    try {
      localStorage.setItem(BANNERS_STORAGE_KEY, JSON.stringify(customBanners));
    } catch {
      // Ignore storage errors
    }
  }

  async function syncBannersFromSupabase() {
    const res = await supabaseRequestRaw('cinevo_banners?select=*&order=sort_order.asc');
    if (res.ok && Array.isArray(res.data)) {
      const previous = JSON.stringify(customBanners || []);
      const next = JSON.stringify(res.data);
      if (previous === next) return;
      saveLocalBanners(res.data);
      if (['accueil', 'films', 'series', 'decouverte'].includes(state.route)) renderPage();
      else if (state.route === 'admin') renderAdminPage();
    }
  }

  function getPopularHeroItems(list, limit = 8) {
    return [...(list || [])]
      .sort((a, b) => {
        const hitsDiff = (tracker?.titleHits?.[b.title] || 0) - (tracker?.titleHits?.[a.title] || 0);
        if (hitsDiff !== 0) return hitsDiff;
        const trendDiff = Number(Boolean(b.isTrending)) - Number(Boolean(a.isTrending));
        if (trendDiff !== 0) return trendDiff;
        const rankDiff = (a.top10Rank || 99) - (b.top10Rank || 99);
        if (rankDiff !== 0) return rankDiff;
        return (Number(b.year) || 0) - (Number(a.year) || 0);
      })
      .slice(0, limit);
  }

  function getHeroItemsForRoute(route, fallbackList, limit = 8) {
    const matching = customBanners
      .filter((b) => {
        if (!b || b.active === false) return false;
        const routes = String(b.target_route || '').split(',').map((s) => s.trim()).filter(Boolean);
        return routes.includes(route) || routes.includes('all');
      })
      .sort((a, b) => (Number(a.sort_order) || 99) - (Number(b.sort_order) || 99))
      .map((b) => {
        const media = CATALOG.find((m) => String(m.id) === String(b.media_id));
        if (!media) return null;
        if (route === 'films' && media.type !== 'film') return null;
        if (route === 'series' && media.type !== 'serie') return null;
        return b.banner_url ? { ...media, backdrop: b.banner_url } : media;
      })
      .filter(Boolean);
    if (matching.length) return matching.slice(0, limit);
    return getPopularHeroItems(fallbackList, limit);
  }

  async function resolveTmdbBackdrop(item) {
    if (!item) return null;
    const baseBackdrop = item.backdrop && item.backdrop !== item.poster && !String(item.backdrop).includes('hero-eclipse.jpg')
      ? item.backdrop
      : null;
    if (baseBackdrop) return baseBackdrop;
    if (tmdbBackdropMem[item.id] !== undefined) return tmdbBackdropMem[item.id] || null;
    const tmdbKey = window.NOCTURNE_TMDB_CONFIG?.apiKey;
    if (!tmdbKey || !item.title) return null;
    try {
      const mediaType = item.type === 'serie' ? 'tv' : 'movie';
      const cleanTitle = String(item.title).split(':')[0].trim() || item.title;
      const res = await fetch(
        `https://api.themoviedb.org/3/search/${mediaType}?api_key=${encodeURIComponent(tmdbKey)}&language=fr-FR&query=${encodeURIComponent(cleanTitle)}`
      );
      const data = await res.json();
      const hit = (data.results || []).find((r) => r.backdrop_path);
      const url = hit?.backdrop_path ? `https://image.tmdb.org/t/p/w1280${hit.backdrop_path}` : '';
      tmdbBackdropMem[item.id] = url;
      try {
        localStorage.setItem(TMDB_BACKDROP_CACHE_KEY, JSON.stringify(tmdbBackdropMem));
      } catch {
        // Ignore storage errors
      }
      return url || null;
    } catch {
      return null;
    }
  }

  function initDynamicHero(heroItems) {
    if (window._heroRotateTimer) {
      clearInterval(window._heroRotateTimer);
      window._heroRotateTimer = null;
    }
    const section = appRoot.querySelector('.hero-section[data-dynamic-hero]');
    if (!section || !Array.isArray(heroItems) || !heroItems.length) return;

    heroItems.forEach((item) => {
      resolveTmdbBackdrop(item).then((url) => {
        if (!url) return;
        const img = section.querySelector(`img[data-hero-backdrop-for="${CSS.escape(String(item.id))}"]`);
        if (img && img.getAttribute('src') !== url) {
          img.setAttribute('src', url);
        }
      });
    });

    const slides = Array.from(section.querySelectorAll('.hero-slide'));
    const dots = Array.from(section.querySelectorAll('[data-hero-dot]'));
    if (slides.length <= 1) return;

    let activeIdx = 0;
    const setSlide = (nextIdx) => {
      activeIdx = (nextIdx + slides.length) % slides.length;
      slides.forEach((el, i) => el.classList.toggle('is-active', i === activeIdx));
      dots.forEach((el, i) => el.classList.toggle('is-active', i === activeIdx));
    };

    section.querySelector('[data-hero-prev]')?.addEventListener('click', () => setSlide(activeIdx - 1));
    section.querySelector('[data-hero-next]')?.addEventListener('click', () => setSlide(activeIdx + 1));
    dots.forEach((dot) => {
      dot.addEventListener('click', () => setSlide(Number(dot.getAttribute('data-hero-dot')) || 0));
    });

    let paused = false;
    section.addEventListener('mouseenter', () => { paused = true; });
    section.addEventListener('mouseleave', () => { paused = false; });
    window._heroRotateTimer = setInterval(() => {
      if (!paused && document.body.contains(section)) setSlide(activeIdx + 1);
    }, 6000);
  }

  function renderHeroSection(heroOrList, eyebrowText, score = '8.6') {
    if (window._heroRotateTimer) {
      clearInterval(window._heroRotateTimer);
      window._heroRotateTimer = null;
    }
    const heroItems = (Array.isArray(heroOrList) ? heroOrList : [heroOrList]).filter(Boolean);
    if (!heroItems.length) {
      return `
        <section class="hero-section">
          <div class="hero-backdrop">
            <img src="assets/posters/hero-eclipse.jpg" alt="Cinevo" />
            <div class="hero-vignette"></div>
          </div>
          <div class="hero-content">
            <div class="hero-inner">
              <div style="font-family: var(--font-display); font-size: 0.72rem; font-weight: 700; letter-spacing: 0.14em; text-transform: uppercase; color: var(--crimson); margin-bottom: 0.35rem;">${escapeHtml(eyebrowText)}</div>
              <h1 class="hero-title">VOTRE CATALOGUE CINEVO</h1>
              <p class="hero-synopsis">Ajoutez vos films et séries dans le Studio Admin pour les afficher ici avec leur bande-annonce et leur flux vidéo.</p>
            </div>
          </div>
        </section>
      `;
    }

    const slidesHtml = heroItems.map((heroItem, idx) => {
      const dynamicEyebrow = eyebrowText;
      const eyebrowBadgeHtml = `<div style="font-family: var(--font-display); font-size: 0.74rem; font-weight: 700; letter-spacing: 0.14em; text-transform: uppercase; color: var(--crimson); margin-bottom: 0.35rem;">${escapeHtml(dynamicEyebrow)}</div>`;
      const initialImg = tmdbBackdropMem[heroItem.id] || heroItem.backdrop || heroItem.poster || 'assets/posters/hero-eclipse.jpg';

      return `
        <div class="hero-slide ${idx === 0 ? 'is-active' : ''}">
          <div class="hero-backdrop">
            <img src="${escapeHtml(initialImg)}" data-hero-backdrop-for="${escapeHtml(String(heroItem.id))}" alt="${escapeHtml(heroItem.title)}" />
            <div class="hero-vignette"></div>
          </div>
          <div class="hero-content">
            <div class="hero-inner">
              ${eyebrowBadgeHtml}
              <h1 class="hero-title">${escapeHtml(heroItem.title.toUpperCase())}</h1>
              <div class="hero-meta">
                <span class="rating-pill">${score} ★</span>
                <span>•</span>
                <span>${heroItem.year}</span>
                <span>•</span>
                <span>${escapeHtml(heroItem.rating)}</span>
                <span>•</span>
                <span>Français</span>
                <span>•</span>
                <span>${escapeHtml(heroItem.duration)}</span>
              </div>
              <p class="hero-synopsis">${escapeHtml(heroItem.synopsis)}</p>
              <div class="hero-actions">
                <button class="btn btn-primary btn-lg" data-quick-watch="${heroItem.id}">
                  <svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor"><path d="M8 5v14l11-7z"/></svg>
                  REGARDER
                </button>
                <button class="btn btn-secondary btn-lg" data-item-id="${heroItem.id}">
                  <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="16"/><line x1="8" y1="12" x2="16" y2="12"/></svg>
                  PLUS D'INFOS
                </button>
              </div>
            </div>
          </div>
        </div>
      `;
    }).join('');

    const controlsHtml = heroItems.length > 1
      ? `
        <div class="hero-next" aria-label="À suivre">
          <div class="hero-next-head">
            <span>À suivre</span>
            <div class="hero-progress"></div>
          </div>
          <div class="hero-rail">
            ${heroItems.map((item, idx) => {
              const thumbImg = item.poster || item.backdrop || 'assets/posters/hero-eclipse.jpg';
              return `
                <button type="button" class="hero-thumb ${idx === 0 ? 'is-active' : ''}" data-hero-dot="${idx}" aria-label="Afficher ${escapeHtml(item.title)}">
                  <img src="${escapeHtml(thumbImg)}" alt="" loading="lazy" />
                  <small>${escapeHtml(item.title)}</small>
                </button>
              `;
            }).join('')}
          </div>
        </div>
      `
      : '';

    return `
      <section class="hero-section" data-dynamic-hero="1">
        ${slidesHtml}
        ${controlsHtml}
      </section>
    `;
  }

  function renderNotificationsPage() {
    const supported = typeof window.Notification !== 'undefined';
    const perm = supported ? Notification.permission : 'unsupported';
    const permLabel =
      perm === 'granted'
        ? 'Notifications activées sur cet ordinateur ✓'
        : perm === 'denied'
        ? 'Notifications bloquées dans votre navigateur'
        : perm === 'unsupported'
        ? 'Navigateur non compatible'
        : 'Notifications non encore activées';

    appRoot.innerHTML = `
      <div class="catalog-container lunew-no-hero">
        <div class="notif-page-card">
          <div class="notif-top-row">
            <a href="#accueil" class="notif-back-btn" data-nav="accueil">← Retour à l'accueil</a>
          </div>
          <span class="notif-red-badge">NOTIFICATIONS</span>
          <h1 class="notif-big-title">Ne perds jamais Cinevo</h1>
          <p class="notif-lead">
            Reçois une notification quand un film ou une série arrive et surtout la nouvelle adresse si le site change.
            Ça marche même si le site ferme sur ordinateur.
          </p>

          <div class="notif-inner-box">
            <span class="notif-pc-kicker">ORDINATEUR</span>
            <h2 class="notif-steps-title">Activer les notifications en 1 clic</h2>
            <ol class="notif-steps-list">
              <li><span class="notif-step-num">1</span><span>Appuie sur le bouton rouge <strong>« Activer les notifications »</strong> ci-dessous.</span></li>
              <li><span class="notif-step-num">2</span><span>Chrome affiche une fenêtre en haut, clique sur <strong>Autoriser</strong>.</span></li>
              <li><span class="notif-step-num">3</span><span>C'est tout : on t'envoie une notification de bienvenue pour vérifier.</span></li>
            </ol>

            <div class="notif-cta-wrap">
              <button type="button" class="btn notif-red-btn" id="enableWebNotifBtn" ${perm === 'unsupported' ? 'disabled' : ''}>
                <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M18 9a6 6 0 0 0-12 0c0 3.2-1 5-2 7h16c-1-2-2-3.8-2-7Z"></path><path d="M10 20a2 2 0 0 0 4 0"></path></svg>
                <span class="notif-btn-label">${perm === 'granted' ? 'Tester la notification' : 'Activer les notifications'}</span>
              </button>
              <p class="notif-disclaimer">Gratuit, sans compte, tu peux les couper quand tu veux.</p>
            </div>
          </div>
        </div>
      </div>
    `;

    const enableBtn = document.getElementById('enableWebNotifBtn');
    const statusEl = document.getElementById('notifPermStatus');
    enableBtn?.addEventListener('click', async () => {
      if (!supported) return;
      if (Notification.permission === 'granted') {
        new Notification('Cinevo — Notifications actives', {
          body: 'Vous recevrez les nouveaux films, séries et la nouvelle adresse si le site change.'
        });
        return;
      }
      const res = await Notification.requestPermission();
      if (res === 'granted') {
        if (statusEl) statusEl.textContent = 'Notifications activées sur cet ordinateur ✓';
        enableBtn.textContent = 'Tester la notification';
        new Notification('Cinevo — Notifications activées', {
          body: 'Ne perds jamais Cinevo : nouveautés et nouvelle adresse garanties.'
        });
      } else if (statusEl) {
        statusEl.textContent = 'Notifications bloquées dans votre navigateur';
      }
    });
  }

  function renderHomePage() {
    const heroItem = CATALOG[0] || null;
    const continueEntries = loadWatchHistory()
      .map((entry) => {
        const item = CATALOG.find((i) => i.id === entry.id);
        return item ? { item, entry } : null;
      })
      .filter(Boolean);
    const top10Items = [...CATALOG]
      .sort((a, b) => {
        const hitsDiff = (tracker.titleHits?.[b.title] || 0) - (tracker.titleHits?.[a.title] || 0);
        if (hitsDiff !== 0) return hitsDiff;
        return (a.top10Rank || 99) - (b.top10Rank || 99);
      })
      .slice(0, 10);
    const trendingItems = getPopularHeroItems(CATALOG, 12);
    const newItems = CATALOG.filter((i) => i.isNew);
    const seriesItems = CATALOG.filter((i) => i.type === 'serie');
    const filmsItems = CATALOG.filter((i) => i.type === 'film');

    const continueHtml = continueEntries.length
      ? `
        <section class="cw-overlap-section">
          <div class="row-header" style="margin-bottom: 0.85rem;">
            <h2 class="row-title" style="font-size: 1.05rem; font-weight: 600;">Reprendre la lecture</h2>
          </div>
          <div class="carousel-track">
            ${continueEntries
              .map(
                ({ item, entry }) => `
              <article class="cw-card" data-quick-watch="${item.id}" ${entry.episodeNum ? `data-resume-ep="${escapeHtml(entry.episodeNum)}"` : ''}>
                <div class="cw-thumb">
                  <img src="${item.backdrop}" alt="${escapeHtml(item.title)}" loading="lazy" />
                  <button type="button" class="cw-remove-btn" data-remove-cw="${item.id}" data-remove-cw-ep="${escapeHtml(entry.episodeNum || '')}" title="Retirer de Reprendre la lecture" aria-label="Retirer">✕</button>
                  <span class="cw-time-pill">${escapeHtml(entry.remainingLabel)}</span>
                  <div class="cw-play-badge">
                    <div class="cw-play-circle">
                      <svg width="20" height="20" viewBox="0 0 24 24" fill="#fff"><path d="M8 5v14l11-7z"/></svg>
                    </div>
                  </div>
                  <div class="cw-progress-track">
                    <div class="cw-progress-fill" style="width: ${entry.progressPct || 12}%"></div>
                  </div>
                </div>
                <div class="cw-info">
                  <div>
                    <div class="cw-title">${escapeHtml(item.title)}</div>
                    <div class="cw-sub">${escapeHtml(entry.episodeNum ? `${entry.episodeNum}${entry.episodeTitle ? ` • ${entry.episodeTitle}` : ''}` : entry.remainingLabel)}</div>
                  </div>
                </div>
              </article>
            `
              )
              .join('')}
          </div>
        </section>
      `
      : '';

    const top10Html = top10Items.length
      ? `
        <section class="row-section" style="margin-top: 1.5rem;">
          <div class="row-header">
            <div class="top10-header-lockup">
              <span class="top10-giant-title">TOP ${top10Items.length}</span>
              <div class="top10-sub-stack">
                <span>CONTENUS</span>
                <span>DU JOUR</span>
              </div>
            </div>
          </div>
          <div class="carousel-track" data-top10-marquee="1">
            ${top10Items
              .map(
                (item, idx) => `
              <article class="top10-card" data-item-id="${item.id}">
                <span class="top10-rank">${idx + 1}</span>
                <div class="top10-poster">
                  <img src="${item.poster}" alt="${escapeHtml(item.title)}" loading="lazy" decoding="async" />
                </div>
              </article>
            `
              )
              .join('')}
          </div>
        </section>
      `
      : '';

    const selectedPlat = state.discoverPlatform || 'Toutes';
    const platformItems = selectedPlat === 'Toutes'
      ? []
      : CATALOG.filter((i) => getItemPlatform(i).toLowerCase() === selectedPlat.toLowerCase());

    const platformGroupsHtml = '';

    const favIds = loadFavorites();
    const favItems = favIds.map((id) => CATALOG.find((c) => c.id === id)).filter(Boolean);
    const favRowHtml = favItems.length
      ? renderPosterRow('Mes Favoris ♥', favItems, 'films')
      : '';

    const homeHeroItems = getHeroItemsForRoute('accueil', CATALOG, 8);
    appRoot.innerHTML = `
      ${renderHeroSection(homeHeroItems, 'CINEVO ORIGINAL', '8.6')}

      <div class="catalog-container">
        ${platformGroupsHtml}
        ${selectedPlat === 'Toutes' && trendingItems.length ? renderPosterRow('Tendances du moment', trendingItems, 'films') : ''}
        ${selectedPlat === 'Toutes' && filmsItems.length ? renderPosterRow('Films', filmsItems, 'films') : ''}
      </div>
    `;
    initDynamicHero(homeHeroItems);

    appRoot.querySelectorAll('[data-platform-pick]').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.discoverPlatform = btn.getAttribute('data-platform-pick') || 'Toutes';
        renderHomePage();
      });
    });
  }

  function renderPosterRow(title, items, targetNav) {
    return `
      <section class="row-section">
        <div class="row-header">
          <h2 class="row-title"><span class="row-title-accent"></span>${escapeHtml(title)}</h2>
          <a href="#${targetNav}" class="row-link" data-nav="${targetNav}">Voir tout →</a>
        </div>
        <div class="carousel-track">
          ${items.map((item) => renderPosterCard(item)).join('')}
        </div>
      </section>
    `;
  }

  function renderPosterCard(item) {
    const badgeHtml = '';
    const favActive = isFavorite(item.id);
    const platBadgeHtml = '';

    return `
      <article class="poster-card" data-item-id="${item.id}">
        <div class="poster-frame">
          <img src="${item.poster}" alt="${escapeHtml(item.title)}" loading="lazy" decoding="async" />
          ${platBadgeHtml}
          ${badgeHtml}
          <button type="button" class="poster-fav-btn ${favActive ? 'is-fav' : ''}" data-toggle-fav="${item.id}" title="${favActive ? 'Retirer des favoris' : 'Ajouter aux favoris'}" aria-label="${favActive ? 'Retirer des favoris' : 'Ajouter aux favoris'}">
            ${favActive ? '♥' : '♡'}
          </button>
          <div class="poster-hover-overlay">
            <button type="button" class="poster-play-btn" data-quick-watch="${item.id}" aria-label="Regarder ${escapeHtml(item.title)}" title="Regarder">
              <svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M8 5v14l11-7z"/></svg>
            </button>
          </div>
        </div>
        <div class="poster-caption">
          <div class="poster-title">${escapeHtml(item.title)}</div>
          <div class="poster-meta">${item.year} • ${escapeHtml(item.genres.slice(0, 2).join(', '))}</div>
        </div>
      </article>
    `;
  }

  /* ========================================================================
     Page Découverte (Films, Séries, Nouveautés, Tendances, Catégories)
     ======================================================================== */

  async function fetchTvChannels() {
    try {
      const rows = await supabaseRequest('cinevo_tv_channels?select=*&order=sort_order.asc,created_at.desc');
      return Array.isArray(rows) ? rows : [];
    } catch {
      return [];
    }
  }

  async function renderTvLivePage() {
    appRoot.innerHTML = `
      <div class="catalog-container lunew-no-hero">
        <header class="sec-head">
          <h1>TV en direct</h1>
          <span class="tvlive-pill"><span class="nav-live" aria-hidden="true"></span> EN DIRECT</span>
        </header>
        <div id="tvLiveGridSlot"><p style="color:var(--text-secondary);">Chargement des chaînes en direct...</p></div>
      </div>
    `;
    const channels = await fetchTvChannels();
    const slot = document.getElementById('tvLiveGridSlot');
    if (!slot) return;
    if (!channels.length) {
      slot.innerHTML = `
        <section class="tvlive-coming" aria-labelledby="tvliveComingTitle">
          <div class="tvlive-coming-glow" aria-hidden="true"></div>
          <div class="tvlive-coming-icon" aria-hidden="true">
            <img src="assets/cinevo-logo.svg" alt="" />
          </div>
          <span class="tvlive-coming-kicker"><span></span> NOUVELLE EXPÉRIENCE EN PRÉPARATION</span>
          <h2 id="tvliveComingTitle">Bientôt disponible sur <em>Cinevo</em></h2>
          <p>La télévision en direct arrive dans votre espace Cinevo. Nous préparons une expérience pensée pour retrouver vos chaînes simplement, sur tous vos écrans.</p>
          <div class="tvlive-coming-footer">
            <span class="tvlive-coming-line"></span>
            <span>Ça se prépare en coulisses</span>
            <span class="tvlive-coming-line"></span>
          </div>
        </section>
      `;
      return;
    }
    slot.innerHTML = `
      <div class="tvlive-grid">
        ${channels.map((ch) => `
          <article class="tvlive-card" data-tvlive-play="${escapeHtml(ch.id)}">
            <div class="tvlive-thumb">
              ${ch.logo ? `<img src="${escapeHtml(ch.logo)}" alt="${escapeHtml(ch.name)}" loading="lazy" />` : `<div class="tvlive-fallback">${escapeHtml(ch.name.slice(0, 2).toUpperCase())}</div>`}
              <span class="tvlive-badge">● LIVE</span>
            </div>
            <div class="tvlive-body">
              <div class="tvlive-name">${escapeHtml(ch.name)}</div>
              <div class="tvlive-cat">${escapeHtml(ch.category || 'En direct')}</div>
              <button type="button" class="btn btn-primary btn-sm" style="margin-top:0.55rem; width:100%;">Regarder en direct</button>
            </div>
          </article>
        `).join('')}
      </div>
    `;
    slot.querySelectorAll('[data-tvlive-play]').forEach((card) => {
      card.addEventListener('click', () => {
        const ch = channels.find((c) => String(c.id) === String(card.getAttribute('data-tvlive-play')));
        if (!ch || !ch.stream_url) return;
        openPlayerModal({
          id: `tv-${ch.id}`,
          title: ch.name,
          type: 'live',
          typeLabel: 'TV en direct',
          year: 'LIVE',
          duration: 'En direct',
          streamUrl: ch.stream_url,
          poster: ch.logo || 'assets/posters/hero-eclipse.jpg',
          backdrop: ch.logo || 'assets/posters/hero-eclipse.jpg',
          synopsis: `${ch.name} — Diffusion en direct.`
        });
      });
    });
  }

  function renderFavoritesPage() {
    const favIds = loadFavorites();
    const favItems = favIds.map((id) => CATALOG.find((c) => c.id === id)).filter(Boolean);
    appRoot.innerHTML = `
      <div class="catalog-container lunew-no-hero">
        <header class="sec-head">
          <h1>Ma liste</h1>
          <span class="meta-badge">${favItems.length} titre${favItems.length > 1 ? 's' : ''}</span>
        </header>
        ${
          favItems.length
            ? `<div class="discover-grid">${favItems.map((item) => renderPosterCard(item)).join('')}</div>`
            : `<div class="empty-state">
                <b>Ta liste est vide</b>
                <p>Ajoute des films et des séries depuis leur fiche pour les retrouver ici.</p>
                <a class="btn btn-primary" href="#accueil" data-nav="accueil">Parcourir le catalogue</a>
              </div>`
        }
      </div>
    `;
  }

  function renderDiscoverPage() {
    const kindOptions = [
      { id: 'all', label: 'Tout le catalogue' },
      { id: 'film', label: 'Films' },
      { id: 'serie', label: 'Séries' },
      { id: 'new', label: 'Nouveautés' },
      { id: 'trending', label: 'Tendances' }
    ];

    const genres = [
      'Tous', 'Action', 'Animation', 'Aventure', 'Biopic', 'Comédie',
      'Documentaire', 'Drame', 'Espionnage', 'Famille', 'Fantastique',
      'Guerre', 'Historique', 'Horreur', 'Musical', 'Mystère',
      'Policier', 'Romance', 'Science-Fiction', 'Sport', 'Thriller', 'Western'
    ];

    const filtered = CATALOG.filter((item) => {
      if (state.discoverKind === 'film' && item.type !== 'film') return false;
      if (state.discoverKind === 'serie' && item.type !== 'serie') return false;
      if (state.discoverKind === 'new' && !item.isNew) return false;
      if (state.discoverKind === 'trending' && !item.isTrending) return false;
      if (state.discoverGenre !== 'Tous' && !item.genres.includes(state.discoverGenre)) return false;
      if (state.discoverPlatform !== 'Toutes' && getItemPlatform(item).toLowerCase() !== state.discoverPlatform.toLowerCase()) return false;
      return true;
    }).sort((a, b) => {
      // Le classement chronologique utilise les dates privées renvoyées sous forme d'identifiants uniquement.
      if (state.route === 'films' || state.route === 'series' || state.discoverSort === 'recent') {
        const ai = releaseOrderIds.indexOf(a.id), bi = releaseOrderIds.indexOf(b.id);
        if (ai >= 0 || bi >= 0) return (ai < 0 ? 999999 : ai) - (bi < 0 ? 999999 : bi);
        const yearA = Number.parseInt(a.year, 10) || 0;
        const yearB = Number.parseInt(b.year, 10) || 0;
        return yearB - yearA || a.title.localeCompare(b.title, 'fr');
      }
      if (state.discoverSort === 'alpha') return a.title.localeCompare(b.title, 'fr');
      if (state.discoverSort === 'rating') return (a.top10Rank || 99) - (b.top10Rank || 99);
      return b.year - a.year || Number(b.isNew) - Number(a.isNew);
    });

    const heroByRoute = {
      films: { item: CATALOG.find((i) => i.type === 'film') || null, label: 'CINEVO CINÉMA • SÉLECTION OFFICIELLE', score: '8.8', topSub: 'FILMS' },
      series: { item: CATALOG.find((i) => i.type === 'serie') || null, label: 'CINEVO SÉRIES • ACCLAMÉ PAR LA CRITIQUE', score: '8.9', topSub: 'SÉRIES' },
      decouverte: { item: CATALOG[0] || null, label: 'CINEVO • CATALOGUE', score: '8.6', topSub: 'CONTENUS' }
    };

    const routeCfg = heroByRoute[state.route] || heroByRoute.decouverte;
    const rankedSubset = CATALOG.filter((i) =>
      state.route === 'films' ? i.type === 'film' : state.route === 'series' ? i.type === 'serie' : true
    )
      .sort((a, b) => {
        const hitsDiff = (tracker.titleHits?.[b.title] || 0) - (tracker.titleHits?.[a.title] || 0);
        if (hitsDiff !== 0) return hitsDiff;
        return b.year - a.year || (a.top10Rank || 99) - (b.top10Rank || 99);
      })
      .slice(0, 10);

    const recentItems = filtered.filter((i) => i.year >= 2023);
    const thrillerItems = filtered.filter((i) => i.genres.includes('Thriller') || i.genres.includes('Policier'));
    const dramaSciFiItems = filtered.filter((i) => i.genres.includes('Drame') || i.genres.includes('Science-Fiction'));

    const subbarTitle = state.route === 'films' ? 'Films' : state.route === 'series' ? 'Séries' : 'Découverte';

    const catalogHeroPool = state.route === 'films'
      ? CATALOG.filter((i) => i.type === 'film')
      : state.route === 'series'
      ? CATALOG.filter((i) => i.type === 'serie')
      : CATALOG;
    const catalogHeroItems = getHeroItemsForRoute(state.route, catalogHeroPool, 8);
    const showToolbarControls = state.route !== 'films' && state.route !== 'series';
    appRoot.innerHTML = `
      <div class="netflix-subbar ${state.route === 'films' ? 'films-subbar' : ''}">
        <div class="netflix-subbar-left">
          ${state.route === 'films' ? '' : `<h1 class="netflix-page-title">${subbarTitle}</h1>`}
          ${showToolbarControls ? `
          <select class="netflix-genre-select" id="netflixGenreSelect" aria-label="Choisir un genre">
            ${genres
              .map(
                (g) => `<option value="${g}" ${state.discoverGenre === g ? 'selected' : ''}>${g === 'Tous' ? 'Genres' : g}</option>`
              )
              .join('')}
          </select>
          ` : ''}
        </div>

        ${showToolbarControls ? `
        <div class="pro-toolbar-right">
          <select class="pro-sort-select" id="discoverSortSelect" aria-label="Trier par">
            <option value="recent" ${state.discoverSort === 'recent' ? 'selected' : ''}>Plus récents</option>
            <option value="rating" ${state.discoverSort === 'rating' ? 'selected' : ''}>Populaires</option>
            <option value="alpha" ${state.discoverSort === 'alpha' ? 'selected' : ''}>A – Z</option>
          </select>
        </div>
        ` : ''}
      </div>

      <div class="catalog-container">
        ${
          !rankedSubset.length
            ? `<p style="color:var(--text-muted); padding:2rem 0;">Aucun programme dans cette catégorie pour le moment.</p>`
            : ''
        }

        ${
          state.route === 'decouverte'
            ? `
          <div class="filter-tabs" role="tablist" aria-label="Type de programme" style="margin-bottom: 1.75rem;">
            ${kindOptions
              .map(
                (opt) => `
              <button class="filter-pill ${state.discoverKind === opt.id ? 'active' : ''}" data-filter-kind="${opt.id}">
                ${opt.label}
              </button>
            `
              )
              .join('')}
          </div>`
            : ''
        }

        ${
          state.discoverGenre === 'Tous' && state.discoverPlatform === 'Toutes' && state.discoverSort === 'recent' && (state.route !== 'decouverte' || state.discoverKind === 'all')
            ? `
          ${state.route !== 'films' && recentItems.length ? renderPosterRow('Saisons Récentes', recentItems, state.route) : ''}
          ${state.route === 'decouverte' ? renderPosterRow('Tendances du moment', CATALOG.filter((i) => i.isTrending), 'decouverte') : ''}
          ${state.route !== 'films' && thrillerItems.length ? renderPosterRow('Thrillers & Enquêtes', thrillerItems, state.route) : ''}
          ${state.route !== 'films' && dramaSciFiItems.length ? renderPosterRow('Drames & Science-Fiction', dramaSciFiItems, state.route) : ''}
          ${
            state.route === 'decouverte'
              ? `
            <section class="row-section">
              <div class="row-header">
                <h2 class="row-title"><span class="row-title-accent"></span>Explorer par catégorie</h2>
              </div>
              <div class="category-cards-grid">
                ${genres
                  .filter((g) => g !== 'Tous')
                  .map((g) => {
                    const count = CATALOG.filter((i) => i.genres.includes(g)).length;
                    return `
                    <button class="category-tile" data-cat-tile="${g}">
                      <div class="category-tile-name">${g}</div>
                      <div class="category-tile-count">${count} programme${count > 1 ? 's' : ''}</div>
                    </button>
                  `;
                  })
                  .join('')}
              </div>
            </section>
          `
              : state.route === 'films' ? `<section class="row-section"><div class="row-header"><h2 class="row-title"><span class="row-title-accent"></span>Tous les Films (de la plus récente à la plus ancienne)</h2><span class="meta-badge">${filtered.length} titre${filtered.length > 1 ? 's' : ''}</span></div><div class="discover-grid films-poster-grid">${filtered.map((item) => renderPosterCard(item)).join('')}</div></section>` : renderPosterRow('Toutes les Séries (du plus récent)', filtered, state.route)
          }
        `
            : `
          <section class="row-section" style="margin-top: 1.5rem;">
            <div class="row-header" style="margin-bottom: 1.25rem;">
              <h2 class="row-title"><span class="row-title-accent"></span>${
                state.discoverGenre !== 'Tous' ? `${subbarTitle} — ${escapeHtml(state.discoverGenre)}` : `Tous les programmes`
              }</h2>
              <div style="display:flex; align-items:center; gap:0.75rem;">
                <span class="meta-badge">${filtered.length} titre${filtered.length > 1 ? 's' : ''}</span>
                <button class="btn btn-ghost btn-sm" id="resetDiscoverFilterBtn" style="padding:0.28rem 0.7rem; font-size:0.78rem;">Tout afficher</button>
              </div>
            </div>
            <div class="discover-grid">
              ${
                filtered.length
                  ? filtered.map((item) => renderPosterCard(item)).join('')
                  : `<p style="color: var(--text-secondary); grid-column: 1 / -1;">Aucun programme trouvé pour ce genre.</p>`
              }
            </div>
          </section>
        `
        }
      </div>
    `;

    initDynamicHero(catalogHeroItems);

    appRoot.querySelectorAll('[data-filter-kind]').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.discoverKind = btn.getAttribute('data-filter-kind');
        renderDiscoverPage();
      });
    });

    appRoot.querySelectorAll('[data-filter-genre]').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.discoverGenre = btn.getAttribute('data-filter-genre');
        renderDiscoverPage();
      });
    });

    appRoot.querySelectorAll('[data-cat-tile]').forEach((tile) => {
      tile.addEventListener('click', () => {
        state.discoverGenre = tile.getAttribute('data-cat-tile');
        renderDiscoverPage();
      });
    });

    appRoot.querySelectorAll('[data-platform-pick]').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.discoverPlatform = btn.getAttribute('data-platform-pick') || 'Toutes';
        renderDiscoverPage();
      });
    });

    const resetDiscoverBtn = document.getElementById('resetDiscoverFilterBtn');
    if (resetDiscoverBtn) {
      resetDiscoverBtn.addEventListener('click', () => {
        state.discoverKind = 'all';
        state.discoverGenre = 'Tous';
        state.discoverPlatform = 'Toutes';
        state.discoverSort = 'recent';
        renderDiscoverPage();
      });
    }

    const genreSelect = document.getElementById('netflixGenreSelect');
    if (genreSelect) {
      genreSelect.addEventListener('change', (e) => {
        state.discoverGenre = e.target.value;
        renderDiscoverPage();
      });
    }

    const sortSelect = document.getElementById('discoverSortSelect');
    if (sortSelect) {
      sortSelect.addEventListener('change', (e) => {
        state.discoverSort = e.target.value;
        renderDiscoverPage();
      });
    }
  }

  /* ========================================================================
     Fiche Détaillée du Programme
     ======================================================================== */

  function openDetailModal(item) {
    trackEvent(null, item.title);
    if (item && item.id) {
      item.clicks = (Number(item.clicks) || 0) + 1;
      supabaseRequest(`cinevo_catalog?id=eq.${encodeURIComponent(item.id)}`, {
        method: 'PATCH',
        body: JSON.stringify({ clicks: item.clicks })
      }).catch(() => {});
    }
    searchOverlay.hidden = true;
    const episodesHtml = item.episodes
      ? `
        <div class="episodes-list">
          <h3 style="font-family: var(--font-display); font-size: 1.05rem; margin-bottom: 0.4rem;">Épisodes disponibles</h3>
          ${item.episodes
            .map(
              (ep, idx) => `
            <div class="episode-item" data-ep-watch="${item.id}" data-ep-idx="${idx}">
              <div>
                <div style="font-weight: 600; font-size: 0.94rem;">${escapeHtml(ep.num)} — ${escapeHtml(ep.title)}</div>
              </div>
              <div style="display:flex; align-items:center; gap:0.8rem; color: var(--text-muted); font-size: 0.85rem;">
                <span>${escapeHtml(ep.duration)}</span>
                <span style="color: var(--crimson-hover); font-weight: 700;">▶</span>
              </div>
            </div>
          `
            )
            .join('')}
        </div>
      `
      : '';

    openModal(`
      <div class="modal-card wide">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="detail-hero">
          <img src="${item.backdrop}" alt="${escapeHtml(item.title)}" />
          <div class="detail-hero-grad"></div>
        </div>
        <div class="detail-body">
          <div class="hero-meta" style="margin-bottom: 0.55rem;">
            <span class="meta-badge">${escapeHtml(item.typeLabel)}</span>
            <span>${item.year}</span>
            <span>•</span>
            <span>${escapeHtml(item.duration)}</span>
            <span class="meta-badge">${escapeHtml(item.rating)}</span>
          </div>
          <h2 class="detail-title">${escapeHtml(item.title)}</h2>
          <div class="hero-actions" style="margin-top: 1rem;">
            <button class="btn btn-primary btn-lg" id="detailWatchBtn">
              <svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor"><path d="M8 5v14l11-7z"/></svg>
              Regarder
            </button>
            <button class="btn btn-secondary btn-lg" id="detailTrailerBtn">
              <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="5 3 19 12 5 21 5 3"/></svg>
              Bande-annonce
            </button>
            <button class="btn ${isFavorite(item.id) ? 'btn-primary' : 'btn-ghost'} btn-lg" id="detailFavBtn">
              ${isFavorite(item.id) ? '♥ Dans mes favoris' : '♡ Ajouter aux favoris'}
            </button>
          </div>

          <div class="detail-grid">
            <p style="color: #d6d3de; line-height: 1.7;">${escapeHtml(item.synopsis)}</p>
            <div class="detail-specs">
              <div><strong>Genres :</strong> ${escapeHtml((Array.isArray(item.genres) ? item.genres : []).join(' • '))}</div>
              <div id="detailFallbackCredits">
                <div><strong>Réalisation :</strong> <span id="detailDirectorText">${escapeHtml(item.director)}</span></div>
                <div style="margin-top:0.35rem;"><strong>Acteurs :</strong> <span id="detailActorsText">${escapeHtml((Array.isArray(item.cast) ? item.cast : []).join(', '))}</span></div>
              </div>
            </div>
          </div>

          <div id="detailPeopleSection"></div>

          ${episodesHtml}
        </div>
      </div>
    `);

    document.getElementById('detailWatchBtn').addEventListener('click', () => handleWatchRequest(item, item.episodes?.[0] || null));
    const trailerBtn = document.getElementById('detailTrailerBtn');
    if (trailerBtn) {
      trailerBtn.addEventListener('click', () => handleTrailerRequest(item, trailerBtn));
    }
    const detailFavBtn = document.getElementById('detailFavBtn');
    if (detailFavBtn) {
      detailFavBtn.addEventListener('click', () => {
        const nowFav = toggleFavorite(item.id);
        detailFavBtn.className = `btn ${nowFav ? 'btn-primary' : 'btn-ghost'} btn-lg`;
        detailFavBtn.textContent = nowFav ? '♥ Dans mes favoris' : '♡ Ajouter aux favoris';
        renderPage();
      });
    }
    modalRoot.querySelectorAll('[data-ep-watch]').forEach((el) => {
      el.addEventListener('click', () => {
        const epIdx = Number(el.getAttribute('data-ep-idx'));
        const epObj = Array.isArray(item.episodes) ? item.episodes[epIdx] : null;
        handleWatchRequest(item, epObj);
      });
    });

    loadTmdbPeoplePhotos(item);
  }

  async function loadTmdbPeoplePhotos(item) {
    const container = document.getElementById('detailPeopleSection');
    const tmdbKey = window.NOCTURNE_TMDB_CONFIG?.apiKey;
    if (!container || !tmdbKey) return;

    try {
      const mediaType = item.type === 'serie' ? 'tv' : 'movie';
      const searchRes = await fetch(
        `https://api.themoviedb.org/3/search/${mediaType}?api_key=${encodeURIComponent(tmdbKey)}&language=fr-FR&query=${encodeURIComponent(item.title)}`
      );
      const searchData = await searchRes.json();
      const hit = (searchData.results || [])[0];
      if (!hit?.id) return;

      const credRes = await fetch(
        `https://api.themoviedb.org/3/${mediaType}/${hit.id}/credits?api_key=${encodeURIComponent(tmdbKey)}&language=fr-FR`
      );
      const credData = await credRes.json();
      if (!document.getElementById('detailPeopleSection')) return;

      const seenPeople = new Set();
      const directors = (credData.crew || [])
        .filter((c) => c.job === 'Director')
        .filter((c) => {
          const k = String(c.name || '').toLowerCase();
          if (!k || seenPeople.has(k)) return false;
          seenPeople.add(k);
          return true;
        })
        .slice(0, 2)
        .map((d) => ({
          name: d.name,
          role: 'Réalisation',
          photo: d.profile_path ? `https://image.tmdb.org/t/p/w185${d.profile_path}` : ''
        }));

      const actors = (credData.cast || [])
        .filter((a) => {
          const k = String(a.name || '').toLowerCase();
          if (!k || seenPeople.has(k)) return false;
          seenPeople.add(k);
          return true;
        })
        .slice(0, 10)
        .map((a) => ({
          name: a.name,
          role: a.character || 'Acteur',
          photo: a.profile_path ? `https://image.tmdb.org/t/p/w185${a.profile_path}` : ''
        }));

      const people = [...directors, ...actors].filter((p) => p.name);
      if (!people.length) return;

      // Mettre à jour le texte si le programme n'avait que les valeurs par défaut
      const dirEl = document.getElementById('detailDirectorText');
      if (dirEl && directors.length && (!item.director || item.director === 'Ajout Studio Cinevo')) {
        dirEl.textContent = directors.map((d) => d.name).join(', ');
      }
      const actEl = document.getElementById('detailActorsText');
      if (actEl && actors.length && (!Array.isArray(item.cast) || !item.cast.length || item.cast[0] === 'Distribution originale')) {
        actEl.textContent = actors.slice(0, 6).map((a) => a.name).join(', ');
      }

      // Afficher la galerie photo uniquement s'il y a au moins une photo sur TMDB, et masquer le doublon texte
      if (!people.some((p) => p.photo)) return;
      const fallbackBox = document.getElementById('detailFallbackCredits');
      if (fallbackBox) fallbackBox.style.display = 'none';

      container.innerHTML = `
        <div class="detail-cast-section">
          <h3 class="detail-cast-title">Réalisation &amp; Casting</h3>
          <div class="detail-cast-track">
            ${people
              .map((p) => {
                const initials = p.name
                  .split(/\s+/)
                  .slice(0, 2)
                  .map((w) => w[0] || '')
                  .join('')
                  .toUpperCase();
                return `
                <div class="cast-person-card">
                  ${
                    p.photo
                      ? `<img class="cast-person-photo" src="${p.photo}" alt="${escapeHtml(p.name)}" loading="lazy" />`
                      : `<div class="cast-person-fallback">${escapeHtml(initials)}</div>`
                  }
                  <div class="cast-person-name">${escapeHtml(p.name)}</div>
                  <div class="cast-person-role">${escapeHtml(p.role)}</div>
                </div>
              `;
              })
              .join('')}
          </div>
        </div>
      `;
    } catch {
      // S'il n'y a pas de données/photos TMDB, on conserve l'affichage texte du site
    }
  }

  async function handleTrailerRequest(item, btnEl) {
    if (btnEl) {
      btnEl.disabled = true;
      btnEl.textContent = 'Recherche…';
    }
    let vfUrl = item.trailerUrl || '';
    let voUrl = item.trailerUrlVo || '';

    const tmdbKey = window.NOCTURNE_TMDB_CONFIG?.apiKey;
    if (!vfUrl && tmdbKey) {
      try {
        const mediaType = item.type === 'serie' ? 'tv' : 'movie';
        const searchRes = await fetch(
          `https://api.themoviedb.org/3/search/${mediaType}?api_key=${encodeURIComponent(tmdbKey)}&language=fr-FR&query=${encodeURIComponent(item.title)}`
        );
        const searchData = await searchRes.json();
        const topHit = (searchData.results || [])[0];
        if (topHit?.id) {
          const [frRes, enRes] = await Promise.all([
            fetch(`https://api.themoviedb.org/3/${mediaType}/${topHit.id}/videos?api_key=${encodeURIComponent(tmdbKey)}&language=fr-FR`),
            fetch(`https://api.themoviedb.org/3/${mediaType}/${topHit.id}/videos?api_key=${encodeURIComponent(tmdbKey)}&language=en-US`)
          ]);
          const [frData, enData] = await Promise.all([frRes.json(), enRes.json()]);
          const pickTrailer = (results) =>
            (results || []).find((v) => v.site === 'YouTube' && v.type === 'Trailer') ||
            (results || []).find((v) => v.site === 'YouTube');
          const ytFr = pickTrailer(frData.results);
          const ytEn = pickTrailer(enData.results);
          if (ytFr?.key) vfUrl = `https://www.youtube.com/embed/${ytFr.key}?autoplay=1&rel=0`;
          if (ytEn?.key) voUrl = `https://www.youtube.com/embed/${ytEn.key}?autoplay=1&rel=0`;
          if (!vfUrl && voUrl) vfUrl = voUrl;
        }
      } catch {
        // Fallback géré plus bas
      }
    }

    if (btnEl) {
      btnEl.disabled = false;
      btnEl.innerHTML = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="5 3 19 12 5 21 5 3"/></svg> Bande-annonce';
    }

    const fallbackDemo = window.NOCTURNE_AD_CONFIG?.demoStreamUrl || '';
    const trailerItem = {
      ...item,
      isTrailer: true,
      title: `${item.title} — Bande-annonce`,
      streamUrl: vfUrl || fallbackDemo,
      streamUrlVo: voUrl || vfUrl || fallbackDemo,
      streamBackup: ''
    };
    state.pendingWatchEpisode = null;
    openPlayerModal(trailerItem, null);
  }

  /* ========================================================================
     Étape 3 : Lancement de la lecture -> Connexion / Création de compte
     ======================================================================== */

  function handleWatchRequest(item, episodeObj = null) {
    trackEvent('watch', item.title);
    searchOverlay.hidden = true;
    state.pendingWatchItem = item;
    state.pendingWatchEpisode = episodeObj;

    if (!state.user) {
      openAuthModal('register', item);
      return;
    }

    openPlayerModal(item, episodeObj);
  }

  function loadAdGateLinks() {
    try {
      const saved = JSON.parse(localStorage.getItem('cinevo_ad_links_v1') || 'null');
      if (Array.isArray(saved) && saved.filter(Boolean).length) {
        return saved.map((u) => String(u).trim()).filter(Boolean);
      }
    } catch {}
    return Array.isArray(window.NOCTURNE_AD_CONFIG?.adGateLinks)
      ? window.NOCTURNE_AD_CONFIG.adGateLinks.filter(Boolean)
      : [];
  }

  function openAdGateModal(item, episodeObj = null) {
    const requiredClicks = Math.max(1, Number(window.NOCTURNE_AD_CONFIG?.adGateClicks || 4));
    const partnerLinks = loadAdGateLinks();
    let clicksDone = 0;
    const epLabel = episodeObj ? ` — ${episodeObj.num}` : '';

    openModal(`
      <div class="modal-card narrow">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel" style="gap: 1rem;">
          <div style="text-align:center;">
            <div style="font-size:0.74rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#f5b942;">Accès au lecteur • Offre Gratuite</div>
            <h2 style="font-family:var(--font-display); font-size:1.35rem; font-weight:800; margin-top:0.25rem;">Déverrouillage de la lecture</h2>
            <p style="font-size:0.86rem; color:var(--text-secondary); margin-top:0.25rem;">${escapeHtml(item.title)}${escapeHtml(epLabel)}</p>
          </div>

          <div style="display:flex; align-items:center; justify-content:center; gap:0.5rem; flex-wrap:wrap; padding:0.75rem; border-radius:var(--radius-sm); background:rgba(255,255,255,0.04); border:1px solid var(--border-subtle); font-family:var(--font-display); font-size:0.82rem; font-weight:700;">
            <span style="padding:0.28rem 0.65rem; border-radius:999px; background:rgba(224,27,36,0.2); border:1px solid var(--crimson-border); color:#fff;">1. Ouvrir</span>
            <span style="color:var(--crimson-hover);">→</span>
            <span style="padding:0.28rem 0.65rem; border-radius:999px; background:rgba(255,255,255,0.08); color:#fff;">2. Fermer</span>
            <span style="color:var(--crimson-hover);">→</span>
            <span style="padding:0.28rem 0.65rem; border-radius:999px; background:rgba(124,232,166,0.16); border:1px solid rgba(124,232,166,0.35); color:#7ce8a6;">3. Regarder ici</span>
          </div>

          <div style="padding:0.8rem 0.95rem; border-radius:var(--radius-sm); background:rgba(245,185,66,0.08); border:1px solid rgba(245,185,66,0.35); font-size:0.82rem; line-height:1.5; color:#f4e3b8;">
            <strong style="color:#f5b942;">Important :</strong> Cliquez <strong>${requiredClicks} fois</strong> sur le bouton ci-dessous pour débloquer le lecteur. Chaque clic ouvre un lien partenaire dans un nouvel onglet. Peu importe ce que propose la page (VPN, jeu, offre…), <strong>ne tentez rien — pas besoin</strong> : fermez simplement l'onglet et revenez sur cette page.
          </div>

          <div>
            <div style="display:flex; justify-content:space-between; font-size:0.8rem; color:var(--text-secondary); margin-bottom:0.35rem;">
              <span>Progression</span>
              <strong id="adGateCounterText">0 / ${requiredClicks} clics</strong>
            </div>
            <div style="height:8px; border-radius:999px; background:rgba(255,255,255,0.1); overflow:hidden;">
              <div id="adGateProgressBar" style="height:100%; width:0%; background:linear-gradient(90deg, var(--burgundy-mid), var(--crimson-hover)); transition:width 0.25s ease;"></div>
            </div>
          </div>

          <button type="button" class="btn btn-primary btn-lg btn-block" id="adGateActionBtn">
            Débloquer la lecture (1/${requiredClicks})
          </button>
        </div>
      </div>
    `);

    const actionBtn = document.getElementById('adGateActionBtn');
    const counterText = document.getElementById('adGateCounterText');
    const progressBar = document.getElementById('adGateProgressBar');

    if (actionBtn) {
      actionBtn.addEventListener('click', () => {
        if (clicksDone >= requiredClicks) {
          openPlayerModal(item, episodeObj);
          return;
        }
        const link = partnerLinks.length ? partnerLinks[clicksDone % partnerLinks.length] : '';
        if (link) {
          window.open(link, '_blank', 'noopener,noreferrer');
        }
        clicksDone += 1;
        const pct = Math.round((clicksDone / requiredClicks) * 100);
        if (progressBar) progressBar.style.width = `${pct}%`;
        if (counterText) counterText.textContent = `${clicksDone} / ${requiredClicks} clics`;

        if (clicksDone >= requiredClicks) {
          actionBtn.textContent = 'Lancer la lecture ▶';
          actionBtn.style.background = 'linear-gradient(135deg, #1d9f5d, #157a47)';
        } else {
          actionBtn.textContent = `Débloquer la lecture (${clicksDone + 1}/${requiredClicks})`;
        }
      });
    }
  }

  function openForgotPasswordModal(prefillEmail = '') {
    openModal(`
      <div class="modal-card narrow">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel" style="gap: 1rem;">
          <div>
            <div style="font-size:0.74rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#f3c4cc;">Récupération de compte</div>
            <h2 style="font-family:var(--font-display); font-size:1.35rem; font-weight:800; margin-top:0.25rem;">Mot de passe oublié ?</h2>
            <p style="font-size:0.86rem; color:var(--text-secondary); margin-top:0.35rem; line-height:1.5;">
              Entrez votre adresse e-mail pour recevoir un lien sécurisé de réinitialisation de mot de passe.
            </p>
          </div>
          <form id="forgotPwdForm">
            <div class="form-group">
              <label class="form-label" for="forgotEmailInput">Adresse e-mail</label>
              <input class="form-input" id="forgotEmailInput" type="email" value="${escapeHtml(prefillEmail)}" placeholder="votre@email.fr" required />
            </div>
            <div id="forgotStatusMsg" style="font-size:0.84rem; margin-bottom:0.75rem;" hidden></div>
            <button type="submit" class="btn btn-primary btn-block" id="forgotSubmitBtn">Envoyer le lien de réinitialisation</button>
          </form>
        </div>
      </div>
    `);

    document.getElementById('forgotPwdForm')?.addEventListener('submit', async (e) => {
      e.preventDefault();
      const email = document.getElementById('forgotEmailInput').value.trim().toLowerCase();
      const msgEl = document.getElementById('forgotStatusMsg');
      const btnEl = document.getElementById('forgotSubmitBtn');
      if (!email || !msgEl) return;
      if (btnEl) btnEl.disabled = true;
      const redirectTo = `${window.location.origin}${window.location.pathname}`;
      const res = await supabaseAuth(`recover?redirect_to=${encodeURIComponent(redirectTo)}`, { email });
      if (res && !res.ok && res.data?.msg) {
        msgEl.style.color = '#ff8596';
        msgEl.textContent = res.data.msg;
      } else {
        msgEl.style.color = '#7ce8a6';
        msgEl.textContent = 'Si un compte est associé à cette adresse e-mail, un lien de réinitialisation vient d’être envoyé.';
      }
      msgEl.hidden = false;
      if (btnEl) btnEl.disabled = false;
    });
  }

  function openResetPasswordModal(accessToken) {
    openModal(`
      <div class="modal-card narrow">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel" style="gap: 1rem;">
          <div>
            <div style="font-size:0.74rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#f3c4cc;">Sécurité du compte</div>
            <h2 style="font-family:var(--font-display); font-size:1.35rem; font-weight:800; margin-top:0.25rem;">Nouveau mot de passe</h2>
            <p style="font-size:0.86rem; color:var(--text-secondary); margin-top:0.35rem; line-height:1.5;">
              Saisissez votre nouveau mot de passe (6 caractères minimum).
            </p>
          </div>
          <form id="resetPwdForm">
            <div class="form-group">
              <label class="form-label" for="resetPwd1">Nouveau mot de passe</label>
              <div style="position:relative; display:flex; align-items:center;">
                <input class="form-input" id="resetPwd1" type="password" minlength="6" placeholder="••••••••" required style="padding-right: 2.7rem;" />
                <button type="button" data-toggle-pwd="resetPwd1" aria-label="Afficher / masquer le mot de passe" style="position:absolute; right:0.65rem; background:none; border:none; color:var(--text-secondary); cursor:pointer; font-size:0.85rem;">👁</button>
              </div>
            </div>
            <div class="form-group">
              <label class="form-label" for="resetPwd2">Confirmer le mot de passe</label>
              <div style="position:relative; display:flex; align-items:center;">
                <input class="form-input" id="resetPwd2" type="password" minlength="6" placeholder="••••••••" required style="padding-right: 2.7rem;" />
                <button type="button" data-toggle-pwd="resetPwd2" aria-label="Afficher / masquer le mot de passe" style="position:absolute; right:0.65rem; background:none; border:none; color:var(--text-secondary); cursor:pointer; font-size:0.85rem;">👁</button>
              </div>
            </div>
            <div id="resetPwdStatus" style="font-size:0.84rem; margin-bottom:0.75rem;" hidden></div>
            <button type="submit" class="btn btn-primary btn-block" id="resetPwdSubmitBtn">Enregistrer le nouveau mot de passe</button>
          </form>
        </div>
      </div>
    `);

    modalRoot.querySelectorAll('[data-toggle-pwd]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const inp = document.getElementById(btn.getAttribute('data-toggle-pwd'));
        if (inp) inp.type = inp.type === 'password' ? 'text' : 'password';
      });
    });

    document.getElementById('resetPwdForm')?.addEventListener('submit', async (e) => {
      e.preventDefault();
      const p1 = document.getElementById('resetPwd1').value;
      const p2 = document.getElementById('resetPwd2').value;
      const msgEl = document.getElementById('resetPwdStatus');
      const btnEl = document.getElementById('resetPwdSubmitBtn');
      if (p1.length < 6) {
        msgEl.style.color = '#ff8596';
        msgEl.textContent = 'Le mot de passe doit contenir au moins 6 caractères.';
        msgEl.hidden = false;
        return;
      }
      if (p1 !== p2) {
        msgEl.style.color = '#ff8596';
        msgEl.textContent = 'Les deux mots de passe ne correspondent pas.';
        msgEl.hidden = false;
        return;
      }
      const sb = getSupabaseConfig();
      if (!sb) return;
      if (btnEl) btnEl.disabled = true;
      try {
        const res = await fetch(`${sb.url}/auth/v1/user`, {
          method: 'PUT',
          headers: {
            apikey: sb.key,
            Authorization: `Bearer ${accessToken}`,
            'Content-Type': 'application/json'
          },
          body: JSON.stringify({ password: p1 })
        });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
          msgEl.style.color = '#ff8596';
          msgEl.textContent = data.msg || data.message || 'Lien expiré ou invalide. Demandez un nouveau lien.';
          msgEl.hidden = false;
          if (btnEl) btnEl.disabled = false;
          return;
        }
        msgEl.style.color = '#7ce8a6';
        msgEl.textContent = 'Mot de passe mis à jour avec succès ✓';
        msgEl.hidden = false;
        setTimeout(() => {
          closeModal();
          openAuthModal('login');
        }, 1200);
      } catch {
        msgEl.style.color = '#ff8596';
        msgEl.textContent = 'Erreur réseau lors de la mise à jour.';
        msgEl.hidden = false;
        if (btnEl) btnEl.disabled = false;
      }
    });
  }

  async function handleAuthCallbackHash() {
    const hash = window.location.hash || '';
    if (!hash.includes('access_token=')) return;
    const params = new URLSearchParams(hash.replace(/^#/, ''));
    const accessToken = params.get('access_token');
    const refreshToken = params.get('refresh_token');
    const expiresIn = Number(params.get('expires_in') || 3600);
    const type = params.get('type');
    if (!accessToken) return;
    history.replaceState(null, '', window.location.pathname + window.location.search);

    if (type === 'recovery') {
      openResetPasswordModal(accessToken);
      return;
    }

    const sb = getSupabaseConfig();
    if (!sb) return;
    try {
      const res = await fetch(`${sb.url}/auth/v1/user`, {
        headers: { apikey: sb.key, Authorization: `Bearer ${accessToken}` }
      });
      if (!res.ok) return;
      const u = await res.json();
      const email = String(u.email || '').trim().toLowerCase();
      if (!email) return;
      const displayName = u.user_metadata?.full_name || u.user_metadata?.name || email.substring(0, email.indexOf('@'));
      let memberRows = await supabaseRequest(`cinevo_members?email=eq.${encodeURIComponent(email)}&select=*`);
      let member = Array.isArray(memberRows) && memberRows.length ? memberRows[0] : null;
      if (!member) {
        await supabaseRequest('cinevo_members', {
          method: 'POST',
          body: JSON.stringify({ email, name: displayName, plan: 'free', role: 'member' })
        });
        member = { email, name: displayName, plan: 'free', role: 'member' };
      }
      state.user = {
        email,
        name: member.name || displayName,
        plan: member.plan || 'free',
        role: member.role || 'member',
        accessToken,
        refreshToken,
        tokenExpiresAt: Math.floor(Date.now() / 1000) + expiresIn
      };
      saveUser(state.user);
      renderAuthHeader();
      renderPage();
    } catch {
      // Ignore OAuth callback error
    }
  }

  function openAuthModal(defaultTab = 'register', contextItem = state.pendingWatchItem) {
    const contextBanner = contextItem
      ? `
        <div class="auth-context-banner">
          <img src="${contextItem.poster}" alt="${escapeHtml(contextItem.title)}" />
          <div>
            <div style="font-size: 0.76rem; text-transform: uppercase; letter-spacing: 0.08em; color: #f3c4cc; font-weight: 700;">Lecture prête</div>
            <div style="font-family: var(--font-display); font-weight: 600; font-size: 0.96rem;">Connectez-vous ou créez un compte pour regarder « ${escapeHtml(contextItem.title)} »</div>
          </div>
        </div>
      `
      : '';

    openModal(`
      <div class="modal-card narrow">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel">
          ${contextBanner}
          <div class="auth-tabs">
            <button class="auth-tab ${defaultTab === 'register' ? 'active' : ''}" data-auth-tab="register">Créer un compte</button>
            <button class="auth-tab ${defaultTab === 'login' ? 'active' : ''}" data-auth-tab="login">Se connecter</button>
          </div>

          <form id="authForm" autocomplete="on">
            <div class="form-group" id="nameGroup" style="${defaultTab === 'login' ? 'display:none;' : ''}">
              <label class="form-label" for="authName">Nom complet</label>
              <input class="form-input" id="authName" name="name" type="text" autocomplete="name" placeholder="Ex. Camille Laurent" />
            </div>
            <div class="form-group">
              <label class="form-label" for="authEmail">Adresse e-mail</label>
              <input class="form-input" id="authEmail" name="email" type="email" autocomplete="username" placeholder="camille@exemple.fr" required />
            </div>
            <div class="form-group">
              <div style="display:flex; justify-content:space-between; align-items:center;">
                <label class="form-label" for="authPassword">Mot de passe</label>
                <button type="button" id="forgotPwdBtn" style="display:${defaultTab === 'login' ? 'inline-block' : 'none'}; background:none; border:none; color:#f3c4cc; font-size:0.78rem; text-decoration:underline; cursor:pointer; padding:0;">Mot de passe oublié ?</button>
              </div>
              <div style="position:relative; display:flex; align-items:center;">
                <input class="form-input" id="authPassword" name="password" type="password" autocomplete="current-password" placeholder="••••••••" required minlength="6" style="padding-right: 2.7rem;" />
                <button type="button" id="togglePwdBtn" aria-label="Afficher / masquer le mot de passe" style="position:absolute; right:0.65rem; background:none; border:none; color:var(--text-secondary); cursor:pointer; font-size:0.85rem;">👁</button>
              </div>
            </div>
            <div class="form-error" id="authError" hidden></div>
            <button type="submit" class="btn btn-primary btn-lg btn-block" id="authSubmitBtn">
              ${defaultTab === 'register' ? 'Créer mon compte et continuer' : 'Se connecter'}
            </button>
          </form>

          <div style="display:flex; align-items:center; gap:0.75rem; margin: 0.2rem 0;">
            <span style="flex:1; height:1px; background:rgba(255,255,255,0.12);"></span>
            <span style="font-size:0.75rem; color:var(--text-secondary); text-transform:uppercase; letter-spacing:0.08em;">ou</span>
            <span style="flex:1; height:1px; background:rgba(255,255,255,0.12);"></span>
          </div>

          <button type="button" id="oauthGoogleBtn" style="display:flex; align-items:center; justify-content:center; gap:0.65rem; width:100%; padding:0.75rem 1rem; border-radius:8px; background:#ffffff; color:#1f1f1f; font-weight:600; font-size:0.92rem; border:1px solid #dadce0; cursor:pointer;">
            <svg width="18" height="18" viewBox="0 0 48 48" aria-hidden="true">
              <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"/>
              <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"/>
              <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"/>
              <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"/>
            </svg>
            Continuer avec Google
          </button>
        </div>
      </div>
    `);

    let currentTab = defaultTab;
    const nameGroup = document.getElementById('nameGroup');
    const submitBtn = document.getElementById('authSubmitBtn');
    const errorEl = document.getElementById('authError');
    const pwdInput = document.getElementById('authPassword');
    const togglePwdBtn = document.getElementById('togglePwdBtn');

    if (togglePwdBtn && pwdInput) {
      togglePwdBtn.addEventListener('click', () => {
        const isPwd = pwdInput.type === 'password';
        pwdInput.type = isPwd ? 'text' : 'password';
      });
    }

    const forgotPwdBtn = document.getElementById('forgotPwdBtn');
    if (forgotPwdBtn) {
      forgotPwdBtn.addEventListener('click', () => {
        const prefill = document.getElementById('authEmail')?.value.trim() || '';
        openForgotPasswordModal(prefill);
      });
    }

    const startOAuth = (provider) => {
      const sb = getSupabaseConfig();
      if (!sb) return;
      const redirectTo = `${window.location.origin}${window.location.pathname}`;
      window.location.href = `${sb.url}/auth/v1/authorize?provider=${encodeURIComponent(provider)}&redirect_to=${encodeURIComponent(redirectTo)}`;
    };
    document.getElementById('oauthGoogleBtn')?.addEventListener('click', () => startOAuth('google'));

    modalRoot.querySelectorAll('[data-auth-tab]').forEach((tab) => {
      tab.addEventListener('click', () => {
        currentTab = tab.getAttribute('data-auth-tab');
        modalRoot.querySelectorAll('[data-auth-tab]').forEach((t) => t.classList.toggle('active', t === tab));
        nameGroup.style.display = currentTab === 'register' ? 'block' : 'none';
        if (forgotPwdBtn) forgotPwdBtn.style.display = currentTab === 'login' ? 'inline-block' : 'none';
        submitBtn.textContent = currentTab === 'register' ? 'Créer mon compte et continuer' : 'Se connecter';
        errorEl.hidden = true;
      });
    });

    document.getElementById('authForm').addEventListener('submit', async (e) => {
      e.preventDefault();
      const email = document.getElementById('authEmail').value.trim().toLowerCase();
      const password = pwdInput.value;
      const name = document.getElementById('authName').value.trim();

      if (!email || password.length < 6) {
        errorEl.textContent = 'Veuillez saisir une adresse e-mail valide et un mot de passe (6 caractères min.).';
        errorEl.hidden = false;
        return;
      }

      const pwdHash = await hashPassword(password);
      const sb = getSupabaseConfig();
      const accounts = loadAccounts();
      const existing = accounts.find((a) => a.email.toLowerCase() === email);

      if (currentTab === 'register') {
        let signupSession = null;
        if (sb) {
          const sbRes = await supabaseAuth('signup', {
            email,
            password,
            data: { name: name || email.split('@')[0] }
          });
          if (sbRes && !sbRes.ok) {
            errorEl.textContent = sbRes.data?.msg || sbRes.data?.error_description || 'Erreur lors de la création du compte.';
            errorEl.hidden = false;
            return;
          }
          signupSession = sbRes?.data || null;
        } else if (existing) {
          errorEl.textContent = 'Un compte existe déjà avec cette adresse e-mail. Connectez-vous.';
          errorEl.hidden = false;
          return;
        }
        const now = Math.floor(Date.now() / 1000);
        saveUser({
          name: name || email.split('@')[0],
          email,
          passwordHash: pwdHash,
          accessToken: signupSession?.access_token || null,
          refreshToken: signupSession?.refresh_token || null,
          tokenExpiresAt: Number(signupSession?.expires_at || (now + Number(signupSession?.expires_in || 3600))),
          role: 'member',
          plan: null,
          screens: ['Cet appareil (Navigateur actif)']
        });
        // Étape 4 : Choix de l'offre immédiatement après l'inscription
        openPlansModal(state.pendingWatchItem);
      } else {
        if (sb) {
          const sbRes = await supabaseAuth('token?grant_type=password', { email, password });
          if (sbRes && !sbRes.ok) {
            const localMatch =
              existing &&
              email === DEFAULT_PREMIUM_ACCOUNT.email &&
              (existing.passwordHash ? existing.passwordHash === pwdHash : existing.password === password);
            if (localMatch) {
              saveUser(existing);
            } else {
              errorEl.textContent = 'Identifiants incorrects ou compte inexistant.';
              errorEl.hidden = false;
              return;
            }
          } else {
            await syncMembersFromSupabase();
            const syncedAcc = loadAccounts().find((a) => a.email.toLowerCase() === email);
            const userName = sbRes?.data?.user?.user_metadata?.name || syncedAcc?.name || existing?.name || email.split('@')[0];
            saveUser({
              ...(existing || {}),
              ...(syncedAcc || {}),
              name: userName,
              email,
              accessToken: sbRes?.data?.access_token || null,
              refreshToken: sbRes?.data?.refresh_token || existing?.refreshToken || null,
              tokenExpiresAt: Number(sbRes?.data?.expires_at || (Math.floor(Date.now() / 1000) + Number(sbRes?.data?.expires_in || 3600))),
              role: syncedAcc?.role || existing?.role || (email === DEFAULT_PREMIUM_ACCOUNT.email ? 'admin' : 'member'),
              plan: syncedAcc?.plan || existing?.plan || null
            });
          }
        } else {
          if (!existing) {
            errorEl.textContent = 'Aucun compte trouvé pour cette adresse e-mail.';
            errorEl.hidden = false;
            return;
          }
          const isMatch = existing.passwordHash
            ? existing.passwordHash === pwdHash
            : existing.password === password;
          if (!isMatch) {
            errorEl.textContent = 'Mot de passe incorrect.';
            errorEl.hidden = false;
            return;
          }
          saveUser(existing);
        }
        if (!state.user.plan) {
          openPlansModal(state.pendingWatchItem);
        } else {
          openProfilesModal(state.pendingWatchItem);
        }
      }
    });
  }

  /* ========================================================================
     Étape 4 : Choix de l'offre (Offre gratuite vs Offre Premium)
     ======================================================================== */

  function openPlansModal(contextItem = state.pendingWatchItem) {
    const subtitle = contextItem
      ? `Sélectionnez votre formule pour lancer « ${escapeHtml(contextItem.title)} ».`
      : 'Choisissez la formule adaptée à votre façon de vivre le cinéma.';

    openModal(`
      <div class="modal-card wide">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="plans-panel">
          <div class="plans-header">
            <div class="hero-eyebrow" style="margin-bottom: 0.8rem;">
              <span class="hero-dot"></span>
              <span>Abonnements Cinevo</span>
            </div>
            <h2>Choisissez votre offre</h2>
            <p style="color: var(--text-secondary);">${subtitle}</p>
          </div>

          <div class="plans-grid-3">
            <!-- Offre Standard -->
            <div class="plan-card">
              <div>
                <div style="font-size:0.72rem; font-weight:700; letter-spacing:0.1em; text-transform:uppercase; color:var(--text-muted); margin-bottom:0.25rem;">ESSENTIEL</div>
                <h3 class="plan-name">Offre Standard</h3>
                <p style="font-size: 0.85rem; color: var(--text-muted);">Catalogue web gratuit avec publicités.</p>
                <div class="plan-price">0 € <span>/ mois</span></div>
                <div class="sub-spec-list">
                  <div class="sub-spec-row"><span>Publicités</span><strong>Avec publicités</strong></div>
                  <div class="sub-spec-row"><span>Qualité vidéo</span><strong>720p HD</strong></div>
                  <div class="sub-spec-row"><span>Dolby Vision &amp; HDR10+</span><strong>—</strong></div>
                  <div class="sub-spec-row"><span>Dolby Atmos</span><strong>—</strong></div>
                  <div class="sub-spec-row"><span>Écrans simultanés</span><strong>1 écran</strong></div>
                  <div class="sub-spec-row"><span>App Cinevo TV+</span><strong>—</strong></div>
                </div>
              </div>
              <button class="btn btn-secondary btn-lg btn-block" id="chooseFreePlanBtn">
                Choisir Standard
              </button>
            </div>

            <!-- Offre Premium -->
            <div class="plan-card premium">
              <div>
                <div style="font-size:0.72rem; font-weight:700; letter-spacing:0.1em; text-transform:uppercase; color:#ff8596; margin-bottom:0.25rem;">TV + WEB 1080P SANS PUB</div>
                <h3 class="plan-name">Offre Premium</h3>
                <p style="font-size: 0.85rem; color: #e2cfd4;">App Cinevo TV+ &amp; Site web en 1080p sans coupure.</p>
                <div class="plan-price">9,99 € <span>/ mois</span></div>
                <div class="sub-spec-list">
                  <div class="sub-spec-row"><span>Publicités</span><strong>Aucune publicité</strong></div>
                  <div class="sub-spec-row"><span>Qualité maximale</span><strong>1080p Full HD</strong></div>
                  <div class="sub-spec-row"><span>Dolby Vision &amp; HDR10+</span><strong>—</strong></div>
                  <div class="sub-spec-row"><span>Dolby Atmos</span><strong>—</strong></div>
                  <div class="sub-spec-row"><span>Écrans simultanés</span><strong>3 écrans</strong></div>
                  <div class="sub-spec-row"><span>App Cinevo TV+</span><strong style="color:#7ce8a6;">✓ Incluse (1080p)</strong></div>
                </div>
              </div>
              ${
                window.NOCTURNE_PAYMENT_CONFIG?.premiumAvailable
                  ? `<button class="btn btn-primary btn-lg btn-block" id="choosePremiumPlanBtn">Choisir Premium</button>`
                  : `<button class="btn btn-secondary btn-lg btn-block" id="choosePremiumPlanBtn" disabled style="opacity:0.65; cursor:not-allowed;">Bientôt disponible</button>`
              }
            </div>

            <!-- Offre Ultra -->
            <div class="plan-card ultra">
              <span class="plan-ribbon" style="background:linear-gradient(135deg,#ffd984,#d99b26); color:#070607;">4K DOLBY VISION &amp; ATMOS</span>
              <div>
                <div style="font-size:0.72rem; font-weight:700; letter-spacing:0.1em; text-transform:uppercase; color:#ffd984; margin-bottom:0.25rem;">CINÉMA ULTRA</div>
                <h3 class="plan-name">Offre Ultra</h3>
                <p style="font-size: 0.85rem; color: #f4e3b8;">Qualité maximale 4K HDR10+ &amp; Atmos sur TV et Web.</p>
                <div class="plan-price">16,99 € <span>/ mois</span></div>
                <div class="sub-spec-list">
                  <div class="sub-spec-row"><span>Publicités</span><strong>Aucune publicité</strong></div>
                  <div class="sub-spec-row"><span>Qualité ultime</span><strong>4K UHD (2160p)</strong></div>
                  <div class="sub-spec-row"><span>Dolby Vision &amp; HDR10+</span><strong style="color:#ffd984;">✓ Inclus</strong></div>
                  <div class="sub-spec-row"><span>Dolby Atmos</span><strong style="color:#ffd984;">✓ Inclus</strong></div>
                  <div class="sub-spec-row"><span>Écrans simultanés</span><strong>5 écrans</strong></div>
                  <div class="sub-spec-row"><span>App Cinevo TV+</span><strong style="color:#ffd984;">✓ Incluse (4K HDR)</strong></div>
                </div>
              </div>
              ${
                window.NOCTURNE_PAYMENT_CONFIG?.premiumAvailable
                  ? `<button class="btn btn-primary btn-lg btn-block" id="chooseUltraPlanBtn">Passer à Ultra</button>`
                  : `<button class="btn btn-secondary btn-lg btn-block" id="chooseUltraPlanBtn" disabled style="opacity:0.65; cursor:not-allowed;">Bientôt disponible</button>`
              }
            </div>
          </div>
        </div>
      </div>
    `);

    document.getElementById('chooseFreePlanBtn').addEventListener('click', () => {
      if (!state.user) {
        openAuthModal('register', contextItem);
        return;
      }
      saveUser({ ...state.user, plan: 'free' });
      if (state.pendingWatchItem) {
        openPlayerModal(state.pendingWatchItem);
      } else {
        closeModal();
      }
    });

    document.getElementById('choosePremiumPlanBtn').addEventListener('click', () => {
      if (!window.NOCTURNE_PAYMENT_CONFIG?.premiumAvailable) return;
      if (!state.user) {
        openAuthModal('register', contextItem);
        return;
      }
      const stripeLink = window.NOCTURNE_PAYMENT_CONFIG?.stripePremiumLink;
      if (stripeLink) {
        const url = new URL(stripeLink);
        if (state.user.email) url.searchParams.set('prefilled_email', state.user.email);
        window.open(url.toString(), '_blank', 'noopener');
        return;
      }
      saveUser({ ...state.user, plan: 'premium' });
      if (state.pendingWatchItem) {
        openPlayerModal(state.pendingWatchItem);
      } else {
        closeModal();
      }
    });
  }

  function openUpgradeNoticeModal(item) {
    openModal(`
      <div class="modal-card narrow">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel" style="text-align: center;">
          <div class="hero-eyebrow" style="margin-bottom: 1rem;">
            <span class="hero-dot"></span>
            <span>Programme Premium</span>
          </div>
          <h2 style="font-family: var(--font-display); font-size: 1.5rem; margin-bottom: 0.75rem;">
            « ${escapeHtml(item.title)} » est réservé à l'offre Premium
          </h2>
          <p style="color: var(--text-secondary); margin-bottom: 1.75rem;">
            Votre compte utilise actuellement l'offre gratuite. Passez à l'offre Premium pour débloquer ce programme en 4K HDR et profiter d'une lecture sans publicité.
          </p>
          <div style="display: flex; flex-direction: column; gap: 0.75rem;">
            <button class="btn btn-primary btn-lg btn-block" id="upgradeNowBtn">Découvrir l'offre Premium</button>
            <button class="btn btn-ghost btn-block" data-close-modal>Retour au catalogue</button>
          </div>
        </div>
      </div>
    `);

    document.getElementById('upgradeNowBtn').addEventListener('click', () => openPlansModal(item));
  }

  function getMaxScreens() {
    if (state.user?.plan === 'ultra') return 5;
    if (state.user?.plan === 'premium') return 3;
    return 1;
  }

  function getActiveScreens() {
    if (!state.user) return [];
    const max = getMaxScreens();
    const screens = Array.isArray(state.user.screens) && state.user.screens.length
      ? state.user.screens
      : ['Cet appareil (Navigateur actif)'];
    return screens.slice(0, max);
  }

  const PROFILE_WALLPAPERS = [
    { id: 'avatar-f1', src: 'assets/avatars/avatar-f1.jpg' },
    { id: 'avatar-f2', src: 'assets/avatars/avatar-f2.jpg' },
    { id: 'avatar-f3', src: 'assets/avatars/avatar-f3.jpg' },
    { id: 'avatar-f4', src: 'assets/avatars/avatar-f4.jpg' },
    { id: 'avatar-m1', src: 'assets/avatars/avatar-m1.jpg' },
    { id: 'avatar-m2', src: 'assets/avatars/avatar-m2.jpg' },
    { id: 'avatar-m3', src: 'assets/avatars/avatar-m3.jpg' },
    { id: 'avatar-m4', src: 'assets/avatars/avatar-m4.jpg' }
  ];

  let adminListFilter = 'all'; // 'all' | 'film' | 'serie'

  function renderAdminPage() {
    if (!state.user || state.user.role !== 'admin') {
      setRoute('accueil');
      return;
    }
    const customItems = CATALOG.filter((c) => !LEGACY_TEST_IDS.has(c.id));
    const filteredCustom = customItems.filter((c) => adminListFilter === 'all' || c.type === adminListFilter);

    let editingItemId = null;

    appRoot.innerHTML = `
      <section class="profile-page">
        <div class="profile-hero-banner">
          <div>
            <div style="font-size:0.75rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#ffd984;">Espace Administrateur Privé</div>
            <h1 style="font-family:var(--font-display); font-size:clamp(1.6rem, 3vw, 2.2rem); font-weight:800;">Studio Catalogue Cinevo</h1>
            <div style="font-size:0.86rem; color:var(--text-secondary);">Ajoutez et gérez vos films, séries, saisons et épisodes avec Hovod (/embed, /watch, .m3u8) ou MP4.</div>
          </div>
          <button class="btn btn-secondary btn-sm" id="backFromAdminBtn">← Retour à l'accueil</button>
        </div>

        <div class="profile-dashboard-grid">
          <div class="profile-box full-width">
            <div class="profile-box-title">
              <span>Importer une fiche depuis TMDB (themoviedb.org)</span>
            </div>
            <div style="display:flex; flex-wrap:wrap; gap:0.65rem; align-items:center;">
              <input class="form-input" id="tmdbKeyInput" type="text" placeholder="Clé API TMDB (v3)" value="${escapeHtml(window.NOCTURNE_TMDB_CONFIG?.apiKey || '')}" style="max-width:260px;" />
              <input class="form-input" id="tmdbQueryInput" type="text" placeholder="Rechercher un film ou série (ex. Interstellar)..." style="flex:1; min-width:220px;" />
              <button type="button" class="btn btn-secondary btn-sm" id="tmdbSearchBtn">Rechercher TMDB</button>
            </div>
            <div id="tmdbResultsBox" style="margin-top:0.85rem; display:grid; grid-template-columns:repeat(auto-fill, minmax(240px, 1fr)); gap:0.65rem;"></div>
          </div>

          <div class="profile-box full-width">
            <div class="profile-box-title"><span id="admFormHeading">Ajouter un Film ou un Épisode de Série</span></div>
            <form id="adminAddMediaForm" class="admin-form-grid" style="display:grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 1rem;">
              <div class="form-group">
                <label class="form-label" for="admTitle">Titre *</label>
                <input class="form-input" id="admTitle" type="text" placeholder="Ex. Le Dernier Acte" required />
              </div>
              <div class="form-group">
                <label class="form-label" for="admType">Type</label>
                <select class="form-input" id="admType">
                  <option value="film">Film</option>
                  <option value="serie">Série</option>
                </select>
              </div>
              <div class="form-group">
                <label class="form-label" for="admYear">Année</label>
                <input class="form-input" id="admYear" type="number" value="2026" min="1950" max="2030" required />
              </div>
              <div class="form-group">
                <label class="form-label" for="admReleaseDate">Date de sortie (privée)</label>
                <input class="form-input" id="admReleaseDate" type="date" />
                <small style="color:var(--text-muted);font-size:.72rem;">Visible uniquement dans Studio Admin. Préremplie depuis TMDB.</small>
              </div>
              <div class="form-group">
                <label class="form-label" for="admDurationHours">Durée (Heures &amp; Minutes)</label>
                <div style="display:flex; gap:0.45rem; align-items:center;">
                  <input class="form-input" id="admDurationHours" type="number" min="0" max="24" value="2" aria-label="Heures" style="width:76px;" required />
                  <span style="color:var(--text-muted); font-size:0.86rem;">h</span>
                  <input class="form-input" id="admDurationMinutes" type="number" min="0" max="59" value="5" aria-label="Minutes" style="width:76px;" required />
                  <span style="color:var(--text-muted); font-size:0.86rem;">min</span>
                </div>
              </div>
              <div class="form-group">
                <label class="form-label" for="admGenre">Genres (identification automatique possible)</label>
                <select class="form-input" id="admGenre" multiple size="5" aria-describedby="admGenreHelp">
                  <option value="Action">Action</option>
                  <option value="Animation">Animation</option>
                  <option value="Aventure">Aventure</option>
                  <option value="Biopic">Biopic</option>
                  <option value="Comédie">Comédie</option>
                  <option value="Documentaire">Documentaire</option>
                  <option value="Drame">Drame</option>
                  <option value="Espionnage">Espionnage</option>
                  <option value="Famille">Famille</option>
                  <option value="Fantastique">Fantastique</option>
                  <option value="Guerre">Guerre</option>
                  <option value="Historique">Historique</option>
                  <option value="Horreur">Horreur</option>
                  <option value="Musical">Musical</option>
                  <option value="Mystère">Mystère</option>
                  <option value="Policier">Policier</option>
                  <option value="Romance">Romance</option>
                  <option value="Science-Fiction">Science-Fiction</option>
                  <option value="Sport">Sport</option>
                  <option value="Thriller" selected>Thriller</option>
                  <option value="Western">Western</option>
                </select>
                <small id="admGenreHelp" style="display:block;color:var(--text-muted);font-size:.76rem;margin-top:.35rem;">Plusieurs genres peuvent être sélectionnés. L'identification TMDB les cochera automatiquement après vérification.</small>
              </div>
              <div class="form-group">
                <label class="form-label" for="admPlatform">Distribution (Plateforme de streaming)</label>
                <select class="form-input" id="admPlatform">
                  <option value="Cinevo Original">Cinevo Original</option>
                  <option value="Netflix">Netflix</option>
                  <option value="Prime Video">Prime Video</option>
                  <option value="Disney+">Disney+</option>
                  <option value="Apple TV+">Apple TV+</option>
                  <option value="Max (HBO)">Max (HBO)</option>
                  <option value="Paramount+">Paramount+</option>
                  <option value="Peacock">Peacock</option>
                  <option value="Hulu">Hulu</option>
                  <option value="Canal+">Canal+</option>
                  <option value="OCS">OCS</option>
                  <option value="TF1+">TF1+</option>
                  <option value="M6+">M6+</option>
                  <option value="France.tv">France.tv</option>
                  <option value="Arte">Arte</option>
                  <option value="Rakuten TV">Rakuten TV</option>
                  <option value="Crunchyroll">Crunchyroll</option>
                  <option value="Anime Digital Network">Anime Digital Network</option>
                  <option value="Wakanim">Wakanim</option>
                  <option value="MUBI">MUBI</option>
                  <option value="Universal Pictures">Universal Pictures</option>
                  <option value="Warner Bros.">Warner Bros.</option>
                  <option value="Sony Pictures">Sony Pictures</option>
                  <option value="20th Century Studios">20th Century Studios</option>
                  <option value="StudioCanal">StudioCanal</option>
                  <option value="Pathé">Pathé</option>
                  <option value="Gaumont">Gaumont</option>
                  <option value="A24">A24</option>
                  <option value="Lionsgate">Lionsgate</option>
                  <option value="MGM">MGM</option>
                </select>
              </div>
              <div class="form-group">
                <label class="form-label" for="admDirector">Réalisation</label>
                <input class="form-input" id="admDirector" type="text" placeholder="Ex. Christopher Nolan" />
              </div>
              <div class="form-group" style="grid-column: 1 / -1;">
                <label class="form-label" for="admActorInput">Acteurs (ajoutez-en plusieurs)</label>
                <div style="display:flex; gap:0.5rem; align-items:center;">
                  <input class="form-input" id="admActorInput" type="text" placeholder="Ex. Matt Damon (puis + Ajouter ou Entrée)" style="flex:1;" />
                  <button type="button" class="btn btn-secondary btn-sm" id="admAddActorBtn">+ Ajouter</button>
                </div>
                <div id="admActorsTags" style="display:flex; flex-wrap:wrap; gap:0.4rem; margin-top:0.5rem;"></div>
              </div>
              <div class="form-group">
                <label class="form-label" for="admPoster">URL de l'affiche (ou par défaut)</label>
                <input class="form-input" id="admPoster" type="text" value="assets/posters/hero-eclipse.jpg" />
              </div>
              <div class="form-group" style="grid-column: 1 / -1; display:grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 0.85rem; padding: 0.9rem; border-radius: var(--radius-sm); background: rgba(255,255,255,0.03); border: 1px solid var(--border-subtle);">
                <div class="form-group" style="margin:0;">
                  <label class="form-label" for="admStream720">Lien Offre Standard (720p uniquement)</label>
                  <input class="form-input" id="admStream720" type="url" placeholder="https://player.vimeo.com/.../720p/..." />
                </div>
                <div class="form-group" style="margin:0;">
                  <label class="form-label" for="admStream1080">Lien Offre Premium (1080p uniquement)</label>
                  <input class="form-input" id="admStream1080" type="url" placeholder="https://player.vimeo.com/.../1080p/..." />
                </div>
                <div class="form-group" style="margin:0;">
                  <label class="form-label" for="admStream4k">Lien Offre Ultra (4K / 2160p uniquement)</label>
                  <input class="form-input" id="admStream4k" type="url" placeholder="https://player.vimeo.com/.../2160p/..." />
                </div>
              </div>
              <div id="admEpisodeFields" style="grid-column: 1 / -1; display:none; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 1rem; padding: 0.85rem; border-radius: var(--radius-sm); background: rgba(255,255,255,0.03); border: 1px solid var(--border-subtle);">
                <div class="form-group">
                  <label class="form-label" for="admSeasonNum">Saison n° *</label>
                  <input class="form-input" id="admSeasonNum" type="number" min="1" value="1" />
                </div>
                <div class="form-group">
                  <label class="form-label" for="admEpisodeNum">Épisode n° *</label>
                  <input class="form-input" id="admEpisodeNum" type="number" min="1" value="1" />
                </div>
                <div class="form-group">
                  <label class="form-label" for="admEpisodeTitle">Titre de l'épisode (optionnel)</label>
                  <input class="form-input" id="admEpisodeTitle" type="text" placeholder="Ex. Chapitre 1 — Le Départ" />
                </div>
              </div>
              <div class="form-group" style="grid-column: 1 / -1;">
                <label class="form-label" for="admSynopsis">Synopsis</label>
                <input class="form-input" id="admSynopsis" type="text" placeholder="Résumé du programme..." required />
              </div>
              <div style="grid-column: 1 / -1; display:flex; align-items:center; flex-wrap:wrap; gap:0.75rem;">
                <button type="submit" class="btn btn-primary" id="admSubmitBtn">Publier dans le catalogue</button>
                <button type="button" class="btn btn-ghost" id="admResetFormBtn">Effacer le formulaire</button>
                <span id="admSuccessMsg" style="font-size:0.84rem; color:#7ce8a6;" hidden>Programme enregistré dans le catalogue !</span>
              </div>
            </form>
          </div>

          <div class="profile-box full-width">
            <div class="profile-box-title" style="flex-wrap:wrap; gap:0.75rem;">
              <span>Base de données — Programmes ajoutés (${filteredCustom.length})</span>
              <div style="display:flex; align-items:center; gap:0.5rem; flex-wrap:wrap;">
                <button type="button" class="filter-pill ${adminListFilter === 'all' ? 'active' : ''}" data-adm-filter="all">Tous</button>
                <button type="button" class="filter-pill ${adminListFilter === 'film' ? 'active' : ''}" data-adm-filter="film">Films</button>
                <button type="button" class="filter-pill ${adminListFilter === 'serie' ? 'active' : ''}" data-adm-filter="serie">Séries</button>
                ${filteredCustom.length ? `<button type="button" class="btn btn-ghost btn-sm" id="admClearAllBtn" style="color:#ff8596;">Supprimer (${adminListFilter === 'all' ? 'Tout' : adminListFilter === 'film' ? 'Films' : 'Séries'})</button>` : ''}
              </div>
            </div>
            ${
              filteredCustom.length
                ? filteredCustom
                    .map(
                      (c) => `
                  <div class="setting-row" style="gap:0.75rem; flex-wrap:wrap;">
                    <div style="flex:1; min-width:180px;">
                      <strong>${escapeHtml(c.title)}</strong> (${c.type === 'film' ? 'Film' : 'Série'} • ${c.year})${Array.isArray(c.episodes) && c.episodes.length ? ` • <span style="color:var(--text-muted); font-size:0.8rem;">${c.episodes.length} épisode(s)</span>` : ''}
                      <div id="admRowStatus-${escapeHtml(c.id)}" style="font-size:0.76rem; color:var(--text-muted);"></div>
                    </div>
                    <div style="display:flex; gap:0.45rem; flex-wrap:wrap;">
                      <button type="button" class="btn btn-secondary btn-sm" data-adm-check="${escapeHtml(c.id)}">Vérifier</button>
                      <button type="button" class="btn btn-secondary btn-sm" data-adm-genres="${escapeHtml(c.id)}">Identifier les genres</button>
                      <button type="button" class="btn btn-secondary btn-sm" data-adm-edit="${escapeHtml(c.id)}">Modifier</button>
                      <button type="button" class="btn btn-ghost btn-sm" data-adm-del="${escapeHtml(c.id)}" style="color:#ff8596;">Supprimer</button>
                    </div>
                  </div>
                `
                    )
                    .join('')
                : `<p style="font-size:0.86rem; color:var(--text-muted);">Aucun programme enregistré dans cette catégorie.</p>`
            }
          </div>
          <div class="profile-box full-width">
            <div class="profile-box-title">
              <span>Gestion des Bannières (Accueil, Films, Séries)</span>
              <span class="meta-badge">${customBanners.length} bannière(s)</span>
            </div>
            <p style="font-size:0.82rem; color:var(--text-muted); margin-bottom:0.75rem;">
              Sélectionnez n’importe quel film ou série de votre base de données pour le mettre en avant dans les bannières (ou modifiez les bannières existantes).
            </p>
            <form id="admBannerForm" style="display:grid; grid-template-columns: repeat(auto-fit, minmax(190px, 1fr)); gap:0.75rem; margin-bottom:0.9rem;">
              <div class="form-group" style="margin:0;">
                <label class="form-label" for="admBannerMediaSelect">Programme de la base *</label>
                <select class="form-input" id="admBannerMediaSelect" required>
                  ${CATALOG.map((m) => `<option value="${escapeHtml(m.id)}">${escapeHtml(m.title)} (${m.type === 'serie' ? 'Série' : 'Film'})</option>`).join('')}
                </select>
              </div>
              <div class="form-group" style="margin:0;">
                <span class="form-label">Pages affichées (1, 2 ou toutes)</span>
                <div id="admBannerRoutesGroup" style="display:flex; gap:0.85rem; flex-wrap:wrap; align-items:center; min-height:42px; padding:0.4rem 0.65rem; border-radius:var(--radius-sm); background:rgba(255,255,255,0.04); border:1px solid var(--border-subtle);">
                  <label style="display:inline-flex; align-items:center; gap:0.35rem; font-size:0.86rem; cursor:pointer;">
                    <input type="checkbox" name="admBannerRouteOpt" value="accueil" checked /> Accueil
                  </label>
                  <label style="display:inline-flex; align-items:center; gap:0.35rem; font-size:0.86rem; cursor:pointer;">
                    <input type="checkbox" name="admBannerRouteOpt" value="films" /> Films
                  </label>
                  <label style="display:inline-flex; align-items:center; gap:0.35rem; font-size:0.86rem; cursor:pointer;">
                    <input type="checkbox" name="admBannerRouteOpt" value="series" /> Séries
                  </label>
                </div>
              </div>
              <div class="form-group" style="margin:0;">
                <label class="form-label" for="admBannerOrder">Ordre</label>
                <input class="form-input" id="admBannerOrder" type="number" min="1" value="${customBanners.length + 1}" />
              </div>
              <div class="form-group" style="margin:0; grid-column: 1 / -1;">
                <label class="form-label" for="admBannerUrl">URL image bannière (optionnel — sinon TMDB / affiche)</label>
                <input class="form-input" id="admBannerUrl" type="url" placeholder="https://image.tmdb.org/t/p/w1280/..." />
              </div>
              <div style="grid-column: 1 / -1; display:flex; gap:0.65rem; flex-wrap:wrap; align-items:center;">
                <button type="submit" class="btn btn-primary btn-sm" id="admBannerSubmitBtn">Ajouter à la bannière</button>
                <button type="button" class="btn btn-ghost btn-sm" id="admBannerCancelBtn" hidden>Annuler</button>
                <span id="admBannerStatusMsg" style="font-size:0.82rem; color:#7ce8a6;" hidden></span>
              </div>
            </form>
            <div id="admBannersList" style="display:grid; gap:0.55rem;">
              ${
                customBanners.length
                  ? customBanners
                      .slice()
                      .sort((a, b) => (Number(a.sort_order) || 99) - (Number(b.sort_order) || 99))
                      .map((b) => {
                        const media = CATALOG.find((m) => String(m.id) === String(b.media_id));
                        const routeNames = { accueil: 'Accueil', films: 'Films', series: 'Séries', all: 'Toutes' };
                        const routeLabel = String(b.target_route || 'accueil')
                          .split(',')
                          .map((r) => routeNames[r.trim()] || r.trim())
                          .filter(Boolean)
                          .join(', ');
                        return `
                        <div style="display:flex; align-items:center; justify-content:space-between; gap:0.75rem; padding:0.65rem 0.85rem; border-radius:var(--radius-sm); background:rgba(255,255,255,0.03); border:1px solid var(--border-subtle); flex-wrap:wrap;">
                          <div style="min-width:180px;">
                            <strong style="font-size:0.9rem;">#${Number(b.sort_order) || 1} • ${escapeHtml(media?.title || b.media_id)}</strong>
                            <div style="font-size:0.78rem; color:var(--text-secondary);">Page : ${routeLabel} • ${b.active === false ? 'Désactivée' : 'Active'}</div>
                          </div>
                          <div style="display:flex; gap:0.45rem;">
                            <button type="button" class="btn btn-secondary btn-sm" data-banner-edit="${escapeHtml(b.id)}">Modifier</button>
                            <button type="button" class="btn btn-ghost btn-sm" data-banner-del="${escapeHtml(b.id)}" style="color:#ff8596;">Supprimer</button>
                          </div>
                        </div>`;
                      })
                      .join('')
                  : '<p style="font-size:0.84rem; color:var(--text-muted);">Aucune bannière manuelle configurée (les bannières affichent automatiquement les plus populaires).</p>'
              }
            </div>
          </div>

          <div class="profile-box full-width">
            <div class="profile-box-title">
              <span>TV en direct — Chaînes &amp; Flux Live</span>
              <span class="meta-badge" id="admTvCountBadge">Supabase</span>
            </div>
            <p style="font-size:0.82rem; color:var(--text-muted); margin-bottom:0.85rem;">
              Ajoutez ici vos chaînes et URLs de flux en direct (.m3u8, MP4 ou lien embed). Elles apparaissent uniquement dans la page <strong>TV en direct</strong>, séparée des Films et Séries.
            </p>
            <form id="admTvChannelForm" style="display:grid; grid-template-columns: repeat(auto-fit, minmax(210px, 1fr)); gap:0.75rem; align-items:end; margin-bottom:1rem;">
              <div class="form-group" style="margin:0;">
                <label class="form-label">Nom de la chaîne *</label>
                <input type="text" class="form-input" id="admTvName" placeholder="Ex: France 24, Cinevo Live..." required />
              </div>
              <div class="form-group" style="margin:0;">
                <label class="form-label">URL du flux en direct *</label>
                <input type="url" class="form-input" id="admTvStreamUrl" placeholder="https://.../live/master.m3u8" required />
              </div>
              <div class="form-group" style="margin:0;">
                <label class="form-label">Catégorie</label>
                <input type="text" class="form-input" id="admTvCategory" placeholder="Info, Sport, Cinéma..." value="En direct" />
              </div>
              <div class="form-group" style="margin:0;">
                <label class="form-label">Logo (URL optionnelle)</label>
                <input type="url" class="form-input" id="admTvLogo" placeholder="https://.../logo.png" />
              </div>
              <div style="display:flex; gap:0.5rem;">
                <button type="submit" class="btn btn-primary btn-sm" id="admTvSubmitBtn">Ajouter le flux TV</button>
              </div>
            </form>
            <div id="admTvStatusMsg" style="font-size:0.82rem; color:#7ce8a6; margin-bottom:0.6rem;" hidden></div>
            <div id="admTvList" style="display:flex; flex-direction:column; gap:0.5rem;">
              <p style="font-size:0.84rem; color:var(--text-muted);">Chargement des chaînes...</p>
            </div>
          </div>

          <div class="profile-box full-width">
            <div class="profile-box-title">
              <span>Liens publicitaires partenaires</span>
              <span class="meta-badge">${loadAdGateLinks().length} lien(s)</span>
            </div>
            <p style="font-size:0.82rem; color:var(--text-muted); margin-bottom:0.65rem;">
              Collez vos propres URLs publicitaires rémunérées (1 lien par ligne). Chaque clic sur le déverrouillage ouvre un de ces liens dans un nouvel onglet.
            </p>
            <textarea class="form-textarea" id="admAdLinksInput" rows="3" placeholder="https://votre-lien-partenaire-1.com&#10;https://votre-lien-partenaire-2.com">${escapeHtml(loadAdGateLinks().join('\n'))}</textarea>
            <div style="display:flex; align-items:center; gap:0.75rem; margin-top:0.65rem;">
              <button type="button" class="btn btn-primary btn-sm" id="admSaveAdLinksBtn">Enregistrer les liens pub</button>
              <span id="admAdLinksSavedMsg" style="font-size:0.82rem; color:#7ce8a6;" hidden>Liens publicitaires enregistrés ✓</span>
            </div>
          </div>
        </div>
      </section>
    `;

    document.getElementById('admSaveAdLinksBtn')?.addEventListener('click', () => {
      const raw = document.getElementById('admAdLinksInput')?.value || '';
      const links = raw
        .split(/\r?\n/)
        .map((line) => line.trim())
        .filter(Boolean);
      localStorage.setItem('cinevo_ad_links_v1', JSON.stringify(links));
      const msg = document.getElementById('admAdLinksSavedMsg');
      if (msg) msg.hidden = false;
    });

    let editingBannerId = null;
    const admBannerForm = document.getElementById('admBannerForm');
    const admBannerCancelBtn = document.getElementById('admBannerCancelBtn');
    const admBannerSubmitBtn = document.getElementById('admBannerSubmitBtn');
    const admBannerStatusMsg = document.getElementById('admBannerStatusMsg');

    admBannerCancelBtn?.addEventListener('click', () => {
      editingBannerId = null;
      admBannerForm?.reset();
      if (admBannerSubmitBtn) admBannerSubmitBtn.textContent = 'Ajouter à la bannière';
      admBannerCancelBtn.hidden = true;
    });

    admBannerForm?.addEventListener('submit', async (e) => {
      e.preventDefault();
      const mediaId = document.getElementById('admBannerMediaSelect')?.value || '';
      const selectedRoutes = Array.from(appRoot.querySelectorAll('input[name="admBannerRouteOpt"]:checked')).map((el) => el.value);
      if (!selectedRoutes.length) {
        alert('Sélectionnez au moins une page d’affichage (Accueil, Films ou Séries).');
        return;
      }
      const targetRoute = selectedRoutes.join(',');
      const sortOrder = Math.max(1, Number(document.getElementById('admBannerOrder')?.value || 1));
      const bannerUrl = document.getElementById('admBannerUrl')?.value.trim() || '';
      if (!mediaId) return;
      if (admBannerSubmitBtn) admBannerSubmitBtn.disabled = true;
      try {
        const bannerObj = {
          id: editingBannerId || `banner-${Date.now()}`,
          media_id: mediaId,
          target_route: targetRoute,
          banner_url: bannerUrl,
          sort_order: sortOrder,
          active: true
        };
        if (editingBannerId) {
          const idx = customBanners.findIndex((b) => b.id === editingBannerId);
          if (idx >= 0) customBanners[idx] = bannerObj;
          else customBanners.push(bannerObj);
          saveLocalBanners(customBanners);
          await supabaseRequestRaw(`cinevo_banners?id=eq.${encodeURIComponent(editingBannerId)}`, {
            method: 'PATCH',
            body: JSON.stringify(bannerObj)
          });
        } else {
          saveLocalBanners([...customBanners, bannerObj]);
          await supabaseRequestRaw('cinevo_banners', {
            method: 'POST',
            body: JSON.stringify(bannerObj)
          });
        }
        editingBannerId = null;
        if (admBannerStatusMsg) {
          admBannerStatusMsg.textContent = 'Bannière enregistrée ✓';
          admBannerStatusMsg.hidden = false;
        }
        renderAdminPage();
      } finally {
        if (admBannerSubmitBtn) admBannerSubmitBtn.disabled = false;
      }
    });

    const admTvList = document.getElementById('admTvList');
    const admTvForm = document.getElementById('admTvChannelForm');
    const admTvStatusMsg = document.getElementById('admTvStatusMsg');
    const admTvCountBadge = document.getElementById('admTvCountBadge');

    async function refreshAdminTvList() {
      if (!admTvList) return;
      const channels = await fetchTvChannels();
      if (admTvCountBadge) admTvCountBadge.textContent = `${channels.length} chaîne(s)`;
      if (!channels.length) {
        admTvList.innerHTML = '<p style="font-size:0.84rem; color:var(--text-muted);">Aucune chaîne TV en direct ajoutée pour le moment.</p>';
        return;
      }
      admTvList.innerHTML = channels.map((ch) => `
        <div style="display:flex; align-items:center; justify-content:space-between; gap:0.75rem; padding:0.65rem 0.85rem; border-radius:var(--radius-sm); background:rgba(255,255,255,0.03); border:1px solid var(--border-subtle); flex-wrap:wrap;">
          <div style="min-width:200px;">
            <strong style="font-size:0.9rem;">${escapeHtml(ch.name)}</strong>
            <div style="font-size:0.78rem; color:var(--text-secondary); word-break:break-all;">${escapeHtml(ch.category || 'En direct')} • ${escapeHtml(ch.stream_url)}</div>
          </div>
          <button type="button" class="btn btn-ghost btn-sm" data-tv-del="${escapeHtml(ch.id)}" style="color:#ff8596;">Supprimer</button>
        </div>
      `).join('');
      admTvList.querySelectorAll('[data-tv-del]').forEach((btn) => {
        btn.addEventListener('click', async () => {
          const id = btn.getAttribute('data-tv-del');
          await supabaseRequestRaw(`cinevo_tv_channels?id=eq.${encodeURIComponent(id)}`, { method: 'DELETE' });
          refreshAdminTvList();
        });
      });
    }
    refreshAdminTvList();

    admTvForm?.addEventListener('submit', async (e) => {
      e.preventDefault();
      const name = document.getElementById('admTvName')?.value.trim() || '';
      const streamUrl = document.getElementById('admTvStreamUrl')?.value.trim() || '';
      const category = document.getElementById('admTvCategory')?.value.trim() || 'En direct';
      const logo = document.getElementById('admTvLogo')?.value.trim() || '';
      if (!name || !streamUrl) return;
      const btn = document.getElementById('admTvSubmitBtn');
      if (btn) btn.disabled = true;
      try {
        await supabaseRequestRaw('cinevo_tv_channels', {
          method: 'POST',
          body: JSON.stringify({
            id: `tv-${Date.now()}`,
            name,
            stream_url: streamUrl,
            category,
            logo,
            sort_order: 0
          })
        });
        admTvForm.reset();
        if (admTvStatusMsg) {
          admTvStatusMsg.textContent = 'Chaîne TV en direct ajoutée ✓';
          admTvStatusMsg.hidden = false;
        }
        await refreshAdminTvList();
      } finally {
        if (btn) btn.disabled = false;
      }
    });

    appRoot.querySelectorAll('[data-banner-edit]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-banner-edit');
        const b = customBanners.find((item) => item.id === id);
        if (!b) return;
        editingBannerId = b.id;
        if (document.getElementById('admBannerMediaSelect')) document.getElementById('admBannerMediaSelect').value = b.media_id || '';
        const routes = String(b.target_route || 'accueil').split(',').map((s) => s.trim());
        appRoot.querySelectorAll('input[name="admBannerRouteOpt"]').forEach((cb) => {
          cb.checked = routes.includes('all') || routes.includes(cb.value);
        });
        if (document.getElementById('admBannerOrder')) document.getElementById('admBannerOrder').value = b.sort_order || 1;
        if (document.getElementById('admBannerUrl')) document.getElementById('admBannerUrl').value = b.banner_url || '';
        if (admBannerSubmitBtn) admBannerSubmitBtn.textContent = 'Enregistrer la bannière';
        if (admBannerCancelBtn) admBannerCancelBtn.hidden = false;
      });
    });

    appRoot.querySelectorAll('[data-banner-del]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-banner-del');
        btn.disabled = true;
        saveLocalBanners(customBanners.filter((b) => b.id !== id));
        await supabaseRequestRaw(`cinevo_banners?id=eq.${encodeURIComponent(id)}`, { method: 'DELETE' });
        renderAdminPage();
      });
    });

    let admActorsList = [];
    const renderActorsTags = () => {
      const box = document.getElementById('admActorsTags');
      if (!box) return;
      box.innerHTML = admActorsList
        .map(
          (actor, idx) => `
          <span style="display:inline-flex; align-items:center; gap:0.4rem; padding:0.25rem 0.6rem; border-radius:999px; background:rgba(224,27,36,0.18); border:1px solid var(--crimson-border); font-size:0.8rem;">
            ${escapeHtml(actor)}
            <button type="button" data-remove-actor="${idx}" aria-label="Retirer" style="background:none; border:none; color:#ff9aa6; cursor:pointer; font-weight:700; padding:0;">×</button>
          </span>
        `
        )
        .join('');
      box.querySelectorAll('[data-remove-actor]').forEach((btn) => {
        btn.addEventListener('click', () => {
          admActorsList.splice(Number(btn.getAttribute('data-remove-actor')), 1);
          renderActorsTags();
        });
      });
    };

    const addActorFromInput = () => {
      const inp = document.getElementById('admActorInput');
      const val = inp?.value.trim();
      if (!val) return;
      val.split(',').map((s) => s.trim()).filter(Boolean).forEach((name) => {
        if (!admActorsList.includes(name)) admActorsList.push(name);
      });
      inp.value = '';
      renderActorsTags();
    };
    document.getElementById('admAddActorBtn')?.addEventListener('click', addActorFromInput);
    document.getElementById('admActorInput')?.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') {
        e.preventDefault();
        addActorFromInput();
      }
    });

    document.getElementById('backFromAdminBtn').addEventListener('click', () => setRoute('accueil'));

    const admResetFormBtn = document.getElementById('admResetFormBtn');
    if (admResetFormBtn) {
      admResetFormBtn.addEventListener('click', () => {
        editingItemId = null;
        admActorsList = [];
        renderActorsTags();
        document.getElementById('adminAddMediaForm')?.reset();
        document.getElementById('admType').dispatchEvent(new Event('change'));
        if (document.getElementById('admFormHeading')) document.getElementById('admFormHeading').textContent = 'Ajouter un Film ou un Épisode de Série';
        if (document.getElementById('admSubmitBtn')) document.getElementById('admSubmitBtn').textContent = 'Publier dans le catalogue';
        document.getElementById('admTitle').value = '';
        if (document.getElementById('admPlatform')) document.getElementById('admPlatform').value = 'Cinevo Original';
        if (document.getElementById('admDirector')) document.getElementById('admDirector').value = '';
        if (document.getElementById('admActorInput')) document.getElementById('admActorInput').value = '';
        if (document.getElementById('admDurationHours')) document.getElementById('admDurationHours').value = 2;
        if (document.getElementById('admDurationMinutes')) document.getElementById('admDurationMinutes').value = 5;
        document.getElementById('admPoster').value = 'assets/posters/hero-eclipse.jpg';
        if (document.getElementById('admStream720')) document.getElementById('admStream720').value = '';
        if (document.getElementById('admStream1080')) document.getElementById('admStream1080').value = '';
        if (document.getElementById('admStream4k')) document.getElementById('admStream4k').value = '';
        document.getElementById('admSynopsis').value = '';
        const genreSelect = document.getElementById('admGenre');
        if (genreSelect) Array.from(genreSelect.options).forEach((opt) => { opt.selected = opt.value === 'Thriller'; });
        if (document.getElementById('admGenreHelp')) document.getElementById('admGenreHelp').textContent = 'Plusieurs genres peuvent être sélectionnés. L’identification TMDB les cochera automatiquement après vérification.';
        if (document.getElementById('tmdbQueryInput')) document.getElementById('tmdbQueryInput').value = '';
        if (document.getElementById('tmdbResultsBox')) document.getElementById('tmdbResultsBox').innerHTML = '';
      });
    }

    appRoot.querySelectorAll('[data-adm-filter]').forEach((btn) => {
      btn.addEventListener('click', () => {
        adminListFilter = btn.getAttribute('data-adm-filter');
        renderAdminPage();
      });
    });

    const admClearAllBtn = document.getElementById('admClearAllBtn');
    if (admClearAllBtn) {
      admClearAllBtn.addEventListener('click', async () => {
        if (!confirm('Supprimer tous les éléments affichés du catalogue ?')) return;
        admClearAllBtn.disabled = true;
        const delPath = adminListFilter === 'all'
          ? 'cinevo_catalog?id=neq.__none__'
          : `cinevo_catalog?type=eq.${adminListFilter}`;
        const res = await supabaseRequestRaw(delPath, { method: 'DELETE' });
        if (!res.ok) {
          admClearAllBtn.disabled = false;
          const msg = res.data?.message || res.errorText || 'Accès refusé';
          alert(`Suppression impossible (${res.status}) : ${msg}`);
          return;
        }
        await syncCatalogFromSupabase().then(syncReleaseOrder);
        renderAdminPage();
      });
    }

    const tmdbSearchBtn = document.getElementById('tmdbSearchBtn');
    const tmdbResultsBox = document.getElementById('tmdbResultsBox');
    if (tmdbSearchBtn && tmdbResultsBox) {
      tmdbSearchBtn.addEventListener('click', async () => {
        const key = document.getElementById('tmdbKeyInput').value.trim();
        const q = document.getElementById('tmdbQueryInput').value.trim();
        if (!key || !q) {
          tmdbResultsBox.innerHTML = `<p style="font-size:0.82rem; color:#ff8596;">Renseignez votre clé API TMDB et un titre à rechercher.</p>`;
          return;
        }
        window.NOCTURNE_TMDB_CONFIG.apiKey = key;
        tmdbResultsBox.innerHTML = `<p style="font-size:0.82rem; color:var(--text-secondary);">Recherche sur TMDB…</p>`;
        try {
          const res = await fetch(`https://api.themoviedb.org/3/search/multi?api_key=${encodeURIComponent(key)}&language=fr-FR&query=${encodeURIComponent(q)}`);
          const data = await res.json();
          const hits = (data.results || []).filter((r) => r.media_type === 'movie' || r.media_type === 'tv').slice(0, 6);
          if (!hits.length) {
            tmdbResultsBox.innerHTML = `<p style="font-size:0.82rem; color:var(--text-muted);">Aucun résultat TMDB.</p>`;
            return;
          }
          const tmdbCache = hits.map((h) => {
            return {
              tmdbId: h.id,
              title: h.title || h.name,
              year: (h.release_date || h.first_air_date || '2025').slice(0, 4),
              releaseDate: h.release_date || h.first_air_date || '',
              poster: h.poster_path ? `https://image.tmdb.org/t/p/w780${h.poster_path}` : 'assets/posters/hero-eclipse.jpg',
              backdrop: h.backdrop_path ? `https://image.tmdb.org/t/p/w1280${h.backdrop_path}` : (h.poster_path ? `https://image.tmdb.org/t/p/w780${h.poster_path}` : 'assets/posters/hero-eclipse.jpg'),
              type: h.media_type === 'tv' ? 'serie' : 'film',
              mediaType: h.media_type,
              genreIds: Array.isArray(h.genre_ids) ? h.genre_ids : [],
              synopsis: h.overview || 'Résumé importé depuis TMDB.'
            };
          });
          tmdbResultsBox.innerHTML = tmdbCache
            .map((info, idx) => `
                <div style="display:flex; gap:0.65rem; padding:0.6rem; border-radius:var(--radius-sm); background:rgba(255,255,255,0.04); border:1px solid var(--border-subtle); align-items:center;">
                  <img src="${info.poster}" alt="${escapeHtml(info.title)}" style="width:42px; height:62px; object-fit:cover; border-radius:3px;" />
                  <div style="flex:1; min-width:0;">
                    <div style="font-weight:700; font-size:0.84rem; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escapeHtml(info.title)}</div>
                    <div style="font-size:0.74rem; color:var(--text-muted);">${info.type === 'serie' ? 'Série' : 'Film'} • ${info.year}</div>
                    <button type="button" class="btn btn-primary btn-sm" style="margin-top:0.35rem; padding:0.2rem 0.55rem; font-size:0.72rem;" data-tmdb-idx="${idx}">Pré-remplir</button>
                  </div>
                </div>
              `)
            .join('');

          tmdbResultsBox.querySelectorAll('[data-tmdb-idx]').forEach((btn) => {
            btn.addEventListener('click', async () => {
              const info = tmdbCache[Number(btn.getAttribute('data-tmdb-idx'))];
              if (!info) return;
              document.getElementById('admTitle').value = info.title;
              document.getElementById('admType').value = info.type;
              document.getElementById('admType').dispatchEvent(new Event('change'));
              document.getElementById('admYear').value = info.year;
              if (document.getElementById('admReleaseDate')) document.getElementById('admReleaseDate').value = info.releaseDate || '';
              const genreSelect = document.getElementById('admGenre');
              if (genreSelect) Array.from(genreSelect.options).forEach((opt) => { opt.selected = false; });
              if (document.getElementById('admDurationHours')) document.getElementById('admDurationHours').value = info.type === 'serie' ? 0 : 2;
              if (document.getElementById('admDurationMinutes')) document.getElementById('admDurationMinutes').value = info.type === 'serie' ? 45 : 5;
              document.getElementById('admPoster').value = info.poster;
              document.getElementById('admPoster').dataset.tmdbBackdrop = info.backdrop || '';
              document.getElementById('admSynopsis').value = info.synopsis;
              document.getElementById('adminAddMediaForm')?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });

              // Récupérer automatiquement les vidéos officielles + réalisation, acteurs et plateforme depuis TMDB
              try {
                const [detailRes, frRes, enRes, credRes, provRes] = await Promise.all([
                  fetch(`https://api.themoviedb.org/3/${info.mediaType}/${info.tmdbId}?api_key=${encodeURIComponent(key)}&language=fr-FR`),
                  fetch(`https://api.themoviedb.org/3/${info.mediaType}/${info.tmdbId}/videos?api_key=${encodeURIComponent(key)}&language=fr-FR`),
                  fetch(`https://api.themoviedb.org/3/${info.mediaType}/${info.tmdbId}/videos?api_key=${encodeURIComponent(key)}&language=en-US`),
                  fetch(`https://api.themoviedb.org/3/${info.mediaType}/${info.tmdbId}/credits?api_key=${encodeURIComponent(key)}&language=fr-FR`),
                  fetch(`https://api.themoviedb.org/3/${info.mediaType}/${info.tmdbId}/watch/providers?api_key=${encodeURIComponent(key)}`)
                ]);
                const [detailData, frData, enData, credData, provData] = await Promise.all([detailRes.json(), frRes.json(), enRes.json(), credRes.json(), provRes.json()]);
                const genreMap = {
                  'Action': 'Action', 'Animation': 'Animation', 'Aventure': 'Aventure',
                  'Comédie': 'Comédie', 'Crime': 'Policier', 'Documentaire': 'Documentaire',
                  'Drame': 'Drame', 'Familial': 'Famille', 'Famille': 'Famille',
                  'Fantastique': 'Fantastique', 'Histoire': 'Historique', 'Historique': 'Historique',
                  'Horreur': 'Horreur', 'Musique': 'Musical', 'Musical': 'Musical',
                  'Mystère': 'Mystère', 'Romance': 'Romance', 'Science-Fiction': 'Science-Fiction',
                  'Téléfilm': null, 'Thriller': 'Thriller', 'Guerre': 'Guerre', 'Western': 'Western'
                };
                const detectedGenres = (detailData.genres || [])
                  .map((g) => genreMap[g.name])
                  .filter((g, idx, arr) => g && arr.indexOf(g) === idx);
                const genreSelect = document.getElementById('admGenre');
                if (genreSelect && detectedGenres.length) {
                  Array.from(genreSelect.options).forEach((opt) => { opt.selected = detectedGenres.includes(opt.value); });
                  const genreHelp = document.getElementById('admGenreHelp');
                  if (genreHelp) genreHelp.textContent = `Genres identifiés par TMDB : ${detectedGenres.join(' • ')}`;
                } else {
                  const genreHelp = document.getElementById('admGenreHelp');
                  if (genreHelp) genreHelp.textContent = 'TMDB ne fournit pas de genres reconnus pour ce titre. Sélectionnez-les manuellement.';
                }
                const ytFr = (frData.results || []).find((v) => v.site === 'YouTube');
                const ytEn = (enData.results || []).find((v) => v.site === 'YouTube');
                const vfUrl = ytFr?.key ? `https://www.youtube.com/embed/${ytFr.key}?autoplay=1&rel=0` : (ytEn?.key ? `https://www.youtube.com/embed/${ytEn.key}?autoplay=1&rel=0` : '');
                const voUrl = ytEn?.key ? `https://www.youtube.com/embed/${ytEn.key}?autoplay=1&rel=0` : vfUrl;
                if (document.getElementById('admStream')) document.getElementById('admStream').value = vfUrl;
                if (document.getElementById('admStreamVo')) document.getElementById('admStreamVo').value = voUrl;

                const directorObj = (credData.crew || []).find((c) => c.job === 'Director') || (credData.crew || [])[0];
                const topCast = (credData.cast || []).slice(0, 10).map((c) => c.name).filter(Boolean);
                if (document.getElementById('admDirector') && directorObj?.name) {
                  document.getElementById('admDirector').value = directorObj.name;
                }
                if (topCast.length) {
                  admActorsList = topCast;
                  renderActorsTags();
                }
                const frProviders = provData?.results?.FR?.flatrate || [];
                const platSelect = document.getElementById('admPlatform');
                if (platSelect && frProviders.length) {
                  const providerNames = frProviders.map((p) => p.provider_name);
                  const matchedOpt = Array.from(platSelect.options).find((opt) =>
                    providerNames.some((pn) => pn.toLowerCase().includes(opt.value.toLowerCase()) || opt.value.toLowerCase().includes(pn.toLowerCase()))
                  );
                  if (matchedOpt) platSelect.value = matchedOpt.value;
                }
              } catch {
                // Ignore si pas de vidéo/crédits TMDB disponibles
              }
            });
          });
        } catch {
          tmdbResultsBox.innerHTML = `<p style="font-size:0.82rem; color:#ff8596;">Erreur de connexion à TMDB. Vérifiez votre clé API.</p>`;
        }
      });
    }

    const admTypeSelect = document.getElementById('admType');
    const admEpisodeFields = document.getElementById('admEpisodeFields');
    const syncEpisodeFields = () => {
      const isSerie = admTypeSelect?.value === 'serie';
      if (admEpisodeFields) {
        admEpisodeFields.style.display = isSerie ? 'grid' : 'none';
      }
      const sInput = document.getElementById('admSeasonNum');
      const eInput = document.getElementById('admEpisodeNum');
      if (sInput) sInput.required = isSerie;
      if (eInput) eInput.required = isSerie;
    };
    if (admTypeSelect) {
      admTypeSelect.addEventListener('change', syncEpisodeFields);
      syncEpisodeFields();
    }

    const admCheckHovodBtn = document.getElementById('admCheckHovodBtn');
    const admHovodCheckStatus = document.getElementById('admHovodCheckStatus');
    if (admCheckHovodBtn && admHovodCheckStatus) {
      admCheckHovodBtn.addEventListener('click', async () => {
        const rawUrl = document.getElementById('admStream4k')?.value.trim()
          || document.getElementById('admStream1080')?.value.trim()
          || document.getElementById('admStream720')?.value.trim()
          || '';
        admHovodCheckStatus.style.color = 'var(--text-secondary)';
        admHovodCheckStatus.textContent = 'Vérification de la vidéo en cours…';
        const res = await checkHovodAvailability(rawUrl);
        admHovodCheckStatus.style.color = res.ok ? '#7ce8a6' : '#ff8596';
        admHovodCheckStatus.textContent = res.status;
      });
    }

    document.getElementById('adminAddMediaForm').addEventListener('submit', async (e) => {
      e.preventDefault();
      const submitBtn = document.getElementById('admSubmitBtn');
      if (submitBtn?.disabled) return;
      const type = document.getElementById('admType').value;
      const title = document.getElementById('admTitle').value.trim();
      const platformVal = document.getElementById('admPlatform')?.value || 'Cinevo Original';
      const typeLabelVal = `${type === 'film' ? 'Film' : 'Série'}${platformVal && platformVal !== 'Cinevo Original' ? ` • ${platformVal}` : ''}`;
      const directorVal = document.getElementById('admDirector')?.value.trim() || 'Ajout Studio Cinevo';
      addActorFromInput();
      const castArr = admActorsList.length ? [...admActorsList] : ['Distribution originale'];
      const s720 = normalizePlayableUrl(document.getElementById('admStream720')?.value.trim() || '');
      const s1080 = normalizePlayableUrl(document.getElementById('admStream1080')?.value.trim() || '');
      const s4k = normalizePlayableUrl(document.getElementById('admStream4k')?.value.trim() || '');

      if (s720 && /(1080p|2160p|4k)/i.test(s720)) {
        alert('Erreur : vous avez saisi un lien 1080p ou 4K dans la case Offre Standard (720p).');
        return;
      }
      if (s1080 && /(720p|2160p|4k)/i.test(s1080)) {
        alert('Erreur : vous avez saisi un lien 720p ou 4K dans la case Offre Premium (1080p).');
        return;
      }
      if (s4k && /(720p|1080p)/i.test(s4k) && !/(2160p|4k|\.m3u8)/i.test(s4k)) {
        alert('Erreur : vous avez saisi un lien 720p ou 1080p dans la case Offre Ultra (4K).');
        return;
      }

      const streamVf = (s720 || s1080 || s4k)
        ? JSON.stringify({ '720p': s720, '1080p': s1080, '4k': s4k })
        : '';
      const streamVo = '';
      const streamBackup = '';
      const dHours = Math.max(0, Number(document.getElementById('admDurationHours')?.value || 0));
      const dMinutes = Math.max(0, Math.min(59, Number(document.getElementById('admDurationMinutes')?.value || 0)));
      const durationVal = dHours > 0 ? `${dHours}h ${String(dMinutes).padStart(2, '0')}` : `${dMinutes} min`;

      let episodeObj = null;
      if (type === 'serie') {
        const sNum = Math.max(1, Number(document.getElementById('admSeasonNum')?.value || 1));
        const eNum = Math.max(1, Number(document.getElementById('admEpisodeNum')?.value || 1));
        const epTitle = document.getElementById('admEpisodeTitle')?.value.trim() || `Épisode ${eNum}`;
        episodeObj = {
          num: `S${sNum} • E${eNum}`,
          season: sNum,
          episode: eNum,
          title: epTitle,
          duration: durationVal || '45 min',
          streamUrl: streamVf,
          streamUrlVo: streamVo
        };
      }

      if (submitBtn) submitBtn.disabled = true;
      try {
      if (editingItemId) {
        const existingIdx = customItems.findIndex((c) => c.id === editingItemId);
        const existingItem = existingIdx >= 0 ? customItems[existingIdx] : CATALOG.find((c) => c.id === editingItemId);
        const updatedEpisodes = Array.isArray(existingItem?.episodes) ? [...existingItem.episodes] : [];
        if (episodeObj) {
          const epIdx = updatedEpisodes.findIndex((ep) => ep.num === episodeObj.num);
          if (epIdx >= 0) updatedEpisodes[epIdx] = episodeObj;
          else updatedEpisodes.push(episodeObj);
        }
        const updatedItem = {
          ...(existingItem || {}),
          id: editingItemId,
          title,
          type,
          typeLabel: typeLabelVal,
          year: Number(document.getElementById('admYear').value) || 2026,
          duration: durationVal,
          quality: existingItem?.quality || '4K HDR • Dolby Atmos',
          genres: Array.from(document.getElementById('admGenre').selectedOptions).map((opt) => opt.value),
          director: directorVal,
          cast: castArr,
          poster: document.getElementById('admPoster').value.trim() || 'assets/posters/hero-eclipse.jpg',
          backdrop: document.getElementById('admPoster')?.dataset?.tmdbBackdrop || existingItem?.backdrop || document.getElementById('admPoster').value.trim() || 'assets/posters/hero-eclipse.jpg',
          streamUrl: streamVf,
          streamUrlVo: streamVo,
          streamBackup,
          episodes: type === 'serie' && updatedEpisodes.length ? updatedEpisodes : existingItem?.episodes,
          synopsis: document.getElementById('admSynopsis').value.trim()
        };
        const privateReleaseDate = document.getElementById('admReleaseDate')?.value || '';
        if (existingIdx >= 0) customItems[existingIdx] = updatedItem;
        else customItems.unshift(updatedItem);
        saveCustomCatalog(customItems);
        const catIdx = CATALOG.findIndex((c) => c.id === editingItemId);
        if (catIdx >= 0) CATALOG[catIdx] = updatedItem;
        const { streamBackup: _omitB, streamUrlVo: _omitVo, ...supabasePatch } = updatedItem;
        const patchRes = await supabaseCatalogWrite(`cinevo_catalog?id=eq.${encodeURIComponent(editingItemId)}`, 'PATCH', supabasePatch);
        if (!Array.isArray(patchRes) || !patchRes.length) {
          const oldId = editingItemId;
          const freshId = `custom-${Date.now()}`;
          updatedItem.id = freshId;
          const ci = customItems.findIndex((c) => c.id === oldId);
          if (ci >= 0) customItems[ci] = updatedItem;
          saveCustomCatalog(customItems);
          const ki = CATALOG.findIndex((c) => c.id === oldId);
          if (ki >= 0) CATALOG[ki] = updatedItem;
          await supabaseCatalogWrite('cinevo_catalog', 'POST', { ...supabasePatch, id: freshId });
        }
        const privateDateSaved = await releaseDateRequest('POST', { id: updatedItem.id, releaseDate: privateReleaseDate });
        if (!privateDateSaved) alert("Le média a été enregistré, mais sa date privée n'a pas pu être sauvegardée. Vérifie ta connexion administrateur.");
        await syncReleaseOrder();
        editingItemId = null;
        document.getElementById('admSuccessMsg').hidden = false;
        renderAdminPage();
        return;
      }

      // Si c'est un nouvel épisode pour une série personnalisée existante du même titre
      if (type === 'serie' && episodeObj) {
        const sameSeries = customItems.find((c) => c.type === 'serie' && c.title.toLowerCase() === title.toLowerCase());
        if (sameSeries) {
          const eps = Array.isArray(sameSeries.episodes) ? [...sameSeries.episodes] : [];
          const epIdx = eps.findIndex((ep) => ep.num === episodeObj.num);
          if (epIdx >= 0) eps[epIdx] = episodeObj;
          else eps.push(episodeObj);
          eps.sort((a, b) => (a.season || 1) - (b.season || 1) || (a.episode || 1) - (b.episode || 1));
          sameSeries.episodes = eps;
          if (streamVf && !sameSeries.streamUrl) sameSeries.streamUrl = streamVf;
          saveCustomCatalog(customItems);
          const catSeries = CATALOG.find((c) => c.id === sameSeries.id);
          if (catSeries) catSeries.episodes = eps;
          await supabaseCatalogWrite(`cinevo_catalog?id=eq.${encodeURIComponent(sameSeries.id)}`, 'PATCH', {
            episodes: eps,
            streamUrl: sameSeries.streamUrl
          });
          document.getElementById('admSuccessMsg').hidden = false;
          renderAdminPage();
          return;
        }
      }

      const newItem = {
        id: `custom-${Date.now()}`,
        title,
        type,
        typeLabel: typeLabelVal,
        year: Number(document.getElementById('admYear').value) || 2026,
        duration: durationVal,
        rating: '16+',
        quality: '4K HDR • Dolby Atmos',
        genres: Array.from(document.getElementById('admGenre').selectedOptions).map((opt) => opt.value),
        isNew: false,
        isTrending: true,
        director: directorVal,
        cast: castArr,
        poster: document.getElementById('admPoster').value.trim() || 'assets/posters/hero-eclipse.jpg',
        backdrop: document.getElementById('admPoster')?.dataset?.tmdbBackdrop || document.getElementById('admPoster').value.trim() || 'assets/posters/hero-eclipse.jpg',
        streamUrl: streamVf,
        streamUrlVo: streamVo,
        streamBackup,
        ...(episodeObj ? { episodes: [episodeObj] } : {}),
        synopsis: document.getElementById('admSynopsis').value.trim()
      };
      const privateReleaseDate = document.getElementById('admReleaseDate')?.value || '';
      const updatedCustom = [newItem, ...customItems];
      saveCustomCatalog(updatedCustom);
      CATALOG.unshift(newItem);
      const { streamBackup: _omitBackup, streamUrlVo: _omitVo, ...supabaseItem } = newItem;
      const postRes = await supabaseCatalogWrite('cinevo_catalog', 'POST', supabaseItem);
      if (postRes) {
        const privateDateSaved = await releaseDateRequest('POST', { id: newItem.id, releaseDate: privateReleaseDate });
        if (!privateDateSaved) alert("Le média est ajouté, mais la date privée n'a pas pu être sauvegardée. Vérifie ta connexion administrateur.");
        await syncReleaseOrder();
      }
      if (!postRes) {
        alert('Erreur lors de la publication sur Supabase. Vérifiez vos droits d’écriture.');
        return;
      }
      document.getElementById('admSuccessMsg').hidden = false;
      renderAdminPage();
      } finally {
        if (submitBtn) submitBtn.disabled = false;
      }
    });

    appRoot.querySelectorAll('[data-adm-genres]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-adm-genres');
        const item = customItems.find((entry) => String(entry.id) === String(id));
        const statusEl = document.getElementById(`admRowStatus-${id}`);
        const key = document.getElementById('tmdbKeyInput')?.value.trim() || window.NOCTURNE_TMDB_CONFIG?.apiKey || '';
        if (!item || !statusEl) return;
        if (!key) {
          statusEl.textContent = 'Renseignez la clé API TMDB dans la zone de recherche.';
          return;
        }
        btn.disabled = true;
        statusEl.textContent = 'Recherche du titre sur TMDB…';
        try {
          const mediaType = item.type === 'serie' ? 'tv' : 'movie';
          const query = new URLSearchParams({ api_key: key, language: 'fr-FR', query: item.title });
          const response = await fetch(`https://api.themoviedb.org/3/search/${mediaType}?${query}`);
          if (!response.ok) throw new Error('Recherche TMDB indisponible');
          const data = await response.json();
          const dateField = mediaType === 'tv' ? 'first_air_date' : 'release_date';
          const candidates = (data.results || []).filter((entry) => {
            const year = String(entry[dateField] || '').slice(0, 4);
            return year && String(item.year) === year;
          }).slice(0, 5);
          if (!candidates.length) {
            statusEl.textContent = 'Aucune correspondance exacte trouvée pour ce titre et cette année. Aucun changement effectué.';
            return;
          }
          statusEl.innerHTML = `Correspondances ${item.year} : ` + candidates.map((entry, idx) =>
            `<button type="button" class="btn btn-ghost btn-sm" data-genre-match="${idx}" style="margin:.2rem;">${escapeHtml(entry.title || entry.name)} — confirmer</button>`
          ).join('');
          statusEl.querySelectorAll('[data-genre-match]').forEach((choice) => {
            choice.addEventListener('click', async () => {
              choice.disabled = true;
              statusEl.textContent = 'Récupération des genres officiels…';
              try {
                const selected = candidates[Number(choice.getAttribute('data-genre-match'))];
                const detailRes = await fetch(`https://api.themoviedb.org/3/${mediaType}/${selected.id}?api_key=${encodeURIComponent(key)}&language=fr-FR`);
                if (!detailRes.ok) throw new Error('Détails TMDB indisponibles');
                const detail = await detailRes.json();
                const genreMap = {
                  'Action':'Action','Animation':'Animation','Aventure':'Aventure','Comédie':'Comédie',
                  'Crime':'Policier','Documentaire':'Documentaire','Drame':'Drame','Familial':'Famille',
                  'Famille':'Famille','Fantastique':'Fantastique','Histoire':'Historique','Historique':'Historique',
                  'Horreur':'Horreur','Musique':'Musical','Musical':'Musical','Mystère':'Mystère',
                  'Romance':'Romance','Science-Fiction':'Science-Fiction','Thriller':'Thriller','Guerre':'Guerre','Western':'Western'
                };
                const genres = (detail.genres || []).map((genre) => genreMap[genre.name]).filter((genre, idx, list) => genre && list.indexOf(genre) === idx);
                if (!genres.length) {
                  statusEl.textContent = 'TMDB ne fournit aucun genre reconnu. Catalogue inchangé.';
                  return;
                }
                const updated = { ...item, genres };
                const patch = await supabaseCatalogWrite(`cinevo_catalog?id=eq.${encodeURIComponent(item.id)}`, 'PATCH', { genres });
                if (!patch) throw new Error('Enregistrement Supabase impossible');
                const localIndex = customItems.findIndex((entry) => String(entry.id) === String(item.id));
                if (localIndex >= 0) customItems[localIndex] = updated;
                const catalogIndex = CATALOG.findIndex((entry) => String(entry.id) === String(item.id));
                if (catalogIndex >= 0) CATALOG[catalogIndex] = updated;
                saveCustomCatalog(customItems);
                statusEl.textContent = `Genres enregistrés : ${genres.join(' • ')} ✓`;
              } catch (error) {
                statusEl.textContent = error.message || 'Impossible de récupérer les genres.';
              }
            });
          });
        } catch (error) {
          statusEl.textContent = error.message || 'Erreur pendant l’identification TMDB.';
        } finally {
          btn.disabled = false;
        }
      });
    });

    appRoot.querySelectorAll('[data-adm-check]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-adm-check');
        const item = customItems.find((c) => c.id === id);
        const statusEl = document.getElementById(`admRowStatus-${id}`);
        if (!item || !statusEl) return;
        statusEl.style.color = 'var(--text-secondary)';
        statusEl.textContent = 'Vérification…';
        const targetUrl = resolveStreamForPlan(item.streamUrl, 'ultra') || item.streamUrlVo || '';
        const res = await checkHovodAvailability(targetUrl);
        statusEl.style.color = res.ok ? '#7ce8a6' : '#ff8596';
        statusEl.textContent = res.status;
      });
    });

    appRoot.querySelectorAll('[data-adm-edit]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-adm-edit');
        const item = customItems.find((c) => c.id === id);
        if (!item) return;
        editingItemId = item.id;
        document.getElementById('admTitle').value = item.title || '';
        document.getElementById('admType').value = item.type || 'film';
        syncEpisodeFields();
        document.getElementById('admYear').value = item.year || 2026;
        const releaseInput = document.getElementById('admReleaseDate');
        const privateDate = await releaseDateRequest('GET', null, item.id);
        let resolvedReleaseDate = privateDate?.releaseDate || '';
        // Les anciens médias n'ont pas forcément d'identifiant TMDB : recherche par titre et année.
        if (!resolvedReleaseDate) {
          const tmdbKey = window.NOCTURNE_TMDB_CONFIG?.apiKey;
          if (tmdbKey && item.title) {
            try {
              const mediaType = item.type === 'serie' ? 'tv' : 'movie';
              const query = new URLSearchParams({ api_key: tmdbKey, language: 'fr-FR', query: item.title });
              const tmdbRes = await fetch('https://api.themoviedb.org/3/search/' + mediaType + '?' + query.toString());
              const tmdbData = await tmdbRes.json();
              const dateField = mediaType === 'tv' ? 'first_air_date' : 'release_date';
              const matches = tmdbData.results || [];
              const match = matches.find((entry) => entry[dateField] && String(entry[dateField]).slice(0, 4) === String(item.year)) || matches.find((entry) => entry[dateField]);
              resolvedReleaseDate = match?.[dateField] || '';
            } catch (error) {
              console.warn('Récupération TMDB de la date de sortie impossible', error);
            }
          }
        }
        if (releaseInput) releaseInput.value = resolvedReleaseDate;
        const durStr = String(item.duration || '');
        const hmMatch = durStr.match(/(\d+)\s*h\s*(\d+)?/i);
        const minMatch = durStr.match(/(\d+)\s*min/i);
        if (document.getElementById('admDurationHours')) document.getElementById('admDurationHours').value = hmMatch ? Number(hmMatch[1]) : 0;
        if (document.getElementById('admDurationMinutes')) document.getElementById('admDurationMinutes').value = hmMatch ? Number(hmMatch[2] || 0) : (minMatch ? Number(minMatch[1]) : 45);
        const genreSelect = document.getElementById('admGenre');
        if (genreSelect) Array.from(genreSelect.options).forEach((opt) => { opt.selected = (item.genres || []).includes(opt.value); });
        if (document.getElementById('admPlatform')) {
          const platMatch = String(item.typeLabel || '').split('•')[1]?.trim();
          document.getElementById('admPlatform').value = platMatch || 'Cinevo Original';
        }
        if (document.getElementById('admDirector')) document.getElementById('admDirector').value = item.director || '';
        admActorsList = Array.isArray(item.cast) ? item.cast.filter((a) => a && a !== 'Distribution originale') : [];
        renderActorsTags();
        document.getElementById('admPoster').value = item.poster || 'assets/posters/hero-eclipse.jpg';
        const parsedStreams = parseTierStreams(item.streamUrl);
        if (document.getElementById('admStream720')) document.getElementById('admStream720').value = parsedStreams['720p'] || '';
        if (document.getElementById('admStream1080')) document.getElementById('admStream1080').value = parsedStreams['1080p'] || '';
        if (document.getElementById('admStream4k')) document.getElementById('admStream4k').value = parsedStreams['4k'] || '';
        document.getElementById('admSynopsis').value = item.synopsis || '';
        const heading = document.getElementById('admFormHeading');
        const submitBtn = document.getElementById('admSubmitBtn');
        if (heading) heading.textContent = `Modifier : ${item.title}`;
        if (submitBtn) submitBtn.textContent = 'Enregistrer les modifications';
        document.getElementById('adminAddMediaForm')?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
      });
    });

    appRoot.querySelectorAll('[data-adm-del]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-adm-del');
        btn.disabled = true;
        const res = await supabaseRequestRaw(`cinevo_catalog?id=eq.${encodeURIComponent(id)}`, { method: 'DELETE' });
        if (!res.ok) {
          btn.disabled = false;
          const msg = res.data?.message || res.errorText || 'Accès refusé';
          alert(`Suppression impossible (${res.status}) : ${msg}`);
          return;
        }
        await syncCatalogFromSupabase().then(syncReleaseOrder);
        renderAdminPage();
      });
    });
  }

  function renderProfilePage() {
    if (!state.user) {
      setRoute('accueil');
      return;
    }
    ensureUserProfiles(state.user);
    const activeProfile = getActiveProfile();
    const maxScreens = getMaxScreens();
    const profiles = state.user.profiles;
    const canAdd = profiles.length < maxScreens;
    const isPremium = hasPremiumFeatures();
    const activeWallpaper =
      PROFILE_WALLPAPERS.find((w) => w.id === (activeProfile.wallpaper || 'eclipse')) || PROFILE_WALLPAPERS[0];
    const settings = state.user.settings || { audioLang: 'Français', subtitles: 'Désactivés', autoplay: true };

    appRoot.innerHTML = `
      <section class="profile-page">
        <div class="profile-hero-banner">
          <div style="display:flex; align-items:center; gap:1.35rem;">
            <div class="profile-avatar-box" style="width:88px; height:88px; border-radius:6px; font-size:2rem; ${getProfileAvatarStyle(activeProfile)}">
              ${hasProfileImage(activeProfile) ? '' : escapeHtml(activeProfile.name.charAt(0).toUpperCase())}
            </div>
            <div>
              <div style="font-size:0.75rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#f3c4cc;">Mon Profil</div>
              <h1 style="font-family:var(--font-display); font-size:clamp(1.6rem, 3vw, 2.2rem); font-weight:800;">${escapeHtml(activeProfile.name)}</h1>
              <div style="font-size:0.86rem; color:var(--text-secondary);">Profil actif • ${profiles.length} / ${maxScreens} écran${maxScreens > 1 ? 's' : ''}</div>
            </div>
          </div>
          <div style="display:flex; gap:0.75rem; flex-wrap:wrap;">
            <button class="btn btn-secondary btn-sm" id="backToHomeBtn">← Retour à l'accueil</button>
          </div>
        </div>

        <div class="profile-dashboard-grid">
          <!-- Profils / Écrans -->
          <div class="profile-box full-width">
            <div class="profile-box-title">
              <span>Profils du compte</span>
              <span class="meta-badge accent">${profiles.length} / ${maxScreens} écran${maxScreens > 1 ? 's' : ''}</span>
            </div>
            <div class="profiles-grid" style="justify-content:flex-start; margin: 0.5rem 0 1rem;">
              ${profiles
                .map(
                  (p) => `
                <div class="profile-card-wrap">
                  <button class="profile-card ${p.id === activeProfile.id ? 'active' : ''}" data-page-select-profile="${p.id}">
                    <div class="profile-avatar-box" style="width:76px; height:76px; border-radius:6px; font-size:1.75rem; ${getProfileAvatarStyle(p)}">${hasProfileImage(p) ? '' : escapeHtml(p.name.charAt(0).toUpperCase())}</div>
                    <span class="profile-card-name">${escapeHtml(p.name)}</span>
                  </button>
                  ${
                    profiles.length > 1
                      ? `<button type="button" class="profile-del-btn" data-page-delete-profile="${p.id}" title="Supprimer ${escapeHtml(p.name)}" aria-label="Supprimer ${escapeHtml(p.name)}">✕</button>`
                      : ''
                  }
                </div>
              `
                )
                .join('')}
              ${
                canAdd
                  ? `
                <button class="profile-card" id="pageAddProfileBtn">
                  <div class="profile-avatar-box add" style="width:76px; height:76px;">+</div>
                  <span class="profile-card-name">Ajouter</span>
                </button>
              `
                  : ''
              }
            </div>
            <form id="pageAddProfileForm" style="display:none; max-width:340px; margin-top:0.75rem;">
              <div style="display:flex; gap:0.5rem;">
                <input class="form-input" id="pageNewProfileName" type="text" placeholder="Nom du profil..." maxlength="20" required />
                <button type="submit" class="btn btn-primary btn-sm">Créer</button>
              </div>
            </form>
          </div>

          <!-- Personnalisation du profil uniquement -->
          <div class="profile-box full-width">
            <div class="profile-box-title">
              <span>Personnaliser mon profil</span>
            </div>
            <div class="form-group" style="margin-bottom:1.15rem; max-width:480px;">
              <label class="form-label" for="renameProfileInput">Nom du profil actif</label>
              <div style="display:flex; gap:0.5rem; flex-wrap:wrap;">
                <input class="form-input" id="renameProfileInput" type="text" value="${escapeHtml(activeProfile.name)}" maxlength="20" style="flex:1; min-width:180px;" />
                <button class="btn btn-secondary btn-sm" id="saveProfileNameBtn">Enregistrer</button>
                ${
                  profiles.length > 1
                    ? `<button type="button" class="btn btn-ghost btn-sm" id="deleteActiveProfileBtn" style="color:#ff8596;">Supprimer ce profil</button>`
                    : ''
                }
              </div>
            </div>
            <div class="form-label" style="margin-bottom:0.55rem;">Image carrée du profil</div>
            <div class="wallpaper-grid" style="max-width:560px;">
              ${PROFILE_WALLPAPERS.map(
                (wp) => `
                <button class="wallpaper-option ${activeWallpaper.id === wp.id && !activeProfile.customPhoto ? 'active' : ''}" data-wp-id="${wp.id}">
                  <img src="${wp.src}" alt="Avatar" />
                </button>
              `
              ).join('')}
            </div>
            <div style="margin-top:0.85rem; display:flex; align-items:center; gap:0.65rem;">
              <input type="file" id="customPhotoInput" accept="image/*" hidden />
              <button type="button" class="btn btn-secondary btn-sm" id="uploadPhotoBtn">+ Importer ma photo</button>
              ${activeProfile.customPhoto ? `<button type="button" class="btn btn-ghost btn-sm" id="clearPhotoBtn">Retirer la photo</button>` : ''}
            </div>
          </div>
        </div>
      </section>
    `;

    document.getElementById('backToHomeBtn').addEventListener('click', () => setRoute('accueil'));

    appRoot.querySelectorAll('[data-page-select-profile]').forEach((btn) => {
      btn.addEventListener('click', () => {
        saveUser({ ...state.user, activeProfileId: btn.getAttribute('data-page-select-profile') });
        renderProfilePage();
      });
    });

    appRoot.querySelectorAll('[data-page-delete-profile]').forEach((btn) => {
      btn.addEventListener('click', (e) => {
        e.stopPropagation();
        if (profiles.length <= 1) return;
        const targetId = btn.getAttribute('data-page-delete-profile');
        const remaining = profiles.filter((p) => p.id !== targetId);
        const nextActive = activeProfile.id === targetId ? remaining[0].id : activeProfile.id;
        saveUser({ ...state.user, profiles: remaining, activeProfileId: nextActive });
        renderProfilePage();
      });
    });

    const addBtn = document.getElementById('pageAddProfileBtn');
    const addForm = document.getElementById('pageAddProfileForm');
    if (addBtn && addForm) {
      addBtn.addEventListener('click', () => {
        addForm.style.display = 'block';
        document.getElementById('pageNewProfileName').focus();
      });
      addForm.addEventListener('submit', (e) => {
        e.preventDefault();
        const newName = document.getElementById('pageNewProfileName').value.trim();
        if (!newName || profiles.length >= maxScreens) return;
        const newId = `p${Date.now()}`;
        const color = PROFILE_COLORS[profiles.length % PROFILE_COLORS.length];
        saveUser({
          ...state.user,
          profiles: [...profiles, { id: newId, name: newName, color, wallpaper: 'eclipse' }],
          activeProfileId: newId
        });
        renderProfilePage();
      });
    }

    document.getElementById('saveProfileNameBtn').addEventListener('click', () => {
      const val = document.getElementById('renameProfileInput').value.trim();
      if (!val) return;
      const updatedProfiles = profiles.map((p) => (p.id === activeProfile.id ? { ...p, name: val } : p));
      saveUser({ ...state.user, profiles: updatedProfiles });
      renderProfilePage();
    });

    const deleteActiveProfileBtn = document.getElementById('deleteActiveProfileBtn');
    if (deleteActiveProfileBtn && profiles.length > 1) {
      deleteActiveProfileBtn.addEventListener('click', () => {
        const remaining = profiles.filter((p) => p.id !== activeProfile.id);
        saveUser({ ...state.user, profiles: remaining, activeProfileId: remaining[0].id });
        renderProfilePage();
      });
    }

    appRoot.querySelectorAll('[data-wp-id]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const wpId = btn.getAttribute('data-wp-id');
        const updatedProfiles = profiles.map((p) => (p.id === activeProfile.id ? { ...p, wallpaper: wpId, customPhoto: null } : p));
        saveUser({ ...state.user, profiles: updatedProfiles });
        renderProfilePage();
      });
    });

    const uploadPhotoBtn = document.getElementById('uploadPhotoBtn');
    const customPhotoInput = document.getElementById('customPhotoInput');
    if (uploadPhotoBtn && customPhotoInput) {
      uploadPhotoBtn.addEventListener('click', () => customPhotoInput.click());
      customPhotoInput.addEventListener('change', (e) => {
        const file = e.target.files?.[0];
        if (!file) return;
        const reader = new FileReader();
        reader.onload = () => {
          const updatedProfiles = profiles.map((p) =>
            p.id === activeProfile.id ? { ...p, customPhoto: reader.result } : p
          );
          saveUser({ ...state.user, profiles: updatedProfiles });
          renderProfilePage();
        };
        reader.readAsDataURL(file);
      });
    }

    const clearPhotoBtn = document.getElementById('clearPhotoBtn');
    if (clearPhotoBtn) {
      clearPhotoBtn.addEventListener('click', () => {
        const updatedProfiles = profiles.map((p) => (p.id === activeProfile.id ? { ...p, customPhoto: null } : p));
        saveUser({ ...state.user, profiles: updatedProfiles });
        renderProfilePage();
      });
    }
  }

  function renderSettingsPage() {
    if (!state.user) {
      setRoute('accueil');
      return;
    }
    const settings = state.user.settings || { audioLang: 'Français', subtitles: 'Désactivés', autoplay: true };

    appRoot.innerHTML = `
      <section class="profile-page">
        <div class="profile-hero-banner">
          <div>
            <div style="font-size:0.75rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#f3c4cc;">Compte &amp; Préférences</div>
            <h1 style="font-family:var(--font-display); font-size:clamp(1.6rem, 3vw, 2.2rem); font-weight:800;">Paramètres généraux</h1>
            <div style="font-size:0.86rem; color:var(--text-secondary);">Nom du titulaire, adresse e-mail, mot de passe et préférences de lecture.</div>
          </div>
          <button class="btn btn-secondary btn-sm" id="backFromSettingsBtn">← Retour à l'accueil</button>
        </div>

        <div class="profile-dashboard-grid">
          <!-- Informations générales du compte -->
          <div class="profile-box">
            <div class="profile-box-title"><span>Informations générales</span></div>
            <form id="generalAccountForm">
              <div class="form-group">
                <label class="form-label" for="accountNameInput">Nom complet du compte</label>
                <input class="form-input" id="accountNameInput" type="text" value="${escapeHtml(state.user.name || '')}" required />
              </div>
              <div class="form-group">
                <label class="form-label" for="accountEmailInput">Adresse e-mail</label>
                <input class="form-input" id="accountEmailInput" type="email" value="${escapeHtml(state.user.email || '')}" required />
              </div>
              <div class="form-group">
                <label class="form-label" for="accountPwdInput">Nouveau mot de passe (optionnel)</label>
                <input class="form-input" id="accountPwdInput" type="password" placeholder="Laisser vide pour ne pas changer" minlength="6" />
              </div>
              <div id="generalSavedMsg" style="font-size:0.82rem; color:#7ce8a6; margin-bottom:0.75rem;" hidden>Modifications enregistrées.</div>
              <button type="submit" class="btn btn-primary btn-block">Enregistrer les informations</button>
              <button type="button" class="btn btn-ghost btn-sm btn-block" id="settingsForgotPwdBtn" style="margin-top:0.5rem;">Mot de passe oublié ? Envoyer un lien de réinitialisation</button>
            </form>
          </div>

          <!-- Paramètres de lecture -->
          <div class="profile-box">
            <div class="profile-box-title"><span>Paramètres de lecture</span></div>
            <div class="setting-row">
              <span>Sous-titres</span>
              <select class="pro-sort-select" id="settingSubtitles">
                <option value="Désactivés" ${settings.subtitles === 'Désactivés' ? 'selected' : ''}>Désactivés</option>
                <option value="Français" ${settings.subtitles === 'Français' ? 'selected' : ''}>Français</option>
              </select>
            </div>
            <div class="setting-row">
              <span>Lecture automatique</span>
              <button class="btn btn-sm ${settings.autoplay ? 'btn-primary' : 'btn-ghost'}" id="settingAutoplayBtn">${settings.autoplay ? 'Activée' : 'Désactivée'}</button>
            </div>
          </div>

          <!-- Connecter ma TV (Code à 6 chiffres Cinevo TV+) -->
          <div class="profile-box full-width" style="border-color:rgba(255,217,132,0.35); background:rgba(255,217,132,0.04);">
            <div class="profile-box-title">
              <span style="color:#ffd984;">Connecter ma TV (Cinevo TV+)</span>
            </div>
            <p style="font-size:0.86rem; color:var(--text-secondary); margin-bottom:0.85rem; line-height:1.5;">
              Saisissez le code à 6 chiffres affiché sur votre téléviseur pour connecter instantanément votre compte Ultra sans taper votre mot de passe à la télécommande.
            </p>
            <div style="display:flex; gap:0.75rem; flex-wrap:wrap; align-items:center;">
              <input class="form-input" id="tvLinkCodeInput" type="text" maxlength="6" placeholder="Ex : 482915" value="${escapeHtml(new URLSearchParams(window.location.search).get('tvcode') || '')}" style="max-width:220px; letter-spacing:0.2em; font-weight:800; text-align:center;" />
              <button type="button" class="btn btn-primary" id="tvLinkConfirmBtn">Autoriser ce téléviseur</button>
            </div>
            <div id="tvLinkStatusMsg" style="font-size:0.84rem; margin-top:0.65rem;" hidden></div>
          </div>

          <!-- Zone de danger : Suppression définitive du compte -->
          <div class="profile-box full-width" style="border-color:rgba(224,27,36,0.35); background:rgba(224,27,36,0.05);">
            <div class="profile-box-title">
              <span style="color:#ff8596;">Suppression définitive du compte</span>
            </div>
            <p style="font-size:0.86rem; color:var(--text-secondary); margin-bottom:1rem; line-height:1.55;">
              Cette action supprime définitivement votre compte, vos profils, vos favoris, votre historique de lecture et vos données enregistrées en base de données.
            </p>
            <button type="button" class="btn btn-ghost" id="settingsDeleteAccountBtn" style="color:#ff8596; border-color:rgba(224,27,36,0.5); background:rgba(224,27,36,0.12);">
              Supprimer mon compte et toutes mes données
            </button>
          </div>
        </div>
      </section>
    `;

    document.getElementById('backFromSettingsBtn').addEventListener('click', () => setRoute('accueil'));

    document.getElementById('settingsDeleteAccountBtn')?.addEventListener('click', () => {
      openDeleteAccountModal();
    });

    document.getElementById('settingsForgotPwdBtn')?.addEventListener('click', () => {
      openForgotPasswordModal(state.user?.email || '');
    });

    document.getElementById('generalAccountForm').addEventListener('submit', (e) => {
      e.preventDefault();
      const newName = document.getElementById('accountNameInput').value.trim();
      const newEmail = document.getElementById('accountEmailInput').value.trim().toLowerCase();
      const newPwd = document.getElementById('accountPwdInput').value;
      if (!newName || !newEmail) return;
      saveUser({
        ...state.user,
        name: newName,
        email: newEmail,
        password: newPwd.length >= 6 ? newPwd : state.user.password
      });
      document.getElementById('generalSavedMsg').hidden = false;
    });

    document.getElementById('settingSubtitles').addEventListener('change', (e) => {
      const cur = state.user.settings || settings;
      saveUser({ ...state.user, settings: { ...cur, subtitles: e.target.value } });
    });

    document.getElementById('settingAutoplayBtn').addEventListener('click', () => {
      const cur = state.user.settings || settings;
      saveUser({ ...state.user, settings: { ...cur, autoplay: !cur.autoplay } });
      renderSettingsPage();
    });

    document.getElementById('tvLinkConfirmBtn')?.addEventListener('click', async () => {
      const codeEl = document.getElementById('tvLinkCodeInput');
      const statusEl = document.getElementById('tvLinkStatusMsg');
      const cleanCode = String(codeEl?.value || '').replace(/\D/g, '').slice(0, 6);
      if (!statusEl) return;
      statusEl.hidden = false;
      if (cleanCode.length !== 6) {
        statusEl.style.color = '#ff8596';
        statusEl.textContent = 'Veuillez saisir un code valide à 6 chiffres.';
        return;
      }
      if (!hasPremiumFeatures(state.user)) {
        statusEl.style.color = '#ff8596';
        statusEl.textContent = 'L’application Cinevo TV+ est réservée aux offres Premium et Ultra.';
        return;
      }
      statusEl.style.color = '#ffd984';
      statusEl.textContent = 'Connexion du téléviseur en cours…';
      const res = await supabaseRequest('cinevo_tv_codes', {
        method: 'POST',
        headers: { Prefer: 'resolution=merge-duplicates,return=representation' },
        body: JSON.stringify({
          code: cleanCode,
          email: state.user.email,
          name: state.user.name || state.user.email.split('@')[0],
          plan: state.user.plan || 'ultra',
          verified: true
        })
      });
      if (Array.isArray(res) && res.length > 0) {
        statusEl.style.color = '#7ce8a6';
        statusEl.textContent = `Téléviseur connecté avec succès (${cleanCode}) ✓ Regardez votre écran TV.`;
      } else {
        statusEl.style.color = '#ff8596';
        statusEl.textContent = 'Impossible de valider ce code. Vérifiez votre connexion ou réessayez.';
      }
    });
  }

  function openDeleteAccountModal() {
    if (!state.user) return;
    const targetEmail = String(state.user.email || '').trim().toLowerCase();

    openModal(`
      <div class="modal-card narrow">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel" style="gap: 1rem;">
          <div>
            <div style="font-size:0.74rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#ff8596;">Action irréversible</div>
            <h2 style="font-family:var(--font-display); font-size:1.35rem; font-weight:800; margin-top:0.25rem;">Supprimer votre compte ?</h2>
            <p style="font-size:0.86rem; color:var(--text-secondary); margin-top:0.45rem; line-height:1.55;">
              Toutes les données associées à <strong>${escapeHtml(targetEmail)}</strong> (profils, favoris, historique et fiche membre en base de données) seront définitivement effacées.
            </p>
          </div>
          <label style="display:flex; align-items:flex-start; gap:0.6rem; padding:0.75rem; border-radius:var(--radius-sm); background:rgba(224,27,36,0.08); border:1px solid rgba(224,27,36,0.35); cursor:pointer; font-size:0.84rem; line-height:1.45;">
            <input type="checkbox" id="deleteAccConfirmCheck" style="margin-top:0.2rem; accent-color:var(--crimson);" />
            <span>Je confirme vouloir supprimer définitivement mon compte et toutes mes données.</span>
          </label>
          <div id="deleteAccDoneMsg" hidden style="padding:0.75rem; border-radius:var(--radius-sm); background:rgba(124,232,166,0.12); border:1px solid rgba(124,232,166,0.35); color:#7ce8a6; font-size:0.86rem; font-weight:600;">
            Compte et données supprimés de la base de données ✓
          </div>
          <div style="display:flex; gap:0.6rem; flex-wrap:wrap;">
            <button type="button" class="btn btn-secondary" data-close-modal style="flex:1;">Annuler</button>
            <button type="button" class="btn btn-primary" id="confirmDeleteAccBtn" disabled style="flex:1; opacity:0.5; cursor:not-allowed;">Supprimer définitivement</button>
          </div>
        </div>
      </div>
    `);

    const checkEl = document.getElementById('deleteAccConfirmCheck');
    const confirmBtn = document.getElementById('confirmDeleteAccBtn');
    const doneMsg = document.getElementById('deleteAccDoneMsg');

    if (checkEl && confirmBtn) {
      checkEl.addEventListener('change', () => {
        confirmBtn.disabled = !checkEl.checked;
        confirmBtn.style.opacity = checkEl.checked ? '1' : '0.5';
        confirmBtn.style.cursor = checkEl.checked ? 'pointer' : 'not-allowed';
      });

      confirmBtn.addEventListener('click', async () => {
        if (!checkEl.checked) return;
        confirmBtn.disabled = true;
        confirmBtn.textContent = 'Suppression…';

        // 1. Suppression dans Supabase (table cinevo_members)
        if (targetEmail && supabaseMembersTableReady) {
          await supabaseRequest(`cinevo_members?email=eq.${encodeURIComponent(targetEmail)}`, {
            method: 'DELETE'
          });
        }

        // 2. Suppression des données locales du compte (comptes, session, historique, favoris, écrans)
        try {
          const remainingAccounts = loadAccounts().filter(
            (a) => String(a.email || '').trim().toLowerCase() !== targetEmail
          );
          localStorage.setItem(ACCOUNTS_KEY, JSON.stringify(remainingAccounts));
          localStorage.removeItem(STORAGE_KEY);
          localStorage.removeItem(WATCH_HISTORY_KEY);
          localStorage.removeItem(FAVORITES_KEY);
          localStorage.removeItem(SCREENS_KEY);
        } catch {
          // Ignore storage errors
        }

        if (doneMsg) doneMsg.hidden = false;
        confirmBtn.textContent = 'Supprimé ✓';

        setTimeout(() => {
          state.user = null;
          closeModal();
          renderAuthHeader();
          setRoute('accueil');
        }, 850);
      });
    }
  }

  function renderSubscriptionPage() {
    if (!state.user) {
      setRoute('accueil');
      return;
    }
    ensureUserProfiles(state.user);
    const plan = state.user.plan || 'free';
    const isUltra = plan === 'ultra';
    const isPremium = plan === 'premium';
    const isPaid = isUltra || isPremium;
    const maxScreens = getMaxScreens();
    const premiumAvailable = Boolean(window.NOCTURNE_PAYMENT_CONFIG?.premiumAvailable);

    appRoot.innerHTML = `
      <section class="profile-page">
        <div class="profile-hero-banner">
          <div>
            <div style="font-size:0.75rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#f3c4cc;">Gestion de l'adhésion</div>
            <h1 style="font-family:var(--font-display); font-size:clamp(1.6rem, 3vw, 2.2rem); font-weight:800;">Mon Abonnement</h1>
            <div style="font-size:0.86rem; color:var(--text-secondary);">${escapeHtml(state.user.email)}</div>
          </div>
          <button class="btn btn-secondary btn-sm" id="backFromSubBtn">← Retour à l'accueil</button>
        </div>

        <div class="sub-pro-banner">
          <div>
            <div style="display:flex; align-items:center; gap:0.65rem; flex-wrap:wrap; margin-bottom:0.35rem;">
              <span class="meta-badge accent">${isUltra ? 'OFFRE ULTRA ACTIVE' : isPremium ? 'OFFRE PREMIUM ACTIVE' : 'OFFRE STANDARD ACTIVE'}</span>
              <span style="font-size:0.85rem; color:var(--text-secondary);">Écrans : <strong style="color:#fff;">${state.user.profiles.length} / ${maxScreens}</strong></span>
            </div>
            <div style="font-family:var(--font-display); font-size:1.35rem; font-weight:800;">
              ${isUltra ? '16,99 € / mois — Cinéma Ultra 4K' : isPremium ? '9,99 € / mois — TV + Web 1080p' : '0 € / mois — Standard (avec publicités)'}
            </div>
            <div style="font-size:0.86rem; color:var(--text-secondary); margin-top:0.2rem;">
              ${
                isUltra
                  ? 'Application Cinevo TV+ & Site web • 4K UHD, Dolby Vision, HDR10+ & Dolby Atmos • 5 écrans'
                  : isPremium
                  ? 'Application Cinevo TV+ & Site web • 1080p Full HD sans publicité • 3 écrans'
                  : 'Avec publicités • 720p HD • 1 écran • App Cinevo TV+ non incluse'
              }
            </div>
          </div>
          <div style="display:flex; flex-wrap:wrap; gap:0.75rem;">
            <button class="btn btn-primary" id="subChangePlanBtn">${isPaid ? 'Changer d’offre' : 'Découvrir Premium & Ultra'}</button>
            ${
              isPaid
                ? `<button class="btn btn-ghost" id="subCancelBtn" style="color:#ff8596; border-color:rgba(224,27,36,0.35);">Annuler l'abonnement</button>`
                : ''
            }
          </div>
        </div>

        <div class="plans-grid-3" style="margin-bottom:2rem;">
          <div class="plan-card">
            ${!isPaid ? `<span class="plan-ribbon">Formule actuelle</span>` : ''}
            <div>
              <div style="font-size:0.72rem; font-weight:700; letter-spacing:0.1em; text-transform:uppercase; color:var(--text-muted); margin-bottom:0.25rem;">ESSENTIEL</div>
              <h3 class="plan-name">Offre Standard</h3>
              <p style="font-size:0.86rem; color:var(--text-muted);">Catalogue web gratuit financé par la publicité.</p>
              <div class="plan-price">0 € <span>/ mois</span></div>
              <div class="sub-spec-list">
                <div class="sub-spec-row"><span>Publicités</span><strong>Avec publicités</strong></div>
                <div class="sub-spec-row"><span>Résolution</span><strong>720p HD</strong></div>
                <div class="sub-spec-row"><span>Dolby Vision &amp; Atmos</span><strong>—</strong></div>
                <div class="sub-spec-row"><span>Écrans</span><strong>1 écran</strong></div>
                <div class="sub-spec-row"><span>App Cinevo TV+</span><strong>—</strong></div>
              </div>
            </div>
            <button class="btn ${!isPaid ? 'btn-ghost' : 'btn-secondary'} btn-block" id="subChooseFreeDirectBtn" ${!isPaid ? 'disabled' : ''}>
              ${!isPaid ? 'Offre actuelle' : 'Passer en Standard'}
            </button>
          </div>

          <div class="plan-card premium">
            ${isPremium ? `<span class="plan-ribbon">Formule actuelle</span>` : ''}
            <div>
              <div style="font-size:0.72rem; font-weight:700; letter-spacing:0.1em; text-transform:uppercase; color:#ff8596; margin-bottom:0.25rem;">TV + WEB 1080P SANS PUB</div>
              <h3 class="plan-name">Offre Premium</h3>
              <p style="font-size:0.86rem; color:#e2cfd4;">App Cinevo TV+ &amp; Site web en 1080p sans coupure.</p>
              <div class="plan-price">9,99 € <span>/ mois</span></div>
              <div class="sub-spec-list">
                <div class="sub-spec-row"><span>Publicités</span><strong>Aucune publicité</strong></div>
                <div class="sub-spec-row"><span>Résolution</span><strong>1080p Full HD</strong></div>
                <div class="sub-spec-row"><span>Dolby Vision &amp; Atmos</span><strong>—</strong></div>
                <div class="sub-spec-row"><span>Écrans</span><strong>3 écrans</strong></div>
                <div class="sub-spec-row"><span>App Cinevo TV+</span><strong style="color:#7ce8a6;">✓ Incluse (1080p)</strong></div>
              </div>
            </div>
            <button class="btn ${isPremium ? 'btn-ghost' : 'btn-primary'} btn-block" id="subChoosePremiumDirectBtn" ${isPremium || !premiumAvailable ? 'disabled' : ''}>
              ${isPremium ? 'Offre actuelle' : premiumAvailable ? 'Choisir Premium' : 'Bientôt disponible'}
            </button>
          </div>

          <div class="plan-card ultra">
            <span class="plan-ribbon" style="background:linear-gradient(135deg,#ffd984,#d99b26); color:#070607;">${isUltra ? 'Formule actuelle' : '4K DOLBY VISION'}</span>
            <div>
              <div style="font-size:0.72rem; font-weight:700; letter-spacing:0.1em; text-transform:uppercase; color:#ffd984; margin-bottom:0.25rem;">CINÉMA ULTRA</div>
              <h3 class="plan-name">Offre Ultra</h3>
              <p style="font-size:0.86rem; color:#f4e3b8;">Site Web + App Cinevo TV+ en 4K HDR10+ &amp; Atmos.</p>
              <div class="plan-price">16,99 € <span>/ mois</span></div>
              <div class="sub-spec-list">
                <div class="sub-spec-row"><span>Publicités</span><strong>Aucune publicité</strong></div>
                <div class="sub-spec-row"><span>Qualité</span><strong>4K UHD (2160p)</strong></div>
                <div class="sub-spec-row"><span>Dolby Vision &amp; Atmos</span><strong style="color:#ffd984;">✓ Inclus</strong></div>
                <div class="sub-spec-row"><span>Écrans</span><strong>5 écrans</strong></div>
                <div class="sub-spec-row"><span>App Cinevo TV+</span><strong style="color:#ffd984;">✓ Incluse (4K HDR)</strong></div>
              </div>
            </div>
            <button class="btn ${isUltra ? 'btn-ghost' : 'btn-primary'} btn-block" id="subChooseUltraDirectBtn" ${isUltra || !premiumAvailable ? 'disabled' : ''}>
              ${isUltra ? 'Offre actuelle' : premiumAvailable ? 'Passer à Ultra' : 'Bientôt disponible'}
            </button>
          </div>
        </div>

        <div class="profile-box full-width" style="overflow-x:auto;">
          <div class="profile-box-title">
            <span>Comparatif complet des offres</span>
          </div>
          <table class="sub-compare-table">
            <thead>
              <tr>
                <th>Avantage</th>
                <th>Offre Standard</th>
                <th>Offre Premium</th>
                <th class="sub-compare-premium-col">Offre Ultra</th>
              </tr>
            </thead>
            <tbody>
              <tr><td>Tarif mensuel</td><td>0 € / mois</td><td>9,99 € / mois</td><td class="sub-compare-premium-col">16,99 € / mois</td></tr>
              <tr><td>Publicités</td><td>Avec publicités</td><td>Aucune</td><td class="sub-compare-premium-col">Aucune</td></tr>
              <tr><td>Qualité vidéo</td><td>720p HD</td><td>1080p Full HD</td><td class="sub-compare-premium-col">4K UHD (2160p)</td></tr>
              <tr><td>HDR &amp; HDR10+</td><td>—</td><td>—</td><td class="sub-compare-premium-col">✓ Inclus</td></tr>
              <tr><td>Dolby Vision</td><td>—</td><td>—</td><td class="sub-compare-premium-col">✓ Inclus</td></tr>
              <tr><td>Dolby Atmos</td><td>—</td><td>—</td><td class="sub-compare-premium-col">✓ Inclus</td></tr>
              <tr><td>Écrans simultanés</td><td>1 écran</td><td>3 écrans</td><td class="sub-compare-premium-col">5 écrans</td></tr>
              <tr><td>Application Cinevo TV+</td><td>—</td><td>✓ Incluse (1080p)</td><td class="sub-compare-premium-col">✓ Incluse (4K HDR)</td></tr>
            </tbody>
          </table>
        </div>
      </section>
    `;

    document.getElementById('backFromSubBtn').addEventListener('click', () => setRoute('accueil'));
    document.getElementById('subChangePlanBtn').addEventListener('click', () => {
      state.pendingWatchItem = null;
      openPlansModal();
    });

    document.getElementById('subChooseFreeDirectBtn')?.addEventListener('click', () => {
      if (!isPaid) return;
      openCancelSubscriptionModal();
    });

    document.getElementById('subChoosePremiumDirectBtn')?.addEventListener('click', () => {
      if (isPremium || !premiumAvailable) return;
      openPlansModal();
    });

    const cancelBtn = document.getElementById('subCancelBtn');
    if (cancelBtn) {
      cancelBtn.addEventListener('click', () => {
        openCancelSubscriptionModal();
      });
    }
  }

  function renderAccountsAdminPage() {
    if (!state.user || state.user.role !== 'admin') {
      setRoute('accueil');
      return;
    }
    const accounts = loadAccounts();

    appRoot.innerHTML = `
      <section class="profile-page">
        <div class="profile-hero-banner">
          <div>
            <div style="font-size:0.75rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#ffd984;">Administration des membres</div>
            <h1 style="font-family:var(--font-display); font-size:clamp(1.6rem, 3vw, 2.2rem); font-weight:800;">Comptes inscrits</h1>
            <div style="font-size:0.86rem; color:var(--text-secondary);">Gérez manuellement le passage en Premium ou Gratuit pour chaque compte (y compris votre compte administrateur).</div>
          </div>
          <button class="btn btn-secondary btn-sm" id="backFromAccountsBtn">← Retour à l'accueil</button>
        </div>

        <div class="profile-dashboard-grid">
          <div class="profile-box full-width">
            <div class="profile-box-title" style="flex-wrap:wrap; gap:0.75rem;">
              <span>Liste des comptes (${accounts.length})</span>
              <div style="display:flex; align-items:center; gap:0.5rem; flex-wrap:wrap;">
                <span id="accSyncStatus" style="font-size:0.8rem; color:#7ce8a6;" hidden></span>
                <button type="button" class="btn btn-secondary btn-sm" id="accSyncMembersBtn">Actualiser Supabase</button>
                <button type="button" class="btn btn-ghost btn-sm" id="accResetLocalBtn" style="color:#ff8596;">Réinitialiser la base comptes</button>
              </div>
            </div>
            ${
              !supabaseMembersTableReady
                ? `
              <div style="padding:0.85rem 1rem; margin-bottom:0.9rem; border-radius:var(--radius-sm); background:rgba(245,185,66,0.08); border:1px solid rgba(245,185,66,0.35); font-size:0.82rem; color:#f4e3b8; display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; gap:0.65rem;">
                <span>Pour importer automatiquement tous les anciens comptes créés dans Supabase Auth (sur d'autres appareils ou au début du projet), exécutez le script SQL dans votre éditeur Supabase :</span>
                <button type="button" class="btn btn-secondary btn-sm" id="accCopyMembersSqlBtn">Copier le SQL Supabase</button>
              </div>
            `
                : ''
            }
            ${accounts
              .map(
                (acc, idx) => `
              <div class="setting-row" style="gap:0.75rem; flex-wrap:wrap;">
                <div style="display:flex; flex-direction:column; gap:0.15rem;">
                  <span><strong>Membre #${idx + 1} — ${escapeHtml(acc.name || 'Utilisateur')}</strong></span>
                  <span style="font-size:0.82rem; color:var(--text-secondary);">${escapeHtml(acc.email || 'E-mail non renseigné')}</span>
                </div>
                <span style="display:flex; gap:0.45rem; align-items:center; flex-wrap:wrap;">
                  <span class="meta-badge">${acc.role === 'admin' ? 'Administrateur' : 'Membre'}</span>
                  <button type="button" class="btn btn-sm ${acc.plan !== 'premium' && acc.plan !== 'ultra' ? 'btn-primary' : 'btn-ghost'}" data-set-plan-idx="${idx}" data-plan-val="free">
                    Standard
                  </button>
                  <button type="button" class="btn btn-sm ${acc.plan === 'premium' ? 'btn-primary' : 'btn-ghost'}" data-set-plan-idx="${idx}" data-plan-val="premium">
                    Premium
                  </button>
                  <button type="button" class="btn btn-sm ${acc.plan === 'ultra' ? 'btn-primary' : 'btn-ghost'}" data-set-plan-idx="${idx}" data-plan-val="ultra" style="${acc.plan === 'ultra' ? 'background:#d99b26; border-color:#ffd984; color:#070607;' : ''}">
                    Ultra
                  </button>
                </span>
              </div>
            `
              )
              .join('')}
          </div>
        </div>
      </section>
    `;

    document.getElementById('backFromAccountsBtn')?.addEventListener('click', () => setRoute('accueil'));

    document.getElementById('accSyncMembersBtn')?.addEventListener('click', async () => {
      const btn = document.getElementById('accSyncMembersBtn');
      const statusEl = document.getElementById('accSyncStatus');
      if (btn) {
        btn.disabled = true;
        btn.textContent = 'Actualisation…';
      }
      await syncMembersFromSupabase();
      renderAccountsAdminPage();
      const newStatus = document.getElementById('accSyncStatus');
      if (newStatus) {
        newStatus.hidden = false;
        newStatus.style.color = supabaseMembersTableReady ? '#7ce8a6' : '#ff8596';
        newStatus.textContent = supabaseMembersTableReady
          ? `Synchronisé ✓ (${loadAccounts().length} compte(s))`
          : 'Table cinevo_members introuvable dans Supabase';
      }
    });

    document.getElementById('accResetLocalBtn')?.addEventListener('click', async () => {
      try {
        localStorage.removeItem(ACCOUNTS_KEY);
      } catch {
        // Ignore storage errors
      }
      if (state.user) saveAccountRecord(state.user);
      await syncMembersFromSupabase();
      renderAccountsAdminPage();
    });

    document.getElementById('accCopyMembersSqlBtn')?.addEventListener('click', async () => {
      try {
        await navigator.clipboard.writeText(MEMBERS_SQL_SETUP);
        const b = document.getElementById('accCopyMembersSqlBtn');
        if (b) b.textContent = 'SQL copié ✓';
      } catch {
        // Ignore clipboard errors
      }
    });

    appRoot.querySelectorAll('[data-set-plan-idx]').forEach((btn) => {
      btn.addEventListener('click', async () => {
        const idx = Number(btn.getAttribute('data-set-plan-idx'));
        const rawPlan = btn.getAttribute('data-plan-val');
        const nextPlan = rawPlan === 'ultra' ? 'ultra' : rawPlan === 'premium' ? 'premium' : 'free';
        const list = loadAccounts();
        const target = list[idx];
        if (!target) return;
        btn.disabled = true;
        const updatedAcc = { ...target, plan: nextPlan };
        saveAccountRecord(updatedAcc);
        const okSb = await upsertMemberToSupabase(updatedAcc);
        if (state.user && String(state.user.email || '').toLowerCase() === String(target.email || '').toLowerCase()) {
          saveUser({ ...state.user, plan: nextPlan });
        }
        renderAccountsAdminPage();
        const st = document.getElementById('accSyncStatus');
        if (st) {
          st.hidden = false;
          st.style.color = okSb ? '#7ce8a6' : '#ff8596';
          st.textContent = okSb
            ? `${updatedAcc.name || updatedAcc.email} passé en ${nextPlan === 'premium' ? 'Premium' : 'Gratuit'} ✓`
            : 'Mis à jour localement (erreur Supabase)';
        }
      });
    });
  }

  function openCancelSubscriptionModal() {
    openModal(`
      <div class="modal-card narrow">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel" style="gap: 1rem;">
          <div>
            <div style="font-size:0.74rem; font-weight:700; letter-spacing:0.12em; text-transform:uppercase; color:#ff8596;">Résiliation d'abonnement</div>
            <h2 style="font-family:var(--font-display); font-size:1.35rem; font-weight:800; margin-top:0.25rem;">Annuler l'abonnement Premium ?</h2>
            <p style="font-size:0.86rem; color:var(--text-secondary); margin-top:0.45rem; line-height:1.55;">
              En annulant, votre compte repassera immédiatement sur l'<strong>Offre Gratuite</strong> (4 publicités, qualité 1080p normal et 1 écran par compte).
            </p>
          </div>
          <label style="display:flex; align-items:flex-start; gap:0.6rem; padding:0.75rem; border-radius:var(--radius-sm); background:rgba(255,255,255,0.04); border:1px solid var(--border-subtle); cursor:pointer; font-size:0.84rem; line-height:1.45;">
            <input type="checkbox" id="cancelConfirmCheck" style="margin-top:0.2rem; accent-color:var(--crimson);" />
            <span>Je confirme être sûr(e) de vouloir annuler mon abonnement Premium.</span>
          </label>
          <div id="cancelSubConfirmedBox" hidden style="padding:0.75rem; border-radius:var(--radius-sm); background:rgba(124,232,166,0.12); border:1px solid rgba(124,232,166,0.35); color:#7ce8a6; font-size:0.86rem; font-weight:600;">
            Résiliation validée et enregistrée immédiatement en base de données ✓
          </div>
          <div style="display:flex; gap:0.6rem; flex-wrap:wrap;">
            <button type="button" class="btn btn-secondary" data-close-modal style="flex:1;">Garder Premium</button>
            <button type="button" class="btn btn-primary" id="confirmCancelSubBtn" disabled style="flex:1; opacity:0.5; cursor:not-allowed;">Confirmer l'annulation</button>
          </div>
        </div>
      </div>
    `);

    const checkEl = document.getElementById('cancelConfirmCheck');
    const confirmBtn = document.getElementById('confirmCancelSubBtn');
    const confirmedBox = document.getElementById('cancelSubConfirmedBox');
    if (checkEl && confirmBtn) {
      checkEl.addEventListener('change', () => {
        confirmBtn.disabled = !checkEl.checked;
        confirmBtn.style.opacity = checkEl.checked ? '1' : '0.5';
        confirmBtn.style.cursor = checkEl.checked ? 'pointer' : 'not-allowed';
      });
      confirmBtn.addEventListener('click', () => {
        if (!checkEl.checked) return;
        const profiles = state.user.profiles || [];
        const updatedUser = { ...state.user, plan: 'free', profiles: profiles.slice(0, 1), activeProfileId: profiles[0]?.id };
        saveUser(updatedUser);
        saveAccountRecord(updatedUser);
        if (confirmedBox) confirmedBox.hidden = false;
        confirmBtn.disabled = true;
        confirmBtn.textContent = 'Annulé ✓';
        setTimeout(() => {
          closeModal();
          renderSubscriptionPage();
        }, 900);
      });
    }
  }

  function openProfilesModal(contextItem = null) {
    if (!state.user) return;
    ensureUserProfiles(state.user);
    const maxScreens = getMaxScreens();
    const profiles = state.user.profiles;
    const canAdd = profiles.length < maxScreens;

    openModal(`
      <div class="modal-card wide" style="max-width: 680px;">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel" style="text-align: center;">
          <h2 style="font-family: var(--font-display); font-size: 1.75rem; font-weight: 800; margin-bottom: 0.35rem;">Qui regarde Cinevo ?</h2>
          <p style="color: var(--text-secondary); font-size: 0.9rem;">
            ${profiles.length} / ${maxScreens} profil${maxScreens > 1 ? 's' : ''} utilisé${profiles.length > 1 ? 's' : ''} (${state.user.plan === 'premium' ? 'Offre Premium • 5 écrans' : 'Offre Gratuite • 1 écran'})
          </p>

          <div class="profiles-grid">
            ${profiles
              .map(
                (p) => `
              <button class="profile-card ${p.id === state.user.activeProfileId ? 'active' : ''}" data-select-profile="${p.id}">
                <div class="profile-avatar-box" style="background: ${p.color};">${escapeHtml(p.name.charAt(0).toUpperCase())}</div>
                <span class="profile-card-name">${escapeHtml(p.name)}</span>
              </button>
            `
              )
              .join('')}
            ${
              canAdd
                ? `
              <button class="profile-card" id="addProfileBtn">
                <div class="profile-avatar-box add">+</div>
                <span class="profile-card-name">Ajouter</span>
              </button>
            `
                : ''
            }
          </div>

          <form id="addProfileForm" style="display:none; max-width: 340px; margin: 1rem auto 0; text-align:left;">
            <div class="form-group">
              <label class="form-label" for="newProfileName">Nom du nouveau profil</label>
              <input class="form-input" id="newProfileName" type="text" placeholder="Ex. Lucas, Emma..." maxlength="20" required />
            </div>
            <div style="display:flex; gap:0.6rem;">
              <button type="submit" class="btn btn-primary btn-sm" style="flex:1;">Créer le profil</button>
              <button type="button" class="btn btn-ghost btn-sm" id="cancelAddProfileBtn">Annuler</button>
            </div>
          </form>
        </div>
      </div>
    `);

    modalRoot.querySelectorAll('[data-select-profile]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const pid = btn.getAttribute('data-select-profile');
        saveUser({ ...state.user, activeProfileId: pid });
        if (contextItem) {
          openPlayerModal(contextItem);
        } else {
          closeModal();
        }
      });
    });

    const addBtn = document.getElementById('addProfileBtn');
    const addForm = document.getElementById('addProfileForm');
    const cancelAdd = document.getElementById('cancelAddProfileBtn');
    if (addBtn && addForm) {
      addBtn.addEventListener('click', () => {
        addForm.style.display = 'block';
        document.getElementById('newProfileName').focus();
      });
    }
    if (cancelAdd && addForm) {
      cancelAdd.addEventListener('click', () => {
        addForm.style.display = 'none';
      });
    }
    if (addForm) {
      addForm.addEventListener('submit', (e) => {
        e.preventDefault();
        const newName = document.getElementById('newProfileName').value.trim();
        if (!newName || profiles.length >= maxScreens) return;
        const newId = `p${Date.now()}`;
        const color = PROFILE_COLORS[profiles.length % PROFILE_COLORS.length];
        const updated = {
          ...state.user,
          profiles: [...profiles, { id: newId, name: newName, color }],
          activeProfileId: newId
        };
        saveUser(updated);
        openProfilesModal(contextItem);
      });
    }
  }

  function openAccountModal() {
    const isPremium = hasPremiumFeatures();
    const maxScreens = getMaxScreens();
    const activeScreens = getActiveScreens();
    const planText = isPremium
      ? 'Offre Premium (Sans publicité • 4K HDR • 5 écrans)'
      : state.user.plan === 'free'
      ? 'Offre Gratuite (4 publicités • 1 écran/compte • 1080p normal)'
      : 'Aucune offre sélectionnée';

    openModal(`
      <div class="modal-card narrow">
        <button class="modal-close" data-close-modal aria-label="Fermer">✕</button>
        <div class="auth-panel">
          <h2 style="font-family: var(--font-display); font-size: 1.55rem; margin-bottom: 0.35rem;">Mon compte Cinevo</h2>
          <p style="color: var(--text-secondary); font-size: 0.92rem; margin-bottom: 1.25rem;">${escapeHtml(state.user.email)}</p>
          <div class="auth-context-banner" style="margin-bottom: 1rem;">
            <div>
              <div style="font-size: 0.74rem; text-transform: uppercase; letter-spacing: 0.08em; color: #f3c4cc; font-weight: 700;">Formule active</div>
              <div style="font-family: var(--font-display); font-weight: 600;">${planText}</div>
            </div>
          </div>

          <div style="padding: 0.9rem; border-radius: var(--radius-md); background: rgba(255,255,255,0.03); border: 1px solid var(--border-subtle); margin-bottom: 1.4rem;">
            <div style="display:flex; justify-content:space-between; align-items:center; margin-bottom: 0.5rem;">
              <span style="font-family: var(--font-display); font-size: 0.85rem; font-weight: 700;">Écrans autorisés</span>
              <span class="meta-badge accent">${activeScreens.length} / ${maxScreens} écran${maxScreens > 1 ? 's' : ''}</span>
            </div>
            <div style="font-size: 0.82rem; color: var(--text-secondary);">
              ${activeScreens.map((s) => `<div>• ${escapeHtml(s)}</div>`).join('')}
              ${
                maxScreens === 1
                  ? `<div style="margin-top:0.4rem; color: var(--text-muted); font-size: 0.76rem;">Limite d'un seul écran par appareil atteinte sur l'offre gratuite.</div>`
                  : `<div style="margin-top:0.4rem; color: var(--text-muted); font-size: 0.76rem;">${maxScreens - activeScreens.length} emplacement(s) supplémentaire(s) disponible(s) simultanément.</div>`
              }
            </div>
          </div>

          <div style="display: flex; flex-direction: column; gap: 0.75rem;">
            <button class="btn btn-secondary btn-block" id="manageProfilesBtn">Changer / Gérer les profils</button>
            <button class="btn btn-primary btn-block" id="changePlanBtn">Changer d'offre</button>
            <button class="btn btn-ghost btn-block" id="logoutBtn">Se déconnecter</button>
          </div>
        </div>
      </div>
    `);

    document.getElementById('manageProfilesBtn').addEventListener('click', () => {
      openProfilesModal(null);
    });

    document.getElementById('changePlanBtn').addEventListener('click', () => {
      state.pendingWatchItem = null;
      openPlansModal();
    });

    document.getElementById('logoutBtn').addEventListener('click', () => {
      saveUser(null);
      closeModal();
    });
  }

  /* ========================================================================
     Lecteur Vidéo Simulé (Même univers graphique)
     ======================================================================== */

  function parseDurationMinutes(durationStr) {
    const str = String(durationStr || '');
    const hm = str.match(/(\d+)\s*h\s*(\d+)?/i);
    if (hm) return parseInt(hm[1], 10) * 60 + parseInt(hm[2] || '0', 10);
    const seasons = str.match(/(\d+)\s*Épisodes?/i);
    if (seasons) return Math.min(180, Math.max(50, parseInt(seasons[1], 10) * 12));
    return 90;
  }

  function computeAdSlotsForDuration(minutes) {
    // Plus le programme est long, plus il y a de coupures pub (min. 5 comme sur YouTube)
    const count = Math.max(5, Math.min(9, Math.round(minutes / 18)));
    const slots = [];
    for (let i = 0; i < count; i++) {
      const pct = Math.round(5 + (i * 84) / Math.max(1, count - 1));
      slots.push(pct);
    }
    return slots;
  }

  function isSmartTvDevice() {
    return /smart-tv|smarttv|tizen|webos|web0s|netcast|googletv|android tv|tcl|bravia|viera|hisense|philips|vidaa|aft|browsehere|tv bro|odin|silk|puffin/i.test(navigator.userAgent || '');
  }

  function detectDeviceHdrProfile(item, isPremium = false) {
    if (!isPremium) {
      return { supported: false, label: 'SDR (Offre Gratuite)', detail: 'HDR réservé à l’Offre Premium' };
    }
    const videoRequestsHdr = /hdr|dolby vision|hdr10|hlg|imax/i.test(item?.quality || '');
    if (!videoRequestsHdr) {
      return { supported: false, label: 'SDR (source standard)', detail: 'Cette vidéo ne possède pas de piste HDR' };
    }
    const hasHighRange = Boolean(window.matchMedia && window.matchMedia('(dynamic-range: high)').matches);
    const hasRec2020 = Boolean(window.matchMedia && window.matchMedia('(color-gamut: rec2020)').matches);
    const hasP3 = Boolean(window.matchMedia && window.matchMedia('(color-gamut: p3)').matches);
    const isTvScreen = window.innerWidth >= 1280;

    if (hasHighRange && hasRec2020) {
      return { supported: true, label: 'Dolby Vision / HDR10+', detail: 'Appareil + vidéo compatibles' };
    }
    if (hasHighRange && hasP3) {
      return { supported: true, label: 'HDR10 / HLG', detail: 'Appareil + vidéo compatibles' };
    }
    if (hasHighRange || isTvScreen) {
      return { supported: true, label: 'HDR10', detail: 'Appareil + vidéo compatibles' };
    }
    return { supported: false, label: 'SDR (écran non-HDR)', detail: 'Écran standard détecté' };
  }

  function detectUpscale4K(item, isFree) {
    const is1080pSource = /1080p|\bhd\b/i.test(item.quality || '') && !/4k/i.test(item.quality || '');
    if (!is1080pSource) return { needed: false, active: false, label: '' };
    if (isFree) return { needed: true, active: false, label: '1080p (Standard)' };
    return { needed: true, active: true, label: '1080p → 4K UHD (Upscaling)' };
  }

  function applyAudioProfile(mediaEl, isFree) {
    if (!mediaEl || isFree) return null;
    // Sur mobile/tactile ou flux cross-origin, AudioContext peut bloquer ou couper le son HTML5
    if (window.matchMedia && window.matchMedia('(pointer: coarse)').matches) return null;
    try {
      const src = mediaEl.currentSrc || mediaEl.src || '';
      if (src && !src.startsWith(window.location.origin) && !src.startsWith('blob:')) return null;
    } catch {
      return null;
    }
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return null;
      const ctx = new AudioCtx();
      const source = ctx.createMediaElementSource(mediaEl);

      // Netteté cinéma Premium : filtre passe-haut + clarté voix (3.2 kHz) + brillance (10 kHz) + compresseur doux
      const highPass = ctx.createBiquadFilter();
      highPass.type = 'highpass';
      highPass.frequency.value = 40;

      const voiceClarity = ctx.createBiquadFilter();
      voiceClarity.type = 'peaking';
      voiceClarity.frequency.value = 3200;
      voiceClarity.Q.value = 1.2;
      voiceClarity.gain.value = 3;

      const airShelf = ctx.createBiquadFilter();
      airShelf.type = 'highshelf';
      airShelf.frequency.value = 10000;
      airShelf.gain.value = 2.5;

      const compressor = ctx.createDynamicsCompressor();
      compressor.threshold.value = -18;
      compressor.ratio.value = 2.5;

      source.connect(highPass);
      highPass.connect(voiceClarity);
      voiceClarity.connect(airShelf);
      airShelf.connect(compressor);
      compressor.connect(ctx.destination);

      return ctx;
    } catch {
      return null;
    }
  }

  function parseHovodUrl(rawUrl) {
    const clean = String(rawUrl || '').trim();
    if (!clean) return null;
    const cfgOrigin = String(window.NOCTURNE_HOVOD_CONFIG?.instanceUrl || '').replace(/\/+$/, '');

    // Format officiel Hovod : {APP_URL}/embed/{playbackId} ou {APP_URL}/watch/{playbackId}
    const hovodMatch = clean.match(/^(https?:\/\/[^/]+)\/(embed|watch)\/([a-zA-Z0-9_-]{8,32})(?:[?#].*)?$/i);
    if (hovodMatch) {
      const origin = hovodMatch[1];
      const playbackId = hovodMatch[3];
      return {
        isHovod: true,
        isHls: false,
        origin,
        playbackId,
        embedUrl: `${origin}/embed/${playbackId}`,
        apiPlaybackUrl: `${origin}/v1/playback/${playbackId}`
      };
    }

    // Bare playbackId si instanceUrl configurée dans NOCTURNE_HOVOD_CONFIG
    if (cfgOrigin && /^[a-zA-Z0-9_-]{12,32}$/.test(clean)) {
      return {
        isHovod: true,
        isHls: false,
        origin: cfgOrigin,
        playbackId: clean,
        embedUrl: `${cfgOrigin}/embed/${clean}`,
        apiPlaybackUrl: `${cfgOrigin}/v1/playback/${clean}`
      };
    }

    // Flux adaptatif HLS (.m3u8) généré par Hovod ou tout serveur VOD
    if (/\.m3u8(\?.*)?$/i.test(clean)) {
      return {
        isHovod: false,
        isHls: true,
        url: clean
      };
    }

    return null;
  }

  function normalizePlayableUrl(rawUrl) {
    const clean = String(rawUrl || '').trim();
    if (!clean) return '';

    // Conversion automatique des liens Vimeo en lecteur épuré aux couleurs Cinevo (sans logo Vimeo, J'aime, Regarder plus tard ni IA)
    const cleanVimeoParams = (urlStr) => {
      try {
        const u = new URL(urlStr);
        u.searchParams.set('autoplay', '1');
        u.searchParams.set('playsinline', '1');
        u.searchParams.set('color', 'e01b24');
        u.searchParams.set('title', '0');
        u.searchParams.set('byline', '0');
        u.searchParams.set('portrait', '0');
        u.searchParams.set('vimeo_logo', '0');
        u.searchParams.set('badge', '0');
        u.searchParams.set('dnt', '1');
        u.searchParams.set('like', '0');
        u.searchParams.set('watchlater', '0');
        u.searchParams.set('share', '0');
        u.searchParams.set('transcript', '0');
        u.searchParams.set('api', '1');
        if (!hasPremiumFeatures()) {
          u.searchParams.set('max_quality', '1080p');
        } else {
          u.searchParams.delete('max_quality');
        }
        return u.toString();
      } catch {
        return urlStr;
      }
    };
    const vimeoPlayerMatch = clean.match(/^https?:\/\/player\.vimeo\.com\/video\/(\d+)/i);
    if (vimeoPlayerMatch) {
      return cleanVimeoParams(clean);
    }
    const vimeoMatch = clean.match(/^https?:\/\/(?:www\.)?vimeo\.com\/(?:.*\/)?(\d+)(?:\/([a-zA-Z0-9]+))?(?:[?#].*)?$/i);
    if (vimeoMatch) {
      const id = vimeoMatch[1];
      const hash = vimeoMatch[2];
      return cleanVimeoParams(`https://player.vimeo.com/video/${id}${hash ? `?h=${encodeURIComponent(hash)}` : ''}`);
    }

    const parsed = parseHovodUrl(clean);
    if (parsed?.isHovod && parsed.embedUrl) return parsed.embedUrl;
    return clean;
  }

  function isEmbedPlayerUrl(url) {
    return /youtube\.com\/embed\//i.test(url) || /player\.vimeo\.com\/video\//i.test(url) || Boolean(parseHovodUrl(url)?.isHovod);
  }

  async function checkHovodAvailability(rawUrl) {
    const unpacked = rawUrl && String(rawUrl).trim().startsWith('{')
      ? resolveStreamForPlan(rawUrl, 'ultra')
      : rawUrl;
    const clean = String(unpacked || '').trim();
    if (!clean) return { ok: false, status: 'Veuillez renseigner une URL vidéo.' };
    const parsed = parseHovodUrl(clean);
    if (!parsed) {
      if (isEmbedPlayerUrl(clean) || /vimeo\.com|\.m3u8|\.mp4/i.test(clean)) {
        try {
          await fetch(clean, { mode: 'no-cors' });
          return { ok: true, status: 'Flux vidéo / HLS joignable ✓' };
        } catch {
          return { ok: true, status: 'Lien vidéo valide ✓' };
        }
      }
      return { ok: false, status: 'URL vidéo non reconnue.' };
    }
    if (parsed?.isHovod && parsed.apiPlaybackUrl) {
      try {
        const res = await fetch(parsed.apiPlaybackUrl);
        if (res.ok) {
          const data = await res.json().catch(() => ({}));
          const hls = data?.manifestUrl || data?.hlsUrl || data?.playbackUrl || '';
          return {
            ok: true,
            status: hls ? 'Disponible via API Hovod (HLS adaptatif prêt) ✓' : 'Disponible via API Hovod ✓',
            hlsUrl: hls
          };
        }
        return { ok: false, status: `Hovod API a répondu ${res.status} (vérifiez l'ID ou les droits).` };
      } catch {
        // Fallback no-cors si le serveur Hovod n'autorise pas CORS sur /v1/playback
        try {
          await fetch(parsed.embedUrl, { mode: 'no-cors' });
          return { ok: true, status: 'Lecteur Hovod joignable (/embed prêt) ✓' };
        } catch {
          return { ok: false, status: 'Instance Hovod inaccessible depuis ce navigateur.' };
        }
      }
    }

    try {
      const res = await fetch(clean, { method: 'HEAD' });
      return res.ok
        ? { ok: true, status: 'Flux vidéo disponible ✓' }
        : { ok: false, status: `Erreur HTTP ${res.status} — flux introuvable.` };
    } catch {
      try {
        await fetch(clean, { mode: 'no-cors' });
        return { ok: true, status: 'URL joignable (lecteur prêt) ✓' };
      } catch {
        return { ok: false, status: 'URL invalide ou serveur inaccessible.' };
      }
    }
  }

  function parseTierStreams(raw) {
    const str = String(raw || '').trim();
    if (str.startsWith('{')) {
      try {
        const obj = JSON.parse(str);
        return {
          '720p': String(obj['720p'] || '').trim(),
          '1080p': String(obj['1080p'] || '').trim(),
          '4k': String(obj['4k'] || '').trim()
        };
      } catch {
        // Fallback plain string
      }
    }
    return { '720p': str, '1080p': str, '4k': str };
  }

  function resolveStreamForPlan(raw, plan = 'free') {
    const str = String(raw || '').trim();
    if (str.startsWith('{')) {
      const map = parseTierStreams(str);
      if (plan === 'ultra') return map['4k'] || '';
      if (plan === 'premium') return map['1080p'] || '';
      return map['720p'] || '';
    }
    return str;
  }

  function collectInitialSources(item, episodeObj = null) {
    const list = [];
    const seen = new Set();
    const activePlan = state.user?.plan || 'free';
    const pushSource = (id, label, lang, url) => {
      const clean = normalizePlayableUrl(url);
      if (!clean || seen.has(clean)) return;
      seen.add(clean);
      list.push({ id, label, lang, url: clean });
    };

    if (episodeObj) {
      pushSource('ep-vf', `${episodeObj.num} (VF)`, 'VF', resolveStreamForPlan(episodeObj.streamUrl, activePlan));
      pushSource('ep-vo', `${episodeObj.num} (VO)`, 'VO', resolveStreamForPlan(episodeObj.streamUrlVo, activePlan));
    }
    if (Array.isArray(item.sources)) {
      item.sources.forEach((s, i) => {
        pushSource(s.id || `src-${i}`, s.label || `Source ${i + 1}`, s.lang || 'VF', resolveStreamForPlan(s.url, activePlan));
      });
    }
    pushSource('main-vf', 'Source 1 (VF)', 'VF', resolveStreamForPlan(item.streamUrl, activePlan));
    pushSource('main-vo', 'Source 2 (VO)', 'VO', resolveStreamForPlan(item.streamUrlVo, activePlan));
    pushSource('backup', 'Source Secours', 'VF', resolveStreamForPlan(item.streamBackup, activePlan));

    const demoUrl = window.NOCTURNE_AD_CONFIG?.demoStreamUrl;
    if (!list.length && demoUrl) {
      pushSource('demo', 'Flux Démo', 'VF', demoUrl);
    }
    return list;
  }

  async function refreshSupabasePlaybackToken(forceRefresh = false) {
    const user = state.user;
    if (!user?.accessToken && !user?.refreshToken) return null;
    const now = Math.floor(Date.now() / 1000);
    const expiresAt = Number(user.tokenExpiresAt || 0);
    if (!forceRefresh && user.accessToken && (!expiresAt || expiresAt > now + 90)) {
      return user.accessToken;
    }
    if (!user.refreshToken) return user.accessToken || null;

    const refreshed = await supabaseAuth('token?grant_type=refresh_token', {
      refresh_token: user.refreshToken
    });
    if (!refreshed?.ok || !refreshed.data?.access_token) return null;

    const nextUser = {
      ...user,
      accessToken: refreshed.data.access_token,
      refreshToken: refreshed.data.refresh_token || user.refreshToken,
      tokenExpiresAt: Number(refreshed.data.expires_at || (now + Number(refreshed.data.expires_in || 3600)))
    };
    saveUser(nextUser);
    return nextUser.accessToken;
  }

  async function resolvePrivateCatalogSource(item) {
    const sb = getSupabaseConfig();
    if (!sb || !item?.id) return { source: null, error: '' };

    let token = await refreshSupabasePlaybackToken(false);
    if (!token) {
      return { source: null, error: 'Votre session de lecture est absente ou expirée. Déconnectez-vous puis reconnectez-vous pour autoriser la lecture.' };
    }

    const request = (accessToken) => fetch(`${sb.url}/functions/v1/cinevo-stream`, {
      method: 'POST',
      headers: {
        apikey: sb.key,
        Authorization: `Bearer ${accessToken}`,
        'Content-Type': 'application/json'
      },
      body: JSON.stringify({
        media_id: String(item.id),
        quality: state.user?.plan === 'ultra' ? '4k' : state.user?.plan === 'premium' ? '1080p' : '720p'
      })
    });

    try {
      let response = await request(token);
      if (response.status === 401 && state.user?.refreshToken) {
        token = await refreshSupabasePlaybackToken(true);
        if (token) response = await request(token);
      }
      const payload = await response.json().catch(() => ({}));
      if (!response.ok) {
        return {
          source: null,
          error: payload.error || (response.status === 401
            ? 'Votre session a expiré. Reconnectez-vous à Cinevo.'
            : response.status === 403
              ? 'Votre compte Cinevo ne possède pas encore les autorisations de lecture.'
              : response.status === 404
                ? 'Aucun flux vidéo actif n’est disponible pour ce titre.'
                : 'Le serveur de lecture n’a pas pu fournir ce flux.')
        };
      }

      const url = normalizePlayableUrl(payload.selected_url);
      if (!url) return { source: null, error: 'Le serveur a répondu sans adresse vidéo exploitable.' };
      const quality = String(payload.selected_quality || 'AUTO').toUpperCase();
      return {
        source: {
          id: 'cinevo-private',
          label: `Flux Cinevo • ${quality}`,
          lang: 'VF',
          url
        },
        error: ''
      };
    } catch {
      return { source: null, error: 'Impossible de joindre le serveur de lecture. Vérifiez votre connexion puis réessayez.' };
    }
  }

  async function resolveAvailableSources(item, episodeObj = null) {
    const baseSources = collectInitialSources(item, episodeObj);
    const privateResult = await resolvePrivateCatalogSource(item);
    if (privateResult.source) {
      return { sources: [privateResult.source, ...baseSources], error: '' };
    }

    const hasCustomStream = baseSources.some((s) => s.id !== 'demo');
    const hasTierMap = String(item.streamUrl || '').trim().startsWith('{');
    if (hasCustomStream || hasTierMap) {
      return { sources: baseSources, error: '' };
    }

    // Les bandes-annonces TMDB ne doivent jamais remplacer un film ou un épisode complet.
    if (!item.isTrailer) {
      return { sources: baseSources.filter((s) => s.id !== 'demo'), error: privateResult.error || 'Aucun flux vidéo disponible pour ce contenu.' };
    }

    const tmdbKey = window.NOCTURNE_TMDB_CONFIG?.apiKey;
    if (!tmdbKey) return { sources: baseSources, error: privateResult.error };

    try {
      const mediaType = item.type === 'serie' ? 'tv' : 'movie';
      const searchRes = await fetch(
        `https://api.themoviedb.org/3/search/${mediaType}?api_key=${encodeURIComponent(tmdbKey)}&language=fr-FR&query=${encodeURIComponent(item.title)}`
      );
      const searchData = await searchRes.json();
      const topHit = (searchData.results || [])[0];
      if (!topHit?.id) return { sources: baseSources, error: privateResult.error };

      const [frRes, enRes] = await Promise.all([
        fetch(`https://api.themoviedb.org/3/${mediaType}/${topHit.id}/videos?api_key=${encodeURIComponent(tmdbKey)}&language=fr-FR`),
        fetch(`https://api.themoviedb.org/3/${mediaType}/${topHit.id}/videos?api_key=${encodeURIComponent(tmdbKey)}&language=en-US`)
      ]);
      const [frData, enData] = await Promise.all([frRes.json(), enRes.json()]);
      const ytFr = (frData.results || []).find((v) => v.site === 'YouTube');
      const ytEn = (enData.results || []).find((v) => v.site === 'YouTube');
      const discovered = [];
      if (ytFr?.key) discovered.push({ id: 'tmdb-vf', label: 'Bande-annonce officielle (VF)', lang: 'VF', url: `https://www.youtube.com/embed/${ytFr.key}?autoplay=1&rel=0` });
      if (ytEn?.key && ytEn.key !== ytFr?.key) discovered.push({ id: 'tmdb-vo', label: 'Bande-annonce officielle (VO)', lang: 'VO', url: `https://www.youtube.com/embed/${ytEn.key}?autoplay=1&rel=0` });
      return { sources: [...discovered, ...baseSources], error: privateResult.error };
    } catch {
      return { sources: baseSources, error: privateResult.error };
    }
  }

  function openPlayerModal(item, episodeObj = state.pendingWatchEpisode || null) {
    state.isPlaying = true;
    const isFree = state.user?.plan === 'free';
    const perksUnlocked = hasPremiumFeatures();
    const adsActive = isFree && Boolean(window.NOCTURNE_AD_CONFIG?.adsEnabled);
    const durationMin = parseDurationMinutes(item.duration);
    const adSlots = adsActive ? computeAdSlotsForDuration(durationMin) : [];
    const totalAds = adSlots.length;
    let currentAdIndex = adsActive ? 1 : 0;
    const hdrProfile = detectDeviceHdrProfile(item, perksUnlocked);
    let hdrEnabled = perksUnlocked && hdrProfile.supported;
    const upscale4K = detectUpscale4K(item, !perksUnlocked);

    const everydayAdsPool = [
      {
        brand: 'Café Lumière',
        category: 'Quotidien • Boisson',
        headline: 'Le réveil doux, grain par grain.',
        videoUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4'
      },
      {
        brand: 'Fibre Éclair',
        category: 'Télécoms • Internet',
        headline: 'La fibre ultra-rapide sans coupure.',
        videoUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4'
      },
      {
        brand: 'VeloCity',
        category: 'Mobilité • Ville',
        headline: 'Traversez la ville en silence.',
        videoUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4'
      },
      {
        brand: 'Panier Frais',
        category: 'Courses • Livraison',
        headline: 'Vos courses livrées en 25 minutes.',
        videoUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerJoy.mp4'
      },
      {
        brand: 'AutoLibre',
        category: 'Automobile • Électrique',
        headline: '0 % d’émission, 100 % de confort.',
        videoUrl: 'https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4'
      }
    ];

    const sessionAds = Array.from({ length: totalAds }, (_, idx) => {
      const shuffled = [...everydayAdsPool].sort(() => Math.random() - 0.5);
      return shuffled[idx % shuffled.length];
    });
    const firstAd = sessionAds[0];
    const skipDelay = window.NOCTURNE_AD_CONFIG?.skipDelaySeconds || 5;
    let countdown = skipDelay;
    let countdownTimer = null;

    const maxScreens = getMaxScreens();
    const activeScreens = getActiveScreens();
    let currentLang = state.user?.settings?.audioLang === 'Version Originale' ? 'VO' : 'VF';
    const isUltra = (state.user?.plan || 'free') === 'ultra';
    const isPremiumOnly = (state.user?.plan || 'free') === 'premium';
    const resolutionText = isUltra
      ? (item.quality || '4K UHD • Dolby Vision & Atmos')
      : isPremiumOnly
      ? '1080p Full HD'
      : '720p HD';
    const getAudioLabel = () => {
      const langTxt = currentLang === 'VO' ? 'Version Originale (VO)' : 'Français (VF)';
      if (!isUltra) return `Audio : ${langTxt} (Stéréo)`;
      return /dolby atmos/i.test(item.quality || '') ? `Audio : ${langTxt} (Dolby Atmos)` : `Audio : ${langTxt} (Haute Fidélité)`;
    };
    const audioLabel = getAudioLabel();

    const qualityLabel = isUltra
      ? `${resolutionText}${hdrEnabled ? ` • ${hdrProfile.label}` : ''}`
      : isPremiumOnly
      ? '1080p Full HD'
      : '720p HD';
    const adBanner = '';

    const adMarkersHtml = adsActive
      ? adSlots.map((pct, i) => `<span class="player-ad-marker" style="left:${pct}%" title="Publicité ${i + 1}/${totalAds}"></span>`).join('')
      : '';

    const initialSources = collectInitialSources(item, episodeObj);
    let availableSources = [...initialSources];
    const preferredLangSource = availableSources.find((s) => s.lang === currentLang) || availableSources[0];
    let activeSourceId = preferredLangSource?.id || '';
    const streamUrl = preferredLangSource?.url || window.NOCTURNE_AD_CONFIG?.demoStreamUrl || '';
    const isEmbedSource = isEmbedPlayerUrl(streamUrl);
    const isHlsSource = /\.m3u8(\?.*)?$/i.test(streamUrl);
    const displayTitle = episodeObj
      ? `${item.title} — ${episodeObj.num} : ${episodeObj.title}`
      : item.title;
    const isTouchDevice = Boolean(window.matchMedia && window.matchMedia('(pointer: coarse)').matches);
    const videoStageHtml = adsActive
      ? `<video class="player-video-ad" id="adVideoPlayer" src="${firstAd.videoUrl}" autoplay muted playsinline></video>`
      : isEmbedSource
      ? `<iframe class="player-video-ad" id="mainIframePlayer" src="${streamUrl}" title="${escapeHtml(displayTitle)}" allow="autoplay; encrypted-media; fullscreen; picture-in-picture; web-share" referrerpolicy="strict-origin-when-cross-origin" allowfullscreen style="border:0; z-index:1;"></iframe>`
      : streamUrl
      ? `<video class="player-video-ad" id="mainVideoPlayer" ${isHlsSource ? '' : `src="${streamUrl}"`} preload="auto" autoplay playsinline webkit-playsinline style="z-index:1;"></video>`
      : '';

    const centerStageHtml = adsActive
      ? `
        <div class="player-ad-hud" id="playerAdCard" style="justify-content: flex-end; gap: 0.75rem; padding-bottom: 0.5rem;">
          <div style="display:flex; align-items:flex-end; justify-content:space-between; gap:1rem; flex-wrap:wrap;">
            <div style="background: rgba(10,9,12,0.84); border:1px solid rgba(245,185,66,0.4); border-radius:6px; padding:0.65rem 0.9rem; max-width:360px; backdrop-filter:blur(8px);">
              <div style="font-family:var(--font-display); font-size:0.7rem; font-weight:700; letter-spacing:0.1em; color:#f5b942; text-transform:uppercase;" id="adCategoryText">
                Sponsorisé • <span id="adCounterText">Pub 1 / ${totalAds}</span> • ${escapeHtml(firstAd.category)}
              </div>
              <div style="font-family:var(--font-display); font-size:0.98rem; font-weight:700; margin-top:0.15rem;" id="adBrandText">
                ${escapeHtml(firstAd.brand)} — ${escapeHtml(firstAd.headline)}
              </div>
            </div>
            <div style="display:flex; align-items:center; gap:0.55rem;">
              <button class="player-ad-skip-pill" id="adMuteBtn" title="Activer / couper le son">🔇 Son</button>
              <button class="player-ad-skip-pill" id="nextAdBtn" disabled>Passer dans ${countdown} s</button>
              <button class="player-ad-skip-pill" id="skipToStreamBtn" style="display:none;">Lancer le programme ▶</button>
            </div>
          </div>
        </div>
      `
      : `
        <button class="player-center-btn" id="playerPlayToggle" aria-label="Lecture / Pause">
          <svg id="playerPlayIcon" width="28" height="28" viewBox="0 0 24 24" fill="currentColor">
            <rect x="6" y="4" width="4" height="16"></rect>
            <rect x="14" y="4" width="4" height="16"></rect>
          </svg>
        </button>
      `;

    const resolutionChoices = perksUnlocked
      ? [
          { value: 'auto', label: hdrEnabled ? `Auto (${hdrProfile.label})` : 'Auto (4K UHD)' },
          { value: '2160p', label: '4K UHD (2160p)' },
          { value: '1440p', label: '2K QHD (1440p)' },
          { value: '1080p', label: '1080p Full HD' },
          { value: '720p', label: '720p HD' },
          { value: '480p', label: '480p' }
        ]
      : [
          { value: 'auto', label: 'Auto (max 1080p)' },
          { value: '1080p', label: '1080p Full HD' },
          { value: '720p', label: '720p HD' },
          { value: '480p', label: '480p' }
        ];
    const resolutionOptionsHtml = resolutionChoices
      .map(
        (c, idx) =>
          `<button type="button" class="player-quality-opt ${idx === 0 ? 'active' : ''}" data-res-val="${c.value}">${escapeHtml(c.label)}</button>`
      )
      .join('');

    openModal(`
      <div class="modal-card player-modal">
        <button class="modal-close" data-close-modal aria-label="Fermer le lecteur" style="z-index:10;">✕</button>
        <div class="player-stage ${perksUnlocked ? 'player-mode-premium' : 'player-mode-free'} ${hdrEnabled ? 'hdr-active' : ''} ${upscale4K.active ? 'upscale-4k-active' : ''}" id="playerStage">
          <img src="${item.backdrop}" alt="${escapeHtml(item.title)}" />
          ${videoStageHtml}
          <div id="playerErrorBanner" hidden style="position:absolute; top:3.2rem; left:50%; transform:translateX(-50%); z-index:9; background:rgba(160,18,32,0.92); color:#fff; padding:0.5rem 0.95rem; border-radius:6px; font-size:0.82rem; border:1px solid rgba(255,255,255,0.2); max-width:90%; text-align:center;"></div>
          <div class="player-overlay-ui" style="z-index: 6;">
            <div style="display:flex; align-items:center; justify-content:space-between; padding-right: 3rem; flex-wrap:wrap; gap:0.5rem;">
              <div>
                <div style="font-family:var(--font-display); font-weight:700; font-size:1.15rem;">${escapeHtml(displayTitle)}</div>
                <div style="font-size:0.82rem; color:var(--text-secondary);">${escapeHtml(item.typeLabel)}</div>
              </div>
              ${adBanner}
            </div>

            ${centerStageHtml}

            <div>
              <div class="player-timeline" id="playerTimelineBar" title="Cliquer pour avancer ou reculer dans la lecture">
                <div class="player-timeline-tooltip" id="playerTimelineTooltip">00:00</div>
                <div class="player-timeline-fill" id="playerTimelineFill" style="width: ${(!item.isTrailer && getWatchHistoryEntry(item.id, episodeObj?.num || null)?.progressPct) || 0}%"></div>
                ${adMarkersHtml}
              </div>
              <div class="player-controls-row">
                <div class="player-controls-left">
                  <button type="button" class="player-bar-btn" id="playerBarPlayBtn" title="Lecture / Pause" aria-label="Lecture / Pause">❚❚</button>
                  <button type="button" class="player-bar-btn" id="playerSeekBackBtn" title="-10 secondes">-10s</button>
                  <button type="button" class="player-bar-btn" id="playerSeekFwdBtn" title="+10 secondes">+10s</button>
                  <div class="player-volume-control" aria-label="Contrôle du volume">
                    <button class="player-vol-btn" id="playerVolBtn" aria-label="Couper / rétablir le son" title="Son">
                      <svg id="playerVolIcon" width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                        <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"></polygon>
                        <path d="M15.54 8.46a5 5 0 0 1 0 7.07"></path>
                        <path d="M19.07 4.93a10 10 0 0 1 0 14.14"></path>
                      </svg>
                    </button>
                    <input type="range" class="player-vol-slider" id="playerVolSlider" min="0" max="100" value="${adsActive ? 0 : 80}" style="--vol: ${adsActive ? 0 : 80}%" aria-label="Volume" />
                    <span class="player-vol-pct" id="playerVolPct">${adsActive ? '0%' : '80%'}</span>
                  </div>
                  <span class="player-time-readout" id="playerTimeReadout">00:00 / --:--</span>
                  <span id="playerStatusText">${adsActive ? `Annonce ${firstAd.brand} (${currentAdIndex}/${totalAds})` : 'Lecture en cours'}</span>
                </div>
                <div style="display:flex; align-items:center; gap:0.5rem; flex-wrap:wrap; justify-content:flex-end;">
                  <div id="playerSourcesBar" hidden style="display:none;"></div>
                  <div id="playerHlsControls" style="display:flex; align-items:center; gap:0.35rem; flex-wrap:wrap;"></div>
                  <div class="player-quality-wrap" id="playerQualityWrap" hidden style="display:none;">
                    <button type="button" class="player-bar-btn" id="playerQualityBtn" aria-expanded="false" hidden></button>
                    <div class="player-quality-menu" id="playerQualityMenu" hidden></div>
                  </div>
                  <button type="button" class="btn btn-secondary btn-sm" id="playerLangSwitchBtn" hidden style="display:none;">${currentLang}</button>
                  ${isSmartTvDevice() ? `<button type="button" class="player-bar-btn" id="playerMiniBtn" title="Écran réduit / Agrandir" aria-label="Écran réduit">⊟</button>` : ''}
                  <button type="button" class="player-bar-btn" id="playerFullscreenBtn" title="Plein écran" aria-label="Plein écran">⛶</button>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    `);

    const toggleBtn = document.getElementById('playerPlayToggle');
    const barPlayBtn = document.getElementById('playerBarPlayBtn');
    const icon = document.getElementById('playerPlayIcon');
    const statusText = document.getElementById('playerStatusText');
    const mainVideo = document.getElementById('mainVideoPlayer');
    const playerStage = document.getElementById('playerStage');
    const timelineBar = document.getElementById('playerTimelineBar');
    const timelineFill = document.getElementById('playerTimelineFill');
    const timeReadout = document.getElementById('playerTimeReadout');
    const qualityBtn = document.getElementById('playerQualityBtn');
    const qualityMenu = document.getElementById('playerQualityMenu');
    const qualitySubEl = document.getElementById('playerQualitySubtitle');
    const fullscreenBtn = document.getElementById('playerFullscreenBtn');
    const savedWatch = !item.isTrailer ? getWatchHistoryEntry(item.id, episodeObj?.num || null) : null;

    let vimeoCurrentTime = 0;
    let vimeoDuration = 0;
    let isScrubbingTimeline = false;

    const vimeoCmd = (method, value) => {
      const iframe = document.getElementById('mainIframePlayer');
      if (!iframe || !iframe.contentWindow) return;
      const msg = value !== undefined ? { method, value } : { method };
      iframe.contentWindow.postMessage(JSON.stringify(msg), '*');
    };

    const onVimeoMessage = (e) => {
      if (!String(e.origin || '').includes('vimeo.com')) return;
      let data = e.data;
      if (typeof data === 'string') {
        try {
          data = JSON.parse(data);
        } catch {
          return;
        }
      }
      if (!data || typeof data !== 'object') return;
      if (data.event === 'ready') {
        vimeoCmd('addEventListener', 'playProgress');
        vimeoCmd('addEventListener', 'play');
        vimeoCmd('addEventListener', 'pause');
      } else if (data.event === 'playProgress' && data.data) {
        vimeoCurrentTime = Number(data.data.seconds) || 0;
        vimeoDuration = Number(data.data.duration) || vimeoDuration;
        if (!isScrubbingTimeline && vimeoDuration > 0) {
          if (timelineFill) timelineFill.style.width = `${Math.min(100, (vimeoCurrentTime / vimeoDuration) * 100)}%`;
          if (timeReadout) timeReadout.textContent = `${formatClock(vimeoCurrentTime)} / ${formatClock(vimeoDuration)}`;
        }
      } else if (data.event === 'play') {
        state.isPlaying = true;
        syncPlayPauseIcons(true);
      } else if (data.event === 'pause') {
        state.isPlaying = false;
        syncPlayPauseIcons(false);
      }
    };
    window.addEventListener('message', onVimeoMessage);

    const formatClock = (sec) => {
      if (!Number.isFinite(sec) || sec < 0) return '00:00';
      const s = Math.floor(sec);
      const h = Math.floor(s / 3600);
      const m = Math.floor((s % 3600) / 60);
      const r = s % 60;
      const pad = (n) => String(n).padStart(2, '0');
      return h > 0 ? `${h}:${pad(m)}:${pad(r)}` : `${pad(m)}:${pad(r)}`;
    };

    const syncPlayPauseIcons = (playing) => {
      if (barPlayBtn) barPlayBtn.textContent = playing ? '❚❚' : '▶';
      if (icon) {
        icon.innerHTML = playing
          ? '<rect x="6" y="4" width="4" height="16"></rect><rect x="14" y="4" width="4" height="16"></rect>'
          : '<path d="M8 5v14l11-7z"/>';
      }
      if (playerStage) {
        playerStage.classList.toggle('is-paused', !playing);
        if (!playing) playerStage.classList.remove('controls-idle');
      }
      if (statusText && !adsActive) statusText.textContent = playing ? 'Lecture en cours' : 'En pause';
    };

    if (!item.isTrailer) {
      saveWatchProgress(item, episodeObj, savedWatch?.currentTime || 0, savedWatch?.duration || 0);
    }

    function bindWatchHistory(videoEl) {
      if (!videoEl || videoEl.dataset.watchBound) return;
      videoEl.dataset.watchBound = '1';
      let lastSavedAt = 0;
      const updateTimerUI = () => {
        if (!isScrubbingTimeline && videoEl.duration > 0) {
          if (timelineFill) timelineFill.style.width = `${Math.min(100, (videoEl.currentTime / videoEl.duration) * 100)}%`;
          if (timeReadout) timeReadout.textContent = `${formatClock(videoEl.currentTime)} / ${formatClock(videoEl.duration)}`;
        }
      };
      videoEl.addEventListener('loadedmetadata', () => {
        if (!item.isTrailer && savedWatch?.currentTime > 3 && videoEl.duration > savedWatch.currentTime + 5) {
          videoEl.currentTime = savedWatch.currentTime;
        }
        updateTimerUI();
      });
      videoEl.addEventListener('timeupdate', () => {
        updateTimerUI();
        if (item.isTrailer) return;
        const now = Date.now();
        if (now - lastSavedAt > 4000) {
          lastSavedAt = now;
          saveWatchProgress(item, episodeObj, videoEl.currentTime, videoEl.duration);
        }
      });
      videoEl.addEventListener('pause', () => {
        syncPlayPauseIcons(false);
        if (!item.isTrailer) saveWatchProgress(item, episodeObj, videoEl.currentTime, videoEl.duration);
      });
      videoEl.addEventListener('play', () => syncPlayPauseIcons(true));
      videoEl.addEventListener('playing', () => {
        const bgImg = playerStage?.querySelector(':scope > img');
        if (bgImg) bgImg.style.display = 'none';
      });
    }

    if (mainVideo) {
      bindWatchHistory(mainVideo);
      mainVideo.addEventListener('click', (e) => {
        e.stopPropagation();
        handleTogglePlay();
      });
    }

    let idleControlsTimer = null;
    const wakePlayerControls = () => {
      if (!playerStage) return;
      playerStage.classList.remove('controls-idle');
      if (idleControlsTimer) clearTimeout(idleControlsTimer);
      if (state.isPlaying && !adsActive) {
        idleControlsTimer = setTimeout(() => {
          if (state.isPlaying && !adsActive) playerStage.classList.add('controls-idle');
        }, 3500);
      }
    };
    playerStage?.addEventListener('mousemove', wakePlayerControls, { passive: true });
    playerStage?.addEventListener('touchstart', wakePlayerControls, { passive: true });
    playerStage?.addEventListener('keydown', wakePlayerControls);
    wakePlayerControls();

    const handleTogglePlay = () => {
      const vid = document.getElementById('mainVideoPlayer');
      const iframe = document.getElementById('mainIframePlayer');
      state.isPlaying = !state.isPlaying;
      if (vid) {
        if (state.isPlaying) vid.play().catch(() => {});
        else vid.pause();
      } else if (iframe) {
        vimeoCmd(state.isPlaying ? 'play' : 'pause');
      }
      syncPlayPauseIcons(state.isPlaying);
    };

    if (toggleBtn) toggleBtn.addEventListener('click', handleTogglePlay);
    if (barPlayBtn) barPlayBtn.addEventListener('click', handleTogglePlay);

    document.getElementById('playerSeekBackBtn')?.addEventListener('click', () => {
      const vid = document.getElementById('mainVideoPlayer');
      const iframe = document.getElementById('mainIframePlayer');
      if (vid) {
        vid.currentTime = Math.max(0, vid.currentTime - 10);
      } else if (iframe) {
        vimeoCurrentTime = Math.max(0, vimeoCurrentTime - 10);
        vimeoCmd('setCurrentTime', vimeoCurrentTime);
      }
    });

    document.getElementById('playerSeekFwdBtn')?.addEventListener('click', () => {
      const vid = document.getElementById('mainVideoPlayer');
      const iframe = document.getElementById('mainIframePlayer');
      if (vid && vid.duration > 0) {
        vid.currentTime = Math.min(vid.duration, vid.currentTime + 10);
      } else if (iframe) {
        const target = vimeoDuration > 0 ? Math.min(vimeoDuration, vimeoCurrentTime + 10) : vimeoCurrentTime + 10;
        vimeoCurrentTime = target;
        vimeoCmd('setCurrentTime', target);
      }
    });

    if (timelineBar) {
      const scrubToClientX = (clientX, commitSeek = true) => {
        const rect = timelineBar.getBoundingClientRect();
        if (!rect.width) return;
        const pct = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
        if (timelineFill) timelineFill.style.width = `${(pct * 100).toFixed(2)}%`;
        const vid = document.getElementById('mainVideoPlayer');
        const iframe = document.getElementById('mainIframePlayer');
        const totalDur = vid?.duration || vimeoDuration || 0;
        if (totalDur > 0 && timeReadout) {
          timeReadout.textContent = `${formatClock(pct * totalDur)} / ${formatClock(totalDur)}`;
        }
        if (commitSeek) {
          if (vid && vid.duration > 0) {
            vid.currentTime = pct * vid.duration;
          } else if (iframe && vimeoDuration > 0) {
            vimeoCurrentTime = pct * vimeoDuration;
            vimeoCmd('setCurrentTime', vimeoCurrentTime);
          }
        }
      };

      timelineBar.addEventListener('mousedown', (e) => {
        isScrubbingTimeline = true;
        timelineBar.classList.add('is-scrubbing');
        scrubToClientX(e.clientX, false);
      });
      const onWinMove = (e) => {
        if (!isScrubbingTimeline) return;
        scrubToClientX(e.clientX, false);
      };
      const onWinUp = (e) => {
        if (!isScrubbingTimeline) return;
        isScrubbingTimeline = false;
        timelineBar.classList.remove('is-scrubbing');
        scrubToClientX(e.clientX, true);
      };
      window.addEventListener('mousemove', onWinMove);
      window.addEventListener('mouseup', onWinUp);

      const timelineTooltip = document.getElementById('playerTimelineTooltip');
      const updateHoverTooltip = (clientX) => {
        if (!timelineTooltip) return;
        const rect = timelineBar.getBoundingClientRect();
        if (!rect.width) return;
        const pct = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
        const vid = document.getElementById('mainVideoPlayer');
        const totalDur = vid?.duration || vimeoDuration || 0;
        if (totalDur > 0) {
          timelineTooltip.textContent = formatClock(pct * totalDur);
          timelineTooltip.style.left = `${(pct * 100).toFixed(2)}%`;
          timelineTooltip.style.opacity = '1';
        }
      };
      timelineBar.addEventListener('mousemove', (e) => updateHoverTooltip(e.clientX));
      timelineBar.addEventListener('mouseleave', () => {
        if (timelineTooltip && !isScrubbingTimeline) timelineTooltip.style.opacity = '0';
      });
      timelineBar.addEventListener('touchstart', (e) => {
        isScrubbingTimeline = true;
        timelineBar.classList.add('is-scrubbing');
        if (e.touches[0]) {
          scrubToClientX(e.touches[0].clientX, false);
          updateHoverTooltip(e.touches[0].clientX);
        }
      }, { passive: true });
      timelineBar.addEventListener('touchmove', (e) => {
        if (!isScrubbingTimeline || !e.touches[0]) return;
        scrubToClientX(e.touches[0].clientX, false);
        updateHoverTooltip(e.touches[0].clientX);
      }, { passive: true });
      timelineBar.addEventListener('touchend', (e) => {
        if (!isScrubbingTimeline) return;
        isScrubbingTimeline = false;
        timelineBar.classList.remove('is-scrubbing');
        if (timelineTooltip) timelineTooltip.style.opacity = '0';
        const t = e.changedTouches[0];
        if (t) scrubToClientX(t.clientX, true);
      });

      modalRoot.querySelector('[data-close-modal]')?.addEventListener('click', () => {
        window.removeEventListener('message', onVimeoMessage);
        window.removeEventListener('mousemove', onWinMove);
        window.removeEventListener('mouseup', onWinUp);
      });
    }

    if (qualityBtn && qualityMenu) {
      qualityBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        const isHidden = qualityMenu.hidden;
        qualityMenu.hidden = !isHidden;
        qualityBtn.setAttribute('aria-expanded', String(isHidden));
      });
      qualityMenu.querySelectorAll('[data-res-val]').forEach((optBtn) => {
        optBtn.addEventListener('click', (e) => {
          e.stopPropagation();
          const chosen = optBtn.getAttribute('data-res-val');
          qualityMenu.querySelectorAll('[data-res-val]').forEach((b) => b.classList.remove('active'));
          optBtn.classList.add('active');
          qualityBtn.textContent = `Qualité : ${optBtn.textContent.trim()} ▾`;
          qualityMenu.hidden = true;
          qualityBtn.setAttribute('aria-expanded', 'false');
          if (window._cinevoHls && Array.isArray(window._cinevoHls.levels)) {
            if (chosen === 'auto') {
              window._cinevoHls.currentLevel = -1;
            } else {
              const targetH = parseInt(chosen, 10);
              const idx = window._cinevoHls.levels.findIndex((l) => l.height === targetH);
              if (idx >= 0) window._cinevoHls.currentLevel = idx;
            }
          }
          if (qualitySubEl) {
            qualitySubEl.textContent = chosen === 'auto' ? qualityLabel : `${chosen}${perksUnlocked && hdrEnabled ? ` • ${hdrProfile.label}` : ''}`;
          }
        });
      });
      playerStage?.addEventListener('click', () => {
        if (!qualityMenu.hidden) {
          qualityMenu.hidden = true;
          qualityBtn.setAttribute('aria-expanded', 'false');
        }
      });
    }

    const miniBtn = document.getElementById('playerMiniBtn');
    if (miniBtn) {
      miniBtn.addEventListener('click', () => {
        const fsEl = document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement;
        if (fsEl) {
          (document.exitFullscreen || document.webkitExitFullscreen || document.mozCancelFullScreen)?.call(document)?.catch?.(() => {});
        }
        const modalCard = modalRoot.querySelector('.modal-card.player-modal');
        if (!modalCard) return;
        const isMini = modalCard.classList.toggle('is-mini');
        miniBtn.textContent = isMini ? '⊞' : '⊟';
        miniBtn.title = isMini ? 'Agrandir le lecteur' : 'Écran réduit';
      });
    }

    if (fullscreenBtn) {
      const toggleFs = () => {
        const stage = document.getElementById('playerStage');
        const vid = document.getElementById('mainVideoPlayer');
        if (!stage) return;
        const fsEl = document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement;
        if (fsEl) {
          (document.exitFullscreen || document.webkitExitFullscreen || document.mozCancelFullScreen)?.call(document)?.catch?.(() => {});
          return;
        }
        const reqFs = stage.requestFullscreen || stage.webkitRequestFullscreen || stage.mozRequestFullScreen || stage.msRequestFullscreen;
        if (reqFs) {
          Promise.resolve(reqFs.call(stage)).catch(() => {
            if (vid && typeof vid.webkitEnterFullscreen === 'function') vid.webkitEnterFullscreen();
          });
        } else if (vid && typeof vid.webkitEnterFullscreen === 'function') {
          vid.webkitEnterFullscreen();
        }
      };
      fullscreenBtn.addEventListener('click', toggleFs);

      const onFsChange = () => {
        const isFsNow = Boolean(document.fullscreenElement || document.webkitFullscreenElement);
        const stage = document.getElementById('playerStage');
        if (stage && perksUnlocked) {
          const updatedHdr = detectDeviceHdrProfile(item, perksUnlocked);
          hdrEnabled = updatedHdr.supported && (isFsNow || !isSmartTvDevice());
          stage.classList.toggle('hdr-active', hdrEnabled);
          if (qualitySubEl) {
            qualitySubEl.textContent = `${resolutionText}${hdrEnabled ? ` • ${updatedHdr.label}` : ''}`;
          }
        }
      };
      document.addEventListener('fullscreenchange', onFsChange);
      document.addEventListener('webkitfullscreenchange', onFsChange);
      modalRoot.querySelector('[data-close-modal]')?.addEventListener('click', () => {
        document.removeEventListener('fullscreenchange', onFsChange);
        document.removeEventListener('webkitfullscreenchange', onFsChange);
      });

      // Sur Smart TV uniquement : passage automatique en plein écran à l'ouverture pour activer le HDR TV
      if (isSmartTvDevice() && !adsActive) {
        setTimeout(() => {
          if (!document.fullscreenElement && !document.webkitFullscreenElement) toggleFs();
        }, 120);
      }
    }

    modalRoot.querySelector('[data-close-modal]')?.addEventListener('click', () => {
      const activeVid = document.getElementById('mainVideoPlayer');
      if (activeVid && !item.isTrailer) {
        saveWatchProgress(item, episodeObj, activeVid.currentTime || 0, activeVid.duration || 0);
      }
      if (state.route === 'accueil') {
        setTimeout(() => render(), 50);
      }
    });

    const adVideo = document.getElementById('adVideoPlayer');
    const activeMediaEl = adVideo || mainVideo;
    if (mainVideo && perksUnlocked) {
      applyAudioProfile(mainVideo, false);
    }

    const volBtn = document.getElementById('playerVolBtn');
    const volSlider = document.getElementById('playerVolSlider');
    const volPct = document.getElementById('playerVolPct');
    const volIcon = document.getElementById('playerVolIcon');
    let lastNonZeroVol = 80;

    function updateVolumeUI(val) {
      const pct = Math.max(0, Math.min(100, Number(val)));
      if (pct > 0) lastNonZeroVol = pct;
      if (volSlider) {
        volSlider.value = pct;
        volSlider.style.setProperty('--vol', `${pct}%`);
      }
      if (volPct) volPct.textContent = `${pct}%`;
      const media = document.getElementById('adVideoPlayer') || document.getElementById('mainVideoPlayer');
      if (media) {
        media.muted = pct === 0;
        media.volume = pct / 100;
      } else {
        vimeoCmd('setVolume', pct / 100);
      }
      if (volIcon) {
        volIcon.innerHTML =
          pct === 0
            ? '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"></polygon><line x1="23" y1="9" x2="17" y2="15"></line><line x1="17" y1="9" x2="23" y2="15"></line>'
            : pct < 50
            ? '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"></polygon><path d="M15.54 8.46a5 5 0 0 1 0 7.07"></path>'
            : '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"></polygon><path d="M15.54 8.46a5 5 0 0 1 0 7.07"></path><path d="M19.07 4.93a10 10 0 0 1 0 14.14"></path>';
      }
    }

    const langSwitchBtn = document.getElementById('playerLangSwitchBtn');
    const audioQualityText = document.getElementById('playerAudioQualityText');
    const sourcesBar = document.getElementById('playerSourcesBar');
    const hlsControlsEl = document.getElementById('playerHlsControls');
    const playerErrorBanner = document.getElementById('playerErrorBanner');

    function showPlayerError(msg) {
      if (!playerErrorBanner) return;
      if (!msg) {
        playerErrorBanner.hidden = true;
        playerErrorBanner.textContent = '';
      } else {
        playerErrorBanner.textContent = msg;
        playerErrorBanner.hidden = false;
      }
    }

    function destroyHlsInstance() {
      if (window._cinevoHls) {
        try {
          window._cinevoHls.destroy();
        } catch {
          // Ignore
        }
        window._cinevoHls = null;
      }
      if (hlsControlsEl) hlsControlsEl.innerHTML = '';
    }

    function attachHlsToVideo(videoEl, hlsUrl) {
      destroyHlsInstance();
      if (!videoEl || !hlsUrl) return;
      if (window.Hls && window.Hls.isSupported()) {
        const onTv = isSmartTvDevice();
        const hls = new window.Hls({
          capLevelToPlayerSize: onTv,
          maxBufferLength: onTv ? 12 : 30,
          maxMaxBufferLength: onTv ? 20 : 60,
          maxBufferSize: onTv ? 30 * 1000 * 1000 : 60 * 1000 * 1000
        });
        window._cinevoHls = hls;
        hls.loadSource(hlsUrl);
        hls.attachMedia(videoEl);

        const renderHlsSelectors = () => {
          if (!hlsControlsEl) return;
          const parts = [];
          if (hls.audioTracks && hls.audioTracks.length > 1) {
            const aOpts = hls.audioTracks
              .map((t, idx) => `<option value="${idx}" ${hls.audioTrack === idx ? 'selected' : ''}>Audio : ${escapeHtml(t.name || t.lang || `Piste ${idx + 1}`)}</option>`)
              .join('');
            parts.push(`<select id="hlsAudioSel" class="form-input" style="padding:0.18rem 0.45rem; font-size:0.72rem; height:auto; width:auto;">${aOpts}</select>`);
          }
          if (hls.subtitleTracks && hls.subtitleTracks.length > 0) {
            const sOpts = [
              `<option value="-1">Sous-titres : Désactivés</option>`,
              ...hls.subtitleTracks.map((t, idx) => `<option value="${idx}" ${hls.subtitleTrack === idx ? 'selected' : ''}>ST : ${escapeHtml(t.name || t.lang || `Piste ${idx + 1}`)}</option>`)
            ].join('');
            parts.push(`<select id="hlsSubSel" class="form-input" style="padding:0.18rem 0.45rem; font-size:0.72rem; height:auto; width:auto;">${sOpts}</select>`);
          }
          hlsControlsEl.innerHTML = parts.join('');
          document.getElementById('hlsQualitySel')?.addEventListener('change', (e) => {
            hls.currentLevel = Number(e.target.value);
          });
          document.getElementById('hlsAudioSel')?.addEventListener('change', (e) => {
            hls.audioTrack = Number(e.target.value);
          });
          document.getElementById('hlsSubSel')?.addEventListener('change', (e) => {
            hls.subtitleTrack = Number(e.target.value);
          });
        };

        hls.on(window.Hls.Events.MANIFEST_PARSED, () => {
          const activePlan = state.user?.plan || 'free';
          const maxAllowedH = activePlan === 'ultra' ? 2160 : activePlan === 'premium' ? 1080 : 720;
          if (activePlan !== 'ultra' && Array.isArray(hls.levels)) {
            let maxIdx = -1;
            hls.levels.forEach((lvl, i) => {
              if (!lvl.height || lvl.height <= maxAllowedH) maxIdx = i;
            });
            if (maxIdx >= 0) hls.autoLevelCapping = maxIdx;
          }
          showPlayerError('');
          renderHlsSelectors();
          if (state.isPlaying) videoEl.play().catch(() => {
            state.isPlaying = false;
            syncPlayPauseIcons(false);
            if (statusText && !adsActive) statusText.textContent = 'Touchez Lecture pour démarrer la vidéo.';
          });
        });
        hls.on(window.Hls.Events.AUDIO_TRACKS_UPDATED, renderHlsSelectors);
        hls.on(window.Hls.Events.SUBTITLE_TRACKS_UPDATED, renderHlsSelectors);
        hls.on(window.Hls.Events.ERROR, (_evt, data) => {
          if (data?.fatal) {
            const curIdx = availableSources.findIndex((s) => s.id === activeSourceId);
            const nextSrc = availableSources[curIdx + 1];
            if (nextSrc) {
              if (statusText) statusText.textContent = `Erreur HLS — bascule vers ${nextSrc.label}…`;
              switchToSource(nextSrc);
            } else {
              showPlayerError('Erreur de lecture du flux adaptatif Hovod/HLS.');
            }
          }
        });
      } else if (videoEl.canPlayType('application/vnd.apple.mpegurl')) {
        videoEl.src = hlsUrl;
        if (state.isPlaying) videoEl.play().catch(() => {
          state.isPlaying = false;
          syncPlayPauseIcons(false);
          if (statusText && !adsActive) statusText.textContent = 'Touchez Lecture pour démarrer la vidéo.';
        });
      } else {
        showPlayerError('Votre navigateur ne prend pas en charge le streaming adaptatif HLS (.m3u8).');
      }
    }

    function mountStreamElement(url) {
      if (!playerStage || !url || adsActive) return;
      showPlayerError('');
      const playUrl = normalizePlayableUrl(url);
      const oldIframe = document.getElementById('mainIframePlayer');
      const oldVideo = document.getElementById('mainVideoPlayer');
      const useEmbed = isEmbedPlayerUrl(playUrl);
      const useHls = /\.m3u8(\?.*)?$/i.test(playUrl);

      if (useEmbed) {
        destroyHlsInstance();
        if (oldVideo) oldVideo.remove();
        if (oldIframe) {
          oldIframe.src = playUrl;
        } else {
          const iframe = document.createElement('iframe');
          iframe.className = 'player-video-ad';
          iframe.id = 'mainIframePlayer';
          iframe.src = playUrl;
          iframe.title = displayTitle;
          iframe.allow = 'autoplay; encrypted-media; fullscreen; picture-in-picture; web-share';
          iframe.referrerPolicy = 'strict-origin-when-cross-origin';
          iframe.allowFullscreen = true;
          iframe.style.cssText = 'border:0; z-index:4;';
          iframe.addEventListener('error', () => showPlayerError('Impossible de charger le lecteur intégré Hovod.'));
          playerStage.insertBefore(iframe, playerStage.querySelector('.player-overlay-ui'));
        }
      } else {
        if (oldIframe) oldIframe.remove();
        let targetVideo = oldVideo;
        if (!targetVideo) {
          targetVideo = document.createElement('video');
          targetVideo.className = 'player-video-ad';
          targetVideo.id = 'mainVideoPlayer';
          targetVideo.autoplay = true;
          targetVideo.playsInline = true;
          targetVideo.setAttribute('webkit-playsinline', 'true');
          if (isTouchDevice) targetVideo.controls = true;
          targetVideo.loop = false;
          playerStage.insertBefore(targetVideo, playerStage.querySelector('.player-overlay-ui'));
          if (perksUnlocked) applyAudioProfile(targetVideo, false);
          attachVideoFallback(targetVideo);
          bindWatchHistory(targetVideo);
        }
        if (useHls) {
          attachHlsToVideo(targetVideo, playUrl);
        } else {
          destroyHlsInstance();
          const t = oldVideo ? targetVideo.currentTime || 0 : 0;
          targetVideo.src = playUrl;
          targetVideo.currentTime = t;
          if (state.isPlaying) targetVideo.play().catch(() => {
            state.isPlaying = false;
            syncPlayPauseIcons(false);
            if (statusText && !adsActive) statusText.textContent = 'Touchez Lecture pour démarrer la vidéo.';
          });
        }
      }
    }

    if (mainVideo && isHlsSource && !adsActive) {
      attachHlsToVideo(mainVideo, streamUrl);
    }

    function switchToSource(srcObj) {
      if (!srcObj || !srcObj.url) return;
      activeSourceId = srcObj.id;
      if (srcObj.lang && srcObj.lang !== currentLang) {
        currentLang = srcObj.lang;
        if (langSwitchBtn) langSwitchBtn.textContent = currentLang;
        if (audioQualityText) audioQualityText.textContent = `${getAudioLabel()} • ${qualityLabel}`;
      }
      mountStreamElement(srcObj.url);
      if (statusText && !adsActive) {
        statusText.textContent = `Lecture • ${srcObj.label}`;
      }
      renderSourcesBar();
    }

    function attachVideoFallback(videoEl) {
      if (!videoEl || videoEl.dataset.fallbackBound) return;
      videoEl.dataset.fallbackBound = '1';
      videoEl.addEventListener('error', () => {
        const curIdx = availableSources.findIndex((s) => s.id === activeSourceId);
        const nextSrc = availableSources[curIdx + 1];
        if (nextSrc) {
          if (statusText) statusText.textContent = `Source indisponible — bascule vers ${nextSrc.label}…`;
          switchToSource(nextSrc);
        } else {
          showPlayerError('Erreur de lecture : aucune source vidéo disponible n’a pu être chargée.');
        }
      });
    }

    if (mainVideo) attachVideoFallback(mainVideo);

    function renderSourcesBar() {
      if (!sourcesBar) return;
      if (!availableSources.length) {
        sourcesBar.innerHTML = '';
        return;
      }
      sourcesBar.innerHTML = availableSources
        .map(
          (src) => `
          <button type="button" class="btn ${src.id === activeSourceId ? 'btn-primary' : 'btn-secondary'} btn-sm" data-source-id="${escapeHtml(src.id)}" style="padding:0.2rem 0.55rem; font-size:0.72rem;" title="Basculer sur ${escapeHtml(src.label)}">${escapeHtml(src.label)}</button>
        `
        )
        .join('');
      sourcesBar.querySelectorAll('[data-source-id]').forEach((btn) => {
        btn.addEventListener('click', () => {
          const id = btn.getAttribute('data-source-id');
          const found = availableSources.find((s) => s.id === id);
          if (found) switchToSource(found);
        });
      });
    }

    renderSourcesBar();

    // Recherche asynchrone des sources disponibles (TMDB officiel / secours)
    resolveAvailableSources(item, episodeObj).then((result) => {
      if (!document.getElementById('playerSourcesBar')) return;
      const resolved = Array.isArray(result?.sources) ? result.sources : [];
      availableSources = resolved;
      if (resolved[0]?.id === 'cinevo-private' && activeSourceId !== 'cinevo-private') {
        // Le flux privé du catalogue prime sur une éventuelle source démo locale.
        switchToSource(resolved[0]);
      } else if (!preferredLangSource && resolved.length) {
        // Le catalogue public ne contient volontairement pas les URL privées :
        // on monte donc le flux sécurisé dès qu'il revient du serveur.
        switchToSource(resolved[0]);
      } else {
        renderSourcesBar();
      }
      if (!resolved.length && !adsActive) {
        showPlayerError(result?.error || 'Aucun flux vidéo disponible pour ce contenu.');
      }
    }).catch(() => {
      if (document.getElementById('playerSourcesBar') && !adsActive) {
        showPlayerError('Le serveur de lecture n’a pas répondu. Réessayez dans quelques instants.');
      }
    });

    if (langSwitchBtn) {
      langSwitchBtn.addEventListener('click', () => {
        currentLang = currentLang === 'VF' ? 'VO' : 'VF';
        langSwitchBtn.textContent = currentLang;
        if (audioQualityText) audioQualityText.textContent = `${getAudioLabel()} • ${qualityLabel}`;
        const langSource = availableSources.find((s) => s.lang === currentLang);
        if (langSource) {
          switchToSource(langSource);
        }
      });
    }

    if (volSlider) {
      volSlider.addEventListener('input', (e) => updateVolumeUI(e.target.value));
    }
    if (volBtn) {
      volBtn.addEventListener('click', () => {
        const current = Number(volSlider?.value || 0);
        updateVolumeUI(current === 0 ? lastNonZeroVol : 0);
      });
    }
    updateVolumeUI(adsActive ? 0 : 80);
    const adMuteBtn = document.getElementById('adMuteBtn');
    const nextAdBtn = document.getElementById('nextAdBtn');
    const skipToStreamBtn = document.getElementById('skipToStreamBtn');
    const adCategoryText = document.getElementById('adCategoryText');
    const adBrandText = document.getElementById('adBrandText');
    const adCard = document.getElementById('playerAdCard');

    function startAdCountdown() {
      if (countdownTimer) clearInterval(countdownTimer);
      countdown = skipDelay;
      if (!nextAdBtn) return;
      if (currentAdIndex >= totalAds) {
        nextAdBtn.style.display = 'none';
        skipToStreamBtn.style.display = 'inline-flex';
        return;
      }
      nextAdBtn.disabled = true;
      nextAdBtn.textContent = `Passer dans ${countdown} s`;
      countdownTimer = setInterval(() => {
        countdown -= 1;
        if (countdown <= 0) {
          clearInterval(countdownTimer);
          nextAdBtn.disabled = false;
          nextAdBtn.textContent = `Pub suivante (${currentAdIndex}/${totalAds}) ▶`;
        } else {
          nextAdBtn.textContent = `Passer dans ${countdown} s`;
        }
      }, 1000);
    }

    if (adsActive) startAdCountdown();

    const hdrToggleBtn = document.getElementById('hdrToggleBtn');
    const playerStageEl = document.getElementById('playerStage');
    if (hdrToggleBtn && playerStageEl && hdrProfile.supported) {
      hdrToggleBtn.addEventListener('click', () => {
        hdrEnabled = !hdrEnabled;
        playerStageEl.classList.toggle('hdr-active', hdrEnabled);
        hdrToggleBtn.textContent = hdrEnabled ? `${hdrProfile.label} ACTIF` : 'HDR OFF (SDR)';
        statusText.textContent = hdrEnabled ? `Lecture en cours (${hdrProfile.label} activé)…` : 'Lecture en cours (SDR)…';
      });
    }

    if (adMuteBtn && adVideo) {
      adMuteBtn.addEventListener('click', () => {
        adVideo.muted = !adVideo.muted;
        adMuteBtn.textContent = adVideo.muted ? '🔇 Son' : '🔊 Son';
      });
    }

    if (nextAdBtn) {
      nextAdBtn.addEventListener('click', () => {
        if (currentAdIndex < totalAds) {
          currentAdIndex += 1;
          const nextAd = sessionAds[currentAdIndex - 1];
          if (adVideo) {
            adVideo.src = nextAd.videoUrl;
            adVideo.play().catch(() => {});
          }
          if (adCategoryText) adCategoryText.textContent = `Sponsorisé • Pub ${currentAdIndex} / ${totalAds} • ${nextAd.category}`;
          if (adBrandText) adBrandText.textContent = `${nextAd.brand} — ${nextAd.headline}`;
          statusText.textContent = `Annonce ${nextAd.brand}`;
          startAdCountdown();
        }
      });
    }

    if (skipToStreamBtn) {
      skipToStreamBtn.addEventListener('click', () => {
        if (countdownTimer) clearInterval(countdownTimer);
        if (adVideo) {
          adVideo.pause();
          adVideo.style.display = 'none';
        }
        if (adCard) adCard.style.display = 'none';
        statusText.textContent = 'Lecture en cours';
      });
    }

    const upgBtn = document.getElementById('playerUpgradeBtn');
    if (upgBtn) {
      upgBtn.addEventListener('click', () => openPlansModal(item));
    }
  }

  /* ========================================================================
     Modal Helpers & Sanitization
     ======================================================================== */

  function openModal(html) {
    modalRoot.innerHTML = `<div class="modal-backdrop" id="modalBackdrop">${html}</div>`;
    document.body.style.overflow = 'hidden';

    const backdrop = document.getElementById('modalBackdrop');
    backdrop.addEventListener('click', (e) => {
      if (e.target === backdrop || e.target.closest('[data-close-modal]')) {
        closeModal();
      }
    });
  }

  function closeModal() {
    modalRoot.innerHTML = '';
    document.body.style.overflow = '';
    if (['accueil', 'abonnement', 'profil'].includes(state.route)) renderPage();
  }

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') {
      if (netflixSearch.classList.contains('open')) closeSearchBar();
      else if (modalRoot.innerHTML) closeModal();
    }
  });

  function escapeHtml(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  // Initial Render
  if (isSmartTvDevice()) {
    document.body.classList.add('tv-lite');
  }
  renderAuthHeader();
  const initialTvCode = new URLSearchParams(window.location.search).get('tvcode');
  if (initialTvCode && state.user) {
    setRoute('parametres');
  } else {
    renderPage();
    if (initialTvCode && !state.user) {
      openAuthModal('login');
    }
  }
  syncCatalogFromSupabase().then(syncReleaseOrder);
  syncBannersFromSupabase();
  startCatalogRealtime();
  syncMembersFromSupabase();
  handleAuthCallbackHash();
})();
