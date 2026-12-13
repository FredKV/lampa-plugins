const { chromium } = require('playwright');
const path = require('path');
const URL = 'file://' + path.resolve(__dirname, '../app/src/main/assets/www/index.html');
const shots = process.env.SHOTS_DIR || require('os').tmpdir() + '/';
let fails = 0; const ok = (c, m) => { console.log((c ? '  ✓ ' : '  ✗ ') + m); if (!c) fails++; };
// finger swipe on the calendar (dx < 0 = next)
const swipe = (page, dx) => page.evaluate(dx => {
  const el = document.querySelector('.wlist, .mgrid-card'), r = el.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + 40;
  const t = (cx) => new Touch({ identifier: 1, target: el, clientX: cx, clientY: y });
  el.dispatchEvent(new TouchEvent('touchstart', { bubbles: true, touches: [t(x)], changedTouches: [t(x)] }));
  el.dispatchEvent(new TouchEvent('touchend', { bubbles: true, touches: [], changedTouches: [t(x + dx)] }));
}, dx);
const addDaysN = (s, n) => { const x = new Date(s + 'T12:00:00'); x.setDate(x.getDate() + n); return x.toISOString().slice(0, 10); };
const d = n => { const x = new Date(); x.setDate(x.getDate() + n); return x.toISOString().slice(0, 10); };

const weather = { current: { time: new Date().toISOString().slice(0, 13) + ':00', temperature_2m: 3.4, apparent_temperature: -1.2, relative_humidity_2m: 81, precipitation: 0.2, weather_code: 61, wind_speed_10m: 5.3, is_day: 1 },
  hourly: { time: [...Array(48)].map((_, i) => { const t = new Date(); t.setMinutes(0,0,0); t.setHours(t.getHours() + i); return new Date(t - t.getTimezoneOffset()*60000).toISOString().slice(0,16); }), temperature_2m: [...Array(48)].map((_, i) => 3 + Math.sin(i / 4) * 3), precipitation_probability: [...Array(48)].map((_, i) => (i * 7) % 90), weather_code: [...Array(48)].map((_, i) => [0, 2, 3, 61][i % 4]) },
  daily: { time: [...Array(7)].map((_, i) => d(i)), weather_code: [61, 3, 0, 2, 71, 95, 1], temperature_2m_max: [5, 6, 8, 4, 1, 7, 9], temperature_2m_min: [0, 1, 2, -1, -4, 2, 3], precipitation_probability_max: [80, 20, 0, 10, 60, 70, 5], precipitation_sum: [3, 0, 0, 0, 2, 5, 0], wind_speed_10m_max: [6, 4, 3, 5, 7, 9, 2] } };
const storeFx = JSON.parse(require('fs').readFileSync(path.join(__dirname, 'fixtures/stores-borscht-kyiv.json'), 'utf8')).responses;
const geminiRecipe = { candidates: [{ content: { parts: [{ text: JSON.stringify({ dish: 'Сирники', servings: 2, time: '~30 хв', ingredients: [
  { name: 'Сир кисломолочний', qty: 400, unit: 'г', grams: 400, count: 0, query: 'сир кисломолочний', must: ['сир', 'кисломол'], exclude: ['глазур'], pantry: false },
  { name: 'Сіль', qty: 0, unit: 'за смаком', grams: 0, count: 0, query: 'сіль', must: ['сіл'], exclude: [], pantry: true }], steps: ['Змішати', 'Обсмажити'] }) }] } }] };
const geminiPrices = { candidates: [{ content: { parts: [{ text: '```json\n' + JSON.stringify({ product: 'Apple AirPods Pro 2', offers: [
  { store: 'Rozetka', title: 'Навушники Apple AirPods Pro 2', url: 'https://rozetka.com.ua/apple_airpods_pro_2/p1/', price: 8999, delivery: null, inStock: true, image: null },
  { store: 'Comfy', title: 'Apple AirPods Pro 2 USB-C', url: 'https://comfy.ua/airpods-pro-2.html', price: 8799, delivery: 99, inStock: true },
  { store: 'Фейк Шоп', title: 'Вигаданий', url: 'https://fake-shop.example/x', price: 5000, delivery: 0 },
  { store: 'Allo', title: 'AirPods Pro 2', url: 'https://allo.ua/ua/airpods-pro-2', price: 9199, delivery: 0, inStock: null } ] }) + '\n```' }] },
  groundingMetadata: { groundingChunks: [{ web: { uri: 'https://vertexaisearch.cloud.google.com/x1', title: 'rozetka.com.ua' } }, { web: { uri: 'https://v/x2', title: 'comfy.ua' } }, { web: { uri: 'https://v/x3', title: 'allo.ua' } }] } }] };


// drives the custom wheel picker like a user: open → scroll the wheels → «Готово»
async function pickDate(p, id, v) {
  await p.click(`.pick-btn[data-for="${id}"]`); await p.waitForTimeout(350);
  const [y, m, d] = v.split('-').map(Number);
  const roll = async (wid, i) => { await p.evaluate(([w, k]) => { const el = document.getElementById(w); el.scrollTop = k * 44; el.dispatchEvent(new Event('scroll')); }, [wid, i]); await p.waitForTimeout(220); };
  await roll('pkY', await p.evaluate(y => y - Picker.st.y0, y)); await roll('pkM', m - 1); await roll('pkD', d - 1);
  await p.click('[data-a=pickDone]'); await p.waitForTimeout(300);
}
(async () => {
  const b = await chromium.launch();
  const ctx = await b.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 1 });
  const p = await ctx.newPage();
  const errs = []; p.on('pageerror', e => errs.push(e.message)); p.on('console', m => m.type() === 'error' && !/Failed to load resource/.test(m.text()) && errs.push(m.text()));
  await p.route('**/api.open-meteo.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(weather) }));
  await p.route('**/geocoding-api.open-meteo.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ results: [{ name: 'Львів', latitude: 49.84, longitude: 24.03, country: 'Україна', admin1: 'Львівська область' }] }) }));
  await p.route('**/generativelanguage.googleapis.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(geminiRecipe) }));
  for (const host of ['stores-api.zakaz.ua', 'sf-ecom-api.silpo.ua', 'www.atbmarket.com']) await p.route(`https://${host}/**`, r => {
    const x = storeFx[r.request().url()];
    if (!x) return r.fulfill({ status: 404, body: '' });
    r.fulfill({ status: x.status, headers: { 'access-control-allow-origin': '*' }, contentType: host.includes('atb') ? 'text/html' : 'application/json', body: typeof x.body === 'string' ? x.body : JSON.stringify(x.body) });
  });
  await p.route('**/google.com/s2/**', r => r.fulfill({ status: 404 }));

  console.log('1. Міграція v1 → v3');
  await p.goto(URL);
  await p.evaluate(dd => {
    localStorage.clear();
    localStorage.setItem('planer.v1', JSON.stringify({ tasks: [{ id: 'a', title: 'Оплатити інтернет', prio: 3, due: dd[0], done: false }, { id: 'c', title: 'Прибрати', prio: 1, done: true }],
      events: [{ id: 'e1', title: 'Стоматолог', date: dd[0], time: '10:30', important: false }],
      tx: [{ id: 't1', type: 'inc', amount: 32000, cat: 'salary', date: dd[0] }, { id: 't2', type: 'exp', amount: 1450.5, cat: 'food', note: 'Сільпо', date: dd[0] }, { id: 't3', type: 'exp', amount: 500, cat: 'home', date: dd[1] }],
      shop: [{ id: 's1', name: 'Молоко', qty: '1 л', price: 42, dish: 'Інше', bought: false }], dishes: [], settings: { apiKey: 'AIzaLegacyKey1234567890', model: 'gemini-2.5-flash', theme: 'light', name: 'Таня' } }));
    localStorage.setItem('planer.tab', 'plans');
  }, [d(0), d(-1)]);
  await p.reload(); await p.waitForTimeout(300);
  const st = await p.evaluate(() => ({ v: S.v, cc: S.customCats, pay: S.tx.map(t => t.pay), key: S.settings.apiKey, dev: localStorage.getItem('tanichka.devkey'), bak: !!localStorage.getItem('planer.v1.backup.v1'), tasks: S.tasks.length, tab: U.tab, legacy: S._legacyKey }));
  ok(st.v === 3, 'схема v3'); ok(st.cc.some(c => c.id === 'home' && c.name === 'Дім'), 'стара категорія «Дім» збережена як власна');
  ok(st.pay.every(x => x === 'card'), 'спосіб оплати проставлено'); ok(!st.key && st.dev === 'AIzaLegacyKey1234567890' && !st.legacy, 'ключ перенесено з даних у захищене сховище');
  ok(st.bak, 'резервна копія v1 створена'); ok(st.tasks === 2 && st.tab === 'home', 'плани збережені, стара вкладка → Головна');
  await p.screenshot({ path: shots + '01-home.png' });
  // v2 → v3: kitchen history becomes saved recipes, product price favourites dropped (kept in backup)
  await p.evaluate(() => {
    const raw = JSON.parse(localStorage.getItem('planer.v1')); raw.v = 2;
    raw.dishes = [{ id: 'k1', dish: 'Борщ український', servings: 4, items: [{ name: 'Буряк', amount: '2 шт', buy: 'x', price: 25, have: false }, { name: 'Сметана', amount: '200 г', price: 45 }], steps: ['Варити'] }];
    raw.prices = { history: [{ q: 'AirPods' }], favs: [{ id: 'f', q: 'AirPods' }] };
    raw.recipes = undefined; localStorage.setItem('planer.v1', JSON.stringify(raw));
  });
  await p.reload(); await p.waitForTimeout(300);
  const m3 = await p.evaluate(() => ({ v: S.v, r: S.recipes, favs: S.prices.favs, bak: !!localStorage.getItem('planer.v1.backup.v2'), dishes: S.dishes }));
  ok(m3.v === 3 && m3.r.length === 1 && m3.r[0].ingredients[1].grams === 200 && m3.r[0].ingredients[0].count === 2, 'історія кухні → збережені рецепти');
  ok(!m3.favs && !m3.dishes && m3.bak, 'старий пошук товарів прибрано, резервна копія v2 є');

  console.log('2. Фінанси');
  await p.click('[data-tab=finance]'); await p.waitForTimeout(150);
  ok(await p.locator('.donut').count() === 1, 'діаграма категорій'); ok(await p.locator('.bars').count() === 1, 'порівняння місяців');
  const fs1 = await p.evaluate(() => { const c = $('.fin-sum'); return c ? { h: c.getBoundingClientRect().height, txt: c.textContent } : null; });
  ok(fs1 && fs1.h < 230 && /Баланс/.test(fs1.txt) && /Доходи/.test(fs1.txt) && /Витрати/.test(fs1.txt) && /Відкладено/.test(fs1.txt) && !(await p.locator('#view .mono').count()), `компактний підсумок фінансів (${fs1 && Math.round(fs1.h)}px)`);
  await p.screenshot({ path: shots + '02-finance.png', fullPage: true });
  await p.click('[data-a=useg][data-val=budget]'); await p.waitForTimeout(100);
  await p.evaluate(() => $$('details.fold').forEach(d => d.open = true)); await p.click('[data-a=budCat][data-cat=cafe]'); await p.fill('#askNum', '2000'); await p.click('[data-a=askNumOk]'); await p.waitForTimeout(350);
  ok(await p.evaluate(() => S.budget.cats.cafe === 2000), 'ліміт «Кафе» 2000');
  await p.click('#fab:not(.hidden)'); await p.waitForTimeout(350);
  await p.fill('#xAmount', '1700'); await p.click('[data-a=pickCat][data-cat=cafe]'); await p.click('[data-a=seg][data-group=pay][data-val=cash]');
  await p.click('[data-a=txSave]'); await p.waitForTimeout(900);
  const t1 = await p.textContent('#toast'); ok(/85% ліміту/.test(t1), 'попередження бюджету: ' + t1);
  ok(await p.evaluate(() => S.tx.some(t => t.cat === 'cafe' && t.pay === 'cash')), 'витрата готівкою збережена');
  await p.click('#fab:not(.hidden)'); await p.waitForTimeout(350); await p.fill('#xAmount', '-5'); await p.click('[data-a=txSave]'); await p.waitForTimeout(100);
  ok(await p.evaluate(() => $('#sheetWrap').classList.contains('open')), 'відʼємна сума не пройшла валідацію');
  await p.evaluate(() => closeSheet());
  await p.screenshot({ path: shots + '03-budget.png', fullPage: true });
  await p.click('[data-a=catNew]'); await p.waitForTimeout(350); await p.fill('#ncName', 'Тварини'); await p.click('[data-a=catSave]'); await p.waitForTimeout(150);
  ok(await p.evaluate(() => Fin.cats('exp').some(c => c[2] === 'Тварини')), 'власна категорія створена');

  console.log('3. Календар + цикл');
  await p.evaluate(dd => { S.cycle.periods = [{ id: 'p1', start: dd[0], end: dd[1] }, { id: 'p2', start: dd[2], end: dd[3] }, { id: 'p3', start: dd[4], end: dd[5] }]; save(); }, [d(-88), d(-84), d(-60), d(-56), d(-31), d(-27)]);
  const cs = await p.evaluate(() => ({ avg: Cycle.avgCycle(), per: Cycle.avgPeriod(), next: Cycle.next(), reg: Cycle.regularity(), m: Cycle.map() }));
  ok(cs.avg === 29 && cs.per === 5, `сер. цикл ${cs.avg}, менстр. ${cs.per}`);
  ok(cs.next.date === d(-2) && cs.next.late === 2, 'прогноз наступної + затримка 2 дні');
  ok(cs.reg && cs.reg.label === 'Регулярний', 'регулярність: ' + (cs.reg && cs.reg.label));
  ok(Object.values(cs.m).includes('ovulation') && Object.values(cs.m).includes('fertile'), 'овуляція та фертильне вікно на календарі');
  await p.click('[data-tab=calendar]'); await p.waitForTimeout(150);
  await p.evaluate(() => { U.calView = 'month'; render(); });
  const grid = await p.evaluate(() => ({ head: $$('.mh').map(x => x.textContent).join(','), cells: $$('.mcell').length, today: $$('.mcell.today').length, we: $$('.mcell.we').length, w: $('.mcell').getBoundingClientRect().width, h: $('.mcell').getBoundingClientRect().height, line: !!$('.mcell.today .mline') }));
  ok(grid.head === 'Пн,Вт,Ср,Чт,Пт,Сб,Нд' && grid.cells % 7 === 0 && grid.today === 1 && grid.we === grid.cells / 7 * 2, `сітка: ${grid.cells} клітинок, тиждень з понеділка, вихідні виділені`);
  ok(grid.w >= 40 && Math.round(grid.h) >= 82 && grid.line, `клітинки за макетом (≥82px) з назвами справ (${Math.round(grid.w)}×${Math.round(grid.h)})`);
  await p.click('[data-a=calView][data-v=week]'); await p.waitForTimeout(150);
  const wk = await p.evaluate(() => ({ days: $$('.wday').length, strip: $$('.wstrip button').length, txt: $('.wday.today') && $('.wday.today').textContent }));
  ok(wk.days === 7 && wk.strip === 0 && /Стоматолог/.test(wk.txt), 'перемикач «Тиждень»: картка з 7 днями і справами (дизайн Figma, без смужки)');
  ok(await p.locator('#top [data-a=calNav]').count() === 2, 'у шапці стрілки ‹ › (дизайн Figma)');
  await swipe(p, -150); await p.waitForTimeout(100);
  ok(await p.evaluate(() => U.calWeek === addDays(mondayOf(today()), 7) && !!$('.wlist.swap-r')), 'свайп ← — тиждень вперед з анімацією');
  await p.evaluate(() => { U.calSel = today(); U.cal = { y: new Date().getFullYear(), m: new Date().getMonth() }; U.calWeek = mondayOf(today()); render(); }); await p.click('[data-a=calView][data-v=month]'); await p.waitForTimeout(400);
  await p.click('.mcell.today'); await p.waitForTimeout(350);
  const pop = await p.evaluate(() => { const el = $('#dayPop'); if (!el) return null; const r = el.getBoundingClientRect(), c = $('.mcell.today').getBoundingClientRect(); return { txt: el.textContent, above: r.bottom <= c.top + 1 || r.top >= c.bottom - 1, inView: r.left >= 0 && r.right <= innerWidth && r.top >= 0 }; });
  ok(pop && /10:30 Стоматолог/.test(pop.txt) && pop.above && pop.inView, 'натискання на дату → спливаюча картка з повним текстом над/під днем');
  await p.screenshot({ path: shots + '04b-daypop.png' });
  await p.click('#dayPopBg', { position: { x: 10, y: 10 } }); await p.waitForTimeout(100);
  await p.click('.mcell.other >> nth=0'); await p.waitForTimeout(250);
  ok(await p.evaluate(() => !!$('#dayPop') && !$('#sheetWrap').classList.contains('open')), 'день сусіднього місяця — така сама спливаюча картка');
  await p.click('#dayPopBg', { position: { x: 10, y: 10 } }); await p.waitForTimeout(100);
  await p.click('.mcell.today'); await p.waitForTimeout(250);
  ok(await p.locator('#dayPop [data-a=popOpen]').count() === 0 && await p.locator('#dayPop [data-a=cycStart]').count() === 0, 'у спливаючій картці немає «Відкрити ›» і кнопок циклу');
  await p.click('#dayPopBg', { position: { x: 10, y: 10 } }); await p.waitForTimeout(100);
  // у неділю майбутніх днів у цьому тижні немає — тоді беремо наступний тиждень
  await p.evaluate(() => { A.calView({ v: 'week' }); if (!$('.wday:not(.today) .wempty')) { U.calWeek = addDays(mondayOf(today()), 7); render(); } }); await p.waitForTimeout(400);
  await p.click('.wday:not(.today) .wempty >> nth=0'); await p.waitForTimeout(250);
  ok(await p.evaluate(() => !!$('#dayPop') && !$('#sheetWrap').classList.contains('open')), 'тиждень: «+ додати» відкриває таку саму спливаючу картку');
  await p.click('#dayPopBg', { position: { x: 10, y: 10 } }); await p.waitForTimeout(100);
  await p.evaluate(() => { A.calView({ v: 'month' }); A.cycStart({ d: today() }); }); await p.waitForTimeout(400);
  ok(await p.evaluate(() => !!Cycle.ongoing() && !!$('.mcell.today .cdrop')), 'дні менструації позначено краплинкою');
  const m0 = await p.evaluate(() => U.cal.m); await swipe(p, -150); await p.waitForTimeout(100);
  ok(await p.evaluate(m => U.cal.m === (m + 1) % 12, m0), 'свайп — наступний місяць');
  await swipe(p, 150); await p.waitForTimeout(100);
  ok(await p.evaluate(m => U.cal.m === m, m0), 'свайп → — попередній місяць');
  await p.evaluate(() => { U.calSel = today(); U.cal = { y: new Date().getFullYear(), m: new Date().getMonth() }; U.calWeek = mondayOf(today()); render(); }); await p.waitForTimeout(100);
  ok(await p.evaluate(() => U.cal.m === new Date().getMonth() && U.calSel === today()), 'повернення до сьогодні');
  ok(await p.evaluate(() => Cycle.validate(today(), addDays(today(), -3), null) !== ''), 'валідація: кінець раніше початку');
  await p.screenshot({ path: shots + '04-calendar.png', fullPage: true });
  await p.evaluate(() => navigate('cycle')); await p.waitForTimeout(150);
  await p.screenshot({ path: shots + '05-cycle.png', fullPage: true });
  const rem = await p.evaluate(() => REMINDER_PROVIDERS.flatMap(f => f()).map(r => r.id));
  ok(true, 'нагадування: ' + rem.join(', '));

  console.log('4. Дні народження');
  await p.evaluate(() => { U.stack = []; navigate('birthdays'); }); await p.waitForTimeout(100);
  await p.click('#fab:not(.hidden)'); await p.waitForTimeout(350);
  await p.fill('#pName', 'Мама'); await pickDate(p, 'pDate', d(5).replace(/^\d{4}/, '1968'));
  await p.click('[data-a=personSave]'); await p.waitForTimeout(200);
  const per = await p.evaluate(() => { const x = S.people[0]; return { age: Birthdays.currentAge(x), next: Birthdays.next(x), up: Birthdays.upcoming()[0].days }; });
  ok(per.up === 5, 'зворотний відлік 5 днів'); ok(per.age === new Date().getFullYear() - 1968 - 1 || per.age === new Date().getFullYear() - 1968, 'вік ' + per.age);
  const pv = await p.evaluate(() => $('#view').textContent);
  ok(!/Бюджет на подарунок/.test(pv) && !/Нагадаю за 2 тижні/.test(pv), 'сторінка людини: без бюджету і рядка про нагадування');
  await p.click('#fab:not(.hidden)'); await p.waitForTimeout(350);
  await p.route('**/example.com/scarf', r => r.fulfill({ status: 200, contentType: 'text/html', headers: { 'access-control-allow-origin': '*' }, body: '<html><head><meta property="og:title" content="Шарф вовняний | Магазин"><meta property="og:image" content="https://example.com/scarf.jpg"><script type="application/ld+json">{"@context":"https://schema.org","@type":"Product","name":"Шарф","offers":{"@type":"Offer","price":"1149.50","priceCurrency":"UAH"}}</script></head></html>' }));
  await p.route('**/example.com/scarf.jpg', r => r.fulfill({ status: 200, contentType: 'image/jpeg', headers: { 'access-control-allow-origin': '*' }, path: path.join(__dirname, 'fixtures', 'product.jpg') }));
  const gtop = await p.evaluate(() => ({ cam: !!$('#sheetBody .sheet-top [data-a=giftPhotoPick]'), sh: !!$('#sheetBody .sheet-top [data-a=giftShare]'), urlField: !!$('#sheetBody input#gUrl:not([type=hidden])') }));
  ok(gtop.cam && gtop.sh && !gtop.urlField, 'подарунок: фото і «поділитися» — значки біля хрестика, посилання не займає поле');
  await p.fill('#gTitle', 'Шарф');
  await p.click('[data-a=giftLinkAdd]'); await p.fill('#gUrlIn', 'not a url'); await p.click('[data-a=giftSave]'); await p.waitForTimeout(100);
  ok(await p.evaluate(() => S.people[0].gifts.length === 0), 'валідація посилання');
  await p.fill('#gUrlIn', 'Дивись: https://example.com/scarf'); await p.waitForTimeout(2000); // без кліку деінде
  const gl = await p.evaluate(() => ({ chip: ($('#gLink .chip') || {}).textContent || '', url: $('#gUrl').value, ph: photoVal($('#sheetBody')), thumb: !!$('#gThumb img'), price: $('#gPrice').value }));
  ok(gl.price === '1149.5', 'ціна підтягнулась зі сторінки товару (дані товару): ' + gl.price);
  ok(/Посилання/.test(gl.chip) && gl.url === 'https://example.com/scarf' && !/example/.test(gl.chip), 'вставлене посилання стає словом «Посилання»: ' + gl.chip);
  ok(gl.ph && gl.thumb, 'фото подарунка підтягнулось зі сторінки за посиланням');
  const card = await p.evaluate(async () => { const pr = S.people[0]; const u = await giftCard({ title: 'Шарф вовняний', price: 1200, note: 'сірий', url: 'x', photo: photoVal($('#sheetBody')), who: 'для Мами · ДН 11 грудня' }); return u.slice(0, 23) + u.length; });
  ok(/^data:image\/jpeg/.test(card) && +card.slice(23) > 20000, 'картка «поділитися»: картинка з фото, назвою, ціною ' + card.slice(0, 30));
  ok(!(await p.evaluate(() => !!$('#sheetBody [data-group=gStatus]'))), 'у вікні подарунка немає вибору статусу');
  await p.click('[data-a=giftSave]'); await p.waitForTimeout(400);
  const g = await p.evaluate(() => { const gg = S.people[0].gifts[0]; return { t: gg.title, url: gg.url, ph: !!gg.photo, price: gg.price }; });
  ok(g.t === 'Шарф' && g.url === 'https://example.com/scarf' && g.ph && g.price === 1149.5, 'подарунок збережено з посиланням, фото і ціною ' + JSON.stringify(g));
  await p.screenshot({ path: shots + '06-person.png', fullPage: true });
  await p.evaluate(() => { U.tab = 'calendar'; U.stack = []; U.calSel = Birthdays.next(S.people[0]); const dt = parseYmd(U.calSel); U.cal = { y: dt.getFullYear(), m: dt.getMonth() }; U.calView = 'month'; render(); });
  ok(await p.locator('.mcell .mline.bd:has-text("Мама")').count() > 0, 'ДН видно в календарі (мітка в сітці місяця)');
  await p.evaluate(() => { U.calView = 'week'; render(); });

  console.log('5. Погода');
  await p.evaluate(() => navigate('weather')); await p.waitForTimeout(100);
  await p.fill('#wCity', 'Львів'); await p.click('[data-a=wSearch]'); await p.waitForTimeout(300);
  await p.click('[data-a=wPick]'); await p.waitForTimeout(400);
  ok(await p.locator('.wb-temp').count() === 1, 'поточна погода'); ok(await p.locator('.wb-stats > div').count() === 3, 'вітер · вологість · схід (Figma)'); ok(await p.locator('.wd-row').count() === 7, '7 днів');
  ok(await p.locator('#top [data-a=wRefresh]').count() === 1 && await p.locator('#top [data-a=wCityOpen]').count() === 1, 'ярлики «Оновити» і «Змінити місто» в шапці');
  ok(await p.locator('#view [data-a=wRefresh], #view #wCity, #view :text("Оновлено")').count() === 0, 'без рядка оновлення, кнопки й блоку зміни міста');
  const heroH = await p.evaluate(() => $('.w-big').getBoundingClientRect().height); ok(heroH < 260, `компактна плашка погоди (${Math.round(heroH)}px)`);
  await p.click('#top [data-a=wCityOpen]'); await p.waitForTimeout(350);
  await p.fill('#wCity', 'Львів'); await p.click('[data-a=wSearch]'); await p.waitForTimeout(300);
  ok(await p.locator('#sheetBody [data-a=wPick]').count() === 1, 'пошук міста у вікні з ярлика');
  await p.click('#sheetBody [data-a=wPick]'); await p.waitForTimeout(400);
  ok(await p.evaluate(() => !$('#sheetWrap').classList.contains('open') && Weather.place().name === 'Львів'), 'місто змінено');
  await p.screenshot({ path: shots + '07-weather.png', fullPage: true });
  await p.evaluate(() => { U.stack = []; go('home'); }); await p.waitForTimeout(150);
  // дизайн Figma: місто, велика температура, «відчувається як», 4 дні в рядку
  const wd = await p.evaluate(() => { const ds = $$('.w-home .wh-d'), tops = new Set(ds.map(d => Math.round(d.getBoundingClientRect().top)));
    return { n: ds.length, oneRow: tops.size === 1, txt: $('.w-home').textContent.replace(/\s+/g, ' ') }; });
  ok(wd.n === 4 && wd.oneRow && /\+3°/.test(wd.txt) && /Відчувається як −1°/.test(wd.txt) && /6°/.test(wd.txt), 'погода на головній: температура, відчуття, 4 дні в один рядок ' + JSON.stringify(wd));
  let calls = 0; await p.route('**/api.open-meteo.com/**', r => { calls++; r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(weather) }); });
  await p.evaluate(() => { U.stack = []; go('home'); }); await p.waitForTimeout(300);
  ok(calls === 0, 'кеш: повторний запит не робиться');
  await p.route('**/api.open-meteo.com/**', r => r.fulfill({ status: 503, body: '{"reason":"down"}' }));
  await p.evaluate(() => Weather.load(true)); await p.waitForTimeout(200);
  ok(await p.evaluate(() => !!Weather.err && !!Weather.data()), 'помилка API → показано кеш + повідомлення');

  console.log('6. Хотілки');
  await p.evaluate(() => navigate('wishes')); await p.waitForTimeout(100);
  await p.click('#fab:not(.hidden)'); await p.waitForTimeout(350);
  await p.fill('#wTitle', 'Телефон'); await p.fill('#wPrice', '30000'); await p.fill('#wStart', '8000'); await pickDate(p, 'wDue', d(200));
  await p.click('[data-a=wishSave]'); await p.waitForTimeout(200);
  const wi = await p.evaluate(() => Wishes.info(S.wishes[0]));
  ok(wi.left === 22000 && wi.pct === 27, `залишок ${wi.left}, ${wi.pct}%`); ok(wi.monthly === Math.ceil(22000 / Math.ceil(200 / 30.44)), 'щомісячно ' + wi.monthly);
  await p.screenshot({ path: shots + '08-wish.png', fullPage: true });
  await p.click('[data-a=wishAdd]'); await p.fill('#askNum', '2000'); await p.click('[data-a=askNumOk]'); await p.waitForTimeout(350);
  const exBefore = await p.evaluate(() => Fin.stats(today(), today()).exp);
  await p.click('[data-a=wishBuy]'); await p.waitForTimeout(350); await p.fill('#bPrice', '29500'); await p.click('[data-a=wishBuyDo]'); await p.waitForTimeout(300);
  const wb = await p.evaluate(() => ({ s: S.wishes[0].status, saved: Wishes.saved(S.wishes[0]), st: Fin.stats(today(), today()), bal: Fin.totalBalance() }));
  ok(wb.s === 'bought' && wb.saved === 0, 'ціль закрито, накопичення використано');
  ok(wb.st.exp - exBefore === 29500, 'покупка у витратах «Покупки»');
  ok(Math.abs(wb.bal - (32000 - 1450.5 - 500 - 1700 - 29500)) < 0.01, 'єдиний баланс коректний: ' + wb.bal);

  console.log('7. Вигідні продукти: страва → інгредієнти → магазини (записані реальні відповіді)');
  ok(await p.evaluate(() => priceCity() === 'lviv'), 'місто цін за замовчуванням — з погоди (Львів)');
  await p.evaluate(() => { Keys.set(''); S.prices.city = 'kiev'; save(); U.stack = []; navigate('prices'); }); await p.waitForTimeout(300);
  await p.fill('#dpDish', 'борщ'); await p.click('[data-a=dpBuild]'); await p.waitForTimeout(400);
  const rc = await p.evaluate(() => U.dp.recipe);
  ok(rc.source === 'builtin' && rc.servings === 2 && rc.ingredients.length === 12, 'рецепт без ключа: вбудований, 2 порції');
  ok(rc.ingredients.find(i => i.name === 'Буряк').grams === 250 && rc.ingredients.find(i => /Сіль/.test(i.name)).have, 'кількості масштабовано, спеції позначено «є вдома»');
  await p.click('[data-a=rcSrv][data-d="1"]'); await p.waitForTimeout(100);
  ok(await p.evaluate(() => U.dp.recipe.ingredients.find(i => i.name === 'Буряк').grams === 375), 'зміна порцій перераховує інгредієнти');
  await p.click('[data-a=rcSrv][data-d="-1"]'); await p.waitForTimeout(100);
  await p.click('[data-a=rcAdd]'); await p.waitForTimeout(350); await p.fill('#iName', 'Хліб'); await p.click('[data-a=rcIngSave]'); await p.waitForTimeout(100);
  ok(await p.evaluate(() => $('#sheetWrap').classList.contains('open')), 'валідація: без кількості не додається');
  await p.fill('#iQty', '1'); await p.selectOption('#iUnit', 'шт'); await p.click('[data-a=rcIngSave]'); await p.waitForTimeout(150);
  ok(await p.evaluate(() => U.dp.recipe.ingredients.some(i => i.name === 'Хліб')), 'інгредієнт додано');
  await p.evaluate(() => { const r = U.dp.recipe; const n = r.ingredients.findIndex(i => i.name === 'Хліб'); A.rcEdit({ n }); }); await p.waitForTimeout(350);
  await p.click('[data-a=rcDel]'); await p.waitForTimeout(150);
  ok(await p.evaluate(() => !U.dp.recipe.ingredients.some(i => i.name === 'Хліб')), 'інгредієнт прибрано');
  await p.click('[data-a=rcSave]'); await p.waitForTimeout(150);
  ok(await p.evaluate(() => S.recipes.some(r => r.dish === 'Борщ український' && r.id)), 'рецепт збережено');
  await p.screenshot({ path: shots + '09-recipe.png', fullPage: true });
  await p.click('[data-a=rcSearch]');
  await p.waitForFunction(() => !DP.loading && U.dp.recipe.results, null, { timeout: 30000 });
  const an = await p.evaluate(() => {
    const r = U.dp.recipe, res = r.results, ok = res.stores.filter(s => !s.failed);
    // найкраща (перша) пропозиція кожного магазину для інгредієнта
    const tops = name => { const ing = r.ingredients.find(i => i.name === name || new RegExp(name).test(i.name)); return ing ? ok.map(s => ((res.cells[ing.id + '|' + s.key] || [])[0] || {}).title).filter(Boolean) : []; };
    return { stores: ok.length, garlic: tops('Часник'), pork: tops('Свинина') };
  });
  ok(an.stores === 5, 'ціни з 5 магазинів: ' + an.stores);
  ok(an.garlic.length && an.garlic.every(t => /часник/i.test(t) && !/гранул/i.test(t)), 'зіставлення товару: ' + an.garlic.join(' | '));
  ok(an.pork.length && an.pork.every(t => /свин/i.test(t)), 'свинина: ' + an.pork.join(' | '));
  const av = await p.evaluate(() => { const v = avgPrices(U.dp.recipe); return { n: v.rows.length, total: v.total, txt: $('#view').textContent, avgOk: v.rows.every(x => !x.avg || x.n >= 1) }; });
  ok(av.n > 0 && av.total > 0 && av.avgOk && /Орієнтовна вартість/.test(av.txt) && !/Один магазин|Комбіновано/.test(av.txt), 'результат — середня ціна кожного продукту, без магазинів ' + av.total);
  await p.screenshot({ path: shots + '10-results.png', fullPage: true });
  await p.click('[data-a=dpSelect]'); await p.waitForTimeout(350);
  await p.click('#dpSel .item >> nth=0'); await p.click('[data-a=dpSelAdd]'); await p.waitForTimeout(250);
  const sh = await p.evaluate(() => S.shop.filter(i => i.dish === 'Борщ український'));
  ok(sh.length >= 10 && sh.every(i => !i.store && !i.url && !i.buy) && sh.some(i => i.price > 0 && i.avg), `вибрані продукти додано до покупок (${sh.length}) із середньою ціною, без магазину й марки`);

  // AI path: Gemini only builds the recipe; it is never asked for prices
  let geminiBody = '';
  await p.route('**/generativelanguage.googleapis.com/**', r => { geminiBody = r.request().postData() || ''; r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(geminiRecipe) }); });
  await p.evaluate(() => { Keys.set('AIzaTestKey1234567890123'); U.stack = []; U.dp.dish = ''; navigate('prices'); }); await p.waitForTimeout(200);
  await p.fill('#dpDish', 'сирники'); await p.click('[data-a=dpBuild]'); await p.waitForTimeout(400);
  const ai = await p.evaluate(() => U.dp.recipe);
  ok(ai.source === 'ai' && ai.ingredients.length === 2 && ai.ingredients[1].have && ai.ingredients[0].must.join() === 'сир,кисломол', 'рецепт від Gemini: інгредієнти, пошукові ознаки, спеції «є вдома»');
  ok(/НЕ вказуй ціни/.test(geminiBody) && !/google_search/.test(geminiBody), 'Gemini не запитують про ціни і не шукає в інтернеті');
  await p.evaluate(() => { Keys.set(''); U.stack = []; render(); });

  console.log('8. Покупки / ще / налаштування / PIN');
  const sl = await p.evaluate(() => { const c = $('.sum-tiles'); return c ? { h: c.getBoundingClientRect().height, t: c.textContent + $('.sum-acts').textContent, n: $$('.sum-tiles .card').length } : null; });
  ok(sl && sl.n === 2 && sl.h < 120 && /До сплати/.test(sl.t) && /У кошику/.test(sl.t) && /Для страви/.test(sl.t) && /Сканувати/.test(sl.t), `підсумок покупок — дві плитки (${sl && Math.round(sl.h)}px)`);
  await p.evaluate(() => { S.shop.push({ id: 'v1', name: 'Картопля', qty: '800 г', price: 20, dish: 'Вареники з картоплею', store: 'АТБ', bought: false }, { id: 'v2', name: 'Борошно', qty: '500 г', price: 16, dish: 'Вареники з картоплею', bought: false }); save(); U.shopMode = 'dishes'; render(); });
  const dl = await p.evaluate(() => $$('#view [data-page=shopDish]').map(e => e.textContent.replace(/\s+/g, ' ').trim()));
  ok(dl.length >= 2 && !dl.some(t => /Без страви/.test(t)) && dl.some(t => /Борщ український/.test(t) && /\/10 куплено/.test(t)) && dl.some(t => /Вареники/.test(t)), 'страви окремими картками з прогресом: ' + dl.length);
  await p.click('[data-page=shopDish][data-id="Вареники з картоплею"]'); await p.waitForTimeout(200);
  ok(await p.evaluate(() => U.stack.at(-1).page === 'shopDish' && $$('#view .item [data-a=shopToggle]').length === 2), 'картка страви → її список');
  await p.evaluate(() => { back(); U.shopMode = 'all'; render(); });
  const mg = await p.evaluate(() => { const rows = $$('#view [data-a=shopMergedEdit]').map(e => e.textContent.replace(/\s+/g, ' ')); return { rows, potato: rows.find(r => /Картопля/.test(r)) }; });
  ok(mg.potato && /×2 страви/.test(mg.potato) && /Борщ український · Вареники з картоплею/.test(mg.potato), 'усі продукти: однакові обʼєднано (' + (mg.potato || '').trim().slice(0, 60) + ')');
  await p.click('[data-a=shopToggleMany]'); await p.waitForTimeout(100);
  ok(await p.evaluate(() => S.shop.filter(i => /картопл/i.test(i.name)).every(i => i.bought)), 'одна галочка відмічає продукт в усіх стравах');
  ok(await p.evaluate(() => { const r = $('.sum-acts').getBoundingClientRect(); return $$('.sum-acts > *').every(c => { const q = c.getBoundingClientRect(); return q.right <= r.right + 1 && c.scrollWidth <= c.clientWidth + 1; }) && !$('.sum-acts [data-a=shopMerge]'); }), 'кнопки під підсумком не накладаються, «Обʼєднати» — окремим рядком над списком');
  await p.click('[data-a=shopMerge]'); await p.waitForTimeout(100);
  ok(await p.evaluate(() => !U.shopMerge && $$('#view [data-a=shopMergedEdit]').length === 0), 'кнопка вимикає обʼєднання');
  await p.evaluate(() => { U.shopMerge = true; U.shopMode = 'dishes'; render(); });
  await p.screenshot({ path: shots + '11a-shop.png', fullPage: true });
  await p.click('[data-tab=more]'); await p.waitForTimeout(150); await p.screenshot({ path: shots + '11-more.png' });
  await p.click('[data-a=settings]'); await p.waitForTimeout(350); await p.screenshot({ path: shots + '12-settings.png', fullPage: true });
  await p.evaluate(() => closeSheet());
  await p.evaluate(() => Lock.show('set', () => { }));
  for (const k of '1234') await p.click(`[data-a=pinKey][data-k="${k}"]`); await p.waitForTimeout(200);
  for (const k of '1234') await p.click(`[data-a=pinKey][data-k="${k}"]`); await p.waitForTimeout(300);
  ok(await p.evaluate(() => S.settings.pin.length > 10), 'PIN встановлено (хеш)');
  await p.reload(); await p.waitForTimeout(300);
  ok(await p.locator('#lock.show').count() === 1, 'екран блокування після запуску');
  for (const k of '1111') await p.click(`[data-a=pinKey][data-k="${k}"]`); await p.waitForTimeout(300);
  ok(await p.locator('.lock-err:has-text("Невірний")').count() === 1, 'невірний PIN відхилено');
  await p.screenshot({ path: shots + '13-lock.png' });
  for (const k of '1234') await p.click(`[data-a=pinKey][data-k="${k}"]`); await p.waitForTimeout(300);
  ok(await p.locator('#lock.show').count() === 0, 'розблоковано');
  await p.evaluate(() => { S.settings.theme = 'dark'; applyTheme(); go('home'); }); await p.waitForTimeout(200);
  await p.screenshot({ path: shots + '14-dark-home.png', fullPage: true });
  await p.evaluate(() => go('finance')); await p.waitForTimeout(150); await p.screenshot({ path: shots + '15-dark-finance.png' });

  console.log('8a. Біометрія');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    // emulate the native BiometricPrompt: fails while window.__bioFail is set
    await q.addInitScript(() => { window.__bioCalls = 0; window.AndroidBridge = { canBiometric: () => true, biometric: () => { window.__bioCalls++; const okNow = !window.__bioFail; setTimeout(() => window.__bioCb && window.__bioCb(okNow, !okNow), 100); } }; });
    await q.goto(URL);
    await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { U.stack = []; A.settings && A.settings(); }); await q.waitForTimeout(300);
    ok(await q.locator('#stBio').count() === 0, 'без PIN перемикача біометрії немає');
    await q.evaluate(async () => { S.settings.pin = await hashPin('1234'); save(); settingsSheet(); }); await q.waitForTimeout(200);
    await q.evaluate(() => { window.__bioFail = true; });
    await q.click('#stBio'); await q.waitForTimeout(400);
    ok(await q.evaluate(() => !S.settings.bio), 'скасована біометрія не вмикається');
    await q.evaluate(() => { window.__bioFail = false; });
    await q.click('#stBio'); await q.waitForTimeout(400);
    ok(await q.evaluate(() => S.settings.bio === true), 'біометрію увімкнено після підтвердження');
    await q.reload(); await q.waitForTimeout(150);
    ok(await q.locator('#lock.show .kp-bio').count() === 1, 'на екрані блокування є кнопка відбитка');
    await q.waitForTimeout(700);
    ok(await q.locator('#lock.show').count() === 0, 'розблоковано біометрією автоматично');
    // система закрила вікно (код 5) — повторюємо сам, без натиску на значок; без фокусу — чекаємо фокусу
    const rt = await q.evaluate(async () => {
      const w = ms => new Promise(r => setTimeout(r, ms));
      let n = 0, focus = false;
      Bridge.hasFocus = () => focus;
      Bridge.biometric = () => { n++; const k = n; setTimeout(() => window.__bioCb && (k === 1 ? window.__bioCb(false, true, 5) : window.__bioCb(true, false, 0)), 80); };
      Lock.show('unlock'); await w(600); const before = n;
      focus = true; window.__onFocus(); await w(400);
      const r = { before, after1: n }; await w(800);
      r.calls = n; r.open = $('#lock').classList.contains('show');
      // користувач натиснув «Ввести PIN-код» (13) — більше не нав'язуємо
      n = 0; Bridge.biometric = () => { n++; setTimeout(() => window.__bioCb && window.__bioCb(false, true, 13), 50); };
      Lock.show('unlock'); await w(1300); r.userCancel = n; r.still = $('#lock').classList.contains('show');
      // відповідь прийшла, коли JS уже не чекав — все одно відкриваємо
      window.__bioCb = null; window.__bioOk(); r.late = !$('#lock').classList.contains('show');
      return r;
    });
    ok(rt.before === 0 && rt.after1 === 1 && rt.calls === 2 && !rt.open, 'відбиток: чекає фокусу вікна, після системного скасування пробує ще раз і відкриває ' + JSON.stringify(rt));
    ok(rt.userCancel === 1 && rt.still && rt.late, 'відбиток: «Ввести PIN-код» не повторюється; пізня відповідь все одно відкриває');
    ok(e2.length === 0, 'без JS-помилок (біометрія) ' + e2.join('; '));
    await q.close();
  }

  console.log('8f. Вибір ярлика');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.addInitScript(() => { window.__icon = 'olive'; window.AndroidBridge = { getIcon: () => window.__icon, setIcon: v => { window.__icon = v; } }; });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => settingsSheet('icon')); await q.waitForTimeout(300);
    ok(await q.locator('.icon-pick button').count() === 5 && await q.locator('.icon-pick button.on[data-v=olive]').count() === 1, 'у налаштуваннях 5 ярликів, вибраний поточний');
    await q.click('.icon-pick [data-v=yellow]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => window.__icon === 'yellow' && !!$('.icon-pick button.on[data-v=yellow]')), 'вибір жовтого ярлика передано в Android');
    await q.screenshot({ path: shots + '16-icon-pick.png' });
    ok(e2.length === 0, 'без JS-помилок (ярлик) ' + e2.join('; '));
    await q.close();
  }

  console.log('8g. Повтори, борги, цілі, поділитися');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.addInitScript(() => { window.__shared = []; window.AndroidBridge = { share: t => window.__shared.push(t) }; });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    // repeating plan
    await q.evaluate(() => { go('home'); A.taskNew(); }); await q.waitForTimeout(350);
    await q.fill('#tTitle', 'Оплатити інтернет'); await q.click('#repOn'); await q.click('#repSeg [data-val=month]'); await q.click('[data-a=taskSave]'); await q.waitForTimeout(150);
    const t1 = await q.evaluate(() => ({ ...S.tasks[0], isToday: S.tasks[0].due === today() }));
    ok(t1.repeat === 'month' && t1.isToday, 'план з повтором щомісяця (дата — сьогодні)');
    await q.click(`[data-a=taskToggle][data-id="${t1.id}"]`); await q.waitForTimeout(150);
    ok(await q.evaluate(() => !S.tasks[0].done && S.tasks[0].due === addMonthsYmd(today(), 1) && S.tasks[0].count === 1), 'виконаний повторюваний план переходить на наступний місяць');
    // repeating event
    await q.evaluate(() => { S.events.push({ id: 'ev1', title: 'Басейн', date: today(), time: '19:00', note: '', important: false, remind: 'day', repeat: 'week' }); save(); });
    ok(await q.evaluate(() => dayData(addDays(today(), 14), null).evs.length === 1 && dayData(addDays(today(), 15), null).evs.length === 0), 'подія щотижня зʼявляється кожні 7 днів');
    ok(await q.evaluate(() => REMINDER_PROVIDERS.flatMap(f => f()).filter(r => /^ev-ev1-/.test(r.id)).length >= 5), 'нагадування для повторюваної події на кілька разів уперед');
    // share
    await q.evaluate(() => A.eventShare({ id: 'ev1' })); await q.evaluate(() => A.dayShare({ d: today() }));
    ok(await q.evaluate(() => /Басейн/.test(window.__shared[0]) && /щотижня/.test(window.__shared[0]) && /Басейн/.test(window.__shared[1])), 'поділитися подією і цілим днем');
    // debts
    await q.evaluate(() => { U.seg.fin = 'debts'; go('finance'); }); await q.waitForTimeout(150);
    ok(await q.locator('#view .seg button:has-text("Борги").on').count() === 1, 'вкладка «Борги» у фінансах');
    await q.evaluate(() => A.fab()); await q.waitForTimeout(350);
    await q.fill('#dAmount', '1000'); await q.fill('#dWho', 'Оля'); await q.click('[data-a=debtSave]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.debts.length === 1 && S.debts[0].dir === 'in' && Debts.total('in') === 1000), 'борг «мені винні» 1000 ₴');
    await q.evaluate(() => { const d = S.debts[0]; d.pays.push({ id: 'p', amount: 400, date: today() }); save(); A.debtShare({ id: d.id }); });
    ok(await q.evaluate(() => Debts.left(S.debts[0]) === 600 && /Оля/.test(window.__shared.at(-1)) && /600/.test(window.__shared.at(-1))), 'часткове повернення і поділитися боргом');
    await q.evaluate(() => navigate('debt', { id: S.debts[0].id })); await q.waitForTimeout(150);
    await q.click('[data-a=debtClose]'); await q.click('.dlg [data-a=dlgOk], #dlg .btn:not(.ghost)').catch(() => {}); await q.waitForTimeout(250);
    // goals
    await q.evaluate(() => { U.stack = []; go('more'); navigate('goals'); }); await q.waitForTimeout(150);
    await q.evaluate(() => A.fab()); await q.waitForTimeout(350);
    await q.fill('#gTitle', 'Читати книжку'); await q.fill('#gMin', '30 хв'); await q.click('[data-a=goalSave]'); await q.waitForTimeout(200);
    await q.evaluate(() => { S.goals.at(-1).time = '23:59'; render(); });
    ok(await q.locator('.goal-row .nag-dot').count() === 0, 'до часу нагадування бубочка не пульсує');
    await q.evaluate(() => { S.goals.at(-1).time = '00:00'; render(); });
    ok(await q.locator('.goal-row .nag-dot').count() === 1 && await q.locator('#tabbar [data-tab=more].nag').count() === 1, 'час нагадування минув, не відмічено — пульсує бубочка і крапка на «Ще»');
    await q.evaluate(() => { S.goals.at(-1).time = '20:00'; save(); render(); });
    const nags = await q.evaluate(() => REMINDER_PROVIDERS.flatMap(f => f()).filter(r => /^goal-/.test(r.id)));
    ok(nags.length >= 7 && nags.some(n => /долбойоб|ледащ|дивана|бля|понеділка|сраку|Йобаний|ганчірк|засран/.test(n.text)), `жорсткі нагадування, поки не відмічено (${nags.length})`);
    await q.click('[data-a=goalCheck]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => Goals.streak(S.goals[0]) === 1) && await q.locator('#tabbar [data-tab=more].nag').count() === 0, 'відмічено — серія 1, бубочка зникла');
    await q.evaluate(() => { S.goals.push({ id: 'q1', type: 'quit', title: 'Кинути курити', start: addDays(today(), -7), time: '21:00', log: {}, attempts: [], created: Date.now() }); save(); navigate('goal', { id: 'q1' }); });
    await q.waitForTimeout(150);
    ok(await q.evaluate(() => $('.goal-big').textContent.trim() === '7' && $$('.medal.got').length === 3), 'кинути курити: 7 днів, 3 медалі');
    await q.click('.goal-hero [data-a=goalCheck]'); await q.waitForTimeout(100);
    ok(await q.evaluate(() => /днів|Тиждень/.test($('#toast') ? $('#toast').textContent : '') || Goals.doneToday(S.goals[1])), 'відмітка «тримаюсь» з похвалою');
    await q.screenshot({ path: shots + '17-goal.png' });
    // lock screen: no logo
    await q.evaluate(async () => { S.settings.pin = await hashPin('1234'); save(); Lock.show('unlock'); }); await q.waitForTimeout(100);
    ok(await q.locator('#lock .lk-logo').count() === 0, 'на екрані PIN-коду немає логотипу');
    ok(e2.length === 0, 'без JS-помилок (повтори/борги/цілі) ' + e2.join('; '));
    await q.close();
  }

  console.log('8h. Ключ Gemini нового формату');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    let hdr = null, url = '';
    await q.route('**/generativelanguage.googleapis.com/**', r => { hdr = r.request().headers()['x-goog-api-key']; url = r.request().url(); r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: 'працює' }] } }] }) }); });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => settingsSheet('gemini')); await q.waitForTimeout(300);
    const newKey = 'AQ.Ab8RN6KzT1x-9_qWeRtYuIoP.asdfGhjkL0987';
    await q.fill('#stKey', ' ' + newKey + '\n'); await q.click('[data-a=keySave]'); await q.waitForTimeout(200);
    ok(await q.evaluate(k => Keys.has() && localStorage.getItem(DEV_KEY) === k, newKey), 'ключ нового формату (AQ.…) прийнято');
    await q.evaluate(() => gemini({ contents: [{ parts: [{ text: 'тест' }] }] })); await q.waitForTimeout(200);
    ok(hdr === newKey && !/key=/.test(url), 'ключ передається в заголовку, не в адресі');
    ok(await q.locator('#sheetBody [data-a=pickModel], #sheetBody .st-more').count() === 0, 'вибору моделі в налаштуваннях немає');
    ok(await q.locator('#stKey').count() === 0 && await q.locator('[data-a=openKey]').count() === 0 && /Ключ додано/.test(await q.textContent('#sheetBody')) && await q.locator('[data-a=keyDel]').count() === 1, 'ключ додано: поля й посилання немає, лише «Ключ додано» і кошик');
    await q.click('[data-a=keyDel]'); await q.click('[data-a=askYes]'); await q.waitForTimeout(400);
    ok(await q.locator('#stKey').count() === 1 && await q.locator('[data-a=openKey]').count() === 1, 'після видалення знову можна вставити інший ключ');
    await q.evaluate(k => Keys.set(k), newKey);
    await q.unroute('**/generativelanguage.googleapis.com/**');
    const asked = [];
    await q.route('**/generativelanguage.googleapis.com/**', r => { const m = r.request().url().match(/models\/([^:]+)/)[1]; asked.push(m);
      if (m === 'gemini-2.5-flash') return r.fulfill({ status: 429, contentType: 'application/json', body: '{"error":{"message":"quota"}}' });
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: 'ok' }] } }] }) }); });
    const txt = await q.evaluate(async () => { geminiOk = ''; return (await gemini({ contents: [{ parts: [{ text: 'x' }] }] })).text; });
    await q.evaluate(() => gemini({ contents: [{ parts: [{ text: 'y' }] }] }));
    ok(txt === 'ok' && asked[0] === 'gemini-2.5-flash' && asked[1] === 'gemini-2.5-flash-lite' && asked[2] === 'gemini-2.5-flash-lite', `модель обирається автоматично: ліміт → наступна (${asked.join(' → ')})`);
    await q.close();
  }

  console.log('8i. Додати товар із пошуком ціни');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => {
      enabledStores = () => [{ key: 'atb', name: 'АТБ', kind: 'atb' }, { key: 'silpo', name: 'Сільпо', kind: 'silpo' }];
      fetchOffers = async st => st.key === 'atb'
        ? [{ title: 'Молоко 2,5% 900 г Яготинське', price: 41.9, packG: 900, url: 'https://atb.ua/m' }, { title: 'Йогурт молочний', price: 20, packG: 300 }]
        : [{ title: 'Молоко 2,6% 1 л Галичина', price: 46.5, packG: 1000, vol: true, url: 'https://silpo.ua/m' }];
      go('shop'); A.fab();
    });
    await q.waitForTimeout(350);
    await q.fill('#sfName', 'Молоко'); await q.fill('#sfQty', '1 л'); await q.click('[data-a=shopFind]');
    await q.waitForSelector('.sf-offer', { timeout: 5000 });
    const offers = await q.evaluate(() => $$('.sf-offer').map(o => o.textContent.replace(/\s+/g, ' ')));
    ok(offers.length === 2 && /Сільпо/.test(offers[0]) && /46,5/.test(offers[0]) && /найдешевше/.test(offers[0]) && /АТБ/.test(offers[1]) && /2 ×/.test(offers[1]) && !offers.some(o => /Йогурт/.test(o)), 'пошук по магазинах: найдешевше з урахуванням кількості першим, зайве відкинуто');
    await q.screenshot({ path: shots + '18-add-find.png' });
    await q.click('.sf-offer >> nth=1'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.shop.length === 1 && S.shop[0].store === 'АТБ' && S.shop[0].price === 83.8 && S.shop[0].name === 'Молоко'), 'обраний варіант додано у список з магазином і ціною');
    // велика кнопка «Додати» — просто додає, середня ціна підтягується сама (без магазину й марки)
    await q.evaluate(() => A.fab()); await q.waitForTimeout(350);
    ok(await q.evaluate(() => { const bs = $$('#sheetBody button').map(b => b.dataset.a); return bs.indexOf('shopAddPlain') < bs.indexOf('shopFind') && $('[data-a=shopAddPlain]').classList.contains('btn'); }), 'у вікні «Додати товар» спершу велика кнопка «Додати», під нею «Знайти, де найдешевше»');
    await q.fill('#sfName', 'Молоко'); await q.fill('#sfQty', '1 л'); await q.click('[data-a=shopAddPlain]');
    await q.waitForFunction(() => S.shop.length === 2 && S.shop[1].price > 0, null, { timeout: 8000 }).catch(() => {});
    const pl = await q.evaluate(() => S.shop[1]);
    ok(pl && pl.price > 0 && pl.avg && !pl.store && !pl.buy, 'додано без вибору магазину, із середньою ціною ' + JSON.stringify(pl && { price: pl.price, store: pl.store }));
    ok(e2.length === 0, 'без JS-помилок (пошук товару) ' + e2.join('; '));
    await q.close();
  }

  console.log('8j. Сповіщення про дні народження');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    await q.addInitScript(() => { window.__sent = null; window.__now = []; window.AndroidBridge = { setReminders: j => { window.__sent = JSON.parse(j); }, notificationsAllowed: () => true, notifyNow: (t, x) => window.__now.push(t + ' ' + x) }; });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => {
      const bd = addDays(today(), 20); S.people.push({ id: 'p9', name: 'Оля', bday: '1990' + bd.slice(4), gifts: [], budget: 0 });
      for (let i = 0; i < 6; i++) S.goals.push({ id: 'g' + i, type: 'habit', title: 'Звичка ' + i, time: '08:00', log: {}, attempts: [] });
      save(); syncReminders();
      return window.__sent.filter(x => /^bd/.test(x.id)).map(x => ({ id: x.id.split('-')[0], d: ymd(new Date(x.at)), title: x.title })).concat([{ bd }]);
    });
    const bd = r.pop().bd;
    const want = { bd14: -14, bd7: -7, bd0: 0 };
    ok(r.length === 3 && r.every(x => x.d === (q, addDaysN(bd, want[x.id]))), 'день народження: нагадування за 2 тижні, за тиждень і в день — ' + r.map(x => x.title).join(' / '));
    await q.evaluate(() => settingsSheet('notif')); await q.waitForTimeout(300);
    await q.click('[data-a=notifTest]');
    ok(await q.evaluate(() => window.__now.length === 1 && /^ Сповіщення працюють/.test(window.__now[0])), 'кнопка «надіслати тестове» показує сповіщення');
    await q.close();
  }

  console.log('8k. Gemini: швидкість і зависання');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const bodies = [];
    await q.route('**/generativelanguage.googleapis.com/**', r => { const m = r.request().url().match(/models\/([^:]+)/)[1]; bodies.push({ m, b: JSON.parse(r.request().postData() || '{}') });
      if (m === 'gemini-2.5-flash') return; // hangs — never answers
      r.fulfill({ status: 503, contentType: 'application/json', body: '{"error":{"message":"overloaded"}}' }); });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const res = await q.evaluate(async () => {
      Keys.set('AQ.testkey1234567890abcdef'); geminiOk = ''; GEMINI_TIMEOUT = 1500;
      const t0 = Date.now(); let err = '', r = null;
      try { r = await buildRecipe('Карбонара', 2); } catch (e) { err = e.message; }
      return { ms: Date.now() - t0, src: r && r.source, n: r && r.ingredients.length, err };
    });
    ok(bodies[0] && bodies[0].b.generationConfig.thinkingConfig && bodies[0].b.generationConfig.thinkingConfig.thinkingBudget === 0, 'gemini-2.5: «думання» вимкнено — відповідає швидше');
    ok(res.src === 'builtin' && res.n > 3, `Gemini завис/перевантажений → вбудований рецепт карбонари за ${Math.round(res.ms / 1000)} с`);
    await q.close();
  }

  console.log('8l. Сканер цінників');
  {
    const fx = n => path.join(__dirname, 'fixtures', n);
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    const tags = [
      { name: 'Молоко 2,5%', brand: 'Галичина', price: 46.9, oldPrice: 52.5, weighted: false, size: '900 г', store: 'АТБ', ok: true },
      { name: 'Банани', brand: '', price: 64.9, oldPrice: 0, weighted: true, size: '', store: '', ok: true }];
    let k = 0;
    await q.route('**/generativelanguage.googleapis.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: JSON.stringify(tags[k++]) }] } }] }) }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { Keys.set('AQ.testkey1234567890abcdef'); go('shop'); }); await q.waitForTimeout(150);
    const [fc] = await Promise.all([q.waitForEvent('filechooser'), q.click('[data-a=scanStart]')]); await fc.setFiles(fx('product.jpg'));
    await q.waitForSelector('#scName', { timeout: 8000 }); await q.waitForTimeout(200);
    const f1 = await q.evaluate(() => ({ n: $('#scName').value, p: $('#scPrice').value, st: $('#scStore').value, sale: !!$('#sheetBody .small.green') }));
    ok(/Молоко/.test(f1.n) && f1.p === '46.9' && f1.st === 'АТБ' && f1.sale, 'цінник прочитано: назва, ціна, магазин, акція');
    await q.screenshot({ path: shots + '19-scan.png' });
    const [fc2] = await Promise.all([q.waitForEvent('filechooser'), q.click('[data-a=scanAdd][data-more="1"]')]); await fc2.setFiles(fx('product.jpg'));
    await q.waitForSelector('#scName', { timeout: 8000 }); await q.waitForTimeout(200);
    ok(await q.evaluate(() => S.shop.length === 1 && S.shop[0].bought && S.shop[0].price === 46.9 && $('#scStore').value === 'АТБ' && /кг/.test($('#sheetBody').textContent)), '«У кошик і ще» → одразу наступний цінник, магазин запамʼятовано; ваговий товар питає вагу');
    await q.click('[data-a=scanAdd]:not([data-more])'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.shop.length === 1), 'без ваги ваговий товар не додається');
    await q.fill('#scQty', '1,2'); await q.click('[data-a=scanAdd]:not([data-more])'); await q.waitForTimeout(200);
    ok(await q.evaluate(() => S.shop.length === 2 && S.shop[1].price === 77.88 && S.shop[1].qty === '1,2 кг'), 'банани 1,2 кг × 64,90 = 77,88 ₴ у кошику');
    await q.evaluate(() => A.shopToExpense()); await q.waitForTimeout(200);
    ok(await q.evaluate(() => S.tx.some(t => t.amount === 124.78 && /АТБ/.test(t.note)) && !S.shop.length), 'кошик → витрата 124,78 ₴');
    ok(e2.length === 0, 'без JS-помилок (сканер) ' + e2.join('; '));
    await q.close();
  }

  console.log('8m. Цілі: N разів на тиждень / місяць');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { U.stack = []; go('more'); navigate('goals'); A.fab(); }); await q.waitForTimeout(350);
    await q.fill('#gTitle', 'Спортзал'); await q.click('[data-group=gPer][data-val=week]'); await q.waitForTimeout(100);
    ok(await q.locator('#gTimesBox:visible').count() === 1, 'для «на тиждень» зʼявляється «скільки разів»');
    await q.click('[data-a=goalTimes][data-d="-1"]'); await q.click('[data-a=goalSave]'); await q.waitForTimeout(200);
    const g = await q.evaluate(() => S.goals[0]);
    ok(g.per === 'week' && g.times === 2, 'збережено: спортзал 2 рази на тиждень');
    const st = await q.evaluate(() => {
      const g = S.goals[0], mon = mondayOf(today());
      const a = { urgent: Goals.urgent(g), left: Goals.left(g), daysLeft: Goals.daysLeft(g) };
      g.log = { [mon]: 1, [addDays(mon, 1) <= today() ? addDays(mon, 1) : mon]: 1 }; if (Object.keys(g.log).length < 2) g.log[addDays(mon, -7)] = 1;
      g.log = {}; g.log[mon] = 1; g.log[addDays(mon, 2)] = 1; // two visits this week → target met
      save();
      const rem = REMINDER_PROVIDERS.flatMap(f => f()).filter(r => r.id.startsWith('goal-' + g.id) && r.at < parseYmd(addDays(mon, 7)).getTime());
      return { ...a, metLeft: Goals.left(g), pend: Goals.pending().length, rem: rem.length, txt: goalText(g) };
    });
    ok(st.left === 2 && st.urgent === (st.daysLeft <= 2), `без відміток: «треба сьогодні» лише коли днів лишилось ≤ 2 (зараз ${st.daysLeft})`);
    ok(st.metLeft === 0 && st.pend === 0 && st.rem === 0 && /2 з 2/.test(st.txt), 'ціль тижня виконано — без бубочки й нагадувань до наступного тижня');
    await q.evaluate(() => navigate('goal', { id: S.goals[0].id })); await q.waitForTimeout(150);
    ok(await q.evaluate(() => /2\/2/.test($('.goal-big').textContent.replace(/\s/g, '')) && /тижнів поспіль/.test($('#view').textContent)), 'сторінка цілі: 2/2 цього тижня, тижнів поспіль');
    await q.evaluate(() => settingsSheet()); await q.waitForTimeout(200);
    ok(e2.length === 0, 'без JS-помилок (частота цілей) ' + e2.join('; '));
    await q.close();
  }

  console.log('8n. Анімації: вібрація, переходи, свайпи, числа');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 }, hasTouch: true });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.addInitScript(() => { window.__vib = []; window.AndroidBridge = { vibrate: k => window.__vib.push(k) }; });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { S.tasks.push({ id: 't1', title: 'Помити авто', note: '', prio: 2, due: '', done: false }, { id: 't2', title: 'Купити квіти', note: '', prio: 2, due: '', done: false }); save(); go('home'); });
    await q.waitForTimeout(150);
    await q.click('[data-a=taskToggle][data-id=t1]'); await q.waitForTimeout(100);
    ok(await q.evaluate(() => window.__vib[0] === 'tick' && S.tasks.find(t => t.id === 't1').done), 'галочка — легка вібрація');
    const swipe = async (sel, dx) => q.evaluate(([sel, dx]) => {
      const el = document.querySelector(sel), r = el.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2;
      const t = cx => new Touch({ identifier: 7, target: el, clientX: cx, clientY: y });
      el.dispatchEvent(new TouchEvent('touchstart', { bubbles: true, touches: [t(x)], changedTouches: [t(x)] }));
      for (let i = 1; i <= 6; i++) el.dispatchEvent(new TouchEvent('touchmove', { bubbles: true, touches: [t(x + dx * i / 6)], changedTouches: [t(x + dx * i / 6)] }));
      el.dispatchEvent(new TouchEvent('touchend', { bubbles: true, touches: [], changedTouches: [t(x + dx)] }));
    }, [sel, dx]);
    // on Home a sideways swipe turns pages, so row swipes are checked in the shopping list
    await q.evaluate(() => { S.shop.push({ id: 's1', name: 'Молоко', qty: '', price: 40, dish: 'Інше', store: '', bought: false }, { id: 's2', name: 'Хліб', qty: '', price: 30, dish: 'Інше', store: '', bought: false }); save(); U.shopMode = 'all'; U.shopMerge = false; go('shop'); });
    await q.waitForTimeout(200);
    await swipe('.item[data-id=s2]', -160); await q.waitForTimeout(400);
    ok(await q.evaluate(() => !S.shop.some(t => t.id === 's2') && $('#undoBar.show') && window.__vib.includes('heavy')), 'свайп ← видаляє, зʼявляється «Повернути»');
    await q.click('#undoBar [data-a=undoSwipe]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.shop.some(t => t.id === 's2')), '«Повернути» відновлює запис');
    await swipe('.item[data-id=s2]', 160); await q.waitForTimeout(400);
    ok(await q.evaluate(() => S.shop.find(t => t.id === 's2').bought), 'свайп → позначає купленим');
    await q.evaluate(() => go('home')); await q.waitForTimeout(150);
    await q.evaluate(() => navigate('goals')); await q.waitForTimeout(60);
    ok(await q.evaluate(() => $('#view').classList.contains('pg-fwd')), 'нова сторінка виїжджає справа');
    await q.evaluate(() => back()); await q.waitForTimeout(60);
    ok(await q.evaluate(() => $('#view').classList.contains('pg-back')), 'назад — зліва');
    await q.evaluate(() => { U.seg.fin = 'overview'; go('finance'); }); await q.waitForTimeout(150);
    await q.evaluate(() => { Fin.add({ type: 'inc', amount: 1000, cat: 'salary', note: '' }); save(); render(); }); await q.waitForTimeout(120);
    const mid = await q.evaluate(() => $('.fin-tiles .ft b').textContent);
    await q.waitForTimeout(700);
    const end = await q.evaluate(() => $('.fin-tiles .ft b').textContent);
    ok(/1\s?000/.test(end.replace(/ /g, ' ')) && mid !== end, `суми «перекручуються» до нового значення (${mid.trim()} → ${end.trim()})`);
    await q.evaluate(() => toast('🎉 Ціль цього тижня виконано'));
    ok(await q.evaluate(() => window.__vib.includes('success')), 'успіх — особлива вібрація (без конфеті)');
    ok(e2.length === 0, 'без JS-помилок (анімації) ' + e2.join('; '));
    await q.close();
  }

  console.log('8o. Платежі, чек, підсумок тижня');
  {
    const fx = n => path.join(__dirname, 'fixtures', n);
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.route('**/generativelanguage.googleapis.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: JSON.stringify(
      { ok: true, store: 'Сільпо', date: '', total: 412.6, cat: 'food', items: [{ name: 'Молоко', price: 46.9 }, { name: 'Хліб', price: 32 }, { name: 'Сир', price: 333.7 }] }) }] } }] }) }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { Keys.set('AQ.testkey1234567890abcdef'); U.seg.fin = 'overview'; go('finance'); }); await q.waitForTimeout(150);
    await q.click('[data-a=billNew]'); await q.waitForTimeout(350);
    await q.fill('#bAmount', '350'); await q.fill('#bName', 'Інтернет'); await q.evaluate(() => { $('#bNext').value = addDays(today(), 2); });
    await q.click('[data-a=billSave]'); await q.waitForTimeout(200);
    const b1 = await q.evaluate(() => ({ n: S.bills.length, cat: S.bills[0].cat, rem: REMINDER_PROVIDERS.flatMap(f => f()).filter(r => /^bill/.test(r.id)).map(r => ({ d: ymd(new Date(r.at)), page: r.page })), card: !!$('#view [data-a=billPay]') }));
    ok(b1.n === 1 && b1.cat === 'utils' && b1.rem.length === 2 && b1.rem.every(r => r.page === 'bills') && b1.card, 'регулярний платіж: картка в «Огляді», нагадування за 3 дні й у день');
    await q.click('#view [data-a=billPay]'); await q.waitForTimeout(200);
    ok(await q.evaluate(() => S.tx.some(t => t.amount === 350 && /Інтернет/.test(t.note)) && S.bills[0].next === addMonthsYmd(addDays(today(), 2), 1)), '«Оплачено» → витрата і наступна дата через місяць');
    const [fc] = await Promise.all([q.waitForEvent('filechooser'), q.click('[data-a=receiptStart]')]); await fc.setFiles(fx('product.jpg'));
    await q.waitForSelector('#rcTotal', { timeout: 8000 }); await q.waitForTimeout(150);
    ok(await q.evaluate(() => $('#rcTotal').value === '412.6' && $('#rcStore').value === 'Сільпо' && /Позиції в чеку \(3\)/.test($('#sheetBody').textContent)), 'чек прочитано: сума, магазин, 3 позиції');
    await q.click('[data-a=receiptSave]'); await q.waitForTimeout(200);
    ok(await q.evaluate(() => { const t = S.tx.find(x => x.amount === 412.6); return t && t.cat === 'food' && /Сільпо: Молоко, Хліб, Сир/.test(t.note) && !!t.photo; }), 'витрату з чека записано разом із фото чека');
    // чек з різними товарами → кілька витрат за категоріями, знижка розподілена пропорційно
    await q.unroute('**/generativelanguage.googleapis.com/**');
    await q.route('**/generativelanguage.googleapis.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: JSON.stringify(
      { ok: true, store: 'АТБ', date: '', total: 270, cat: 'food', items: [{ name: 'Молоко', price: 50, cat: 'food' }, { name: 'Хліб', price: 30, cat: 'food' }, { name: 'Порошок', price: 150, cat: 'shopping' }, { name: 'Шампунь', price: 70, cat: 'beauty' }] }) }] } }] }) }));
    const [fc2] = await Promise.all([q.waitForEvent('filechooser'), q.click('[data-a=receiptStart]')]); await fc2.setFiles(fx('product.jpg'));
    await q.waitForSelector('.rc-grp', { timeout: 8000 }); await q.waitForTimeout(150);
    const rg = await q.evaluate(() => ({ g: $$('.rc-grp').length, btn: $('[data-a=receiptSave]').textContent }));
    ok(rg.g === 3 && /3 витрати/.test(rg.btn), 'чек розкладено на 3 категорії ' + JSON.stringify(rg));
    await q.evaluate(() => { const s = $$('.rc-sel').find(x => x.closest('.rc-item').textContent.includes('Шампунь')); s.value = 'health'; s.dispatchEvent(new Event('change', { bubbles: true })); }); await q.waitForTimeout(100);
    ok(await q.evaluate(() => U.rc.r.items.find(i => i.name === 'Шампунь').cat === 'health' && $$('.rc-grp').length === 3), 'категорію позиції можна змінити вручну');
    await q.click('[data-a=receiptSave]'); await q.waitForTimeout(200);
    const rt = await q.evaluate(() => S.tx.filter(t => /^АТБ/.test(t.note)).map(t => [t.cat, t.amount, !!t.photo]));
    const rsum = rt.reduce((a, x) => a + x[1], 0);
    ok(rt.length === 3 && Math.abs(rsum - 270) < 0.001 && rt.find(x => x[0] === 'shopping')[1] === 135 && rt.find(x => x[0] === 'health')[1] === 63 && rt.filter(x => x[2]).length === 1,
      'записано 3 витрати за категоріями, разом рівно сума чека (знижка пропорційно) ' + JSON.stringify(rt));
    await q.evaluate(() => { window.__openPage('week'); }); await q.waitForTimeout(200);
    ok(await q.evaluate(() => U.stack.at(-1).page === 'week' && /Цей тиждень/.test($('#view').textContent)), 'сповіщення «Підсумок тижня» відкриває сторінку підсумку');
    ok(await q.evaluate(() => REMINDER_PROVIDERS.flatMap(f => f()).some(r => /^week-/.test(r.id) && new Date(r.at).getDay() === 0 && new Date(r.at).getHours() === 19)), 'підсумок тижня — неділя, 19:00');
    ok(e2.length === 0, 'без JS-помилок (платежі/чек/тиждень) ' + e2.join('; '));
    await q.close();
  }

  console.log('8p. Голос, спільний список, автокопія');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.addInitScript(() => {
      window.__said = ['завтра о 10 стоматолог', 'витратила 250 на каву', 'купити молоко, хліб і яйця'];
      window.__bk = { uri: false, data: '' }; window.__shared = [];
      window.AndroidBridge = {
        listenStart: () => { const t = window.__said.shift() || ''; setTimeout(() => { window.__voiceReady && window.__voiceReady(); window.__voiceRms && window.__voiceRms(6); window.__voicePartial && window.__voicePartial(t.split(' ').slice(0, 2).join(' ')); window.__seenOv = (window.__seenOv || 0) + (document.querySelector('#vcOv .voice-visualizer') ? 1 : 0); }, 30); setTimeout(() => window.__voiceCb(t), 120); }, listenStop: () => {},
        share: t => window.__shared.push(t),
        pickBackup: () => { window.__bk.uri = true; setTimeout(() => window.__bkPicked(true), 30); }, hasBackup: () => window.__bk.uri, backupName: () => 'LAD-backup.json',
        writeBackup: j => { window.__bk.data = j; return true; }, forgetBackup: () => { window.__bk.uri = false; }, openBackup: () => setTimeout(() => window.__bkOpened(window.__bk.data), 30)
      };
    });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => go('home')); await q.waitForTimeout(150);
    // no Gemini key → offline parser
    await q.click('#top [data-a=voiceStart]'); await q.waitForSelector('[data-a=vcSave]', { timeout: 4000 });
    await q.waitForTimeout(300);
    ok(await q.evaluate(() => window.__seenOv >= 1 && !document.querySelector('#vcOv')), 'власне вікно «Говоріть…» з хвилею показано і закрито після фрази');
    ok(await q.evaluate(() => !!U.vc && U.vc.r.kind === 'event' && U.vc.r.date === addDays(today(), 1) && U.vc.r.time === '10:00' && /Стоматолог/.test(U.vc.r.title)), '«завтра о 10 стоматолог» → подія на завтра о 10:00');
    await q.click('[data-a=vcSave]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.events.some(e => /Стоматолог/.test(e.title) && e.time === '10:00')), 'подію додано');
    await q.click('#top [data-a=voiceStart]'); await q.waitForSelector('[data-a=vcSave]', { timeout: 4000 });
    await q.click('[data-a=vcSave]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.tx.some(t => t.type === 'exp' && t.amount === 250)), '«витратила 250 на каву» → витрата 250 ₴');
    await q.click('#top [data-a=voiceStart]'); await q.waitForSelector('[data-a=vcSave]', { timeout: 4000 });
    await q.click('[data-a=vcSave]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => ['молоко', 'хліб', 'яйця'].every(n => S.shop.some(i => i.name === n))), '«купити молоко, хліб і яйця» → 3 товари в покупки');
    // shared list
    await q.evaluate(() => go('shop')); await q.waitForTimeout(150);
    await q.click('#top [data-a=shopShare]'); await q.waitForTimeout(100);
    const sent = await q.evaluate(() => window.__shared.at(-1));
    ok(/☐ молоко/.test(sent) && /☐ яйця/.test(sent), 'список покупок надіслано текстом');
    await q.click('#top [data-a=shopPaste]'); await q.waitForTimeout(350);
    await q.fill('#plText', '🛒 Список покупок\n☐ Сметана — 300 г\n☐ Кріп\n\nНадіслано з ЛАД'); await q.click('[data-a=shopPasteDo]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.shop.some(i => i.name === 'Сметана' && i.qty === '300 г') && S.shop.some(i => i.name === 'Кріп') && !S.shop.some(i => /Надіслано/.test(i.name))), 'вставлений список додано в покупки');
    // backup
    await q.evaluate(() => settingsSheet('backup')); await q.waitForTimeout(250);
    await q.click('[data-a=bkPick]'); await q.waitForTimeout(400);
    ok(await q.evaluate(() => { const d = JSON.parse(window.__bk.data); return d.app === 'tanichka' && d.data.shop.length >= 5 && !!S.settings.lastBackup; }), 'автокопію увімкнено, перша копія записана у файл');
    await q.evaluate(() => { S.shop = []; save(); closeSheet(); settingsSheet(); }); await q.waitForTimeout(300);
    await q.click('[data-a=bkRestore]'); await q.waitForTimeout(400);
    ok(await q.evaluate(() => $('#impText') && $('#impText').value.length > 100), '«Відновити з файлу» підставляє копію в імпорт');
    ok(e2.length === 0, 'без JS-помилок (голос/список/копія) ' + e2.join('; '));
    await q.close();
  }

  console.log('8q. Віджет');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.addInitScript(() => { window.__w = null; window.__wq = '[]'; window.AndroidBridge = { setWidget: j => { window.__w = JSON.parse(j); }, takeWidgetToggles: () => { const x = window.__wq; window.__wq = '[]'; return x; } }; });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => {
      S.events.push({ id: 'e1', title: 'Стоматолог', date: today(), time: '10:30', note: '', important: true, remind: '' });
      S.tasks.push({ id: 't1', title: 'Купити квіти', note: '', prio: 2, due: today(), done: false });
      S.goals.push({ id: 'g1', type: 'habit', title: 'Читати', per: 'day', log: {}, attempts: [] }); save();
    });
    await q.waitForTimeout(1200);
    const w = await q.evaluate(() => window.__w);
    const t = await q.evaluate(() => today());
    ok(w && w.days[t].items.some(x => /10:30\s+Стоматолог/.test(x)) && w.days[t].items.some(x => /Купити квіти/.test(x)) && w.goals[0].title === 'Читати', 'віджет отримує події, плани й цілі на сьогодні');
    await q.evaluate(d => { window.__wq = JSON.stringify([{ id: 'g1', date: d, on: true }]); window.__onResume && window.__onResume(); }, t); await q.waitForTimeout(300);
    ok(await q.evaluate(() => Goals.doneToday(S.goals[0])), 'галочка, поставлена на віджеті, зʼявляється в додатку');
    ok(e2.length === 0, 'без JS-помилок (віджет) ' + e2.join('; '));
    await q.close();
  }

  console.log('8r. Голос + Gemini: миттєво, потім уточнення');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    let model = '';
    await q.route('**/generativelanguage.googleapis.com/**', async r => { model = r.request().url().match(/models\/([^:]+)/)[1]; await new Promise(x => setTimeout(x, 1500));
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: JSON.stringify({ kind: 'expense', title: 'Кава з подругою', amount: 250, cat: 'cafe', date: '', time: '', items: [] }) }] } }] }) }); });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const t0 = Date.now();
    await q.evaluate(() => { Keys.set('AQ.testkey1234567890abcdef'); startVoice('витратила 250 на каву з подругою'); });
    await q.waitForSelector('[data-a=vcSave]', { timeout: 3000 }); const first = Date.now() - t0;
    const early = await q.evaluate(() => ({ kind: U.vc.r.kind, amt: U.vc.r.amount, ai: !!$('.vc-ai') }));
    ok(first < 600 && early.kind === 'expense' && early.amt === 250 && early.ai, `результат одразу (${first} мс), Gemini уточнює у фоні`);
    await q.waitForTimeout(2000);
    ok(await q.evaluate(() => U.vc.r.cat === 'cafe' && !$('.vc-ai')) && model === 'gemini-2.5-flash-lite', 'уточнення від найшвидшої моделі (flash-lite) підставлено');
    await q.close();
  }

  console.log('8s. Голос: ключові слова, дата видна й редагується');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => { const a = parseLocal('запиши у витрати купівлю телевізора за 13890 грн'); const b = parseLocal('післязавтра подія день народження Олі'); return { a, b, d2: addDays(today(), 2) }; });
    ok(r.a.kind === 'expense' && r.a.amount === 13890 && r.a.title === 'Купівлю телевізора', '«запиши у витрати … 13890 грн» → одразу витрата 13 890 ₴');
    ok(r.b.kind === 'event' && r.b.date === r.d2 && r.b.title === 'День народження Олі', '«післязавтра подія …» → подія на післязавтра');
    await q.evaluate(() => startVoice('на 10:00 манікюр')); await q.waitForTimeout(400);
    ok(await q.evaluate(() => $('#vcDate').value === today() && /Сьогодні/.test($('#sheetBody').textContent)), 'дату видно у вікні');
    await q.click('[data-a=vcKind][data-v=income]'); await q.waitForTimeout(150);
    await q.click('[data-a=vcKind][data-v=shop]'); await q.waitForTimeout(150);
    await q.click('[data-a=vcKind][data-v=event]'); await q.waitForTimeout(150);
    await q.evaluate(() => { $('#vcDate').value = addDays(today(), 3); }); await q.click('[data-a=vcSave]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.events.some(e => e.title === 'Манікюр' && e.date === addDays(today(), 3) && e.time === '10:00')), 'тип перемикається без помилок, змінена дата зберігається');
    ok(e2.length === 0, 'без JS-помилок (голос) ' + e2.join('; '));
    await q.close();
  }

  console.log('8t. Головна: перегортання «Цілі» ⇄ «Мої плани»');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { S.goals.push({ id: 'g1', type: 'habit', title: 'Читати', per: 'day', log: {}, attempts: [] }); S.tasks.push({ id: 't1', title: 'Помити авто', prio: 2, due: '', done: false, note: '' }); save(); go('home'); });
    await q.waitForTimeout(300);
    // дизайн Figma: «Плани · Цілі · Події», дата — у шапці картки «Сьогодні»
    ok(await q.locator('#hpager > section').count() === 3 && await q.evaluate(() => $$('#hpStrip .hp-slot').length === 3 && !/\d\d\.\d\d\.\d{4}/.test($('#hpStrip').textContent) && /Усі плани/.test($('#hpager > section:nth-child(1) h2').textContent) && /Усі дати/.test($('#hpager > section:nth-child(1) .lc-date').textContent) && /Сьогодні/.test($('#hpager > section:nth-child(2) h2').textContent)), 'смужка з трьох вкладок; «Усі плани» / «Сьогодні» з датою справа, як у Цілях');
    ok(await q.evaluate(() => /Плани/.test($('#hpStrip .hp-slot[data-i="0"]').textContent) && /Події/.test($('#hpStrip .hp-slot[data-i="1"]').textContent) && /Цілі/.test($('#hpStrip .hp-slot[data-i="2"]').textContent)), 'порядок вкладок: «Плани · Події · Цілі»');
    await q.click('#hpStrip .hp-slot[data-i="2"]'); await q.waitForTimeout(700);
    ok(await q.evaluate(() => U.hpIdx === 2 && Math.abs($('#hpager').scrollLeft - 2 * $('#hpager').clientWidth) < 2 && !!$('#hpager > section:nth-child(3) [data-a=goalCheck]')), 'натискання на «Цілі» перегортає на цілі');
    await q.click('[data-a=goalCheck]'); await q.waitForTimeout(200);
    ok(await q.evaluate(() => U.hpIdx === 2 && $('#hpager').scrollLeft > $('#hpager').clientWidth + 100), 'після відмітки сторінка не стрибає');
    await q.evaluate(() => { const pg = $('#hpager'); pg.style.scrollSnapType = 'none'; pg.scrollLeft = pg.clientWidth * .3; hpSync(); });
    ok(await q.evaluate(() => /translateX\(3\d/.test($('#hpPill').style.transform) && /translateY\(-15/.test($('#hpStrip .hp-slot[data-i="1"] .hp-roll').style.transform)), 'перемикач і прокручування підпису рухаються синхронно з карткою (30% свайпу = 30% руху плашки)');
    await q.evaluate(() => { const pg = $('#hpager'); pg.scrollLeft = 2 * pg.clientWidth; pg.style.scrollSnapType = ''; }); await q.waitForTimeout(300);
    await q.click('#hpager > section:nth-child(3) .lc-date'); await q.waitForTimeout(150);
    ok(await q.locator('.hp-cal').count() === 1, 'натискання на дату відкриває календар');
    await q.evaluate(() => A.hpPick({ d: addDays(today(), -1) })); await q.waitForTimeout(150);
    await q.click('[data-a=goalCheck]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => !$('.hp-cal') && S.goals[0].log[addDays(today(), -1)] === 1), 'обрано вчора — відмітка зараховується за вчора');
    // Плани: за замовчуванням усі; день — через стрілочку; той самий день ще раз — знову всі
    const pl = await q.evaluate(() => {
      S.tasks.push({ id: 't2', title: 'Купити квіти', prio: 2, due: addDays(today(), 3), done: false, note: '' }); save();
      U.hpIdx = 0; U.planDate = ''; render();
      const all = $$('#hpager > section:nth-child(1) .lc-rows .item').length;
      A.hpCal(); const cal = !!$('.hp-cal'); A.hpPick({ d: addDays(today(), 3) });
      const day = { n: $$('#hpager > section:nth-child(1) .lc-rows .item').length, t: $('#hpager > section:nth-child(1) h2').textContent.trim() };
      A.hpCal(); const allBtn = !!$('.hp-cal [data-a=hpPick][data-d=""]'); A.hpPick({ d: '' });
      return { all, cal, day, allBtn, back: $('#hpager > section:nth-child(1) h2').textContent.trim(), ev: U.evDate };
    });
    ok(pl.all === 2 && pl.cal && pl.day.n === 1 && !/Усі/.test(pl.day.t) && pl.allBtn && /Усі плани/.test(pl.back) && pl.ev === '', 'Плани: усі → обраний день → кнопка «Усі плани» в календарі; дата Подій не змінилась ' + JSON.stringify(pl));
    const evd = await q.evaluate(() => { U.hpIdx = 1; render(); A.hpCal(); A.hpPick({ d: addDays(today(), 1) }); return { t: $('#hpager > section:nth-child(2) h2').textContent.trim(), p: U.planDate }; });
    ok(/Завтра/.test(evd.t) && evd.p === '', 'Події: за замовчуванням сьогодні, через стрілочку — інший день ' + JSON.stringify(evd));
    const sl = await q.evaluate(() => { U.planDate = ''; U.hpIdx = 0; render(); return $$('#hpStrip .hp-slot').map(x => x.textContent.replace(/\s+/g, ' ').trim()); });
    ok(/Плани.*Усі плани/.test(sl[0]) && /Події.*(Сьогодні|Завтра)/.test(sl[1]) && /^Цілі[^А-Яа-яІіЇїЄє]*Цілі/.test(sl[2]) && !/Сьогодні|Вчора|Завтра/.test(sl[2]), 'підпис Планів і Подій прокручується в «Усі плани» / «Сьогодні», Цілі — без змін ' + JSON.stringify(sl));
    await q.evaluate(() => { U.evDate = ''; U.hpIdx = 0; render(); });
    ok(e2.length === 0, 'без JS-помилок (перегортання) ' + e2.join('; '));
    await q.close();
  }

  console.log('8u. План → подія');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { S.tasks.push({ id: 't1', title: 'Записатись до лікаря', prio: 3, due: addDays(today(), 2), done: false, note: 'взяти направлення' }); save(); go('home'); A.taskEdit({ id: 't1' }); });
    await q.waitForTimeout(400); await q.click('[data-a=taskToEvent]'); await q.waitForTimeout(400);
    ok(await q.evaluate(() => !S.tasks.length && S.events.some(e => e.title === 'Записатись до лікаря' && e.date === addDays(today(), 2) && e.important && e.note === 'взяти направлення') && !!$('#eTime')), 'план перенесено в події (дата, нотатка, важливість) і відкрито, щоб вказати час');
    ok(e2.length === 0, 'без JS-помилок (план → подія) ' + e2.join('; '));
    await q.close();
  }

  console.log('8v. Голос: розбір фраз, час у плані, гортання головної');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const v = await q.evaluate(() => [parseLocal('запиши в план відвідування стоматолога 23 числа на 10 годину'), parseLocal('витрата 250 грн кава'),
      parseLocal('запис до лікаря 5 грудня о 9 ранку'), parseLocal('нагадай візит до перукаря в пятницю на 3 годину дня')]);
    ok(v[0].kind === 'task' && v[0].title === 'Стоматолог' && v[0].date.endsWith('-23') && v[0].time === '10:00', 'план «Стоматолог» на 23-те о 10:00 ' + JSON.stringify(v[0]));
    ok(v[1].title === 'Кава' && v[1].amount === 250, 'витрата «Кава» 250');
    ok(v[2].title === 'Лікар' && v[2].time === '09:00' && v[2].date.endsWith('-12-05'), 'лікар 5 грудня о 9:00');
    ok(v[3].title === 'Перукар' && v[3].time === '15:00', 'перукар о 15:00');
    await q.evaluate(() => { U.vc = { text: 'x', r: vcNorm({ kind: 'task', title: 'Стоматолог', date: addDays(today(), 1), time: '10:00' }) }; voiceSheet(); });
    await q.waitForTimeout(300);
    ok(await q.locator('#vcTime').count() === 1, 'у голосовому вікні для плану є час');
    await q.click('[data-a=vcSave]'); await q.waitForTimeout(300);
    ok(await q.evaluate(() => S.tasks[0].time === '10:00' && $$('.item .pill').some(x => x.textContent.includes('10:00'))), 'план збережено з часом, час видно в списку');
    ok(await q.evaluate(() => { A.taskEdit({ id: S.tasks[0].id }); return $('#tTime').value === '10:00'; }), 'у вікні плану є поле «Час»');
    ok(await q.evaluate(() => REMINDER_PROVIDERS.flatMap(f => f()).some(r => r.id.startsWith('task-'))), 'нагадування для плану з часом');
    await q.evaluate(() => { closeSheet(); S.goals.push({ id: 'g1', type: 'habit', title: 'Біг', per: 'day', times: 1, log: {}, attempts: [] }); save(); go('home'); });
    await q.waitForTimeout(400);
    const g = await q.evaluate(() => { const pg = $('#hpager'), tb = $('.tabbar'); return { bottom: pg.getBoundingClientRect().bottom, tb: innerHeight - tb.offsetHeight, oy: getComputedStyle(pg).overflowY }; });
    ok(Math.abs(g.bottom - g.tb) < 3 && g.oy === 'hidden', 'гортання вбік працює до самого низу, вертикально блок не прокручується ' + JSON.stringify(g));
    ok(e2.length === 0, 'без JS-помилок (голос/план) ' + e2.join('; '));
    await q.close();
  }

  console.log('8x. Відкладене на хотілку — не витрата');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => {
      S.wishes.push({ id: 'w1', title: 'Навушники', price: 3000, status: 'saving', prio: 2, created: Date.now() });
      Fin.add({ type: 'inc', amount: 10000, cat: 'salary', note: '', date: today() });
      Fin.add({ type: 'exp', amount: 400, cat: 'food', note: '', date: today() });
      Fin.add({ type: 'save', amount: 1000, wishId: 'w1', note: '', date: today() });
      save(); U.seg.fin = 'overview'; go('finance');
      const st = Fin.stats(today(), today());
      const ops = $$('#view .list .item').length;
      U.seg.fin = 'ops'; U.finFilter.type = 'all'; render(); const opsAll = $$('#view .list .item').length;
      U.finFilter.type = 'save'; render(); const opsSave = $$('#view .list .item').length;
      return { exp: st.exp, bal: st.bal, total: Fin.totalBalance(), ops, opsAll, opsSave, wish: Wishes.saved(S.wishes[0]) };
    });
    ok(r.exp === 400 && r.bal === 9600 && r.total === 9600, 'відкладене не входить у витрати і не зменшує баланс ' + JSON.stringify(r));
    ok(r.ops === 2 && r.opsAll === 2 && r.opsSave === 1, 'у списку операцій лише доходи/витрати; відкладене — тільки у фільтрі «Відкладено»');
    ok(r.wish === 1000, 'на хотілці накопичено 1000');
    ok(e2.length === 0, 'без JS-помилок (відкладене) ' + e2.join('; '));
    await q.close();
  }

  console.log('8y. Головна: перегортання завжди, події — третя вкладка');
  {
    const q = await b.newPage({ viewport: { width: 360, height: 800 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r1 = await q.evaluate(() => { go('home'); return { pager: !!$('#hpager'), slots: $$('#hpStrip .hp-slot').length, goalsEmpty: !!$('#hpager [data-a=goalNew]') }; });
    ok(r1.pager && r1.slots === 3 && r1.goalsEmpty, 'без цілей і подій — усі три вкладки, у «Цілях» кнопка «Додати ціль» ' + JSON.stringify(r1));
    const r2 = await q.evaluate(() => {
      S.events.push({ id: 'e1', title: 'Кіт срав', date: today(), time: '', note: '', important: true, remind: '' }); save(); render();
      const names = $$('#hpStrip .hp-slot .hp-l:first-child').map(x => x.textContent.trim());
      return { slots: names.length, names, secs: $('#hpager').children.length, inToday: $$('#view h2').filter(h => h.textContent === 'Сьогодні' && !h.closest('#hpager')).length > 0, ev: $('#hpager').children[1].textContent.includes('Кіт срав'), fit: $$('#hpStrip .hp-slot').every(s => s.scrollWidth <= s.clientWidth + 1) };
    });
    ok(r2.slots === 3 && /^Події/.test(r2.names[1]) && r2.secs === 3 && r2.ev && !r2.inToday && r2.fit, 'є подія — бейдж на «Події», подія в картці вкладки, окремого блоку «Сьогодні» немає ' + JSON.stringify(r2));
    await q.evaluate(() => A.hpGo({ i: 2 })); await q.waitForTimeout(700);
    ok(await q.evaluate(() => U.hpIdx === 2 && $$('#hpStrip .hp-slot')[2].classList.contains('on')), 'перегортання на «Події»');
    ok(e2.length === 0, 'без JS-помилок (3 вкладки) ' + e2.join('; '));
    await q.close();
  }

  console.log('8z. Цілі: значок за назвою, зрив — червоний день, старт наперед');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { navigate('goals'); goalSheet(); }); await q.waitForTimeout(300);
    await q.evaluate(() => $$('#sheetBody .seg button')[1].click());
    await q.fill('#gTitle', 'Алкоголь'); await q.waitForTimeout(100);
    const s1 = await q.evaluate(() => ({ label: $('#gStartL').textContent, ic: $('#gIcons button.on').dataset.v, max: $('#gStart').getAttribute('max') }));
    ok(s1.label === 'Почато' && s1.ic === '🍷' && !s1.max, 'відмова: без «Не курю», значок за назвою (алкоголь → 🍷), дату можна наперед ' + JSON.stringify(s1));
    await q.evaluate(() => { $('#gStart').value = addDays(today(), 1); A.goalSave({ id: '' }); });
    await q.waitForTimeout(300);
    const s2 = await q.evaluate(() => { const g = S.goals[0]; return { start: g.start, icon: g.icon, pend: Goals.pending().length, row: $('#view .goal-row').textContent }; });
    ok(s2.icon === '🍷' && s2.pend === 0 && /старт завтра/.test(s2.row), 'ціль зі стартом завтра: «старт завтра», не нагадує сьогодні ' + JSON.stringify(s2));
    const s3 = await q.evaluate(() => { const g = S.goals[0]; g.start = addDays(today(), -10); save(); navigate('goal', { id: g.id }); A.goalRelapse({ id: g.id });
      return { red: !!$('.goal-days i.today.bad'), sheet: $('#sheetBody').textContent.includes('Продовжити') && $('#sheetBody').textContent.includes('Почати спочатку'), clean: Goals.clean(g) }; });
    ok(s3.red && s3.sheet && s3.clean === 10, 'зрив — сьогодні червоний, пропонує «Продовжити» або «Почати спочатку» ' + JSON.stringify(s3));
    const s4 = await q.evaluate(() => { A.goalSlipKeep(); const g = S.goals[0]; return { start: g.start === addDays(today(), -10), slip: Goals.slipOn(g, today()) }; });
    ok(s4.start && s4.slip, '«Продовжити» — рахунок не скидається');
    const s5 = await q.evaluate(() => { const g = S.goals[0]; A.goalRelapse({ id: g.id }); const off = !Goals.slipOn(g, today()); A.goalRelapse({ id: g.id }); A.goalSlipReset({ id: g.id }); return { off, start: g.start === today(), att: g.attempts.length }; });
    ok(s5.off && s5.start && s5.att === 1, 'повторне натискання прибирає зрив; «Почати спочатку» — новий відлік');
    ok(e2.length === 0, 'без JS-помилок (цілі) ' + e2.join('; '));
    await q.close();
  }

  console.log('8fab. «+» додає те, що зараз відкрито');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(async () => {
      const W = ms => new Promise(r => setTimeout(r, ms));
      S.events.push({ id: 'e1', title: 'Кіт', date: today(), time: '', note: '', important: true, remind: '' });
      S.debts.push({ id: 'd1', who: 'Оля', amount: 500, dir: 'in', date: today(), due: '', note: '', pays: [], closed: false });
      S.wishes.push({ id: 'w1', title: 'Навушники', price: 3000, status: 'saving', prio: 2, created: Date.now() }); save();
      const out = {};
      const h2 = async () => { await W(60); const t = ($('#sheetBody h2') || $('.dlg h3') || $('.dlg') || {}).textContent || ''; closeSheet(); document.querySelectorAll('.dlg-wrap, .ask').forEach(x => x.remove && x.remove()); await W(60); return t.trim().slice(0, 30); };
      go('home');
      for (const i of [0, 1, 2]) { U.hpIdx = i; A.fab(); out['home' + i] = await h2(); }
      navigate('goal', { id: 'x' });
      U.stack = []; go('more'); navigate('goals'); A.fab(); out.goals = await h2();
      U.stack = []; go('finance'); A.fab(); out.fin = await h2();
      return out;
    });
    ok(/план/i.test(r.home0) && /справ|поді/i.test(r.home1) && /ціль/i.test(r.home2), '«+» на головній: Плани → план, Події → подія, Цілі → ціль ' + JSON.stringify(r));
    ok(/ціль/i.test(r.goals) && /витрат/i.test(r.fin), '«+» у цілях — ціль, у фінансах — витрата');
    ok(e2.length === 0, 'без JS-помилок (+) ' + e2.join('; '));
    await q.close();
  }

  console.log('8nag. Червона позначка на «Ще» видно на плитці');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => { S.goals.push({ id: 'g1', type: 'quit', title: 'Алкоголь', time: '00:00', start: addDays(today(), -3), log: {}, attempts: [] }); save(); go('more');
      const t = $('.tile[data-page=goals]'); return { tab: $('#tabbar [data-tab=more]').classList.contains('nag'), badge: t.querySelector('.tile-badge')?.textContent, n: $$('.tile-badge').length }; });
    ok(r.tab && r.badge === '1' && r.n === 1, 'крапка на «Ще» — і такий самий значок на плитці «Цілі та звички» ' + JSON.stringify(r));
    const r0 = await q.evaluate(() => { S.goals[0].time = '23:59'; render(); return { tab: $('#tabbar [data-tab=more]').classList.contains('nag'), n: $$('.tile-badge').length }; });
    ok(!r0.tab && r0.n === 0, 'до часу нагадування червоних позначок на «Ще» і плитці немає ' + JSON.stringify(r0));
    await q.close();
  }

  console.log('8g2. Він / вона');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => {
      const out = {};
      S.settings.name = 'Федір'; out.fedir = userGender(); S.settings.name = 'Таня'; out.tanya = userGender(); S.settings.name = 'Микола'; out.mykola = userGender();
      S.settings.name = 'Федір'; S.goals.push({ id: 'g1', type: 'quit', title: 'Куріння', start: addDays(today(), -5), log: {}, attempts: [] }); save();
      out.praise = PRAISE.map(f => f(570)).join(' | '); navigate('goal', { id: 'g1' }); out.btn = $('#view [data-a=goalRelapse]').textContent;
      settingsSheet('profile');
      return out;
    });
    await q.waitForTimeout(400); await q.click('#sheetBody [data-group=stGender][data-val=f]'); await q.waitForTimeout(150);
    Object.assign(r, await q.evaluate(() => { const o = { after: S.settings.gender, praiseF: PRAISE[4](570) }; closeSheet(); render(); o.btnF = $('#view [data-a=goalRelapse]').textContent; return o; }));
    ok(r.fedir === 'm' && r.tanya === 'f' && r.mykola === 'm', 'стать вгадується з імені (Федір — він, Таня — вона, Микола — він) ' + JSON.stringify(r));
    ok(/Король самоконтролю/.test(r.praise) && /неймовірний/.test(r.praise) && !/Королева|неймовірна/.test(r.praise) && r.btn === 'Зірвався', 'для нього: «Король», «неймовірний», «Зірвався»');
    ok(r.after === 'f' && /Королева/.test(r.praiseF) && r.btnF === 'Зірвалась', 'у профілі можна вибрати «Вона» — тексти змінюються ' + JSON.stringify(r));
    ok(e2.length === 0, 'без JS-помилок (він/вона) ' + e2.join('; '));
    await q.close();
  }

  console.log('8na. Кнопки в пуші цілей');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.addInitScript(() => { window.__q = []; window.AndroidBridge = { takeWidgetToggles: () => { const r = JSON.stringify(window.__q); window.__q = []; return r; } }; });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => {
      S.settings.name = 'Федір';
      S.goals.push({ id: 'g1', type: 'quit', title: 'Алкоголь', start: addDays(today(), -5), log: {}, attempts: [], time: '20:00' },
        { id: 'g2', type: 'habit', title: 'Біг', per: 'day', log: {}, attempts: [], time: '20:00' }); save();
      const rem = REMINDER_PROVIDERS.flatMap(f => f()).filter(x => x.goal);
      const q1 = rem.find(x => x.goal === 'g1'), h1 = rem.find(x => x.goal === 'g2');
      window.__q = [{ id: 'g1', date: today(), on: true, slip: true }, { id: 'g2', date: today(), on: true }];
      applyWidgetTicks();
      return { q1: [q1.a1, q1.a2, !!q1.date], h1: [h1.a1, h1.a2], slip: Goals.slipOn(S.goals[0], today()), done: Goals.doneOn(S.goals[1], today()) };
    });
    ok(r.q1[0] === '✓ Відмітити' && r.q1[1] === 'Зірвався' && r.q1[2] && r.h1[0] === '✓ Відмітити' && r.h1[1] === 'Не зробив', 'у пуші цілі-відмови — «✓ Відмітити» і «Зірвався», у звички — «✓ Відмітити» і «Не зробив» ' + JSON.stringify(r));
    ok(r.slip && r.done, 'натискання в пуші застосовуються в додатку (зрив — червоний день, відмітка — галочка)');
    ok(e2.length === 0, 'без JS-помилок (кнопки в пуші) ' + e2.join('; '));
    await q.close();
  }

  console.log('8bk. Книги, календар без пропуску місяця, події не в минулому');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 }, hasTouch: true });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    await q.addInitScript(() => {
      const gb = { items: [{ id: 'a', volumeInfo: { title: 'Кобзар', authors: ['Тарас Шевченко'], publishedDate: '1840', pageCount: 704, description: '<p>Збірка <b>віршів</b>.</p>', imageLinks: { thumbnail: 'http://books.google.com/x.jpg&edge=curl' } } },
        { id: 'b', volumeInfo: { title: 'Кобзар', authors: ['Тарас Шевченко'], publishedDate: '1840' } }] };
      window.__gem = 0;
      window.AndroidBridge = {
        hasApiKey: () => true,
        http: (m, url, body, h, id) => setTimeout(() => window.__httpCb(id, 200, url.includes('googleapis') ? JSON.stringify(gb) : JSON.stringify({ docs: [] })), 30),
        gemini: (model, body, id) => { window.__gem++; setTimeout(() => window.__httpCb(id, 200, JSON.stringify({ candidates: [{ content: { parts: [{ text: '{"short":"Головна книга української поезії.","genre":"Поезія"}' }] } }] })), 30); }
      };
    });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { go('more'); navigate('books'); A.fab(); }); await q.waitForTimeout(350);
    await q.fill('#bkQ', 'Кобзар'); await q.click('[data-a=bookFind]'); await q.waitForTimeout(300);
    const r1 = await q.evaluate(() => ({ n: $$('#bkRes [data-a=bookPick]').length, cover: (U.bookRes.list[0] || {}).cover, desc: (U.bookRes.list[0] || {}).desc }));
    ok(r1.n === 1 && r1.cover === 'https://books.google.com/x.jpg' && r1.desc === 'Збірка віршів.', 'пошук книги: дублікати злиті, обкладинка https, опис без HTML ' + JSON.stringify(r1));
    await q.click('[data-a=bookPick][data-i="0"]'); await q.waitForTimeout(400);
    const r2 = await q.evaluate(() => { const b = S.books[0]; return { st: b.status, pages: b.pages, short: b.short, genre: b.genre, page: (U.stack[U.stack.length - 1] || {}).page, txt: $('#view').textContent }; });
    ok(r2.st === 'want' && r2.pages === 704 && r2.page === 'book' && /704 сторінки/.test(r2.txt), 'книга додана в «Хочу», відкрито картку: сторінки, рік ' + JSON.stringify(r2).slice(0, 200));
    ok(r2.short === 'Головна книга української поезії.' && /Коротко/.test(r2.txt), 'Gemini коротко описав книгу');
    await q.evaluate(() => A.bookStatus({ id: S.books[0].id, v: 'reading' })); await q.click('[data-a=bookAddPages][data-n="50"]'); await q.waitForTimeout(100);
    ok(await q.evaluate(() => S.books[0].page === 50 && !!S.books[0].started), 'читаю: +50 сторінок, дата початку');
    await q.evaluate(() => A.bookStatus({ id: S.books[0].id, v: 'done' })); await q.click('[data-a=bookRate][data-n="4"]'); await q.waitForTimeout(100);
    ok(await q.evaluate(() => S.books[0].rating === 4 && S.books[0].page === 704 && !!S.books[0].finished), 'прочитано: оцінка 4 ★');
    ok(await q.evaluate(() => { const b = { title: 'Без обкладинки', authors: 'Автор' }; return /bk-cover gen/.test(bookCover(b, 'm')); }), 'немає обкладинки — малюється своя');
    // calendar: one swipe = one month
    await q.evaluate(() => { U.stack = []; U.calView = 'month'; U.cal = { y: 2026, m: 10 }; go('calendar'); }); await q.waitForTimeout(200);
    await q.evaluate(() => { const el = $('#cgrid'), r = el.getBoundingClientRect(), y = r.top + 80, x = r.left + 300;
      const t = cx => new Touch({ identifier: 3, target: el, clientX: cx, clientY: y });
      el.dispatchEvent(new TouchEvent('touchstart', { bubbles: true, touches: [t(x)], changedTouches: [t(x)] }));
      el.dispatchEvent(new TouchEvent('touchend', { bubbles: true, touches: [], changedTouches: [t(x - 150)] })); });
    await q.waitForTimeout(200);
    ok(await q.evaluate(() => U.cal.y === 2026 && U.cal.m === 11), 'календар: один свайп — один місяць (листопад → грудень)');
    // events: not in the past
    const r3 = await q.evaluate(() => { eventSheet(null, addDays(today(), -3)); const v = $('#eDate').value, min = $('#eDate').getAttribute('min');
      $('#eTitle').value = 'Тест'; $('#eDate').value = addDays(today(), -2); A.eventSave({ id: '' }); const n = S.events.length; closeSheet(); return { v, min, n, ok: v === today() && min === today() }; });
    ok(r3.ok && r3.n === 0, 'нову подію не можна записати на минулу дату ' + JSON.stringify(r3));
    ok(e2.length === 0, 'без JS-помилок (книги/календар) ' + e2.join('; '));
    await q.close();
  }

  console.log('8w. Gemini: старі моделі вимкнено (404) → знаходить доступну');
  {
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    await q.addInitScript(() => {
      window.__calls = [];
      window.AndroidBridge = {
        hasApiKey: () => true,
        geminiModels: id => setTimeout(() => window.__httpCb(id, 200, JSON.stringify({ models: [
          { name: 'models/gemini-3.0-flash', supportedGenerationMethods: ['generateContent'] }, { name: 'models/gemini-3.0-flash-lite', supportedGenerationMethods: ['generateContent'] },
          { name: 'models/text-embedding-004', supportedGenerationMethods: ['embedContent'] }] })), 30),
        gemini: (model, body, id) => { window.__calls.push(model); setTimeout(() => window.__httpCb(id, model.startsWith('gemini-3') ? 200 : 404,
          model.startsWith('gemini-3') ? JSON.stringify({ candidates: [{ content: { parts: [{ text: 'ok' }] } }] }) : JSON.stringify({ error: { message: 'models/' + model + ' is not found' } })), 20); }
      };
    });
    await q.goto(URL);
    const r = await q.evaluate(async () => { try { const a = await gemini({ contents: [] }); const b2 = await gemini({ contents: [] }, { fast: true, noCache: true }); return { a: a.text, b: b2.text, calls: window.__calls }; } catch (e) { return { err: e.message }; } });
    ok(r.a === 'ok' && r.b === 'ok' && r.calls.includes('gemini-3.0-flash'), 'знайдено нову модель і отримано відповідь ' + JSON.stringify(r));
    ok(r.calls && r.calls[r.calls.length - 1] === 'gemini-3.0-flash-lite', 'швидкий режим одразу бере знайдену lite-модель');
    await q.close();
  }

  console.log('8ai. Gemini → Claude, якщо Gemini не впорався');
  {
    const q = await ctx.newPage(); const ea = []; q.on('pageerror', e => ea.push(e.message));
    const calls = [];
    await q.route('**/generativelanguage.googleapis.com/**', r => { calls.push('gemini'); r.fulfill({ status: 429, contentType: 'application/json', body: JSON.stringify({ error: { message: 'quota' } }) }); });
    await q.route('**/api.anthropic.com/**', r => { calls.push('claude:' + JSON.parse(r.request().postData()).model + ':' + r.request().headers()['anthropic-version']);
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ stop_reason: 'end_turn', content: [{ type: 'thinking', thinking: '' }, { type: 'text', text: '{"ok":true}' }] }) }); });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const noClaude = await q.evaluate(async () => { Keys.set('AQ.testkey1234567890abcdef'); try { await gemini({ contents: [{ parts: [{ text: 'x' }] }] }); return 'ok'; } catch (e) { return e.message; } });
    ok(/забагато запитів/.test(noClaude) && !calls.some(c => c.startsWith('claude')), 'без ключа Claude — звичайне повідомлення від ЛАД, Claude не викликається ' + noClaude);
    const withClaude = await q.evaluate(async () => { ClaudeKeys.set('sk-ant-test-1234567890'); const r = await gemini({ contents: [{ parts: [{ text: 'x' }] }], generationConfig: { responseMimeType: 'application/json' } }); return r.text; });
    ok(withClaude === '{"ok":true}' && calls.includes('claude:claude-haiku-5-5:2026-10-21'), 'Gemini не впорався → відповідь від Claude ' + calls.join(','));
    calls.length = 0;
    await q.evaluate(async () => { S.settings.ai = 'claude'; await gemini({ contents: [{ parts: [{ text: 'x' }] }] }); });
    ok(calls[0] && calls[0].startsWith('claude') && !calls.includes('gemini'), 'основний Claude — питаємо його першим ' + calls.join(','));
    await q.evaluate(() => { S.settings.ai = 'gemini'; save(); go('home'); A.settings(); }); await q.waitForTimeout(300);
    await q.click('[data-a=stOpen][data-v=ai]'); await q.waitForTimeout(300);
    ok(await q.locator('#sheetBody [data-a=useg], #sheetBody .seg button').count() >= 2, '«ШІ для ЛАД»: Gemini і Claude в одному розділі, можна обрати, кого питати першим');
    // Gemini відповів «не знаю» (порожній опис) → ЛАД питає Claude з веб-пошуком
    await q.unroute('**/generativelanguage.googleapis.com/**'); await q.unroute('**/api.anthropic.com/**');
    let tools = null;
    await q.route('**/generativelanguage.googleapis.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: '{"short":"","genre":""}' }] } }] }) }));
    await q.route('**/api.anthropic.com/**', r => { tools = JSON.parse(r.request().postData()).tools;
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ stop_reason: 'end_turn', content: [{ type: 'text', text: '{"short":"Роман про юнака Еміля.","genre":"Роман"}' }] }) }); });
    const bk = await q.evaluate(async () => { S.settings.ai = 'gemini'; const b = { id: 'bx', title: 'Книга Еміля', authors: 'Ілларіон Павлюк', status: 'want' }; S.books.push(b); await Books.ai(b); return b.short; });
    ok(bk === 'Роман про юнака Еміля.' && tools && tools[0].type === 'web_search_20250305' && tools[0].max_uses === 2, 'Gemini не знає книги → ЛАД питає Claude з пошуком в інтернеті ' + bk);
    // каталоги нічого не знайшли → ЛАД сам шукає в інтернеті (Gemini з пошуком Google)
    await q.unroute('**/generativelanguage.googleapis.com/**');
    let gTools = null;
    await q.route('**/www.googleapis.com/books/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"items":[]}' }));
    await q.route('**/openlibrary.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"docs":[]}' }));
    for (const h of ['**/starylev.com.ua/**', '**/uk.wikipedia.org/**']) await q.route(h, r => r.fulfill({ status: 404, body: '' })); // без справжньої мережі
    await q.route('**/generativelanguage.googleapis.com/**', r => { const body = JSON.parse(r.request().postData()); gTools = body.tools;
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: 'Ось що знайшов: {"books":[{"title":"Книга Еміля","authors":"Ілларіон Павлюк","year":"2025","pages":784,"publisher":"Видавництво Старого Лева","desc":"Роман про Еміля.","url":"https://shop.example.com/emil","cover":""}]}' }] },
        groundingMetadata: { groundingChunks: [{ web: { uri: 'https://other.example.com/x' } }] } }] }) }); });
    // сторінка книгарні з обкладинкою в og:image
    await q.route('**/shop.example.com/**', r => r.fulfill({ status: 200, contentType: 'text/html', body: '<html><head><meta property="og:image" content="https://shop.example.com/covers/emil.jpg"></head></html>' }));
    await q.route('**/shop.example.com/covers/**', r => r.fulfill({ status: 200, contentType: 'image/jpeg', path: path.join(__dirname, 'fixtures', 'product.jpg') }));
    await q.evaluate(() => { closeSheet(); go('more'); navigate('books'); A.fab(); }); await q.waitForTimeout(350);
    await q.fill('#bkQ', 'Книга Еміля'); await q.click('[data-a=bookFind]');
    await q.waitForSelector('#bkRes .bk-web', { timeout: 8000 });
    const wf = await q.evaluate(() => ({ n: $$('#bkRes [data-a=bookPick]').length, t: $('#bkRes').textContent }));
    ok(wf.n === 1 && /Книга Еміля/.test(wf.t) && /знайдено в інтернеті/.test(wf.t) && gTools && gTools[0].google_search, 'у каталогах немає → ЛАД знайшов книгу в інтернеті (пошук Google) ' + JSON.stringify(wf).slice(0, 160));
    await q.click('#bkRes [data-a=bookPick]'); await q.waitForTimeout(300);
    ok(await q.evaluate(() => { const b = S.books.find(x => x.title === 'Книга Еміля' && x.cover === 'https://shop.example.com/covers/emil.jpg'); return !!b && b.pages === 784 && /Еміля/.test(b.desc); }), 'книгу з інтернету додано з обкладинкою зі сторінки книгарні, сторінками й описом');
    // книга без обкладинки → «Знайти обкладинку»
    const fc = await q.evaluate(async () => { const b = { id: 'nc', title: 'Колапс', authors: 'Макс Кідрук', status: 'want', cover: '' }; S.books.push(b);
      navigate('book', { id: 'nc' }); const btn = !!$('[data-a=bookCover]'); await A.bookCover({ id: 'nc' }); return { btn, cover: b.cover }; });
    ok(fc.btn && fc.cover === 'https://shop.example.com/covers/emil.jpg', 'кнопка «Знайти обкладинку» бере картинку зі сторінки книги ' + JSON.stringify(fc));
    // економія й запобіжник: Haiku, max_tokens, без fallbacks; облік токенів і вартості; місячний ліміт зупиняє Claude
    await q.unroute('**/api.anthropic.com/**'); let cb = null, cn = 0;
    await q.route('**/api.anthropic.com/**', r => { cn++; cb = JSON.parse(r.request().postData());
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ stop_reason: 'end_turn', content: [{ type: 'text', text: '{"ok":1}' }], usage: { input_tokens: 20000, output_tokens: 4000, server_tool_use: { web_search_requests: 2 } } }) }); });
    const us = await q.evaluate(async () => { S.aiUsage = null; S.settings.claudeLimit = 0.02; S.settings.ai = 'claude'; save();
      await claude({ contents: [{ parts: [{ text: 'x' }] }] }, { web: true });
      const u = AiUsage.get(); let blocked = '';
      try { await claude({ contents: [{ parts: [{ text: 'y' }] }] }); } catch (e) { blocked = e.message; }
      settingsSheet('claude'); return { m: u.m, blocked, ui: /Витрати на Claude/.test($('#sheetBody').textContent) && /Ліміт на місяць/.test($('#sheetBody').textContent) }; });
    ok(cb.model === 'claude-haiku-5-5' && cb.max_tokens === 1500 && !cb.fallbacks && (cb.tools || [])[0]?.max_uses === 2, 'Claude: Haiku 5.5, max_tokens 1500, вебпошук ≤ 2, без fallbacks ' + JSON.stringify({ m: cb.model, t: cb.max_tokens }));
    ok(us.m.calls === 1 && us.m.in === 20000 && us.m.out === 4000 && us.m.search === 2 && Math.abs(us.m.cost - 0.024) < 1e-6, 'облік: токени, пошуки й вартість ($0,002 + $0,002 + $0,02) ' + JSON.stringify(us.m));
    ok(cn === 1 && /ліміт/i.test(us.blocked) && us.ui, 'ліміт на місяць вичерпано — Claude більше не викликається; витрати видно в налаштуваннях ' + us.blocked);
    // автоматичні дії (без кнопки) — лише безкоштовний Gemini
    const fr = await q.evaluate(async () => { S.settings.claudeLimit = 1; S.aiUsage = null; Keys.set(''); const before = AiUsage.get().m.calls; let e = ''; try { await gemini({ contents: [{ parts: [{ text: 'z' }] }] }, { free: true }); } catch (x) { e = x.message; } return { calls: AiUsage.get().m.calls - before, e }; });
    ok(fr.calls === 0 && /ключ/i.test(fr.e), 'автоматичні запити ніколи не йдуть у платний Claude ' + JSON.stringify(fr));
    ok(ea.length === 0, 'без JS-помилок (ШІ) ' + ea.join('; '));
    await q.close();
  }

  console.log('8pq. Якість підбору продуктів');
  {
    const q = await ctx.newPage(); const eq = []; q.on('pageerror', e => eq.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => {
      const o = (title, price, packG) => ({ title, price, packG, kg: false, vol: false, packCount: 0, inStock: true });
      const mince = normIngredient({ name: 'Фарш яловичо-свинячий', qty: 500, unit: 'г', grams: 500, query: 'фарш', must: ['фарш'] });
      const m = bestOffers([o('Фарш рибний з лососевих сортів риби 500г', 74.8, 500), o('Фарш курячий 500г', 80, 500), o('Фарш яловичо-свинячий охолоджений 500г', 120, 500), o('Фарш рослинний соєвий 300г', 60, 300)], mince).map(x => x.title);
      const nut = normIngredient({ name: 'Мускатний горіх', qty: 1, unit: 'ч. л.', grams: 3, query: 'мускатний горіх', must: ['мускат'] });
      const n = bestOffers([o('Мускатний горіх мелений 10г', 35, 10), o('Приправа мускатний горіх 15г', 30, 15)], nut).map(x => x.title);
      const fish = normIngredient({ name: 'Фарш рибний', qty: 500, unit: 'г', grams: 500, query: 'фарш рибний', must: ['фарш'] });
      const f = bestOffers([o('Фарш рибний з лососевих сортів риби 500г', 74.8, 500), o('Фарш свинячий 500г', 90, 500)], fish).map(x => x.title);
      return { m, n, f };
    });
    ok(r.m.length === 1 && /яловичо-свинячий/.test(r.m[0]), 'мʼясний фарш: не рибний, не курячий і не рослинний, а саме яловичо-свинячий ' + JSON.stringify(r.m));
    ok(r.n.length >= 1 && r.n.some(t => /мелений/.test(t)), 'мускатний горіх мелений знаходиться (для спецій «мелений» — не стоп-слово) ' + JSON.stringify(r.n));
    ok(r.f.length === 1 && /рибний/.test(r.f[0]), 'рибний фарш: свинячий не пропонується ' + JSON.stringify(r.f));
    // ШІ прибирає те, що не підходить
    await q.route('**/generativelanguage.googleapis.com/**', rt => rt.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: '{"ok":{"0":[1]}}' }] } }] }) }));
    const v = await q.evaluate(async () => {
      Keys.set('AQ.testkey1234567890abcdef');
      const ing = { id: 'i1', name: 'Томати у власному соку', query: 'томати' };
      const res = { cells: { 'i1|atb': [{ title: 'Соус томатний 300г' }, { title: 'Томати очищені у власному соку 400г' }] } };
      await vetOffers([ing], res); return res.cells['i1|atb'].map(x => x.title);
    });
    ok(v.length === 1 && /власному соку/.test(v[0]), 'ЛАД перевіряє знайдені товари і прибирає невідповідні ' + JSON.stringify(v));
    ok(eq.length === 0, 'без JS-помилок (підбір продуктів) ' + eq.join('; '));
    await q.close();
  }

  console.log('8mv. Мій цикл лише для неї; фільми й серіали');
  {
    const q = await ctx.newPage(); const em = []; q.on('pageerror', e => em.push(e.message));
    await q.route('**/itunes.apple.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ results: [{ trackName: 'Дюна', releaseDate: '2021-10-21T07:00:00Z', artworkUrl100: 'https://is1.example.com/a/100x100bb.jpg', longDescription: 'Пол Атрід вирушає на Арракіс.', primaryGenreName: 'Фантастика' }] }) }));
    await q.route('**/api.tvmaze.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify([{ show: { name: 'Dune: Prophecy', premiered: '2024-11-17', image: { original: 'https://static.tvmaze.com/x.jpg' }, summary: '<p>Сестри Бене Ґессерит.</p>', genres: ['Drama'], webChannel: { name: 'Netflix' } } }]) }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const cg = await q.evaluate(() => {
      const tiles = () => $$('.tile[data-page]').map(t => t.dataset.page);
      S.settings.gender = 'm'; save(); go('more'); const m = tiles();
      S.settings.gender = 'f'; save(); render(); const f = tiles();
      S.cycle.periods.push({ id: 'p1', start: addDays(today(), -3), end: '' }); S.settings.gender = 'm'; save();
      return { m: m.includes('cycle'), f: f.includes('cycle'), movies: f.includes('movies'), calM: cycHidden(), rem: REMINDER_PROVIDERS.flatMap(fn => fn()).filter(r => /^cyc/.test(r.id)).length };
    });
    ok(!cg.m && cg.f && cg.movies && cg.calM && cg.rem === 0, '«він» — розділу «Мій цикл» немає (і в календарі, і нагадувань), «вона» — є; плитка «Фільми й серіали» ' + JSON.stringify(cg));
    await q.evaluate(() => { S.settings.gender = 'f'; S.cycle.periods = []; save(); go('more'); navigate('movies'); A.fab(); }); await q.waitForTimeout(350);
    await q.fill('#mvQ', 'Дюна'); await q.click('[data-a=movieFind]'); await q.waitForTimeout(400);
    const mr = await q.evaluate(() => ({ n: $$('#mvRes [data-a=moviePick]').length, t: $('#mvRes').textContent }));
    ok(mr.n === 2 && /Дюна/.test(mr.t) && /Фільм/.test(mr.t) && /Серіал/.test(mr.t), 'пошук: фільм (iTunes) і серіал (TVMaze) ' + JSON.stringify(mr).slice(0, 160));
    await q.evaluate(() => { const i = U.movieRes.list.findIndex(x => x.kind === 'series'); A.moviePick({ i }); }); await q.waitForTimeout(300);
    const mv = await q.evaluate(() => { const m = S.movies[0]; navigate('movie', { id: m.id });
      return { kind: m.kind, poster: m.poster, st: m.status, page: (U.stack.at(-1) || {}).page, desc: m.desc, where: (m.where || []).join(), card: /Де дивитися/.test($('#view').textContent),
        tabs: $$('#view .seg button').map(b => b.textContent.trim()), own: !!$('[data-a=movieOwnPoster]') }; });
    ok(mv.kind === 'series' && mv.poster === 'https://static.tvmaze.com/x.jpg' && mv.desc === 'Сестри Бене Ґессерит.' && mv.where === 'Netflix' && mv.card && mv.tabs.join() === 'Хочу,Переглянуто' && mv.own,
      'серіал додано з постером і «Де дивитися: Netflix»; лише «Хочу / Переглянуто»; кнопка «Своя обкладинка» ' + JSON.stringify(mv));
    const ls = await q.evaluate(() => { U.stack = []; navigate('movies'); return { btn: !!$('.bk-row [data-a=movieStatus][data-v=done]'), start: /Почати дивитися/.test($('#view').textContent) }; });
    ok(ls.btn && !ls.start, 'на картці — кнопка «Переглянуто» замість «Почати дивитися» ' + JSON.stringify(ls));
    const rt = await q.evaluate(() => { const m = S.movies[0]; A.movieStatus({ id: m.id, v: 'done' }); A.movieRate({ id: m.id, n: 4 }); U.stack = []; navigate('movies'); return { r: m.rating, stars: $$('.bk-rate i.on').length }; });
    ok(rt.r === 4 && rt.stars === 4, 'переглянуто: оцінка видна на картці ' + JSON.stringify(rt));
    ok(em.length === 0, 'без JS-помилок (цикл/фільми) ' + em.join('; '));
    await q.close();
  }

  console.log('8fv. Улюблені: пошук за назвою і штрих-кодом');
  {
    const q = await ctx.newPage(); const ef = []; q.on('pageerror', e => ef.push(e.message));
    await q.route(u => /^https?:/.test(u.href), r => r.fulfill({ status: 404, body: '' })); // без справжньої мережі: лише заглушки нижче
    await q.route('**/world.openfoodfacts.org/api/v2/product/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ product: { code: '4820000000017', product_name: 'Молоко', product_name_uk: 'Молоко Галичина 2,5%', brands: 'Галичина', quantity: '870 г', image_front_url: 'https://images.openfoodfacts.org/x.jpg' } }) }));
    await q.route('**/world.openfoodfacts.org/cgi/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ products: [{ code: '1', product_name: 'Йогурт грецький', brands: 'Danone', image_front_url: 'https://images.openfoodfacts.org/y.jpg' }] }) }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { S.prices.stores = []; save(); go('more'); navigate('favs'); A.fab(); }); await q.waitForTimeout(350);
    ok(await q.locator('#sheetBody [data-a=favScan]').count() === 1 && await q.locator('#sheetBody [data-a=favAdd]').count() === 1, 'у вікні додавання — пошук, маленькі значки штрих-коду й фото');
    await q.fill('#fvQ', 'йогурт'); await q.click('[data-a=favFind]'); await q.waitForSelector('#fvRes .fav-res', { timeout: 6000 });
    ok(await q.evaluate(() => /Йогурт грецький/.test($('#fvRes').textContent)), 'пошук за назвою знаходить товар з картинкою');
    await q.fill('#fvQ', '4820000000017'); await q.click('[data-a=favFind]'); await q.waitForTimeout(500);
    await q.click('#fvRes [data-a=favPick] >> nth=0'); await q.waitForTimeout(300);
    const fv = await q.evaluate(() => ({ f: S.favs[0], page: (U.stack.at(-1) || {}).page, hero: !!$('.fav-hero .fav-th') }));
    ok(fv.f && /Галичина 2,5%/.test(fv.f.name) && fv.f.code === '4820000000017' && fv.f.img && fv.page === 'fav' && fv.hero, 'за штрих-кодом знайдено товар, додано з картинкою ' + JSON.stringify(fv.f && { n: fv.f.name, c: fv.f.code }));
    const ls = await q.evaluate(() => { U.stack = []; navigate('favs'); return { rows: $$('.fav-list .fav-card').length, img: !!$('.fav-list .fav-th img') }; });
    ok(ls.rows === 1 && ls.img, 'список улюблених — у стовпчик, картинка зліва ' + JSON.stringify(ls));
    // посилання на товар: вставили — і ЛАД сам підтягує назву, ціну, картинку і магазин
    await q.route('https://shop.example.com/**', r => r.fulfill({ status: 200, contentType: 'text/html', body: '<html><head><meta property="og:title" content="Круасани Aro 6 шт | Shop"><meta property="og:site_name" content="METRO"><meta property="og:image" content="https://shop.example.com/cr.jpg"><script type="application/ld+json">{"@type":"Product","offers":{"@type":"Offer","price":"265.00","priceCurrency":"UAH"}}</script></head></html>' }));
    await q.evaluate(() => { U.stack = []; navigate('favs'); A.fab(); }); await q.waitForTimeout(350);
    await q.fill('#fvQ', 'https://shop.example.com/croissant'); await q.waitForTimeout(2000);
    const fl = await q.evaluate(() => { const f = S.favs.find(x => x.url); return { f: f && { n: f.name, p: f.price, img: f.img, st: f.store }, page: (U.stack.at(-1) || {}).page, link: !!$('[data-a=openLink]'), tag: /Гасло/.test(document.body.innerHTML) }; });
    ok(fl.f && fl.f.n === 'Круасани Aro 6 шт' && fl.f.p === 265 && /cr\.jpg/.test(fl.f.img) && fl.f.st === 'METRO' && fl.page === 'fav' && fl.link, 'улюблений з посилання: назва, ціна, картинка, магазин ' + JSON.stringify(fl));
    await q.click('[data-a=favEdit]'); await q.waitForTimeout(350);
    ok(!/Гасло/.test(await q.evaluate(() => $('#sheetBody').textContent)), 'у редагуванні улюбленого немає поля «Гасло»');
    ok(ef.length === 0, 'без JS-помилок (улюблені пошук) ' + ef.join('; '));
    await q.close();
  }

  console.log('8fs. Улюблені: точний пошук у магазині');
  {
    const q = await ctx.newPage(); const ef = []; q.on('pageerror', e => ef.push(e.message));
    await q.route('**/world.openfoodfacts.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"products":[]}' }));
    await q.route('**/sf-ecom-api.silpo.ua/**', r => {
      const u = new globalThis.URL(r.request().url());
      if (/branches$/.test(u.pathname)) return r.fulfill({ status: 200, contentType: 'application/json', body: '{"items":[]}' });
      const s = (u.searchParams.get('search') || '').toLowerCase();
      // як справжній Сільпо: «будь-яке слово» + популярність — на повну назву потрібного товару немає серед перших
      const popular = ['Арахіс Потойбіччя Сільпо «Дупа у вогні» зі смаком соусу Тапатіо', 'Соус «Торчин» «Мехікано» д/п', 'Соус Солодкий чилі'];
      const local = !u.pathname.includes('00000000-0000-0000-0000-000000000000'); // магазин міста — цього соусу там немає
      const items0 = (s.includes('соус') ? popular : s.includes('вогняр') || s.includes('борзий') ? (local ? ['Соус «Вогняр» «Хабанеро» жовтий гострий'] : ['Соус «Вогняр» «Борзий чилієць» гострий', 'Соус «Вогняр» «Хабанеро» жовтий гострий']) : popular.concat('Стегна курячі Своя лінія Вогняна Сальса в маринаді'))
      const items = items0.map((t, i) => ({ title: t, slug: 's' + i, icon: 'ic' + i + '.png', price: 20 + i, displayPrice: 20 + i, displayRatio: '1 шт', ratio: '1 шт' }));
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ total: items.length, items }) });
    });
    const png = require('fs').readFileSync(path.join(__dirname, 'fixtures', 'product_cut.png'));
    await q.route('**/images.silpo.ua/**', r => /\/300x300\/webp\//.test(r.request().url()) ? r.fulfill({ status: 200, contentType: 'image/png', body: png }) : r.fulfill({ status: 404, body: '' }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const res = await q.evaluate(async () => { enabledStores = () => [{ key: 'silpo', name: 'Сільпо', kind: 'silpo', branch: 'b-local-1', dt: 'SelfPickup' }]; const l = await favSearch('Соус «Вогняр» «Борзий чилієць»'); window.__fsImg = l[0] && l[0].img; return l.map(x => x.title); });
    const im = await q.evaluate(() => window.__fsImg);
    ok(/images\.silpo\.ua\/products\/300x300\/webp\/ic0\.png/.test(im || ''), 'картинку Сільпо знайдено (перша адреса, що відкривається) ' + im);
    await q.evaluate(() => { S.favs.push({ id: 'fz', name: 'Соус «Вогняр» «Борзий чилієць» гострий', brand: '', store: 'Сільпо', price: 279, rating: 5, img: '', photo: '', ad: '', date: today() }); save(); go('more'); navigate('fav', { id: 'fz' }); });
    await q.waitForTimeout(1500);
    ok(await q.evaluate(() => /300x300/.test(S.favs.find(f => f.id === 'fz').img) && !!$('.fav-hero img')), 'улюблений без картинки — ЛАД сам знаходить її за назвою');
    ok(res[0] === 'Соус «Вогняр» «Борзий чилієць» гострий' && !res.some(t => /Дупа|Мехікано/.test(t)), 'знаходить «Вогняр Борзий чилієць» (навіть якщо в магазині міста немає — із загального каталогу), без випадкових соусів ' + JSON.stringify(res));
    ok(ef.length === 0, 'без JS-помилок (точний пошук) ' + ef.join('; '));
    await q.close();
  }

  console.log('8gq. Книги: ліміт Google вичерпано');
  {
    const q = await ctx.newPage(); const eg = []; q.on('pageerror', e => eg.push(e.message));
    const seen = [];
    await q.route('**/www.googleapis.com/books/**', r => {
      const u = r.request().url(); seen.push(/[?&]key=/.test(u) ? 'key' : 'free');
      if (!/[?&]key=/.test(u)) return r.fulfill({ status: 429, contentType: 'application/json', body: '{"error":{"code":429,"message":"Quota exceeded"}}' });
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ items: [{ volumeInfo: { title: 'Щось не так з Елайзою', authors: ['Іларіон Павлюк'], imageLinks: { thumbnail: 'http://books.google.com/x.jpg' } } }] }) });
    });
    await q.route('**/openlibrary.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"docs":[]}' }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r1 = await q.evaluate(async () => (await Books.search('Що не так з елайзою')).map(b => b.title));
    ok(r1[0] === 'Щось не так з Елайзою' && seen.slice(0, 2).join() === 'free,key', 'спільний ліміт Google вичерпано — повтор із ключем ЛАД знаходить книгу ' + JSON.stringify(r1) + ' ' + seen.join());
    seen.length = 0; await q.evaluate(() => Books.search('Моя бабуся просить їй вибачити'));
    ok(seen.length && seen.every(x => x === 'key'), 'далі сьогодні — одразу з ключем, без зайвого запиту ' + seen.join());
    ok(eg.length === 0, 'без JS-помилок (ліміт Google) ' + eg.join('; '));
    await q.close();
  }

  console.log('8uk. Книги: українські першими, без російських');
  {
    const q = await ctx.newPage(); const eu = []; q.on('pageerror', e => eu.push(e.message));
    await q.route('**/www.googleapis.com/books/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ items: [
      { volumeInfo: { title: 'Краткое изложение книги «Тревожные люди»', authors: ['Иван Родионов'], language: 'ru', imageLinks: { thumbnail: 'http://x/1.jpg' } } },
      { volumeInfo: { title: 'Anxious People', authors: ['Fredrik Backman'], language: 'en', imageLinks: { thumbnail: 'http://x/2.jpg' } } },
      { volumeInfo: { title: 'Моя бабуся просить їй вибачити', authors: ['Фредрік Бакман'], language: 'uk' } },
      { volumeInfo: { title: 'Бабушка велела кланяться и передать, что просит прощения', authors: ['Фредрик Бакман'] } }] }) }));
    await q.route('**/openlibrary.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"docs":[]}' }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const t = await q.evaluate(async () => (await Books.search('Бакман')).map(b => b.title));
    ok(t[0] === 'Моя бабуся просить їй вибачити' && t.length === 2 && !t.some(x => /Тревожные|Бабушка/.test(x)), 'українське видання першим, російських немає ' + JSON.stringify(t));
    ok(eu.length === 0, 'без JS-помилок (мова книг) ' + eu.join('; '));
    await q.close();
  }

  console.log('8ba. Книги: знаходить навіть з помилкою в назві');
  {
    const q = await ctx.newPage(); const eb = []; q.on('pageerror', e => eb.push(e.message));
    const asked = [];
    await q.route('**/www.googleapis.com/books/**', r => {
      const qq = new globalThis.URL(r.request().url()).searchParams.get('q'); asked.push(qq);
      // як справжній каталог: точні слова; «Що не так з елайзою» не збігається з «Щось не так з Елайзою»
      const hit = /елайзою/i.test(qq) && !/^що /i.test(qq);
      r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ items: hit ? [{ volumeInfo: { title: 'Щось не так з Елайзою', authors: ['Іларіон Павлюк'], language: 'uk' } }] : [] }) });
    });
    await q.route('**/openlibrary.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"docs":[]}' }));
    await q.route('**/uk.wikipedia.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ query: { pages: {
      1: { index: 1, title: 'Моя бабуся просить їй вибачити', extract: 'Моя бабуся просить їй вибачити — роман шведського письменника Фредріка Бакмана 2013 року.', original: { source: 'https://upload.wikimedia.org/b.jpg' } },
      2: { index: 2, title: 'Бакман', extract: 'Прізвище.' } } } }) }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const t1 = await q.evaluate(async () => (await Books.search('Що не так з елайзою')).map(b => b.title));
    ok(t1[0] === 'Щось не так з Елайзою' && asked.length >= 2, 'назва з помилкою — повтор за характерними словами знаходить книгу ' + JSON.stringify(t1) + ' ' + JSON.stringify(asked));
    const t2 = await q.evaluate(async () => (await Books.search('Моя бабуся просить їй вибачити')).map(b => b.title + '|' + b.cover));
    ok(t2.length === 1 && /^Моя бабуся просить їй вибачити\|https:\/\/upload/.test(t2[0]), 'нема в Google — знаходить в українській Вікіпедії з обкладинкою (не-книжкові статті відкинуто) ' + JSON.stringify(t2));
    ok(eb.length === 0, 'без JS-помилок (книги будь-що) ' + eb.join('; '));
    await q.close();
  }

  console.log('8sl2. Книги: нова книга, якої немає в Google, — з сайту видавництва');
  {
    const q = await ctx.newPage(); const es2 = []; q.on('pageerror', e => es2.push(e.message));
    const slHtml = require('fs').readFileSync(path.join(__dirname, 'fixtures', 'starylev_search.html'), 'utf8'); // справжня відповідь starylev.com.ua
    const slAsked = [];
    await q.route('**/www.googleapis.com/books/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"totalItems":0}' }));
    await q.route('**/openlibrary.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"docs":[]}' }));
    await q.route('**/uk.wikipedia.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"batchcomplete":""}' }));
    await q.route('**/starylev.com.ua/search**', r => {
      const qq = new globalThis.URL(r.request().url()).searchParams.get('q'); slAsked.push(qq);
      // пошук сайту не знає «Що … елайзою», а за словом «елайзою» знаходить
      r.fulfill({ status: 200, contentType: 'text/html', body: /^елайзою$/i.test(qq) ? slHtml : '<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"data":[]}}}</script></html>' });
    });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(async () => (await Books.search('Що не так з елайзою')).map(b => ({ t: b.title, a: b.authors, c: b.cover })));
    ok(r[0] && r[0].t === 'Щось не так з Елайзою' && r[0].a === 'Ілларіон Павлюк' && /^https:\/\/img\.imageboss\.me\/sl\/.*978-966-448-779-2_1\.png$/.test(r[0].c) && r.length === 1,
      'книгу знайдено на сайті Старого Лева — з автором і обкладинкою, без статті про передпродаж ' + JSON.stringify(r) + ' ' + JSON.stringify(slAsked));
    ok(es2.length === 0, 'без JS-помилок (Старий Лев) ' + es2.join('; '));
    await q.close();
  }

  console.log('8wf. Книги: спершу інтернет');
  {
    const q = await ctx.newPage(); const ew = []; q.on('pageerror', e => ew.push(e.message));
    await q.route('**/generativelanguage.googleapis.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: '{"books":[{"title":"Щось не так з Елайзою","authors":"Ілларіон Павлюк","year":"2026","publisher":"Видавництво Старого Лева","desc":"Новий роман.","cover":""}]}' }] } }] }) }));
    await q.route('**/www.googleapis.com/books/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ items: [1, 2, 3].map(i => ({ volumeInfo: { title: 'Елайза ' + i, authors: ['Хтось'], language: 'uk' } })) }) }));
    await q.route('**/starylev.com.ua/**', r => r.fulfill({ status: 200, contentType: 'text/html', body: '<html></html>' }));
    await q.route('**/uk.wikipedia.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{}' }));
    await q.route('**/openlibrary.org/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"docs":[]}' }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { Keys.set('AQ.testkey1234567890abcdef'); go('more'); navigate('books'); A.fab(); }); await q.waitForTimeout(350);
    await q.fill('#bkQ', 'Що не так з елайзою'); await q.click('[data-a=bookFind]'); await q.waitForTimeout(2000);
    const t = await q.evaluate(() => $$('#bkRes [data-a=bookPick] .title').map(e => e.textContent));
    ok(t[0] === 'Щось не так з Елайзою' && t.length === 4, 'знайдене в інтернеті — першим, далі каталоги ' + JSON.stringify(t));
    ok(ew.length === 0, 'без JS-помилок (спершу інтернет) ' + ew.join('; '));
    await q.close();
  }

  console.log('8wm. Фільми: спершу інтернет');
  {
    const q = await ctx.newPage(); const ew = []; q.on('pageerror', e => ew.push(e.message));
    await q.route('**/generativelanguage.googleapis.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: '{"items":[{"title":"Дюна: Частина друга","orig":"Dune: Part Two","kind":"movie","year":"2024","genre":"Фантастика","desc":"Продовження.","url":"","poster":"","where":["MEGOGO"]},{"title":"Дюна","orig":"Dune","kind":"movie","year":"2021","genre":"Фантастика","desc":"","url":"","poster":"","where":[]}]}' }] } }] }) }));
    await q.route('**/itunes.apple.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ results: [{ trackName: 'Дюна', releaseDate: '2021-10-21T07:00:00Z', artworkUrl100: 'https://is1.example.com/a/100x100bb.jpg', primaryGenreName: 'Фантастика' }, { trackName: 'Дюна (1984)', releaseDate: '1984-12-14T07:00:00Z', primaryGenreName: 'Фантастика' }] }) }));
    await q.route('**/api.tvmaze.com/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { Keys.set('AQ.testkey1234567890abcdef'); S.settings.gender = 'f'; save(); go('more'); navigate('movies'); A.fab(); }); await q.waitForTimeout(350);
    await q.fill('#mvQ', 'Дюна'); await q.click('[data-a=movieFind]'); await q.waitForTimeout(2000);
    const t = await q.evaluate(() => U.movieRes.list.map(m => m.title + (m.poster ? '+' : '')));
    ok(t[0] === 'Дюна: Частина друга' && t[1] === 'Дюна+' && t.length === 3, 'фільми: знайдене в інтернеті — першим, дубль злито (постер з каталогу) ' + JSON.stringify(t));
    ok(ew.length === 0, 'без JS-помилок (фільми, спершу інтернет) ' + ew.join('; '));
    await q.close();
  }

  console.log('8ib. Книги: обкладинка за ISBN з Open Library');
  {
    const q = await ctx.newPage(); const ei = []; q.on('pageerror', e => ei.push(e.message)); const asked = [];
    await q.route('**/www.googleapis.com/books/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ items: [
      { volumeInfo: { title: 'Ліки від кохання та інші оповіді психотерапевта', authors: ['Irvin Yalom'], language: 'uk', industryIdentifiers: [{ type: 'ISBN_10', identifier: '6171222704' }, { type: 'ISBN_13', identifier: '9786171222700' }] } },
      { volumeInfo: { title: 'Коли Ніцше плакав', authors: ['Ірвін Ялом'], language: 'uk', industryIdentifiers: [{ type: 'ISBN_13', identifier: '9786171111111' }] } },
      { volumeInfo: { title: 'Брехуни на кушетці', authors: ['Ірвін Ялом'], language: 'uk' } }] }) }));
    await q.route('**/covers.openlibrary.org/**', r => { asked.push(r.request().url()); /9786171222700/.test(r.request().url()) ? r.fulfill({ status: 200, contentType: 'image/jpeg', path: path.join(__dirname, 'fixtures', 'product.jpg') }) : r.fulfill({ status: 404, body: '' }); });
    await q.route('**/openlibrary.org/search**', r => r.fulfill({ status: 200, contentType: 'application/json', body: '{"docs":[]}' }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(async () => (await Books.search('Ліки від кохання')).map(b => ({ t: b.title.slice(0, 12), c: b.cover, i: b.isbn })));
    ok(r[0].c === 'https://covers.openlibrary.org/b/isbn/9786171222700-L.jpg?default=false' && r.length === 1 && asked.length === 1,
      'Google без картинки — обкладинку взято з Open Library за ISBN; несхожі на запит книги не показано ' + JSON.stringify(r) + ' ' + asked.length);
    const fc = await q.evaluate(async () => { const b = { title: 'X', isbn: '9786171222700' }; return Books.findCover(b); });
    ok(/9786171222700/.test(fc), '«Знайти обкладинку» спершу пробує ISBN ' + fc);
    ok(ei.length === 0, 'без JS-помилок (ISBN) ' + ei.join('; '));
    await q.close();
  }

  console.log('8rl. Книги: лише схожі на запит + обкладинка з Open Library');
  {
    const q = await ctx.newPage(); const er = []; q.on('pageerror', e => er.push(e.message));
    await q.route('**/www.googleapis.com/books/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ items: [
      { volumeInfo: { title: 'Ліки від кохання та інші оповіді психотерапевта', subtitle: 'Love`s Executioner', authors: ['Irvin Yalom'], language: 'uk', industryIdentifiers: [{ type: 'ISBN_13', identifier: '9786171222700' }] } },
      { volumeInfo: { title: 'Mindfuck. Як позбутися бар’єрів у своїй голові', authors: ['Бок Петра'], language: 'uk', imageLinks: { thumbnail: 'http://x/1.jpg' } } },
      { volumeInfo: { title: 'Залишся, якщо кохаєш', authors: ['Коллін Гувер'], language: 'uk', imageLinks: { thumbnail: 'http://x/2.jpg' } } },
      { volumeInfo: { title: 'Журнал Експеримент 22', authors: ['Соломія Чир'], language: 'uk', imageLinks: { thumbnail: 'http://x/3.jpg' } } }] }) }));
    await q.route('**/openlibrary.org/search**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ docs: [{ title: 'Love`s Executioner', author_name: ['Irvin Yalom'], cover_i: 10282560, isbn: ['9786171222700', '6171222704'] }] }) }));
    for (const h of ['**/covers.openlibrary.org/**', '**/starylev.com.ua/**', '**/uk.wikipedia.org/**']) await q.route(h, r => r.fulfill({ status: 404, body: '' }));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(async () => (await Books.search('Ліки від кохання')).map(b => ({ t: b.title.slice(0, 16), c: b.cover })));
    ok(r.length === 1 && r[0].t === 'Ліки від кохання' && r[0].c === 'https://covers.openlibrary.org/b/id/10282560-L.jpg',
      'на «Ліки від кохання» — лише ця книга (без «Залишся, якщо кохаєш»), обкладинка з Open Library за ISBN ' + JSON.stringify(r));
    ok(er.length === 0, 'без JS-помилок (схожість) ' + er.join('; '));
    await q.close();
  }

  console.log('8gq2. Ціль «кинути»: дні від останнього зриву, довга назва');
  {
    const q = await ctx.newPage(); const eg = []; q.on('pageerror', e => eg.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => {
      const g = { id: 'gq1', title: 'Алкоголь (не купувати і не пити)', type: 'quit', start: addDays(today(), -12), slips: { [addDays(today(), -6)]: 1, [today()]: 1 }, log: {}, created: Date.now() };
      S.goals.push(g); save(); go('more'); navigate('goal', { id: 'gq1' });
      const a = { run: Goals.run(g), best: Goals.qBest(g), total: Goals.clean(g), big: $('.goal-big').textContent.trim(), two: !!$('.page-title.two') };
      delete g.slips[today()]; render();
      const kv = $$('#view .kv').map(e => [...e.children].map(c => c.textContent.trim()).join(' '));
      const b2 = { run2: Goals.run(g), big2: $('.goal-big').textContent.trim(), best2: Goals.qBest(g) };
      g.slips = { [addDays(today(), -1)]: 1 }; render(); const hint = /Останній зрив — учора/.test($('.goal-hero').textContent);
      return { ...a, ...b2, kv, hint };
    });
    ok(r.run === 0 && r.big === '0' && r.best === 6 && r.total === 11 && r.run2 === 5 && r.big2 === '5' && r.best2 === 6 && r.two,
      'зрив сьогодні — 0 днів без зривів; без нього — 5 (від останнього зриву); найдовша серія 6; довга назва в два рядки ' + JSON.stringify(r));
    ok(/^Почато.*12 днів тому$/.test(r.kv[0]) && r.kv[1] === 'Чистих днів 11 з 12 · 92%' && /^Зривів 1 · останній/.test(r.kv[2]) && r.kv[3] === 'Найдовша серія 6 днів' && r.hint,
      'цифри цілі читаються по порядку: почато → чистих днів → зривів → найдовша серія; «останній зрив — учора» ' + JSON.stringify(r.kv) + ' ' + r.hint);
    await q.screenshot({ path: shots + '60-goal-quit.png' });
    ok(eg.length === 0, 'без JS-помилок (ціль кинути) ' + eg.join('; '));
    await q.close();
  }

  console.log('8mh. Налаштування: що показувати в «Ще»');
  {
    const q = await ctx.newPage(); const eh = []; q.on('pageerror', e => eh.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { go('more'); settingsSheet(''); }); await q.waitForTimeout(300);
    await q.click('[data-a=stOpen][data-v=more]'); await q.waitForTimeout(300);
    await q.click('[data-a=moreToggle][data-v=books]'); await q.click('[data-a=moreToggle][data-v=prices]'); await q.waitForTimeout(300);
    await q.screenshot({ path: shots + '61-more-settings.png' });
    const r = await q.evaluate(() => ({ tiles: $$('.tile[data-page]').map(t => t.dataset.page), hide: S.settings.moreHide.join(), off: $$('.toggle:not(.on)[data-a=moreToggle]').map(b => b.dataset.v).join() }));
    ok(!r.tiles.includes('books') && !r.tiles.includes('prices') && r.tiles.includes('movies') && r.hide === 'books,prices' && r.off === 'prices,books',
      'вимкнені «Книги» й «Вигідні продукти» зникли з «Ще», решта лишилась ' + JSON.stringify(r));
    await q.click('[data-a=moreToggle][data-v=books]'); await q.waitForTimeout(200);
    ok(await q.evaluate(() => $$('.tile[data-page]').some(t => t.dataset.page === 'books') && S.settings.moreHide.join() === 'prices'), 'увімкнув назад — «Книги» знову в «Ще»');
    ok(eh.length === 0, 'без JS-помилок (розділ «Ще») ' + eh.join('; '));
    await q.close();
  }

  console.log('8rv. Виправлення з огляду коду: сітка, вкладки, борги, ask, бейдж, баланс, повтори, дати');
  {
    const q = await ctx.newPage(); const es = []; q.on('pageerror', e => es.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(async () => {
      S.settings.gender = 'm';
      const d0 = today(); const wk = addDays(d0, 7), wk2 = addDays(d0, 14);
      S.tasks.push({ id: 'rp', title: 'Щотижневий план з дуже довгою назвою', due: d0, repeat: 'week', done: false, created: 1 });
      S.events.push({ id: 'ev', title: 'Дуже довга назва події для перевірки', date: d0, repeat: '', created: 1 });
      S.shop.push({ id: 'a', name: 'Хліб', bought: false }, { id: 'b', name: 'Сир', bought: false, sh: true }, { id: 'c', name: 'Масло', bought: false, sh: true });
      save();
      const rep = [d0, wk, wk2].map(x => dayData(x).tasks.length);
      U.tab = 'calendar'; U.calView = 'month'; U.stack = []; render();
      const ml = $$('.mcell .mline').find(x => x.offsetParent); const cs0 = ml ? getComputedStyle(ml) : {}, mcs = { whiteSpace: cs0.whiteSpace, textOverflow: cs0.textOverflow };
      const badge = $('#shopBadge').textContent;
      const tabs = [...document.querySelectorAll('#tabbar button > span')].map(x => getComputedStyle(x).whiteSpace);
      A.debtNew && A.debtNew(); const debtSheet = $('#sheetBody') ? $('#sheetBody').textContent : ''; closeSheet();
      const dt = debtText({ dir: 'out', who: 'Іван', amount: 100, pays: [] });
      ask({ title: 'Т', text: 'Ім’я <b>x</b> & co' }); const askHtml = $('#sheetBody').innerHTML, askTxt = $('#sheetBody').textContent; closeSheet();
      U.tab = 'finance'; U.stack = []; render(); const bal = $('.ft.bal') ? $('.ft.bal').textContent : '';
      const bs = $('.ft.bal small') ? getComputedStyle($('.ft.bal small')).whiteSpace : '';
      return { rep, ws: mcs.whiteSpace, to: mcs.textOverflow, badge, tabs, debtSheet, dt, askHtml, askTxt, bal, bs,
        dates: [isDate('2026-02-31'), isDate('2028-02-29'), isDate('2026-02-29'), isDate('2026-12-06')] };
    });
    ok(r.rep.join() === '1,0,0', 'повторюваний план — лише на найближчій даті ' + r.rep);
    ok(r.ws === 'nowrap' && r.to === 'clip', 'сітка місяця: назва одним рядком, без переносу по літерах ' + r.ws + r.to);
    ok(r.tabs.length === 5 && r.tabs.every(x => x === 'nowrap'), 'вкладки: підписи не переносяться');
    ok(r.badge === '1', 'бейдж «Покупки» — лише список «Мої»: ' + r.badge);
    ok(/Я винен/.test(r.debtSheet) && !/Я винна/.test(r.debtSheet) && /Я винен Іван/.test(r.dt), 'борги: «Я винен» для «він»');
    ok(!/<b>x<\/b>/.test(r.askHtml) && /<b>x<\/b> & co/.test(r.askTxt), 'вікно підтвердження екранує текст');
    ok(/За місяць/.test(r.bal) && /Баланс усього/.test(r.bal) && r.bs === 'normal', 'плитка: «За місяць» + «Баланс усього» без обрізання: ' + r.bal);
    ok(r.dates.join() === 'false,true,false,true', 'isDate: 31 лютого — не дата ' + r.dates);
    ok(es.length === 0, 'без JS-помилок (огляд) ' + es.join('; '));
    await q.close();
  }

  console.log('8bf. ДН: майбутня дата — це найближчий день народження, а не помилка');
  {
    const q = await ctx.newPage(); const es = []; q.on('pageerror', e => es.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { U.stack = []; navigate('birthdays'); A.personNew(); }); await q.waitForTimeout(400);
    const fut = await q.evaluate(() => addDays(today(), 41));
    await q.fill('#pName', 'Танічка'); await pickDate(q, 'pDate', fut);
    const mid = await q.evaluate(() => ({ v: $('#pDate').value, on: $('#pNoYear').classList.contains('on'), toast: $('#toast') ? $('#toast').textContent : '' }));
    await q.click('[data-a=personSave]'); await q.waitForTimeout(300);
    const pr = await q.evaluate(() => { const x = S.people.find(p => p.name === 'Танічка'); return x ? { bday: x.bday, noYear: x.noYear, days: Birthdays.upcoming()[0].days } : null; });
    ok(mid.v === fut && mid.on && /рік невідомий/.test(mid.toast), 'обрала дату в майбутньому — вона приймається, «Рік невідомий» вмикається сам: ' + mid.toast);
    ok(pr && pr.noYear && pr.bday === '0000' + fut.slice(4) && pr.days === 41, 'збережено як день і місяць, відлік до ДН правильний ' + JSON.stringify(pr));
    ok(es.length === 0, 'без JS-помилок (ДН у майбутньому) ' + es.join('; '));
    await q.close();
  }

  console.log('8wk. Робочий режим: перемикач у налаштуваннях, окремі задачі й фото');
  {
    const q = await ctx.newPage(); const es = []; q.on('pageerror', e => es.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { S.tasks.push({ id: 'pt', title: 'Купити квіти', note: '', prio: 2, due: '', done: false }); save(); U.stack = []; go('home'); });
    ok(await q.locator('#top .mode-sw').count() === 0, 'без робочого режиму перемикача в шапці немає');
    await q.evaluate(() => settingsSheet('')); await q.waitForTimeout(350);
    await q.click('[data-a=workToggle]'); await q.waitForTimeout(200);
    await q.evaluate(() => closeSheet()); await q.waitForTimeout(350);
    ok(await q.evaluate(() => S.settings.workOn && !!$('#top .mode-sw')), 'увімкнули в налаштуваннях — на головній зʼявився перемикач 🏠/💼');
    await q.click('#top [data-a=modeSet][data-v=work]'); await q.waitForTimeout(500);
    const w = await q.evaluate(() => ({ g: $('#top .ttl-sub').textContent, card: !!$('.wk-card'), weather: !!$('.wx-mini, .weather-mini'), personal: /Купити квіти/.test($('#view').textContent), wk: document.body.classList.contains('wk') }));
    ok(/Робочий день/.test(w.g) && w.card && !w.personal && w.wk, 'робочий екран: «Робочий день», лише «Мої задачі», без особистих ' + JSON.stringify(w));
    await q.evaluate(() => A.fab()); await q.waitForTimeout(350);
    await q.fill('#tTitle', 'Звіт для керівника'); await q.click('[data-a=taskSave]'); await q.waitForTimeout(300);
    const t = await q.evaluate(() => ({ w: (S.tasks.find(x => x.title === 'Звіт для керівника') || {}).w, shown: /Звіт для керівника/.test($('#view').textContent) }));
    ok(t.w === true && t.shown, 'задача з робочого режиму — робоча і видна на робочому екрані');
    await q.click('#top [data-a=modeSet][data-v=home]'); await q.waitForTimeout(500);
    const h = await q.evaluate(() => ({ txt: $('#view').textContent, g: $('#top .ttl-sub').textContent }));
    ok(!/Звіт для керівника/.test(h.txt) && /Купити квіти/.test(h.txt) && !/Робочий/.test(h.g), 'удома робочих задач не видно, особисті — на місці');
    await q.evaluate(() => { S.settings.avatar = 'ph_home'; S.settings.avatarWork = 'ph_work'; S.settings.mode = 'work'; render(); });
    const av = await q.evaluate(() => $('#top .head-ava img').dataset.photo);
    ok(av === 'ph_work', 'у робочому режимі в шапці — фото для роботи');
    await q.evaluate(() => { S.settings.avatarWork = ''; S.settings.avatar = ''; save(); settingsSheet(''); }); await q.waitForTimeout(300);
    await q.click('[data-a=workToggle]'); await q.waitForTimeout(200); await q.evaluate(() => closeSheet()); await q.waitForTimeout(300);
    const off = await q.evaluate(() => ({ sw: !!$('#top .mode-sw'), txt: $('#view').textContent, mode: S.settings.mode }));
    ok(!off.sw && off.mode === 'home' && /Звіт для керівника/.test(off.txt) && /Купити квіти/.test(off.txt), 'вимкнули режим — перемикач зник, видно всі плани');
    await q.evaluate(() => { S.settings.workOn = true; S.settings.mode = 'work'; save(); render(); A.fab(); }); await q.waitForTimeout(350);
    ok(await q.evaluate(() => !$('#sheetBody [data-key=prio], #sheetBody .seg [data-v="3"]')), 'у робочій задачі немає вибору рівня');
    await q.evaluate(() => closeSheet()); await q.waitForTimeout(250);
    const rw = await q.evaluate(() => { const tm = addDays(today(), 1);
      S.tasks.push({ id: 'wd', title: 'Дзвінок клієнту', note: '', prio: 3, due: tm, time: '', done: false, w: true }, { id: 'wt', title: 'Нарада', note: '', prio: 2, due: tm, time: '15:30', done: false, w: true }); save(); render();
      const r = REMINDER_PROVIDERS.flatMap(f => f()); const d1 = r.find(x => x.id === 'task-wd'), d2 = r.find(x => x.id === 'task-wt');
      const row = $$('#view .item').find(x => /Дзвінок клієнту/.test(x.textContent));
      return { d1: d1 && new Date(d1.at).getHours(), d2: d2 && new Date(d2.at).getHours() + ':' + new Date(d2.at).getMinutes(), lvl: /Високий|Середній|Низький/.test(row.textContent), pill: !!row.querySelector('.pill'), star: row.innerHTML.includes('star') };
    });
    ok(rw.d1 === 9 && rw.d2 === '15:30' && !rw.lvl && !rw.pill && !rw.star, 'робочі задачі: нагадування (з часом — у час, лише з датою — о 9:00), без рівнів і фону під датою ' + JSON.stringify(rw));
    await q.evaluate(() => { U.wkTab = 'open'; render(); });
    await q.click('#view .item:has-text("Дзвінок клієнту") [data-a=taskToggle]'); await q.waitForTimeout(400);
    const mv = await q.evaluate(() => ({ open: /Дзвінок клієнту/.test($('#view .lc-rows').textContent), tabs: $$('.wk-tabs button').map(b => b.textContent) }));
    await q.click('.wk-tabs [data-v=done]'); await q.waitForTimeout(400);
    const dn = await q.evaluate(() => /Дзвінок клієнту/.test($('#view').textContent));
    ok(!mv.open && dn && /Мої задачі/.test(mv.tabs[0]) && /Виконані/.test(mv.tabs[1]), 'перемикач «Мої задачі / Виконані»: відмічена задача переходить у виконані ' + JSON.stringify(mv.tabs));
    await q.evaluate(() => { S.settings.workOn = true; S.settings.mode = 'work'; U.tab = 'finance'; render(); }); await q.waitForTimeout(450);
    const lk = await q.evaluate(() => ({ tab: U.tab, bar: $('#tabbar').getBoundingClientRect().top >= window.innerHeight - 2 ? 'none' : 'shown', fab: Math.round(window.innerHeight - $('#fab').getBoundingClientRect().bottom) }));
    ok(lk.tab === 'home' && lk.bar === 'none' && lk.fab < 60, 'у робочому режимі нікуди не перейти: без нижньої панелі, «+» унизу ' + JSON.stringify(lk));
    await q.evaluate(() => { for (let i = 0; i < 14; i++) S.tasks.push({ id: 'ws' + i, title: 'Задача ' + i, note: '', prio: 2, due: '', done: false, w: true }); U.wkTab = 'open'; save(); render(); window.__setInsets(40, 20); });
    await q.waitForTimeout(250); await q.evaluate(() => window.scrollTo(0, 700)); await q.waitForTimeout(250);
    const sk = await q.evaluate(() => ({ h: Math.round($('#top').getBoundingClientRect().bottom), t: Math.round($('.wk-sticky').getBoundingClientRect().top) }));
    ok(sk.h === sk.t, 'перемикач «Мої задачі / Виконані» закріплений під шапкою і після відступів телефона ' + JSON.stringify(sk));
    await q.evaluate(() => { window.__setInsets(0, 0); window.scrollTo(0, 0); });
    const ar = await q.evaluate(async () => {
      const now = Date.now(); S.settings.workOn = true; S.settings.mode = 'work'; U.wkTab = 'done'; U.wkDoneQ = '';
      S.tasks.push({ id: 'dn1', title: 'Акт обстеження', note: '', prio: 2, due: '', done: true, doneAt: now - 26 * 3600e3, w: true }, { id: 'dn2', title: 'Лекція з ОП', note: '', prio: 2, due: '', done: true, doneAt: now - 60e3, w: true });
      S.tasks.push({ id: 'hp1', title: 'Забрати посилку', note: '', prio: 2, due: '', done: true, doneAt: now - 60e3 }); save(); render();
      const r = { cnt: $$('.wk-tabs button')[1].querySelector('.seg-n'), days: $$('.done-day').map(x => x.firstChild.textContent), meta: ($$('.done-row').find(x => /Лекція з ОП/.test(x.textContent)) || {}).textContent || '',
        strike: getComputedStyle($('.done-row .title')).textDecorationLine };
      U.wkDoneQ = 'вчора'; render(); r.q = $$('.done-row').map(x => x.querySelector('.title').textContent);
      U.wkDoneQ = ''; S.settings.mode = 'home'; save(); go('home'); r.home = /Забрати посилку/.test($('#view').textContent); r.link = !!$('#view [data-page=archive]');
      go('more'); r.tile = !!$('.tile[data-page=archive]'); navigate('archive'); r.arch = /Забрати посилку/.test($('#view').textContent) && !/Акт обстеження/.test($('#view').textContent);
      return { ...r, cnt: !!r.cnt };
    });
    ok(!ar.cnt && ar.days.includes('Сьогодні') && ar.days.includes('Вчора') && /Виконано сьогодні о \d\d:\d\d/.test(ar.meta) && ar.strike === 'none', 'виконані: без лічильника, за датами, час виконання, без перекреслення ' + JSON.stringify(ar));
    ok(ar.q.length === 1 && ar.q[0] === 'Акт обстеження', 'пошук у виконаних за датою («вчора») ' + JSON.stringify(ar.q));
    ok(!ar.home && ar.link && ar.tile && ar.arch, 'виконані особисті плани — в архіві в «Ще», на головній їх немає');
    await q.evaluate(() => { U.stack = []; go('home'); });
    const by = await q.evaluate(async () => {
      S.settings.mode = 'work'; U.wkTab = 'open'; save(); render(); taskSheet();
      await new Promise(r => setTimeout(r, 350));
      const r = { hidden: $('#tDueX').style.display === 'none', row: 0 };
      r.oneRow = Math.abs($('#tDueBtn').getBoundingClientRect().top - $('.dt-time .pick-btn').getBoundingClientRect().top) < 2;
      $('#tTitle').value = 'Звіт 1.3.1'; $('#tDueBtn').click(); await new Promise(r => setTimeout(r, 300));
      r.kindInPicker = !!$('#pickerWrap .pk-kind'); $('#pickerWrap [data-a=pkKind][data-v=by]').click();
      Picker.st = { ...Picker.st, ...(() => { const d = parseYmd(addDays(today(), 3)); return { d: d.getDate(), m: d.getMonth(), y: d.getFullYear() }; })() };
      $('#pickerWrap [data-a=pickDone]').click(); await new Promise(r => setTimeout(r, 300));
      r.shown = $('#tDueX').style.display === '' && /^до /.test($('#tDueBtn').textContent);
      $('#sheetBody [data-a=taskSave]').click(); await new Promise(r => setTimeout(r, 300));
      const t = S.tasks.find(x => x.title === 'Звіт 1.3.1'); r.by = t && t.by;
      r.row = ($$('#view .item').find(x => /Звіт 1\.3\.1/.test(x.textContent)) || {}).textContent || '';
      const rem = REMINDER_PROVIDERS.flatMap(f => f()).filter(x => x.id.startsWith('task-' + t.id)); r.rem = rem.map(x => new Date(x.at).getHours() + '|' + x.text);
      r.quick = typeof Picker !== 'undefined';
      return r;
    });
    ok(by.hidden && by.shown && by.oneRow && by.kindInPicker && by.by === true && /до \d+ грудня|до \d+ \S+/.test(by.row) && by.rem.length === 2 && /Завтра крайній термін/.test(by.rem.join()), '«до дати»: вибір у вікні, «до …» у списку, нагадування напередодні й у день ' + JSON.stringify(by));
    const cat = await q.evaluate(async () => {
      const w = ms => new Promise(r => setTimeout(r, ms));
      const words = { yes: ['Корм для кота', 'наповнювач', 'Whiskas паучі', 'кішці іграшка'].every(isCatThing), no: !['котлети', 'молоко', 'кормовий буряк?'].slice(0, 2).some(isCatThing) };
      S.settings.mode = 'home'; save(); go('shop'); shopAddSheet(); await w(400);
      const i = $('#sfName'); i.value = 'Корм для кота'; i.dispatchEvent(new Event('input', { bubbles: true })); await w(800);
      const c = $('.cat-peek'), r = { ...words, shown: !!c, inSheet: !!(c && c.parentElement.id === 'sheetWrap'), src: c ? c.src.slice(0, 5) : '' };
      await w(1600); r.gone = !$('.cat-peek'); closeSheet(); go('home'); return r;
    });
    ok(cat.yes && cat.no && cat.shown && cat.inSheet && cat.src === 'blob:' && cat.gone, 'кіт визирає з-за вікна, коли додаєш щось для кота, і ховається ' + JSON.stringify(cat));
    const cf = await q.evaluate(async () => {
      const w = ms => new Promise(r => setTimeout(r, ms));
      go('shop'); shopAddSheet(); await w(400);
      const i = $('#sfName'); i.value = 'Корм для кішки'; i.dispatchEvent(new Event('input', { bubbles: true }));
      $('#sheetBody [data-a=shopAddPlain]').click(); $('#sheetBody [data-a=shopAddPlain]').click(); await w(200);
      const r = { open: $('#sheetWrap').classList.contains('open'), cat: !!$('#sheetWrap > .cat-peek'), free: !!$('body > .cat-peek') };
      await w(1200); r.closed = !$('#sheetWrap').classList.contains('open'); r.n = S.shop.filter(x => x.name === 'Корм для кішки').length; r.left = !!$('.cat-peek');
      go('home'); return r;
    });
    ok(cf.open && cf.cat && !cf.free && cf.closed && cf.n === 1 && !cf.left, 'швидко ввів і натиснув «Додати»: вікно чекає, поки кіт сховається ' + JSON.stringify(cf));
    const okb = await q.evaluate(async () => {
      const w = ms => new Promise(r => setTimeout(r, ms));
      go('shop'); shopAddSheet(); await w(400);
      $('#sheetBody [data-a=shopAddPlain]').click(); await w(80); // порожня назва — помилка, галочки немає
      const r = { bad: !$('#sheetBody [data-a=shopAddPlain]').classList.contains('ok-go') && /Додати/.test($('#sheetBody [data-a=shopAddPlain]').textContent) };
      $('#sfName').value = 'Хліб'; $('#sheetBody [data-a=shopAddPlain]').click(); await w(150);
      const bt = $('#sheetBody [data-a=shopAddPlain]');
      r.go = bt.classList.contains('ok-go') && !!bt.querySelector('.ok-c svg'); r.open = $('#sheetWrap').classList.contains('open');
      r.color = getComputedStyle(bt.querySelector('.ok-c')).color === getComputedStyle(bt).color;
      await w(600); r.closed = !$('#sheetWrap').classList.contains('open'); r.added = S.shop.some(x => x.name === 'Хліб');
      go('home'); return r;
    });
    ok(okb.bad && okb.go && okb.open && okb.color && okb.closed && okb.added, '«Додати» → галочка кольору тексту, вікно закривається після неї; при помилці напис лишається ' + JSON.stringify(okb));
    const rd = await q.evaluate(() => {
      const d = addDays(today(), 1); S.events.push({ id: 'evlnj', title: 'LNJ', date: d, time: '19:00', remind: 'day', important: true });
      const rs = REMINDER_PROVIDERS.flatMap(f => f()).filter(x => x.id === 'ev-evlnj'); S.events = S.events.filter(e => e.id !== 'evlnj');
      const r = rs[0] || {}, atDay = new Date(r.at);
      return { raw: r.text, atFire: remDayText(r.text, atDay), dayBefore: remDayText(r.text, new Date(Date.now())), sameDay: ymd(atDay) === d };
    });
    ok(/\{\{day:/.test(rd.raw) && rd.sameDay && rd.atFire === 'Сьогодні о 19:00' && rd.dayBefore === 'Завтра о 19:00', 'нагадування про подію: «Сьогодні/Завтра» рахується в момент показу ' + JSON.stringify(rd));
    const vw = await q.evaluate(async () => {
      const w = ms => new Promise(r => setTimeout(r, ms));
      S.settings.workOn = true; S.settings.mode = 'work'; save(); render();
      U.vc = { text: 'нова задача сформувати перелік опор', r: vcNorm({ kind: 'event', title: 'Перелік опор для датчиків R3', date: today(), time: '' }) }; voiceSheet(); await w(300);
      const r = { badge: !!$('#sheetBody .vc-wk'), seg: !!$('#sheetBody .vc-kind') };
      $('#sheetBody [data-a=vcSave]').click(); await w(700);
      const t = S.tasks.find(x => x.title === 'Перелік опор для датчиків R3'); r.task = !!t && t.w === true; r.ev = S.events.some(e => e.title === 'Перелік опор для датчиків R3');
      S.settings.mode = 'home'; save(); render(); return r;
    });
    ok(vw.badge && !vw.seg && vw.task && !vw.ev, 'голос у робочому режимі: одразу «Робоча задача» ' + JSON.stringify(vw));
    const cy = await q.evaluate(async () => {
      const w = ms => new Promise(r => setTimeout(r, ms)), t = today();
      const keep = JSON.stringify(S.cycle), g = S.settings.gender; S.settings.gender = 'f'; S.settings.mode = 'home';
      S.cycle.periods = [{ id: 'cA', start: addDays(t, -40), end: addDays(t, -36) }, { id: 'cB', start: addDays(t, -6), end: '' }]; save();
      navigate('cycle'); await w(200);
      const r = { pickBtn: !!$('[data-a=cycEndPick]'), fix: !!$('.cyc-fix') };
      $('[data-a=cycEndPick]').click(); await w(300);
      r.days = $$('#sheetBody .cyc-days [data-a=cycEnd]').length;
      $(`#sheetBody [data-a=cycEnd][data-d="${addDays(t, -2)}"]`).click(); await w(700); // забула — закінчилась позавчора
      const m = Cycle.map(); r.end = S.cycle.periods.find(p => p.id === 'cB').end === addDays(t, -2);
      r.gone = m[addDays(t, -1)] !== 'period' && m[t] !== 'period' && m[addDays(t, -2)] === 'period';
      // виправлення з календаря: «Останній день — цей» на день раніше
      U.stack = []; go('calendar'); daySheet(addDays(t, -3)); await w(300);
      r.dayBtn = !!$('#sheetBody [data-a=cycEnd]'); $('#sheetBody [data-a=cycEnd]').click(); await w(300);
      r.end2 = S.cycle.periods.find(p => p.id === 'cB').end === addDays(t, -3);
      daySheet(addDays(t, -1)); await w(250); r.startBtn = !!$('#sheetBody [data-a=cycStart]'); closeSheet();
      S.cycle = JSON.parse(keep); S.settings.gender = g; save(); go('home'); return r;
    });
    ok(cy.pickBtn && cy.fix && cy.days === 7 && cy.end && cy.gone && cy.dayBtn && cy.end2 && cy.startBtn, 'цикл: «Закінчилась…» з вибором дня, після нього дні зникають; виправлення з календаря ' + JSON.stringify(cy));
    ok(es.length === 0, 'без JS-помилок (робочий режим) ' + es.join('; '));
    await q.close();
  }

  console.log('8cr. Фото: редактор «припасувати», кругле фото людини біля імені');
  {
    const q = await ctx.newPage(); const es = []; q.on('pageerror', e => es.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const img = 'data:image/jpeg;base64,' + require('fs').readFileSync(path.join(__dirname, 'fixtures', 'product.jpg')).toString('base64');
    await q.evaluate(src => { window.__cr = fitPhoto(src, 'round'); }, img); await q.waitForTimeout(300);
    const ed = await q.evaluate(() => ({ frame: !!$('.fit-frame.round'), rng: !!$('.fit-zoom input') }));
    const fr = await q.locator('.fit-frame').boundingBox();
    await q.mouse.move(fr.x + fr.width / 2, fr.y + fr.height / 2); await q.mouse.down(); await q.mouse.move(fr.x + fr.width / 2 + 30, fr.y + fr.height / 2 + 10); await q.mouse.up();
    await q.evaluate(() => { const r = $('.fit-zoom input'); r.value = 400; r.dispatchEvent(new Event('input')); });
    await q.click('.fit-box [data-c=ok]'); await q.waitForTimeout(200);
    const out = await q.evaluate(async () => { const u = await window.__cr; const im = await new Promise(r => { const i = new Image(); i.onload = () => r(i); i.src = u; }); return { w: im.naturalWidth, h: im.naturalHeight, gone: !$('.fit-wrap') }; });
    ok(ed.frame && ed.rng && out.w === 720 && out.h === 720 && out.gone, 'редактор: рамка, масштаб, тягнути; «Готово» дає квадратне фото ' + JSON.stringify(out));
    await q.evaluate(() => { U.stack = []; navigate('birthdays'); A.personNew(); }); await q.waitForTimeout(400);
    const ps = await q.evaluate(() => ({ cam: !!$('#sheetBody .sheet-top [data-a=giftPhotoPick]'), slot: !!$('#sheetBody #gThumb .gift-ph-add.round'), next: $('#gThumb').nextElementSibling.id,
      t: $('#sheetBody').textContent, big: !!$('#sheetBody .ph-chip') }));
    ok(ps.cam && ps.slot && ps.next === 'pName' && !/Нагадаю за 2 тижні/.test(ps.t) && !ps.big, 'вікно людини: кругле фото біля імені, кнопка фото біля хрестика, без рядка про нагадування');
    ok(es.length === 0, 'без JS-помилок (фото) ' + es.join('; '));
    await q.close();
  }

  console.log('8sp. Жорсткі нагадування: щогодини, підбадьорити «кинути», тролити, після зриву — «ай бля»');
  {
    const q = await ctx.newPage(); const es = []; q.on('pageerror', e => es.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    const r = await q.evaluate(() => {
      S.settings.gender = 'm'; S.settings.tone = 'spicy';
      S.goals.push({ id: 'h', type: 'habit', title: 'Біг', per: 'day', log: {}, time: '20:00', created: 1 },
        { id: 'q', type: 'quit', title: 'Алкоголь', start: addDays(today(), -6), log: {}, slips: {}, time: '20:00', created: 1 }); save();
      const tm = addDays(today(), 1), all = REMINDER_PROVIDERS.flatMap(f => f()).filter(x => x.goal && x.date === tm);
      const h = all.filter(x => x.goal === 'h').map(x => new Date(x.at).getHours()), qq = all.filter(x => x.goal === 'q');
      S.settings.tone = 'soft'; const soft = REMINDER_PROVIDERS.flatMap(f => f()).filter(x => x.goal && x.date === tm).length;
      S.settings.tone = 'spicy';
      A.goalRelapse({ id: 'q' }); const roast = $('#sheetBody').textContent;
      return { h, qn: qq.length, first: qq[0].text, troll: qq[1].text, t1: qq[0].t1, t2: qq[0].t2, soft, roast };
    });
    ok(r.h.join() === '20,21,22,23' && r.qn === 4 && r.soft === 2, 'жорстко — щогодини 20…23 (і для «кинути»), лагідно — раз на день ' + JSON.stringify([r.h, r.qn, r.soft]));
    ok(/7 днів|7 дні/.test(r.first) && !/долбойоб/.test(r.first), '«кинути»: перше — підбадьорити з кількістю днів: ' + r.first);
    ok(/відміт|галочк|Тиша|ссикуй|Зірвався/i.test(r.troll), '«кинути»: далі, поки не відмічено, — тролить: ' + r.troll);
    ok(r.t1 && r.t2 && /бля|лошара|Пиздець|злився|Слів нема/.test(r.t2), 'після кнопки в сповіщенні — свій текст (відмітив / зірвався): ' + r.t2);
    ok(/бля|лошара|Пиздець|злився|Слів нема/.test(r.roast), 'натиснув «Зірвався» в застосунку — «ай бля, ну ти і…»: ' + r.roast.slice(0, 90));
    const sk = await q.evaluate(() => {
      const g = S.goals.find(x => x.id === 'h'); g.log = { [addDays(today(), -1)]: 1, [addDays(today(), -2)]: 1 }; save();
      navigate('goal', { id: 'h' }); const btn = !!$('[data-a=goalSkip]');
      A.goalSkip({ id: 'h' }); const toastTxt = $('#toast') ? $('#toast').textContent : '';
      const red = Goals.slipOn(g, today()), noNag = !REMINDER_PROVIDERS.flatMap(f => f()).some(x => x.goal === 'h' && x.date === today());
      const undo = !!$('.goal-hero [data-a=goalSkip]');
      S.settings.tone = 'soft'; const soft = REMINDER_PROVIDERS.flatMap(f => f()).find(x => x.goal === 'h');
      return { btn, toastTxt, red, noNag, undo, softT2: soft.t2, softA2: soft.a2 };
    });
    ok(sk.btn && sk.red && sk.noNag && sk.undo && /бля|охуєть|Чудово|халявщик|Диван/.test(sk.toastTxt),
      'звичка: «Не зробив» — червоний день, нагадувань на сьогодні більше нема, жорсткий підкол: ' + sk.toastTxt);
    ok(sk.softA2 === 'Не зробив' && /Завтра новий день/.test(sk.softT2), 'лагідно — кнопка «Не зробив» теж є, текст спокійний');
    ok(es.length === 0, 'без JS-помилок (жорсткі) ' + es.join('; '));
    await q.close();
  }

  console.log('8sv. Заощадження безкоштовного ліміту ШІ');
  {
    const q = await ctx.newPage(); const es = []; q.on('pageerror', e => es.push(e.message));
    let gCalls = 0;
    await q.route('**/generativelanguage.googleapis.com/**', r => { gCalls++; r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ candidates: [{ content: { parts: [{ text: '{"kind":"task","title":"Стоматолог","short":"Опис"}' }] } }] }) }); });
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    // проста фраза — без ШІ
    const v = await q.evaluate(async () => { Keys.set('AQ.testkey1234567890abcdef'); await startVoice('завтра о 10 стоматолог'); return { ref: U.vc.refining, t: U.vc.r.title }; });
    ok(!v.refining && /стоматолог/i.test(v.t) && gCalls === 0, 'проста голосова фраза розбирається без ШІ ' + JSON.stringify(v));
    // однаковий запит удруге — з памʼяті
    const c = await q.evaluate(async () => { const b = { contents: [{ parts: [{ text: 'про книгу Кобзар' }] }] }; const a1 = await gemini(b); const a2 = await gemini(b); return { a: a1.cached, b: a2.cached }; });
    ok(!c.a && c.b && gCalls === 1, 'однаковий запит удруге береться з памʼяті, без звернення до ШІ ' + JSON.stringify(c) + ' calls=' + gCalls);
    // каталог знайшов достатньо — в інтернеті не шукаємо
    await q.route('**/www.googleapis.com/books/**', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ items: [1, 2, 3, 4].map(i => ({ volumeInfo: { title: 'Кобзар ' + i, authors: ['Т. Шевченко'] } })) }) }));
    for (const h of ['**/openlibrary.org/**', '**/starylev.com.ua/**', '**/uk.wikipedia.org/**']) await q.route(h, r => r.fulfill({ status: 404, body: '' }));
    const before = gCalls;
    await q.evaluate(() => { go('more'); navigate('books'); A.fab(); }); await q.waitForTimeout(350);
    await q.fill('#bkQ', 'Кобзар'); await q.click('[data-a=bookFind]'); await q.waitForTimeout(1500);
    ok(gCalls > before && await q.locator('#bkRes [data-a=bookPick]').count() === 4, 'пошук книги — одразу й в інтернеті (паралельно з каталогами), каталожні 4 показано');
    // перемикач «Користуватися Claude»
    const off = await q.evaluate(() => { ClaudeKeys.set('sk-ant-test-123456789'); S.settings.claudeOff = true; const o1 = AI.order().join(); S.settings.claudeOff = false; const o2 = AI.order().join(); settingsSheet('claude'); return { o1, o2, tg: !!$('[data-a=claudeToggle]') }; });
    ok(off.o1 === 'gemini' && off.o2 === 'gemini,claude' && off.tg, 'перемикач «Користуватися Claude» вимикає Claude без видалення ключа ' + JSON.stringify(off));
    ok(es.length === 0, 'без JS-помилок (заощадження) ' + es.join('; '));
    await q.close();
  }

  console.log('8ce. Перейменування категорії довгим натисканням');
  {
    const q = await ctx.newPage(); const ec = []; q.on('pageerror', e => ec.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { U.seg.fin = 'overview'; go('finance'); txSheet(null, 'exp'); }); await q.waitForTimeout(350);
    await q.fill('#xAmount', '123');
    const chip = q.locator('#xCats [data-cat=food]'); const bb = await chip.boundingBox();
    await q.mouse.move(bb.x + bb.width / 2, bb.y + bb.height / 2); await q.mouse.down(); await q.waitForTimeout(700); await q.mouse.up(); await q.waitForTimeout(150);
    ok(await q.locator('#catEdit #ceName').count() === 1 && await q.evaluate(() => $('#ceName').value === 'Продукти'), 'довге натискання на категорію відкриває віконце редагування');
    await q.fill('#ceName', 'Їжа додому'); await q.click('#catEdit [data-a=ceSave]'); await q.waitForTimeout(150);
    const r = await q.evaluate(() => ({ chip: $('#xCats [data-cat=food]').textContent.trim(), amount: $('#xAmount').value, sheet: $('#sheetWrap').classList.contains('open'), name: Fin.cat('exp', 'food')[2], on: $('#xCats [data-cat=food]').classList.contains('on') }));
    ok(/Їжа додому/.test(r.chip) && r.amount === '123' && r.sheet && r.name === 'Їжа додому' && r.on, 'категорію перейменовано — форма відкрита, сума збережена ' + JSON.stringify(r));
    await q.click('[data-a=txSave]'); await q.waitForTimeout(200);
    ok(await q.evaluate(() => S.tx.some(t => t.cat === 'food' && t.amount === 123) && /Їжа додому/.test($('#view').textContent)), 'витрата записана, нова назва категорії видна у фінансах');
    const bk = await q.evaluate(() => { txSheet(null, 'exp'); catEditOpen('food', 'exp'); const h = window.onAndroidBack(); return { h, dlg: !!$('#catEdit'), sheet: $('#sheetWrap').classList.contains('open') }; });
    ok(bk.h && !bk.dlg && bk.sheet, 'жест «назад» закриває віконце категорії, а форма лишається ' + JSON.stringify(bk));
    await q.evaluate(() => { closeSheet(); catEditOpen('food', 'exp'); }); await q.click('#catEdit [data-a=ceReset]'); await q.waitForTimeout(100);
    ok(await q.evaluate(() => Fin.cat('exp', 'food')[2] === 'Продукти'), '«Як було» повертає стандартну назву');
    ok(ec.length === 0, 'без JS-помилок (категорії) ' + ec.join('; '));
    await q.close();
  }

  console.log('8sl. Спільний список покупок (Firebase)');
  {
    const db = {}; let auths = 0;
    const mk = async () => {
      const q = await ctx.newPage(); q.errs = []; q.on('pageerror', e => q.errs.push(e.message));
      await q.addInitScript(() => { delete window.EventSource; });
      await q.route('**/identitytoolkit.googleapis.com/**', r => { auths++; r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ idToken: 'tok' + auths, expiresIn: '3600', localId: 'u' + auths }) }); });
      await q.route('**/*.firebasedatabase.app/**', r => {
        const u = new globalThis.URL(r.request().url()); const m = u.pathname.match(/^\/lists\/([a-z0-9]+)\/items\.json$/);
        if (!m || !u.searchParams.get('auth') || m[1].length < 20) return r.fulfill({ status: 401, body: '{"error":"Permission denied"}' });
        const L = db[m[1]] = db[m[1]] || {};
        if (r.request().method() === 'GET') return r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(Object.keys(L).length ? L : null) });
        if (u.searchParams.get('x-http-method-override') === 'PATCH') { const ch = JSON.parse(r.request().postData()); Object.assign(L, ch); return r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ch) }); }
        r.fulfill({ status: 400, body: '{}' });
      });
      await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload(); await q.evaluate(() => go('shop')); await q.waitForTimeout(200);
      return q;
    };
    const p1 = await mk();
    await p1.evaluate(() => { S.shop.push({ id: 'a1', name: 'Молоко', qty: '2', buy: '', price: 0, bought: false }, { id: 'a2', name: 'Хліб', qty: '', buy: '', price: 0, bought: false }, { id: 'a3', name: 'Ліки від тиску', qty: '', buy: '', price: 0, bought: false }); save(); render(); });
    await p1.click('[data-a=shareOpen]'); await p1.waitForTimeout(250);
    await p1.click('[data-a=shareCreate]'); await p1.waitForTimeout(800);
    const code = await p1.evaluate(() => $('.sh-code b') && $('.sh-code b').textContent);
    const id = (code || '').replace(/-/g, '');
    ok(id.length === 20 && !Object.keys(db[id] || {}).length, 'створено спільний список — код показано, особисті товари нікуди не пішли ' + code);
    await p1.evaluate(() => closeSheet()); await p1.waitForTimeout(200);
    ok(await p1.locator('.shop-lists [data-v=shared].on').count() === 1 && await p1.locator('.shop-lists [data-v=mine]').count() === 1, 'у покупках дві вкладки: «Мої» і «Спільний»');
    // з «Моїх» — один товар кнопкою
    await p1.evaluate(() => { U.shopList = 'mine'; U.shopMode = 'all'; render(); }); await p1.waitForTimeout(150);
    await p1.click('[data-a=shopSend][data-ids=a1]'); await p1.waitForTimeout(800);
    ok(db[id] && db[id].a1 && db[id].a1.name === 'Молоко' && !db[id].a2 && !db[id].a3, 'один товар відправлено у спільний — інші лишились особистими');
    ok(await p1.evaluate(() => !curShop().some(i => i.id === 'a1')), 'відправлений товар зник із «Моїх»');
    const p2 = await mk();
    await p2.evaluate(() => { S.shop.push({ id: 'b0', name: 'Яйця', qty: '10', buy: '', price: 0, bought: false }); save(); });
    await p2.click('[data-a=shareOpen]'); await p2.waitForTimeout(250);
    await p2.fill('#shJoin', code.toUpperCase()); await p2.click('[data-a=shareJoin]'); await p2.waitForTimeout(900);
    const j2 = await p2.evaluate(() => ({ shared: curShop().map(i => i.name).join(), list: U.shopList, mine: S.shop.filter(i => !i.sh).map(i => i.name).join() }));
    ok(j2.list === 'shared' && j2.shared === 'Молоко' && j2.mine === 'Яйця' && !db[id].b0, 'друга людина приєдналась — бачить спільне, її «Мої» не передались ' + JSON.stringify(j2));
    // друга додає у спільний і відмічає «куплено»
    await p2.evaluate(() => { U.shopMode = 'other'; render(); A.fab(); }); await p2.waitForTimeout(350);
    ok(await p2.locator('#sfKind [data-k=other].on').count() === 1 && await p2.locator('.sh-note').count() === 1, 'на вкладці «Інше» нова річ одразу «Інше», видно що піде у спільний');
    await p2.fill('#sfName', 'Пральний порошок'); await p2.click('[data-a=shopAddPlain]'); await p2.waitForTimeout(300);
    await p2.evaluate(() => { S.shop.find(i => i.id === 'a1').bought = true; save(); }); await p2.waitForTimeout(900);
    await p1.evaluate(() => ShopSync.pull()); await p1.waitForTimeout(400);
    const r1 = await p1.evaluate(() => ({ b: (S.shop.find(i => i.id === 'a1') || {}).bought, pw: S.shop.find(i => i.name === 'Пральний порошок'), eg: S.shop.some(i => i.name === 'Яйця') }));
    ok(r1.b === true && r1.pw && r1.pw.sh && r1.pw.kind === 'other' && !r1.eg, 'у першої: молоко куплене, порошок у спільному «Іншому», чужих «Моїх» немає ' + JSON.stringify(r1));
    // усі одразу
    for (const m of ['all', 'other']) { // «Усі в спільний» — для товарів поточної вкладки
      await p1.evaluate(m => { U.shopList = 'mine'; U.shopMode = m; render(); }, m); await p1.waitForTimeout(150);
      if (await p1.locator('[data-a=shopSendAll]').count()) { await p1.click('[data-a=shopSendAll]'); await p1.waitForTimeout(300); await p1.click('[data-a=askYes]'); await p1.waitForTimeout(900); }
    }
    ok(db[id].a2 && db[id].a3 && await p1.evaluate(() => !S.shop.some(i => !i.sh)), '«Відправити все» переносить усі особисті товари');
    // назад у «Мої» — для інших зникає
    await p1.evaluate(() => { A.shopMove({ id: 'a3' }); }); await p1.waitForTimeout(800);
    ok(db[id].a3 && db[id].a3.del, 'перенесений назад у «Мої» товар у спільному видалено');
    // офлайн
    await p1.route('**/*.firebasedatabase.app/**', r => r.abort());
    await p1.evaluate(() => { S.shop.push({ id: 'c1', name: 'Сир', qty: '', buy: '', price: 0, bought: false, sh: true }); save(); }); await p1.waitForTimeout(800);
    ok(!db[id].c1 && await p1.evaluate(() => ShopSync.state === 'offline'), 'без звʼязку — товар лишився в телефоні');
    // вихід
    await p2.evaluate(() => ShopSync.leave());
    ok(await p2.evaluate(() => !S.shopShare && S.shop.map(i => i.name).join() === 'Яйця'), 'вихід — спільне зникло, «Мої» лишились');
    ok(p1.errs.length === 0 && p2.errs.length === 0, 'без JS-помилок (спільний список) ' + p1.errs.concat(p2.errs).join('; '));
    await p1.close(); await p2.close();
  }

  console.log('8ok. Покупки: продукти й інше');
  {
    const q = await ctx.newPage(); const eo = []; q.on('pageerror', e => eo.push(e.message));
    await q.goto(URL); await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { S.shop.push({ id: 'k1', name: 'Молоко', qty: '', price: 40, dish: 'Інше', bought: false }, { id: 'k2', name: 'Туалетний папір', qty: '', price: 90, dish: 'Інше', bought: false }, { id: 'k3', name: 'Губки для посуду', price: 30, dish: 'Інше', bought: true, kind: 'other' }); save(); U.shopMode = 'all'; go('shop'); }); await q.waitForTimeout(250);
    const t1 = (await q.evaluate(() => $('#view').innerText));
    await q.evaluate(() => { U.shopMode = 'other'; render(); }); await q.waitForTimeout(150);
    const t2 = (await q.evaluate(() => $('#view').innerText));
    ok(/Молоко/.test(t1) && !/папір/.test(t1) && /папір/.test(t2) && !/Молоко/.test(t2), 'перемикач «Страви · Продукти · Інше» — побутове окремо від їжі');
    await q.evaluate(() => { U.shopMode = 'dishes'; render(); }); await q.waitForTimeout(150);
    const md = await q.evaluate(() => ({ t: $('#view').innerText, seg: $$('.shop-modes button').map(x => x.innerText.replace(/\s+/g, ' ').trim()) }));
    ok(!/Без страви/.test(md.t) && !/Молоко/.test(md.t), 'у «Стравах» немає групи «Без страви» — ці продукти лише в «Продукти»');
    ok(md.seg.length === 3 && /^Продукти/.test(md.seg[0]) && /^Інше/.test(md.seg[1]) && /^Страви/.test(md.seg[2]) && /\d/.test(md.seg[0]) && /\d/.test(md.seg[1]),
      'вкладки: Продукти · Інше · Страви, з лічильником того, що ще купити: ' + md.seg.join(' | '));
    const sw = await q.evaluate(() => { ShopSync.on = () => true; const it = S.shop.find(x => x.id === 'k1'); it.sh = true; shopSheet('k1');
      const top = $('#sheetBody .sheet-top'); const r = { sw: !!top.querySelector('.kind-sw'), mv: (top.querySelector('.sh-move-top') || {}).textContent || '', old: !!$('#sheetBody .kind-chips, #sheetBody .sh-move') };
      return r; });
    await q.waitForTimeout(500); await q.click('#sheetBody .kind-sw .chip.on'); await q.waitForTimeout(200);
    sw.k = await q.evaluate(() => { const k = getKind('sKind'); closeSheet(); delete S.shop.find(x => x.id === 'k1').sh; return k; });
    ok(sw.sw && /в мої/.test(sw.mv) && !sw.old && sw.k === 'other', 'вікно товару: перемикач Продукти/Інше і «в мої» — у шапці, натиск на повзунок перемикає');
    await q.evaluate(() => { S.shop.forEach(i => i.bought = true); save(); A.shopToExpense(); }); await q.waitForTimeout(200);
    const tx = await q.evaluate(() => S.tx.map(t => t.cat + ':' + t.amount).sort().join());
    ok(tx === 'food:40,shopping:120', 'у витрати: продукти → «Продукти», інше → «Покупки» ' + tx);
    ok(eo.length === 0, 'без JS-помилок (продукти/інше) ' + eo.join('; '));
    await q.close();
  }

  console.log('8b. Улюблені продукти');
  {
    const fx = n => path.join(__dirname, 'fixtures', n);
    const cut = 'data:image/png;base64,' + require('fs').readFileSync(fx('product_cut.png')).toString('base64');
    const q = await b.newPage({ viewport: { width: 390, height: 844 } });
    const e2 = []; q.on('pageerror', e => e2.push(e.message));
    // emulate the native ML Kit cutout (the real one runs only inside the Android app)
    await q.addInitScript(c => { window.AndroidBridge = { cutout: (data, id) => setTimeout(() => window.__cutCb(id, c, null), 200) }; }, cut);
    await q.goto(URL);
    await q.evaluate(() => { localStorage.clear(); }); await q.reload();
    await q.evaluate(() => { S.shop.push({ id: 'b1', name: 'Йогурт грецький', qty: '', price: 54.9, dish: 'Інше', store: 'Сільпо', bought: true, url: 'https://x.ua/p' }, { id: 'b2', name: 'Кефір', qty: '', price: 40, dish: 'Інше', store: 'АТБ', bought: false, url: 'https://x.ua/k' }); save(); U.shopMode = 'all'; go('shop'); });
    ok(await q.locator('[data-a=favFromShop]').count() === 0 && await q.locator('.go-link').count() === 1, 'у покупках немає «в улюблені», посилання на товар — кнопкою');
    await q.evaluate(() => { U.stack = []; go('more'); navigate('favs'); A.favNew(); }); await q.waitForTimeout(350);
    const [fc] = await Promise.all([q.waitForEvent('filechooser'), q.click('[data-a=favAdd]')]); await fc.setFiles(fx('product.jpg'));
    await q.waitForSelector('.ad-preview img', { timeout: 10000 }); await q.waitForTimeout(300);
    await q.fill('#fvName', 'Йогурт грецький'); await q.fill('#fvStore', 'Сільпо');
    ok(await q.evaluate(() => !!U.favNew.cut), 'Ще → Улюблені → фото → фон вирізано');
    await q.click('[data-a=favStyle][data-v=dark]'); await q.waitForTimeout(400);
    ok(await q.evaluate(() => U.favNew.style === 'dark' && U.favNew.ad.startsWith('data:image/jpeg')), 'рекламна картка в обраному стилі');
    await q.fill('#fvName', ''); await q.click('[data-a=favSave]'); await q.waitForTimeout(150);
    ok(await q.evaluate(() => S.favs.length === 0), 'валідація: без назви не зберігається');
    await q.fill('#fvName', 'Йогурт грецький'); await q.click('.stars [data-v="4"]');
    await q.click('[data-a=favSave]'); await q.waitForTimeout(500);
    const fv = await q.evaluate(() => S.favs[0]);
    ok(fv && fv.rating === 4 && fv.ad && fv.cut && fv.photo && fv.store === 'Сільпо', 'збережено в улюблені (картка, вирізане та оригінальне фото)');
    await q.click('.fav-card'); await q.waitForTimeout(300);
    await q.click('[data-a=favToShop]'); await q.waitForTimeout(100);
    ok(await q.evaluate(() => S.shop.some(i => !i.bought && i.name === 'Йогурт грецький')), '«Купити ще» → у список покупок');
    await q.screenshot({ path: shots + '11b-fav.png', fullPage: true });
    ok(!e2.length, 'без JS-помилок у сценарії улюблених ' + e2.join('; '));
    await q.close();
    // without the native module: framed photo instead of a cutout
    await p.evaluate(() => { U.stack = []; S.favs = []; navigate('favs'); A.favNew(); }); await p.waitForTimeout(350);
    const [fc2] = await Promise.all([p.waitForEvent('filechooser'), p.click('[data-a=favAdd]')]); await fc2.setFiles(fx('product.jpg'));
    await p.waitForSelector('.ad-preview img', { timeout: 10000 });
    ok(await p.evaluate(() => !U.favNew.cut && !!U.favNew.ad && /Android/.test(U.favNew.cutErr)), 'без модуля вирізання — красива рамка з поясненням');
    await p.evaluate(() => { U.favNew = null; U.stack = []; go('home'); });
  }

  console.log('8d. Автовиправлення слів');
  await p.evaluate(() => { U.stack = []; go('shop'); shopSheet(); }); await p.waitForTimeout(400);
  await p.fill('#sfName', 'Маонез'); await p.click('#sfQty'); await p.waitForTimeout(100);
  ok(await p.evaluate(() => $('#sfName').value === 'Майонез' && /Маонез → /.test($('.spell-hint').textContent)), 'описка виправлена: Маонез → Майонез');
  await p.click('[data-a=spellUndo]');
  ok(await p.evaluate(() => $('#sfName').value === 'Маонез'), '«Повернути» скасовує виправлення');
  ok(await p.evaluate(() => Spell.fix('Записатися до стоматолга').text === 'Записатися до стоматолога' && Spell.fix('Подзвонити Олі').text === 'Подзвонити Олі'), 'відмінки враховуються, імена не чіпаються');
  ok(await p.evaluate(() => Spell.fix('Кульочки').text === 'Кульочки' && Spell.fix('пакетики кульочки').changes.length === 0 && (S.settings.spellKeep || []).includes('маонез') && Spell.fix('Маонез').text === 'Маонез'), 'не «виправляє» інші слова (кульочки ≠ булочки); після «Повернути» слово більше не чіпає');
  await p.evaluate(() => closeSheet()); await p.waitForTimeout(300);
  await p.evaluate(() => { U.calView = 'week'; go('calendar'); });
  ok(await p.evaluate(() => $$('[data-a=calView]')[0].dataset.v === 'week' && $('[data-a=calView].on').dataset.v === 'week'), 'календар відкривається на тижні, «Тиждень» перший');

  console.log('8e. Вибір дати й часу (барабани)');
  await p.evaluate(() => { U.stack = []; go('calendar'); eventSheet(null, today()); }); await p.waitForTimeout(400);
  ok(await p.evaluate(() => $('#eDate').type === 'hidden' && !!$('.pick-btn[data-for=eDate]') && !!$('.pick-btn[data-for=eTime]')), 'системні поля дати/часу замінено кнопками');
  await p.click('.pick-btn[data-for=eTime]'); await p.waitForTimeout(350);
  ok(await p.locator('#pickerWrap.open #pkH').count() === 1 && await p.locator('#sheetWrap.open').count() === 1, 'барабани часу відкриваються поверх форми');
  await p.screenshot({ path: shots + '04c-timepicker.png' });
  for (const [w, i] of [['pkH', 19], ['pkMi', 2]]) { await p.evaluate(([w, i]) => { const el = document.getElementById(w); el.scrollTop = i * 44; el.dispatchEvent(new Event('scroll')); }, [w, i]); await p.waitForTimeout(220); }
  await p.click('[data-a=pickDone]'); await p.waitForTimeout(300);
  ok(await p.evaluate(() => $('#eTime').value === '19:10' && /19:10/.test($('.pick-btn[data-for=eTime]').textContent)), 'час 19:10 обрано барабанами');
  await p.click('.pick-btn[data-for=eDate]'); await p.waitForTimeout(350);
  await p.screenshot({ path: shots + '04d-datepicker.png' });
  await p.evaluate(() => { const el = $('#pkM'); el.scrollTop = 1 * 44; el.dispatchEvent(new Event('scroll')); }); await p.waitForTimeout(250);
  await p.evaluate(() => { const el = $('#pkD'); el.scrollTop = 30 * 44; el.dispatchEvent(new Event('scroll')); }); await p.waitForTimeout(250);
  ok(await p.evaluate(() => $$('#pkD .pk-it').length <= 29 && Picker.st.d <= 29), 'лютий: днів у барабані менше, день обмежено');
  await p.click('.picker button[data-a=pickCancel]'); await p.waitForTimeout(300);
  await p.evaluate(() => closeSheet()); await p.waitForTimeout(300);

  console.log('8c. Налаштування + фото профілю');
  {
    await p.evaluate(() => { S.settings.pin = ''; save(); U.stack = []; go('home'); });
    await p.click('[data-a=settings]'); await p.waitForTimeout(400);
    ok(await p.locator('#sheetBody .st-row').count() >= 6 && await p.locator('#sheetBody .st-t-gem svg').count() === 1 && await p.locator('#sheetBody input').count() === 0, 'меню: чистий список без зайвого тексту, значок Gemini (Figma: sparkles)');
    await p.click('#sheetBody [data-a=stOpen][data-v=profile]'); await p.waitForTimeout(250);
    await p.fill('#stName', 'Танічка'); await p.evaluate(() => closeSheet()); await p.waitForTimeout(300);
    ok(await p.evaluate(() => S.settings.name === 'Танічка'), 'імʼя зберігається без кнопки «Зберегти»');
    await p.click('[data-a=settings]'); await p.waitForTimeout(400); await p.click('#sheetBody [data-a=stOpen][data-v=profile]'); await p.waitForTimeout(250);
    const [fc3] = await Promise.all([p.waitForEvent('filechooser'), p.click('[data-a=avatarMenu]')]); await fc3.setFiles(path.join(__dirname, 'fixtures', 'product.jpg'));
    await p.waitForSelector('#cropWrap img', { timeout: 5000 }); await p.waitForTimeout(300);
    await p.fill('#cropZoom', '2'); await p.evaluate(() => $('#cropZoom').dispatchEvent(new Event('input')));
    const box = await p.locator('#cropWrap').boundingBox();
    await p.mouse.move(box.x + box.width / 2, box.y + box.height / 2); await p.mouse.down(); await p.mouse.move(box.x + box.width / 2 + 40, box.y + box.height / 2 + 30, { steps: 5 }); await p.mouse.up();
    await p.screenshot({ path: shots + '12b-crop.png' });
    await p.click('[data-a=cropDone]'); await p.waitForTimeout(700);
    const av = await p.evaluate(async () => { const d = await Photos.get(S.settings.avatar); const i = new Image(); i.src = d; await i.decode(); return { w: i.width, h: i.height, head: !!$('#top .head-ava') }; });
    ok(av.w === 480 && av.h === 480 && av.head, 'фото обрізано (480×480) і показано в шапці');
    await p.screenshot({ path: shots + '12c-settings.png', fullPage: true });
    await p.evaluate(() => closeSheet());
  }

  console.log('9. Видалення даних');
  await p.evaluate(() => navigate('cycle')); await p.click('[data-a=cycWipe]'); await p.waitForTimeout(350); await p.click('[data-a=askYes]'); await p.waitForTimeout(200);
  ok(await p.evaluate(() => S.cycle.periods.length === 0), 'дані циклу видалено');

  console.log('\nJS-помилки:', errs.length ? errs : 'немає');
  if (errs.length) fails++;
  console.log(fails ? `ПРОВАЛЕНО: ${fails}` : 'УСІ ПЕРЕВІРКИ ПРОЙДЕНО');
  await b.close();
})();
