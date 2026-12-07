'use strict';
/* =====================================================================
   Улюблені продукти: фото → вирізання фону на телефоні (ML Kit) → рекламна картка → улюблене
   fav: {id, name, brand, tagline, store, price, rating, note, photo (оригінал), ad (картка), style, date}
   ===================================================================== */

/* ---------------- background removal bridge ---------------- */
window.__cutCb = (id, png, err) => { const p = pendingCb[id]; delete pendingCb[id]; if (p) p({ png, err }); };
function cutoutImage(dataUrl) {
  if (!Bridge || !Bridge.cutout) return Promise.resolve({ png: null, err: 'Вирізання фону працює в застосунку на Android' });
  return new Promise(res => {
    const id = uid(); pendingCb[id] = res; Bridge.cutout(dataUrl, id);
    setTimeout(() => { if (pendingCb[id]) { delete pendingCb[id]; res({ png: null, err: 'Вирізання фону триває задовго — спробуйте ще раз' }); } }, 45000);
  });
}
const loadImg = src => new Promise((res, rej) => { const i = new Image(); i.onload = () => res(i); i.onerror = rej; i.src = src; });

/* ---------------- ad composition (canvas) ---------------- */
const AD_W = 900, AD_H = 1125;
function dominantColor(img) {
  const c = document.createElement('canvas'), n = 48; c.width = n; c.height = n;
  const x = c.getContext('2d'); x.drawImage(img, 0, 0, n, n);
  const d = x.getImageData(0, 0, n, n).data; let r = 0, g = 0, b = 0, k = 0;
  for (let i = 0; i < d.length; i += 4) {
    if (d[i + 3] < 200) continue;
    const mx = Math.max(d[i], d[i + 1], d[i + 2]), mn = Math.min(d[i], d[i + 1], d[i + 2]);
    const w = 1 + (mx - mn) / 40; // favour saturated pixels (labels, packaging colours)
    r += d[i] * w; g += d[i + 1] * w; b += d[i + 2] * w; k += w;
  }
  return k ? [r / k, g / k, b / k].map(Math.round) : [200, 170, 150];
}
const rgb = (c, a = 1) => `rgba(${c[0]},${c[1]},${c[2]},${a})`;
const mix = (c, t, w) => c.map((v, i) => Math.round(v * (1 - w) + t[i] * w));
const AD_STYLES = [['studio', 'Студія'], ['pastel', 'Пастель'], ['dark', 'Преміум'], ['pop', 'Яскравий']];

/** Draws an advertising-style card. `cut` = transparent PNG (or null → framed photo). */
async function composeAd(photoUrl, cutUrl, style, text = {}) {
  const img = await loadImg(cutUrl || photoUrl);
  const col = dominantColor(img);
  const c = document.createElement('canvas'); c.width = AD_W; c.height = AD_H;
  const x = c.getContext('2d');
  const light = mix(col, [255, 255, 255], .82), deep = mix(col, [0, 0, 0], .35);
  // background
  let g;
  if (style === 'studio') { g = x.createRadialGradient(AD_W / 2, AD_H * .42, 60, AD_W / 2, AD_H * .5, AD_H * .8); g.addColorStop(0, '#ffffff'); g.addColorStop(1, '#e4e6ec'); }
  else if (style === 'pastel') { g = x.createLinearGradient(0, 0, AD_W, AD_H); g.addColorStop(0, rgb(mix(col, [255, 255, 255], .9))); g.addColorStop(1, rgb(light)); }
  else if (style === 'dark') { g = x.createRadialGradient(AD_W / 2, AD_H * .38, 40, AD_W / 2, AD_H * .45, AD_H * .75); g.addColorStop(0, rgb(mix(col, [40, 40, 48], .55))); g.addColorStop(1, '#0c0c10'); }
  else { g = x.createLinearGradient(0, 0, 0, AD_H); g.addColorStop(0, rgb(mix(col, [255, 255, 255], .15))); g.addColorStop(1, rgb(deep)); }
  x.fillStyle = g; x.fillRect(0, 0, AD_W, AD_H);
  if (style === 'pop') { x.fillStyle = 'rgba(255,255,255,.16)'; x.beginPath(); x.arc(AD_W / 2, AD_H * .45, AD_W * .38, 0, Math.PI * 2); x.fill(); }
  if (style === 'pastel') { x.fillStyle = rgb(col, .12); x.beginPath(); x.arc(AD_W * .82, AD_H * .16, 220, 0, Math.PI * 2); x.fill(); x.beginPath(); x.arc(AD_W * .12, AD_H * .86, 260, 0, Math.PI * 2); x.fill(); }
  // product placement
  const hasText = !!(text.name || text.tagline);
  const box = cutUrl ? 0.72 : 0.66, maxW = AD_W * box, maxH = AD_H * box * (hasText ? .7 : .8);
  const k = Math.min(maxW / img.width, maxH / img.height);
  const w = img.width * k, h = img.height * k, px = (AD_W - w) / 2, py = AD_H * (hasText ? .4 : .47) - h / 2;
  const floor = py + h;
  // floor shadow
  const sg = x.createRadialGradient(AD_W / 2, floor, 4, AD_W / 2, floor, w * .55);
  sg.addColorStop(0, style === 'dark' ? 'rgba(0,0,0,.65)' : 'rgba(0,0,0,.28)'); sg.addColorStop(1, 'rgba(0,0,0,0)');
  x.save(); x.translate(0, floor); x.scale(1, .16); x.fillStyle = sg; x.beginPath(); x.arc(AD_W / 2, 0, w * .55, 0, Math.PI * 2); x.fill(); x.restore();
  if (cutUrl) {
    if (style === 'dark') { // reflection
      x.save(); x.globalAlpha = .18; x.translate(0, floor * 2); x.scale(1, -1); x.drawImage(img, px, py, w, h); x.restore();
      const fade = x.createLinearGradient(0, floor, 0, floor + h * .5); fade.addColorStop(0, 'rgba(12,12,16,0)'); fade.addColorStop(1, 'rgba(12,12,16,1)');
      x.fillStyle = fade; x.fillRect(0, floor, AD_W, h * .5 + 2);
    }
    x.save(); x.shadowColor = 'rgba(0,0,0,.25)'; x.shadowBlur = 40; x.shadowOffsetY = 18; x.drawImage(img, px, py, w, h); x.restore();
  } else {
    const r = 36; x.save(); x.shadowColor = 'rgba(0,0,0,.3)'; x.shadowBlur = 50; x.shadowOffsetY = 22;
    x.fillStyle = '#fff'; roundRect(x, px - 16, py - 16, w + 32, h + 32, r + 10); x.fill(); x.restore();
    x.save(); roundRect(x, px, py, w, h, r); x.clip(); x.drawImage(img, px, py, w, h); x.restore();
  }
  // soft highlight
  const hl = x.createRadialGradient(AD_W * .3, AD_H * .12, 10, AD_W * .3, AD_H * .12, AD_W * .6);
  hl.addColorStop(0, style === 'dark' ? 'rgba(255,255,255,.08)' : 'rgba(255,255,255,.35)'); hl.addColorStop(1, 'rgba(255,255,255,0)');
  x.fillStyle = hl; x.fillRect(0, 0, AD_W, AD_H);
  if (hasText) {
    const dark = style === 'dark' || style === 'pop', fg = dark ? '#ffffff' : '#111114', sub = dark ? 'rgba(255,255,255,.75)' : 'rgba(17,17,20,.6)';
    x.textAlign = 'center'; x.textBaseline = 'alphabetic';
    const fit = (t, size, weight, maxw) => { let s = size; do { x.font = `${weight} ${s}px "e-Ukraine", Roboto, system-ui, sans-serif`; s -= 2; } while (x.measureText(t).width > maxw && s > 20); };
    let y = AD_H * .83;
    if (text.brand) { fit(text.brand.toUpperCase(), 26, 600, AD_W * .8); x.fillStyle = sub; x.fillText(text.brand.toUpperCase(), AD_W / 2, y - 62); }
    if (text.name) { fit(text.name, 64, 800, AD_W * .86); x.fillStyle = fg; x.fillText(text.name, AD_W / 2, y); }
    if (text.tagline) { fit(text.tagline, 34, 500, AD_W * .84); x.fillStyle = sub; x.fillText(text.tagline, AD_W / 2, y + 56); }
  }
  return c.toDataURL('image/jpeg', .9);
}
function roundRect(x, X, Y, W, H, r) { x.beginPath(); x.moveTo(X + r, Y); x.arcTo(X + W, Y, X + W, Y + H, r); x.arcTo(X + W, Y + H, X, Y + H, r); x.arcTo(X, Y + H, X, Y, r); x.arcTo(X, Y, X + W, Y, r); x.closePath(); }

/* ---------------- AI recognition (optional) ---------------- */
async function recognizeProduct(dataUrl) {
  if (!AI.has()) return null;
  const img = await loadImg(dataUrl), k = Math.min(1, 640 / Math.max(img.width, img.height));
  const c = document.createElement('canvas'); c.width = Math.round(img.width * k); c.height = Math.round(img.height * k);
  c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
  const b64 = c.toDataURL('image/jpeg', .85).split(',')[1];
  const { text } = await gemini({
    contents: [{ role: 'user', parts: [{ inline_data: { mime_type: 'image/jpeg', data: b64 } }, { text: 'Що це за товар на фото? Відповідай ЛИШЕ JSON українською: {"name":"коротка назва товару","brand":"бренд або порожньо","tagline":"коротке рекламне гасло до 6 слів"}. Якщо не впевнений у бренді — залиш порожнім.' }] }],
    generationConfig: { temperature: 0.4, responseMimeType: 'application/json' }
  });
  const j = extractJson(text);
  return { name: String(j.name || '').slice(0, 60), brand: String(j.brand || '').slice(0, 40), tagline: String(j.tagline || '').slice(0, 60) };
}

/* ---------------- state + pages ---------------- */
U.favNew = null; // {photo, photoUrl, cut, cutErr, style, ad, step, prefill, ai}

async function startFavorite(prefill = {}) {
  const id = await pickPhoto(1600);
  if (!id) return;
  const photoUrl = await Photos.get(id);
  U.favNew = { photo: id, photoUrl, cut: null, cutErr: '', style: 'studio', ad: '', step: 'cut', prefill, ai: null };
  navigate('favNew');
  const r = await cutoutImage(photoUrl);
  if (!U.favNew || U.favNew.photo !== id) return;
  U.favNew.cut = r.png; U.favNew.cutErr = r.err || '';
  U.favNew.step = 'style';
  await renderAd();
  recognizeProduct(r.png || photoUrl).then(ai => { if (U.favNew && U.favNew.photo === id && ai) { U.favNew.ai = ai; fillFromAi(ai); } }).catch(() => { });
}
async function renderAd() {
  const f = U.favNew; if (!f) return;
  const keep = readFavForm();
  const t = keep || { name: (f.prefill || {}).name || '', brand: '', tagline: '' };
  try { f.ad = await composeAd(f.photoUrl, f.cut, f.style, { name: t.name.trim(), brand: t.brand.trim(), tagline: t.tagline.trim() }); } catch (e) { f.ad = ''; f.cutErr = 'Не вдалося обробити фото'; }
  if (keep && $('#fvName')) { const im = $('.ad-preview img'); if (im && f.ad) { im.src = f.ad; return; } }
  render(); if (keep) writeFavForm(keep);
}
function readFavForm() {
  const n = $('#fvName'); if (!n) return null;
  return { name: n.value, brand: $('#fvBrand').value, tagline: '', store: $('#fvStore').value, price: $('#fvPrice').value, note: $('#fvNote').value, rating: +($('.stars').dataset.v || 0) };
}
function writeFavForm(v) {
  if (!$('#fvName')) return;
  $('#fvName').value = v.name; $('#fvBrand').value = v.brand; $('#fvStore').value = v.store; $('#fvPrice').value = v.price; $('#fvNote').value = v.note;
  setStars(v.rating);
}
function fillFromAi(ai) {
  const set = (id, v) => { const el = $(id); if (el && !el.value && v) el.value = v; };
  set('#fvName', ai.name); set('#fvBrand', ai.brand); 
  if (ai.name) { toast('✨ ЛАД розпізнав товар'); renderAd(); }
}
const starsHtml = v => `<div class="stars" data-v="${v || 0}">${[1, 2, 3, 4, 5].map(i => `<button data-a="favStar" data-v="${i}" class="${i <= v ? 'on' : ''}" aria-label="${i}">★</button>`).join('')}</div>`;
function setStars(v) { const s = $('.stars'); if (!s) return; s.dataset.v = v; $$('button', s).forEach(b => b.classList.toggle('on', +b.dataset.v <= v)); }

PAGES.favNew = () => {
  const f = U.favNew; if (!f) return null;
  const pf = f.prefill || {};
  if (f.step === 'cut') return { title: 'Новий улюблений', html: `<div class="card empty"><div class="spinner"></div><b style="color:var(--text)">✂️ Вирізаю фон…</b><br><span class="small">обробка відбувається на телефоні</span></div>` };
  return {
    title: 'Новий улюблений', html: `
    ${f.ad ? `<div class="ad-preview"><img src="${f.ad}" alt="Рекламна картка товару"></div>` : ''}
    ${f.cutErr ? `<div class="hint" style="margin:0 0 10px">${esc(f.cutErr)}${f.cut ? '' : ' Фото оформлено без вирізання.'}</div>` : ''}
    <div class="chips" style="margin-bottom:12px">${AD_STYLES.map(([v, l]) => `<button class="chip ${f.style === v ? 'on' : 'card-bg'}" data-a="favStyle" data-v="${v}">${l}</button>`).join('')}
      ${!f.cut ? `<button class="chip card-bg" data-a="favRetryCut">↻ Вирізати ще раз</button>` : ''}</div>
    <div class="card">
      <div class="field"><label>Назва</label><input class="input" id="fvName" maxlength="60" placeholder="Напр. Йогурт грецький" value="${esc(pf.name || '')}"></div>
      <div class="row" style="gap:10px"><div class="field grow"><label>Бренд</label><input class="input" id="fvBrand" maxlength="40" value="${esc(pf.brand || '')}"></div>
        <div class="field grow"><label>Ціна, ₴</label><input class="input" id="fvPrice" inputmode="decimal" value="${pf.price || ''}"></div></div>
      <div class="field"><label>${G('Де купував', 'Де купувала')}</label><input class="input" id="fvStore" maxlength="40" placeholder="Сільпо, АТБ…" value="${esc(pf.store || '')}"></div>
      <div class="field"><label>Оцінка</label>${starsHtml(5)}</div>
      <div class="field"><textarea class="input" id="fvNote" maxlength="300" placeholder="Чим сподобався (смак, розмір, для кого)"></textarea></div>
      <div class="btns"><button class="btn" data-a="favSave">Додати в улюблені</button></div>
    </div>`
  };
};

/** мініатюра: картинка з каталогу або власна картка/фото */
const favThumb = (f, cls = '') => !f.img && !f.ad && !f.photo ? `<span class="fav-th fav-noimg ${cls}">${lic('shopping-basket', cls ? 48 : 24)}</span>`
  : f.img && !f.ad ? `<span class="fav-th ${cls}" data-ic="${esc(lic('shopping-basket', cls ? 48 : 24))}"><img src="${esc(f.img)}" alt="" loading="lazy" onerror="this.parentNode.classList.add('fav-noimg');this.parentNode.innerHTML=this.parentNode.dataset.ic"></span>`
  : `<span class="fav-th ph-box ${cls}"><img data-photo="${esc(f.ad || f.photo || '')}" alt=""></span>`;
PAGES.favs = () => {
  const q = (U.favQ || '').trim().toLowerCase();
  const all = S.favs.slice().sort((a, b) => (b.rating || 0) - (a.rating || 0) || (b.date || '').localeCompare(a.date || ''));
  const list = q ? all.filter(f => [f.name, f.brand, f.store].join(' ').toLowerCase().includes(q)) : all;
  return {
    title: 'Улюблені продукти', html: `<label class="field search-f">${lic('search', 20)}<input class="input card-bg" id="favSearch" placeholder="Знайти улюблений продукт" value="${esc(U.favQ || '')}"></label>` +
      (list.length ? `<div class="card list fav-list">${list.map(f => `<div class="item fav-card" data-a="go" data-page="fav" data-id="${f.id}">${favThumb(f)}
        <div class="grow" style="min-width:0"><div class="title ellipsis2">${esc(f.name || 'Без назви')}</div>
          <div class="meta ellipsis">${esc([f.brand, f.store].filter(Boolean).join(' · '))}</div>
          <div class="fav-stars">${[1, 2, 3, 4, 5].map(n => `<i class="${n <= (f.rating || 0) ? 'on' : ''}">${lic('star', 13)}</i>`).join('')}</div></div>
        <div class="amount">${f.price ? money(f.price) : ''}</div></div>`).join('')}</div>`
      : q && all.length ? emptyCard('search', 'Спробуйте іншу назву, бренд чи магазин.', null, 'Нічого не знайдено')
      : emptyCard('heart', 'Напишіть назву або відскануйте штрих-код — ЛАД знайде товар і картинку.', { label: 'Додати продукт', attrs: 'data-a="favNew"' }, 'Улюблених продуктів ще немає'))
  };
};
FABS.favs = () => favAddSheet();

PAGES.fav = p => {
  const f = S.favs.find(x => x.id === p.id); if (!f) return null;
  if (!f.img && !f.photo && !f.ad) setTimeout(() => favAutoImg(f), 50);
  return {
    actions: (f.url ? `<button class="icon-btn" data-a="openLink" data-url="${esc(f.url)}" aria-label="Сторінка товару">${lic('link', 22)}</button>` : '') + shareBtn('favShare', f.id),
    title: 'Улюблений продукт', html: `
    ${(f.img || !f.photo) && !f.ad ? `<div class="fav-hero">${favThumb(f, 'lg')}</div>` : `<div class="ad-preview"><img data-photo="${esc(f.ad || f.photo)}" alt=""></div>`}
    <div class="card">
      <div style="min-width:0"><div class="fav-name">${esc(f.name || 'Без назви')}</div>
        ${f.brand ? `<div class="muted">${esc(f.brand)}</div>` : ''}</div>
      <div class="fav-rate">${starsHtml(f.rating).replace('class="stars"', `class="stars" data-id="${f.id}"`)}</div>
      <div class="sep"></div>
      ${f.store ? `<div class="kv"><span>${G('Де купував', 'Де купувала')}</span><b>${esc(f.store)}</b></div>` : ''}
      ${f.price ? `<div class="kv"><span>Ціна</span><b>${money(f.price)}</b></div>` : ''}
      ${f.code ? `<div class="kv"><span>Штрих-код</span><b>${esc(f.code)}</b></div>` : ''}
      <div class="kv"><span>Додано</span><b>${f.date ? shortDate(f.date) : '—'}</b></div>
      ${f.note ? `<div class="small muted" style="margin-top:8px;line-height:1.45">${esc(f.note)}</div>` : ''}
    </div>
    <div class="btns two"><button class="btn" data-a="favToShop" data-id="${f.id}">Купити ще</button><button class="btn ghost card-btn" data-a="favEdit" data-id="${f.id}">Редагувати</button></div>
    ${f.photo ? `<div class="chips" style="margin:12px 2px">${AD_STYLES.map(([v, l]) => `<button class="chip ${f.style === v ? 'on' : 'card-bg'}" data-a="favRestyle" data-id="${f.id}" data-v="${v}">${l}</button>`).join('')}</div>` : ''}
    <div class="btns"><button class="btn danger" data-a="favDel" data-id="${f.id}">Видалити</button></div>`
  };
};

A.favShare = d => {
  const f = S.favs.find(x => x.id === d.id); if (!f) return;
  shareText([`⭐ ${f.name || 'Улюблений продукт'}${f.rating ? ' ' + '★'.repeat(f.rating) : ''}`, f.store ? 'Де купити: ' + f.store : '', f.price ? 'Ціна: ' + money(f.price) : '', f.note || '', f.url || ''].filter(Boolean).join('\n'));
};

function favEditSheet(f) {
  openSheet(`<h2>Редагувати</h2>
    <div class="field"><label>Назва</label><input class="input" id="feName" maxlength="60" value="${esc(f.name || '')}"></div>
    <div class="row" style="gap:10px"><div class="field grow"><label>Бренд</label><input class="input" id="feBrand" maxlength="40" value="${esc(f.brand || '')}"></div>
      <div class="field grow"><label>Ціна, ₴</label><input class="input" id="fePrice" inputmode="decimal" value="${f.price || ''}"></div></div>
    <div class="field"><label>${G('Де купував', 'Де купувала')}</label><input class="input" id="feStore" maxlength="40" value="${esc(f.store || '')}"></div>
    <div class="field"><label>Нотатка</label><textarea class="input" id="feNote" maxlength="300" placeholder="Чим сподобався (смак, розмір, для кого)">${esc(f.note || '')}</textarea></div>
    <div class="btns"><button class="btn" data-a="favEditSave" data-id="${f.id}">Зберегти</button></div>`);
}

Object.assign(A, {
  favAdd: () => { closeSheet(); startFavorite(); },
  favStar: (d, el) => {
    const s = el.closest('.stars'); const v = +d.v;
    if (s.dataset.id) { const f = S.favs.find(x => x.id === s.dataset.id); if (f) { f.rating = v; save(); } }
    setStars(v); if (s.dataset.id) render();
  },
  favStyle: async d => { const f = U.favNew; if (!f || f.style === d.v) return; f.style = d.v; await renderAd(); },
  favRetryCut: async () => {
    const f = U.favNew; if (!f) return; const keep = readFavForm();
    f.step = 'cut'; render();
    const r = await cutoutImage(f.photoUrl); f.cut = r.png; f.cutErr = r.err || ''; f.step = 'style';
    await renderAd(); if (keep) writeFavForm(keep);
  },
  favSave: async () => {
    const f = U.favNew, v = readFavForm(); if (!f || !v) return;
    if (!v.name.trim()) return invalid('fvName', 'Введіть назву');
    const price = num(v.price); if (v.price.trim() && (price < 0 || price > 1e7)) return invalid('fvPrice', 'Некоректна ціна');
    clearTimeout(favTxtT);
    try { f.ad = await composeAd(f.photoUrl, f.cut, f.style, { name: v.name.trim(), brand: v.brand.trim(), tagline: v.tagline.trim() }); } catch (e) { }
    let adId = '', cutId = '';
    try { if (f.ad) adId = await Photos.put(f.ad); if (f.cut) cutId = await Photos.put(f.cut); } catch (e) { toast('Не вдалося зберегти картку'); return; }
    S.favs.push({ id: uid(), name: v.name.trim(), brand: v.brand.trim(), tagline: v.tagline.trim(), store: v.store.trim(), price: v.price.trim() ? round2(price) : 0,
      rating: v.rating || 5, note: v.note.trim(), photo: f.photo, cut: cutId, ad: adId, style: f.style, date: today() });
    U.favNew = null; save(); toast('❤️ Додано в улюблені');
    U.stack = U.stack.filter(s => s.page !== 'favNew');
    if (!U.stack.some(s => s.page === 'favs')) U.stack.push({ page: 'favs', p: {} });
    render();
  },
  favRestyle: async d => {
    const f = S.favs.find(x => x.id === d.id); if (!f || f.style === d.v) return;
    const photoUrl = await Photos.get(f.photo); if (!photoUrl) { toast('Оригінальне фото не знайдено'); return; }
    toast('Оформлюю…');
    const cut = f.cut ? await Photos.get(f.cut) : null;
    const ad = await composeAd(photoUrl, cut, d.v, { name: f.name, brand: f.brand, tagline: '' });
    const old = f.ad; f.ad = await Photos.put(ad); f.style = d.v; if (old) Photos.del(old);
    save(); render();
  },
  favEdit: d => favEditSheet(S.favs.find(x => x.id === d.id)),
  favEditSave: d => {
    const f = S.favs.find(x => x.id === d.id); const r = $('#sheetBody');
    const name = $('#feName', r).value.trim(); if (!name) return invalid('feName', 'Введіть назву');
    const pr = $('#fePrice', r).value.trim(), price = num(pr); if (pr && (price < 0 || price > 1e7)) return invalid('fePrice', 'Некоректна ціна');
    const before = [f.name, f.brand, f.tagline].join('|');
    Object.assign(f, { name, brand: $('#feBrand', r).value.trim(), store: $('#feStore', r).value.trim(), note: $('#feNote', r).value.trim(), price: pr ? round2(price) : 0 });
    save(); closeSheet(); render();
    if (before !== [f.name, f.brand, f.tagline].join('|')) { const st = f.style; f.style = ''; A.favRestyle({ id: f.id, v: st }); }
  },
  favToShop: d => {
    const f = S.favs.find(x => x.id === d.id);
    if (S.shop.some(i => !i.bought && i.name.toLowerCase() === f.name.toLowerCase())) { toast('Вже є у списку покупок'); return; }
    S.shop.push({ id: uid(), name: f.name, qty: '', buy: f.brand || '', price: f.price || 0, dish: 'Улюблене', store: f.store || '', url: '', bought: false });
    save(); toast('Додано до покупок');
  },
  favDel: async d => {
    const f = S.favs.find(x => x.id === d.id);
    if (!await ask({ title: `Видалити «${f.name}»?`, ok: 'Видалити', danger: true })) return;
    [f.photo, f.ad, f.cut].forEach(x => x && Photos.del(x));
    S.favs = S.favs.filter(x => x.id !== d.id); save(); back();
  }
});

// live preview of the card text
let favTxtT;
document.addEventListener('input', e => { if (['fvName', 'fvBrand', 'fvTag'].includes(e.target.id) && U.favNew) { clearTimeout(favTxtT); favTxtT = setTimeout(renderAd, 450); } });

/* ---------------- пошук товару: за назвою або штрих-кодом ----------------
   Каталоги увімкнених магазинів (з фото й ціною) + Open Food Facts (відкрита база штрих-кодів). */
window.__scanCb = (id, code, err) => { const p = pendingCb[id]; delete pendingCb[id]; if (p) p({ code, err }); };
function scanBarcode() {
  if (!Bridge || !Bridge.scanBarcode) return Promise.resolve({ code: null, err: 'na' });
  return new Promise(res => { const id = uid(); pendingCb[id] = res; Bridge.scanBarcode(id); });
}
const isCode = q => /^\d{8,14}$/.test(String(q || '').replace(/\s/g, ''));
const OFF_F = 'code,product_name,product_name_uk,brands,image_front_url,image_front_small_url,quantity';
const offItem = p => p && (p.product_name_uk || p.product_name) ? { title: [p.product_name_uk || p.product_name, p.quantity].filter(Boolean).join(' '), brand: String(p.brands || '').split(',')[0].trim(),
  img: httpsUrl(p.image_front_url || p.image_front_small_url || ''), code: p.code || '', store: '', price: 0 } : null;
async function favSearch(q) {
  const out = [], code = isCode(q) ? q.replace(/\s/g, '') : '';
  const jobs = [];
  if (code) jobs.push(http('GET', `https://world.openfoodfacts.org/api/v2/product/${code}.json?fields=${OFF_F}`).then(r => { try { const it = offItem(JSON.parse(r.text).product); if (it) out.unshift(it); } catch (e) { } }));
  else jobs.push(http('GET', `https://world.openfoodfacts.org/cgi/search.pl?search_simple=1&json=1&page_size=6&fields=${OFF_F}&search_terms=${encodeURIComponent(q)}`)
    .then(r => { try { (JSON.parse(r.text).products || []).map(offItem).filter(x => x && x.img).forEach(x => out.push(x)); } catch (e) { } }));
  // каталоги магазинів: за назвою, а Zakaz (Novus, METRO, Auchan…) — і за штрих-кодом
  try { await Dir.load(); } catch (e) { }
  // пошук магазинів «за будь-яким словом» і за популярністю: на «Соус Вогняр Борзий чилієць» першими йдуть популярні соуси.
  // Тому питаємо кількома варіантами (повна назва, без першого загального слова, назви в лапках) і самі ранжуємо за збігом слів.
  const qt = tokens(q).filter(t => t.length >= 3), stem = t => stemOf(t);
  const score = title => { const tt = tokens(title); return qt.filter(w => tt.some(t => t.startsWith(stem(w)))).length; };
  const need = Math.max(1, Math.ceil(qt.length * 0.6));
  const variants = code ? [code] : [...new Set([q, qt.slice(1).join(' '), ...(q.match(/«([^«»]+)»|"([^"]+)"/g) || []).map(x => x.replace(/[«»"]/g, '').trim())]
    .filter(v => v && v.length >= 3))].slice(0, 4);
  // Сільпо: магазин міста показує лише те, що є там зараз, — додаємо загальний онлайн-каталог (як на silpo.ua)
  const ZERO = '00000000-0000-0000-0000-000000000000';
  const stores = enabledStores().flatMap(st => st.kind === 'silpo' && st.branch !== ZERO ? [st, { ...st, branch: ZERO, dt: 'DeliveryHome' }] : [st]);
  stores.filter(st => !code || st.kind === 'zakaz').forEach(st => variants.forEach(v => jobs.push(fetchOffers(st, v).then(list => {
    list.filter(o => o.price > 0).forEach(o => { const sc = code ? 99 : score(o.title); if (sc >= 1) out.push({ title: o.title, brand: '', img: o.img || '', imgs: o.imgs, url: o.url || '', store: st.name, price: round2(o.price), code, sc }); });
  }).catch(() => { }))));
  await Promise.all(jobs);
  const seen = new Set(), per = {};
  // є точні збіги — лише вони; немає — найближчі
  const good = out.some(x => x.sc >= need);
  const res = out.filter(x => !good || x.sc === undefined || x.sc >= need).filter(x => { const k = x.title.toLowerCase() + '|' + x.store; if (seen.has(k)) return false; seen.add(k); return true; })
    .sort((a, b) => (b.sc || 0) - (a.sc || 0) || (b.img ? 1 : 0) - (a.img ? 1 : 0))
    .filter(x => x.sc === undefined || (per[x.store] = (per[x.store] || 0) + 1) <= (code ? 1 : 4)).slice(0, 14);
  // картинки Сільпо: перевірити адреси (паралельно, перші 8)
  await Promise.all(res.slice(0, 8).filter(x => !x.img && x.imgs && x.imgs.length).map(async x => {
    x.img = await firstImg(x.imgs);
    // жодна адреса не відкрилась — картинка зі сторінки товару (og:image)
    if (!x.img && x.url) { const u = await ogImage(x.url).catch(() => ''); if (u && await imgOk(u, 4000)) x.img = u; }
  }));
  // товар без картинки — позичити в іншого магазину чи Open Food Facts з тією ж назвою
  res.forEach(x => { if (!x.img) { const tw = mergeKey(x.title); const o = out.find(y => y.img && mergeKey(y.title) === tw); if (o) x.img = o.img; } });
  return res;
}
/** улюблений без картинки — спробувати знайти її за назвою (раз) */
async function favAutoImg(f) {
  if (f.img || f.photo || f.ad || f.imgTried || !f.name || !navigator.onLine) return;
  f.imgTried = true; save();
  try {
    const want = mergeKey(f.name), list = await favSearch(f.name);
    const x = list.find(y => y.img && mergeKey(y.title) === want) || list.find(y => y.img && y.sc >= Math.max(2, tokens(f.name).filter(t => t.length >= 3).length));
    if (x) { f.img = x.img; save(); const top = U.stack[U.stack.length - 1]; if (top && top.page === 'fav' && top.p.id === f.id) render(); }
  } catch (e) { }
}
U.favRes = null;
function favAddSheet(q = '') {
  const r = U.favRes;
  openSheet(`<h2>Улюблений продукт</h2>
    <div class="title-row fav-q"><input class="input grow" id="fvQ" maxlength="80" placeholder="Назва, штрих-код або посилання" value="${esc(q)}" enterkeyhint="search">
      <button class="icon-btn fav-ic" data-a="favScan" aria-label="Сканувати штрих-код">${lic('scan-barcode', 20)}</button>
      <button class="icon-btn fav-ic" data-a="favAdd" aria-label="Сфотографувати товар">${lic('camera', 20)}</button></div>
    <button class="btn" style="margin-top:10px" data-a="favFind">Знайти</button>
    <div id="fvRes">${r && r.loading ? `<div class="sf-load"><div class="spinner"></div><span>${r.url ? 'Читаю сторінку товару…' : 'Шукаю товар…'}</span></div>`
      : r && r.url ? `<div class="small muted" style="margin:10px 6px">Не вдалося прочитати сторінку товару — спробуйте назву.</div>`
      : r && r.list ? (r.list.length ? `<div class="list flat fav-list">${r.list.map((x, i) => `<div class="item fav-res" data-a="favPick" data-i="${i}">${favThumb(x)}
          <div class="grow" style="min-width:0"><div class="title ellipsis2">${esc(x.title)}</div><div class="meta ellipsis">${esc([x.brand, x.store].filter(Boolean).join(' · ') || (x.code ? 'штрих-код ' + x.code : ''))}</div></div>
          <div class="amount">${x.price ? money(x.price) : ''}</div></div>`).join('')}</div>`
        : `<div class="small muted" style="margin:10px 6px">Нічого не знайшлось${r.code ? ` за штрих-кодом ${esc(r.code)}` : ''}.</div>`)
        + (r.q ? `<button class="btn ghost card-btn" style="margin-top:10px" data-a="favManual">Додати «${esc(r.q.slice(0, 40))}» без пошуку</button>` : '') : ''}</div>`,
    sb => { if (!r) setTimeout(() => $('#fvQ', sb)?.focus(), 300); });
}
document.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.id === 'fvQ') { e.preventDefault(); A.favFind(); } });
/* посилання на товар спрацьовує одразу: вставили — і ЛАД читає сторінку */
let favLinkT;
document.addEventListener('input', e => {
  if (e.target.id !== 'fvQ') return; clearTimeout(favLinkT);
  if (firstUrl(e.target.value)) favLinkT = setTimeout(() => { if ($('#fvQ') === e.target && firstUrl(e.target.value)) A.favFind(); }, 600);
});
/** назва, ціна, картинка і магазин зі сторінки товару */
async function favLinkInfo(u) {
  const r = await Promise.race([http('GET', u, null, typeof UA_HTML !== 'undefined' ? UA_HTML : null), new Promise(res => setTimeout(() => res({ status: 0, text: '' }), 9000))]).catch(() => ({ status: 0 }));
  if (r.status !== 200 || !r.text) return null;
  const t = r.text.slice(0, 500000);
  const meta = k => { const m = t.match(new RegExp(`<meta[^>]+(?:property|name)=["']${k}["'][^>]*content=["']([^"']*)["']`, 'i')) || t.match(new RegExp(`<meta[^>]+content=["']([^"']*)["'][^>]*(?:property|name)=["']${k}["']`, 'i')); return m ? htmlDecode(m[1]).trim() : ''; };
  const title = (meta('og:title') || htmlDecode(((t.match(/<title[^>]*>([^<]{2,200})<\/title>/i) || [])[1] || '')).trim()).replace(/\s*[|–—-]\s*[^|–—-]{2,40}$/, '').replace(/\s*•.*$/, '').trim();
  if (!title) return null;
  let img = meta('og:image(?::secure_url)?') || meta('twitter:image');
  try { img = img && !/logo|favicon|placeholder/i.test(img) ? new URL(img, u).href.replace(/^http:\/\//, 'https://') : ''; } catch (e) { img = ''; }
  let store = meta('og:site_name');
  if (!store) try { const h = new URL(u).hostname.replace(/^(www|m)\./, '').split('.')[0]; store = h.charAt(0).toUpperCase() + h.slice(1); } catch (e) { }
  return { title, price: pagePrice(t, meta), img, store: store || '', url: u };
}
function favAddFound(x) {
  const f = { id: uid(), name: String(x.title || '').slice(0, 80), brand: String(x.brand || '').slice(0, 40), tagline: '', store: String(x.store || '').slice(0, 40),
    price: round2(+x.price || 0), rating: 5, note: '', img: x.img || '', code: x.code || '', url: x.url || '', photo: '', ad: '', style: '', date: today() };
  S.favs.push(f); U.favRes = null; save(); closeSheet(); toast('Додано в улюблені');
  U.stack = U.stack.filter(s0 => s0.page !== 'fav'); navigate('fav', { id: f.id });
}
Object.assign(A, {
  favNew: () => { U.favRes = null; favAddSheet(); },
  favFind: async q0 => {
    const q = (typeof q0 === 'string' ? q0 : ($('#fvQ') || {}).value || '').trim(); if (!q) return invalid('fvQ', 'Напишіть назву або штрих-код');
    const url = firstUrl(q);
    if (url) {
      if (U.favRes && U.favRes.url === url && U.favRes.loading) return;
      const res = U.favRes = { url, loading: true }; favAddSheet(q);
      const x = await favLinkInfo(url);
      if (U.favRes !== res) return;
      if (x) { favAddFound(x); return; }
      res.loading = false; favAddSheet(q); return;
    }
    const res = U.favRes = { q, code: isCode(q) ? q : '', loading: true }; favAddSheet(q);
    const list = await favSearch(q);
    if (U.favRes !== res) return;
    res.loading = false; res.list = list; favAddSheet(q);
  },
  favScan: async () => {
    const r = await scanBarcode();
    if (r.err === 'na') { toast('Сканер працює в застосунку на Android — введіть цифри штрих-коду'); $('#fvQ')?.focus(); return; }
    if (!r.code) { if (r.err && r.err !== 'cancel') toast('Не вдалося відсканувати'); return; }
    A.favFind(r.code);
  },
  favPick: d => { const x = U.favRes && U.favRes.list && U.favRes.list[+d.i]; if (x) favAddFound(x); },
  favManual: () => { const q = U.favRes && U.favRes.q; if (q) favAddFound(isCode(q) ? { title: 'Товар ' + q, code: q } : { title: q }); }
});
