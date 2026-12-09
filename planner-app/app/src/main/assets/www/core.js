'use strict';
/* =====================================================================
   ЛАД — core: helpers, storage + migrations, router, UI primitives
   ===================================================================== */

/* ---------------- helpers ---------------- */
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));
const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 7);
const pad = n => String(n).padStart(2, '0');
const ymd = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const parseYmd = s => { const [y, m, d] = String(s).split('-').map(Number); return new Date(y, m - 1, d); };
const today = () => ymd(new Date());
const addDays = (s, n) => { const d = parseYmd(s); d.setDate(d.getDate() + n); return ymd(d); };
const diffDays = (a, b) => Math.round((parseYmd(b) - parseYmd(a)) / 86400000); // b - a
const isDate = s => { if (!/^\d{4}-\d{2}-\d{2}$/.test(s || '')) return false; const [y, m, d] = s.split('-').map(Number), t = parseYmd(s);
  return t.getFullYear() === y && t.getMonth() === m - 1 && t.getDate() === d; }; // 2026-02-31 — не дата
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const clone = o => JSON.parse(JSON.stringify(o));
const num = v => { const n = parseFloat(String(v ?? '').replace(/\s/g, '').replace(',', '.').replace(/[^\d.\-]/g, '')); return isFinite(n) ? n : 0; };
const round2 = n => Math.round(n * 100) / 100;
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
const isUrl = s => /^https?:\/\/[^\s]+\.[^\s]+/i.test(String(s || '').trim());
const money = (n, sign = false) => {
  const v = round2(n || 0);
  const s = Math.abs(v).toLocaleString('uk-UA', { minimumFractionDigits: 0, maximumFractionDigits: 2 });
  return (sign ? (v > 0 ? '+' : v < 0 ? '−' : '') : (v < 0 ? '−' : '')) + s + ' ₴';
};
const plural = (n, one, few, many) => {
  const a = Math.abs(n) % 100, b = a % 10;
  if (a > 10 && a < 20) return many;
  if (b === 1) return one;
  if (b >= 2 && b <= 4) return few;
  return many;
};
const fmtDateTime = ts => { const d = new Date(ts); return `${pad(d.getDate())}.${pad(d.getMonth() + 1)}.${d.getFullYear()} ${pad(d.getHours())}:${pad(d.getMinutes())}`; };
const domainOf = url => { try { return new URL(url).hostname.replace(/^www\./, '').toLowerCase(); } catch (e) { return ''; } };

const MONTHS = ['Січень', 'Лютий', 'Березень', 'Квітень', 'Травень', 'Червень', 'Липень', 'Серпень', 'Вересень', 'Жовтень', 'Листопад', 'Грудень'];
const MONTHS_GEN = ['січня', 'лютого', 'березня', 'квітня', 'травня', 'червня', 'липня', 'серпня', 'вересня', 'жовтня', 'листопада', 'грудня'];
const MONTHS_LOC = ['січні', 'лютому', 'березні', 'квітні', 'травні', 'червні', 'липні', 'серпні', 'вересні', 'жовтні', 'листопаді', 'грудні'];
const MONTHS_SHORT = ['січ', 'лют', 'бер', 'кві', 'тра', 'чер', 'лип', 'сер', 'вер', 'жов', 'лис', 'гру'];
const WD = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Нд'];
const WD_FULL = ['неділя', 'понеділок', 'вівторок', 'середа', 'четвер', 'пʼятниця', 'субота'];

function dateLabel(s, withWeekday = true) {
  const t = today();
  if (s === t) return 'Сьогодні';
  if (s === addDays(t, 1)) return 'Завтра';
  if (s === addDays(t, -1)) return 'Вчора';
  const d = parseYmd(s);
  let r = `${d.getDate()} ${MONTHS_GEN[d.getMonth()]}`;
  if (d.getFullYear() !== new Date().getFullYear()) r += ` ${d.getFullYear()}`;
  if (withWeekday) r += `, ${WD_FULL[d.getDay()]}`;
  return r;
}
const shortDate = s => { const d = parseYmd(s); return `${d.getDate()} ${MONTHS_GEN[d.getMonth()]}${d.getFullYear() !== new Date().getFullYear() ? ' ' + d.getFullYear() : ''}`; };

/* ---------------- icons ---------------- */
const ICONS = {
  /* лінійні іконки Lucide (icons.js) — той самий набір, що в дизайні Figma */
  home: lic('house', 22), calendar: lic('calendar-days', 22), wallet: lic('wallet', 22), cart: lic('shopping-cart', 22), bag: lic('shopping-bag', 22),
  grid: lic('ellipsis', 22), more: lic('ellipsis', 22), gear: lic('settings-2', 22), back: lic('chevron-left', 22), plus: lic('plus', 22), x: lic('x', 20),
  camera: lic('camera', 20), refresh: lic('refresh-cw', 20),
  finger: `<span class="fp-mask" aria-hidden="true"></span>`,
  backspace: lic('delete', 26), trash: lic('trash-2', 20), mic: lic('mic', 22), inbox: lic('download', 22), share: lic('upload', 22),
  ext: lic('arrow-up-right', 18), pin: lic('map-pin', 18), search: lic('search', 20), lock: lic('lock', 20),
  spark: `<svg viewBox="0 0 24 24" width="14" height="14" fill="currentColor"><path d="M12 2c.6 5.2 4.8 9.4 10 10-5.2.6-9.4 4.8-10 10-.6-5.2-4.8-9.4-10-10 5.2-.6 9.4-4.8 10-10z"/></svg>`
};
function paintIcons(root = document) {
  $$('i[data-ic]', root).forEach(i => { if (!i.firstChild) i.innerHTML = ICONS[i.dataset.ic] || ''; });
}

/* ---------------- storage + migrations ---------------- */
const KEY = 'planer.v1';           // historic key name kept so existing data is found
const SCHEMA = 3;
const DEF = {
  v: SCHEMA,
  tasks: [], events: [], tx: [], shop: [], recipes: [],
  customCats: [], budget: { total: 0, cats: {} },
  cycle: { periods: [], remind: true, remindDays: 2, hide: false },
  people: [], wishes: [], favs: [], debts: [], goals: [], bills: [], books: [], movies: [],
  prices: { city: '', stores: null, lastRun: null },
  weather: { mode: 'auto', place: null },
  settings: { model: 'gemini-2.5-flash', theme: 'auto', name: '', pin: '', bio: false, notif: true, avatar: '', tone: 'spicy' }
};

const MIGRATIONS = {
  // v1 (Мій день) → v2 (Танічка, now ЛАД): new modules, payment method, category set, key moved out of web storage
  1: d => {
    const oldOnly = { home: ['🏠', 'Дім'], phone: ['📱', 'Звʼязок'], kids: ['🧸', 'Діти'] };
    d.customCats = d.customCats || [];
    (d.tx || []).forEach(t => {
      if (!t.pay) t.pay = 'card';
      if (t.type === 'exp' && oldOnly[t.cat] && !d.customCats.some(c => c.id === t.cat))
        d.customCats.push({ id: t.cat, type: 'exp', emoji: oldOnly[t.cat][0], name: oldOnly[t.cat][1] });
    });
    if (d.settings && d.settings.apiKey) { d._legacyKey = d.settings.apiKey; delete d.settings.apiKey; }
    d.v = 2;
    return d;
  },
  // v2 → v3: product price search replaced by dish → ingredients → store comparison.
  // Kitchen history becomes saved recipes; product favourites are dropped (kept in the automatic backup).
  2: d => {
    d.recipes = d.recipes || [];
    (d.dishes || []).forEach(x => {
      if (!x || !x.dish || d.recipes.some(r => r.dish.toLowerCase() === String(x.dish).toLowerCase())) return;
      const servings = +x.servings || 2;
      d.recipes.push({
        id: x.id || uid(), dish: String(x.dish), servings, base: servings, steps: Array.isArray(x.steps) ? x.steps : [], ts: Date.now(),
        ingredients: (x.items || []).map(i => ({ id: uid(), name: String(i.name || ''), ...parseAmount(i.amount), have: false }))
      });
    });
    delete d.dishes;
    d.prices = { city: '', stores: null, lastRun: null };
    if (d.settings) delete d.settings.search;
    d.v = 3;
    return d;
  }
};

/** "500 г" / "2 шт" / "1,5 кг" / "2 ст. л." / "за смаком" → {qty, unit, grams, count} (grams = g or ml, approximate for spoons). */
function parseAmount(txt) {
  const t = String(txt || '').toLowerCase().replace(',', '.').trim();
  const m = t.match(/(\d+(?:\.\d+)?)\s*(кг|г|гр|л|мл|шт|ст\.?\s*л|ч\.?\s*л|зубч\w*|пуч\w*|склян\w*|банк\w*)?/);
  if (!m) return { qty: 0, unit: 'за смаком', grams: 0, count: 0 };
  const q = parseFloat(m[1]), u = (m[2] || 'шт').replace(/\s/g, '');
  const map = { кг: ['кг', q * 1000], г: ['г', q], гр: ['г', q], л: ['л', q * 1000], мл: ['мл', q], шт: ['шт', 0] };
  if (map[u]) return { qty: q, unit: map[u][0], grams: map[u][1], count: u === 'шт' ? q : 0 };
  if (/^ст/.test(u)) return { qty: q, unit: 'ст. л.', grams: q * 15, count: 0 };
  if (/^ч/.test(u)) return { qty: q, unit: 'ч. л.', grams: q * 5, count: 0 };
  if (/^зуб/.test(u)) return { qty: q, unit: 'зубч.', grams: q * 5, count: 0 };
  if (/^пуч/.test(u)) return { qty: q, unit: 'пучок', grams: q * 50, count: 0 };
  if (/^скл/.test(u)) return { qty: q, unit: 'склянка', grams: q * 250, count: 0 };
  return { qty: q, unit: 'шт', grams: 0, count: q };
}

function migrate(d) {
  if (!d || typeof d !== 'object') return clone(DEF);
  let v = d.v || 1;
  while (v < SCHEMA && MIGRATIONS[v]) { d = MIGRATIONS[v](d); v = d.v; }
  // fill any missing top-level structure without touching existing values
  const out = { ...clone(DEF), ...d };
  out.settings = { ...DEF.settings, ...(d.settings || {}) };
  out.budget = { ...DEF.budget, ...(d.budget || {}) };
  out.cycle = { ...DEF.cycle, ...(d.cycle || {}) };
  out.prices = { ...DEF.prices, ...(d.prices || {}) };
  out.weather = { ...DEF.weather, ...(d.weather || {}) };
  ['tasks', 'events', 'tx', 'shop', 'recipes', 'customCats', 'people', 'wishes', 'favs', 'debts', 'goals', 'bills', 'books', 'movies'].forEach(k => { if (!Array.isArray(out[k])) out[k] = []; });
  out.v = SCHEMA;
  return out;
}
function load() {
  try {
    const raw = localStorage.getItem(KEY);
    if (raw) {
      const d = JSON.parse(raw);
      if ((d.v || 1) < SCHEMA) { try { localStorage.setItem(KEY + '.backup.v' + (d.v || 1), raw); } catch (e) { } }
      return migrate(d);
    }
  } catch (e) { console.error('load failed', e); }
  return clone(DEF);
}
let S = load();
let saveTimer;
function save() {
  try { localStorage.setItem(KEY, JSON.stringify(S)); }
  catch (e) { toast('Не вдалося зберегти дані — памʼять переповнена'); }
  clearTimeout(saveTimer);
  saveTimer = setTimeout(syncReminders, 800);
}

/* ---------------- UI state + router ---------------- */
const U = { tab: 'home', stack: [], seg: {} };
const VIEWS = {};      // tab → () => html
const PAGES = {};      // page → (params) => ({title, html})
const TAB_HEADERS = {}; // tab → () => ({title (html), actions (html)}); the greeting is shown only on «Головна»
const FABS = {};       // tab|page → () => void
const A = {};          // click actions: name → (dataset, el, event)
const AFTER_RENDER = []; // hooks after every render
const TAB_ALIASES = { plans: 'home', kitchen: 'shop' }; // tabs from older versions
try { const t = localStorage.getItem('planer.tab'); if (t) U.tab = TAB_ALIASES[t] || t; } catch (e) { }

function navigate(page, p = {}) { U.stack.push({ page, p }); window.scrollTo(0, 0); render(); }
function back() { if (!U.stack.length) return false; U.stack.pop(); render(); return true; }
function go(tab) {
  U.stack = [];
  if (U.tab !== tab) { U.tab = tab; try { localStorage.setItem('planer.tab', tab); } catch (e) { } window.scrollTo(0, 0); }
  render();
}
/* підзаголовки над назвами (як у дизайні Figma) — лише текст оформлення */
const TAB_SUBS = { calendar: 'Календар', finance: 'Твій простір', shop: 'Список і ціни', more: 'Усе важливе' };
const PAGE_SUBS = { archive: 'Виконані плани', birthdays: 'Памʼятні дати', person: 'День народження', goals: 'Фокус і регулярність', goal: 'Ціль', wishes: 'Бажання й накопичення', wish: 'Хотілка',
  favs: 'Швидкий доступ', fav: 'Швидкий доступ', favNew: 'Новий продукт', weather: 'Прогноз', prices: 'Порівняння цін', recipe: 'Рецепт', priceResults: 'Де купити',
  books: 'Моя бібліотека', book: 'Книга', movies: 'Моя кінотека', movie: 'Фільм чи серіал', week: 'Твій тиждень', cycle: 'Приватне відстеження', debt: 'Борги', bills: 'Фінанси', shopDish: 'Покупки' };
/* ---------- робочий режим: увімкнений у налаштуваннях → у шапці головної перемикач 🏠/💼 ---------- */
const isWork = () => !!(S.settings.workOn && S.settings.mode === 'work');
/** план належить до відкритого режиму (без робочого режиму — усі плани) */
const inMode = t => !S.settings.workOn || !!t.w === isWork();
const modeAvatar = () => isWork() && S.settings.avatarWork ? S.settings.avatarWork : S.settings.avatar;
const modeSwHtml = () => S.settings.workOn ? `<div class="mode-sw ${isWork() ? 'work' : ''}" role="group" aria-label="Режим">
    <button class="${isWork() ? '' : 'on'}" data-a="modeSet" data-v="home" aria-label="Особисте">${lic('house', 19)}</button>
    <button class="${isWork() ? 'on' : ''}" data-a="modeSet" data-v="work" aria-label="Робота">${lic('briefcase', 19)}</button></div>` : '';
function renderHeader(title, actions, page, sub0) {
  document.body.classList.toggle('wk', isWork());
  const head = $('#top');
  if (title !== undefined) {
    const sub = sub0 || PAGE_SUBS[page] || '';
    head.innerHTML = `<button class="icon-btn back-btn" data-a="back" aria-label="Назад">${ICONS.back}</button>
      <div class="grow page-head">${sub ? `<div class="ttl-sub ellipsis">${esc(sub)}</div>` : ''}<div class="page-title ${String(title || '').length > 16 ? 'two' : 'ellipsis'}">${esc(title)}</div></div>${actions ? `<div class="head-actions">${actions}</div>` : ''}`;
    return;
  }
  if (U.tab !== 'home' && TAB_HEADERS[U.tab]) {
    const t = TAB_HEADERS[U.tab]();
    head.innerHTML = `<div class="grow">${TAB_SUBS[U.tab] ? `<div class="ttl-sub">${TAB_SUBS[U.tab]}</div>` : ''}<div class="tab-title">${t.title}</div></div>${t.actions ? `<div class="head-actions">${t.actions}</div>` : ''}`;
    return;
  }
  const h = new Date().getHours();
  const g = isWork() ? 'Робочий день' : h < 5 ? 'Доброї ночі' : h < 12 ? 'Доброго ранку' : h < 18 ? 'Доброго дня' : 'Доброго вечора';
  const d = new Date();
  const wd = WD_FULL[d.getDay()];
  head.innerHTML = `<div class="grow home-head">
      <div class="ttl-sub">${esc(S.settings.name ? g + ',' : g)}</div>${S.settings.name ? `<div class="hello">${esc(S.settings.name)}</div>` : ''}
      <div class="sub">${wd[0].toUpperCase() + wd.slice(1)}, ${d.getDate()} ${MONTHS_GEN[d.getMonth()]}</div></div>
    <div class="head-actions"><button class="icon-btn" data-a="voiceStart" aria-label="Додати голосом">${ICONS.mic}</button>${modeSwHtml()}
    ${modeAvatar() ? `<button class="head-ava ph-box" data-a="settings" aria-label="Налаштування"><img data-photo="${esc(modeAvatar())}" alt=""></button>` : `<button class="icon-btn" data-a="settings" aria-label="Налаштування">${ICONS.gear}</button>`}</div>`;
  hydratePhotos(head); // шапка оновлюється і сама (щохвилини) — фото має підвантажитись знову
}
function render() {
  if (typeof closeDayPop === 'function') closeDayPop();
  if (isWork() && (U.tab !== 'home' || U.stack.length)) { U.tab = 'home'; U.stack = []; } // робочий режим — лише задачі, нікуди більше
  const top = U.stack[U.stack.length - 1];
  let html;
  try {
    if (top) {
      const r = PAGES[top.page] ? PAGES[top.page](top.p) : null;
      if (!r) { U.stack.pop(); return render(); }
      renderHeader(r.title, r.actions, top.page, r.sub);
      html = r.html;
    } else {
      renderHeader();
      html = (VIEWS[U.tab] || VIEWS.home)();
    }
  } catch (e) {
    console.error(e);
    html = `<div class="card"><b class="red">Помилка відображення</b><div class="small muted">${esc(e.message)}</div></div>`;
  }
  $('#view').innerHTML = html;
  paintIcons($('#view'));
  hydratePhotos($('#top'));
  $$('#tabbar button').forEach(b => b.classList.toggle('on', b.dataset.tab === U.tab));
  const fab = FABS[top ? top.page : U.tab];
  const fabOn = !!fab && !(fab.visible && !fab.visible());
  /* Figma: на внутрішніх сторінках «+» живе у шапці (та сама дія data-a="fab") */
  $('#fab').classList.toggle('hidden', !fabOn); document.body.classList.toggle('has-fab', fabOn);
  const n = S.shop.filter(i => !i.bought && !i.sh).length; // лише «Мої», спільний список має свій лічильник
  $('#shopBadge').textContent = n ? String(n) : '';
  hydratePhotos($('#view'));
  document.documentElement.style.setProperty('--top-h', $('#top').offsetHeight + 'px'); // висота закріпленої шапки
  document.documentElement.style.setProperty('--tb-h', ($('#tabbar').offsetHeight || 84) + 'px'); // над панеллю — м'яке зникнення списку
  AFTER_RENDER.forEach(f => { try { f(); } catch (e) { console.error(e); } });
}
/* ---------- switcher animation: the dark pill slides to the new option, content slides in ---------- */
const SegMem = new Map();
function animateSegs(root, scope) {
  $$('.seg', root).forEach((seg, n) => {
    const btns = [...seg.children].filter(b => b.tagName === 'BUTTON'); if (!btns.length) return;
    const f = btns[0], key = scope + '|' + n + '|' + (f.dataset.a || '') + (f.dataset.group || f.dataset.key || '') + btns.length;
    const idx = btns.findIndex(b => b.classList.contains('on')), prev = SegMem.get(key);
    SegMem.set(key, idx);
    if (prev === undefined || prev === idx || idx < 0 || prev < 0 || !btns[prev]) return;
    const from = btns[prev], to = btns[idx];
    const th = document.createElement('span'); th.className = 'seg-thumb';
    const place = (b) => { th.style.top = b.offsetTop + 'px'; th.style.height = b.offsetHeight + 'px'; th.style.width = b.offsetWidth + 'px'; th.style.transform = `translateX(${b.offsetLeft}px)`; };
    from.classList.add('was'); seg.classList.add('anim');
    th.style.transition = 'none'; place(from); seg.prepend(th);
    th.getBoundingClientRect();
    requestAnimationFrame(() => { th.style.transition = ''; place(to); seg.classList.add('go'); });
    setTimeout(() => { th.remove(); from.classList.remove('was'); seg.classList.remove('anim', 'go'); }, 360);
    // content after the switcher slides in from the side of the chosen option
    const dir = idx > prev ? 'swap-r' : 'swap-l';
    let el = seg.nextElementSibling;
    for (let k = 0; el && k < 4; k++, el = el.nextElementSibling) { el.classList.remove('swap-r', 'swap-l'); void el.offsetWidth; el.classList.add(dir); }
  });
}
AFTER_RENDER.push(() => { const top = U.stack[U.stack.length - 1]; animateSegs($('#view'), top ? top.page + JSON.stringify(top.p || {}) : 'tab:' + U.tab); });

const segUI = (key, options, cls = '', def) => {
  const val = U.seg[key] || def || options[0][0];
  return `<div class="seg ${cls}">${options.map(([v, l]) => `<button data-a="useg" data-key="${key}" data-val="${v}" class="${v === val ? 'on' : ''}">${l}</button>`).join('')}</div>`;
};
const segOf = (key, def) => U.seg[key] || def;

/* ---------------- native bridge ---------------- */
const Bridge = window.AndroidBridge || null;
const pendingCb = {};
window.__httpCb = (id, status, text) => { const p = pendingCb[id]; delete pendingCb[id]; if (p) p({ status, text }); };
window.__locCb = (id, lat, lon, name, err) => { const p = pendingCb[id]; delete pendingCb[id]; if (p) p({ lat, lon, name, err }); };
window.__setInsets = (t, b) => {
  document.documentElement.style.setProperty('--sat', t + 'px');
  document.documentElement.style.setProperty('--sab', b + 'px');
};
function http(method, url, body = null, headers = null) {
  if (Bridge && Bridge.http) return new Promise(res => { const id = uid(); pendingCb[id] = res; Bridge.http(method, url, body || '', headers ? JSON.stringify(headers) : '', id); });
  const h = { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(headers || {}) };
  delete h['User-Agent']; // browsers forbid overriding it
  return fetch(url, { method, headers: h, body: body || undefined })
    .then(async r => ({ status: r.status, text: await r.text() }))
    .catch(e => ({ status: 0, text: String(e) }));
}
const DEV_KEY = 'tanichka.devkey'; // browser preview only; on Android the key lives in native storage
const Keys = {
  has: () => Bridge && Bridge.hasApiKey ? Bridge.hasApiKey() : !!localStorage.getItem(DEV_KEY),
  hint: () => Bridge && Bridge.apiKeyHint ? Bridge.apiKeyHint() : (localStorage.getItem(DEV_KEY) ? '••••' : ''),
  set: k => { if (Bridge && Bridge.setApiKey) Bridge.setApiKey(k || ''); else if (k) localStorage.setItem(DEV_KEY, k); else localStorage.removeItem(DEV_KEY); }
};
/* model is chosen automatically: the best free one first, the next on «not found / limit / overloaded» */
const GEMINI_MODELS = ['gemini-2.5-flash', 'gemini-2.5-flash-lite', 'gemini-flash-latest', 'gemini-2.0-flash'];
let geminiOk = '';   // model that answered last time in this session
let GEMINI_TIMEOUT = 30000; // per model; then the next one is tried
const GM_CACHE = 'lad.gmodels';
let geminiFound = null;
function geminiCached() { try { const c = JSON.parse(localStorage.getItem(GM_CACHE) || 'null'); if (c && Date.now() - c.t < 5 * 86400000 && c.m.length) return c.m; } catch (e) { } return null; }
/** Asks Google which models this key can use; keeps flash models, newest first. */
async function geminiDiscover() {
  if (geminiFound) return geminiFound;
  let r;
  if (Bridge && Bridge.geminiModels) r = await new Promise(res => { const id = uid(); pendingCb[id] = res; Bridge.geminiModels(id); });
  else r = await http('GET', 'https://generativelanguage.googleapis.com/v1beta/models?pageSize=200', null, { 'x-goog-api-key': localStorage.getItem(DEV_KEY) || '' });
  let m = [];
  try {
    m = (JSON.parse(r.text).models || []).filter(x => (x.supportedGenerationMethods || []).includes('generateContent'))
      .map(x => String(x.name).replace(/^models\//, '')).filter(n => /^gemini-[\d.]+-flash(-lite)?$|^gemini-flash(-lite)?-latest$/.test(n));
  } catch (e) { }
  const ver = n => { const v = n.match(/gemini-([\d.]+)/); return v ? parseFloat(v[1]) : 99; };
  m.sort((a, b) => ver(b) - ver(a) || (a.includes('lite') ? 1 : 0) - (b.includes('lite') ? 1 : 0));
  if (m.length) { geminiFound = m; try { localStorage.setItem(GM_CACHE, JSON.stringify({ t: Date.now(), m })); } catch (e) { } }
  return m;
}
function geminiRaw(body, model) {
  if (Bridge && Bridge.gemini) return new Promise(res => { const id = uid(); pendingCb[id] = res; Bridge.gemini(model, JSON.stringify(body), id); });
  const k = localStorage.getItem(DEV_KEY) || '';
  return http('POST', `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`, JSON.stringify(body), { 'x-goog-api-key': k });
}
/* ---------- Claude (платний, за бажанням): ключ теж живе лише в Android-частині ---------- */
const DEV_CLAUDE = 'lad.dev.claude';
const ClaudeKeys = {
  has: () => Bridge && Bridge.hasClaudeKey ? Bridge.hasClaudeKey() : !!localStorage.getItem(DEV_CLAUDE),
  hint: () => Bridge && Bridge.claudeKeyHint ? Bridge.claudeKeyHint() : (localStorage.getItem(DEV_CLAUDE) ? '••••' : ''),
  set: k => { if (Bridge && Bridge.setClaudeKey) Bridge.setClaudeKey(k || ''); else if (k) localStorage.setItem(DEV_CLAUDE, k); else localStorage.removeItem(DEV_CLAUDE); }
};
/* Claude Haiku 5.5 — найдешевша актуальна модель: $0,10 / 1 млн вхідних і $0,50 / 1 млн вихідних токенів
   (для запитів до 100 тис. токенів). Вебпошук — окремо, приблизно $0,01 за пошук. */
const CLAUDE_MODEL = 'claude-haiku-5-5';
const CLAUDE_PRICE = { in: 0.10 / 1e6, out: 0.50 / 1e6, search: 0.01 };
const CLAUDE_MAX_TOKENS = 1500;   // 3) стеля відповіді (включно з міркуваннями моделі)
const CLAUDE_MAX_SEARCHES = 2;    // 2) не більше двох пошуків в інтернеті за один запит

/* ---------- облік витрат і запобіжник від перевитрат ----------
   S.aiUsage = { month: 'YYYY-MM', m: {calls,in,out,search,cost}, all: {...}, balance: $ або null, balanceBase: all.cost на момент введення балансу }
   Перед кожним запитом перевіряються місячні ліміти (гроші й кількість запитів): якщо досягнуто — Claude не викликається. */
const AiUsage = {
  zero: () => ({ calls: 0, in: 0, out: 0, search: 0, cost: 0 }),
  get() {
    const u = S.aiUsage = S.aiUsage || { month: '', m: this.zero(), all: this.zero(), balance: null, balanceBase: 0 };
    const mk = today().slice(0, 7); if (u.month !== mk) { u.month = mk; u.m = this.zero(); }
    return u;
  },
  limitUsd: () => S.settings.claudeLimit === undefined ? 1 : +S.settings.claudeLimit,   // $ на місяць
  limitCalls: () => S.settings.claudeCalls === undefined ? 80 : +S.settings.claudeCalls, // запитів на місяць
  blocked() {
    const u = this.get();
    if (this.limitUsd() > 0 && u.m.cost >= this.limitUsd()) return `Місячний ліміт на Claude ($${String(this.limitUsd()).replace('.', ',')}) вичерпано.`;
    if (this.limitCalls() > 0 && u.m.calls >= this.limitCalls()) return `Місячний ліміт запитів до Claude (${this.limitCalls()}) вичерпано.`;
    if (u.balance !== null && u.balance !== undefined && this.left() <= 0.005) return 'На балансі Claude закінчились кошти.';
    return '';
  },
  add(usage) {
    const u = this.get(), x = usage || {};
    const inn = (+x.input_tokens || 0) + (+x.cache_creation_input_tokens || 0) + (+x.cache_read_input_tokens || 0), out = +x.output_tokens || 0;
    const search = +((x.server_tool_use || {}).web_search_requests) || 0;
    const cost = inn * CLAUDE_PRICE.in + out * CLAUDE_PRICE.out + search * CLAUDE_PRICE.search;
    [u.m, u.all].forEach(t => { t.calls++; t.in += inn; t.out += out; t.search += search; t.cost = Math.round((t.cost + cost) * 1e6) / 1e6; });
    save();
  },
  left() { const u = this.get(); return u.balance === null || u.balance === undefined ? null : Math.max(0, u.balance - (u.all.cost - (u.balanceBase || 0))); }
};

/** є хоч один ШІ-ключ */
/** Claude можна вимкнути, не видаляючи ключ */
const claudeOn = () => ClaudeKeys.has() && !S.settings.claudeOff;
const AI = { has: () => Keys.has() || claudeOn(), order: () => {
  const both = (S.settings.ai === 'claude' ? ['claude', 'gemini'] : ['gemini', 'claude']);
  return both.filter(p => p === 'claude' ? claudeOn() : Keys.has());
} };
/** запит у форматі Gemini → Messages API Claude */
function claudeBody(body, opts = {}) {
  const json = body.generationConfig && /json/.test(body.generationConfig.responseMimeType || '');
  const messages = (body.contents || []).map(c => ({ role: c.role === 'model' ? 'assistant' : 'user', content: (c.parts || []).map(p =>
    p.inline_data ? { type: 'image', source: { type: 'base64', media_type: p.inline_data.mime_type || 'image/jpeg', data: p.inline_data.data } } : { type: 'text', text: String(p.text || '') }) }));
  // effort «low» — менше міркувань, коротші й дешевші відповіді; без «fallbacks»: Haiku 5.5 їх не підтримує
  const out = { model: CLAUDE_MODEL, max_tokens: CLAUDE_MAX_TOKENS, output_config: { effort: 'low' }, messages };
  if (json || opts.web) out.system = 'Відповідай лише одним валідним JSON-обʼєктом, без пояснень і без ```.' + (opts.web ? ' Якщо не впевнений — спершу знайди інформацію через веб-пошук.' : '');
  // базовий вебпошук (версія з фільтрацією на Haiku недоступна); жорстка стеля — 2 пошуки на запит
  if (opts.web) out.tools = [{ type: 'web_search_20250305', name: 'web_search', max_uses: CLAUDE_MAX_SEARCHES }];
  return out;
}
function claudeRaw(b) {
  if (Bridge && Bridge.claude) return new Promise(res => { const id = uid(); pendingCb[id] = res; Bridge.claude(JSON.stringify(b), id); });
  return http('POST', 'https://api.anthropic.com/v1/messages', JSON.stringify(b), { 'x-api-key': localStorage.getItem(DEV_CLAUDE) || '', 'anthropic-version': '2026-10-21',
    'anthropic-dangerous-direct-browser-access': 'true' });
}
async function claude(body, opts = {}) {
  const stop = AiUsage.blocked(); if (stop) { const e = new Error(stop); e.status = 402; throw e; }
  const r = await Promise.race([claudeRaw(claudeBody(body, opts)), new Promise(res => setTimeout(() => res({ status: 408, text: '' }), Math.max(opts.timeout || 0, opts.web ? 90000 : 60000)))]);
  let data = null; try { data = JSON.parse(r.text); } catch (e) { }
  if (r.status === 200 && data && data.usage) AiUsage.add(data.usage); // облік токенів і вартості
  if (r.status !== 200) {
    const msg = data && data.error ? data.error.message : r.text;
    const e = new Error(r.status === 401 ? 'Ключ Claude недійсний. Перевірте його в налаштуваннях.' : r.status === 429 ? 'У ЛАД зараз забагато запитів. Спробуйте пізніше.'
      : r.status === 0 ? 'Не вдалося зʼєднатися.' : `Помилка ${r.status} ${String(msg || '').slice(0, 160)}`); e.status = r.status; throw e;
  }
  if (data.stop_reason === 'refusal') throw new Error('ЛАД не може відповісти на цей запит.');
  const texts = (data.content || []).filter(b => b.type === 'text').map(b => b.text);
  const text = (opts.web ? texts.join('') : texts.join('')).trim();
  if (!text) throw new Error('ЛАД не отримав відповіді.');
  return { text, data, provider: 'claude' };
}
/** Головний вхід для всіх функцій ЛАД: спершу обраний ШІ, а якщо він не впорався — інший (якщо є ключ).
 *  Без ключа Claude поводиться як раніше — лише Gemini з його повідомленнями про помилку. */
/* однакові запити (та сама книга, страва, фраза) тиждень беруться з памʼяті — без нового звернення до ШІ.
   Запити з фото не запамʼятовуються. */
const AIC_KEY = 'lad.aicache', AIC_TTL = 7 * 86400000, AIC_MAX = 80;
const aicKey = (body, opts) => { if ((body.contents || []).some(c => (c.parts || []).some(p => p.inline_data))) return '';
  const t = JSON.stringify([body.contents, (body.generationConfig || {}).responseMimeType || '', !!opts.web]); let h = 7; for (let i = 0; i < t.length; i++) h = h * 31 + t.charCodeAt(i) | 0; return String(h) + ':' + t.length; };
const aicRead = () => { try { return JSON.parse(localStorage.getItem(AIC_KEY) || '{}'); } catch (e) { return {}; } };
function aicGet(k) { if (!k) return null; const c = aicRead()[k]; return c && Date.now() - c.t < AIC_TTL ? c : null; }
function aicPut(k, r) {
  if (!k) return; const c = aicRead();
  c[k] = { t: Date.now(), text: r.text, src: aiSourceList(r) };
  const keys = Object.keys(c).sort((a, b) => c[b].t - c[a].t); keys.slice(AIC_MAX).forEach(x => delete c[x]);
  try { localStorage.setItem(AIC_KEY, JSON.stringify(c)); } catch (e) { }
}
/** адреси сторінок, які ШІ переглянув під час пошуку (Gemini / Claude) */
function aiSourceList(r) {
  const out = [];
  try { ((r.data.candidates || [])[0].groundingMetadata.groundingChunks || []).forEach(c => c.web && c.web.uri && out.push(c.web.uri)); } catch (e) { }
  try { (r.data.content || []).forEach(b => { if (b.type === 'web_search_tool_result' && Array.isArray(b.content)) b.content.forEach(x => x.url && out.push(x.url)); }); } catch (e) { }
  return out.slice(0, 10);
}
async function gemini(body, opts = {}) {
  const ck = opts.noCache ? '' : aicKey(body, opts), hit = aicGet(ck);
  if (hit && (!opts.accept || opts.accept(hit.text))) return { text: hit.text, data: { candidates: [{ groundingMetadata: { groundingChunks: (hit.src || []).map(u => ({ web: { uri: u } })) } }] }, cached: true };
  const r = await geminiAny(body, opts);
  if (!opts.accept || opts.accept(r.text)) aicPut(ck, r);
  return r;
}
async function geminiAny(body, opts = {}) {
  // opts.free: автоматичні дії (без натискання кнопки) ніколи не витрачають гроші на Claude
  const order = AI.order().filter(p => !opts.free || p === 'gemini');
  if (!order.length) throw new Error('Додайте ключ у Налаштуваннях → «ШІ для ЛАД».');
  let first = null, weak = null;
  for (const p of order) {
    try {
      const r = p === 'claude' ? await claude(body, opts) : await geminiOnly(body, opts);
      if (!opts.accept || opts.accept(r.text)) return r;
      weak = weak || r; // відповідь є, але порожня по суті («не знаю») — спробуємо інший ШІ
    } catch (e) { if (!first) first = e; }
  }
  if (weak) return weak;
  throw first;
}
/** Calls Gemini and returns {text, data}. Throws Error with a human message. */
async function geminiOnly(body, opts = {}) {
  if (!Keys.has()) throw new Error('Додайте ключ у Налаштуваннях → «ШІ для ЛАД».');
  const base = geminiCached() || GEMINI_MODELS;
  const pref = opts.fast ? (base.find(m => m.includes('lite')) || base[0]) : geminiOk;
  const order = pref ? [pref, ...base.filter(m => m !== pref)] : base.slice();
  const tried = new Set(); let slow = 0, discovered = false;
  let r, data = null;
  for (let i = 0; i < order.length; i++) {
    const model = order[i]; if (tried.has(model)) continue; tried.add(model);
    if (opts.fast && slow >= 2) break;
    if (opts.maxModels && tried.size > opts.maxModels) break;
    // 2.5 models «think» before answering — for recipes it only slows things down
    let b = model.startsWith('gemini-2.5') ? { ...body, generationConfig: { ...(body.generationConfig || {}), thinkingConfig: { thinkingBudget: 0 } } } : body;
    // пошук Google: з ним не можна вимагати JSON-формат — JSON просимо в самому тексті запиту
    if (opts.web) { const gc = { ...(b.generationConfig || {}) }; delete gc.responseMimeType; b = { ...b, generationConfig: gc, tools: [{ google_search: {} }] }; }
    r = await Promise.race([geminiRaw(b, model), new Promise(res => setTimeout(() => res({ status: 408, text: '' }), opts.timeout || GEMINI_TIMEOUT))]);
    data = null; try { data = JSON.parse(r.text); } catch (e) { }
    if (r.status === 200) { if (!opts.fast) geminiOk = model; break; }
    if (r.status !== 404) slow++;
    // the model names changed — ask Google which ones this key has and try those
    if (r.status === 404 && i === order.length - 1 && !discovered) { discovered = true; const found = await geminiDiscover(); found.forEach(m => { if (!tried.has(m)) order.push(m); }); continue; }
    if (![0, 404, 408, 429, 500, 503].includes(r.status) || (r.status === 0 && /UnknownHost|ENOTFOUND/i.test(r.text || ''))) break; // key/network problems: another model won't help
  }
  if (r.status !== 200) {
    const msg = data && data.error ? data.error.message : r.text;
    let err;
    if (r.status === 0) {
      const t = String(r.text || '');
      err = /UnknownHost|ENOTFOUND|Unable to resolve/i.test(t) ? 'Немає підключення до інтернету.'
        : /Timeout|timed out/i.test(t) ? 'ЛАД занадто довго думає. Спробуйте ще раз.'
        : /SSL|Certificate|handshake/i.test(t) ? 'Помилка захищеного зʼєднання. Перевірте дату й час на телефоні.'
        : `Не вдалося зʼєднатися (${t.replace(/^.*?(\w+Exception)/, '$1').slice(0, 80)}).`;
    }
    else if ((r.status === 400 && /api key/i.test(msg || '')) || r.status === 401) err = 'Ключ Gemini недійсний. Перевірте його в налаштуваннях.';
    else if (r.status === 403) err = 'Доступ заборонено (403). Перевірте ключ у розділі «ШІ для ЛАД».';
    else if (r.status === 404) err = `Для цього ключа не знайдено доступної моделі${msg ? ' (' + String(msg).slice(0, 120) + ')' : ''}. Перевірте, що ключ створено в Google AI Studio.`;
    else if (r.status === 408) err = 'ЛАД занадто довго думає. Спробуйте ще раз трохи пізніше.';
    else if (r.status === 429) err = 'У ЛАД зараз забагато запитів. Зачекайте трохи й спробуйте ще раз.';
    else if (r.status >= 500) err = 'ЛАД тимчасово не може відповісти. Спробуйте пізніше.';
    else err = `Помилка ${r.status}: ${String(msg || '').slice(0, 200)}`;
    const e = new Error(err); e.status = r.status; throw e;
  }
  const cand = data && data.candidates && data.candidates[0];
  const text = cand && cand.content && cand.content.parts ? cand.content.parts.map(p => p.text || '').join('') : '';
  if (!text) throw new Error('ЛАД не отримав відповіді. Спробуйте ще раз.');
  return { text, data, cand };
}
function extractJson(text) {
  const t = String(text || '').replace(/```json|```/gi, '').trim();
  const a = t.indexOf('{'), b = t.lastIndexOf('}');
  if (a < 0 || b < a) throw new Error('Не вдалося розібрати відповідь');
  return JSON.parse(t.slice(a, b + 1));
}
function openUrl(url) {
  if (!isUrl(url)) { toast('Некоректне посилання'); return; }
  if (Bridge && Bridge.openUrl) Bridge.openUrl(url); else window.open(url, '_blank', 'noopener');
}

/* ---------------- theme ---------------- */
const mq = window.matchMedia ? matchMedia('(prefers-color-scheme: dark)') : null;
function applyTheme() {
  const t = S.settings.theme;
  const dark = t === 'dark' || (t === 'auto' && mq && mq.matches);
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  if (Bridge && Bridge.setTheme) Bridge.setTheme(dark, dark ? '#0b0b0d' : '#e6f0fb');
}
if (mq && mq.addEventListener) mq.addEventListener('change', applyTheme);
/** шрифт: 'sys' — системний (за замовчуванням), 'eu' — e-Ukraine */
function applyFont() { document.documentElement.classList.toggle('font-eu', S.settings.font === 'eu'); }

/* ---------------- photos (IndexedDB) ---------------- */
const Photos = (() => {
  let dbp = null; const cache = new Map();
  const db = () => dbp || (dbp = new Promise((res, rej) => {
    const r = indexedDB.open('tanichka-photos', 1);
    r.onupgradeneeded = () => r.result.createObjectStore('p');
    r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error);
  }));
  const tx = async (mode, fn) => { const d = await db(); return new Promise((res, rej) => { const t = d.transaction('p', mode); const st = t.objectStore('p'); const r = fn(st); t.oncomplete = () => res(r && r.result); t.onerror = () => rej(t.error); }); };
  return {
    async put(dataUrl) { const id = 'ph_' + uid(); await tx('readwrite', s => s.put(dataUrl, id)); cache.set(id, dataUrl); return id; },
    peek(id) { return cache.get(id) || null; },
    async get(id) { if (!id) return null; if (cache.has(id)) return cache.get(id); const v = await tx('readonly', s => s.get(id)); if (v) cache.set(id, v); return v || null; },
    async del(id) { if (!id) return; cache.delete(id); try { await tx('readwrite', s => s.delete(id)); } catch (e) { } },
    async all() { const d = await db(); return new Promise(res => { const out = {}; const t = d.transaction('p', 'readonly'); const c = t.objectStore('p').openCursor(); c.onsuccess = () => { const cur = c.result; if (cur) { out[cur.key] = cur.value; cur.continue(); } else res(out); }; }); },
    async clear() { cache.clear(); await tx('readwrite', s => s.clear()); }
  };
})();
function hydratePhotos(root) {
  $$('img[data-photo]', root).forEach(async img => {
    const c = Photos.peek(img.dataset.photo); if (c) { img.src = c; return; } // без блимання
    let v = await Photos.get(img.dataset.photo).catch(() => null);
    if (!v && img.isConnected) { await new Promise(r => setTimeout(r, 600)); v = await Photos.get(img.dataset.photo).catch(() => null); } // база ще відкривається після запуску
    if (v) img.src = v; else img.closest('.ph-box') && img.closest('.ph-box').classList.add('ph-missing');
  });
}
/** Opens the system picker (gallery / camera), downscales and stores the image. Resolves to photo id or null. */
/** Невеликий редактор: тягнути — зсунути, двома пальцями або повзунком — збільшити.
 *  shape: 'round' (аватар) | 'square' (товар; можна зменшити, щоб влізло цілим — поля білі). → data:URL або null */
function fitPhoto(src, shape = 'square') {
  return new Promise(resolve => {
    const im = new Image();
    im.onload = () => {
      const w = im.naturalWidth, h = im.naturalHeight, F = Math.min(window.innerWidth - 76, 320); // поля екрана + вікна
      const cover = Math.max(F / w, F / h), contain = Math.min(F / w, F / h);
      const smin = shape === 'round' ? cover : contain, smax = cover * 4;
      let s = shape === 'round' ? cover : contain, ox = 0, oy = 0;
      const el = document.createElement('div'); el.className = 'fit-wrap';
      el.innerHTML = `<div class="fit-box"><b class="fit-t">Припасуйте фото</b>
        <div class="fit-frame ${shape}" style="width:${F}px;height:${F}px"><img alt=""></div>
        <div class="fit-zoom">${lic('zoom-out', 18) || '−'}<input type="range" min="0" max="1000" value="0" aria-label="Масштаб">${lic('zoom-in', 18) || '+'}</div>
        <div class="small muted fit-hint">Тягніть фото, щоб зсунути${shape === 'square' ? ' · зменшіть, щоб товар влізло цілим' : ''}</div>
        <div class="btns two"><button class="btn ghost" data-c="no">Скасувати</button><button class="btn" data-c="ok">Готово</button></div></div>`;
      document.body.appendChild(el);
      const img = el.querySelector('img'), rng = el.querySelector('input'), frame = el.querySelector('.fit-frame');
      img.src = src;
      const clamp2 = () => { const mx = Math.abs(w * s - F) / 2, my = Math.abs(h * s - F) / 2; ox = clamp(ox, -mx, mx); oy = clamp(oy, -my, my); };
      const paint = () => { clamp2(); img.style.width = w * s + 'px'; img.style.height = h * s + 'px'; img.style.left = (F - w * s) / 2 + ox + 'px'; img.style.top = (F - h * s) / 2 + oy + 'px'; rng.value = Math.round((s - smin) / (smax - smin) * 1000); };
      const zoomTo = v => { s = clamp(v, smin, smax); paint(); };
      rng.addEventListener('input', () => zoomTo(smin + (smax - smin) * rng.value / 1000));
      const pts = new Map(); let last = null;
      const dist = () => { const [a, b] = [...pts.values()]; return Math.hypot(a.x - b.x, a.y - b.y); };
      frame.addEventListener('pointerdown', e => { frame.setPointerCapture(e.pointerId); pts.set(e.pointerId, { x: e.clientX, y: e.clientY }); last = pts.size === 2 ? { d: dist(), s } : null; });
      frame.addEventListener('pointermove', e => {
        const p = pts.get(e.pointerId); if (!p) return;
        if (pts.size === 1) { ox += e.clientX - p.x; oy += e.clientY - p.y; }
        pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
        if (pts.size === 2 && last) zoomTo(last.s * dist() / last.d); else paint();
      });
      const up = e => { pts.delete(e.pointerId); last = null; };
      frame.addEventListener('pointerup', up); frame.addEventListener('pointercancel', up);
      frame.addEventListener('wheel', e => { e.preventDefault(); zoomTo(s * (e.deltaY < 0 ? 1.08 : 0.93)); }, { passive: false });
      const end = v => { el.remove(); resolve(v); };
      el.querySelector('[data-c=no]').onclick = () => end(null);
      el.querySelector('[data-c=ok]').onclick = () => {
        const O = 720, k = O / F, c = document.createElement('canvas'); c.width = O; c.height = O;
        const x = c.getContext('2d'); x.fillStyle = '#fff'; x.fillRect(0, 0, O, O);
        x.drawImage(im, ((F - w * s) / 2 + ox) * k, ((F - h * s) / 2 + oy) * k, w * s * k, h * s * k);
        end(c.toDataURL('image/jpeg', 0.86));
      };
      paint();
    };
    im.onerror = () => resolve(null);
    im.src = src;
  });
}
function pickPhoto(maxSide = 900, crop = '') {
  return new Promise(resolve => {
    const inp = document.createElement('input');
    inp.type = 'file'; inp.accept = 'image/*';
    inp.onchange = () => {
      const f = inp.files && inp.files[0];
      if (!f) return resolve(null);
      if (!/^image\//.test(f.type)) { toast('Оберіть зображення'); return resolve(null); }
      if (f.size > 25 * 1024 * 1024) { toast('Файл завеликий'); return resolve(null); }
      const url = URL.createObjectURL(f);
      const im = new Image();
      im.onload = async () => {
        const k = Math.min(1, maxSide / Math.max(im.width, im.height));
        const c = document.createElement('canvas');
        c.width = Math.round(im.width * k); c.height = Math.round(im.height * k);
        c.getContext('2d').drawImage(im, 0, 0, c.width, c.height);
        URL.revokeObjectURL(url);
        let data = c.toDataURL('image/jpeg', 0.8);
        if (crop) { data = await fitPhoto(data, crop); if (!data) return resolve(null); } // одразу припасувати
        try { resolve(await Photos.put(data)); }
        catch (e) { toast('Не вдалося зберегти фото'); resolve(null); }
      };
      im.onerror = () => { URL.revokeObjectURL(url); toast('Не вдалося відкрити зображення'); resolve(null); };
      im.src = url;
    };
    inp.click();
  });
}
/** Photo field used inside sheets: <div class="ph-field" data-photo-field="id"> */
const photoField = (id, label = 'Додати фото') => `
  <div class="ph-field" id="phField" data-val="${esc(id || '')}">
    ${id ? `<div class="ph-box"><img data-photo="${esc(id)}" alt=""></div>` : ''}
    <button class="chip ph-chip" data-a="phPick">${lic('camera', 18)}<span>${id ? 'Змінити фото' : label}</span></button>
    ${id ? `<button class="chip" data-a="phRemove">Прибрати</button>` : ''}
  </div>`;
const photoVal = root => { const f = $('#phField', root); return f ? f.dataset.val || '' : ''; };
Object.assign(A, {
  phPick: async () => {
    const f = $('#phField'); if (!f) return;
    const id = await pickPhoto(f.closest('[data-receipt]') ? 1400 : 900);
    if (!id) return;
    f.outerHTML = photoField(id);
    hydratePhotos($('#sheetBody'));
  },
  phRemove: () => { const f = $('#phField'); if (f) f.outerHTML = photoField(''); }
});

/* ---------------- UI primitives ---------------- */
let toastT;
function toast(msg) {
  const t = $('#toast'); t.textContent = msg; t.classList.add('show');
  clearTimeout(toastT); toastT = setTimeout(() => t.classList.remove('show'), 2600);
}
let sheetOnClose = null;
let sheetGen = 0; // лічильник відкриттів вікна — щоб відкладене закриття не закрило вже нове вікно
function openSheet(html, onMount, onClose) {
  sheetGen++; window.__okBtn = null;
  if (sheetOnClose) { const f = sheetOnClose; sheetOnClose = null; f(); }
  $('#sheetWrap').classList.remove('as-modal');
  $('#sheetBody').innerHTML = html;
  paintIcons($('#sheetBody'));
  hydratePhotos($('#sheetBody'));
  $('#sheet').scrollTop = 0;
  $('#sheetWrap').classList.add('open');
  sheetOnClose = onClose || null;
  if (typeof enhancePickers === 'function') enhancePickers($('#sheetBody'));
  animateSegs($('#sheetBody'), 'sheet:' + (($('#sheetBody h2') || {}).textContent || ''));
  if (onMount) onMount($('#sheetBody'));
}
function closeSheet() {
  // щойно натиснули «Додати/Зберегти» — спершу показуємо галочку, вікно закриваємо після неї
  const ob = window.__okBtn;
  if (ob && ob.isConnected && $('#sheetWrap').classList.contains('open')) {
    const left = OK_MS - (Date.now() - window.__okAt);
    if (left > 0) { window.__okBtn = null; const g = sheetGen; setTimeout(() => { if (g === sheetGen) closeSheet(); }, left); return true; }
  }
  window.__okBtn = null;
  const ce = $('#catEdit'); if (ce) ce.remove(); // віконце категорії не лишається висіти без форми
  if (!$('#sheetWrap').classList.contains('open')) return false;
  $('#sheetWrap').classList.remove('open');
  if (document.activeElement) document.activeElement.blur();
  const f = sheetOnClose; sheetOnClose = null; if (f) f();
  return true;
}
/** Replacement for window.confirm (which does nothing inside a WebView). */
function ask({ title, text = '', ok = 'Так', cancel = 'Скасувати', danger = false }) {
  return new Promise(resolve => {
    let done = false;
    const finish = v => { if (done) return; done = true; resolve(v); };
    openSheet(`<h2>${esc(title)}</h2>${text ? `<div class="muted" style="line-height:1.45;margin-top:-6px">${esc(text)}</div>` : ''}
      <div class="btns two"><button class="btn ghost" data-a="askNo">${esc(cancel)}</button>
      <button class="btn ${danger ? 'danger solid' : ''}" data-a="askYes">${esc(ok)}</button></div>`,
      r => { r.__ask = finish; }, () => finish(false));
  });
}
/** Asks for a number. Resolves to number or null. */
function askNumber({ title, label = 'Сума, ₴', value = '', hint = '', ok = 'Зберегти', allowNegative = false, allowZero = false }) {
  return new Promise(resolve => {
    let done = false;
    const finish = v => { if (done) return; done = true; resolve(v); };
    openSheet(`<h2>${esc(title)}</h2>${hint ? `<div class="small muted" style="margin:-8px 0 12px">${hint}</div>` : ''}
      <div class="field"><label>${esc(label)}</label><input class="input big" id="askNum" inputmode="decimal" value="${esc(value)}" placeholder="0"></div>
      <div class="btns"><button class="btn" data-a="askNumOk">${esc(ok)}</button></div>`,
      r => { r.__askNum = finish; r.__neg = allowNegative; r.__zero = allowZero; setTimeout(() => $('#askNum', r)?.focus(), 300); }, () => finish(null));
  });
}
Object.assign(A, {
  askYes: () => { const f = $('#sheetBody').__ask; $('#sheetBody').__ask = null; f && f(true); closeSheet(); },
  askNo: () => closeSheet(),
  askNumOk: () => {
    const r = $('#sheetBody'); const raw = $('#askNum', r).value;
    const v = num(raw);
    if (!raw.trim() || (!r.__zero && v === 0) || (!r.__neg && v < 0)) { toast('Введіть суму'); return; }
    if (Math.abs(v) > 1e9) { toast('Занадто велика сума'); return; }
    const f = r.__askNum; r.__askNum = null; f && f(round2(v)); closeSheet();
  }
});
const MALE_A = ['микола', 'ілля', 'сава', 'кузьма', 'лука', 'хома', 'фома', 'ніколя', 'савва', 'гаврила', 'данила', 'михайло'];
function userGender() {
  const g = S.settings && S.settings.gender; if (g === 'm' || g === 'f') return g;
  const n = String((S.settings && S.settings.name) || '').trim().toLowerCase().split(/\s+/)[0];
  return n && /[ая]$/.test(n) && !MALE_A.includes(n) ? 'f' : 'm';
}
/** G('виконав', 'виконала') — text for him / her */
const G = (m, f) => userGender() === 'f' ? f : m;
const SEG_HOOKS = {};  // in-sheet segmented group → (value) => void
const USEG_HOOKS = {}; // page-level segmented key → (value) => true to cancel default re-render
const segVal = (root, group) => { const b = $(`[data-group="${group}"].on`, root); return b ? b.dataset.val : null; };
const seg = (group, options, val, cls = 'flat') =>
  `<div class="seg ${cls}">${options.map(([v, l]) => `<button data-a="seg" data-group="${group}" data-val="${v}" class="${String(v) === String(val) ? 'on' : ''}">${l}</button>`).join('')}</div>`;
/** Compact pill that opens a product page in the browser */
const goLink = url => `<button class="go-link" data-a="openLink" data-url="${esc(url)}" aria-label="Відкрити товар у магазині">${ICONS.ext}</button>`;
const toggleHtml = (id, on) => `<button class="toggle ${on ? 'on' : ''}" data-a="toggle" id="${id}"></button>`;
const progressBar = (pct, color) => `<div class="progress"><div style="width:${clamp(pct, 0, 100)}%;${color ? 'background:' + color : ''}"></div></div>`;
/* порожній стан як у Figma: квадрат з іконкою, заголовок, пояснення, темна кнопка */
const emptyCard = (icon, text, btn, title) => `<div class="card empty-state"><span class="ic-sq">${typeof LUCIDE !== 'undefined' && LUCIDE[icon] ? lic(icon, 28) : `<span class="big">${icon}</span>`}</span>${title ? `<b>${title}</b>` : ''}<div>${text}</div>${btn ? `<button class="btn sm ink" ${btn.attrs}>${btn.label.replace(/^\+\s*/, '')}</button>` : ''}</div>`;

/** Validates a sheet field; shows a toast and focuses the field on error. */
function invalid(id, msg) { okUndo(); toast(msg); const el = document.getElementById(id); if (el) { el.classList.add('err'); el.focus(); setTimeout(() => el.classList.remove('err'), 1500); } return true; }

/* ---------------- repeating plans/events ---------------- */
const REPEAT_SHORT = { day: 'щодня', week: 'щотижня', month: 'щомісяця', half: 'раз на пів року', year: 'щороку' };
function addMonthsYmd(s, n) {
  const d = parseYmd(s), day = d.getDate();
  const t = new Date(d.getFullYear(), d.getMonth() + n, 1);
  const last = new Date(t.getFullYear(), t.getMonth() + 1, 0).getDate();
  t.setDate(Math.min(day, last)); return ymd(t);
}
/** next date of a repeating item after `s` */
function nextRepeat(s, rep) {
  if (rep === 'day') return addDays(s, 1);
  if (rep === 'week') return addDays(s, 7);
  if (rep === 'month') return addMonthsYmd(s, 1);
  if (rep === 'half') return addMonthsYmd(s, 6);
  if (rep === 'year') return addMonthsYmd(s, 12);
  return s;
}
/** does an item starting on `start` and repeating `rep` fall on `date`? */
function repeatsOn(start, rep, date) {
  if (!start || date < start) return false;
  if (!rep) return date === start;
  if (rep === 'day') return true;
  if (rep === 'week') return diffDays(start, date) % 7 === 0;
  const a = parseYmd(start), b = parseYmd(date);
  const months = (b.getFullYear() - a.getFullYear()) * 12 + b.getMonth() - a.getMonth();
  const step = rep === 'month' ? 1 : rep === 'half' ? 6 : 12;
  if (months % step) return false;
  return addMonthsYmd(start, months) === date;
}
/** «Повторювати» switch + how often (day / week / month / half a year / year) */
const repeatChips = (val = '', kind = 'task') => `<div class="rep-box">
    <div class="switch"><div><b>Повторювати</b><div class="small muted">${kind === 'event' ? 'Подія зʼявлятиметься в календарі регулярно' : 'Після виконання перенесеться на наступний раз'}</div></div>
      <button class="toggle ${val ? 'on' : ''}" data-a="repToggle" id="repOn"></button></div>
    <div id="repSeg" class="field" ${val ? '' : 'style="display:none"'}>${seg('rep', [['day', 'День'], ['week', 'Тиждень'], ['month', 'Місяць'], ['half', 'Пів року'], ['year', 'Рік']], val || 'week', 'flat seg-sm')}</div></div>`;
const repVal = root => { const t = $('#repOn', root); return t && t.classList.contains('on') ? (segVal(root, 'rep') || 'week') : ''; };
A.repToggle = (d, el) => { el.classList.toggle('on'); const s = $('#repSeg'); if (s) s.style.display = el.classList.contains('on') ? '' : 'none'; };

/* ---------------- share any record ---------------- */
function shareText(text) {
  text = String(text || '').trim(); if (!text) return;
  try { if (Bridge && Bridge.share) { Bridge.share(text); return; } } catch (e) { }
  if (navigator.share) { navigator.share({ text }).catch(() => { }); return; }
  if (navigator.clipboard) navigator.clipboard.writeText(text).then(() => toast('Скопійовано — вставте в месенджер'), () => toast(text));
  else toast(text);
}
const shareBtn = (action, id, extra = '') => `<button class="icon-btn" data-a="${action}" data-id="${id}" ${extra} aria-label="Поділитися">${ICONS.share}</button>`;

/* ---------------- reminders (local notifications) ---------------- */
const REMINDER_PROVIDERS = []; // () => [{id, at(ms), title, text}]
function at9(dateStr, hour = 9) { const d = parseYmd(dateStr); d.setHours(hour, 0, 0, 0); return d.getTime(); }
/** день у тексті нагадування: «Сьогодні / Завтра / 9 грудня…» рахує телефон у момент показу, а не при збереженні
 *  (нагадування могло прийти пізніше — тихий режим, енергозбереження). Поза Android — звичайна дата. */
const remDay = date => `{{day:${date}}}`;
const remDayText = (text, now = new Date()) => String(text || '').replace(/\{\{day:(\d{4}-\d{2}-\d{2})\}\}/g, (m, d) => {
  const k = Math.round((parseYmd(d) - parseYmd(ymd(now))) / 864e5);
  return k === 0 ? 'Сьогодні' : k === 1 ? 'Завтра' : k === -1 ? 'Вчора' : (() => { const x = parseYmd(d); return `${x.getDate()} ${MONTHS_GEN[x.getMonth()]}, ${WD_FULL[x.getDay()]}`; })();
});
function syncReminders() {
  if (!Bridge || !Bridge.setReminders) return;
  let list = [];
  if (S.settings.notif) {
    REMINDER_PROVIDERS.forEach(f => { try { list = list.concat(f()); } catch (e) { console.error(e); } });
    const now = Date.now(), horizon = now + 120 * 86400000;
    list = list.filter(r => r.at > now && r.at < horizon).sort((a, b) => a.at - b.at);
    // місць у телефоні — 300: спершу всі звичайні нагадування, а щогодинні повтори цілей (nag) — лише на вільні місця
    const main = list.filter(r => !r.nag).slice(0, 300), extra = list.filter(r => r.nag).slice(0, 300 - main.length);
    list = main.concat(extra).sort((a, b) => a.at - b.at);
  }
  Bridge.setReminders(JSON.stringify(list));
}
function ensureNotifPermission() {
  if (Bridge && Bridge.notificationsAllowed && !Bridge.notificationsAllowed()) Bridge.requestNotifications();
}
window.__notifPerm = ok => { if (!ok) toast('Сповіщення вимкнені — нагадування не зʼявлятимуться'); };

/* ЛАД sign (launcher icon): one continuous line */
const LAD_SIGN = `<svg viewBox="190 340 640 340" aria-hidden="true"><path d="M222,640 L264.7,419.2 A36,36 0 0,1 335.4,419.7 L369.6,610.3 A36,36 0 0,0 440.4,610.3 L474.6,419.7 A36,36 0 0,1 545.4,419.7 L579.6,610.3 A36,36 0 0,0 650.4,610.3 L684.6,419.7 A36,36 0 0,1 755.3,418.9 L800,640 L700,640 M505,527 L562,527" fill="none" stroke="#000" stroke-width="40" stroke-linecap="round" stroke-linejoin="round"/></svg>`;

/* launcher icons (activity-alias in the manifest): id, name, background, line */
const APP_ICONS = [['black', 'Чорний', '#1C1C1E', '#FFF'], ['olive', 'Оливковий', '#C4C17C', '#000'], ['terra', 'Теракотовий', '#D0694A', '#000'], ['yellow', 'Жовтий', '#FDD935', '#1B0A3F'], ['white', 'Білий', '#FFFFFF', '#000']];
const curIcon = () => { try { return (Bridge && Bridge.getIcon && Bridge.getIcon()) || 'black'; } catch (e) { return 'black'; } };

/* ---------------- Biometrics (fingerprint / face via system prompt) ---------------- */
const Bio = {
  code: 0, // код останньої помилки: 5 — система закрила вікно (застосунок втратив фокус), 10/13 — скасував користувач
  available() { try { return !!(Bridge && Bridge.canBiometric && Bridge.canBiometric()); } catch (e) { return false; } },
  focused() { try { return !Bridge || !Bridge.hasFocus || !!Bridge.hasFocus(); } catch (e) { return true; } },
  ask(title) {
    return new Promise(res => {
      if (!this.available()) return res(false);
      // запобіжник: якщо відповідь від системи загубилась — не зависаємо назавжди
      const t = setTimeout(() => { if (window.__bioCb === cb) { window.__bioCb = null; this.code = -2; res(false); } }, 90000);
      const cb = (ok, cancelled, code) => { clearTimeout(t); window.__bioCb = null; this.code = ok ? 0 : (code == null ? -1 : +code); res(!!ok); };
      window.__bioCb = cb;
      Bridge.biometric(title || 'ЛАД');
    });
  }
};
/* відбиток прийшов, коли JS уже не чекав відповіді — все одно відкриваємо */
window.__bioOk = () => { if (Lock.locked && Lock.mode === 'unlock') Lock.hide(); };

/* ---------------- PIN lock ---------------- */
async function hashPin(pin) {
  try {
    if (window.crypto && crypto.subtle) {
      const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode('tanichka:' + pin));
      return 'sha:' + Array.from(new Uint8Array(buf)).map(b => b.toString(16).padStart(2, '0')).join('');
    }
  } catch (e) { }
  let h = 5381; for (const c of 'tanichka:' + pin) h = ((h << 5) + h + c.charCodeAt(0)) >>> 0;
  return 'djb:' + h.toString(16);
}
const Lock = {
  entered: '', locked: false, pausedAt: 0, mode: 'unlock', first: '', resolve: null,
  show(mode = 'unlock', resolve = null) {
    this.mode = mode; this.entered = ''; this.first = ''; this.resolve = resolve; this.locked = mode === 'unlock';
    $('#lock').classList.add('show'); this.draw();
    if (this.locked && this.bioOn()) { this.bioRetry = 0; this.bioWant = true; setTimeout(() => this.bio(true), 250); }
  },
  bioOn() { return !!(S.settings.bio && Bio.available()); },
  /** auto — сам застосунок показує вікно (а не натиск на кнопку): чекаємо, доки вікно застосунку отримає фокус */
  bio(auto) {
    if (!this.locked || this.bioBusy) return;
    if (auto && !Bio.focused()) { this.bioWant = true; return; } // покажемо в __onFocus
    this.bioWant = false; this.bioBusy = true;
    Bio.ask('Розблокувати ЛАД').then(ok => {
      this.bioBusy = false;
      if (ok) { if (this.locked) this.hide(); return; }
      // система сама закрила вікно (застосунок ще відкривався / втратив фокус) — пробуємо ще раз, без натиску на значок
      if (this.locked && ![10, 13, 7, 9, 11, 12, -1].includes(Bio.code) && (this.bioRetry || 0) < 2) {
        this.bioRetry = (this.bioRetry || 0) + 1; this.bioWant = true;
        setTimeout(() => { if (this.bioWant) this.bio(true); }, 500);
      }
    });
  },
  hide() { $('#lock').classList.remove('show'); this.locked = false; if (window.__afterUnlock) { const f = window.__afterUnlock; window.__afterUnlock = null; setTimeout(f, 50); } },
  title() { return this.mode === 'unlock' ? 'Введіть PIN-код' : this.first ? 'Повторіть PIN-код' : 'Новий PIN-код (4 цифри)'; },
  draw(err = '') {
    const name = S.settings.name, unlock = this.mode === 'unlock';
    const head = unlock && S.settings.avatar
      ? `<div class="lk-ava ph-box"><img data-photo="${esc(S.settings.avatar)}" alt=""></div>`
      : '';
    const keys = [1, 2, 3, 4, 5, 6, 7, 8, 9].map(n => `<button data-a="pinKey" data-k="${n}">${n}</button>`).join('');
    const left = unlock ? (this.bioOn() ? `<button data-a="pinBio" class="kp-icon kp-bio" aria-label="Біометрія">${ICONS.finger}</button>` : '<span></span>')
      : '<button data-a="pinCancel" class="kp-icon kp-text">Скасувати</button>';
    $('#lock').innerHTML = `<div class="lock-in">
      ${head}
      <div class="lock-title">${unlock ? (name ? `Привіт, ${esc(name)}` : 'Привіт!') : this.title()}</div>
      <div class="lock-sub">${unlock ? (this.bioOn() ? 'Введіть PIN-код або відбиток пальця' : 'Введіть PIN-код') : this.first ? 'Ще раз для підтвердження' : 'Його запитуватимемо при вході'}</div>
      <div class="pin-dots ${err ? 'err' : ''}">${[0, 1, 2, 3].map(i => `<i class="${i < this.entered.length ? 'on' : ''}"></i>`).join('')}</div>
      <div class="lock-err">${err}</div>
      <div class="keypad">${keys}${left}
        <button data-a="pinKey" data-k="0">0</button><button data-a="pinKey" data-k="del" class="kp-icon" aria-label="Стерти">${ICONS.backspace}</button></div></div>`;
    if (unlock && S.settings.avatar) hydratePhotos($('#lock'));
  },
  async key(k) {
    if (k === 'del') { this.entered = this.entered.slice(0, -1); return this.draw(); }
    if (this.entered.length >= 4) return;
    this.entered += k; this.draw();
    if (this.entered.length < 4) return;
    if (this.mode === 'unlock') {
      if (await hashPin(this.entered) === S.settings.pin) this.hide();
      else { this.entered = ''; setTimeout(() => this.draw('Невірний PIN'), 120); }
    } else if (!this.first) { this.first = this.entered; this.entered = ''; setTimeout(() => this.draw(), 120); }
    else if (this.first === this.entered) { S.settings.pin = await hashPin(this.entered); save(); LockNative.sync(); this.hide(); toast('PIN-код встановлено'); this.resolve && this.resolve(true); }
    else { this.first = ''; this.entered = ''; setTimeout(() => this.draw('Коди не збігаються'), 120); }
  }
};
Object.assign(A, {
  pinKey: d => Lock.key(d.k),
  pinBio: () => { Lock.bioRetry = 0; Lock.bio(); },
  pinCancel: () => { Lock.hide(); Lock.resolve && Lock.resolve(false); }
});
window.__onPause = () => { Lock.pausedAt = Date.now(); };
/* native side keeps a solid cover over the app until the lock is drawn */
const LockNative = {
  sync() { try { Bridge && Bridge.setLock && Bridge.setLock(!!S.settings.pin); } catch (e) { } },
  ready() { requestAnimationFrame(() => requestAnimationFrame(() => { try { Bridge && Bridge.lockReady && Bridge.lockReady(); } catch (e) { } })); }
};
window.__onResume = () => {
  if (S.settings.pin && !Lock.locked && Lock.pausedAt && Date.now() - Lock.pausedAt > 60000) Lock.show('unlock');
  else if (Lock.locked && Lock.mode === 'unlock' && Lock.bioOn() && !Lock.bioBusy) { Lock.bioRetry = 0; Lock.bioWant = true; setTimeout(() => Lock.bio(true), 250); } // повернулись на екран блокування — знову пропонуємо відбиток
  LockNative.ready();
  if (window.__resumeHooks) window.__resumeHooks.forEach(f => f());
};
window.__resumeHooks = [];
/* вікно застосунку отримало фокус — якщо відбиток чекав на це, показуємо його */
window.__onFocus = () => { if (Lock.locked && Lock.bioWant && Lock.bioOn() && !Lock.bioBusy) setTimeout(() => Lock.bio(true), 150); };

/* висоти закріпленої шапки й нижньої панелі — стежимо постійно (відступи телефона приходять уже після запуску) */
(() => {
  const set = () => {
    const t = $('#top'), b = $('#tabbar');
    if (t) document.documentElement.style.setProperty('--top-h', t.offsetHeight + 'px');
    if (b) document.documentElement.style.setProperty('--tb-h', (b.offsetHeight || 84) + 'px');
  };
  if (window.ResizeObserver) { const ro = new ResizeObserver(set); ['#top', '#tabbar'].forEach(s => { const el = $(s); if (el) ro.observe(el); }); }
  window.addEventListener('resize', set);
  const si = window.__setInsets; window.__setInsets = (t, b) => { si(t, b); requestAnimationFrame(set); };
})();

/* ---------- кнопки «Додати / Зберегти / Готово»: текст розмивається, вистрибує галочка (колір — як у тексту) ---------- */
const OK_MS = 460;
const OK_ACT = /(Save|AddPlain|Add|PasteDo|BuyDo)$/;
const OK_CK = '<span class="ok-c" aria-hidden="true"><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg></span>';
function okAnim(b) {
  if (!b.querySelector(':scope > .ok-t')) { b.__okHtml = b.innerHTML; b.innerHTML = `<span class="ok-t">${b.innerHTML}</span>${OK_CK}`; }
  b.classList.add('ok-go'); window.__okBtn = b; window.__okAt = Date.now();
  const g = sheetGen;
  // дія не закрила вікно (напр. помилка в полі) — повертаємо напис
  setTimeout(() => { if (g === sheetGen && b.isConnected && $('#sheetWrap').classList.contains('open')) okReset(b); }, 1500);
}
function okReset(b) { if (!b || !b.classList.contains('ok-go')) return; b.classList.remove('ok-go'); if (b.__okHtml != null) { b.innerHTML = b.__okHtml; b.__okHtml = null; } }
function okUndo() { const b = window.__okBtn; if (b && Date.now() - window.__okAt < 600) { window.__okBtn = null; okReset(b); } }
document.addEventListener('click', e => {
  const b = e.target.closest && e.target.closest('#sheetBody .btn'); if (!b || b.classList.contains('danger') || b.classList.contains('ok-go') || b.disabled) return;
  if (!OK_ACT.test(b.dataset.a || '') && !/^(Додати|Зберегти|Готово|Створити)(\s|$)/.test(b.textContent.trim())) return;
  okAnim(b);
}, true);
