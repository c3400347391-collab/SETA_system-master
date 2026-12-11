/*!
 * SETA · 软件工程教学辅助系统 — 前端交互增强
 * ---------------------------------------------------------------------------
 * 1. 图标：把页面里失效的 glyphicon / font-awesome 图标替换为内联 SVG
 * 2. 导航：自动高亮当前页面
 * 3. 表格：自动包裹 .table-responsive，避免窄屏溢出
 * 4. 动效：滚动进入视口淡入
 * 5. 工具：SETA.toast / SETA.icon / SETA.escapeHtml
 * 无第三方依赖；若 jQuery 存在也兼容（本文件不依赖 jQuery）。
 *
 * 文件：static/js/seta-ui.js（全站唯一的全局增强脚本，每个页面 <head> 里以 defer 引入一次）
 * 用途：除上面 1~5 外，还统一注入「返回主页」按钮、24 小时作业截止提醒条、
 *       favicon（/img/logo.png）、回到顶部按钮，并提供 $.cookie 兜底与 alert → toast 接管。
 * 调用接口：
 *   GET /student/reminder/list  学生端每页打开 500ms 后 fetch 一次（credentials: same-origin），
 *                                   取响应 body.due_24h（24h 内截止且本人未交的作业：hid/clid/type/name/end_t）；
 *                                   code=410（非学生）或网络异常时静默不显示；/admin/ 开头的管理端页面直接跳过
 *   GET /home                   左下角「返回主页」按钮的 href；由 HomeRedirectController 按 session 身份 302
 *   （图标、表格包裹、导航高亮、toast 等均为纯前端逻辑，不请求后端）
 * 页面入口：51 个页面中 48 个引入——门户 static/index.html、学生端 student 目录各页
 *           （含 student/Homework_result.html）、教师端 teacher 目录各页、static/timetable.html、
 *           公共页 common 目录各页、templates/bbs 与 templates/admin、templates/home 各模板
 *           （页面内以 <script src="/js/seta-ui.js"> 加载）；
 *           未引入的只有 static/BBS/login.html 与 static/common/login.html 两个旧登录页。
 * 跳转：返回主页 → /home → 管理员 /admin/admin_main、教师/助教 /teacher/teacher-center.html、
 *       学生 /student/Course_list.html、游客/未登录 /index.html
 *       提醒条条目 → /student/Course_Homework_detail.html?clid=&hid=&type=
 *       （type 取值 F→0 离线作业、O→1 在线作业、其余→2 小组作业，见 deadlineTypeInt()）
 *       首页 /index.html、/index、/ 不注入「返回主页」按钮，也不请求提醒接口
 */
(function (window, document) {
  'use strict';

  if (window.SETA && window.SETA.__loaded) return;

  /* ---------------------------------------------------------------------
   * 图标库（Feather 风格，24×24 描边）
   * ------------------------------------------------------------------ */
  var ICONS = {
    home: '<path d="M3 9.5 12 3l9 6.5V20a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 20z"/><path d="M9 21.5v-7h6v7"/>',
    mail: '<rect x="2.5" y="4.5" width="19" height="15" rx="2.5"/><path d="m3 7 9 6 9-6"/>',
    message: '<path d="M21 11.5a8.5 8.5 0 0 1-12.3 7.6L3.5 20.5l1.4-5A8.5 8.5 0 1 1 21 11.5Z"/>',
    users: '<path d="M16.5 21v-1.8a4 4 0 0 0-4-4h-6a4 4 0 0 0-4 4V21"/><circle cx="9.5" cy="7.5" r="3.6"/><path d="M21.5 21v-1.8a4 4 0 0 0-3-3.87"/><path d="M15.5 4a3.6 3.6 0 0 1 0 7"/>',
    user: '<path d="M19.5 21v-1.8a4.5 4.5 0 0 0-4.5-4.5H9a4.5 4.5 0 0 0-4.5 4.5V21"/><circle cx="12" cy="7.5" r="4"/>',
    power: '<path d="M18.36 6.64a9 9 0 1 1-12.73 0"/><path d="M12 2v9"/>',
    search: '<circle cx="11" cy="11" r="7.5"/><path d="m20.5 20.5-4.2-4.2"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    minus: '<path d="M5 12h14"/>',
    trash: '<path d="M3.5 6.5h17"/><path d="M18.5 6.5V19a1.5 1.5 0 0 1-1.5 1.5H7A1.5 1.5 0 0 1 5.5 19V6.5"/><path d="M8.5 6.5V4.8A1.8 1.8 0 0 1 10.3 3h3.4a1.8 1.8 0 0 1 1.8 1.8v1.7"/><path d="M10 11v5.5M14 11v5.5"/>',
    edit: '<path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z"/>',
    download: '<path d="M21 15v3.5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V15"/><path d="m7.5 10.5 4.5 4.5 4.5-4.5"/><path d="M12 15V3.5"/>',
    upload: '<path d="M21 15v3.5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V15"/><path d="m7.5 8 4.5-4.5L16.5 8"/><path d="M12 3.5V15"/>',
    file: '<path d="M14 3H6.5A1.5 1.5 0 0 0 5 4.5v15A1.5 1.5 0 0 0 6.5 21h11a1.5 1.5 0 0 0 1.5-1.5V8Z"/><path d="M14 3v5h5"/>',
    folder: '<path d="M21 19.5a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 19.5v-15A1.5 1.5 0 0 1 4.5 3h4.4a1.5 1.5 0 0 1 1.2.6L11.5 5h8a1.5 1.5 0 0 1 1.5 1.5Z"/>',
    image: '<rect x="3" y="3" width="18" height="18" rx="2.5"/><circle cx="8.5" cy="8.5" r="1.6"/><path d="m21 15.5-4.5-4.5L5 21"/>',
    music: '<path d="M9 18V5.5l11-2V16"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="17.5" cy="16" r="2.5"/>',
    film: '<rect x="3" y="3" width="18" height="18" rx="2.5"/><path d="M7.5 3v18M16.5 3v18M3 12h18M3 7.5h4.5M3 16.5h4.5M16.5 7.5H21M16.5 16.5H21"/>',
    grid: '<rect x="3" y="3" width="7.5" height="7.5" rx="1.5"/><rect x="13.5" y="3" width="7.5" height="7.5" rx="1.5"/><rect x="3" y="13.5" width="7.5" height="7.5" rx="1.5"/><rect x="13.5" y="13.5" width="7.5" height="7.5" rx="1.5"/>',
    play: '<path d="M6.5 4.2 19 12 6.5 19.8Z"/>',
    globe: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18"/><path d="M12 3a14 14 0 0 1 0 18 14 14 0 0 1 0-18Z"/>',
    'chevron-right': '<path d="m9 5 7 7-7 7"/>',
    'chevron-left': '<path d="m15 5-7 7 7 7"/>',
    'chevron-down': '<path d="m5 9 7 7 7-7"/>',
    'chevron-up': '<path d="m5 15 7-7 7 7"/>',
    check: '<path d="m20 6.5-11 11-5-5"/>',
    'check-circle': '<path d="M21.5 11.1V12a9.5 9.5 0 1 1-5.6-8.7"/><path d="m21.5 4.5-9.5 9.6-3-3"/>',
    x: '<path d="M18 6 6 18M6 6l12 12"/>',
    'x-circle': '<circle cx="12" cy="12" r="9"/><path d="m15 9-6 6M9 9l6 6"/>',
    alert: '<circle cx="12" cy="12" r="9"/><path d="M12 7.5V13M12 16.5v.1"/>',
    info: '<circle cx="12" cy="12" r="9"/><path d="M12 16.5V11M12 7.5v.1"/>',
    lock: '<rect x="4" y="10.5" width="16" height="10.5" rx="2.5"/><path d="M8 10.5V7a4 4 0 0 1 8 0v3.5"/>',
    calendar: '<rect x="3" y="5" width="18" height="16" rx="2.5"/><path d="M16 3v4M8 3v4M3 10.5h18"/>',
    clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5.2l3.5 2.1"/>',
    star: '<path d="m12 3 2.7 5.9 6.3.8-4.6 4.4 1.2 6.3-5.6-3.1-5.6 3.1 1.2-6.3L3 9.7l6.3-.8Z"/>',
    book: '<path d="M4 19.2A2.2 2.2 0 0 1 6.2 17H20"/><path d="M6.2 3H20v18H6.2A2.2 2.2 0 0 1 4 18.8V4.2A2.2 2.2 0 0 1 6.2 3Z"/>',
    award: '<circle cx="12" cy="8.5" r="5.5"/><path d="m8.2 13.2-1 8 4.8-2.8 4.8 2.8-1-8"/>',
    settings: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-1.8-.3 1.6 1.6 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.6 1.6 0 0 0-1-1.5 1.6 1.6 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.6 1.6 0 0 0 .3-1.8 1.6 1.6 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.6 1.6 0 0 0 1.5-1 1.6 1.6 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.6 1.6 0 0 0 1.8.3H9a1.6 1.6 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 1 1.5 1.6 1.6 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.6 1.6 0 0 0-.3 1.8V9a1.6 1.6 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5 1Z"/>',
    chart: '<path d="M12 20V10M18 20V4M6 20v-4"/>',
    list: '<path d="M8.5 6H21M8.5 12H21M8.5 18H21"/><path d="M3.5 6h.01M3.5 12h.01M3.5 18h.01"/>',
    'arrow-right': '<path d="M4 12h15"/><path d="m13 6 6 6-6 6"/>',
    'arrow-left': '<path d="M20 12H5"/><path d="m11 18-6-6 6-6"/>',
    eye: '<path d="M2 12s3.8-7 10-7 10 7 10 7-3.8 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/>',
    refresh: '<path d="M21 4v6h-6"/><path d="M3 20v-6h6"/><path d="M4.5 9.5A8 8 0 0 1 19 7.5L21 10M3 14l2 2.5a8 8 0 0 0 14.5-2"/>',
    save: '<path d="M19.5 21h-15A1.5 1.5 0 0 1 3 19.5v-15A1.5 1.5 0 0 1 4.5 3H16l5 5v11.5a1.5 1.5 0 0 1-1.5 1.5Z"/><path d="M16.5 21v-7h-9v7"/><path d="M7.5 3v5h7"/>',
    login: '<path d="M15 3h3.5A1.5 1.5 0 0 1 20 4.5v15a1.5 1.5 0 0 1-1.5 1.5H15"/><path d="m10 17 5-5-5-5"/><path d="M15 12H3"/>',
    logout: '<path d="M9 21H5.5A1.5 1.5 0 0 1 4 19.5v-15A1.5 1.5 0 0 1 5.5 3H9"/><path d="m16 17 5-5-5-5"/><path d="M21 12H9"/>',
    external: '<path d="M18 13.5V19a1.5 1.5 0 0 1-1.5 1.5h-12A1.5 1.5 0 0 1 3 19V7a1.5 1.5 0 0 1 1.5-1.5H9"/><path d="M15 3h6v6"/><path d="M10.5 13.5 21 3"/>',
    clipboard: '<path d="M15.5 4H18a1.5 1.5 0 0 1 1.5 1.5v14A1.5 1.5 0 0 1 18 21H6a1.5 1.5 0 0 1-1.5-1.5v-14A1.5 1.5 0 0 1 6 4h2.5"/><rect x="8" y="2.5" width="8" height="3.5" rx="1.2"/>',
    bell: '<path d="M18 8.5a6 6 0 1 0-12 0c0 6.5-2.5 8.5-2.5 8.5h17S18 15 18 8.5"/><path d="M13.7 20.5a2 2 0 0 1-3.4 0"/>',
    send: '<path d="M21.5 2.5 11 13"/><path d="M21.5 2.5 15 21l-4-8-8-4Z"/>',
    tag: '<path d="M20.6 13.4 13.4 20.6a2 2 0 0 1-2.8 0L2.5 12.5V2.5h10l8.1 8.1a2 2 0 0 1 0 2.8Z"/><path d="M7 7h.01"/>',
    menu: '<path d="M3 6h18M3 12h18M3 18h18"/>',
    inbox: '<path d="M21.5 12.5h-6l-1.5 3h-4L8.5 12.5h-6"/><path d="M5.4 5.1 2.5 12.5v6a2 2 0 0 0 2 2h15a2 2 0 0 0 2-2v-6l-2.9-7.4A2 2 0 0 0 16.8 4H7.2a2 2 0 0 0-1.8 1.1Z"/>',
    bookOpen: '<path d="M2.5 3.5h5.5a4 4 0 0 1 4 4V21a3 3 0 0 0-3-3h-6.5Z"/><path d="M21.5 3.5H16a4 4 0 0 0-4 4V21a3 3 0 0 1 3-3h6.5Z"/>',
    layers: '<path d="m12 2.5 9.5 5-9.5 5-9.5-5Z"/><path d="m2.5 12.5 9.5 5 9.5-5"/><path d="m2.5 17.5 9.5 5 9.5-5"/>',
    target: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="5"/><circle cx="12" cy="12" r="1.2"/>',
    shield: '<path d="M12 21s7.5-3.5 7.5-9.5V5.5L12 3 4.5 5.5v6C4.5 17.5 12 21 12 21Z"/>',
    sparkle: '<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6.2 6.2l2.8 2.8M15 15l2.8 2.8M17.8 6.2 15 9M9 15l-2.8 2.8"/>'
  };

  var GLYPH_MAP = {
    home: 'home',
    envelope: 'mail',
    comment: 'message',
    comments: 'message',
    user: 'user',
    'user-circle': 'user',
    off: 'power',
    search: 'search',
    plus: 'plus',
    trash: 'trash',
    edit: 'edit',
    pencil: 'edit',
    download: 'download',
    'download-alt': 'download',
    upload: 'upload',
    file: 'file',
    'folder-open': 'folder',
    'folder-close': 'folder',
    folder: 'folder',
    picture: 'image',
    music: 'music',
    film: 'film',
    'th-large': 'grid',
    th: 'grid',
    'th-list': 'list',
    play: 'play',
    globe: 'globe',
    'chevron-right': 'chevron-right',
    'chevron-left': 'chevron-left',
    'chevron-down': 'chevron-down',
    'chevron-up': 'chevron-up',
    ok: 'check',
    check: 'check',
    unchecked: 'x',
    'ok-sign': 'check-circle',
    'ok-circle': 'check-circle',
    remove: 'x',
    'remove-sign': 'x-circle',
    'minus-sign': 'minus',
    'exclamation-sign': 'alert',
    'warning-sign': 'alert',
    'info-sign': 'info',
    lock: 'lock',
    calendar: 'calendar',
    time: 'clock',
    star: 'star',
    book: 'book',
    education: 'award',
    award: 'award',
    inbox: 'inbox',
    cog: 'settings',
    stats: 'chart',
    list: 'list',
    'list-alt': 'list',
    'arrow-right': 'arrow-right',
    'arrow-left': 'arrow-left',
    'eye-open': 'eye',
    'eye-close': 'eye',
    refresh: 'refresh',
    save: 'save',
    'log-in': 'login',
    'log-out': 'logout',
    'new-window': 'external',
    'share-alt': 'external',
    bell: 'bell',
    send: 'send',
    tag: 'tag',
    clipboard: 'clipboard',
    layers: 'layers',
    target: 'target',
    shield: 'shield',
    'book-open': 'bookOpen',
    'question-sign': 'info',
    'dashboard': 'grid',
    'tower': 'shield'
  };

  var FA_MAP = {
    'clock-o': 'clock',
    commenting: 'message',
    comments: 'message',
    edit: 'edit',
    pencil: 'edit',
    genderless: 'user',
    'user-circle': 'user',
    'user-o': 'user',
    plus: 'plus',
    star: 'star',
    home: 'home',
    envelope: 'mail',
    'envelope-o': 'mail',
    trash: 'trash',
    'trash-o': 'trash',
    search: 'search',
    'chevron-right': 'chevron-right',
    'chevron-left': 'chevron-left',
    download: 'download',
    upload: 'upload',
    file: 'file',
    'file-o': 'file',
    folder: 'folder',
    'folder-open': 'folder',
    picture: 'image',
    image: 'image',
    book: 'book',
    calendar: 'calendar',
    check: 'check',
    times: 'x',
    'arrow-right': 'arrow-right',
    'arrow-left': 'arrow-left',
    send: 'send',
    bell: 'bell',
    book: 'book',
    graduation: 'award',
    'bar-chart': 'chart',
    plus: 'plus',
    'sign-out': 'logout',
    'sign-in': 'login',
    lock: 'lock',
    'eye': 'eye'
  };

  function iconMarkup(name) {
    var body = ICONS[name] || ICONS.sparkle;
    return '<svg class="seta-icon" viewBox="0 0 24 24" aria-hidden="true" focusable="false">' + body + '</svg>';
  }

  window.SETA = window.SETA || {};
  window.SETA.icon = iconMarkup;

  window.SETA.escapeHtml = function (value) {
    return String(value == null ? '' : value)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  };

  /* ---------------------------------------------------------------------
   * 1. 替换图标
   * ------------------------------------------------------------------ */
  function resolveIconName(classList) {
    var i, cls, name;
    for (i = 0; i < classList.length; i++) {
      cls = classList[i];
      if (cls.indexOf('glyphicon-') === 0) {
        name = cls.slice('glyphicon-'.length);
        if (GLYPH_MAP[name]) return GLYPH_MAP[name];
      }
    }
    for (i = 0; i < classList.length; i++) {
      cls = classList[i];
      if (cls.indexOf('fa-') === 0) {
        name = cls.slice(3);
        if (FA_MAP[name]) return FA_MAP[name];
      }
    }
    return null;
  }

  function replaceIcons(root) {
    var nodes, i, el, classes, icon, span;
    nodes = (root || document).querySelectorAll('.glyphicon, [class*=" fa-"], [class^="fa-"], [class*="fa "]');
    if (!nodes.length) return;

    for (i = 0; i < nodes.length; i++) {
      el = nodes[i];
      if (el.getAttribute('data-seta-iconized')) continue;
      if (el.classList.contains('seta-icon')) continue;
      classes = Array.prototype.slice.call(el.classList);
      icon = resolveIconName(classes);
      if (!icon) continue;

      // 清掉图标字体相关的 class，避免 ::before 再次输出字符
      classes.forEach(function (cls) {
        if (cls.indexOf('glyphicon') === 0 || cls === 'fa' || cls.indexOf('fa-') === 0) {
          el.classList.remove(cls);
        }
      });
      el.classList.add('seta-icon-wrap');
      el.setAttribute('data-seta-iconized', icon);

      // 把 SVG 插入为第一个子节点，保留原有的文本 / 子元素（部分旧页面写了自闭合 span）
      if (el.firstChild) {
        el.insertAdjacentHTML('afterbegin', iconMarkup(icon));
      } else {
        el.innerHTML = iconMarkup(icon);
      }
    }
  }

  /* ---------------------------------------------------------------------
   * 2. 导航高亮
   * ------------------------------------------------------------------ */
  function markActiveNav() {
    var path = window.location.pathname.replace(/\\/g, '/');
    var file = path.slice(path.lastIndexOf('/') + 1) || 'index';
    var links = document.querySelectorAll('.navbar-nav > li > a[href]');
    var i, href, li;

    for (i = 0; i < links.length; i++) {
      href = links[i].getAttribute('href') || '';
      if (!href || href.charAt(0) === '#' || href.indexOf('javascript:') === 0) continue;
      href = href.split('?')[0].split('#')[0];
      var target = href.slice(href.lastIndexOf('/') + 1);
      if (target && target === file) {
        li = links[i].parentNode;
        if (li && li.tagName === 'LI') {
          li.classList.add('active');
          if (links[i].getAttribute('aria-current') == null) {
            links[i].setAttribute('aria-current', 'page');
          }
        }
      }
    }
  }

  /* ---------------------------------------------------------------------
   * 3. 表格包裹
   * ------------------------------------------------------------------ */
  function wrapTables() {
    var tables = document.querySelectorAll('table.table');
    var i, t, parent;
    for (i = 0; i < tables.length; i++) {
      t = tables[i];
      parent = t.parentNode;
      if (!parent) continue;
      if (parent.classList && (parent.classList.contains('table-responsive') ||
        parent.classList.contains('seta-card') ||
        parent.classList.contains('seta-table-card'))) continue;
      var wrap = document.createElement('div');
      wrap.className = 'table-responsive';
      parent.insertBefore(wrap, t);
      wrap.appendChild(t);
    }
  }

  /* ---------------------------------------------------------------------
   * 4. 滚动淡入
   * ------------------------------------------------------------------ */
  function initReveal() {
    var nodes = document.querySelectorAll('.seta-reveal');
    if (!nodes.length) return;

    if (!('IntersectionObserver' in window)) {
      Array.prototype.forEach.call(nodes, function (n) { n.classList.add('is-visible'); });
      return;
    }

    var io = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (entry.isIntersecting) {
          entry.target.classList.add('is-visible');
          io.unobserve(entry.target);
        }
      });
    }, { rootMargin: '0px 0px -8% 0px', threshold: 0.06 });

    Array.prototype.forEach.call(nodes, function (n) { io.observe(n); });
  }

  /* ---------------------------------------------------------------------
   * 5. 轻提示
   * ------------------------------------------------------------------ */
  function toast(message, type, duration) {
    var wrap = document.querySelector('.seta-toasts');
    if (!wrap) {
      wrap = document.createElement('div');
      wrap.className = 'seta-toasts';
      wrap.setAttribute('role', 'status');
      wrap.setAttribute('aria-live', 'polite');
      document.body.appendChild(wrap);
    }

    var icons = { success: 'check-circle', danger: 'x-circle', warning: 'alert', info: 'info' };
    var icon = icons[type] || 'info';
    var el = document.createElement('div');
    el.className = 'seta-toast' + (type ? ' seta-toast--' + type : '');
    el.innerHTML = iconMarkup(icon) + '<div>' + window.SETA.escapeHtml(message) + '</div>';
    wrap.appendChild(el);

    var ttl = typeof duration === 'number' ? duration : 3200;
    window.setTimeout(function () {
      el.classList.add('is-leaving');
      window.setTimeout(function () {
        if (el.parentNode) el.parentNode.removeChild(el);
      }, 260);
    }, ttl);
  }

  window.SETA.toast = toast;

  /* ---------------------------------------------------------------------
   * 6. 单选胶囊（:has 兼容）
   * ------------------------------------------------------------------ */
  function initChoices() {
    var labels = document.querySelectorAll('.seta-choice input[type="radio"], .seta-choice input[type="checkbox"]');
    Array.prototype.forEach.call(labels, function (input) {
      var label = input.closest('.seta-choice');
      if (!label) return;
      var sync = function () {
        var group = label.parentNode ? label.parentNode.querySelectorAll('.seta-choice') : [];
        Array.prototype.forEach.call(group, function (g) {
          var i = g.querySelector('input');
          if (i && i.type === 'radio') g.classList.toggle('is-checked', i.checked);
        });
        if (input.type === 'checkbox') label.classList.toggle('is-checked', input.checked);
      };
      input.addEventListener('change', sync);
      sync();
    });
  }

  /* ---------------------------------------------------------------------
   * 7. 回到顶部
   * ------------------------------------------------------------------ */
  function initScrollTop() {
    var btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'seta-top';
    btn.setAttribute('aria-label', '回到顶部');
    btn.innerHTML = iconMarkup('chevron-up');
    document.body.appendChild(btn);

    var onScroll = function () {
      btn.classList.toggle('is-visible', window.pageYOffset > 420);
    };

    btn.addEventListener('click', function () {
      window.scrollTo({ top: 0, behavior: 'smooth' });
    });

    window.addEventListener('scroll', onScroll, { passive: true });
    onScroll();
  }

  /* ---------------------------------------------------------------------
   * 8. 表单：文件大小 / 必填提示（轻量）
   * ------------------------------------------------------------------ */
  function initFormHelpers() {
    Array.prototype.forEach.call(document.querySelectorAll('form'), function (form) {
      if (form.getAttribute('data-seta-novalidate') === '1') return;
      form.addEventListener('submit', function (e) {
        var invalid = form.querySelector('.form-control:invalid');
        if (invalid && invalid.setCustomValidity) {
          // 交给浏览器原生校验
        }
      });
    });
  }

  /* ---------------------------------------------------------------------
   * 9. 站点图标（使用项目 logo 图片 /img/logo.png）
   * ------------------------------------------------------------------ */
  function initFavicon() {
    var old = document.querySelectorAll('link[rel~="icon"], link[rel="shortcut icon"], link[rel*="icon"]');
    Array.prototype.forEach.call(old, function (l) {
      if (l.parentNode) l.parentNode.removeChild(l);
    });
    var link = document.createElement('link');
    link.rel = 'icon';
    link.type = 'image/png';
    link.href = '/img/logo.png';
    document.head.appendChild(link);
  }

  /* ---------------------------------------------------------------------
   * 动态插入的图标（AJAX 渲染的模板）也要替换
   * ------------------------------------------------------------------ */
  function observeIcons() {
    if (!('MutationObserver' in window)) return;
    var timer = null;
    var mo = new MutationObserver(function () {
      if (timer) return;
      timer = window.setTimeout(function () {
        timer = null;
        replaceIcons(document);
      }, 60);
    });
    mo.observe(document.body, { childList: true, subtree: true });
  }

  /* ---------------------------------------------------------------------
   * 兼容层：项目里多处使用 $.cookie，但没有引入 jquery.cookie 插件，
   * 这里提供一份等价的轻量实现（不覆盖已有的 $.cookie）。
   * ------------------------------------------------------------------ */
  (function ($) {
    if (!$ || $.cookie) return;

    $.cookie = function (key, value, options) {
      if (arguments.length > 1 && (value === null || typeof value === 'undefined')) {
        options = $.extend({}, options);
        options.expires = -1;
        value = '';
      }

      if (typeof value !== 'undefined') {
        options = $.extend({}, options);
        if (typeof options.expires === 'number') {
          var days = options.expires;
          var t = options.expires = new Date();
          t.setDate(t.getDate() + days);
        }
        return (document.cookie = [
          encodeURIComponent(key),
          '=',
          options.raw ? String(value) : encodeURIComponent(String(value)),
          options.expires ? '; expires=' + options.expires.toUTCString() : '',
          options.path ? '; path=' + options.path : '; path=/',
          options.domain ? '; domain=' + options.domain : '',
          options.secure ? '; secure' : ''
        ].join(''));
      }

      var decode = options && options.raw ? function (s) { return s; } : decodeURIComponent;
      var pairs = document.cookie.split('; ');
      for (var i = 0, pair; i < pairs.length; i++) {
        pair = pairs[i].split('=');
        if (decode(pair[0]) === key) return decode(pair.slice(1).join('=') || '');
      }
      return null;
    };

    $.removeCookie = function (key, options) {
      $.cookie(key, null, options);
      return true;
    };
  })(window.jQuery);

  /* ---------------------------------------------------------------------
   * 9.1 统一「返回主页」按钮
   *     所有页面都加载本文件，因此这里统一注入，避免逐页改 50 多个 HTML。
   *     目标统一走 /home，由服务端按登录身份决定回到学生/教师/管理首页。
   *     首页（/、/index.html、/index）不注入；按钮 id=seta-home-btn，
   *     样式在 static/css/seta-theme.css 的 .seta-home-btn（左下角固定）。
   * ------------------------------------------------------------------ */
  function initHomeButton() {
    var path = window.location.pathname.replace(/\\/g, '/');
    if (path === '/' || path === '/index.html' || path === '/index') return;
    if (document.getElementById('seta-home-btn')) return;

    var a = document.createElement('a');
    a.id = 'seta-home-btn';
    a.className = 'seta-home-btn';
    a.href = '/home';
    a.setAttribute('aria-label', '返回主页');
    a.innerHTML = iconMarkup('home') + '<span>返回主页</span>';
    document.body.appendChild(a);
  }

  /* ---------------------------------------------------------------------
   * 9.2 作业截止提醒（24 小时内）
   *     后端 /student/reminder/list 返回 due_24h；非学生身份返回 410，
   *     这里静默忽略，所以教师/管理员页面不会出现提醒条。
   *     提醒条插入到 main.seta-main .container 顶部（无 main 时回落到 .container），
   *     关闭后把本次 hid 列表写入 sessionStorage 键 seta-deadline-dismissed，同批次不再弹出。
   *     条目跳 /student/Course_Homework_detail.html?clid=&hid=&type=，样式在 seta-theme.css 的 .seta-deadline-alert。
   * ------------------------------------------------------------------ */
  // type 字段转详情页 type 参数：F=离线作业→0，O=在线作业→1，其余（G 小组作业）→2
  function deadlineTypeInt(type) {
    if (type === 'F') return 0;
    if (type === 'O') return 1;
    return 2;
  }

  function renderDeadlineAlert(items) {
    if (!items || !items.length) return;
    if (document.getElementById('seta-deadline-alert')) return;

    var ids = items.map(function (it) { return it.hid; }).join('-');
    var key = 'seta-deadline-dismissed';
    try {
      if (window.sessionStorage.getItem(key) === ids) return;
    } catch (e) { /* 隐私模式忽略 */ }

    var box = document.createElement('section');
    box.id = 'seta-deadline-alert';
    box.className = 'seta-deadline-alert';
    box.setAttribute('role', 'alert');

    var ico = document.createElement('span');
    ico.className = 'seta-deadline-alert__icon';
    ico.innerHTML = iconMarkup('bell');

    var body = document.createElement('div');
    body.className = 'seta-deadline-alert__body';

    var title = document.createElement('strong');
    title.className = 'seta-deadline-alert__title';
    title.textContent = '作业截止提醒';

    var lead = document.createElement('p');
    lead.className = 'seta-deadline-alert__lead';
    lead.textContent = '你有 ' + items.length + ' 个作业将在 24 小时内截止，请及时提交。';

    var list = document.createElement('ul');
    list.className = 'seta-deadline-alert__list';
    items.slice(0, 3).forEach(function (it) {
      var li = document.createElement('li');
      var link = document.createElement('a');
      link.href = '/student/Course_Homework_detail.html?clid=' + encodeURIComponent(it.clid)
        + '&hid=' + encodeURIComponent(it.hid)
        + '&type=' + deadlineTypeInt(String(it.type));
      link.textContent = it.name;
      var time = document.createElement('span');
      time.className = 'seta-deadline-alert__time';
      time.textContent = '截止 ' + it.end_t;
      li.appendChild(link);
      li.appendChild(time);
      list.appendChild(li);
    });
    if (items.length > 3) {
      var more = document.createElement('li');
      more.className = 'seta-deadline-alert__more';
      more.textContent = '还有 ' + (items.length - 3) + ' 个作业即将截止';
      list.appendChild(more);
    }

    var close = document.createElement('button');
    close.type = 'button';
    close.className = 'seta-deadline-alert__close';
    close.setAttribute('aria-label', '关闭提醒');
    close.innerHTML = '&times;';
    close.addEventListener('click', function () {
      if (box.parentNode) box.parentNode.removeChild(box);
      try { window.sessionStorage.setItem(key, ids); } catch (e) { /* ignore */ }
    });

    body.appendChild(title);
    body.appendChild(lead);
    body.appendChild(list);
    box.appendChild(ico);
    box.appendChild(body);
    box.appendChild(close);

    var host = document.querySelector('main.seta-main .container')
      || document.querySelector('main.seta-main')
      || document.querySelector('.container');
    if (host) {
      host.insertBefore(box, host.firstChild);
    } else {
      document.body.insertBefore(box, document.body.firstChild);
    }
  }

  function initDeadlineReminder() {
    var path = window.location.pathname.replace(/\\/g, '/');
    if (path.indexOf('/admin/') === 0) return;
    if (path === '/' || path === '/index.html' || path === '/index') return;
    if (!window.fetch) return;

    window.setTimeout(function () {
      window.fetch('/student/reminder/list', {
        credentials: 'same-origin',
        headers: { 'Accept': 'application/json' }
      }).then(function (res) {
        return res.ok ? res.json() : null;
      }).then(function (res) {
        if (res && res.code === 0 && res.body) {
          renderDeadlineAlert(res.body.due_24h || []);
        }
      }).catch(function () { /* 未登录/网络异常时静默 */ });
    }, 500);
  }

  /* ---------------------------------------------------------------------
   * 启动
   * ------------------------------------------------------------------ */
  function boot() {
    document.body.classList.add('seta-ready');
    replaceIcons(document);
    markActiveNav();
    wrapTables();
    initReveal();
    initChoices();
    initScrollTop();
    initFormHelpers();
    initFavicon();
    initHomeButton();
    initDeadlineReminder();
    observeIcons();
    document.documentElement.setAttribute('data-seta-ready', '1');
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', boot);
  } else {
    boot();
  }

  window.SETA.__loaded = true;
})(window, document);

/* ==========================================================================
 * 统一提示：把原生 alert() 兜底成主题 toast
 * 说明：各页面历史代码里的 alert(...) 不用改，这里统一接管；
 *       非阻塞、右下角浮出、带图标，和整体风格一致。
 * ========================================================================== */
(function () {
  if (!window.SETA || typeof window.SETA.toast !== 'function') return;
  if (window.__setaAlertPatched) return;
  window.__setaAlertPatched = true;
  window.alert = function (message) {
    var text = (message === null || message === undefined) ? '' : String(message);
    if (!text) return;
    window.SETA.toast(text, 'info', 3600);
  };
})();
