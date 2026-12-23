/* The Desk: the key pages P03, P04, P06, P10, P12, P17. */
(function () {
  'use strict';
  var E = Kit.esc, ic = Kit.icon, B = Kit.button, M = Kit.money, plural = Kit.plural;
  function when(d) { var p = String(d).split(/[., :]+/); return p[2] + p[1] + p[0] + (p[3] || '') + (p[4] || ''); }

  /* ---------- a state of the page that needs other data: change it while the page is open, then put it back ---------- */
  function stage(change) {
    var v = {}, o = JSON.parse(JSON.stringify(D.own)), c = Object.assign({}, D.confirmed);
    Object.keys(D.values).forEach(function (k) { v[k] = Object.assign({}, D.values[k]); });
    change();
    return function () { Object.keys(v).forEach(function (k) { var x = D.values[k]; Object.keys(x).forEach(function (p) { if (!(p in v[k])) delete x[p]; }); Object.assign(x, v[k]); }); D.own = o; D.confirmed = c; };
  }
  function allYes() {
    Object.keys(D.values).forEach(function (k) { var v = D.values[k]; if (D.doc[v.doc].year === 1970 && v.doc !== 'd13' && v.state !== 'checked') { if (v.kind === 'money' && v.amount === null) v.dismissed = true; else { v.state = 'checked'; v.by = 'you'; } } });
    D.own.travel_p1.a = 'Bicycle'; D.own.complete_deductions.a = 'Yes'; D.guide.forEach(function (f) { D.confirmed[f.id] = true; });
  }

  /* ================================================================ P03 Unlock ================================================================ */
  var reason = function (tone, title, text) { return Kit.notice(tone, title, text, { cls: 'c-lk-note' }); };
  Mock.page('p03', {
    render: function (ctx) {
      var s = ctx.state, wait = D.jobs.filter(function (j) { return j.state === 'QUEUED'; }).length;
      if (s === 'after-recovery') return Desk.page({
        head: { title: 'You used your recovery key', sub: 'Your vault is open. Do these three steps now, in this order.', actions: B('Later', { href: '#p04', toast: 'The hint stays in the notice bar.' }) },
        body: Desk.sheet('<ol class="c-after">' + [['Add a passkey for this device', 'Then you open the vault here with a finger, a face or a PIN.', 'Add a passkey'], ['Make a new recovery key', 'The old key was typed. A new one replaces it.', 'Make a new key'], ['Remove passkeys that you no longer have', 'For example of a lost phone.', 'Show my passkeys']].map(function (x, i) {
          return '<li><i aria-hidden="true">' + (i + 1) + '</i><div><h2>' + E(x[0]) + '</h2><p>' + E(x[1]) + '</p></div>' + B(x[2], { kind: i ? 'secondary' : 'primary', href: '#p23' }) + '</li>';
        }).join('') + '</ol>', { narrow: true })
      });
      var note = {
        'window-closed': reason('warning', 'No passkey was used.', 'Try again, or use the recovery key.'), refused: reason('danger', 'This key does not open your vault.', 'Use another passkey, or the recovery key.'),
        'no-prf': reason('warning', 'This passkey cannot open the vault on this device or browser.', 'Use the browser where you made it, or the recovery key.'), 'too-many': reason('danger', 'Too many tries.', 'Wait 4 minutes.'),
        capacity: reason('warning', 'Too many vaults are open at the moment.', 'Try again in a few minutes. Your data is not affected.'), damaged: reason('danger', 'The list of your keys was changed in a wrong way.', 'Your data was not changed. Contact the operator.')
      }[s] || '';
      var why = s === 'ready' && ctx.vault.soft === false ? 'You locked it at ' + D.now.time + '.' : 'Locked after 15 minutes without activity.';
      var main = s === 'working' ? B('Waiting for your device...', { kind: 'primary', busy: true }) : s === 'damaged' ? B('Unlock with passkey', { kind: 'primary', off: 'No button repairs this. The vault stays closed.' }) : s === 'too-many' ? B('Unlock with passkey', { kind: 'primary', off: 'Possible again in 4 minutes.' }) : B(note ? 'Try again with passkey' : 'Unlock with passkey', { kind: 'primary', icon: 'passkey', act: 'unlock' });
      return '<div class="c-lk" data-theme="dark"><div class="c-lk-main"><p class="c-lk-w">' + ic('lock', { size: 'l' }) + '<span>Locked</span></p><h1>Unlock your vault</h1>' +
        (s === 'recovery' ? '<form class="c-lk-form" data-act="c-rec"><p>Type the recovery key from your paper.</p>' + Kit.recoveryInput() + '<div class="k-row">' + B('Unlock with the recovery key', { kind: 'primary', submit: true }) + B('Scan the code', { icon: 'photo', toast: 'The camera would open here.' }) + B('Use a passkey', { kind: 'quiet', href: '#p03' }) + '</div></form>'
          : '<p class="c-lk-why">' + E(why) + '</p>' + note + '<div class="c-lk-go">' + main + (s === 'damaged' ? '' : B('Use the recovery key', { kind: 'quiet', href: '#p03-recovery' })) + '</div>' + (s === 'working' ? '<p class="k-sm k-muted">Your device asks for a finger, a face or a PIN.</p>' : '')) +
        '</div><footer class="c-lk-foot"><div class="c-lk-mins" aria-hidden="true">' + Array(16).join('<i></i>') + '</div><p>An open vault locks 15 minutes after your last action.' + (wait ? ' <b>' + plural(wait, 'task') + (wait === 1 ? ' waits' : ' wait') + ' for unlock.</b>' : '') + '</p><p class="k-row">' + Kit.link('I lost all my keys', '#p27') + '<button type="button" class="k-btn k-btn-quiet k-btn-s" data-act="logout">Log out</button></p></footer></div>';
    },
    mount: function (el, ctx) { if (ctx.state === 'ready' || ctx.locked && ctx.id !== 'p03') setTimeout(function () { var b = el.querySelector('.c-lk [data-act=unlock]'); if (b && !document.querySelector('dialog[open]') && document.hasFocus()) b.focus({ preventScroll: true }); }, 0); }
  });
  Mock.action('c-rec', function () { Mock.vault = Object.assign({}, Mock.vault, { state: 'open', idle: 15, idleEnd: '14:20', soft: false }); Mock.go('#p03-after-recovery'); });

  /* ================================================================ P04 Home ================================================================ */
  function order(noSplit) { // the order of work: the first step that is open is the next step
    var y = D.yearInfo(1970), n = D.toCheck(1970), docs = D.docsToCheck(1970), g = D.guideCount(), l = [], split = D.uploads.filter(function (u) { return u.state === 'SPLIT_REVIEW'; })[0];
    if (split && !noSplit) l.push({ id: 'split', t: 'Split this scan into ' + D.splitGroups().length + ' papers', short: 'Split 1 scan', s: split.name + ' has ' + split.pages + ' pages. The app proposes where to cut. You decide.', b: 'Check the split', href: '#p07/' + split.id });
    if (n) l.push({ id: 'check', t: 'Check ' + plural(n, 'value'), short: 'Check ' + plural(n, 'value'), s: 'They are in ' + plural(docs.length, 'paper') + '. Only values that you checked count in your return.', sub: 'in ' + plural(docs.length, 'paper'), b: 'Check the first paper', href: '#p06/' + docs[0].id });
    if (y.missing) l.push({ id: 'missing', t: 'Add ' + plural(y.missing, 'missing paper'), short: 'Add ' + plural(y.missing, 'missing paper'), s: 'These papers were here last year.', sub: 'they were here last year', b: 'Open the checklist', href: '#p11' });
    l.push({ id: 'guide', t: 'Fill in ZHprivateTax with the fill guide', short: 'Use the fill guide', s: g.ready + ' of ' + g.of + ' fields are ready.', sub: g.ready + ' of ' + g.of + ' fields are ready', b: 'Open the fill guide', href: '#p12' });
    l.push({ id: 'freeze', t: 'Freeze the filed copy', short: 'Freeze the filed copy', s: 'After you filed the return.', sub: 'after you filed the return', b: 'Open the fill guide', href: '#p12' });
    return l;
  }
  function nextStep(noSplit) {
    var l = order(noSplit), f = l[0], art = '';
    if (f.id === 'split') art = '<div class="c-strip" aria-hidden="true">' + D.splitGroups().map(function (g) { return '<div><p>' + (g.from === g.to ? 'Page ' + g.from : 'Pages ' + g.from + ' to ' + g.to) + '</p><div style="--n:' + (g.pages.length - 1) + '">' + g.pages.slice().reverse().map(function (p, i) { return '<div style="--i:' + (g.pages.length - 1 - i) + '">' + Kit.thumb({ title: p.empty ? '' : p.hint, issuer: p.issuer, n: p.n, empty: p.empty }) + '</div>'; }).join('') + '</div></div>'; }).join('<i></i>') + '</div>';
    else if (f.id === 'check') art = '<div class="c-pile" aria-hidden="true">' + D.docsToCheck(1970).slice(0, 3).reverse().map(function (d) { return '<div>' + Kit.paper(d.id, { marks: false }) + '</div>'; }).join('') + '</div>';
    return '<section class="c-next"><div class="c-next-now"><div><h2>' + E(f.t) + '</h2><p>' + E(f.s) + '</p>' + B(f.b, { kind: 'primary', href: f.href, iconAfter: 'arrow' }) + '</div>' + art + '</div><div class="c-next-then"><h3>After this</h3><ol start="2">' + l.slice(1).map(function (x, i) { return '<li><a href="' + x.href + '"><i aria-hidden="true">' + (i + 2) + '</i><span><b>' + E(x.short) + '</b><small>' + E(x.sub || '') + '</small></span></a></li>'; }).join('') + '</ol></div></section>';
  }
  Mock.bind('c-year-bar', function (y) { var all = 0, open = 0; D.docsOf(+y).filter(D.counts).forEach(function (d) { all += D.live(d.id).length; open += D.unchecked(d.id).length; }); return Kit.progress('Values checked', all - open, all, (all - open) + ' of ' + all, { yes: true }); });
  function yearBlock() {
    var i = D.yearInfo(1970), g = D.guideCount();
    return '<div class="v1-pad">' + Kit.bind('c-year-bar', 1970, 'div') + '</div>' + Desk.rows([
      { title: 'Values to check', icon: Kit.dot('machine'), side: '<b>' + i.toCheck + '</b>', href: '#p06' }, { title: 'Papers', icon: ic('checklist', { size: 's' }), side: '<b>' + i.here + ' of ' + i.of + '</b> are here', href: '#p11' },
      { title: 'Fields of the return', icon: ic('guide', { size: 's' }), side: '<b>' + g.ready + ' of ' + g.of + '</b> ready', href: '#p12' }]);
  }
  function lastDocs() {
    return Desk.rows(D.docs.slice().sort(function (a, b) { return when(b.uploaded) > when(a.uploaded) ? 1 : -1; }).slice(0, 5).map(function (d) { return { title: d.name, sub: D.types[d.type].en + ', ' + d.issuer, icon: ic('document'), side: Kit.bind('doc-state', d.id), href: '#p06/' + d.id }; }), { label: 'Last documents' });
  }
  function qRows() { return Desk.rows(D.questions.filter(function (q) { return q.state === 'open'; }).slice(0, 3).map(function (q) { return { title: q.title, sub: 'From ' + (q.from === 'You' ? 'you' : 'the analyst') + ', ' + q.date, icon: ic('question', { size: 's' }), href: '#p18/' + q.id }; })); }

  Mock.page('p04', {
    render: function (ctx) {
      var s = ctx.state, up = B('Upload documents', { panel: 'upload', icon: 'add', kind: s === 'empty' ? 'primary' : 'secondary' }), head = { title: 'Home', meta: '<p>' + E(D.vault.name) + '</p>', actions: s === 'empty' ? '' : up };
      if (s === 'empty') return Desk.page({ head: head, body: Desk.sheet('<section class="c-first"><div><h2>Your vault is empty and only you have the keys.</h2><div class="k-row">' + up + '</div></div><ol>' + [['Upload papers', 'Salary certificates, bank statements, bills. Papers of earlier years help too.'], ['Check what the app read', 'You compare each amount with the paper and say yes.'], ['Use the fill guide', 'It shows for each field of the return what to type and where it comes from.']].map(function (x, i) { return '<li><i aria-hidden="true">' + (i + 1) + '</i><div><b>' + x[0] + '</b><p>' + x[1] + '</p></div></li>'; }).join('') + '</ol></section>' +
        Desk.block({ title: 'Who belongs to your household?', body: '<div class="v1-pad k-row" style="justify-content:space-between"><p class="k-text">Say who lives with you. The app then knows whose paper it reads.</p>' + B('Add persons', { icon: 'household', href: '#p22' }) + '</div>' })) });
      var part = function (o) { // each card has its own state
        if (s === 'loading') o.body = '<div class="v1-pad" aria-busy="true">' + Desk.skeleton(3) + '</div>';
        if (s === 'preparing') o.body = '<p class="v1-pad k-st">' + Kit.work() + 'Your documents are being prepared.</p>';
        if (s === 'error' && o.fails) o.body = '<div class="v1-pad">' + Kit.notice('danger', 'This part cannot be shown.', 'Your documents are not affected.', { actions: B('Try again', { size: 's', act: 'reload' }) }) + '</div>';
        if (s === 'loading' || s === 'preparing') { delete o.count; }
        return Desk.block(o);
      };
      var blank = s === 'loading' || s === 'preparing', soon = s === 'waiting', ups = soon ? D.uploads.filter(function (u) { return u.state !== 'SPLIT_REVIEW'; }) : D.uploads;
      var n = function (st) { return ups.filter(function (u) { return u.state === st; }).length; };
      var top = s === 'loading' ? '<section class="c-next c-next-wait"><div class="v1-pad">' + Desk.skeleton(3, 3.5) + '</div></section>' : s === 'preparing' ? '<section class="c-next c-next-wait"><p class="v1-pad k-st k-lg">' + Kit.work() + 'Your documents are being prepared.</p></section>' : nextStep(soon);
      return Desk.page({
        head: head, notice: soon ? Kit.notice('info', '2 files wait in the queue.', 'They continue only while your vault is open (until ' + ctx.vault.totalEnd + ').', { bar: true, icon: 'clock' }) : '',
        body: Desk.sheet(top + '<div class="v1-cols"><div>' +
          part({ title: 'Work in progress', link: Kit.link('Show all', '#p05'), body: '<p class="v1-pad k-sm c-sum"><b>' + [n('READING') + ' is read now', n('STORED') + ' waits', n('FAILED') + ' failed'].concat(n('SPLIT_REVIEW') ? [n('SPLIT_REVIEW') + ' needs your decision'] : []).join(', ') + '.</b> ' + E(D.uploadEstimate) + '.</p><div class="c-ups">' + Kit.uploadRows(ups) + '</div>', fails: true }) +
          part({ title: 'Last documents', link: Kit.link('All documents', '#p05'), body: lastDocs() }) + '</div><div>' +
          part({ title: '1970', count: blank ? undefined : 'Draft', link: Kit.link('Open the year', '#p10'), body: yearBlock(), cls: 'c-year' }) +
          part({ title: 'Open questions', count: Kit.bind('questions-open'), link: Kit.link('All', '#p18'), body: qRows() }) +
          (soon ? part({ title: 'AI cost', link: Kit.link('AI settings', '#p25'), body: '<div class="v1-pad">' + Kit.costMeter(D.budget80) + '</div>' }) : '') + '</div></div>')
      });
    }
  });

  /* ================================================================ P06 Document ================================================================ */
  var ui06 = { filter: 'open', both: false, doc: null };
  function doc06(ctx) {
    if (ctx.arg && D.doc[ctx.arg]) return D.doc[ctx.arg];
    return D.doc[{ duplicate: 'd13', 'all-checked': 'd02', 'no-consent': 'd28', 'no-values': 'd28' }[ctx.state] || (D.docsToCheck()[0] || D.docs[0]).id];
  }
  Mock.bind('c-doc-bar', function (id) { var all = D.live(id).length, ok = all - D.unchecked(id).length; return all ? Kit.progress('Checked', ok, all, ok + ' of ' + all + ' values checked', { yes: true }) : 'No values'; });
  Mock.bind('c-doc-n', function (id) { var n = D.unchecked(id).length; return n ? String(n) : D.doc[id].values.some(function (v) { return v.state === 'checked'; }) ? '<span class="k-sr">Checked</span>' + Kit.dot('checked') : '<span class="k-sr">No values</span><span aria-hidden="true">0</span>'; });
  function tray(cur) {
    var l = D.docsToCheck(); if (cur && l.indexOf(cur) < 0) l = [cur].concat(l);
    return { title: 'To check', count: Kit.bind('to-check'), close: true, flush: true, body: Desk.rows(l.map(function (d) {
      return { title: d.name.replace(/^TEST-/, 'TEST-\u200b').replace(/\.pdf$/, ''), sub: d.issuer + (d.year ? ', ' + d.year : ''), side: Kit.bind('c-doc-n', d.id), href: '#p06/' + d.id, current: d === cur };
    }), { label: 'Papers with values to check' }) + '<p class="v1-pad k-sm">' + Kit.link('All documents', '#p05') + '</p>' };
  }
  function details(d) {
    var T = { type: ['Type', Kit.typeName(d.type)], year: ['Year', Kit.text(d.year)], person: ['Person', Kit.person(d.person)], issuer: ['Issuer', E(d.issuer)] };
    return '<dl class="c-det">' + Object.keys(T).map(function (k) {
      var s = d.details[k]; return '<div data-s="' + s + '"><dt>' + T[k][0] + '</dt><dd><b>' + T[k][1] + '</b>' + Kit.valueState(s, { checked: 'Checked', machine: 'Read by machine', unclear: 'Unclear' }[s]) + '</dd><dd>' + (s === 'machine' ? B('Check', { size: 's', act: 'c-detail', arg: d.id + ':' + k, attrs: { 'aria-label': 'Check: ' + T[k][0] } }) : s === 'unclear' ? B('Enter', { size: 's', panel: 'details', arg: d.id, attrs: { 'aria-label': 'Enter: ' + T[k][0] } }) : '') + '</dd></div>';
    }).join('') + '</dl>';
  }
  function values06(d) {
    var none = !d.values.length, open = D.unchecked(d.id).length;
    return '<div data-c-list>' + (ui06.filter === 'open' && !open && !none ? '' : Kit.valueList(d.id, { filter: ui06.filter, compact: true })) + '</div><div data-c-done' + (open || none ? ' hidden' : '') + '>' + done06(d) + '</div>';
  }
  function done06(d) { var n = D.nextDoc(d.id); return Kit.notice('checked', 'All values are checked.', n ? 'The next paper is ' + n.name + '.' : 'No other paper waits.', { actions: n ? B('Next document to check', { kind: 'primary', size: 's', href: '#p06/' + n.id }) : B('Open the fill guide', { kind: 'primary', size: 's', href: '#p12' }) }); }
  function act06(id) { // the bar at the bottom of a phone
    var v = D.values[id]; if (!v) return '';
    return '<p><b>' + E(v.en) + '</b><span>' + (v.kind === 'money' ? M(v.amount) : Kit.text(v.text)) + '</span></p>' + (v.state === 'checked' ? '<p>' + Kit.valueState('checked') + '</p>' : v.inputs ? B('Confirm', { kind: 'primary', act: 'check', arg: id }) + B('Calculation', { act: 'show-calc', arg: id }) : v.amount === null ? B('Enter the amount', { kind: 'primary', act: 'correct', arg: id }) + B('Not a value', { act: 'dismiss', arg: id }) : B('Check', { kind: 'primary', act: 'check', arg: id }) + B('Correct', { act: 'correct', arg: id }));
  }
  function first06(d) { var l = d.values.filter(function (v) { return v.state !== 'checked' && !v.dismissed; }), r = { unclear: 0, machine: 1, calculated: 2 }; l.sort(function (a, b) { return r[a.state] - r[b.state] || (b.main ? 1 : 0) - (a.main ? 1 : 0) || a.n - b.n; }); return (l[0] || d.values[0] || {}).id; }

  Mock.page('p06', {
    keys: function () { return document.querySelector('[data-vlist] [data-vi]') ? [['↑ ↓', 'Move'], ['Enter', 'Check'], ['E', 'Correct'], ['D', 'Not a value'], ['H', 'History'], ['Esc', 'Leave the field']] : []; },
    render: function (ctx) {
      var s = ctx.state, back = { label: 'Documents', href: '#p05' }, trayBtn = B('To check', { size: 's', act: 'v1-show', arg: 'list', cls: 'c-tray' });
      if (s === 'loading') return Desk.loading({ id: 'p06', head: { title: 'Document', back: back }, a: 14, c: 28, list: 'To check', main: 'Page', side: 'Values' });
      var up = { reading: D.uploads[1], failed: D.uploads[3], blocked: D.uploadBlocked }[s];
      if (up) { // a file that is not a document yet
        var side = s === 'reading' ? '<p>' + Kit.jobState('RUNNING', { mins: 1 }) + '</p><p class="k-sm k-muted">The values come after this. You can leave this page.</p>' + B('Cancel', { size: 's', toast: 'Reading is stopped. The file stays stored.' })
          : s === 'failed' ? Kit.notice('danger', 'Reading failed.', D.failures[up.code][0]) + '<div class="k-row">' + B('Read again', { kind: 'primary', toast: 'The app reads the file again.' }) + B('Add a value', { panel: 'c-add', arg: 'd28' }) + '</div>' : Kit.notice('danger', 'Virus found.', 'The file can only be deleted. It is not shown and cannot be downloaded.') + '<div class="k-row">' + B('Delete', { kind: 'danger', dialog: 'delete-upload', arg: up.id }) + '</div>';
        var left = s === 'reading' ? ['The page images are not ready.', 'The original is stored safely.', B('Download original', { act: 'download', arg: up.name })] : s === 'failed' ? ['There is no page image.', 'The original is safe.', B('Download original', { act: 'download', arg: up.name })] : ['This file is not shown.', 'No image and no download, because a virus was found.', ''];
        return Desk.page({ head: { title: up.name, back: back, meta: '<p>' + E(up.size) + ', sent ' + E(up.at) + '</p>', actions: trayBtn }, body: Desk.panes({ id: 'p06', stack: true, a: 14, c: 28, list: tray(null), main: { label: 'Page', cls: 'c-void', body: Kit.emptyState(left[0], left[1], left[2]) }, side: { title: 'Values', body: '<div class="k-stack">' + side + '</div>' } }) });
      }
      var d = doc06(ctx); if (ui06.doc !== d.id) { ui06 = { filter: D.unchecked(d.id).length ? 'open' : 'all', both: false, doc: d.id }; }
      if (s === 'not-found' || (ctx.arg && !D.doc[ctx.arg])) return Desk.page({ head: { title: 'Document', back: back }, body: Desk.sheet(Kit.emptyState('This does not exist, or it was deleted.', '', B('Go to the documents', { kind: 'primary', href: '#p05' })), { narrow: true }) });
      var o = D.doc[d.duplicateOf], n = D.nextDoc(d.id), first = first06(d), bar = '';
      if (d.duplicate === 'open') bar = Kit.notice('warning', 'This may be the same paper as ' + o.name + '.', d.duplicateWhy.charAt(0).toUpperCase() + d.duplicateWhy.slice(1) + '. Until you decide, this paper does not count in the year.', { actions: B(ui06.both ? 'Show one' : 'Show both', { size: 's', act: 'c-both' }) + B('Same paper', { size: 's', act: 'c-dup', arg: d.id + ':same' }) + B('Not a duplicate', { size: 's', act: 'c-dup', arg: d.id + ':no' }) });
      if (d.duplicate === 'same') bar = Kit.notice('info', 'You said that this is the same paper as ' + o.name + '.', 'It does not count in the year.', { actions: B('Delete this copy', { size: 's', dialog: 'delete-document', arg: d.id }) + B('Decide again', { size: 's', kind: 'quiet', act: 'c-dup', arg: d.id + ':open' }) });
      var main = s === 'error' ? { title: 'Page', body: Kit.notice('danger', 'This page cannot be shown.', 'The values work. Download the original, or try again.', { actions: B('Try again', { size: 's', act: 'reload' }) + B('Download original', { size: 's', act: 'download', arg: d.name }) }) }
        : ui06.both ? { title: 'Two papers', flush: true, tools: B('Show one', { size: 's', act: 'c-both' }), body: '<div class="c-two">' + [o, d].map(function (x) { return '<div><h3>' + Kit.link(x.name, '#p06/' + x.id) + '</h3><p class="k-sm k-muted">Stored on ' + x.uploaded + '</p>' + Kit.paper(x.id, { marks: false }) + '</div>'; }).join('') + '</div>' }
          : { label: 'Page', flush: true, cls: 'c-view', body: Kit.pageViewer(d.id, { active: first, page: first ? D.values[first].page || 1 : 1 }) };
      var part = s === 'no-consent' ? Kit.notice('info', 'The text is read.', 'Values are read only with your AI consent.', { actions: B('Add consent', { size: 's', kind: 'primary', dialog: 'ai-consent-read' }) + B('Add values by hand', { size: 's', panel: 'c-add', arg: d.id }) })
        : !d.values.length ? Kit.notice('info', 'No values were found.', 'The text of this paper is read and you can search it.', { actions: B('Add a value', { size: 's', kind: 'primary', panel: 'c-add', arg: d.id }) }) : values06(d);
      return Desk.page({
        cls: 'c-p06', notice: bar,
        head: { title: d.name, back: back, meta: Kit.bind('c-doc-bar', d.id, 'div'), actions: trayBtn + (n ? B('Next document to check', { size: 's', iconAfter: 'arrow', href: '#p06/' + n.id }) : '') + Kit.menu('More actions', [{ label: 'Change details', icon: 'edit', panel: 'details', arg: d.id }, { label: 'Download original', icon: 'download', act: 'download', arg: d.name }, { label: 'Read values again', icon: 'machine', toast: 'The app reads the values again. Checked values stay.' }, { label: 'Read the text again', icon: 'reload', toast: 'The app reads the text again.' }, d.scan || d.pages > 1 ? { label: 'Split', icon: 'split', href: '#p07' } : null, { label: 'Delete', icon: 'delete', dialog: d.year === 1969 ? 'delete-frozen-used' : 'delete-document', arg: d.id, danger: true, line: true }]) },
        body: Desk.panes({ id: 'p06', stack: true, a: 14, c: 28, list: tray(d), main: main, side: { title: 'Values', tools: (d.values.length ? Kit.segmented('Values', [{ value: 'open', label: 'To check' }, { value: 'all', label: 'All' }], { value: ui06.filter, act: 'c-filter' }) : '') + Kit.iconButton('plus', 'Add a value', { panel: 'c-add', arg: d.id }), body: '<div class="k-stack">' + part + '<section class="c-paper"><h3>About this paper</h3>' + details(d) + '</section></div>' } }),
        foot: d.values.length ? '<div class="c-act" data-c-act>' + act06(first) + '</div>' : ''
      });
    },
    mount: function (el, ctx) { var d = doc06(ctx), f = first06(d); if (el.querySelector('[data-vlist]') && f) Mock.activate(el.querySelector('[data-vi="' + f + '"]') ? f : (el.querySelector('[data-vi]') || el).getAttribute('data-vi')); },
    onActivate: function (el, ctx, id) { var b = el.querySelector('[data-c-act]'); if (b) b.innerHTML = act06(id); },
    onChange: function (el, ctx, ch) { var d = doc06(ctx), b = el.querySelector('[data-c-act]'), x = el.querySelector('[data-c-done]'); if (b) b.innerHTML = act06(Mock.active); if (x) { x.innerHTML = done06(d); x.hidden = !!D.unchecked(d.id).length; } }
  });
  Mock.action('c-filter', function (e, a, ev, ctx) { ui06.filter = a; var d = doc06(ctx), l = document.querySelector('[data-c-list]'); l.innerHTML = a === 'open' && !D.unchecked(d.id).length ? '' : Kit.valueList(d.id, { filter: a, compact: true }); var f = l.querySelector('[data-vi]'); if (f) Mock.activate(f.getAttribute('data-vi')); });
  Mock.action('c-both', function () { ui06.both = !ui06.both; Mock.refresh(); });
  Mock.action('c-dup', function (e, a) { a = a.split(':'); D.doc[a[0]].duplicate = a[1]; ui06.both = false; Mock.refresh(); Mock.toast({ same: 'Marked as the same paper. Nothing was deleted.', no: 'Marked as a paper of its own. It counts in the year.', open: 'The question is open again.' }[a[1]]); });
  Mock.action('c-detail', function (e, a) { a = a.split(':'); D.doc[a[0]].details[a[1]] = 'checked'; e.closest('.c-det').outerHTML = details(D.doc[a[0]]); Mock.announce('Checked by you'); });
  Mock.panelDef('c-add', function (id) {
    return { title: 'Add a value', body: '<form class="k-stack" id="c-addf" data-act="c-add-save" data-arg="' + E(id) + '">' + Kit.input('Name', { name: 'en', value: 'TEST value', hint: 'As it is written on the paper.' }) + Kit.moneyInput('Amount', { name: 'v', value: 1 }) + Kit.yearInput('Page', { name: 'p', value: 1 }) + '<p class="k-sm k-muted">You type it yourself, so it is checked by you.</p></form>', foot: B('Add the value', { kind: 'primary', submit: true, attrs: { form: 'c-addf' } }) + B('Cancel', { act: 'close-panel' }) };
  });
  Mock.action('c-add-save', function (f, id) {
    var x = Mock.parseMoney(f.elements.v.value), d = D.doc[id], n = d.values.length + 1; if (x === null) { f.elements.v.focus(); return Mock.toast("Write the amount like 1'234.50", { bad: true }); }
    var v = { id: id + '.own' + n, doc: id, key: 'own' + n, n: n, de: 'Von Ihnen erfasst', en: f.elements.en.value || 'TEST value', kind: 'money', amount: x, state: 'checked', by: 'you', page: null, history: [{ at: D.now.date + ', ' + D.now.time, who: 'TEST Person 1', what: 'checked it', amount: x }] };
    d.values.push(v); D.values[v.id] = v; ui06.filter = 'all'; Mock.closePanel(); if (Mock.ctx.state === 'failed') return Mock.go('#p06/' + id); Mock.refresh(); Mock.toast('The value is added.');
  });

  /* ================================================================ P10 Year overview ================================================================ */
  var ui10 = { sec: null, tab: 'values', year: null };
  function openItems(y) {
    var c = D.checklist(y), dup = D.openDuplicates(y), l = [];
    var add = function (g, a) { if (a.length) l = l.concat([{ group: g }], a); };
    add('Values to check', D.docsToCheck(y).map(function (d) { return { title: d.name, side: '<b>' + D.unchecked(d.id).length + '</b>', icon: Kit.dot('machine'), href: '#p06/' + d.id }; }));
    add('Missing papers', c.MISSING.map(function (i) { return { title: i.en + (i.person ? ', ' + D.persons[i.person].name : ''), sub: i.de, icon: Kit.dot('none'), href: '#p11' }; }));
    if (y === 1970) add('Found by the app', D.findings.filter(function (f) { return f.kind !== 'Missing paper'; }).map(function (f) { return { title: f.kind, sub: f.text, icon: ic('info', { size: 's' }), href: f.href }; }));
    if (dup) add('Duplicates', [{ title: 'Decide about ' + plural(dup, 'paper'), sub: 'It is not counted, because it may be a duplicate.', icon: ic('duplicate', { size: 's' }), href: '#p06/d13' }]);
    add('Open questions', D.questions.filter(function (q) { return q.state === 'open' && q.year === y; }).map(function (q) { return { title: q.title, icon: ic('question', { size: 's' }), href: '#p18/' + q.id }; }));
    return l;
  }
  Mock.bind('c-sec-state', function (a) { a = a.split(':'); var s = D.section(+a[0], a[1]); return s.open ? Kit.valueState(['unclear', 'machine', 'calculated'].filter(function (k) { return s.values.some(function (v) { return v.value.state === k; }); })[0], s.open + ' not included') : s.values.length ? Kit.valueState('checked', 'Checked') : '<span class="k-st">' + Kit.dot('none') + 'No value</span>'; });
  function ledger(y, sel) {
    var old = y - 1, rows = D.compare([old, y]), g = '';
    return '<div class="c-led-w"><table class="c-led" data-auto><caption class="k-sr">Overview of ' + y + ', with the year before</caption><thead><tr><th scope="col">Part</th><th scope="col" class="k-r">' + y + '<small>CHF</small></th><th scope="col" class="k-r c-old">' + old + '<small>CHF</small></th><th scope="col" class="k-r c-chg">Change</th><th scope="col">Values</th></tr></thead><tbody>' + rows.map(function (r) {
      var c = r.cells[1], h = r.group === g ? '' : '<tr class="c-led-g"><th colspan="5" scope="rowgroup">' + E(r.group) + '</th></tr>'; g = r.group;
      return h + '<tr data-click' + (r.id === sel ? ' aria-selected="true"' : '') + '><th scope="row"><button type="button" data-row data-key="s-' + r.id + '" data-act="c-sec" data-arg="' + r.id + '"' + (r.id === sel ? ' aria-current="true"' : '') + '>' + E(r.en) + '<small lang="de">' + E(r.de) + '</small></button></th><td class="k-r c-amt">' + Kit.bind('c-plain', y + ':' + r.id) + '</td><td class="k-r c-old">' + M(r.cells[0].amount, { plain: true }) + '</td><td class="k-r c-chg">' + (c.change === undefined ? Kit.text(null) : (c.change > 0 ? '+' : '') + D.fmt(c.change) + (c.large ? '<small>large change</small>' : '')) + '</td><td class="c-stc">' + Kit.bind('c-sec-state', y + ':' + r.id) + '</td></tr>';
    }).join('') + '</tbody></table></div>';
  }
  Mock.bind('c-plain', function (a) { a = a.split(':'); return M(D.section(+a[0], a[1]).total, { plain: true }); });
  function pick10(y) { var l = D.overview(y); if (ui10.year !== y) ui10 = { sec: null, tab: 'values', year: y }; if (!ui10.sec) ui10.sec = (l.filter(function (s) { return s.open; })[0] || l.filter(function (s) { return s.values.length; })[0] || l[0]).id; return D.section(y, ui10.sec); }

  Mock.page('p10', {
    keys: [['↑ ↓', 'Move between the parts'], ['Enter', 'Show values']],
    render: function (ctx) {
      var y = Desk.yearOf(ctx), i = D.yearInfo(y), s = ctx.state, note = 'This is not a tax calculation. Totals use only checked values.';
      var act = { DRAFT: B('Open the fill guide', { kind: 'primary', size: 's', href: '#p12' }), FROZEN: B('Show the frozen copy', { kind: 'primary', size: 's', href: '#p14' }) }[i.filing] || '';
      var head = Desk.yearHead(y, 'p10', { note: note, actions: (i.support === 'Full' ? B('Year analysis', { size: 's', icon: 'analyst', dialog: 'run-approval-year' }) : '') + act });
      if (s === 'loading') return Desk.loading({ id: 'p10', head: head, main: 'Overview', side: 'Values', c: 28 });
      if (s === 'empty') return Desk.page({ head: Desk.yearHead(y, 'p10', {}), body: Desk.sheet(Kit.emptyState('No document for this year.', 'Upload the papers of ' + y + '. Totals appear when you have checked their values.', B('Upload documents', { kind: 'primary', panel: 'upload', icon: 'add' })), { narrow: true }) });
      var bar = i.filing === 'FROZEN' ? Kit.notice('info', 'Filed on ' + i.filedOn + '.', 'You see the live data. The frozen copy stays as it was filed.', { bar: true, icon: 'frozen' }) : s === 'partial' ? Kit.notice('info', '2 documents of this year are still read.', 'The numbers can change.', { bar: true, icon: 'clock', actions: Kit.link('Show', '#p05') }) : i.support !== 'Full' ? Kit.notice('info', 'Archive only.', 'The app can show and compare this year, but not prepare its return.', { bar: true, icon: 'document', actions: Kit.link('Compare years', '#p15') }) : '';
      if (i.support !== 'Full') { // only the filed return is here
        var d = D.docsOf(y)[0]; return Desk.page({ notice: bar, head: head, body: Desk.panes({ id: 'p10', c: 30, main: { title: 'From the filed return', body: '<div class="k-fields">' + d.values.map(function (v) { return Kit.valueField(v.id); }).join('') + '</div><p class="k-sm k-muted" style="margin-top:var(--space-4)">There is no earlier year in your vault. Changes cannot be shown.</p>' }, side: { title: d.name, flush: true, cls: 'c-view', back: 'main', body: Kit.pageViewer(d.id, {}) } }) });
      }
      var sec = pick10(y), items = openItems(y), tab = ui10.tab, list = sec.values, first = (list.filter(function (v) { return v.value.state !== 'checked'; })[0] || list[0] || {}).value;
      var vals = !list.length ? '<div class="v1-pad"><p>No paper of ' + y + ' has a value for this part.</p></div>' : '<div class="c-vals"><p class="k-sm">' + Kit.bind('section-open', y + ':' + sec.id) + '.</p><div class="k-fields" data-vlist="' + sec.id + '" role="group" aria-label="Values of ' + E(sec.en) + '">' + list.map(function (v, n) { var d = D.doc[v.value.doc], many = list.some(function (x) { return x.value.doc !== v.value.doc; }), who = d.person && D.persons[d.person]; return (many && (!n || list[n - 1].value.doc !== v.value.doc) ? '<h3 class="c-from">' + E(d.name.replace(/\.\w+$/, '')) + (who ? '<span>' + E(who.name) + '</span>' : '') + '</h3>' : '') + (i.filing === 'FROZEN' ? Kit.valueField(v.value.id, { active: v.value === first }) : Kit.valueItem(v.value.id, { compact: true, active: v.value === first })); }).join('') + '</div></div><div class="c-peek" data-c-peek="' + first.doc + '">' + peek(first) + '</div>';
      return Desk.page({
        notice: bar, head: head,
        body: Desk.panes({ id: 'p10', c: 29, main: s === 'error' ? { title: 'Overview', body: Kit.errorPanel('The overview cannot be shown.', 'Your values are not affected. Try again.') } : { label: 'Overview', flush: true, body: ledger(y, tab === 'values' ? sec.id : null) },
          side: { title: tab === 'values' ? sec.en : 'Open items', count: tab === 'values' ? '' : String(items.filter(function (x) { return !x.group; }).length), back: 'main', backLabel: 'Back to the overview', flush: true, cls: tab === 'values' ? 'c-secp' : '', key: 'side-' + tab, tools: Kit.segmented('Right part', [{ value: 'values', label: 'Values' }, { value: 'open', label: 'Open items' }], { value: tab, act: 'c-tab10' }), body: tab === 'values' ? vals : items.length ? Desk.rows(items) : '<p class="v1-pad">Nothing is open in this year.</p>' } }),
        foot: '<div class="c-phone">' + B('Open items: ' + items.filter(function (x) { return !x.group; }).length, { act: 'c-tab10', arg: 'open', block: true }) + '</div>'
      });
    },
    mount: function (el, ctx) { var a = el.querySelector('.c-peek [data-mark][aria-pressed=true]'); if (!a) return; var id = a.getAttribute('data-mark'), t = setTimeout(function () { Mock.activate(id); }, 60); return function () { clearTimeout(t); }; },
    onActivate: function (el, ctx, id) { var p = el.querySelector('[data-c-peek]'), v = D.values[id]; if (p && p.getAttribute('data-c-peek') !== v.doc) { p.setAttribute('data-c-peek', v.doc); p.innerHTML = peek(v); } }
  });
  function peek(v) { return '<p class="c-peek-h">' + Kit.link(D.doc[v.doc].name, '#p06/' + v.doc, { icon: 'document' }) + '<span class="k-muted">Place ' + v.n + '</span></p>' + Kit.pageViewer(v.doc, { active: v.id, page: v.page || 1 }); }
  Mock.action('c-sec', function (e, a) { ui10.sec = a; ui10.tab = 'values'; reveal('side'); });
  Mock.action('c-tab10', function (e, a) { ui10.tab = a; reveal('side'); });
  function reveal(pane) { var hidden = !Desk.visible(pane); if (hidden) Desk.show(document.querySelector('.v1-panes').getAttribute('data-panes'), pane); Mock.refresh(); if (hidden) { window.scrollTo(0, 0); var h = document.querySelector('[data-pane="' + pane + '"] h2'); if (h) h.focus({ preventScroll: true }); } }

  /* ================================================================ P12 Fill guide ================================================================ */
  var mine = {}, undo12 = null, READY12 = ['all-ready', 'freeze', 'changed'];
  Mock.action('confirm-field', function (e, a) {
    D.confirmed[a] = true; var box = e.closest('.v1-pane'); box.querySelectorAll('.k-vf').forEach(function (f) { f.setAttribute('data-state', 'checked'); f.querySelector('.k-vs').textContent = Kit.stateWords.checked; });
    Mock.announce('Confirmed by you'); setTimeout(function () { if (Mock.ctx.id === 'p12') Mock.refresh(); }, 520);
  });
  Mock.action('c-field', function (e, a) { Desk.select(a, 'side'); });
  Mock.action('c-sect', function (e, a) { var f = D.guide.filter(function (x) { return x.sec === a; })[0]; Desk.select(f ? f.id : 'sec-' + a, 'main'); });
  function answer(e, a, val) { D.answer(a, val || null); Mock.refresh(); Mock.toast('Your answer is saved.'); }
  Mock.action('c-ans', function (e, a) { a = a.split('='); answer(e, a[0], a[1]); });
  Mock.action('c-ans-sel', function (e, a) { answer(e, a, e.value); });
  Mock.action('c-ans-yes', function (e, a) { answer(e, a, e.checked ? 'Yes' : null); });
  Mock.action('c-ans-money', function (f, a) { var x = Mock.parseMoney(f.elements.v.value); if (x === null) return Mock.toast("Write the amount like 1'234.50", { bad: true }); D.answer(a, 'CHF ' + D.fmt(x), x); Mock.refresh(); Mock.toast('Your answer is saved.'); });
  function question(k) {
    var q = D.own[k], id = 'q-' + k, c = q.kind === 'yesno' ? Kit.segmented(q.q, ['Yes', 'No'].map(function (x) { return { value: k + '=' + x, label: x }; }), { value: k + '=' + q.a, act: 'c-ans' })
      : q.kind === 'choice' ? Kit.select(q.q, [{ value: '', label: 'Choose' }].concat(q.options), { value: q.a || '', hideLabel: true, act: 'c-ans-sel', arg: k, id: id })
        : '<form class="c-money" data-act="c-ans-money" data-arg="' + k + '"><span class="k-pre"><span>CHF</span><input class="k-in k-in-num" name="v" id="' + id + '" autocomplete="off" inputmode="decimal" aria-label="' + E(q.q) + '" value="' + D.fmt(q.amount) + '"></span>' + B('Save', { size: 's', submit: true }) + '</form>';
    return '<li' + (q.a === null ? ' data-open' : '') + '><div><b>' + E(q.q) + '</b><small>' + E(q.a === null ? 'No answer yet. ' + q.help : q.help) + '</small></div>' + c + '</li>';
  }
  function where12(ctx) { // field and section from the address
    var a = ctx.arg || '', f = D.field[a], sec = a.indexOf('sec-') === 0 ? a.slice(4) : null;
    if (!f && !sec) f = D.field[READY12.indexOf(ctx.state) >= 0 ? 'care' : 'net1'];
    return { f: f || null, sec: D.guideSections.filter(function (s) { return s.id === (f ? f.sec : sec); })[0] || D.guideSections[1] };
  }
  function secCount(s) { var c = D.guideCount(s.id), own = s.own.concat(s.complete ? [s.complete] : []), left = own.filter(function (k) { return D.own[k].a === null; }).length; return c.of ? { done: c.ready === c.of, text: c.ready + ' of ' + c.of } : { done: !left, text: (own.length - left) + ' of ' + own.length }; }
  function amountCell(r, col) { return '<td class="k-r c-amt' + (col === 'f' ? ' c-fed' : '') + (D.isReady(r) ? '' : ' c-amt-no') + '">' + (col === 'f' && !r.two ? '' : M(r[col], { plain: true })) + (col === 's' && r.two && r.f !== r.s ? '<small class="c-fed2">Federal ' + D.fmt(r.f) + '</small>' : '') + '</td>'; }
  function guideTable(sec, cur) {
    var l = D.guideOf(sec.id), two = l.some(function (r) { return r.two; }); if (!l.length) return '';
    return '<div class="c-led-w"><table class="c-led c-guide" data-auto><caption class="k-sr">Fields of ' + E(sec.de) + '</caption><thead><tr><th scope="col">No.</th><th scope="col">Field</th><th scope="col" class="k-r">' + (two ? 'Canton' : 'Amount') + '<small>CHF</small></th>' + (two ? '<th scope="col" class="k-r c-fed">Federal<small>CHF</small></th>' : '') + '<th scope="col">State</th><th scope="col"><span class="k-sr">Copy</span></th></tr></thead><tbody>' + l.map(function (r) {
      var f = r.field, on = cur && f.id === cur.id, own = mine[f.id];
      return '<tr data-click' + (on ? ' aria-selected="true"' : '') + (f.total ? ' class="c-tot"' : '') + '><td>' + E(f.code || f.no) + '</td><th scope="row"><button type="button" data-row data-key="f-' + f.id + '" data-act="c-field" data-arg="' + f.id + '"' + (on ? ' aria-current="true"' : '') + ' lang="de">' + E(f.de) + '<small lang="en">' + E(f.en) + (own ? '. Your entry: CHF ' + D.fmt(own.amount) : '') + '</small></button></th>' + amountCell(r, 's') + (two ? amountCell(r, 'f') : '') + '<td class="c-stc">' + Kit.fieldState(r).replace('Import the PDF in ZHprivateTax', 'Import the PDF') + '</td><td>' + (r.state === 'READY' ? Kit.iconButton('copy', 'Copy ' + D.fmt(r.s) + ', ' + f.de, { act: 'copy', arg: D.fmt(r.s).replace(/'/g, '') }) : '') + '</td></tr>';
    }).join('') + '</tbody></table></div>';
  }
  function detail(r) {
    var f = r.field, st = D.mapState(f.id), s = D.source[f.source], num = function (x) { return D.fmt(x).replace(/'/g, ''); }, h = '';
    var box = function (label, sub, x) { return Kit.fieldBox({ label: label, sub: sub, state: st === 'none' ? 'unclear' : st, word: st === 'none' ? 'An answer is missing' : D.isReady(r) && st === 'calculated' ? 'Calculated from checked values' : undefined, contentHtml: M(x), n: 1, srcHref: '#c-src', srcLabel: 'Source 1, official source' }); };
    var cp = function (label, x) { return B(label, { size: 's', icon: 'copy', act: 'copy', arg: num(x) }); };
    if (r.state === 'NOT_SUPPORTED') h = Kit.notice('info', 'The app does not know this field.', 'Fill it in yourself in ZHprivateTax.');
    else if (r.state === 'EMPTY') h = '<p>Nothing to fill. No paper in your vault belongs to this field.</p>';
    else {
      h = '<div class="k-fields">' + (r.two ? box('Canton', 'State tax', r.s) + box('Federal', 'Direct federal tax', r.f) : box('Amount', '', r.s)) + '</div>';
      if (r.state === 'NEEDS_CHECK') h += Kit.notice('warning', 'Check first.', 'You can copy this amount when everything behind it is checked.', { actions: r.open.map(function (v) { return D.values[v].doc; }).filter(function (d, i, a) { return a.indexOf(d) === i; }).map(function (d) { var n = r.open.filter(function (v) { return D.values[v].doc === d; }).length; return B('Check ' + plural(n, 'value') + ' in ' + D.doc[d].name.replace('.pdf', ''), { size: 's', href: '#p06/' + d }); }).join('') + r.questions.map(function (q) { return B('Answer 1 question', { size: 's', act: 'c-goto', arg: q }); }).join('') });
      if (r.state === 'READY') h += '<div class="k-row">' + (r.two && r.s !== r.f ? cp('Copy canton', r.s) + cp('Copy federal', r.f) : B('Copy ' + num(r.s), { kind: 'primary', icon: 'copy', act: 'copy', arg: num(r.s) })) + (st === 'calculated' ? B('Confirm this field', { size: 's', act: 'confirm-field', arg: f.id }) : '') + '</div>';
      if (r.state === 'IMPORT_IN_FORM') h += Kit.notice('info', 'Import this PDF in ZHprivateTax.', 'Do not type the lines. Compare the total with the amount above.', { actions: B('Download original', { size: 's', icon: 'download', act: 'download', arg: D.doc[f.doc].name }) });
      if (f.total) h += '<p class="k-sm">ZHprivateTax calculates this itself. Use it to compare.</p>';
      h += '<section><h3>Calculation</h3>' + (r.two && r.s !== r.f ? '<h4 class="k-sm">Canton</h4>' : '') + Kit.calculation(r.steps.s, r.s) + (r.two && r.s !== r.f ? '<h4 class="k-sm" style="margin-top:var(--space-4)">Federal</h4>' + Kit.calculation(r.steps.f, r.f) : '') + '</section>';
    }
    var own = mine[f.id];
    return '<div class="c-field"><div><h3 class="c-field-n" lang="de">' + E(f.de) + '</h3><p class="k-sm k-muted">' + E(f.en + (f.code ? '. Code ' + f.code : '') + (f.no ? ', line ' + f.no : '')) + '</p></div>' + h +
      (r.state === 'NOT_SUPPORTED' ? '' : '<article class="k-scard c-src" id="c-src" tabindex="-1"><span class="k-notch"><span class="k-src">1</span></span><h3 lang="de">' + E(s.title) + '</h3><p class="k-sm">' + E(s.publisher) + ', page ' + f.page + ', tax year ' + s.year + '</p><p>' + Kit.link('Open the source', '#p20/' + s.id + '.' + f.page) + '</p></article>') +
      '<section class="c-own"><h3>My entry</h3>' + (own ? '<p class="k-lg"><b>' + M(own.amount) + '</b></p><p class="k-sm">Your entry. The app calculated ' + M(r.s) + '.' + (own.note ? ' ' + E(own.note) : '') + '</p>' : '<p class="k-sm k-muted">You use the number of the app.</p>') + B(own ? 'Change' : 'Enter my own amount', { size: 's', panel: 'c-mine', arg: f.id }) + '</section></div>';
  }
  Mock.action('c-goto', function (e, a) { var s = D.guideSections.filter(function (x) { return x.own.indexOf(a) >= 0 || x.complete === a; })[0]; Desk.select((D.guide.filter(function (x) { return x.sec === s.id; })[0] || {}).id || 'sec-' + s.id); reveal('main'); var q = document.getElementById('q-' + a); if (q) { q.focus(); q.scrollIntoView({ block: 'center' }); } });
  Mock.panelDef('c-mine', function (id) { var o = mine[id] || {}, r = D.guideField(id); return { title: 'My entry', body: '<form class="k-stack" id="c-minef" data-act="c-mine-save" data-arg="' + id + '"><p><b lang="de">' + E(D.field[id].de) + '</b><br><span class="k-sm k-muted">The app calculated ' + M(r.s) + '</span></p>' + Kit.moneyInput('Your amount', { name: 'v', value: o.amount === undefined ? '' : o.amount }) + Kit.textarea('Note', { attrs: { name: 'n', maxlength: 4000 }, value: o.note || '', counter: 'max 4000 characters' }) + (mine[id] ? '<div>' + B('Use the number of the app', { size: 's', act: 'c-mine-del', arg: id }) + '</div>' : '') + '</form>', foot: B('Save', { kind: 'primary', submit: true, attrs: { form: 'c-minef' } }) + B('Cancel', { act: 'close-panel' }) }; });
  Mock.action('c-mine-save', function (f, id) { var x = Mock.parseMoney(f.elements.v.value); if (x === null) { f.elements.v.focus(); return Mock.toast("Write the amount like 1'234.50", { bad: true }); } mine[id] = { amount: x, note: f.elements.n.value }; Mock.closePanel(); Mock.refresh(); Mock.toast('Saved'); });
  Mock.action('c-mine-del', function (e, id) { delete mine[id]; Mock.closePanel(); Mock.refresh(); Mock.toast('Your entry is removed.'); });

  // freeze: one panel, three steps
  var fz = { step: 1, date: '01.04.1970', doc: '' };
  Mock.panelDef('c-freeze', function () {
    var t = ['i_total', 'd_total', 'taxable', 'w_net'], body = [
      Kit.dateInput('Filing date', { value: fz.date, id: 'fz-d', hint: 'Not in the future.' }) + Kit.select('Receipt, optional', [{ value: '', label: 'No receipt' }, { value: 'd17', label: D.doc.d17.name }], { value: fz.doc, id: 'fz-r', hint: 'A paper from your vault.' }),
      '<p>These totals go into the copy.</p>' + Desk.facts(t.map(function (id) { var r = D.guideField(id); return ['', '<span class="c-fz"><span lang="de">' + E(r.field.de) + '</span><b>' + M(r.s) + '</b></span>']; })),
      '<p class="k-lg"><b>The copy never changes.</b></p><p>You can delete it only as a whole. You say that this was filed; the app cannot prove it.</p>' + Desk.facts([['Filed on', E(fz.date)], ['Receipt', fz.doc ? E(D.doc[fz.doc].name) : 'No receipt']])][fz.step - 1];
    return { title: 'Freeze the filed copy', body: Kit.stepper(['Date', 'Totals', 'Confirm'], fz.step) + body, foot: (fz.step < 3 ? B('Next', { kind: 'primary', act: 'c-fz', arg: 1 }) : B('Freeze the filed copy', { kind: 'primary', href: '#p14', toast: 'The filed copy is frozen.' })) + (fz.step > 1 ? B('Back', { act: 'c-fz', arg: -1 }) : B('Cancel', { act: 'close-panel' })) };
  });
  Mock.action('c-fz', function (e, a) { var d = document.getElementById('fz-d'), r = document.getElementById('fz-r'); if (d) { fz.date = d.value; fz.doc = r.value; } fz.step += +a; Mock.panel('c-freeze'); });

  Mock.page('p12', {
    keys: [['↑ ↓', 'Move between fields'], ['C', 'Copy'], ['Ctrl →', 'Next section']],
    render: function (ctx) {
      var s = ctx.state, y = Desk.yearOf(ctx), i = D.yearInfo(y), note = 'Working paper, not a tax form';
      if (s === 'loading') return Desk.loading({ id: 'p12', head: Desk.yearHead(y, 'p12', { note: note }), a: 16, c: 25, list: 'Sections', main: 'Fields', side: 'Field' });
      if (s === 'empty') return Desk.page({ head: Desk.yearHead(y, 'p12', { note: note }), body: Desk.sheet(Kit.emptyState('Create the fill guide for this year.', 'It shows for each field of the Zurich return what to type in ZHprivateTax, how it is calculated and where it comes from.', B('Create the fill guide', { kind: 'primary', href: '#p12', toast: 'The fill guide is created.' })), { narrow: true }) });
      if (s === 'not-supported' || i.support !== 'Full') return Desk.page({ head: Desk.yearHead(y, 'p12', { note: note }), body: Desk.sheet(Kit.emptyState('The app cannot prepare a return for this year.', 'A fill guide exists only for years that the app supports: 1970, 1969.', B('Show the years', { kind: 'primary', href: '#p09' })), { narrow: true }) });
      if (y !== D.year) return Desk.page({ head: Desk.yearHead(y, 'p12', { note: note }), body: Desk.sheet(Kit.emptyState('This return is filed.', 'The frozen copy of ' + i.filedOn + ' shows each field, its calculation and its source.', B('Show the frozen copy', { kind: 'primary', href: '#p14' })), { narrow: true }) });
      if (undo12) undo12(); undo12 = READY12.indexOf(s) >= 0 ? stage(allYes) : null;
      var w = where12(ctx), sec = w.sec, f = w.f, c = D.guideCount(), all = c.ready === c.of, idx = D.guideSections.indexOf(sec), nx = D.guideSections[idx + 1], fl = D.guideOf(sec.id), fi = f ? fl.map(function (r) { return r.field.id; }).indexOf(f.id) : -1;
      var bar = s === 'changed' ? Kit.notice('warning', 'Changed after filing.', 'The frozen copy of 01.04.1970 is not changed.', { bar: true, actions: Kit.link('Show the copy', '#p14') + B('Freeze again', { size: 's', panel: 'c-freeze' }) }) : all ? Kit.notice('checked', 'All fields are ready.', 'Copy them into ZHprivateTax, then take the attachments.', { bar: true }) : '';
      var own = sec.own.length ? '<section class="c-qa"><h3>Questions that no paper answers</h3><ul>' + sec.own.map(question).join('') + '</ul></section>' : '';
      var comp = sec.complete ? '<div class="c-comp">' + Kit.checkbox(D.own[sec.complete].q, { id: 'q-' + sec.complete, checked: D.own[sec.complete].a === 'Yes', act: 'c-ans-yes', arg: sec.complete, hint: 'Without this yes, the total of this part shows —.' }) + '</div>' : '';
      var main = s === 'error' ? { title: 'Fields', back: 'list', backLabel: 'Sections', body: Kit.errorPanel('The fields cannot be shown.', 'Your values are not affected. Try again.') }
        : { title: sec.en, back: 'list', backLabel: 'Sections', flush: true, key: 'main-' + sec.id, tools: nx ? B('Next section', { size: 's', kind: 'quiet', act: 'c-sect', arg: nx.id, iconAfter: 'right' }) : '', body: '<p class="c-sec-de" lang="de">' + E(sec.de) + '</p>' + own + guideTable(sec, f) + comp };
      return Desk.page({
        cls: 'c-p12', notice: bar, head: Desk.yearHead(y, 'p12', { note: note, more: '<p><b>' + c.ready + ' of ' + c.of + ' ready</b></p>' }),
        body: Desk.panes({ id: 'p12', a: 16.5, c: 23, show: Desk.narrow() ? (ctx.arg && f ? 'side' : 'list') : 'main',
          list: { title: 'Sections', flush: true, close: true, body: Desk.rows(D.guideSections.map(function (x) { var n = secCount(x); return { title: x.de, lang: 'de', sub: x.en, side: '<span class="c-cnt" data-done="' + n.done + '">' + (n.done ? ic('tick', { size: 's', label: 'Ready' }) : '') + n.text + '</span>', act: 'c-sect', arg: x.id, key: 'sec-' + x.id, current: x === sec }; }), { label: 'Sections of the return' }) },
          main: main, side: f ? { title: 'Field', back: 'main', backLabel: 'Back to the fields', key: 'side-' + f.id, tools: '<span class="k-sm k-muted c-hint">This page is easier to use on a computer.</span>', body: detail(D.guideField(f.id)), foot: '<div class="c-pn">' + (fi > 0 ? B('Previous', { size: 's', icon: 'left', act: 'c-field', arg: fl[fi - 1].field.id }) : '<span></span>') + (fi < fl.length - 1 ? B('Next', { size: 's', iconAfter: 'right', act: 'c-field', arg: fl[fi + 1].field.id }) : nx ? B('Next section', { size: 's', iconAfter: 'right', act: 'c-sect', arg: nx.id }) : '') + '</div>' } : { title: 'Field', back: 'main', body: '<p class="k-muted">This section has questions only. Your answers go into other sections.</p>' } }),
        foot: B('Attachments', { size: 's', icon: 'attachment', href: '#p13', kind: all ? 'primary' : 'secondary' }) + (s === 'changed' ? '' : all ? B('Freeze the filed copy', { size: 's', icon: 'frozen', panel: 'c-freeze' }) : B('Freeze the filed copy', { size: 's', icon: 'frozen', off: plural(c.of - c.ready, 'field') + (c.of - c.ready === 1 ? ' is' : ' are') + ' not ready.' }))
      });
    },
    mount: function (el, ctx) {
      if (ctx.state === 'freeze' && !document.querySelector('[data-panel-open]')) setTimeout(function () { if (Mock.ctx.id === 'p12' && Mock.ctx.state === 'freeze' && !document.querySelector('[data-panel-open]')) { fz.step = 1; Mock.panel('c-freeze'); } }, 0);
      function keys(ev) {
        if (document.querySelector('dialog[open],[data-panel-open]') || /^(INPUT|TEXTAREA|SELECT)$/.test(ev.target.tagName)) return;
        if (ev.key.toLowerCase() === 'c' && !ev.ctrlKey && !ev.metaKey && ev.target.closest('.c-guide')) { var b = ev.target.closest('tr').querySelector('[data-act=copy]'); if (b) b.click(); else Mock.toast('This field is not ready. There is nothing to copy.', { bad: true }); }
        if (ev.key === 'ArrowRight' && ev.ctrlKey) { var n = el.querySelector('.v1-pane-main [data-act=c-sect]'); if (n) { ev.preventDefault(); n.click(); var r = document.querySelector('.c-guide [data-row],.c-qa button'); if (r) r.focus(); } }
      }
      document.addEventListener('keydown', keys);
      return function () { document.removeEventListener('keydown', keys); if (undo12) { undo12(); undo12 = null; } };
    }
  });

  /* ================================================================ P17 Run and answer ================================================================ */
  D.answers.r6 = { statements: [
    { type: 'amount', text: 'Premiums of TEST Person 1 in 1970', value: 'd06.premiums', cite: [1] }, { type: 'amount', text: 'Premiums of TEST Person 1 in 1969', value: 'd22.premiums', cite: [2] },
    { type: 'explain', text: 'The premiums of TEST Person 1 are CHF 0.01 higher than in 1969.' }, { type: 'unknown', text: 'I do not know the premiums of TEST Person 2 in 1970. There is no paper for them.' }
  ], citations: [{ n: 1, kind: 'value', value: 'd06.premiums' }, { n: 2, kind: 'value', value: 'd22.premiums' }], proposals: [] };
  var ICON = { ANSWERED: 'tick', UNKNOWN: 'question', REFUSED: 'stop', FAILED: 'cross', RUNNING: 'clock', CANCELLED: 'stop' };
  function run17(ctx) { var by = { year: 'r2', running: 'r6', unknown: 'r3', refused: 'r4', failed: 'r5', cancelled: 'r7' }; return D.run[ctx.state === 'ready' || ctx.state === 'withdrawn' || ctx.state === 'running' ? (D.run[ctx.arg] ? ctx.arg : by[ctx.state] || 'r1') : by[ctx.state]] || D.run.r1; }
  function runList(cur) { return { title: 'Questions', close: true, flush: true, tools: Kit.iconButton('plus', 'Ask a question', { href: '#p16' }), body: Desk.rows(D.runs.slice().sort(function (a, b) { return when(b.at) > when(a.at) ? 1 : -1; }).map(function (r) { return { title: r.q, sub: D.runStates[r.state] + ', ' + r.at.split(',')[0], icon: ic(ICON[r.state], { size: 's' }), href: '#p17/' + r.id, current: r === cur }; }), { label: 'Your questions and year analyses' }) }; }
  var STEPS = ['queued', 'starting', 'running', 'checking', 'done'], now17 = 'queued';

  Mock.page('p17', {
    keys: [['Tab', 'Next source number'], ['Enter', 'Show the source'], ['Esc', 'Back to the text']],
    render: function (ctx) {
      var s = ctx.state, back = { label: 'Analyst', href: '#p16' };
      if (s === 'loading') return Desk.loading({ id: 'p17', head: { title: 'Answer', back: back }, a: 16, c: 25, list: 'Questions', main: 'Answer', side: 'Sources' });
      var r = run17(ctx), a = D.answers[r.id], st = r.state, p = D.providers[0], body, side = null, title = 'Answer', foot = '';
      var again = B('Ask again', { size: 's', icon: 'reload', dialog: r.kind === 'year' ? 'run-approval-year' : 'run-approval' }), save = B('Save as open question', { size: 's', icon: 'question', toast: 'Saved as an open question.' });
      var used = '<section class="c-used"><h3>Used for this answer</h3>' + Desk.facts([['Documents', r.docs.map(function (d) { return Kit.link(D.doc[d].name, '#p06/' + d); }).join('<br>')], ['Provider', E(p.name + ', ' + p.model)], ['Source library', E(D.corpusRelease)], ['Time and cost', plural(r.minutes, 'minute') + ', ' + M(r.cost)]]) + '</section>';
      var plain = function (icon, t, x, act, more) { return '<div class="c-stop"><span>' + ic(icon, { size: 'l' }) + '</span><h3>' + E(t) + '</h3><p>' + E(x) + '</p>' + (more || '') + '<div class="k-row">' + act + '</div></div>' + used; };
      if (st === 'RUNNING') {
        title = now17 === 'done' ? 'Done' : 'Work runs'; body = '<div class="c-run"><div data-c-run>' + Kit.runProgress(now17, r.minutes, r.docs.length) + '</div><div class="k-row" data-c-run-b>' + runButtons(r) + '</div><p class="k-sm k-muted">You can leave this page. If your vault locks, the answer waits for your unlock. The app cannot show what the AI reads or thinks while it works.</p></div>';
        side = { title: 'Sent papers', back: 'main', body: '<div class="k-stack"><p class="k-sm">You approved these papers for this one question.</p><div class="c-sent">' + r.docs.map(function (d) { return '<a href="#p06/' + d + '">' + Kit.paper(d, { marks: false }) + '<span>' + E(D.doc[d].name) + '</span></a>'; }).join('') + '</div>' + Kit.providerFacts('pr1') + '</div>' };
      } else if (st === 'UNKNOWN') body = plain('question', 'I do not know.', 'No official source in the library answers this.', B('Save as open question', { kind: 'primary', toast: 'Saved as an open question.' }) + again);
      else if (st === 'REFUSED') body = plain('stop', 'The app blocked this answer, because a check failed.', 'A quote or its source could not be proven. The answer is not shown.', B('Ask again', { kind: 'primary', dialog: 'run-approval' }) + save, '<p class="k-sm k-muted">The cost of this run is charged: ' + M(r.cost) + '.</p>');
      else if (st === 'FAILED') body = plain('cross', 'This run failed.', D.failures[r.code][0] + ' Your documents are not affected.', B('Try again', { kind: 'primary', dialog: 'run-approval' }));
      else if (st === 'CANCELLED') body = plain('stop', 'You stopped this run.', 'The cost until then: CHF ' + D.fmt(r.cost) + '.', B('Ask again', { kind: 'primary', dialog: 'run-approval' }));
      else if (s === 'error') body = Kit.errorPanel('The answer cannot be shown.', 'It is stored. Try again.');
      else {
        var wd = s === 'withdrawn', src = a.citations.filter(function (c) { return c.kind === 'source'; })[0], bad = a.statements.filter(function (x) { return x.value && D.values[x.value].state !== 'checked'; }).length;
        body = (wd ? Kit.notice('danger', 'Source ' + src.n + ' was withdrawn on 15.03.1970.', 'Do not use this answer without a new check.', { cls: 'c-warn' }) : '') + (bad ? Kit.notice('warning', plural(bad, 'value') + ' in this answer ' + (bad === 1 ? 'is' : 'are') + ' not checked.', 'Compare the amount with the paper before you use it.', { cls: 'c-warn' }) : '') +
          (a.findings ? '<section class="c-found"><header><h3>Findings</h3>' + Kit.machineMark('app') + '</header><ul>' + D.findings.map(Kit.finding).join('') + '</ul></section><section class="c-found"><header><h3>What the AI says about it</h3>' + Kit.machineMark('ai') + '</header>' + Kit.statements(a.statements) + '</section>' : Kit.statements(a.statements)) +
          '<p class="c-proof">' + E(D.checkText) + '</p>' + (a.proposals.length ? '<section class="c-props"><h3>Proposals <span>' + a.proposals.length + '</span></h3><p class="k-sm">Nothing changes before you accept. You decide about each one.</p>' + a.proposals.map(Kit.proposal).join('') + '</section>' : '') + used;
        side = { title: 'Sources', count: String(a.citations.length), back: 'main', body: '<div class="k-stack">' + a.citations.map(function (c) { return Kit.citationCard(c, { withdrawn: wd && c.kind === 'source' }); }).join('') + '</div>' }; foot = save + again;
      }
      return Desk.page({
        cls: 'c-p17', head: { title: r.q, back: back, meta: '<p>Year ' + r.year + ', asked on ' + E(r.at) + '</p>' + (a && st === 'ANSWERED' ? Kit.machineMark('ai') : ''), actions: Kit.menu('More actions', [{ label: 'Copy the question into a new one', icon: 'copy', href: '#p16' }, { label: 'Delete', icon: 'delete', dialog: 'delete-run', danger: true, line: true }]) },
        body: Desk.panes({ id: 'p17', a: 13.5, c: 21.5, list: runList(r), main: { title: title, back: 'list', backLabel: 'All questions', body: '<div class="c-ans">' + body + '</div>', foot: foot, key: 'ans-' + r.id }, side: side || undefined })
      });
    },
    mount: function (el, ctx) {
      var r = run17(ctx); if (r.state !== 'RUNNING') return; now17 = Mock.justSent ? 'queued' : 'running'; Mock.justSent = false; var t, wait = { queued: 1200, starting: 1500, running: 9000, checking: 2000 };
      function draw() { var b = el.querySelector('[data-c-run]'); if (!b) return; if (now17 === 'done') el.querySelector('[data-pane=main] h2').textContent = 'Done'; b.innerHTML = Kit.runProgress(now17, r.minutes, r.docs.length); el.querySelector('[data-c-run-b]').innerHTML = runButtons(r); }
      function step() { now17 = STEPS[STEPS.indexOf(now17) + 1]; draw(); Mock.announce({ starting: 'A separate closed environment starts', running: 'The analyst works', checking: 'The app checks citations and amounts', done: 'The answer is ready' }[now17]); if (wait[now17]) t = setTimeout(step, wait[now17]); }
      draw(); t = setTimeout(step, wait[now17]); return function () { clearTimeout(t); };
    }
  });
  function runButtons(r) { return now17 === 'done' ? B('Show the answer', { kind: 'primary', act: 'c-run-done', arg: r.id }) : B('Stop', { act: 'c-run-stop', arg: r.id, icon: 'stop' }) + B('Back to the list', { kind: 'quiet', href: '#p16' }); }
  Mock.action('c-run-done', function (e, a) { D.run[a].state = 'ANSWERED'; D.run[a].cost = 1; Mock.go('#p17/' + a); });
  Mock.action('c-run-stop', function (e, a) { D.run[a].state = 'CANCELLED'; D.run[a].cost = 0; Mock.go('#p17/' + a); Mock.toast('The run is stopped.'); });
})();
