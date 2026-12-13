(() => {
  document.documentElement.classList.add('maintenance-pending');

  const gate = document.createElement('main');
  gate.id = 'cinevoMaintenanceGate';
  gate.setAttribute('role', 'status');
  gate.setAttribute('aria-live', 'polite');
  gate.hidden = true;
  gate.innerHTML = '<div class="cinevo-maintenance-card"><img class="cinevo-maintenance-logo" src="assets/cinevo-logo.svg?v=39" alt="Logo CINEVO" /><p class="cinevo-maintenance-eyebrow">UNE ÉQUIPE INTERVIENT</p><h1 id="cinevoMaintenanceTitle">Maintenance en cours</h1><p id="cinevoMaintenanceMessage">Une intervention est actuellement en cours sur nos services. Merci de votre patience.</p><span class="cinevo-maintenance-indicator"><i></i> INTERVENTION EN COURS</span></div>';

  const style = document.createElement('style');
  style.textContent = `
    html.maintenance-pending body > * { visibility: hidden !important; }
    html.maintenance-pending #cinevoMaintenanceGate, body.cinevo-maintenance-active #cinevoMaintenanceGate { visibility: visible !important; }
    body.cinevo-maintenance-active { overflow: hidden !important; background: #070608 !important; }
    body.cinevo-maintenance-active > *:not(#cinevoMaintenanceGate) { display: none !important; }
    #cinevoMaintenanceGate { position: fixed; inset: 0; z-index: 2147483000; display: grid; place-items: center; padding: 28px; color: #fff; background: radial-gradient(ellipse at 50% 35%, rgba(116,12,30,.28), transparent 55%), #070608; font-family: Outfit, Arial, sans-serif; text-align: center; }
    #cinevoMaintenanceGate[hidden] { display: none !important; }
    .cinevo-maintenance-card { width: min(100%, 860px); padding: 28px 36px; }
    .cinevo-maintenance-logo { display: block; width: 82px; height: 82px; margin: 0 auto 18px; border-radius: 22px; filter: drop-shadow(0 0 22px rgba(229,9,20,.22)); }
    .cinevo-maintenance-eyebrow { color: #e98a91; letter-spacing: .22em; font-size: 12px; font-weight: 800; }
    #cinevoMaintenanceTitle { margin: 12px 0; font-size: clamp(32px, 5vw, 44px); font-weight: 800; }
    #cinevoMaintenanceMessage { color: #bdb8c5; line-height: 1.45; font-size: 17px; max-width: 760px; margin: 0 auto; }
    .cinevo-maintenance-indicator { display: inline-flex; align-items: center; gap: 10px; margin-top: 22px; padding: 12px 18px; border: 1px solid rgba(255,255,255,.1); border-radius: 999px; color: #d7d2dc; font-size: 13px; }
    .cinevo-maintenance-indicator i { width: 8px; height: 8px; border-radius: 50%; background: #e50914; box-shadow: 0 0 12px #e50914; }
  `;
  document.head.appendChild(style);
  document.body.appendChild(gate);

  function showMaintenance(title, message) {
    document.getElementById('cinevoMaintenanceTitle').textContent = String(title || 'Maintenance en cours').slice(0, 100);
    document.getElementById('cinevoMaintenanceMessage').textContent = String(message || 'Une intervention est actuellement en cours sur nos services. Merci de votre patience.').slice(0, 600);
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
      showMaintenance('Maintenance en cours', 'Une intervention est actuellement en cours sur nos services. Merci de votre patience.');
    });
})();
