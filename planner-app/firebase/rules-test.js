// Перевірка правил бази на локальному емуляторі — ті самі запити, що робить застосунок (sharedlist.js).
// Запуск (потрібні Java і firebase-tools): cd planner-app/firebase && npx firebase-tools emulators:exec --only database --project demo-lad "node rules-test.js"
const NS = 'demo-lad', BASE = 'http://127.0.0.1:9000';
const b64 = o => Buffer.from(JSON.stringify(o)).toString('base64url');
const now = Math.floor(Date.now() / 1000);
const TOKEN = b64({ alg: 'none', typ: 'JWT' }) + '.' + b64({ sub: 'anon1', user_id: 'anon1', iat: now, exp: now + 3600, aud: NS, iss: 'https://securetoken.google.com/' + NS, firebase: { sign_in_provider: 'anonymous' } }) + '.';
const url = (path, auth = true) => `${BASE}/${path}.json?ns=${NS}-default-rtdb${auth ? '&auth=' + TOKEN : ''}`;
const req = async (method, path, body, auth = true) => {
  const r = await fetch(url(path, auth) + (method === 'PATCH' ? '&x-http-method-override=PATCH' : ''), { method: method === 'PATCH' ? 'POST' : method, body: body === undefined ? undefined : JSON.stringify(body) });
  return r.status;
};
let fail = 0;
const ok = (c, m) => { console.log((c ? '  ✓ ' : '  ✗ ') + m); if (!c) fail++; };
const CODE = 'abcdefghjkmnpqrstuvw'; // 20 символів, як ShopSync.newId()
(async () => {
  const item = { name: 'Молоко', qty: '1 л', price: 42.5, bought: false, dish: 'Інше', avg: true, kind: 'food', from: 'Мама', ts: Date.now() };
  ok(await req('PATCH', `lists/${CODE}/items`, { m1abc23: item, m2xyz: { del: true, ts: Date.now() } }) === 200, 'застосунок записує товари й «видалені» мітки (PATCH, як у sharedlist.js)');
  ok(await req('GET', `lists/${CODE}/items`) === 200, 'застосунок читає свій список');
  ok(await req('GET', `lists/${CODE}/items`, undefined, false) === 401 || await req('GET', `lists/${CODE}/items`, undefined, false) === 403, 'без входу читати не можна');
  ok([401, 403].includes(await req('PATCH', `lists/${CODE}/items`, { x: item }, false)), 'без входу писати не можна');
  ok([401, 403].includes(await req('GET', 'lists')), 'переглянути всі списки неможливо');
  ok([401, 403].includes(await req('GET', '')), 'корінь бази закритий');
  ok([401, 403].includes(await req('PUT', 'lists/short/items/a', item)), 'короткий (вгадуваний) код списку заборонено');
  ok([400, 401, 403].includes(await req('PATCH', `lists/${CODE}/items`, { bad: { name: 'x' } })), 'товар без часу зміни відхилено');
  ok([400, 401, 403].includes(await req('PATCH', `lists/${CODE}/items`, { bad: { name: 'x', ts: 1, hack: 'y' } })), 'невідоме поле відхилено');
  ok([400, 401, 403].includes(await req('PATCH', `lists/${CODE}/items`, { bad: { name: 'x'.repeat(301), ts: 1 } })), 'надто довгий текст відхилено');
  ok([400, 401, 403].includes(await req('PUT', `lists/${CODE}/other`, { a: 1 })), 'писати поза «items» не можна');
  ok(await req('DELETE', `lists/${CODE}/items/m1abc23`) === 200, 'видалення товару працює');
  console.log(fail ? `ПОМИЛОК: ${fail}` : 'ПРАВИЛА ПЕРЕВІРЕНО');
  process.exit(fail ? 1 : 0);
})();
