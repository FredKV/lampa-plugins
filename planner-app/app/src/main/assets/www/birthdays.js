'use strict';
/* =====================================================================
   Дні народження + ідеї подарунків
   person: {id, name, bday:'YYYY-MM-DD', noYear, photo, remind:days, budget, note, gifts:[]}
   gift:   {id, title, url, price, photo, note, status:'idea'|'planned'|'bought', txId}
   ===================================================================== */
const isLeap = y => (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0;

const Birthdays = {
  dateIn(p, year) {
    const [, m, d] = p.bday.split('-').map(Number);
    const dd = m === 2 && d === 29 && !isLeap(year) ? 28 : d;
    return `${year}-${pad(m)}-${pad(dd)}`;
  },
  next(p, from = today()) {
    const y = parseYmd(from).getFullYear();
    let d = this.dateIn(p, y);
    if (d < from) d = this.dateIn(p, y + 1);
    return d;
  },
  ageAt(p, date) { if (p.noYear) return null; const a = parseYmd(date).getFullYear() - +p.bday.slice(0, 4); return a >= 0 ? a : null; },
  currentAge(p) { if (p.noYear) return null; const t = today(); let a = this.ageAt(p, t); if (this.dateIn(p, parseYmd(t).getFullYear()) > t) a--; return a; },
  upcoming(daysAhead = 365) {
    const t = today();
    return S.people.map(p => { const date = this.next(p, t); return { p, date, days: diffDays(t, date), age: this.ageAt(p, date) }; })
      .filter(x => x.days <= daysAhead).sort((a, b) => a.days - b.days);
  },
  onDate(date) {
    const y = parseYmd(date).getFullYear();
    return S.people.filter(p => this.dateIn(p, y) === date && (p.noYear || +p.bday.slice(0, 4) <= y)).map(p => ({ p, age: this.ageAt(p, date) }));
  },
  mapForRange(from, to) {
    const m = {}; const y1 = parseYmd(from).getFullYear(), y2 = parseYmd(to).getFullYear();
    S.people.forEach(p => { for (let y = y1; y <= y2; y++) { const d = this.dateIn(p, y); if (d >= from && d <= to) m[d] = 1; } });
    return m;
  },
  countdown(days) { return days === 0 ? 'Сьогодні! 🎉' : days === 1 ? 'Завтра' : `через ${days} ${plural(days, 'день', 'дні', 'днів')}`; }
};
REMINDER_PROVIDERS.push(() => {
  const out = [];
  S.people.forEach(p => {
    const date = Birthdays.next(p), age = Birthdays.ageAt(p, date);
    const who = `${p.name}${age ? ` (${age})` : ''}`;
    const g = (p.gifts || []).some(x => x.status === 'bought') ? '' : ' Подарунок ще не придбано 🎁';
    out.push({ id: 'bd14-' + p.id, at: at9(addDays(date, -14)), title: '🎂 Через 2 тижні день народження', text: `${who} — ${shortDate(date)}.${g}` });
    out.push({ id: 'bd7-' + p.id, at: at9(addDays(date, -7)), title: '🎂 Через тиждень день народження', text: `${who} — ${shortDate(date)}.${g}` });
    out.push({ id: 'bd0-' + p.id, at: at9(date), title: '🎂 Сьогодні день народження!', text: `${who} — не забудь привітати 🎉` });
  });
  return out;
});

function avatar(p, size = 46) {
  const initials = p.name.split(/\s+/).map(w => w[0]).slice(0, 2).join('').toUpperCase();
  return p.photo ? `<div class="ava ph-box" style="width:${size}px;height:${size}px"><img data-photo="${esc(p.photo)}" alt=""></div>`
    : `<div class="ava" style="width:${size}px;height:${size}px;font-size:${size * .38}px">${esc(initials)}</div>`;
}

PAGES.birthdays = () => {
  const all = Birthdays.upcoming(), soon = all.filter(x => x.days <= 30).length, mf = U.bdMonth;
  const list = mf == null ? all : all.filter(x => parseYmd(x.date).getMonth() === mf);
  return {
    title: 'Дні народження', html: `
      <div class="card sum-card row-card"><span class="ic-sq t-bd lg">${lic('cake-slice')}</span><div class="grow"><div class="small muted">Наступні 30 днів</div>
        <div class="sum-big">${soon} ${plural(soon, 'день народження', 'дні народження', 'днів народження')}</div></div></div>
      <div class="month-chips">${MONTHS.map((n, i) => `<button class="mchip ${mf === i ? 'on' : ''}" data-a="bdMonth" data-m="${i}">${n}</button>`).join('')}</div>
      ${list.length ? `<div class="card list">${list.map(x => `<div class="item" data-a="go" data-page="person" data-id="${x.p.id}">${avatar(x.p)}
        <div class="grow"><div class="title">${esc(x.p.name)}</div>
        <div class="meta">${shortDate(x.date)}${x.age ? ` · ${x.age} ${plural(x.age, 'рік', 'роки', 'років')}` : ''}${(x.p.gifts || []).length ? ` · ${x.p.gifts.length} ${plural(x.p.gifts.length, 'ідея', 'ідеї', 'ідей')}` : ''}</div></div>
        <span class="pill ${x.days <= 7 ? 'red' : ''}">${Birthdays.countdown(x.days)}</span></div>`).join('')}</div>`
      : all.length ? emptyCard('gift', 'Цього місяця днів народження немає.', null, 'Нікого в цьому місяці')
      : emptyCard('gift', 'Додайте близьких — ЛАД нагадає про свято та допоможе з подарунком.', { label: 'Додати день народження', attrs: 'data-a="personNew"' }, 'Ще нікого немає')}`
  };
};
A.bdMonth = d => { U.bdMonth = U.bdMonth === +d.m ? null : +d.m; render(); };
FABS.birthdays = () => personSheet();

PAGES.person = p => {
  const pr = S.people.find(x => x.id === p.id); if (!pr) return null;
  const date = Birthdays.next(pr), days = diffDays(today(), date), age = Birthdays.currentAge(pr), nextAge = Birthdays.ageAt(pr, date);
  const gifts = (pr.gifts || []).slice().sort((a, b) => ['planned', 'idea', 'bought'].indexOf(a.status) - ['planned', 'idea', 'bought'].indexOf(b.status));
  return {
    actions: shareBtn('personShare', pr.id), title: pr.name, html: `
    <div class="card" style="text-align:center">
      <div style="font-size:22px;font-weight:700;margin-top:4px">${esc(pr.name)}</div>
      <div class="muted">${pr.noYear ? `${+pr.bday.slice(8)} ${MONTHS_GEN[+pr.bday.slice(5, 7) - 1]}` : `${+pr.bday.slice(8)} ${MONTHS_GEN[+pr.bday.slice(5, 7) - 1]} ${pr.bday.slice(0, 4)}`}${age !== null ? ` · ${age} ${plural(age, 'рік', 'роки', 'років')}` : ''}</div>
      <div class="countdown-box">${days === 0 ? '🎉 Сьогодні свято!' : `До свята: <b>${days}</b> ${plural(days, 'день', 'дні', 'днів')}`}${nextAge ? ` · виповниться ${nextAge}` : ''}</div>
      ${pr.note ? `<div class="small muted" style="margin-top:8px">${esc(pr.note)}</div>` : ''}
      <div class="btns"><button class="btn ghost" data-a="personEdit" data-id="${pr.id}">Редагувати</button></div>
    </div>
    <div class="row between" style="margin:22px 4px 10px"><h2 style="margin:0">Ідеї подарунків</h2><button class="chip card-bg pill-btn" data-a="giftNew" data-pid="${pr.id}">Додати ідею</button></div>
    ${gifts.length ? `<div class="list">${gifts.map(g => `<div class="item" data-a="giftEdit" data-pid="${pr.id}" data-id="${g.id}">
      ${g.photo ? `<div class="thumb gift-th ph-box"><img data-photo="${esc(g.photo)}" alt=""></div>` : `<div class="emoji">🎁</div>`}
      <div class="grow"><div class="title">${esc(g.title)}</div><div class="meta">${g.url ? lic('link', 14) : ''}${g.note ? `<span class="ellipsis">${esc(g.note)}</span>` : ''}</div></div>
      <div class="amount">${num(g.price) ? money(num(g.price)) : ''}</div></div>`).join('')}</div>`
      : `<div class="card empty" style="padding:22px">Ще немає ідей. Додайте те, що може сподобатись.</div>`}`
  };
};
FABS.person = () => { const top = U.stack[U.stack.length - 1]; giftSheet(top.p.id); };

function personSheet(id) {
  const p = S.people.find(x => x.id === id) || { name: '', bday: '', noYear: false, photo: '', remind: 3, note: '' };
  openSheet(`<div class="sheet-top gift-top"><div class="gift-h"><h2>${id ? 'Редагувати' : 'Нова людина'}</h2></div>
      <button class="sheet-ic" data-a="giftPhotoPick" aria-label="Додати фото">${lic('camera', 19)}</button></div>
    <div class="gift-main"><div id="gThumb" data-round="1">${giftThumb(p.photo, true)}</div><input class="input" id="pName" maxlength="60" placeholder="Імʼя" value="${esc(p.name)}"></div>
    <div class="ph-field" id="phField" data-val="${esc(p.photo || '')}" hidden></div>
    <div class="field"><label>Дата народження</label><input type="date" class="input" id="pDate" value="${p.noYear ? '2000' + p.bday.slice(4) : p.bday}"></div>
    <div class="switch" style="padding-top:0"><div><b>Рік невідомий</b><div class="small muted">Вік не показуватиметься</div></div>${toggleHtml('pNoYear', p.noYear)}</div>
    <div class="field"><input class="input" id="pNote" maxlength="300" placeholder="Нотатка (розмір, вподобання)" value="${esc(p.note || '')}"></div>
    <div class="btns ${id ? 'two' : ''}">${id ? `<button class="btn danger" data-a="personDel" data-id="${id}">Видалити</button>` : ''}
      <button class="btn" data-a="personSave" data-id="${id || ''}">Зберегти</button></div>`, r => { hydratePhotos(r); if (!id) setTimeout(() => $('#pName', r)?.focus(), 300);
      // обрали дату в майбутньому (напр. найближчий ДН) — це не рік народження: беремо лише день і місяць
      $('#pDate', r).addEventListener('change', e => { const v = e.target.value, t = $('#pNoYear', r);
        if (isDate(v) && v > today() && !t.classList.contains('on')) { t.classList.add('on'); toast(`Збережу як ${parseYmd(v).getDate()} ${MONTHS_GEN[parseYmd(v).getMonth()]} — рік невідомий`); } }); });
}
/* ---------- подарунок: компактне вікно, фото з посилання, картка «поділитися» ---------- */
const firstUrl = t => (String(t || '').match(/https?:\/\/[^\s"'<>]+/i) || [''])[0].replace(/[).,;!?»]+$/, '');
const giftLinkHtml = url => url
  ? `<div class="gift-link"><button class="chip" data-a="openLink" data-url="${esc(url)}">${lic('link', 16)}Посилання${lic('arrow-up-right', 14)}</button><button class="gift-link-x" data-a="giftLinkDel" aria-label="Прибрати посилання">${lic('x', 14)}</button></div>`
  : `<button class="chip gift-link-add" data-a="giftLinkAdd">${lic('link', 16)}Посилання</button>`;
const giftThumb = (ph, round = false) => ph ? `<div class="gift-ph ph-box ${round ? 'round' : ''}"><img data-photo="${esc(ph)}" alt=""><button class="gift-ph-x" data-a="giftPhotoDel" aria-label="Прибрати фото">${lic('x', 13)}</button></div>`
  : `<button class="gift-ph gift-ph-add ${round ? 'round' : ''}" data-a="giftPhotoPick" aria-label="Додати фото">${lic('camera', 22)}</button>`;
function setGiftPhoto(ph) {
  const f = $('#phField'), t = $('#gThumb'); if (!f || !t) return;
  f.dataset.val = ph || ''; t.innerHTML = giftThumb(ph, t.dataset.round === '1'); hydratePhotos(t);
}
const htmlDecode = v => { const t = document.createElement('textarea'); t.innerHTML = v; return t.value; };
/** картинка за адресою → стиснуте фото в ЛАД (id) або null */
async function photoFromUrl(url, maxSide = 900) {
  let data = '';
  try {
    if (Bridge && Bridge.imageData) { const r = await new Promise(res => { const id = uid(); pendingCb[id] = res; Bridge.imageData(url, id); }); if (r.status === 200) data = r.text; }
    else { const b = await (await fetch(url)).blob(); data = await new Promise(res => { const fr = new FileReader(); fr.onload = () => res(fr.result); fr.onerror = () => res(''); fr.readAsDataURL(b); }); }
  } catch (e) { data = ''; }
  if (!/^data:image\//.test(data || '')) return null;
  const im = await new Promise(res => { const i = new Image(); i.onload = () => res(i); i.onerror = () => res(null); i.src = data; });
  if (!im || im.naturalWidth < 60 || im.naturalHeight < 60) return null;
  const k = Math.min(1, maxSide / Math.max(im.naturalWidth, im.naturalHeight)), c = document.createElement('canvas');
  c.width = Math.round(im.naturalWidth * k); c.height = Math.round(im.naturalHeight * k);
  const x = c.getContext('2d'); x.fillStyle = '#fff'; x.fillRect(0, 0, c.width, c.height); x.drawImage(im, 0, 0, c.width, c.height);
  try { return await Photos.put(c.toDataURL('image/jpeg', 0.85)); } catch (e) { return null; }
}
/** зі сторінки товару: фото (og:image), назва і ціна — лише туди, де ще порожньо */
async function giftFromLink(u) {
  const still = () => $('#gUrl') && $('#gUrl').value === u;
  const r = await Promise.race([http('GET', u, null, typeof UA_HTML !== 'undefined' ? UA_HTML : null), new Promise(res => setTimeout(() => res({ status: 0, text: '' }), 9000))]).catch(() => ({ status: 0 }));
  if (!still() || r.status !== 200 || !r.text) { if (still() && !photoVal($('#sheetBody'))) toast('Фото з посилання не знайшлося — додайте своє 📷'); return; }
  const t = r.text.slice(0, 500000);
  const meta = k => { const m = t.match(new RegExp(`<meta[^>]+(?:property|name)=["']${k}["'][^>]*content=["']([^"']*)["']`, 'i')) || t.match(new RegExp(`<meta[^>]+content=["']([^"']*)["'][^>]*(?:property|name)=["']${k}["']`, 'i')); return m ? htmlDecode(m[1]).trim() : ''; };
  const title = meta('og:title') || htmlDecode(((t.match(/<title[^>]*>([^<]{2,200})<\/title>/i) || [])[1] || '')).trim();
  const price = pagePrice(t, meta);
  let img = meta('og:image(?::secure_url)?') || meta('twitter:image');
  try { img = img ? new URL(img, u).href.replace(/^http:\/\//, 'https://') : ''; } catch (e) { img = ''; }
  if (title && !$('#gTitle').value.trim()) $('#gTitle').value = title.replace(/\s*[|–—-]\s*[^|–—-]{2,40}$/, '').slice(0, 120);
  if (price > 0 && !$('#gPrice').value.trim()) $('#gPrice').value = String(round2(price));
  if (photoVal($('#sheetBody'))) return;
  const ph = img && !/logo|favicon|placeholder/i.test(img) ? await photoFromUrl(img) : null;
  if (!still()) { if (ph) Photos.del(ph); return; }
  if (ph) { setGiftPhoto(ph); toast('Фото підтягнуто з посилання'); } else toast('Фото з посилання не знайшлося — додайте своє 📷');
}
/** ціна товару зі сторінки: schema.org Product/Offer (JSON-LD) → itemprop="price" → мета-теги → "price": у вбудованих даних */
function pagePrice(t, meta) {
  const ok = v => { const n = num(String(v).replace(/\s/g, '').replace(',', '.')); return n > 0 && n < 1e7 ? n : 0; };
  const walk = o => { if (!o || typeof o !== 'object') return 0;
    if (Array.isArray(o)) { for (const x of o) { const v = walk(x); if (v) return v; } return 0; }
    for (const k of ['price', 'lowPrice']) if (o[k] != null && (o.priceCurrency || o['@type'] === 'Offer' || o['@type'] === 'AggregateOffer') && ok(o[k])) return ok(o[k]);
    for (const k of ['offers', '@graph', 'mainEntity', 'itemListElement']) { const v = walk(o[k]); if (v) return v; }
    for (const k in o) if (o[k] && typeof o[k] === 'object' && !['offers', '@graph', 'mainEntity', 'itemListElement'].includes(k)) { const v = walk(o[k]); if (v) return v; }
    return 0; };
  for (const m of t.matchAll(/<script[^>]+application\/ld\+json[^>]*>([\s\S]*?)<\/script>/gi)) { try { const v = walk(JSON.parse(m[1].trim())); if (v) return v; } catch (e) { } }
  const ip = t.match(/itemprop=["']price["'][^>]*content=["']([\d\s.,]+)["']/i) || t.match(/content=["']([\d\s.,]+)["'][^>]*itemprop=["']price["']/i);
  if (ip && ok(ip[1])) return ok(ip[1]);
  const mp = meta('product:price:amount') || meta('og:price:amount') || meta('twitter:data1');
  if (mp && ok(mp.replace(/[^\d.,\s]/g, ''))) return ok(mp.replace(/[^\d.,\s]/g, ''));
  const js = t.match(/"(?:price|salePrice|finalPrice|currentPrice)"\s*:\s*"?(\d{2,7}(?:[.,]\d{1,2})?)"?/i);
  return js ? ok(js[1]) : 0;
}
function giftSetLink(u) {
  $('#gUrl').value = u; $('#gLink').innerHTML = giftLinkHtml(u);
  giftFromLink(u);
}
/** гарна картка подарунка для месенджерів: фото, назва, ціна, для кого, примітки */
async function giftCard(g) {
  const W = 1080, H = 1350, c = document.createElement('canvas'); c.width = W; c.height = H;
  const x = c.getContext('2d'), F = '"LAD e-Ukraine", "Roboto", sans-serif';
  try { await document.fonts.load(`500 60px "LAD e-Ukraine"`); } catch (e) { }
  const bg = x.createLinearGradient(0, 0, W, H); bg.addColorStop(0, '#fff6ee'); bg.addColorStop(1, '#fbe4ee'); x.fillStyle = bg; x.fillRect(0, 0, W, H);
  const rr = (X, Y, w, h, r) => { x.beginPath(); x.moveTo(X + r, Y); x.arcTo(X + w, Y, X + w, Y + h, r); x.arcTo(X + w, Y + h, X, Y + h, r); x.arcTo(X, Y + h, X, Y, r); x.arcTo(X, Y, X + w, Y, r); x.closePath(); };
  // фото
  const PX = 60, PY = 60, PW = W - 120, PH = 700;
  x.save(); rr(PX, PY, PW, PH, 48); x.clip();
  const src = g.photo ? await Photos.get(g.photo).catch(() => null) : null;
  const im = src ? await new Promise(res => { const i = new Image(); i.onload = () => res(i); i.onerror = () => res(null); i.src = src; }) : null;
  if (im) {
    x.fillStyle = '#fff'; x.fillRect(PX, PY, PW, PH);
    const k = Math.min(PW / im.naturalWidth, PH / im.naturalHeight), w = im.naturalWidth * k, h = im.naturalHeight * k; // повністю видно товар
    x.drawImage(im, PX + (PW - w) / 2, PY + (PH - h) / 2, w, h);
  } else {
    const gg = x.createLinearGradient(PX, PY, PX + PW, PY + PH); gg.addColorStop(0, '#f6b7cf'); gg.addColorStop(1, '#f2c48d'); x.fillStyle = gg; x.fillRect(PX, PY, PW, PH);
    x.font = '260px sans-serif'; x.textAlign = 'center'; x.textBaseline = 'middle'; x.fillText('🎁', W / 2, PY + PH / 2 + 10); x.textAlign = 'left';
  }
  x.restore();
  // текст
  x.textBaseline = 'top'; let y = PY + PH + 44;
  const wrap = (txt, font, color, lh, max) => {
    x.font = font; x.fillStyle = color; const words = String(txt || '').split(/\s+/).filter(Boolean); let line = '', n = 0;
    for (const w of words) { const t = line ? line + ' ' + w : w; if (x.measureText(t).width > W - 120 && line) { if (n === max - 1) { while (line && x.measureText(line + '…').width > W - 120) line = line.slice(0, -1); x.fillText(line + '…', 60, y); y += lh; return; } x.fillText(line, 60, y); y += lh; n++; line = w; } else line = t; }
    if (line) { x.fillText(line, 60, y); y += lh; }
  };
  wrap(g.title || 'Подарунок', `600 64px ${F}`, '#25292b', 78, 2);
  if (num(g.price) > 0) { y += 6; wrap(money(num(g.price)), `600 56px ${F}`, '#1f8a55', 66, 1); }
  y += 10; wrap(g.who, `400 36px ${F}`, '#6c6f70', 46, 1);
  if (g.note) { y += 8; wrap(g.note, `400 34px ${F}`, '#4a4d4e', 44, 2); }
  const H2 = Math.min(H, Math.max(PY + PH + 300, y + 110));
  x.font = `500 30px ${F}`; x.fillStyle = 'rgba(37,41,43,.45)'; x.textAlign = 'right'; x.fillText(g.url ? '🔗 посилання — у повідомленні · ЛАД' : 'ЛАД', W - 60, H2 - 70); x.textAlign = 'left';
  const out = document.createElement('canvas'); out.width = W; out.height = H2; out.getContext('2d').drawImage(c, 0, 0);
  return out.toDataURL('image/jpeg', 0.9);
}
function giftSheet(pid, id) {
  const pr = S.people.find(x => x.id === pid);
  const g = (pr.gifts || []).find(x => x.id === id) || { title: '', url: '', price: '', photo: '', note: '', status: 'idea' };
  openSheet(`<div class="sheet-top gift-top"><div class="gift-h"><h2>${id ? 'Подарунок' : 'Ідея подарунка'}</h2><div class="small muted ellipsis">для ${esc(pr.name)}</div></div>
      <button class="sheet-ic" data-a="giftPhotoPick" aria-label="Додати фото">${lic('camera', 19)}</button>
      <button class="sheet-ic" data-a="giftShare" data-pid="${pid}" aria-label="Поділитися">${lic('share', 19)}</button></div>
    <div class="gift-main"><div id="gThumb">${giftThumb(g.photo)}</div><input class="input" id="gTitle" maxlength="120" placeholder="Назва подарунка" value="${esc(g.title)}"></div>
    <div class="ph-field" id="phField" data-val="${esc(g.photo || '')}" hidden></div>
    <div class="gift-row"><input class="input" id="gPrice" inputmode="decimal" value="${g.price || ''}" placeholder="Вартість, ₴" aria-label="Орієнтовна вартість">
      <div id="gLink">${giftLinkHtml(g.url)}</div></div>
    <input type="hidden" id="gUrl" value="${esc(g.url)}">
    <textarea class="input gift-note" id="gNote" rows="2" maxlength="500" placeholder="Примітки (колір, розмір…)">${esc(g.note)}</textarea>
    ${g.txId ? `<div class="small muted" style="margin:-4px 4px 10px">💸 Сума внесена у витрати «Подарунки»</div>` : ''}
    <div class="btns ${id ? 'two' : ''}">${id ? `<button class="btn danger" data-a="giftDel" data-pid="${pid}" data-id="${id}">Видалити</button>` : ''}
      <button class="btn" data-a="giftSave" data-pid="${pid}" data-id="${id || ''}">Зберегти</button></div>`, r => { hydratePhotos(r); if (!id) setTimeout(() => $('#gTitle', r)?.focus(), 300); });
}

Object.assign(A, {
  personShare: d => { const pr = S.people.find(x => x.id === d.id); if (!pr) return; const date = Birthdays.next(pr), age = Birthdays.ageAt(pr, date);
    shareText(`🎂 ${pr.name} — день народження ${dateLabel(date)}${age ? ` (${age} ${plural(age, 'рік', 'роки', 'років')})` : ''}`); },
  personNew: () => personSheet(),
  personEdit: d => personSheet(d.id),
  personSave: d => {
    const r = $('#sheetBody'); const name = $('#pName', r).value.trim(); const date = $('#pDate', r).value;
    if (name.length < 1) return invalid('pName', 'Введіть імʼя');
    if (!isDate(date)) return invalid('pDate', 'Вкажіть дату народження');
    const noYear = $('#pNoYear', r).classList.contains('on') || date > today(); // майбутня дата — лише день і місяць
    const data = { name: name.slice(0, 60), bday: noYear ? '0000' + date.slice(4) : date, noYear, note: $('#pNote', r).value.trim().slice(0, 300), photo: photoVal(r) };
    let p;
    if (d.id) { p = S.people.find(x => x.id === d.id); if (p.photo && p.photo !== data.photo) Photos.del(p.photo); Object.assign(p, data); }
    else { p = { id: uid(), budget: 0, gifts: [], ...data }; S.people.push(p); }
    ensureNotifPermission();
    save(); closeSheet();
    if (!d.id) navigate('person', { id: p.id }); else render();
    toast('Збережено');
  },
  personDel: async d => {
    const p = S.people.find(x => x.id === d.id);
    if (!await ask({ title: `Видалити ${p.name}?`, text: 'Разом з усіма ідеями подарунків. Витрати у фінансах залишаться.', ok: 'Видалити', danger: true })) return;
    if (p.photo) Photos.del(p.photo); (p.gifts || []).forEach(g => g.photo && Photos.del(g.photo));
    S.people = S.people.filter(x => x.id !== d.id); save();
    if (U.stack.length && U.stack[U.stack.length - 1].page === 'person') back(); else render();
  },
  giftNew: d => giftSheet(d.pid),
  giftEdit: d => giftSheet(d.pid, d.id),
  openLink: d => openUrl(d.url),
  giftPhotoPick: async () => { const t = $('#gThumb'); const ph = await pickPhoto(1400, t && t.dataset.round === '1' ? 'round' : 'square'); if (ph) setGiftPhoto(ph); },
  giftPhotoDel: () => setGiftPhoto(''),
  giftLinkAdd: () => {
    const box = $('#gLink'); if (!box) return;
    box.innerHTML = `<input class="input" id="gUrlIn" inputmode="url" placeholder="Вставте посилання">`;
    const i = $('#gUrlIn'); i.focus();
    // вставили посилання (або текст із ним) — одразу стає словом «Посилання», а фото підтягується саме
    let tm = 0, fired = false; // поле зникає → браузер ще раз шле change/blur — спрацьовуємо лише раз
    const done = () => { if (fired || !$('#gUrlIn')) return; const v = i.value.trim(), u = firstUrl(v);
      if (!v) { fired = true; box.innerHTML = giftLinkHtml(''); return; }
      if (!u) { toast('Це не схоже на посилання'); return; }
      fired = true; clearTimeout(tm); giftSetLink(u); };
    i.addEventListener('paste', () => setTimeout(done, 0)); i.addEventListener('change', done);
    i.addEventListener('input', () => { clearTimeout(tm); if (/https?:\/\/[^\s/]+\.[^\s/]{2,}/i.test(i.value)) tm = setTimeout(done, 700); }); // ввели — за мить спрацьовує саме
    i.addEventListener('blur', () => setTimeout(() => { if (!fired && $('#gUrlIn') === i && !i.value.trim()) { fired = true; box.innerHTML = giftLinkHtml(''); } }, 150));
  },
  giftLinkDel: () => { $('#gUrl').value = ''; $('#gLink').innerHTML = giftLinkHtml(''); },
  giftShare: async d => {
    const r = $('#sheetBody'), pr = S.people.find(x => x.id === d.pid); if (!r || !pr) return;
    const nx = parseYmd(Birthdays.next(pr));
    const g = { title: $('#gTitle', r).value.trim(), price: $('#gPrice', r).value.trim(), note: $('#gNote', r).value.trim(), url: $('#gUrl', r).value.trim(), photo: photoVal(r),
      who: `для ${pr.name} · ДН ${nx.getDate()} ${MONTHS_GEN[nx.getMonth()]}` };
    if (!g.title) return invalid('gTitle', 'Введіть назву подарунка');
    const text = [`🎁 ${g.title}`, num(g.price) > 0 ? money(num(g.price)) : '', g.who.replace(/^д/, 'Д'), g.note, g.url].filter(Boolean).join('\n');
    if (!(Bridge && Bridge.shareImage)) { shareText(text); return; }
    toast('Готую картку…');
    try { Bridge.shareImage(await giftCard(g), text); } catch (e) { shareText(text); }
  },
  giftSave: async d => {
    const r = $('#sheetBody'); const p = S.people.find(x => x.id === d.pid);
    const title = $('#gTitle', r).value.trim(); if (!title) return invalid('gTitle', 'Введіть назву подарунка');
    const pend = $('#gUrlIn', r); if (pend && pend.value.trim()) { const u = firstUrl(pend.value); if (!u) return invalid('gUrlIn', 'Це не схоже на посилання'); $('#gUrl', r).value = u; }
    const url = $('#gUrl', r).value.trim();
    const priceRaw = $('#gPrice', r).value.trim(), price = num(priceRaw);
    if (priceRaw && (price < 0 || price > 1e8)) return invalid('gPrice', 'Некоректна вартість');
    const status = (((p.gifts || []).find(x => x.id === d.id) || {}).status) || 'idea'; // статус більше не обирається — лишається як був
    const data = { title: title.slice(0, 120), url, price: priceRaw ? round2(price) : '', note: $('#gNote', r).value.trim().slice(0, 500), photo: photoVal(r), status };
    p.gifts = p.gifts || [];
    let g = p.gifts.find(x => x.id === d.id);
    const wasBought = g && g.status === 'bought';
    if (g) { if (g.photo && g.photo !== data.photo) Photos.del(g.photo); Object.assign(g, data); }
    else { g = { id: uid(), txId: '', ...data }; p.gifts.push(g); }
    save(); closeSheet(); render();
    // integration with finances
    if (status === 'bought' && !wasBought && !g.txId) {
      if (await ask({ title: 'Внести у витрати?', text: `Записати ${price ? money(price) : 'покупку'} у категорію «Подарунки»?`, ok: 'Так, внести', cancel: 'Ні' })) {
        const amount = price || await askNumber({ title: 'Скільки коштував подарунок?' });
        if (amount) {
          const tx = Fin.add({ type: 'exp', amount, cat: 'gift', note: `Подарунок для ${p.name}: ${g.title}`.slice(0, 200) });
          g.txId = tx.id; if (!price) g.price = amount;
          save(); render(); toast('Внесено у витрати «Подарунки»'); Fin.checkBudget(tx);
        }
      }
    } else if (status !== 'bought' && wasBought && g.txId && S.tx.some(t => t.id === g.txId)) {
      if (await ask({ title: 'Прибрати витрату?', text: 'Подарунок більше не позначено як придбаний. Видалити повʼязану витрату з фінансів?', ok: 'Видалити витрату', cancel: 'Залишити' })) {
        Fin.remove(g.txId); g.txId = ''; save(); render();
      }
    }
  },
  giftDel: async d => {
    const p = S.people.find(x => x.id === d.pid); const g = p.gifts.find(x => x.id === d.id);
    if (!await ask({ title: 'Видалити подарунок?', text: g.txId ? 'Повʼязана витрата у фінансах залишиться.' : '', ok: 'Видалити', danger: true })) return;
    if (g.photo) Photos.del(g.photo);
    p.gifts = p.gifts.filter(x => x.id !== d.id); save(); render();
  }
});
