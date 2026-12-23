/* Version 3, The Guide: pages, part A. P01, P02, P05, P07, P08, P09, P11, P13, P14, P15.
   Mock only, not product code. See DESIGN.md. Class prefix "ga-". */
(function () {
  'use strict';
  var D = window.D, Kit = window.Kit, Mock = window.Mock, G = window.G, esc = Kit.esc, ic = Kit.icon, b = Kit.button, plural = Kit.plural;
  var p = function (t, cls) { return '<p' + (cls ? ' class="' + cls + '"' : '') + '>' + t + '</p>'; };
  var lead = function (t) { return p(t, 'g-lead'); };
  var quiet = function (list) { list = list.filter(Boolean); return list.length ? '<p class="g-quiet">' + list.join('') + '</p>' : ''; };
  var q = function (label, o) { return b(label, Object.assign({ kind: 'quiet', size: 's' }, o)); };
  var $ = function (s, el) { return (el || document).querySelector(s); };
  var $$ = function (s, el) { return [].slice.call((el || document).querySelectorAll(s)); };
  var wideScreen = function () { return window.matchMedia('(min-width:1000px)').matches; };
  var states = function (id, more) { return D.pages[id].states.concat(more); };
  var err = function (text) { return '<span class="k-er" role="alert">' + ic('cross', { size: 's' }) + '<span>' + esc(text) + '</span></span>'; };
  var who = function (it) { return it.person ? D.persons[it.person].name : it.issuer || ''; };

  /* ================================================================ P01 Welcome */
  Mock.action('ga-try', function (el) {
    var f = $('.ga-demo .g-big'), on = f.getAttribute('data-state') !== 'checked';
    f.setAttribute('data-state', on ? 'checked' : 'machine'); $('.k-vs', f).textContent = Kit.stateWords[on ? 'checked' : 'machine'];
    el.textContent = on ? 'Take it back' : 'Yes, the same';
    $('.ga-demo-t').textContent = on ? 'Orange means that a person said yes. Only then does a number count.' : 'Dots mean that a machine read it. Does the paper say the same?';
    Mock.announce(on ? 'Checked by you' : 'Read by machine');
  });
  Mock.action('ga-lang', function (el, a) { if (a === 'en') return; $$('button', el.parentNode).forEach(function (x) { x.setAttribute('aria-pressed', String(x.getAttribute('data-arg') === 'en')); }); Mock.toast('The German texts are not in this mock-up.'); });
  function demo() {
    return '<div class="ga-demo"><div class="ga-demo-p" aria-hidden="true">' + Kit.paper('d07', { marks: false }) + '</div><div class="ga-demo-f"><p class="k-sm"><b>Try it.</b> An example with TEST data.</p>' +
      G.big({ state: 'machine', label: 'Childcare costs', sub: 'Betreuungskosten total', html: Kit.money(2), chars: 4, n: 1 }) + '<div class="ga-demo-a"><p class="ga-demo-t" role="status">Dots mean that a machine read it. Does the paper say the same?</p>' + b('Yes, the same', { act: 'ga-try' }) + '</div></div></div>';
  }
  Mock.page('p01', {
    layout: 'public',
    render: function (ctx) {
      var m = { 'logged-out': ['info', 'You are logged out.', 'Your vault is locked.'], 'login-ended': ['warning', 'Your login ended.', 'Log in again. Your papers are not affected.', 'clock'], deleted: ['info', 'Your account is deleted.', 'Your papers and your keys are deleted too.', 'delete'], error: ['danger', 'The login service does not answer.', 'Your documents are not affected.'] }[ctx.state];
      if (!m && ctx.state !== 'ready') return null;
      return G.page({
        kind: 'wide', proofLast: true, cls: 'ga-welcome', proof: demo(), proofLabel: 'Example', ask: false,
        before: m ? Kit.notice(m[0], m[1], m[2], m[3] ? { icon: m[3] } : {}) : '',
        title: 'Keep your documents locked with your own key, find them, and prepare your tax return.',
        body: '<ul class="ga-true"><li>' + ic('lock') + '<div><h2>Copied data stays closed</h2><p>' + esc(D.promises.copy) + '</p></div></li><li>' + ic('passkey') + '<div><h2>We store no key that opens your vault</h2><p>If you lose all your keys, we cannot help.</p></div></li><li>' + ic('clock') + '<div><h2>Open only while you need it</h2><p>' + esc(D.promises.session) + '</p></div></li></ul>' +
          p('You need an account. Accounts are made by the operator. After your first login you ' + Kit.link('set up your vault', '#p02') + '.'),
        dock: ctx.state === 'error' ? b('Try again', { kind: 'primary', href: '#p01' }) : b('Log in', { kind: 'primary', href: '#p03' }),
        below: '<footer class="g-below ga-foot"><div>' + Kit.segmented('Language', [{ value: 'en', label: 'English' }, { value: 'de', label: 'Deutsch' }], { value: 'en', act: 'ga-lang' }) + Kit.segmented('Colours', [{ value: 'light', label: 'Light' }, { value: 'dark', label: 'Dark' }, { value: 'system', label: 'System' }], { value: Mock.theme || 'system', act: 'theme' }) + '</div><p class="k-sm">' + Kit.link('Privacy', '#p31') + '<span>Version ' + esc(D.version) + '</span></p></footer>'
      });
    }
  });

  /* ================================================================ P02 First run: six steps */
  var SIX = ['Privacy', 'Device', 'Passkey', 'Recovery key', 'Check', 'Warning'], S = {}, setupTimer;
  function fresh() { S = { device: '', key: 0, name: 'TEST computer', sheet: false, code: false, sure: false }; }
  fresh();
  function six(n) {
    return '<div class="ga-six"><p><b>Set up your vault</b><span>Step ' + n + ' of 6' + '<span class="ga-six-w">, ' + SIX[n - 1] + '</span></span></p><ol>' + SIX.map(function (t, i) { var s = i + 1 < n ? 'done' : i + 1 === n ? 'now' : 'open'; return '<li data-s="' + s + '"' + (s === 'done' && i === 1 ? ' data-by="app"' : '') + (s === 'now' ? ' aria-current="step"' : '') + '><i aria-hidden="true">' + (s === 'done' ? ic('tick', { size: 's' }) : '') + '</i><span>' + t + '<span class="k-sr">' + (s === 'done' ? ', done' : s === 'now' ? ', now' : '') + '</span></span></li>'; }).join('') + '</ol></div>';
  }
  var stopLater = function () { return q('Stop and continue later', { href: '#p01-logged-out' }); };
  // pictures made of the brand rectangles: a device with room for a key
  function device(kind) {
    return '<svg class="g-poster" viewBox="0 0 240 320" preserveAspectRatio="xMidYMid slice" aria-hidden="true"><rect class="p-sk" width="240" height="320"/><path class="ga-dev" d="M30 72H210V206H30Z"/><path class="ga-dev-b" d="M8 206H232V230H8Z"/>' + (kind === 'yes' ? '<rect class="p-in" x="92" y="111" width="56" height="56"/>' : '<rect class="ga-dash" x="92" y="111" width="56" height="56"/>' + (kind === 'no' ? '<path class="ga-dev" d="M104 123L136 155M136 123L104 155"/>' : '')) + '</svg>';
  }
  function three() {
    var l = [['Make the passkey', 'Your device asks for a finger, a face or a PIN.'], ['Test it once', 'The app sees if the key gives its secret.'], ['Test it again', 'The key opens the empty vault.']];
    return '<ol class="ga-three">' + l.map(function (x, i) { var s = S.key > i + 1 ? 'done' : S.key === i + 1 ? 'now' : 'open'; return '<li data-s="' + s + '"><i aria-hidden="true">' + (s === 'done' ? ic('tick') : i + 1) + '</i><div><b>' + x[0] + '</b><span>' + (s === 'now' ? Kit.work() + ' Waiting for your device' : s === 'done' ? 'You did this' : x[1]) + '</span></div></li>'; }).join('') + '</ol>';
  }
  function slots() { var s = ''; for (var i = 1; i <= 9; i++) s += '<li data-slot-n="' + i + '"><b></b><span>' + (i === 9 ? 'Check' : i) + '</span></li>'; return '<div class="ga-hidden"><p><b>The key is hidden now</b><br>Read it from your paper.</p><ol class="ga-slots" aria-hidden="true">' + s + '</ol></div>'; }
  Mock.action('ga-make-key', function () {
    var i = $('[name=device]'); if (i) { if (!i.value.trim()) { i.setAttribute('aria-invalid', 'true'); i.focus(); return Mock.toast('Give this device a name.', { bad: true }); } S.name = i.value.trim(); }
    S.key = 1; Mock.refresh(); Mock.announce('Waiting for your device, 1 of 3');
    (function next() { clearTimeout(setupTimer); setupTimer = setTimeout(function () { if (!Mock.ctx || Mock.ctx.id !== 'p02' || Mock.ctx.state !== 'step3') return; S.key++; Mock.refresh(); if (S.key < 4) { Mock.announce('Waiting for your device, ' + S.key + ' of 3'); next(); } else { Mock.announce('Your passkey works'); $('.g-q h1').focus({ preventScroll: true }); } }, 1200); })();
  });
  Mock.action('ga-show-key', function () { S.sheet = true; Mock.refresh(); $('.g-q h1').focus({ preventScroll: true }); window.scrollTo(0, 0); Mock.announce('Your recovery key is on the screen'); });
  Mock.action('ga-new-key', function () { S.sheet = false; Mock.go('#p02-step4'); });
  Mock.action('ga-check-device', function () { S.device = ''; Mock.go('#p02-step2'); });
  Mock.action('ga-sure', function (el) { S.sure = el.checked; Mock.refresh(); var i = $('.ga-sure input'); if (i) i.focus({ preventScroll: true }); });
  Mock.action('ga-open-vault', function () { fresh(); Mock.vault.state = 'open'; Mock.vault.soft = false; Mock.go('#p04-empty'); });
  Mock.action('ga-restart', function () { Mock.dialog({ title: 'Start again?', body: '<p>This deletes the empty vault and makes a new one. No document is lost, because the vault is empty.</p>', actions: b('Start again', { kind: 'primary', act: 'ga-restart-yes' }) + b('Cancel', { act: 'close' }) }); });
  Mock.action('ga-restart-yes', function () { fresh(); S.device = 'yes'; Mock.closeDialog(); Mock.go('#p02-step3'); });
  G.form('ga-key', function (f) {
    var l = $$('[data-rk]', f), bad = null, text = '';
    l.forEach(function (i) { i.removeAttribute('aria-invalid'); });
    l.some(function (i, n) { var v = i.value.trim().toUpperCase(); if (v === 'TEST') return false; bad = i; text = v.length < 4 ? (n === 8 ? 'The check group is not complete.' : 'Group ' + (n + 1) + ' is not complete.') : n === 8 ? 'One of the groups has a typing error. Compare each group with the paper.' : 'Group ' + (n + 1) + ' has a wrong character.'; return true; });
    $('[data-er]', f).innerHTML = bad ? err(text) : ''; if (bad) { bad.setAttribute('aria-invalid', 'true'); bad.focus(); return; }
    Mock.go('#p02-step6'); Mock.toast('The recovery key opens your vault.', { icon: 'paperkey' });
  });
  Mock.page('p02', {
    layout: 'public', states: states('p02', ['session-ended']),
    render: function (ctx) {
      var s = ctx.state, n = { ready: 1, step2: 2, step3: 3, step4: 4, step5: 5, step6: 6, 'no-prf': 2, cancelled: 3, 'test-failed': 3, 'continue': 4, 'session-ended': 4, loading: 1, error: 3 }[s];
      function pg(o) { return G.page(Object.assign({ ask: false, before: six(n), cls: 'ga-setup', proofLabel: 'Picture of this step' }, o)); }
      if (s === 'loading') return pg({ proof: G.poster('reading'), proofCls: 'g-proof-poster', cls: 'ga-setup g-low', title: 'The set-up opens', body: '<div class="g-body" aria-busy="true">' + Kit.skeleton([{ w: 100 }, { w: 82 }, { w: 60 }]) + '<p class="k-st" role="status">' + Kit.work() + 'Loading</p></div>', dock: '' });
      if (s === 'error') return pg({ proof: G.poster('empty'), proofCls: 'g-proof-poster', title: 'This step did not work', body: Kit.errorPanel('Something went wrong.', 'You stay at this step. No key was saved.', { actions: ' ' }) + quiet([stopLater()]), dock: b('Try again', { kind: 'primary', href: '#p02-step3' }) });
      if (s === 'ready') return pg({
        proof: '<div class="ga-see"><div><p><b>What you see</b></p>' + Kit.paper('d07', { marks: false }) + '</div><div><p><b>What a thief sees</b></p><div class="ga-black"><span>1 file</span><span>about 0.1 MB</span><span>01.01.1970</span></div></div></div>', proofCls: 'ga-see-w', proofLabel: 'The same paper, open and locked',
        title: 'Your papers are stored locked.', body: '<dl class="ga-know"><div><dt>What is stored</dt><dd>Your files, their text and the amounts in them. All of it is locked with your key.</dd></div><div><dt>In which country</dt><dd>TEST Country. The privacy page names each place.</dd></div><div><dt>What a thief could see</dt><dd>Technical data: how many files you have, about how large they are, and when you used the app.</dd></div><div><dt>What an AI provider gets</dt><dd>Nothing, until you agree. Then the text that you send, and you see the provider before.</dd></div></dl>' + p(Kit.link('Read the full privacy page', '#p31')),
        dock: b('Later', { href: '#p01-logged-out' }) + b('I have read this', { kind: 'primary', href: '#p02-step2' })
      });
      if (s === 'step2') return S.device === 'yes' ? pg({ proof: device('yes'), proofCls: 'g-proof-poster', cls: 'ga-setup g-low', title: 'This device can keep your key.', body: lead('Next, you make a passkey on it. With that, only you open your vault.') + quiet([stopLater()]), dock: b('Go on', { kind: 'primary', href: '#p02-step3' }) }) :
        pg({ proof: device('ask'), proofCls: 'g-proof-poster', cls: 'ga-setup g-low', title: 'Can this device keep your key?', body: lead('The app checks it now. Nothing is stored.') + '<p class="k-st" role="status">' + Kit.work() + 'Checking this device</p>', dock: b('Checking...', { kind: 'primary', busy: true }) });
      if (s === 'step3' || s === 'cancelled') {
        var stop = s === 'cancelled'; if (stop) S.key = 0;
        if (S.key === 4) return pg({ proof: three(), proofCls: 'ga-three-w', cls: 'ga-setup g-low', title: 'Your passkey works.', body: lead('“' + esc(S.name) + '” opens your vault from now on.') + Kit.notice('info', 'This passkey is stored in your cloud account.', 'Protect this account well.') + p('A second key comes next. It is on paper, for the day when this device is lost.'), dock: b('Go on', { kind: 'primary', href: '#p02-step4' }) });
        return pg({
          proof: three(), proofCls: 'ga-three-w', proofLabel: 'What your device asks', title: S.key ? 'Now look at your device.' : stop ? 'You stopped the passkey window.' : 'Make the key for this device.',
          body: S.key ? lead('Question ' + S.key + ' of 3. Your device asks, not this page.') : (stop ? Kit.notice('warning', 'Nothing was saved.', 'You can try again as often as you like.') : lead('Your device will ask you three times: once to make the passkey and twice to test it.')) + Kit.input('Name of this device', { name: 'device', value: S.name, hint: 'So you know later which key this is.', attrs: { maxlength: 200 } }) + p('This is another passkey than the one for your login. Your device shows it as “Vault key”.', 'k-sm k-muted') + quiet([stopLater()]),
          dock: S.key ? b('Cancel', { href: '#p02-cancelled' }) + b('Waiting for your device...', { kind: 'primary', busy: true }) : b(stop ? 'Try again' : 'Make passkey', { kind: 'primary', icon: 'passkey', act: 'ga-make-key' })
        });
      }
      if (s === 'no-prf') return pg({ proof: device('no'), proofCls: 'g-proof-poster', cls: 'ga-setup g-low', title: 'This device or browser cannot keep a vault key.', titleCls: 'ga-h-long', body: lead('No key is stored and no data is lost. One of these helps:') + '<ul class="ga-dots"><li>Open this page in another browser.</li><li>Use another device, for example your phone.</li><li>Use a password manager that supports it.</li></ul>' + Kit.disclosure('You use a hardware key in Safari', '<p>This browser has a known fault with hardware keys. Use another browser for this key.</p>') + quiet([stopLater()]), dock: b('Check again', { kind: 'primary', act: 'ga-check-device' }) });
      if (s === 'test-failed') return pg({ proof: device('no'), proofCls: 'g-proof-poster', cls: 'ga-setup g-low', title: 'The key did not open the vault.', body: lead('It is not used. Your vault is still empty, so nothing is lost.') + p('Make a new passkey. If it was the recovery key that failed, make a new one of these.') + quiet([stopLater()]), dock: b('New recovery key', { act: 'ga-new-key' }) + b('New passkey', { kind: 'primary', href: '#p02-step3' }) });
      if (s === 'continue') return pg({ proof: G.poster('locked', { html: '<p class="c-slab">Locked</p>' }), proofCls: 'g-proof-poster', cls: 'ga-setup g-low', title: 'Go on where you stopped.', body: lead('Your passkey “' + esc(S.name) + '” is tested and stays. Unlock with it. Then you get a new recovery key.') + quiet([q('I do not have this passkey any more', { act: 'ga-restart' })]), dock: b('Unlock with passkey', { kind: 'primary', icon: 'passkey', href: '#p02-step4' }) });
      if (s === 'session-ended') return pg({ proof: G.poster('locked', { html: '<p class="c-slab">Locked</p>' }), proofCls: 'g-proof-poster', cls: 'ga-setup g-low', title: 'Your session ended for safety.', body: lead('Unlock with your new passkey to continue. The steps that you finished stay.') + quiet([stopLater()]), dock: b('Unlock with passkey', { kind: 'primary', icon: 'passkey', href: '#p02-step4' }) });
      if (s === 'step4') return S.sheet ? pg({
        proof: '<div class="ga-desk">' + Kit.recoverySheet() + '<div class="ga-code">' + Kit.disclosure('Show code', Kit.qr()) + '</div></div>', proofCls: 'ga-desk-w', proofLabel: 'Recovery key', title: 'Put this key on paper.', body: lead('The app shows this key only now.') + '<ul class="ga-dots"><li>Do not take a photo and do not send it by email.</li><li>Save as PDF is possible in the print window. Then the file opens your vault. Paper is better.</li><li>No printer? Write the key by hand. It has 36 characters.</li></ul>' + quiet([stopLater()]),
        dock: b('Print', { icon: 'print', act: 'print' }) + b('I have it on paper', { kind: 'primary', href: '#p02-step5' })
      }) : pg({
        proof: '<div class="ga-desk"><div class="ga-sheet0"><p><b>Scrivener recovery key</b></p><ol class="ga-slots" aria-hidden="true">' + '<li><b></b></li>'.repeat(9) + '</ol><p class="k-sm">Your key comes here. Have a printer or a pen ready.</p></div></div>', proofCls: 'ga-desk-w', title: 'You need a second key, on paper.', body: lead('It opens your vault if this device is lost or broken. Your browser makes it now. We store no key that opens your vault.') + p('Do this when nobody looks at your screen.') + quiet([stopLater()]),
        dock: b('Show my recovery key', { kind: 'primary', icon: 'paperkey', act: 'ga-show-key' })
      });
      if (s === 'step5') return pg({
        proof: slots(), proofCls: 'ga-hidden-w', title: 'Type the key from the paper.', body: '<form id="ga-key" class="g-body" data-g-form="ga-key">' + lead('So you know that the paper is right.') + Kit.recoveryInput() + '<div data-er></div></form>' + quiet([q('Scan the code with the camera', { icon: 'photo', toast: 'The camera would open here.' }), stopLater()]),
        dock: b('Make a new key', { act: 'ga-new-key' }) + b('Check the key', { kind: 'primary', submit: true, attrs: { form: 'ga-key' } })
      });
      if (s === 'step6') return pg({
        kind: 'wide', proof: G.poster('locked'), proofCls: 'g-proof-poster', title: D.promises.lost, titleCls: 'ga-law',
        body: p('<b>Where do you keep the paper?</b> A good place is where you keep your passport. The app does not ask and does not store it.') + '<div class="c-pick ga-sure">' + Kit.checkbox('I understand this', { checked: S.sure, act: 'ga-sure', cls: 'c-bigck' }) + '</div>',
        dock: S.sure ? b('Open my vault', { kind: 'primary', icon: 'open', act: 'ga-open-vault' }) : b('Open my vault', { kind: 'primary', off: 'First set the tick above.' })
      });
      return null;
    },
    mount: function (el, ctx) {
      var t; if (ctx.state === 'ready') fresh();
      if (ctx.state === 'step2' && !S.device) t = setTimeout(function () { S.device = 'yes'; Mock.refresh(); Mock.announce('This device can keep your key'); $('.g-q h1').focus({ preventScroll: true }); }, 1500);
      function fill() { $$('[data-rk]', el).forEach(function (i) { var x = $('[data-slot-n="' + i.getAttribute('data-rk') + '"]', el); if (x) x.toggleAttribute('data-on', i.value.trim().length === 4); }); }
      if (ctx.state === 'step5') { el.addEventListener('input', fill); el.addEventListener('paste', function () { setTimeout(fill, 0); }); }
      return function () { clearTimeout(t); el.removeEventListener('input', fill); if (Mock.ctx.id !== 'p02' || Mock.ctx.state !== 'step3') { clearTimeout(setupTimer); if (S.key < 4) S.key = 0; } };
    }
  });

  /* ================================================================ Filters, shared by P05 and P08 */
  var READ = { READ: 'Read', READING: 'Is read now', STORED: 'Waits', FAILED: 'Failed', SPLIT_REVIEW: 'Needs a decision' };
  var CHECKS = { TO_CHECK: 'To check', CHECKED: 'Checked', NO_VALUES: 'No values', DUPLICATE: 'Possible duplicate' };
  function none() { return { year: [], type: [], person: [], state: [], read: [], issuer: '', min: '', max: '', sort: 'uploaded' }; }
  var F = { docs: none(), search: none() };
  function uploads() { return D.uploads.filter(function (u) { return u.id !== 'u1' || !G.splitDone; }); }
  function match(d, f, skip) {
    var has = function (k, v) { return k === skip || !f[k].length || f[k].indexOf(String(v)) >= 0; }, lo = Mock.parseMoney(f.min || ''), hi = Mock.parseMoney(f.max || '');
    return has('year', d.year || 'none') && has('type', d.type) && has('person', d.person || 'none') && has('state', D.docState(d)) && has('read', 'READ') && (!f.issuer || D.fold(d.issuer).indexOf(D.fold(f.issuer)) >= 0) &&
      ((lo === null && hi === null) || d.values.some(function (v) { return v.kind === 'money' && v.amount !== null && (lo === null || v.amount >= lo) && (hi === null || v.amount <= hi); }));
  }
  function active(f) { return f.year.length + f.type.length + f.person.length + f.state.length + f.read.length + (f.issuer ? 1 : 0) + (f.min || f.max ? 1 : 0); }
  function options(k, f) {
    var c = {}, names = { year: function (v) { return v === 'none' ? 'Not known' : v; }, type: function (v) { return D.types[v].en; }, person: function (v) { return v === 'none' ? 'Not known' : D.persons[v].name; }, state: function (v) { return CHECKS[v]; }, read: function (v) { return READ[v]; } };
    if (k === 'read') { c.READ = D.docs.length; uploads().forEach(function (u) { c[u.state] = (c[u.state] || 0) + 1; }); }
    else D.docs.forEach(function (d) { var v = k === 'state' ? D.docState(d) : d[k] || 'none'; c[v] = c[v] || 0; if (match(d, f, k)) c[v]++; });
    var l = Object.keys(c); if (k === 'year') l.sort().reverse(); if (k === 'year') l = l.filter(function (x) { return x !== 'none'; }).concat(c.none !== undefined ? ['none'] : []);
    return l.map(function (v) { return { value: v, label: names[k](v), count: c[v], checked: f[k].indexOf(v) >= 0 }; });
  }
  var MENUS = [['year', 'Year'], ['type', 'Type'], ['person', 'Person'], ['issuer', 'Issuer'], ['amount', 'Amount'], ['state', 'Values'], ['read', 'Reading']];
  function part(k, name) { // the content of one filter
    var f = F[name];
    if (k === 'issuer') return '<div class="ga-fbox">' + Kit.combo('Name of the issuer', D.docs.map(function (d) { return d.issuer; }).filter(function (x, i, a) { return a.indexOf(x) === i; }), { value: f.issuer, data: { 'ga-in': name + ' issuer' } }) + '</div>';
    if (k === 'amount') return '<div class="ga-fbox">' + Kit.moneyInput('From', { value: f.min, hint: '', data: { 'ga-in': name + ' min' } }) + Kit.moneyInput('To', { value: f.max, data: { 'ga-in': name + ' max' } }) + '</div>';
    return options(k, f).map(function (x) { return Kit.checkbox(x.label, { pick: true, checked: x.checked, act: 'ga-f', arg: name + ' ' + k + ' ' + x.value, html: '<span class="ga-opt"><span>' + esc(x.label) + '</span><span class="k-muted">' + x.count + '</span></span>' }); }).join('');
  }
  function onOf(k, f) { return k === 'issuer' ? +!!f.issuer : k === 'amount' ? +!!(f.min || f.max) : f[k].length; }
  function filterBar(name) {
    var f = F[name], n = active(f);
    return '<div class="ga-filters"><div class="ga-fwide">' + MENUS.map(function (m) { return Kit.filterMenu(m[1], [], { html: '<div data-ga-part="' + m[0] + '">' + part(m[0], name) + '</div>', data: { 'ga-menu': m[0] } }); }).join('') + '</div><div class="ga-fphone">' + b('Filters', { icon: 'filter', size: 's', panel: 'ga-filters', arg: name, data: { 'ga-fcount': '' } }) + '</div>' + '<span data-ga-clear' + (n ? '' : ' hidden') + '>' + q('Clear all', { act: 'ga-clear', arg: name }) + '</span></div>';
  }
  function redraw(name) { // only the list, so that an open menu stays open
    var f = F[name], n = active(f), l = $('[data-ga-list="' + name + '"]'); if (l) l.innerHTML = name === 'docs' ? docList() : hitList();
    $$('[data-ga-menu]').forEach(function (m) { var k = m.getAttribute('data-ga-menu'), on = onOf(k, f), s = $('summary', m); m.toggleAttribute('data-on', on > 0); s.firstChild.nodeValue = MENUS.filter(function (x) { return x[0] === k; })[0][1] + (on ? ' (' + on + ')' : ''); });
    $$('[data-ga-clear]').forEach(function (c) { c.hidden = !n; });
    $$('[data-ga-fcount]').forEach(function (c) { c.lastChild.nodeValue = 'Filters' + (n ? ' (' + n + ')' : ''); });
    $$('[data-ga-show]').forEach(function (c) { c.textContent = showText(name); });
    if (name === 'docs') selection([]);
  }
  function showText(name) { return name === 'docs' ? 'Show ' + plural(found().length, 'document') : 'Show ' + plural(hits().length, 'document'); }
  Mock.action('ga-f', function (el, a) { var x = a.split(' '), l = F[x[0]][x[1]], i = l.indexOf(x[2]); if (el.checked && i < 0) l.push(x[2]); if (!el.checked && i >= 0) l.splice(i, 1); redraw(x[0]); });
  Mock.action('ga-clear', function (el, name) { var s = F[name].sort, inPanel = el.closest('.k-panel'); F[name] = none(); F[name].sort = s; Mock.go('#' + Mock.ctx.id); if (inPanel) Mock.closePanel(); Mock.announce('All filters are cleared'); });
  Mock.panelDef('ga-filters', function (name) { return { title: 'Filters', body: '<div>' + MENUS.map(function (m) { var n = onOf(m[0], F[name]); return Kit.disclosure(m[1], part(m[0], name), { open: n > 0 || m[0] === 'year', side: n ? n + ' chosen' : '' }); }).join('') + '</div>', foot: '<button type="button" class="k-btn k-btn-primary" data-act="close-panel" data-ga-show>' + showText(name) + '</button>' + q('Clear all', { act: 'ga-clear', arg: name }) }; });
  document.addEventListener('input', function (ev) { var a = ev.target.getAttribute && ev.target.getAttribute('data-ga-in'); if (!a) return; a = a.split(' '); F[a[0]][a[1]] = ev.target.value.trim(); redraw(a[0]); });

  /* ================================================================ P05 Documents */
  var SORT = { uploaded: 'Newest first', name: 'Name', year: 'Year', type: 'Type', issuer: 'Issuer', state: 'What needs you first' };
  var iso = function (t) { return t.split('.').reverse().join(''); };
  function found() {
    var f = F.docs, rank = { DUPLICATE: 0, TO_CHECK: 1, NO_VALUES: 2, CHECKED: 3 };
    var key = { uploaded: function (d) { return iso(d.uploaded); }, name: function (d) { return d.name; }, year: function (d) { return String(d.year || 0); }, type: function (d) { return D.types[d.type].en; }, issuer: function (d) { return d.issuer; }, state: function (d) { return String(rank[D.docState(d)]); } }[f.sort], down = f.sort === 'uploaded' || f.sort === 'year';
    return D.docs.filter(function (d) { return match(d, f); }).sort(function (x, y) { return key(x).localeCompare(key(y)) * (down ? -1 : 1) || x.name.localeCompare(y.name); });
  }
  function docMenu(d) { return Kit.menu('Actions for ' + d.name, [{ label: 'Open', icon: 'document', href: '#p06/' + d.id }, { label: 'Change details', icon: 'edit', panel: 'details', arg: d.id }, { label: 'Download original', icon: 'download', act: 'download', arg: d.name }, { label: 'Read again', icon: 'reload', toast: 'The app reads the paper again. Checked values stay.' }, { label: 'Delete', icon: 'delete', dialog: D.frozen.fields.some(function (x) { return x.doc === d.id; }) ? 'delete-frozen-used' : 'delete-document', arg: d.id, danger: true, line: true }]); }
  function docList(sel) {
    var f = F.docs, l = found(), up = f.read.length ? uploads().filter(function (u) { return f.read.indexOf(u.state) >= 0; }) : []; sel = sel || [];
    if (!l.length && !up.length) return Kit.emptyState('No document matches these filters.', 'Take away one filter, or start again with all papers.', b('Clear all', { act: 'ga-clear', arg: 'docs' }));
    return '<div class="ga-count"><p role="status"><b>' + plural(l.length, 'document') + '</b></p>' + Kit.select('Sort', Object.keys(SORT).map(function (k) { return { value: k, label: SORT[k] }; }), { value: f.sort, act: 'ga-sort' }) + '</div>' +
      (up.length ? '<div class="k-card ga-work-l">' + Kit.uploadRows(up) + '</div>' : '') + (l.length ? '<div class="ga-docs">' + Kit.table({
        caption: 'Documents', cols: [{ label: 'Name and type' }, { label: 'Year', hide: true }, { label: 'Person and issuer', hide: true }, { label: 'Values' }, { label: 'Actions', end: true }],
        rows: l.map(function (d) {
          return { key: d.id, name: d.name, select: true, selected: sel.indexOf(d.id) >= 0, cells: ['<a href="#p06/' + d.id + '">' + esc(d.name) + '</a><small>' + esc(D.types[d.type].en) + '<span class="ga-ph">, ' + (d.year || 'year not known') + '</span></small>' + (d.scan ? '<small>Part of a scan, page ' + d.scan.from + (d.scan.to > d.scan.from ? ' to ' + d.scan.to : '') + '</small>' : ''), d.year ? '<span>' + d.year + '</span>' : '<span class="k-muted">Not known</span>', '<span>' + (d.person ? esc(D.persons[d.person].name) : 'Household') + '<small>' + esc(d.issuer) + '</small></span>', Kit.docState(d), docMenu(d)] };
        })
      }) + '</div>' + Kit.pager(1, 1, l.length) : '');
  }
  Mock.action('ga-sort', function (el) { F.docs.sort = el.value; redraw('docs'); var s = $('[data-act="ga-sort"]'); if (s) s.focus(); });
  // the dock follows the selection: papers chosen, so the next action is about them
  var dock0 = '';
  function selection(ids) {
    var dock = $('.g-dock'), ask = $('.g-ask'), n = ids.length; if (!dock || !Mock.ctx || Mock.ctx.id !== 'p05') return;
    if (n) { if (!dock0) dock0 = dock.innerHTML; dock.innerHTML = '<p class="ga-sel" role="status"><b>' + n + ' selected</b></p>' + b('Delete ' + n, { icon: 'delete', act: 'ga-delete', arg: ids.join(' ') }) + b('Ask about ' + plural(n, 'paper'), { kind: 'primary', icon: 'analyst', act: 'ga-ask', arg: ids.join(' ') }); }
    else if (dock0) { dock.innerHTML = dock0; dock0 = ''; }
    if (ask) { ask.setAttribute('data-docs', ids.join(' ')); var i = $('input', ask); if (i) i.placeholder = n ? 'Ask about ' + plural(n, 'paper') : 'Ask about your papers'; }
  }
  Mock.action('ga-ask', function (el, a) { G.askDocs = a.split(' '); Mock.go('#p16'); });
  Mock.action('ga-delete', function (el, a) { var l = a.split(' '); if (l.length === 1) Mock.dialog('delete-document', l[0]); else Mock.dialog('delete-documents', l.length); });
  document.addEventListener('mock:select', function (ev) { if (Mock.ctx.id === 'p05') selection(ev.detail.filter(Boolean)); });
  function inWork(open) {
    var u = uploads(), n = function (s) { return u.filter(function (x) { return x.state === s; }).length; };
    if (!u.length) return '';
    return Kit.disclosure('In work (' + u.length + ')', Kit.uploadRows(u), { cls: 'ga-work', open: open, side: [n('READING') + ' reading', n('STORED') + ' waits', n('FAILED') + ' failed', n('SPLIT_REVIEW') + ' needs a decision'].filter(function (t) { return t.charAt(0) !== '0'; }).join(', ') });
  }
  Mock.page('p05', {
    render: function (ctx) {
      var s = ctx.state, n = D.docsToCheck().length; dock0 = '';
      if (s === 'loading') return G.page({ kind: 'room', title: 'Documents', titleCls: 'g-h-l ga-h-room', head: lead('Your papers are loaded.'), body: '<div aria-busy="true">' + Kit.skeleton('0'.repeat(10).split('').map(function () { return { w: 100, h: 3.75 }; })) + '</div><p class="k-st" role="status">' + Kit.work() + 'Loading</p>', dock: '' });
      if (s === 'empty') return G.note('empty', 'No documents yet', lead('Start with any paper: salary, bank, insurance.') + p('Papers of earlier years help too. The app then knows which ones to expect this year.'), b('Upload documents', { kind: 'primary', icon: 'add', href: '#p05-upload' }), { kind: 'wide', titleCls: 'g-h-l', ask: 'Ask when you have papers' });
      if (s === 'upload' || s === 'vault-full') {
        var full = s === 'vault-full', L = D.uploadList, no = L.filter(function (u) { return u.state === 'REFUSED'; }).length, pr = D.providers[0];
        return G.page({
          cls: 'ga-upload', proofCls: 'ga-drop', proofLabel: 'Put files here', proof: Kit.fileDrop(full ? { state: 'off', title: 'No space left', off: 'New files are possible after you delete documents.' } : { title: 'Put your papers here' }).replace('k-btn-primary', 'k-btn-secondary'),
          title: full ? 'Your vault is full.' : 'Your files are being sent.', body: full ? lead('Delete documents, or export and delete old years. The papers that you have are safe.') + quiet([q('Show the oldest papers', { href: '#p05' }), q('Compare the years', { href: '#p15' })]) :
            '<div><p class="ga-upsum" data-upload-sum role="status"><b>1 of ' + (L.length - no) + ' sent. ' + no + ' refused.</b> ' + esc(D.uploadEstimate) + '.</p>' + Kit.uploadRows(L) + '</div>' + p('Values are read by ' + esc(pr.name) + ' in ' + esc(pr.country) + '. ' + Kit.link('AI settings', '#p25'), 'k-sm') + p('You do not have to wait here. The app brings each paper to you when it is read.', 'k-sm k-muted'),
          dock: full ? b('Back to the documents', { href: '#p05' }) + b('Open the export', { kind: 'primary', href: '#p26' }) : b('Documents', { href: '#p05' }) + b('Go to the next step', { kind: 'primary', href: '#p04' }), ask: 'Ask about your papers'
        });
      }
      if (s === 'error') return G.page({ kind: 'room', title: 'Documents', titleCls: 'g-h-l ga-h-room', body: Kit.errorPanel('The list cannot be shown.', 'Your papers are not affected. Try again.', { actions: ' ' }), dock: b('Try again', { kind: 'primary', act: 'reload' }) });
      if (['ready', 'no-match', 'selected', 'waiting', 'failed'].indexOf(s) < 0) return null;
      if (s === 'no-match') { F.docs = none(); F.docs.year = ['1968']; F.docs.type = ['salary']; }
      var bad = D.uploads.filter(function (u) { return u.state === 'FAILED'; });
      return G.page({
        kind: 'room', title: 'Documents', titleCls: 'g-h-l ga-h-room', cls: 'ga-p05',
        head: lead(plural(D.docs.length, 'paper') + ' in your vault. ' + (n ? n + ' of them have values to check.' : 'All values are checked.')) + quiet([n && q('Check the next one', { href: '#p06/' + D.docsToCheck()[0].id }), q('Search in the papers', { href: '#p08', icon: 'search' })]),
        body: (s === 'waiting' ? Kit.notice('info', '2 files wait.', 'They continue while your vault is open (until ' + D.vault.totalEnd + ').', { icon: 'clock' }) : '') + (s === 'failed' ? '<section class="k-card">' + Kit.notice('danger', plural(bad.length, 'file') + ' could not be read.', 'The reason stands beside each file.') + Kit.uploadRows(bad.concat([D.uploadBlocked])) + '</section>' : '') +
          (s === 'failed' ? '' : inWork(s === 'waiting')) + filterBar('docs') + '<div data-ga-list="docs">' + docList(s === 'selected' ? ['d07', 'd20'] : []) + '</div>',
        dock: b('Upload documents', { kind: 'primary', icon: 'add', href: '#p05-upload' }) + G.goOn(), ask: 'Ask about your papers'
      });
    },
    mount: function (el, ctx) {
      if (ctx.state === 'selected') selection(['d07', 'd20']);
      if (ctx.state === 'no-match') { var h = location.hash; return function () { if (location.hash !== h) F.docs = none(); }; }
      return null;
    }
  });

  /* ================================================================ P07 Split */
  var cut = { of: '', cuts: [], touched: {}, made: 0 };
  function scanOf(id) {
    if (!id || id === 'u1') return { id: 'u1', name: D.uploads[0].name, pages: D.split.pages, ai: true, cuts: D.split.cuts };
    var d = D.doc[id]; if (!d) return null; var l = [];
    for (var i = 1; i <= d.pages; i++) l.push({ n: i, type: d.type, issuer: d.issuer });
    return { id: id, name: d.name, pages: l, ai: false, cuts: [], doc: d };
  }
  function groups(sc) { var out = [], from = 1; cut.cuts.slice().sort(function (x, y) { return x - y; }).concat([sc.pages.length]).forEach(function (c) { out.push({ from: from, to: c, type: sc.pages[from - 1].type, pages: sc.pages.slice(from - 1, c), key: from + '-' + c }); from = c + 1; }); return out; }
  var span = function (g) { return g.from === g.to ? 'page ' + g.from : 'pages ' + g.from + ' to ' + g.to; };
  var mine = function (g) { return cut.touched[g.key]; };
  Mock.panelDef('ga-page', function (a) { var x = a.split(' '), sc = scanOf(x[0]), g = sc.pages[x[1] - 1]; return { title: 'Page ' + g.n + ' of ' + sc.pages.length, body: Kit.thumb({ title: g.type ? D.types[g.type].de : '', issuer: g.issuer, n: g.n, empty: g.empty }) + (g.empty ? '<p>This page is empty. It stays with the paper before it.</p>' : ''), foot: b('Back to the cuts', { kind: 'primary', act: 'close-panel' }) }; });
  function pileHtml(sc, ai) {
    var gs = groups(sc);
    return '<ol class="ga-pile">' + gs.map(function (g, i) {
      var t = D.types[g.type];
      return '<li class="ga-group" aria-label="Paper ' + (i + 1) + ', ' + span(g) + '"><header><b>Paper ' + (i + 1) + '</b><span>' + (ai || !cut.none ? esc(t.en) : 'Type not known') + '</span></header><div class="ga-pages">' + g.pages.map(function (y, k) {
        return '<button type="button" class="ga-page" data-panel="ga-page" data-arg="' + sc.id + ' ' + y.n + '" data-ga-k aria-label="Page ' + y.n + (y.empty ? ', empty' : '') + '. Show it large">' + Kit.thumb({ title: D.types[y.type].de, issuer: y.issuer, n: y.n, empty: y.empty }) + '<span>Page ' + y.n + (y.empty ? ', empty' : '') + '</span></button>' + (k < g.pages.length - 1 ? '<button type="button" class="ga-cut" data-act="ga-cut" data-arg="' + y.n + '" data-key="cut-' + y.n + '" data-ga-k aria-label="Cut here, between page ' + y.n + ' and ' + (y.n + 1) + '"><i></i><span>Cut here</span></button>' : '');
      }).join('') + '</div></li>' + (i < gs.length - 1 ? '<li class="ga-line"><button type="button" data-act="ga-cut" data-arg="' + g.to + '" data-key="cut-' + g.to + '" data-ga-k aria-label="Remove the cut between page ' + g.to + ' and ' + (g.to + 1) + '">Remove the cut</button></li>' : '');
    }).join('') + '</ol>';
  }
  Mock.action('ga-cut', function (el, n) {
    var sc = scanOf(cut.of), was = groups(sc).map(function (g) { return g.key; }), i = cut.cuts.indexOf(+n); if (i < 0) cut.cuts.push(+n); else cut.cuts.splice(i, 1);
    groups(sc).forEach(function (g) { if (was.indexOf(g.key) < 0) cut.touched[g.key] = true; }); Mock.refresh();
    var k = groups(sc).length; Mock.announce((i < 0 ? 'Cut set. ' : 'Cut removed. ') + plural(k, 'paper') + ' now.');
  });
  Mock.action('ga-split-yes', function (el, a) {
    if (a === 'one') cut.cuts = []; var sc = scanOf(cut.of); cut.made = groups(sc).length; cut.name = sc.name;
    if (sc.id === 'u1') { D.split.cuts = cut.cuts.slice(); G.splitDone = true; } Mock.go('#p07-sent');
  });
  Mock.page('p07', {
    states: states('p07', ['sent', 'conflict', 'other-window']),
    thread: function () { return G.yearThread(null, 'split'); },
    render: function (ctx) {
      var s = ctx.state, sc = scanOf(ctx.arg), next = b('Go to the next step', { kind: 'primary', href: '#p04' });
      if (!sc) return G.common({ state: 'not-found', page: ctx.page });
      if (s === 'ready' && sc.doc) s = sc.doc.pages < 2 ? 'one-page' : D.live(sc.doc.id).some(function (v) { return v.state === 'checked'; }) ? 'conflict' : 'no-proposal';
      if (s === 'loading') return G.page({ proof: '<div class="ga-pages ga-ghosts">' + [1, 2, 3, 4, 5, 6].map(function (n) { return '<span class="ga-page"><i></i><span>Page ' + n + '</span></span>'; }).join('') + '</div>', title: 'The pages open', body: '<div aria-busy="true">' + Kit.skeleton(3) + '</div><p class="k-st" role="status">' + Kit.work() + 'Loading the page images</p>', dock: '' });
      if (s === 'one-page') return G.note('empty', 'A file with one page cannot be split.', lead(esc(sc.doc ? sc.name : 'TEST-Abonnement.pdf') + ' has only one page.'), b('Open the document', { kind: 'primary', href: '#p06/' + (sc.doc ? sc.id : 'd12') }));
      if (s === 'waiting') return G.note('reading', 'The proposal is not ready.', lead(esc(sc.name) + ' is still read. The app then shows where one paper ends and the next one starts.') + p(Kit.jobState('READING', { step: 'Page 2 of ' + sc.pages.length })) + p('You do not have to wait here.'), next);
      if (s === 'conflict') return G.note('empty', 'This cannot change any more.', lead('A value of ' + esc(sc.doc ? sc.name : 'TEST-Steuerauszug.pdf') + ' is checked or used in a frozen return.') + p('The paper stays as it is. If the cut is wrong, delete the paper and upload it again.'), b('Open the document', { kind: 'primary', href: '#p06/' + (sc.doc ? sc.id : 'd03') }));
      if (s === 'other-window') return G.note('empty', 'The split was decided in another window.', lead('Load the page again to see what was decided there.'), b('Load again', { kind: 'primary', href: '#p07-decided' }));
      if (s === 'sent') return G.note('proven', (cut.made || 3) + (cut.made === 1 ? ' document was made.' : ' documents were made.'), lead('The values are read now. The app brings each paper to you when it is ready.') + p('The original ' + esc(cut.name || sc.name) + ' stays as it is.'), b('Documents', { href: '#p05' }) + next);
      if (['ready', 'no-proposal', 'decided'].indexOf(s) < 0) return G.common(ctx, 'Loading');
      if (s === 'ready' && G.splitDone && sc.id === 'u1') s = 'decided';
      var key = sc.id + s; if (cut.id !== key) cut = { id: key, of: sc.id, cuts: s === 'no-proposal' ? [] : sc.cuts.slice(), touched: {}, none: s === 'no-proposal' };
      cut.of = sc.id; var ai = sc.ai && s === 'ready', g = groups(sc), one = g.length === 1, done = s === 'decided';
      return G.page({
        proofLast: true, cls: 'ga-split', proof: pileHtml(sc, ai), proofLabel: 'Pages of the scan', where: '<b>' + esc(sc.name) + '</b>, ' + plural(sc.pages.length, 'page'), step: 'All steps',
        title: s === 'no-proposal' && one ? 'Where does a new paper start?' : one ? 'Is this one paper?' : 'Are these ' + g.length + ' papers?',
        body: (done ? Kit.notice('info', 'You decided this on ' + D.now.date + '.', 'You can change it as long as no value of these documents is checked.') : '') + lead(s === 'no-proposal' && one ? 'There is no proposal for this scan. Set a cut where one paper ends and the next one starts.' : 'Each paper gets its own place in your vault. If a cut is wrong, set it at the right place.') +
          '<ol class="ga-glist">' + g.map(function (x, i) { return '<li><b>' + (i + 1) + '</b><span><b>' + (cut.none ? 'Type not known' : esc(D.types[x.type].en)) + '</b><small>' + span(x).replace('p', 'P') + (x.pages.some(function (y) { return y.empty; }) ? ', one of them is empty' : '') + '</small></span>' + (mine(x) ? Kit.tag('Changed by you') : ai ? Kit.machineMark('proposed') : '') + '</li>'; }).join('') + '</ol>' +
          p('The original stays as it is. You can change the type later, beside the paper.', 'k-sm k-muted') + Kit.disclosure('The pages are mixed, for example 1, 3 and 2, 4', '<p>Cuts cannot put them in order. Scan these papers again, one after the other.</p>') + p('Keys: arrows go from page to cut, Enter sets or removes a cut.', 'k-sm k-muted g-only-wide'),
        dock: one ? b('Not now', { act: 'g-later', arg: 'split' }) + b('Yes, one paper', { kind: 'primary', act: 'ga-split-yes' }) : b('Do not split', { act: 'ga-split-yes', arg: 'one' }) + b(done ? 'Save the new cuts' : 'Yes, make ' + g.length + ' papers', { kind: 'primary', act: 'ga-split-yes' }), ask: 'Ask about your papers'
      });
    },
    mount: function (el) {
      function key(ev) { if (!/^Arrow/.test(ev.key) || !ev.target.hasAttribute('data-ga-k')) return; var l = $$('[data-ga-k]', el), x = l[l.indexOf(ev.target) + (/Right|Down/.test(ev.key) ? 1 : -1)]; ev.preventDefault(); if (x) { x.focus(); x.scrollIntoView({ block: 'nearest' }); } }
      el.addEventListener('keydown', key); return function () { el.removeEventListener('keydown', key); };
    }
  });

  /* ================================================================ P08 Search: the words, beside the page they are on */
  var find = { q: 'betreuung', at: 0, busy: false }, findTimer;
  function hits() { return find.q.trim().length < 2 ? [] : D.search(find.q).filter(function (h) { return match(h.doc, F.search); }); }
  function flat() { var l = []; hits().forEach(function (h) { h.hits.slice(0, 3).forEach(function (x) { l.push({ doc: h.doc, page: x.page, text: x.text, value: x.value }); }); }); return l; }
  function tooLong() { return find.q.length > 200 || find.q.trim().split(/\s+/).length > 10; }
  function hitList() {
    var h = hits(), f = flat(), n = -1, unread = uploads().filter(function (u) { return u.state === 'STORED' || u.state === 'READING'; }).length;
    if (tooLong()) return err('Use fewer words.');
    if (find.q.trim().length < 2) return '<div class="ga-tips">' + lead('The app looks on each page of each paper. The search starts when you type two letters.') + '<p>Try a word that you remember from the letter, for example the name of the sender.</p></div>';
    if (!h.length) return '<div class="ga-tips"><h2>Nothing found for this text.</h2><ul class="ga-dots"><li>Use fewer words. All words must be on the same page.</li>' + (active(F.search) ? '<li>' + q('Clear the filters', { act: 'ga-clear', arg: 'search' }) + '</li>' : '') + (unread ? '<li>' + plural(unread, 'file') + (unread === 1 ? ' is' : ' are') + ' not read yet. ' + Kit.link('Show', '#p05-waiting') + '</li>' : '') + '</ul></div>';
    return '<p role="status" class="ga-found"><b>' + plural(f.length, 'place') + ' in ' + plural(h.length, 'document') + '</b></p><ol class="ga-hits">' + h.map(function (x) {
      return '<li><h2>' + esc(x.doc.name) + '</h2><p class="k-sm k-muted">' + esc(D.types[x.doc.type].en) + ', ' + (x.doc.year || 'year not known') + '</p>' + x.hits.slice(0, 3).map(function (y) { n++; return '<a href="#p06/' + (y.value || x.doc.id) + '" data-ga-hit="' + n + '"' + (n === find.at ? ' aria-current="true"' : '') + '><span>Page ' + y.page + '</span><span lang="de">' + Kit.mark(y.text, find.q) + '</span></a>'; }).join('') + (x.hits.length > 3 ? '<p class="k-sm">' + (x.hits.length - 3) + ' more pages</p>' : '') + '</li>';
    }).join('') + '</ol>';
  }
  function hitView() {
    var l = flat(), x = l[find.at]; if (!x) return G.poster('empty');
    return '<div class="ga-look"><div class="ga-look-b"><p><b>' + esc(x.doc.name) + '</b><br>Page ' + x.page + ' of ' + x.doc.pages + '</p><span>Hit ' + (find.at + 1) + ' of ' + l.length + '</span>' + Kit.iconButton('left', 'Previous hit', { act: 'ga-hit', arg: -1 }) + Kit.iconButton('right', 'Next hit', { act: 'ga-hit', arg: 1 }) + '</div><div class="ga-look-p" tabindex="0" role="region" aria-label="Page with the hit">' + Kit.paper(x.doc.id, { page: x.page, marks: false, hit: x.value }) + '</div></div>';
  }
  function findDock() { var x = flat()[find.at]; return x ? b('Open this paper', { kind: 'primary', href: '#p06/' + (x.value || x.doc.id) }) : b('Go to the next step', { href: '#p04' }); }
  function drawFind(all) {
    var pr = $('.g-proof'), l = $('[data-ga-list="search"]'); if (!pr || !l) return; if (all) l.innerHTML = hitList();
    pr.innerHTML = hitView(); pr.classList.toggle('g-proof-poster', !flat().length); $('.g-dock').innerHTML = findDock();
    $$('[data-ga-hit]').forEach(function (a) { if (+a.getAttribute('data-ga-hit') === find.at) a.setAttribute('aria-current', 'true'); else a.removeAttribute('aria-current'); });
  }
  Mock.action('ga-hit', function (el, d) { var n = flat().length; find.at = (find.at + +d + n) % n; drawFind(); var c = $('.ga-look [data-arg="' + d + '"]'), a = $('[data-ga-hit][aria-current]'); if (c) c.focus(); if (a) a.scrollIntoView({ block: 'nearest' }); Mock.announce('Hit ' + (find.at + 1) + ' of ' + n); });
  function runFind() { clearTimeout(findTimer); find.at = 0; drawFind(true); var n = flat().length, w = $('.ga-q .k-work'); if (w) w.hidden = true; Mock.announce(plural(n, 'result')); }
  G.form('ga-search', function () { runFind(); });
  Mock.page('p08', {
    render: function (ctx) {
      var s = ctx.state; if (s === 'error') return G.common(ctx);
      if (['ready', 'empty', 'no-match', 'partial', 'loading'].indexOf(s) < 0) return null;
      if (find.state !== s) { find = { q: { empty: '', 'no-match': 'zzz' }[s] !== undefined ? { empty: '', 'no-match': 'zzz' }[s] : 'betreuung', at: 0, state: s }; F.search = none(); }
      var any = flat().length;
      return G.page({
        cls: 'ga-search', proof: hitView(), proofCls: any ? '' : 'g-proof-poster', proofLabel: 'The page with the hit', title: 'What do you look for?',
        body: '<form class="ga-q" data-g-form="ga-search" role="search"><label class="k-sr" for="ga-q">Words on the paper</label>' + ic('search') + '<input id="ga-q" type="search" autocomplete="off" maxlength="220" value="' + esc(find.q) + '" aria-describedby="ga-q-h"><span class="k-work" aria-hidden="true"' + (s === 'loading' ? '' : ' hidden') + '><i></i><i></i><i></i></span></form>' + p('Parts of words and ae for ä work. All words must be on the same page. Use quotes for an exact phrase.', 'k-sm k-muted').replace('<p', '<p id="ga-q-h"') +
          (s === 'partial' ? Kit.notice('info', 'The index is built again: 12 of 32 pages.', 'Some hits can be missing.', { icon: 'machine' }) : '') + filterBar('search') + '<div data-ga-list="search"' + (s === 'loading' ? ' aria-busy="true"' : '') + '>' + hitList() + '</div>',
        dock: findDock(), ask: 'Ask instead of search'
      });
    },
    mount: function (el) {
      var i = $('#ga-q', el), t = setTimeout(function () { if (i && wideScreen()) { i.focus({ preventScroll: true }); i.setSelectionRange(i.value.length, i.value.length); } }, 0);
      function type(ev) { if (ev.target !== i) return; find.q = i.value; clearTimeout(findTimer); $('.ga-q .k-work', el).hidden = false; findTimer = setTimeout(runFind, 300); }
      function key(ev) {
        var l = $$('[data-ga-hit]', el), n = l.indexOf(ev.target);
        if (ev.key === 'ArrowDown' && (ev.target === i || n >= 0)) { ev.preventDefault(); if (l[n + 1]) l[n + 1].focus(); } else if (ev.key === 'ArrowUp' && n >= 0) { ev.preventDefault(); (l[n - 1] || i).focus(); }
      }
      function focus(ev) { var h = ev.target.getAttribute && ev.target.getAttribute('data-ga-hit'); if (h !== null && h !== undefined && +h !== find.at) { find.at = +h; drawFind(); } } // the page follows the focus and the pointer
      el.addEventListener('input', type); el.addEventListener('keydown', key); el.addEventListener('focusin', focus);
      function over(ev) { var a = ev.target.closest && ev.target.closest('[data-ga-hit]'); if (a && wideScreen()) focus({ target: a }); } el.addEventListener('pointerover', over);
      return function () { clearTimeout(t); clearTimeout(findTimer); el.removeEventListener('input', type); el.removeEventListener('keydown', key); el.removeEventListener('focusin', focus); el.removeEventListener('pointerover', over); };
    }
  });

  /* ================================================================ P09 Years */
  var typed = '1967';
  G.form('ga-year', function (f) {
    var t = f.elements.v.value.trim(), y = +t, h = $('#g-in-h'); typed = t;
    if (!/^19[0-7]\d$/.test(t) || y > 1970) { h.innerHTML = err('Write a year with four digits that is over, for example 1967.'); f.elements.v.focus(); return; }
    if (D.years.some(function (x) { return x.year === y; })) { h.innerHTML = err('The year ' + y + ' is in your list already.'); f.elements.v.focus(); return; }
    Mock.go('#p09-not-supported');
  });
  Mock.action('ga-archive', function (el, y) { D.years.push({ year: +y, support: 'Archive only', filing: null, filedOn: null }); D.years.sort(function (x, z) { return z.year - x.year; }); D.checklistItems[y] = []; Mock.go('#p09'); Mock.toast('The year ' + y + ' is added.', { icon: 'year' }); });
  Mock.action('ga-year-docs', function (el, y) { F.docs = none(); F.docs.year = [y]; }); // the list opens with this year chosen
  function yearRow(i) {
    var arch = i.support !== 'Full', frozen = i.filing === 'FROZEN', own = i.docs === 0, f = function (n, w, h) { return n ? '<a href="' + h + '"><b>' + n + '</b> ' + w + '</a>' : '<span class="k-muted"><b>0</b> ' + w + '</span>'; };
    return '<tr><th scope="row">' + (own ? '<span>' + i.year + '</span>' : '<a href="#p10/' + i.year + '">' + i.year + '</a>') + '</th><td class="ga-y-s"><b>' + (frozen ? 'Filed on ' + i.filedOn : arch ? 'For reading and comparing' : 'The return is a draft') + '</b><span>' + (arch ? 'Archive only: read, searchable, for comparison' : 'Full: with checklist and fill guide') + '</span></td><td class="ga-y-n">' + (own ? '<span class="k-muted">No paper yet</span>' : f(i.docs, i.docs === 1 ? 'document' : 'documents', '#p05').replace('<a ', '<a data-act="ga-year-docs" data-arg="' + i.year + '" ')) + '</td><td class="ga-y-n">' + (own ? '' : f(i.toCheck, 'to check', '#p06/' + (D.docsToCheck(i.year)[0] || {}).id)) + '</td><td class="ga-y-n">' + (arch ? '<span class="k-muted"><b>—</b> no list</span>' : f(i.missing, 'missing', i.year === 1970 ? '#p11' : '#p11/' + i.year)) + '</td><td class="ga-y-m">' + Kit.menu('Actions for ' + i.year, [!own && { label: 'Open the year', icon: 'year', href: '#p10/' + i.year }, frozen && { label: 'Show the frozen copy', icon: 'frozen', href: '#p14/z1' }, { label: 'Delete year', icon: 'delete', dialog: 'delete-year', arg: i.year, danger: true, line: !own }]) + '</td></tr>';
  }
  Mock.page('p09', {
    states: states('p09', ['add']),
    render: function (ctx) {
      var s = ctx.state, add = b('Add a year', { href: '#p09-add', icon: 'plus' });
      if (s === 'empty') return G.note('empty', 'No year yet', lead('A year is added when you confirm the year of a document, or you add it here.'), add + b('Upload documents', { kind: 'primary', icon: 'add', href: '#p05-upload' }), { kind: 'wide', titleCls: 'g-h-l' });
      if (s === 'add') return G.page({
        proof: G.poster('empty'), proofCls: 'g-proof-poster', cls: 'g-low', title: 'Which year do you want to add?', body: '<form id="ga-year" data-g-form="ga-year">' + G.bigInput({ state: 'edit', word: 'You type it', label: 'Tax year', sub: 'Steuerjahr', money: false, chars: 4, value: '' }) + '<p id="g-in-h" class="k-sm k-muted">Four digits, for example 1967</p></form>' + p('You can also just upload a paper. When you confirm its year, the year appears by itself.', 'k-sm k-muted'),
        dock: b('Back', { href: '#p09' }) + b('Add this year', { kind: 'primary', submit: true, attrs: { form: 'ga-year' } })
      });
      if (s === 'not-supported') return G.note('empty', 'The app cannot prepare a return for ' + esc(typed) + '.', lead('You can still keep the papers of this year here. The app reads them, finds words in them and compares their amounts with other years.') + p('A fill guide exists for 1969 and 1970.'), b('Type another year', { href: '#p09-add' }) + b('Add as archive', { kind: 'primary', act: 'ga-archive', arg: typed }));
      if (s === 'loading') return G.page({ kind: 'room', title: 'Years', titleCls: 'g-h-l', body: '<div aria-busy="true">' + Kit.skeleton([{ h: 8 }, { h: 8 }, { h: 8 }]) + '</div><p class="k-st" role="status">' + Kit.work() + 'Loading</p>', dock: '' });
      if (s !== 'ready') return s === 'error' ? G.common(ctx) : null;
      return G.page({
        kind: 'room', title: 'Years', titleCls: 'g-h-l', head: lead('Each year keeps its papers together. The newest one needs you, the others help.') + G.areaNav('years', 'p09', 'Years'),
        body: '<table class="ga-years"><caption class="k-sr">Your tax years</caption><thead class="k-sr"><tr><th scope="col">Year</th><th scope="col">Return and support</th><th scope="col">Documents</th><th scope="col">Values to check</th><th scope="col">Missing papers</th><th scope="col">Actions</th></tr></thead><tbody>' + D.years.map(function (y) { return yearRow(D.yearInfo(y.year)); }).join('') + '</tbody></table>',
        dock: b('Open 1970', { kind: 'primary', href: '#p10' }) + add, ask: 'Ask about any year'
      });
    }
  });

  /* ================================================================ P11 Checklist: the list, and one missing paper at a time */
  function before(it) { // the paper of the year before that looks like the missing one
    var old = D.checklistItems[1969].filter(function (x) { return x.de === it.de && x.person === it.person; })[0]; return old && old.docs[0] ? D.doc[old.docs[0]] : null;
  }
  Mock.action('ga-notneeded', function (el, id) {
    var it = D.checklistItems[1970].filter(function (x) { return x.id === id; })[0]; it.notNeeded = true; Mock.changed({ check: id });
    var n = D.checklist(1970).MISSING[0]; Mock.go(n ? '#p11/' + n.id : '#p11'); Mock.toast('Marked as “not needed”: ' + it.en + '.');
  });
  Mock.action('ga-next-missing', function (el, id) { var l = D.checklist(1970).MISSING, i = l.map(function (x) { return x.id; }).indexOf(id), n = l[i + 1]; Mock.go(n ? '#p11/' + n.id : '#p11'); });
  function oneMissing(it) {
    var l = D.checklist(1970).MISSING, i = l.indexOf(it), d = before(it);
    return G.page({
      cls: 'ga-miss', proof: d ? '<div class="ga-last"><p><b>It looked like this in 1969</b><br>' + Kit.link(d.name, '#p06/' + d.id) + '</p>' + Kit.paper(d.id, { marks: false }) + '</div>' : G.poster('empty'), proofCls: d ? '' : 'g-proof-poster', proofLabel: 'Paper of the year before',
      where: '<b>Missing paper</b>', step: (i + 1) + ' of ' + l.length, title: 'Do you have this paper for 1970?',
      body: '<div class="ga-want"><b>' + esc(it.en) + '</b><span lang="de">' + esc(it.de) + '</span><span>' + esc(who(it)) + '</span></div>' + lead(d ? 'There was one in 1969, from ' + esc(d.issuer) + '. Look in your post, or in your online account there.' : 'It is on the standard list.') + p('Is it not needed this year? Then say so, and the app stops asking. You can change that later.') + quiet([q('Ask me later', { act: 'ga-next-missing', arg: it.id }), q('Show the whole list', { href: '#p11' })]),
      dock: b('Not needed', { act: 'ga-notneeded', arg: it.id }) + b('Yes, upload it', { kind: 'primary', icon: 'add', href: '#p05-upload' }), ask: { text: 'Ask about this paper', docs: d ? [d.id] : [] }
    });
  }
  Mock.page('p11', {
    states: states('p11', ['partial']),
    thread: function (ctx) { return ctx.arg && /^c/.test(ctx.arg) && ctx.state === 'ready' ? G.yearThread(null, ctx.arg) : null; },
    render: function (ctx) {
      var s = ctx.state, y = /^\d{4}$/.test(ctx.arg || '') ? +ctx.arg : 1970, c = D.checklist(y), h = D.papersHere(y), none0 = s === 'no-earlier-year';
      if (s === 'loading') return G.loading('Checklist', 'The app compares your papers with the list'); if (s === 'error') return G.common(ctx);
      if (s === 'ready' && y === 1970 && ctx.arg) { var it = D.checklistItems[1970].filter(function (x) { return x.id === ctx.arg; })[0]; if (!it) return G.common({ state: 'not-found', page: ctx.page }); if (c.MISSING.indexOf(it) >= 0) return oneMissing(it); }
      if (s === 'all-here' || (s === 'ready' && y === 1970 && !c.MISSING.length && !c.TO_CHECK.length)) return G.note('proven', 'All papers of the list are here.', lead('You checked each of them. Next, type the numbers into ZHprivateTax.'), b('Attachments', { href: '#p13' }) + b('Open the fill guide', { kind: 'primary', href: '#p12' }), { where: '<b>Checklist 1970</b>' });
      if (['ready', 'no-earlier-year', 'partial'].indexOf(s) < 0) return null;
      var wait = uploads().filter(function (u) { return u.state === 'STORED' || u.state === 'READING'; }).length, m = c.MISSING.length;
      var row = function (i) { return Kit.checklistRow(none0 ? Object.assign({}, i, { before: false }) : i); };
      function grp(t, l, text) { return l.length ? '<section class="ga-cg"><header><h2>' + t + '</h2><span>' + l.length + '</span></header>' + (text ? p(text, 'k-sm') : '') + '<div>' + l.map(row).join('') + '</div></section>' : ''; }
      return G.page({
        kind: 'room', where: 'Checklist ' + y, titleHtml: h.here + ' of ' + h.of + ' papers are here', title: '', cls: 'ga-check',
        head: (m ? lead((m === 1 ? 'One paper is' : m + ' papers are') + ' missing. The app shows you ' + (m === 1 ? 'it' : 'one after the other') + '.') : lead('Nothing is missing.')) + (y === 1970 ? G.areaNav('year', 'p11', 'Year ' + y) : p(Kit.link('Back to the year ' + y, '#p10/' + y))),
        body: (none0 ? Kit.notice('info', 'This is the standard list.', 'There is no earlier year to compare with.') : '') + grp('Missing', c.MISSING) + G.dupLine(y) + (y === 1970 && (s === 'partial' || wait) ? Kit.notice('info', plural(Math.max(wait, 1), 'file') + (wait === 1 ? ' is' : ' are') + ' not read yet.', 'They can change this list.', { icon: 'machine', bar: true }) : '') +
          grp('To check', c.TO_CHECK, 'The paper is here. Its values wait for your yes.') + grp('Here', c.PRESENT) + grp('Not needed', c.NOT_NEEDED),
        dock: m ? b(m === 1 ? 'Show the missing one' : 'Show the first one', { kind: 'primary', href: '#p11/' + c.MISSING[0].id }) + b('Upload', { icon: 'add', panel: 'upload' }) : G.goOn('primary'), ask: 'Ask which paper is missing'
      });
    }
  });

  /* ================================================================ P13 Attachments */
  function attach(a) {
    return '<li class="ga-att" data-miss="' + (!a.docs.length) + '"><div class="ga-att-h">' + (a.docs.length ? Kit.dot('ink') : Kit.dot('none')) + '<div><h3 lang="de">' + esc(a.de) + '</h3><p class="k-sm">' + esc(a.en) + '. ' + (a.need ? 'Needed' : 'Optional') + ', ' + (a.docs.length ? 'here' : 'missing') + '.' + (a.note ? ' ' + esc(a.note) : '') + '</p></div></div><div class="ga-att-d">' + (a.docs.length ? a.docs.map(function (d) { return '<p>' + Kit.link(D.doc[d].name, '#p06/' + d) + Kit.button('Download original', { size: 's', icon: 'download', act: 'download', arg: D.doc[d].name }) + '</p>'; }).join('') : '<p><span>There was one in 1969.</span>' + b('Upload', { size: 's', icon: 'add', panel: 'upload' }) + '</p>') + '</div></li>';
  }
  function sheetOf(l) {
    return '<section class="ga-sheet"><header><div><h3 lang="de">' + esc(l.de) + '</h3><p class="k-sm">' + esc(l.en) + '</p></div>' + b('Print', { size: 's', icon: 'print', act: 'print' }) + '</header>' + Kit.table({ caption: l.en, cols: [{ label: 'Receiver' }, { label: 'Date' }, { label: 'Document' }, { label: 'Amount in CHF', r: true }], rows: l.rows.map(function (r) { return { cells: [esc(r.to), r.date, Kit.link(D.doc[r.doc].name, '#p06/' + r.doc), Kit.money(r.amount, { plain: true })] }; }), foot: ['Total', '', '', Kit.money(l.rows.reduce(function (s, r) { return s + r.amount; }, 0), { plain: true })] }) + '<footer class="k-sm">Working paper</footer></section>';
  }
  Mock.page('p13', {
    render: function (ctx) {
      var s = ctx.state, open = D.attachments.filter(function (a) { return a.need && !a.docs.length; }), need = D.attachments.filter(function (a) { return a.need && a.docs.length; }), opt = D.attachments.filter(function (a) { return !a.need; });
      if (s === 'loading') return G.loading('Attachments', 'The app collects the papers');
      if (s === 'empty') return G.note('empty', 'No attachment is needed.', lead('You can file the return of 1970 without papers. Keep them, the canton can ask for them later.'), b('Freeze the filed copy', { kind: 'primary', href: '#p12-freeze' }), { where: '<b>Attachments 1970</b>' });
      if (s !== 'ready') return s === 'error' ? G.common(ctx) : null;
      function grp(t, l) { return l.length ? '<section class="ga-cg"><header><h2>' + t + '</h2><span>' + l.length + '</span></header><ul>' + l.map(attach).join('') + '</ul></section>' : ''; }
      return G.page({
        kind: 'room', where: 'Attachments 1970', title: 'Hand in these papers', head: lead('Hand in the original files. The app does not send anything.') + G.areaNav('year', 'p13', 'Year 1970') + p('ZHprivateTax decides which papers it needs.', 'k-sm'), cls: 'ga-p13',
        body: grp('Needed, but missing', open) + grp('Needed', need) + grp('Optional', opt) + '<section class="ga-lists"><h2>Lists that the form asks for</h2>' + D.attachmentLists.map(sheetOf).join('') + '</section>',
        dock: b('Freeze the filed copy', { kind: open.length ? 'secondary' : 'primary', href: '#p12-freeze' }) + (open.length ? b('Find the missing paper', { kind: 'primary', href: D.checklist(1970).MISSING.some(function (x) { return x.id === 'c06'; }) ? '#p11/c06' : '#p11' }) : b('Back to the fill guide', { href: '#p12' })), ask: 'Ask what to hand in'
      });
    }
  });

  /* ================================================================ P14 Frozen return */
  function frozenSheet(now, gone) {
    var last = '', Z = D.frozen;
    return '<div class="c-sheet ga-ice"><header><div><p class="k-sm">Return of ' + Z.year + ', frozen on ' + Z.filedOn + '</p><h2 lang="de">Steuererklärung ' + Z.year + '</h2></div></header><ul>' + Z.fields.map(function (f, i) { var h = f.sec !== last ? '<li class="ga-ice-s" lang="de">' + esc(f.sec) + '</li>' : ''; last = f.sec; return h + '<li><a href="#p14/' + (i + 1) + '"' + (now === i ? ' aria-current="step"' : '') + '>' + Kit.dot(f.total ? 'calculated' : 'ink') + '<span><b lang="de">' + esc(f.de) + '</b>' + (f.no ? '<small>Line ' + f.no + '</small>' : '') + '</span><span class="c-am">' + Kit.money(f.amount, { plain: true }) + '</span></a></li>'; }).join('') + '</ul><footer>This copy never changes</footer></div>';
  }
  Mock.page('p14', {
    states: states('p14', ['document-deleted']),
    thread: function (ctx) { var n = +ctx.arg; return ctx.state === 'loading' || ctx.state === 'error' ? false : { label: D.frozen.fields.length + ' fields of 1969 are frozen', items: D.frozen.fields.map(function (f, i) { return { group: f.sec, label: f.de, word: 'Frozen', state: 'done', href: '#p14/' + (i + 1), now: n === i + 1, gap: i && D.frozen.fields[i - 1].sec !== f.sec }; }) }; },
    render: function (ctx) {
      var s = ctx.state, Z = D.frozen, gone = s === 'document-deleted', n = gone && !ctx.arg ? 9 : +ctx.arg, f = Z.fields[n - 1], src = f && D.source[f.source];
      if (s === 'loading') return G.loading('Frozen return', 'The copy opens'); if (s === 'error') return G.common(ctx);
      if (['ready', 'differs', 'document-deleted'].indexOf(s) < 0) return null;
      var menu = Kit.menu('More for this copy', [{ label: 'Show the filed paper', icon: 'document', href: '#p06/' + Z.filedDoc }, { label: 'Show the tax decision', icon: 'document', href: '#p06/' + Z.decision }, { label: 'Delete this frozen copy', icon: 'delete', dialog: 'delete-frozen', danger: true, line: true }], { text: true });
      var o = { proofLast: true, proof: frozenSheet(f ? n - 1 : -1), proofCls: 'c-sheetw', proofLabel: 'All fields of the copy', where: ic('frozen', { size: 's' }) + ' <b>Frozen copy</b>, filed on ' + Z.filedOn, ask: 'Ask about the return of 1969', cls: 'ga-p14' };
      if (f) {
        var d = f.doc && D.doc[f.doc], nx = n < Z.fields.length;
        return G.page(Object.assign(o, {
          step: 'Field ' + n + ' of ' + Z.fields.length, title: 'This is what you filed.',
          body: G.big({ state: f.total ? 'calculated' : 'frozen', label: f.de, labelLang: 'de', sub: f.en, subLang: 'en', word: 'Frozen on ' + Z.filedOn, html: Kit.money(f.amount), chars: 4 }) + '<div class="c-more">' + (f.total ? Kit.disclosure('How it was calculated', '<p class="ga-sum"><span>' + esc(f.sum) + '</span><b>= ' + D.fmt(f.amount) + '</b></p>', { open: true }) : '') +
            Kit.disclosure('Where it came from', '<dl class="k-meta">' + (d ? '<dt>Paper</dt><dd>' + (gone ? '<b>The document was deleted.</b> The value stays in this copy.' : Kit.link(d.name, '#p06/' + d.id)) + '</dd>' : '') + '<dt>Official source</dt><dd>' + Kit.link(src.title, '#p20/' + src.id + '.' + f.page) + '<br>' + esc(src.publisher) + ', ' + src.year + ', page ' + f.page + '</dd><dt>Rules of that day</dt><dd>' + esc(Z.pack) + '</dd></dl>', { open: true }) + '</div>',
          dock: Kit.iconButton('left', 'Previous', { href: n > 1 ? '#p14/' + (n - 1) : '#p14/z1' }) + b('About the copy', { href: '#p14/z1' }) + (nx ? b('Next field', { kind: 'primary', href: '#p14/' + (n + 1) }) : b('Back to 1969', { kind: 'primary', href: '#p10/1969' }))
        }));
      }
      var dif = s === 'differs' ? Z.differs : [];
      return G.page(Object.assign(o, {
        title: dif.length ? 'One amount differs from the filed paper.' : 'Your return of 1969 is frozen.',
        body: (dif.length ? lead('The app compared this copy with ' + esc(D.doc[Z.filedDoc].name) + '. The copy is not changed.') + dif.map(function (x) { return '<div class="ga-dif"><p lang="de"><b>' + esc(x.de) + '</b></p><dl><div><dt>In this copy</dt><dd>' + Kit.money(x.copy) + '</dd></div><div><dt>On the filed paper</dt><dd>' + Kit.money(x.paper) + '</dd></div></dl></div>'; }).join('') : lead('Filed on ' + Z.filedOn + '. This copy never changes, also if you change or delete a paper later.')) +
          '<dl class="ga-ice-f"><div><dt>Filing receipt</dt><dd>' + Kit.link(D.doc[Z.receipt].name, '#p06/' + Z.receipt) + '</dd></div><div><dt>Filed paper</dt><dd>' + Kit.link(D.doc[Z.filedDoc].name, '#p06/' + Z.filedDoc) + (dif.length ? '' : '<small>All amounts are the same as in this copy.</small>') + '</dd></div><div><dt>Frozen at</dt><dd>' + Z.frozenAt + '</dd></div><div><dt>Rules of that day</dt><dd>' + esc(Z.pack) + '</dd></div></dl>' + p('You said that this was filed. The app cannot prove it.', 'k-sm k-muted') + '<div class="g-quiet c-end">' + menu + '</div>',
        dock: b('Back to 1969', { href: '#p10/1969' }) + (dif.length ? b('Open the filed paper', { kind: 'primary', href: '#p06/' + Z.filedDoc }) : b('Go through the fields', { kind: 'primary', href: '#p14/1' }))
      }));
    }
  });

  /* ================================================================ P15 Compare years */
  var chosen = [1969, 1970], pair = 0;
  Mock.action('ga-cmp', function (el, y) { y = +y; if (el.checked) { if (chosen.length >= 5) { el.checked = false; return Mock.toast('Choose max 5 years.', { bad: true }); } chosen.push(y); } else chosen = chosen.filter(function (x) { return x !== y; }); chosen.sort(); pair = Math.max(0, chosen.length - 2); Mock.refresh(); var i = $('[data-act="ga-cmp"][data-arg="' + y + '"]'); if (i) i.focus({ preventScroll: true }); });
  Mock.action('ga-pair', function (el) { pair = +el.value; $('.ga-cmp').setAttribute('data-pair', pair); });
  function sign(n) { return (n > 0 ? '+' : n < 0 ? '−' : '') + D.fmt(Math.abs(n)); }
  Mock.page('p15', {
    render: function (ctx) {
      var s = ctx.state, few = Kit.notice('info', 'Add an earlier year to compare.', 'Choose at least 2 years.');
      if (s === 'empty') return G.note('empty', 'Add an earlier year to compare', lead('There is only one year in your vault. Papers of an earlier year show what changed.'), b('Add a year', { href: '#p09-add' }) + b('Upload documents', { kind: 'primary', icon: 'add', href: '#p05-upload' }), { kind: 'wide' });
      if (s === 'loading') return G.loading('Compare years', 'The app adds up the checked values'); if (s === 'error') return G.common(ctx); if (s !== 'ready') return null;
      var years = D.years.filter(function (y) { return D.docsOf(y.year).length; }).map(function (y) { return y.year; }), ok = chosen.length > 1, rows = ok ? D.compare(chosen) : [], big = rows.filter(function (r) { return r.cells.some(function (c) { return c.large; }); }), pr = Math.min(pair, Math.max(0, chosen.length - 2));
      var cell = function (c, i, r) { return '<td data-i="' + i + '"><span class="ga-c-y">' + c.year + '</span><b>' + Kit.money(c.amount, { plain: true }) + '</b>' + (c.origin ? '<small>' + c.origin + '</small>' : '<small>' + (c.open ? plural(c.open, 'value') + ' not checked' : 'no number') + '</small>') + (c.change !== undefined ? '<span class="ga-c-d">' + (c.change ? sign(c.change) + (c.percent === null ? '' : ', ' + (c.percent > 0 ? '+' : c.percent < 0 ? '−' : '') + Math.abs(c.percent) + '%') : 'no change') + '</span>' + (c.large ? Kit.tag('Large change') : '') : '') + '</td>'; };
      var g = '';
      return G.page({
        kind: 'room', title: ok ? (big.length ? plural(big.length, 'part') + ' changed a lot' : 'Not much changed') : 'Choose two years', head: (ok && chosen.some(function (y) { return D.toCheck(y); }) ? lead('Not all values are checked. The numbers of ' + chosen.filter(function (y) { return D.toCheck(y); }).join(' and ') + ' can still change.') : '') + '<fieldset class="ga-pickyears"><legend class="k-lb">Years to compare, 2 to 5</legend>' + years.map(function (y) { return Kit.checkbox(String(y), { pick: true, checked: chosen.indexOf(y) >= 0, act: 'ga-cmp', arg: y }); }).join('') + '</fieldset>' + G.areaNav('years', 'p15', 'Years') + p('Only checked values are counted. Amounts are in CHF.', 'k-sm'),
        body: ok ? (chosen.length > 2 ? '<div class="ga-pair">' + Kit.select('Show on this screen', chosen.slice(1).map(function (y, i) { return { value: i, label: chosen[i] + ' and ' + y }; }), { value: pr, act: 'ga-pair' }) + '</div>' : '') + '<table class="ga-cmp" data-pair="' + pr + '" style="--y:' + chosen.length + '"><caption class="k-sr">Sections of the overview, one column for each year, in CHF</caption><thead><tr><td></td>' + chosen.map(function (y, i) { var n = D.toCheck(y); return '<th scope="col" data-i="' + i + '"><b>' + y + '</b><span>' + (n ? n + ' values not checked' : 'all checked') + '</span></th>'; }).join('') + '</tr></thead><tbody>' + rows.map(function (r) { var h = r.group !== g ? '<tr class="ga-c-g"><th colspan="' + (chosen.length + 1) + '" scope="colgroup">' + r.group + '</th></tr>' : ''; g = r.group; return h + '<tr' + (r.cells.some(function (c) { return c.large; }) ? ' data-large' : '') + '><th scope="row">' + esc(r.en) + '<small lang="de">' + esc(r.de) + '</small></th>' + r.cells.map(cell).join('') + '</tr>'; }).join('') + '</tbody></table>' : few,
        dock: b('Ask what changed', { kind: 'primary', icon: 'analyst', dialog: 'run-approval-year' }) + G.goOn(), ask: 'Ask why an amount changed'
      });
    }
  });
})();
