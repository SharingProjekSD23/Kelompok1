/* Shared BPBD interface controls: compact assistive navigation and persistent theme. */
(() => {
  'use strict';
  if (window.__bpbdUiReady || document.querySelector('.bpbd-assist')) return;
  window.__bpbdUiReady = true;

  const THEME_KEY = 'bpbd-theme';
  const body = document.body;
  const path = window.location.pathname.replace(/\/$/, '') || '/';
  const links = [
    { href: '/logistik', label: 'Dashboard Logistik', icon: '▦', match: p => p === '/' || p === '/logistik' },
    { href: '/kebencanaan', label: 'Dashboard Kebencanaan', icon: '⌖', match: p => p === '/kebencanaan' },
    { href: '/validasi', label: 'Validasi Data', icon: '✓', match: p => p === '/validasi' || p.startsWith('/validasi/') },
    { href: '/kebencanaan/input', label: 'Input Bencana Baru', icon: '+', match: p => p === '/kebencanaan/input' },
    { href: '/input-transaksi', label: 'Input Transaksi Logistik', icon: '⇄', match: p => p === '/input-transaksi' }
  ];


  // Period picker shared by logistics and disaster dashboards.
  const periodForm = document.getElementById('periodForm');
  if (periodForm && !periodForm.dataset.periodBound) {
    periodForm.dataset.periodBound = '1';
    const type = periodForm.querySelector('#periodType');
    const part = periodForm.querySelector('#periodPart');
    const year = periodForm.querySelector('[name="tahun"]');
    const params = new URLSearchParams(window.location.search);
    const sets = {
      tahun: [],
      semester: ['Semester 1', 'Semester 2'],
      kuartal: ['Kuartal 1', 'Kuartal 2', 'Kuartal 3', 'Kuartal 4'],
      triwulan: ['Triwulan 1', 'Triwulan 2', 'Triwulan 3', 'Triwulan 4'],
      bulan: ['Januari', 'Februari', 'Maret', 'April', 'Mei', 'Juni', 'Juli', 'Agustus', 'September', 'Oktober', 'November', 'Desember']
    };
    if (type && part) {
      type.value = params.get('periode') || 'tahun';
      if (year) year.value = params.get('tahun') || String(new Date().getFullYear());
      const syncPart = () => {
        const options = sets[type.value] || [];
        part.innerHTML = options.map((label, index) => `<option value="${index + 1}">${label}</option>`).join('');
        part.hidden = options.length === 0;
        part.style.display = options.length ? '' : 'none';
        if (options.length) part.value = params.get('bagian') || '1';
      };
      type.addEventListener('change', () => { params.delete('bagian'); syncPart(); });
      syncPart();
    }
  }

  const style = document.createElement('style');
  style.id = 'bpbd-shared-ui-style';
  style.textContent = `
    .bpbd-assist{position:fixed;right:18px;bottom:18px;z-index:5000;font-family:Inter,system-ui,sans-serif;color:#26364b}
    .bpbd-assist-trigger{width:48px;height:48px;border:1px solid rgba(255,255,255,.8);border-radius:50%;display:grid;place-items:center;padding:0;background:linear-gradient(145deg,#f18a58,#df5b3b);color:#fff;box-shadow:0 8px 24px rgba(41,54,73,.22),0 0 0 5px rgba(233,104,53,.10);cursor:pointer;transition:transform .18s,box-shadow .18s}
    .bpbd-assist-trigger:hover{transform:translateY(-2px);box-shadow:0 12px 28px rgba(41,54,73,.26),0 0 0 6px rgba(233,104,53,.13)}
    .bpbd-assist-trigger svg{width:21px;height:21px;stroke:currentColor;fill:none;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round}
    .bpbd-assist-panel{position:absolute;right:0;bottom:60px;width:min(270px,calc(100vw - 28px));padding:12px;border:1px solid rgba(148,163,184,.24);border-radius:16px;background:rgba(255,255,255,.96);box-shadow:0 18px 48px rgba(20,35,55,.2);backdrop-filter:blur(18px);opacity:0;visibility:hidden;transform:translateY(8px) scale(.98);transform-origin:bottom right;transition:opacity .16s,transform .16s,visibility .16s}
    .bpbd-assist.is-open .bpbd-assist-panel{opacity:1;visibility:visible;transform:translateY(0) scale(1)}
    .bpbd-assist-head{display:flex;align-items:center;justify-content:space-between;padding:2px 3px 9px;margin-bottom:6px;border-bottom:1px solid #e8edf3}
    .bpbd-assist-head strong{font-size:11px;letter-spacing:.25px;color:#20364f}.bpbd-assist-head small{font-size:9px;color:#8492a3}
    .bpbd-assist-links{display:grid;gap:4px}
    .bpbd-assist-link{display:flex;align-items:center;gap:10px;padding:9px 10px;border-radius:10px;color:#3b5068;text-decoration:none;font-size:10px;font-weight:650;transition:background .14s,color .14s}
    .bpbd-assist-link:hover{background:#fff1e9;color:#c85b34}
    .bpbd-assist-link-icon{width:25px;height:25px;flex:0 0 25px;display:grid;place-items:center;border-radius:8px;background:#f2f5f8;color:#58718b;font-size:14px;font-weight:800}
    .bpbd-assist-theme{display:flex;align-items:center;justify-content:space-between;gap:10px;margin-top:9px;padding:10px 4px 2px;border-top:1px solid #e8edf3}
    .bpbd-assist-theme-label{display:flex;align-items:center;gap:7px;color:#62748a;font-size:10px;font-weight:700}
    .bpbd-theme-switch{position:relative;width:54px;height:28px;padding:0;border:1px solid #d7e0e9;border-radius:99px;background:#f4c56a;cursor:pointer;box-shadow:inset 0 1px 2px rgba(32,48,68,.12);transition:background .18s}
    .bpbd-theme-switch:before{content:'☀';position:absolute;left:5px;top:4px;font-size:15px;line-height:18px;color:#9a661d}
    .bpbd-theme-switch:after{content:'';position:absolute;top:3px;left:27px;width:20px;height:20px;border-radius:50%;background:#fff;box-shadow:0 2px 5px rgba(34,48,65,.2);transition:transform .18s}
    body[data-theme='dark'] .bpbd-assist-panel{background:rgba(15,27,51,.97);border-color:rgba(178,197,235,.2);box-shadow:0 20px 55px rgba(0,0,0,.4);color:#eaf0ff}
    body[data-theme='dark'] .bpbd-assist-head{border-color:rgba(178,197,235,.14)}
    body[data-theme='dark'] .bpbd-assist-head strong{color:#f0f3ff}body[data-theme='dark'] .bpbd-assist-head small{color:#95a5c6}
    body[data-theme='dark'] .bpbd-assist-link{color:#c5d0e9}body[data-theme='dark'] .bpbd-assist-link:hover{background:rgba(116,133,255,.13);color:#fff}
    body[data-theme='dark'] .bpbd-assist-link-icon{background:rgba(255,255,255,.08);color:#b9c7ed}
    body[data-theme='dark'] .bpbd-assist-theme{border-color:rgba(178,197,235,.14)}body[data-theme='dark'] .bpbd-assist-theme-label{color:#b5c2df}
    body[data-theme='dark'] .bpbd-theme-switch{background:#5965a7;border-color:#707fc3}
    body[data-theme='dark'] .bpbd-theme-switch:before{content:'☾';left:auto;right:5px;color:#dfe5ff}
    body[data-theme='dark'] .bpbd-theme-switch:after{transform:translateX(-24px)}
    body[data-theme='dark'] .bpbd-assist-trigger{background:linear-gradient(145deg,#6678e8,#5361b8);border-color:rgba(220,228,255,.35);box-shadow:0 8px 24px rgba(0,0,0,.34),0 0 0 5px rgba(105,120,230,.12)}
    /* Shared dark-theme coverage for form and legacy components that lacked theme tokens. */
    body[data-theme='dark'] .form-shell,body[data-theme='dark'] .panel,body[data-theme='dark'] .card,body[data-theme='dark'] .chart-panel,body[data-theme='dark'] .choice-card{background:linear-gradient(145deg,rgba(23,39,78,.92),rgba(9,19,43,.94))!important;border-color:rgba(190,211,255,.16)!important;color:#edf3ff!important}
    body[data-theme='dark'] .form-hero{background:linear-gradient(110deg,#172b43,#1c3b5d 62%,#4b303f)!important;border-color:rgba(190,211,255,.16)!important}
    body[data-theme='dark'] .form-intro,body[data-theme='dark'] .form-section,body[data-theme='dark'] .item-row,body[data-theme='dark'] .victim{background:rgba(7,17,39,.55)!important;border-color:rgba(190,211,255,.14)!important}
    body[data-theme='dark'] .form-intro h2,body[data-theme='dark'] .form-section h3,body[data-theme='dark'] .section-title h3,body[data-theme='dark'] .choice-card h2,body[data-theme='dark'] .category-name{color:#edf3ff!important}
    body[data-theme='dark'] .form-intro p,body[data-theme='dark'] .form-section p,body[data-theme='dark'] .choice-card p,body[data-theme='dark'] .help,body[data-theme='dark'] .footer-note{color:#9eacc9!important}
    body[data-theme='dark'] .field label,body[data-theme='dark'] .victim label{color:#b7c4df!important}
    body[data-theme='dark'] input,body[data-theme='dark'] select,body[data-theme='dark'] textarea,body[data-theme='dark'] .field input,body[data-theme='dark'] .field select,body[data-theme='dark'] .field textarea,body[data-theme='dark'] .victim input{background:#0b1730!important;color:#edf3ff!important;border-color:rgba(190,211,255,.2)!important;color-scheme:dark}
    body[data-theme='dark'] input::placeholder,body[data-theme='dark'] textarea::placeholder{color:#7484a7!important}
    body[data-theme='dark'] .form-status,body[data-theme='dark'] .btn-cancel{background:rgba(255,255,255,.07)!important;color:#c8d3ec!important;border-color:rgba(190,211,255,.16)!important}
    body[data-theme='dark'] .disaster-preview,body[data-theme='dark'] .helper-note{background:rgba(255,255,255,.05)!important;border-color:rgba(190,211,255,.13)!important;color:#aab8d4!important}
    body[data-theme='dark'] .disaster-preview strong{color:#edf3ff!important}
    body[data-theme='dark'] .table-wrap,body[data-theme='dark'] .table-shell{background:rgba(5,12,28,.55)!important;border-color:rgba(190,211,255,.14)!important}
    body[data-theme='dark'] table{background:transparent!important}body[data-theme='dark'] th{background:rgba(26,42,82,.96)!important;color:#dfe6ff!important}body[data-theme='dark'] td{color:#c2cce4!important;border-color:rgba(190,211,255,.09)!important}
    body[data-theme='dark'] .secondary-btn{background:rgba(255,255,255,.08)!important;color:#d7e0f5!important;border-color:rgba(190,211,255,.16)!important}
    body[data-theme='dark'] .notice{background:rgba(110,55,40,.2)!important;color:#ffd4c4!important;border-color:rgba(255,164,120,.2)!important}
    @media(max-width:560px){.bpbd-assist{right:12px;bottom:12px}.bpbd-assist-trigger{width:45px;height:45px}.bpbd-assist-panel{bottom:55px}}
    @media(prefers-reduced-motion:reduce){.bpbd-assist-panel,.bpbd-assist-trigger,.bpbd-theme-switch:after{transition:none!important}}
  `;
  document.head.appendChild(style);

  const root = document.createElement('div');
  root.className = 'bpbd-assist';
  root.innerHTML = `
    <section class="bpbd-assist-panel" id="bpbdAssistPanel" aria-label="Menu pintasan" aria-hidden="true">
      <div class="bpbd-assist-head"><strong>BPBD Command Center</strong><small>Akses cepat</small></div>
      <nav class="bpbd-assist-links" aria-label="Navigasi halaman"></nav>
      <div class="bpbd-assist-theme">
        <span class="bpbd-assist-theme-label"><span class="bpbd-theme-symbol">☀</span><span class="bpbd-theme-text">Day mode</span></span>
        <button class="bpbd-theme-switch" type="button" aria-label="Ganti ke dark mode" aria-pressed="false"></button>
      </div>
    </section>
    <button class="bpbd-assist-trigger" type="button" aria-label="Buka menu pintasan" aria-expanded="false" aria-controls="bpbdAssistPanel">
      <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="5" cy="5" r="1.5"/><circle cx="12" cy="5" r="1.5"/><circle cx="19" cy="5" r="1.5"/><circle cx="5" cy="12" r="1.5"/><circle cx="12" cy="12" r="1.5"/><circle cx="19" cy="12" r="1.5"/><circle cx="5" cy="19" r="1.5"/><circle cx="12" cy="19" r="1.5"/><circle cx="19" cy="19" r="1.5"/></svg>
    </button>`;
  document.body.appendChild(root);

  const nav = root.querySelector('.bpbd-assist-links');
  links.filter(item => !item.match(path)).forEach(item => {
    const a = document.createElement('a');
    a.className = 'bpbd-assist-link';
    a.href = item.href;
    const icon = document.createElement('span');
    icon.className = 'bpbd-assist-link-icon';
    icon.textContent = item.icon;
    const label = document.createElement('span');
    label.textContent = item.label;
    a.append(icon, label);
    nav.appendChild(a);
  });

  const trigger = root.querySelector('.bpbd-assist-trigger');
  const panel = root.querySelector('.bpbd-assist-panel');
  const themeButton = root.querySelector('.bpbd-theme-switch');
  const themeText = root.querySelector('.bpbd-theme-text');
  const themeSymbol = root.querySelector('.bpbd-theme-symbol');

  const applyTheme = (theme, persist = true) => {
    const next = theme === 'dark' ? 'dark' : 'light';
    body.dataset.theme = next;
    document.documentElement.style.colorScheme = next;
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.content = next === 'dark' ? '#091329' : '#f3f6fa';
    themeText.textContent = next === 'dark' ? 'Dark mode' : 'Day mode';
    themeSymbol.textContent = next === 'dark' ? '☾' : '☀';
    themeButton.setAttribute('aria-pressed', String(next === 'dark'));
    themeButton.setAttribute('aria-label', next === 'dark' ? 'Ganti ke day mode' : 'Ganti ke dark mode');
    if (persist) { try { localStorage.setItem(THEME_KEY, next); } catch (_) {} }
    window.dispatchEvent(new CustomEvent('bpbd-theme-change', { detail: { theme: next } }));
  };

  let saved = 'light';
  try { saved = localStorage.getItem(THEME_KEY) || 'light'; } catch (_) {}
  applyTheme(saved, false);

  trigger.addEventListener('click', () => {
    const open = root.classList.toggle('is-open');
    trigger.setAttribute('aria-expanded', String(open));
    trigger.setAttribute('aria-label', open ? 'Tutup menu pintasan' : 'Buka menu pintasan');
    panel.setAttribute('aria-hidden', String(!open));
  });
  window.addEventListener('bpbd-theme-change', event => {
    if (!window.Chart) return;
    const dark = event.detail && event.detail.theme === 'dark';
    const text = dark ? '#b9c7e5' : '#61748b';
    const grid = dark ? 'rgba(190,211,255,.12)' : 'rgba(44,67,94,.10)';
    Chart.defaults.color = text;
    Object.values(Chart.instances || {}).forEach(chart => {
      if (!chart || !chart.options) return;
      if (chart.options.scales) Object.values(chart.options.scales).forEach(scale => {
        if (scale.ticks) scale.ticks.color = text;
        if (scale.grid) scale.grid.color = grid;
        if (scale.title) scale.title.color = text;
      });
      const legend = chart.options.plugins && chart.options.plugins.legend;
      if (legend && legend.labels) legend.labels.color = text;
      const tooltip = chart.options.plugins && chart.options.plugins.tooltip;
      if (tooltip) {
        tooltip.backgroundColor = dark ? 'rgba(7,15,34,.96)' : 'rgba(255,255,255,.97)';
        tooltip.titleColor = dark ? '#f2f5ff' : '#26384f';
        tooltip.bodyColor = dark ? '#f2f5ff' : '#26384f';
        tooltip.borderColor = grid;
      }
      chart.update('none');
    });
  });
  themeButton.addEventListener('click', () => applyTheme(body.dataset.theme === 'dark' ? 'light' : 'dark'));
  document.addEventListener('click', event => {
    if (!root.contains(event.target) && root.classList.contains('is-open')) {
      root.classList.remove('is-open');
      trigger.setAttribute('aria-expanded', 'false');
      panel.setAttribute('aria-hidden', 'true');
    }
  });
  document.addEventListener('keydown', event => {
    if (event.key === 'Escape' && root.classList.contains('is-open')) {
      root.classList.remove('is-open');
      trigger.setAttribute('aria-expanded', 'false');
      panel.setAttribute('aria-hidden', 'true');
      trigger.focus();
    }
  });
})();
