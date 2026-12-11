/* BPBD Disaster Intelligence dashboard charts.
 * Data is emitted by DashboardKebencanaanController in #bpbdDashboardData.
 * Chart.js is loaded here because the original project did not contain this asset.
 */
(() => {
  'use strict';

  const dataNode = document.getElementById('bpbdDashboardData');
  if (!dataNode) return;

  let data;
  try {
    data = JSON.parse(dataNode.textContent || '{}');
  } catch (error) {
    console.error('[BPBD] Gagal membaca payload dashboard:', error);
    document.querySelectorAll('.chart-canvas').forEach(el => {
      el.innerHTML = '<div class="chart-runtime-error"><strong>Data grafik tidak dapat dibaca</strong><small>Periksa payload bpbdDashboardData pada halaman dashboard.</small></div>';
    });
    return;
  }

  const loadScript = (src) => new Promise((resolve, reject) => {
    const existing = [...document.scripts].find(s => s.src === src);
    if (existing) {
      if (window.Chart) return resolve();
      existing.addEventListener('load', resolve, { once: true });
      existing.addEventListener('error', reject, { once: true });
      return;
    }
    const script = document.createElement('script');
    script.src = src;
    script.async = true;
    script.onload = resolve;
    script.onerror = () => reject(new Error('Tidak dapat memuat Chart.js dari CDN'));
    document.head.appendChild(script);
  });

  const palette = () => {
    const dark = document.body.dataset.theme === 'dark';
    return {
      dark,
      text: dark ? '#b9c7e5' : '#61748b',
      grid: dark ? 'rgba(190,211,255,.13)' : 'rgba(44,67,94,.11)',
      blue: dark ? '#6d91ff' : '#477fd5',
      violet: dark ? '#9a83ff' : '#7860cf',
      cyan: dark ? '#55cbe6' : '#3c9fbd',
      orange: dark ? '#ff9b6b' : '#e97843',
      green: dark ? '#4dd5a5' : '#279a78',
      red: dark ? '#ff758f' : '#d85861',
      tooltip: dark ? 'rgba(7,15,34,.96)' : 'rgba(255,255,255,.97)',
      tooltipText: dark ? '#f2f5ff' : '#26384f'
    };
  };

  const charts = [];
  const safeArray = (value) => Array.isArray(value) ? value : [];
  const numeric = (arr) => safeArray(arr).map(v => v == null ? 0 : Number(v) || 0);
  const canvas = (id) => document.getElementById(id);
  const showError = (id, message) => {
    const el = canvas(id);
    if (!el) return;
    const wrap = el.closest('.chart-canvas') || el.parentElement;
    wrap.innerHTML = `<div class="chart-runtime-error"><strong>Grafik belum dapat ditampilkan</strong><small>${message}</small></div>`;
  };

  function baseOptions(extra = {}) {
    const p = palette();
    return {
      responsive: true,
      maintainAspectRatio: false,
      animation: { duration: 450 },
      interaction: { intersect: false, mode: 'index' },
      plugins: {
        legend: {
          labels: { color: p.text, usePointStyle: true, boxWidth: 8, boxHeight: 8, padding: 16, font: { family: 'Inter', size: 10, weight: '600' } }
        },
        tooltip: {
          backgroundColor: p.tooltip,
          titleColor: p.tooltipText,
          bodyColor: p.tooltipText,
          borderColor: p.grid,
          borderWidth: 1,
          padding: 11,
          cornerRadius: 9,
          titleFont: { family: 'Inter', weight: '700', size: 11 },
          bodyFont: { family: 'Inter', size: 10 }
        }
      },
      scales: {
        x: {
          ticks: { color: p.text, font: { family: 'Inter', size: 9 } },
          grid: { color: p.grid, drawBorder: false }
        },
        y: {
          beginAtZero: true,
          ticks: { color: p.text, font: { family: 'Inter', size: 9 } },
          grid: { color: p.grid, drawBorder: false }
        }
      },
      ...extra
    };
  }

  function makeChart(id, config) {
    const el = canvas(id);
    if (!el || !window.Chart) return;
    try {
      const chart = new Chart(el, config);
      charts.push(chart);
      return chart;
    } catch (error) {
      console.error(`[BPBD] Chart ${id}:`, error);
      showError(id, error.message || 'Terjadi kesalahan saat membuat grafik.');
    }
  }

  function drawCharts() {
    if (!window.Chart) return;
    Chart.defaults.font.family = 'Inter, system-ui, sans-serif';
    Chart.defaults.color = palette().text;

    const p = palette();
    makeChart('trendChart', {
      type: 'line',
      data: {
        labels: safeArray(data.trendLabels),
        datasets: [{
          label: 'Jumlah kejadian',
          data: numeric(data.trendValues),
          borderColor: p.blue,
          backgroundColor: p.dark ? 'rgba(77,141,255,.17)' : 'rgba(71,127,213,.13)',
          fill: true,
          tension: .34,
          borderWidth: 2.5,
          pointRadius: 3,
          pointHoverRadius: 5,
          pointBackgroundColor: p.blue
        }]
      },
      options: {
        ...baseOptions(),
        plugins: { ...baseOptions().plugins, legend: { display: false } },
        scales: { ...baseOptions().scales, x: { ...baseOptions().scales.x, title: { display: false } }, y: { ...baseOptions().scales.y, title: { display: true, text: 'Jumlah kejadian', color: p.text } } }
      }
    });

    makeChart('typeChart', {
      type: 'bar',
      data: { labels: safeArray(data.typeLabels), datasets: [{ label: 'Kejadian', data: numeric(data.typeValues), backgroundColor: p.violet, borderRadius: 7, maxBarThickness: 24 }] },
      options: { ...baseOptions(), indexAxis: 'y', plugins: { ...baseOptions().plugins, legend: { display: false } }, scales: { x: { ...baseOptions().scales.x, beginAtZero: true }, y: { ...baseOptions().scales.y, grid: { display: false } } } }
    });

    makeChart('averageLossChart', {
      type: 'bar',
      data: { labels: safeArray(data.avgLossLabels), datasets: [{ label: 'Rata-rata kerugian', data: numeric(data.avgLossValues), backgroundColor: p.orange, borderRadius: 7, maxBarThickness: 24 }] },
      options: { ...baseOptions(), indexAxis: 'y', plugins: { ...baseOptions().plugins, legend: { display: false }, tooltip: { ...baseOptions().plugins.tooltip, callbacks: { label: ctx => ' Rp ' + Number(ctx.raw || 0).toLocaleString('id-ID') } } }, scales: { x: { ...baseOptions().scales.x, beginAtZero: true, ticks: { color: p.text, callback: v => 'Rp ' + Number(v).toLocaleString('id-ID') } }, y: { ...baseOptions().scales.y, grid: { display: false } } } }
    });

    makeChart('victimStackChart', {
      type: 'bar',
      data: {
        labels: safeArray(data.victimLabels),
        datasets: [
          { label: 'PS · Selamat', data: numeric(data.psValues), backgroundColor: p.green, borderRadius: 3 },
          { label: 'MD · Meninggal', data: numeric(data.mdValues), backgroundColor: p.red, borderRadius: 3 },
          { label: 'LB · Luka berat', data: numeric(data.lbValues), backgroundColor: p.orange, borderRadius: 3 },
          { label: 'LR · Luka ringan', data: numeric(data.lrValues), backgroundColor: p.blue, borderRadius: 3 }
        ]
      },
      options: { ...baseOptions(), indexAxis: 'y', scales: { x: { ...baseOptions().scales.x, stacked: true }, y: { ...baseOptions().scales.y, stacked: true, grid: { display: false } } } }
    });

    makeChart('kelurahanChart', {
      type: 'bar',
      data: { labels: safeArray(data.kelurahanLabels), datasets: [{ label: 'Kejadian', data: numeric(data.kelurahanValues), backgroundColor: p.cyan, borderRadius: 6, maxBarThickness: 18 }] },
      options: { ...baseOptions(), indexAxis: 'y', plugins: { ...baseOptions().plugins, legend: { display: false } }, scales: { x: { ...baseOptions().scales.x }, y: { ...baseOptions().scales.y, grid: { display: false } } } }
    });

    makeChart('kkByTypeChart', {
      type: 'bar',
      data: { labels: safeArray(data.kkLabels), datasets: [{ label: 'KK terdampak', data: numeric(data.kkValues), backgroundColor: p.violet, borderRadius: 6, maxBarThickness: 22 }] },
      options: { ...baseOptions(), plugins: { ...baseOptions().plugins, legend: { display: false } }, scales: { ...baseOptions().scales, x: { ...baseOptions().scales.x, ticks: { ...baseOptions().scales.x.ticks, maxRotation: 35, minRotation: 15 } } } }
    });

    makeChart('typeFrequencyChart', {
      type: 'doughnut',
      data: { labels: safeArray(data.frequencyLabels), datasets: [{ data: numeric(data.frequencyValues), backgroundColor: [p.blue, p.violet, p.cyan, p.green, p.orange, p.red, '#a6b3ca', '#7c91a8'], borderColor: p.dark ? '#101b38' : '#fff', borderWidth: 3, hoverOffset: 7 }] },
      options: { ...baseOptions(), cutout: '64%', plugins: { ...baseOptions().plugins, legend: { position: 'bottom', labels: { ...baseOptions().plugins.legend.labels, padding: 11 } } } }
    });

    drawHeatmap();
    drawDistrictMap();
    attachReset();
  }

  function drawHeatmap() {
    const el = canvas('typeMonthHeatmap');
    if (!el) return;
    const wrap = el.parentElement;
    const rows = safeArray(data.heatmapRows);
    if (!rows.length) {
      wrap.innerHTML = '<div class="chart-runtime-error"><strong>Belum ada data heatmap</strong><small>Belum ada kejadian pada periode yang dipilih.</small></div>';
      return;
    }
    const months = ['Jan','Feb','Mar','Apr','Mei','Jun','Jul','Agu','Sep','Okt','Nov','Des'];
    const labels = [...new Set(rows.map(r => r.label))];
    const values = rows.map(r => Number(r.total) || 0);
    const max = Math.max(1, ...values);
    const dark = palette().dark;
    const cellW = 21, cellH = 16, left = 112, top = 18, gap = 4;
    const width = left + 12 * (cellW + gap) + 4;
    const height = top + labels.length * (cellH + gap) + 20;
    const dpr = window.devicePixelRatio || 1;
    el.width = width * dpr; el.height = height * dpr;
    el.style.width = '100%'; el.style.height = '100%';
    const ctx = el.getContext('2d'); ctx.scale(dpr,dpr); ctx.clearRect(0,0,width,height);
    const lookup = new Map(rows.map(r => [`${r.label}|${r.no_bulan}`, Number(r.total)||0]));
    ctx.font = '9px Inter, sans-serif';
    labels.forEach((label,ri)=>{
      ctx.fillStyle = dark ? '#aebbd8' : '#63748b';
      ctx.textAlign='right';ctx.textBaseline='middle';
      ctx.fillText(label.length>18?label.slice(0,17)+'…':label,left-9,top+ri*(cellH+gap)+cellH/2);
      for(let m=1;m<=12;m++){
        const v=lookup.get(`${label}|${m}`)||0;
        const alpha=.12+.88*(v/max);
        ctx.fillStyle=dark?`rgba(105,126,255,${alpha})`:`rgba(224,105,58,${alpha})`;
        const x=left+(m-1)*(cellW+gap),y=top+ri*(cellH+gap);
        ctx.beginPath();ctx.roundRect(x,y,cellW,cellH,4);ctx.fill();
        if(v>0){ctx.fillStyle=dark?'#fff':'#26384f';ctx.textAlign='center';ctx.font='8px Inter,sans-serif';ctx.fillText(String(v),x+cellW/2,y+cellH/2+3);}
      }
    });
    ctx.fillStyle=dark?'#8fa0c2':'#75869b';ctx.textAlign='center';ctx.font='8px Inter,sans-serif';
    months.forEach((m,i)=>ctx.fillText(m,left+i*(cellW+gap)+cellW/2,10));
  }


  // Real kecamatan choropleth. Geometry comes from BIG's RBI administrative boundary service.
  // If the service is unreachable, retain the data-driven district ranking as a fallback.
  let districtGeoJsonPromise = null;
  const districtGeoJsonUrl = 'https://geoservices.big.go.id/rbi/rest/services/BATASWILAYAH/BATAS_KECAMATAN_AR/MapServer/0/query?where=WADMKK%3D%27Kota%20Semarang%27&outFields=WADMKC%2CWADMKK&returnGeometry=true&outSR=4326&f=geojson';

  function normalizeDistrictName(value) {
    return String(value || '').toLocaleLowerCase('id-ID')
      .replace(/^kecamatan\s+/, '').replace(/^kec\.\s*/, '')
      .replace(/[^a-z0-9]/g, '');
  }

  function loadDistrictGeometry() {
    if (!districtGeoJsonPromise) {
      districtGeoJsonPromise = fetch(districtGeoJsonUrl, { headers: { Accept: 'application/geo+json,application/json' } })
        .then(response => {
          if (!response.ok) throw new Error(`Sumber batas wilayah merespons ${response.status}`);
          return response.json();
        })
        .then(json => {
          if (!json || !Array.isArray(json.features) || !json.features.length) throw new Error('GeoJSON kecamatan tidak berisi geometri.');
          return json.features;
        });
    }
    return districtGeoJsonPromise;
  }

  function geometryRings(feature) {
    const geometry = feature && feature.geometry;
    if (!geometry || !geometry.coordinates) return [];
    if (geometry.type === 'Polygon') return geometry.coordinates;
    if (geometry.type === 'MultiPolygon') return geometry.coordinates.flat();
    return [];
  }

  function districtFeatureName(feature) {
    const props = feature.properties || {};
    return props.WADMKC || props.wadmkc || props.NAMOBJ || props.namobj || props.name || 'Kecamatan';
  }

  function districtFeaturePoints(feature) {
    const rings = geometryRings(feature);
    return rings.flatMap(ring => ring.filter(point => Array.isArray(point) && Number.isFinite(+point[0]) && Number.isFinite(+point[1])));
  }

  function districtPath(feature, project) {
    return geometryRings(feature).map(ring => {
      if (!ring.length) return '';
      return ring.map((point, index) => {
        const [x, y] = project(+point[0], +point[1]);
        return `${index ? 'L' : 'M'}${x.toFixed(2)},${y.toFixed(2)}`;
      }).join(' ') + ' Z';
    }).filter(Boolean).join(' ');
  }

  function interpolateColor(value, max, dark) {
    const stops = dark
      ? [[35,53,91],[56,82,137],[91,111,183],[151,111,183],[218,126,112]]
      : [[232,241,244],[190,220,222],[239,211,160],[234,151,108],[207,83,66]];
    const t = max > 0 ? Math.max(0, Math.min(1, value / max)) : 0;
    const scaled = t * (stops.length - 1);
    const index = Math.min(stops.length - 2, Math.floor(scaled));
    const fraction = scaled - index;
    const rgb = stops[index].map((channel, i) => Math.round(channel + (stops[index + 1][i] - channel) * fraction));
    return `rgb(${rgb.join(',')})`;
  }

  async function drawDistrictMap() {
    const el = document.getElementById('districtMap');
    if (!el) return;
    const rows = safeArray(data.mapRows);
    const metric = document.getElementById('mapMetric');
    const key = metric && metric.value === 'korban' ? 'korban' : 'kejadian';
    const values = new Map(rows.map(row => [normalizeDistrictName(row.nama), Number(row[key]) || 0]));
    const max = Math.max(1, ...[...values.values()]);
    const sourceNote = document.getElementById('mapSourceNote');
    if (!rows.length) {
      el.innerHTML = '<div class="map-empty">Belum ada data kecamatan pada periode ini.</div>';
      return;
    }
    try {
      const features = await loadDistrictGeometry();
      const allPoints = features.flatMap(districtFeaturePoints);
      if (!allPoints.length) throw new Error('Geometri batas kecamatan tidak dapat diproyeksikan.');
      const minLon = Math.min(...allPoints.map(p => p[0]));
      const maxLon = Math.max(...allPoints.map(p => p[0]));
      const minLat = Math.min(...allPoints.map(p => p[1]));
      const maxLat = Math.max(...allPoints.map(p => p[1]));
      const width = 900, height = 520, pad = 24;
      const scale = Math.min((width - pad * 2) / Math.max(.0001, maxLon - minLon), (height - pad * 2) / Math.max(.0001, maxLat - minLat));
      const usedW = (maxLon - minLon) * scale, usedH = (maxLat - minLat) * scale;
      const offsetX = (width - usedW) / 2, offsetY = (height - usedH) / 2;
      const project = (lon, lat) => [offsetX + (lon - minLon) * scale, height - offsetY - (lat - minLat) * scale];
      const dark = palette().dark;
      const matched = new Set();
      const paths = features.map(feature => {
        const name = districtFeatureName(feature);
        const normalized = normalizeDistrictName(name);
        const value = values.get(normalized) || 0;
        if (values.has(normalized)) matched.add(normalized);
        const fill = value ? interpolateColor(value, max, dark) : (dark ? '#26334f' : '#e6ebf0');
        const path = districtPath(feature, project);
        const victims = rows.find(row => normalizeDistrictName(row.nama) === normalized);
        return `<path class="district-area" d="${path}" fill="${fill}" data-name="${String(name).replace(/[&<>"']/g, '')}" data-value="${value}" data-metric="${key}" data-victims="${victims ? Number(victims.korban)||0 : 0}" tabindex="0" role="img"><title>${String(name).replace(/[&<>"']/g, '')}: ${value.toLocaleString('id-ID')} ${key === 'korban' ? 'korban' : 'kejadian'}</title></path>`;
      }).join('');
      el.innerHTML = `<svg class="district-svg-map" viewBox="0 0 ${width} ${height}" role="img" aria-label="Peta tematik persebaran ${key === 'korban' ? 'korban' : 'kejadian'} per kecamatan di Kota Semarang" preserveAspectRatio="xMidYMid meet"><g>${paths}</g></svg><div class="district-map-tooltip" aria-live="polite"></div>`;
      const tooltip = el.querySelector('.district-map-tooltip');
      const showTip = (target, event) => {
        if (!target || !target.classList.contains('district-area')) return;
        const name = target.dataset.name;
        const count = Number(target.dataset.value) || 0;
        const victims = Number(target.dataset.victims) || 0;
        tooltip.innerHTML = `<strong></strong><span></span>`;
        tooltip.querySelector('strong').textContent = name;
        tooltip.querySelector('span').textContent = `${count.toLocaleString('id-ID')} ${key === 'korban' ? 'korban' : 'kejadian'} · ${victims.toLocaleString('id-ID')} total korban`;
        const rect = el.getBoundingClientRect();
        const x = event && Number.isFinite(event.clientX) ? event.clientX - rect.left : rect.width / 2;
        const y = event && Number.isFinite(event.clientY) ? event.clientY - rect.top : rect.height / 2;
        tooltip.style.left = `${Math.max(8, Math.min(rect.width - 185, x + 10))}px`;
        tooltip.style.top = `${Math.max(8, Math.min(rect.height - 52, y + 10))}px`;
        tooltip.classList.add('is-visible');
      };
      el.querySelectorAll('.district-area').forEach(area => {
        area.addEventListener('pointerenter', event => showTip(area, event));
        area.addEventListener('pointermove', event => showTip(area, event));
        area.addEventListener('pointerleave', () => tooltip.classList.remove('is-visible'));
        area.addEventListener('focus', event => showTip(area, event));
        area.addEventListener('blur', () => tooltip.classList.remove('is-visible'));
      });
      if (sourceNote) sourceNote.textContent = `Batas kecamatan: Badan Informasi Geospasial (BIG), RBI edisi Juni 2026. ${matched.size} kecamatan cocok dengan master.wilayah.`;
      if (metric && !metric.dataset.bound) {
        metric.dataset.bound = '1';
        metric.addEventListener('change', drawDistrictMap);
      }
    } catch (error) {
      console.warn('[BPBD] Peta kecamatan tidak dapat dimuat, menampilkan ringkasan wilayah:', error);
      drawDistrictSummary();
      if (sourceNote) sourceNote.textContent = 'Peta batas kecamatan dari BIG tidak dapat dimuat. Ringkasan nilai kecamatan tetap tersedia sebagai cadangan.';
      if (metric && !metric.dataset.bound) {
        metric.dataset.bound = '1';
        metric.addEventListener('change', drawDistrictMap);
      }
    }
  }

  function drawDistrictSummary() {
    const el = document.getElementById('districtMap');
    if (!el) return;
    const rows = safeArray(data.mapRows).slice().sort((a,b)=>(Number(b.kejadian)||0)-(Number(a.kejadian)||0));
    if (!rows.length) {
      el.innerHTML = '<div class="map-empty">Belum ada data kecamatan pada periode ini.</div>';
      return;
    }
    const metric = document.getElementById('mapMetric');
    const key = metric && metric.value === 'korban' ? 'korban' : 'kejadian';
    const max = Math.max(1,...rows.map(r=>Number(r[key])||0));
    const shown = rows.slice(0,12);
    el.innerHTML = '<div class="district-summary-list">' + shown.map((r,i)=>{
      const value=Number(r[key])||0, width=Math.max(2,value/max*100);
      const name=String(r.nama||'Tidak diketahui');
      return `<div class="district-summary-row"><div class="district-summary-meta"><span class="district-summary-rank">${i+1}</span><span class="district-summary-name"></span><strong>${value.toLocaleString('id-ID')}</strong></div><div class="district-summary-track"><i style="width:${width}%"></i></div></div>`;
    }).join('') + '</div><div class="district-summary-foot">Peringkat berdasarkan ' + (key==='korban'?'jumlah korban':'jumlah kejadian') + '. Batas geometri kecamatan belum tersedia pada project.</div>';
    [...el.querySelectorAll('.district-summary-name')].forEach((node,i)=>node.textContent=String(shown[i].nama||'Tidak diketahui'));
    if(metric && !metric.dataset.bound){metric.dataset.bound='1';metric.addEventListener('change',drawDistrictSummary);}
  }

  function attachReset() {
    document.querySelectorAll('[data-target="trendChart"]').forEach(btn=>{
      btn.addEventListener('click',()=>{const chart=charts.find(c=>c.canvas&&c.canvas.id==='trendChart');if(chart&&chart.resetZoom)chart.resetZoom();});
    });
  }

  function refreshChartTheme() {
    if (!window.Chart) return;
    const p=palette();
    Chart.defaults.color=p.text;
    charts.forEach(chart=>{
      if(!chart||chart.destroyed)return;
      if(chart.options.scales)Object.values(chart.options.scales).forEach(scale=>{
        if(scale.ticks)scale.ticks.color=p.text;
        if(scale.grid)scale.grid.color=p.grid;
      });
      const legend=chart.options.plugins&&chart.options.plugins.legend;
      if(legend&&legend.labels)legend.labels.color=p.text;
      const tip=chart.options.plugins&&chart.options.plugins.tooltip;
      if(tip){tip.backgroundColor=p.tooltip;tip.titleColor=p.tooltipText;tip.bodyColor=p.tooltipText;tip.borderColor=p.grid;}
      chart.update('none');
    });
    drawHeatmap();
    drawDistrictMap();
  }

  window.addEventListener('bpbd-theme-change',refreshChartTheme);

  loadScript('https://cdn.jsdelivr.net/npm/chart.js@4.4.7/dist/chart.umd.min.js')
    .then(()=>{
      if (window.Chart) {
        return loadScript('https://cdn.jsdelivr.net/npm/chartjs-plugin-zoom@2.2.0/dist/chartjs-plugin-zoom.min.js').catch(()=>{});
      }
    })
    .then(drawCharts)
    .catch(error=>{
      console.error('[BPBD] Chart library gagal dimuat:',error);
      ['trendChart','typeChart','averageLossChart','victimStackChart','kelurahanChart','kkByTypeChart','typeFrequencyChart','typeMonthHeatmap'].forEach(id=>showError(id,error.message));
      const map=document.getElementById('districtMap');
      if(map)map.innerHTML='<div class="map-empty">Ringkasan kecamatan belum dapat dimuat.</div>';
    });
})();
