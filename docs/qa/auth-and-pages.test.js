// SETA Java app — end-to-end API test suite
// usage: node api-test.js [baseUrl]
const http = require('http');
const BASE = process.argv[2] || 'http://127.0.0.1:8080';
const U = new URL(BASE);

const jars = { anon: {}, student: {}, teacher: {}, admin: {} };

function cookieHeader(role) {
  const jar = jars[role] || {};
  return Object.keys(jar).map((k) => k + '=' + jar[k]).join('; ');
}
function storeCookies(role, setCookies) {
  for (const line of setCookies || []) {
    const [pair] = line.split(';');
    const i = pair.indexOf('=');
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
      body = JSON.stringify(opts.json);
      headers['Content-Type'] = 'application/text';
    } else if (opts.raw !== undefined) {
      body = opts.raw;
      headers['Content-Type'] = opts.contentType || 'application/text';
    }
    if (body != null) headers['Content-Length'] = Buffer.byteLength(body);

    let p = path;
    if (opts.query) {
      const q = Object.keys(opts.query).map((k) => encodeURIComponent(k) + '=' + encodeURIComponent(opts.query[k])).join('&');
      p += (p.includes('?') ? '&' : '?') + q;
    }

    const req = http.request({ host: U.hostname, port: U.port || 80, path: p, method, headers }, (res) => {
      storeCookies(role, res.headers['set-cookie']);
      let data = '';
      res.on('data', (c) => (data += c));
      res.on('end', () => {
        let json = null;
        try { json = JSON.parse(data); } catch (e) { /* html */ }
        resolve({ status: res.statusCode, headers: res.headers, text: data, json });
      });
    });
    req.on('error', reject);
    if (body != null) req.write(body);
    req.end();
  });
}

const results = [];
function record(ok, name, detail) {
  results.push({ ok, name, detail: String(detail == null ? '' : detail).replace(/\s+/g, ' ').slice(0, 120) });
}

async function expectJson(name, role, method, path, opts, check) {
  try {
    const r = await request(role, method, path, opts);
    if (r.status !== 200) return record(false, name, 'HTTP ' + r.status + ' ' + r.text.slice(0, 80));
    if (!r.json) return record(false, name, 'not-json: ' + r.text.slice(0, 90));
    const ok = check ? check(r.json) : r.json.code === 0;
    record(ok, name, 'code=' + r.json.code + ' msg=' + (r.json.msg || r.json.message || ''));
    return r.json;
  } catch (e) { record(false, name, 'ERR ' + e.message); }
}

async function expectHtml(name, role, method, path, opts, mustContain) {
  try {
    const r = await request(role, method, path, opts);
    const ok = r.status === 200 && (!mustContain || r.text.includes(mustContain));
    record(ok, name, 'HTTP ' + r.status + ' len=' + r.text.length);
    return r;
  } catch (e) { record(false, name, 'ERR ' + e.message); }
}

// 有的接口以 alert 脚本返回（留言 / 管理端操作），按业务关键字判定
async function expectAlert(name, role, method, path, opts, keyword) {
  try {
    const r = await request(role, method, path, opts);
    const ok = r.status === 200 && r.text.includes(keyword);
    record(ok, name, 'HTTP ' + r.status + ' ' + r.text.replace(/<[^>]+>/g, ' ').slice(0, 60));
    return r;
  } catch (e) { record(false, name, 'ERR ' + e.message); }
}

(async () => {
  // ---------- 登录 ----------
  const loginStudent = await request('student', 'POST', '/common/login/login', { json: { username: '2414500055', password: '2414500055', group: 'student' } });
  record(loginStudent.json && loginStudent.json.code === 200, '登录·学生', loginStudent.text.slice(0, 80));
  const loginTeacher = await request('teacher', 'POST', '/common/login/login', { json: { username: 'jiaoshi', password: '123456', group: 'teacher' } });
  record(loginTeacher.json && loginTeacher.json.code === 200, '登录·教师', loginTeacher.text.slice(0, 80));
  const loginAdmin = await request('admin', 'POST', '/admin/admin_login', { form: { username: 'admin', password: 'admin' } });
  record(loginAdmin.status === 302 || loginAdmin.status === 200, '登录·管理员', 'HTTP ' + loginAdmin.status);

  // ---------- 门户 / 公共 ----------
  await expectHtml('首页', 'anon', 'GET', '/index.html', {}, 'seta-hero');
  await expectHtml('课程详情', 'anon', 'GET', '/courseInfo', { query: { name: '软件需求工程' } }, '课程');
  await expectHtml('教师详情', 'anon', 'GET', '/teacherInfo', { query: { name: '金波' } }, '金波');
  await expectHtml('课表页(未登录跳转)', 'anon', 'GET', '/timetable.html', {});
  await expectAlert('游客留言提交', 'anon', 'POST', '/leaveMessage', { form: { message_text: '自动化测试留言', email: 'test@example.com' } }, '留言成功');

  // ---------- 学生端 ----------
  await expectHtml('学生·我的课程', 'student', 'GET', '/student/Course_list.html', {}, 'course-card');
  const courseList = await request('student', 'GET', '/student/Course_list');
  record(courseList.status === 200 && courseList.text.length > 10, '学生·课程列表接口', 'HTTP ' + courseList.status + ' len=' + courseList.text.length);
  await request('student', 'POST', '/student/Course_detail', { json: { coid: 1 } }).then((r) => record(r.status === 200 && r.text.length > 10, '学生·课程详情接口', 'HTTP ' + r.status));
  await request('student', 'GET', '/student/Course_Notice_list', { query: { tid: 1, coid: 1 } }).then((r) => record(r.status === 200 && r.text.length > 2, '学生·通知列表', 'len=' + r.text.length));
  await request('student', 'GET', '/student/Course_Material_list', { query: { tid: 1, coid: 1, dir: -1 } }).then((r) => record(r.status === 200 && r.text.length > 2, '学生·资料列表', 'len=' + r.text.length));
  await request('student', 'GET', '/student/Course_Homework_list', { query: { clid: 1 } }).then((r) => record(r.status === 200 && r.text.length > 2, '学生·作业列表', 'len=' + r.text.length));
  await request('student', 'GET', '/student/Course_Homework_detail', { query: { hid: 1 } }).then((r) => record(r.status === 200 && r.text.length > 2, '学生·作业详情', 'len=' + r.text.length));
  await request('student', 'GET', '/student/Class_detail', { query: { clid: 1 } }).then((r) => record(r.status === 200 && r.text.length > 2, '学生·班级详情', 'len=' + r.text.length));
  await request('student', 'GET', '/student/Group_list', { query: { clid: 1 } }).then((r) => record(r.status === 200, '学生·小组列表', 'len=' + r.text.length));
  await request('student', 'GET', '/student/Group_showMyGroup', { query: { clid: 1 } }).then((r) => record(r.status === 200, '学生·我的小组', 'len=' + r.text.length));
  await request('student', 'POST', '/student/Course_TeacherInfo_detail', { json: { tid: 1 } }).then((r) => record(r.status === 200 && r.text.length > 10, '学生·教师信息', 'len=' + r.text.length));
  await expectJson('学生·作业提醒', 'student', 'GET', '/student/reminder/list', {}, (j) => j.code === 0 || Array.isArray(j));
  await expectHtml('学生·个人信息页', 'student', 'GET', '/common/infoModify/student_info_modify.html', {}, 'seta-card');
  await expectJson('学生·读取个人信息', 'student', 'POST', '/common/infoModify/get_student_info', { json: {} }, (j) => j.code === 200 || j.code === 0);
  await expectJson('学生·私信列表', 'student', 'POST', '/common/messageManagement/find_message', { json: { type: 'receive' } }, (j) => Array.isArray(j) || j.code === 0);
  await expectHtml('学生·小组文件页', 'student', 'GET', '/student/Group_files.html', { query: { clid: 1 } }, 'seta-');

  // ---------- 教师端 ----------
  await expectJson('教师·信息', 'teacher', 'POST', '/teacher/info', { json: {} }, (j) => j.code === 0 && j.body);
  const teacherCourse = await expectJson('教师·课程', 'teacher', 'POST', '/teacher/course', { json: { coid: 1 } }, (j) => j.code === 0);
  const rootMid = teacherCourse && teacherCourse.body && teacherCourse.body.root_mid;
  await expectJson('教师·班级', 'teacher', 'POST', '/teacher/class', { json: { coid: 1, clid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·通知列表', 'teacher', 'POST', '/course/notice/list', { json: { coid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·资料列表', 'teacher', 'POST', '/course/material/list', { json: { father: -1, coid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·作业列表', 'teacher', 'POST', '/teacher/homework/list', { json: { clid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·作业详情', 'teacher', 'POST', '/teacher/homework/detail', { json: { hid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·作业批改列表', 'teacher', 'POST', '/teacher/check', { json: { hid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·成绩明细', 'teacher', 'POST', '/teacher/homework/result/list', { json: { hid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·助教列表', 'teacher', 'POST', '/course/ta/list', { json: { clid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·助教权限', 'teacher', 'POST', '/course/ta/getPermission', { json: { clid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·量规详情', 'teacher', 'GET', '/rubric/teacher/detail', { query: { hid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·量规学生', 'teacher', 'GET', '/rubric/teacher/students', { query: { hid: 1 } }, (j) => j.code === 0);
  await expectJson('教师·课表设置', 'teacher', 'POST', '/timetable/setting', { json: {} }, (j) => j.code === 0);
  await expectJson('教师·课表查看', 'teacher', 'GET', '/timetable/detail', { query: { week: 1 } }, (j) => j.code === 0);
  await expectJson('教师·课表学校列表', 'teacher', 'GET', '/timetable/schools', {}, (j) => j.code === 0);

  // 通知 CRUD
  const pub = await expectJson('教师·发布通知', 'teacher', 'POST', '/course/notice/publish', { json: { coid: 1, title: '自动化测试通知', content: '通知内容', type: 'n' } }, (j) => j.code === 0);
  const notices = await request('teacher', 'POST', '/course/notice/list', { json: { coid: 1 } });
  let anid = null;
  try {
    const infos = notices.json.body.info;
    const hit = infos.find((x) => x.title === '自动化测试通知');
    anid = hit && hit.anid;
  } catch (e) {}
  record(!!anid, '教师·通知已入库', anid ? 'anid=' + anid : 'not found');
  if (anid) {
    await expectJson('教师·修改通知', 'teacher', 'POST', '/course/notice/modify', { json: { anid, title: '自动化测试通知2', content: '改', type: 'n' } }, (j) => j.code === 0);
    await expectJson('教师·删除通知', 'teacher', 'POST', '/course/notice/delete', { json: { anid } }, (j) => j.code === 0);
  }

  // 资料：新建目录 → 重命名 → 删除
  const folder = await expectJson('教师·新建资料目录', 'teacher', 'POST', '/course/material/addFolder', { json: { coid: 1, mid: rootMid, folder_name: 'auto-test-dir' } }, (j) => j.code === 0);
  let newMid = null;
  const ml = await request('teacher', 'POST', '/course/material/list', { json: { father: rootMid, coid: 1 } });
  try { const hit = ml.json.body.info.find((x) => x.name === 'auto-test-dir'); newMid = hit && hit.mid; } catch (e) {}
  record(!!newMid, '教师·目录已创建', newMid ? 'mid=' + newMid : 'not found');
  if (newMid) {
    await expectJson('教师·资源重命名', 'teacher', 'POST', '/course/material/rename', { json: { mid: newMid, new_name: 'auto-test-dir2' } }, (j) => j.code === 0);
    await expectJson('教师·删除资源', 'teacher', 'POST', '/course/material/delete', { json: { mid: newMid } }, (j) => j.code === 0);
  }

  // 作业 CRUD
  const hwPub = await expectJson('教师·发布作业', 'teacher', 'POST', '/teacher/homework/publish', {
    json: { clid: 1, type: 'O', name: '自动化测试作业', begin_t: '2026-12-01 00:00:00', end_t: '2026-12-20 00:00:00', hard_ddl: '2026-12-21 00:00:00', score_face: 100, score_weight: 0.1, homework: [] }
  }, (j) => j.code === 0);
  const hwl = await request('teacher', 'POST', '/teacher/homework/list', { json: { clid: 1 } });
  let hid = null;
  try { const hit = hwl.json.body.info.find((x) => x.name === '自动化测试作业'); hid = hit && hit.hid; } catch (e) {}
  record(!!hid, '教师·作业已发布', hid ? 'hid=' + hid : 'not found');
  if (hid) {
    await expectJson('教师·修改作业', 'teacher', 'POST', '/teacher/homework/modify', { json: { hid, clid: 1, type: 'O', name: '自动化测试作业2', begin_t: '2026-12-01 00:00:00', end_t: '2026-12-20 00:00:00', hard_ddl: '2026-12-21 00:00:00', score_face: 100, score_weight: 0.1, homework: [] } }, (j) => j.code === 0);
    await expectJson('教师·删除作业', 'teacher', 'POST', '/teacher/homework/delete', { json: { hid } }, (j) => j.code === 0);
  }

  // ---------- 管理端 ----------
  await expectHtml('管理·首页', 'admin', 'GET', '/admin/admin_main', {}, '管理');
  await expectHtml('管理·课程列表', 'admin', 'GET', '/admin/admin_course', {}, '课程');
  await expectHtml('管理·教师列表', 'admin', 'GET', '/admin/admin_teacher', {}, '教师');
  await expectHtml('管理·学生列表', 'admin', 'GET', '/admin/admin_student', {}, '学生');
  await expectHtml('管理·个人信息', 'admin', 'GET', '/admin/admin_info', {}, '管理员');
  await expectHtml('管理·留言管理页', 'admin', 'GET', '/ManagePassbyMsg', {}, '留言');

  const cInsert = await expectAlert('管理·新增课程', 'admin', 'POST', '/admin/admin_course_insert', {
    form: { coname: '自动化测试课程', cocode: 'AUTO001', cotype: '专业课', semster: '秋冬', coname_en: 'AUTO', college: '计算机学院', credit: '2', week_learn_time: '2', weight: '1.0-1.0', textbook: '测试教材', pre_learning: '无', plan: '测试', background: '测试', assessment: '测试', project_info: '测试' }
  }, '添加课程成功');
  const coursesAll = await request('admin', 'GET', '/admin/admin_course');
  record(coursesAll.text.includes('自动化测试课程'), '管理·课程已创建', 'len=' + coursesAll.text.length);

  // 学生查询
  await expectHtml('管理·学生查询', 'admin', 'GET', '/admin/admin_student_query', { query: { option: 'name', keyword: '李' } }, '学生');
  await expectHtml('管理·学生详情', 'admin', 'GET', '/admin/admin_student_detail', { query: { id1: '10001' } }, '课程');
  await expectHtml('管理·教师详情', 'admin', 'GET', '/admin/admin_teacher_detail', { query: { id1: '1' } }, '教师');
  await expectHtml('管理·课程详情', 'admin', 'GET', '/admin/admin_course_detail', { query: { id1: '1' } }, '班级');

  // ---------- 论坛 ----------
  await expectHtml('论坛·首页', 'student', 'GET', '/BBS/login', {});
  await expectHtml('论坛·帖子列表', 'student', 'GET', '/BBS/index', {}, '帖子');
  await expectHtml('论坛·我的发表', 'student', 'GET', '/BBS/myposts', {}, '我的发表');
  await expectHtml('论坛·我的回复', 'student', 'GET', '/BBS/myreply', {}, '我的回复');
  await expectHtml('论坛·管理页', 'admin', 'GET', '/BBS/manage', {}, '管理');

  // 论坛发帖 → 回复 → 删除
  const post = await request('student', 'POST', '/BBS/post', { form: { type: 'g', id: 1, title: '自动化测试帖子', content: '帖子内容' } });
  record(post.status === 200 && !/失败|错误/.test(post.text), '论坛·发帖', 'HTTP ' + post.status + ' ' + post.text.slice(0, 60));

  // ---------- 汇总 ----------
  const failed = results.filter((r) => !r.ok);
  for (const r of results) {
    if (!r.ok) console.log('[FAIL] ' + r.name + ' :: ' + r.detail);
  }
  console.log(`\ntotal=${results.length} passed=${results.length - failed.length} failed=${failed.length}`);
  process.exit(failed.length ? 1 : 0);
})().catch((e) => { console.error('SUITE ERROR', e); process.exit(2); });