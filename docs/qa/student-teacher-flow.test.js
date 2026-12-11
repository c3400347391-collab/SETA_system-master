// SETA Java app — deep functional tests (student / teacher / homework / materials / messages / rubric)
// usage: node api-test2.js [baseUrl]
const http = require('http');
const BASE = process.argv[2] || 'http://127.0.0.1:8080';
const U = new URL(BASE);
const jars = { anon: {}, student: {}, teacher: {}, admin: {} };
const results = [];

function cookieHeader(role) { return Object.keys(jars[role] || {}).map((k) => k + '=' + jars[role][k]).join('; '); }
function storeCookies(role, setCookies) {
  for (const line of setCookies || []) {
    const [pair] = line.split(';'); const i = pair.indexOf('=');
    if (i > 0) jars[role][pair.slice(0, i)] = pair.slice(i + 1);
  }
}
function request(role, method, path, opts = {}) {
  return new Promise((resolve, reject) => {
    let body = null;
    const headers = { Cookie: cookieHeader(role), ...(opts.headers || {}) };
    if (opts.form) {
      body = Object.keys(opts.form).map((k) => encodeURIComponent(k) + '=' + encodeURIComponent(opts.form[k])).join('&');
      headers['Content-Type'] = 'application/x-www-form-urlencoded';
    } else if (opts.json !== undefined) {
      body = JSON.stringify(opts.json); headers['Content-Type'] = 'application/text';
    } else if (opts.multipart) {
      const boundary = '----SetaTest' + Date.now();
      const parts = [];
      for (const k of Object.keys(opts.multipart.fields || {})) {
        parts.push(Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="${k}"\r\n\r\n${opts.multipart.fields[k]}\r\n`));
      }
      for (const f of opts.multipart.files || []) {
        parts.push(Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="${f.field}"; filename="${f.name}"\r\nContent-Type: ${f.type || 'application/octet-stream'}\r\n\r\n`));
        parts.push(Buffer.from(f.content, 'utf8'));
        parts.push(Buffer.from('\r\n'));
      }
      parts.push(Buffer.from(`--${boundary}--\r\n`));
      body = Buffer.concat(parts);
      headers['Content-Type'] = 'multipart/form-data; boundary=' + boundary;
    }
    if (body != null) headers['Content-Length'] = Buffer.byteLength(body);
    let p = path;
    if (opts.query) p += '?' + Object.keys(opts.query).map((k) => encodeURIComponent(k) + '=' + encodeURIComponent(opts.query[k])).join('&');
    const req = http.request({ host: U.hostname, port: U.port || 80, path: p, method, headers }, (res) => {
      storeCookies(role, res.headers['set-cookie']);
      const chunks = [];
      res.on('data', (c) => chunks.push(c));
      res.on('end', () => {
        const raw = Buffer.concat(chunks);
        let text = raw.toString('utf8'); let json = null;
        try { json = JSON.parse(text); } catch (e) {}
        resolve({ status: res.statusCode, headers: res.headers, text, json, raw });
      });
    });
    req.on('error', reject);
    if (body != null) req.write(body);
    req.end();
  });
}
function rec(ok, name, detail) { results.push({ ok, name, detail: String(detail == null ? '' : detail).replace(/\s+/g, ' ').slice(0, 110) }); }
async function call(name, role, method, path, opts, check) {
  try {
    const r = await request(role, method, path, opts);
    if (r.status !== 200) return rec(false, name, 'HTTP ' + r.status), r;
    if (check) { const ok = check(r); rec(ok.ok, name, ok.detail || ('code=' + (r.json && r.json.code))); }
    else rec(!!r.json && r.json.code === 0, name, r.json ? 'code=' + r.json.code + ' ' + (r.json.msg || '') : 'not-json ' + r.text.slice(0, 60));
    return r;
  } catch (e) { rec(false, name, 'ERR ' + e.message); return null; }
}
const code0 = (r) => ({ ok: !!r.json && r.json.code === 0, detail: r.json ? 'code=' + r.json.code + ' ' + (r.json.msg || '') : 'not-json' });

(async () => {
  // login
  await request('student', 'POST', '/common/login/login', { json: { username: '2414500055', password: '2414500055', group: 'student' } });
  await request('teacher', 'POST', '/common/login/login', { json: { username: 'jiaoshi', password: '123456', group: 'teacher' } });
  await request('admin', 'POST', '/admin/admin_login', { form: { username: 'admin', password: 'admin' } });

  // ---------- 个人信息 ----------
  const stuInfo = await request('student', 'POST', '/common/infoModify/get_student_info', { json: {} });
  rec(!!(stuInfo.json && (stuInfo.json.code === 200 || stuInfo.json.code === 0)), '读取学生资料', JSON.stringify(stuInfo.json).slice(0, 80));
  if (stuInfo.json && stuInfo.json.username) {
    const d = stuInfo.json;
    await call('保存学生资料(原值)', 'student', 'POST', '/common/infoModify/student_info_modify', {
      json: { username: d.username, name: d.name, gender: d.gender || 'M', college: d.college || '计算机学院', major: d.major || '软件工程', phone: d.phone || '13800000000', email: d.mail || d.email || 'stu@example.com' }
    }, (r) => ({ ok: !!r.json && (r.json.code === 0 || r.json.code === 200), detail: 'code=' + (r.json && r.json.code) }));
  }
  const teaInfo = await request('teacher', 'POST', '/common/infoModify/get_teacher_info', { json: {} });
  rec(!!(teaInfo.json && (teaInfo.json.code === 200 || teaInfo.json.code === 0)), '读取教师资料', JSON.stringify(teaInfo.json).slice(0, 80));

  // ---------- 私信 ----------
  const inbox = await request('teacher', 'POST', '/common/messageManagement/find_message', { json: { type: 'receive' } });
  const inboxArr = Array.isArray(inbox.json) ? inbox.json : (inbox.json && inbox.json.body) || [];
  rec(inboxArr.length > 0, '私信收件箱', 'count=' + inboxArr.length);
  if (inboxArr.length) {
    const mid = inboxArr[0].mid;
    await call('私信详情', 'teacher', 'POST', '/common/messageManagement/display_message', { json: { mid, type: 'receive' } }, (r) => ({ ok: !!r.json && !!r.json.content, detail: 'title=' + (r.json && r.json.title) }));
    // 转发一条新私信给学生
    await call('发送私信(转发)', 'teacher', 'POST', '/common/messageManagement/forward_message', {
      json: { touser: '2414500055', toid: 10001, totype: 'student', title: '自动化测试私信', content: '你好', fid: -1 }
    }, (r) => ({ ok: !!(r.json && (r.json.code === 0 || r.json.code === 200)), detail: 'code=' + (r.json && r.json.code) }));
    const stuInbox = await request('student', 'POST', '/common/messageManagement/find_message', { json: { type: 'receive' } });
    const arr2 = Array.isArray(stuInbox.json) ? stuInbox.json : (stuInbox.json && stuInbox.json.body) || [];
    const hit = arr2.find((m) => m.title === '自动化测试私信');
    rec(!!hit, '学生收到私信', hit ? 'mid=' + hit.mid : 'not found');
    if (hit) await call('删除私信', 'student', 'POST', '/common/messageManagement/delete_message', { json: { mid: hit.mid } }, (r) => ({ ok: !!(r.json && (r.json.code === 0 || r.json.code === 200)), detail: 'code=' + (r.json && r.json.code) }));
  }

  // ---------- 小组 ----------
  const gname = '自动化测试小组' + Date.now().toString().slice(-4);
  await call('创建小组', 'student', 'POST', '/student/Group_create', { form: { clid: 1, gname } }, (r) => ({ ok: r.status === 200 && !/失败|error/i.test(r.text), detail: 'len=' + r.text.length }));
  const myGroup = await request('student', 'GET', '/student/Group_showMyGroup', { query: { clid: 1 } });
  rec(myGroup.text.includes(gname) || myGroup.text.length > 0, '查看我的小组', 'len=' + myGroup.text.length);
  await call('退出小组', 'student', 'POST', '/student/Group_dropout', { form: { gid: 2, clid: 1 } }, (r) => ({ ok: r.status === 200, detail: 'len=' + r.text.length }));

  // ---------- 学生作业提交 ----------
  const hwDetail = await request('student', 'GET', '/student/Course_Homework_detail', { query: { hid: 1 } });
  rec(hwDetail.status === 200 && hwDetail.text.length > 20, '作业详情(学生)', 'len=' + hwDetail.text.length);
  const answers = [];
  let qids = [];
  try {
    const tail = hwDetail.text.split('&&&')[1];
    const qs = JSON.parse(tail);
    for (const q of qs) { qids.push({ qid: q.qid, score: q.score || 5 }); }
  } catch (e) {}
  const submitForm = { hid: 1 };
  qids.forEach((q, i) => { submitForm['answer[' + i + '][qid]'] = q.qid; submitForm['answer[' + i + '][answer]'] = 'A'; });
  const submit = await request('student', 'POST', '/student/Course_Homework_uploadOnline', { form: submitForm });
  rec(submit.status === 200 && !/Internal Server Error/.test(submit.text), '在线提交作业', 'HTTP ' + submit.status + ' q=' + qids.length + ' ' + submit.text.slice(0, 40));

  // ---------- 教师批改 ----------
  const view = await call('查看学生答案', 'teacher', 'POST', '/teacher/homework/result/viewAnswer', { json: { rid: 1 } }, (r) => ({ ok: !!r.json && r.json.code === 0, detail: 'code=' + (r.json && r.json.code) }));
  let scores = [];
  try { scores = (view.json.body.homework || []).map((q) => ({ qid: q.qid, score: Math.max(1, Math.floor((q.score || 5) / 2)) })); } catch (e) {}
  await call('批改打分', 'teacher', 'POST', '/teacher/homework/result/checkAnswer', { json: { rid: 1, comment: '自动化测试评语', scores } }, code0);
  const resultList = await request('teacher', 'POST', '/teacher/homework/result/list', { json: { hid: 1 } });
  rec(!!(resultList.json && resultList.json.code === 0), '批改结果列表', 'code=' + (resultList.json && resultList.json.code));

  // ---------- 资料管理 ----------
  const teacherCourse = await request('teacher', 'POST', '/teacher/course', { json: { coid: 1 } });
  const rootMid = teacherCourse.json && teacherCourse.json.body && teacherCourse.json.body.root_mid;
  const addRoot = await call('新建资料目录', 'teacher', 'POST', '/course/material/addFolder', { json: { coid: 1, mid: rootMid, folder_name: 'auto-dir' } }, code0);
  const ml = await request('teacher', 'POST', '/course/material/list', { json: { father: rootMid, coid: 1 } });
  let dirMid = null;
  try { const hit = ml.json.body.info.find((x) => x.name === 'auto-dir'); dirMid = hit && hit.mid; } catch (e) {}
  rec(!!dirMid, '目录已创建', dirMid ? 'mid=' + dirMid : 'not found');
  if (dirMid) {
    const up = await request('teacher', 'POST', '/course/material/upload', {
      multipart: { fields: { coid: '1', mid: String(dirMid) }, files: [{ field: 'file[]', name: 'auto.txt', type: 'text/plain', content: 'hello seta' }] }
    });
    rec(up.status === 200 && (up.text.includes('"code":0') || up.json && up.json.code === 0), '上传教学资料', 'HTTP ' + up.status + ' ' + up.text.slice(0, 60));
    const ml2 = await request('teacher', 'POST', '/course/material/list', { json: { father: dirMid, coid: 1 } });
    let fileMid = null, fileName = null;
    try { const hit = ml2.json.body.info.find((x) => x.name.startsWith('auto')); fileMid = hit && hit.mid; fileName = hit && hit.name; } catch (e) {}
    rec(!!fileMid, '资料已入库', fileMid ? 'mid=' + fileMid + ' name=' + fileName : 'not found');
    if (fileMid) {
      await call('下载教学资料', 'teacher', 'GET', '/course/material/download', { query: { mid: fileMid } }, (r) => ({ ok: r.status === 200 && r.raw.length > 0, detail: 'bytes=' + r.raw.length }));
      await call('重命名资料', 'teacher', 'POST', '/course/material/rename', { json: { mid: fileMid, new_name: 'auto-renamed.txt' } }, code0);
      await call('删除资料', 'teacher', 'POST', '/course/material/delete', { json: { mid: fileMid } }, code0);
    }
    await call('删除目录', 'teacher', 'POST', '/course/material/delete', { json: { mid: dirMid } }, code0);
  }

  // ---------- 量规 ----------
  await call('量规详情', 'teacher', 'GET', '/rubric/teacher/detail', { query: { hid: 1 } }, code0);
  await call('量规学生列表', 'teacher', 'GET', '/rubric/teacher/students', { query: { hid: 1 } }, code0);
  await call('量规成绩列表', 'teacher', 'GET', '/rubric/teacher/scores', { query: { rid: 1 } }, code0);
  await call('量规分析', 'teacher', 'GET', '/rubric/teacher/analysis', { query: { hid: 1 } }, code0);
  await call('学生查看量规', 'student', 'GET', '/rubric/student/detail', { query: { hid: 1 } }, (r) => ({ ok: !!r.json, detail: 'code=' + (r.json && r.json.code) }));

  // ---------- 提醒 ----------
  await call('学生作业提醒', 'student', 'GET', '/student/reminder/list', {}, (r) => ({ ok: r.status === 200, detail: 'len=' + r.text.length }));
  await call('未提交学生名单', 'teacher', 'GET', '/teacher/homework/result/unsubmitted', { query: { hid: 1 } }, (r) => ({ ok: !!r.json && (r.json.code === 0 || Array.isArray(r.json)), detail: 'code=' + (r.json && r.json.code) }));

  // ---------- 课表 ----------
  await call('课表设置读取', 'teacher', 'POST', '/timetable/setting', { json: {} }, code0);
  await call('课表学校列表', 'teacher', 'GET', '/timetable/schools', {}, code0);
  await call('课表同步令牌', 'teacher', 'GET', '/timetable/sync-token', {}, (r) => ({ ok: !!r.json && r.json.code === 0, detail: 'code=' + (r.json && r.json.code) }));
  await call('课表详情', 'teacher', 'GET', '/timetable/detail', { query: { week: 1 } }, code0);
  await call('课表导出', 'teacher', 'GET', '/timetable/export', {}, (r) => ({ ok: r.status === 200 && r.raw.length > 100, detail: 'bytes=' + r.raw.length }));
  await call('课表模板下载', 'teacher', 'GET', '/timetable/template', {}, (r) => ({ ok: r.status === 200 && r.raw.length > 100, detail: 'bytes=' + r.raw.length }));

  const failed = results.filter((r) => !r.ok);
  for (const r of failed) console.log('[FAIL] ' + r.name + ' :: ' + r.detail);
  console.log(`\ntotal=${results.length} passed=${results.length - failed.length} failed=${failed.length}`);
  process.exit(failed.length ? 1 : 0);
})().catch((e) => { console.error('SUITE ERROR', e); process.exit(2); });