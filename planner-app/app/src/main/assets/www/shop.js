'use strict';
/* =====================================================================
   Покупки: список покупок. Товари з «Вигідних продуктів» мають магазин, упаковку, ціну й посилання.
   item: {id, name, qty, buy, price, dish, store, url, bought, kind?: 'food'|'other', sh?: true (у спільному списку)}
   ===================================================================== */
U.shopMode = 'all'; // 'all' (продукти) | 'other' (інше) | 'dishes' (страви)
U.shopList = 'mine';   // 'mine' | 'shared' — лише коли увімкнено спільний список
/** неїстівне — побут, гігієна, дім: визначаємо за назвою, якщо не вказано вручну */
const OTHER_RX = /(папір|паперов|серветк|рушник|мил[оа]|шампун|бальзам для волос|гель для душ|зубн|щітк|паст[аи] зубн|порош|кондиціонер для білизн|засіб|миюч|губк|пакет|фольг|плівк|батарейк|лампоч|свічк|дезодор|крем|бритв|прокладк|тампон|підгуз|памперс|вологі серветк|ватн|пластир|ліки|таблетк|вітамін|корм для|наповнювач|ганчір|відро|швабр|рукавичк|мішк для смітт|пакети для смітт|освіжувач|хлор|відбілювач|антисепт|косметик|лак|шкарпетк|колготк|зарядк|кабель|кабел)/i;
const guessKind = n => OTHER_RX.test(String(n || '')) ? 'other' : 'food';
const kindOf = i => i.kind || guessKind(i.name);
const shopSharedOn = () => typeof ShopSync !== 'undefined' && ShopSync.on();
const shopSh = () => shopSharedOn() && U.shopList === 'shared';
/** товари поточного списку: «Мої» або «Спільний» */
const curShop = () => { const sh = shopSh(); return S.shop.filter(i => !!i.sh === sh); };
const dishTitle = n => n === 'Інше' ? 'Без страви' : n;
/** останні «від кого» — для швидкого вибору */
function shopRememberFrom(n) { const k = n.trim(); if (!k) return; S.shopFrom = [k, ...(S.shopFrom || []).filter(x => x.toLowerCase() !== k.toLowerCase())].slice(0, 8); }
U.shopMerge = true;

const DISH_EMOJI = [['борщ', '🍲'], ['вареник', '🥟'], ['пельмен', '🥟'], ['олів', '🥗'], ['салат', '🥗'], ['цезар', '🥗'], ['сирник', '🥞'], ['млин', '🥞'],
  ['налисник', '🥞'], ['паст', '🍝'], ['карбонар', '🍝'], ['спагет', '🍝'], ['плов', '🍛'], ['рис', '🍛'], ['суп', '🍜'], ['юшк', '🍜'], ['піц', '🍕'],
  ['запіканк', '🥧'], ['пиріг', '🥧'], ['торт', '🎂'], ['голубц', '🥬'], ['котлет', '🍖'], ['шашлик', '🍢'], ['риб', '🐟'], ['курк', '🍗'], ['кур', '🍗']];
function dishEmoji(name) {
  if (!name || name === 'Інше') return '🛒';
  if (name === 'Улюблене') return '❤️';
  const n = name.toLowerCase().replace(/[ʼ'’]/g, '');
  const m = DISH_EMOJI.find(([k]) => n.includes(k.replace(/[ʼ'’]/g, '')));
  return m ? m[1] : '🍽';
}
const dishOf = i => i.dish || 'Інше';
/** товари вкладки: «Продукти» — їжа, «Інше» — побутове, «Страви» — лише те, що прив'язане до страви */
const modeList = (md, cur = curShop()) => md === 'dishes' ? cur.filter(i => kindOf(i) === 'food' && dishOf(i) !== 'Інше')
  : cur.filter(i => kindOf(i) === (md === 'other' ? 'other' : 'food'));
/** Shopping items grouped by dish: [{name, items, toBuy, bought, sum, left}] — dishes first, «Інше» last. */
function shopDishes() {
  const g = {};
  modeList('dishes').forEach(i => (g[dishOf(i)] = g[dishOf(i)] || []).push(i)); // без страви — у «Продукти», не тут
  return Object.entries(g).map(([name, items]) => {
    const bought = items.filter(i => i.bought).length;
    return { name, items, bought, total: items.length, left: round2(items.filter(i => !i.bought).reduce((a, i) => a + num(i.price), 0)) };
  }).sort((a, b) => (a.name === 'Інше') - (b.name === 'Інше') || (a.bought === a.total) - (b.bought === b.total) || a.name.localeCompare(b.name, 'uk'));
}
/** Same products across dishes → one row. Key ignores case and text in brackets. */
const mergeKey = n => String(n || '').toLowerCase().replace(/\(.*?\)/g, '').replace(/[ʼ'’]/g, '').replace(/\s+/g, ' ').trim();
function mergedItems(list) {
  if (!U.shopMerge) return list.map(i => ({ key: i.id, items: [i] }));
  const g = new Map();
  list.forEach(i => { const k = mergeKey(i.name); if (!g.has(k)) g.set(k, { key: k, items: [] }); g.get(k).items.push(i); });
  return [...g.values()];
}
function itemRow(i, showDish) {
  return `<div class="item ${i.bought ? 'done' : ''}" data-id="${i.id}" data-swr="shopToggle" data-swl="shopDel">
    <button class="check ${i.bought ? 'on' : ''}" data-a="shopToggle" data-id="${i.id}" aria-label="Куплено"></button>
    <div class="grow" style="min-width:0" data-a="shopEdit" data-id="${i.id}"><div class="title">${esc(i.name)}</div>
      <div class="meta ellipsis">${i.from ? `<span class="from-tag">${lic('user', 13)}${esc(i.from)}</span>` : ''}${esc([i.qty, i.store, i.buy, showDish && i.dish !== 'Інше' ? i.dish : ''].filter(Boolean).join(' · '))}</div></div>
    <div class="right"><div class="amount">${num(i.price) ? (i.avg && !i.bought ? '≈ ' : '') + money(num(i.price)) : ''}</div>
      ${i.url && !i.bought ? goLink(i.url) : ''}</div>${sendBtn([i])}</div>`;
}
/** у «Моїх», коли є спільний список, — відправити товар туди */
const sendBtn = items => shopSharedOn() && !items[0].sh && !items.every(i => i.bought) ? `<button class="sh-send" data-a="shopSend" data-ids="${items.map(i => i.id).join(',')}" aria-label="Відправити у спільний список">${lic('user-plus', 20)}</button>` : '';
function mergedRow(m) {
  if (m.items.length === 1) return itemRow(m.items[0], true);
  const done = m.items.every(i => i.bought), dishes = [...new Set(m.items.map(dishOf))];
  const sum = m.items.reduce((a, i) => a + num(i.price), 0);
  const stores = [...new Set(m.items.map(i => i.store).filter(Boolean))];
  return `<div class="item ${done ? 'done' : ''}">
    <button class="check ${done ? 'on' : ''}" data-a="shopToggleMany" data-ids="${m.items.map(i => i.id).join(',')}" aria-label="Куплено"></button>
    <div class="grow" style="min-width:0" data-a="shopMergedEdit" data-ids="${m.items.map(i => i.id).join(',')}">
      <div class="title">${esc(m.items[0].name.replace(/\s*\(.*?\)/g, ''))} <span class="pill blue">×${dishes.length > 1 ? dishes.length + ' ' + plural(dishes.length, 'страва', 'страви', 'страв') : m.items.length}</span></div>
      <div class="meta ellipsis">${esc(m.items.map(i => i.qty).filter(Boolean).join(' + '))}${stores.length ? ' · ' + esc(stores.join(', ')) : ''}</div>
      <div class="meta ellipsis">${esc(dishes.join(' · '))}</div></div>
    <div class="right"><div class="amount">${sum ? money(sum) : ''}</div></div>${sendBtn(m.items)}</div>`;
}
function shopReceipt(list, extra = '') {
  const toBuy = list.filter(i => !i.bought), bought = list.filter(i => i.bought);
  const sumToBuy = toBuy.reduce((a, i) => a + num(i.price), 0), sumBought = bought.reduce((a, i) => a + num(i.price), 0);
  return `<div class="sum-tiles">
      <div class="card st-pay"><span>До сплати</span><b>≈ ${money(sumToBuy)}</b><small>${toBuy.length} ${plural(toBuy.length, 'товар', 'товари', 'товарів')}${extra}</small></div>
      <div class="card st-cart"><span>У кошику</span><b>${money(sumBought)}</b><small>${bought.length} з ${list.length}</small></div></div>`;
}
function boughtActions(list = curShop()) {
  return list.some(i => i.bought) ? `<div class="btns two"><button class="btn ghost card-btn" data-a="shopClear">Прибрати куплене</button><button class="btn" data-a="shopToExpense">Записати у витрати</button></div>` : '';
}
function vShop() {
  if (!shopSharedOn()) U.shopList = 'mine';
  const cur = curShop(), md = U.shopMode;
  const list = modeList(md, cur);
  const toBuy = list.filter(i => !i.bought);
  const merged = mergedItems(toBuy);
  const mergedCount = U.shopMerge && merged.length < toBuy.length ? ` → ${merged.length}` : '';
  const cnt = sh => S.shop.filter(i => !!i.sh === sh && !i.bought).length;
  const lists = shopSharedOn() ? `<div class="seg shop-lists"><button data-a="shopList" data-v="mine" class="${U.shopList === 'mine' ? 'on' : ''}">${lic('user', 16)}Мої${cnt(false) ? ` · ${cnt(false)}` : ''}</button><button data-a="shopList" data-v="shared" class="${U.shopList === 'shared' ? 'on' : ''}">${lic('users', 16)}Спільний${cnt(true) ? ` · ${cnt(true)}` : ''}</button></div>` : '';
  const sendAll = shopSharedOn() && !shopSh() && toBuy.length ? `<button class="sh-send-all" data-a="shopSendAll">${lic('user-plus', 16)}Усі в спільний</button>` : '';
  const head = `${lists}${shopReceipt(list, md !== 'dishes' ? mergedCount : '')}
      <div class="sum-acts"><button class="btn card-btn" data-a="go" data-page="prices">${lic('utensils-crossed')}Для страви</button><button class="btn card-btn" data-a="scanStart">${lic('scan-line')}Сканувати</button></div>
    <div class="seg shop-modes">${[['all', 'Продукти'], ['other', 'Інше'], ['dishes', 'Страви']].map(([v, t]) => {
      const n = modeList(v, cur).filter(i => !i.bought).length; // індикатор: скільки ще купити на цій вкладці
      return `<button data-a="shopMode" data-v="${v}" class="${md === v ? 'on' : ''}">${t}${n ? `<span class="seg-n">${n}</span>` : ''}</button>`; }).join('')}</div>`;
  const dishes = md === 'dishes' ? shopDishes() : [];
  if (md === 'dishes' ? !dishes.length : !list.length) {
    const sh = shopSh(), ic = md === 'other' ? 'shopping-basket' : sh ? 'users' : 'shopping-cart';
    const t = sh ? (md === 'other' ? 'У спільному немає іншого' : 'Спільний список порожній') : md === 'other' ? 'Тут побутові речі' : md === 'all' ? 'Продуктів ще немає' : 'Страв ще немає';
    const tx = sh ? 'Додайте товар тут або відправте зі списку «Мої» кнопкою ' + lic('user-plus', 14) + ' — його побачить друга людина.'
      : md === 'other' ? 'Мийні засоби, гігієна, речі для дому — усе, що не їжа.' : md === 'all' ? 'Додайте перший продукт до свого списку.' : 'Складіть список продуктів для страви з реальними цінами магазинів. Продукти без страви — у «Продукти».';
    return head + `<div class="card empty-state tall"><span class="ic-sq">${lic(ic, 32)}</span><b>${t}</b><div>${tx}</div>
    <button class="btn sm" ${md !== 'dishes' || sh ? 'data-a="fab"' : 'data-a="go" data-page="prices"'}>${md === 'other' ? 'Додати річ' : md === 'all' || sh ? 'Додати товар' : 'Підібрати продукти для страви'}</button></div>${boughtActions(cur)}`;
  }
  if (md === 'dishes') {
    return head + `${sendAll ? `<div class="row between shop-merge"><span></span>${sendAll}</div>` : ''}<div class="list">${dishes.map(d => `<div class="item" data-a="go" data-page="shopDish" data-id="${esc(d.name)}">
      <span class="ic-sq ic-green">${dishEmoji(d.name)}</span>
      <div class="grow" style="min-width:0"><div class="title ellipsis">${esc(dishTitle(d.name))}</div>
        <div class="meta">${d.bought}/${d.total} куплено${d.left ? ' · ' + money(d.left) : d.bought === d.total ? ' · усе є ✓' : ''}</div>
        ${progressBar(d.bought / d.total * 100, 'var(--green)')}</div><button class="del-btn" data-a="shopDishDel" data-id="${esc(d.name)}" aria-label="Прибрати страву">${ICONS.trash}</button></div>`).join('')}</div>
      ${boughtActions()}`;
  }
  const bought = list.filter(i => i.bought);
  const mergeBar = toBuy.length > 1 || sendAll ? `<div class="row between shop-merge"><span class="small muted nowrap">До купівлі · ${merged.length}</span>
      ${sendAll || `<button class="link small" data-a="shopMerge">${U.shopMerge ? 'Показати окремо' : 'Обʼєднати однакові'}</button>`}</div>` : '';
  return head + `${mergeBar}${merged.length ? `<div class="list">${merged.map(mergedRow).join('')}</div>` : ''}
    ${bought.length ? `<div class="group-h"><span>У кошику</span><span>${money(bought.reduce((a, i) => a + num(i.price), 0))}</span></div><div class="list">${mergedItems(bought).map(mergedRow).join('')}</div>` : ''}
    ${!merged.length ? `<div class="card empty all-bought">Усе куплено ✓</div>` : ''}
    ${boughtActions(list)}`;
}

PAGES.shopDish = p => {
  const name = p.id, items = curShop().filter(i => dishOf(i) === name && kindOf(i) === 'food');
  if (!items.length) return null;
  const rec = S.recipes.find(r => r.dish.toLowerCase() === name.toLowerCase());
  const toBuy = items.filter(i => !i.bought), bought = items.filter(i => i.bought);
  return {
    title: dishTitle(name), html: `${shopReceipt(items)}
    <div class="list">${toBuy.map(i => itemRow(i, false)).join('')}${!toBuy.length ? '<div class="item muted">Усе куплено ✓</div>' : ''}</div>
    ${bought.length ? `<div class="group-h"><span>У кошику</span><span>${money(bought.reduce((a, i) => a + num(i.price), 0))}</span></div><div class="list">${bought.map(i => itemRow(i, false)).join('')}</div>` : ''}
    <div class="btns ${rec ? 'two' : ''}"><button class="btn ghost card-btn" data-a="shopDishDel" data-id="${esc(name)}">Прибрати страву</button>
      ${rec ? `<button class="btn" data-a="dpOpen" data-id="${rec.id}">Рецепт і ціни</button>` : ''}</div>`
  };
};
FABS.shopDish = () => { const top = U.stack[U.stack.length - 1]; shopSheet(null, top.p.id); };

/* ---------- new item: what + how much → search the stores → pick the cheapest ---------- */
U.sf = null; // {dish, loading, done, total, offers, err}
function shopAddSheet(presetDish) {
  U.sf = { dish: presetDish && presetDish !== 'Інше' ? presetDish : '', loading: false, offers: null, err: '' };
  U.sf.kindSet = false;
  openSheet(`<div class="sheet-top"><h2>Додати товар</h2>${kindSwitch(U.shopMode === 'other' ? 'other' : 'food', 'sfKind')}</div>
    <div class="row" style="gap:10px">
      <div class="field grow"><input class="input" id="sfName" maxlength="80" placeholder="Що купити?"></div>
      <div class="field" style="width:34%"><input class="input" id="sfQty" maxlength="30" placeholder="Скільки?"></div></div>
    ${shopSh() ? `<div class="small muted sh-note">${lic('users', 14)}Додається у спільний список</div>` : ''}
    <button class="btn" data-a="shopAddPlain">Додати</button>
    <button class="link small" style="display:block;margin:12px auto 2px" data-a="shopFind">Знайти, де найдешевше</button>
    <div id="sfRes"></div>`,
    r => { setTimeout(() => $('#sfName', r)?.focus(), 300);
      // поки людина не обрала вручну — «Продукти/Інше» підказує назва
      $('#sfName', r).addEventListener('input', e => { if (!U.sf.kindSet) setKind('sfKind', guessKind(e.target.value)); }); });
}
const kindSwitch = (k, id) => `<div class="kind-sw" id="${id}" role="group" aria-label="Продукти чи інше"><button class="chip ${k === 'food' ? 'on' : ''}" data-a="shopKind" data-k="food" data-for="${id}" aria-label="Продукти">${lic('apple', 17)}</button><button class="chip ${k === 'other' ? 'on' : ''}" data-a="shopKind" data-k="other" data-for="${id}" aria-label="Інше">${lic('shopping-basket', 17)}</button></div>`;
const kindChips = (k, id) => `<div class="chips kind-chips" id="${id}"><button class="chip ${k === 'food' ? 'on' : ''}" data-a="shopKind" data-k="food" data-for="${id}">${lic('apple', 16)}Продукти</button><button class="chip ${k === 'other' ? 'on' : ''}" data-a="shopKind" data-k="other" data-for="${id}">${lic('shopping-basket', 16)}Інше</button></div>`;
const setKind = (id, k) => $$(`#${id} .chip`).forEach(c => c.classList.toggle('on', c.dataset.k === k));
const getKind = id => (($(`#${id} .chip.on`) || {}).dataset || {}).k || 'food';
function sfResHtml() {
  const f = U.sf; if (!f) return '';
  if (f.loading) return `<div class="sf-load"><div class="spinner"></div><span>Шукаю в магазинах… ${f.total ? `${f.done} з ${f.total}` : ''}</span></div>`;
  if (f.err) return `<div class="hint" style="margin-top:12px">${esc(f.err)}</div>`;
  if (!f.offers) return '';
  if (!f.offers.length) return `<div class="hint" style="margin-top:12px">Нічого не знайдено. Спробуйте іншу назву (напр. «молоко 2,5%»).</div>`;
  return `<div class="small muted" style="margin:14px 4px 6px">Від найдешевшого — натисніть, щоб додати:</div>
    <div class="list flat sf-list">${f.offers.map((o, k) => `<button class="item sf-offer ${k === 0 ? 'best' : ''}" data-a="shopPick" data-k="${k}">
      ${o.img ? `<img class="sf-img" src="${esc(o.img)}" alt="" loading="lazy">` : '<div class="emoji sm">🛒</div>'}
      <div class="grow" style="min-width:0;text-align:left"><div class="title ellipsis">${esc(o.title)}</div>
        <div class="meta">${storeBadge(o.store)} · ${esc(o.buy)}${o.inStock === false ? ' · немає в наявності' : ''}</div></div>
      <div class="right"><div class="amount">${money(o.cost)}</div>${k === 0 ? '<span class="pill green">найдешевше</span>' : ''}</div></button>`).join('')}</div>`;
}
const sfPaint = () => { const el = $('#sfRes'); if (el) el.innerHTML = sfResHtml(); };

function shopSheet(id, presetDish) {
  if (!id) return shopAddSheet(presetDish);
  const i = S.shop.find(x => x.id === id) || { name: '', qty: '', buy: '', price: '', dish: presetDish && presetDish !== 'Інше' ? presetDish : '', store: '', url: '' };
  openSheet(`
    <div class="sheet-top"><h2>Товар</h2>${kindSwitch(kindOf(i), 'sKind')}
      ${shopSharedOn() ? `<button class="sh-move-top" data-a="shopMove" data-id="${id}" aria-label="${i.sh ? 'Перенести в «Мої»' : 'Перенести у спільний список'}">${lic(i.sh ? 'user' : 'users', 14)}${i.sh ? 'в мої' : 'у спільний'}</button>` : ''}</div>
    <div class="field"><input class="input" id="sName" maxlength="80" placeholder="Назва (напр. Молоко)" value="${esc(i.name)}"></div>
    <div class="row" style="gap:10px">
      <div class="field grow"><label>Кількість</label><input class="input" id="sQty" maxlength="40" placeholder="1 л" value="${esc(i.qty)}"></div>
      <div class="field grow"><label>Ціна, ₴</label><input class="input" id="sPrice" inputmode="decimal" placeholder="0" value="${i.price || ''}"></div>
    </div>
    <div class="row" style="gap:10px">
      <div class="field grow"><label>Магазин</label><input class="input" id="sStore" maxlength="40" placeholder="Будь-який" value="${esc(i.store || '')}"></div>
      <div class="field grow"><label>Для чого</label><input class="input" id="sDish" maxlength="60" placeholder="Інше" value="${esc(i.dish)}"></div>
    </div>
    <div class="field"><label>Від кого</label><input class="input" id="sFrom" maxlength="30" placeholder="Напр. мама — хто попросив купити" value="${esc(i.from || '')}"></div>
    ${i.buy ? `<div class="small muted" style="margin:-4px 4px 10px">Товар: ${esc(i.buy)}${i.url ? ` · <b class="link" data-a="openLink" data-url="${esc(i.url)}">відкрити ↗</b>` : ''}</div>` : ''}
    <div class="btns ${id ? 'two' : ''}">
      ${id ? `<button class="btn danger" data-a="shopDel" data-id="${id}">Видалити</button>` : ''}
      <button class="btn" data-a="shopSave" data-id="${id || ''}">Зберегти</button></div>`,
    r => { if (!id) setTimeout(() => $('#sName', r)?.focus(), 300); });
}
/** середня ціна товару по увімкнених магазинах — без вибору магазину й марки */
async function shopAvgPrice(it) {
  try {
    await Dir.load().catch(() => { });
    const ing = normIngredient({ name: it.name, amount: it.qty || '1 шт' }); if (!it.qty) { ing.grams = 0; ing.count = 1; }
    const costs = [];
    await pool(enabledStores().map(st => async () => { const o = bestOffers(await fetchOffers(st, searchSpec(ing).query), ing).find(x => x.inStock !== false); if (o && o.cost > 0) costs.push(o.cost); }), 6, () => { });
    const cur = S.shop.find(x => x.id === it.id); if (!cur || !costs.length || num(cur.price)) return;
    cur.price = round2(costs.reduce((a, c) => a + c, 0) / costs.length); cur.avg = true; save(); render();
  } catch (e) { }
}
Object.assign(A, {
  shopFind: async () => {
    const f = U.sf; if (!f || f.loading) return;
    const name = $('#sfName').value.trim(); if (!name) return invalid('sfName', 'Що купити?');
    const qty = $('#sfQty').value.trim();
    f.name = name; f.qty = qty; f.loading = true; f.err = ''; f.offers = null; f.done = 0; f.total = 0; sfPaint();
    await Dir.load().catch(() => { });
    const stores = enabledStores(), ing = normIngredient({ name, amount: qty || '1 шт' });
    if (!qty) { ing.grams = 0; ing.count = 1; }
    f.total = stores.length; const all = [];
    await pool(stores.map(st => async () => {
      try {
        const list = await fetchOffers(st, searchSpec(ing).query);
        bestOffers(list, ing).slice(0, 3).forEach(o => all.push({ ...o, store: st.name }));
      } catch (e) { }
    }), 6, () => { f.done++; sfPaint(); });
    f.loading = false;
    f.offers = all.sort((a, b) => (a.inStock === false) - (b.inStock === false) || a.cost - b.cost).slice(0, 12);
    if (!all.length && !navigator.onLine) f.err = 'Немає інтернету — не вдалося отримати ціни.';
    sfPaint();
  },
  shopPick: d => {
    const f = U.sf, o = f && f.offers && f.offers[+d.k]; if (!o) return;
    S.shop.push({ id: uid(), name: f.name, qty: o.buy || f.qty, buy: o.title, price: o.cost, dish: f.dish || 'Інше', store: o.store, url: o.url || '', bought: false, kind: getKind('sfKind'), ...(shopSh() ? { sh: true } : {}) });
    save(); render(); Cat.gate('sfName').then(() => { closeSheet(); toast(`Додано: ${f.name} · ${o.store} · ${money(o.cost)}`); });
  },
  shopAddPlain: () => {
    if (U.sfBusy) return; // подвійний натиск, поки кіт ще визирає
    const name = $('#sfName').value.trim(); if (!name) return invalid('sfName', 'Що купити?');
    const it = { id: uid(), name, qty: $('#sfQty').value.trim(), buy: '', price: 0, dish: (U.sf && U.sf.dish) || 'Інше', store: '', url: '', bought: false, kind: getKind('sfKind'), ...(shopSh() ? { sh: true } : {}) };
    S.shop.push(it); save(); render(); U.sfBusy = true;
    Cat.gate('sfName').then(() => { U.sfBusy = false; closeSheet(); toast(it.sh ? 'Додано у спільний список' : 'Додано до покупок'); });
    shopAvgPrice(it); // середня ціна підтягнеться сама
  },
  shopMode: d => { U.shopMode = d.v; render(); },
  shopList: d => { U.shopList = d.v; render(); },
  shopKind: (d, el) => { setKind(d.for, el && el.classList.contains('on') ? (d.k === 'food' ? 'other' : 'food') : d.k); if (U.sf) U.sf.kindSet = true; }, // натиск на повзунок — перемикає
  shopSend: d => {
    const ids = d.ids.split(','); S.shop.forEach(i => { if (ids.includes(i.id)) i.sh = true; });
    save(); render(); if (typeof haptic === 'function') haptic('tick');
    toast(ids.length > 1 ? `Відправлено у спільний: ${ids.length}` : 'Відправлено у спільний список');
  },
  shopSendAll: async () => {
    const items = modeList(U.shopMode).filter(i => !i.bought);
    if (!items.length) return;
    if (!await ask({ title: 'Відправити у спільний список?', text: `${items.length} ${plural(items.length, 'товар', 'товари', 'товарів')} перейде зі списку «Мої» у «Спільний» — їх побачить друга людина.`, ok: 'Відправити' })) return;
    items.forEach(i => { i.sh = true; }); save(); render(); toast(`Відправлено: ${items.length}`);
  },
  shopMove: d => {
    const i = S.shop.find(x => x.id === d.id); if (!i) return;
    i.sh = !i.sh; if (!i.sh) delete i.sh; save(); closeSheet(); render();
    toast(i.sh ? 'Перенесено у спільний список' : 'Перенесено в «Мої»');
  },
  shopMerge: () => { U.shopMerge = !U.shopMerge; render(); },
  shopToggleMany: d => {
    const ids = d.ids.split(','), list = S.shop.filter(i => ids.includes(i.id)), to = !list.every(i => i.bought);
    list.forEach(i => { i.bought = to; }); save(); render();
  },
  shopMergedEdit: d => {
    const ids = d.ids.split(','), list = S.shop.filter(i => ids.includes(i.id));
    openSheet(`<h2>${esc(list[0].name.replace(/\s*\(.*?\)/g, ''))}</h2><div class="small muted" style="margin:-8px 0 12px">Обʼєднано з ${list.length} позицій</div>
      <div class="list flat">${list.map(i => `<div class="item" data-a="shopEdit" data-id="${i.id}"><div class="emoji sm">${dishEmoji(dishOf(i))}</div>
        <div class="grow"><div class="title">${esc(dishOf(i))}</div><div class="meta">${esc([i.qty, i.store].filter(Boolean).join(' · '))}</div></div>
        <div class="amount">${num(i.price) ? money(num(i.price)) : ''}</div></div>`).join('')}</div>`);
  },
  shopDishDel: async d => {
    const inDish = i => dishOf(i) === d.id && kindOf(i) === 'food' && !!i.sh === shopSh();
    const n = S.shop.filter(inDish).length;
    if (!await ask({ title: `Прибрати «${dishTitle(d.id)}»?`, text: `${n} ${plural(n, 'товар', 'товари', 'товарів')} буде видалено зі списку покупок.`, ok: 'Прибрати', danger: true })) return;
    S.shop = S.shop.filter(i => !inDish(i)); save();
    const top = U.stack[U.stack.length - 1]; if (top && top.page === 'shopDish') back(); else render();
    toast('Страву прибрано зі списку');
  },
  shopToggle: d => { const i = S.shop.find(x => x.id === d.id); if (!i) return; i.bought = !i.bought; save(); render(); },
  shopEdit: d => shopSheet(d.id),
  shopSave: d => {
    const r = $('#sheetBody'); const name = $('#sName', r).value.trim();
    if (!name) return invalid('sName', 'Введіть назву');
    const price = num($('#sPrice', r).value);
    if (price < 0 || price > 1e7) return invalid('sPrice', 'Некоректна ціна');
    const data = { name, qty: $('#sQty', r).value.trim(), price: round2(price), dish: $('#sDish', r).value.trim() || 'Інше', store: $('#sStore', r).value.trim(), kind: getKind('sKind'), from: $('#sFrom', r).value.trim().slice(0, 30) };
    if (data.from) shopRememberFrom(data.from);
    if (d.id) { const it = S.shop.find(x => x.id === d.id); if (round2(price) !== round2(num(it.price))) data.avg = false; Object.assign(it, data); }
    else S.shop.push({ id: uid(), buy: '', url: '', bought: false, ...data, ...(shopSh() ? { sh: true } : {}) });
    save(); render(); Cat.gate('sName').then(closeSheet);
  },
  shopDel: d => { S.shop = S.shop.filter(x => x.id !== d.id); save(); closeSheet(); render(); },
  shopClear: () => { const sh = shopSh(); S.shop = S.shop.filter(i => !(i.bought && !!i.sh === sh)); save(); render(); },
  shopToExpense: () => {
    const sh = shopSh(), bought = S.shop.filter(i => i.bought && !!i.sh === sh);
    const sum = bought.reduce((a, i) => a + num(i.price), 0);
    if (!sum) { toast('У куплених товарів немає цін'); return; }
    // продукти → «Продукти», інше → «Покупки»
    const txs = [['food', bought.filter(i => kindOf(i) === 'food')], ['shopping', bought.filter(i => kindOf(i) === 'other')]].map(([cat, list]) => {
      const s = list.reduce((a, i) => a + num(i.price), 0); if (!s) return null;
      const parts = [...new Set(list.map(i => i.store).filter(Boolean))].concat(cat === 'food' ? [...new Set(list.map(i => i.dish).filter(x => x && x !== 'Інше'))] : list.map(i => i.name).slice(0, 4));
      return Fin.add({ type: 'exp', amount: round2(s), cat, note: ((cat === 'food' ? 'Покупки' : 'Для дому') + (parts.length ? ': ' + parts.join(', ') : '')).slice(0, 200) });
    }).filter(Boolean);
    S.shop = S.shop.filter(i => !(i.bought && !!i.sh === sh));
    save(); toast(`Витрату ${money(sum)} записано`); U.seg.fin = 'overview'; U.finOff = 0; go('finance'); txs.forEach(t => Fin.checkBudget(t));
  }
});

VIEWS.shop = () => vShop();
FABS.shop = () => shopSheet();
// старі вставлені списки: «Від когось» було назвою страви — тепер є окреме поле «від кого»
S.shop.forEach(i => { if (i.dish === 'Від когось') i.dish = 'Інше'; });

/* ---------- кіт-підглядач: товар для кота → з-за краю вікна визирає кіт і підморгує ---------- */
const CAT_RE = /(^|[^a-zа-яіїєґ'’])(кіт|кота|коту|котом|коти|котів|котам|котик\S*|котяч\S*|кошен\S*|кошач\S*|кішк\S*|кішок|кішці|киць\S*|кицю\S*|cat|cats|корм\S*|наповнювач\S*|whiskas|віскас\S*|felix|фелікс\S*|purina|пуріна|пурина|royal\s*canin|роял\s*канін|sheba|шеба|gourmet|гурмет|kitekat|кітекет|пауч\S*|когтеточк\S*|кігтеточк\S*|дряпк\S*|котомят\S*|мишк[аиу] для\S*)(?=$|[^a-zа-яіїєґ])/i;
const isCatThing = s => CAT_RE.test(String(s || '').toLowerCase());
const Cat = {
  busy: false,
  load() {
    return this.p || (this.p = new Promise((res, rej) => {
      const s = document.createElement('script'); s.src = 'cat-data.js';
      s.onload = () => { try { const b = atob(window.CAT_WEBP), u = new Uint8Array(b.length); for (let i = 0; i < b.length; i++) u[i] = b.charCodeAt(i);
        this.blob = new Blob([u], { type: 'image/webp' }); window.CAT_WEBP = null; res(); } catch (e) { this.p = null; rej(e); } };
      s.onerror = () => { this.p = null; rej(); }; document.head.appendChild(s);
    }));
  },
  /** кіт виринає з-за верхнього краю відкритого вікна (або нижньої панелі), підморгує й ховається */
  /** перед закриттям вікна: якщо кіт уже визирає — дочекатися; якщо назва котяча, а кіт ще не виходив — показати й дочекатися */
  async gate(inputId) {
    clearTimeout(window.__catT);
    const el = $('#' + inputId), v = el ? String(el.value || '').toLowerCase() : '', m = v.match(CAT_RE);
    if (!this.busy && m) { const seen = el.__catSeen || (el.__catSeen = new Set()); if (!seen.has(m[2])) { seen.add(m[2]); this.peek(); } }
    if (this.done) await this.done;
  },
  async peek() {
    if (this.busy) return; this.busy = true;
    let fin; this.done = new Promise(r => { fin = r; });
    const end = () => { this.busy = false; this.done = null; fin(); };
    try { await this.load(); } catch (e) { return end(); }
    const wrap = $('#sheetWrap'), sheet = $('#sheet'), open = wrap.classList.contains('open') && !wrap.classList.contains('as-modal');
    if (!open) return end(); // вікно вже закрите — кіт не вилазить будь-де
    const url = URL.createObjectURL(this.blob); // нова адреса щоразу — анімація стартує з першого кадру
    const img = document.createElement('img'); img.className = 'cat-peek'; img.alt = ''; img.src = url;
    const H = 72; // висота кота на екрані
    wrap.insertBefore(img, sheet);
    const place = () => {
      if (!img.isConnected) return;
      const r = sheet.getBoundingClientRect(), w = wrap.getBoundingClientRect(); img.style.top = (r.top - w.top - H + 3) + 'px';
      requestAnimationFrame(place);
    };
    place();
    setTimeout(() => { img.remove(); URL.revokeObjectURL(url); end(); }, 1100); // увесь рух — у самій анімації: виїзд з нуля, підморгування, схов
  }
};
/* у вікні товару: щойно назва — щось для кота, кіт визирає (раз на кожне нове слово) */
document.addEventListener('input', e => {
  const el = e.target; if (el.id !== 'sfName' && el.id !== 'sName') return;
  clearTimeout(window.__catT);
  window.__catT = setTimeout(() => {
    const m = String(el.value || '').toLowerCase().match(CAT_RE); if (!m) return;
    const seen = el.__catSeen || (el.__catSeen = new Set()); if (seen.has(m[2])) return;
    seen.add(m[2]); Cat.peek();
  }, 350);
});
