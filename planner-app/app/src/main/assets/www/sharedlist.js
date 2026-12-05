'use strict';
/* =====================================================================
   Спільний список покупок (Firebase Realtime Database, безкоштовний тариф Spark).
   • Вхід анонімний (без реєстрації); ключ Firebase не секретний — доступ обмежують правила бази:
     читати/писати можна лише lists/<код ≥ 20 символів>, переглянути всі списки неможливо (planner-app/firebase/database.rules.json).
   • Синхронізується ЛИШЕ вкладка «Спільний» (товари з i.sh = true): lists/<код>/items/<id> = {name, qty, price, bought, dish, store, avg, kind, ts} або {del: true, ts}.
     «Мої» лишаються тільки в телефоні; товар можна перенести туди-сюди (перенесений назад у «Мої» — для інших видаляється).
   • Зміни приходять одразу («живе» з'єднання EventSource), а при обриві — повторний запит раз на 20 с, поки відкрито застосунок.
   • Без інтернету все працює локально; зміни дійдуть, коли зʼявиться зв'язок.
   S.shopShare = { id: '<код>' } — увімкнено; null — ні.
   ===================================================================== */
const FB = { key: 'AIzaSyD7cqtuqVwBAUVVQbOVDm5f9ddbE4jMDGI', db: 'https://lad-app-19977-default-rtdb.europe-west1.firebasedatabase.app' };
const SHARE_FIELDS = ['name', 'qty', 'price', 'bought', 'dish', 'store', 'avg', 'buy', 'kind', 'from'];

const ShopSync = {
  es: null, poll: 0, pushT: 0, state: 'off', // off | sync | ok | offline
  synced: {},   // id → рядок того, що вже є в базі (щоб надсилати лише зміни)
  on: () => !!(S.shopShare && S.shopShare.id),
  /* ---------- вхід ---------- */
  async token() {
    let a = null; try { a = JSON.parse(localStorage.getItem('lad.fb') || 'null'); } catch (e) { }
    if (a && a.exp > Date.now() + 60000) return a.tok;
    // токен живе годину; простіше й надійніше взяти новий анонімний вхід (правила вимагають лише «увійшов»)
    const r = await http('POST', `https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${FB.key}`, JSON.stringify({ returnSecureToken: true }));
    if (r.status !== 200) throw new Error(r.status === 0 ? 'offline' : 'auth ' + r.status);
    const j = JSON.parse(r.text);
    localStorage.setItem('lad.fb', JSON.stringify({ tok: j.idToken, exp: Date.now() + (+j.expiresIn || 3600) * 1000 }));
    return j.idToken;
  },
  url: async (path = '') => `${FB.db}/lists/${S.shopShare.id}/items${path}.json?auth=${encodeURIComponent(await ShopSync.token())}`,
  /* ---------- формат ---------- */
  pack(i) { const o = { ts: i.ts || Date.now() }; SHARE_FIELDS.forEach(k => { if (i[k] !== undefined && i[k] !== '' && i[k] !== false) o[k] = i[k]; }); return o; },
  sig: i => JSON.stringify(SHARE_FIELDS.map(k => i[k] === undefined || i[k] === '' || i[k] === false ? null : i[k])),
  /* ---------- надсилання змін ---------- */
  schedule() { if (!this.on()) return; clearTimeout(this.pushT); this.pushT = setTimeout(() => this.push(), 400); },
  async push() {
    if (!this.on()) return;
    const ch = {}, now = Date.now(), ids = new Set();
    S.shop.filter(i => i.sh).forEach(i => { ids.add(i.id); const sg = this.sig(i); if (this.synced[i.id] !== sg) { i.ts = now; ch[i.id] = this.pack(i); } });
    Object.keys(this.synced).forEach(id => { if (!ids.has(id) && this.synced[id] !== 'del') ch[id] = { del: true, ts: now }; });
    if (!Object.keys(ch).length) return;
    try {
      const r = await http('POST', (await this.url()) + '&x-http-method-override=PATCH', JSON.stringify(ch));
      if (r.status !== 200) throw new Error('push ' + r.status);
      Object.entries(ch).forEach(([id, v]) => { this.synced[id] = v.del ? 'del' : this.sig(v); });
      this.setState('ok');
    } catch (e) { this.setState('offline'); }
  },
  /* ---------- отримання змін ---------- */
  apply(all) {
    if (!all || typeof all !== 'object') return;
    let changed = false;
    Object.entries(all).forEach(([id, v]) => {
      if (!v) return;
      const loc = S.shop.find(x => x.id === id);
      if (v.del) {
        if (loc && loc.sh && (loc.ts || 0) <= v.ts) { S.shop = S.shop.filter(x => x.id !== id); changed = true; }
        this.synced[id] = 'del'; return;
      }
      if (loc && !loc.sh) loc.sh = true; // товар із попередньої версії (там спільним був увесь список)
      if (!loc) { const it = { id, buy: '', url: '', bought: false, sh: true }; SHARE_FIELDS.forEach(k => { if (v[k] !== undefined) it[k] = v[k]; }); it.ts = v.ts; S.shop.push(it); changed = true; }
      else if ((loc.ts || 0) < v.ts) { SHARE_FIELDS.forEach(k => { loc[k] = v[k] !== undefined ? v[k] : (k === 'bought' || k === 'avg' ? false : k === 'price' ? 0 : k === 'kind' ? undefined : ''); }); loc.ts = v.ts; changed = true; }
      this.synced[id] = this.sig(S.shop.find(x => x.id === id) || v);
    });
    if (changed) { origSave(); if (!$('#sheetWrap').classList.contains('open')) render(); }
    this.setState('ok');
  },
  async pull() {
    if (!this.on()) return;
    try {
      const r = await http('GET', await this.url());
      if (r.status !== 200) throw new Error('pull ' + r.status);
      const all = JSON.parse(r.text) || {};
      this.apply(all);
      // те, чого в базі ще немає (додано без інтернету), — надіслати
      this.push();
    } catch (e) { this.setState('offline'); }
  },
  async listen() {
    this.stopListen();
    if (!this.on()) return;
    if (typeof EventSource !== 'undefined') {
      try {
        const es = this.es = new EventSource(await this.url());
        const onData = (patch) => e => { let m = null; try { m = JSON.parse(e.data); } catch (x) { } if (!m) return;
          if (m.path === '/') { if (patch) this.apply(m.data); else this.apply(m.data || {}); }
          else { const id = m.path.replace(/^\//, '').split('/')[0]; if (m.path.split('/').length === 2) this.apply({ [id]: m.data }); else this.pull(); } };
        es.addEventListener('put', onData(false)); es.addEventListener('patch', onData(true));
        es.addEventListener('auth_revoked', () => { localStorage.removeItem('lad.fb'); this.listen(); });
        es.onerror = () => this.setState(navigator.onLine === false ? 'offline' : this.state);
      } catch (e) { }
    }
    // запасний варіант: перепитати базу раз на 20 с, поки застосунок відкрито
    this.poll = setInterval(() => { if (document.visibilityState !== 'hidden') this.pull(); }, 20000);
  },
  stopListen() { if (this.es) { try { this.es.close(); } catch (e) { } this.es = null; } clearInterval(this.poll); },
  setState(s) { if (this.state === s) return; this.state = s; const el = $('#shSyncState'); if (el) el.innerHTML = syncBadge(); },
  /* ---------- створити / приєднатися / вийти ---------- */
  newId() { const a = 'abcdefghjkmnpqrstuvwxyz23456789'; let s = ''; const r = crypto.getRandomValues(new Uint8Array(20)); r.forEach(b => s += a[b % a.length]); return s; },
  async start(id) {
    S.shopShare = { id }; this.synced = {}; origSave();
    this.setState('sync');
    await this.pull();            // забрати спільне; «Мої» не передаються
    this.listen(); U.shopList = 'shared'; render();
  },
  leave() { this.stopListen(); S.shopShare = null; this.synced = {}; S.shop = S.shop.filter(i => !i.sh); U.shopList = 'mine'; this.state = 'off'; origSave(); render(); }
};
const fmtCode = id => id.replace(/(.{4})(?=.)/g, '$1-');
const syncBadge = () => ShopSync.state === 'offline' ? `<span class="sh-dot off"></span>Немає звʼязку — зміни дійдуть пізніше` : ShopSync.state === 'sync' ? `<span class="sh-dot"></span>Синхронізую…` : `<span class="sh-dot ok"></span>Спільний список · синхронізовано`;

// кожне збереження з активним спільним списком → надіслати зміни списку покупок
const origSave = save;
save = function () { origSave(); ShopSync.schedule(); };

function shareListSheet() {
  const on = ShopSync.on();
  openSheet(on ? `<h2>Спільний список</h2>
    <div class="small muted" style="margin:-6px 0 14px;line-height:1.5">Вкладку «Спільний» бачать і змінюють усі, хто ввів цей код у своєму ЛАД. Ваші «Мої» покупки й інші дані не передаються — товар відправляєте самі кнопкою ${lic('user-plus', 14)}.</div>
    <div class="card sh-code"><div class="small muted">Код списку</div><b>${fmtCode(S.shopShare.id)}</b></div>
    <div class="btns"><button class="btn" data-a="shareSend">${lic('upload', 18)}Надіслати код</button></div>
    <div class="small muted" id="shSyncState" style="margin:12px 4px">${syncBadge()}</div>
    <div class="btns"><button class="btn ghost card-btn" data-a="shareLeave">Вийти зі спільного списку</button></div>`
  : `<h2>Спільний список</h2>
    <div class="small muted" style="margin:-6px 0 14px;line-height:1.5">У «Покупках» зʼявиться друга вкладка — «Спільний». Що додає чи відмічає один — за секунду бачить інший. Ваш список «Мої» лишається особистим: у спільний товари відправляєте самі, один чи всі одразу.</div>
    <div class="btns"><button class="btn" data-a="shareCreate">${lic('users', 18)}Створити спільний список</button></div>
    <div class="field" style="margin-top:18px"><label>Або приєднатися за кодом</label>
      <div class="row" style="gap:8px"><input class="input grow" id="shJoin" maxlength="40" placeholder="xxxx-xxxx-xxxx-xxxx-xxxx" autocapitalize="off">
      <button class="btn btn-inline" data-a="shareJoin">OK</button></div></div>`);
}
Object.assign(A, {
  shareOpen: () => shareListSheet(),
  shareCreate: async () => { toast('Створюю спільний список…'); try { await ShopSync.start(ShopSync.newId()); shareListSheet(); toast('Готово — надішліть код другій людині'); } catch (e) { toast('Немає звʼязку'); } },
  shareJoin: async () => {
    const id = ($('#shJoin') || {}).value.toLowerCase().replace(/[^a-z0-9]/g, '');
    if (id.length < 20) return invalid('shJoin', 'Код має 20 символів (без рисок)');
    toast('Приєднуюсь…'); closeSheet(); await ShopSync.start(id); toast('Ви у спільному списку');
  },
  shareSend: () => shareText(`🛒 Приєднуйся до мого списку покупок у ЛАД:\nПокупки → значок «Спільний список» → код:\n${fmtCode(S.shopShare.id)}`),
  shareLeave: async () => {
    if (!await ask({ title: 'Вийти зі спільного списку?', text: 'Вкладка «Спільний» зникне з цього телефону. Ваш список «Мої» лишиться без змін.', ok: 'Вийти' })) return;
    ShopSync.leave(); toast('Ви вийшли зі спільного списку');
  }
});
// старт і повернення в застосунок
if (ShopSync.on()) { ShopSync.state = 'sync'; setTimeout(() => { ShopSync.pull(); ShopSync.listen(); }, 300); }
window.__resumeHooks.push(() => { if (ShopSync.on()) { ShopSync.pull(); if (!ShopSync.es || ShopSync.es.readyState === 2) ShopSync.listen(); } });
window.addEventListener('online', () => { if (ShopSync.on()) { ShopSync.pull(); ShopSync.listen(); } });
