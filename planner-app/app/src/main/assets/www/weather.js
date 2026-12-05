'use strict';
/* =====================================================================
   Погода — Open-Meteo (безкоштовно, без API-ключа). Кешування 30 хв.
   S.weather = {mode:'auto'|'city', place:{name,lat,lon,admin}, auto:{name,lat,lon}}
   ===================================================================== */
const WMO = {
  0: ['☀️', 'Ясно'], 1: ['🌤', 'Переважно ясно'], 2: ['⛅', 'Мінлива хмарність'], 3: ['☁️', 'Хмарно'],
  45: ['🌫', 'Туман'], 48: ['🌫', 'Туман з інеєм'], 51: ['🌦', 'Легка мряка'], 53: ['🌦', 'Мряка'], 55: ['🌧', 'Сильна мряка'],
  56: ['🌧', 'Крижана мряка'], 57: ['🌧', 'Крижана мряка'], 61: ['🌦', 'Невеликий дощ'], 63: ['🌧', 'Дощ'], 65: ['🌧', 'Сильний дощ'],
  66: ['🌧', 'Крижаний дощ'], 67: ['🌧', 'Крижаний дощ'], 71: ['🌨', 'Невеликий сніг'], 73: ['🌨', 'Сніг'], 75: ['❄️', 'Сильний сніг'],
  77: ['🌨', 'Снігові зерна'], 80: ['🌦', 'Короткочасний дощ'], 81: ['🌧', 'Зливи'], 82: ['⛈', 'Сильні зливи'],
  85: ['🌨', 'Снігопад'], 86: ['❄️', 'Сильний снігопад'], 95: ['⛈', 'Гроза'], 96: ['⛈', 'Гроза з градом'], 99: ['⛈', 'Гроза з градом']
};
const WMO_NIGHT = { 0: '🌙', 1: '🌙', 2: '☁️', 51: '🌧', 61: '🌧', 80: '🌧' };
/** icon + text; at night sun icons become moon / clouds */
const WD_SHORT_OF = s => ['Нд', 'Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб'][parseYmd(s).getDay()];
/** лінійна іконка погоди (як у дизайні Figma) */
const wmoIc = (c, day = true) => lic(c <= 1 ? (day ? 'sun' : 'moon') : c === 2 ? 'cloud-sun' : c === 3 ? 'cloud' : c <= 48 ? 'cloud-fog' : c >= 95 ? 'cloud-lightning' : (c >= 71 && c <= 77) || c === 85 || c === 86 ? 'cloud-snow' : 'cloud-rain', 16);
const wmo = (c, day = true) => { const w = WMO[c] || ['🌡', '—']; return day || !WMO_NIGHT[c] ? w : [WMO_NIGHT[c], w[1]]; };
/** Figma WeatherArt: м'яка ілюстрація (сонце / хмара / дощ / сніг / гроза / туман / місяць) */
let wArtN = 0;
function wArt(c, day = true, cls = '') {
  const k = c <= 1 ? (day ? 'sun' : 'moon') : c === 2 ? (day ? 'part' : 'moon-c') : c === 3 ? 'cloud' : c <= 48 ? 'fog' : c >= 95 ? 'storm' : (c >= 71 && c <= 77) || c === 85 || c === 86 ? 'snow' : 'rain';
  const n = ++wArtN, cl = `url(#wc${n})`, sn = `url(#ws${n})`;
  const sun = (x, y, r) => `<g stroke="#e7bd70" stroke-width="2.5" stroke-linecap="round"><path d="M${x} ${y - r - 14}v-5m0 ${2 * r + 33}v-5m${r + 14}-${r + 14}h6M${x - r - 14} ${y}h-6m${2 * r + 34}-${r + 2} 4-4M${x - r - 10} ${y + r + 10}l-4 4m${2 * r + 20}-1 4 4M${x - r - 10} ${y - r - 10}l-4-4"/></g><circle cx="${x}" cy="${y}" r="${r}" fill="${sn}"/>`;
  const moon = (x, y) => `<path d="M${x + 14} ${y - 22}a24 24 0 1 0 18 34a20 20 0 0 1-18-34z" fill="#f1dca6"/>`;
  // симетрична пухка хмара: три «кульки» і рівний низ
  const cloud = (dx = 0, dy = 0, sc = 1) => `<g transform="translate(${dx - 4} ${dy}) scale(${sc})" fill="${cl}" filter="url(#wf${n})"><circle cx="44" cy="52" r="15"/><circle cx="64" cy="41" r="21"/><circle cx="85" cy="53" r="14"/><rect x="29" y="50" width="70" height="19" rx="9.5"/></g>`;
  // сніжинка: три рисочки через центр
  const flake = (x, y, r = 5) => `<g transform="translate(${x} ${y})"><path d="M0 -${r}V${r}M-${r * .87} -${r / 2}L${r * .87} ${r / 2}M-${r * .87} ${r / 2}L${r * .87} -${r / 2}"/></g>`;
  const drop = (x, y) => `<path d="M${x} ${y}l-3.5 9"/>`;
  const body = { sun: sun(60, 45, 24), moon: moon(60, 45), part: sun(82, 36, 16) + cloud(-8, 8), 'moon-c': moon(78, 32) + cloud(-8, 8),
    cloud: cloud(0, 0),
    fog: cloud(0, -8) + '<g stroke="#c5d2d9" stroke-width="3.2" stroke-linecap="round"><path d="M30 72h60M40 81h40"/></g>',
    rain: cloud(0, -10) + `<g stroke="#7fa8cf" stroke-width="3.2" stroke-linecap="round">${drop(45, 68) + drop(61, 72) + drop(77, 68)}</g>`,
    snow: cloud(0, -10) + `<g stroke="#a9c8e0" stroke-width="2.2" stroke-linecap="round">${flake(42, 73) + flake(60, 80) + flake(78, 73)}</g>`,
    storm: cloud(0, -10) + '<path d="M64 62l-12 15h9l-6 12 16-17h-9l6-10z" fill="#efbc63"/>' }[k];
  return `<svg class="w-art ${cls}" viewBox="0 0 120 90" role="img" aria-label="${esc(wmo(c, day)[1] || '')}"><defs><linearGradient id="wc${n}" gradientUnits="userSpaceOnUse" x1="40" y1="20" x2="70" y2="70"><stop stop-color="#fff"/><stop offset="1" stop-color="#cfdde6"/></linearGradient><filter id="wf${n}" x="-20%" y="-20%" width="140%" height="160%"><feDropShadow dx="0" dy="1.5" stdDeviation="1" flood-color="#283740" flood-opacity=".14"/></filter><linearGradient id="ws${n}" x2="0" y2="1"><stop stop-color="#ffe4a1"/><stop offset="1" stop-color="#efbc63"/></linearGradient></defs>${body}</svg>`;
}
const pad2 = n => String(n).padStart(2, '0');
const localStamp = (d = new Date()) => `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}T${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
/** day/night for a local time stamp "YYYY-MM-DDTHH:MM" using the forecast's sunrise/sunset */
function isDayAt(d, stamp) {
  const dl = d.daily || {}, i = (dl.time || []).indexOf(stamp.slice(0, 10));
  if (i >= 0 && dl.sunrise && dl.sunset) return stamp >= dl.sunrise[i] && stamp < dl.sunset[i];
  const h = d.hourly || {}, k = (h.time || []).findIndex(t => t.slice(0, 13) === stamp.slice(0, 13));
  if (k >= 0 && h.is_day) return !!h.is_day[k];
  return d.current ? !!d.current.is_day : true;
}
const CACHE_KEY = 'tanichka.weather', TTL = 30 * 60 * 1000;

const Weather = {
  loading: false, err: '', cityResults: null, cityQ: '',
  place() { return S.weather.mode === 'city' ? S.weather.place : S.weather.auto || null; },
  cache() { try { return JSON.parse(localStorage.getItem(CACHE_KEY)) || null; } catch (e) { return null; } },
  keyOf(p) { return p ? `${(+p.lat).toFixed(2)},${(+p.lon).toFixed(2)}` : ''; },
  data() { const c = this.cache(), p = this.place(); return c && p && c.key === this.keyOf(p) ? c : null; },
  stale() { const c = this.data(); return !c || Date.now() - c.ts > TTL; },
  async load(force = false) {
    const p = this.place();
    if (!p || this.loading) return;
    if (!force && !this.stale()) return;
    this.loading = true; this.err = ''; render();
    const url = `https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}`
      + '&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m,is_day'
      + '&hourly=temperature_2m,precipitation_probability,weather_code,is_day'
      + '&daily=weather_code,sunrise,sunset,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,wind_speed_10m_max'
      + '&timezone=auto&forecast_days=7&wind_speed_unit=ms';
    const r = await http('GET', url);
    this.loading = false;
    let data = null; try { data = JSON.parse(r.text); } catch (e) { }
    if (r.status === 200 && data && data.current) {
      try { localStorage.setItem(CACHE_KEY, JSON.stringify({ key: this.keyOf(p), ts: Date.now(), data })); } catch (e) { }
    } else {
      this.err = r.status === 0 ? 'Немає підключення до інтернету' : `Сервіс погоди недоступний (${r.status || 'мережа'})`;
      if (data && data.reason) this.err += `: ${data.reason}`;
    }
    render();
  },
  locate() {
    return new Promise(res => {
      if (Bridge && Bridge.getLocation) { const id = uid(); pendingCb[id] = res; Bridge.getLocation(id); return; }
      if (!navigator.geolocation) return res({ err: 'Геолокація недоступна' });
      navigator.geolocation.getCurrentPosition(p => res({ lat: p.coords.latitude, lon: p.coords.longitude, name: '' }),
        e => res({ err: e.code === 1 ? 'Доступ до геолокації не надано' : 'Не вдалося визначити місцезнаходження' }), { timeout: 15000, maximumAge: 600000 });
    });
  },
  async useAuto() {
    this.loading = true; this.err = ''; render();
    const r = await this.locate();
    this.loading = false;
    if (r.err || r.lat == null) { this.err = r.err || 'Не вдалося визначити місцезнаходження'; render(); return; }
    S.weather.mode = 'auto';
    S.weather.auto = { lat: round2(r.lat), lon: round2(r.lon), name: r.name || 'Моє місцезнаходження' };
    save(); await this.load(true);
  },
  async searchCity(q) {
    this.cityQ = q;
    if (q.trim().length < 2) { this.cityResults = null; render(); return; }
    this.cityResults = 'loading'; render();
    const r = await http('GET', `https://geocoding-api.open-meteo.com/v1/search?name=${encodeURIComponent(q.trim())}&count=8&language=uk&format=json`);
    let d = null; try { d = JSON.parse(r.text); } catch (e) { }
    if (r.status !== 200 || !d) { this.cityResults = { err: r.status === 0 ? 'Немає підключення до інтернету' : 'Пошук міст недоступний' }; }
    else this.cityResults = (d.results || []).map(x => ({ name: x.name, lat: x.latitude, lon: x.longitude, admin: [x.admin1, x.country].filter(Boolean).join(', ') }));
    render();
  },
  current(d) {
    const c = d.current, h = d.hourly, now = localStamp();
    let idx = h.time.findIndex(t => t.slice(0, 13) === now.slice(0, 13));
    if (idx < 0) idx = Math.max(0, h.time.findIndex(t => t.slice(0, 13) === c.time.slice(0, 13)));
    return { ...c, idx, day: isDayAt(d, now), prob: h.precipitation_probability ? h.precipitation_probability[idx] : null };
  },
  mini() {
    const p = this.place();
    if (!p) return `<div class="card w-mini" data-a="go" data-page="weather"><span class="ic-sq ic-weather">${lic('cloud-sun')}</span><div class="grow"><b>Погода</b><div class="small muted">Натисніть, щоб обрати місто</div></div><span class="muted">›</span></div>`;
    if (this.stale() && !this.loading && !this.err) setTimeout(() => this.load(), 0);
    const c = this.data();
    if (!c) return `<div class="card w-mini" data-a="go" data-page="weather"><div class="w-ic">${this.loading ? '⏳' : '⚠️'}</div><div class="grow"><b>${esc(p.name)}</b><div class="small muted">${this.loading ? 'Завантаження…' : esc(this.err || 'Немає даних')}</div></div></div>`;
    const cur = this.current(c.data), dl = c.data.daily;
    const deg = v => `${Math.round(v)}°`.replace('-', '−');
    const next = [1, 2, 3].filter(i => dl.time[i]).map(i => `<span class="muted">${WD_SHORT_OF(dl.time[i])}</span><span class="wd-ic">${wmoIc(dl.weather_code[i])}</span>
      <span class="wd-t"><b>${deg(dl.temperature_2m_max[i])}</b><span class="muted"> / ${deg(dl.temperature_2m_min[i])}</span></span>`).join('');
    const sign = v => (Math.round(v) > 0 ? '+' : '') + deg(v);
    const days = [1, 2, 3, 4].filter(i => dl.time[i]).map(i => `<div class="wh-d"><span class="muted">${WD_SHORT_OF(dl.time[i])}</span><span class="wh-dic">${wmoIc(dl.weather_code[i])}</span><span>${deg(dl.temperature_2m_max[i])}</span></div>`).join('');
    return `<div class="card w-home" data-a="go" data-page="weather">
      <div class="wh-top"><div class="wh-now"><div class="wh-place">${lic('map-pin', 14)}<span class="ellipsis">${esc(p.name)}</span></div>
          <div class="wh-temp">${sign(cur.temperature_2m).replace('°', '')}<sup>°</sup></div>
          <div class="small muted">${cur.apparent_temperature !== undefined ? `Відчувається як ${sign(cur.apparent_temperature)}` : `${deg(dl.temperature_2m_min[0])}…${deg(dl.temperature_2m_max[0])}`}</div></div>
        <div class="wh-art"><span class="wh-big">${wArt(cur.weather_code, cur.day)}</span><span class="small muted ellipsis">${esc(wmo(cur.weather_code, cur.day)[1] || '')}</span></div></div>
      <div class="wh-days">${days}</div></div>`;
  }
};
window.__resumeHooks.push(() => { if (Weather.place() && Weather.stale()) Weather.load(); });

function cityChooser() {
  const p = Weather.place();
  return `
    <div class="btns" style="margin-top:0"><button class="btn ${S.weather.mode === 'auto' && p ? '' : 'ghost'}" data-a="wAuto">Визначити автоматично</button></div>
    <div class="row" style="margin-top:12px;gap:8px"><input class="input grow" id="wCity" placeholder="Знайти місто" value="${esc(Weather.cityQ)}" enterkeyhint="search">
      <button class="btn btn-inline" data-a="wSearch" aria-label="Шукати">${ICONS.search.replace('<svg', '<svg width="20" height="20"')}</button></div>
    ${Weather.cityResults === 'loading' ? '<div class="small muted" style="margin-top:10px">Пошук…</div>'
    : Weather.cityResults && Weather.cityResults.err ? `<div class="small red" style="margin-top:10px">${esc(Weather.cityResults.err)}</div>`
    : Array.isArray(Weather.cityResults) ? (Weather.cityResults.length ? `<div class="list flat" style="margin-top:10px">${Weather.cityResults.map((x, i) => `<div class="item" data-a="wPick" data-i="${i}"><div class="grow"><div class="title">${esc(x.name)}</div><div class="meta">${esc(x.admin)}</div></div></div>`).join('')}</div>` : '<div class="small muted" style="margin-top:10px">Нічого не знайдено</div>') : ''}`;
}
function citySheetW() {
  const open = $('#sheetWrap').classList.contains('open') && $('#wCitySheet');
  if (open) { $('#wCitySheet').innerHTML = cityChooser(); return; }
  openSheet(`<h2>Місто</h2><div id="wCitySheet">${cityChooser()}</div>`, null, () => { Weather.cityResults = null; Weather.cityQ = ''; });
}

PAGES.weather = () => {
  const p = Weather.place(), c = Weather.data();
  if (!p) return { title: 'Погода', html: `${Weather.err ? `<div class="card"><b class="red">${esc(Weather.err)}</b></div>` : ''}${Weather.loading ? '<div class="card empty"><div class="spinner"></div>Визначаю місцезнаходження…</div>' : ''}<div class="card">${cityChooser()}</div>` };
  const actions = `<button class="icon-btn sm ${Weather.loading ? 'spin' : ''}" data-a="wRefresh" aria-label="Оновити" ${Weather.loading ? 'disabled' : ''}>${ICONS.refresh}</button>
    <button class="icon-btn sm" data-a="wCityOpen" aria-label="Змінити місто">${ICONS.pin}</button>`;
  let body = '', sub = '';
  if (c) {
    const d = c.data, cur = Weather.current(d), dl = d.daily, h = d.hourly;
    const hours = [];
    for (let i = cur.idx; i < Math.min(h.time.length, cur.idx + 24); i++) hours.push(i);
    const ago = Math.round((Date.now() - c.ts) / 60000);
    sub = `${p.name} · оновлено ${ago < 2 ? 'щойно' : ago < 60 ? ago + ' хв тому' : Math.round(ago / 60) + ' год тому'}`;
    body = `
      <div class="card w-big">
        <div class="row between" style="align-items:flex-start"><div style="min-width:0">
          <div class="wb-place ellipsis">${lic('navigation', 16)}${esc(p.name)}</div>
          <div class="wb-temp">${Math.round(cur.temperature_2m) > 0 ? '+' : ''}${Math.round(cur.temperature_2m)}°</div>
          <div class="wb-desc">${esc(wmo(cur.weather_code)[1])} · відчувається ${Math.round(cur.apparent_temperature) > 0 ? '+' : ''}${Math.round(cur.apparent_temperature)}°</div></div>
          <div class="wb-art">${wArt(cur.weather_code, cur.day)}</div></div>
        <div class="wb-stats">
          <div>${lic('wind')}<span>${String(Math.round(cur.wind_speed_10m * 10) / 10).replace('.', ',')} м/с</span></div>
          <div>${lic('droplets')}<span>${cur.relative_humidity_2m}%</span></div>
          <div>${lic('sunrise')}<span>${dl.sunrise && dl.sunrise[0] ? dl.sunrise[0].slice(11, 16) : '—'}</span></div>
        </div>
      </div>
      <h2>Найближчі дні</h2>
      <div class="card list wdays">${dl.time.map((t, i) => `<div class="wd-row"><span class="grow">${i === 0 ? 'Сьогодні' : i === 1 ? 'Завтра' : WD_FULL[parseYmd(t).getDay()].replace(/^./, x => x.toUpperCase())}</span>
          <span class="wd-ic">${wmoIc(dl.weather_code[i], true)}</span><b>${Math.round(dl.temperature_2m_max[i]) > 0 ? '+' : ''}${Math.round(dl.temperature_2m_max[i])}°</b><span class="muted">${Math.round(dl.temperature_2m_min[i]) > 0 ? '+' : ''}${Math.round(dl.temperature_2m_min[i])}°</span></div>`).join('')}</div>`;
  } else if (Weather.loading) body = '<div class="card empty"><div class="spinner"></div>Завантаження прогнозу…</div>';
  else body = `<div class="card"><b class="red">${esc(Weather.err || 'Немає даних')}</b><div class="btns"><button class="btn" data-a="wRefresh">Спробувати ще</button></div></div>`;
  return { title: 'Погода', sub, actions, html: body };
};
Object.assign(A, {
  wAuto: () => { closeSheet(); Weather.useAuto(); },
  wRefresh: async () => { await Weather.load(true); if (Weather.err && Weather.data()) toast(`${Weather.err} — показано збережені дані`); else if (!Weather.err) toast('Прогноз оновлено'); },
  wCityOpen: () => citySheetW(),
  wPick: d => {
    const x = Weather.cityResults[+d.i];
    S.weather.mode = 'city'; S.weather.place = x; Weather.cityResults = null; Weather.cityQ = ''; Weather.err = '';
    save(); closeSheet(); window.scrollTo(0, 0); Weather.load(true);
  }
});
A.wSearch = () => { const el = $('#wCity'); if (el) { el.blur(); Weather.searchCity(el.value); } };
document.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.id === 'wCity') { e.preventDefault(); A.wSearch(); } });
AFTER_RENDER.push(() => { const el = $('#wCitySheet'); if (el && $('#sheetWrap').classList.contains('open')) el.innerHTML = cityChooser(); });
