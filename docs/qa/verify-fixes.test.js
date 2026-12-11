// 针对本轮修复点的专项验证：作业提交（在线/离线）、作业修改、登录跳转与死链
// usage: node verify-fixes.js [baseUrl]
const http = require('http');
const BASE = process.argv[2] || 'http://127.0.0.1:8080';
const U = new URL(BASE);
const jars = { anon: {}, student: {}, teacher: {}, admin: {} };
const out = [];
function rec(ok, name, detail) { out.push({ ok, name, detail: String(detail == null ? '' : detail).replace(/\s+/g, ' ').slice(0, 130) }); }
function ck(role) { return Object.keys(jars[role]).map((k) => k + '=' + jars[role][k]).join('; '); }
function keep(role, sc) { for (const l of sc || []) { const [p] = l.split(';'); const i = p.indexOf('='); if (i > 0) jars[role][p.slice(0, i)] = p.slice(i + 1); } }
function request(role, method, path, opts = {}) {
  return new Promise((resolve, reject) => {
    let body = null;
    const headers = { Cookie: ck(role) };
    if (opts.form) {
      body = Object.keys(opts.form).map((k) => encodeURIComponent(k) + '=' + encodeURIComponent(opts.form[k])).join('&');
      headers['Content-Type'] = 'application/x-www-form-urlencoded';
    } else if (opts.json !== undefined) {
      body = JSON.stringify(opts.json); headers['Content-Type'] = 'application/text';
    } else if (opts.multipart) {
      const b = '----fix' + Date.now();
      const parts = [];
      for (const k of Object.keys(opts.multipart.fields)) parts.push(Buffer.from(`--${b}\r\nContent-Disposition: form-data; name="${k}"\r\n\r\n${opts.multipart.fields[k]}\r\n`));
      for (const f of opts.multipart.files) {
        parts.push(Buffer.from(`--${b}\r\nContent-Disposition: form-data; name="${f.field}"; filename="${f.name}"\r\nContent-Type: text/plain\r\n\r\n`));
        parts.push(Buffer.from(f.content)); parts.push(Buffer.from('\r\n'));
      }
      parts.push(Buffer.from(`--${b}--\r\n`));
      body = Buffer.concat(parts);
      headers['Content-Type'] = 'multipart/form-data; boundary=' + b;
    }
    if (body != null) headers['Content-Length'] = Buffer.byteLength(body);
    const req = http.request({ host: U.hostname, port: U.port || 80, path, method, headers }, (res) => {
      keep(role, res.headers['set-cookie']);
      const chunks = []; res.on('data', (c) => chunks.push(c));
      res.on('end', () => { const t = Buffer.concat(chunks).toString('utf8'); let j = null; try { j = JSON.parse(t); } catch (e) {} resolve({ status: res.statusCode, text: t, json: j }); });
    });
    req.on('error', reject); if (body != null) req.write(body); req.end();
  });
}
const FUT = { begin: '2026-01-01 00:00:00', end: '2030-01-01 00:00:00', ddl: '2030-01-02 00:00:00' };

(async () => {
  await request('student', 'POST', '/common/login/login', { json: { username: '2414500055', password: '2414500055', group: 'student' } });
  await request('teacher', 'POST', '/common/login/login', { json: { username: 'jiaoshi', password: '123456', group: 'teacher' } });

  // ---------- 1. 在线作业：发布 → 提交 ----------
  const nameOn = 'FIX在线作业' + Date.now().toString().slice(-4);
  const pubOn = await request('teacher', 'POST', '/teacher/homework/publish', {
    json: { clid: 1, type: 'O', name: nameOn, begin_t: FUT.begin, end_t: FUT.end, hard_ddl: FUT.ddl, score_face: 100, score_weight: 0.1, homework: [] }
  });
  rec(pubOn.json && pubOn.json.code === 0, '① 在线作业发布成功', pubOn.text.slice(0, 60));
  const listOn = await request('teacher', 'POST', '/teacher/homework/list', { json: { clid: 1 } });
  let hidOn = null;
  try { const h = listOn.json.body.info.find((x) => x.name === nameOn); hidOn = h && h.hid; } catch (e) {}
  rec(!!hidOn, '① 作业已入库', hidOn ? 'hid=' + hidOn : 'not found');

  if (hidOn) {
    const sub = await request('student', 'POST', '/student/Course_Homework_uploadOnline', { form: { hid: hidOn } });
    const ok = sub.status === 200 && !/Internal Server Error/.test(sub.text) && sub.text !== 'fail_overtime';
    rec(ok, '① 在线作业提交（未过期，原 500 点）', 'HTTP ' + sub.status + ' -> ' + sub.text.slice(0, 40));

    // ---------- 2. 作业修改（原 code 523 点） ----------
    const before = await request('teacher', 'POST', '/teacher/homework/list', { json: { clid: 1 } });
    let beforeRow = null;
    try { beforeRow = before.json.body.info.find((x) => x.hid === hidOn); } catch (e) {}
    const mod = await request('teacher', 'POST', '/teacher/homework/modify', {
      json: { hid: hidOn, clid: 1, type: 'O', name: nameOn + '改', begin_t: FUT.begin, end_t: FUT.end, hard_ddl: FUT.ddl, score_face: 90, score_weight: 0.15, homework: [] }
    });
    rec(mod.json && mod.json.code === 0, '② 修改作业（原 code=523）', 'code=' + (mod.json && mod.json.code) + ' ' + (mod.json && mod.json.msg));
    const after = await request('teacher', 'POST', '/teacher/homework/list', { json: { clid: 1 } });
    let afterRow = null;
    try { afterRow = after.json.body.info.find((x) => x.hid === hidOn); } catch (e) {}
    const nameChanged = !!afterRow && afterRow.name === nameOn + '改';
    const kept = !!afterRow && afterRow.punish_weight !== null && afterRow.finish_number !== null;
    rec(nameChanged, '② 修改已生效', afterRow ? 'name=' + afterRow.name : 'row missing');
    rec(kept, '② NOT NULL 列未被清空', afterRow ? 'punish_weight=' + afterRow.punish_weight + ' finish_number=' + afterRow.finish_number : '');

    // ---------- 3. 离线（文件）作业：发布 → 上传 ----------
    const nameOff = 'FIX离线作业' + Date.now().toString().slice(-4);
    const pubOff = await request('teacher', 'POST', '/teacher/homework/publish', {
      json: { clid: 1, type: 'F', name: nameOff, begin_t: FUT.begin, end_t: FUT.end, hard_ddl: FUT.ddl, score_face: 100, score_weight: 0.1, homework: [{ type: '4', name: '作业文件', describe: '请上传作业文件', score: 100 }] }
    });
    rec(pubOff.json && pubOff.json.code === 0, '③ 离线作业发布成功', pubOff.text.slice(0, 60));
    const listOff = await request('teacher', 'POST', '/teacher/homework/list', { json: { clid: 1 } });
    let hidOff = null;
    try { const h = listOff.json.body.info.find((x) => x.name === nameOff); hidOff = h && h.hid; } catch (e) {}
    if (hidOff) {
      const up = await request('student', 'POST', '/student/Course_Homework_uploadOffline', {
        multipart: { fields: { hid: String(hidOff), type_int: '0' }, files: [{ field: 'file', name: 'answer.txt', content: 'SETA offline answer' }] }
      });
      const ok = up.status === 200 && !/Internal Server Error/.test(up.text) && up.text !== 'fail_overtime';
      rec(ok, '③ 离线作业上传（原 500 点）', 'HTTP ' + up.status + ' -> ' + up.text.slice(0, 40));
    } else rec(false, '③ 离线作业入库', 'not found');

    // 清理
    if (hidOff) await request('teacher', 'POST', '/teacher/homework/delete', { json: { hid: hidOff } });
    await request('teacher', 'POST', '/teacher/homework/delete', { json: { hid: hidOn } });
  }

  // ---------- 4. 登录跳转 & 死链兜底 ----------
  const p1 = await request('anon', 'GET', '/common/login.html');
  rec(p1.status === 200 && p1.text.includes('/common/login/login.html'), '④ /common/login.html 兜底页', 'HTTP ' + p1.status);
  const p2 = await request('anon', 'GET', '/BBS/login.html');
  rec(p2.status === 200 && p2.text.includes('/BBS/login'), '④ /BBS/login.html 兜底页', 'HTTP ' + p2.status);

  const reg = await request('anon', 'GET', '/common/register/register.html');
  rec(reg.text.includes('../login/login.html'), '④ 注册页「直接登录」指向正确', '');
  const fp = await request('anon', 'GET', '/common/passwordModify/find_pwd.html');
  rec(fp.text.includes('../login/login.html'), '④ 找回密码页返回登录指向正确', '');
  const lg = await request('anon', 'GET', '/common/login/login.html');
  rec(/id="group_2"[^>]*checked/.test(lg.text), '④ 登录页默认选中「学生」', '');
  const cd = await request('anon', 'GET', '/student/Course_detail.html?coid=1');
  rec(cd.text.includes('href="/common/login/login.html"'), '④ 学生课程详情登录链接改为绝对路径', '');

  const failed = out.filter((r) => !r.ok);
  for (const r of failed) console.log('[FAIL] ' + r.name + ' :: ' + r.detail);
  console.log(`\ntotal=${out.length} passed=${out.length - failed.length} failed=${failed.length}`);
  process.exit(failed.length ? 1 : 0);
})().catch((e) => { console.error('VERIFY ERROR', e); process.exit(2); });