// Crawl every page and verify that all local links / assets resolve (no 404 dead links).
// usage: node link-check.js [baseUrl] [outJson]
const http = require('http');
const fs = require('fs');
const BASE = process.argv[2] || 'http://127.0.0.1:8080';
const U = new URL(BASE);
const CDP = 9333;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const jars = { public: {}, student: {}, teacher: {}, admin: {} };
function cookieHeader(role) { return Object.keys(jars[role] || {}).map((k) => k + '=' + jars[role][k]).join('; '); }
function store(role, sc) {
  for (const line of sc || []) { const [p] = line.split(';'); const i = p.indexOf('='); if (i > 0) jars[role][p.slice(0, i)] = p.slice(i + 1); }
}

function post(path, body, headers = {}) {
  return new Promise((resolve, reject) => {
    const req = http.request({ host: U.hostname, port: U.port || 80, path, method: 'POST', headers: { ...headers, 'Content-Length': Buffer.byteLength(body) } }, (res) => {
      let d = ''; res.on('data', (c) => (d += c)); res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, body: d }));
    });
    req.on('error', reject); req.write(body); req.end();
  });
}

function get(role, path) {
  return new Promise((resolve, reject) => {
    const req = http.request({ host: U.hostname, port: U.port || 80, path, method: 'GET', headers: { Cookie: cookieHeader(role) } }, (res) => {
      store(role, res.headers['set-cookie']);
      res.resume();
      res.on('end', () => resolve({ status: res.statusCode, headers: res.headers }));
    });
    req.on('error', reject); req.end();
  });
}

function cdpJson(p, method = 'GET') {
  return new Promise((resolve, reject) => {
    const req = http.request({ host: '127.0.0.1', port: CDP, path: p, method }, (res) => {
      let d = ''; res.on('data', (c) => (d += c));
      res.on('end', () => { try { resolve(JSON.parse(d)); } catch (e) { reject(new Error(d.slice(0, 100))); } });
    });
    req.on('error', reject); req.end();
  });
}

const PAGES = {
  public: ['/', '/index.html', '/courseInfo?name=%E8%BD%AF%E4%BB%B6%E9%9C%80%E6%B1%82%E5%B7%A5%E7%A8%8B',
    '/teacherInfo?name=%E9%87%91%E6%B3%A2', '/common/login/login.html', '/common/register/register.html',
    '/common/passwordModify/find_pwd.html', '/admin/index'],
  student: ['/student/Course_list.html', '/student/Course_main.html?tid=1&coid=1&clid=1', '/student/Course_detail.html?coid=1',
    '/student/Course_TeacherInfo_detail.html?tid=1', '/student/Group_files.html?clid=1', '/student/Homework_result.html?hid=1',
    '/common/infoModify/student_info_modify.html', '/common/messageManagement/message_manage.html',
    '/BBS/index', '/BBS/myposts', '/BBS/myreply', '/BBS/detail?type=group&post_id=1'],
  teacher: ['/teacher/teacher-center.html', '/teacher/course.html?coid=1', '/teacher/class.html?coid=1&clid=1',
    '/teacher/homework.html?coid=1', '/teacher/check.html', '/teacher/check2.html', '/teacher/rubric.html?hid=1',
    '/common/infoModify/teacher_info_modify.html', '/timetable.html'],
  admin: ['/admin/admin_main', '/admin/admin_course', '/admin/admin_course_detail?id1=1',
    '/admin/admin_course_modify?id1=1', '/admin/admin_course_student_insert?id1=1&id2=1',
    '/admin/admin_teacher', '/admin/admin_teacher_detail?id1=1', '/admin/admin_teacher_student_insert?id1=1&id2=1',
    '/admin/admin_student', '/admin/admin_student_detail?id1=10001', '/admin/admin_student_query?option=name&keyword=%E6%9D%8E',
    '/admin/admin_info', '/admin/admin_info_modify', '/admin/admin_info_password',
    '/ManagePassbyMsg', '/BBS/manage']
};

const EXTRACT = `(() => {
  const out = new Set();
  const UNSAFE_WORDS = ['delete', 'logout', 'modify', 'insert', 'publish', 'save', 'upload', 'rename',
    'reset', 'sync', 'import', 'create', 'join', 'dropout', 'forward', 'reply', 'post',
    'leavemessage', 'register', 'login', 'remove', 'addfolder'];

  const add = (u) => {
    if (!u) return;
    if (/^(javascript:|mailto:|tel:|data:|#)/i.test(u) || u.indexOf('base64') !== -1) return;
    const low = u.toLowerCase();
    for (let i = 0; i < UNSAFE_WORDS.length; i++) {
      if (low.indexOf(UNSAFE_WORDS[i]) !== -1) return;
    }
    try {
      const x = new URL(u, location.href);
      if (x.origin !== location.origin) return;
      if (x.pathname.charAt(0) !== '/') return;
      out.add(x.pathname + x.search);
    } catch (e) {}
  };
  document.querySelectorAll('a[href]').forEach(e => add(e.getAttribute('href')));
  document.querySelectorAll('link[href]').forEach(e => add(e.getAttribute('href')));
  document.querySelectorAll('script[src]').forEach(e => add(e.getAttribute('src')));
  document.querySelectorAll('img[src]').forEach(e => add(e.getAttribute('src')));
  document.querySelectorAll('form[action]').forEach(e => add(e.getAttribute('action')));
  return Array.from(out);
})()`;

(async () => {
  // login（必须把登录拿到的 cookie 存进对应角色，否则页面里的 AJAX 会以未登录身份请求）
  const r1 = await post('/common/login/login', JSON.stringify({ username: '2414500055', password: '2414500055', group: 'student' }), { 'Content-Type': 'application/text' });
  store('student', r1.headers['set-cookie']);
  const r2 = await post('/common/login/login', JSON.stringify({ username: 'jiaoshi', password: '123456', group: 'teacher' }), { 'Content-Type': 'application/text' });
  store('teacher', r2.headers['set-cookie']);
  const r3 = await post('/admin/admin_login', 'username=admin&password=admin', { 'Content-Type': 'application/x-www-form-urlencoded' });
  store('admin', r3.headers['set-cookie']);
  console.log('login ok:', !!jars.student.JSESSIONID, !!jars.teacher.JSESSIONID, !!jars.admin.JSESSIONID);

  const t = await cdpJson('/json/new?about:blank', 'PUT');
  const ws = new WebSocket(t.webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  let id = 0; const pending = new Map();
  const send = (m, p = {}) => new Promise((res, rej) => { const mid = ++id; pending.set(mid, { res, rej }); ws.send(JSON.stringify({ id: mid, method: m, params: p })); });
  ws.onmessage = (ev) => {
    const m = JSON.parse(ev.data);
    if (m.id && pending.has(m.id)) { const p = pending.get(m.id); pending.delete(m.id); m.error ? p.rej(new Error(JSON.stringify(m.error))) : p.res(m.result); }
    else if (m.method === 'Page.javascriptDialogOpening') send('Page.handleJavaScriptDialog', { accept: true }).catch(() => {});
  };
  await send('Page.enable'); await send('Runtime.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false });

  const linksByRole = {};
  for (const role of Object.keys(PAGES)) {
    // 用真实登录接口拿 cookie，再灌进浏览器
    await send('Network.enable');
    await send('Network.clearBrowserCookies');
    const cookies = jars[role];
    for (const k of Object.keys(cookies)) await send('Network.setCookie', { name: k, value: cookies[k], domain: '127.0.0.1', path: '/' });
    if (role === 'student') { await send('Page.navigate', { url: BASE + '/BBS/login' }); await sleep(1000); }

    const set = new Set();
    for (const p of PAGES[role]) {
      await Promise.race([send('Page.navigate', { url: BASE + p }), sleep(8000)]);
      await sleep(900);
      try {
        const r = await send('Runtime.evaluate', { expression: EXTRACT, returnByValue: true });
        if (r.result && r.result.value) r.result.value.forEach((v) => set.add(v));
        else console.log('  eval empty:', p, JSON.stringify(r).slice(0, 160));
      } catch (e) { console.log('  eval error:', p, e.message.slice(0, 120)); }
    }
    linksByRole[role] = Array.from(set);
    console.log('crawl', role, 'pages:', PAGES[role].length, 'links:', set.size);
  }
  ws.close();

  const failures = [];
  let checked = 0;
  for (const role of Object.keys(linksByRole)) {
    for (const link of linksByRole[role]) {
      checked++;
      let st;
      try { st = (await get(role, link)).status; } catch (e) { st = -1; }
      // 405 = 路由存在但只接受 POST；400/401/403 = 路由存在但需要参数或权限；
// 只有 404/410 才算真正的死链
      if (st === 404 || st === 410 || st === -1) failures.push({ role, link, status: st });
    }
  }
  const unique = [...new Set(failures.map((f) => f.link))];
  console.log(`links checked: ${checked}, unique broken: ${unique.length}`);
  for (const f of failures) console.log(`[404] ${f.role} ${f.status} ${f.link}`);
  if (process.argv[3]) fs.writeFileSync(process.argv[3], JSON.stringify(failures, null, 1));
  process.exit(unique.length ? 1 : 0);
})().catch((e) => { console.error('LINK CHECK ERROR', e.message); process.exit(2); });