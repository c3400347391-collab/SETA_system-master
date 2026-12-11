/**
 * 量规化作业评价 —— 学生端。
 *
 * 展示：总分/等级、逐项得分与档位说明、个人 vs 班级平均雷达图、
 * 同一教学班历次作业得分率趋势。
 *
 * 文件：static/js/rubric-student.js
 * 用途：读取地址栏 hid，拉取本人该次作业的量规评分明细，渲染总分卡（已发布显示最终得分、
 *       未发布显示预估分）、逐项得分表（满分/权重/得分/档位/档位说明/评语）、
 *       能力雷达图（我的得分率 vs 班级平均）、历次作业得分率趋势与总评语。
 * 调用接口：
 *   GET /rubric/student/detail?hid=   评分明细（成功返回 code 0 + body；410/606/600 为错误码）
 * 页面入口：static/student/Homework_result.html?hid=（由 student/Course_Homework_detail.html 的
 *          「查看评分量规与能力画像」按钮进入）
 * 跳转：code 410 → ../common/login/login.html；606「不在该教学班」与其它错误直接替换 #main 内容；
 *       #backLink 由本脚本设为 Course_Homework_detail.html?hid=&clid=&type=（type O 记 1，其余记 0）。
 * 依赖：/js/seta-chart.js 的 SetaChart.radar / SetaChart.line。
 */
(function () {
    'use strict';

    function getQuery(name) {
        var reg = new RegExp('(^|&)' + name + '=([^&]*)(&|$)', 'i');
        var r = window.location.search.substr(1).match(reg);
        return r ? decodeURIComponent(r[2]) : null;
    }

    function esc(s) {
        return String(s == null ? '' : s)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    }

    function apiGet(url, params) {
        var qs = [];
        Object.keys(params || {}).forEach(function (k) {
            if (params[k] !== null && params[k] !== undefined && params[k] !== '') {
                qs.push(encodeURIComponent(k) + '=' + encodeURIComponent(params[k]));
            }
        });
        return fetch(url + (qs.length ? ('?' + qs.join('&')) : ''), { credentials: 'same-origin' })
            .then(function (r) { return r.json(); });
    }

    function failed(res) {
        if (!res || res.code === 0) return false;
        if (res.code === 410) {
            alert('请先登录学生账号');
            location.href = '../common/login/login.html';
        } else if (res.code === 606) {
            $('#main').html('<div class="alert alert-warning">' + esc(res.msg) + '</div>');
        } else {
            $('#main').html('<div class="alert alert-danger">' + esc(res.msg || '加载失败') + '</div>');
        }
        return true;
    }

    function typeText(t) {
        return t === 'O' ? '个人在线作业' : (t === 'F' ? '个人离线作业' : (t === 'G' ? '小组作业' : t));
    }

    $(function () {
        var hid = getQuery('hid');
        if (!hid) {
            $('#main').html('<div class="alert alert-warning">缺少作业参数 hid</div>');
            return;
        }
        apiGet('/rubric/student/detail', { hid: hid }).then(function (res) {
            if (failed(res)) return;
            render(res.body);
        }).catch(function () {
            $('#main').html('<div class="alert alert-danger">网络异常，请稍后重试</div>');
        });
    });

    function render(body) {
        var hw = body.homework || {};
        $('#courseName').text(hw.coname || '');
        $('#hwName').text(hw.name || '');
        $('#hwType').text(typeText(hw.type));
        $('#backLink').attr('href', 'Course_Homework_detail.html?hid=' + hw.hid + '&clid=' + hw.clid + '&type=' + (hw.type === 'O' ? 1 : 0));

        if (!body.rubric) {
            $('#main').html('<div class="alert alert-info">该作业暂未发布量规化评价，请以课程页面显示的总分为准。</div>');
            return;
        }
        var summary = body.summary || {};
        var result = body.result;
        if (!result) {
            $('#summary').html('<div class="alert alert-info">您尚未提交该作业，暂无可展示的评分。</div>');
        } else {
            var published = summary.published;
            var badge = published ? '已发布' : '评分中';
            var cls = published ? 'label-success' : 'label-warning';
            $('#summary').html(
                '<div class="row">' +
                '  <div class="col-sm-4"><div class="score-box"><div class="score-num">' +
                (published ? esc(result.score) : esc(summary.earned)) + '<small>/' + esc(summary.total_score) + '</small></div>' +
                '  <div class="text-muted">' + (published ? '最终得分' : '当前预估分') + '</div></div></div>' +
                '  <div class="col-sm-4"><div class="score-box"><div class="score-num">' + esc(summary.rate) + '<small>%</small></div>' +
                '  <div class="text-muted">得分率</div></div></div>' +
                '  <div class="col-sm-4"><div class="score-box"><span class="label ' + cls + '">' + badge + '</span>' +
                '  <div class="text-muted" style="margin-top:8px">' + (body.shared ? '小组作业：展示组长提交的评分' : ('提交时间：' + esc(result.uploadtime || ''))) + '</div></div></div>' +
                '</div>'
            );
        }

        var items = body.items || [];
        var $rows = $('#itemRows').empty();
        items.forEach(function (it) {
            var $tr = $('<tr>');
            $tr.append($('<td>').text(it.name));
            $tr.append($('<td>').text(it.max_score));
            $tr.append($('<td>').text(it.weight));
            $tr.append($('<td>').html(it.score == null ? '<span class="text-muted">未评分</span>' : ('<strong>' + esc(it.score) + '</strong>')));
            $tr.append($('<td>').text(it.level_label || ''));
            $tr.append($('<td>').text(it.level_desc || ''));
            $tr.append($('<td>').text(it.comment || ''));
            $rows.append($tr);
        });

        var radar = body.radar || { labels: [], mine: [], class_avg: [] };
        SetaChart.radar(document.getElementById('radarChart'), radar.labels, [
            { name: '我的得分率(%)', values: radar.mine, color: '#3f6fd1' },
            { name: '班级平均(%)', values: radar.class_avg, color: '#f2994a' }
        ], {});

        var trend = body.trend || [];
        SetaChart.line(document.getElementById('trendChart'),
            trend.map(function (t) { return t.name; }),
            [{ name: '我的得分率(%)', values: trend.map(function (t) { return t.rate; }), color: '#27ae60' }],
            { max: 100 });

        $('#commentBox').text((result && result.comment) || '暂无总评语');
        $('#metaLine').text('量规：' + (body.rubric.name || '') + ' · 总分 ' + body.rubric.total_score + ' · 评分项 ' + items.length + ' 个');
    }
})();
