/* =====================================================================
   Фільми й серіали: «Хочу подивитися» / «Дивлюсь» / «Переглянуто».
   Пошук — iTunes (фільми) і TVMaze (серіали), без ключів; паралельно ЛАД шукає
   в інтернеті (Gemini з пошуком Google, потім Claude) — так знаходяться й українські назви.
   Постер — справжній або намальований. Для серіалу — сезон і серія.
   movie: {id, title, orig, kind:'movie'|'series', year, poster, desc, short, genre, status, rating,
           season, episode, seasons, added, started, finished}
   ===================================================================== */
const MOVIE_ST = [['want', 'Хочу'], ['done', 'Переглянуто']];
U.movieTab = U.movieTab || 'want';
U.movieRes = null;
/** чистий список сервісів: без порожніх, дублів і довгих фраз */
const whereList = a => [...new Set((Array.isArray(a) ? a : []).map(x => String(x || '').trim()).filter(x => x && x.length <= 30 && !/легальн|…|тощо/i.test(x)))].slice(0, 6);
const kindTxt = k => k === 'series' ? 'Серіал' : 'Фільм';

const Movies = {
  list: st => (S.movies || []).filter(m => (m.status === 'done' ? 'done' : 'want') === st).sort((a, b) => (b.added || 0) - (a.added || 0)),
  /** iTunes (фільми) + TVMaze (серіали) → [{title, orig, kind, year, poster, desc, genre, seasons}] */
  async search(q) {
    const out = []; let offline = true;
    const it = async country => {
      const r = await http('GET', `https://itunes.apple.com/search?media=movie&entity=movie&limit=10&country=${country}&term=${encodeURIComponent(q)}`);
      if (r.status !== 0) offline = false;
      try {
        (JSON.parse(r.text).results || []).forEach(x => x.trackName && out.push({ title: x.trackName, orig: '', kind: 'movie', year: String(x.releaseDate || '').slice(0, 4),
          poster: httpsUrl(String(x.artworkUrl100 || '').replace('100x100bb', '600x900bb')), desc: stripHtml(x.longDescription || x.shortDescription || ''), genre: x.primaryGenreName || '' }));
      } catch (e) { }
    };
    const tv = async () => {
      const r = await http('GET', 'https://api.tvmaze.com/search/shows?q=' + encodeURIComponent(q));
      if (r.status !== 0) offline = false;
      try {
        (JSON.parse(r.text) || []).slice(0, 8).forEach(({ show: s }) => s && s.name && out.push({ title: s.name, orig: '', kind: 'series', year: String(s.premiered || '').slice(0, 4),
          poster: httpsUrl(s.image && (s.image.original || s.image.medium)), desc: stripHtml(s.summary), genre: (s.genres || [])[0] || '',
          where: [((s.webChannel || {}).name || (s.network || {}).name || '')].filter(Boolean) }));
      } catch (e) { }
    };
    await Promise.all([it('ua'), tv()]);
    if (out.filter(x => x.kind === 'movie').length < 2) await it('us');
    const seen = new Map();
    out.forEach(m => {
      const k = m.kind + '|' + m.title.toLowerCase().replace(/[^a-zа-яіїєґ0-9]/gi, '').slice(0, 40) + '|' + m.year;
      const prev = seen.get(k), score = x => (x.poster ? 4 : 0) + (x.desc ? 2 : 0);
      if (!prev || score(m) > score(prev)) seen.set(k, m);
    });
    const res = [...seen.values()].sort((a, b) => (b.poster ? 1 : 0) - (a.poster ? 1 : 0)).slice(0, 12);
    res.offline = offline && !res.length;
    return res;
  },
  /** пошук в інтернеті через ШІ: українські назви, нові фільми, постер зі сторінки фільму */
  async webFind(q, free = false) {
    if (!AI.has()) return [];
    const okList = t => { try { const j = extractJson(t); return Array.isArray(j.items) && j.items.some(x => x && x.title); } catch (e) { return false; } };
    const res = await gemini({
      contents: [{ role: 'user', parts: [{ text: `Знайди в інтернеті фільм або серіал за запитом «${q}». Шукай і українські назви та прокат, зокрема на сайтах: Українська Вікіпедія, Takflix, MEGOGO, SWEET.TV, Київстар ТБ, kino-teatr.ua, Multiplex, Планета Кіно, Netflix. ` +
        'Поверни ЛИШЕ JSON {"items":[{"title":"назва українською","orig":"оригінальна назва","kind":"movie або series","year":"рік","seasons":кількість сезонів або 0,"genre":"жанр 1–2 словами","desc":"2–3 речення українською, про що, без спойлерів","url":"адреса сторінки цього фільму (українська Вікіпедія, Takflix, MEGOGO, SWEET.TV, kino-teatr.ua, IMDb, Netflix)","poster":"пряма https-адреса постера або порожньо","where":["легальні сервіси, де його можна дивитися в Україні: Netflix, MEGOGO, SWEET.TV, Київстар ТБ, Takflix, Apple TV, Prime Video, кінотеатри…"]}]} — до 3 найкращих збігів. ' +
        'Якщо нічого не знайшов — {"items":[]}. Не вигадуй: лише те, що реально знайшов.' }] }],
      generationConfig: { temperature: 0.2 }
    }, { web: true, timeout: 25000, maxModels: 2, accept: okList, free });
    const j = extractJson(res.text), src = aiSourceUrls(res);
    const list = (Array.isArray(j.items) ? j.items : []).filter(x => x && x.title).slice(0, 3).map(x => ({
      title: String(x.title).slice(0, 200), orig: String(x.orig || '').slice(0, 200), kind: x.kind === 'series' ? 'series' : 'movie',
      year: String(x.year || '').slice(0, 4), seasons: Math.max(0, Math.min(99, +x.seasons || 0)), genre: String(x.genre || '').slice(0, 40),
      desc: String(x.desc || '').slice(0, 2000), web: true, where: whereList(x.where),
      url: /^https:\/\/\S+$/.test(String(x.url || '')) ? String(x.url) : '',
      poster: /^https:\/\/\S+$/.test(String(x.poster || '')) ? String(x.poster) : '' }));
    await Promise.all(list.map(async (m, i) => { m.poster = await coverFromPages([m.url, ...(i === 0 ? src : [])], m.poster, true); }));
    return list;
  },
  /** постер для вже доданого фільму без картинки */
  async findPoster(m) {
    const okUrl = t => { try { return /^https:/.test(extractJson(t).url || ''); } catch (e) { return false; } };
    const res = await gemini({ contents: [{ role: 'user', parts: [{ text: `Знайди в інтернеті сторінку ${m.kind === 'series' ? 'серіалу' : 'фільму'} «${m.title}»${m.orig ? ' (' + m.orig + ')' : ''}${m.year ? ', ' + m.year : ''} — Українська Вікіпедія, Takflix, MEGOGO, SWEET.TV, Київстар ТБ, kino-teatr.ua, Multiplex, Планета Кіно, Netflix, IMDb або Вікіпедія, де є вертикальний постер (афіша), а не кадр із фільму. ` +
      'Поверни ЛИШЕ JSON {"url":"адреса сторінки"}. Якщо не знайшов — {"url":""}.' }] }] }, { web: true, timeout: 25000, maxModels: 2, accept: okUrl });
    let u = ''; try { u = extractJson(res.text).url || ''; } catch (e) { }
    const inText = (String(res.text).match(/https:\/\/[^\s"'<>)\]]+/g) || []).filter(x => !/\.(jpe?g|png|webp|gif)(\?|$)/i.test(x));
    return coverFromPages([u, ...inText, ...aiSourceUrls(res)], '', true);
  },
  /** короткий опис українською і жанр */
  async ai(m, free = false) {
    if (!AI.has() || m.aiDone) return;
    const { text } = await gemini({
      contents: [{ role: 'user', parts: [{ text: `${kindTxt(m.kind)} «${m.title}»${m.orig ? ' (' + m.orig + ')' : ''}${m.year ? ', ' + m.year : ''}. ` +
        (m.desc ? `Опис: «${m.desc.slice(0, 1500)}». ` : '') +
        'Напиши українською 2–3 речення, про що це, без спойлерів, і жанр 1–2 словами. Також перелічи легальні сервіси, де це можна дивитися в Україні (Netflix, MEGOGO, SWEET.TV, Київстар ТБ, Takflix, Apple TV, Prime Video, Disney+ тощо), — лише ті, де справді є. ' +
        'Якщо не знаєш і опису немає — поверни порожні рядки, нічого не вигадуй. Відповідай ЛИШЕ JSON: {"short":"...","genre":"...","where":["..."]}' }] }],
      generationConfig: { temperature: 0.3, responseMimeType: 'application/json', maxOutputTokens: 400 }
    }, { fast: true, timeout: 20000, web: true, free, accept: t => { try { return !!String(extractJson(t).short || '').trim(); } catch (e) { return false; } } });
    const j = extractJson(text);
    m.short = String(j.short || '').slice(0, 600); if (j.genre && !m.genre) m.genre = String(j.genre).slice(0, 40);
    const w = whereList(j.where); if (w.length) m.where = [...new Set([...(m.where || []), ...w])].slice(0, 6);
    m.aiDone = true;
  }
};

/** постер: справжній або намальований (назва + рік на кольорі з назви) */
function moviePoster(m, size) {
  if (m.posterPhoto) return `<span class="bk-cwrap ${size} ph-box mv-own"><img class="bk-cover ${size}" data-photo="${esc(m.posterPhoto)}" alt=""></span>`;
  const hue = Math.abs(seedOfStr(m.title + (m.orig || ''))) % 360;
  const g = `<div class="bk-cover gen mv-gen ${size}" style="--h:${hue}"><b>${esc(m.title)}</b><span>${esc([kindTxt(m.kind), m.year].filter(Boolean).join(' · '))}</span></div>`;
  return m.poster && !m.posterBad ? `<span class="bk-cwrap ${size}" data-gen="${esc(g)}" data-id="${esc(m.id || '')}"><img class="bk-cover ${size}" src="${esc(m.poster)}" alt="" loading="lazy" onerror="window.__posterBad(this.parentNode)"></span>` : g;
}
window.__posterBad = w => {
  if (!w) return; const id = w.dataset.id; w.innerHTML = w.dataset.gen;
  const m = (S.movies || []).find(x => x.id === id);
  if (m && !m.posterBad) { m.posterBad = true; save(); if ((U.stack[U.stack.length - 1] || {}).page === 'movie') render(); }
};

PAGES.movies = () => {
  const cnt = Object.fromEntries(MOVIE_ST.map(([k]) => [k, Movies.list(k).length]));
  const q = (U.movieQ || '').trim().toLowerCase();
  const list = Movies.list(U.movieTab).filter(m => !q || (m.title + ' ' + (m.orig || '')).toLowerCase().includes(q));
  return {
    title: 'Фільми й серіали', html: `
    <div class="card bk-shelf"><div class="row" style="gap:16px"><span class="ic-sq xl t-movie">${lic('clapperboard', 28)}</span>
      <div style="min-width:0"><div class="bk-sh-t">Твоя кінотека</div><div class="small muted">Зберігай те, що хочеться подивитися</div></div></div>
      <div class="bk-counts" style="grid-template-columns:repeat(${MOVIE_ST.length},1fr)">${MOVIE_ST.map(([k, l]) => `<div><b>${cnt[k]}</b><span>${l}</span></div>`).join('')}</div></div>
    <label class="field search-f">${lic('search', 20)}<input class="input card-bg" id="movieSearch" placeholder="Знайти фільм або серіал" value="${esc(U.movieQ || '')}"></label>
    <div class="seg">${MOVIE_ST.map(([k, l]) => `<button data-a="movieTab" data-v="${k}" class="${U.movieTab === k ? 'on' : ''}">${l}</button>`).join('')}</div>
    ${list.length ? list.map(m => `<div class="card bk-row" data-a="go" data-page="movie" data-id="${m.id}">${moviePoster(m, 'm')}
        <div class="grow" style="min-width:0"><b class="ellipsis2">${esc(m.title)}</b><div class="small muted ellipsis">${esc(m.orig && m.orig !== m.title ? m.orig : m.genre || '')}</div>
        <div class="bk-tags">${[kindTxt(m.kind), m.year, (m.where || [])[0]].filter(Boolean).map(x => `<span>${esc(x)}</span>`).join('')}</div>
        ${m.status === 'done' && m.rating ? `<div class="bk-rate" aria-label="Оцінка ${m.rating} з 5">${[1, 2, 3, 4, 5].map(n => `<i class="${n <= m.rating ? 'on' : ''}">${lic('star', 18)}</i>`).join('')}</div>` : ''}
        ${m.status !== 'done' ? `<button class="bk-start" data-a="movieStatus" data-id="${m.id}" data-v="done">${lic('eye', 16)}Переглянуто</button>` : ''}</div></div>`).join('')
      : q ? emptyCard('search', 'Спробуй змінити запит.', null, 'Нічого не знайдено')
      : emptyCard(U.movieTab === 'done' ? 'star' : 'clapperboard', U.movieTab === 'want' ? 'Напишіть назву фільму чи серіалу — знайду постер і опис.' : 'Додай фільм чи серіал — він зʼявиться тут.', { label: 'Додати фільм чи серіал', attrs: 'data-a="movieNew"' }, U.movieTab === 'want' ? 'Список порожній' : 'Переглянутого ще немає')}`
  };
};
FABS.movies = () => movieAddSheet();

PAGES.movie = p => {
  const m = (S.movies || []).find(x => x.id === p.id); if (!m) return null;
  const ser = m.kind === 'series', desc = m.desc || '';
  return {
    title: '', actions: shareBtn('movieShare', m.id), html: `
    <div class="bk-hero">${moviePoster(m, 'l')}
      <h1 class="bk-title">${esc(m.title)}</h1>${m.orig && m.orig !== m.title ? `<div class="muted">${esc(m.orig)}</div>` : ''}
      <div class="bk-facts">${[kindTxt(m.kind), m.year, ser && m.seasons ? `${m.seasons} ${plural(m.seasons, 'сезон', 'сезони', 'сезонів')}` : '', m.genre].filter(Boolean).map(x => `<span class="pill">${esc(x)}</span>`).join('')}</div>
      <div class="mv-cover-acts"><button class="chip card-bg bk-findcover" data-a="movieOwnPoster" data-id="${m.id}">${lic('image', 15)}Своя обкладинка</button>
        ${AI.has() ? `<button class="chip card-bg bk-findcover" data-a="moviePoster" data-id="${m.id}">${lic('refresh-cw', 15)}Знайти іншу</button>` : ''}</div></div>
    <div class="seg">${MOVIE_ST.map(([k, l]) => `<button data-a="movieStatus" data-id="${m.id}" data-v="${k}" class="${(m.status === 'done' ? 'done' : 'want') === k ? 'on' : ''}">${l}</button>`).join('')}</div>
    ${m.status === 'done' ? `<div class="card"><div class="row between"><b>Моя оцінка</b><span class="small muted">${m.finished ? 'переглянуто ' + esc(shortDate(m.finished)) : ''}</span></div>
      <div class="bk-stars">${[1, 2, 3, 4, 5].map(n => `<button data-a="movieRate" data-id="${m.id}" data-n="${n}" class="${(m.rating || 0) >= n ? 'on' : ''}" aria-label="${n}">★</button>`).join('')}</div></div>` : ''}
    ${(m.where || []).length ? `<div class="card mv-where"><b>Де дивитися</b><div class="mv-chips">${m.where.map(x => `<span class="pill">${lic('tv', 14)}${esc(x)}</span>`).join('')}</div></div>` : ''}
    ${m.short ? `<h2>Коротко <span class="vc-ai" title="ЛАД" style="animation:none"></span></h2><div class="card bk-desc">${esc(m.short)}</div>` : ''}
    ${desc ? `<h2>${m.short ? 'Опис' : 'Про що'}</h2><details class="card bk-desc fold-text"><summary><span class="bk-clamp">${esc(desc)}</span><span class="link small">Детальніше</span></summary><div>${esc(desc).replace(/\n/g, '<br>')}</div></details>` : ''}
    ${!m.short && AI.has() ? `<button class="btn ghost card-btn" data-a="movieAi" data-id="${m.id}">${lic('sparkles', 18)}Коротко про ${ser ? 'серіал' : 'фільм'}</button>` : ''}
    <div class="btns"><button class="btn danger" data-a="movieDel" data-id="${m.id}">Видалити</button></div>`
  };
};

/** інтернет першим, далі каталоги; той самий фільм двічі — лишаємо один (з постером, якщо є) */
function movieMerge(web, cat) {
  const key = m => m.kind + '|' + String(m.title || '').toLowerCase().replace(/[^a-zа-яіїєґ0-9]/gi, '').slice(0, 40);
  const out = [];
  [...web, ...cat].forEach(m => { const k = key(m), p = out.find(x => key(x) === k); if (!p) out.push(m); else if (!p.poster && m.poster) p.poster = m.poster; });
  out.offline = cat.offline && !out.length;
  return out;
}
function movieAddSheet(q = '') {
  const r = U.movieRes;
  openSheet(`<h2>Фільм чи серіал</h2>
    <div class="title-row"><input class="input grow" id="mvQ" maxlength="120" placeholder="Назва фільму чи серіалу" value="${esc(q)}" enterkeyhint="search"><button class="btn sm" style="width:auto;padding:0 18px" data-a="movieFind">Знайти</button></div>
    <div id="mvRes">${r && r.loading ? `<div class="sf-load"><div class="spinner"></div><span>Шукаю…</span></div>`
      : r && r.list ? (r.list.length ? `<div class="list">${r.list.map((m, i) => `<div class="item" data-a="moviePick" data-i="${i}">${moviePoster(m, 's')}
          <div class="grow" style="min-width:0"><div class="title ellipsis2">${esc(m.title)}</div><div class="meta">${esc([kindTxt(m.kind), m.year, m.genre, (m.where || []).join(', ')].filter(Boolean).join(' · '))}</div>${m.web ? `<div class="meta bk-web">${lic('globe', 13)}знайдено в інтернеті</div>` : ''}</div></div>`).join('')}</div>`
        : r.webLoading ? '' : `<div class="small muted" style="margin:6px">${r.list.offline ? 'Немає підключення до інтернету.' : r.webDone ? 'Нічого не знайшлось.' : 'У базах нічого не знайшлось.'}</div>`)
        + (r.webLoading ? `<div class="sf-load"><div class="spinner"></div><span>Шукаю в інтернеті…</span></div>`
          : !r.webDone && !r.list.offline && AI.has() ? `<button class="btn ghost card-btn" style="margin-top:10px" data-a="movieWeb">${lic('globe', 18)}Немає потрібного? Шукати в інтернеті</button>` : '')
        + (r.q ? `<div class="row" style="gap:8px;margin-top:10px"><button class="btn ghost card-btn grow" data-a="movieManual" data-k="movie">«${esc(r.q.slice(0, 24))}» — фільм</button><button class="btn ghost card-btn grow" data-a="movieManual" data-k="series">— серіал</button></div>` : '') : ''}</div>`,
    sb => { if (!r) setTimeout(() => $('#mvQ', sb)?.focus(), 300); });
}
document.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.id === 'mvQ') { e.preventDefault(); A.movieFind(); } });

async function movieAdd(src) {
  const m = { id: uid(), title: String(src.title || '').slice(0, 200), orig: String(src.orig || '').slice(0, 200), kind: src.kind === 'series' ? 'series' : 'movie',
    year: String(src.year || ''), poster: src.poster || '', desc: String(src.desc || '').slice(0, 4000), genre: String(src.genre || '').slice(0, 40),
    seasons: +src.seasons || 0, season: 1, episode: 0, status: 'want', where: whereList(src.where), added: Date.now() };
  S.movies.push(m); U.movieTab = 'want'; U.movieRes = null; save(); closeSheet();
  navigate('movie', { id: m.id }); toast('Додано в «Хочу подивитися»');
  try { await Movies.ai(m, true); save(); render(); } catch (e) { }
}

Object.assign(A, {
  movieNew: () => { U.movieRes = null; movieAddSheet(); },
  movieTab: d => { U.movieTab = d.v; render(); },
  movieFind: async () => {
    const q = ($('#mvQ') || {}).value?.trim(); if (!q) return invalid('mvQ', 'Напишіть назву');
    const res = U.movieRes = { q, loading: true }; movieAddSheet(q);
    // спершу інтернет (найкращі результати), паралельно — каталоги; знайдене в інтернеті стоїть першим
    const web = AI.has() && navigator.onLine !== false ? A.movieWeb(res) : null;
    const list = await Movies.search(q);
    if (U.movieRes !== res) return;
    res.loading = false; res.cat = list; res.list = movieMerge(res.webList || [], list); movieAddSheet(q);
    if (web) await web;
  },
  movieWeb: async r0 => {
    const res = r0 && r0.q ? r0 : U.movieRes; if (!res || !res.q || res.webLoading) return;
    res.webLoading = true; if (!res.loading) movieAddSheet(res.q);
    let found = [];
    try { found = await Movies.webFind(res.q, !!(r0 && r0.q)); } catch (e) { res.webErr = e.message; }
    if (U.movieRes !== res) return;
    res.webLoading = false; res.webDone = true; res.webList = found;
    if (!res.loading) res.list = movieMerge(found, res.cat || res.list || []);
    movieAddSheet(res.q);
  },
  moviePick: d => { const m = U.movieRes && U.movieRes.list && U.movieRes.list[+d.i]; if (m) movieAdd(m); },
  movieManual: d => { const q = U.movieRes && U.movieRes.q; if (q) movieAdd({ title: q, kind: d.k }); },
  movieStatus: d => {
    const m = S.movies.find(x => x.id === d.id); if (!m || m.status === d.v) return;
    m.status = d.v === 'done' ? 'done' : 'want';
    if (m.status === 'done') { m.finished = today(); if (typeof haptic === 'function') haptic('success'); toast('Переглянуто ✓ Поставте оцінку'); }
    U.movieTab = d.v; save(); render();
  },
  movieRate: d => { const m = S.movies.find(x => x.id === d.id); if (!m) return; m.rating = +d.n === m.rating ? 0 : +d.n; save(); render(); },
  movieAi: async d => {
    const m = S.movies.find(x => x.id === d.id); if (!m) return;
    toast('ЛАД читає про ' + (m.kind === 'series' ? 'серіал…' : 'фільм…'));
    try { m.aiDone = false; await Movies.ai(m); save(); render(); if (!m.short) toast('ЛАД не знає цього ' + (m.kind === 'series' ? 'серіалу' : 'фільму')); } catch (e) { toast(e.message); }
  },
  movieOwnPoster: async d => {
    const m = S.movies.find(x => x.id === d.id); if (!m) return;
    const id = await pickPhoto(1200); if (!id) return;
    if (m.posterPhoto) Photos.del(m.posterPhoto);
    m.posterPhoto = id; save(); render(); toast('Обкладинку змінено');
  },
  moviePoster: async d => {
    const m = S.movies.find(x => x.id === d.id); if (!m) return;
    toast('ЛАД шукає постер…');
    try { const img = await Movies.findPoster(m); if (img && img !== m.poster) { m.poster = img; m.posterBad = false; if (m.posterPhoto) { Photos.del(m.posterPhoto); m.posterPhoto = ''; } save(); render(); toast('Постер знайдено'); } else toast('ЛАД не знайшов іншого постера'); }
    catch (e) { toast(e.message); }
  },
  movieShare: d => {
    const m = S.movies.find(x => x.id === d.id); if (!m) return;
    const st = m.status === 'done' ? G('Подивився', 'Подивилась') : 'Хочу подивитися';
    const text = `${st}: «${m.title}»${m.year ? ' (' + m.year + ')' : ''}${m.rating ? '\n' + '★'.repeat(m.rating) : ''}${m.short ? '\n' + m.short : ''}`;
    if (!(Bridge && Bridge.shareImage)) { shareText(text); return; }
    toast('Готую постер…');
    if (m.posterPhoto) { Photos.get(m.posterPhoto).then(u => Bridge.shareImage(u || bookCoverImage({ title: m.title, authors: kindTxt(m.kind) }), text)).catch(() => shareText(text)); return; }
    try { Bridge.shareImage(/^https:\/\//.test(m.poster || '') && !m.posterBad ? m.poster : bookCoverImage({ title: m.title, authors: [kindTxt(m.kind), m.year].filter(Boolean).join(' · ') }), text); } catch (e) { shareText(text); }
  },
  movieDel: async d => {
    const m = S.movies.find(x => x.id === d.id); if (!m) return;
    if (!await ask({ title: `Видалити «${m.title}»?`, ok: 'Видалити', danger: true })) return;
    if (m.posterPhoto) Photos.del(m.posterPhoto);
    S.movies = S.movies.filter(x => x.id !== d.id); save(); back(); toast('Видалено');
  }
});
