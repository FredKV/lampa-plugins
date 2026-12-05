/* =====================================================================
   Книги: «Хочу прочитати» / «Читаю» / «Прочитано».
   Пошук — Google Books (запасний — Open Library): справжня обкладинка, сторінки, рік, опис.
   Немає обкладинки — малюємо свою. Gemini (якщо є ключ) коротко переказує українською.
   book: {id, title, authors, cover, pages, year, desc, short, genre, status, page, rating, added, started, finished}
   ===================================================================== */
const BOOK_ST = [['want', 'Хочу'], ['reading', 'Читаю'], ['done', 'Прочитано']];
U.bookTab = U.bookTab || 'want';
U.bookRes = null;

const stripHtml = s => String(s || '').replace(/<br\s*\/?>/gi, '\n').replace(/<\/?(p|div|li|h\d)[^>]*>/gi, '\n').replace(/<[^>]+>/g, '').replace(/&quot;/g, '"').replace(/&amp;/g, '&').replace(/&#39;/g, "'").replace(/[ \t]+/g, ' ').trim();
const httpsUrl = u => String(u || '').replace(/^http:\/\//, 'https://').replace('&edge=curl', '');

/* ---------- обкладинка зі сторінки книгарні / видавництва ----------
   ШІ дає адресу сторінки книги (і джерела свого пошуку); ЛАД відкриває сторінку і бере
   картинку, яку сайт сам показує для неї (og:image / twitter:image). */
function aiSourceUrls(r) {
  const out = [];
  try { ((r.data.candidates || [])[0].groundingMetadata.groundingChunks || []).forEach(c => c.web && c.web.uri && out.push(c.web.uri)); } catch (e) { }
  try { (r.data.content || []).forEach(b => { if (b.type === 'web_search_tool_result' && Array.isArray(b.content)) b.content.forEach(x => x.url && out.push(x.url)); }); } catch (e) { }
  return out;
}
const UA_HTML = { 'User-Agent': 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Mobile Safari/537.36', 'Accept': 'text/html' };
async function ogImage(url) {
  if (!/^https:\/\//.test(url || '')) return '';
  const r = await Promise.race([http('GET', url, null, UA_HTML), new Promise(res => setTimeout(() => res({ status: 0, text: '' }), 8000))]);
  if (r.status !== 200 || !r.text) return '';
  const t = r.text.slice(0, 400000);
  const m = t.match(/<meta[^>]+(?:property|name)=["'](?:og:image(?::secure_url)?|twitter:image)["'][^>]*content=["']([^"']+)["']/i)
    || t.match(/<meta[^>]+content=["']([^"']+)["'][^>]*(?:property|name)=["'](?:og:image(?::secure_url)?|twitter:image)["']/i);
  if (!m) return '';
  let u = m[1].replace(/&amp;/g, '&').trim();
  try { u = new URL(u, url).href; } catch (e) { return ''; }
  u = u.replace(/^http:\/\//, 'https://');
  return /logo|favicon|placeholder|no[-_]?image/i.test(u) ? '' : u;
}
/** перша сторінка зі справжньою картинкою */
/** чи справді відкривається картинка (і це не крихітна іконка) */
function imgOk(url, ms = 7000, portrait = false) {
  return new Promise(res => {
    if (!/^https:\/\//.test(url || '')) return res(false);
    const i = new Image(), t = setTimeout(() => { i.src = ''; res(false); }, ms);
    i.onload = () => { clearTimeout(t); res(i.naturalWidth >= 80 && i.naturalHeight >= 80 && (!portrait || i.naturalHeight >= i.naturalWidth * 1.2)); };
    i.onerror = () => { clearTimeout(t); res(false); };
    i.src = url;
  });
}
/** усі сторінки відкриваються одночасно; перемагає перша (за порядком) картинка, що завантажилась */
/** обкладинка з Open Library за ISBN (там є багато українських видань, яких бракує в Google) */
const olIsbnCover = isbn => `https://covers.openlibrary.org/b/isbn/${isbn}-L.jpg?default=false`;
const isbnOf = v => { const ids = v.industryIdentifiers || []; return String((ids.find(x => x.type === 'ISBN_13') || ids.find(x => x.type === 'ISBN_10') || {}).identifier || '').replace(/[^0-9X]/gi, ''); };
async function coverFromPages(urls, direct = '', portrait = false) {
  const pages = [...new Set(urls.filter(Boolean))].slice(0, 6);
  const imgs = await Promise.all(pages.map(u => ogImage(u).catch(() => '')));
  const cands = [...new Set([direct && portrait ? direct : '', ...imgs, portrait ? '' : direct].filter(Boolean))];
  const ok = await Promise.all(cands.map(u => imgOk(u, 7000, portrait)));
  return cands.find((u, k) => ok[k]) || '';
}

/** Google Books. Без ключа всі застосунки світу ділять один денний ліміт Google — коли він вичерпаний (429),
 *  повторюємо з ключем проєкту ЛАД (у ньому має бути увімкнений Books API); на сьогодні запамʼятовуємо, щоб не чекати двічі. */
async function gBooks(q) {
  const base = 'https://www.googleapis.com/books/v1/volumes?q=' + encodeURIComponent(q) + '&maxResults=12&printType=books';
  const day = today(); let flag = ''; try { flag = localStorage.getItem('lad.gbq') || ''; } catch (e) { }
  const key = typeof FB !== 'undefined' && FB.key ? FB.key : '';
  if (flag !== day || !key) {
    const r = await http('GET', base);
    if (!(r.status === 429 || r.status === 403) || !key) return r;
    try { localStorage.setItem('lad.gbq', day); } catch (e) { }
  }
  const k = await http('GET', base + '&key=' + key);
  if (k.status === 200) return k;
  if (flag === day) { const r = await http('GET', base); if (r.status === 200) { try { localStorage.removeItem('lad.gbq'); } catch (e) { } return r; } }
  return { status: 429, text: '' };
}
/** російськомовні видання не показуємо: мова з каталогу або літери ы/э/ъ/ё у назві чи описі */
const RU_WORDS = /(^|[^а-яіїєґ])(что|чтобы|это|этот|эта|как|или|его|её|был|была|были|тебя|меня|себя|когда|только|после|если|будет|очень|просит|велела|кланяться|сказки|рассказ)(?=[^а-яіїєґ]|$)/i;
const isRuBook = (lang, text) => lang === 'ru' || (!lang || lang === 'und') && !/[іїєґ]/i.test(text || '') && (/[ыэъё]/i.test(text || '') || RU_WORDS.test(text || ''));
const isUkBook = b => b.lang === 'uk' || /[іїєґ]/i.test(b.title + ' ' + (b.desc || '')) ? 1 : 0;
/** Видавництво Старого Лева: сторінка пошуку містить __NEXT_DATA__ з книгами (назва, автори, картинка) */
async function starylevBooks(q) {
  const r = await http('GET', 'https://starylev.com.ua/search?q=' + encodeURIComponent(q), null, typeof UA_HTML !== 'undefined' ? UA_HTML : null);
  if (r.status !== 200 || !r.text) return [];
  const m = r.text.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/); if (!m) return [];
  const data = (((JSON.parse(m[1]).props || {}).pageProps || {}).data) || [];
  return data.filter(x => x && x.name && /book/.test(x.type || '') && x.active !== false).slice(0, 6).map(x => ({
    lang: 'uk', title: x.name, authors: (x.authors || []).map(a => a.name).filter(Boolean).join(', '), year: '', pages: 0, desc: '',
    publisher: x.edition_name || 'Видавництво Старого Лева', url: x.slug ? 'https://starylev.com.ua/' + x.slug : '',
    cover: x.image && x.image.url ? 'https://img.imageboss.me/sl/width/400/format:webp/' + x.image.url : '', genre: ((x.sub_categories || [])[0] || {}).name || ''
  }));
}
/** книги з української Вікіпедії: статті, що схожі на книгу (роман, повість, збірка…), з картинкою статті */
async function wikiBooks(q) {
  const u = 'https://uk.wikipedia.org/w/api.php?action=query&format=json&origin=*&generator=search&gsrlimit=6&gsrsearch=' + encodeURIComponent(q) +
    '&prop=pageimages|extracts&exintro=1&explaintext=1&exsentences=3&piprop=original';
  const r = await http('GET', u); if (r.status !== 200) return [];
  const pages = Object.values((JSON.parse(r.text).query || {}).pages || {}).sort((a, b) => (a.index || 0) - (b.index || 0));
  return pages.filter(p => /(роман|повість|книга|книжка|збірка|новела|бестселер|трилогі|видавництв)/i.test(p.extract || '')).map(p => {
    const ex = String(p.extract || ''), au = ex.match(/(?:автор(?:ки|а)?|письменни\S*|роман)\s+([А-ЯІЇЄҐ][а-яіїєґʼ'’-]+(?:\s+[А-ЯІЇЄҐ][а-яіїєґʼ'’-]+)?)/);
    return { lang: 'uk', title: String(p.title || '').replace(/\s*\((?:роман|книга|повість)\)$/i, ''), authors: au ? au[1] : '', year: (ex.match(/(?:19|20)\d{2}/) || [''])[0],
      pages: 0, desc: ex.slice(0, 600), cover: p.original && /^https:/.test(p.original.source) ? p.original.source : '', genre: '' };
  });
}
const Books = {
  list: st => (S.books || []).filter(b => b.status === st).sort((a, b) => (b.added || 0) - (a.added || 0)),
  /** Google Books first, Open Library when it finds little; returns [{title, authors, year, pages, desc, cover}] */
  async search(q) {
    const out = []; let offline = false, busy = false;
    const norm = s => String(s || '').toLowerCase().replace(/[^a-zа-яіїєґ0-9]/gi, '');
    // слова запиту (без службових) і їхні «корені» — щоб «кохання» збігалося з «кохання», а не з «кохаєш»
    const STOP = /^(від|та|і|й|у|в|на|з|із|зі|до|про|для|по|за|не|що|як|the|and|of|a|an)$/i;
    const words = [...new Set(q.toLowerCase().replace(/[«»"'’ʼ`.,!?:;()–—-]/g, ' ').split(/\s+/).filter(w => w.length >= 3 && !STOP.test(w)))];
    const qw = words.map(w => w.slice(0, Math.max(3, Math.min(5, w.length - 1))));
    // «скелет» слова латиницею: «Бакман» і «Backman» → bkmn — автор збігається, хоч би якою мовою записаний
    const TR = { а: 'a', б: 'b', в: 'v', г: 'h', ґ: 'g', д: 'd', е: 'e', є: 'e', ж: 'zh', з: 'z', и: 'y', і: 'i', ї: 'i', й: 'i', к: 'k', л: 'l', м: 'm', н: 'n', о: 'o', п: 'p', р: 'r', с: 's', т: 't', у: 'u', ф: 'f', х: 'kh', ц: 'ts', ч: 'ch', ш: 'sh', щ: 'shch', ь: '', ю: 'u', я: 'a', ы: 'y', э: 'e', ё: 'e', ъ: '' };
    const skel = s => String(s).toLowerCase().replace(/[а-яіїєґыэёъ]/g, c => TR[c] ?? '').replace(/ck/g, 'k').replace(/[cq]/g, 'k').replace(/x/g, 'ks').replace(/[^a-z ]/g, '').replace(/[aeiouyhjw]/g, '').replace(/(.)\1+/g, '$1');
    const qs = words.map(skel).map((k, i) => k.length >= 3 ? k.slice(0, Math.max(3, Math.min(5, k.length - 1))) : '');
    const rel = b => { const t = (b.title + ' ' + b.authors).toLowerCase(), ts = skel(t); return qw.filter((w, i) => t.includes(w) || qs[i] && ts.includes(qs[i])).length; };
    const need = Math.max(1, Math.ceil(qw.length * 0.6));
    const good = () => out.filter(b => rel(b) >= need).length;
    const google = async qq => {
      const g = await gBooks(qq);
      if (g.status === 0) offline = true;
      if (g.status === 429 || g.status === 403) busy = true;
      try {
        (JSON.parse(g.text).items || []).forEach(it => {
          const v = it.volumeInfo || {}; if (!v.title || isRuBook(v.language, v.title + ' ' + (v.description || ''))) return;
          out.push({ lang: v.language || '', title: v.title + (v.subtitle ? '. ' + v.subtitle : ''), authors: (v.authors || []).join(', '), year: String(v.publishedDate || '').slice(0, 4),
            pages: +v.pageCount || 0, desc: stripHtml(v.description), cover: httpsUrl(v.imageLinks && (v.imageLinks.thumbnail || v.imageLinks.smallThumbnail)), genre: (v.categories || [])[0] || '', isbn: isbnOf(v) });
        });
      } catch (e) { }
    };
    // Open Library: і окремі книги, і обкладинки (за ISBN чи назвою) для того, що знайшов Google без картинки
    let olDocs = [];
    const openLib = async () => {
      const o = await http('GET', 'https://openlibrary.org/search.json?limit=15&fields=title,author_name,cover_i,number_of_pages_median,first_publish_year,isbn&q=' + encodeURIComponent(q));
      if (o.status !== 0) offline = false;
      try { olDocs = (JSON.parse(o.text).docs || []).filter(d => d.title); } catch (e) { }
    };
    const longest = [...words].sort((a, b) => b.length - a.length)[0];
    // усі джерела одночасно: Google Книги, Open Library, Старий Лев, українська Вікіпедія
    const [, , sl, wk] = await Promise.all([
      google(q), openLib(),
      starylevBooks(q).then(l => l.length || !longest ? l : starylevBooks(longest)).catch(() => []),
      wikiBooks(q).catch(() => [])]);
    out.push(...sl, ...wk);
    // точний пошук Google за назвою (intitle:) — коли звичайний дав мало справді схожих
    if (good() < 2 && !offline && words.length) await google(words.map(w => 'intitle:' + w).join(' '));
    // назва з помилкою («Що не так з елайзою» замість «Щось не так з Елайзою») — пробуємо найхарактерніші слова окремо
    if (good() < 1 && !offline) {
      const byLen = [...words].sort((a, b) => b.length - a.length);
      const variants = [byLen.slice(0, 2).join(' '), byLen[0]].filter((v, i, a) => v && v !== q.toLowerCase() && a.indexOf(v) === i);
      for (const v of variants) { if (good() >= 1) break; await google(v); }
    }
    olDocs.forEach(d => !isRuBook('', d.title) && out.push({ title: d.title, authors: (d.author_name || []).slice(0, 2).join(', '), year: d.first_publish_year ? String(d.first_publish_year) : '',
      pages: +d.number_of_pages_median || 0, desc: '', cover: d.cover_i ? `https://covers.openlibrary.org/b/id/${d.cover_i}-L.jpg` : '', genre: '', isbns: d.isbn || [] }));
    // the same book often comes several times: keep the fullest copy
    const seen = new Map();
    out.forEach(b => {
      const k = norm(b.title).slice(0, 40) + '|' + b.authors.toLowerCase().slice(0, 20);
      const prev = seen.get(k), score = x => (x.cover ? 4 : 0) + (x.desc ? 2 : 0) + (x.pages ? 1 : 0);
      if (!prev || score(b) > score(prev)) seen.set(k, b);
    });
    let all = [...seen.values()];
    // показуємо лише справді схожі на запит (якщо такі є) — без «Залишся, якщо кохаєш» на запит «Ліки від кохання»
    if (all.some(b => rel(b) >= need)) all = all.filter(b => rel(b) >= need);
    // далі — українські видання, з обкладинкою
    const res = all.sort((a, b) => rel(b) - rel(a) || isUkBook(b) - isUkBook(a) || (b.cover ? 1 : 0) - (a.cover ? 1 : 0)).slice(0, 10);
    // обкладинка з усіх джерел: те саме видання в Open Library (той самий ISBN або назва), інше видання цієї ж книги, ISBN-обкладинка
    const surname = a => (String(a || '').split(/[,;]/)[0].trim().split(/\s+/).pop() || '').toLowerCase();
    const latin = s => s.replace(/[^a-z]/gi, '').toLowerCase();
    res.forEach(b => {
      if (b.cover) return;
      const d = olDocs.find(d => d.cover_i && (b.isbn && (d.isbn || []).includes(b.isbn) || norm(b.title).includes(norm(d.title)) && norm(d.title).length >= 6));
      if (d) { b.cover = `https://covers.openlibrary.org/b/id/${d.cover_i}-L.jpg`; return; }
      const sib = all.find(x => x !== b && x.cover && norm(x.title).slice(0, 20) === norm(b.title).slice(0, 20) && (surname(x.authors) === surname(b.authors) || latin(surname(x.authors)) === latin(surname(b.authors))));
      if (sib) b.cover = sib.cover;
    });
    await Promise.all(res.filter(b => !b.cover && b.isbn).slice(0, 8).map(async b => { const u = olIsbnCover(b.isbn); if (await imgOk(u, 6000)) b.cover = u; }));
    res.forEach(b => delete b.isbns);
    res.offline = offline && !res.length; res.busy = busy;
    return res;
  },
  /** книга, якої немає в каталогах: ШІ шукає в інтернеті (спершу Gemini з пошуком Google, потім Claude) */
  async webFind(q, free = false) {
    if (!AI.has()) return [];
    const okBooks = t => { try { const j = extractJson(t); return Array.isArray(j.books) && j.books.some(b => b && b.title); } catch (e) { return false; } };
    const res = await gemini({
      contents: [{ role: 'user', parts: [{ text: `Знайди в інтернеті книгу за запитом «${q}». Шукай і українські видання: сайти видавництв (Старий Лев, Віват, КСД, Наш Формат, А-ба-ба-га-ла-ма-га, Фабула), Yakaboo, Книгарня Є. ` +
        'Поверни ЛИШЕ JSON {"books":[{"title":"назва","authors":"автор(и)","year":"рік","pages":число сторінок або 0,"publisher":"видавництво","desc":"2–4 речення українською, про що книга","url":"адреса сторінки цієї книги на сайті видавництва чи книгарні","cover":"пряма https-адреса картинки обкладинки або порожньо"}]} — до 3 найкращих збігів. ' +
        'Якщо нічого не знайшов — {"books":[]}. Не вигадуй: лише те, що реально знайшов.' }] }],
      generationConfig: { temperature: 0.2 }
    }, { web: true, timeout: 25000, maxModels: 2, accept: okBooks, free });
    const j = extractJson(res.text), src = aiSourceUrls(res);
    const list = (Array.isArray(j.books) ? j.books : []).filter(b => b && b.title).slice(0, 3).map(b => ({
      title: String(b.title).slice(0, 200), authors: String(b.authors || '').slice(0, 120), year: String(b.year || '').slice(0, 4), pages: Math.max(0, Math.min(5000, +b.pages || 0)),
      desc: String(b.desc || '').slice(0, 2000), genre: '', web: true, publisher: String(b.publisher || '').slice(0, 60),
      url: /^https:\/\/\S+$/.test(String(b.url || '')) ? String(b.url) : '',
      cover: /^https:\/\/\S+$/.test(String(b.cover || '')) ? String(b.cover) : '' }));
    // ШІ рідко знає пряму адресу картинки — беремо обкладинку зі сторінки книги
    await Promise.all(list.map(async (b, i) => { b.cover = await coverFromPages([b.url, ...(i === 0 ? src : [])], b.cover); }));
    return list;
  },
  /** обкладинка для вже доданої книги без картинки */
  async findCover(b, free = false) {
    if (b.isbn && await imgOk(olIsbnCover(b.isbn), 6000)) return olIsbnCover(b.isbn);
    if (!AI.has()) return '';
    const okUrl = t => { try { return /^https:/.test(extractJson(t).url || ''); } catch (e) { return false; } };
    const res = await gemini({ contents: [{ role: 'user', parts: [{ text: `Знайди в інтернеті сторінку книги «${b.title}»${b.authors ? ' — ' + b.authors : ''}${b.year ? ' (' + b.year + ')' : ''} на сайті видавництва або книгарні (Yakaboo, Книгарня Є, сайт видавництва), де є фото обкладинки. ` +
      'Поверни ЛИШЕ JSON {"url":"адреса сторінки книги"}. Якщо не знайшов — {"url":""}.' }] }] }, { web: true, timeout: 25000, maxModels: 2, accept: okUrl, free });
    let u = ''; try { u = extractJson(res.text).url || ''; } catch (e) { }
    // будь-які адреси сторінок із відповіді теж підходять (крім прямих картинок)
    const inText = (String(res.text).match(/https:\/\/[^\s"'<>)\]]+/g) || []).filter(x => !/\.(jpe?g|png|webp|gif)(\?|$)/i.test(x));
    return coverFromPages([u, ...inText, ...aiSourceUrls(res)]);
  },
  /** short Ukrainian retelling and genre — only from Gemini, marked ✨ in the UI */
  async ai(b, free = false) {
    if (!AI.has() || b.aiDone) return;
    const { text } = await gemini({
      contents: [{ role: 'user', parts: [{ text: `Книга «${b.title}»${b.authors ? ' — ' + b.authors : ''}${b.year ? ' (' + b.year + ')' : ''}. ` +
        (b.desc ? `Опис з каталогу: «${b.desc.slice(0, 1500)}». ` : '') +
        'Напиши українською 2–3 речення, про що ця книга, без спойлерів, і жанр 1–2 словами. Якщо не знаєш цієї книги і опису немає — поверни порожні рядки, нічого не вигадуй. ' +
        'Відповідай ЛИШЕ JSON: {"short":"...","genre":"..."}' }] }],
      generationConfig: { temperature: 0.3, responseMimeType: 'application/json', maxOutputTokens: 400 }
    }, { fast: true, timeout: 20000, web: true, free, accept: t => { try { return !!String(extractJson(t).short || '').trim(); } catch (e) { return false; } } });
    const j = extractJson(text);
    b.short = String(j.short || '').slice(0, 600); if (j.genre && !b.genre) b.genre = String(j.genre).slice(0, 40); b.aiDone = true;
  }
};

/** cover: the real one, or a drawn one (title + author on a colour from the title) */
function bookCover(b, size) {
  const hue = Math.abs(seedOfStr(b.title + b.authors)) % 360;
  const gen = `<b>${esc(b.title)}</b><span>${esc(b.authors || '')}</span>`;
  const g = `<div class="bk-cover gen ${size}" style="--h:${hue}">${gen}</div>`;
  // a broken link falls back to the drawn cover
  return b.cover && !b.coverBad ? `<span class="bk-cwrap ${size}" data-gen="${esc(g)}" data-id="${esc(b.id || '')}"><img class="bk-cover ${size}" src="${esc(b.cover)}" alt="" loading="lazy" onerror="window.__coverBad(this.parentNode)"></span>` : g;
}
/** намальована обкладинка (якщо справжньої немає) → JPEG для «Поділитися» */
function bookCoverImage(b) {
  const W = 600, H = 900, c = document.createElement('canvas'); c.width = W; c.height = H;
  const x = c.getContext('2d'), hue = Math.abs(seedOfStr(b.title + b.authors)) % 360;
  const g = x.createLinearGradient(0, 0, W, H); g.addColorStop(0, `hsl(${hue},45%,42%)`); g.addColorStop(1, `hsl(${(hue + 30) % 360},50%,22%)`);
  x.fillStyle = g; x.fillRect(0, 0, W, H);
  x.fillStyle = 'rgba(255,255,255,.18)'; x.fillRect(36, 0, 6, H);
  const wrap = (txt, font, y, lh, max) => {
    x.font = font; const words = String(txt || '').split(/\s+/); let line = '', n = 0;
    for (const w of words) { const t = line ? line + ' ' + w : w; if (x.measureText(t).width > W - 150 && line) { x.fillText(line, 80, y + n * lh); line = w; if (++n >= max) return y + n * lh; } else line = t; }
    if (line) { x.fillText(line, 80, y + n * lh); n++; } return y + n * lh;
  };
  x.fillStyle = '#fff'; x.textBaseline = 'top';
  wrap(b.title, '700 60px sans-serif', 110, 72, 6);
  x.globalAlpha = .8; wrap(b.authors, '400 34px sans-serif', H - 180, 44, 2); x.globalAlpha = 1;
  return c.toDataURL('image/jpeg', .9);
}
window.__coverBad = w => {
  if (!w) return; const id = w.dataset.id; w.innerHTML = w.dataset.gen;
  const b = (S.books || []).find(x => x.id === id);
  if (b && !b.coverBad) { b.coverBad = true; save(); if ((U.stack[U.stack.length - 1] || {}).page === 'book') render(); }
};
const seedOfStr = s => [...String(s)].reduce((a, c) => a * 31 + c.charCodeAt(0) | 0, 7);
const pagesTxt = n => `${n} ${plural(n, 'сторінка', 'сторінки', 'сторінок')}`;

PAGES.books = () => {
  const cnt = Object.fromEntries(BOOK_ST.map(([k]) => [k, Books.list(k).length]));
  const q = (U.bookQ || '').trim().toLowerCase();
  const list = Books.list(U.bookTab).filter(b => !q || (b.title + ' ' + (b.authors || '')).toLowerCase().includes(q));
  const order = BOOK_ST;
  return {
    title: 'Книги', html: `
    <div class="card bk-shelf"><div class="row" style="gap:16px"><span class="ic-sq xl t-book">${lic('library-big', 28)}</span>
      <div style="min-width:0"><div class="bk-sh-t">Твоя книжкова полиця</div><div class="small muted">Зберігай те, що хочеться прочитати</div></div></div>
      <div class="bk-counts">${order.map(([k, l]) => `<div><b>${cnt[k]}</b><span>${l}</span></div>`).join('')}</div></div>
    <label class="field search-f">${lic('search', 20)}<input class="input card-bg" id="bookSearch" placeholder="Знайти книгу або автора" value="${esc(U.bookQ || '')}"></label>
    <div class="seg">${order.map(([k, l]) => `<button data-a="bookTab" data-v="${k}" class="${U.bookTab === k ? 'on' : ''}">${l}</button>`).join('')}</div>
    ${list.length ? list.map(b => `<div class="card bk-row" data-a="go" data-page="book" data-id="${b.id}">${bookCover(b, 'm')}
        <div class="grow" style="min-width:0"><b class="ellipsis2">${esc(b.title)}</b><div class="small muted ellipsis">${esc(b.authors || '')}</div>
        <div class="bk-tags">${[b.year, b.pages ? b.pages + ' стор.' : ''].filter(Boolean).map(x => `<span>${esc(x)}</span>`).join('')}</div>
        ${b.status === 'done' && b.rating ? `<div class="bk-rate" aria-label="Оцінка ${b.rating} з 5">${[1, 2, 3, 4, 5].map(n => `<i class="${n <= b.rating ? 'on' : ''}">${lic('star', 18)}</i>`).join('')}</div>` : ''}
        ${b.status === 'reading' && b.pages ? progressBar(Math.min(100, (b.page || 0) / b.pages * 100), '#6c927c')
          : b.status === 'want' ? `<button class="bk-start" data-a="bookStatus" data-id="${b.id}" data-v="reading">${lic('book-marked', 16)}Почати читати</button>` : ''}</div></div>`).join('')
      : q ? emptyCard('search', 'Спробуй змінити запит.', null, 'Нічого не знайдено')
      : emptyCard(U.bookTab === 'done' ? 'star' : 'book-open', U.bookTab === 'want' ? 'Напишіть, яку книгу хочете прочитати, — знайду обкладинку й опис.' : 'Додай книгу до бібліотеки — вона зʼявиться тут.', { label: 'Додати книгу', attrs: 'data-a="bookNew"' }, U.bookTab === 'want' ? 'Список порожній' : U.bookTab === 'reading' ? 'Зараз нічого не читаєш' : 'Прочитаних книг ще немає')}`
  };
};
FABS.books = () => bookAddSheet();

PAGES.book = p => {
  const b = (S.books || []).find(x => x.id === p.id); if (!b) return null;
  const read = b.status === 'reading', done = b.status === 'done';
  const desc = b.desc || '';
  return {
    title: '', actions: shareBtn('bookShare', b.id), html: `
    <div class="bk-hero">${bookCover(b, 'l')}
      <h1 class="bk-title">${esc(b.title)}</h1>${b.authors ? `<div class="muted">${esc(b.authors)}</div>` : ''}
      <div class="bk-facts">${[b.pages ? pagesTxt(b.pages) : '', b.year, b.genre].filter(Boolean).map(x => `<span class="pill">${esc(x)}</span>`).join('')}</div>
      ${(!b.cover || b.coverBad) && (AI.has() || b.isbn) ? `<button class="chip card-bg bk-findcover" data-a="bookCover" data-id="${b.id}">${lic('image', 16)}Знайти обкладинку</button>` : ''}</div>
    <div class="seg">${BOOK_ST.map(([k, l]) => `<button data-a="bookStatus" data-id="${b.id}" data-v="${k}" class="${b.status === k ? 'on' : ''}">${l}</button>`).join('')}</div>
    ${read ? `<div class="card"><div class="row between"><b>Прогрес</b><button class="link small" data-a="bookPage" data-id="${b.id}">Сторінка ${b.page || 0}${b.pages ? ' з ' + b.pages : ''} ›</button></div>
      ${b.pages ? `<div style="margin-top:10px">${progressBar(Math.min(100, (b.page || 0) / b.pages * 100), 'var(--green)')}</div>` : ''}
      <div class="row" style="gap:8px;margin-top:12px">${[10, 25, 50].map(n => `<button class="chip grow" data-a="bookAddPages" data-id="${b.id}" data-n="${n}">+${n}</button>`).join('')}</div></div>` : ''}
    ${done ? `<div class="card"><div class="row between"><b>Моя оцінка</b><span class="small muted">${b.finished ? 'прочитано ' + esc(shortDate(b.finished)) : ''}</span></div>
      <div class="bk-stars">${[1, 2, 3, 4, 5].map(n => `<button data-a="bookRate" data-id="${b.id}" data-n="${n}" class="${(b.rating || 0) >= n ? 'on' : ''}" aria-label="${n}">★</button>`).join('')}</div></div>` : ''}
    ${b.short ? `<h2>Коротко <span class="vc-ai" title="ЛАД" style="animation:none"></span></h2><div class="card bk-desc">${esc(b.short)}</div>` : ''}
    ${desc ? `<h2>${b.short ? 'Опис видавця' : 'Опис'}</h2><details class="card bk-desc fold-text"><summary><span class="bk-clamp">${esc(desc)}</span><span class="link small">Детальніше</span></summary><div>${esc(desc).replace(/\n/g, '<br>')}</div></details>` : ''}
    ${!b.short && AI.has() ? `<button class="btn ghost card-btn" data-a="bookAi" data-id="${b.id}">✨ Коротко про книгу</button>` : ''}
    ${!desc && !b.short && !AI.has() ? `<div class="small muted" style="margin:8px 6px">Опису в каталозі немає. Додайте ключ у розділі «ШІ для ЛАД» — і він коротко розповість про книгу.</div>` : ''}
    <div class="btns"><button class="btn danger" data-a="bookDel" data-id="${b.id}">Видалити</button></div>`
  };
};

/** інтернет першим, далі каталоги; та сама книга двічі — лишаємо одну (з обкладинкою, якщо є) */
function bookMerge(web, cat) {
  const key = b => String(b.title || '').toLowerCase().replace(/[^a-zа-яіїєґ0-9]/gi, '').slice(0, 30);
  const out = [];
  [...web, ...cat].forEach(b => { const k = key(b), p = out.find(x => key(x) === k); if (!p) out.push(b); else if (!p.cover && b.cover) p.cover = b.cover; });
  out.offline = cat.offline && !out.length; out.busy = cat.busy;
  return out;
}
function bookAddSheet(q = '') {
  const r = U.bookRes;
  openSheet(`<h2>Нова книга</h2>
    <div class="title-row"><input class="input grow" id="bkQ" maxlength="120" placeholder="Назва або автор" value="${esc(q)}" enterkeyhint="search"><button class="btn sm" style="width:auto;padding:0 18px" data-a="bookFind">Знайти</button></div>
    <div id="bkRes">${r && r.loading ? `<div class="sf-load"><div class="spinner"></div><span>Шукаю книгу…</span></div>`
      : r && r.list ? (r.list.length ? `<div class="list">${r.list.map((b, i) => `<div class="item" data-a="bookPick" data-i="${i}">${bookCover(b, 's')}
          <div class="grow" style="min-width:0"><div class="title ellipsis2">${esc(b.title)}</div><div class="meta">${esc([b.authors, b.year, b.pages ? pagesTxt(b.pages) : ''].filter(Boolean).join(' · '))}</div>${b.web ? `<div class="meta bk-web">${lic('globe', 13)}знайдено в інтернеті${b.publisher ? ' · ' + esc(b.publisher) : ''}</div>` : ''}</div></div>`).join('')}</div>`
        : r.webLoading ? '' : `<div class="small muted" style="margin:6px">${r.list.offline ? 'Немає підключення до інтернету.' : r.webDone ? 'Ні в каталогах, ні в інтернеті нічого не знайшлось.' : 'У каталогах нічого не знайшлось.'}${r.list.busy ? ' Каталог Google зараз перевантажений — спробуйте трохи згодом або додайте книгу без пошуку.' : ''}</div>`)
        + (r.webLoading ? `<div class="sf-load"><div class="spinner"></div><span>Шукаю в інтернеті…</span></div>`
          : !r.webDone && !r.list.offline && AI.has() ? `<button class="btn ghost card-btn" style="margin-top:10px" data-a="bookWeb">${lic('globe', 18)}Немає потрібної? Шукати в інтернеті</button>` : '')
        + (r.q ? `<button class="btn ghost card-btn" style="margin-top:10px" data-a="bookManual">Додати «${esc(r.q.slice(0, 40))}» без пошуку</button>` : '') : ''}</div>`,
    sb => { if (!r) setTimeout(() => $('#bkQ', sb)?.focus(), 300); });
}
document.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.id === 'bkQ') { e.preventDefault(); A.bookFind(); } });

async function bookAdd(src) {
  const b = { id: uid(), title: String(src.title || '').slice(0, 200), authors: String(src.authors || '').slice(0, 120), cover: src.cover || '', pages: +src.pages || 0,
    year: String(src.year || ''), desc: String(src.desc || '').slice(0, 4000), genre: String(src.genre || '').slice(0, 40), isbn: String(src.isbn || '').slice(0, 13), status: 'want', page: 0, added: Date.now() };
  S.books.push(b); U.bookTab = 'want'; U.bookRes = null; save(); closeSheet();
  navigate('book', { id: b.id }); toast('📚 Додано в «Хочу прочитати»');
  try { await Books.ai(b, true); save(); render(); } catch (e) { }
}

Object.assign(A, {
  bookNew: () => { U.bookRes = null; bookAddSheet(); },
  bookTab: d => { U.bookTab = d.v; render(); },
  bookFind: async () => {
    const q = ($('#bkQ') || {}).value?.trim(); if (!q) return invalid('bkQ', 'Напишіть назву книги');
    const res = U.bookRes = { q, loading: true }; bookAddSheet(q);
    // спершу інтернет (найкращі результати), паралельно — каталоги; знайдене в інтернеті стоїть першим
    const web = AI.has() && navigator.onLine !== false ? A.bookWeb(res) : null;
    const list = await Books.search(q);
    if (U.bookRes !== res) return;
    res.loading = false; res.cat = list; res.list = bookMerge(res.webList || [], list); bookAddSheet(q);
    if (web) await web;
    // перша книга так і лишилась без обкладинки — ЛАД шукає її сторінку в інтернеті
    const top = U.bookRes === res && (res.list || [])[0];
    if (top && !top.cover && AI.has()) {
      try { const img = await Books.findCover(top, true); if (img && U.bookRes === res) { top.cover = img; bookAddSheet(q); } } catch (e) { }
    }
  },
  bookCover: async d => {
    const b = S.books.find(x => x.id === d.id); if (!b) return;
    toast('ЛАД шукає обкладинку…');
    try { const img = await Books.findCover(b); if (img) { b.cover = img; b.coverBad = false; save(); render(); toast('Обкладинку знайдено'); } else toast('ЛАД не знайшов обкладинку'); }
    catch (e) { toast(e.message); }
  },
  bookWeb: async r0 => {
    const res = r0 && r0.q ? r0 : U.bookRes; if (!res || !res.q || res.webLoading) return;
    res.webLoading = true; if (!res.loading) bookAddSheet(res.q);
    let found = [];
    try { found = await Books.webFind(res.q, !!(r0 && r0.q)); } catch (e) { res.webErr = e.message; } // авто — лише Gemini; кнопка — і Claude
    if (U.bookRes !== res) return;
    res.webLoading = false; res.webDone = true; res.webList = found;
    if (!res.loading) res.list = bookMerge(found, res.cat || res.list || []);
    bookAddSheet(res.q);
  },
  bookPick: d => { const b = U.bookRes && U.bookRes.list && U.bookRes.list[+d.i]; if (b) bookAdd(b); },
  bookManual: () => { const q = U.bookRes && U.bookRes.q; if (q) bookAdd({ title: q }); },
  bookStatus: d => {
    const b = S.books.find(x => x.id === d.id); if (!b || b.status === d.v) return;
    b.status = d.v;
    if (d.v === 'reading' && !b.started) b.started = today();
    if (d.v === 'done') { b.finished = today(); if (b.pages) b.page = b.pages; if (typeof haptic === 'function') haptic('success'); toast('Прочитано ✓ Поставте оцінку'); }
    U.bookTab = d.v; save(); render();
  },
  bookAddPages: d => {
    const b = S.books.find(x => x.id === d.id); if (!b) return;
    b.page = (b.page || 0) + +d.n; if (b.pages && b.page >= b.pages) { b.page = b.pages; save(); render(); toast('Останні сторінки! Позначити як прочитану?'); return; }
    save(); render();
  },
  bookPage: async d => {
    const b = S.books.find(x => x.id === d.id); if (!b) return;
    const v = await askNumber({ title: 'На якій ви сторінці?', label: 'Сторінка', value: b.page || '', hint: b.pages ? `Усього ${pagesTxt(b.pages)}` : '', ok: 'Зберегти', allowZero: true });
    if (v === null || v === undefined || isNaN(v)) return;
    b.page = Math.max(0, Math.round(b.pages ? Math.min(v, b.pages) : v)); save(); render();
  },
  bookRate: d => { const b = S.books.find(x => x.id === d.id); if (!b) return; b.rating = +d.n === b.rating ? 0 : +d.n; save(); render(); },
  bookAi: async d => {
    const b = S.books.find(x => x.id === d.id); if (!b) return;
    toast('✨ ЛАД читає про книгу…');
    try { b.aiDone = false; await Books.ai(b); save(); render(); if (!b.short) toast('ЛАД не знає цієї книги'); } catch (e) { toast('❌ ' + e.message); }
  },
  bookShare: d => {
    const b = S.books.find(x => x.id === d.id); if (!b) return;
    const st = { want: '📚 Хочу прочитати', reading: '📖 Читаю', done: G('✅ Прочитав', '✅ Прочитала') }[b.status];
    const text = `${st}: «${b.title}»${b.authors ? ' — ' + b.authors : ''}${b.rating ? '\n' + '★'.repeat(b.rating) : ''}${b.short ? '\n' + b.short : ''}`;
    if (!(Bridge && Bridge.shareImage)) { shareText(text); return; }
    toast('Готую обкладинку…');
    try { Bridge.shareImage(/^https:\/\//.test(b.cover || '') ? b.cover : bookCoverImage(b), text); } catch (e) { shareText(text); }
  },
  bookDel: async d => {
    const b = S.books.find(x => x.id === d.id); if (!b) return;
    if (!await ask({ title: `Видалити «${b.title}»?`, ok: 'Видалити', danger: true })) return;
    S.books = S.books.filter(x => x.id !== d.id); save(); back(); toast('Видалено');
  }
});
