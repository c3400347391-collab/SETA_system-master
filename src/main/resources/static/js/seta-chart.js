/**
 * SETA 轻量图表库（零依赖，纯 Canvas）。
 *
 * 提供雷达图、折线图、柱状图三种图形，用于量规评分模块的
 * 能力画像、历次趋势与分项统计。刻意不引入 ECharts/Chart.js，
 * 避免给老系统增加外部依赖与 CDN 依赖，保证离线可用。
 *
 * 文件：static/js/seta-chart.js（挂载全局 window.SetaChart）
 * 用途：radar(canvas,labels,series,opts) 画能力画像雷达图；line() 画历次成绩趋势；
 *       bar() 画评分项平均分/分数段分布；窗口 resize 时按 150ms 防抖重绘全部 canvas。
 * 调用接口：本文件自身不发任何请求；数据由调用它的页面脚本请求后传入 labels/series/values。
 *       上游数据接口：
 *         GET  /rubric/teacher/analysis?hid=   教师端量规分析（rubric-teacher.js → SetaChart.bar/line）
 *         GET  /rubric/student/detail?hid=     学生端量规结果（rubric-student.js → SetaChart.radar/line）
 * 页面入口：static/teacher/rubric.html（第 351 行引入，配 rubric-teacher.js）
 *           static/student/Homework_result.html（第 192 行引入，配 rubric-student.js）
 * 跳转：无（纯绘图工具，不改变页面地址）
 */
(function (global) {
    'use strict';

    var DPR = global.devicePixelRatio || 1;
    var COLORS = ['#3f6fd1', '#f2994a', '#27ae60', '#eb5757', '#9b51e0'];
    var TEXT = '#444';
    var GRID = '#e3e6ea';

    function prep(canvas) {
        var cssW = canvas.clientWidth || (canvas.parentNode && canvas.parentNode.clientWidth) || 600;
        var cssH = canvas.clientHeight || 260;
        canvas.width = Math.round(cssW * DPR);
        canvas.height = Math.round(cssH * DPR);
        var ctx = canvas.getContext('2d');
        ctx.setTransform(DPR, 0, 0, DPR, 0, 0);
        ctx.clearRect(0, 0, cssW, cssH);
        ctx.font = '12px "Microsoft YaHei", Arial, sans-serif';
        ctx.textBaseline = 'middle';
        return { ctx: ctx, w: cssW, h: cssH };
    }

    function drawLegend(ctx, x, y, series) {
        var cx = x;
        for (var i = 0; i < series.length; i++) {
            ctx.fillStyle = series[i].color || COLORS[i % COLORS.length];
            ctx.fillRect(cx, y - 4, 10, 10);
            ctx.fillStyle = TEXT;
            var label = series[i].name || ('系列' + (i + 1));
            ctx.fillText(label, cx + 14, y + 1);
            cx += 14 + ctx.measureText(label).width + 18;
        }
    }

    function niceMax(v) {
        if (v <= 0) return 10;
        if (v <= 10) return 10;
        if (v <= 20) return 20;
        if (v <= 50) return 50;
        if (v <= 100) return 100;
        return Math.ceil(v / 20) * 20;
    }

    // ==================== 雷达图 ====================
    function radar(canvas, labels, series, opts) {
        opts = opts || {};
        canvas.__setaCfg = { type: 'radar', labels: labels, series: series, opts: opts };
        if (!labels || labels.length < 3) {
            var p0 = prep(canvas);
            p0.ctx.fillStyle = '#999';
            p0.ctx.fillText('至少需要 3 个评分维度才能绘制雷达图', 16, 24);
            return;
        }
        var p = prep(canvas);
        var ctx = p.ctx, w = p.w, h = p.h;
        var cx = w / 2, cy = h / 2 + 6;
        var radius = Math.min(w, h) * 0.32;
        var n = labels.length;
        var max = 100;
        var i, j, a;

        // 网格
        for (var level = 1; level <= 4; level++) {
            var r = radius * level / 4;
            ctx.beginPath();
            for (i = 0; i < n; i++) {
                a = -Math.PI / 2 + i * 2 * Math.PI / n;
                var px = cx + Math.cos(a) * r, py = cy + Math.sin(a) * r;
                if (i === 0) ctx.moveTo(px, py); else ctx.lineTo(px, py);
            }
            ctx.closePath();
            ctx.strokeStyle = GRID;
            ctx.stroke();
        }
        for (i = 0; i < n; i++) {
            a = -Math.PI / 2 + i * 2 * Math.PI / n;
            ctx.beginPath();
            ctx.moveTo(cx, cy);
            ctx.lineTo(cx + Math.cos(a) * radius, cy + Math.sin(a) * radius);
            ctx.strokeStyle = GRID;
            ctx.stroke();
            var lx = cx + Math.cos(a) * (radius + 18);
            var ly = cy + Math.sin(a) * (radius + 18);
            ctx.fillStyle = TEXT;
            ctx.textAlign = Math.abs(Math.cos(a)) < 0.2 ? 'center' : (Math.cos(a) > 0 ? 'left' : 'right');
            ctx.fillText(labels[i], lx, ly);
            ctx.textAlign = 'left';
        }
        ctx.fillStyle = '#999';
        ctx.fillText(String(max), cx + 4, cy - radius - 2);

        // 数据
        for (j = 0; j < series.length; j++) {
            var s = series[j];
            var color = s.color || COLORS[j % COLORS.length];
            ctx.beginPath();
            for (i = 0; i < n; i++) {
                a = -Math.PI / 2 + i * 2 * Math.PI / n;
                var v = Math.max(0, Math.min(max, Number(s.values[i] || 0)));
                var rr = radius * v / max;
                var x = cx + Math.cos(a) * rr, y = cy + Math.sin(a) * rr;
                if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
            }
            ctx.closePath();
            ctx.fillStyle = hexA(color, 0.16);
            ctx.fill();
            ctx.strokeStyle = color;
            ctx.lineWidth = 2;
            ctx.stroke();
            for (i = 0; i < n; i++) {
                a = -Math.PI / 2 + i * 2 * Math.PI / n;
                var vv = Math.max(0, Math.min(max, Number(s.values[i] || 0)));
                var rr2 = radius * vv / max;
                ctx.beginPath();
                ctx.arc(cx + Math.cos(a) * rr2, cy + Math.sin(a) * rr2, 3, 0, Math.PI * 2);
                ctx.fillStyle = color;
                ctx.fill();
            }
        }
        drawLegend(ctx, 14, h - 12, series);
    }

    // ==================== 折线图 ====================
    function line(canvas, labels, series, opts) {
        opts = opts || {};
        canvas.__setaCfg = { type: 'line', labels: labels, series: series, opts: opts };
        var p = prep(canvas), ctx = p.ctx, w = p.w, h = p.h;
        var padL = 40, padR = 16, padT = 18, padB = 34;
        var plotW = w - padL - padR, plotH = h - padT - padB;
        var max = opts.max || 100;
        var n = labels.length;
        if (n === 0) {
            ctx.fillStyle = '#999';
            ctx.fillText('暂无趋势数据', padL, padT + 20);
            return;
        }
        // 网格 + Y 轴
        for (var g = 0; g <= 4; g++) {
            var y = padT + plotH * g / 4;
            ctx.beginPath();
            ctx.moveTo(padL, y);
            ctx.lineTo(w - padR, y);
            ctx.strokeStyle = GRID;
            ctx.stroke();
            ctx.fillStyle = '#888';
            ctx.textAlign = 'right';
            ctx.fillText(String(Math.round(max - max * g / 4)), padL - 6, y);
            ctx.textAlign = 'left';
        }
        var step = n === 1 ? 0 : plotW / (n - 1);
        for (var i = 0; i < n; i++) {
            var x = padL + (n === 1 ? plotW / 2 : step * i);
            ctx.fillStyle = TEXT;
            ctx.textAlign = 'center';
            var label = String(labels[i]);
            if (label.length > 8) label = label.slice(0, 8) + '…';
            ctx.fillText(label, x, padT + plotH + 16);
            ctx.textAlign = 'left';
        }
        // 折线
        for (var j = 0; j < series.length; j++) {
            var s = series[j];
            var color = s.color || COLORS[j % COLORS.length];
            ctx.beginPath();
            for (var k = 0; k < n; k++) {
                var xx = padL + (n === 1 ? plotW / 2 : step * k);
                var val = Math.max(0, Math.min(max, Number(s.values[k] || 0)));
                var yy = padT + plotH - (val / max) * plotH;
                if (k === 0) ctx.moveTo(xx, yy); else ctx.lineTo(xx, yy);
            }
            ctx.strokeStyle = color;
            ctx.lineWidth = 2;
            ctx.stroke();
            for (var q = 0; q < n; q++) {
                var qx = padL + (n === 1 ? plotW / 2 : step * q);
                var qv = Math.max(0, Math.min(max, Number(s.values[q] || 0)));
                var qy = padT + plotH - (qv / max) * plotH;
                ctx.beginPath();
                ctx.arc(qx, qy, 3, 0, Math.PI * 2);
                ctx.fillStyle = color;
                ctx.fill();
                ctx.fillStyle = TEXT;
                ctx.textAlign = 'center';
                ctx.fillText(String(Math.round(qv)), qx, qy - 10);
                ctx.textAlign = 'left';
            }
        }
        drawLegend(ctx, padL, h - 10, series);
    }

    // ==================== 柱状图 ====================
    function bar(canvas, labels, values, opts) {
        opts = opts || {};
        canvas.__setaCfg = { type: 'bar', labels: labels, values: values, opts: opts };
        var p = prep(canvas), ctx = p.ctx, w = p.w, h = p.h;
        var padL = 40, padR = 12, padT = 18, padB = 40;
        var plotW = w - padL - padR, plotH = h - padT - padB;
        var n = labels.length;
        if (n === 0) {
            ctx.fillStyle = '#999';
            ctx.fillText('暂无数据', padL, padT + 20);
            return;
        }
        var max = opts.max || niceMax(Math.max.apply(null, values.map(Number)));
        for (var g = 0; g <= 4; g++) {
            var y = padT + plotH * g / 4;
            ctx.beginPath();
            ctx.moveTo(padL, y);
            ctx.lineTo(w - padR, y);
            ctx.strokeStyle = GRID;
            ctx.stroke();
            ctx.fillStyle = '#888';
            ctx.textAlign = 'right';
            ctx.fillText(String(Math.round(max - max * g / 4)), padL - 6, y);
            ctx.textAlign = 'left';
        }
        var slot = plotW / n;
        var bw = Math.min(46, slot * 0.55);
        for (var i = 0; i < n; i++) {
            var v = Math.max(0, Math.min(max, Number(values[i] || 0)));
            var bh = (v / max) * plotH;
            var x = padL + slot * i + (slot - bw) / 2;
            var yTop = padT + plotH - bh;
            ctx.fillStyle = opts.color || COLORS[0];
            ctx.fillRect(x, yTop, bw, bh);
            ctx.fillStyle = TEXT;
            ctx.textAlign = 'center';
            ctx.fillText(String(Math.round(v * 10) / 10), x + bw / 2, yTop - 9);
            var lab = String(labels[i]);
            if (lab.length > 9) lab = lab.slice(0, 9) + '…';
            ctx.fillText(lab, x + bw / 2, padT + plotH + 16);
            ctx.textAlign = 'left';
        }
    }

    function hexA(hex, alpha) {
        var h = hex.replace('#', '');
        if (h.length === 3) {
            h = h[0] + h[0] + h[1] + h[1] + h[2] + h[2];
        }
        var r = parseInt(h.slice(0, 2), 16);
        var g = parseInt(h.slice(2, 4), 16);
        var b = parseInt(h.slice(4, 6), 16);
        return 'rgba(' + r + ',' + g + ',' + b + ',' + alpha + ')';
    }

    function redraw(canvas) {
        var cfg = canvas.__setaCfg;
        if (!cfg) return;
        if (cfg.type === 'radar') radar(canvas, cfg.labels, cfg.series, cfg.opts);
        else if (cfg.type === 'line') line(canvas, cfg.labels, cfg.series, cfg.opts);
        else if (cfg.type === 'bar') bar(canvas, cfg.labels, cfg.values, cfg.opts);
    }

    var resizeTimer = null;
    global.addEventListener('resize', function () {
        if (resizeTimer) clearTimeout(resizeTimer);
        resizeTimer = setTimeout(function () {
            var canvases = document.querySelectorAll('canvas');
            for (var i = 0; i < canvases.length; i++) redraw(canvases[i]);
        }, 150);
    });

    global.SetaChart = {
        radar: radar,
        line: line,
        bar: bar,
        redraw: redraw,
        colors: COLORS
    };
})(window);
