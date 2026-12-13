(() => {
  document.documentElement.classList.add('maintenance-pending');
  const gate = document.createElement('main');
  gate.id = 'cinevoMaintenanceGate';
  gate.setAttribute('role', 'status');
  gate.setAttribute('aria-live', 'polite');
  gate.hidden = true;
  gate.innerHTML = '<div class="cinevo-maintenance-card"><img class="cinevo-maintenance-logo" src="assets/cinevo-logo.svg?v=39" alt="Logo CINEVO"><p class="cinevo-maintenance-eyebrow">UNE ÉQUIPE INTERVIENT</p><h1 id="cinevoMaintenanceTitle">Maintenance en cours</h1><p id="cinevoMaintenanceMessage">CINEVO est temporairement indisponible. Merci de votre patience.</p><span class="cinevo-maintenance-indicator"><i></i> INTERVENTION EN COURS</span></div>';
  const style = document.createElement('style');
  style.textContent = 'html.maintenance-pending body > *{visibility:hidden!important}html.maintenance-pending #cinevoMaintenanceGate,body.cinevo-maintenance-active #cinevoMaintenanceGate{visibility:visible!important}body.cinevo-maintenance-active{overflow:hidden!important;background:#070608!important}body.cinevo-maintenance-active > *:not(#cinevoMaintenanceGate){display:none!important}#cinevoMaintenanceGate{position:fixed;inset:0;z-index:2147483000;display:grid;place-items:center;padding:28px;color:#fff;background:radial-gradient(ellipse at 50% 35%,rgba(116,12,30,.28),transparent 55%),#070608;font-family:Outfit,Arial,sans-serif;text-align:center}#cinevoMaintenanceGate[hidden]{display:none!important}.cinevo-maintenance-card{width:min(100%,860px);padding:28px 36px}.cinevo-maintenance-logo{display:block;width:82px;height:82px;object-fit:contain;margin:0 auto 18px;border-radius:22px;filter:drop-shadow(0 0 22px rgba(229,9,20,.22))}.cinevo-maintenance-eyebrow{color:#e98a91;letter-spacing:.22em;font-size:12px;font-weight:800}#cinevoMaintenanceTitle{margin:12px 0;font-size:clamp(32px,5vw,44px);font-weight:800}#cinevoMaintenanceMessage{color:#bdb8c5;line-height:1.55;font-size:17px;max-width:760px;margin:0 auto}.cinevo-maintenance-indicator{display:inline-flex;align-items:center;gap:10px;margin-top:22px;padding:12px 18px;border:1px solid rgba(255,255,255,.1);border-radius:999px;color:#d7d2dc;font-size:13px}.cinevo-maintenance-indicator i{width:8px;height:8px;border-radius:50%;background:#e50914;box-shadow:0 0 12px #e50914}';
  document.head.appendChild(style);
  document.body.appendChild(gate);

  let appStarted = false;
  let isAdministrator = false;
  const config = window.NOCTURNE_DB_CONFIG || {};
  const supabaseBase = String(config.supabaseUrl || '').trim().replace(/\/+$/, '');
  const publishableKey = String(config.supabaseAnonKey || '').trim();
  const apiBase = String(window.CINEVO_MAINTENANCE_API || '').trim().replace(/\/+$/, '');

  async function verifyAdministrator() {
    if (!supabaseBase || !publishableKey) return false;
    let session;
    try { session = JSON.parse(localStorage.getItem('nocturne_user_v1') || 'null'); } catch { return false; }
    if (!session || typeof session !== 'object') return false;
    const verify = async (token) => {
      if (!token) return null;
      try {
        const response = await fetch(supabaseBase + '/auth/v1/user', {
          headers: { apikey: publishableKey, Authorization: 'Bearer ' + token },
          cache: 'no-store'
        });
        return response.ok ? await response.json() : null;
      } catch { return null; }
    };
    let user = await verify(session.accessToken);
    if (!user && session.refreshToken) {
      try {
        const response = await fetch(supabaseBase + '/auth/v1/token?grant_type=refresh_token', {
          method: 'POST',
          headers: { apikey: publishableKey, 'Content-Type': 'application/json' },
          body: JSON.stringify({ refresh_token: session.refreshToken })
        });
        if (response.ok) {
          const refreshed = await response.json();
          if (refreshed.access_token) {
            session.accessToken = refreshed.access_token;
            session.refreshToken = refreshed.refresh_token || session.refreshToken;
            localStorage.setItem('nocturne_user_v1', JSON.stringify(session));
            user = await verify(session.accessToken);
          }
        }
      } catch { /* Session non renouvelable : aucun accès administrateur. */ }
    }
    const metadata = user?.app_metadata || {};
    return metadata.role === 'admin' || metadata.cinevo_role === 'admin';
  }

  async function readStatus() {
    const url = apiBase ? apiBase + '/status' : 'maintenance.json?ts=' + Date.now();
    try {
      const response = await fetch(url, { cache: 'no-store' });
      if (!response.ok) return null;
      const status = await response.json();
      return status && status.version === 2 && typeof status.enabled === 'boolean' ? status : null;
    } catch { return null; }
  }

  function startApplication() {
    document.documentElement.classList.remove('maintenance-pending');
    if (appStarted) return;
    appStarted = true;
    const app = document.createElement('script');
    app.src = 'js/app.js?v=79';
    app.defer = true;
    document.body.appendChild(app);
  }

  function showMaintenance(status, unavailable = false) {
    document.getElementById('cinevoMaintenanceTitle').textContent =
      String(status?.title || (unavailable ? 'Vérification de maintenance impossible' : 'Maintenance en cours')).slice(0, 100);
    document.getElementById('cinevoMaintenanceMessage').textContent =
      String(status?.message || (unavailable
        ? 'Le service ne peut pas vérifier son état. L’accès reste temporairement suspendu par sécurité.'
        : 'CINEVO est temporairement indisponible. Merci de votre patience.')).slice(0, 600);
    gate.hidden = false;
    document.body.classList.add('cinevo-maintenance-active');
    document.documentElement.classList.remove('maintenance-pending');
  }

  function hideMaintenance() {
    gate.hidden = true;
    document.body.classList.remove('cinevo-maintenance-active');
    document.documentElement.classList.remove('maintenance-pending');
    startApplication();
  }

  async function refresh() {
    const [status, admin] = await Promise.all([readStatus(), verifyAdministrator()]);
    isAdministrator = admin;
    if (isAdministrator || status?.enabled === false) hideMaintenance();
    else showMaintenance(status, !status);
  }

  refresh();
  window.setInterval(async () => {
    const status = await readStatus();
    if (isAdministrator) return;
    if (!status || status.enabled) showMaintenance(status, !status);
    else hideMaintenance();
  }, 30000);
})();