/* The Desk: frame, navigation, panes. One global, Desk, with the layout functions for all pages.
   Arguments named title, label, sub, text are escaped. Arguments with HTML: meta, actions, tools, body, foot, side, icon, notice, list, main. */
(function () {
  'use strict';
  var E = Kit.esc, ic = Kit.icon, Desk = window.Desk = {};
  var mem = { show: {}, size: {}, scroll: {}, keys: true, hash: '' };
  Desk.mem = mem;

  /* ================= navigation ================= */
  var MAIN = [['home', 'p04', 'Home', 'home'], ['documents', 'p05', 'Documents', 'document'], ['years', 'p09', 'Years', 'year'], ['analyst', 'p16', 'Analyst', 'analyst'], ['questions', 'p18', 'Questions', 'question'], ['sources', 'p19', 'Sources', 'source']];
  var MORE = [['activity', 'p21', 'Activity', 'activity'], ['settings', 'p22', 'Settings', 'settings'], ['admin', 'p28', 'Admin', 'admin']];
  var YEAR = [['p10', 'Overview'], ['p11', 'Checklist'], ['p12', 'Fill guide'], ['p13', 'Attachments']];

  function navLink(n, extra) { return '<li><a class="v1-nl" data-nav="' + n[0] + '" href="#' + n[1] + '">' + ic(n[3]) + '<span>' + E(n[2]) + '</span>' + (extra || '') + '</a></li>'; }
  function count(bind, arg, word) { return '<b class="v1-nc">' + Kit.bind(bind, arg) + ' ' + E(word) + '</b>'; }

  function nav(ctx) {
    if (ctx.locked) return '<nav class="v1-nav" aria-label="Main"><ul>' +
      navLink(['sources', 'p19', 'Sources', 'source']) + navLink(['activity', 'p21', 'Activity', 'activity']) + navLink(['settings', 'p22', 'Settings', 'settings']) + navLink(['privacy', 'p31', 'Privacy', 'privacy']) +
      '<li><button type="button" class="v1-nl" data-act="logout">' + ic('export') + '<span>Log out</span></button></li></ul></nav>';
    return '<nav class="v1-nav" aria-label="Main"><ul>' + navLink(MAIN[0]) + navLink(MAIN[1], count('to-check', '', 'to check')) + navLink(MAIN[2]) +
      '<li class="v1-sub"><span class="v1-sub-y" data-year>1970</span><ul aria-label="Year 1970">' + YEAR.map(function (y) { return '<li><a data-sub="' + y[0] + '" href="#' + y[0] + '">' + y[1] + '</a></li>'; }).join('') + '</ul></li>' +
      navLink(MAIN[3]) + navLink(MAIN[4], count('questions-open', '', 'open')) + navLink(MAIN[5]) + '</ul><ul class="v1-nav2">' + MORE.map(function (n) { return navLink(n); }).join('') + '</ul></nav>';
  }
  function bottom(ctx) {
    var it = function (n) { return '<a data-nav="' + n[0] + '" href="#' + n[1] + '">' + ic(n[3]) + '<span>' + E(n[2]) + '</span></a>'; };
    if (ctx.locked) return '<nav class="v1-tab" aria-label="Main">' + it(['sources', 'p19', 'Sources', 'source']) + it(['activity', 'p21', 'Activity', 'activity']) + it(['settings', 'p22', 'Settings', 'settings']) + it(['privacy', 'p31', 'Privacy', 'privacy']) + '<a href="#p03">' + ic('lock') + '<span>Unlock</span></a></nav>';
    var more = [{ label: 'Search', icon: 'search', href: '#p08' }].concat([MAIN[4], MAIN[5]].concat(MORE).map(function (n) { return { label: n[2], icon: n[3], href: '#' + n[1] }; }), [{ label: 'Log out', icon: 'export', act: 'logout', line: true }]);
    return '<nav class="v1-tab" aria-label="Main">' + it(MAIN[0]) + it(['documents', 'p05', 'Documents', 'document']) + it(MAIN[2]) + it(['analyst', 'p16', 'Ask', 'analyst']) +
      Kit.menu('More', more, { buttonCls: 'v1-more', buttonHtml: ic('menu') + '<span>More</span>' }) + '</nav>';
  }

  Mock.shell({
    app: function (ctx) {
      return '<a class="k-skip" href="#main">Skip to the content</a><div class="v1"' + (ctx.locked ? ' data-locked' : '') + '>' +
        '<header class="v1-side"><a class="v1-logo" href="' + (ctx.locked ? '#p03' : '#p04') + '" aria-label="Scrivener, home">' + Kit.logo('lockup') + Kit.logo('symbol') + '</a>' +
        (ctx.locked ? '' : '<a class="v1-find" href="#p08" data-nav="search">' + ic('search', { size: 's' }) + '<span>Search</span><kbd>Ctrl K</kbd></a>') +
        nav(ctx) + '<div class="v1-vault">' + Kit.vault({ look: 'stack' }) + '</div>' +
        '<div class="v1-chip">' + Kit.vault({ look: 'chip' }) + (ctx.locked ? '' : Kit.iconButton('lock', 'Lock now', { act: 'lock' })) + '</div></header>' +
        '<main class="v1-work" id="main" tabindex="-1" data-slot></main>' +
        '<footer class="v1-keys" aria-label="Keyboard"><div data-keys></div></footer>' + bottom(ctx) + '</div>';
    },
    // P01, P02, P31: no navigation
    'public': function () {
      return '<a class="k-skip" href="#main">Skip to the content</a><div class="v1-pub"><header><a class="v1-logo" href="#p01" aria-label="Scrivener, start">' + Kit.logo('lockup') + '</a><span class="k-row">' + Kit.link('Privacy', '#p31') + Kit.segmented('Language', [{ value: 'en', label: 'English' }, { value: 'de', label: 'Deutsch' }], { value: 'en', act: 'v1-lang' }) + '</span></header><main id="main" tabindex="-1" data-slot></main></div>';
    },
    update: function (root, ctx) {
      var y = Desk.yearOf(ctx), sub = null;
      root.querySelectorAll('[data-sub]').forEach(function (a) { var id = a.getAttribute('data-sub'), on = id === ctx.page.id; a.href = '#' + id + (y === D.year ? '' : '/' + y); if (on) { a.setAttribute('aria-current', 'page'); sub = a; } else a.removeAttribute('aria-current'); });
      var ye = root.querySelector('[data-year]'); if (ye) { root.querySelectorAll('[data-sub]').forEach(function (a) { (a.closest('li') || a).hidden = D.yearInfo(y).support !== 'Full' && a.getAttribute('data-sub') !== 'p10'; }); ye.textContent = y; root.querySelector('.v1-sub ul').setAttribute('aria-label', 'Year ' + y); }
      root.querySelectorAll('[data-nav]').forEach(function (a) { var on = a.getAttribute('aria-current') === 'page'; a.toggleAttribute('data-in', on && !!sub && a.classList.contains('v1-nl')); if (a.hasAttribute('data-in')) a.removeAttribute('aria-current'); });
      var more = root.querySelector('.v1-more'); if (more) more.toggleAttribute('data-in', ['search', 'questions', 'sources', 'activity', 'settings', 'admin'].indexOf(ctx.page.nav) >= 0);
      // nothing is in the vault yet, or nothing is read yet: no counts. An empty vault has no year in the navigation
      var v1 = root.querySelector('.v1'); if (v1) { v1.toggleAttribute('data-empty', /^(empty|loading|preparing)$/.test(ctx.state)); root.querySelectorAll('.v1-nc').forEach(function (n) { n.hidden = /^0\b/.test(n.textContent.trim()); }); v1.toggleAttribute('data-new', ctx.state === 'empty' && ['p04', 'p05', 'p09'].indexOf(ctx.id) >= 0); }
      drawKeys(ctx);
      root.querySelectorAll('.k-tabs [aria-current]').forEach(function (t) { var b = t.parentNode; if (t.offsetLeft + t.offsetWidth > b.offsetLeft + b.clientWidth) b.scrollLeft = t.offsetLeft - b.offsetLeft - 16; });
      // the same page again: the panes keep their scroll place
      if (mem.hash === location.hash.replace(/\/.*/, '')) root.querySelectorAll('[data-scroll]').forEach(function (e) { e.scrollTop = mem.scroll[e.getAttribute('data-scroll')] || 0; }); else mem.scroll = {};
      mem.hash = location.hash.replace(/\/.*/, '');
    }
  });
  // the session was opened at 13:46 and lives 60 minutes: the warning names the same time as the vault
  var warn = Mock.dialogs['lock-warning']; Mock.dialogDef('lock-warning', function (a) { var d = warn(a); if (a === 'total') d.body = d.body.replace('14:07', D.vault.totalEnd); return d; });
  window.addEventListener('hashchange', function () { mem.show = {}; }); // a real change of the page starts with its first pane
  Desk.narrow = function () { return matchMedia('(max-width:49.99rem)').matches; };
  Mock.action('v1-lang', function (e, a) { if (a === 'de') Mock.toast('This mock-up is in English. The app has all texts in both languages.'); });
  document.addEventListener('scroll', function (ev) { var k = ev.target.getAttribute && ev.target.getAttribute('data-scroll'); if (k) mem.scroll[k] = ev.target.scrollTop; }, true);

  Desk.yearOf = function (ctx) { var a = +(ctx.arg || 0); return a >= 1960 && a <= 1970 && ['p10', 'p11', 'p12', 'p13'].indexOf(ctx.id) >= 0 ? a : ctx.id === 'p14' ? 1969 : { 'p10-frozen': 1969, 'p10-archive': 1968 }[ctx.id + '-' + ctx.state] || D.year; };

  /* ---------- keyboard line: a page gives keys: [['Enter', 'Check'], ...]. They show only when the page has panes to use them in. Without own keys the line shows the keys of the frame. ---------- */
  function drawKeys(ctx) {
    var box = document.querySelector('[data-keys]'); if (!box) return;
    var lk = document.querySelector('.c-lk'), go = lk && lk.querySelector('.k-btn-primary'), frame = [['Ctrl K', 'Search'], ['Ctrl Shift L', 'Lock']];
    var k = ctx.locked && lk ? (!go || go.getAttribute('aria-disabled') === 'true' || go.getAttribute('aria-busy') === 'true' ? [] : [['Enter', lk.querySelector('.c-lk-form') ? 'Unlock with the recovery key' : 'Unlock with passkey']]) : !document.querySelector('.v1-panes') || /^(empty|error|loading|not-found|not-supported)$/.test(ctx.state) ? [] : (typeof ctx.page.keys === 'function' ? ctx.page.keys(ctx) : ctx.page.keys) || [];
    var own = k.length > 0; if (!own && !ctx.locked) k = frame;
    var one = function (x) { return '<span>' + x[0].split(' ').map(function (c) { return '<kbd>' + E(c) + '</kbd>'; }).join('') + E(x[1]) + '</span>'; };
    box.innerHTML = mem.keys ? '<p>' + k.map(one).join('') + '</p><p>' + (ctx.locked || !own ? '' : frame.map(one).join('')) + (k.length ? '<button type="button" data-act="v1-keys">Hide keys</button>' : '') + '</p>' : '<p></p><p><button type="button" data-act="v1-keys">Show keys</button></p>';
  }
  Mock.action('v1-keys', function (e, a, ev, ctx) { mem.keys = !mem.keys; drawKeys(ctx); document.querySelector('[data-act="v1-keys"]').focus(); });

  /* ================= page templates ================= */
  // head({title, lang, sub, back:{label, href}, meta, actions, tabs})
  Desk.head = function (o) {
    return '<header class="v1-head' + (o.tabs ? ' v1-head-tabs' : '') + '"><div class="v1-head-r"><div class="v1-head-t">' + (o.back ? '<a class="v1-back-l" href="' + E(o.back.href) + '">' + ic('left', { size: 's' }) + E(o.back.label) + '</a>' : '') +
      '<h1' + (o.lang ? ' lang="' + o.lang + '"' : '') + '>' + E(o.title) + '</h1>' + (o.sub ? '<p class="v1-head-s">' + E(o.sub) + '</p>' : '') + '</div>' + (o.meta ? '<div class="v1-head-m">' + o.meta + '</div>' : '') + (o.actions ? '<div class="v1-head-a">' + o.actions + '</div>' : '') + '</div>' + (o.tabs || '') + '</header>';
  };
  // page({head, notice, body, foot}): head and foot stay, the body holds panes or a sheet
  Desk.page = function (o) { return '<div class="v1-page' + (o.cls ? ' ' + o.cls : '') + '"><div class="v1-top">' + (o.notice || '') + (typeof o.head === 'string' ? o.head : Desk.head(o.head)) + '</div><div class="v1-body">' + o.body + '</div>' + (o.foot ? '<div class="v1-pfoot">' + o.foot + '</div>' : '') + '</div>'; };
  // sheet(html, {narrow, key}): one scrolling surface for a page without panes. Put v1-cols and Desk.block in it.
  Desk.sheet = function (html, o) { o = o || {}; return '<div class="v1-sheet' + (o.cls ? ' ' + o.cls : '') + '" data-scroll="' + E(o.key || 'sheet') + '"><div class="' + (o.narrow ? 'v1-narrow' : 'v1-wide') + '">' + html + '</div></div>'; };
  // block({title, count, link, body, plain}): a part of a sheet with a heading over an ink line
  Desk.block = function (o) { return '<section class="v1-block' + (o.cls ? ' ' + o.cls : '') + '"' + (o.id ? ' id="' + E(o.id) + '"' : '') + '><header><h2>' + E(o.title) + (o.count !== undefined ? ' <span>' + o.count + '</span>' : '') + '</h2>' + (o.link || '') + '</header><div class="v1-block-b">' + o.body + '</div></section>'; };

  // pane({title, count, tools, body, foot, back:'list'|'main', key, flush, cls}): bar, scrolling body, foot
  Desk.pane = function (o) {
    return '<section class="v1-pane v1-pane-' + (o.as || 'main') + (o.cls ? ' ' + o.cls : '') + '" data-pane="' + (o.as || 'main') + '" aria-label="' + E(o.label || o.title) + '">' + (o.title || o.tools ? '<header class="v1-bar">' + (o.back ? Kit.iconButton('back', o.backLabel || 'Back', { act: 'v1-show', arg: o.back, cls: 'v1-bk v1-bk-' + o.back }) : '') +
      '<h2 tabindex="-1">' + E(o.title) + (o.count !== undefined ? ' <span>' + o.count + '</span>' : '') + '</h2>' + (o.tools ? '<div class="v1-bar-t">' + o.tools + '</div>' : '') + (o.close ? Kit.iconButton('cross', 'Close the list', { act: 'v1-show', arg: 'main', cls: 'v1-bk v1-bk-close' }) : '') + '</header>' : '') +
      (o.fixed || '') + '<div class="v1-scroll' + (o.flush ? ' v1-flush' : '') + '" data-scroll="' + E(o.key || o.as || 'main') + '">' + o.body + '</div>' + (o.foot ? '<footer class="v1-foot">' + o.foot + '</footer>' : '') + '</section>';
  };
  /* panes({id, list, main, side, a, c, show, stack}): list | main | side, each a Desk.pane() text or an options object.
     a, c: width of list and side in rem. show: the one pane that a phone shows first. stack: a phone shows main and side together. */
  Desk.panes = function (o) {
    var p = function (x, as) { return x ? typeof x === 'string' ? x : Desk.pane(Object.assign({ as: as }, x)) : ''; }, s = mem.size[o.id] || {}, a = s.a || o.a || 15, c = s.c || o.c || 26;
    var grip = function (w, v, min, max, label) { return '<div class="v1-grip" role="separator" tabindex="0" aria-orientation="vertical" data-grip="' + w + '" aria-label="' + label + '" aria-valuemin="' + min + '" aria-valuemax="' + max + '" aria-valuenow="' + v + '"></div>'; };
    return '<div class="v1-panes" data-panes="' + E(o.id) + '" data-show="' + (mem.show[o.id] || o.show || 'main') + '"' + (o.stack ? ' data-stack' : '') + ' style="--a:' + a + 'rem;--c:' + c + 'rem">' + p(o.list, 'list') + (o.list ? grip('a', a, 11, 24, 'Width of the list') : '') + p(o.main, 'main') + (o.side ? grip('c', c, 20, 46, 'Width of the right part') : '') + p(o.side, 'side') + '</div>';
  };
  Desk.show = function (id, pane) { mem.show[id] = pane; var e = document.querySelector('[data-panes="' + id + '"]'); if (e) e.setAttribute('data-show', pane); };
  // on a narrow screen only one pane is visible: this action changes it
  Mock.action('v1-show', function (e, a) { var p = e.closest('.v1-panes') || document.querySelector('.v1-panes'); if (!p) return; Desk.show(p.getAttribute('data-panes'), a); var h = p.querySelector('[data-pane="' + a + '"] h2'); if (h) h.focus({ preventScroll: true }); if (!matchMedia('(min-width:40rem)').matches) window.scrollTo(0, 0); });
  // is this pane on the screen now?
  Desk.visible = function (as) { var e = document.querySelector('[data-pane="' + as + '"]'); return !!e && e.offsetParent !== null; };

  // rows([{title, sub, lang, icon, side, href | act, arg, current, key}]): the list for a list pane
  Desk.rows = function (items, o) {
    return '<ul class="v1-rows" data-rows' + ((o || {}).label ? ' aria-label="' + E(o.label) + '"' : '') + '>' + items.map(function (x) {
      if (x.group) return '<li class="v1-rows-g">' + E(x.group) + '</li>';
      var at = (x.current ? ' aria-current="true"' : '') + (x.key ? ' data-key="' + E(x.key) + '"' : '') + (x.act ? ' data-act="' + E(x.act) + '" data-arg="' + E(x.arg) + '"' : '') + (x.dialog ? ' data-dialog="' + E(x.dialog) + '"' : '');
      var inn = (x.icon ? '<span class="v1-row-i">' + x.icon + '</span>' : '') + '<span class="v1-row-t"><span' + (x.lang ? ' lang="' + x.lang + '"' : '') + '>' + E(x.title) + '</span>' + (x.sub ? '<small>' + E(x.sub) + '</small>' : '') + '</span>' + (x.side !== undefined ? '<span class="v1-row-s">' + x.side + '</span>' : '');
      return '<li>' + (x.href ? '<a class="v1-row" href="' + E(x.href) + '"' + at + '>' + inn + '</a>' : '<button type="button" class="v1-row"' + at + '>' + inn + '</button>') + '</li>';
    }).join('') + '</ul>';
  };
  // facts([[name, html]]): a dense list of facts
  Desk.facts = function (list) { return '<dl class="v1-facts">' + list.map(function (x) { return '<div><dt>' + E(x[0]) + '</dt><dd>' + x[1] + '</dd></div>'; }).join('') + '</dl>'; };
  Desk.kbd = function (k) { return '<kbd>' + E(k) + '</kbd>'; };

  // tabs of one year, for P10 to P13
  Desk.yearTabs = function (year, id) {
    var i = D.yearInfo(year), s = year === D.year ? '' : '/' + year;
    return Kit.linkTabs('Year ' + year, YEAR.filter(function (y) { return i.support === 'Full' || y[0] === 'p10'; }).map(function (y) { return { label: y[1], href: '#' + y[0] + s, current: y[0] === id, count: y[0] === 'p11' && i.missing ? i.missing + ' missing' : undefined }; }));
  };
  // the year as the title, with its state and a menu for the other years
  Desk.yearHead = function (year, id, o) {
    var i = D.yearInfo(year), st = { DRAFT: 'Draft', READY: 'Ready', FROZEN: 'Filed on ' + i.filedOn }[i.filing] || i.support;
    return Desk.head(Object.assign({ title: String(year), tabs: Desk.yearTabs(year, id), meta: Kit.tag(st, { icon: i.filing === 'FROZEN' ? 'frozen' : 'year' }) + ((o || {}).note ? '<p>' + E(o.note) + '</p>' : '') + (((o || {}).more) || '') }, o));
  };
  // the list pane of settings (P22 to P27) and administration (P28 to P30)
  Desk.settingsList = function (id) { return { title: 'Topics', body: Desk.rows([['p22', 'General', 'household'], ['p23', 'Keys', 'passkey'], ['p24', 'Sessions', 'device'], ['p25', 'AI', 'analyst'], ['p26', 'Export', 'export'], ['p27', 'Account', 'user']].map(function (x) { return { title: x[1], icon: ic(x[2]), href: '#' + x[0], current: x[0] === id }; })), flush: true }; };
  Desk.adminList = function (id) { return { title: 'Topics', body: Desk.rows([['p28', 'Sources', 'source'], ['p30', 'Operations', 'admin']].map(function (x) { return { title: x[1], icon: ic(x[2]), href: '#' + x[0], current: x[0] === id || (id === 'p29' && x[0] === 'p28') }; })), flush: true }; };

  /* ---------- states ---------- */
  Desk.skeleton = function (n, h) { var r = []; for (var i = 0; i < n; i++) r.push({ w: [100, 88, 94, 76][i % 4], h: h || 2.5 }); return '<div role="status" class="k-sr">Loading</div>' + Kit.skeleton(r); };
  // loading({id, title | head, list:'Papers', main:'Values', side:'Sources'}): the panes in grey
  Desk.loading = function (o) {
    var p = function (t, as, n, h) { return t ? { title: t, body: '<div aria-busy="true">' + Desk.skeleton(n, h) + '</div>' } : null; };
    return Desk.page({ head: o.head || { title: o.title }, body: Desk.panes({ id: o.id, a: o.a, c: o.c, show: o.show, list: p(o.list, 'list', 6, 3), main: p(o.main || 'Loading', 'main', 9), side: p(o.side, 'side', 5, 4) }) });
  };

  /* ---------- select something in a list without leaving the page ---------- */
  // select('care'): the address gets the new argument, the page is drawn again, focus and scroll stay
  Desk.select = function (arg, pane) {
    var c = Mock.ctx, h = '#' + c.id + (c.state === 'ready' ? '' : '-' + c.state) + (arg ? '/' + arg : '');
    if (pane) { var p = document.querySelector('.v1-panes'); if (p && !Desk.visible(pane)) { Desk.show(p.getAttribute('data-panes'), pane); mem.jump = pane; } }
    try { history.replaceState(null, '', h); } catch (e) { return Mock.go(h); }
    Mock.refresh();
    if (mem.jump) { var t = document.querySelector('[data-pane="' + mem.jump + '"] h2'); mem.jump = null; if (t) t.focus({ preventScroll: true }); if (!matchMedia('(min-width:40rem)').matches) window.scrollTo(0, 0); }
  };

  /* ================= events of the frame ================= */
  function setGrip(g, rem) {
    var min = +g.getAttribute('aria-valuemin'), max = +g.getAttribute('aria-valuemax'), box = g.parentNode, w = g.getAttribute('data-grip'), id = box.getAttribute('data-panes');
    rem = Math.round(2 * Math.max(min, Math.min(max, rem))) / 2; g.setAttribute('aria-valuenow', rem); box.style.setProperty('--' + w, rem + 'rem'); (mem.size[id] = mem.size[id] || {})[w] = rem;
  }
  document.addEventListener('pointerdown', function (ev) {
    var g = ev.target.closest('.v1-grip'); if (!g) return; ev.preventDefault(); g.focus(); g.setPointerCapture(ev.pointerId);
    var x = ev.clientX, from = +g.getAttribute('aria-valuenow'), px = parseFloat(getComputedStyle(document.documentElement).fontSize), dir = g.getAttribute('data-grip') === 'c' ? -1 : 1;
    function move(e) { setGrip(g, from + dir * (e.clientX - x) / px); }
    function up() { g.removeEventListener('pointermove', move); g.removeEventListener('pointerup', up); }
    g.addEventListener('pointermove', move); g.addEventListener('pointerup', up);
  });
  document.addEventListener('keydown', function (ev) {
    var g = ev.target.closest && ev.target.closest('.v1-grip');
    if (g && /Arrow(Left|Right)/.test(ev.key)) { ev.preventDefault(); ev.stopPropagation(); setGrip(g, +g.getAttribute('aria-valuenow') + (ev.key === 'ArrowRight' ? 1 : -1) * (g.getAttribute('data-grip') === 'c' ? -1 : 1)); return; }
    // arrows move in every list of rows; in a list with data-auto the row is also opened
    var r = ev.target.closest && ev.target.closest('.v1-row,[data-row]');
    if (r && /Arrow(Up|Down)/.test(ev.key) && !ev.ctrlKey) {
      var box = r.closest('[data-rows],table'), all = [].slice.call(box.querySelectorAll('.v1-row,[data-row]')), n = all[all.indexOf(r) + (ev.key === 'ArrowDown' ? 1 : -1)];
      if (n) { ev.preventDefault(); n.focus(); if (box.hasAttribute('data-auto') && Desk.visible('side')) n.click(); }
    }
  }, true);
  // a click anywhere in a table row opens it, if the row has a [data-row] button
  document.addEventListener('click', function (ev) { var tr = ev.target.closest('tr[data-click]'); if (tr && !ev.target.closest('a,button,input,label')) { var b = tr.querySelector('[data-row]'); if (b) { b.focus({ preventScroll: true }); b.click(); } } });

  /* On a narrow screen the sources are not beside the answer: the card opens below its statement. */
  var cite = Mock.actions.cite;
  Mock.action('cite', function (e, a) {
    var card = document.getElementById('cite-' + a), li = e.closest('.k-stm');
    document.querySelectorAll('.k-scard[data-on]').forEach(function (c) { c.removeAttribute('data-on'); });
    if (card && card.offsetParent !== null || !li || !card) { if (card) card.setAttribute('data-on', ''); return cite(e, a); }
    var old = li.querySelector('.v1-inl'), same = old && old.getAttribute('data-n') === a; if (old) { old.remove(); li.querySelectorAll('.k-cite').forEach(function (c) { c.setAttribute('aria-expanded', 'false'); }); } if (same) return;
    e.setAttribute('aria-expanded', 'true'); var c = card.cloneNode(true); c.id = 'inl-' + a; var w = document.createElement('div'); w.className = 'v1-inl'; w.setAttribute('data-n', a); w.appendChild(c); li.appendChild(w); Mock.citeBack = e; c.focus({ preventScroll: true });
  });
})();
