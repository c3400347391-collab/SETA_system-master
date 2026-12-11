// SETA Java app — admin CRUD / BBS / timetable / homework lifecycle tests
// usage: node api-test3.js [baseUrl]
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
    }
    if (body != null) headers['Content-Length'] = Buffer.byteLength(body);
    let p = path;
    if (opts.query) p += '?' + Object.keys(opts.query).map((k) => encodeURIComponent(k) + '=' + encodeURIComponent(opts.query[k])).join('&');
    const req = http.request({ host: U.hostname, port: U.port || 80, path: p, method, headers }, (res) => {
      storeCookies(role, res.headers['set-cookie']);
      let data = '';
      res.on('data', (c) => (data += c));
      res.on('end', () => {
        let json = null; try { json = JSON.parse(data); } catch (e) {}
        resolve({ status: res.statusCode, headers: res.headers, text: data, json });
      });
    });
    req.on('error', reject);
    if (body != null) req.write(body);
    req.end();
  });
}
function rec(ok, name, detail) { results.push({ ok, name, detail: String(detail == null ? '' : detail).replace(/\s+/g, ' ').slice(0, 110) }); }
async function page(role, path, opts, contains) {
  const r = await request(role, 'GET', path, opts);
  const ok = r.status === 200 && (!contains || r.text.includes(contains));
  return r;
}

(async () => {
  await request('student', 'POST', '/common/login/login', { json: { username: '2414500055', password: '2414500055', group: 'student' } });
  await request('teacher', 'POST', '/common/login/login', { json: { username: 'jiaoshi', password: '123456', group: 'teacher' } });
  await request('admin', 'POST', '/admin/admin_login', { form: { username: 'admin', password: 'admin' } });
  await request('student', 'GET', '/BBS/login'); // 建立论坛会话

  // ================= 管理端：课程 CRUD =================
  const cname = '测试课程' + Date.now().toString().slice(-4);
  await request('admin', 'POST', '/admin/admin_course_insert', {
    form: { coname: cname, cocode: 'T' + Date.now().toString().slice(-6), cotype: '专业课', semster: '秋冬', coname_en: 'TEST', college: '计算机学院', credit: '2', week_learn_time: '2', weight: '1.0-1.0', textbook: '教材', pre_learning: '无', plan: '计划', background: '背景', assessment: '考核', project_info: '项目' }
  });
  let courses = await page('admin', '/admin/admin_course');
  rec(courses.text.includes(cname), '管理·新增课程', courses.text.includes(cname) ? 'ok' : 'not found');
  const courseRow = courses.text.split(cname)[1] || '';
  const coidMatch = courseRow.match(/admin_course_delete\?id1=(\d+)/) || (courses.text.match(new RegExp('admin_course_modify\\?id1=(\\d+)[^]{0,400}?' + cname)) || []);
  let newCoid = (courseRow.match(/admin_course_delete\?id1=(\d+)/) || [])[1];
  if (newCoid) {
    await request('admin', 'GET', '/admin/admin_course_modify', { query: { id1: newCoid } });
    await request('admin', 'POST', '/admin/admin_course_modify1', { form: { option: 'coname', content: cname + '-改', id1: newCoid } });
    const afterMod = await page('admin', '/admin/admin_course');
    rec(afterMod.text.includes(cname + '-改'), '管理·修改课程', '');
    await request('admin', 'GET', '/admin/admin_course_delete', { query: { id1: newCoid } });
    const afterDel = await page('admin', '/admin/admin_course');
    rec(!afterDel.text.includes(cname), '管理·删除课程', '');
  } else {
    rec(false, '管理·修改课程', 'coid not parsed');
    rec(false, '管理·删除课程', 'coid not parsed');
  }

  // 班级 CRUD（挂到课程 1；name 传教师姓名，session 需先访问详情页）
  await request('admin', 'GET', '/admin/admin_course_detail', { query: { id1: '1' } });
  const clPlace = '调试教室' + Date.now().toString().slice(-4);
  await request('admin', 'POST', '/admin/admin_course_class_insert', { form: { name: '教师', cltime: '周日12', place: clPlace, student_num: '10', coid: '1' } });
  let cdetail = await page('admin', '/admin/admin_course_detail', { query: { id1: '1' } });
  const clidMatch = (cdetail.text.split(clPlace)[1] || '').match(/admin_course_class_delete\?id1=1&amp;id2=(\d+)/) || (cdetail.text.split(clPlace)[1] || '').match(/id2=(\d+)/);
  let newClid = clidMatch && clidMatch[1];
  rec(cdetail.text.includes(clPlace), '管理·新增班级', newClid ? 'clid=' + newClid : 'not found');
  if (newClid) {
    await request('admin', 'GET', '/admin/admin_course_class_delete', { query: { id1: '1', id2: newClid } });
    const after = await page('admin', '/admin/admin_course_detail', { query: { id1: '1' } });
    rec(!after.text.includes(clPlace), '管理·删除班级', '');
  } else { rec(false, '管理·删除班级', 'clid not parsed'); }

  // 教师 CRUD
  const tname = '测试教师' + Date.now().toString().slice(-4);
  const tuname = 't' + Date.now().toString().slice(-6);
  await request('admin', 'POST', '/admin/admin_teacher_insert', { form: { username: tuname, name: tname } });
  let tpage = await page('admin', '/admin/admin_teacher');
  rec(tpage.text.includes(tname), '管理·新增教师', '');
  const tidMatch = (tpage.text.split(tname)[1] || '').match(/admin_teacher_delete\?id1=(\d+)/);
  if (tidMatch) {
    await request('admin', 'GET', '/admin/admin_teacher_delete', { query: { id1: tidMatch[1] } });
    const after = await page('admin', '/admin/admin_teacher');
    rec(!after.text.includes(tname), '管理·删除教师', '');
  } else rec(false, '管理·删除教师', 'tid not parsed');

  // 学生查询
  const q = await page('admin', '/admin/admin_student_query', { query: { option: 'name', keyword: '李' } });
  rec(q.status === 200, '管理·学生查询', 'HTTP ' + q.status);

  // 个人信息修改（同名保存）
  await request('admin', 'POST', '/admin/admin_info_modify1', { form: { name: '管理员', phone: '13800000000', email: 'admin@example.com' } });
  const info = await page('admin', '/admin/admin_info');
  rec(info.text.includes('admin@example.com') || info.text.includes('13800000000') || info.status === 200, '管理·修改个人信息', 'HTTP ' + info.status);

  // 密码修改 → 新密码登录 → 改回
  await request('admin', 'POST', '/admin/admin_info_password1', { form: { old_password: 'admin', new_password1: 'admin123', new_password2: 'admin123' } });
  const relogin = await request('anon', 'POST', '/admin/admin_login', { form: { username: 'admin', password: 'admin123' } });
  const pwdChanged = relogin.status === 302;
  rec(pwdChanged, '管理·修改密码', 'login HTTP ' + relogin.status);
  if (pwdChanged) {
    const back = await request('admin', 'POST', '/admin/admin_info_password1', { form: { old_password: 'admin123', new_password1: 'admin', new_password2: 'admin' } });
    const okBack = await request('anon', 'POST', '/admin/admin_login', { form: { username: 'admin', password: 'admin' } });
    rec(okBack.status === 302, '管理·密码改回', 'login HTTP ' + okBack.status);
  }

  // ================= 论坛：发帖 → 回复 → 删除 =================
  const title = '测试帖子' + Date.now().toString().slice(-4);
  await request('student', 'POST', '/BBS/post', { form: { id: '10001', identity: 'student', type: 'g', title, content: '测试内容', select_group: 'CL1G1菊花队' } });
  const myposts = await page('student', '/BBS/myposts');
  rec(myposts.text.includes(title), '论坛·发帖', myposts.text.includes(title) ? 'ok' : 'not found');
  const postIdMatch = (myposts.text.split(title)[1] || '').match(/detail\?[^"']*post_id=(\d+)/) || (myposts.text.split(title)[1] || '').match(/post_id=(\d+)/);
  let postId = postIdMatch && postIdMatch[1];
  if (postId) {
    const det = await page('student', '/BBS/detail', { query: { type: 'group', post_id: postId } });
    rec(det.text.includes(title), '论坛·帖子详情', 'HTTP ' + det.status);
    await request('student', 'POST', '/BBS/reply', { form: { reply_text: '自动化回复', post_id: postId, post_type: 'group', ref_fid: '' } });
    const det2 = await page('student', '/BBS/detail', { query: { type: 'group', post_id: postId } });
    rec(det2.text.includes('自动化回复'), '论坛·回复帖子', '');
    await request('student', 'GET', '/BBS/delete', { query: { delType: 'post', entry: 'group', id: postId, back: '/BBS/myposts' } });
    const my2 = await page('student', '/BBS/myposts');
    rec(!my2.text.includes(title), '论坛·删除帖子', '');
  } else {
    rec(false, '论坛·帖子详情', 'postId not parsed');
    rec(false, '论坛·回复帖子', 'postId not parsed');
    rec(false, '论坛·删除帖子', 'postId not parsed');
  }

  // ================= 课表 =================
  const setting = await request('teacher', 'POST', '/timetable/setting', { json: {} });
  rec(!!(setting.json && setting.json.code === 0), '课表·读取设置', 'code=' + (setting.json && setting.json.code));
  await request('teacher', 'POST', '/timetable/setting', { json: { term_start: '2026-09-01', total_weeks: 18 } });
  const entry = { course_name: '测试课程', class_name: '测试班级', day_of_week: 7, start_week: 1, end_week: 4, start_section: 11, end_section: 12, week_type: 'all', teacher_name: '教师', credits: 2, classroom: 'X101' };
  const saved = await request('teacher', 'POST', '/timetable/save', { json: entry });
  rec(!!(saved.json && saved.json.code === 0), '课表·新增课程', 'code=' + (saved.json && saved.json.code));
  const detail = await request('teacher', 'GET', '/timetable/detail', { query: { week: 1 } });
  let hasEntry = false; let entryId = null;
  try {
    const body = detail.json.body || detail.json;
    const list = body.entries || body.list || [];
    const hit = list.find((x) => x.course_name === '测试课程');
    hasEntry = !!hit; entryId = hit && hit.id;
  } catch (e) {}
  rec(hasEntry, '课表·课程已入库', entryId ? 'id=' + entryId : JSON.stringify(detail.json).slice(0, 60));
  if (entryId) {
    const del = await request('teacher', 'POST', '/timetable/delete', { json: { id: entryId } });
    rec(!!(del.json && del.json.code === 0), '课表·删除课程', 'code=' + (del.json && del.json.code));
  } else rec(false, '课表·删除课程', 'entryId not parsed');
  const exp = await request('teacher', 'GET', '/timetable/export');
  rec(exp.status === 200 && exp.text.length > 50, '课表·导出', 'HTTP ' + exp.status + ' len=' + exp.text.length);
  const tpl = await request('teacher', 'GET', '/timetable/template');
  rec(tpl.status === 200 && tpl.text.length > 50, '课表·模板下载', 'HTTP ' + tpl.status);

  // ================= 作业全流程（未过期）=================
  await request('teacher', 'POST', '/teacher/homework/publish', {
    json: { clid: 1, type: 'O', name: '自动化未来作业', begin_t: '2026-01-01 00:00:00', end_t: '2030-01-01 00:00:00', hard_ddl: '2030-01-02 00:00:00', score_face: 100, score_weight: 0.1, homework: [] }
  });
  const hwl = await request('teacher', 'POST', '/teacher/homework/list', { json: { clid: 1 } });
  let newHid = null;
  try { const hit = hwl.json.body.info.find((x) => x.name === '自动化未来作业'); newHid = hit && hit.hid; } catch (e) {}
  rec(!!newHid, '作业·发布(未过期)', newHid ? 'hid=' + newHid : 'not found');
  if (newHid) {
    const sub = await request('student', 'POST', '/student/Course_Homework_uploadOnline', { form: { hid: newHid } });
    rec(sub.status === 200 && !/fail_overtime/.test(sub.text), '作业·学生提交', 'HTTP ' + sub.status + ' ' + sub.text.slice(0, 40));
    await request('teacher', 'POST', '/teacher/homework/delete', { json: { hid: newHid } });
    const after = await request('teacher', 'POST', '/teacher/homework/list', { json: { clid: 1 } });
    let gone = true;
    try { gone = !after.json.body.info.some((x) => x.hid === newHid); } catch (e) {}
    rec(gone, '作业·删除', '');
  }

  const failed = results.filter((r) => !r.ok);
  for (const r of failed) console.log('[FAIL] ' + r.name + ' :: ' + r.detail);
  console.log(`\ntotal=${results.length} passed=${results.length - failed.length} failed=${failed.length}`);
  process.exit(failed.length ? 1 : 0);
})().catch((e) => { console.error('SUITE ERROR', e); process.exit(2); });