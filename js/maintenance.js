(() => {
  document.documentElement.classList.add('maintenance-pending');

  const gate = document.createElement('main');
  gate.id = 'cinevoMaintenanceGate';
  gate.setAttribute('role', 'status');
  gate.setAttribute('aria-live', 'polite');
  gate.hidden = true;
  gate.innerHTML = '<div class="cinevo-maintenance-card"><img class="cinevo-maintenance-logo" src="assets/cinevo-logo.svg?v=39" alt="Logo CINEVO" /><p class="cinevo-maintenance-eyebrow">CINEVO • INFORMATION</p><h1 id="cinevoMaintenanceTitle">Maintenance prolongée</h1><p id="cinevoMaintenanceMessage">Un serveur de notre système est tombé en panne. La maintenance est prolongée jusqu’au mercredi 16 décembre 2026.</p><span class="cinevo-maintenance-indicator"><i></i> Retour prévu : mercredi 16 décembre 2026</span></div>';

  const style = document.createElement('style');
  style.textContent = `
    html.maintenance-pending body > * { visibility: hidden !important; }
    html.maintenance-pending #cinevoMaintenanceGate, body.cinevo-maintenance-active #cinevoMaintenanceGate { visibility: visible !important; }
    body.cinevo-maintenance-active { overflow: hidden !important; background: #070608 !important; }
    body.cinevo-maintenance-active > *:not(#cinevoMaintenanceGate) { display: none !important; }
    #cinevoMaintenanceGate { position: fixed; inset: 0; z-index: 2147483000; display: grid; place-items: center; padding: 28px; color: #fff; background: radial-gradient(ellipse at 50% 35%, rgba(116,12,30,.28), transparent 55%), #070608; font-family: Outfit, Arial, sans-serif; text-align: center; }
    #cinevoMaintenanceGate[hidden] { display: none !important; }
    .cinevo-maintenance-card { width: min(100%, 920px); padding: 22px 36px; }
    .cinevo-maintenance-logo { display: block; width: 72px; height: 72px; margin: 0 auto 16px; border-radius: 18px; filter: drop-shadow(0 0 22px rgba(229,9,20,.22)); }
    .cinevo-maintenance-eyebrow { color: #e98a91; letter-spacing: .22em; font-size: 11px; font-weight: 800; }
    #cinevoMaintenanceTitle { margin: 12px 0; font-size: clamp(30px, 5vw, 42px); font-weight: 800; }
    #cinevoMaintenanceMessage { color: #bdb8c5; line-height: 1.45; font-size: 16px; max-width: 760px; margin: 0 auto; }
    .cinevo-maintenance-indicator { display: inline-flex; align-items: center; gap: 10px; margin-top: 20px; padding: 11px 16px; border: 1px solid rgba(255,255,255,.1); border-radius: 999px; color: #d7d2dc; font-size: 13px; }
    .cinevo-maintenance-indicator i { width: 8px; height: 8px; border-radius: 50%; background: #e50914; box-shadow: 0 0 12px #e50914; }
  `;
  document.head.appendChild(style);
  document.body.appendChild(gate);

  function showMaintenance(title, message) {
    document.getElementById('cinevoMaintenanceTitle').textContent = String(title || 'Maintenance en cours').slice(0, 100);
    document.getElementById('cinevoMaintenanceMessage').textContent = String(message || 'Le service est temporairement indisponible. Merci de réessayer ultérieurement.').slice(0, 600);
    gate.hidden = false;
    document.body.classList.add('cinevo-maintenance-active');
    document.documentElement.classList.remove('maintenance-pending');
  }

  function startApplication() {
    document.documentElement.classList.remove('maintenance-pending');
    const app = document.createElement('script');
    app.defer = true;
    app.src = 'js/app.js?v=78';
    document.body.appendChild(app);
  }

  fetch('maintenance.json?ts=' + Date.now(), { cache: 'no-store' })
    .then((response) => {
      if (!response.ok) throw new Error('Statut de maintenance inaccessible');
      return response.json();
    })
    .then((status) => {
      if (status && status.enabled === true) {
        showMaintenance(status.title, status.message);
      } else {
        startApplication();
      }
    })
    .catch(() => {
      showMaintenance('CINEVO temporairement indisponible', 'Le statut du service ne peut pas être vérifié. Par sécurité, l’accès au site reste suspendu pendant cette maintenance.');
    });
})();
