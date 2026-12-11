// 「返回主页」与「作业 24 小时提醒」专项回归
// usage: node home-reminder.test.js [baseUrl]
const http = require('http');
const BASE = process.argv[2] || 'http://127.0.0.1:8081';
const U = new URL(BASE);
const results = [];

function request(jar, method, path, body, contentType) {
  return new Promise((resolve, reject) => {
    const headers = {};
    if (jar && Object.keys(jar).length) {
      headers.Cookie = Object.keys(jar).map((k) => k + '=' + jar[k]).join('; ');
    }
    if (body != null) {
      headers['Content-Type'] = contentType || 'application/text';
      headers['Content-Length'] = Buffer.byteLength(body);
    }
    const req = http.request({ host: U.hostname, port: U.port || 80, path, method, headers }, (res) => {
      for (const line of res.headers['set-cookie'] || []) {
        const [pair] = line.split(';');
        const i = pair.indexOf('=');
        if (i > 0) jar[pair.slice(0, i)] = pair.slice(i + 1);
      }
      let data = '';
      res.on('data', (c) => (data += c));
      res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, text: data }));
    });
    req.on('error', reject);
    if (body != null) req.write(body);
    req.end();
  });
}

function rec(ok, name, detail) {
  results.push({ ok, name, detail: String(detail == null ? '' : detail).slice(0, 140) });
}

(async () => {
  // ---------- /home 按身份分流 ----------
  const anon = {};
  let r = await request(anon, 'GET', '/home');
  rec(r.status === 302 && String(r.headers.location).endsWith('/index.html'),
    '游客 /home → 门户首页', r.status + ' ' + (r.headers.location || ''));

  const student = {};
  await request(student, 'POST', '/common/login/login',
    JSON.stringify({ username: '2414500055', password: '2414500055', group: 'student' }));
  r = await request(student, 'GET', '/home');
  rec(r.status === 302 && String(r.headers.location).endsWith('/student/Course_list.html'),
    '学生 /home → 我的课程', r.status + ' ' + (r.headers.location || ''));

  const teacher = {};
  await request(teacher, 'POST', '/common/login/login',
    JSON.stringify({ username: 'jiaoshi', password: '123456', group: 'teacher' }));
  r = await request(teacher, 'GET', '/home');
  rec(r.status === 302 && String(r.headers.location).endsWith('/teacher/teacher-center.html'),
    '教师 /home → 教师中心', r.status + ' ' + (r.headers.location || ''));

  const ta = {};
  await request(ta, 'POST', '/common/login/login',
    JSON.stringify({ username: 'zhujiao', password: '123456', group: 'ta_assist' }));
  r = await request(ta, 'GET', '/home');
  rec(r.status === 302 && String(r.headers.location).endsWith('/teacher/teacher-center.html'),
    '助教 /home → 教师中心', r.status + ' ' + (r.headers.location || ''));

  const admin = {};
  r = await request(admin, 'POST', '/admin/admin_login', 'username=admin&password=admin',
    'application/x-www-form-urlencoded');
  r = await request(admin, 'GET', '/home');
  rec(r.status === 302 && String(r.headers.location).endsWith('/admin/admin_main'),
    '管理员 /home → 管理后台', r.status + ' ' + (r.headers.location || ''));

  // ---------- 24 小时提醒接口 ----------
  r = await request(student, 'GET', '/student/reminder/list');
  let json = null;
  try { json = JSON.parse(r.text); } catch (e) { /* ignore */ }
  rec(r.status === 200 && json && json.code === 0, '学生提醒接口可用', r.status + ' ' + (json && json.msg));
  const due24 = json && json.body && json.body.due_24h;
  rec(Array.isArray(due24), '接口返回 due_24h 数组', Array.isArray(due24) ? 'count=' + due24.length : 'missing');
  rec(Array.isArray(due24) && due24.length > 0, '存在 24 小时内截止的演示作业',
    Array.isArray(due24) ? due24.map((x) => x.name + '@' + x.end_t).join(' | ') : 'none');
  if (Array.isArray(due24) && due24.length) {
    const item = due24[0];
    rec(!!(item.hid && item.clid && item.type && item.end_t),
      '提醒项包含 hid/clid/type/end_t', JSON.stringify(item));
  }

  // ---------- 前端资源包含注入逻辑 ----------
  r = await request({}, 'GET', '/js/seta-ui.js');
  rec(r.text.includes('seta-home-btn') && r.text.includes('seta-deadline-alert')
    && r.text.includes('/home'), 'seta-ui.js 注入主页按钮/提醒条', 'len=' + r.text.length);
  r = await request({}, 'GET', '/css/seta-theme.css');
  rec(r.text.includes('.seta-home-btn') && r.text.includes('.seta-deadline-alert'),
    '主题样式包含按钮/提醒条', 'len=' + r.text.length);

  // ---------- 输出 ----------
  const failed = results.filter((x) => !x.ok);
  for (const x of results) {
    if (!x.ok) console.log('[FAIL] ' + x.name + ' :: ' + x.detail);
  }
  console.log(`\ntotal=${results.length} passed=${results.length - failed.length} failed=${failed.length}`);
  process.exit(failed.length ? 1 : 0);
})().catch((e) => { console.error('SUITE ERROR', e); process.exit(2); });