/**
 * 我的课表（学生 / 教师 / 助教共用）。
 *
 * 角色由后端 session 决定：学生展示「课程 / 教师 / 教室 / 学分」，
 * 教师展示「课程 / 教室 / 班级 / 学分」。数据全部来自 /timetable/*。
 *
 * 文件：static/js/timetable.js
 * 用途：/timetable.html 的全部交互 —— 周次切换、课表渲染（含 rowspan 合并节次与冲突提示）、
 *       课程增删改、学期设置、更换学校、生成教务系统同步脚本、上传/粘贴导入、
 *       以及用教务系统账号密码由后端代登录导入。
 * 调用接口：
 *   GET  /timetable/detail?week=    课表数据 + 学期设置 + 当前周（load）
 *   GET  /timetable/schools         可选学校清单（openSchoolModal）
 *   POST /timetable/school          保存所选学校（saveSchool）
 *   GET  /timetable/sync-token      一次性同步令牌（loadSyncToken）
 *   POST /timetable/save            新增/编辑课程（saveEntry）
 *   POST /timetable/delete          删除课程（deleteEntry）
 *   POST /timetable/setting         学期起始日与总周数（saveSetting）
 *   POST /timetable/import          文件/文本导入（doImport，FormData：file/content/mode）
 *   POST /timetable/sync-login      教务系统账号密码代登录导入（doLoginImport）
 * 页面入口：static/timetable.html（角色取自 session，TA 视同教师）
 * 跳转：登录失效（code 410）→ /common/login/login.html；#homeLink / #profileLink 在 applyRole()
 *       里按角色指向 /student/Course_list.html、/teacher/teacher-center.html 或
 *       /common/infoModify/*_info_modify.html。
 * 说明：同步脚本不在此页执行，而是提示用户复制到教务系统课表页运行；脚本以隐藏 iframe +
 *       form POST 回传 /timetable/sync（公网页面直接 fetch 127.0.0.1 会被浏览器 PNA 策略拦截）。
 */
(function () {
    'use strict';

    var S = {
        role: 'student',
        week: null,
        currentWeek: 1,
        school: null,
        schools: [],
        chosenSchool: null,
        syncToken: '',
        totalWeeks: 18,
        maxSection: 12,
        termStart: null,
        entries: []
    };

    var PALETTE = ['#3f6fd1', '#e08a2e', '#2f9e6f', '#c0504d', '#7b5ea7', '#2c8ca0', '#b8860b', '#5b6b7c'];

    function esc(s) {
        return String(s == null ? '' : s)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    }

    function int(v, d) {
        var n = parseInt(v, 10);
        return isNaN(n) ? (d == null ? 0 : d) : n;
    }

    function toast(msg, type) {
        var $t = $('#toast');
        $t.removeClass('alert-success alert-danger alert-info')
            .addClass(type === 'error' ? 'alert-danger' : (type === 'info' ? 'alert-info' : 'alert-success'))
            .text(msg).show();
        clearTimeout($t.data('timer'));
        $t.data('timer', setTimeout(function () { $t.fadeOut(200); }, 2600));
    }

    function handle(res) {
        if (res && res.code === 0) {
            return res.body;
        }
        var code = res ? res.code : -1;
        var msg = res ? res.msg : '网络异常';
        if (code === 410) {
            alert('请先登录');
            location.href = '/common/login/login.html';
        }
        // 607 = 时间冲突，后端文案已经足够清楚，不再加前缀
        throw new Error(code === 607 ? msg : '操作失败（' + code + '）：' + msg);
    }

    function apiGet(url, params) {
        var qs = [];
        Object.keys(params || {}).forEach(function (k) {
            if (params[k] !== null && params[k] !== undefined && params[k] !== '') {
                qs.push(encodeURIComponent(k) + '=' + encodeURIComponent(params[k]));
            }
        });
        return fetch(url + (qs.length ? '?' + qs.join('&') : ''), { credentials: 'same-origin' })
            .then(function (r) { return r.json(); }).then(handle);
    }

    function apiPost(url, data) {
        return fetch(url, {
            method: 'POST',
            credentials: 'same-origin',
            headers: { 'Content-Type': 'application/text' },
            body: JSON.stringify(data || {})
        }).then(function (r) { return r.json(); }).then(handle);
    }

    function pad(n) { return n < 10 ? '0' + n : String(n); }

    function fmtDate(d) {
        return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
    }

    function parseDate(s) {
        if (!s) return null;
        var p = s.split('-');
        if (p.length !== 3) return null;
        return new Date(parseInt(p[0], 10), parseInt(p[1], 10) - 1, parseInt(p[2], 10));
    }

    function addDays(d, n) {
        var x = new Date(d.getTime());
        x.setDate(x.getDate() + n);
        return x;
    }

    function calcWeek(termStart, total) {
        if (!termStart) return 1;
        var start = parseDate(termStart);
        if (!start) return 1;
        var today = new Date();
        var days = Math.floor((new Date(today.getFullYear(), today.getMonth(), today.getDate()) - start) / 86400000);
        if (days < 0) return 1;
        return Math.max(1, Math.min(total, Math.floor(days / 7) + 1));
    }

    function weekDates(week) {
        var start = parseDate(S.termStart);
        if (!start) return '';
        var a = addDays(start, (week - 1) * 7);
        var b = addDays(a, 6);
        return fmtDate(a) + ' ~ ' + fmtDate(b);
    }

    function colorOf(name) {
        var h = 0;
        for (var i = 0; i < name.length; i++) {
            h = (h * 31 + name.charCodeAt(i)) % 100000;
        }
        return PALETTE[h % PALETTE.length];
    }

    // ==================== 初始化 ====================

    $(function () {
        bind();
        load();
    });

    function bind() {
        $('#weekSel').on('change', function () {
            S.week = int($(this).val(), 1);
            render();
        });
        $('#prevWeek').on('click', function () { goWeek(S.week - 1); });
        $('#nextWeek').on('click', function () { goWeek(S.week + 1); });
        $('#thisWeek').on('click', function () { goWeek(S.currentWeek); });

        $('#addBtn').on('click', function () { openEntry(null); });
        $('#saveEntry').on('click', saveEntry);
        $('#deleteEntry').on('click', deleteEntry);

        $('#settingBtn').on('click', openSetting);
        $('#saveSetting').on('click', saveSetting);
        $('#termStart, #totalWeeks').on('change input', updateSettingPreview);

        // 「从教务系统导入」= 直接跳转教务系统登录页（新标签页打开，不丢失当前课表页）
        // 「手动导入文件」才打开 CSV / Excel / 粘贴对话框
        $('#manualImportBtn').on('click', function () {
            $('#importFile').val('');
            $('#importText').val('');
            $('#importResult').empty();
            $('#importModal').modal('show');
        });
        $('#doImport').on('click', doImport);

        // 「添加课表」：登录教务系统直接导入
        $('#addTimetableBtn').on('click', function () {
            $('#jwUser').val('');
            $('#jwPass').val('');
            $('#loginImportResult').empty();
            $('#loginImportSchool').text(S.school ? S.school.name : '');
            $('#loginImportModal').modal('show');
        });
        $('#doLoginImport').on('click', doLoginImport);

        $('#grid').on('click', '.course-card', function () {
            var id = int($(this).attr('data-id'));
            var entry = null;
            S.entries.forEach(function (e) { if (e.id === id) entry = e; });
            if (entry) openEntry(entry);
        });

        // ---- 学校选择 / 教务系统同步 ----
        $('#schoolList').on('click', '.school-card', function () {
            $('#schoolList .school-card').removeClass('active');
            $(this).addClass('active');
            S.chosenSchool = $(this).attr('data-key');
            $('#confirmSchool').prop('disabled', false);
        });
        $('#confirmSchool').on('click', saveSchool);
        $('#changeSchool').on('click', openSchoolModal);
        $('#copyScript').on('click', copyScript);
        $('#refreshScript').on('click', function () { loadSyncToken(); });

        // 从教务系统标签页切回本页时，自动刷新课表
        $(window).on('focus', function () {
            if (S.school && S.school.sync) {
                load();
            }
        });
    }

    function load() {
        apiGet('/timetable/detail', { week: S.week }).then(function (body) {
            S.role = body.role;
            S.entries = body.entries || [];
            S.currentWeek = body.current_week;
            S.totalWeeks = body.total_weeks;
            S.maxSection = body.max_section || 12;
            S.termStart = (body.setting || {}).term_start;
            S.school = body.school || null;
            S.week = body.week || S.currentWeek;
            applyRole();
            buildWeekSelect();
            buildSectionSelects();
            fillTermLine();
            applySchool();
            render();
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    // ==================== 学校选择 / 教务系统同步 ====================

    function applySchool() {
        if (!S.school) {
            // 不再弹窗打断进入；仅在未识别到学校时隐藏同步卡片
            $('#schoolChip').hide();
            $('#syncCard').hide();
            return;
        }
        $('#schoolChip').text(S.school.name).show();
        // 工具栏「从教务系统导入」始终指向本校教务系统登录页
        if (S.school.login) {
            $('#importBtn').attr('href', S.school.login).show();
        } else {
            $('#importBtn').hide();
        }
        if (S.school.sync) {
            $('#syncCard').show();
            $('#syncSchoolName').text(S.school.name + ' · ' + (S.school.system_name || ''));
            $('#openLogin').attr('href', S.school.login);
            $('#openPortal').attr('href', S.school.portal);
            loadSyncToken();
        } else {
            $('#syncCard').hide();
        }
    }

    function openSchoolModal() {
        S.chosenSchool = S.school ? S.school.key : null;
        apiGet('/timetable/schools', {}).then(function (body) {
            S.schools = body.schools || [];
            var $list = $('#schoolList').empty();
            S.schools.forEach(function (s) {
                var $card = $('<div>').addClass('school-card').attr('data-key', s.key);
                if (S.chosenSchool === s.key) $card.addClass('active');
                $card.append($('<div>').addClass('sname').text(s.name));
                $card.append($('<div>').addClass('sdesc').text(
                    s.sync ? ('支持一键同步（' + s.system_name + '）') : '手动录入 / 导入 CSV、Excel'
                ));
                $list.append($card);
            });
            $('#confirmSchool').prop('disabled', !S.chosenSchool);
            $('#schoolModal').modal('show');
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    function saveSchool() {
        if (!S.chosenSchool) return;
        apiPost('/timetable/school', { school_key: S.chosenSchool }).then(function (body) {
            S.school = body.school;
            $('#schoolModal').modal('hide');
            applySchool();
            toast('已选择：' + body.school.name);
        }).catch(function (e) { alert(e.message); });
    }

    function loadSyncToken() {
        apiGet('/timetable/sync-token', {}).then(function (body) {
            S.syncToken = body.token;
            $('#syncScript').val(buildSyncScript(body.token));
            $('#syncHint').text('脚本有效期 30 分钟，每次同步只可使用一次');
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    /** 只保留路径+查询串，保证在教务系统域名下同源调用 */
    function pathOf(url) {
        try {
            var u = new URL(url);
            return u.pathname + u.search;
        } catch (e) {
            return url;
        }
    }

    /**
     * 生成同步脚本。
     *
     * 关键点：脚本在教务系统（公网 IP）页面运行，而本系统在 localhost。
     * Chrome 的私有网络访问（PNA）策略会拦截「公网页面 → 127.0.0.1」的 fetch，
     * 浏览器直接报 Failed to fetch。因此回传改用「隐藏 iframe + form POST」——
     * 表单提交是页面导航，不受该策略限制。
     */
    function buildSyncScript(token) {
        var api = S.school && S.school.api
            ? pathOf(S.school.api)
            : '/jwglxt/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151';
        var back = location.origin + '/timetable/sync';
        return "(async()=>{try{\n"
            + "const r=await fetch('" + api + "',{method:'POST',credentials:'include',"
            + "headers:{'Content-Type':'application/x-www-form-urlencoded;charset=UTF-8'},body:'xnm=&xqm='});\n"
            + "const t=await r.text();\n"
            + "if(!t.trim()||t.trim().charAt(0)==='<'){alert('未登录或会话已过期，请先登录教务系统并进入“我的课表”页面后再运行本脚本');return;}\n"
            + "const f=document.createElement('form');\n"
            + "f.method='POST';f.action='" + back + "';f.target='seta_sync_frame';\n"
            + "const add=function(k,v){const i=document.createElement('input');i.type='hidden';i.name=k;i.value=v;f.appendChild(i)};\n"
            + "add('token','" + token + "');add('mode','replace');add('payload',t);\n"
            + "let fr=document.getElementById('seta_sync_frame');\n"
            + "if(!fr){fr=document.createElement('iframe');fr.id='seta_sync_frame';fr.name='seta_sync_frame';"
            + "fr.style.cssText='position:fixed;right:8px;bottom:8px;width:320px;height:120px;"
            + "border:1px solid #ccc;background:#fff;z-index:2147483647';document.body.appendChild(fr);}\n"
            + "document.body.appendChild(f);f.submit();f.remove();\n"
            + "setTimeout(function(){alert('已提交同步请求。请看本页右下角小窗口的返回结果；若无法读取，请回到 SETA 课表页刷新查看。')},1500);\n"
            + "}catch(e){alert('同步失败：'+e.message)}})();";
    }

    function copyScript() {
        var text = $('#syncScript').val();
        if (!text) {
            toast('同步脚本还没生成，请稍候或点「重新生成」', 'error');
            return;
        }
        var done = function () { toast('脚本已复制，请到教务系统课表页面粘贴运行'); };
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(text).then(done, function () { fallbackCopy(text, done); });
        } else {
            fallbackCopy(text, done);
        }
    }

    function fallbackCopy(text, done) {
        var $ta = $('#syncScript');
        $ta.prop('readonly', false).trigger('select');
        try {
            document.execCommand('copy');
            done();
        } catch (e) {
            alert('自动复制失败，请手动全选文本框内容复制');
        }
        $ta.prop('readonly', true);
    }

    function applyRole() {
        var teacher = S.role === 'teacher';
        $('#roleLabel').text(teacher ? '教师 / 助教' : '学生');
        $('#teacherGroup').toggle(!teacher);
        $('#classGroup').toggle(teacher);
        if (teacher) {
            $('#homeLink').attr('href', '/teacher/teacher-center.html');
            $('#profileLink').attr('href', '/common/infoModify/teacher_info_modify.html');
        } else {
            $('#homeLink').attr('href', '/student/Course_list.html');
            $('#profileLink').attr('href', '/common/infoModify/student_info_modify.html');
        }
        $('#legend').text(teacher
            ? '教师课表显示：课程名称、上课教室、上课班级、学分。点击课程卡片可编辑。'
            : '学生课表显示：课程名称、教师姓名、上课教室、学分。点击课程卡片可编辑。');
    }

    function buildWeekSelect() {
        var $s = $('#weekSel').empty();
        for (var w = 1; w <= S.totalWeeks; w++) {
            $s.append($('<option>').attr('value', w).text('第 ' + w + ' 周'));
        }
        $s.val(S.week);
    }

    function buildSectionSelects() {
        ['#startSection', '#endSection'].forEach(function (sel) {
            var $s = $(sel).empty();
            for (var i = 1; i <= S.maxSection; i++) {
                $s.append($('<option>').attr('value', i).text('第 ' + i + ' 节'));
            }
        });
        $('#startSection').val(1);
        $('#endSection').val(2);
    }

    function fillTermLine() {
        if (S.termStart) {
            $('#termLine').text('第 1 周起始：' + S.termStart + ' · 共 ' + S.totalWeeks + ' 周 · 当前第 ' + S.currentWeek + ' 周');
        } else {
            $('#termLine').text('尚未设置学期起始日期，默认按第 1 周显示（点击「学期设置」设置）');
        }
    }

    function goWeek(w) {
        if (w < 1) w = 1;
        if (w > S.totalWeeks) w = S.totalWeeks;
        S.week = w;
        $('#weekSel').val(w);
        render();
    }

    // ==================== 渲染 ====================

    function active(entry, week) {
        if (week < entry.start_week || week > entry.end_week) return false;
        if (entry.week_type === 'odd' && week % 2 === 0) return false;
        if (entry.week_type === 'even' && week % 2 === 1) return false;
        return true;
    }

    function render() {
        $('#weekInfo').text(weekDates(S.week) ? ('（' + weekDates(S.week) + '）') : '');
        var grid = {};
        for (var d = 1; d <= 7; d++) {
            grid[d] = {};
        }
        var conflicts = [];

        // 先按「星期 + 起始节次」排序，保证渲染顺序稳定，不会因为新增课程而跳动
        var visible = S.entries.filter(function (e) { return active(e, S.week); });
        visible.sort(function (a, b) {
            var da = int(a.day_of_week) - int(b.day_of_week);
            if (da !== 0) return da;
            var sa = int(a.start_section) - int(b.start_section);
            if (sa !== 0) return sa;
            var ea = int(a.end_section) - int(b.end_section);
            if (ea !== 0) return ea;
            return int(a.id) - int(b.id);
        });

        visible.forEach(function (e) {
            var start = Math.max(1, int(e.start_section, 1));
            var end = Math.min(S.maxSection, int(e.end_section, start));
            if (end < start) end = start;
            var dayGrid = grid[e.day_of_week];

            // 检查这段节次是否已被占用（已有课程或已被上一条 rowspan 覆盖）
            var blocked = false;
            for (var s = start; s <= end; s++) {
                if (dayGrid[s]) { blocked = true; break; }
            }
            if (blocked) {
                // 历史数据里的重叠课程：不参与 rowspan（否则整张表会错位），
                // 统一收集到表格下方的提示区，保证布局稳定且数据不丢
                conflicts.push(e);
                return;
            }
            dayGrid[start] = { entry: e, span: end - start + 1 };
            for (var s2 = start + 1; s2 <= end; s2++) {
                dayGrid[s2] = 'covered';
            }
        });

        var html = '';
        for (var s = 1; s <= S.maxSection; s++) {
            html += '<tr>';
            html += '<td class="section-col"><b>第 ' + s + ' 节</b></td>';
            for (var day = 1; day <= 7; day++) {
                var cell = grid[day][s];
                if (cell === 'covered') continue;
                if (!cell) {
                    html += '<td class="slot"></td>';
                } else {
                    html += '<td class="slot" rowspan="' + cell.span + '">' + card(cell.entry) + '</td>';
                }
            }
            html += '</tr>';
        }
        $('#grid').html(html);
        renderConflicts(conflicts);
    }

    /** 表格下方的冲突提示区：列出与其它课程时间重叠的记录 */
    function renderConflicts(conflicts) {
        var $box = $('#conflictBox');
        if (!conflicts || !conflicts.length) {
            $box.hide().empty();
            return;
        }
        var html = '<strong>' + conflicts.length + ' 门课程与本表其它课程时间重叠</strong>'
            + '（可能是导入的历史数据），当前只显示先出现的那一门。请修改或删除：<ul style="margin:6px 0 0 0">';
        conflicts.forEach(function (e) {
            html += '<li>' + esc(e.course_name) + ' — ' + (DAY_NAMES[int(e.day_of_week)] || '')
                + ' 第' + e.start_section + '-' + e.end_section + '节，'
                + e.start_week + '-' + e.end_week + '周'
                + (e.week_type && e.week_type !== 'all' ? ' ' + (WEEK_TYPE_NAMES[e.week_type] || '') : '')
                + ' <a href="javascript:void(0)" class="conflict-edit" data-id="' + e.id + '">修改</a>'
                + '</li>';
        });
        html += '</ul>';
        $box.html(html).show();
        $box.off('click').on('click', '.conflict-edit', function () {
            var id = int($(this).attr('data-id'));
            var entry = null;
            S.entries.forEach(function (x) { if (int(x.id) === id) entry = x; });
            if (entry) openEntry(entry);
        });
    }

    function card(e) {
        var teacher = S.role === 'teacher';
        var meta = [];
        if (teacher) {
            if (e.classroom) meta.push('教室：' + esc(e.classroom));
            if (e.class_name) meta.push('班级：' + esc(e.class_name));
        } else {
            if (e.teacher_name) meta.push('教师：' + esc(e.teacher_name));
            if (e.classroom) meta.push('教室：' + esc(e.classroom));
        }
        meta.push('学分：' + (Number(e.credits) || 0));
        var metaHtml = meta.map(function (m) { return '<div class="meta">' + m + '</div>'; }).join('');
        var bg = colorOf(e.course_name || '');
        return '<div class="course-card" data-id="' + e.id + '" style="background:' + bg + '">' +
            '<div class="cname">' + esc(e.course_name) + '</div>' + metaHtml + '</div>';
    }

    // ==================== 课程编辑 ====================

    function openEntry(entry) {
        $('#entryId').val(entry ? entry.id : '');
        $('#entryTitle').text(entry ? '编辑课程' : '添加课程');
        $('#courseName').val(entry ? entry.course_name : '');
        $('#teacherName').val(entry ? entry.teacher_name : '');
        $('#className').val(entry ? entry.class_name : '');
        $('#classroom').val(entry ? entry.classroom : '');
        $('#credits').val(entry ? entry.credits : 3);
        $('#dayOfWeek').val(entry ? entry.day_of_week : 1);
        $('#startSection').val(entry ? entry.start_section : 1);
        $('#endSection').val(entry ? entry.end_section : 2);
        $('#startWeek').val(entry ? entry.start_week : 1);
        $('#endWeek').val(entry ? entry.end_week : S.totalWeeks);
        $('#weekType').val(entry ? entry.week_type : 'all');
        $('#deleteEntry').toggle(!!entry);
        $('#entryModal').modal('show');
    }

    function saveEntry() {
        var id = int($('#entryId').val());
        var payload = {
            id: id > 0 ? id : null,
            course_name: $('#courseName').val(),
            teacher_name: $('#teacherName').val(),
            class_name: $('#className').val(),
            classroom: $('#classroom').val(),
            credits: Number($('#credits').val() || 0),
            day_of_week: int($('#dayOfWeek').val()),
            start_section: int($('#startSection').val()),
            end_section: int($('#endSection').val()),
            start_week: int($('#startWeek').val()),
            end_week: int($('#endWeek').val()),
            week_type: $('#weekType').val()
        };
        if (!payload.course_name.trim()) {
            alert('请填写课程名称');
            return;
        }
        if (payload.start_section > payload.end_section) {
            alert('开始节次不能大于结束节次');
            return;
        }
        if (payload.start_week > payload.end_week) {
            alert('起始周不能大于结束周');
            return;
        }
        // 本地先查一次冲突，给出即时反馈（后端仍会再校验一次）
        var clash = findLocalConflict(payload);
        if (clash) {
            alert(clash);
            return;
        }
        apiPost('/timetable/save', payload).then(function () {
            $('#entryModal').modal('hide');
            toast('课程已保存');
            load();
        }).catch(function (e) { alert(e.message); });
    }

    var DAY_NAMES = ['', '周一', '周二', '周三', '周四', '周五', '周六', '周日'];
    var WEEK_TYPE_NAMES = { all: '全周', odd: '单周', even: '双周' };

    /**
     * 本地时间冲突检测：同一天 + 节次有交集 + 周次有交集且非「单周 vs 双周」。
     * 与服务端 TimetableController#findConflict 的规则保持一致。
     */
    function findLocalConflict(payload) {
        var clash = null;
        S.entries.forEach(function (e) {
            if (clash) return;
            if (payload.id && int(e.id) === int(payload.id)) return;   // 编辑自己时跳过
            if (int(e.day_of_week) !== payload.day_of_week) return;
            // 节次交集
            if (!(int(e.start_section) <= payload.end_section && int(e.end_section) >= payload.start_section)) return;
            // 周次交集
            var overlapStart = Math.max(int(e.start_week), payload.start_week);
            var overlapEnd = Math.min(int(e.end_week), payload.end_week);
            if (overlapStart > overlapEnd) return;
            // 单周 vs 双周互不冲突
            if ((payload.week_type === 'odd' && e.week_type === 'even') ||
                (payload.week_type === 'even' && e.week_type === 'odd')) return;

            var os = int(e.start_section), oe = int(e.end_section);
            var sectionText = os === oe ? ('第' + os + '节') : ('第' + os + '-' + oe + '节');
            var weekText = e.start_week + '-' + e.end_week + '周' +
                (e.week_type && e.week_type !== 'all' ? ' ' + (WEEK_TYPE_NAMES[e.week_type] || '') : '');
            clash = '时间冲突：' + (DAY_NAMES[payload.day_of_week] || '') +
                (payload.start_section === payload.end_section
                    ? ('第' + payload.start_section + '节')
                    : ('第' + payload.start_section + '-' + payload.end_section + '节')) +
                ' 与「' + e.course_name + '」（' + (DAY_NAMES[int(e.day_of_week)] || '') +
                ' ' + sectionText + '，' + weekText + '）重叠，请调整节次或周次';
        });
        return clash;
    }

    function deleteEntry() {
        var id = int($('#entryId').val());
        if (!id || !confirm('确定删除这门课程？')) return;
        apiPost('/timetable/delete', { id: id }).then(function () {
            $('#entryModal').modal('hide');
            toast('已删除');
            load();
        }).catch(function (e) { alert(e.message); });
    }

    // ==================== 学期设置 ====================

    function openSetting() {
        $('#termStart').val(S.termStart || '');
        $('#totalWeeks').val(S.totalWeeks);
        updateSettingPreview();
        $('#settingModal').modal('show');
    }

    function updateSettingPreview() {
        var start = $('#termStart').val();
        var total = int($('#totalWeeks').val(), 18);
        if (!start) {
            $('#settingPreview').text('设置后系统会自动计算当前第几周。');
            return;
        }
        var week = calcWeek(start, total);
        $('#settingPreview').text('按此设置：今天是第 ' + week + ' 周（共 ' + total + ' 周）');
    }

    function saveSetting() {
        var start = $('#termStart').val();
        var total = int($('#totalWeeks').val(), 18);
        if (!start) {
            alert('请选择第 1 周开始的日期');
            return;
        }
        apiPost('/timetable/setting', { term_start: start, total_weeks: total }).then(function (body) {
            S.currentWeek = body.current_week;
            S.termStart = body.setting.term_start;
            S.totalWeeks = int(body.setting.total_weeks, total);
            S.week = body.current_week;
            $('#settingModal').modal('hide');
            toast('学期设置已保存，当前第 ' + body.current_week + ' 周');
            load();
        }).catch(function (e) { alert(e.message); });
    }

    // ==================== 添加课表（登录教务系统直接导入） ====================

    function doLoginImport() {
        var username = ($('#jwUser').val() || '').trim();
        var password = $('#jwPass').val() || '';
        if (!username) {
            alert('请输入教务系统学号 / 工号');
            return;
        }
        if (!password) {
            alert('请输入教务系统密码');
            return;
        }
        var mode = $('input[name=loginMode]:checked').val() || 'replace';
        var $btn = $('#doLoginImport');
        $btn.prop('disabled', true).text('正在登录导入...');
        $('#loginImportResult').html('<div class="alert alert-info">正在连接教务系统并读取课表，请稍候…</div>');

        // 90 秒总超时：教务系统慢或被墙时给出明确提示，而不是一直转圈
        var controller = (typeof AbortController !== 'undefined') ? new AbortController() : null;
        var timer = setTimeout(function () { if (controller) controller.abort(); }, 90000);
        var started = Date.now();

        fetch('/timetable/sync-login', {
            method: 'POST',
            credentials: 'same-origin',
            headers: { 'Content-Type': 'application/text' },
            body: JSON.stringify({ username: username, password: password, mode: mode }),
            signal: controller ? controller.signal : undefined
        }).then(function (r) {
            if (!r.ok) {
                throw new Error('服务器返回 HTTP ' + r.status + '（' + r.statusText + '）');
            }
            return r.json().catch(function () {
                throw new Error('服务器返回的不是有效 JSON，可能是后端异常');
            });
        }).then(function (res) {
            var cost = ((Date.now() - started) / 1000).toFixed(1);
            if (!res || res.code !== 0) {
                var msg = res ? res.msg : '导入失败';
                $('#loginImportResult').html(
                    '<div class="alert alert-danger">' + esc(msg) + '</div>' +
                    '<p class="text-muted" style="font-size:12px">耗时 ' + cost + ' 秒。'
                    + '若提示验证码，请改用「从教务系统导入」+ 同步脚本。</p>'
                );
                return;
            }
            var body = res.body || {};
            $('#jwPass').val('');
            var html = '<div class="alert alert-success">' + esc(body.msg || '导入完成');
            if (body.student_name) {
                html += '（' + esc(body.student_name) + ' · ' + esc(body.student_no || '') + '）';
            }
            html += '</div>';
            if (body.warnings && body.warnings.length) {
                html += '<div class="alert alert-warning"><b>部分内容未能导入：</b><ul>';
                body.warnings.slice(0, 8).forEach(function (w) { html += '<li>' + esc(w) + '</li>'; });
                html += '</ul></div>';
            }
            $('#loginImportResult').html(html);
            if ((body.imported || 0) > 0) {
                toast('已导入 ' + body.imported + ' 条课程');
                setTimeout(function () {
                    $('#loginImportModal').modal('hide');
                    load();
                }, 900);
            }
        }).catch(function (e) {
            var cost = ((Date.now() - started) / 1000).toFixed(1);
            var reason;
            if (e && e.name === 'AbortError') {
                reason = '等待超过 90 秒仍未返回，教务系统响应过慢或网络不通。';
            } else if (e && /Failed to fetch|NetworkError|Load failed/i.test(e.message || '')) {
                reason = '浏览器连不上本系统后端（Failed to fetch）。'
                    + '请确认服务还在运行，并且你是通过 http://127.0.0.1:18084 访问本页面，'
                    + '而不是直接双击打开 HTML 文件。';
            } else {
                reason = (e && e.message) || '未知错误';
            }
            $('#loginImportResult').html(
                '<div class="alert alert-danger">' + esc(reason) + '</div>'
                + '<p class="text-muted" style="font-size:12px">耗时 ' + cost + ' 秒。</p>'
            );
        }).then(function () {
            clearTimeout(timer);
            // 无论成功失败都立即清空密码输入框，避免留在页面上
            $('#jwPass').val('');
            $btn.prop('disabled', false).text('登录并导入课表');
        });
    }

    // ==================== 教务系统导入（手动文件 / 粘贴） ====================

    function doImport() {
        var file = $('#importFile')[0].files[0];
        var text = $('#importText').val();
        if (!file && !text.trim()) {
            alert('请上传文件或粘贴课表文本');
            return;
        }
        var mode = $('input[name=importMode]:checked').val() || 'append';
        var form = new FormData();
        if (file) form.append('file', file);
        if (text.trim()) form.append('content', text);
        form.append('mode', mode);

        $('#doImport').prop('disabled', true).text('导入中...');
        fetch('/timetable/import', { method: 'POST', credentials: 'same-origin', body: form })
            .then(function (r) { return r.json(); })
            .then(function (res) {
                if (!res || res.code !== 0) {
                    throw new Error(res ? res.msg : '导入失败');
                }
                var body = res.body || {};
                var html = '<div class="alert alert-success">成功导入 ' + (body.imported || 0) + ' 条课程';
                if (body.skipped) html += '，跳过 ' + body.skipped + ' 条';
                html += '。</div>';
                if (body.errors && body.errors.length) {
                    html += '<div class="alert alert-warning"><b>部分行未能导入：</b><ul>';
                    body.errors.forEach(function (err) { html += '<li>' + esc(err) + '</li>'; });
                    html += '</ul></div>';
                }
                $('#importResult').html(html);
                if ((body.imported || 0) > 0) {
                    toast('已导入 ' + body.imported + ' 条课程');
                    load();
                }
            })
            .catch(function (e) {
                $('#importResult').html('<div class="alert alert-danger">' + esc(e.message) + '</div>');
            })
            .then(function () {
                $('#doImport').prop('disabled', false).text('开始导入');
            });
    }
})();
