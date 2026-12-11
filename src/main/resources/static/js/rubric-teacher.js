/**
 * 量规化作业评价 —— 教师/助教端交互。
 *
 * 页面流程：选择课程 → 教学班 → 作业；随后可在三个页签中
 * 设计量规、逐项评分、查看分析。所有请求均走本模块新增的
 * /rubric/teacher/*端点，不影响既有页面与接口。
 *
 * 文件：static/js/rubric-teacher.js
 * 用途：/teacher/rubric.html 的全部交互 —— 课程/教学班/作业三级联动、量规模板与评分项（含档位）编辑、
 *       逐项评分面板（快捷档位、折算总分实时预览）、发布成绩、教学分析图表渲染。
 * 调用接口：
 *   POST /teacher/info               课程下拉（初始化）
 *   POST /teacher/course             按 coid 取教学班下拉
 *   POST /teacher/homework/list      按 clid 取作业下拉（返回键 info）
 *   GET  /rubric/teacher/detail?hid= 作业 + 量规 + 分项 + 提交/已评份数（loadDetail）
 *   POST /rubric/teacher/save        保存量规（saveRubric，items 含 item_id/name/max_score/weight/levels）
 *   POST /rubric/teacher/delete      删除量规（deleteRubric，需 confirm）
 *   GET  /rubric/teacher/students?hid= 学生提交列表（loadStudents）
 *   GET  /rubric/teacher/scores?rid= 批改面板回显（openGrade）
 *   POST /rubric/teacher/score       保存分项评分（saveScore，comment + items）
 *   POST /rubric/teacher/publish     发布成绩（publishAll 传 hid；单人传 hid + rids:[rid]）
 *   GET  /rubric/teacher/analysis?hid= 分析页签数据（loadAnalysis）
 * 页面入口：static/teacher/rubric.html（教师中心 teacher-center.html 与课程页 course.html 的「量规评价」入口）
 * 跳转：code 410 → ../common/login/login.html；其余错误用 #toast 或 alert 展示 msg。
 * 内置模板：report（软件工程报告）/ code（课程项目代码）/ defense（项目答辩），档位按满分 95%/80%/65%/45% 生成。
 */
(function () {
    'use strict';

    var state = {
        courses: [],
        classes: [],
        homeworks: [],
        coid: null,
        clid: null,
        hid: null,
        homework: null,
        rubric: null,
        items: [],
        students: [],
        gradingRid: null,
        gradingStudent: null,
        gradingScores: {},
        gradingComment: ''
    };

    // ==================== 基础工具 ====================

    function escapeHtml(s) {
        return String(s == null ? '' : s)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    }

    function num(v, d) {
        var n = Number(v);
        return isNaN(n) ? (d || 0) : n;
    }

    function handle(res) {
        if (!res || res.code !== 0) {
            var code = res ? res.code : -1;
            var msg = res ? res.msg : '网络异常';
            if (code === 410) {
                alert('请先登录教师/助教账号');
                location.href = '../common/login/login.html';
            }
            throw new Error('操作失败（' + code + '）：' + msg);
        }
        return res.body;
    }

    function apiGet(url, params) {
        var qs = [];
        Object.keys(params || {}).forEach(function (k) {
            if (params[k] !== null && params[k] !== undefined && params[k] !== '') {
                qs.push(encodeURIComponent(k) + '=' + encodeURIComponent(params[k]));
            }
        });
        var full = url + (qs.length ? ('?' + qs.join('&')) : '');
        return fetch(full, { credentials: 'same-origin' }).then(function (r) { return r.json(); }).then(handle);
    }

    function apiPost(url, data) {
        return fetch(url, {
            method: 'POST',
            credentials: 'same-origin',
            headers: { 'Content-Type': 'application/text' },
            body: JSON.stringify(data || {})
        }).then(function (r) { return r.json(); }).then(handle);
    }

    function toast(msg, type) {
        var $t = $('#toast');
        $t.removeClass('alert-success alert-danger alert-info')
            .addClass(type === 'error' ? 'alert-danger' : (type === 'info' ? 'alert-info' : 'alert-success'))
            .text(msg).show();
        clearTimeout($t.data('timer'));
        $t.data('timer', setTimeout(function () { $t.fadeOut(200); }, 2600));
    }

    // ==================== 模板 ====================

    function makeLevels(max) {
        return [
            { label: '优秀', score: Math.round(max * 0.95 * 10) / 10, desc: '完整覆盖要求，论证充分，几乎无缺陷' },
            { label: '良好', score: Math.round(max * 0.80 * 10) / 10, desc: '基本覆盖要求，存在少量遗漏或不足' },
            { label: '合格', score: Math.round(max * 0.65 * 10) / 10, desc: '达到最低要求，存在明显不足' },
            { label: '不合格', score: Math.round(max * 0.45 * 10) / 10, desc: '关键内容缺失或存在原则性错误' }
        ];
    }

    function templateItems(defs) {
        return defs.map(function (d, i) {
            return { name: d[0], max_score: d[1], weight: d[2], levels: makeLevels(d[1]), sort_no: i };
        });
    }

    var TEMPLATES = {
        report: {
            name: '软件工程报告评分量规',
            total_score: 100,
            description: '适用于需求规格说明书、概要设计、测试报告等文档类作业',
            items: templateItems([
                ['需求与选题', 20, 1],
                ['设计与实现', 30, 1],
                ['测试与质量', 20, 1],
                ['文档规范', 15, 1],
                ['创新与表达', 15, 1]
            ])
        },
        code: {
            name: '软件工程课程项目代码评分量规',
            total_score: 100,
            description: '适用于课程项目源码、迭代交付物等代码类作业',
            items: templateItems([
                ['功能完成度', 30, 1],
                ['代码质量', 25, 1],
                ['测试覆盖', 20, 1],
                ['工程规范', 15, 1],
                ['团队协作', 10, 1]
            ])
        },
        defense: {
            name: '项目答辩评分量规',
            total_score: 100,
            description: '适用于中期/期末项目答辩',
            items: templateItems([
                ['内容完整性', 25, 1],
                ['技术深度', 25, 1],
                ['表达与逻辑', 25, 1],
                ['问答表现', 25, 1]
            ])
        }
    };

    // ==================== 初始化 ====================

    $(function () {
        bindEvents();
        apiPost('/teacher/info', {}).then(function (body) {
            state.courses = body.courses || [];
            fillSelect('#courseSel', state.courses, 'coid', 'coname');
            if (state.courses.length) {
                $('#courseSel').val(state.courses[0].coid).trigger('change');
            }
        }).catch(function (e) { toast(e.message, 'error'); });
    });

    function bindEvents() {
        $('#courseSel').on('change', function () {
            state.coid = num($(this).val());
            $('#classSel').empty().append('<option value="">请选择教学班</option>');
            $('#hwSel').empty().append('<option value="">请选择作业</option>');
            if (!state.coid) return;
            apiPost('/teacher/course', { coid: state.coid }).then(function (body) {
                state.classes = body.classes || [];
                fillSelect('#classSel', state.classes, 'clid', function (c) {
                    return c.clid + ' 班（' + (c.cltime || '') + ' ' + (c.place || '') + '）';
                });
                if (state.classes.length) {
                    $('#classSel').val(state.classes[0].clid).trigger('change');
                }
            }).catch(function (e) { toast(e.message, 'error'); });
        });

        $('#classSel').on('change', function () {
            state.clid = num($(this).val());
            $('#hwSel').empty().append('<option value="">请选择作业</option>');
            if (!state.clid) return;
            apiPost('/teacher/homework/list', { clid: state.clid }).then(function (body) {
                state.homeworks = body.info || [];
                fillSelect('#hwSel', state.homeworks, 'hid', 'name');
                if (state.homeworks.length) {
                    $('#hwSel').val(state.homeworks[0].hid).trigger('change');
                }
            }).catch(function (e) { toast(e.message, 'error'); });
        });

        $('#hwSel').on('change', function () {
            state.hid = num($(this).val());
            if (!state.hid) return;
            loadDetail();
        });

        $('#applyTemplate').on('click', function () {
            var key = $('#templateSel').val();
            var tpl = TEMPLATES[key];
            if (!tpl) return;
            if (state.rubric && !confirm('应用模板会覆盖当前编辑内容（保存后生效），继续？')) return;
            $('#rubricName').val(tpl.name);
            $('#rubricTotal').val(tpl.total_score);
            $('#rubricDesc').val(tpl.description);
            state.items = tpl.items.map(function (it, i) {
                return {
                    name: it.name,
                    max_score: it.max_score,
                    weight: it.weight,
                    levels: it.levels.slice(),
                    sort_no: i
                };
            });
            renderItems();
            toast('已应用模板，可继续调整后保存', 'info');
        });

        $('#addItem').on('click', function () {
            state.items.push({
                name: '新评分项',
                max_score: 10,
                weight: 1,
                levels: makeLevels(10),
                sort_no: state.items.length
            });
            renderItems();
        });

        $('#saveRubric').on('click', saveRubric);
        $('#deleteRubric').on('click', deleteRubric);
        $('#refreshStudents').on('click', loadStudents);
        $('#publishAll').on('click', function () { publishAll(); });
        $('#refreshAnalysis').on('click', loadAnalysis);
        $('#closeGrade').on('click', function () { $('#gradePanel').hide(); });
        $('#saveScore').on('click', function () { saveScore(false); });
        $('#saveAndPublish').on('click', function () { saveScore(true); });

        $('a[href="#tab-analysis"]').on('shown.bs.tab', function () {
            loadAnalysis();
        });
        $('a[href="#tab-grade"]').on('shown.bs.tab', function () {
            if (!state.students.length) loadStudents();
        });
    }

    function fillSelect(sel, list, valueKey, textKey) {
        var $s = $(sel).empty();
        if (!list.length) {
            $s.append('<option value="">（无）</option>');
            return;
        }
        $s.append('<option value="">请选择</option>');
        list.forEach(function (item) {
            var text = typeof textKey === 'function' ? textKey(item) : item[textKey];
            $s.append($('<option>').attr('value', item[valueKey]).text(text));
        });
    }

    // ==================== 详情 / 量规编辑 ====================

    function loadDetail() {
        apiGet('/rubric/teacher/detail', { hid: state.hid }).then(function (body) {
            state.homework = body.homework;
            state.rubric = body.rubric;
            state.items = (body.items || []).map(function (it) {
                return {
                    item_id: it.item_id,
                    name: it.name,
                    max_score: num(it.max_score),
                    weight: num(it.weight, 1),
                    levels: it.levels || [],
                    sort_no: it.sort_no
                };
            });
            $('#hwMeta').text(
                (state.homework ? state.homework.coname + ' / ' + state.homework.name : '') +
                (state.homework ? '（' + typeText(state.homework.type) + '，' + body.stats.result_count + ' 份提交，已评 ' + body.stats.graded_count + ' 份）' : '')
            );
            if (!state.rubric && state.items.length === 0) {
                // 未建量规时给一份可编辑草稿，降低教师上手成本
                $('#rubricName').val('');
                $('#rubricTotal').val(100);
                $('#rubricDesc').val('');
                state.items = TEMPLATES.report.items.map(function (it, i) {
                    return {
                        name: it.name,
                        max_score: it.max_score,
                        weight: it.weight,
                        levels: it.levels.slice(),
                        sort_no: i
                    };
                });
                $('#rubricState').text('尚未保存量规（当前为草稿，点击「保存量规」生效）').removeClass('text-success').addClass('text-warning');
            } else {
                $('#rubricState').text(state.rubric ? ('已保存，最近更新：' + (state.rubric.updated_at || '')) : '尚未保存量规')
                    .toggleClass('text-success', !!state.rubric).toggleClass('text-warning', !state.rubric);
                if (state.rubric) {
                    $('#rubricName').val(state.rubric.name);
                    $('#rubricTotal').val(state.rubric.total_score);
                    $('#rubricDesc').val(state.rubric.description || '');
                }
            }
            renderItems();
            loadStudents();
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    function typeText(t) {
        return t === 'O' ? '在线作业' : (t === 'F' ? '个人离线作业' : (t === 'G' ? '小组作业' : t));
    }

    function renderItems() {
        var $body = $('#itemRows').empty();
        if (!state.items.length) {
            $body.append('<tr><td colspan="4" class="text-muted text-center">暂未添加评分项</td></tr>');
            return;
        }
        state.items.forEach(function (item, idx) {
            var levels = item.levels && item.levels.length ? item.levels : makeLevels(num(item.max_score, 10));
            var $tr = $('<tr>').attr('data-idx', idx);
            $tr.append($('<td>').append($('<input>').addClass('form-control input-sm it-name').val(item.name)));
            $tr.append($('<td>').append($('<input>').addClass('form-control input-sm it-max').attr('type', 'number').attr('step', '0.5').attr('min', '0.5').val(item.max_score)));
            $tr.append($('<td>').append($('<input>').addClass('form-control input-sm it-weight').attr('type', 'number').attr('step', '0.5').attr('min', '0').val(item.weight)));
            var $ops = $('<td>');
            $ops.append($('<button>').addClass('btn btn-xs btn-default btn-levels').text('档位（' + levels.length + '）'));
            $ops.append(' ');
            $ops.append($('<button>').addClass('btn btn-xs btn-danger btn-del').text('删除'));
            $tr.append($ops);
            var $lvlTr = $('<tr>').addClass('lvl-row').attr('data-idx', idx).hide();
            var $box = $('<div>').addClass('lvl-box');
            levels.forEach(function (lv) {
                $box.append(levelLine(lv));
            });
            var $lvlTd = $('<td>').attr('colspan', '4').append($box);
            $lvlTd.append($('<button>').addClass('btn btn-xs btn-default btn-add-level').text('添加档位'));
            $lvlTr.append($lvlTd);
            $body.append($tr).append($lvlTr);
        });

        $body.off('click').on('click', '.btn-levels', function () {
            $(this).closest('tr').next('.lvl-row').toggle();
        }).on('click', '.btn-del', function () {
            var idx = num($(this).closest('tr').attr('data-idx'));
            syncItemsFromDom();
            state.items.splice(idx, 1);
            renderItems();
        }).on('click', '.btn-add-level', function () {
            var idx = num($(this).closest('tr').attr('data-idx'));
            syncItemsFromDom();
            state.items[idx].levels.push({ label: '新增档位', score: 0, desc: '' });
            renderItems();
            $('#itemRows .lvl-row[data-idx="' + idx + '"]').show();
        }).on('click', '.btn-del-level', function () {
            var $line = $(this).closest('.lvl-line');
            if ($line.siblings('.lvl-line').length <= 1) {
                toast('至少保留一个档位', 'error');
                return;
            }
            $line.remove();
        });
    }

    function levelLine(lv) {
        var $line = $('<div>').addClass('lvl-line');
        $line.append($('<input>').addClass('form-control input-sm lv-label').attr('placeholder', '档位名称').val(lv.label));
        $line.append($('<input>').addClass('form-control input-sm lv-score').attr('type', 'number').attr('step', '0.5').val(lv.score));
        $line.append($('<input>').addClass('form-control input-sm lv-desc').attr('placeholder', '档位说明（学生可见）').val(lv.desc));
        $line.append($('<button>').addClass('btn btn-xs btn-link btn-del-level').text('移除'));
        return $line;
    }

    function syncItemsFromDom() {
        $('#itemRows tr[data-idx]').each(function () {
            if ($(this).hasClass('lvl-row')) return;
            var idx = num($(this).attr('data-idx'));
            var item = state.items[idx];
            if (!item) return;
            item.name = $(this).find('.it-name').val();
            item.max_score = num($(this).find('.it-max').val(), 10);
            item.weight = num($(this).find('.it-weight').val(), 1);
            var $lvlRow = $('#itemRows .lvl-row[data-idx="' + idx + '"]');
            var levels = [];
            $lvlRow.find('.lvl-line').each(function () {
                levels.push({
                    label: $(this).find('.lv-label').val(),
                    score: num($(this).find('.lv-score').val()),
                    desc: $(this).find('.lv-desc').val()
                });
            });
            if (levels.length) item.levels = levels;
        });
    }

    function saveRubric() {
        if (!state.hid) { toast('请先选择作业', 'error'); return; }
        syncItemsFromDom();
        var payload = {
            hid: state.hid,
            name: $('#rubricName').val(),
            total_score: num($('#rubricTotal').val(), 100),
            description: $('#rubricDesc').val(),
            items: state.items.map(function (it, i) {
                return {
                    item_id: it.item_id,
                    name: it.name,
                    max_score: num(it.max_score, 10),
                    weight: num(it.weight, 1),
                    levels: it.levels || [],
                    sort_no: i
                };
            })
        };
        apiPost('/rubric/teacher/save', payload).then(function (body) {
            state.rubric = body.rubric;
            state.items = (body.items || []).map(function (it) {
                return {
                    item_id: it.item_id, name: it.name, max_score: num(it.max_score),
                    weight: num(it.weight, 1), levels: it.levels || [], sort_no: it.sort_no
                };
            });
            renderItems();
            $('#rubricState').text('已保存，最近更新：' + (state.rubric.updated_at || '')).removeClass('text-warning').addClass('text-success');
            toast('量规已保存');
            loadStudents();
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    function deleteRubric() {
        if (!state.hid || !state.rubric) { toast('当前作业没有已保存的量规', 'error'); return; }
        if (!confirm('删除后该作业的分项评分也会一并删除，确定？')) return;
        apiPost('/rubric/teacher/delete', { hid: state.hid }).then(function () {
            state.rubric = null;
            toast('量规已删除');
            loadDetail();
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    // ==================== 评分 ====================

    function loadStudents() {
        if (!state.hid) return;
        apiGet('/rubric/teacher/students', { hid: state.hid }).then(function (body) {
            state.students = body.students || [];
            state.items = (body.items || []).map(function (it) {
                return {
                    item_id: it.item_id, name: it.name, max_score: num(it.max_score),
                    weight: num(it.weight, 1), levels: it.levels || [], sort_no: it.sort_no
                };
            });
            renderStudents(body.rubric);
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    function renderStudents(rubric) {
        var $body = $('#studentRows').empty();
        if (!rubric) {
            $('#gradeTip').show().text('该作业尚未保存量规，请先在「设计量规」中保存。');
            $('#publishAll').prop('disabled', true);
            return;
        }
        $('#gradeTip').hide();
        $('#publishAll').prop('disabled', false);
        if (!state.students.length) {
            $body.append('<tr><td colspan="8" class="text-muted text-center">该作业暂无学生提交记录</td></tr>');
            return;
        }
        state.students.forEach(function (s) {
            var progress = s.scored + '/' + s.total_items;
            var status = s.checked ? '<span class="label label-success">已发布</span>'
                : (s.complete ? '<span class="label label-info">待发布</span>'
                    : '<span class="label label-default">未完成</span>');
            var $tr = $('<tr>');
            $tr.append($('<td>').text(s.sid));
            $tr.append($('<td>').text(s.name || ''));
            $tr.append($('<td>').text(typeText(s.type)));
            $tr.append($('<td>').text(s.uploadtime || ''));
            $tr.append($('<td>').text(progress));
            $tr.append($('<td>').text(s.checked ? s.score : s.computed + '（预估）'));
            $tr.append($('<td>').html(status));
            $tr.append($('<td>').append($('<button>').addClass('btn btn-xs btn-primary btn-grade').text('批改').attr('data-rid', s.rid)));
            $body.append($tr);
        });
        $body.off('click').on('click', '.btn-grade', function () {
            openGrade(num($(this).attr('data-rid')));
        });
    }

    function openGrade(rid) {
        var student = null;
        state.students.forEach(function (s) { if (s.rid === rid) student = s; });
        if (!student) return;
        state.gradingRid = rid;
        state.gradingStudent = student;
        apiGet('/rubric/teacher/scores', { rid: rid }).then(function (body) {
            var scoreMap = {};
            (body.scores || []).forEach(function (s) { scoreMap[s.item_id] = s; });
            state.gradingScores = scoreMap;
            state.gradingComment = body.comment || '';
            renderGradePanel(body.items || [], scoreMap, body.comment || '');
            $('#gradePanel').show();
            $('html, body').animate({ scrollTop: $('#gradePanel').offset().top - 70 }, 200);
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    function renderGradePanel(items, scoreMap, comment) {
        var s = state.gradingStudent;
        $('#gradeStudent').text((s ? s.name + '（' + s.sid + '）' : '') + ' · ' + (state.homework ? state.homework.name : ''));
        var $body = $('#gradeRows').empty();
        items.forEach(function (item) {
            var saved = scoreMap[item.item_id] || {};
            var $tr = $('<tr>').attr('data-item', item.item_id);
            $tr.append($('<td>').text(item.name).append($('<div>').addClass('text-muted small').text('满分 ' + item.max_score + ' · 权重 ' + item.weight)));
            var $levels = $('<td>');
            (item.levels || []).forEach(function (lv) {
                var active = saved.level_label && saved.level_label === lv.label;
                $levels.append($('<button>')
                    .addClass('btn btn-xs ' + (active ? 'btn-primary' : 'btn-default'))
                    .attr('data-label', lv.label)
                    .attr('data-score', lv.score)
                    .attr('title', lv.desc || '')
                    .text(lv.label + ' ' + lv.score));
                $levels.append(' ');
            });
            $tr.append($levels);
            var $scoreTd = $('<td>');
            var $score = $('<input>').addClass('form-control input-sm g-score').attr('type', 'number')
                .attr('step', '0.5').attr('min', '0').attr('max', item.max_score)
                .val(saved.score == null ? '' : saved.score);
            $scoreTd.append($score);
            $tr.append($scoreTd);
            var $commentTd = $('<td>');
            $commentTd.append($('<input>').addClass('form-control input-sm g-comment')
                .attr('placeholder', '该项扣分说明（可选）')
                .val(saved.comment || ''));
            $tr.append($commentTd);
            $body.append($tr);
        });
        $('#gradeComment').val(comment || '');

        $body.off('click').on('click', '.btn-default, .btn-primary', function () {
            var $btn = $(this);
            var $row = $btn.closest('tr');
            $row.find('.btn').removeClass('btn-primary').addClass('btn-default');
            $btn.removeClass('btn-default').addClass('btn-primary');
            $row.find('.g-score').val($btn.attr('data-score'));
            updatePreview();
        });
        $body.off('input change').on('input change', '.g-score', function () {
            var $row = $(this).closest('tr');
            $row.find('.btn').removeClass('btn-primary').addClass('btn-default');
            updatePreview();
        });
        updatePreview();
    }

    function collectGradeItems() {
        var arr = [];
        $('#gradeRows tr[data-item]').each(function () {
            var $row = $(this);
            var itemId = num($row.attr('data-item'));
            var raw = $row.find('.g-score').val();
            var active = $row.find('.btn-primary').attr('data-label') || '';
            if (raw === '' || raw === null) return;
            arr.push({
                item_id: itemId,
                score: num(raw),
                level_label: active,
                comment: $row.find('.g-comment').val() || ''
            });
        });
        return arr;
    }

    function updatePreview() {
        var scores = {};
        $('#gradeRows tr[data-item]').each(function () {
            var id = num($(this).attr('data-item'));
            var v = $(this).find('.g-score').val();
            if (v !== '') scores[id] = num(v);
        });
        var done = Object.keys(scores).length;
        var total = num($('#rubricTotal').val(), 100);
        var sw = 0, sr = 0;
        state.items.forEach(function (it) {
            var w = num(it.weight, 1) || 1;
            sw += w;
            if (scores[it.item_id] !== undefined) {
                var max = num(it.max_score);
                var v = Math.max(0, Math.min(max, scores[it.item_id]));
                sr += max > 0 ? (v / max) * w : 0;
            }
        });
        var computed = sw > 0 ? Math.round(sr / sw * total) : 0;
        $('#gradePreview').text('已评 ' + done + '/' + state.items.length + ' 项，折算总分 ' + computed + ' / ' + total);
    }

    function saveScore(publish) {
        if (!state.gradingRid) return;
        var items = collectGradeItems();
        var payload = {
            rid: state.gradingRid,
            comment: $('#gradeComment').val(),
            items: items
        };
        apiPost('/rubric/teacher/score', payload).then(function (body) {
            if (!publish) {
                toast('评分已保存（' + body.scored + '/' + body.total_items + ' 项，折算 ' + body.computed + ' 分）');
                loadStudents();
                return;
            }
            return apiPost('/rubric/teacher/publish', { hid: state.hid, rids: [state.gradingRid] })
                .then(function (res) {
                    if (res.published && res.published.length) {
                        alert('已发布：总分 ' + body.computed + ' 分');
                        $('#gradePanel').hide();
                        loadStudents();
                    } else {
                        var reason = res.skipped && res.skipped.length ? res.skipped[0].reason : '存在未评分项';
                        alert('发布失败：' + reason);
                    }
                });
        }).catch(function (e) { alert(e.message); });
    }

    function publishAll() {
        if (!state.hid) return;
        if (!confirm('将把所有评分完成的学生折算成绩发布到成绩表，确定？')) return;
        apiPost('/rubric/teacher/publish', { hid: state.hid }).then(function (res) {
            alert('已发布 ' + (res.published || []).length + ' 份' +
                ((res.skipped || []).length ? '，跳过 ' + res.skipped.length + ' 份（评分未完成）' : ''));
            loadStudents();
        }).catch(function (e) { alert(e.message); });
    }

    // ==================== 分析 ====================

    function loadAnalysis() {
        if (!state.hid) return;
        apiGet('/rubric/teacher/analysis', { hid: state.hid }).then(function (body) {
            if (!body.has_rubric) {
                $('#analysisEmpty').show();
                $('#analysisBody').hide();
                return;
            }
            $('#analysisEmpty').hide();
            $('#analysisBody').show();
            var o = body.overall || {};
            $('#anTotal').text(o.total_students || 0);
            $('#anGraded').text(o.graded_students || 0);
            $('#anAvg').text(o.avg_score || 0);
            $('#anRate').text(((o.avg_score || 0) / (o.total_score || 100) * 100).toFixed(1) + '%');

            var items = body.items || [];
            SetaChart.bar(document.getElementById('itemChart'),
                items.map(function (i) { return i.name; }),
                items.map(function (i) { return i.avg_rate; }),
                { max: 100, color: '#3f6fd1' });

            var dist = body.distribution || [];
            SetaChart.bar(document.getElementById('distChart'),
                dist.map(function (d) { return d.label; }),
                dist.map(function (d) { return d.count; }),
                { color: '#27ae60' });

            var trend = body.trend || [];
            SetaChart.line(document.getElementById('trendChart'),
                trend.map(function (t) { return t.name; }),
                [{ name: '班级平均得分率(%)', values: trend.map(function (t) { return t.avg_rate; }), color: '#f2994a' }],
                { max: 100 });

            var $weak = $('#weakList').empty();
            (body.weak || []).forEach(function (w, i) {
                $weak.append($('<li>').text('第' + (i + 1) + '薄弱：' + w.name + '（平均得分率 ' + w.avg_rate + '%）'));
            });
            if (!(body.weak || []).length) $weak.append('<li class="text-muted">暂无数据</li>');

            var $groups = $('#groupRows').empty();
            (body.groups || []).forEach(function (g) {
                var $tr = $('<tr>');
                $tr.append($('<td>').text(g.gname || '未分组'));
                $tr.append($('<td>').text(g.count));
                $tr.append($('<td>').text(g.avg_score));
                $groups.append($tr);
            });
            if (!(body.groups || []).length) {
                $groups.append('<tr><td colspan="3" class="text-muted">暂无已发布成绩</td></tr>');
            }
        }).catch(function (e) { toast(e.message, 'error'); });
    }

    window.RubricTeacher = { reload: loadDetail };
})();
