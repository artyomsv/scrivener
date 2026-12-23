/* Version 3, "The Guide": one thing at a time.
   G = helpers for all pages of this version: layout, queue, big field, posters, ask line.
   Read DESIGN.md first. Mock only, not product code. */
(function () {
  'use strict';
  var D = window.D, Kit = window.Kit, Mock = window.Mock, esc = Kit.esc, ic = Kit.icon, b = Kit.button;
  var Q = new URLSearchParams(location.search);
  // state of this mock-up that is not in D. It lives until the page is loaded again.
  var G = window.G = { splitDone: false, skipped: {}, later: {}, last: null, copied: {}, lockWhy: '' };

  /* ================= more TEST data for this version ================= */
  D.answers.r6 = {
    statements: [
      { type: 'amount', text: 'Premiums of TEST Person 1 in 1970', value: 'd06.premiums', cite: [1] },
      { type: 'amount', text: 'Premiums of TEST Person 1 in 1969', value: 'd22.premiums', cite: [2] },
      { type: 'explain', text: 'The amount of TEST Person 1 is higher than in 1969. The papers do not say why.' },
      { type: 'unknown', text: 'I do not know the premiums of TEST Person 2 for 1970. There is a paper of 1969, but none of 1970.' }
    ],
    citations: [{ n: 1, kind: 'value', value: 'd06.premiums' }, { n: 2, kind: 'value', value: 'd22.premiums' }], proposals: []
  };

  /* ================= the queue: what is next =================
     queue(): chapters that still need the user, in the order of the specification (P04, block 1).
     Each: {id, title, text, button, href, count}. */
  G.openOwn = function () { return Object.keys(D.own).filter(function (k) { return D.own[k].a === null; }); };
  G.queue = function () {
    var q = [], docs = D.docsToCheck(1970), n = D.toCheck(1970), dup = D.docs.filter(function (d) { return d.duplicate === 'open'; }), miss = D.checklist(1970).MISSING, own = G.openOwn(), g = D.guideCount(), scan = D.uploads[0];
    if (!G.splitDone) q.push({ id: 'split', title: 'Cut one scan into papers', text: scan.name + ' has ' + scan.pages + ' pages. The app found ' + D.splitGroups().length + ' papers in it. You decide if the cuts are right.', button: 'Look at the cuts', href: '#p07/u1', count: 1 });
    if (n) q.push({ id: 'check', title: 'Check ' + Kit.plural(n, 'value'), text: 'A machine read them from ' + Kit.plural(docs.length, 'paper') + '. You see each value beside its paper, one after the other.', button: 'Start with the first', href: '#p06/' + docs[0].id, count: n });
    if (dup.length) q.push({ id: 'duplicate', title: 'Is this paper here twice?', text: dup[0].name + ' looks like ' + D.doc[dup[0].duplicateOf].name + '. It does not count until you decide.', button: 'Compare the two', href: '#p06/' + dup[0].id, count: 1 });
    if (miss.length) q.push({ id: 'missing', title: 'Add ' + Kit.plural(miss.length, 'missing paper'), text: 'They were here in 1969: ' + miss.map(function (m) { return m.en.charAt(0).toLowerCase() + m.en.slice(1) + (m.person ? ' of ' + D.persons[m.person].name : ''); }).join(', ') + '.', button: 'Show the missing papers', href: '#p11/' + miss[0].id, count: miss.length });
    if (own.length) q.push({ id: 'answer', title: 'Answer ' + Kit.plural(own.length, 'question'), text: 'No paper in your vault has the answer. The return needs it.', button: 'Go to the first question', href: '#p12/q.' + own[0], count: own.length });
    q.push({ id: 'fill', title: 'Fill in the return', text: g.ready + ' of ' + g.of + ' fields are ready. The app shows one field after the other, and you type it into ZHprivateTax.', button: 'Open the fill guide', href: '#p12', count: g.of - g.ready });
    q.push({ id: 'freeze', title: 'Freeze the filed copy', text: 'After you filed the return, the app keeps a copy that never changes.', button: 'Freeze the filed copy', href: '#p12-freeze', count: 1 });
    return q;
  };
  // the first chapter that the user did not put aside
  G.next = function () { var q = G.queue(), l = q.filter(function (x) { return !G.skipped[x.id]; }); return l[0] || q[0]; };
  // every single step of 1970, for the thread below the header
  G.yearSteps = function () {
    var out = [{ id: 'split', group: 'Scan to cut', label: 'TEST-Scan-Stapel.pdf', state: G.splitDone ? 'checked' : 'none', href: '#p07/u1' }];
    D.docsOf(1970).filter(D.counts).forEach(function (d) { G.docSteps(d.id).forEach(function (s) { if (s.value) out.push({ id: s.id, doc: d.id, group: D.types[d.type].en + (d.person ? ', ' + D.persons[d.person].name : ''), label: s.label, state: s.state, href: '#p06/' + s.id }); }); });
    D.docsOf(1970).forEach(function (d) { if (d.duplicate) out.push({ id: d.id, group: 'Possible duplicate', label: d.name, state: d.duplicate === 'open' ? 'none' : 'checked', href: '#p06/' + d.id }); });
    D.checklist(1970).MISSING.forEach(function (m) { out.push({ id: m.id, group: 'Missing papers', label: m.en + (m.person ? ', ' + D.persons[m.person].name : ''), state: 'none', href: '#p11/' + m.id }); });
    Object.keys(D.own).forEach(function (k) { out.push({ id: 'q.' + k, group: 'Questions without a paper', label: D.own[k].q, state: D.own[k].a === null ? 'none' : 'checked', href: '#p12/q.' + k }); });
    return out;
  };
  /* steps of one document: easy ones first. The order never changes while you work.
     The details stand first only if type, year or person is open, because a wrong year puts an amount into the wrong return. */
  G.docSteps = function (id) {
    var d = D.doc[id], x = d.details, rank = function (v) { return v.inputs ? 4 : v.why ? 3 : v.differs !== undefined ? 1 : v.main ? 0 : 2; };
    var vals = d.values.filter(function (v) { return !v.dismissed; }).sort(function (a, c) { return rank(a) - rank(c) || a.n - c.n; }).map(function (v) { return { id: v.id, value: v, label: v.en, state: v.state }; });
    var open = Object.keys(x).filter(function (k) { return x[k] !== 'checked'; });
    var det = { id: id + '.details', details: true, label: 'Type, year, person and issuer', state: open.length ? (open.some(function (k) { return x[k] === 'unclear'; }) ? 'unclear' : 'machine') : 'checked' };
    return x.type !== 'checked' || x.year !== 'checked' || x.person !== 'checked' ? [det].concat(vals) : vals.concat([det]);
  };
  G.goOn = function (kind) { return b(kind === 'primary' ? 'Go to the next step' : 'Next step', { href: '#p04', kind: kind || 'secondary' }); };
  // papers that may be here twice do not count. The same line stands on P10, P11 and P12.
  G.dupLine = function (y) {
    var l = D.docs.filter(function (d) { return d.year === y && d.duplicate === 'open'; }), n = l.length;
    return n ? Kit.notice('warning', Kit.plural(n, 'paper') + (n === 1 ? ' is' : ' are') + ' not counted, because you must decide if ' + (n === 1 ? 'it is a duplicate' : 'they are duplicates') + '.', '', { icon: 'duplicate', bar: true, actions: b('Compare the two', { size: 's', href: '#p06/' + l[0].id }) }) : '';
  };

  /* ================= layout =================
     page({kind, where, head, title, titleCls, proof, proofCls, body, dock, ask, below})
     kind 'step': proof on one side, one question on the other. Phone: proof on top (proofLast: below).
     kind 'room': headline column and a wide column for lists and forms.
     kind 'wide': like step, but the question has more room (7 of 12). */
  // the primary button is the last one, so it is always at the right end of the foot
  function primaryLast(html) {
    var t = document.createElement('div'); t.innerHTML = html || ''; var m = [].filter.call(t.children, function (x) { return x.matches('.k-btn-primary') || x.querySelector('.k-btn-primary'); })[0];
    if (m) t.appendChild(m); return t.innerHTML;
  }
  G.page = function (o) {
    var k = o.kind || 'step', locked = Mock.vault.state === 'locked';
    var h1 = '<h1 tabindex="-1"' + (o.titleCls ? ' class="' + o.titleCls + '"' : '') + '>' + (o.titleHtml || esc(o.title)) + '</h1>';
    var foot = o.dock === false && o.ask === false ? '' : '<div class="g-foot">' + (o.ask === false || locked ? '<div class="g-ask g-ask-off"></div>' : G.askLine(o.ask)) + '<div class="g-dock">' + (k === 'room' ? primaryLast(o.dock) : o.dock || '') + '</div></div>';
    if (k === 'room') return '<div class="g-page g-room' + (o.cls ? ' ' + o.cls : '') + '"><div class="g-stage"><section class="g-side"><div>' + (o.where ? G.where(o.where) : '') + h1 + (o.head || '') + '</div></section><section class="g-main">' + o.body + '</section></div>' + foot + '</div>';
    return '<div class="g-page g-' + k + (o.proofLast ? ' g-prooflast' : '') + (o.cls ? ' ' + o.cls : '') + '"><div class="g-stage"><section class="g-proof' + (o.proofCls ? ' ' + o.proofCls : '') + '" aria-label="' + esc(o.proofLabel || 'Beside the question') + '">' + (o.proof || '') + '</section><section class="g-q" data-q>' + (o.before || '') + (o.where ? G.where(o.where, o.step) : '') + h1 + (o.body || '') + '</section></div>' + (o.below || '') + foot + '</div>';
  };
  // where('Childcare statement', 'Step 1 of 4'): the small line over the title. The step text opens the list of all steps.
  G.where = function (html, step) { return '<div class="g-where"><div>' + html + '</div>' + (step ? b(step, { kind: 'quiet', size: 's', panel: 'g-steps', attrs: { 'aria-label': step + '. Show all steps' } }) : '') + '</div>'; };
  // askLine({text, docs}): the line for the analyst. Nothing is sent before the approval.
  G.askLine = function (o) {
    o = typeof o === 'string' ? { text: o } : o || {}; var t = o.text || 'Ask about your papers';
    return '<form class="g-ask" data-g-form="ask" data-docs="' + esc((o.docs || []).join(' ')) + '"><label class="k-sr" for="g-ask">Question to the analyst, an AI</label><span class="k-wrap k-wrap-lead">' + ic('analyst') + '<input class="k-in" id="g-ask" name="q" autocomplete="off" maxlength="4000" placeholder="' + esc(t) + '"></span><button class="g-send" aria-label="Choose papers for this question">' + ic('arrow') + '</button></form>';
  };
  // note(kind, title, text, dock): a screen with one message. kind: empty | reading | proven | locked | open
  G.note = function (poster, title, bodyHtml, dock, o) {
    return G.page(Object.assign({ cls: 'g-low', proof: G.poster(poster), proofCls: 'g-proof-poster', proofLabel: 'Picture', title: title, body: '<div class="g-body k-text">' + bodyHtml + '</div>', dock: dock }, o));
  };
  G.loading = function (title, what) { return G.page({ proof: G.poster('reading'), proofCls: 'g-proof-poster', title: title, body: '<div class="g-body" aria-busy="true">' + Kit.skeleton([{ w: 100, h: 11 }, { w: 82 }, { w: 60 }]) + '<p class="k-st" role="status">' + Kit.work() + esc(what || 'Loading') + '</p></div>', dock: '' }); };
  G.error = function (title, text) { return G.page({ proof: G.poster('empty'), proofCls: 'g-proof-poster', title: title, body: '<div class="g-body">' + Kit.errorPanel(null, text, { actions: ' ' }) + '</div>', dock: b('Try again', { kind: 'primary', act: 'reload' }) }); };

  /* ================= the big field: one value, very large =================
     big({state, label, sub, subLang, word, html, chars, n, srcAct, srcArg, srcLabel, vf, edit}) */
  G.big = function (o) {
    var src = o.n ? '<span class="k-notch">' + (o.srcAct ? '<button type="button" class="k-src" data-act="' + o.srcAct + '" data-arg="' + esc(o.srcArg || '') + '" aria-label="' + esc(o.srcLabel || 'Show the source') + '">' + esc(o.n) + '</button>' : '<span class="k-src">' + esc(o.n) + '</span>') + '</span>' : '';
    return '<div class="g-bigw"><div class="g-big' + (src ? '' : ' g-big-nosrc') + '" data-state="' + o.state + '"' + (o.vf ? ' data-vf="' + esc(o.vf) + '"' : '') + (o.edit ? ' data-edit' : '') + ' style="--n:' + Math.max(4, o.chars || 4) + '"><div class="g-big-l"><span><b' + (o.labelLang ? ' lang="' + o.labelLang + '"' : '') + '>' + esc(o.label) + '</b>' + (o.sub ? '<small lang="' + (o.subLang || 'de') + '">' + esc(o.sub) + '</small>' : '') + '<span class="g-big-s">' + ic('tick') + '<span class="k-vs">' + esc(o.word || Kit.stateWords[o.state] || '') + '</span></span></span></div><div class="g-big-a k-va">' + o.html + '</div>' + src + '</div></div>';
  };
  G.bigValue = function (id, o) {
    var v = D.values[id]; o = o || {}; var t = v.kind === 'money' ? D.fmt(v.amount) : String(v.text);
    return G.big(Object.assign({ vf: id, state: v.state, label: v.en, sub: (v.code ? v.code + ' ' : '') + v.de, html: v.kind === 'money' ? Kit.money(v.amount) : Kit.text(v.text), chars: t.length + (v.kind === 'money' ? 0 : 1), n: v.inputs || v.page ? v.n : 0, srcAct: v.inputs ? 'show-calc' : 'activate', srcArg: id, srcLabel: v.inputs ? v.n + ', show the calculation' : 'Place ' + v.n + ' on page ' + v.page }, o));
  };
  // the field as an input. A form with data-g-form="value" goes around it.
  G.bigInput = function (o) {
    return G.big(Object.assign({ edit: true, html: '<label class="k-sr" for="g-in">' + esc(o.label) + '</label>' + (o.money === false ? '' : '<small>CHF</small>') + '<input id="g-in" name="v" autocomplete="off"' + (o.money === false ? '' : ' inputmode="decimal"') + ' placeholder="' + (o.state === 'unclear' ? '?' : '') + '" value="' + esc(o.value || '') + '" aria-describedby="g-in-h">' }, o));
  };
  // the last answer, still in view, with a way back
  G.lastLine = function () {
    var l = G.last; if (!l) return '';
    return '<div class="g-last" role="status">' + ic('tick') + '<p><b>' + esc(l.label) + '</b> ' + l.html + '<br><span>' + esc(l.word || 'Checked by you') + '</span></p>' + (l.back ? b('Take it back', { kind: 'quiet', size: 's', act: 'g-back', arg: l.back }) : '') + '</div>';
  };

  /* ================= posters: the brand patterns, cropped hard. One on a page. ================= */
  G.poster = function (kind, o) {
    var s = '';
    if (kind === 'empty') s = '<rect class="p-su" width="240" height="320"/><g class="p-da"><path d="M20 60H136.7V143.3H220V260H20Z"/><path d="M153.3 60H220V126.7H153.3Z"/></g>';
    if (kind === 'proven') s = '<rect class="p-or" width="240" height="320"/><path class="p-gr" d="M100 0H120V139H240V159H100Z"/><rect class="p-in" x="120" width="120" height="139"/>';
    if (kind === 'reading') {
      s = '<rect class="p-sk" width="240" height="320"/><g class="p-in">';
      for (var x = 5; x < 240; x += 10) for (var y = 85; y < 320; y += 10) if (!(x > 138 && y < 184)) s += '<circle cx="' + x + '" cy="' + y + '" r="' + Math.min(5.4, .8 + x / 40 + (y > 184 ? (y - 184) / 46 : 0)).toFixed(2) + '"/>';
      s += '<rect x="160" y="80" width="80" height="80"/></g>';
    }
    if (kind === 'locked' || kind === 'open') s = '<rect class="' + (kind === 'open' ? 'p-or' : 'p-bk') + '" width="240" height="320"/><g class="' + (kind === 'open' ? 'p-in2' : 'p-wh') + '"><path d="M42 150V44H198V' + (kind === 'open' ? '96H176V66H64V150Z' : '150H176V66H64V150Z') + '"/><rect y="150" width="240" height="22"/><rect x="87" y="208" width="66" height="66"/></g>';
    return '<svg class="g-poster g-poster-' + kind + '" viewBox="0 0 240 320" preserveAspectRatio="xMidYMid slice" aria-hidden="true">' + s + '</svg>' + ((o || {}).html || '');
  };

  /* ================= links inside one area (years, settings, administration) ================= */
  G.areas = {
    year: [['p10', 'Overview'], ['p11', 'Checklist'], ['p12', 'Fill guide'], ['p13', 'Attachments']],
    years: [['p09', 'All years'], ['p15', 'Compare years']],
    settings: [['p22', 'General'], ['p23', 'Keys'], ['p24', 'Sessions'], ['p25', 'AI'], ['p26', 'Export'], ['p27', 'Account']],
    admin: [['p28', 'Sources'], ['p30', 'Operations']]
  };
  G.areaNav = function (area, now, label) { return '<nav class="g-sub" aria-label="' + esc(label || 'In this area') + '"><ul>' + G.areas[area].map(function (a) { return '<li><a href="#' + a[0] + '"' + (a[0] === now ? ' aria-current="page"' : '') + '>' + esc(a[1]) + '</a></li>'; }).join('') + '</ul></nav>'; };

  /* ================= header, thread, overview menu ================= */
  // thread: {label, items:[{state, now, w, gap}]}. A page can bring its own: Mock.page(id, {thread: fn(ctx)})
  G.yearThread = function (doc, now) {
    var items = G.yearSteps(), done = items.filter(function (i) { return i.state === 'checked'; }).length, was = '';
    items.forEach(function (i) { i.gap = was && was !== i.group; was = i.group; if (doc && i.doc === doc) i.w = 4; if (now && i.id === now) i.now = true; });
    return { label: done + ' of ' + items.length + ' steps for 1970 are done', short: done + ' of ' + items.length, items: items };
  };
  function drawThread(ctx) { // a page may give thread(ctx): an object = its own steps, null = the year, false = no steps here
    var t = ctx.page.thread && !ctx.locked ? ctx.page.thread(ctx) : null; if (t === false) { G.thread = { label: '', items: [] }; return ''; } t = t || G.yearThread(); G.thread = t;
    return '<div class="g-blocks" role="img" aria-label="' + esc(t.label) + '">' + t.items.map(function (i) { return '<i data-s="' + (i.state || 'none') + '"' + (i.now ? ' data-now' : '') + (i.gap ? ' data-gap' : '') + (i.w ? ' style="--w:' + i.w + '"' : '') + '></i>'; }).join('') + '</div>';
  }
  Mock.panelDef('g-steps', function () {
    var t = G.thread, groups = [], by = {};
    t.items.forEach(function (i) { var g = i.group || 'Steps'; if (!by[g]) { by[g] = []; groups.push(g); } by[g].push(i); });
    var now = t.items.filter(function (i) { return i.now; })[0];
    return { title: 'All steps', body: '<p>' + esc(t.label) + '. You can go to each step at any time.</p><div class="g-steps">' + groups.map(function (g) {
      var l = by[g], left = l.filter(function (i) { return i.state !== 'checked'; }).length;
      return Kit.disclosure(g, '<ul>' + l.map(function (i) { return '<li><a href="' + esc(i.href) + '"' + (i.now ? ' aria-current="step"' : '') + '>' + Kit.dot(i.state) + '<span>' + esc(i.label) + '<small>' + (i.now ? 'You are here. ' : '') + esc(i.word || { checked: 'Done', none: 'Open' }[i.state] || Kit.stateWords[i.state]) + '</small></span></a></li>'; }).join('') + '</ul>', { open: now ? now.group === g || (!now.group && g === 'Steps') : groups.length === 1, side: left ? left + ' open' : 'done' });
    }).join('') + '</div>' };
  });

  function menuHtml(locked) {
    var n = G.next(), docs = D.docs.length, g = D.guideCount(), p = D.papersHere(1970), run = D.runs.filter(function (r) { return r.state === 'RUNNING'; }).length, src = D.sources.filter(function (s) { return s.state === 'APPROVED' && s.year === 1970; }).length, t = G.yearThread();
    var L = {
      year: ['This year', [['years', 'p10', 'Year 1970', t.short + ' steps done'], ['', 'p11', 'Checklist', p.here + ' of ' + p.of + ' papers are here'], ['', 'p12', 'Fill guide', g.ready + ' of ' + g.of + ' fields ready']]],
      papers: ['Your papers', [['documents', 'p05', 'Documents', docs + ' papers, ' + D.docsToCheck().length + ' to check'], ['search', 'p08', 'Search', 'Find a word on any page'], ['', 'p09', 'All years', '1968 to 1970']]],
      help: ['Help with questions', [['analyst', 'p16', 'Analyst', run ? Kit.plural(run, 'question') + ' in work' : 'Ask an AI, with sources'], ['questions', 'p18', 'Open questions', Kit.binds['questions-open']() + ' open'], ['sources', 'p19', 'Official sources', src + ' for 1970']]],
      app: ['The app', [['settings', 'p22', 'Settings', 'Keys, sessions, AI, export'], ['activity', 'p21', 'Activity', 'What happened, and when'], ['admin', 'p28', 'Administration', 'Only with a role'], ['', 'p31', 'Privacy', 'What we store']]]
    };
    if (locked) L = { app: ['Open without your key', [['sources', 'p19', 'Official sources', 'No private data'], ['activity', 'p21', 'Activity', 'What happened, and when'], ['settings', 'p22', 'Settings', 'Language, sessions, account'], ['', 'p31', 'Privacy', 'What we store']]] };
    return '<div class="g-menu-in"><header><h2 id="g-menu-t" tabindex="-1">Overview</h2>' + b('Close', { act: 'g-menu-close', icon: 'cross', size: 's' }) + '</header>' +
      (locked ? '<div class="g-menu-next"><p>Your papers are locked. Your key opens them.</p>' + b('Unlock', { kind: 'primary', href: '#p03', icon: 'passkey' }) + '</div>' : '<div class="g-menu-next"><p><span>Next</span><b>' + esc(n.title) + '</b></p>' + b('Go on', { kind: 'primary', href: '#p04' }) + '</div>') +
      '<nav aria-label="All areas">' + Object.keys(L).map(function (k) { return '<section><h3>' + esc(L[k][0]) + '</h3><ul>' + L[k][1].map(function (x) { return '<li><a href="#' + x[1] + '"' + (x[0] ? ' data-nav="' + x[0] + '"' : '') + ((Mock.ctx && (Mock.ctx.id === x[1] || (x[0] && Mock.ctx.page.nav === x[0] && x[0] !== 'years'))) ? ' aria-current="page"' : '') + '><b>' + esc(x[2]) + '</b><span>' + esc(x[3]) + '</span></a></li>'; }).join('') + '</ul></section>'; }).join('') + '</nav>' +
      '<footer>' + (locked ? '' : b('Lock now', { act: 'lock', icon: 'lock' })) + b('Log out', { act: 'logout', kind: 'quiet' }) + '<span class="g-theme">' + Kit.segmented('Colours', [{ value: 'light', label: 'Light' }, { value: 'dark', label: 'Dark' }, { value: 'system', label: 'System' }], { value: Mock.theme || 'system', act: 'theme' }) + '</span></footer></div>';
  }
  function closeMenu() { var m = document.getElementById('g-menu'); if (m && m.open) m.close(); }
  Mock.action('g-menu', function () { var m = document.getElementById('g-menu'); m.innerHTML = menuHtml(Mock.vault.state === 'locked'); m.showModal(); document.getElementById('g-menu-t').focus(); });
  Mock.action('g-menu-close', closeMenu);
  Mock.action('g-later', function (el, id) { G.skipped[id] = true; Mock.go('#p04'); });
  Mock.action('g-unskip', function () { G.skipped = {}; Mock.go('#p04'); });

  var once = Q.has('menu');
  Mock.shell({
    app: function (ctx) {
      var locked = ctx.locked;
      return '<a class="k-skip" href="#main">Skip to the content</a><div class="g-app"><header class="g-head"><a class="g-logo" href="' + (locked ? '#p03' : '#p04') + '" aria-label="Scrivener, go to the next step">' + Kit.logo('symbol') + Kit.logo('lockup') + '</a><button type="button" class="g-menub" data-act="g-menu" aria-haspopup="dialog">' + ic('menu') + '<span>Overview</span></button><p class="g-count" data-g-count></p><div class="g-vault">' + Kit.vault({ look: 'chip' }) + (locked ? '' : '<button type="button" class="g-lock" data-act="lock" aria-label="Lock now" title="Lock now (Ctrl+Shift+L)">' + ic('lock') + '<span>Lock now</span></button>') + '</div></header><div class="g-thread" data-g-thread></div><main id="main" tabindex="-1" data-slot></main><dialog class="g-menu" id="g-menu" aria-labelledby="g-menu-t"></dialog></div>';
    },
    // welcome, set-up, privacy without a login: logo only, no thread, no ask line
    public: function () { return '<a class="k-skip" href="#main">Skip to the content</a><div class="g-app g-app-public"><header class="g-head"><a class="g-logo" href="#p01" aria-label="Scrivener">' + Kit.logo('symbol') + Kit.logo('lockup') + '</a><p class="g-count"></p>' + Kit.link('Privacy', '#p31', { cls: 'g-plink' }) + '</header><main id="main" tabindex="-1" data-slot></main></div>'; },
    update: function (root, ctx) {
      closeMenu();
      var t = root.querySelector('[data-g-thread]'), c = root.querySelector('[data-g-count]');
      if (t) { t.innerHTML = ctx.locked ? '' : drawThread(ctx); t.hidden = !t.innerHTML; }
      if (t && c) c.textContent = ctx.locked ? '' : G.thread.label;
      if (once && t) { once = false; Mock.actions['g-menu'](); }
    }
  });
  document.addEventListener('mock:change', function () { var t = document.querySelector('[data-g-thread]'), c = document.querySelector('[data-g-count]'); if (t && Mock.ctx && !Mock.ctx.locked) { t.innerHTML = drawThread(Mock.ctx); c.textContent = G.thread.label; } });

  /* ================= forms of this version: <form data-g-form="name"> ================= */
  G.forms = {};
  G.form = function (name, fn) { G.forms[name] = fn; };
  document.addEventListener('submit', function (ev) { var n = ev.target.getAttribute('data-g-form'); if (n && G.forms[n]) { ev.preventDefault(); G.forms[n](ev.target, Mock.ctx); } });

  /* ================= ask line: question, then approval, then the run ================= */
  G.form('ask', function (f) {
    var q = f.elements.q.value.trim(); if (!q) return Mock.go('#p16');
    var ids = (f.getAttribute('data-docs') || '').split(' ').filter(Boolean);
    G.askRun(q, ids);
  });
  G.askRun = function (q, ids) {
    var list = (ids && ids.length ? ids : []).map(function (d) { return { doc: d, why: 'on your screen now', on: true }; });
    D.approval.docs.forEach(function (x) { if (!list.some(function (y) { return y.doc === x.doc; })) list.push({ doc: x.doc, why: x.why, on: !ids || !ids.length ? x.on : false }); });
    var was = D.approval; D.approval = Object.assign({}, was, { q: q, docs: list });
    var o = Mock.dialogs['run-approval'](); D.approval = was;
    o.actions = b('Send and start', { kind: 'primary', act: 'g-run', arg: q }) + b('Cancel', { act: 'close', toast: 'Nothing was sent.' });
    Mock.dialog(o);
  };
  Mock.action('g-run', function (el, q) {
    var n = document.querySelectorAll('.k-dlg [data-picker] input:checked'), docs = [].map.call(n, function (i) { return i.getAttribute('data-arg'); });
    if (!docs.length) return Mock.toast('Choose at least one paper.', { bad: true });
    var care = /betreu|child|daycare|kinder/i.test(q);
    D.run.r8 = { id: 'r8', kind: 'question', q: q, year: 1970, at: D.now.date + ', ' + D.now.time, state: 'RUNNING', cost: null, docs: docs, minutes: 0, fresh: true, then: care ? 'ANSWERED' : 'UNKNOWN' };
    D.runs = [D.run.r8].concat(D.runs.filter(function (r) { return r.id !== 'r8'; }));
    if (care) D.answers.r8 = D.answers.r1; else delete D.answers.r8;
    Mock.closeDialog(); Mock.go('#p17/r8');
  });

  // a correction changes the value, never the paper: the page keeps what is printed on it
  var printed = {}, correct0 = D.correct, paper0 = Kit.paper;
  D.correct = function (id, x) { var v = D.values[id]; if (!printed[id]) printed[id] = { amount: v.amount, text: v.text, unclear: v.state === 'unclear' }; correct0(id, x); };
  Kit.paper = function (doc, o) {
    var l = Object.keys(printed).filter(function (id) { return id.split('.')[0] === doc; }), keep = l.map(function (id) { var v = D.values[id], p = printed[id], was = { amount: v.amount, text: v.text, state: v.state }; v.amount = p.amount; v.text = p.text; if (p.unclear) v.state = 'unclear'; return was; });
    var html = paper0(doc, o); l.forEach(function (id, i) { Object.assign(D.values[id], keep[i]); }); return html;
  };
  // a redraw never loses the focus: if the button is gone, the headline has it
  var refresh0 = Mock.refresh; Mock.refresh = function () { var a = document.activeElement, was = a && a.closest && a.closest('.g-page'); refresh0(); if (was && !document.activeElement.closest('.g-page')) { var h = document.querySelector('.g-page h1'); if (h) { h.setAttribute('tabindex', '-1'); h.focus({ preventScroll: true }); } } };
  // the unlock page says why the vault is locked
  var lock0 = Mock.lock; Mock.lock = function () { G.lockWhy = 'You locked it.'; G.last = null; lock0(); };

  // states that every page shares, in this layout
  G.common = function (ctx, what) {
    if (ctx.state === 'loading') return G.loading(ctx.page.title, what);
    if (ctx.state === 'error') return G.error(ctx.page.title);
    if (ctx.state === 'not-found') return G.note('empty', 'This does not exist, or it was deleted.', '<p>The link can be old. All papers that you have are in the list.</p>', b('Open documents', { kind: 'primary', href: '#p05' }));
    return null;
  };
})();
