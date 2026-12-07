'use strict';
/* =====================================================================
   Плани (завдання) — перенесено з v1 без змін у даних
   ===================================================================== */
const PRIO = { 3: ['Високий', 'var(--red)'], 2: ['Середній', 'var(--amber)'], 1: ['Низький', 'var(--green)'] };
U.planFilter = 'active';

function taskSort(a, b) {
  if (a.done !== b.done) return a.done ? 1 : -1;
  if ((b.prio || 1) !== (a.prio || 1)) return (b.prio || 1) - (a.prio || 1);
  return (a.due || '9999') < (b.due || '9999') ? -1 : 1;
}
function taskRow(t) {
  const tdy = today();
  let due = '';
  if (t.due) {
    const over = !t.done && t.due < tdy;
    const dl = dateLabel(t.due, false);
    due = `<span class="${t.w ? 'wk-due' : 'pill'} ${over ? 'red' : t.due === tdy ? 'blue' : ''}">${over ? 'Прострочено · ' : ''}${t.by ? 'до ' + dl.charAt(0).toLowerCase() + dl.slice(1) : dl}${t.time ? ' · ' + esc(t.time) : ''}</span>`;
  }
  const pr = PRIO[t.prio || 1];
  return `<div class="item row-ic ${t.done ? 'done' : ''}" data-id="${t.id}" data-swr="taskToggle" data-swl="taskDel">
    <span class="ic-sq ic-task">${lic(t.repeat ? 'repeat-2' : t.prio === 3 && !t.w ? 'star' : 'list-todo')}</span>
    <button class="check round ${t.done ? 'on' : ''}" data-a="taskToggle" data-id="${t.id}" aria-label="Виконано"></button>
    <div class="grow" data-a="taskEdit" data-id="${t.id}">
      <div class="title">${esc(t.title)}</div>
      <div class="meta">${t.w ? '' : `<span class="dot" style="background:${pr[1]}"></span>${pr[0]}`}${due ? ' ' + due : ''}${t.repeat ? ` <span class="pill">🔁 ${REPEAT_SHORT[t.repeat]}</span>` : ''}${t.note ? `<span class="ellipsis" style="max-width:100%">${esc(t.note)}</span>` : ''}</div>
    </div></div>`;
}
const CAL_IC = `<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"><rect x="3.5" y="5" width="17" height="15.5" rx="3.5"/><path d="M8 3v4M16 3v4M3.5 10h17"/></svg>`;
/** Updates the calendar button (icon <-> date) and the quick chips from the hidden #tDue value. */
function syncDue() {
  const inp = $('#tDue'), btn = $('#tDueBtn'); if (!inp || !btn) return;
  const v = inp.value;
  const by = ($('#tBy') || {}).value === 'by';
  if (v) { const d = parseYmd(v); btn.innerHTML = `<span>${by ? 'до ' : ''}${d.getDate()} ${MONTHS_GEN[d.getMonth()]}${d.getFullYear() !== new Date().getFullYear() ? ' ' + d.getFullYear() : ''}</span>${lic('calendar-days', 18, 'muted')}`; btn.setAttribute('aria-label', 'Термін: ' + (by ? 'до ' : '') + dateLabel(v)); }
  else { btn.innerHTML = `<span>Без дати</span>${lic('calendar-days', 18, 'muted')}`; btn.setAttribute('aria-label', 'Обрати дату'); }
  btn.classList.toggle('pk-empty', !v);
  const x = $('#tDueX'); if (x) x.style.display = v ? '' : 'none';
}
function taskSheet(id, presetDue) {
  const t = S.tasks.find(x => x.id === id) || { title: '', note: '', prio: 2, due: presetDue || '' };
  openSheet(`
    <h2>${id ? (t.w ? 'Редагувати задачу' : 'Редагувати план') : isWork() ? 'Робоча задача' : 'Новий план'}</h2>
    <div class="field"><input class="input" id="tTitle" maxlength="200" placeholder="Що потрібно зробити?" value="${esc(t.title)}"></div>
    <div class="dt-row">
      <div class="dt-date"><button class="input pick-btn" id="tDueBtn" data-a="pickDue"></button>
        <button class="dt-x" id="tDueX" data-a="dueClear" aria-label="Прибрати дату">${lic('x', 16)}</button></div>
      <input type="date" id="tDue" class="due-hidden" tabindex="-1" aria-hidden="true" data-kind-for="tBy" value="${t.due || ''}">
      <input type="hidden" id="tBy" value="${t.by ? 'by' : 'on'}">
      <div class="dt-time"><input type="time" class="input" id="tTime" value="${t.time || ''}"></div>
    </div>
    ${t.w || (!id && isWork()) ? '' : `<div class="field"><label>Пріоритет</label>${seg('prio', [['1', 'Низький'], ['2', 'Середній'], ['3', 'Високий']], String(t.prio || 2))}</div>`}
    ${t.w || (!id && isWork()) ? '' : repeatChips(t.repeat, 'task')}
    <div class="field"><textarea class="input" id="tNote" maxlength="1000" placeholder="Нотатка (необовʼязково)">${esc(t.note)}</textarea></div>
    ${id ? `<div class="row" style="gap:8px;margin-bottom:10px"><button class="btn ghost grow" data-a="taskToEvent" data-id="${id}">У події</button><button class="btn ghost grow" data-a="taskShare" data-id="${id}">${ICONS.share} Поділитися</button></div>` : ''}
    <div class="btns ${id ? 'two' : ''}">
      ${id ? `<button class="btn danger" data-a="taskDel" data-id="${id}">Видалити</button>` : ''}
      <button class="btn" data-a="taskSave" data-id="${id || ''}">Зберегти</button>
    </div>`, r => { syncDue(); if (!id) setTimeout(() => $('#tTitle', r)?.focus(), 300); });
}
document.addEventListener('change', e => { if (e.target.id === 'tDue') syncDue(); });
/* нагадування: з часом — точно в цей час; лише з датою — о 9:00 того дня */
REMINDER_PROVIDERS.push(() => S.tasks.filter(t => !t.done && t.due && t.due >= today()).flatMap(t => {
  const [h, mi] = (t.time || '09:00').split(':').map(Number), d = parseYmd(t.due); d.setHours(h, mi, 0, 0);
  const ic = t.w ? '💼 ' : '📝 ', note = t.note ? ' · ' + t.note : '';
  if (t.by) { // «до дати»: напередодні о 9:00 і в сам день
    const pre = parseYmd(addDays(t.due, -1)); pre.setHours(9, 0, 0, 0);
    return [{ id: 'task-' + t.id + '-pre', at: pre.getTime(), title: ic + t.title, text: `Завтра крайній термін${t.time ? ' (до ' + t.time + ')' : ''}${note}` },
      { id: 'task-' + t.id, at: d.getTime(), title: ic + t.title, text: `Сьогодні крайній термін${t.time ? ' — до ' + t.time : ''}${note}` }];
  }
  return [{ id: 'task-' + t.id, at: d.getTime(), title: ic + t.title,
    text: t.time ? `${dateLabel(t.due)} о ${t.time}${note}` : `${t.w ? 'Задача' : 'План'} на сьогодні${note}` }];
}));
Object.assign(A, {
  planFilter: d => { U.planFilter = d.v; render(); },
  taskNew: () => taskSheet(),
  taskToggle: d => {
    const t = S.tasks.find(x => x.id === d.id); if (!t) return;
    if (t.repeat && !t.done) { // repeating: mark this time as done and move to the next date
      const tdy = today(); let nx = nextRepeat(t.due || tdy, t.repeat);
      while (nx <= tdy) nx = nextRepeat(nx, t.repeat);
      t.lastDone = tdy; t.count = (t.count || 0) + 1; t.due = nx;
      save(); render(); toast(`Виконано ✓ Наступного разу — ${dateLabel(nx)}`); return;
    }
    t.done = !t.done; t.doneAt = t.done ? Date.now() : 0; save(); render(); toast(t.done ? (t.w ? 'Виконано ✓ Перенесено у «Виконані»' : 'Виконано ✓ Перенесено в архів') : 'Повернуто в роботу');
  },
  taskToEvent: d => {
    const t = S.tasks.find(x => x.id === d.id); if (!t) return;
    const r = $('#sheetBody'), title = ($('#tTitle', r) || {}).value || t.title, due = ($('#tDue', r) || {}).value || t.due;
    const ev = { id: uid(), title: title.trim().slice(0, 200), date: due || today(), time: (($('#tTime', r) || {}).value || t.time || ''),  note: (($('#tNote', r) || {}).value || t.note || '').trim(), important: (+segVal(r, 'prio') || t.prio) === 3, remind: 'day', repeat: t.repeat || '' };
    S.events.push(ev); S.tasks = S.tasks.filter(x => x.id !== t.id); save(); render();
    toast(`📅 Перенесено в події: ${dateLabel(ev.date)} — можна вказати час`); eventSheet(ev.id); ensureNotifPermission();
  },
  taskShare: d => { const t = S.tasks.find(x => x.id === d.id); if (t) shareText(recordText('task', t)); },
  taskEdit: d => taskSheet(d.id),
  dueClear: () => { $('#tDue').value = ''; syncDue(); },
  setDue: d => { $('#tDue').value = d.d === '' ? '' : addDays(today(), +d.d); syncDue(); },
  pickDue: () => { const inp = $('#tDue'); if (inp) Picker.open(inp); },

  taskSave: d => {
    const r = $('#sheetBody'); const title = $('#tTitle', r).value.trim();
    if (!title) return invalid('tTitle', 'Введіть назву');
    const due = $('#tDue', r).value;
    if (due && !isDate(due)) return invalid('tDue', 'Некоректна дата');
    const repeat = repVal(r);
    const time = /^\d\d:\d\d$/.test($('#tTime', r).value) ? $('#tTime', r).value : '';
    const data = { title: title.slice(0, 200), note: $('#tNote', r).value.trim().slice(0, 1000), prio: +segVal(r, 'prio') || 2, due: (repeat || time) && !due ? today() : due, time, repeat };
    data.by = !!data.due && $('#tBy', r).value === 'by'; // «до дати» — крайній термін
    if (d.id) Object.assign(S.tasks.find(x => x.id === d.id), data);
    else S.tasks.unshift({ id: uid(), done: false, created: Date.now(), ...data, ...(isWork() ? { w: true } : {}) });
    save(); closeSheet(); render();
  },
  taskDel: d => { S.tasks = S.tasks.filter(x => x.id !== d.id); save(); closeSheet(); render(); toast('Видалено'); },
  clearDone: async () => {
    const inScope = t => t.done && (isWork() ? t.w : !S.settings.workOn || !t.w);
    const n = S.tasks.filter(inScope).length; if (!n) return;
    if (!await ask({ title: 'Видалити виконані?', text: isWork() ? `${n} ${plural(n, 'задачу', 'задачі', 'задач')} буде видалено.` : `${n} ${plural(n, 'план', 'плани', 'планів')} буде видалено.`, ok: 'Видалити', danger: true })) return;
    S.tasks = S.tasks.filter(t => !inScope(t)); save(); render();
  }
});

/* =====================================================================
   Головна: погода (компактно), сьогодні, швидкі дії, плани
   ===================================================================== */
VIEWS.home = () => isWork() ? workHome() : `
    ${typeof Weather !== 'undefined' ? Weather.mini() : ''}
    ${homePager()}`;
/* «+» adds what the open tab shows: plan, goal or event (for the chosen date) */
FABS.home = () => { if (isWork()) return taskSheet(null, ''); const i = $('#hpager') ? U.hpIdx : 0; if (i === 2) goalSheet(); else if (i === 1) eventSheet(null, U.evDate || today()); else taskSheet(null, U.planDate); };

/* Home: «Цілі на сьогодні» ⇄ «Мої плани» — swipe pager; the tab strip slides with the pages, dots below */
U.hpIdx = U.hpIdx || 0;
U.hpDate = '';   // Цілі: '' = сьогодні
U.planDate = ''; // Плани: '' = усі плани
U.evDate = '';   // Події: '' = сьогодні
U.hpCal = null; // {y, m} when the dropdown calendar is open
/** обраний день вкладки, яка зараз відкрита ('' у Планах = усі) */
const hpSelOf = i => i === 0 ? U.planDate : i === 1 ? (U.evDate || today()) : (U.hpDate || today());
const hpTitle = ds => ds === today() ? 'Сьогодні' : esc(dateLabel(ds));
function homePager() {
  const D = U.hpDate || today(), isT = D === today(), d = parseYmd(D);
  const pend = isT ? Goals.late().length : 0, waitN = isT ? Goals.pending().length : 0;
  const dayLabel = `${d.getDate()} ${MONTHS_GEN[d.getMonth()]}`;
  const DE = U.evDate || today(), evT = DE === today();
  const ev = S.events.filter(e => repeatsOn(e.date, e.repeat, DE)).sort((a, b) => (a.time || '99') < (b.time || '99') ? -1 : 1);
  const bds = typeof Birthdays !== 'undefined' ? Birthdays.upcoming(366).filter(b => b.date === DE || (evT && b.days === 0)) : [];
  const DP = U.planDate;
  // заголовок картки зі стрілочкою, що відкриває календар
  const dayShort = ds => { const x = parseYmd(ds); return `${x.getDate()} ${MONTHS_GEN[x.getMonth()]}`; };
  const pickHead = (title, n, right) => `<div class="lc-head"><div class="row" style="gap:10px"><h2>${title}</h2><span class="lc-cnt">${n}</span></div>
      <button class="lc-date ${U.hpCal ? 'open' : ''}" data-a="hpCal" aria-label="Обрати дату">${esc(right)}<i class="hp-chev"></i></button></div>`;
  const N = 3; U.hpN = N; if (U.hpIdx > N - 1) U.hpIdx = N - 1;
  const evRow = e => `<div class="item row-ic" data-a="eventEdit" data-id="${e.id}"><span class="ic-sq ${e.important ? 'ic-birthday' : 'ic-event'}">${lic(e.important ? 'star' : 'calendar-days')}</span>
      <div class="grow" style="min-width:0"><div class="title">${esc(e.title)}</div>${e.note ? `<div class="meta">${esc(e.note)}</div>` : ''}<div class="meta">${e.time ? esc(e.time) : 'Весь день'}</div></div></div>`;
  const bdRow = b => `<div class="item row-ic" data-a="go" data-page="person" data-id="${b.p.id}"><span class="ic-sq ic-birthday">${lic('gift')}</span>
      <div class="grow" style="min-width:0"><div class="title">День народження: ${esc(b.p.name)}</div><div class="meta">${b.age ? b.age + ' ' + plural(b.age, 'рік', 'роки', 'років') : 'Не забудь привітати'}</div><div class="meta">Весь день</div></div></div>`;
  const shortDay = ds => { const k = diffDays(today(), ds); if (k === 0) return 'Сьогодні'; if (k === 1) return 'Завтра'; if (k === -1) return 'Вчора'; const x = parseYmd(ds); return `${x.getDate()} ${MONTHS_SHORT[x.getMonth()]}`; };
  const sub2 = [DP ? shortDay(DP) : 'Усі плани', shortDay(DE), shortDay(D)];
  const slot = (i, name) => `<button class="hp-slot ${i === U.hpIdx ? 'on' : ''}" data-a="hpSlot" data-i="${i}"><span class="hp-roll" style="transform:translateY(${i === U.hpIdx ? -50 : 0}%)"><span class="hp-l">${name}</span><span class="hp-l">${i === 2 ? name : sub2[i]}</span></span></button>`; // Цілі — без зміни підпису
  const head = n => `<div class="lc-head"><div class="row" style="gap:10px"><h2>${isT ? 'Сьогодні' : esc(dateLabel(D))}</h2><span class="lc-cnt">${n}</span></div>
      <button class="lc-date ${U.hpCal ? 'open' : ''}" data-a="hpCal" aria-label="Обрати дату">${esc(dayLabel)}<i class="hp-chev"></i></button></div>`;
  const mine = S.tasks.filter(t => inMode(t) && !t.done); // виконані — в архіві («Ще»)
  const tasks = !DP ? mine.slice().sort((a, b) => (a.done - b.done) || taskSort(a, b)) : mine.filter(t => t.due === DP).sort((a, b) => (a.done - b.done) || taskSort(a, b));
  const doneN = mine.filter(t => t.done).length;
  const empty = (ic, text, btn) => `<div class="lc-empty"><span class="ic-sq">${lic(ic)}</span><div>${text}</div>${btn || ''}</div>`;
  return `<div class="hp-row"><div class="hp-strip ${U.hpCal ? 'cal-open' : ''}" id="hpStrip"><span class="hp-pill" id="hpPill" style="width:calc((100% - 8px) / ${N});transform:translateX(${U.hpIdx * 100}%)"></span>
      ${slot(0, 'Плани')}${slot(1, `Події${ev.length + bds.length ? ` <i class="hp-badge blue">${ev.length + bds.length}</i>` : ''}`)}${slot(2, `Цілі${pend ? ` <i class="hp-badge">${pend}</i>` : ''}`)}</div>
</div>
    ${U.hpCal ? hpCalHtml(hpSelOf(U.hpIdx)) : ''}
    <div class="hp-dots" id="hpDots">${[...Array(N).keys()].map(i => `<i data-a="hpGo" data-i="${i}" class="${i === U.hpIdx ? 'on' : ''}"></i>`).join('')}</div>
    <div class="hpager" id="hpager">
      <section><div class="card list-card">${pickHead(DP ? hpTitle(DP) : 'Усі плани', tasks.filter(t => !t.done).length, DP ? dayShort(DP) : 'Усі дати')}
        ${tasks.length ? `<div class="lc-rows">${tasks.map(taskRow).join('')}</div>` : empty('list-todo', !DP ? 'Планів поки немає' : `На ${dateLabel(DP).toLowerCase()} планів немає`, `<button class="btn sm" data-a="${!DP ? 'taskNew' : 'hpAddTask'}">Додати план</button>`)}
        ${!DP && archList().length ? `<button class="lc-link" data-a="go" data-page="archive">Архів виконаних (${archList().length})</button>` : ''}</div></section>
      <section><div class="card list-card">${pickHead(hpTitle(DE), ev.length + bds.length, dayShort(DE))}
        ${ev.length + bds.length ? `<div class="lc-rows">${bds.map(bdRow).join('')}${ev.map(evRow).join('')}</div>` : empty('calendar-days', 'Подій на цей день немає', `<button class="btn sm" data-a="eventNew">Додати подію</button>`)}</div></section>
      <section><div class="card list-card">${head(S.goals.length)}
        ${S.goals.length ? `<div class="lc-rows">${S.goals.map(g => goalRow(g, D)).join('')}</div>
        <div class="lc-note ${isT ? (pend ? 'red' : waitN ? 'muted' : 'green') : 'muted'}">${isT ? (waitN ? `${waitN} чекає на сьогодні` : 'На сьогодні все ✓') : `Відмітки за ${dateLabel(D)}`}</div>`
        : empty('target', 'Цілей поки немає', `<button class="btn sm" data-a="goalNew">Додати ціль</button>`)}</div></section></div>`;
}

/* ---------- виконані: згруповані за датою виконання, з часом і пошуком (робочі «Виконані» й архів планів) ---------- */
const doneDay = t => t.doneAt ? ymd(new Date(t.doneAt)) : '';
const doneTime = t => { if (!t.doneAt) return ''; const d = new Date(t.doneAt); return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0'); };
const dayHead = ds => { if (!ds) return 'Раніше'; const k = diffDays(ds, today()); if (k === 0) return 'Сьогодні'; if (k === 1) return 'Вчора'; const d = parseYmd(ds);
  return `${d.getDate()} ${MONTHS_GEN[d.getMonth()]}${d.getFullYear() !== new Date().getFullYear() ? ' ' + d.getFullYear() : ''}`; };
/** пошук: за назвою, нотаткою або датою («7 груд», «07.12», «вчора») */
function doneMatch(t, q) {
  if (!q) return true; q = q.toLowerCase().trim();
  const ds = doneDay(t), hay = [t.title, t.note, dayHead(ds), ds ? ds.split('-').reverse().join('.') : '', t.due ? dateLabel(t.due) : ''].join(' ').toLowerCase();
  return q.split(/\s+/).every(w => hay.includes(w));
}
function doneRow(t) {
  return `<div class="item row-ic done-row" data-id="${t.id}" data-swr="taskToggle" data-swl="taskDel">
    <span class="ic-sq ic-task">${lic('circle-check')}</span>
    <button class="check round on" data-a="taskToggle" data-id="${t.id}" aria-label="Повернути в роботу"></button>
    <div class="grow" data-a="taskEdit" data-id="${t.id}"><div class="title">${esc(t.title)}</div>
      <div class="meta">${t.doneAt ? `Виконано ${dayHead(doneDay(t)).toLowerCase() === 'сьогодні' || dayHead(doneDay(t)) === 'Вчора' ? dayHead(doneDay(t)).toLowerCase() : dayHead(doneDay(t))} о ${doneTime(t)}` : 'Виконано'}${t.note ? `<span class="ellipsis" style="max-width:100%">${esc(t.note)}</span>` : ''}</div></div></div>`;
}
/** список виконаних з пошуком; qId — id поля пошуку */
function doneListHtml(list, q, qId, emptyText) {
  const found = list.filter(t => doneMatch(t, q)).sort((a, b) => (b.doneAt || 0) - (a.doneAt || 0));
  const groups = []; found.forEach(t => { const k = doneDay(t); const g = groups.find(x => x.k === k); if (g) g.items.push(t); else groups.push({ k, items: [t] }); });
  return `<label class="field search-f">${lic('search', 20)}<input class="input" id="${qId}" placeholder="Пошук за назвою або датою" value="${esc(q || '')}" autocomplete="off"></label>
    ${groups.length ? groups.map(g => `<div class="done-day">${esc(dayHead(g.k))}<span>${g.items.length}</span></div><div class="card list-card done-card"><div class="lc-rows">${g.items.map(doneRow).join('')}</div></div>`).join('')
      + (!q ? `<button class="lc-link done-clear" data-a="clearDone">Видалити всі виконані (${list.length})</button>` : '')
      : `<div class="card list-card"><div class="lc-empty"><span class="ic-sq">${lic(q ? 'search' : 'circle-check')}</span><div>${q ? 'Нічого не знайдено' : emptyText}</div></div></div>`}`;
}
document.addEventListener('input', e => {
  const id = e.target.id; if (id !== 'wkDoneQ' && id !== 'archQ') return;
  U[id] = e.target.value; clearTimeout(window.__dq);
  window.__dq = setTimeout(() => { render(); const el = $('#' + id); if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length); } }, 300);
});

/** Робочий режим: перемикач «Мої задачі ⇄ Виконані»; відмічена задача переходить у виконані */
U.wkTab = U.wkTab || 'open';
function workHome() {
  const all = S.tasks.filter(t => t.w), open = all.filter(t => !t.done).sort(taskSort), done = all.filter(t => t.done);
  const tab = U.wkTab === 'done' ? 'done' : 'open';
  const btn = (v, l, n) => `<button data-a="wkTab" data-v="${v}" class="${tab === v ? 'on' : ''}">${l}${n ? `<span class="seg-n">${n}</span>` : ''}</button>`;
  return `<div class="wk-sticky"><div class="seg shop-modes wk-tabs">${btn('open', 'Мої задачі', open.length)}${btn('done', 'Виконані', 0)}</div></div>
    ${tab === 'done' ? doneListHtml(done, U.wkDoneQ, 'wkDoneQ', 'Виконаних поки немає') : `<div class="card list-card wk-card">
    ${all.length ? `<div class="wk-prog-w">${progressBar(done.length / all.length * 100)}<div class="small muted">${done.length} з ${all.length} виконано</div></div>` : ''}
    ${open.length ? `<div class="lc-rows">${open.map(taskRow).join('')}</div>`
      : `<div class="lc-empty"><span class="ic-sq">${lic(all.length ? 'circle-check' : 'briefcase')}</span><div>${all.length ? 'Усе виконано ✓' : 'Робочих задач поки немає'}</div><button class="btn sm" data-a="taskNew">Додати задачу</button></div>`}</div>`}`;
}
A.wkTab = d => { if (U.wkTab === d.v) return; U.wkTab = d.v; render(); };

/* ---------- архів планів (у «Ще»): виконані особисті плани ---------- */
const archList = () => S.tasks.filter(t => t.done && (!S.settings.workOn || !t.w));
PAGES.archive = () => ({ title: 'Архів планів', html: doneListHtml(archList(), U.archQ, 'archQ', 'Тут будуть виконані плани — на головній вони не заважатимуть') });
function hpCalHtml(sel) {
  const { y, m } = U.hpCal, first = new Date(y, m, 1), start = (first.getDay() + 6) % 7, days = new Date(y, m + 1, 0).getDate(), tdy = today();
  let cells = ''; for (let i = 0; i < start; i++) cells += '<span></span>';
  for (let dd = 1; dd <= days; dd++) { const ds = ymd(new Date(y, m, dd)); cells += `<button data-a="hpPick" data-d="${ds}" class="${ds === sel ? 'sel' : ''} ${ds === tdy ? 'tdy' : ''}">${dd}</button>`; }
  return `<div class="card hp-cal"><div class="row between"><button class="nav-btn sm" data-a="hpCalNav" data-d="-1">‹</button><b>${MONTHS[m]} ${y}</b><button class="nav-btn sm" data-a="hpCalNav" data-d="1">›</button></div>
    <div class="hp-cal-g">${['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Нд'].map(w => `<span class="muted">${w}</span>`).join('')}${cells}</div>
    ${U.hpIdx === 0 ? (sel ? `<button class="chip card-bg" style="margin-top:8px" data-a="hpPick" data-d="">Усі плани</button>` : '')
      : sel !== tdy ? `<button class="chip card-bg" style="margin-top:8px" data-a="hpPick" data-d="${tdy}">Сьогодні</button>` : ''}</div>`;
}
let hpLastK = null;
function hpSync(idx) {
  const pg = $('#hpager'); if (!pg) return;
  const x = Math.max(0, Math.min((U.hpN || 2) - 1, idx === undefined ? pg.scrollLeft / pg.clientWidth : idx)), k = Math.round(x);
  const pill = $('#hpPill'); if (pill) pill.style.transform = `translateX(${x * 100}%)`;
  $$('#hpStrip .hp-slot').forEach((el, i) => { const t = Math.max(0, 1 - Math.abs(x - i)); el.firstChild.style.transform = `translateY(${-t * 50}%)`; el.classList.toggle('on', i === k); });
  $$('.hp-dots i').forEach((d, i) => d.classList.toggle('on', i === k));
  if (hpLastK !== null && k !== hpLastK && typeof haptic === 'function') haptic('tick');
  hpLastK = k;
}
function hpFit(k) {
  const pg = $('#hpager'); if (!pg) return;
  const secs = pg.children; if (!secs[k]) return;
  const h = secs[k].offsetHeight, tb = $('.tabbar'), top = pg.getBoundingClientRect().top + window.scrollY;
  const extra = Math.max(0, Math.round(window.innerHeight - (tb ? tb.offsetHeight : 0) - top - h));
  pg.style.height = (h + extra) + 'px'; pg.style.marginBottom = -extra + 'px';
}
AFTER_RENDER.push(() => {
  const pg = $('#hpager'); if (!pg) return;
  pg.scrollLeft = U.hpIdx * pg.clientWidth; hpLastK = null; hpSync(U.hpIdx); hpFit(U.hpIdx);
  let t = 0;
  let moving = false;
  pg.addEventListener('scroll', () => {
    // while the finger moves, the pager is as tall as the taller page — no height jumps mid-swipe
    if (!moving) { moving = true; const h = Math.max(...[...pg.children].map(x => x.offsetHeight), pg.offsetHeight); const ex = parseFloat(pg.style.marginBottom) || 0; pg.style.marginBottom = (ex - (h - pg.offsetHeight)) + 'px'; pg.style.height = h + 'px'; }
    hpSync(); clearTimeout(t);
    t = setTimeout(() => { moving = false; const k = Math.round(pg.scrollLeft / pg.clientWidth); if (k !== U.hpIdx) U.hpIdx = k; hpSync(k); hpFit(k); }, 120);
  }, { passive: true });
});
Object.assign(A, {
  hpSlot: d => { if (+d.i !== U.hpIdx) A.hpGo(d); },
  hpCal: () => { if (U.hpCal) U.hpCal = null; else { const d = parseYmd(hpSelOf(U.hpIdx) || today()); U.hpCal = { y: d.getFullYear(), m: d.getMonth() }; } render(); },
  hpCalNav: d => { let { y, m } = U.hpCal; m += +d.d; if (m < 0) { m = 11; y--; } if (m > 11) { m = 0; y++; } U.hpCal = { y, m }; render(); },
  hpPick: d => {
    if (U.hpIdx === 0) U.planDate = d.d || ''; // «Усі плани» у календарі — знову всі
    else if (U.hpIdx === 1) U.evDate = d.d === today() ? '' : d.d;
    else U.hpDate = d.d === today() ? '' : d.d;
    U.hpCal = null; render();
  },
  hpAddTask: () => taskSheet(null, U.planDate)
});
A.addChooser = () => {
  const row = (ic, cls, label, attrs) => `<button class="ch-row" ${attrs}><span class="ic-sq ${cls}">${lic(ic)}</span><span class="grow">${label}</span>${lic('chevron-right', 20, 'muted')}</button>`;
  openSheet(`<h2>Що додамо?</h2><div class="ch-list">
    ${row('arrow-up-right', 'ic-money', 'Витрата', 'data-a="txNew" data-type="exp"')}${row('list-todo', 'ic-task', 'План', 'data-a="taskNew"')}
    ${row('calendar-days', 'ic-birthday', 'Подія', 'data-a="eventNew"')}${row('shopping-bag', 'ic-wish', 'Хотілки', 'data-a="wishNew"')}</div>`, () => $('#sheetWrap').classList.add('as-modal'));
};
A.hpGo = d => { const pg = $('#hpager'); if (!pg) return; U.hpIdx = +d.i; pg.scrollTo({ left: U.hpIdx * pg.clientWidth, behavior: 'smooth' }); };
