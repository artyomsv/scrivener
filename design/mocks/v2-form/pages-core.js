/* Key pages of version 2: P03, P04, P06, P10, P12, P17, in all their states. Mock only. */
(function () {
  'use strict';
  var esc = Kit.esc, ic = Kit.icon, b = Kit.button, phone = function () { return window.matchMedia('(max-width:639px)').matches; };
  function sum(l) { return l.reduce(function (a, c) { return a + c; }, 0); }

  /* ================================================================ P03 Unlock */
  // the recovery key and the code of the sheet work here without a dialog
  var P03 = {
    'window-closed': ['No passkey was used.', 'Try again, or use the recovery key.'],
    refused: ['This key does not open your vault.', 'Use the passkey or the recovery key of this vault.'],
    'no-prf': ['This passkey cannot open the vault on this device or browser.', 'Use the browser where you made it, or the recovery key.'],
    'too-many': ['Too many tries.', 'Wait 5 minutes.'],
    capacity: ['Too many vaults are open at the moment.', 'Try again in a few minutes.'],
    damaged: ['The list of your keys was changed in a wrong way.', 'Your data was not changed. Contact the operator.']
  };
  Mock.page('p03', {
    layout: 'app',
    render: function (ctx) {
      var s = ctx.state, e = P03[s], wait = D.jobs.filter(function (j) { return j.state === 'QUEUED' || j.state === 'RUNNING'; }).length;
      if (s === 'after-recovery') return '<section class="u-after"><header><h1>Your vault is open</h1><p class="f-lead">You used your recovery key. Three steps, so that you can open the vault again next time.</p></header><ol class="u-steps">' +
        [['Add a passkey for this device', 'Then a finger, a face or a PIN is enough.', 'Add a passkey', 'add-key'], ['Make a new recovery key', 'The key that you typed is then not valid any more.', 'Make a new key', 'recovery-key'], ['Remove passkeys that you no longer have', 'For example of a lost phone.', 'Look at the keys', '']].map(function (x, i) { return '<li><i aria-hidden="true">' + (i + 1) + '</i><div><h2>' + x[0] + '</h2><p>' + x[1] + '</p></div>' + (x[3] ? b(x[2], { kind: i ? 'secondary' : 'primary', dialog: 'fresh-check', arg: x[3] }) : b(x[2], { href: '#p23' })) + '</li>'; }).join('') + '</ol><p>' + b('Later, open the form', { kind: 'quiet', href: '#p04', toast: 'The hint stays in the settings of your keys.' }) + '</p></section>';
      var main;
      if (s === 'recovery') main = '<div class="u-key">' + Kit.recoveryInput() + '<div class="k-row">' + b('Open the vault', { kind: 'primary', act: 'u-open' }) + b('Scan the code', { icon: 'photo', toast: 'The camera would open here. Point it at the square code on your paper.' }) + b('Use a passkey instead', { kind: 'quiet', href: '#p03' }) + '</div></div>';
      else if (s === 'damaged') main = '';
      else main = '<div class="k-row u-act">' + (s === 'working' ? b('Waiting for your device...', { kind: 'primary', busy: true }) : s === 'too-many' ? b('Unlock with passkey', { kind: 'primary', icon: 'passkey', attrs: { 'aria-disabled': 'true' } }) + '<span class="u-why">Off for 5 minutes, after too many tries.</span>' : b(e ? 'Try the passkey again' : 'Unlock with passkey', { kind: 'primary', icon: 'passkey', act: 'unlock', id: 'u-go' })) + (s === 'too-many' ? '' : b('Use the recovery key', { kind: 'quiet', href: '#p03-recovery' })) + '</div>';
      return '<div class="u-slab"' + (s === 'recovery' ? ' data-key' : '') + '><span class="k-notch"><span class="u-hole">' + ic(s === 'recovery' ? 'paperkey' : 'passkey') + '</span></span><div class="u-in">' +
        '<p class="u-state">' + ic('lock') + 'Locked</p><h1>' + (s === 'recovery' ? 'Type your recovery key' : 'Unlock your vault') + '</h1>' +
        (s === 'ready' ? '<p class="f-lead">Locked after 15 minutes without activity. Your login is not enough: your passkey opens the vault.</p>' : s === 'working' ? '<p class="f-lead" role="status">Your device asks for a finger, a face or a PIN. After this, the vault opens in about 5 seconds.</p>' : s === 'recovery' ? '<p class="f-lead">It has 8 groups and a check group. You find it on the paper that you printed.</p>' : '') +
        (e ? '<div class="u-err" role="alert">' + ic(s === 'capacity' ? 'clock' : 'cross') + '<p><b>' + esc(e[0]) + '</b> ' + esc(e[1]) + '</p></div>' : '') + main + '</div></div>' +
        '<footer class="u-foot">' + (s === 'damaged' ? '' : '<p>' + Kit.plural(wait, 'task') + ' wait for unlock.</p>') + '<p>' + b('Log out', { kind: 'quiet', size: 's', act: 'logout' }) + b('I lost all my keys', { kind: 'quiet', size: 's', href: '#p27' }) + '</p></footer>';
    },
    mount: function (el, ctx) { var g = el.querySelector('#u-go'); if (g && ctx.state === 'ready' && ctx.id === 'p03') setTimeout(function () { if (document.contains(g) && !document.querySelector('dialog[open]')) g.focus({ preventScroll: true }); }, 0); }
  });
  // the slab fills with orange: a person opened the vault. Then the page goes on
  var passkeyOk = Mock.actions['passkey-ok'];
  function openVault() { var u = document.querySelector('.u-slab'); if (!u) return Mock.unlock(); u.setAttribute('data-open', ''); u.querySelector('.u-state').innerHTML = ic('open') + 'Open'; var h = u.querySelector('h1'); h.textContent = 'Your vault is open'; Mock.announce('Your vault is open'); var ms = parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--motion-slow')) || 0; setTimeout(function () { Mock.unlock(); }, ms ? ms + 350 : 0); }
  Mock.action('passkey-ok', function (el, a, ev, ctx) { if (a === 'unlock' && ctx.id !== 'p03' && ctx.wanted.needs !== 'V') { Mock.closeDialog(); Mock.unlock('#' + ctx.id + (/^(locked-part|waiting)$/.test(ctx.state) || ctx.state === 'ready' ? '' : '-' + ctx.state) + (ctx.arg ? '/' + ctx.arg : '')); Mock.toast('Your vault is open.', { icon: 'open' }); return; } if (a !== 'unlock' || !document.querySelector('.u-slab')) return passkeyOk(el, a, ev, ctx); Mock.closeDialog(); openVault(); });
  Mock.action('u-open', function () {
    var i = [].slice.call(document.querySelectorAll('[data-rk]')), bad = i.filter(function (x) { return x.value.length !== 4; })[0], old = document.querySelector('.u-key .k-er'); if (old) old.remove();
    i.forEach(function (x) { x.removeAttribute('aria-invalid'); });
    if (bad) { bad.setAttribute('aria-invalid', 'true'); bad.closest('.k-keyin').insertAdjacentHTML('afterend', '<p class="k-er" role="alert">' + ic('cross', { size: 's' }) + 'Group ' + bad.getAttribute('data-rk') + ' needs 4 characters. In this mock-up, type TEST in each group.</p>'); bad.focus(); return; }
    Mock.vault = { state: 'open', idle: 15, total: 60, idleEnd: '14:20', totalEnd: '15:05' }; Mock.go('#p03-after-recovery');
  });

  /* ================================================================ P04 Home: the form */
  function newest(n) { var k = function (d) { return d.uploaded.split('.').reverse().join(''); }; return D.docs.slice().sort(function (x, y) { return k(y).localeCompare(k(x)); }).slice(0, n); }
  function steps() {
    var s = [], split = D.uploads.filter(function (u) { return u.state === 'SPLIT_REVIEW'; })[0], n = D.toCheck(1970), p = D.papersHere(1970), d = D.docsToCheck(1970)[0], c = D.guideCount();
    if (split) s.push({ h: 'Decide how to split ' + split.name, t: split.pages + ' pages, probably ' + D.splitGroups().length + ' papers. The app reads them after your decision.', b: 'Check the split', href: '#p07/' + split.id, s: 'Split 1 scan' });
    if (n) s.push({ h: Kit.plural(n, 'value') + ' to check', t: 'Compare each amount with its paper. ' + d.name + ' comes first.', b: 'Check the values', href: '#p06/' + d.id, s: 'Check ' + Kit.plural(n, 'value') });
    if (p.missing) s.push({ h: Kit.plural(p.missing, 'paper') + ' missing', t: 'They were here last year.', b: 'Open the checklist', href: '#p11/1970', s: 'Add ' + Kit.plural(p.missing, 'missing paper') });
    s.push({ h: 'Fill in the return', t: c.ready + ' of ' + c.of + ' fields are ready to type into ZHprivateTax.', b: 'Open the fill guide', href: '#p12/1970', s: 'Open the fill guide' });
    return s;
  }
  Mock.bind('home-next', function () { var s = steps(), x = s[0]; return '<h2>' + esc(x.h) + '</h2><p>' + esc(x.t) + '</p><p>' + b(x.b, { kind: 'primary', href: x.href, iconAfter: 'arrow' }) + '</p>' + (s.length > 1 ? '<p class="h-then"><span>After this</span>' + s.slice(1).map(function (y) { return Kit.link(y.s, y.href); }).join('') + '</p>' : ''); });
  function hero(next, o) {
    o = o || {};
    return '<section class="h-top"><h1><span class="k-sr">Your form for the tax year </span>1970</h1><nav class="h-years" aria-label="Earlier years"><a href="#p10-frozen/1969"><b>1969</b><span>Filed, frozen copy</span></a><a href="#p10-archive/1968"><b>1968</b><span>Archive only</span></a></nav>' + next + '</section>';
  }
  function heroEmpty(next) { return '<section class="h-top"><h1><span class="k-sr">Your form for the tax year </span>1970</h1>' + next + '</section>'; }
  function beside() {
    var q = D.questions.filter(function (x) { return x.state === 'open'; }).slice(0, 3), field = {}; Object.keys(Form.questionsOf).forEach(function (f) { Form.questionsOf[f].forEach(function (k) { field[k] = f; }); });
    return '<section class="h-papers"><header class="h-head"><h2>Last papers</h2>' + Kit.link('All ' + D.docs.length + ' documents', '#p05') + '</header><ul>' + newest(5).map(function (d) { var f = Form.fieldsOfDoc(d.id); return '<li><a href="#p06/' + d.id + '" aria-label="' + esc(d.name) + '">' + Kit.paper(d.id, { marks: false }) + '</a><p>' + Kit.link(d.name, '#p06/' + d.id) + '</p><p class="k-sm">' + Kit.bind('doc-state', d.id) + '</p><p class="k-sm k-muted">' + (f.length ? 'Fills <span lang="de">' + f.map(function (x) { return esc(D.field[x].de); }).join(', ') + '</span>' : 'Fills no field') + '</p></li>'; }).join('') + '</ul></section>' +
      '<div class="h-two"><section><header class="h-head"><h2>Open questions</h2>' + Kit.link('All', '#p18') + '</header><ul class="h-q">' + q.map(function (x) { return '<li><a href="#p18/' + x.id + '">' + esc(x.title) + '</a><p class="k-sm k-muted">' + (field[x.id] ? 'Belongs to <span lang="de">' + esc(D.field[field[x.id]].de) + '</span>. ' : '') + esc(x.date) + '</p></li>'; }).join('') + '</ul></section>' +
      '<section><header class="h-head"><h2>Work in progress</h2>' + Kit.link('Show', '#p05') + '</header><ul class="h-w">' + D.uploads.map(function (u) { return '<li><b>' + esc(u.name) + '</b><span class="k-sm">' + Kit.jobState(u.state, u) + '</span></li>'; }).join('') + '</ul><p class="k-sm k-muted">' + esc(D.uploadEstimate) + '.</p></section></div>';
  }
  function mapHead() { return '<div class="h-maphead"><p><b class="k-fig">' + Kit.bind('fields-checked', '') + '</b><span>of ' + D.map().length + ' fields are checked by you</span></p>' + Form.legend() + '</div>'; }
  Mock.page('p04', {
    render: function (ctx) {
      var s = ctx.state, next = '<div class="h-next">' + Kit.bind('home-next', '', 'div') + '</div>';
      if (s === 'empty') return heroEmpty('<div class="h-next h-new"><div><h2>Your vault is empty and only you have the keys.</h2><ol class="h-3"><li><b>Upload papers</b><span>PDF, photo or scan.</span></li><li><b>Check what the app read</b><span>Each yes turns a field orange.</span></li><li><b>Use the fill guide</b><span>Type the amounts into ZHprivateTax.</span></li></ol></div></div>') +
        '<div class="h-start">' + Kit.fileDrop() + '<section class="h-house"><h2>Who belongs to your household?</h2><p>Persons decide which fields the form has. You can change them later.</p><p>' + b('Add persons', { href: '#p22' }) + '</p></section></div>' +
        '<section class="h-ghost"><header class="h-head"><h2>This is the form. Each field waits for a paper.</h2></header>' + Form.map({ ghost: true }) + '</section>';
      if (s === 'loading') return heroEmpty('<div class="h-next" aria-hidden="true">' + Kit.skeleton([{ w: 80, h: 2.5 }, { w: 55, h: 1.5 }, { w: 40, h: 3 }]) + '</div>') + '<p class="k-st" role="status">' + Kit.work() + 'The form is loading</p><div aria-busy="true" class="h-load" aria-hidden="true">' + Form.map({ ghost: true }) + '</div>';
      if (s === 'preparing') return heroEmpty('<div class="h-next"><div><h2>Your documents are being prepared.</h2><p>The vault was opened a moment ago. The form fills by itself in a few seconds, you do not have to load the page again.</p><p class="k-st" role="status">' + Kit.work() + 'Preparing</p></div></div>') + '<section class="h-ghost">' + Form.map({ ghost: true }) + '</section>';
      if (s === 'error') return hero('<div class="h-next">' + Kit.bind('home-next', '', 'div') + '</div>') + Kit.errorPanel('The form cannot be shown.', 'Your papers and values are not affected. Try again. If it happens again, give the operator the number under “Details”.') + beside();
      if (s !== 'ready' && s !== 'waiting') return null;
      return hero(next) + (s === 'waiting' ? Kit.notice('info', '2 files wait in the queue.', 'They continue only while your vault is open (until ' + D.vault.totalEnd + ').', { icon: 'clock', actions: b('Show the files', { size: 's', href: '#p05-waiting' }) }) : '') + mapHead() + Form.map({ open: '' }) + '<p class="h-law">This is not a tax calculation. The totals use what is on your papers. ZHprivateTax calculates the result.</p>' + beside();
    }
  });

  /* ================================================================ P06 Document */
  var DETAIL = { type: 'Type', year: 'Tax year', person: 'Person', issuer: 'Issuer' }, filter = 'open';
  function detailText(d, k) { return k === 'type' ? D.types[d.type].en : k === 'year' ? d.year : k === 'person' ? (d.person ? D.persons[d.person].name : d.details.person === 'checked' ? 'Household' : null) : d.issuer; }
  Mock.bind('doc-details', function (id) {
    var d = D.doc[id]; return Object.keys(DETAIL).map(function (k) { var st = d.details[k], t = detailText(d, k); return '<li data-s="' + st + '"><span class="k-sm">' + DETAIL[k] + '</span><b>' + Kit.text(t) + '</b>' + Kit.valueState(st) + (st === 'checked' ? '' : t === null || st === 'unclear' ? b('Enter', { size: 's', panel: 'details', arg: id }) : b('Check', { size: 's', act: 'detail-check', arg: id + '.' + k, attrs: { 'aria-label': 'Check: ' + DETAIL[k] } })) + '</li>'; }).join('');
  });
  Mock.action('detail-check', function (el, a) { a = a.split('.'); D.doc[a[0]].details[a[1]] = 'checked'; Mock.changed({ detail: a[1] }); Mock.announce(DETAIL[a[1]] + ': checked by you'); });
  Mock.bind('doc-bar', function (id) { var a = D.live(id).length, o = D.unchecked(id).length; return a ? Kit.progress(a - o + ' of ' + a + ' values checked', a - o, a, o ? o + ' to check' : 'done', { yes: true }) : ''; });
  Mock.bind('doc-next', function (id) { var n = D.nextDoc(id), done = !D.unchecked(id).length; return n ? b('Next document to check', { kind: done ? 'primary' : 'secondary', href: '#p06/' + n.id, iconAfter: 'arrow' }) : b('Back to the form', { kind: done ? 'primary' : 'secondary', href: '#p04', icon: 'back' }); });
  function docMenu(d) { return Kit.menu('Actions for this document', [{ label: 'Change details', icon: 'edit', panel: 'details', arg: d.id }, { label: 'Download original', icon: 'download', act: 'download', arg: d.name }, { label: 'Read values again', icon: 'machine', toast: 'The app reads the values again. Checked values stay.' }, { label: 'Read the text again', icon: 'reload', toast: 'The app reads the text again.' }].concat(d.scan || d.pages > 1 ? [{ label: 'Split', icon: 'split', href: '#p07/u1' }] : []).concat([{ label: 'Delete', icon: 'delete', dialog: 'delete-document', arg: d.id, danger: true, line: true }])); }
  function docHead(d, o) { o = o || {}; return '<header class="d-head"><div><h1>' + esc(o.name || d.name).replace(/-/g, '-<wbr>') + '</h1><p>' + (o.sub || (d.year ? d.year + ', ' : '') + '<span lang="de">' + esc(D.types[d.type].de) + '</span> of ' + esc(d.issuer)) + '</p></div>' + (o.menu === false ? '' : docMenu(d)) + '</header>'; }
  function valueArea(d) {
    var open = filter === 'open' && D.unchecked(d.id).length > 0;
    return '<div class="d-vhead"><h2>Values</h2>' + Kit.segmented('Which values', [{ value: 'open', label: 'To check' }, { value: 'all', label: 'All' }], { value: open ? 'open' : 'all', act: 'doc-filter' }) + '</div><div data-values>' + Kit.valueList(d.id, { filter: open ? 'open' : 'all', compact: true }) + '</div><div class="d-vfoot">' + b('Add a value', { icon: 'plus', kind: 'quiet', panel: 'add-value', arg: d.id }) + Kit.disclosure('Keys in this list', '<p class="k-sm">Arrows move, Enter checks and goes on, E corrects, D marks as not a value, H shows the history. In the page: plus, minus and 0.</p>') + '</div>';
  }
  Mock.panelDef('add-value', function () { return { title: 'Add a value', body: Kit.select('Field', ['Part for meals', 'Other costs', 'Date']) + Kit.moneyInput('Amount', {}) + '<p class="k-sm k-muted">Click a word on the page to take its text and its place.</p>', foot: b('Save', { kind: 'primary', act: 'close-panel', toast: 'Saved as checked by you.' }) + b('Cancel', { act: 'close-panel' }) }; });
  Mock.action('doc-filter', function (el, a) { filter = a; var id = document.querySelector('[data-doc]').getAttribute('data-doc'); document.querySelector('[data-values]').innerHTML = Kit.valueList(id, { filter: a, compact: true }) || ''; var f = document.querySelector('[data-values] [data-vi]'); if (f) Mock.activate(f.getAttribute('data-vi')); else document.querySelector('[data-values]').innerHTML = '<p>All values are checked.</p>'; });
  function fills(d) {
    var f = Form.fieldsOfDoc(d.id); if (!f.length) return '<section class="d-fills"><h2>On the form</h2><p class="d-none">' + (d.duplicate === 'open' ? 'This paper does not count until you decide if it is a duplicate.' : d.year === 1970 || !d.year ? 'This paper fills no field. It stays searchable in your vault.' : 'This paper belongs to ' + d.year + '. It fills no field of 1970.') + '</p></section>';
    return '<section class="d-fills"><h2>What it fills on the form</h2><div data-n="' + f.length + '">' + f.map(function (x) { return Form.cell(x, { size: f.length === 1 ? 2 : 1, place: false, notes: false }); }).join('') + '</div></section>';
  }
  function hitBar(d) { var h = Form.hit; if (!h || h.doc !== d.id) return ''; return '<div class="d-hit"><p>' + ic('search', { size: 's' }) + '<span><b>Hit ' + (h.i + 1) + ' of ' + h.hits.length + '</b> for “' + esc(h.q) + '”</span></p>' + Kit.iconButton('left', 'Previous hit', { act: 'd-hit', arg: -1 }) + Kit.iconButton('right', 'Next hit', { act: 'd-hit', arg: 1 }) + Kit.link('Back to the search', '#p08') + '</div>'; }
  Mock.action('d-hit', function (el, a) { var h = Form.hit; h.i = (h.i + +a + h.hits.length) % h.hits.length; Mock.refresh(); Mock.announce('Hit ' + (h.i + 1) + ' of ' + h.hits.length); });
  function docPage(left, right, d) { return '<div class="d f-bleed" data-doc="' + d.id + '">' + Kit.splitPane('<div class="d-view">' + left + '</div>', '<div class="d-side">' + right + '</div>', 54) + '</div>'; }
  function noPage(title, text, actions) { return '<div class="d-nopage">' + Kit.emptyArt() + '<h2>' + esc(title) + '</h2><p>' + esc(text) + '</p>' + (actions ? '<div class="k-row">' + actions + '</div>' : '') + '</div>'; }
  var dl = function (n) { return b('Download original', { icon: 'download', act: 'download', arg: n }); };
  var DOCOF = { duplicate: 'd13', 'no-consent': 'd28', 'no-values': 'd28', 'all-checked': 'd05' };
  function docOf(ctx) { return D.doc[ctx.arg] || D.doc[DOCOF[ctx.state]] || D.doc.d07; }
  Mock.page('p06', {
    locate: function (ctx) { var d = docOf(ctx), f = Form.fieldsOfDoc(d.id); if (/reading|failed|blocked|not-found|error|loading/.test(ctx.state)) return {}; return { fields: f, text: f.length ? 'This paper fills ' + Kit.plural(f.length, 'field') : 'This paper fills no field' }; },
    render: function (ctx) {
      var s = ctx.state, d = docOf(ctx), u = { reading: D.uploads[1], failed: D.uploads[3], blocked: D.uploadBlocked }[s];
      if (ctx.arg && !D.doc[ctx.arg] && !D.uploads.concat([D.uploadBlocked]).some(function (x) { return x.id === ctx.arg; })) s = 'not-found';
      if (s === 'not-found') return Form.head({ title: 'Document' }) + Kit.emptyState('This does not exist, or it was deleted.', '', b('Show all documents', { kind: 'primary', href: '#p05' }));
      if (s === 'error') return Form.head({ title: 'Document' }) + Kit.errorPanel('This document cannot be shown.', 'The original is safe. Try again. If it happens again, give the operator the number under “Details”.');
      if (s === 'loading') return docPage('<div class="d-nopage" aria-hidden="true"><div class="d-blank">' + Kit.skeleton([{ w: 30, h: 1.5 }, { w: 60, h: 2.5 }, { w: 100, h: 1.5 }, { w: 92, h: 1.5 }, { w: 97, h: 1.5 }, { w: 45, h: 1.5 }]) + '</div></div>', '<header class="d-head"><h1>Document</h1></header><p class="k-st" role="status">' + Kit.work() + 'Loading the page and the values</p>' + Kit.skeleton([{ h: 9 }, { h: 4.75 }, { h: 4.75 }, { h: 4.75 }]), d);
      if (u) {
        var head = docHead(d, { name: u.name, sub: 'Sent on ' + u.at + ', ' + u.size, menu: false });
        if (s === 'reading') return docPage(noPage('The page images are not ready.', 'You can already open the original file.', dl(u.name)), head + '<section class="d-box"><h2>' + Kit.jobState('READING', { step: u.step }) + '</h2><p>The values appear here by themselves. You can leave this page.</p>' + b('Cancel', { toast: 'Reading is stopped. The file stays stored.' }) + '</section>', d);
        if (s === 'failed') return docPage(noPage('There is no page to show.', 'The app could not open the file.', dl(u.name)), head + Kit.notice('danger', 'Reading failed.', D.failures[u.code][0]) + '<div class="k-row">' + b('Upload the file again', { kind: 'primary', panel: 'upload' }) + b('Read again', { toast: 'The app reads the file again.' }) + b('Add a value', { kind: 'quiet', panel: 'add-value' }) + '</div>', d);
        return docPage(noPage('No image and no download.', 'The app does not open this file, to protect your computer.'), head + Kit.notice('danger', 'Virus found.', 'The file can only be deleted. It never became a document, and nothing was read from it.') + '<div class="k-row">' + b('Delete file', { kind: 'danger', dialog: 'delete-upload', arg: u.id }) + '</div>', d);
      }
      var first = D.unchecked(d.id)[0] || d.values[0], at = Form.hit && Form.hit.doc === d.id ? Form.hit.hits[Form.hit.i] : null, view = (at ? hitBar(d) : '') + Kit.pageViewer(d.id, { active: first && first.id, page: at ? at.page : 1, hit: at ? at.value : null }), top = docHead(d), det = '<section class="d-det"><h2>Details</h2><ul data-bind="doc-details" data-arg="' + d.id + '">' + Kit.binds['doc-details'](d.id) + '</ul></section>', add = b('Add a value', { icon: 'plus', panel: 'add-value', arg: d.id });
      if (s === 'no-consent') return docPage(view, top + Kit.notice('info', 'The text is read.', 'Values are read only with your AI consent.', { actions: b('Add consent', { kind: 'primary', dialog: 'ai-consent-read' }) + b('Add values by hand', { panel: 'add-value' }) }) + det, d);
      if (!d.values.length) return docPage(view, top + '<section class="d-box"><h2>No values were found.</h2><p>The text can be searched. If you see an amount on the page, add it yourself.</p><div class="k-row">' + add + '</div></section>' + det + fills(d), d);
      var dup = d.duplicateOf && d.duplicate === 'open' ? '<section class="d-dup">' + Kit.notice('warning', 'This may be the same paper as ' + D.doc[d.duplicateOf].name + '.', 'Why: ' + d.duplicateWhy + '. It does not count in the year until you decide.', { icon: 'duplicate', actions: b('Same paper', { size: 's', act: 'dup', arg: 'same' }) + b('Not a duplicate', { size: 's', act: 'dup', arg: 'no' }) + b('Show both', { size: 's', kind: 'quiet', act: 'dup-both' }) }) + '</section>' : d.duplicate === 'same' ? Kit.notice('info', 'You said that this is the same paper as ' + D.doc[d.duplicateOf].name + '.', 'It does not count in the year.', { icon: 'duplicate', actions: b('Delete this copy', { size: 's', dialog: 'delete-document', arg: d.id }) + b('Decide again', { size: 's', kind: 'quiet', act: 'dup', arg: 'open' }) }) : '';
      return docPage(view, top + dup + fills(d) + (s === 'all-checked' || !D.unchecked(d.id).length ? '<section class="d-box"><h2>All values are checked.</h2><p>Nothing waits on this paper.</p></section>' : '') + Kit.bind('doc-bar', d.id, 'div') + '<section>' + valueArea(d) + '</section>' + det + '<div class="d-next">' + Kit.bind('doc-next', d.id) + '</div>', d) + '<div class="d-thumb" data-thumb hidden></div>';
    },
    mount: function (el, ctx) {
      var a = el.querySelector('[data-vi][tabindex="0"]'); if (a && !(Form.hit && Form.hit.doc === docOf(ctx).id)) { Mock.activate(a.getAttribute('data-vi')); }
      thumb();
    },
    onActivate: function () { thumb(); }, onChange: function () { thumb(); }
  });
  // phone: check and correct with the thumb
  function thumb() {
    var t = document.querySelector('[data-thumb]'), v = D.values[Mock.active]; if (!t) return; if (!v || !document.querySelector('[data-vi="' + v.id + '"]')) { t.hidden = true; return; } t.hidden = false;
    t.innerHTML = '<p><b>' + esc(v.en) + '</b><span>' + Kit.valueState(v.state) + '</span></p>' + (v.state === 'checked' ? b('Take it back', { act: 'uncheck', arg: v.id }) : v.inputs ? b('Calculation', { act: 'show-calc', arg: v.id }) : v.state === 'unclear' ? b('Enter', { kind: 'primary', act: 'correct', arg: v.id }) : b('Correct', { act: 'correct', arg: v.id }) + b('Check', { kind: 'primary', act: 'check', arg: v.id }));
  }
  Mock.action('dup', function (el, a) { var d = D.doc[document.querySelector('[data-doc]').getAttribute('data-doc')]; d.duplicate = a; Mock.go('#p06/' + d.id); Mock.toast(a === 'same' ? 'Marked as the same paper. Nothing is deleted.' : a === 'no' ? 'Marked as its own paper. It counts in the year.' : 'The question is open again.'); });
  Mock.action('dup-both', function () { var d = D.doc[document.querySelector('[data-doc]').getAttribute('data-doc')], o = D.doc[d.duplicateOf]; Mock.panel({ title: 'Two papers side by side', body: '<div class="d-both" data-full>' + [d, o].map(function (x) { return '<div><p class="k-b">' + esc(x.name) + '</p><p class="k-sm k-muted">Sent on ' + esc(x.uploaded) + '</p>' + Kit.paper(x.id, { marks: false }) + '</div>'; }).join('') + '</div>', foot: b('Same paper', { act: 'dup', arg: 'same' }) + b('Not a duplicate', { act: 'dup', arg: 'no' }) }); });

  /* ================================================================ P10 Year overview: the account of one year */
  function yearOf(ctx) { return /^\d{4}$/.test(ctx.arg || '') ? +ctx.arg : ctx.state === 'frozen' ? 1969 : ctx.state === 'archive' ? 1968 : 1970; }
  var GROUPS = [['Income', '+', 'What came in'], ['Deductions', '−', 'What goes off'], ['Wealth and debts', '', 'What you had at the end of the year']];
  function yRow(y, s) {
    var vals = s.values;
    return '<details class="y-row"' + (vals.length ? '' : ' data-none') + '><summary><span class="y-name"><b>' + esc(s.en) + '</b><small lang="de">' + esc(s.de) + '</small></span><span class="y-marks" aria-hidden="true">' + vals.map(function (v) { return '<span data-bind="value-dot" data-arg="' + v.value.id + '">' + Kit.dot(v.value.state) + '</span>'; }).join('') + '</span><span class="y-note">' + (vals.length ? Kit.bind('section-open', y + ':' + s.id) : 'No paper') + '</span><b class="y-sum">' + Kit.bind('section-total', y + ':' + s.id) + '</b><span class="y-more">' + ic('down') + '<span class="k-sr">Show values</span></span></summary><div>' +
      (vals.length ? Kit.table({ caption: 'Values of ' + s.en, cols: [{ label: 'Value' }, { label: 'Person' }, { label: 'Document' }, { label: 'State' }, { label: 'Amount', r: true }], rows: vals.map(function (v) { return { cells: ['<b>' + esc(v.value.en) + '</b>' + (v.sign < 0 ? ' <span class="k-muted">taken off</span>' : ''), Kit.person(v.doc.person), Kit.link(v.doc.name, '#p06/' + v.doc.id), Kit.bind('value-state', v.value.id), Kit.bind('value', v.value.id)] }; }) }) : '<p>There is no paper for this part. ' + b('Upload documents', { kind: 'quiet', size: 's', panel: 'upload' }) + '</p>') + '</div></details>';
  }
  Mock.bind('value-dot', function (v) { return Kit.dot(D.values[v].state); });
  function yState(y, i) {
    var w = { DRAFT: 'The return is a draft', READY: 'The return is ready', FROZEN: 'Filed on ' + i.filedOn }[i.filing] || 'No return';
    return '<section class="y-state"><h2>' + esc(w) + '</h2>' + (i.filing === 'FROZEN' ? '<p>The frozen copy never changes. Here you see the live data.</p>' + b('Show the frozen copy', { kind: 'primary', href: '#p14/z1' }) : '<p>' + Kit.bind('guide-ready', '') + ' to type. You can freeze the copy after you filed it.</p>' + b('Open the fill guide', { kind: 'primary', href: '#p12/' + y })) + '</section>';
  }
  Mock.page('p10', {
    render: function (ctx) {
      var s = ctx.state, y = yearOf(ctx), i = D.yearInfo(y), p;
      function head(lead) { return '<header class="y-head"><h1><span class="k-sr">Overview of the year </span>' + y + '</h1><p class="y-law">' + (lead || 'This is not a tax calculation. Totals use only checked values.') + '</p></header>'; }
      if (s === 'loading') return head() + '<div aria-busy="true">' + GROUPS.map(function (g) { return '<section class="y-group"><h2>' + g[0] + '</h2>' + Kit.skeleton([{ h: 4 }, { h: 4 }, { h: 4 }]) + '</section>'; }).join('') + '</div><p class="k-st" role="status">' + Kit.work() + 'Loading</p>';
      if (s === 'error') return head() + Kit.errorPanel('The overview cannot be shown.', 'Your values are not affected. Try again.');
      if (s === 'empty') return head() + Kit.emptyState('No document for this year.', 'Upload the papers of ' + y + '. The app finds the year on each paper, and you confirm it.', b('Upload documents', { kind: 'primary', panel: 'upload' }));
      if (y === 1968) { var d = D.doc.d27; return head('The app can show and compare this year, but not prepare its return.') + '<div class="y-cols"><div><section class="y-group"><h2>From the filed return<small>' + Kit.link(d.name, '#p06/d27') + '</small></h2><ul class="y-flat">' + d.values.map(function (v) { return '<li><span class="y-name"><b>' + esc(v.en) + '</b><small lang="de">' + esc(v.de) + '</small></span>' + Kit.valueState(v.state) + '<b class="y-sum">' + Kit.money(v.amount) + '</b></li>'; }).join('') + '</ul></section></div><aside class="y-aside"><section class="y-state"><h2>Archive only</h2><p>Read, searchable, for comparison.</p>' + b('Compare years', { kind: 'primary', href: '#p15' }) + '</section></aside></div>'; }
      p = D.papersHere(y);
      return (y === 1969 ? Kit.notice('info', 'Filed on ' + i.filedOn + '.', 'You see the live data.', { bar: true, icon: 'frozen', actions: Kit.link('Show the frozen copy', '#p14/z1') }) : s === 'partial' ? Kit.notice('info', '2 documents of this year are still read.', 'The numbers can change.', { bar: true, icon: 'clock', actions: Kit.link('Show them', '#p05-waiting') }) : '') + head() +
        '<div class="y-cols"><div>' + GROUPS.map(function (g) { return '<section class="y-group"><h2>' + g[0] + '<small>' + g[2] + '</small></h2>' + D.overview(y).filter(function (x) { return x.group === g[0]; }).map(function (x) { return yRow(y, x); }).join('') + '</section>'; }).join('') + '</div><aside class="y-aside">' + yState(y, i) +
        '<section><h2>Still open</h2><ul class="y-open">' + (i.toCheck ? '<li><a href="#p06/' + D.docsToCheck(y)[0].id + '"><b>' + Kit.bind('to-check', y) + '</b> values to check</a></li>' : '') + (p.missing ? '<li><a href="#p11/' + y + '"><b>' + p.missing + '</b> papers missing</a></li>' : '') + (y === 1970 ? '<li><a href="#p18"><b>' + Kit.bind('questions-open', '') + '</b> open questions</a></li>' + (i.duplicates ? '<li><a href="#p06/d13"><b>' + i.duplicates + '</b> possible duplicate, not counted</a></li>' : '') : '') + (!i.toCheck && !p.missing && y !== 1970 ? '<li>Nothing is open in this year.</li>' : '') + '</ul></section>' +
        (y === 1970 ? '<section><h2>Found by the app</h2><ul class="y-find">' + D.findings.slice(2).map(function (f) { return '<li><b>' + esc(f.kind) + '</b><p>' + esc(f.text) + '</p>' + Kit.link(f.link, f.href) + '</li>'; }).join('') + '</ul></section><section><h2>Year analysis</h2><p>The app compares ' + y + ' with 1969. The AI explains what it finds.</p><p>' + b('Analyse this year', { icon: 'analyst', href: '#p16-year' }) + '</p></section>' : '<section><h2>Compare</h2><p>' + Kit.link('Compare 1969 with 1970', '#p15') + '</p></section>') + '</aside></div>';
    }
  });

  /* ================================================================ P12 Fill guide: the form, enlarged */
  var SHORT = { persons: 'Personalien', income: 'Einkünfte', job: 'Berufsauslagen', premiums: 'Prämien', securities: 'Wertschriften', debts: 'Schulden', health: 'Krankheitskosten', deductions: 'Abzüge', result: 'Einkommen', assets: 'Vermögen' };
  var at = { sec: 'income', field: 'net1', level: 'sections' }, entries = {}, editing = false, undo = null;
  function secOf(id) { return D.guideSections.filter(function (s) { return s.id === id; })[0]; }
  function place(ctx) {
    var a = ctx.arg || ''; if (D.field[a]) { at = { sec: D.field[a].sec, field: a, level: 'field' }; } else if (secOf(a)) { at = { sec: a, field: (D.guideOf(a)[0] || { field: {} }).field.id, level: 'section' }; } else at.level = 'sections'; editing = false;
  }
  Mock.bind('g-secs', function () { return D.guideSections.map(function (s) { var l = D.guideOf(s.id), c = D.guideCount(s.id), q = s.own.filter(function (k) { return D.own[k].a === null; }).length; return '<button type="button" data-act="g-sec" data-arg="' + s.id + '" data-key="gs-' + s.id + '"' + (s.id === at.sec ? ' aria-current="true"' : '') + '><span class="g-marks" aria-hidden="true">' + (l.length ? l.map(function (r) { return '<i data-mf="' + r.field.id + '" data-on data-s="' + D.mapState(r.field.id) + '"></i>'; }).join('') : s.own.map(function (k) { return '<i data-mf data-on data-s="' + (D.own[k].a === null ? 'none' : 'checked') + '"></i>'; }).join('')) + '</span><b lang="de">' + esc(SHORT[s.id]) + '</b><small>' + (l.length ? c.ready + ' of ' + c.of + ' ready' : q ? Kit.plural(q, 'answer') + ' missing' : 'Answered') + '</small></button>'; }).join(''); });
  Mock.bind('g-main', function () {
    var s = secOf(at.sec), l = D.guideOf(s.id), i = D.guideSections.indexOf(s), nx = D.guideSections[i + 1], pr = D.guideSections[i - 1];
    return '<h2 lang="de" tabindex="-1" id="g-title">' + esc(s.de) + '<small lang="en">' + esc(s.en) + '</small></h2>' + (s.own.length ? '<div class="g-ask"><h3>Questions without a paper</h3>' + s.own.map(Form.question).join('') + '</div>' : '') +
      (l.length ? '<div class="g-list" role="group" aria-label="Fields of this section">' + l.map(function (r) { return Form.cell(r.field.id, { act: 'g-field', size: 1, place: false, attrs: ' data-key="gf-' + r.field.id + '"' + (r.field.id === at.field ? ' aria-current="true"' : '') }); }).join('') + '</div>' : '') + (s.complete ? '<div class="g-ask">' + Form.question(s.complete) + '</div>' : '') +
      '<p class="g-turn">' + (pr ? b(SHORT[pr.id], { kind: 'quiet', icon: 'left', act: 'g-sec', arg: pr.id }) : '') + (nx ? b(SHORT[nx.id], { kind: 'quiet', iconAfter: 'right', act: 'g-sec', arg: nx.id, cls: 'g-nx' }) : '') + '</p>';
  });
  Mock.bind('g-detail', function () {
    var id = at.field, x = D.field[id]; if (!x) return '<div class="g-hint"><p>This section has no amounts. Answer the questions, then go on.</p></div>'; var r = D.guideField(id), e = entries[id], l = D.guide.map(function (f) { return f.id; }), i = l.indexOf(id), ready = D.isReady(r);
    var amounts = r.two ? '<div class="g-two"><div><span>State tax</span>' + Kit.money(r.s) + (ready && r.s !== null ? b('Copy', { size: 's', kind: 'primary', icon: 'copy', act: 'g-copy', arg: D.fmt(r.s), attrs: { 'aria-label': 'Copy the amount for the state tax' } }) : '') + '</div><div><span>Federal tax</span>' + Kit.money(r.f) + (ready && r.f !== null ? b('Copy', { size: 's', icon: 'copy', act: 'g-copy', arg: D.fmt(r.f), attrs: { 'aria-label': 'Copy the amount for the federal tax' } }) : '') + '</div></div>' : '<div class="g-one">' + Kit.money(r.s) + (r.state === 'READY' ? b('Copy', { kind: 'primary', icon: 'copy', act: 'g-copy', arg: D.fmt(r.s) }) : '') + '</div>';
    var say = { NEEDS_CHECK: r.open && r.open.length ? '<div class="g-first">' + Kit.valueState(D.mapState(id) === 'none' ? 'unclear' : D.mapState(id), 'Check first') + '<p>The amount is not proven yet, so there is no copy button.</p>' + r.open.slice(0, 1).map(function (v) { return b('Check ' + Kit.plural(Form.openValues(id).length, 'value'), { kind: 'primary', href: '#p06/' + D.values[v].doc }); }).join('') + '</div>' : '<div class="g-first">' + Kit.valueState('unclear', 'Check first') + '<p>Answer ' + Kit.plural(r.questions.length, 'question') + '. Then the amount appears.</p></div>', EMPTY: '<p>Nothing to fill. If you have an amount that is on no paper, write your own entry.</p>', NOT_SUPPORTED: '<p>The app does not know this field. Fill it in yourself.</p>', IMPORT_IN_FORM: '<div class="g-first"><p><b>Import this PDF in ZHprivateTax. Do not type the lines.</b> Use the total to compare.</p>' + b('Download original', { kind: 'primary', icon: 'download', act: 'download', arg: x.doc ? D.doc[x.doc].name : '' }) + '</div>' }[r.state] || '';
    if (r.state === 'NEEDS_CHECK' && r.questions.length) say += '<div class="fs-ask">' + r.questions.map(Form.question).join('') + '</div>';
    return '<header class="g-dh"><p class="k-sm">' + (x.code ? 'Field ' + esc(x.code) : 'No number') + (x.no ? ', line ' + esc(x.no) : '') + '</p><h2 lang="de" tabindex="-1" id="g-dt">' + esc(x.de) + '</h2><p>' + esc(x.en) + '</p></header>' + (r.state === 'EMPTY' || r.state === 'NOT_SUPPORTED' ? '' : amounts) + say + (x.total && ready ? '<p class="k-sm k-muted">ZHprivateTax calculates this itself. Use it to compare.</p>' : '') +
      (x.terms.length ? '<section><h3>Calculation' + (r.two && r.s !== r.f ? ', state tax' : '') + '</h3>' + Kit.calculation(r.steps.s, r.s) + '</section>' + (r.two && r.s !== r.f ? '<section><h3>Calculation, federal tax</h3>' + Kit.calculation(r.steps.f, r.f) + '</section>' : '') : '') + Form.sourceRow(id) +
      '<section class="g-mine"><h3>My entry</h3>' + (editing ? '<form data-act="g-save">' + Kit.moneyInput('Your amount', { value: e ? e.amount : r.s === null ? '' : r.s, id: 'g-in' }) + Kit.input('Note', { value: e ? e.note : '', id: 'g-note', counter: 'max 4000' }) + '<div class="k-row">' + b('Save my entry', { kind: 'primary', size: 's', submit: true }) + b('Cancel', { size: 's', act: 'g-edit', arg: '0' }) + '</div></form>' : e ? '<p><b class="k-lg">' + Kit.money(e.amount) + '</b> Your entry' + (r.s !== null ? '. Calculated: ' + Kit.money(r.s) : '') + '</p>' + (e.note ? '<p class="k-sm">' + esc(e.note) + '</p>' : '') + b('Change', { size: 's', act: 'g-edit', arg: '1' }) : '<p class="k-sm">You can type another amount. The calculated amount stays beside it.</p>' + b('Write my own entry', { size: 's', act: 'g-edit', arg: '1' })) + '</section>' +
      '<nav class="g-step" aria-label="Fields">' + (i > 0 ? b('Previous', { icon: 'left', act: 'g-field', arg: l[i - 1] }) : '<span></span>') + (i < l.length - 1 ? b('Next', { iconAfter: 'right', act: 'g-field', arg: l[i + 1] }) : '') + '</nav>';
  });
  Mock.bind('g-count', function () { var c = D.guideCount(); return '<b class="k-fig">' + c.ready + '</b><span>of ' + c.of + ' fields are ready to type</span>'; });
  Mock.bind('g-foot', function () { var c = D.guideCount(), all = c.ready === c.of; return b('Attachments', { kind: all ? 'primary' : 'secondary', icon: 'attachment', href: '#p13/1970' }) + (all ? b('Freeze the filed copy', { icon: 'frozen', act: 'g-freeze', arg: 1 }) : b('Freeze the filed copy', { icon: 'frozen', off: Kit.plural(c.of - c.ready, 'field') + ' must be ready first.' })); });
  function gGo(level) { at.level = level; var g = document.querySelector('.g'); g.setAttribute('data-level', level); Mock.changed({ guide: 1 }); }
  Mock.action('g-sec', function (el, id) { at.sec = id; at.field = (D.guideOf(id)[0] || { field: {} }).field.id; editing = false; gGo('section'); var t = document.getElementById('g-title'); t.focus({ preventScroll: true }); if (phone()) window.scrollTo(0, 0); else if (el.closest('.g-turn')) document.querySelector('.g-secs').scrollIntoView(); });
  Mock.action('g-field', function (el, id) { var same = D.field[id].sec === at.sec, inList = !!el.closest('.g-list'); at.sec = D.field[id].sec; at.field = id; editing = false; gGo('field'); if (phone()) { window.scrollTo(0, 0); document.getElementById('g-dt').focus({ preventScroll: true }); } else { var n = document.querySelector('[data-key="gf-' + id + '"]'); if (n && inList && same) n.focus({ preventScroll: true }); else document.getElementById('g-dt').focus({ preventScroll: true }); } });
  Mock.action('g-up', function (el, a) { gGo(a); window.scrollTo(0, 0); });
  Mock.action('g-edit', function (el, a) { editing = a === '1'; Mock.changed({ guide: 1 }); var i = document.getElementById('g-in'); if (i) i.focus(); });
  Mock.action('g-save', function () { var i = document.getElementById('g-in'), m = Mock.parseMoney(i.value); if (m === null) { Form.invalid(i, 'Write the amount like 0.01'); return; } entries[at.field] = { amount: m, note: document.getElementById('g-note').value }; editing = false; Mock.changed({ guide: 1 }); Mock.toast('Your entry is saved.'); });
  var hint = false;
  Mock.action('g-copy', function (el, a) { Mock.toast('Copied: ' + a + '.' + (hint ? '' : ' Other programs can read the clipboard.'), { icon: 'copy' }); hint = true; });
  document.addEventListener('keydown', function (ev) {
    var c = ev.target.closest && ev.target.closest('.g-list .fm-c'); if (!c || !document.querySelector('.g') || ev.metaKey || ev.altKey) return;
    var l = D.guideOf(at.sec).map(function (r) { return r.field.id; }), i = l.indexOf(c.getAttribute('data-f'));
    if (ev.key === 'ArrowDown' || ev.key === 'ArrowUp') { var n = l[i + (ev.key === 'ArrowDown' ? 1 : -1)]; ev.preventDefault(); if (n) Mock.actions['g-field'](c, n); }
    else if (ev.key.toLowerCase() === 'c' && !ev.ctrlKey) { var r = D.guideField(l[i]); if (r.state === 'READY' && r.s !== null) Mock.actions['g-copy'](c, D.fmt(r.s)); else Mock.toast('This field is not ready. There is nothing to copy.', { bad: true }); }
    else if (ev.ctrlKey && ev.key === 'ArrowRight') { var s = D.guideSections[D.guideSections.indexOf(secOf(at.sec)) + 1]; if (s) { ev.preventDefault(); Mock.actions['g-sec'](c, s.id); } }
  });
  // freeze: three steps in one panel
  Mock.panelDef('freeze', function (n) {
    n = +n || 1; var t = ['i_total', 'd_total', 'taxable', 'w_net'], body = [
      Kit.dateInput('Filing date', { value: '20.03.1970', hint: 'Not in the future.' }) + Kit.select('Receipt document', [{ value: '', label: 'None' }].concat(D.docs.filter(function (d) { return d.type === 'receipt'; }).map(function (d) { return { value: d.id, label: d.name }; })), { hint: 'Optional. Chosen from your vault.' }),
      '<p>These totals go into the copy.</p><ul class="g-totals">' + t.map(function (k) { var r = D.guideField(k); return '<li><span lang="de">' + esc(D.field[k].de) + '</span><b>' + Kit.money(r.s) + '</b></li>'; }).join('') + '</ul>',
      '<p class="g-never">The copy never changes. You can delete it only as a whole.</p><p>You say that this was filed. The app cannot prove it.</p>'][n - 1];
    return { title: 'Freeze the filed copy', body: Kit.stepper(['Date', 'Totals', 'Freeze'], n) + body, foot: (n < 3 ? b('Next', { kind: 'primary', act: 'g-freeze', arg: n + 1 }) : b('Freeze the filed copy', { kind: 'primary', icon: 'frozen', act: 'g-frozen' })) + (n > 1 ? b('Back', { act: 'g-freeze', arg: n - 1 }) : b('Cancel', { act: 'close-panel' })) };
  });
  Mock.action('g-freeze', function (el, n) { Mock.panel('freeze', n); });
  Mock.action('g-frozen', function () { Mock.closePanel(); Mock.toast('The copy is frozen. In this mock-up you see the copy of 1969.', { icon: 'frozen' }); Mock.go('#p14/z1'); });
  Mock.page('p12', {
    render: function (ctx) {
      var s = ctx.state, y = yearOf(ctx);
      function head(x) { return '<header class="g-head"><div><h1>Fill guide</h1><p>Working paper, not a tax form. You type the amounts into ZHprivateTax.</p></div>' + (x || '') + '</header>'; }
      if (s === 'loading') return head() + '<div class="g-secs" aria-hidden="true"><div class="g-secload">' + Kit.skeleton([{ h: 4 }]) + '</div></div><div class="f-pair" aria-busy="true"><div>' + Kit.skeleton([{ w: 50, h: 3 }, { h: 6 }, { h: 6 }, { h: 6 }]) + '</div><div>' + Kit.skeleton([{ h: 20 }]) + '</div></div><p class="k-st" role="status">' + Kit.work() + 'Loading</p>';
      if (s === 'error') return head() + Kit.errorPanel('The fill guide cannot be shown.', 'Your values are not affected. Try again.');
      if (s === 'empty') return head() + '<section class="g-new"><div><h2>Create the fill guide for this year.</h2><p>The app puts your checked values into the fields of the Zurich return, in the order of the form. Your papers stay as they are.</p><p>' + b('Create the fill guide', { kind: 'primary', href: '#p12/' + y, toast: 'The fill guide is created.' }) + '</p></div>' + Form.mini(null, { ghost: true }) + '</section>';
      if (s === 'not-supported' || y === 1968) return head() + Kit.emptyState('There is no fill guide for 1968.', 'A fill guide exists only for years that the app supports: 1969 and 1970.', b('Open the overview of 1968', { kind: 'primary', href: '#p10-archive/1968' }));
      if (undo) { undo(); undo = null; } if (s === 'all-ready' || s === 'freeze' || s === 'changed') undo = Form.pretendReady();
      place(ctx);
      return (s === 'changed' ? Kit.notice('info', 'Changed after filing.', 'The frozen copy of ' + D.frozen.filedOn + ' is not changed.', { icon: 'frozen', actions: b('Freeze again', { size: 's', act: 'g-freeze', arg: 1 }) + Kit.link('Show the frozen copy', '#p14/z1') }) : s === 'all-ready' ? Kit.notice('checked', 'All fields are ready.', 'Next: collect the papers that you hand in.') : '') +
        head('<p class="g-count" data-bind="g-count" data-arg="">' + Kit.binds['g-count']() + '</p>') + (D.yearInfo(1970).duplicates && !undo ? '<p class="g-dup k-sm">' + ic('duplicate') + '<span>' + Kit.plural(D.yearInfo(1970).duplicates, 'paper') + ' is not counted, because you must decide if it is a duplicate. ' + Kit.link('Decide', '#p06/d13') + '</span></p>' : '') + '<p class="g-phone k-sm k-muted">This page is easier to use on a computer.</p><div class="g" data-level="' + at.level + '"><nav class="g-secs" aria-label="Sections of the form">' + Kit.bind('g-secs', '', 'div') + '</nav><div class="g-up"><button type="button" class="fs-back" data-act="g-up" data-arg="sections" data-for="section">' + ic('back') + 'All sections</button><button type="button" class="fs-back" data-act="g-up" data-arg="section" data-for="field">' + ic('back') + 'All fields of this section</button></div><div class="g-cols"><section class="g-main" data-bind="g-main" data-arg="">' + Kit.binds['g-main']() + '</section><aside class="g-detail" aria-label="The chosen field"><div data-bind="g-detail" data-arg="">' + Kit.binds['g-detail']() + '</div></aside></div></div>' +
        '<footer class="g-foot"><p class="k-sm k-muted">Keys in the list: up and down move, C copies, Ctrl and right goes to the next section.</p><div class="k-row" data-bind="g-foot" data-arg="">' + Kit.binds['g-foot']() + '</div></footer>';
    },
    mount: function (el, ctx) {
      if (ctx.arg && D.field[ctx.arg] && !phone()) { var c = el.querySelector('.g-cols'); if (c) window.scrollTo(0, c.getBoundingClientRect().top + window.scrollY - 180); }
      if (ctx.state === 'freeze') Mock.panel('freeze', 1);
      return function () { if (undo) { undo(); undo = null; } };
    }
  });

  /* ================================================================ P17 Run and answer */
  // the answer of the run that still works, so that the mock-up can show the whole way
  D.answers.r6 = { statements: [{ type: 'amount', text: 'Premiums 1970, TEST Person 1', value: 'd06.premiums', cite: [1] }, { type: 'amount', text: 'Premiums 1969, TEST Person 1', value: 'd22.premiums', cite: [2] }, { type: 'explain', text: 'For TEST Person 1 the amount of 1970 is higher than the amount of 1969.' }, { type: 'unknown', text: 'I do not know the premiums of TEST Person 2 for 1970. There is no paper for them.' }], citations: [{ n: 1, kind: 'value', value: 'd06.premiums' }, { n: 2, kind: 'value', value: 'd22.premiums' }], proposals: [] };
  var RUN = { year: 'r2', running: 'r6', unknown: 'r3', refused: 'r4', failed: 'r5', cancelled: 'r7', withdrawn: 'r1' };
  var REASON = { SOURCE: 'A quote or its source could not be proven.', AMOUNT: 'An amount could not be proven.', FORMAT: 'The answer had a wrong form.' };
  function runOf(ctx) { return D.run[ctx.arg] || D.run[RUN[ctx.state]] || D.run.r1; }
  function aHead(r, o) { o = o || {}; return '<header class="a-head"><p class="a-meta"><span>' + (r.kind === 'year' ? 'Year analysis' : 'Your question') + ', ' + esc(r.at) + '</span>' + (o.ai ? Kit.machineMark('ai') : '') + '</p><h1>' + esc(r.q) + '</h1></header>'; }
  function used(r) { var p = D.providers[0]; return '<dl class="a-used"><div><dt>Documents</dt><dd>' + r.docs.map(function (d) { return Kit.link(D.doc[d].name, '#p06/' + d); }).join('<br>') + '</dd></div><div><dt>Provider and model</dt><dd>' + esc(p.name) + '<br>' + esc(p.model) + '</dd></div><div><dt>Corpus release</dt><dd>' + esc(D.corpusRelease) + '</dd></div><div><dt>Cost</dt><dd>' + Kit.money(r.cost) + '</dd></div></dl>'; }
  function aEnd(title, text, actions, r) { return '<section class="a-end"><h2>' + esc(title) + '</h2><p class="f-lead">' + text + '</p><div class="k-row">' + actions + '</div></section>' + Form.band('What was used', used(r)); }
  var again = function (k) { return b('Ask again', { kind: k || 'secondary', icon: 'reload', dialog: 'run-approval' }); }, save = function () { return b('Save as open question', { icon: 'question', act: 'a-save' }); };
  Mock.action('a-save', function () { var r = runOf(Mock.ctx); D.questions.unshift({ id: 'o' + (D.questions.length + 1), title: r.q, year: r.year, from: 'Analyst', run: r.id, date: D.now.date, docs: r.docs.slice(0, 1), sources: [], state: 'open', facts: [] }); Mock.changed({ question: 1 }); Mock.toast('Saved as open question.', { icon: 'question' }); });
  Mock.action('a-stop', function (el, id) { var r = D.run[id]; r.state = 'CANCELLED'; r.cost = 0; Mock.go('#p17/' + id); Mock.toast('The run is stopped.', { icon: 'stop' }); });
  Mock.page('p17', {
    locate: function (ctx) { var f = Form.fieldsOfDocs(runOf(ctx).docs); return { fields: f, text: f.length ? 'The papers of this question fill ' + Kit.plural(f.length, 'field') : 'This question belongs to no field' }; },
    render: function (ctx) {
      var s = ctx.state, r = runOf(ctx), a = D.answers[r.id];
      if (s === 'loading') return '<header class="a-head"><h1>Answer</h1></header>' + Kit.loading('Loading the answer');
      if (s === 'error') return '<header class="a-head"><h1>Answer</h1></header>' + Kit.errorPanel('This answer cannot be shown.', 'It is still stored. Try again.');
      if (s === 'ready' && r.state !== 'ANSWERED') s = r.state.toLowerCase();
      if (s === 'running' && r.state !== 'ANSWERED') return aHead(r) + '<div class="a-run f-pair"><div data-run>' + Kit.runProgress('running', r.minutes, r.docs.length) + '</div><aside><h2 data-run-t>The analyst works.</h2><p data-run-p>It works in a separate closed environment, so this page cannot show what it reads. You can leave this page. If the vault locks now, the work can finish, and the answer waits for your unlock.</p><div class="k-row" data-run-b>' + b('Stop', { icon: 'stop', act: 'a-stop', arg: r.id }) + b('Back to the list', { kind: 'quiet', href: '#p16' }) + '</div></aside></div>' + Form.band('Sent for this question', used(r));
      if (s === 'unknown') return aHead(r) + aEnd('I do not know.', 'No official source in the library answers this. The app does not guess.', b('Save as open question', { kind: 'primary', icon: 'question', act: 'a-save' }) + again() + b('Look at the official sources', { kind: 'quiet', href: '#p19' }), r);
      if (s === 'refused') return aHead(r) + aEnd('The app blocked this answer, because a check failed.', REASON[r.reason] + ' So the answer is not shown. The cost is charged: ' + Kit.money(r.cost) + '.', again('primary') + save(), r);
      if (s === 'failed') return aHead(r) + aEnd('There is no answer.', esc(D.failures[r.code][0]) + ' Nothing was charged. Your papers are not affected.', b('Try again', { kind: 'primary', icon: 'reload', dialog: 'run-approval' }) + b('Back to the list', { href: '#p16' }), r);
      if (s === 'cancelled') return aHead(r) + aEnd('You stopped this run.', 'The cost until then: ' + Kit.money(r.cost || 0) + '.', again('primary') + b('Back to the list', { href: '#p16' }), r);
      var wd = s === 'withdrawn', un = a.statements.filter(function (x) { return x.value && D.values[x.value].state !== 'checked'; });
      return (wd ? Kit.notice('danger', 'Source [1] was withdrawn on 15.03.1970.', 'Do not use this answer without a new check.', { actions: b('Ask again', { kind: 'primary', size: 's', dialog: 'run-approval' }) + Kit.link('Show the source', '#p20-withdrawn/s1.3') }) : '') + aHead(r, { ai: true }) +
        (a.findings ? Form.band('Found by the app', '<ul class="a-find">' + a.findings.map(function (k) { return Kit.finding(D.findings.filter(function (f) { return f.id === k; })[0]); }).join('') + '</ul>', { help: 'The app itself compared your papers and values. No AI was used for this.' }) : '') +
        '<div class="a-cols"><section class="a-text"><h2>' + (a.findings ? 'What the AI says about it' : 'Answer') + '</h2>' + Kit.statements(a.statements) + (un.length ? '<p class="a-warn">' + Kit.dot('machine') + '<span>' + Kit.plural(un.length, 'amount') + ' in this answer ' + (un.length === 1 ? 'is' : 'are') + ' not checked by a person.</span></p>' : '') + '<p class="a-proof">' + esc(D.checkText) + '</p></section><section class="a-src" aria-label="Sources of this answer">' + a.citations.map(function (c) { return Kit.citationCard(c, { withdrawn: wd && !!c.source }); }).join('') + '</section></div>' +
        (a.proposals.length ? '<section class="a-props"><h2>' + Kit.plural(a.proposals.length, 'proposal') + '</h2><p>Nothing changes until you accept. Each one needs its own yes.</p><div>' + a.proposals.map(Kit.proposal).join('') + '</div></section>' : '') +
        Form.band('What was used', used(r)) + '<div class="k-row">' + save() + again() + b('Delete this answer', { kind: 'quiet', dialog: 'delete-run', arg: r.id }) + '</div>';
    },
    mount: function (el, ctx) {
      var box = el.querySelector('[data-run]'); if (!box) return; var r = runOf(ctx), t = [];
      function step(name, title, ms, end) { t.push(setTimeout(function () { box.innerHTML = Kit.runProgress(name, r.minutes, r.docs.length); el.querySelector('[data-run-t]').textContent = title; Mock.announce(title); if (end) { r.state = 'ANSWERED'; r.cost = 1; el.querySelector('[data-run-p]').textContent = 'Each amount and each rule shows its source. The answer changes nothing on your form.'; el.querySelector('[data-run-b]').innerHTML = b('Show the answer', { kind: 'primary', href: '#p17/' + r.id }) + b('Back to the list', { kind: 'quiet', href: '#p16' }); } }, ms)); }
      step('checking', 'The app checks citations and amounts.', 8000); step('done', 'The answer is there.', 12000, true);
      return function () { t.forEach(clearTimeout); };
    }
  });
  // phone: a source opens below its statement
  var cite = Mock.actions.cite;
  Mock.action('cite', function (el, a, ev, ctx) { var c = document.getElementById('cite-' + a), li = el.closest('.a-text .k-stm'); if (c && li && window.matchMedia('(max-width:1023px)').matches) { var open = el.getAttribute('aria-expanded') === 'true'; el.setAttribute('aria-expanded', String(!open)); if (open) { document.querySelector('.a-src').appendChild(c); return; } li.insertAdjacentElement('beforeend', c); } cite(el, a, ev, ctx); });
})();
