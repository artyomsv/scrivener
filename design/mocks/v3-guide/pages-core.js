/* Version 3, The Guide: key pages P03, P04, P06, P10, P12, P17. Mock only, not product code. */
(function () {
  'use strict';
  var D = window.D, Kit = window.Kit, Mock = window.Mock, G = window.G, esc = Kit.esc, ic = Kit.icon, b = Kit.button, plural = Kit.plural;
  var p = function (t, cls) { return '<p' + (cls ? ' class="' + cls + '"' : '') + '>' + t + '</p>'; };
  var narrow = function () { return window.matchMedia('(max-width:999px)').matches; };
  function hints(list) { list = list.filter(Boolean); return list.length ? '<ul class="g-hints">' + list.map(function (x) { return '<li>' + x + '</li>'; }).join('') + '</ul>' : ''; }

  /* ================================================================ P03 Unlock */
  var opening = '', openTimer;
  Mock.action('g-unlock', function () {
    opening = 'device'; Mock.refresh(); Mock.announce('Waiting for your device');
    clearTimeout(openTimer);
    openTimer = setTimeout(function () {
      if (Mock.vault.state !== 'locked') return; opening = 'vault'; Mock.refresh();
      openTimer = setTimeout(function () {
        if (Mock.vault.state !== 'locked') return; opening = 'open'; Mock.refresh();
        openTimer = setTimeout(function () { opening = ''; if (Mock.vault.state === 'locked') Mock.unlock(); }, 800);
      }, 1100);
    }, 1200);
  });
  Mock.action('g-enter', function () { clearTimeout(openTimer); opening = ''; Mock.unlock(); });
  G.form('recovery', function () { G.lockWhy = ''; Mock.vault.state = 'open'; Mock.go('#p03-after-recovery'); });
  Mock.page('p03', {
    render: function (ctx) {
      var s = ctx.state, wait = opening || (s === 'working' ? 'vault' : ''), o = { ask: false, proofLabel: 'Vault' }, rec = b('Use the recovery key', { href: '#p03-recovery' });
      var foot = '<p class="g-quiet">' + b('Log out', { kind: 'quiet', size: 's', act: 'logout' }) + b('I lost all my keys', { kind: 'quiet', size: 's', href: '#p27' }) + '</p>';
      var lock = G.poster('locked', { html: '<p class="c-slab">Locked</p>' });
      function pg(x) { return G.page(Object.assign({ proof: lock, proofCls: 'g-proof-poster c-lock', cls: 'c-unlock g-low' }, o, x)); }

      if (opening === 'open') return pg({ proof: G.poster('open', { html: '<p class="c-slab c-slab-open">Open</p>' }), title: 'Your vault is open', body: p('It locks after 15 minutes without activity.', 'g-lead'), dock: b('Go on', { kind: 'primary', act: 'g-enter', attrs: { 'data-key': 'unlock' } }) });
      if (wait) return pg({ title: 'Unlock your vault', body: p(wait === 'device' ? 'Your device asks for a finger, a face or a PIN.' : 'Your key fits. The app makes your papers ready.', 'g-lead'), dock: b(wait === 'device' ? 'Waiting for your device...' : 'Opening the vault...', { kind: 'primary', busy: true, attrs: { 'data-key': 'unlock' } }) });
      if (s === 'recovery') return pg({ title: 'Type your recovery key', body: '<form id="rec" data-g-form="recovery" class="g-body">' + p('It is on the paper that you printed on ' + D.recoveryKey.date + '. Eight groups and one check group.') + Kit.recoveryInput() + '<div>' + b('Scan the code', { icon: 'photo', toast: 'The camera would open here.' }) + '</div></form>', dock: b('Back to the passkey', { href: '#p03' }) + b('Unlock with this key', { kind: 'primary', submit: true, attrs: { form: 'rec' } }) });
      if (s === 'after-recovery') return pg({
        proof: G.poster('open', { html: '<p class="c-slab c-slab-open">Open</p>' }), title: 'You used your recovery key', body: p('Your vault is open. Three things keep you safe from here, in this order.', 'g-lead') + '<ol class="c-three">' + [['Add a passkey for this device', 'So you do not need the paper next time.'], ['Make a new recovery key', 'The old one was typed into a computer.'], ['Remove passkeys that you no longer have', 'For example of a lost phone.']].map(function (x, i) { return '<li><b>' + (i + 1) + '</b><div><a class="k-link" href="#p23">' + x[0] + '</a><br><span class="k-sm k-muted">' + x[1] + '</span></div></li>'; }).join('') + '</ol>',
        dock: b('Later', { href: '#p04', toast: 'A line at the top keeps the hint.' }) + b('Add a passkey', { kind: 'primary', href: '#p23' })
      });
      if (s === 'damaged') return pg({ title: 'The vault stays closed', body: Kit.notice('danger', 'The list of your keys was changed in a wrong way.', 'Your data was not changed. Contact the operator.') + p('No button here can repair it.') + foot, dock: false });
      var bad = {
        'window-closed': ['warning', 'No passkey was used.', 'Try again, or use the recovery key.'], refused: ['danger', 'This key does not open your vault.', 'Try your other passkey, or use the recovery key.'],
        'no-prf': ['warning', 'This passkey cannot open the vault on this device or browser.', 'Use the browser where you made it, or the recovery key.'], 'too-many': ['danger', 'Too many tries.', 'Wait 4 minutes. The button works again after that.'], capacity: ['warning', 'Too many vaults are open at the moment.', 'Try again in a few minutes.']
      }[s];
      if (s !== 'ready' && !bad) return null;
      var why = G.lockWhy || (ctx.id === 'p03' ? 'Locked after 15 minutes without activity.' : '');
      return pg({
        title: 'Unlock your vault', body: (bad ? Kit.notice(bad[0], bad[1], bad[2]) : p((why ? esc(why) + ' ' : '') + (ctx.id !== 'p03' ? 'After you unlock, you are back at “' + esc(ctx.wanted.title) + '”.' : 'Your login is not enough. Your key opens the papers.'), 'g-lead')) +
          '<p class="k-st">' + ic('clock') + '1 task waits for unlock</p>' + foot,
        dock: s === 'too-many' ? rec + b('Unlock with passkey', { kind: 'primary', attrs: { 'aria-disabled': 'true' } }) : rec + b(bad ? 'Try again with passkey' : 'Unlock with passkey', { kind: 'primary', icon: 'passkey', act: 'g-unlock', attrs: { 'data-key': 'unlock' } })
      });
    },
    mount: function (el, ctx) {
      if (ctx.state === 'after-recovery' && Mock.vault.state === 'locked') { Mock.vault.state = 'open'; Mock.vault.soft = false; setTimeout(Mock.refresh, 0); return null; }
      var t = setTimeout(function () { var x = ctx.state === 'recovery' ? el.querySelector('#rk1') : el.querySelector('[data-key=unlock]'); if (x && !opening) x.focus({ preventScroll: true }); }, 0);
      return function () { clearTimeout(t); if (Mock.ctx.page.id !== 'p03') { clearTimeout(openTimer); opening = ''; } };
    }
  });

  /* ================================================================ P04 Home: the next step */
  // the picture beside a chapter
  function nextProof(n) {
    if (n.id === 'split') { var g = D.splitGroups(); return '<div class="c-pile">' + g.map(function (x, i) { return '<div class="c-pile-g" style="--k:' + x.pages.length + '"><p><b>Paper ' + (i + 1) + '</b><br>' + (x.from === x.to ? 'Page ' + x.from : 'Pages ' + x.from + ' to ' + x.to) + '</p><div>' + x.pages.map(function (y) { return Kit.thumb({ title: D.types[y.type].de, issuer: y.issuer, n: y.n, empty: y.empty }); }).join('') + '</div></div>'; }).join('') + '</div>'; }
    if (n.id === 'check') { var d = D.docsToCheck(1970)[0]; return '<div class="c-one">' + Kit.paper(d.id, { marks: false }) + '</div>'; }
    if (n.id === 'duplicate') { var x = D.docs.filter(function (y) { return y.duplicate === 'open'; })[0]; return two(x.duplicateOf, x.id); }
    if (n.id === 'fill') return sheet(section('income'), '');
    if (n.id === 'freeze') return G.poster('proven');
    return G.poster('empty');
  }
  var poster = function (n) { return ['missing', 'answer', 'freeze'].indexOf(n.id) >= 0; };
  function rest(state) {
    var q = G.queue().filter(function (x) { return x.id !== G.next().id; }), y = D.yearInfo(1970), g = D.guideCount(), up = D.uploads.filter(function (u) { return u.id !== 'u1' || !G.splitDone; }), n = function (s) { return up.filter(function (u) { return u.state === s; }).length; };
    function sec(t, body, more) { return '<section><header><h3>' + t + '</h3>' + (more || '') + '</header>' + body + '</section>'; }
    var err = '<p class="k-er">' + ic('cross', { size: 's' }) + 'This part cannot be shown.</p>' + b('Try again', { size: 's', act: 'reload' });
    return '<div class="g-below"><div class="c-rest"><div class="c-rest-l"><h2>The rest can wait</h2><p class="g-lead">The app brings each of these to you when it is its turn. You can also start with any of them.</p><ol class="c-chap">' + q.map(function (x) { return '<li><a href="' + x.href + '"><b>' + esc(x.title) + '</b><span>' + (G.skipped[x.id] ? 'You put it aside' : { fill: g.ready + ' of ' + g.of + ' fields ready', freeze: 'After you filed', check: 'From ' + plural(D.docsToCheck(1970).length, 'paper') }[x.id] || (x.count === 1 ? '1 decision' : x.count + ' open')) + '</span></a></li>'; }).join('') + '</ol></div><div class="c-rest-r">' +
      sec('In work', state === 'error' ? err : '<ul class="c-lines">' + [[n('READING'), 'file is read now'], [n('STORED'), 'file waits'], [n('FAILED'), 'file failed'], [n('SPLIT_REVIEW'), 'needs your decision']].filter(function (x) { return x[0]; }).map(function (x) { return '<li><b>' + x[0] + '</b> ' + x[1] + '</li>'; }).join('') + '</ul>', Kit.link('Show', '#p05')) +
      sec('Year 1970', '<ul class="c-lines"><li><a href="#p11">' + Kit.bind('papers-here', 1970) + '</a></li><li><a href="#p10">' + Kit.bind('to-check-text', 1970) + '</a></li><li><a href="#p12">' + g.ready + ' of ' + g.of + ' fields ready for the return</a></li></ul>', Kit.link('Open', '#p10')) +
      sec('Open questions', '<ul class="c-lines">' + D.questions.filter(function (x) { return x.state === 'open'; }).slice(0, 3).map(function (x) { return '<li><a href="#p18">' + esc(x.title) + '</a></li>'; }).join('') + '</ul>', Kit.link('All', '#p18')) +
      sec('Last documents', '<ul class="c-lines">' + D.docs.filter(function (d) { return d.year === 1970; }).slice(-5).reverse().map(function (d) { return '<li class="c-doc"><a href="#p06/' + d.id + '">' + esc(d.name) + '</a><span class="k-sm">' + Kit.docState(d) + '</span></li>'; }).join('') + '</ul>', Kit.link('All', '#p05')) + '</div></div></div>';
  }
  Mock.page('p04', {
    title: 'Next step', states: D.pages.p04.states.concat(['all-done']),
    thread: function (ctx) { return ['empty', 'all-done', 'preparing', 'loading'].indexOf(ctx.state) < 0 ? null : false; },
    render: function (ctx) {
      var s = ctx.state, n = G.next();
      if (s === 'empty') return G.page({
        kind: 'wide', cls: 'g-low', proof: G.poster('empty'), proofCls: 'g-proof-poster', title: 'Put the first paper in', titleCls: 'g-h-l',
        body: p('Your vault is empty and only you have the keys.', 'g-lead') + '<ol class="c-three">' + [['Upload papers', 'Salary, bank, insurance. Papers of earlier years help too.'], ['Check what the app read', 'One value at a time, beside the paper.'], ['Use the fill guide', 'It tells you what to type into the return.']].map(function (x, i) { return '<li><b>' + (i + 1) + '</b><div><b>' + x[0] + '</b><br><span class="k-sm k-muted">' + x[1] + '</span></div></li>'; }).join('') + '</ol><p>Who belongs to your household? ' + Kit.link('Tell the app', '#p22') + '. It then knows whose papers to expect.</p>',
        dock: b('Upload documents', { kind: 'primary', icon: 'add', href: '#p05-upload' }), ask: 'Ask when you have papers'
      });
      if (s === 'loading') return G.loading('Next step', 'The app looks what is next');
      if (s === 'preparing') return G.note('reading', 'Your documents are being prepared', p('The app builds the search index after each unlock. It shows no numbers before it is complete.', 'g-lead') + '<p class="k-st" role="status">' + Kit.work() + 'Preparing</p>', '', { kind: 'wide' });
      if (s === 'all-done') return G.note('proven', 'Nothing to do', p('All papers of 1970 are here and checked, and the return is frozen. The app tells you when something new needs you.', 'g-lead'), b('Look at the year', { href: '#p10' }) + b('Upload a new paper', { href: '#p05-upload', icon: 'add' }), { kind: 'wide', titleCls: 'g-h-l' });
      if (['ready', 'error', 'waiting'].indexOf(s) < 0) return null;
      if (s === 'error') return G.page({ kind: 'wide', cls: 'g-low', proof: G.poster('empty'), proofCls: 'g-proof-poster', title: 'The next step cannot be shown', body: Kit.notice('danger', 'The list of your papers did not load.', 'The other parts of this page work. Request TEST-0000-0000.'), dock: b('Try again', { kind: 'primary', act: 'reload' }), below: rest('error') });
      return G.page({
        kind: 'wide', cls: 'g-low', proof: nextProof(n), proofCls: poster(n) ? 'g-proof-poster' : 'c-peek', proofLabel: 'Picture of the next step',
        before: s === 'waiting' ? Kit.notice('info', '2 files wait in the queue.', 'They continue only while your vault is open (until ' + D.vault.totalEnd + ').') : '',
        where: 'Next for 1970', step: 'All steps', title: n.title, titleCls: 'g-h-l', body: p(esc(n.text), 'g-lead') + (Object.keys(G.skipped).length ? '<p class="g-quiet">' + b('Show what I put aside', { kind: 'quiet', size: 's', act: 'g-unskip' }) + '</p>' : ''),
        dock: b('Not now', { act: 'g-later', arg: n.id }) + b(n.button, { kind: 'primary', href: n.href }), below: rest()
      });
    }
  });

  /* ================================================================ P06 Document: one value, one question */
  var edit = null, busy = null;
  function two(a, c) { return '<div class="c-two">' + [a, c].map(function (id) { var d = D.doc[id]; return '<div><p><b>' + esc(d.name) + '</b><br>Stored on ' + d.uploaded + (d.scan ? ', page ' + d.scan.from + ' of ' + esc(d.scan.name) : '') + '</p>' + Kit.paper(id, { marks: false }) + '</div>'; }).join('') + '</div>'; }
  function docWhere(d) {
    return '<b>' + esc(D.types[d.type].en) + (d.year ? ' ' + d.year : '') + '</b>, ' + esc(d.person ? D.persons[d.person].name : d.issuer);
  }
  function docMenu(d) {
    return Kit.menu('More for this paper', [{ label: 'Change details', icon: 'edit', panel: 'g-details', arg: d.id }, { label: 'Show all values', icon: 'document', panel: 'g-values', arg: d.id }, { label: 'Add a value', icon: 'plus', toast: 'A field for a new value would open here.' }, { label: 'Download original', icon: 'download', act: 'download', arg: d.name, line: true }, { label: 'Read values again', icon: 'machine', toast: 'The app reads the values again. Checked values stay.' }, { label: 'Read the text again', icon: 'reload', toast: 'The app reads the text again.' }].concat(d.pages > 1 ? [{ label: 'Split', icon: 'split', href: '#p07/' + d.id }] : [], [{ label: 'Delete', icon: 'delete', dialog: 'delete-document', arg: d.id, danger: true, line: true }]), { text: true });
  }
  Mock.panelDef('g-values', function (id) { return { title: 'All values', body: '<p>' + Kit.bind('doc-progress', id) + '</p>' + Kit.valueList(id, { filter: 'all', compact: true, dense: true }) + Kit.keysHint(), foot: b('Done', { kind: 'primary', act: 'g-values-done', arg: id }) }; });
  Mock.action('g-values-done', function (e, id) { Mock.closePanel(); Mock.go('#p06/' + id); });
  Mock.panelDef('g-page', function (id) { return { title: D.doc[id].name, body: '<div style="height:70dvh">' + Kit.pageViewer(id, { page: 1, active: Mock.active }) + '</div>' }; });
  Mock.panelDef('g-details', function (id) { var o = Mock.panels.details(id); o.foot = b('Save', { kind: 'primary', act: 'g-details-save', arg: id }) + b('Cancel', { act: 'close-panel' }); return o; });
  Mock.action('g-details-save', function (el, id) {
    var f = el.closest('.k-panel').querySelectorAll('input,select'), d = D.doc[id]; // name, type, year, no year, person, issuer
    d.name = f[0].value || d.name; d.type = f[1].value; d.year = f[3].checked ? null : +f[2].value || null; d.person = f[4].value || null; d.issuer = f[5].value;
    ['type', 'year', 'person', 'issuer'].forEach(function (k) { d.details[k] = 'checked'; });
    Mock.closePanel(); Mock.toast('Saved'); Mock.go('#p06/' + id);
  });

  // which step is on the screen: #p06/d07 = first open one, #p06/d07.costs = this one
  function stepOf(arg) {
    var id = (arg || 'd07').split('.')[0]; if (!D.doc[id]) return null;
    var l = G.docSteps(id), now = l.filter(function (s) { return s.id === arg; })[0] || firstOpen(l), i = l.indexOf(now);
    return { doc: D.doc[id], list: l, now: now, i: i };
  }
  function open(s) { return s.state !== 'checked'; }
  function firstOpen(l) { return l.filter(function (s) { return open(s) && !G.later[s.id]; })[0] || l.filter(open)[0] || null; }
  function after(st) { var l = st.list, i = st.i, r = l.slice(i + 1).concat(l.slice(0, i)); return firstOpen(r); }
  function goNext(st) { var n = after(st); Mock.go('#p06/' + (n ? n.id : st.doc.id)); }
  // the answer is there: the field fills, then the next question comes
  function answered(st, last, fill) {
    G.last = last; edit = null; fill();
    var f = document.querySelector('.g-foot'), r = document.querySelectorAll('.g-q .g-quiet,.g-q form'); if (f) f.inert = true; r.forEach(function (x) { x.inert = true; });
    var here = location.hash; clearTimeout(busy);
    busy = setTimeout(function () { busy = null; if (location.hash === here && Mock.vault.state !== 'locked') goNext(stepOf(st.now.id)); }, 1150);
  }
  function snap(v) { return { state: v.state, amount: v.amount, text: v.text, corrected: v.corrected, by: v.by, prev: v.prev, dismissed: v.dismissed }; }
  function lastOf(v, was, word) { return { label: v.en, html: v.kind === 'money' ? Kit.money(v.amount) : Kit.text(v.text), word: word || 'Checked by you', back: v.id, snap: was }; }
  function yes(id) {
    if (busy) return; var st = stepOf(id), v = D.values[id], was = snap(v); if (!D.check(id)) return;
    answered(st, lastOf(v, was), function () { Mock.changed({ value: id }); });
    var n = after(st); Mock.announce(v.en + ': checked by you.' + (n ? ' Next: ' + n.label : ''));
  }
  Mock.action('g-yes', function (e, id) { yes(id); });
  Mock.action('g-edit', function (e, id) { edit = id; Mock.refresh(); var i = document.getElementById('g-in'); if (i) { i.focus(); i.select(); } });
  Mock.action('g-edit-stop', function () { edit = null; Mock.refresh(); var h = document.querySelector('.g-q h1'); if (h) h.focus({ preventScroll: true }); });
  Mock.action('g-not-value', function (e, id) {
    var st = stepOf(id), v = D.values[id], was = snap(v); D.dismiss(id, true); G.last = { label: v.en, html: '', word: 'Not a value. It counts nowhere.', back: id, snap: was };
    var r = st.list.slice(st.i + 1).concat(st.list.slice(0, st.i)), n = firstOpen(r); Mock.changed({ value: id }); Mock.go('#p06/' + (n ? n.id : st.doc.id));
  });
  Mock.action('g-step-later', function (e, id) { G.later[id] = true; var st = stepOf(id); goNext(st); });
  Mock.action('g-next-step', function (e, id) { G.last = null; goNext(stepOf(id)); });
  Mock.action('g-details-yes', function (e, id) {
    var st = stepOf(id + '.details'), was = Object.assign({}, st.doc.details); ['type', 'year', 'person', 'issuer'].forEach(function (k) { st.doc.details[k] = 'checked'; });
    answered(st, { label: 'Type, year, person and issuer', html: '', back: id + '.details', snap: was }, function () { document.querySelectorAll('.c-facts [data-s]').forEach(function (x) { x.setAttribute('data-s', 'checked'); x.querySelector('.c-fs').innerHTML = Kit.valueState('checked'); }); Mock.changed({}); });
  });
  // "Take it back" in the orange line: the old state comes back
  Mock.action('g-back', function (e, id) {
    var l = G.last; clearTimeout(busy); busy = null; G.last = null;
    if (/\.details$/.test(id)) { D.doc[id.split('.')[0]].details = l.snap; return Mock.go('#p06/' + id); }
    if (/^q\./.test(id)) { D.own[id.slice(2)].a = l.snap; return Mock.go('#p12/' + id); }
    D.uncheck(id); Object.assign(D.values[id], l.snap); Mock.changed({ value: id }); Mock.go('#p06/' + id);
  });
  G.form('value', function (f) {
    if (busy || !f.elements.v) return;
    var id = f.getAttribute('data-arg'), v = D.values[id], i = f.elements.v, x = v.kind === 'money' ? Mock.parseMoney(i.value) : i.value.trim();
    if (x === null || x === '') { i.setAttribute('aria-invalid', 'true'); document.getElementById('g-in-h').innerHTML = '<span class="k-er" role="alert">' + ic('cross', { size: 's' }) + (v.kind === 'money' ? "Write the amount like 1'234.50" : 'Write what the paper says.') + '</span>'; i.focus(); return; }
    var st = stepOf(id), was = snap(v), state = v.state; D.correct(id, x);
    answered(st, lastOf(v, was, was.state === 'unclear' ? 'Entered and checked by you' : 'Corrected and checked by you'), function () {
      f.innerHTML = G.bigValue(id, { state: state, word: Kit.stateWords[state] }); requestAnimationFrame(function () { requestAnimationFrame(function () { Mock.changed({ value: id }); }); });
    });
    Mock.announce(v.en + ': corrected and checked by you');
  });

  function valueStep(st) {
    var d = st.doc, v = st.now.value, id = v.id, B = function (l, act, o) { return b(l, Object.assign({ act: act, arg: id }, o)); }, quiet = function (l, act) { return B(l, act, { kind: 'quiet', size: 's' }); };
    var typing = edit === id || (v.state === 'unclear' && edit !== 'no'), can = D.canConfirm(v), title, body, dock, h = [];
    if (v.page) h.push(ic('document', { size: 's' }) + 'Page ' + v.page); else if (!v.inputs) h.push(ic('document', { size: 's' }) + 'No place found on the page');
    if (v.why && v.page) h.push(esc(v.why));
    if (v.before) h.push(ic('year', { size: 's' }) + 'Year before: CHF ' + D.fmt(D.values[v.before].amount) + ', checked');
    if (v.differs !== undefined) h.push(ic('machine', { size: 's' }) + 'A new reading differs: CHF ' + D.fmt(v.differs));
    if (v.corrected) h.push('Corrected by you');
    if (typing) {
      title = v.state === 'unclear' ? 'What does the paper say?' : 'What is right?';
      body = '<form id="gv" data-g-form="value" data-arg="' + id + '">' + G.bigInput({ state: v.state === 'unclear' ? 'unclear' : 'edit', word: v.state === 'unclear' ? 'Unclear' : 'You correct it', label: v.en, sub: (v.code ? v.code + ' ' : '') + v.de, money: v.kind === 'money', chars: v.kind === 'money' ? 4 : 9, value: v.state === 'unclear' ? '' : v.kind === 'money' ? D.fmt(v.amount) : v.text, n: v.page ? v.n : 0, srcAct: 'activate', srcArg: id, srcLabel: 'Place ' + v.n + ' on page ' + v.page }) + '<p id="g-in-h" class="k-sm k-muted">' + (v.kind === 'money' ? "Write the amount like 1'234.50" : 'Write what the paper says.') + '</p></form>' + hints(h) + '<p class="g-quiet">' + (v.state === 'unclear' ? quiet('Not a value', 'g-not-value') + quiet('Answer later', 'g-step-later') : '') + quiet('History', 'history') + '</p>';
      dock = (v.state === 'unclear' ? quiet('Answer later', 'g-step-later').replace('k-btn-quiet k-btn-s', 'k-btn-secondary') : B('Cancel', 'g-edit-stop')) + b('Save and check', { kind: 'primary', submit: true, attrs: { form: 'gv' } });
    } else if (v.state === 'checked') {
      title = 'You checked this.'; body = G.bigValue(id) + hints(h) + '<p class="g-quiet">' + (v.inputs ? '' : quiet('Correct', 'g-edit')) + quiet('History', 'history') + '</p>' + (v.inputs ? calc(id) : '');
      dock = b('Take it back', { act: 'g-uncheck', arg: id }) + B('Next value', 'g-next-step', { kind: 'primary' });
    } else if (v.inputs) {
      var first = v.inputs.filter(function (i) { return D.values[i[1]].state !== 'checked'; })[0];
      title = can ? 'Is this sum right?' : 'First check the parts of this sum.'; body = G.bigValue(id) + calc(id) + hints(h);
      dock = can ? B('Later', 'g-step-later') + B('Yes, it is right', 'g-yes', { kind: 'primary' }) : B('Later', 'g-step-later') + b('Check the parts', { kind: 'primary', href: '#p06/' + first[1] });
    } else {
      title = 'Does the paper say the same?'; body = G.bigValue(id) + hints(h) + '<p class="g-quiet">' + quiet('Not a value', 'g-not-value') + quiet('Answer later', 'g-step-later') + quiet('History', 'history') + '</p>';
      dock = B('No, correct it', 'g-edit') + B('Yes, the same', 'g-yes', { kind: 'primary' });
    }
    return { title: title, body: body, dock: dock };
  }
  function calc(id) { return '<div class="k-card c-calc">' + Kit.bind('calc', id, 'div') + '</div>'; }
  Mock.action('g-uncheck', function (e, id) { D.uncheck(id); G.last = null; Mock.changed({ value: id }); Mock.go('#p06/' + id); });
  function detailStep(st) {
    var d = st.doc, x = d.details, unk = x.type === 'unclear' || x.year === 'unclear';
    var rows = [['type', 'What it is', d.type === 'other' ? '' : D.types[d.type].en], ['year', 'Tax year', d.year], ['person', 'Whose paper', d.person ? D.persons[d.person].name : ''], ['issuer', 'Who sent it', d.issuer]];
    return {
      title: unk ? 'What is this paper?' : st.now.state === 'checked' ? 'You checked these.' : 'Is this paper sorted right?', body: '<dl class="c-facts">' + rows.map(function (r) { return '<div data-s="' + x[r[0]] + '"><dt>' + r[1] + '</dt><dd>' + Kit.text(r[2]) + '</dd><dd class="c-fs">' + Kit.valueState(x[r[0]]) + '</dd></div>'; }).join('') + '</dl>' + p('A wrong year puts a right amount into the wrong return.', 'k-sm k-muted') + '<p class="g-quiet">' + b('Answer later', { kind: 'quiet', size: 's', act: 'g-step-later', arg: st.now.id }) + '</p>',
      dock: unk ? b('Choose type and year', { kind: 'primary', panel: 'g-details', arg: d.id }) : st.now.state === 'checked' ? b('Change it', { panel: 'g-details', arg: d.id }) + b('Next value', { kind: 'primary', act: 'g-next-step', arg: st.now.id }) : b('No, change it', { panel: 'g-details', arg: d.id }) + b('Yes, all right', { kind: 'primary', act: 'g-details-yes', arg: d.id })
    };
  }
  function viewer(d, v, marks) { return Kit.pageViewer(d.id, { page: v && v.page ? v.page : 1, active: v ? v.id : '', marks: marks }) + '<div class="g-only-narrow c-full">' + b('Full page', { size: 's', panel: 'g-page', arg: d.id }) + '</div>'; }
  function done(d) {
    var n = D.nextDoc(d.id), l = D.live(d.id).length;
    return G.page({ cls: 'g-low', before: G.lastLine(), proof: G.poster('proven'), proofCls: 'g-proof-poster', where: docWhere(d), step: 'All steps', title: 'All values are checked.', titleCls: '', body: p(plural(l, 'value') + ' of ' + esc(d.name) + ' count in the year ' + d.year + ' now.', 'g-lead') + '<div class="g-quiet c-end">' + b('Show the values', { kind: 'quiet', size: 's', panel: 'g-values', arg: d.id }) + docMenu(d) + '</div>', dock: n ? b('Back to the next step', { href: '#p04' }) + b('Next document to check', { kind: 'primary', href: '#p06/' + n.id }) : b('Back to the next step', { kind: 'primary', href: '#p04' }), ask: { text: 'Ask about this paper', docs: [d.id] } });
  }
  Mock.action('g-dup', function (e, a) {
    var d = D.doc[a.split(' ')[0]], same = a.split(' ')[1] === 'same'; d.duplicate = same ? 'same' : null;
    d.values.forEach(function (v) { v.dismissed = same; }); if (same) Mock.go('#p06/' + d.id); else { Mock.toast('Two different papers. Now check the values of this one.'); Mock.go('#p06/' + d.id); }
  });
  function duplicate(d) {
    var o = D.doc[d.duplicateOf], same = d.duplicate === 'same';
    if (same) return G.note('empty', 'This copy does not count.', p('You said that it is the same paper as ' + Kit.link(o.name, '#p06/' + o.id) + '. Nothing was deleted.', 'g-lead') + '<p class="g-quiet">' + b('Take it back', { kind: 'quiet', size: 's', act: 'g-dup', arg: d.id + ' not' }) + '</p>', b('Delete this copy', { dialog: 'delete-document', arg: d.id }) + b('Back to the next step', { kind: 'primary', href: '#p04' }));
    var cmp = [['Issuer', d.issuer, o.issuer], ['Person', D.persons[d.person].name, D.persons[o.person].name], ['Gross salary', 'CHF ' + D.fmt(D.values[d.id + '.gross'].amount), 'CHF ' + D.fmt(D.values[o.id + '.gross'].amount)], ['Stored on', d.uploaded, o.uploaded]];
    return G.page({ proof: two(o.id, d.id), proofLabel: 'Both papers', where: docWhere(d), step: 'All steps', title: 'Is this the same paper twice?', body: p('Both have the ' + esc(d.duplicateWhy) + '. The later one does not count in the year until you decide.', 'g-lead') + '<table class="c-cmp"><caption class="k-sr">Comparison</caption><thead><tr><td></td><th scope="col">First paper</th><th scope="col">This paper</th></tr></thead><tbody>' + cmp.map(function (r) { return '<tr><th scope="row">' + r[0] + '</th><td>' + esc(r[2]) + '</td><td>' + esc(r[1]) + '</td></tr>'; }).join('') + '</tbody></table>' + p('Nothing is deleted by itself.', 'k-sm k-muted'), dock: b('Not a duplicate', { act: 'g-dup', arg: d.id + ' not' }) + b('Same paper', { act: 'g-dup', arg: d.id + ' same' }), ask: { text: 'Ask about these two papers', docs: [o.id, d.id] } });
  }
  Mock.page('p06', {
    render: function (ctx) {
      var s = ctx.state, st = stepOf(ctx.arg), d, dl = function (n) { return b('Download original', { act: 'download', arg: n }); }, ask = { text: 'Ask about this paper', docs: st ? [st.doc.id] : [] };
      if (!st) return G.common({ state: 'not-found', page: ctx.page });
      d = st.doc; if (edit && edit !== (st.now || {}).id) edit = null;
      if (s === 'loading') return G.page({ proof: '<div class="c-one"><div class="c-ghost">' + Kit.skeleton([{ w: 40 }, { w: 55 }, { w: 70, h: 3 }, { w: 100, h: 9 }, { w: 80 }]) + '</div></div>', where: 'Paper', title: 'The paper opens', body: Kit.skeleton([{ w: 100, h: 13 }, { w: 60 }]) + '<p class="k-st" role="status">' + Kit.work() + 'Loading the image and the values</p>', dock: '', ask: ask });
      if (s === 'reading') return G.note('reading', 'The app still reads this paper', p('<b>TEST-Arztrechnung.jpg</b>. The page images are not ready.', 'g-lead') + p(Kit.jobState('READING', { step: 'Page 1 of 1' })) + p('You do not have to wait here. The paper comes back to you when its values are ready.'), dl('TEST-Arztrechnung.jpg') + b('Back to the next step', { kind: 'primary', href: '#p04' }), { ask: ask });
      if (s === 'no-consent') return G.page({ proof: viewer(d, null, false), proofCls: 'c-view', title: 'May an AI read the values?', body: p('The text is read. Values are read only with your AI consent.', 'g-lead') + Kit.providerFacts('pr1') + p('Without it, you type the values yourself, beside the paper. All other parts of the app work.'), dock: b('Add values by hand', { toast: 'A field for the first value would open here.' }) + b('Read about the consent', { kind: 'primary', dialog: 'ai-consent-read' }), ask: ask });
      if (s === 'no-values') { d = D.doc.d28; return G.page({ proof: viewer(d), proofCls: 'c-view', where: '<b>' + d.name + '</b>, ' + d.issuer, title: 'No values were found.', body: p('The text is read and you can search it. If an amount on this paper matters, add it.', 'g-lead'), dock: b('No value needed', { href: '#p04' }) + b('Add a value', { kind: 'primary', toast: 'A field for a new value would open here.' }), ask: { text: 'Ask about this paper', docs: ['d28'] } }); }
      if (s === 'failed') return G.note('empty', 'Reading failed.', p('<b>TEST-Scan.jpg</b>. ' + D.failures.ocr_failed[0], 'g-lead') + '<p class="g-quiet">' + b('Download original', { kind: 'quiet', size: 's', act: 'download', arg: 'TEST-Scan.jpg' }) + b('Delete', { kind: 'quiet', size: 's', dialog: 'delete-upload', arg: 'u4' }) + '</p>', b('Add a value by hand', { toast: 'A field for a new value would open here.' }) + b('Read again', { kind: 'primary', toast: 'The app reads the file again.', href: '#p06-reading' }));
      if (s === 'blocked') return G.note('empty', 'Virus found.', Kit.notice('danger', 'TEST-Virus.pdf cannot be opened or downloaded.', 'The file can only be deleted. Your other papers are not affected.'), b('Delete this file', { kind: 'danger', dialog: 'delete-upload', arg: 'u5' }), { ask: false });
      if (s === 'duplicate') return duplicate(D.doc.d13.duplicate ? D.doc.d13 : Object.assign({}, D.doc.d13, { duplicate: 'open' }));
      if (s === 'all-checked') return done(D.doc.d05);
      if (s !== 'ready') return G.common(ctx);
      if (d.duplicate) return duplicate(d);
      if (!st.now) return done(d);
      var x = st.now.details ? detailStep(st) : valueStep(st), left = st.list.filter(open).length;
      var keep = G.last && G.last.back && G.last.back.split('.')[0] === d.id;
      return G.page({
        before: keep ? G.lastLine() : '', proof: viewer(d, st.now.value), proofCls: 'c-view', proofLabel: 'The paper', where: docWhere(d), step: 'Step ' + (st.i + 1) + ' of ' + st.list.length,
        title: x.title, body: x.body + '<div class="g-quiet c-end">' + b('All values of this paper', { kind: 'quiet', size: 's', panel: 'g-values', arg: d.id }) + docMenu(d) + '</div>' + p('Keys: Enter yes, E correct, D not a value, L later, H history.', 'k-sm k-muted g-only-wide'), dock: x.dock, ask: ask
      });
    },
    thread: function (ctx) {
      var st = stepOf(ctx.arg); if (!st || ['ready', 'all-checked'].indexOf(ctx.state) < 0) return null;
      if (st.doc.year === 1970 && D.counts(st.doc)) return G.yearThread(st.doc.id, st.now && st.now.id);
      return { label: st.list.filter(function (s) { return !open(s); }).length + ' of ' + st.list.length + ' steps of this paper are done', items: st.list.map(function (s) { return { label: s.label, state: s.state, href: '#p06/' + s.id, now: s === st.now }; }) };
    },
    mount: function (el, ctx) {
      var st = stepOf(ctx.arg), v = ctx.state === 'ready' && st && st.now && st.now.value, view = el.querySelector('[data-view]'); Mock.active = v ? v.id : null;
      if (v && view && narrow()) { Mock.actions.zoom(view.querySelector('output'), 35); }
      if (v && view) { Mock.activate(v.id); var m = el.querySelector('[data-mark="' + v.id + '"]'), s = el.querySelector('.k-vscroll'); if (m && s) { var a = m.getBoundingClientRect(), c = s.getBoundingClientRect(); s.scrollTop += a.top - c.top - c.height / 2 + a.height / 2; s.scrollLeft = 9999; } }
      function key(ev) {
        var t = ev.target; if (ev.ctrlKey || ev.metaKey || ev.altKey || !v || busy || !t.closest('[data-q]') || /^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName)) { if (ev.key === 'Escape' && edit) { ev.stopPropagation(); Mock.actions['g-edit-stop'](); } return; }
        var k = ev.key.toLowerCase(), A = Mock.actions;
        if (k === 'enter' && !t.closest('a,button') && v.state === 'machine') { ev.preventDefault(); yes(v.id); } else if (k === 'enter' && t.tagName === 'H1' && v.inputs && v.state !== 'checked' && D.canConfirm(v)) yes(v.id);
        else if (k === 'e' && !v.inputs) { ev.preventDefault(); A['g-edit'](t, v.id); } else if (k === 'd' && !v.inputs) A['g-not-value'](t, v.id); else if (k === 'l') A['g-step-later'](t, v.id); else if (k === 'h') A.history(t, v.id);
      }
      el.addEventListener('keydown', key);
      return function () { el.removeEventListener('keydown', key); if (busy) { clearTimeout(busy); busy = null; } };
    },
    onActivate: function (el, ctx, id) { var st = stepOf(ctx.arg); if (!document.querySelector('[data-panel-open]') && ctx.state === 'ready' && st && (!st.now || st.now.id !== id)) { G.last = null; Mock.go('#p06/' + id); } }
  });

  /* ================================================================ P10 Year overview */
  function sectionRow(x, year) {
    return '<details class="c-sec"><summary>' + ic('right') + '<span><b>' + esc(x.en) + '</b><small lang="de">' + esc(x.de) + '</small></span><span class="c-sum">' + Kit.bind('section-total', year + ':' + x.id) + (x.open ? '<small>' + Kit.dot('machine') + x.open + ' not included</small>' : '') + '</span></summary><div>' + (x.values.length ? '<ul>' + x.values.map(function (r) { return '<li><a href="#p06/' + r.value.id + '"><span><b>' + esc(r.value.en) + '</b><small>' + esc(r.doc.name) + (r.doc.person ? ', ' + esc(D.persons[r.doc.person].name) : '') + '</small></span><span class="c-sv">' + (r.sign < 0 ? '−' : '') + Kit.money(r.value.amount) + '<small>' + Kit.valueState(r.value.state) + '</small></span></a></li>'; }).join('') + '</ul>' : '<p class="k-sm">No paper of this year has a value here.</p>') + '<p class="k-sm k-muted">' + Kit.bind('section-open', year + ':' + x.id) + '</p></div></details>';
  }
  Mock.page('p10', {
    thread: function (ctx) { return ['empty', 'frozen', 'archive'].indexOf(ctx.state) < 0 ? null : false; },
    render: function (ctx) {
      var s = ctx.state, y = s === 'frozen' ? 1969 : s === 'archive' ? 1968 : +(ctx.arg || 1970), i = D.yearInfo(y); if (!i.year) return G.common({ state: 'not-found', page: ctx.page });
      if (s === 'loading') return G.page({ kind: 'room', where: 'Tax year', title: '1970', titleCls: 'g-h-l', head: G.areaNav('year', 'p10', 'Year 1970'), body: Kit.skeleton([{ w: 40 }, { h: 4 }, { h: 4 }, { h: 4 }, { h: 4 }, { h: 4 }]) + '<p class="k-st" role="status">' + Kit.work() + 'Loading</p>', dock: '' });
      if (s === 'error') return G.page({ kind: 'room', where: 'Tax year', title: '1970', titleCls: 'g-h-l', head: G.areaNav('year', 'p10', 'Year 1970'), body: Kit.errorPanel('The totals cannot be shown.', 'Your papers are not affected. Try again.', { actions: ' ' }), dock: b('Try again', { kind: 'primary', act: 'reload' }) });
      if (s === 'empty') return G.note('empty', 'No document for this year.', p('Put in a paper of 1970. The app sorts it into the year after you checked it.', 'g-lead'), b('Upload documents', { kind: 'primary', icon: 'add', href: '#p05-upload' }), { where: '<b>Year 1970</b>', kind: 'wide', titleCls: 'g-h-l' });
      if (['ready', 'frozen', 'archive', 'partial'].indexOf(s) < 0) return null;
      var arch = i.support !== 'Full', frozen = i.filing === 'FROZEN', chk = D.checklist(y), g = D.guideCount(), groups = ['Income', 'Deductions', 'Wealth and debts'];
      var bar = frozen ? Kit.notice('info', 'Filed on ' + i.filedOn + '.', 'You see the live data here, not the copy.', { icon: 'frozen' }) : arch ? Kit.notice('info', 'Archive only.', 'The app can show and compare this year, but not prepare its return. There is no earlier year in your vault. Changes cannot be shown.') : s === 'partial' ? Kit.notice('info', '2 documents of this year are still read.', 'The numbers can change.', { icon: 'machine' }) : '';
      var openList = arch || frozen ? '' : '<section class="c-open"><h2>Still open</h2><ul>' + [[D.toCheck(y), 'values to check', '#p06/' + (D.docsToCheck(y)[0] || { id: 'd07' }).id, 'Check them'], [chk.MISSING.length, 'missing papers', '#p11/' + (chk.MISSING[0] || { id: '' }).id, 'Show them'], [G.openOwn().length, 'questions that no paper answers', '#p12/q.' + G.openOwn()[0], 'Answer them'], [D.questions.filter(function (q) { return q.state === 'open' && q.year === y; }).length, 'open questions in your list', '#p18', 'Read them']].filter(function (r) { return r[0]; }).map(function (r) { return '<li><a href="' + r[2] + '"><b>' + r[0] + '</b><span>' + r[1] + '</span><em>' + r[3] + '</em></a></li>'; }).join('') + '</ul></section>' + G.dupLine(y);
      var found = arch || frozen ? '' : '<section><h2>Found by the app</h2><div class="k-card"><ul>' + D.findings.filter(function (f) { return f.kind !== 'Missing paper'; }).map(Kit.finding).join('') + '</ul></div></section>';
      var totals = '<section class="c-tot"><h2>' + (arch ? 'From the filed return' : 'What the checked papers say') + '</h2>' + (arch ? '<div class="c-sec c-flat">' + D.doc.d27.values.map(function (v) { return '<a href="#p06/' + v.id + '"><span><b>' + esc(v.en) + '</b><small lang="de">' + esc(v.de) + '</small></span><span class="c-sum">' + Kit.money(v.amount) + '</span></a>'; }).join('') + '</div>' : groups.map(function (k) { return '<h3>' + k + '</h3>' + D.overview(y).filter(function (x) { return x.group === k; }).map(function (x) { return sectionRow(x, y); }).join(''); }).join('')) + '</section>';
      return G.page({
        kind: 'room', where: 'Tax year', title: String(y), titleCls: 'g-h-l', cls: 'c-year',
        head: '<p class="g-lead">' + (frozen ? 'The return is filed and frozen.' : arch ? 'Readable and searchable.' : 'The return is a draft. ' + g.ready + ' of ' + g.of + ' fields are ready.') + '</p>' + (arch ? '' : G.areaNav('year', 'p10', 'Year ' + y)) + '<p class="k-sm">This is not a tax calculation. Totals use only checked values.</p>',
        body: bar + openList + totals + found, ask: 'Ask about the year ' + y,
        dock: frozen ? b('Show the frozen copy', { kind: 'primary', href: '#p14/z1' }) + b('Compare years', { href: '#p15' }) : arch ? b('Compare years', { kind: 'primary', href: '#p15' }) + G.goOn() : G.goOn('primary') + b('Year analysis', { dialog: 'run-approval-year' })
      });
    }
  });

  /* ================================================================ P12 Fill guide: one field at a time */
  var mine = {}, first = 'net2';
  function section(id) { return D.guideSections.filter(function (x) { return x.id === id; })[0]; }
  function guideSteps() {
    var out = []; D.guideSections.forEach(function (s) {
      s.own.forEach(function (k) { out.push({ key: 'q.' + k, own: k, sec: s }); });
      D.guide.filter(function (f) { return f.sec === s.id; }).forEach(function (f) { out.push({ key: f.id, field: f, sec: s }); });
      if (s.complete) out.push({ key: 'q.' + s.complete, own: s.complete, sec: s });
    }); return out;
  }
  function gstate(x) { return x.own ? (D.own[x.own].a === null ? 'none' : 'checked') : D.mapState(x.key); }
  // the place in the form: the section as a sheet, the line of this step is framed
  function sheet(sec, now) {
    var i = D.guideSections.indexOf(sec), l = guideSteps().filter(function (x) { return x.sec === sec; }), two = l.some(function (x) { return x.field && x.field.two; }), c = D.guideCount(sec.id);
    var nav = function (d, icon, t) { var s = D.guideSections[i + d]; return s ? Kit.iconButton(icon, t + ': ' + s.en, { href: '#p12/' + guideSteps().filter(function (x) { return x.sec === s; })[0].key }) : ''; };
    return '<div class="c-sheet"><header><div><p class="k-sm">Section ' + (i + 1) + ' of ' + D.guideSections.length + (c.of ? ', ' + c.ready + ' of ' + c.of + ' ready' : '') + '</p><h2 lang="de">' + esc(sec.de) + '</h2></div><span>' + nav(-1, 'left', 'Section before') + nav(1, 'right', 'Next section') + '</span></header>' + (two ? '<p class="c-cols" aria-hidden="true"><span>State</span><span>Federal</span></p>' : '') + '<ul>' + l.map(function (x) {
      var on = x.key === now, r = x.field ? D.guideField(x.key) : null, o = x.own ? D.own[x.own] : null;
      return '<li><a href="#p12/' + x.key + '"' + (on ? ' aria-current="step"' : '') + '>' + Kit.dot(gstate(x)) + '<span><b lang="' + (r ? 'de' : 'en') + '">' + esc(r ? r.field.de : o.q) + '</b>' + (r && (r.field.no || r.field.code) ? '<small>' + [r.field.no && 'Line ' + r.field.no, r.field.code && (r.field.no ? 'code ' : 'Code ') + r.field.code].filter(Boolean).join(', ') + '</small>' : '') + '</span>' + (r ? '<span class="c-am">' + Kit.money(r.s, { plain: true }) + '</span>' + (two ? '<span class="c-am">' + (r.two ? Kit.money(r.f, { plain: true }) : '') + '</span>' : '') : '<span class="c-am c-am-t">' + (o.a === null ? '—' : esc(o.kind === 'complete' ? 'Yes' : o.a)) + '</span>') + '</a></li>';
    }).join('') + '</ul>' + (sec.id === 'income' || sec.id === 'result' ? G.dupLine(1970) : '') + '<footer>Working paper, not a tax form</footer></div>';
  }
  function bigField(r, copied) {
    var f = r.field, st = D.mapState(f.id), m = mine[f.id], state = r.state === 'EMPTY' || r.state === 'NOT_SUPPORTED' ? 'none' : st, own = m && m.amount !== null;
    var word = own ? 'Your entry' : r.state === 'NEEDS_CHECK' ? (st === 'none' ? 'No answer yet' : 'Check first') : { none: r.state === 'EMPTY' ? 'Nothing to fill' : 'Not supported', checked: 'Checked by you', calculated: 'Calculated from checked values' }[state] || Kit.stateWords[state];
    var fig = r.two && !own ? '<span class="c-fig2"><span><em>State tax</em>' + Kit.money(r.s) + '</span><span><em>Federal tax</em>' + Kit.money(r.f) + '</span></span>' : Kit.money(own ? m.amount : r.s);
    return G.big({ state: own ? 'checked' : state, label: f.de, labelLang: 'de', sub: f.en, subLang: 'en', word: word, html: fig, chars: r.two && !own ? 8 : 4, n: f.terms.length && !own ? 1 : 0, srcAct: 'g-show-calc', srcLabel: '1, show the calculation' });
  }
  Mock.action('g-show-calc', function () { var c = document.getElementById('g-calc'); if (!c) return; c.open = true; c.scrollIntoView({ block: 'center' }); c.querySelector('summary').focus({ preventScroll: true }); });
  Mock.action('g-copy', function (e, a) { var x = a.split(' '); G.copied[x[0]] = +x[2]; Mock.toast('Copied: ' + x[1] + '. Other programs can read the clipboard.', { icon: 'copy' }); Mock.refresh(); var n = document.querySelector('.g-dock .k-btn-primary'); if (n) n.focus({ preventScroll: true }); });
  Mock.action('g-sum-yes', function (e, id) { D.confirmed[id] = true; Mock.changed({}); var f = document.querySelector('.g-big'); if (f) { f.setAttribute('data-state', 'checked'); f.querySelector('.k-vs').textContent = 'Checked by you'; } var q = e.closest('.g-quiet'); e.remove(); if (q && !q.children.length) q.remove(); Mock.announce('Checked by you'); });
  G.form('mine', function (f) {
    var id = f.getAttribute('data-arg'), t = f.elements.amount.value, x = t.trim() ? Mock.parseMoney(t) : null; if (t.trim() && x === null) { f.elements.amount.setAttribute('aria-invalid', 'true'); f.elements.amount.focus(); return Mock.toast("Write the amount like 1'234.50", { bad: true }); }
    mine[id] = { amount: x, note: f.elements.note.value.trim() }; Mock.refresh(); Mock.toast('Saved');
  });
  Mock.action('g-mine-del', function (e, id) { delete mine[id]; Mock.refresh(); Mock.toast('Your entry is removed. The calculated number is back.'); });
  G.form('own', function (f) {
    var k = f.getAttribute('data-arg'), o = D.own[k], x, a, amount; if (o.kind === 'complete') a = f.elements.a.checked ? 'Yes' : null; else if (o.kind === 'money') { amount = Mock.parseMoney(f.elements.v.value); if (amount === null) { document.getElementById('g-in-h').innerHTML = '<span class="k-er" role="alert">' + ic('cross', { size: 's' }) + "Write the amount like 1'234.50</span>"; return; } a = 'CHF ' + D.fmt(amount); } else { x = f.querySelector('input:checked'); a = x ? x.value : null; }
    if (a === null) { var er = f.querySelector('[data-er]'); er.innerHTML = '<span class="k-er" role="alert">' + ic('cross', { size: 's' }) + (o.kind === 'complete' ? 'Set the tick, or go on without it.' : 'Choose one answer.') + '</span>'; return; }
    var was = o.a, step = guideSteps().filter(function (s) { return s.own === k; })[0]; D.answer(k, a, amount); G.last = { label: o.kind === 'complete' ? step.sec.en + ': nothing else to declare' : o.q, html: o.kind === 'complete' ? '' : esc(a), word: 'Your answer', back: 'q.' + k, snap: was }; Mock.changed({});
    var n = was === null ? G.openOwn()[0] : null, l = guideSteps(), i = l.indexOf(l.filter(function (s) { return s.own === k; })[0]);
    Mock.go('#p12/' + (n ? 'q.' + n : (l[i + 1] || l[0]).key));
  });
  function ownStep(x) {
    var o = D.own[x.own], er = '<p data-er></p>', body;
    if (o.kind === 'complete') body = '<div class="c-pick">' + Kit.checkbox(o.q, { name: 'a', checked: o.a !== null, cls: 'c-bigck' }) + '</div>' + p('Without this tick, the total of “<span lang="de">' + esc(x.sec.de) + '</span>” shows —.');
    else if (o.kind === 'money') body = G.bigInput({ state: 'edit', word: 'Your entry', label: o.q, value: D.fmt(o.amount) }) + '<p id="g-in-h" class="k-sm k-muted">Write the amount like 1\'234.50</p>' + p(esc(o.help));
    else body = '<fieldset class="c-pick"><legend class="k-sr">' + esc(o.q) + '</legend>' + (o.options || ['Yes', 'No']).map(function (t) { return '<label class="k-rd"><input type="radio" name="a" value="' + esc(t) + '"' + (o.a === t ? ' checked' : '') + '><span>' + esc(t) + '</span></label>'; }).join('') + '</fieldset>' + p(esc(o.help));
    return { title: o.kind === 'complete' ? 'Is that all for this part?' : o.q.replace(/Person (\d)/, 'Person\u00a0$1'), body: '<form id="own" class="g-body" data-g-form="own" data-arg="' + x.own + '">' + body + er + '</form>' + (o.note ? '<p class="k-sm"><b>Your note.</b> ' + esc(o.note) + '</p>' : ''), main: b(o.a === null ? 'Save answer' : 'Keep this answer', { kind: 'primary', submit: true, attrs: { form: 'own' } }) };
  }
  function fieldStep(x) {
    var r = D.guideField(x.key), f = r.field, m = mine[x.key], cop = G.copied[x.key] || 0, src = D.source[f.source], nv = (r.open || []).length, nq = r.questions.length, title, lead = '', main, q = '';
    var copy = function (l, a, n) { return b(l, { kind: 'primary', icon: 'copy', act: 'g-copy', arg: x.key + ' ' + D.fmt(a) + ' ' + n }); }, nextB = 'next';
    if (m && m.amount !== null) { title = 'Type this into ZHprivateTax.'; lead = 'You replaced the calculated number ' + (r.s === null ? '—' : 'CHF ' + D.fmt(r.s)) + '.'; main = cop ? nextB : copy('Copy ' + D.fmt(m.amount), m.amount, 1); }
    else if (r.state === 'EMPTY') { title = 'Nothing to fill in here.'; lead = 'No paper of 1970 belongs to this field. Leave it empty, or add your own entry.'; main = nextB; }
    else if (r.state === 'NOT_SUPPORTED') { title = 'Fill this in yourself.'; lead = 'The app does not know this field. If it matters for you, read the official source.'; main = nextB; }
    else if (r.state === 'NEEDS_CHECK') { title = nv ? 'First check ' + plural(nv, 'value') + '.' : 'First answer ' + plural(nq, 'question') + '.'; lead = 'There is no copy button before that, so no unchecked number gets into your return.' + (nv && nq ? ' ' + plural(nq, 'question') + ' ' + (nq === 1 ? 'is' : 'are') + ' open too.' : ''); main = nv ? b('Check ' + plural(nv, 'value'), { kind: 'primary', href: '#p06/' + r.open[0] }) : b('Answer ' + plural(nq, 'question'), { kind: 'primary', href: '#p12/q.' + r.questions[0] }); }
    else if (r.state === 'IMPORT_IN_FORM') { title = 'Import this PDF. Do not type the lines.'; lead = 'ZHprivateTax reads the bank file itself. Compare the total after the import.'; main = cop ? nextB : b('Download the original', { kind: 'primary', icon: 'download', act: 'download', arg: D.doc[f.doc].name }); if (!cop) G.copied[x.key] = 1; }
    else if (f.total) { title = 'Compare this total.'; lead = 'ZHprivateTax calculates this itself. Do not type it.'; main = nextB; }
    else if (r.two) { title = 'Type these into ZHprivateTax.'; main = cop === 0 ? copy('Copy state tax ' + D.fmt(r.s), r.s, 1) : cop === 1 ? copy('Copy federal tax ' + D.fmt(r.f), r.f, 2) : nextB; }
    else { title = 'Type this into ZHprivateTax.'; main = cop ? nextB : copy('Copy ' + D.fmt(r.s), r.s, 1); }
    if (D.isReady(r) && D.mapState(x.key) === 'calculated' && !(m && m.amount !== null)) q = '<p class="g-quiet">' + b('I checked this sum', { kind: 'quiet', size: 's', act: 'g-sum-yes', arg: x.key }) + '</p>';
    var steps = function (c, l) { return (r.two ? '<h4>' + l + '</h4>' : '') + Kit.calculation(r.steps[c], r[c], { label: f.de }); };
    var docs = r.values.map(function (v) { return D.values[v].doc; }).filter(function (d, i, a) { return a.indexOf(d) === i; });
    var body = (lead ? p(lead, 'g-lead') : '') + bigField(r) + q + '<div class="c-more">' + (f.terms.length ? Kit.disclosure('How it is calculated', '<div class="k-stack">' + steps('s', 'State tax') + (r.two ? steps('f', 'Federal tax') : '') + '</div>', { id: 'g-calc', open: r.state !== 'NEEDS_CHECK' && !narrow() }) : '') +
      Kit.disclosure('Where it comes from', '<dl class="k-meta"><dt>Papers</dt><dd>' + (docs.length ? docs.map(function (d) { return Kit.link(D.doc[d].name, '#p06/' + d); }).join('<br>') : 'None') + '</dd><dt>Official source</dt><dd><a class="k-link" lang="de" href="#p20/' + src.id + '.' + f.page + '">' + esc(src.title) + '</a><br>' + esc(src.publisher) + ', ' + src.year + ', page ' + f.page + '</dd></dl>') +
      Kit.disclosure('My entry', '<form class="g-body" data-g-form="mine" data-arg="' + x.key + '">' + Kit.moneyInput('Amount instead of the calculated one', { name: 'amount', value: m && m.amount !== null ? m.amount : '' }) + Kit.textarea('Note', { attrs: { name: 'note', maxlength: 4000 }, value: m ? m.note : '', hint: 'Only for you. Max 4000 characters.' }) + '<div class="k-row">' + b('Save my entry', { submit: true, size: 's' }) + (m ? b('Remove my entry', { kind: 'quiet', size: 's', act: 'g-mine-del', arg: x.key }) : '') + '</div></form>', { side: m ? 'Your entry' : '' }) + '</div>';
    return { title: title, body: body, main: main };
  }
  function freeze(ctx) {
    var n = Math.min(3, Math.max(1, +ctx.arg || 1)), c = D.guideCount(), ready = c.ready === c.of, t = ['i_total', 'd_total', 'taxable', 'w_net'], back = b('Back', { href: n > 1 ? '#p12-freeze/' + (n - 1) : '#p12' });
    var o = { where: '<b>Freeze the filed copy</b>', step: '', proof: n === 2 ? sheet(section('result'), 'taxable') : G.poster(n === 3 && ready ? 'proven' : 'empty'), proofCls: n === 2 ? '' : 'g-proof-poster', ask: 'Ask about the filing' };
    var step = '<div class="c-steps">' + Kit.progress('Step ' + n + ' of 3', n, 3, ['When', 'What', 'Freeze'][n - 1]) + '</div>';
    if (n === 1) return G.page(Object.assign(o, { title: 'When did you file the return?', body: step + Kit.dateInput('Filing date', { value: D.now.date, hint: 'Not in the future. Day, month, year.' }) + Kit.select('Receipt, if you have one', [{ value: '', label: 'No receipt' }].concat(D.docsOf(1970).slice(0, 4).map(function (d) { return { value: d.id, label: d.name }; }))), dock: back + b('Go on', { kind: 'primary', href: '#p12-freeze/2' }) }));
    if (n === 2) return G.page(Object.assign(o, { title: 'Are these the totals that you filed?', body: step + '<dl class="c-facts">' + t.map(function (k) { var r = D.guideField(k); return '<div data-s="' + D.mapState(k) + '"><dt lang="de">' + esc(r.field.de) + '</dt><dd>' + Kit.money(r.s) + '</dd><dd class="c-fs">' + Kit.fieldState(r) + '</dd></div>'; }).join('') + '</dl>', dock: back + b('Yes, go on', { kind: 'primary', href: '#p12-freeze/3' }) }));
    return G.page(Object.assign(o, { title: 'The copy never changes.', body: step + p('You can delete it only as a whole. You say that this was filed; the app cannot prove it.', 'g-lead') + (ready ? '' : Kit.notice('warning', 'The return is not ready.', c.ready + ' of ' + c.of + ' fields are ready. You can freeze it when all of them are.')), dock: back + (ready ? b('Freeze the filed copy', { kind: 'primary', href: '#p14/z1' }) : b('Show what is open', { kind: 'primary', href: '#p04' })) }));
  }
  Mock.page('p12', {
    render: function (ctx) {
      var s = ctx.state;
      if (s === 'empty') return G.note('empty', 'Create the fill guide for 1970', p('It shows each field of the Zurich return: what to type, how it is calculated and which paper it comes from. You type it into ZHprivateTax yourself.', 'g-lead') + p('Working paper, not a tax form.', 'k-sm k-muted'), b('Create the fill guide', { kind: 'primary', href: '#p12' }), { kind: 'wide' });
      if (s === 'not-supported') return G.note('empty', 'No fill guide for 1968', p('A fill guide exists only for years that the app supports: 1969, 1970.', 'g-lead') + p('You can still read, search and compare the papers of 1968.'), b('Open 1970', { href: '#p12' }) + b('Look at 1968', { kind: 'primary', href: '#p10-archive' }));
      if (s === 'all-ready') return G.note('proven', 'All fields are ready.', p('Each number comes from values that you checked. Next, collect the papers that the canton asks for.', 'g-lead') + '<p class="g-quiet">' + b('Go through the fields again', { kind: 'quiet', size: 's', href: '#p12/net1' }) + '</p>', b('Freeze the filed copy', { href: '#p12-freeze' }) + b('Attachments', { kind: 'primary', href: '#p13' }), { where: '<b>Fill guide 1970</b>' });
      if (s === 'freeze') return freeze(ctx);
      if (s === 'loading') return G.loading('Fill guide', 'The app calculates the fields');
      if (s !== 'ready' && s !== 'changed') return G.common(ctx);
      var l = guideSteps(), x = l.filter(function (y) { return y.key === (ctx.arg || first); })[0]; if (!x) return G.common({ state: 'not-found', page: ctx.page });
      first = x.key; var i = l.indexOf(x), y = x.own ? ownStep(x) : fieldStep(x), n = l[i + 1], pr = l[i - 1], prev = pr ? Kit.iconButton('left', 'Previous', { href: '#p12/' + pr.key }) : '', keep = G.last && /^q\./.test(G.last.back || '') && G.last.back !== x.key;
      var next = function (k) { return n ? b('Next', { kind: k, href: '#p12/' + n.key }) : b('Attachments', { kind: k, href: '#p13' }); };
      return G.page({
        proofLast: true, before: (s === 'changed' ? Kit.notice('warning', 'Changed after filing.', 'The frozen copy of 20.01.1970 is not changed.', { actions: b('Show the copy', { size: 's', href: '#p14/z1' }) + b('Freeze again', { size: 's', href: '#p12-freeze' }) }) : '') + (keep ? G.lastLine() : ''),
        proof: sheet(x.sec, x.key), proofCls: 'c-sheetw', proofLabel: 'Place in the form', where: '<b>Fill guide 1970</b>, ' + esc(x.sec.en.toLowerCase()), step: 'Step ' + (i + 1) + ' of ' + l.length,
        title: y.title, body: y.body + p('This page is easier to use on a computer.', 'k-sm k-muted g-only-narrow'), dock: prev + (y.main === 'next' ? next('primary') : next('secondary') + y.main), ask: 'Ask about this field'
      });
    },
    thread: function (ctx) {
      if (['empty', 'all-ready', 'not-supported'].indexOf(ctx.state) >= 0) return false; if (['ready', 'changed'].indexOf(ctx.state) < 0) return null; var now = ctx.arg || first, c = D.guideCount(), was = '';
      return { label: c.ready + ' of ' + c.of + ' fields for the return are ready', items: guideSteps().map(function (x) { var g = was && was !== x.sec.id; was = x.sec.id; return { label: x.field ? x.field.de : D.own[x.own].q, group: x.sec.en, state: gstate(x), word: x.field ? Kit.fieldStates[D.guideField(x.key).state][1] : D.own[x.own].a === null ? 'No answer yet' : 'Your answer', href: '#p12/' + x.key, now: x.key === now, gap: g }; }) };
    },
    mount: function (el) {
      var cur = el.querySelector('.c-sheet [aria-current]'), box = el.querySelector('.g-proof'); if (cur && box && !narrow() && cur.offsetTop + 120 > box.clientHeight) box.scrollTop = cur.offsetTop + 180 - box.clientHeight;
      function key(ev) { var t = ev.target; if (/^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName) || !t.closest('[data-q]')) return; if (ev.key.toLowerCase() === 'c' && !ev.ctrlKey && !ev.metaKey) { var c = el.querySelector('[data-act=g-copy]'); if (c) c.click(); } if (ev.ctrlKey && ev.key === 'ArrowRight') { var n = el.querySelectorAll('.c-sheet header a'); if (n.length) n[n.length - 1].click(); } }
      el.addEventListener('keydown', key); return function () { el.removeEventListener('keydown', key); };
    }
  });

  /* ================================================================ P17 Run and answer */
  var part = {}, sim = {}, simTimer;
  var ORDER = ['queued', 'starting', 'running', 'checking', 'done'];
  function runOf(ctx) { var a = (ctx.arg || '').split('.'), r = { running: 'r6', unknown: 'r3', refused: 'r4', failed: 'r5', cancelled: 'r7', year: 'r2', withdrawn: 'r1' }[ctx.state]; return { run: D.run[a[0] || r || 'r1'], sub: a[1] }; }
  function goPart(id, i) { part[id] = i; Mock.refresh(); var n = document.querySelector('.c-part[data-on]'); if (n) { n.scrollIntoView({ block: 'nearest' }); n.querySelector('button').focus({ preventScroll: true }); if (narrow()) window.scrollTo({ top: n.getBoundingClientRect().top + scrollY - document.querySelector('.g-app').querySelector('.g-stage').offsetTop - 16 }); } }
  Mock.action('g-part', function (e, a) { a = a.split(' '); goPart(a[0], +a[1]); });
  var cite0 = Mock.actions.cite;
  Mock.action('cite', function (e, n, ev, ctx) { // the source comes beside the statement; Escape goes back
    if (!ctx || ctx.page.id !== 'p17') return cite0(e, n, ev, ctx);
    var r = runOf(ctx).run, i = D.answers[r.id].statements.findIndex(function (s) { return (s.cite || []).indexOf(+n) >= 0; }); if (part[r.id] !== i) { part[r.id] = i; Mock.refresh(); }
    var c = [].filter.call(document.querySelectorAll('[data-src="' + n + '"]'), function (x) { return x.offsetParent; })[0]; Mock.citeBack = document.querySelector('.c-part[data-on] .k-cite'); if (c) { c.focus({ preventScroll: true }); if (narrow()) c.scrollIntoView({ block: 'nearest' }); }
  });
  function srcOf(s, a, bad, small) {
    var n = (s.cite || [])[0], c = a.citations.filter(function (x) { return x.n === n; })[0];
    if (!c) return '<div class="c-src c-nosrc">' + Kit.emptyArt() + '<h2>This part has no source.</h2><p>' + (s.type === 'unknown' ? 'The analyst says that it does not know. That is a complete answer.' : 'It is an explanation in the words of the AI. No official text and no paper proves it.') + '</p></div>';
    var card = Kit.citationCard(c, { withdrawn: bad && c.kind === 'source', id: 'src-' + (small ? 'm' : 'd') + n }).replace('<article', '<article data-src="' + n + '"');
    if (c.kind === 'value') return '<div class="c-src">' + card + (small ? '' : '<div class="c-srcp">' + Kit.paper(D.values[c.value].doc, { marks: true, active: c.value }) + '</div>') + '</div>';
    return '<div class="c-src">' + card + (small ? '' : '<div class="c-srcp"><div class="k-paper" data-theme="light" lang="de" role="img" aria-label="Page ' + c.page + ' of the source"><div class="k-pp c-law">' + D.sourceText(c.source, c.page).map(function (t, i) { return i ? '<p' + (t === c.quote ? ' class="k-hit"' : '') + '>' + esc(t) + '</p>' : '<h2 class="k-pt">' + esc(t) + '</h2>'; }).join('') + [92, 85, 60].map(function (w) { return '<div class="k-gr" style="--w:' + w + '%"></div>'; }).join('') + '</div></div></div>') + '</div>';
  }
  function used(r) { var pr = D.providers[0]; return Kit.disclosure('What was used', '<dl class="k-meta"><dt>Papers</dt><dd>' + r.docs.map(function (d) { return Kit.link(D.doc[d].name, '#p06/' + d); }).join('<br>') + '</dd><dt>Provider</dt><dd>' + pr.name + ', ' + pr.country + '</dd><dt>Model</dt><dd>' + pr.model + '</dd><dt>Library</dt><dd>' + D.corpusRelease + '</dd><dt>Cost</dt><dd>' + Kit.money(r.cost === null ? 1 : r.cost) + '</dd></dl>'); }
  function meta(r) { return (r.kind === 'year' ? 'Year analysis' : 'Question') + ', ' + r.year + ', ' + r.at; }
  function runButtons(r) { return '<p class="g-quiet">' + b('Save as open question', { kind: 'quiet', size: 's', toast: 'Saved as open question.' }) + b('Ask again', { kind: 'quiet', size: 's', act: 'g-again', arg: r.id }) + b('Delete', { kind: 'quiet', size: 's', dialog: 'delete-run', arg: r.id }) + '</p>'; }
  Mock.action('g-again', function (e, id) { var r = D.run[id]; if (r.kind === 'year') Mock.dialog('run-approval-year'); else G.askRun(r.q, r.docs); });
  Mock.action('g-stop', function (e, id) { clearTimeout(simTimer); D.run[id].state = 'CANCELLED'; D.run[id].cost = 0; Mock.go('#p17/' + id); });
  Mock.action('g-prop', function (e, a) {
    a = a.split(' '); var r = D.answers[a[0]], q = r.proposals[+a[1]], ok = a[2] === 'yes'; q.state = ok ? 'accepted' : 'rejected';
    if (ok && q.kind === 'value') { D.correct(q.value, q.to); Mock.changed({ value: q.value }); }
    if (ok && q.kind === 'question') D.questions.unshift({ id: 'o9', title: q.toText + '.', year: 1970, from: 'Analyst', run: a[0], date: D.now.date, docs: ['d07'], sources: [], state: 'open', facts: [] });
    Mock.toast(ok ? 'The proposal is accepted.' : 'The proposal is rejected. Nothing was changed.'); var n = r.proposals.findIndex(function (x) { return x.state === 'open'; }); Mock.go('#p17/' + a[0] + (n >= 0 ? '.' + (n + 1) : ''));
  });
  function proposal(r, k) {
    var a = D.answers[r.id], q = a.proposals[k - 1], v = q.value && D.values[q.value], arg = r.id + ' ' + (k - 1), val = function (x) { return q.kind === 'value' ? Kit.money(x) : ''; };
    if (q.state !== 'open') return G.note(q.state === 'accepted' ? 'proven' : 'empty', q.state === 'accepted' ? 'You accepted this proposal.' : 'You rejected this proposal.', p(q.state === 'accepted' ? esc(q.target) + ' is changed.' : 'Nothing was changed.', 'g-lead'), b('Back to the answer', { kind: 'primary', href: '#p17/' + r.id }));
    return G.page({
      proof: v ? '<div class="c-one">' + Kit.paper(v.doc, { marks: false }) + '</div>' : '<div class="c-src c-nosrc">' + Kit.emptyArt() + '<h2>No paper answers this.</h2><p>' + esc(q.why) + '</p></div>', proofLabel: 'The paper', where: Kit.machineMark('proposed'), step: '',
      title: q.kind === 'value' ? 'Change this value to CHF ' + D.fmt(q.to) + '?' : 'Note this as an open question?', body: p('Proposal ' + k + ' of ' + a.proposals.length + '. ' + esc(q.target) + '.', 'g-lead') + '<div class="k-now c-now"><div><small>Now</small>' + (v ? val(q.now) : esc(q.nowText)) + '</div>' + ic('arrow') + '<div><small>New</small>' + (v ? val(q.to) : '<span class="k-lg">' + esc(q.toText) + '</span>') + '</div></div>' + p('<b>Why.</b> ' + esc(q.why)) + (v ? hints([ic('document', { size: 's' }) + 'No place found on the page. Look at the whole paper.']) : ''),
      dock: b('Reject', { act: 'g-prop', arg: arg + ' no' }) + b('Accept', { kind: 'primary', act: 'g-prop', arg: arg + ' yes' }), ask: { text: 'Ask about this proposal', docs: v ? [v.doc] : [] }
    });
  }
  function running(r) {
    var now = sim[r.id] || (r.fresh ? 'queued' : 'running'), i = ORDER.indexOf(now), t = ['It waits for a free place', 'A closed environment starts', 'The analyst works', 'The app checks the answer', 'The answer is ready'], sub = ['Nothing runs yet.', 'It is made for this question only, and deleted after it.', plural(r.minutes, 'minute') + ' so far, 30 at most. Nobody sees what it reads before the end.', 'Normal code compares each quote with the source and each amount with your values. No AI does this.', 'Each quote and each amount was compared with its source.'];
    return G.page({
      proof: '<div class="c-run">' + Kit.runProgress(now, r.minutes, r.docs.length) + '</div>', proofCls: 'c-runw', cls: 'g-low', proofLabel: 'Steps of this run', where: meta(r), step: '', title: t[i], titleCls: 'g-h-l',
      body: p(sub[i], 'g-lead') + '<p class="c-quote">' + esc(r.q) + '</p>' + (i < 4 ? '<p class="k-st" role="status">' + Kit.work() + 'You can leave this page. The answer waits for you.</p>' : ''),
      dock: i < 4 ? b('Stop', { act: 'g-stop', arg: r.id }) + b('Go on with your papers', { kind: 'primary', href: '#p04' }) : b('Read the answer', { kind: 'primary', act: 'g-open-answer', arg: r.id }), ask: 'Ask something else'
    });
  }
  Mock.action('g-open-answer', function (e, id) { var r = D.run[id]; r.state = r.then || 'ANSWERED'; r.cost = 1; delete sim[id]; Mock.go('#p17/' + id); });
  function noAnswer(r, why) {
    var back = b('Back to the list', { href: '#p16' }), T = {
      UNKNOWN: ['I do not know.', p('No official source in the library answers this.', 'g-lead') + p('That is a complete answer. A guess would not help your return.'), back + b('Save as open question', { kind: 'primary', href: '#p18', toast: 'Saved as open question.' })],
      REFUSED: ['The app blocked this answer.', p('A check failed. A quote or its source could not be proven, so you do not see the answer.', 'g-lead') + p('The cost is charged: ' + Kit.money(r.cost) + '.'), back + b('Ask again', { kind: 'primary', act: 'g-again', arg: r.id })],
      FAILED: ['There is no answer.', p(esc((D.failures[r.code] || ['The work failed.'])[0]) + ' Your question is kept.', 'g-lead') + p('Nothing was charged.'), back + b('Try again', { kind: 'primary', act: 'g-again', arg: r.id })],
      CANCELLED: ['You stopped this run.', p('Cost until then: ' + Kit.money(r.cost) + '.', 'g-lead'), back + b('Ask again', { kind: 'primary', act: 'g-again', arg: r.id })]
    }[r.state];
    return G.page({ cls: 'g-low', proof: G.poster('empty'), proofCls: 'g-proof-poster', where: meta(r), step: '', title: T[0], titleCls: 'g-h-l', body: '<p class="c-quote">' + esc(r.q) + '</p>' + T[1] + '<div class="c-more">' + used(r) + '</div>' + '<p class="g-quiet">' + b('Delete', { kind: 'quiet', size: 's', dialog: 'delete-run', arg: r.id }) + '</p>', dock: T[2], ask: 'Ask it in other words' });
  }
  function answer(r, bad) {
    var a = D.answers[r.id], n = a.statements.length, i = Math.min(part[r.id] || 0, n - 1), s = a.statements[i], op = a.proposals.filter(function (q) { return q.state === 'open'; }).length, year = !!a.findings, W = { rule: 'Rule', amount: 'Amount', explain: 'Explanation', unknown: 'Unknown' };
    var unch = a.statements.some(function (x) { return x.value && D.values[x.value].state !== 'checked'; });
    var warn = (bad ? Kit.notice('danger', 'Source 1 was withdrawn on 15.03.1970.', 'Do not use this answer without a new check.') : '') + (unch ? Kit.notice('warning', 'One value in this answer is not checked.', 'Check it on its paper before you use it.') : '');
    var found = year ? '<section class="c-found"><h2>Found by the app</h2><ul>' + a.findings.map(function (f) { return Kit.finding(D.findings.filter(function (y) { return y.id === f; })[0]); }).join('') + '</ul></section><h2>Explained by the AI</h2>' : '';
    var list = '<ol class="c-parts">' + a.statements.map(function (x, j) {
      var v = x.value && D.values[x.value], on = j === i, cites = (x.cite || []).map(function (c) { return Kit.cite(c); }).join('');
      return '<li class="c-part"' + (on ? ' data-on' : '') + '><button type="button" data-act="g-part" data-arg="' + r.id + ' ' + j + '"' + (on ? ' aria-current="step"' : '') + '>' + W[x.type] + '<span class="k-sr">, part ' + (j + 1) + ' of ' + n + '</span></button><div><p>' + esc(x.text) + (v ? '' : cites) + '</p>' + (v ? '<p class="c-pv">' + Kit.bind('value', v.id) + cites + '</p><p class="k-sm">' + Kit.bind('value-state-long', v.id) + '</p>' : '') + (on ? '<div class="g-only-narrow">' + srcOf(x, a, bad, true) + '</div>' : '') + '</div></li>';
    }).join('') + '</ol>';
    var last = i >= n - 1, main = !last ? b('Next part', { kind: 'primary', act: 'g-part', arg: r.id + ' ' + (i + 1) }) : bad ? b('Ask again', { kind: 'primary', act: 'g-again', arg: r.id }) : op ? b('Decide ' + plural(op, 'proposal'), { kind: 'primary', href: '#p17/' + r.id + '.' + (a.proposals.findIndex(function (q) { return q.state === 'open'; }) + 1) }) : b('Back to the next step', { kind: 'primary', href: '#p04' });
    return G.page({
      cls: 'c-answer', proof: srcOf(s, a, bad), proofCls: 'g-only-wide', proofLabel: 'Source of this part', where: Kit.machineMark('ai') + ' <span class="k-muted">' + meta(r) + '</span>', step: '', title: r.q, titleCls: 'g-h-m',
      body: warn + found + list + '<div class="c-check">' + ic('source') + '<p>' + D.checkText + '</p></div><div class="c-more">' + (a.proposals.length ? Kit.disclosure('Proposals', '<ul class="c-lines">' + a.proposals.map(function (q, k) { return '<li>' + Kit.link(q.target, '#p17/' + r.id + '.' + (k + 1)) + '<br><span class="k-sm k-muted">' + { open: 'Waits for your decision', accepted: 'You accepted it', rejected: 'You rejected it', outdated: 'The value changed since this proposal' }[q.state] + '</span></li>'; }).join('') + '</ul>', { side: op ? op + ' open' : 'decided' }) : '') + used(r) + '</div>' + runButtons(r),
      dock: (i ? b('Part before', { act: 'g-part', arg: r.id + ' ' + (i - 1) }) : b('Back to the list', { href: '#p16' })) + main, ask: { text: 'Ask a follow-up question', docs: r.docs }
    });
  }
  Mock.page('p17', {
    render: function (ctx) {
      var x = runOf(ctx), r = x.run, s = ctx.state; if (!r) return G.common({ state: 'not-found', page: ctx.page });
      if (s === 'loading') return G.loading('Answer', 'The answer opens');
      if (s === 'error') return G.common(ctx);
      if (r.state === 'RUNNING') return running(r);
      if (!D.answers[r.id] || (r.state !== 'ANSWERED')) return noAnswer(r);
      if (x.sub && D.answers[r.id].proposals[+x.sub - 1]) return proposal(r, +x.sub);
      return answer(r, s === 'withdrawn');
    },
    thread: function (ctx) {
      var x = runOf(ctx), r = x.run, a = r && D.answers[r.id]; if (!r || ctx.state === 'loading' || ctx.state === 'error') return null;
      if (r.state === 'RUNNING') { var k = ORDER.indexOf(sim[r.id] || (r.fresh ? 'queued' : 'running')); return { label: 'Step ' + (k + 2) + ' of 6 of this run', items: [{ label: 'You approved ' + plural(r.docs.length, 'paper'), state: 'checked', word: 'Your decision', href: '#p17/' + r.id }].concat(['Waits for a free place', 'A closed environment starts', 'The analyst works', 'The app checks citations and amounts', 'Answer'].map(function (t, j) { return { label: t, state: j < k ? 'done' : 'none', word: j < k ? 'Done' : j === k ? 'Now' : 'Later', now: j === k, href: '#p17/' + r.id }; })) }; }
      if (!a || r.state !== 'ANSWERED') return null; var i = part[r.id] || 0, n = a.statements.length;
      return { label: x.sub ? 'Proposal ' + x.sub + ' of ' + a.proposals.length : 'Part ' + (i + 1) + ' of ' + n + ' of the answer', items: a.statements.map(function (q, j) { return { label: q.text, group: 'Answer', state: j <= i || x.sub ? 'done' : 'none', word: j < i ? 'Read' : 'Part ' + (j + 1), now: !x.sub && j === i, href: '#p17/' + r.id }; }).concat(a.proposals.map(function (q, j) { return { label: q.target, group: 'Proposals', gap: !j, state: q.state === 'accepted' ? 'checked' : q.state === 'rejected' ? 'done' : 'none', word: q.state === 'open' ? 'Waits for you' : 'Decided', now: +x.sub === j + 1, href: '#p17/' + r.id + '.' + (j + 1) }; })) };
    },
    mount: function (el, ctx) { // the run goes on by itself, step by step, and stops at "the answer is ready"
      var r = runOf(ctx).run; clearTimeout(simTimer); if (!r || r.state !== 'RUNNING') return null;
      var now = sim[r.id] || (r.fresh ? 'queued' : 'running'), i = ORDER.indexOf(now), wait = [2200, 2200, 9000, 3200][i]; if (i >= 4) return null;
      simTimer = setTimeout(function () { sim[r.id] = ORDER[i + 1]; if (sim[r.id] === 'running' && r.fresh) r.minutes = 1; Mock.refresh(); Mock.announce('Step ' + (i + 3) + ' of 6'); }, wait);
      return function () { clearTimeout(simTimer); };
    }
  });
})();
