'use strict';
/* =====================================================================
   Розділ «Ще», налаштування, глобальні дії, запуск
   ===================================================================== */
/** плитки розділу «Ще»: id сторінки, іконка|тон, назва (у налаштуваннях їх можна сховати) */
const MORE_TILES = [
  ['birthdays', 'cake-slice|t-bd', 'Дні народження'], ['goals', 'trophy|t-goal', 'Цілі та звички'], ['favs', 'heart|t-fav', 'Улюблені продукти'],
  ['wishes', 'teddy-bear|t-wish', 'Мої хотілки'], ['weather', 'cloud-sun|t-wea', 'Погода'], ['prices', 'package-search|t-price', 'Вигідні продукти'],
  ['books', 'book-open|t-book', 'Книги'], ['movies', 'clapperboard|t-movie', 'Фільми й серіали'], ['week', 'calendar-check-2|t-week', 'Підсумок тижня'],
  ['cycle', 'flower-2|t-cyc', 'Мій цикл'], ['archive', 'archive|t-week', 'Архів планів']
];
const moreTiles = () => MORE_TILES.filter(t => t[0] !== 'cycle' || userGender() === 'f');
const moreHidden = id => (S.settings.moreHide || []).includes(id);
VIEWS.more = () => {
  const bd = Birthdays.upcoming(30)[0];
  const act = Wishes.active();
  const cyc = Cycle.status();
  const w = Weather.data();
  // підписи під назвами плиток; сам перелік і порядок — у MORE_TILES (спільний з налаштуваннями)
  const line = {
    birthdays: () => bd ? `${bd.p.name} — ${Birthdays.countdown(bd.days)}` : `${S.people.length} ${plural(S.people.length, 'людина', 'людини', 'людей')}`,
    goals: () => S.goals.length ? (Goals.pending().length ? `${Goals.pending().length} чекає сьогодні` : 'Сьогодні все відмічено ✓') : 'Звички, кинути курити…',
    favs: () => S.favs.length ? `${S.favs.length} ${plural(S.favs.length, 'товар', 'товари', 'товарів')}` : 'Сфотографуй — і в улюблені',
    wishes: () => act.length ? `${act.length} ${plural(act.length, 'ціль', 'цілі', 'цілей')} · ${money(act.reduce((a, x) => a + Wishes.saved(x), 0))}` : 'Цілі накопичення',
    weather: () => w ? `${Math.round(w.data.current.temperature_2m)}° · ${Weather.place().name}` : 'Прогноз на 7 днів',
    prices: () => S.recipes.length ? `${S.recipes.length} ${plural(S.recipes.length, 'рецепт', 'рецепти', 'рецептів')} · ${cityName(priceCity())}` : 'Страва → де купити дешевше',
    books: () => { const r = Books.list('reading'), l = Books.list('want'); return r.length ? `Читаю: ${r[0].title}` : l.length ? `${l.length} хочу прочитати` : 'Що почитати'; },
    movies: () => { const h = Movies.list('want'); return h.length ? `${h.length} хочу подивитися` : 'Що подивитися'; },
    week: () => 'Витрати, цілі, що далі',
    archive: () => { const n = archList().length; return n ? `${n} ${plural(n, 'виконаний план', 'виконані плани', 'виконаних планів')}` : 'Виконані плани'; },
    cycle: () => cyc && !S.cycle.hide ? cyc.line : 'Відстеження циклу'
  };
  const tiles = moreTiles().filter(t => !moreHidden(t[0])).map(t => [...t, line[t[0]] ? line[t[0]]() : '']);
  // the red dot on «Ще» comes from goals waiting for today — the same mark sits on their tile
  const nag = { goals: S.goals.length ? Goals.late().length : 0 };
  return `<div class="tiles">${tiles.map(t => { const [ic, tone] = t[1].split('|'); return `<button class="tile ${nag[t[0]] ? 'has-nag' : ''}" data-a="go" data-page="${t[0]}">
      ${nag[t[0]] ? `<i class="tile-badge">${nag[t[0]]}</i>` : ''}<span class="tile-ic ic-sq ${tone}">${lic(ic)}</span><span class="tile-txt"><b>${t[2]}</b><span class="small ${nag[t[0]] ? 'red' : 'muted'}">${esc(t[3])}</span></span></button>`; }).join('')}</div>
    <div class="card list more-list">
      <div class="item" data-a="tabSeg" data-tab="finance" data-key="fin" data-val="budget"><span class="ic-sq">${lic('chart-column')}</span><div class="grow"><div class="title">Бюджет і категорії</div></div>${lic('chevron-right', 16, 'muted')}</div>
      <div class="item" data-a="settings"><span class="ic-sq">${lic('settings-2')}</span><div class="grow"><div class="title">Налаштування</div></div>${lic('chevron-right', 16, 'muted')}</div>
    </div>`;
};

/* ---------------- settings ---------------- */
function avatarHtml(size = 64) {
  const id = S.settings.avatar;
  return id ? `<div class="st-ava ph-box" style="width:${size}px;height:${size}px"><img data-photo="${esc(id)}" alt=""></div>`
    : `<div class="st-ava" style="width:${size}px;height:${size}px;font-size:${size * .5}px">🦝</div>`;
}
/* ---------------- settings: one clean list, details open on tap ---------------- */
U.stSub = '';
const GEMINI_IC = `<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true"><defs><linearGradient id="gemG" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#4796E3"/><stop offset=".55" stop-color="#9177C7"/><stop offset="1" stop-color="#CA6673"/></linearGradient></defs><path d="M12 2c.6 5.4 4.6 9.4 10 10-5.4.6-9.4 4.6-10 10-.6-5.4-4.6-9.4-10-10 5.4-.6 9.4-4.6 10-10z" fill="url(#gemG)"/></svg>`;
const ST_IC = {
  theme: '<path d="M12 3a9 9 0 1 0 9 9 7 7 0 0 1-9-9z"/>', bell: '<path d="M6 17V11a6 6 0 0 1 12 0v6l1.5 2h-15z"/><path d="M10 21h4"/>',
  lock: '<rect x="5" y="11" width="14" height="10" rx="2.5"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>', finger: '<path d="M8 20c-1-2-1.5-4-1.5-7a5.5 5.5 0 0 1 11 0"/><path d="M12 13v3c0 2 .5 3.5 1.2 5"/><path d="M9.5 13a2.5 2.5 0 0 1 5 0v2"/>',
  cloud: '<path d="M7 18h10a4 4 0 0 0 .5-8 6 6 0 0 0-11.5 1.5A3.3 3.3 0 0 0 7 18z"/><path d="M12 11v5M9.8 13.6L12 16l2.2-2.4"/>',
  data: '<ellipse cx="12" cy="6" rx="7" ry="3"/><path d="M5 6v12c0 1.7 3.1 3 7 3s7-1.3 7-3V6"/><path d="M5 12c0 1.7 3.1 3 7 3s7-1.3 7-3"/>',
  chev: '<path d="M9 6l6 6-6 6"/>', check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>'
};
const stSvg = (k, s = 18, c = 'currentColor') => `<svg viewBox="0 0 24 24" width="${s}" height="${s}" fill="none" stroke="${c}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${ST_IC[k]}</svg>`;
/* Figma: кольорові квадрати з лінійними іконками */
const stTone = (k, ic) => `<span class="st-ic st-t-${k}">${lic(ic)}</span>`;
const stChev = val => `<span class="st-val">${val || ''}${lic('chevron-right', 16)}</span>`;
const stRow = (icon, label, right, attrs = '') => `<div class="st-row" ${attrs}>${icon}<span class="st-lbl">${label}</span>${right}</div>`;
const THEMES = [['light', 'Світла'], ['dark', 'Темна'], ['auto', 'Як у системі']];
const stHead = (title, parent = '') => `<button class="st-back" data-a="stOpen" data-v="${parent}">${stSvg('chev', 16).replace('M9 6l6 6-6 6', 'M15 6l-6 6 6 6')} ${parent ? ST_SUB[parent].title : 'Налаштування'}</button><h2>${title}</h2>`;
/* витрати на Claude: токени, пошуки, гроші, залишок і ліміти */
const usd = v => '$' + (v < 0.01 && v > 0 ? v.toFixed(4) : v.toFixed(2)).replace('.', ',');
const ktok = n => n >= 1000 ? (Math.round(n / 100) / 10).toString().replace('.', ',') + ' тис.' : String(n);
function claudeUsageHtml() {
  const u = AiUsage.get(), left = AiUsage.left(), lim = AiUsage.limitUsd(), limC = AiUsage.limitCalls(), stop = AiUsage.blocked();
  const row = (k, v) => `<div class="kv"><span>${k}</span><b>${v}</b></div>`;
  return `<h2 style="margin-top:20px">Витрати на Claude</h2>
    <div class="card cl-usage">
      <div class="small muted">Цей місяць</div>
      <div class="sum-big">≈ ${usd(u.m.cost)} <span class="small muted">з ${lim > 0 ? usd(lim) : 'без ліміту'}</span></div>
      ${lim > 0 ? progressBar(Math.min(100, u.m.cost / lim * 100), u.m.cost >= lim ? 'var(--red)' : '#6c927c') : ''}
      <div style="margin-top:12px">${row('Запитів', `${u.m.calls}${limC > 0 ? ' з ' + limC : ''}`)}${row('Вхідні токени', ktok(u.m.in))}${row('Вихідні токени', ktok(u.m.out))}${row('Пошуків в інтернеті', u.m.search)}</div>
      <div class="sep"></div>
      <div class="small muted">Усього від початку</div>
      ${row('Запитів', u.all.calls)}${row('Токени (вхід / вихід)', `${ktok(u.all.in)} / ${ktok(u.all.out)}`)}${row('Витрачено', '≈ ' + usd(u.all.cost))}
      ${row('Залишок балансу', left === null ? '<span class="muted">не вказано</span>' : '≈ ' + usd(left))}
      ${stop ? `<div class="hint warn" style="margin-top:10px">${esc(stop)} До кінця місяця ЛАД користуватиметься лише Gemini.</div>` : ''}
    </div>
    <div class="st-group" style="margin-top:12px">
      ${stRow('', 'Ліміт на місяць', stChev(lim > 0 ? usd(lim) : 'немає'), 'data-a="claudeLimit"')}
      ${stRow('', 'Ліміт запитів на місяць', stChev(limC > 0 ? String(limC) : 'немає'), 'data-a="claudeCallsLimit"')}
      ${stRow('', 'Баланс у Console', stChev(u.balance === null || u.balance === undefined ? 'вказати' : usd(u.balance)), 'data-a="claudeBalance"')}
    </div>
    <div class="small muted" style="margin:10px 6px 0;line-height:1.5">Модель Claude Haiku 5.5: $0,10 за 1 млн вхідних і $0,50 за 1 млн вихідних токенів, пошук в інтернеті ≈ $0,01. Не більше ${CLAUDE_MAX_TOKENS} токенів у відповіді й ${CLAUDE_MAX_SEARCHES} пошуків за запит. Суми приблизні — точний баланс у console.anthropic.com → Billing.</div>`;
}
/* фірмові знаки сервісів — щоб одразу було видно, який це ШІ */
const CLAUDE_IC = `<svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><g fill="#D97757">${Array.from({ length: 12 }, (_, i) => `<rect x="11.1" y="1.6" width="1.8" height="9.2" rx=".9" transform="rotate(${i * 30 + (i % 2 ? 4 : 0)} 12 12) translate(0 ${i % 3 === 1 ? 1.4 : 0})"/>`).join('')}</g></svg>`;
const aiLogo = k => `<span class="st-ic st-logo">${k === 'claude' ? CLAUDE_IC : GEMINI_IC}</span>`;
const aiSummary = () => { const g = Keys.has(), c = claudeOn(); return g && c ? (S.settings.ai === 'claude' ? 'Claude + Gemini' : 'Gemini + Claude') : g ? 'Gemini' : c ? 'Claude' : 'Додати'; };

/** версія з Android (versionName), у браузері — порожньо */
function appVersion() { try { return Bridge && Bridge.appVersion ? String(Bridge.appVersion() || '') : ''; } catch (e) { return ''; } }
function settingsSheet(sub) {
  if (sub !== undefined) U.stSub = sub;
  const s = S.settings, k = U.stSub;
  const onClose = () => { const n = $('#stName'); if (n && n.value.trim() !== S.settings.name) { S.settings.name = n.value.trim().slice(0, 30); save(); render(); } };
  if (k) { openSheet(stHead(ST_SUB[k].title, ST_SUB[k].parent) + ST_SUB[k].html(s), null, onClose); return; }
  const notifOk = !Bridge || !Bridge.notificationsAllowed || Bridge.notificationsAllowed();
  openSheet(`<h2>Налаштування</h2><div class="st-list">
    <div class="st-group st-prof">${stRow(`<span class="st-avawrap">${avatarHtml(48)}</span>`, `<span class="grow"><b class="st-name">${esc(s.name || 'Ваше імʼя')}</b><span class="st-note">Локальний профіль</span></span>`, stChev(), 'data-a="stOpen" data-v="profile"')}</div>
    <div class="st-group">
      ${stRow(stTone('theme', 'palette'), 'Тема', stChev(THEMES.find(t => t[0] === s.theme)[1]), 'data-a="stOpen" data-v="theme"')}
      ${stRow(stTone('more', 'eye'), 'Розділ «Ще»', stChev((() => { const n = moreTiles().filter(t => moreHidden(t[0])).length; return n ? `${n} ${plural(n, 'сховано', 'сховано', 'сховано')}` : 'Усе'; })()), 'data-a="stOpen" data-v="more"')}
      ${stRow(stTone('work', 'briefcase'), '<span class="grow"><b class="st-name">Робочий режим</b><span class="st-note">Перемикач 🏠/💼 на головній</span></span>', toggleHtml('stWork', !!s.workOn).replace('data-a="toggle"', 'data-a="workToggle"'))}
      ${stRow(stTone('font', 'type'), 'Шрифт', stChev(s.font === 'eu' ? 'e-Ukraine' : 'Системний'), 'data-a="stOpen" data-v="font"')}
      ${Bridge && Bridge.setIcon ? stRow(stTone('icon', 'app-window'), 'Ярлик', stChev(), 'data-a="stOpen" data-v="icon"') : ''}</div>
    <div class="st-group">
      ${stRow(stTone('notif', 'bell'), `<span data-a="stOpen" data-v="notif">Сповіщення${s.notif && !notifOk ? ' <span class="red">!</span>' : ''}</span>`, toggleHtml('stNotif', s.notif).replace('data-a="toggle"', 'data-a="notifToggle"'))}
      ${stRow(stTone('pin', 'lock-keyhole'), 'PIN-код', toggleHtml('stPin', !!s.pin).replace('data-a="toggle"', 'data-a="pinToggle"'))}
      ${s.pin && Bio.available() ? stRow(stTone('bio', 'fingerprint-pattern'), 'Біометрія', toggleHtml('stBio', !!s.bio).replace('data-a="toggle"', 'data-a="bioToggle"')) : ''}
      ${s.pin && s.bio && Bio.available() && Bio.fingerOnly() ? stRow(stTone('bio', 'scan-face'), 'Спосіб входу', stChev(Bio.kindLabel()), 'data-a="stOpen" data-v="bio" id="stBioKind"') : ''}</div>
    <div class="st-group">
      ${stRow(stTone('gem', 'sparkles'), 'ШІ для ЛАД', stChev(aiSummary()), 'data-a="stOpen" data-v="ai"')}
      ${Bridge && Bridge.pickBackup ? stRow(stTone('backup', 'cloud-upload'), 'Автокопія', stChev(Bridge.hasBackup() ? 'Щотижня' : 'Вимк.'), 'data-a="stOpen" data-v="backup"') : ''}
      ${stRow(stTone('data', 'database'), 'Дані', stChev(), 'data-a="stOpen" data-v="data"')}</div>
    <div class="st-about"><b>ЛАД${appVersion() ? ' ' + esc(appVersion()) : ''}</b><br>Автор: Федір Кавінський · створено з <span class="st-claude">${CLAUDE_IC.replace('width="22" height="22"', 'width="14" height="14"')}Claude</span>${s.font === 'eu' ? '<br>Шрифт e-Ukraine © Мінцифри, CC BY 4.0' : ''}</div>
  </div>`, null, onClose);
}
SEG_HOOKS.stAi = v => { S.settings.ai = v; save(); settingsSheet('ai'); toast(v === 'claude' ? 'Спершу питатиму Claude' : 'Спершу питатиму Gemini'); };
SEG_HOOKS.stGender = v => { S.settings.gender = v; save(); render(); toast(v === 'f' ? 'Звертатимусь до вас як до неї 🌸' : 'Звертатимусь до вас як до нього 💪'); };
const ST_SUB = {
  profile: { title: 'Профіль', html: s => `<div class="prof-card">
      <button class="st-ava-btn" data-a="avatarMenu" aria-label="Фото профілю">${avatarHtml(64)}<span class="st-cam">${ICONS.camera.replace('<svg', '<svg width="14" height="14"')}</span></button>
      <div class="grow" style="min-width:0"><input class="name-input" id="stName" maxlength="30" placeholder="Ваше імʼя" value="${esc(s.name)}"></div></div>
    ${s.workOn ? `<div class="st-group" style="margin-top:14px">${stRow(`<span class="st-avawrap">${s.avatarWork ? `<div class="st-ava ph-box" style="width:40px;height:40px"><img data-photo="${esc(s.avatarWork)}" alt=""></div>` : `<div class="st-ava" style="width:40px;height:40px;font-size:18px">${lic('briefcase', 18)}</div>`}</span>`,
      '<span class="grow"><b class="st-name">Фото для роботи</b><span class="st-note">У робочому режимі в шапці</span></span>',
      s.avatarWork ? `<button class="del-btn" data-a="avatarWorkDel" aria-label="Прибрати фото для роботи">${ICONS.trash}</button>` : stChev('Додати'), 'data-a="avatarWorkPick"')}</div>` : ''}
    <div class="field" style="margin-top:14px"><label>Звертатися до мене</label>${seg('stGender', [['m', 'Він'], ['f', 'Вона']], userGender())}</div>` },
  bio: { title: 'Спосіб входу', html: s => `<div class="st-group">${[['any', 'Відбиток або обличчя', 'Що спрацює першим'], ['finger', 'Лише відбиток', 'Обличчя не відкриватиме ЛАД']].map(([v, l, note]) =>
      stRow('', `<span class="grow"><b class="st-name">${l}</b><span class="st-note">${note}</span></span>`, (s.bioKind === 'finger' ? 'finger' : 'any') === v ? `<span class="st-ok">${lic('check', 18)}</span>` : '', `data-a="bioKindSet" data-v="${v}"`)).join('')}</div>
      <div class="small muted" style="margin:10px 6px 0;line-height:1.5">Що саме вважається «сильною» біометрією, вирішує телефон: на більшості це лише відбиток. Обличчя-лише Android вибрати не дозволяє.</div>` },
  font: { title: 'Шрифт', html: s => `<div class="st-group">${[['sys', 'Системний', 'font-pv-sys', 'Як зараз — шрифт телефона'], ['eu', 'e-Ukraine', 'font-pv-eu', 'Шрифт Дії від Мінцифри']].map(([v, l, cls, note]) =>
      stRow('', `<span class="grow"><b class="st-name ${cls}">${l}</b><span class="st-note ${cls}">${note} · Аа Бб Її 123</span></span>`, (s.font === 'eu' ? 'eu' : 'sys') === v ? `<span class="st-ok">${lic('check', 18)}</span>` : '', `data-a="fontSet" data-v="${v}"`)).join('')}</div>
      <div class="small muted" style="margin:10px 6px 0;line-height:1.5">Шрифт e-Ukraine © Мінцифри, ліцензія CC BY 4.0.</div>` },
  more: { title: 'Розділ «Ще»', html: () => `<div class="small muted" style="margin:-4px 4px 12px;line-height:1.5">Вимкніть те, чим не користуєтесь, — плитка зникне з «Ще». Усі дані лишаються, увімкнути можна будь-коли.</div>
      <div class="st-group">${moreTiles().map(([id, ic, l]) => { const [i, tone] = ic.split('|');
        return stRow(`<span class="st-ic st-more-ic ${tone}">${lic(i)}</span>`, l, toggleHtml('stMore-' + id, !moreHidden(id)).replace('data-a="toggle"', `data-a="moreToggle" data-v="${id}"`)); }).join('')}</div>` },
  theme: { title: 'Тема', html: s => `<div class="st-group">${THEMES.map(([v, l]) => stRow('', l, s.theme === v ? `<span class="green">${stSvg('check', 20)}</span>` : '', `data-a="themeSet" data-v="${v}"`)).join('')}</div>` },
  icon: { title: 'Ярлик', html: () => `<div class="icon-pick">${APP_ICONS.map(([id, label, bg, line]) => `<button data-a="iconPick" data-v="${id}" class="${curIcon() === id ? 'on' : ''}" aria-label="${label}">
        <span style="background:${bg}">${LAD_SIGN.replace('stroke="#000"', `stroke="${line}"`)}</span></button>`).join('')}</div>` },
  notif: { title: 'Сповіщення', html: s => `<div class="st-group">${stRow('', 'Сповіщення', toggleHtml('stNotif', s.notif).replace('data-a="toggle"', 'data-a="notifToggle"'))}</div>
      ${s.notif && Bridge && Bridge.notificationsAllowed ? (Bridge.notificationsAllowed()
        ? `<div class="st-group">${stRow('', 'Тестове зараз', stChev(), 'data-a="notifTest"')}${Bridge.testAlarm ? stRow('', 'Нагадування через 1 хв', stChev(), 'data-a="alarmTest"') : ''}</div>`
        : `<div class="st-group">${stRow('', '<span class="red">Заборонені на телефоні</span>', stChev('Дозволити'), 'data-a="notifFix"')}</div>`) : ''}` },
  ai: { title: 'ШІ для ЛАД', html: s => `<div class="small muted" style="margin:-4px 4px 12px;line-height:1.5">Розпізнає чеки й цінники, складає рецепти, розбирає голос і описує книги. Якщо перший ШІ не впорається, ЛАД сам спитає другий.</div>
      <div class="st-group">
        ${stRow(aiLogo('gemini'), '<span class="grow"><b class="st-name">Gemini</b><span class="st-note">Google · безкоштовно</span></span>', stChev(Keys.hint() ? `<span class="st-ok">${lic('check', 16)}</span>` : 'Додати'), 'data-a="stOpen" data-v="gemini"')}
        ${stRow(aiLogo('claude'), '<span class="grow"><b class="st-name">Claude</b><span class="st-note">Anthropic · платно</span></span>', stChev(ClaudeKeys.hint() ? `<span class="st-ok">${lic('check', 16)}</span>` : 'Додати'), 'data-a="stOpen" data-v="claude"')}
      </div>
      ${Keys.has() && ClaudeKeys.has() ? `<div class="field" style="margin-top:14px"><label>Спершу питати</label>${seg('stAi', [['gemini', 'Gemini'], ['claude', 'Claude']], s.ai === 'claude' ? 'claude' : 'gemini')}</div>` : ''}` },
  gemini: { title: 'Gemini', parent: 'ai', html: () => Keys.hint()
      ? `<div class="st-group">${stRow(`<span class="st-ic" style="background:var(--chip)">${GEMINI_IC}</span>`, 'Ключ додано', `<span class="green">${stSvg('check', 18)}</span>`)}${stRow('', 'Перевірити', stChev(), 'data-a="testKey"')}${stRow('', '<span class="red">Видалити ключ</span>', `<button class="del-btn" data-a="keyDel" aria-label="Видалити ключ">${ICONS.trash}</button>`)}</div>`
      : `<div class="row" style="gap:8px"><input class="input grow" id="stKey" type="password" autocomplete="off" placeholder="Вставте ключ Gemini">
          <button class="btn btn-inline" data-a="keySave">OK</button></div>
        <div style="margin:10px 4px 0"><b class="link small" data-a="openKey">Отримати безкоштовний ключ ↗</b></div>` },
  claude: { title: 'Claude', parent: 'ai', html: s => `<div class="small muted" style="margin:-4px 4px 12px;line-height:1.5">Платний ШІ від Anthropic. Якщо основний ШІ не впорається, ЛАД сам спитає інший — без зайвих повідомлень.</div>
      ${ClaudeKeys.hint()
      ? `<div class="st-group">${stRow(aiLogo('claude'), 'Ключ додано', `<span class="st-ok">${lic('check', 18)}</span>`)}${stRow('', 'Перевірити', stChev(), 'data-a="claudeTest"')}${stRow('', '<span class="red">Видалити ключ</span>', stChev(), 'data-a="claudeDel"')}</div>
        <div class="st-group" style="margin-top:12px">${stRow('', '<span class="grow"><b class="st-name">Користуватися Claude</b><span class="st-note">Вимкніть — і ЛАД працюватиме лише з безкоштовним Gemini, ключ лишиться</span></span>', toggleHtml('stClaudeOn', !s.claudeOff).replace('data-a="toggle"', 'data-a="claudeToggle"'))}</div>
        ${claudeUsageHtml()}
`
      : `<div class="row" style="gap:8px"><input class="input grow" id="stClaude" type="password" autocomplete="off" placeholder="Вставте ключ Claude (sk-ant-…)">
          <button class="btn btn-inline" data-a="claudeSave">OK</button></div>
        <div style="margin:10px 4px 0"><b class="link small" data-a="openClaudeKey">Отримати ключ Claude ↗</b></div>`}` },
  backup: { title: 'Автокопія', html: () => typeof backupCard === 'function' ? backupCard() : '' },
  data: { title: 'Дані', html: () => `<div class="st-group">${stRow('', 'Експорт', stChev(), 'data-a="exportData"')}${stRow('', 'Імпорт', stChev(), 'data-a="importData"')}${stRow('', '<span class="red">Видалити всі дані</span>', stChev(), 'data-a="resetData"')}</div>
      <div class="small muted" style="text-align:center;margin-top:12px">Дані зберігаються лише на цьому телефоні</div>` }
};

/* ---------------- photo cropper (zoom · move · circle crop) ---------------- */
function cropPhoto(src, out = 480) {
  return new Promise(resolve => {
    let done = false; const finish = v => { if (!done) { done = true; resolve(v); } };
    openSheet(`<h2>Фото профілю</h2>
      <div class="crop-wrap" id="cropWrap"><img id="cropImg" alt="" draggable="false"><div class="crop-mask"></div></div>
      <div class="row" style="gap:10px;margin:14px 2px 0"><span class="muted">−</span><input type="range" id="cropZoom" min="1" max="4" step="0.01" value="1" class="grow"><span class="muted">+</span></div>
      <div class="small muted" style="text-align:center;margin-top:6px">Перетягніть фото, масштабуйте повзунком або двома пальцями</div>
      <div class="btns two"><button class="btn ghost" data-a="cropCancel">Скасувати</button><button class="btn" data-a="cropDone">Готово</button></div>`,
      root => {
        const wrap = $('#cropWrap', root), img = $('#cropImg', root), zoomEl = $('#cropZoom', root);
        const st = { z: 1, x: 0, y: 0, base: 1, w: 0, h: 0, V: 0 };
        const layout = () => {
          const dw = st.w * st.base * st.z, dh = st.h * st.base * st.z;
          st.x = clamp(st.x, -(dw - st.V) / 2, (dw - st.V) / 2); st.y = clamp(st.y, -(dh - st.V) / 2, (dh - st.V) / 2);
          img.style.width = dw + 'px'; img.style.height = dh + 'px';
          img.style.left = (st.V - dw) / 2 + st.x + 'px'; img.style.top = (st.V - dh) / 2 + st.y + 'px';
        };
        img.onload = () => { st.V = wrap.clientWidth; st.w = img.naturalWidth; st.h = img.naturalHeight; st.base = Math.max(st.V / st.w, st.V / st.h); layout(); };
        img.src = src;
        zoomEl.oninput = () => { st.z = +zoomEl.value; layout(); };
        const pts = new Map(); let last = null, pinch = null;
        wrap.addEventListener('pointerdown', e => { wrap.setPointerCapture(e.pointerId); pts.set(e.pointerId, [e.clientX, e.clientY]); last = [e.clientX, e.clientY]; if (pts.size === 2) { const [a, b] = [...pts.values()]; pinch = { d: Math.hypot(a[0] - b[0], a[1] - b[1]), z: st.z }; } });
        wrap.addEventListener('pointermove', e => {
          if (!pts.has(e.pointerId)) return; pts.set(e.pointerId, [e.clientX, e.clientY]);
          if (pts.size === 2 && pinch) { const [a, b] = [...pts.values()]; st.z = clamp(pinch.z * Math.hypot(a[0] - b[0], a[1] - b[1]) / pinch.d, 1, 4); zoomEl.value = st.z; layout(); return; }
          if (pts.size === 1 && last) { st.x += e.clientX - last[0]; st.y += e.clientY - last[1]; last = [e.clientX, e.clientY]; layout(); }
        });
        const up = e => { pts.delete(e.pointerId); pinch = null; last = pts.size ? [...pts.values()][0] : null; };
        wrap.addEventListener('pointerup', up); wrap.addEventListener('pointercancel', up);
        wrap.addEventListener('wheel', e => { e.preventDefault(); st.z = clamp(st.z * (e.deltaY < 0 ? 1.08 : 0.93), 1, 4); zoomEl.value = st.z; layout(); }, { passive: false });
        root.__cropFinish = finish;
        root.__cropRender = () => {
          if (!st.V) return null;
          const c = document.createElement('canvas'); c.width = out; c.height = out; const k = out / st.V;
          const dw = st.w * st.base * st.z, dh = st.h * st.base * st.z;
          c.getContext('2d').drawImage(img, ((st.V - dw) / 2 + st.x) * k, ((st.V - dh) / 2 + st.y) * k, dw * k, dh * k);
          return c.toDataURL('image/jpeg', .9);
        };
      }, () => finish(null));
  });
}

/* ---------------- global actions ---------------- */
Object.assign(A, {
  tab: d => go(d.tab),
  go: d => navigate(d.page, { id: d.id }),
  back: () => back(),
  tabSeg: d => { U.seg[d.key] = d.val; go(d.tab); },
  useg: d => {
    if (USEG_HOOKS[d.key] && USEG_HOOKS[d.key](d.val)) return;
    U.seg[d.key] = d.val; render();
  },
  seg: (d, el) => {
    $$(`[data-group="${d.group}"]`, el.parentNode).forEach(b => b.classList.toggle('on', b === el));
    if (d.group === 'theme') { S.settings.theme = d.val; save(); applyTheme(); }
    if (SEG_HOOKS[d.group]) SEG_HOOKS[d.group](d.val);
  },
  toggle: (d, el) => el.classList.toggle('on'),
  settings: () => settingsSheet(''),
  stOpen: d => settingsSheet(d.v || ''),
  themeSet: d => { S.settings.theme = d.v; save(); applyTheme(); settingsSheet(); },
  fontSet: d => { S.settings.font = d.v === 'eu' ? 'eu' : 'sys'; save(); applyFont(); render(); settingsSheet(); },
  closeSheet: () => closeSheet(),
  fab: () => { const top = U.stack[U.stack.length - 1]; const f = FABS[top ? top.page : U.tab]; if (f) f(); },

  openKey: () => openUrl('https://aistudio.google.com/apikey'),
  notifTest: () => { try { Bridge.notifyNow('', 'Сповіщення працюють! Так виглядатимуть нагадування.'); toast('Надіслано — подивись у шторку'); } catch (e) { toast('Не вдалося'); } },
  notifFix: () => { if (Bridge.requestNotifications) Bridge.requestNotifications(); setTimeout(() => { if (!Bridge.notificationsAllowed() && Bridge.openNotifSettings) Bridge.openNotifSettings(); }, 1500); },
  alarmTest: () => { try { Bridge.testAlarm(60); toast('Через хвилину прийде нагадування — можна заблокувати телефон'); } catch (e) { toast('Не вдалося'); } },
  notifToggle: (d, el) => {
    S.settings.notif = !S.settings.notif; el.classList.toggle('on', S.settings.notif); save();
    if (S.settings.notif) ensureNotifPermission();
    syncReminders();
  },
  keySave: () => {
    const key = $('#stKey').value.replace(/\s+/g, '').replace(/^["'«“]+|["'»”]+$/g, '');
    if (!key) return invalid('stKey', 'Вставте ключ');
    if (key.length < 20 || key.length > 300 || /[<>"'\\]/.test(key)) return invalid('stKey', 'Схоже, це не ключ — скопіюйте його повністю');
    Keys.set(key); toast('Ключ збережено'); settingsSheet();
  },
  workToggle: (d, el) => {
    S.settings.workOn = !S.settings.workOn; el.classList.toggle('on', S.settings.workOn);
    if (!S.settings.workOn) S.settings.mode = 'home';
    save(); render(); toast(S.settings.workOn ? 'На головній зʼявився перемикач 🏠/💼' : 'Робочий режим вимкнено');
  },
  modeSet: (d, el) => {
    if ((S.settings.mode || 'home') === d.v) return;
    const sw = el && el.closest('.mode-sw'); if (sw) { sw.classList.toggle('work', d.v === 'work'); $$('button', sw).forEach(b => b.classList.toggle('on', b.dataset.v === d.v)); }
    if (typeof haptic === 'function') haptic('tick');
    setTimeout(() => { S.settings.mode = d.v; save(); U.hpCal = null; render(); }, 200);
  },
  avatarWorkPick: async (d, el) => {
    if (el && el.closest && el.closest('[data-a=avatarWorkDel]')) return;
    const id = await pickPhoto(900, 'round'); if (!id) return settingsSheet('profile');
    if (S.settings.avatarWork) Photos.del(S.settings.avatarWork);
    S.settings.avatarWork = id; save(); render(); toast('Фото для роботи оновлено'); settingsSheet('profile');
  },
  avatarWorkDel: () => { Photos.del(S.settings.avatarWork); S.settings.avatarWork = ''; save(); render(); settingsSheet('profile'); },
  avatarMenu: () => {
    if (!S.settings.avatar) return A.avatarPick();
    openSheet(`<h2>Фото профілю</h2><div style="display:flex;justify-content:center;margin-bottom:14px">${avatarHtml(110)}</div>
      <div class="btns"><button class="btn" data-a="avatarPick">Обрати інше фото</button><button class="btn ghost" data-a="avatarCrop">Змінити масштаб</button>
      <button class="btn danger" data-a="avatarRemove">Прибрати фото</button></div>`, null, () => setTimeout(() => { if (!$('#sheetWrap').classList.contains('open')) settingsSheet(); }, 0));
  },
  avatarPick: async () => {
    const id = await pickPhoto(1600); if (!id) return;
    const src = await Photos.get(id);
    const cropped = await cropPhoto(src);
    if (cropped) {
      [S.settings.avatar, S.settings.avatarSrc].forEach(x => x && Photos.del(x));
      S.settings.avatar = await Photos.put(cropped); S.settings.avatarSrc = id; save(); render(); toast('Фото оновлено');
    } else Photos.del(id);
    settingsSheet();
  },
  avatarCrop: async () => {
    const src = S.settings.avatarSrc && await Photos.get(S.settings.avatarSrc);
    if (!src) return A.avatarPick();
    const cropped = await cropPhoto(src);
    if (cropped) { Photos.del(S.settings.avatar); S.settings.avatar = await Photos.put(cropped); save(); render(); toast('Фото оновлено'); }
    settingsSheet();
  },
  avatarRemove: () => {
    [S.settings.avatar, S.settings.avatarSrc].forEach(x => x && Photos.del(x));
    S.settings.avatar = ''; S.settings.avatarSrc = ''; save(); render(); closeSheet(); toast('Фото прибрано');
  },
  cropCancel: () => closeSheet(),
  cropDone: () => { const r = $('#sheetBody'); const v = r.__cropRender && r.__cropRender(); const f = r.__cropFinish; r.__cropFinish = null; if (f) f(v); closeSheet(); },
  keyDel: async () => {
    if (!await ask({ title: 'Видалити ключ Gemini?', text: 'Після цього можна буде вставити інший ключ. Без ключа складання рецептів не працюватиме.', ok: 'Видалити', danger: true })) return;
    Keys.set(''); toast('Ключ видалено'); render(); settingsSheet();
  },
  claudeSave: () => {
    const key = $('#stClaude').value.replace(/\s+/g, '').replace(/^["'«“]+|["'»”]+$/g, '');
    if (!key) return invalid('stClaude', 'Вставте ключ');
    if (!/^sk-ant-/.test(key) || key.length > 300 || /[<>"'\\]/.test(key)) return invalid('stClaude', 'Ключ Claude починається з sk-ant- — скопіюйте його повністю');
    ClaudeKeys.set(key); toast('Ключ Claude збережено'); settingsSheet();
  },
  claudeDel: async () => {
    if (!await ask({ title: 'Видалити ключ Claude?', text: 'ЛАД працюватиме лише з Gemini.', ok: 'Видалити', danger: true })) return;
    ClaudeKeys.set(''); S.settings.ai = 'gemini'; save(); toast('Ключ видалено'); settingsSheet();
  },
  moreToggle: d => {
    const was = moreHidden(d.v), h = S.settings.moreHide = (S.settings.moreHide || []).filter(x => x !== d.v);
    if (!was) h.push(d.v);
    save(); settingsSheet('more'); render();
  },
  claudeToggle: () => { S.settings.claudeOff = !S.settings.claudeOff; save(); settingsSheet('claude'); toast(S.settings.claudeOff ? 'Claude вимкнено — лише Gemini' : 'Claude увімкнено'); },
  claudeLimit: async () => {
    const v = await askNumber({ title: 'Ліміт на Claude на місяць', label: 'Сума, $ (0 — без ліміту)', value: AiUsage.limitUsd() || '', hint: 'Коли витрати за місяць дійдуть до цієї суми, ЛАД перестане звертатися до Claude до кінця місяця.', allowZero: true });
    if (v === null || v === undefined || isNaN(v) || v < 0) return; S.settings.claudeLimit = round2(v); save(); settingsSheet('claude');
  },
  claudeCallsLimit: async () => {
    const v = await askNumber({ title: 'Ліміт запитів на місяць', label: 'Запитів (0 — без ліміту)', value: AiUsage.limitCalls() || '', hint: 'Для особистого користування вистачає 50–80.', allowZero: true });
    if (v === null || v === undefined || isNaN(v) || v < 0) return; S.settings.claudeCalls = Math.round(v); save(); settingsSheet('claude');
  },
  claudeBalance: async () => {
    const u = AiUsage.get();
    const v = await askNumber({ title: 'Баланс у Console', label: 'Сума, $', value: u.balance ?? '', hint: 'Подивіться в console.anthropic.com → Settings → Billing. Далі ЛАД сам віднімає витрати.', allowZero: true });
    if (v === null || v === undefined || isNaN(v) || v < 0) return; u.balance = round2(v); u.balanceBase = u.all.cost; save(); settingsSheet('claude');
  },
  claudeTest: async () => {
    toast('Перевіряю…');
    try { await claude({ contents: [{ parts: [{ text: 'Відповідай одним словом: працює' }] }] }); toast('Claude працює'); }
    catch (e) { toast(e.message); }
  },
  openClaudeKey: () => openUrl('https://console.anthropic.com/settings/keys'),
  testKey: async () => {
    if (!Keys.has()) { toast('Спершу додайте ключ'); return; }
    toast('Перевіряю…');
    try { await geminiOnly({ contents: [{ parts: [{ text: 'Відповідай одним словом: працює' }] }] }); toast('✅ Ключ працює!'); }
    catch (e) { toast('❌ ' + e.message); }
  },
  bioToggle: async () => {
    if (S.settings.bio) { S.settings.bio = false; save(); toast('Біометрію вимкнено'); return settingsSheet(); }
    if (!await Bio.ask('Увімкнути вхід за біометрією')) return toast('Не вдалося підтвердити');
    S.settings.bio = true; save(); toast('Біометрію увімкнено'); settingsSheet();
  },
  bioKindSet: async d => {
    const v = d.v === 'finger' ? 'finger' : 'any'; if ((S.settings.bioKind || 'any') === v) return;
    if (!await Bio.ask(v === 'finger' ? 'Прикладіть палець' : 'Підтвердіть вхід', v)) return toast('Не вдалося підтвердити');
    S.settings.bioKind = v; save(); toast(v === 'finger' ? 'Тепер — лише відбиток' : 'Відбиток або обличчя'); settingsSheet('bio');
  },
  iconPick: d => {
    if (curIcon() === d.v) return;
    try { Bridge.setIcon(d.v); } catch (e) { toast('Не вдалося змінити ярлик'); return; }
    $$('.icon-pick button').forEach(b => b.classList.toggle('on', b.dataset.v === d.v));
    toast('Ярлик змінено — на робочому столі він оновиться за кілька секунд');
  },
  pinToggle: async (d, el) => {
    if (S.settings.pin) {
      if (!await ask({ title: 'Вимкнути PIN-код?', ok: 'Вимкнути' })) return;
      S.settings.pin = ''; S.settings.bio = false; save(); LockNative.sync(); toast('PIN-код вимкнено'); settingsSheet();
    } else {
      closeSheet();
      const ok = await new Promise(res => Lock.show('set', res));
      if (ok && Bio.available() && await ask({ title: 'Входити за відбитком?', text: 'Замість PIN-коду можна розблоковувати відбитком пальця або обличчям', ok: 'Увімкнути' }) && await Bio.ask('Увімкнути вхід за біометрією')) { S.settings.bio = true; save(); toast('Біометрію увімкнено'); }
      if (ok) settingsSheet();
    }
  },
  exportData: async () => {
    const photos = await Photos.all().catch(() => ({}));
    const data = JSON.stringify({ app: 'tanichka', exported: new Date().toISOString(), data: S, photos });
    if (Bridge && Bridge.share) Bridge.share(data);
    else if (navigator.clipboard) navigator.clipboard.writeText(data).then(() => toast('Скопійовано в буфер'));
  },
  importData: () => openSheet(`<h2>Імпорт даних</h2><div class="small muted" style="margin-bottom:12px">Вставте текст, отриманий через «Експорт». Поточні дані буде замінено (ключ Gemini та PIN залишаться).</div>
    <div class="field"><textarea class="input" id="impText" style="min-height:160px" placeholder="{...}"></textarea></div>
    <div class="btns"><button class="btn" data-a="importDo">Імпортувати</button></div>`),
  importDo: async () => {
    let parsed;
    try { parsed = JSON.parse($('#impText').value); } catch (e) { return invalid('impText', 'Невірний формат даних'); }
    const d = parsed && parsed.app === 'tanichka' ? parsed.data : parsed; // v1 exports were the bare state
    if (!d || typeof d !== 'object' || !Array.isArray(d.tasks)) return invalid('impText', 'Це не схоже на експорт ЛАД');
    if (!await ask({ title: 'Замінити всі дані?', text: 'Поточні записи буде замінено даними з експорту.', ok: 'Замінити', danger: true })) return;
    const keep = { pin: S.settings.pin };
    if (d.settings) delete d.settings.apiKey;
    S = migrate(d); S.settings.pin = keep.pin;
    if (parsed.photos) for (const [id, v] of Object.entries(parsed.photos)) {
      if (typeof v === 'string' && v.startsWith('data:image/')) { try { const db = await new Promise((res, rej) => { const r = indexedDB.open('tanichka-photos', 1); r.onsuccess = () => res(r.result); r.onerror = rej; }); await new Promise(res => { const t = db.transaction('p', 'readwrite'); t.objectStore('p').put(v, id); t.oncomplete = res; t.onerror = res; }); } catch (e) { } }
    }
    save(); applyTheme(); applyFont(); render(); toast('Дані імпортовано');
  },
  resetData: async () => {
    if (!await ask({ title: 'Видалити ВСІ дані?', text: 'Плани, події, фінанси, цикл, дні народження, хотілки, покупки та фото буде видалено безповоротно.', ok: 'Видалити все', danger: true })) return;
    const keep = S.settings; S = clone(DEF); S.settings = keep;
    await Photos.clear().catch(() => { });
    try { localStorage.removeItem(CACHE_KEY); } catch (e) { }
    U.stack = []; save(); render(); toast('Дані видалено');
  }
});

/* ---------------- event wiring ---------------- */
document.addEventListener('click', e => {
  const el = e.target.closest('[data-a]');
  if (!el || el.hasAttribute('disabled')) return;
  const fn = A[el.dataset.a];
  if (fn) { e.preventDefault(); e.stopPropagation(); Promise.resolve().then(() => fn(el.dataset, el, e)).catch(err => { console.error(err); toast('Помилка: ' + err.message); }); }
});
document.addEventListener('input', e => { if (e.target.id === 'movieSearch') { U.movieQ = e.target.value; clearTimeout(window.__mq); window.__mq = setTimeout(() => { render(); const el = $('#movieSearch'); if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length); } }, 300); } });
document.addEventListener('input', e => { if (e.target.id === 'bookSearch') { U.bookQ = e.target.value; clearTimeout(window.__bq); window.__bq = setTimeout(() => { render(); const el = $('#bookSearch'); if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length); } }, 300); } });
document.addEventListener('input', e => { if (e.target.id === 'favSearch') { U.favQ = e.target.value; clearTimeout(window.__fq); window.__fq = setTimeout(() => { render(); const el = $('#favSearch'); if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length); } }, 300); } });
document.addEventListener('input', e => { if (e.target.id === 'finSearch') { U.finFilter.q = e.target.value; clearTimeout(window.__fs); window.__fs = setTimeout(() => { render(); const el = $('#finSearch'); if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length); } }, 400); } });
window.onAndroidBack = () => {
  // спершу — віконця поверх усього: редагування категорії, голосове вікно
  if ($('#catEdit')) { closeCatEdit(); return true; }
  if ($('#vcOv') && A.vcCancel) { A.vcCancel(); return true; }
  if (typeof Picker !== 'undefined' && Picker.close()) return true;
  if (typeof closeDayPop === 'function' && closeDayPop()) return true;
  if (Lock.locked) return false;
  if ($('#lock').classList.contains('show')) { A.pinCancel(); return true; }
  if (closeSheet()) return true;
  if (back()) return true;
  if (U.tab !== 'home') { go('home'); return true; }
  return false;
};
window.addEventListener('error', e => console.error(e.message));

/* ---------------- boot ---------------- */
(function boot() {
  $('#fab').innerHTML = ICONS.plus;
  paintIcons();
  if (S._legacyKey) { if (!Keys.has()) Keys.set(S._legacyKey); delete S._legacyKey; save(); } // v1 stored the key in web storage
  applyTheme(); applyFont();
  if (S.settings.pin) Lock.show('unlock');
  render();
  LockNative.sync(); LockNative.ready();
  Dir.load().catch(() => { });
  syncReminders();
  if (S.settings.notif && Bridge && Bridge.notificationsAllowed && !Bridge.notificationsAllowed() && !S.settings.notifAsked) { S.settings.notifAsked = true; save(); ensureNotifPermission(); }
  setInterval(() => { if (!U.stack.length && U.tab === 'home' && !$('#sheetWrap').classList.contains('open')) renderHeader(); }, 60000);
})();

TAB_HEADERS.finance = () => ({ title: 'Фінанси' });
TAB_HEADERS.shop = () => ({ title: 'Покупки', actions: `<button class="icon-btn ${typeof ShopSync !== 'undefined' && ShopSync.on() ? 'sh-on' : ''}" data-a="shareOpen" aria-label="Спільний список">${lic('users', 22)}</button><button class="icon-btn" data-a="shopPaste" aria-label="Вставити список">${ICONS.inbox}</button><button class="icon-btn" data-a="shopShare" aria-label="Надіслати список">${ICONS.share}</button>` });
TAB_HEADERS.more = () => ({ title: 'Ще', actions: `<button class="icon-btn" data-a="settings" aria-label="Налаштування">${ICONS.gear}</button>` });
