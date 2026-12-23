/* Pages of builder a: P01, P02, P05, P07, P08, P09, P11, P13, P14, P15, in all their states. Mock only. */
(function () {
  'use strict';
  var esc = Kit.esc, ic = Kit.icon, b = Kit.button, $ = function (s, r) { return (r || document).querySelector(s); };
  function uniq(l) { return l.filter(function (x, i) { return l.indexOf(x) === i; }); }
  function de(t) { return '<span lang="de">' + esc(t) + '</span>'; }
  function name(n) { return esc(n).replace(/-/g, '-<wbr>'); }
  // small squares of the fields, with the state of each field
  function squares(ids) { return ids.map(function (id) { return '<i data-mf="' + id + '" data-on data-s="' + D.mapState(id) + '"></i>'; }).join(''); }
  function fillsText(f) { return '<span class="pa-fills"><span class="pa-sq">' + squares(f) + '</span><span>' + de(D.field[f[0]].de) + (f.length > 1 ? ' and ' + (f.length - 1) + ' more' : '') + '</span></span>'; }
  function thumb(id, href, o) { var p = '<span class="pa-th">' + Kit.paper(id, Object.assign({ marks: false }, o)) + '</span>'; return href ? '<a class="pa-tha" href="' + href + '" tabindex="-1" aria-hidden="true">' + p + '</a>' : p; }
  function busy(text) { return '<p class="k-st" role="status">' + Kit.work() + esc(text) + '</p>'; }

  /* ================================================================ P01 Welcome */
  var P01 = { 'logged-out': ['You are logged out.', 'Your vault is locked on this device.'], 'login-ended': ['Your login ended.', 'Log in again to go on.'], deleted: ['Your account is deleted.', 'Your documents and all your keys are gone. Backups keep locked copies for max 35 days.'] };
  Mock.dialogDef('pa-login', function () { return { title: 'The login page opens here', body: '<p>The login is a page of its own. This mock-up has none. Choose how it goes on after the login.</p>', actions: b('I have a vault', { kind: 'primary', href: '#p03' }) + b('It is my first time', { href: '#p02' }) + b('Cancel', { kind: 'quiet', act: 'close' }) }; });
  Mock.page('p01', {
    layout: 'public', locate: false,
    render: function (ctx) {
      var s = ctx.state, m = P01[s], down = s === 'error', theme = Mock.theme || 'system';
      return '<section class="pa-hero"><h1>' + esc(D.appName) + '</h1><div class="pa-hero-l"><p class="pa-say">Keep your documents locked with your own key, find them, and prepare your tax return.</p>' +
        (m ? Kit.notice('info', m[0], m[1]) : down ? Kit.notice('danger', 'The login service does not answer.', 'Your documents are not affected.') : '') +
        '<div class="pa-go">' + (down ? b('Try again', { kind: 'primary', iconAfter: 'reload', href: '#p01' }) : b('Log in', { kind: 'primary', iconAfter: 'arrow', dialog: 'pa-login' })) + '<p class="k-sm">You need an account. Accounts are made by the operator.</p></div></div>' +
        '<div class="pa-slab" aria-hidden="true"><span class="k-notch"><span class="pa-hole"></span></span>' + Form.mini(null, { ghost: true }) + '<p>' + ic('lock') + 'Locked</p></div></section>' +
        '<section class="pa-true"><h2>What is true about your data</h2><ol>' + [
          ['Copied data stays closed.', D.promises.copy], ['We store no key that opens your vault.', 'If you lose all your keys, we cannot help.'], ['Your vault is open only when you work.', D.promises.session]
        ].map(function (x) { return '<li><h3>' + esc(x[0]) + '</h3><p>' + esc(x[1]) + '</p></li>'; }).join('') + '</ol></section>' +
        '<footer class="pa-foot"><div>' + Kit.segmented('Language', [{ value: 'en', label: 'English' }, { value: 'de', label: 'Deutsch' }], { value: 'en', act: 'pa-lang' }) + '</div><div>' + Kit.segmented('Theme', [{ value: 'system', label: 'System' }, { value: 'light', label: 'Light' }, { value: 'dark', label: 'Dark' }], { value: theme, act: 'theme' }) + '</div><p>' + Kit.link('Privacy', '#p31') + '</p><p class="k-sm k-muted">Version ' + esc(D.version) + '</p></footer>';
    }
  });
  Mock.action('pa-lang', function (el, a) { if (a === 'de') { Mock.toast('This mock-up is in English only.'); el.setAttribute('aria-pressed', 'false'); el.previousElementSibling.setAttribute('aria-pressed', 'true'); } });

  /* ================================================================ P02 First run: a form with six fields */
  Mock.shell({
    'pa-setup': function () {
      return '<a class="k-skip" href="#main">Skip to the content</a><header class="f-top"><a class="f-logo" href="#p02" aria-label="Scrivener, set up your vault">' + Kit.logo('lockup') + Kit.logo('symbol') + '</a><nav class="f-links" aria-label="Pages that work without a vault"><a href="#p19">Official sources</a><a href="#p21">Activity</a><a href="#p22">Settings</a><a href="#p31">Privacy</a></nav><div class="f-right pa-novault"><span>' + ic('lock') + 'No vault yet</span>' + b('Log out', { kind: 'quiet', size: 's', act: 'logout' }) + '</div></header><main id="main" class="f-page" tabindex="-1" data-slot></main>';
    }
  });
  var STEPS = [['Privacy', 'Read by you'], ['Device', 'Checked by the app'], ['Passkey', 'Made and tested'], ['Recovery key', 'On paper'], ['Check', 'Typed by you'], ['Warning', 'Understood']];
  function strip(now, word) {
    return '<ol class="pa-steps" aria-label="Step ' + now + ' of 6">' + STEPS.map(function (s, i) {
      var st = i + 1 < now ? (i === 1 ? 'app' : 'yes') : i + 1 === now ? 'now' : 'later';
      return '<li data-s="' + st + '"' + (st === 'now' ? ' aria-current="step"' : '') + '><b>' + (st === 'yes' || st === 'app' ? ic('tick') : i + 1) + '</b><span><strong>' + s[0] + '</strong><small>' + (st === 'now' ? word || 'Now' : st === 'later' ? 'Later' : s[1]) + '</small></span></li>';
    }).join('') + '</ol>';
  }
  function setup(now, title, left, right, actions, o) {
    o = o || {};
    return '<header class="pa-sh"><h1>Set up your vault</h1><p>Step ' + now + ' of 6<span class="pa-shn">, ' + STEPS[now - 1][0] + '</span></p></header>' + strip(now, o.word) + (o.top || '') +
      '<section class="pa-step' + (o.wide ? ' pa-wide' : '') + '"><div class="pa-l"><h2 id="pa-t" tabindex="-1">' + esc(title) + '</h2>' + left + '</div>' + (right ? '<div class="pa-r">' + right + '</div>' : '') + '<div class="pa-act">' + actions + (o.later === false ? '' : b('Stop and continue later', { kind: 'quiet', dialog: 'pa-later' })) + '</div></section>';
  }
  Mock.dialogDef('pa-later', function () { return { title: 'Stop here?', body: '<p>A tested passkey stays. Next time you unlock with it, and the app makes a new recovery key.</p><p>You cannot store documents before the set-up is finished.</p>', actions: b('Stop and log out', { kind: 'primary', act: 'logout' }) + b('Go on', { act: 'close' }) }; });
  Mock.dialogDef('pa-restart', function () { return { title: 'Start again?', body: '<p>The empty vault is deleted, and a new one is made.</p><p>No document is lost, because the vault is empty.</p>', actions: b('Start again', { kind: 'primary', href: '#p02' }) + b('Cancel', { act: 'close' }) }; });
  var touches = 0, timers = [];
  function touchList() { return ['Make the passkey', 'Test it', 'Test it again'].map(function (t, i) { return '<li data-s="' + (i < touches ? 'yes' : i === touches && timers.length ? 'now' : 'later') + '"><b>' + (i < touches ? ic('tick') : i + 1) + '</b><span>' + t + '</span></li>'; }).join(''); }
  Mock.action('pa-make', function (el) {
    var box = $('.pa-touch'), act = el.closest('.pa-act'); touches = 0; el.outerHTML = b('Waiting for your device...', { kind: 'primary', busy: true }) + b('Cancel', { href: '#p02-cancelled' });
    timers = [1]; box.innerHTML = touchList(); Mock.announce('Your device asks for a finger, a face or a PIN');
    [1, 2, 3].forEach(function (n) { timers.push(setTimeout(function () {
      touches = n; box.innerHTML = touchList(); Mock.announce(n + ' of 3 done'); if (n < 3) return;
      act.innerHTML = b('Continue', { kind: 'primary', iconAfter: 'arrow', href: '#p02-step4' }); $('.pa-l').insertAdjacentHTML('beforeend', Kit.notice('info', 'The passkey opens your vault.', 'This passkey is stored in your cloud account. Protect this account well.', { icon: 'passkey' })); $('a', act).focus({ preventScroll: true });
    }, n * 1100)); });
  });
  Mock.action('pa-typed', function () {
    var l = [].slice.call(document.querySelectorAll('[data-rk]')), bad = l.filter(function (x) { return x.value.length !== 4; })[0], odd = l.filter(function (x) { return x.value.length === 4 && x.value.toUpperCase() !== 'TEST'; })[0], old = $('.pa-key .k-er'); if (old) old.remove();
    l.forEach(function (x) { x.removeAttribute('aria-invalid'); }); var e = bad || odd;
    if (!e) return Mock.go('#p02-step6');
    e.setAttribute('aria-invalid', 'true'); $('.pa-key .k-keyin').insertAdjacentHTML('afterend', '<p class="k-er" role="alert">' + ic('cross', { size: 's' }) + (bad ? 'Group ' + e.getAttribute('data-rk') + ' needs 4 characters.' : 'One of the groups has a typing error. Compare each group with the paper.') + ' In this mock-up, type TEST in each group.</p>'); e.focus();
  });
  Mock.action('pa-understood', function (el) { $('[data-pa-open]').innerHTML = openVault(el.checked); });
  function openVault(on) { return on ? b('Open my vault', { kind: 'primary', icon: 'open', href: '#p04-empty', toast: 'Your vault is open.' }) : b('Open my vault', { icon: 'open', off: 'Say first that you understand this.' }); }
  function facts(l) { return '<dl class="pa-facts">' + l.map(function (x) { return '<div><dt>' + esc(x[0]) + '</dt><dd>' + (x[2] || esc(x[1])) + '</dd></div>'; }).join('') + '</dl>'; }
  function keyBox(o) { return '<div class="pa-key">' + Kit.recoveryInput(o) + '</div>'; }
  Mock.page('p02', {
    layout: 'pa-setup', locate: false,
    render: function (ctx) {
      var s = ctx.state, p = D.providers[0]; touches = 0; timers.forEach(clearTimeout); timers = [];
      if (s === 'loading') return '<header class="pa-sh"><h1>Set up your vault</h1></header><div aria-hidden="true">' + Kit.skeleton([{ h: 5 }]) + '</div><div class="pa-step" aria-busy="true"><div class="pa-l">' + Kit.skeleton([{ w: 80, h: 4 }, { w: 60, h: 4 }, { h: 1.5 }, { w: 90, h: 1.5 }]) + '</div></div>' + busy('Loading');
      if (s === 'step2') return setup(2, 'This device can keep your key.', '<p class="f-lead">The app looked at your browser only. Nothing was sent, and no vault exists yet.</p>', '<ul class="pa-can">' + [['Passkeys', 'The browser can make one.'], ['A secret value for the vault', 'The passkey can give it. The app sees it for sure in the next step.'], ['Encryption in the browser', 'It works.']].map(function (x) { return '<li>' + ic('tick') + '<div><b>' + x[0] + '</b><p>' + x[1] + '</p></div></li>'; }).join('') + '</ul>', b('Continue', { kind: 'primary', iconAfter: 'arrow', href: '#p02-step3' }) + b('What if a device cannot?', { kind: 'quiet', href: '#p02-no-prf' }));
      if (s === 'step3') return setup(3, 'Make the passkey that opens your vault.', '<p class="f-lead">Your device will ask you three times: once to make the passkey and twice to test it.</p><p>This is another passkey than the one for your login. Its name is “Vault key”.</p>' + Kit.input('Name of this device', { value: 'TEST computer', hint: 'So that you find it again in the list of your keys. Max 200 characters.', attrs: { maxlength: 200 } }) + Kit.disclosure('You use a hardware key in Safari', '<p>This browser has a known fault with hardware keys. Use another browser for this key.</p>'), '<ol class="pa-touch" aria-label="Three times">' + touchList() + '</ol>', b('Make passkey', { kind: 'primary', icon: 'passkey', act: 'pa-make' }));
      if (s === 'step4') { var on = ctx.arg === 'shown'; return setup(4, on ? 'Bring this key to paper.' : 'Now a key for the worst day.', on ? '<p class="f-lead">The app shows this key only now.</p><p>Do not take a photo and do not send it by email.</p><p>Save as PDF is possible in the print window. Then the file opens your vault. Paper is better.</p><p>You cannot print? Write the key by hand. It has 36 characters.</p>' : '<p class="f-lead">If your device is lost, this key opens your vault. It exists only on your paper. We do not store it.</p><p>Have a printer ready, or a pen.</p>', on ? '<div class="pa-sheet">' + Kit.recoverySheet() + '</div>' + '<p class="pa-pr">' + b('Print', { icon: 'print', act: 'print' }) + '</p>' : '<div class="pa-blank">' + ic('paperkey') + '<p>The key is shown here. Look behind you first.</p></div>', on ? b('I have the key on paper', { kind: 'primary', iconAfter: 'arrow', href: '#p02-step5' }) : b('Show my recovery key', { kind: 'primary', icon: 'paperkey', href: '#p02-step4/shown' }), {}); }
      if (s === 'step5' || (s === 'test-failed')) return setup(5, 'Type the key from the paper.', '<p class="f-lead">The key is hidden now. So the app tests the paper, not your memory of the screen.</p>', keyBox(), b('Check the key', { kind: 'primary', act: 'pa-typed' }) + b('Scan the code with the camera', { icon: 'photo', toast: 'The camera would open here. Point it at the square code on your paper.' }) + b('Make a new key', { kind: 'quiet', href: '#p02-step4' }), { wide: true, top: s === 'test-failed' ? Kit.notice('danger', 'The key did not open the vault.', 'It is not used. Type it again, or make a new recovery key.', { actions: b('Make a new key', { size: 's', href: '#p02-step4' }) }) : '' });
      if (s === 'step6') return setup(6, D.promises.lost, '<div class="pa-last">' + Kit.checkbox('I understand this', { act: 'pa-understood' }) + '</div>', Kit.radios('Where do you keep the paper?', ['With my passport', 'In a safe', 'At a person that I trust', 'I decide later'], {}) + '<p class="k-sm k-muted">Only a hint for you. Nothing is stored.</p>', '<span data-pa-open>' + openVault(false) + '</span>', { later: false });
      if (s === 'no-prf') return setup(3, 'This device or browser cannot keep a vault key.', '<p class="f-lead">No key is stored, and no data is lost. Try one of these ways.</p>', '<ol class="pa-ways"><li><b>Another browser</b><p>Open this page there, on the same device.</p></li><li><b>Another device</b><p>For example your phone. You can add this device later.</p></li><li><b>A password manager</b><p>It must support passkeys that can open a vault.</p></li></ol>', b('Check again', { kind: 'primary', icon: 'reload', href: '#p02-step2' }), { word: 'Not possible here' });
      if (s === 'cancelled') return setup(3, 'You stopped the passkey window.', '<p class="f-lead">Nothing was saved. You can try again as often as you like.</p>', '<ol class="pa-touch" aria-label="Three times">' + touchList() + '</ol>', b('Try again', { kind: 'primary', icon: 'passkey', act: 'pa-make' }), { word: 'Stopped' });
      if (s === 'continue') return setup(4, 'Welcome back. Your passkey is ready.', '<p class="f-lead">Your session ended for safety. Unlock with your new passkey to continue.</p><p>After this, the app makes a <b>new</b> recovery key. If you have a paper from last time, destroy it.</p>', '<div class="pa-lost"><h3>You lost the passkey?</h3><p>The vault is still empty. You can delete it and make a new one. No document is lost.</p>' + b('Start again', { dialog: 'pa-restart' }) + '</div>', b('Unlock with passkey', { kind: 'primary', icon: 'passkey', href: '#p02-step4' }), { word: 'Waits for you', later: false });
      return setup(1, s === 'error' ? 'This step did not work.' : 'First, what you should know.', s === 'error' ? Kit.errorPanel('The set-up cannot go on.', 'Nothing was saved in this step, so the step stays open. Try again.') : '<p class="f-lead">You make a vault with two keys: a passkey on your device and a recovery key on paper. We store no key that opens your vault.</p><p>' + Kit.link('Read the full privacy page', '#p31') + '</p>',
        s === 'error' ? '' : facts([['What is stored', 'Your files, their text and your values, all locked with your key. Technical data, for example sizes and times, is not locked.'], ['Where', 'On servers in TEST Country.'], ['What a thief of the database could see', 'How many files you have, about how large they are, and when you used the app. Not what is in them.'], ['What an AI provider gets', 'Nothing before you agree. After your consent, the text of papers that you approve goes to ' + p.name + ' in ' + p.country + '.']]),
        s === 'error' ? '' : b('I have read this', { kind: 'primary', iconAfter: 'arrow', href: '#p02-step2' }));
    },
    mount: function (el, ctx) {
      var t = $('#pa-t', el); if (t && ctx.state !== 'ready') setTimeout(function () { if (document.contains(t) && !$('dialog[open]')) t.focus({ preventScroll: true }); }, 0);
      return function () { timers.forEach(clearTimeout); timers = []; };
    }
  });

  /* ================================================================ filters of P05 and P08 */
  var F = { docs: {}, search: {} }, STATEW = { TO_CHECK: 'To check', CHECKED: 'Checked', NO_VALUES: 'No values', DUPLICATE: 'Possible duplicate' };
  var UPW = { READ: 'Read', WORK: 'Reading or waiting', FAILED: 'Failed', DECIDE: 'Needs a decision' }, upKind = { READING: 'WORK', STORED: 'WORK', FAILED: 'FAILED', BLOCKED: 'FAILED', SPLIT_REVIEW: 'DECIDE' };
  var GET = { year: function (d) { return String(d.year || 'none'); }, type: function (d) { return d.type; }, person: function (d) { return d.person || 'none'; }, state: function (d) { return D.docState(d); }, reading: function () { return 'READ'; } };
  var LABEL = { year: 'Year', type: 'Type', person: 'Person', state: 'State', reading: 'Reading' };
  function options(g) {
    if (g === 'reading') return Object.keys(UPW).map(function (k) { return { value: k, label: UPW[k], count: k === 'READ' ? D.docs.length : D.uploads.filter(function (u) { return upKind[u.state] === k; }).length }; });
    var c = {}; D.docs.forEach(function (d) { var v = GET[g](d); c[v] = (c[v] || 0) + 1; });
    var k = Object.keys(c); k.sort(g === 'year' ? function (x, y) { return y.localeCompare(x); } : undefined); if (c.none) k = k.filter(function (x) { return x !== 'none'; }).concat('none');
    return k.map(function (v) { return { value: v, count: c[v], label: v === 'none' ? 'Not known' : g === 'type' ? D.types[v].de + ' (' + D.types[v].en + ')' : g === 'person' ? D.persons[v].name : g === 'state' ? STATEW[v] : v }; });
  }
  function active(f) { return Object.keys(f).some(function (g) { return f[g] && f[g].length; }); }
  function passes(d, f) {
    if (Object.keys(GET).some(function (g) { return f[g] && f[g].length && f[g].indexOf(GET[g](d)) < 0; })) return false;
    if (f.issuer && D.fold(d.issuer).indexOf(D.fold(f.issuer)) < 0) return false;
    var lo = f.from ? Mock.parseMoney(f.from) : null, hi = f.to ? Mock.parseMoney(f.to) : null;
    return lo === null && hi === null || d.values.some(function (v) { return v.amount !== undefined && v.amount !== null && (lo === null || v.amount >= lo) && (hi === null || v.amount <= hi); });
  }
  function filterBar(k) {
    var f = F[k], menu = function (g) { return Kit.filterMenu(LABEL[g], options(g).map(function (x) { return Object.assign(x, { checked: (f[g] || []).indexOf(x.value) >= 0 }); }), { filterAct: 'pa-f', attrs: { 'data-fg': g, 'data-fk': k } }); };
    var text = function (g, label, html) { return Kit.filterMenu(label, [], { html: html, attrs: { 'data-fg': g, 'data-fk': k } }); };
    return '<div class="pa-fbar" role="group" aria-label="Filters">' + menu('year') + menu('type') + menu('person') +
      text('issuer', 'Issuer', Kit.combo('Issuer', uniq(D.docs.map(function (d) { return d.issuer; })), { value: f.issuer || '', act: 'pa-ft', arg: 'issuer' })) +
      text('amount', 'Amount', Kit.moneyInput('From', { value: f.from || '', act: 'pa-ft', arg: 'from', hint: '' }) + Kit.moneyInput('To', { value: f.to || '', act: 'pa-ft', arg: 'to', hint: '' })) + menu('state') + (k === 'docs' ? menu('reading') : '') +
      '<span data-fclear' + (active(f) ? '' : ' hidden') + '>' + b('Clear all', { kind: 'quiet', size: 's', act: 'pa-fclear', arg: k }) + '</span></div>';
  }
  function filterButton(k) { return '<div class="pa-fphone">' + b('Filters', { icon: 'filter', act: 'pa-fpage', arg: k, block: true }) + '</div>'; }
  function filtered(k) { document.querySelectorAll('[data-fclear]').forEach(function (e) { e.hidden = !active(F[k]); }); if (k === 'docs') drawDocs(); else drawHits(); var n = $('[data-pa-n]'); if (n) n.textContent = showText(k); }
  function showText(k) { return 'Show ' + Kit.plural(k === 'docs' ? listed().length : D.docs.filter(function (d) { return passes(d, F.search); }).length, 'document'); }
  Mock.action('pa-f', function (el, v) {
    var box = el.closest('[data-fg]'), k = box.getAttribute('data-fk'), g = box.getAttribute('data-fg'), l = (F[k][g] || []).filter(function (x) { return x !== v; }); if (el.checked) l.push(v); F[k][g] = l;
    box.toggleAttribute('data-on', l.length > 0); $('summary', box).innerHTML = esc(LABEL[g]) + (l.length ? ' (' + l.length + ')' : '') + ic('down', { size: 's' }); filtered(k);
  });
  Mock.action('pa-ft', function (el, g) { var box = el.closest('[data-fg]'), k = box.getAttribute('data-fk'); F[k][g] = el.value.trim(); box.toggleAttribute('data-on', !!(F[k].issuer && g === 'issuer' || g !== 'issuer' && (F[k].from || F[k].to))); filtered(k); });
  Mock.action('pa-fclear', function (el, k) { F[k] = {}; document.querySelectorAll('.pa-fbar').forEach(function (x) { x.outerHTML = filterBar(k); }); filtered(k); Mock.announce('All filters are cleared'); });
  Mock.action('pa-fpage', function (el, k) { Mock.panel({ title: 'Filters', body: '<div class="pa-fpage">' + filterBar(k) + '</div>', foot: '<button type="button" class="k-btn k-btn-primary k-btn-block" data-act="close-panel" data-pa-n>' + showText(k) + '</button>' }); });

  /* ================================================================ P05 Documents */
  var view = 'list', sort = 'uploaded', chosen = [];
  var day = function (t) { return t.split('.').reverse().join(''); };
  var SORT = { uploaded: ['Newest first', function (a, c) { return day(c.uploaded).localeCompare(day(a.uploaded)); }], name: ['Name', function (a, c) { return a.name.localeCompare(c.name); }], year: ['Year', function (a, c) { return (c.year || 0) - (a.year || 0); }], type: ['Type', function (a, c) { return D.types[a.type].de.localeCompare(D.types[c.type].de); }], issuer: ['Issuer', function (a, c) { return a.issuer.localeCompare(c.issuer); }], 'review-state': ['State', function (a, c) { var o = ['DUPLICATE', 'TO_CHECK', 'NO_VALUES', 'CHECKED']; return o.indexOf(D.docState(a)) - o.indexOf(D.docState(c)); }] };
  function listed() { return D.docs.filter(function (d) { return passes(d, F.docs); }).sort(SORT[sort][1]); }
  function why(d) { return d.duplicate === 'open' ? 'Not counted yet' : !d.year ? 'No year yet' : d.year !== 1970 ? 'Return of ' + d.year : 'No field'; }
  function docMenu(d) { return Kit.menu('Actions for ' + d.name, [{ label: 'Open', icon: 'document', href: '#p06/' + d.id }, { label: 'Change details', icon: 'edit', panel: 'details', arg: d.id }, { label: 'Download original', icon: 'download', act: 'download', arg: d.name }, { label: 'Read again', icon: 'reload', toast: 'The app reads ' + d.name + ' again. Checked values stay.' }, { label: 'Delete', icon: 'delete', dialog: d.year === 1969 ? 'delete-frozen-used' : 'delete-document', arg: d.id, danger: true, line: true }]); }
  function fillsCell(d) { var f = Form.fieldsOfDoc(d.id); return f.length ? fillsText(f) : '<span class="k-muted">' + why(d) + '</span>'; }
  function table(l) {
    return Kit.table({ caption: 'Documents', cols: [{ label: 'Name' }, { label: 'Type', hide: true }, { label: 'Year', hide: true }, { label: 'Person', hide: true }, { label: 'Issuer', hide: true }, { label: 'Fills on the form' }, { label: 'State' }, { label: 'Menu', end: true }],
      rows: l.map(function (d) { return { key: d.id, name: d.name, select: true, selected: chosen.indexOf(d.id) >= 0, cells: ['<span class="pa-name">' + thumb(d.id) + '<span>' + '<a class="k-link" href="#p06/' + d.id + '">' + name(d.name) + '</a>' + (d.scan ? '<small>Part of a scan, page ' + d.scan.from + '</small>' : '') + '<small class="pa-ph">' + de(D.types[d.type].de) + ', ' + (d.year || 'year not known') + '</small></span></span>', de(D.types[d.type].de), Kit.text(d.year), Kit.person(d.person), esc(d.issuer), fillsCell(d), Kit.bind('doc-state', d.id), docMenu(d)] }; }) });
  }
  function onForm(l) {
    var used = [], card = function (d) { var f = Form.fieldsOfDoc(d.id); return '<li>' + thumb(d.id, '#p06/' + d.id) + '<p>' + '<a class="k-link" href="#p06/' + d.id + '">' + name(d.name) + '</a></p><p class="k-sm">' + Kit.bind('doc-state', d.id) + '</p>' + (f.length ? '<p class="k-sm pa-cf">' + f.map(function (x) { return '<span>' + squares([x]) + de(D.field[x].de) + '</span>'; }).join('') + '</p>' : '<p class="k-sm k-muted">' + why(d) + '</p>') + '</li>'; };
    var part = function (t, sub, docs, lang) { return docs.length ? '<section class="pa-part"><h2' + (lang ? ' lang="de"' : '') + '>' + esc(t) + '<small lang="en">' + esc(sub) + '</small></h2><ul class="pa-cards">' + docs.map(card).join('') + '</ul></section>' : ''; };
    var out = Form.groups.map(function (g) { var m = l.filter(function (d) { return used.indexOf(d.id) < 0 && Form.fieldsOfDoc(d.id).some(function (f) { return g.cells[f]; }); }); m.forEach(function (d) { used.push(d.id); }); return part(g.de, g.en, m, true); }).join('');
    var rest = l.filter(function (d) { return used.indexOf(d.id) < 0; });
    return out + part('Not on the form', 'These papers fill no field of 1970', rest.filter(function (d) { return !d.year || d.year === 1970; })) + part('Earlier years', 'For comparison and for the archive', rest.filter(function (d) { return d.year && d.year !== 1970; }));
  }
  function docsBody() {
    var l = listed(); if (!l.length) return Kit.emptyState('No document matches these filters.', 'All ' + D.docs.length + ' documents are still there.', b('Clear all', { kind: 'primary', act: 'pa-fclear', arg: 'docs' }));
    return '<div class="pa-count"><p role="status"><b>' + Kit.plural(l.length, 'document') + '</b>' + (l.length < D.docs.length ? ' of ' + D.docs.length : '') + '</p>' + (view === 'list' ? Kit.select('Sort', Object.keys(SORT).map(function (k) { return { value: k, label: SORT[k][0] }; }), { value: sort, act: 'pa-sort', id: 'pa-sort' }) : '') + '</div>' + (view === 'list' ? table(l) + Kit.pager(1, 1, l.length) : onForm(l));
  }
  function drawDocs() { var x = $('#pa-docs'); if (!x) return; x.innerHTML = docsBody(); var r = F.docs.reading || [], w = $('.pa-work'); if (w && r.some(function (k) { return k !== 'READ'; })) w.open = true; Mock.announce(Kit.plural(listed().length, 'document')); Form.paint(); }
  Mock.action('pa-sort', function (el) { sort = el.value; drawDocs(); $('#pa-sort').focus(); });
  Mock.action('pa-view', function (el, a) { view = a; chosen = []; drawDocs(); selBar(); });
  // all 28 papers fit on one page of the list, so the buttons only say that there is no other page
  Mock.action('page', function (el) { if (el.getAttribute('aria-disabled') !== 'true') Mock.announce('Page 1 of 1'); });
  function selBar() { var x = $('[data-pa-sel]'); if (!x) return; x.hidden = !chosen.length; x.innerHTML = chosen.length ? '<p role="status"><b>' + chosen.length + '</b> selected</p>' + b('Ask the analyst', { icon: 'analyst', dialog: 'run-approval' }) + b('Delete', { icon: 'delete', dialog: 'delete-documents', arg: chosen.length }) + b('Clear', { kind: 'quiet', act: 'pa-unselect' }) : ''; }
  document.addEventListener('mock:select', function (e) { if (!$('#pa-docs')) return; chosen = e.detail.filter(Boolean); selBar(); });
  Mock.action('pa-unselect', function () { chosen = []; drawDocs(); selBar(); });
  function inWork(open, list, text) {
    var n = function (k) { return list.filter(function (u) { return upKind[u.state] === k; }).length; }, r = list.filter(function (u) { return u.state === 'READING'; }).length, w = n('WORK') - r, parts = [[r, 'reading'], [w, w === 1 ? 'waits' : 'wait'], [n('FAILED'), 'failed'], [n('DECIDE'), n('DECIDE') === 1 ? 'needs a decision' : 'need a decision']];
    return '<details class="pa-work"' + (open ? ' open' : '') + '><summary><b>In work</b><span class="pa-wn">' + parts.map(function (p) { return '<span' + (p[0] ? '' : ' class="k-muted"') + '><b>' + p[0] + '</b> ' + p[1] + '</span>'; }).join('') + '</span><span class="pa-show"><span>Show</span>' + ic('down') + '</span></summary><div>' + (text ? '<p>' + esc(text) + '</p>' : '') + Kit.uploadRows(list) + '<p class="k-sm k-muted">' + esc(D.uploadEstimate) + '. Your vault locks at ' + D.vault.totalEnd + ' at the latest. Files that wait go on after you unlock again.</p></div></details>';
  }
  Mock.panelDef('pa-full', function () { return { title: 'Upload documents', body: Kit.uploadPanel({ full: true }), foot: b('Close', { kind: 'primary', act: 'close-panel' }) }; });
  Mock.page('p05', {
    locate: function (ctx) { if (ctx.state === 'empty') return { text: 'No field has a paper yet' }; var f = Form.fieldsOfDocs(D.docsOf(1970).map(function (d) { return d.id; })); return { fields: f, text: 'Your papers fill ' + f.length + ' of ' + D.map().length + ' fields directly' }; },
    render: function (ctx) {
      var s = ctx.state, up = b('Upload documents', { kind: 'primary', icon: 'add', panel: s === 'vault-full' ? 'pa-full' : 'upload' });
      if (s === 'empty') return Form.head({ title: 'Documents', lead: 'No documents yet.' }) + '<div class="f-pair pa-first">' + Kit.fileDrop() + '<section><h2>Earlier years help too.</h2><p>Add the return and the papers of last year. The app then knows which papers are missing this year, and what changed.</p><p>You do not have to sort anything. The app finds type, year and person on each paper, and you confirm it.</p></section></div>';
      if (s === 'loading') return Form.head({ title: 'Documents' }) + '<div class="pa-rows" aria-busy="true">' + Kit.skeleton([0, 1, 2, 3, 4, 5, 6, 7, 8, 9].map(function () { return { h: 3.5 }; })) + '</div>' + busy('Loading the documents');
      if (s === 'error') return Form.head({ title: 'Documents', actions: up }) + Kit.errorPanel('The list cannot be shown.', 'Your documents are not affected. Try again. If it happens again, give the operator the number under “Details”.');
      if (s === 'no-match') F.docs = { year: ['1968'], type: ['salary'] }; else if (ctx.state !== 'ready') F.docs = {};
      chosen = s === 'selected' ? ['d07', 'd20'] : []; if (s === 'selected' || s === 'no-match') view = 'list';
      var list = s === 'waiting' ? D.uploads.filter(function (u) { return u.state === 'STORED'; }).concat([{ id: 'u6', name: 'TEST-Quittung.png', size: '0.2 MB', state: 'STORED' }]) : s === 'failed' ? [D.uploads[3], D.uploadBlocked].concat(D.uploads.slice(0, 1)) : D.uploads;
      return Form.head({ title: 'Documents', figure: Kit.bind('to-check', ''), figureText: 'values wait for your yes, on ' + Kit.plural(D.docsToCheck().length, 'paper'), actions: up + Kit.segmented('View', [{ value: 'list', label: 'As a list' }, { value: 'form', label: 'By place on the form' }], { value: view, act: 'pa-view' }) }) +
        inWork(s === 'waiting' || s === 'failed', list, s === 'waiting' ? '2 files wait. They continue while your vault is open.' : '') +
        '<div class="pa-docs">' + filterBar('docs') + filterButton('docs') + '<div id="pa-docs">' + docsBody() + '</div></div><div class="pa-sel" data-pa-sel hidden></div><div class="pa-upfix">' + b('Upload documents', { kind: 'primary', icon: 'add', panel: s === 'vault-full' ? 'pa-full' : 'upload', block: true }) + '</div>';
    },
    mount: function (el, ctx) { selBar(); if (ctx.state === 'upload') Mock.panel('upload'); if (ctx.state === 'vault-full') Mock.panel('pa-full'); }
  });

  /* ================================================================ P07 Split */
  var cuts = null, touched = false, GOES = { medical: 'h_own', donation: 'gift', premiums: 'prem_paid' };
  function sheet(p, big) { return Kit.thumb({ n: p.n, title: p.hint, issuer: p.issuer, empty: p.empty, label: 'Page ' + p.n + (p.empty ? ', empty' : ', ' + p.hint) }); }
  function splitBoard() {
    var g = D.splitGroups(cuts), ai = !touched && cuts.length;
    return '<ol class="pa-split" style="--n:' + D.split.pages.length + '">' + g.map(function (x, i) {
      var t = D.types[x.type], f = GOES[x.type], range = x.from === x.to ? 'page ' + x.from : 'pages ' + x.from + ' to ' + x.to;
      return '<li class="pa-g" style="--k:' + x.pages.length + '" aria-label="Document ' + (i + 1) + ', ' + range + '"><header><b class="k-fig" aria-hidden="true">' + (i + 1) + '</b><div><h2 lang="de">' + esc(t.de) + '</h2><p class="k-sm">' + range.charAt(0).toUpperCase() + range.slice(1) + '</p></div></header><div class="pa-pages">' + x.pages.map(function (p, j) {
        return '<button type="button" class="pa-page" data-act="pa-look" data-arg="' + p.n + '" data-key="pg-' + p.n + '" aria-label="Page ' + p.n + (p.empty ? ', empty' : ', ' + esc(p.hint)) + ', show large">' + sheet(p) + '<span aria-hidden="true">' + p.n + '</span></button>' + (j < x.pages.length - 1 ? cut(p.n, false) : '');
      }).join('') + '</div><footer class="k-sm">' + (f ? squares([f]) + '<span>Belongs to ' + de(D.field[f].de) + '</span>' : '') + '</footer></li>' + (i < g.length - 1 ? '<li class="pa-gap">' + cut(x.to, true) + '</li>' : '');
    }).join('') + '</ol><div class="pa-sfoot"><p>' + (ai ? Kit.machineMark('proposed') + ' ' : '') + (touched ? 'Changed by you. ' : '') + 'The type can be changed later on the page of each document. An empty page stays with the paper before it.</p><div class="k-row">' + b('Approve: ' + Kit.plural(g.length, 'document'), { kind: 'primary', icon: 'tick', act: 'pa-approve', arg: g.length, attrs: { 'data-key': 'approve' } }) + (cuts.length ? b('Do not split', { act: 'pa-nosplit', attrs: { 'data-key': 'nosplit' } }) : '') + '</div></div>';
  }
  function cut(n, on) { return '<button type="button" class="pa-cut" data-on="' + on + '" data-act="pa-cut" data-arg="' + n + '" data-key="cut-' + n + '">' + ic(on ? 'cross' : 'split') + '<span>' + (on ? 'Remove the cut' : 'Cut here') + '</span><span class="k-sr"> between page ' + n + ' and ' + (n + 1) + '</span></button>'; }
  function drawSplit(key) { $('[data-pa-split]').innerHTML = splitBoard(); $('[data-pa-count]').textContent = D.splitGroups(cuts).length; $('[data-pa-word]').textContent = D.splitGroups(cuts).length === 1 ? 'document in this scan' : 'documents in this scan'; var n = $('[data-key="' + key + '"]'); if (n) n.focus({ preventScroll: true }); Mock.announce(Kit.plural(D.splitGroups(cuts).length, 'document')); }
  Mock.action('pa-cut', function (el, n) { n = +n; cuts = cuts.indexOf(n) >= 0 ? cuts.filter(function (c) { return c !== n; }) : cuts.concat(n); touched = true; drawSplit('cut-' + n); });
  Mock.action('pa-nosplit', function () { cuts = []; touched = true; drawSplit('approve'); });
  Mock.action('pa-look', function (el, n) { n = +n; var p = D.split.pages[n - 1], all = D.split.pages.length; Mock.panel({ title: 'Page ' + n + ' of ' + all, body: '<div class="pa-look" data-wide data-single>' + sheet(p) + '</div>', foot: b('Previous', { icon: 'left', act: 'pa-look', arg: Math.max(1, n - 1), attrs: n > 1 ? {} : { 'aria-disabled': 'true' } }) + b('Next', { iconAfter: 'right', act: 'pa-look', arg: Math.min(all, n + 1), attrs: n < all ? {} : { 'aria-disabled': 'true' } }) }); });
  Mock.action('pa-approve', function (el, n) { Mock.go('#p05'); Mock.toast(+n === 1 ? '1 document was made. The values are read now.' : n + ' documents were made. The values are read now.', { icon: 'split' }); });
  document.addEventListener('keydown', function (e) {
    var b0 = e.target.closest && e.target.closest('.pa-split button'); if (!b0 || !/^Arrow/.test(e.key)) return; var l = [].slice.call(document.querySelectorAll('.pa-split button')), n = l[l.indexOf(b0) + (/Right|Down/.test(e.key) ? 1 : -1)]; e.preventDefault(); if (n) n.focus();
  });
  Mock.page('p07', {
    states: ['ready', 'no-proposal', 'one-page', 'decided', 'conflict', 'waiting', 'loading', 'error', 'locked'],
    locate: function (ctx) { if (/one-page|waiting|loading|error|no-proposal/.test(ctx.state)) return { text: 'The app reads the papers after your decision' }; return { fields: uniq(D.splitGroups().map(function (g) { return GOES[g.type]; })), text: 'These papers belong to 3 fields' }; },
    render: function (ctx) {
      var s = ctx.state, u = D.uploads[0], head = function (fig) { return '<header class="f-head pa-shead"><div><h1>Split this scan</h1><p class="f-lead">' + name(u.name) + ', ' + u.pages + ' pages. The original stays as it is.</p></div>' + (fig === undefined ? '' : '<p class="f-figure"><b class="k-fig" data-pa-count>' + fig + '</b><span data-pa-word>' + (fig === 1 ? 'document' : 'documents') + ' in this scan</span></p>') + '</header>'; };
      if (s === 'loading') return head() + '<ol class="pa-load" aria-busy="true">' + D.split.pages.map(function (p) { return '<li><b class="k-fig">' + p.n + '</b></li>'; }).join('') + '</ol>' + busy('Loading the pages');
      if (s === 'error') return head() + Kit.errorPanel('The pages cannot be shown.', 'The scan is safe. Try again.');
      if (s === 'waiting') return head() + '<section class="pa-wait"><h2>The proposal is not ready.</h2><p class="k-lg">' + Kit.jobState('RUNNING', { mins: 1 }) + '</p><p>The app looks for the first page of each paper. This page shows the proposal by itself. You can leave it.</p><div class="k-row">' + b('Set the cuts by hand', { kind: 'primary', href: '#p07-no-proposal/u1' }) + b('Back to the documents', { href: '#p05' }) + '</div></section>';
      if (s === 'one-page') return '<header class="f-head"><div><h1>Split this scan</h1></div></header>' + Kit.emptyState('A file with one page cannot be split.', 'TEST-Brief.pdf has one page.', b('Open the document', { kind: 'primary', href: '#p06/d28' }));
      cuts = s === 'no-proposal' ? [] : D.split.cuts.slice(); touched = s === 'decided';
      if (s === 'conflict') return head() + Kit.notice('danger', 'This cannot change any more.', 'A value of TEST-Spende.pdf is checked or used in a frozen return.', { actions: b('Open the document', { size: 's', href: '#p06/d10' }) + b('Back to the documents', { size: 's', kind: 'quiet', href: '#p05' }) });
      return (s === 'decided' ? Kit.notice('checked', 'You decided this on 01.04.1970.', 'You can change it as long as no value of these documents is checked.') : s === 'no-proposal' ? Kit.notice('info', 'There is no proposal for this scan.', 'It starts as one document. Set the cuts by hand.') : '') + head(D.splitGroups(cuts).length) + '<div data-pa-split>' + splitBoard() + '</div>' + Kit.disclosure('The pages of two papers are mixed', '<p>A cut can only separate pages that follow each other. Scan these papers again, one after the other.</p>');
    }
  });

  /* ================================================================ P08 Search */
  var q = 'betreuung', wait = 0;
  function results() { return D.search(q).filter(function (r) { return passes(r.doc, F.search); }); }
  var HINT = '<p class="pa-hint k-sm k-muted">Parts of words and ae for ä work. All words must be on the same page. Use quotes for an exact phrase.</p>', HELP = '<div class="pa-help"><p>Parts of words and <b>ae</b> for <b>ä</b> work. All words must be on the same page.</p><p>Use quotes for an exact phrase, for example <b>"TEST Bank"</b>.</p></div>';
  function hitsHtml(s) {
    var t = q.trim(); if (t.length < 2) return HELP;
    if (t.length > 199 || t.split(/\s+/).length > 10) return Kit.notice('danger', 'Use fewer words.', 'A search has max 10 words and 200 characters.');
    var r = results(), n = r.reduce(function (a, x) { return a + x.hits.length; }, 0), fields = Form.fieldsOfDocs(r.map(function (x) { return x.doc.id; })), waits = D.uploads.filter(function (u) { return upKind[u.state] === 'WORK'; }).length;
    if (!r.length) return '<section class="pa-none"><h2>Nothing found for this text.</h2><ul class="f-plain f-rows"><li><span>Use fewer words, or only the start of a word.</span></li>' + (active(F.search) ? '<li><span>Filters hide some documents.</span>' + b('Clear all', { size: 's', act: 'pa-fclear', arg: 'search' }) + '</li>' : '') + '<li><span>' + Kit.plural(waits, 'file') + (waits === 1 ? ' is' : ' are') + ' not read yet.</span>' + Kit.link('Show the files', '#p05') + '</li></ul></section>';
    return '<div class="pa-res"><section><p class="pa-hn" role="status"><b>' + Kit.plural(n, 'page') + '</b> in ' + Kit.plural(r.length, 'document') + '</p><ol class="pa-hits">' + r.map(function (x) {
      var d = x.doc; return '<li><div class="pa-hp">' + thumb(d.id, '#p06/' + d.id, { page: x.hits[0].page, hit: x.hits[0].value }) + '</div><div><h2><a href="#p06/' + d.id + '" data-hit="' + d.id + ':0">' + name(d.name) + '</a></h2><p class="k-sm k-muted">' + de(D.types[d.type].de) + ', ' + (d.year || 'year not known') + '</p>' + x.hits.slice(0, 3).map(function (h) { return '<p class="pa-snip"><a href="#p06/' + d.id + '" data-hit="' + d.id + ':' + x.hits.indexOf(h) + '">Page ' + h.page + '</a><span lang="de">' + Kit.mark(h.text, q) + '</span></p>'; }).join('') + (x.hits.length > 3 ? '<p class="k-sm">' + (x.hits.length - 3) + ' more pages</p>' : '') + '</div></li>';
    }).join('') + '</ol></section><aside class="f-stick"><h2>Where it is on the form</h2>' + (fields.length ? '<div class="pa-where">' + fields.map(function (f) { return Form.cell(f, { size: 1, place: false, notes: false }); }).join('') + '</div>' : '<p class="k-muted">These papers fill no field of 1970.</p>') + '</aside></div>';
  }
  // the places go with the click to P06. Any other way to a document opens it without marks
  document.addEventListener('click', function (e) { var a = e.target.closest && e.target.closest('a[href]'); if (!a) return; var h = a.closest('.pa-hits') && (a.getAttribute('data-hit') || a.getAttribute('href').split('/')[1] + ':0'); Form.hit = h ? { doc: h.split(':')[0], i: +h.split(':')[1], q: q.trim(), hits: results().filter(function (r) { return r.doc.id === h.split(':')[0]; })[0].hits } : null; }, true);
  function drawHits() { var x = $('#pa-hits'); if (!x) return; x.innerHTML = hitsHtml(); var l = $('[data-loc]'); if (l) l.innerHTML = Form.back(Mock.ctx); $('.pa-q').removeAttribute('data-busy'); Form.paint(); Mock.announce(q.trim().length < 2 ? '' : Kit.plural(results().length, 'result')); }
  Mock.action('pa-qclear', function () { clearTimeout(wait); q = ''; var i = $('#pa-q'); i.value = ''; drawHits(); i.focus(); });
  Mock.page('p08', {
    locate: function (ctx) { if (/empty|no-match|error|loading/.test(ctx.state) && ctx.state !== 'loading' || q.trim().length < 2) return { text: 'Found fields light up here' }; var f = Form.fieldsOfDocs(results().map(function (r) { return r.doc.id; })); return { fields: f, text: f.length ? 'These words are on papers of ' + Kit.plural(f.length, 'field') : 'No field has these words' }; },
    render: function (ctx) {
      var s = ctx.state, all = D.docs.reduce(function (a, d) { return a + d.pages; }, 0); if (s === 'empty') q = ''; else if (s === 'no-match') q = 'TEST-Regenschirm'; else if (q.length < 2 || q === 'TEST-Regenschirm') q = 'betreuung';
      if (s === 'empty' || s === 'no-match') F.search = {};
      return '<header class="pa-q"' + (s === 'loading' ? ' data-busy' : '') + '><h1><label for="pa-q">Search your papers</label></h1><div>' + ic('search') + '<input id="pa-q" type="search" maxlength="200" autocomplete="off" spellcheck="false" placeholder="A word" value="' + esc(q) + '"><span class="pa-qw">' + Kit.work() + '</span>' + Kit.iconButton('cross', 'Clear the text', { act: 'pa-qclear' }) + '</div>' + (s === 'empty' ? '' : HINT) + '</header>' +
        '<div class="pa-qf">' + filterBar('search') + filterButton('search') + '</div>' +
        (s === 'partial' ? Kit.notice('info', 'The index is built again: ' + (all - 9) + ' of ' + all + ' pages.', 'Some hits can be missing.', { icon: 'clock' }) : '') +
        (s === 'error' ? Kit.errorPanel('The search does not answer.', 'Your documents are not affected. Your text stays in the field. Try again.') : '<div id="pa-hits">' + hitsHtml() + '</div>');
    },
    mount: function (el, ctx) {
      var i = $('#pa-q', el), first = true;
      i.addEventListener('input', function () { $('.pa-q').setAttribute('data-busy', ''); clearTimeout(wait); wait = setTimeout(function () { q = i.value; drawHits(); }, 300); });
      i.addEventListener('keydown', function (e) { if (e.key === 'Enter') { clearTimeout(wait); q = i.value; drawHits(); } if (e.key === 'ArrowDown') { var h = $('.pa-hits h2 a'); if (h) { e.preventDefault(); h.focus(); } } });
      if (ctx.state !== 'error') setTimeout(function () { if (first && document.contains(i) && !$('dialog[open]')) i.focus({ preventScroll: true }); first = false; }, 0);
      return function () { clearTimeout(wait); };
    }
  });

  /* ================================================================ P09 Years */
  var extra = [], FROZEN = { checked: true };
  var frozenAt = {}; D.frozen.fields.forEach(function (f) { var g = D.guide.filter(function (x) { return x.de === f.de && Form.at[x.id]; })[0] || (f.de === 'Wertschriften und Guthaben' ? D.field.acc_total : null); if (g) frozenAt[g.id] = FROZEN; });
  // picture of the form of an earlier year. It does not follow the data of 1970
  function oldMini(on, label) { return '<span class="fm-mini" data-all role="img" aria-label="' + esc(label) + '">' + Form.ids.map(function (id) { var p = Form.at[id]; return '<i data-mf="" data-on data-s="' + (on ? (on[id] ? 'checked' : 'none') : 'ghost') + '" style="--c:' + p[0] + ';--w:' + p[1] + ';--r:' + p[2] + ';--h:' + p[3] + '"></i>'; }).join('') + '</span>'; }
  function yearRow(y) {
    var i = extra.indexOf(y) >= 0 ? { year: y, support: 'Archive only', docs: 0, toCheck: 0, missing: null } : D.yearInfo(y), full = i.support === 'Full', href = extra.indexOf(y) >= 0 ? '#p10-empty/' + y : Form.yearHref(y), n = Object.keys(frozenAt).length;
    var st = { DRAFT: 'Draft', READY: 'Ready', FROZEN: 'Filed on ' + i.filedOn }[i.filing], next = i.filing === 'FROZEN' ? Kit.link('Show the frozen copy', '#p14/z1') : i.filing ? Kit.link('Open the fill guide', '#p12/' + y) : Kit.link('Compare years', '#p15');
    var cell = function (label, v, h) { return '<div><dt>' + label + '</dt><dd>' + (v === null || v === undefined ? Kit.text(null) : h && v ? '<a href="' + h + '">' + v + '</a>' : v) + '</dd></div>'; };
    return '<li class="pa-year"><h2><a href="' + href + '">' + y + '</a></h2><a class="pa-ym" href="' + href + '" tabindex="-1" aria-hidden="true">' + (y === 1970 ? Form.mini() : oldMini(y === 1969 ? frozenAt : null, '')) + '</a><div class="pa-ys"><p><b>' + (st || 'Archive only') + '</b></p><p class="k-sm k-muted">' + (y === 1970 ? Kit.bind('fields-checked', '') + ' of ' + D.map().length + ' fields are checked by you' : i.filing === 'FROZEN' ? 'All ' + D.frozen.fields.length + ' fields of the copy were checked by you' : 'Read, searchable, for comparison') + '</p><p>' + next + '</p></div>' +
      '<dl>' + cell('Documents', i.docs, '#p05') + cell('Values to check', i.toCheck, i.toCheck ? '#p06/' + D.docsToCheck(y)[0].id : '') + cell('Missing papers', full ? i.missing : null, '#p11/' + y) + '</dl>' + Kit.menu('Actions for ' + y, [{ label: 'Open', icon: 'year', href: href }, { label: 'Compare years', icon: 'compare', href: '#p15' }, { label: 'Delete year', icon: 'delete', dialog: 'delete-year', arg: y, danger: true, line: true }]) + '</li>';
  }
  function addYear(v, no) { return { title: 'Add a year', body: '<p>A year is also added by itself when you confirm the year of a document.</p>' + Kit.yearInput('Year', { value: v || '', id: 'pa-year', placeholder: '1970', error: no || '' }) + (no && /return/.test(no) ? '<div class="pa-arch"><h3>Add it as archive</h3><p>The app reads the papers of this year, finds them and compares them. It makes no fill guide.</p>' + b('Add ' + v + ' as archive', { kind: 'primary', act: 'pa-archive', arg: v }) + '</div>' : ''), foot: b('Add the year', { kind: no && /return/.test(no) ? 'secondary' : 'primary', act: 'pa-addyear' }) + b('Cancel', { act: 'close-panel' }) }; }
  Mock.panelDef('pa-year', function () { return addYear(); });
  Mock.action('pa-addyear', function () {
    var v = $('#pa-year').value.trim(), have = D.years.some(function (y) { return String(y.year) === v; }) || extra.indexOf(+v) >= 0;
    Mock.panel(addYear(v, !/^\d{4}$/.test(v) || +v > 1970 ? 'Write a year with 4 digits, not later than 1970.' : have ? 'The year ' + v + ' is in your list already.' : 'The app cannot prepare a return for this year.')); $('#pa-year').focus();
  });
  Mock.action('pa-archive', function (el, y) { if (extra.indexOf(+y) < 0) extra.push(+y); Mock.go('#p09'); Mock.closePanel(); Mock.toast('The year ' + y + ' is added as archive.', { icon: 'year' }); });
  Mock.page('p09', {
    render: function (ctx) {
      var s = ctx.state, act = b('Add a year', { kind: 'primary', icon: 'plus', panel: 'pa-year' }) + b('Compare years', { icon: 'compare', href: '#p15' }), ys = D.years.map(function (y) { return y.year; }).concat(extra).sort(function (a, c) { return c - a; });
      if (s === 'empty') return Form.head({ title: 'Years' }) + '<section class="g-new"><div><h2>No year yet.</h2><p>A year is added when you confirm the year of a document, or you add it here.</p><div class="k-row pa-gap3">' + b('Add a year', { kind: 'primary', icon: 'plus', panel: 'pa-year' }) + b('Upload documents', { icon: 'add', panel: 'upload' }) + '</div></div>' + Form.mini(null, { ghost: true }) + '</section>';
      if (s === 'loading') return Form.head({ title: 'Years' }) + '<div aria-busy="true">' + Kit.skeleton([{ h: 9 }, { h: 9 }, { h: 9 }]) + '</div>' + busy('Loading the years');
      if (s === 'error') return Form.head({ title: 'Years' }) + Kit.errorPanel('The years cannot be shown.', 'Your documents are not affected. Try again.');
      return Form.head({ title: 'Years', actions: act }) + '<ol class="pa-years">' + ys.map(yearRow).join('') + '</ol><p class="k-sm k-muted">A year that only the machine read on a paper is not in this list. It appears when you confirm it.</p>';
    },
    mount: function (el, ctx) { if (ctx.state === 'not-supported') Mock.panel(addYear('1967', 'The app cannot prepare a return for this year.')); }
  });

  /* ================================================================ P11 Checklist: the holes in the form */
  function fieldsOfItem(i) { var f = Form.fieldsOfDocs(i.docs); Object.keys(Form.papersOf).forEach(function (k) { if (Form.papersOf[k].indexOf(i.id) >= 0 && f.indexOf(k) < 0) f.push(k); }); return f; }
  function who(i) { return i.person ? D.persons[i.person].name : i.issuer || ''; }
  function hole(i, y, before) {
    var f = fieldsOfItem(i), last = y === 1970 && before && i.before ? D.checklistItems[1969].filter(function (x) { return x.en === i.en && (x.person || x.issuer) === (i.person || i.issuer); })[0] : null;
    return '<li class="pa-holeb"><div class="pa-hb"><p class="k-st">' + Kit.dot('none') + 'Missing</p><h3 lang="de">' + esc(i.de) + '<small lang="en">' + esc(i.en) + (who(i) ? ', ' + esc(who(i)) : '') + '</small></h3>' + (f.length ? '<p class="k-sm">The field ' + f.map(function (x) { return '<button type="button" class="pa-tl" data-act="field" data-arg="' + x + '" lang="de">' + esc(D.field[x].de) + '</button>'; }).join(', ') + ' waits for it.</p>' : '') + (last ? '<p class="k-sm">Was here last year: ' + Kit.link(D.doc[last.docs[0]].name, '#p06/' + last.docs[0]) + '</p>' : '') + '<div class="k-row">' + b('Upload', { icon: 'add', panel: 'upload' }) + b('Not needed', { kind: 'quiet', act: 'not-needed', arg: i.id }) + '</div></div></li>';
  }
  function item(i, st, before) {
    var f = fieldsOfItem(i);
    return '<li class="pa-it">' + Kit.dot({ TO_CHECK: 'machine', PRESENT: 'ink', NOT_NEEDED: 'none' }[st]) + '<div><h3 lang="de">' + esc(i.de) + '</h3><p class="k-sm k-muted">' + esc(i.en) + (who(i) ? ', ' + esc(who(i)) : '') + (before && i.before ? '. Was here last year' : '') + '</p></div><div class="k-sm">' + (st === 'NOT_NEEDED' ? 'Not needed. Set by you.' : i.docs.map(function (d) { return '<a class="k-link" href="#p06/' + d + '">' + name(D.doc[d].name) + '</a>'; }).join('<br>')) + '</div><div class="pa-ita">' + (st === 'TO_CHECK' ? b('Check ' + Kit.plural(i.docs.reduce(function (n, d) { return n + D.unchecked(d).length; }, 0), 'value'), { size: 's', href: '#p06/' + i.docs[0] }) : st === 'NOT_NEEDED' ? b('Needed again', { kind: 'quiet', size: 's', act: 'needed', arg: i.id }) : f.length ? fillsText(f) : '') + '</div></li>';
  }
  Mock.page('p11', {
    states: ['ready', 'all-here', 'no-earlier-year', 'partial', 'loading', 'error', 'locked'],
    render: function (ctx) {
      var s = ctx.state, y = Form.yearOf(ctx), g = D.checklist(y), before = s !== 'no-earlier-year';
      if (s === 'loading') return Form.head({ title: 'Checklist' }) + '<div class="pa-holes" aria-busy="true">' + Kit.skeleton([{ h: 14 }]) + Kit.skeleton([{ h: 14 }]) + '</div>' + Kit.skeleton([{ h: 4 }, { h: 4 }, { h: 4 }]) + busy('Loading the checklist');
      if (s === 'error') return Form.head({ title: 'Checklist' }) + Kit.errorPanel('The checklist cannot be shown.', 'Your papers are not affected. Try again.');
      if (s === 'all-here') g = { MISSING: [], TO_CHECK: g.TO_CHECK, PRESENT: g.PRESENT, NOT_NEEDED: g.NOT_NEEDED.concat(g.MISSING) };
      var m = g.MISSING.length, here = g.TO_CHECK.length + g.PRESENT.length, dup = D.openDuplicates(y), wait = D.uploads.filter(function (u) { return upKind[u.state] === 'WORK'; }).length;
      return Form.head({ title: 'Checklist', lead: '<b>' + here + ' of ' + (here + m) + ' papers are here.</b>' + (before ? '' : ' This is the standard list. There is no earlier year to compare with.'), figure: m, figureText: m === 1 ? 'paper is missing' : 'papers are missing' }) +
        (s === 'partial' ? Kit.notice('info', wait + ' files are not read yet.', 'They can change this list.', { icon: 'clock', actions: Kit.link('Show the files', '#p05-waiting') }) : '') +
        (m ? '<ul class="pa-holes" aria-label="Missing">' + g.MISSING.map(function (i) { return hole(i, y, before); }).join('') + '</ul>' : '<section class="pa-all"><h2>All papers of the list are here.</h2>' + (y === 1970 ? '<p>' + (g.TO_CHECK.length ? 'Papers with values to check: ' + g.TO_CHECK.length + '. The fill guide shows which fields wait for them.' : 'You can type the amounts now.') + '</p>' + b('Open the fill guide', { kind: 'primary', href: '#p12/' + y, iconAfter: 'arrow' }) : b('Show the frozen copy', { kind: 'primary', href: '#p14/z1' })) + '</section>') +
        [['TO_CHECK', 'To check', 'The paper is here. The machine read it, and you say if it is right.'], ['PRESENT', 'Here', 'Nothing to do.' + (dup && y === 1970 ? ' ' + Kit.plural(dup, 'paper') + (dup === 1 ? ' is' : ' are') + ' not counted, because you must decide if ' + (dup === 1 ? 'it is a duplicate' : 'they are duplicates') + '. ' + Kit.link('Decide', '#p06/d13') : '')], ['NOT_NEEDED', 'Not needed', 'You said that these papers do not exist for you.']].map(function (x) { return g[x[0]].length ? Form.band(x[1] + ' ' + g[x[0]].length, '<ul class="pa-list">' + g[x[0]].map(function (i) { return item(i, x[0], before); }).join('') + '</ul>', { help: x[2] }) : ''; }).join('');
    }
  });

  /* ================================================================ P13 Attachments */
  function attList(y) {
    if (y === 1970) return D.attachments; return [['Lohnausweise', 'Salary certificates', ['d14', 'd15']], ['Steuerauszug', 'Bank tax statement', ['d19']], ['Bescheinigung Säule 3a', 'Pillar 3a certificate', ['d21']], ['Schuldenverzeichnis, Belege', 'Debt statement', ['d25']], ['Prämienübersichten', 'Insurance premiums', ['d22', 'd23']], ['Spendenbestätigung', 'Donation receipt', ['d24']]].map(function (x, i) { return { id: 'b' + i, de: x[0], en: x[1], need: i < 5, docs: x[2] }; });
  }
  function att(a) {
    return '<li class="pa-att"' + (a.docs.length ? '' : ' data-miss') + '><div class="pa-att-n"><h3 lang="de">' + esc(a.de) + '</h3><p class="k-sm k-muted">' + esc(a.en) + (a.note ? '. ' + esc(a.note) : '') + '</p><p class="k-st">' + (a.docs.length ? Kit.dot('ink') + 'Here' : Kit.dot('none') + 'Missing') + '</p></div>' + (a.docs.length ? '<ul>' + a.docs.map(function (d) { d = D.doc[d]; return '<li>' + thumb(d.id, '#p06/' + d.id) + '<div><p><a class="k-link" href="#p06/' + d.id + '">' + name(d.name) + '</a></p><p class="k-sm k-muted">' + Kit.plural(d.pages, 'page') + ', ' + esc(d.size) + '</p>' + b('Download original', { size: 's', kind: 'quiet', icon: 'download', act: 'download', arg: d.name, attrs: { 'aria-label': 'Download original ' + d.name } }) + '</div></li>'; }).join('') + '</ul>' : '<div class="k-row">' + b('Upload', { kind: 'primary', icon: 'add', panel: 'upload' }) + Kit.link('Look at the checklist', '#p11/1970') + '</div>') + '</li>';
  }
  Mock.page('p13', {
    render: function (ctx) {
      var s = ctx.state, y = Form.yearOf(ctx), l = attList(y), miss = l.filter(function (a) { return a.need && !a.docs.length; }), need = l.filter(function (a) { return a.need && a.docs.length; }), opt = l.filter(function (a) { return !a.need; });
      var law = 'Hand in the original files. The app does not send anything. ZHprivateTax decides which papers it needs.';
      if (s === 'loading') return Form.head({ title: 'Attachments' }) + '<div aria-busy="true">' + Kit.skeleton([{ h: 8 }, { h: 8 }, { h: 8 }]) + '</div>' + busy('Loading the attachments');
      if (s === 'error') return Form.head({ title: 'Attachments' }) + Kit.errorPanel('The attachments cannot be shown.', 'Your papers are not affected. Try again.');
      if (s === 'empty') return Form.head({ title: 'Attachments', lead: law }) + Kit.emptyState('No attachment is needed.', 'No field of this return asks for a paper. Keep the originals in your vault.', b('Back to the fill guide', { kind: 'primary', href: '#p12/' + y }));
      return Form.head({ title: 'Attachments', lead: law, figure: miss.length + need.length ? need.length + '<span class="pa-of">/' + (need.length + miss.length) + '</span>' : 0, figureText: 'needed papers are here' }) +
        (miss.length ? '<section class="pa-need"><h2>Still missing</h2><ul>' + miss.map(att).join('') + '</ul></section>' : '') + Form.band('Needed', '<ul class="pa-atts">' + need.map(att).join('') + '</ul>', { help: 'The canton asks for these papers.' }) + (opt.length ? Form.band('Optional', '<ul class="pa-atts">' + opt.map(att).join('') + '</ul>', { help: 'Hand them in if ZHprivateTax asks for them.' }) : '') +
        (y === 1970 ? Form.band('Lists', D.attachmentLists.map(function (t) { return '<section class="pa-wp"><header><div><h3 lang="de">' + esc(t.de) + '</h3><p class="k-sm k-muted">' + esc(t.en) + '. Working paper.</p></div>' + b('Print', { size: 's', icon: 'print', act: 'print', attrs: { 'aria-label': 'Print ' + t.en } }) + '</header>' + Kit.table({ caption: t.en, cols: [{ label: 'Date' }, { label: 'Receiver' }, { label: 'Document' }, { label: 'Amount, CHF', r: true }], rows: t.rows.map(function (r) { return { cells: [Kit.date(r.date), esc(r.to), Kit.link(D.doc[r.doc].name, '#p06/' + r.doc), Kit.money(r.amount)] }; }), foot: ['Total', '', '', Kit.money(t.rows.reduce(function (n, r) { return n + r.amount; }, 0))] }) + '</section>'; }).join(''), { help: 'The form asks for these lists. The app makes them from your values. Values that are not checked are in them too.' }) : '');
    }
  });

  /* ================================================================ P14 Frozen return: the full form */
  var Z = D.frozen, GONE = 'd24';
  // place of the 16 fields: [index, column, width, row, height]
  var ZG = [
    { g: 'income', de: 'Einkünfte', en: 'Income', at: [1, 7], sum: 3, c: [[0, 1, 4, 1, 2], [1, 5, 3, 1, 2], [2, 1, 3, 3, 1], [3, 4, 4, 3, 1]] },
    { g: 'assets', de: 'Vermögen', en: 'Assets', at: [8, 5], sum: 15, c: [[13, 1, 5, 1, 1], [14, 1, 5, 2, 1], [15, 1, 5, 3, 1]] },
    { g: 'deductions', de: 'Abzüge', en: 'Deductions', at: [1, 12], sum: 9, c: [[4, 1, 3, 1, 1], [5, 4, 3, 1, 1], [6, 7, 3, 1, 1], [7, 10, 3, 1, 1], [8, 1, 3, 2, 1], [9, 4, 9, 2, 1]] },
    { g: 'result', de: 'Einkommen', en: 'Income calculation', at: [1, 12], sum: 12, c: [[10, 1, 4, 1, 1], [11, 1, 4, 2, 2], [12, 5, 8, 1, 3]] }
  ];
  function zCell(c, gone) { var f = Z.fields[c[0]]; return '<button type="button" class="fm-c' + (f.total ? ' fm-total' : '') + '" data-h="' + c[4] + '" data-s="checked" data-act="pa-frozen" data-arg="' + c[0] + '" style="--c:' + c[1] + ';--w:' + c[2] + ';--r:' + c[3] + ';--h:' + c[4] + '"><span class="fm-pat" aria-hidden="true">' + ic('tick') + '</span><span class="fm-n" lang="de">' + (f.no ? '<i>' + f.no + '</i> ' : '') + '<b>' + esc(f.de) + '</b><small lang="en">' + esc(f.en) + '</small></span><span class="fm-a">' + Kit.money(f.amount) + '</span><span class="fm-s">' + (gone && f.doc === GONE ? 'Checked. Document deleted' : 'Checked by you') + '</span><span class="k-notch" aria-hidden="true"><span class="k-src"></span></span></button>'; }
  Mock.panelDef('pa-frozen', function (n) {
    var f = Z.fields[+n], gone = Mock.ctx.state === 'doc-deleted' && f.doc === GONE, t = D.sourceText(f.source, f.page);
    return { title: 'Frozen field', body: '<div class="pa-zf" data-wide data-single><div>' + '<div class="fm-c" data-h="3" data-s="checked"><span class="fm-pat" aria-hidden="true">' + ic('tick') + '</span><span class="fm-n" lang="de"><b>' + esc(f.de) + '</b><small lang="en">' + esc(f.en) + '</small></span><span class="fm-a">' + Kit.money(f.amount) + '</span><span class="fm-s">Checked by you, frozen on ' + esc(Z.frozenAt) + '</span></div>' +
      '<section><h3>' + (f.sum ? 'Calculation' : 'From the paper') + '</h3>' + (f.sum ? '<p class="pa-sum">' + esc(f.sum) + ' = <b>' + D.fmt(f.amount) + '</b></p>' : gone ? Kit.notice('info', 'The document was deleted.', 'The value stays in this copy.', { icon: 'document' }) : '<div class="pa-zd">' + thumb(f.doc, '#p06/' + f.doc) + '<p><a class="k-link" href="#p06/' + f.doc + '">' + name(D.doc[f.doc].name) + '</a><br><span class="k-sm k-muted">' + esc(D.doc[f.doc].issuer) + '</span></p></div>') + '</section><section><h3>Official source of that day</h3>' + Kit.citationCard({ n: 1, source: f.source, page: f.page, quote: t[2] }) + '</section><p class="k-sm k-muted">This field cannot be changed.</p></div></div>' };
  });
  Mock.action('pa-frozen', function (el, n) { Mock.panel('pa-frozen', n); });
  Mock.page('p14', {
    states: ['ready', 'differs', 'doc-deleted', 'loading', 'error', 'locked'],
    locate: function () { return { text: 'You are in the copy of 1969' }; },
    bar: function (ctx) { return /loading|error/.test(ctx.state) ? '' : Kit.notice('info', 'Frozen copy, filed on ' + Z.filedOn + '.', 'It never changes.', { bar: true, icon: 'frozen', actions: Kit.link('Show the live data of 1969', '#p10-frozen/1969') }); },
    render: function (ctx) {
      var s = ctx.state, gone = s === 'doc-deleted', x = Z.differs[0], paper = D.doc[Z.filedDoc];
      if (s === 'loading') return '<header class="pa-zh"><h1><span class="k-sr">Frozen return </span>1969</h1></header><div class="pa-zload">' + Form.map({ ghost: true }) + '</div>' + busy('Loading the frozen copy');
      if (s === 'error') return '<header class="pa-zh"><h1><span class="k-sr">Frozen return </span>1969</h1></header>' + Kit.errorPanel('The frozen copy cannot be shown.', 'It is still stored and did not change. Try again.');
      return '<header class="pa-zh"><h1><span class="k-sr">Frozen return </span>1969</h1><div><dl class="pa-zm"><div><dt>Receipt</dt><dd>' + Kit.link(D.doc[Z.receipt].name, '#p06/' + Z.receipt) + '</dd></div><div><dt>Frozen at</dt><dd>' + esc(Z.frozenAt) + '</dd></div><div><dt>Version of the pack</dt><dd>' + esc(Z.pack) + '</dd></div></dl>' + Kit.menu('Actions for this copy', [{ label: 'Compare years', icon: 'compare', href: '#p15' }, { label: 'Delete this frozen copy', icon: 'delete', dialog: 'delete-frozen', danger: true, line: true }], { text: true }) + '</div></header>' +
        (gone ? Kit.notice('info', D.doc[GONE].name + ' was deleted.', 'The value stays in this copy.', { icon: 'document' }) : '') +
        '<section class="pa-paper" data-bad="' + (s === 'differs') + '"><div><h2>' + (s === 'differs' ? '1 amount differs from the filed paper.' : 'The copy is equal to the filed paper.') + '</h2><p>The app compared it with ' + Kit.link(paper.name, '#p06/' + paper.id) + '.</p></div>' + (s === 'differs' ? Kit.table({ caption: 'Amounts that differ', cols: [{ label: 'Field' }, { label: 'This copy, CHF', r: true }, { label: 'Filed paper, CHF', r: true }], rows: [{ cells: [de(x.de), Kit.money(x.copy), Kit.money(x.paper)] }] }) : '<p class="pa-eq"><b class="k-fig">0</b><span>of ' + paper.values.length + ' totals differ</span></p>') + '</section>' +
        '<div class="fm">' + ZG.map(function (g, i) { return '<section class="fm-g" data-g="' + g.g + '"' + (i === 0 ? ' data-open' : '') + ' style="--gc:' + g.at[0] + ';--gw:' + g.at[1] + '"><header class="fm-gh"><h2 lang="de">' + g.de + '<small lang="en">' + g.en + '</small></h2><span class="fm-gsum" aria-hidden="true">' + Kit.money(Z.fields[g.sum].amount) + '</span><span class="fm-strip" aria-hidden="true">' + g.c.map(function () { return '<i data-mf="" data-on data-s="checked"></i>'; }).join('') + '</span><button type="button" class="fm-tog" data-act="group" data-arg="' + g.g + '" aria-expanded="' + (i === 0) + '" aria-label="' + g.en + ', show the fields">' + ic('down') + '</button></header><div class="fm-cells">' + g.c.map(function (c) { return zCell(c, gone); }).join('') + '</div></section>'; }).join('') + '</div><p class="h-law">This is not a tax calculation. You said that this return was filed. The app cannot prove it.</p>';
    }
  });

  /* ================================================================ P15 Compare years */
  var pick = [1969, 1970], pair = '1969:1970';
  function change(c) { if (c.change === undefined) return ''; return '<span class="pa-ch">' + (c.change === 0 ? 'No change' : (c.change > 0 ? '+' : '−') + D.fmt(Math.abs(c.change)) + (c.percent === null ? '' : ' (' + (c.change > 0 ? '+' : '−') + Math.abs(c.percent) + '%)')) + (c.large ? '<b>' + ic('alert', { size: 's' }) + 'Large change</b>' : '') + '</span>'; }
  function cmp(years, cls) {
    var rows = D.compare(years), top = Math.max.apply(null, rows.map(function (r) { return Math.max.apply(null, r.cells.map(function (c) { return c.amount || 0; })); })) || 1, last = '';
    return '<div class="pa-cmpw ' + cls + '"><table class="pa-cmp" style="--y:' + years.length + '"><caption class="k-sr">Comparison of ' + years.join(', ') + '. Amounts in CHF</caption><thead><tr><td></td>' + years.map(function (y) { var o = D.overview(y).reduce(function (n, s) { return n + s.open; }, 0); return '<th scope="col"><a href="' + (y === 1970 ? '#p10/1970' : Form.yearHref(y)) + '">' + y + '</a><small>' + (y === 1968 ? 'From the filed return' : o ? Kit.plural(o, 'value') + ' not checked, not counted' : 'All values are checked') + '</small></th>'; }).join('') + '</tr></thead><tbody>' + rows.map(function (r) {
      var g = r.group !== last ? '<tr class="pa-cg"><th colspan="' + (years.length + 1) + '" scope="colgroup">' + esc(r.group) + '</th></tr>' : ''; last = r.group;
      return g + '<tr' + (r.cells.some(function (c) { return c.large; }) ? ' data-large' : '') + '><th scope="row">' + esc(r.en) + '<small lang="de">' + esc(r.de) + '</small></th>' + r.cells.map(function (c) { return '<td><span class="pa-am">' + Kit.money(c.amount) + '</span><span class="pa-bar" aria-hidden="true"><i style="--w:' + 100 * (c.amount || 0) / top + '%"></i></span><small>' + (c.amount === null ? (c.open ? Kit.plural(c.open, 'value') + ' to check' : 'No paper') : c.origin) + '</small>' + change(c) + '</td>'; }).join('') + '</tr>';
    }).join('') + '</tbody></table></div>';
  }
  function cmpBody() { var y = pick.slice().sort(); return y.length < 2 ? Kit.emptyState('Choose at least 2 years.', 'A comparison needs an earlier and a later year.') : cmp(y, 'pa-wideonly') + cmp(pair.split(':').map(Number), 'pa-phoneonly'); }
  Mock.action('pa-pick', function (el, y) { y = +y; pick = el.checked ? pick.concat(y) : pick.filter(function (x) { return x !== y; }); $('#pa-cmp').innerHTML = cmpBody(); Mock.announce(pick.slice().sort().join(', ') + ' are compared'); });
  Mock.action('pa-pair', function (el) { pair = el.value; $('#pa-cmp').innerHTML = cmpBody(); });
  Mock.page('p15', {
    locate: function () { return {}; },
    render: function (ctx) {
      var s = ctx.state, law = 'Only checked values are counted. This is not a tax calculation.';
      if (s === 'empty') return Form.head({ title: 'Compare years' }) + '<section class="g-new"><div><h2>Add an earlier year to compare.</h2><p>Upload the papers or the filed return of last year. Then you see what changed, amount by amount.</p><div class="k-row pa-gap3">' + b('Upload documents', { kind: 'primary', icon: 'add', panel: 'upload' }) + b('Add a year', { icon: 'plus', panel: 'pa-year' }) + '</div></div>' + Form.mini(null, { ghost: true }) + '</section>';
      if (s === 'loading') return Form.head({ title: 'Compare years', lead: law }) + '<div aria-busy="true">' + Kit.skeleton([{ h: 6 }, { h: 4 }, { h: 4 }, { h: 4 }, { h: 4 }]) + '</div>' + busy('Comparing');
      if (s === 'error') return Form.head({ title: 'Compare years', lead: law }) + Kit.errorPanel('The comparison cannot be shown.', 'Your values are not affected. Try again.');
      return Form.head({ title: 'Compare years', lead: law }) + '<div class="pa-pick"><fieldset><legend class="k-lb">Years, 2 to 5</legend>' + D.years.map(function (y) { return y.year; }).sort().map(function (y) { return Kit.checkbox(String(y), { pick: true, checked: pick.indexOf(y) >= 0, act: 'pa-pick', arg: y }); }).join('') + '</fieldset><div class="pa-pair">' + Kit.select('Compare', [{ value: '1969:1970', label: '1969 with 1970' }, { value: '1968:1969', label: '1968 with 1969' }, { value: '1968:1970', label: '1968 with 1970' }], { value: pair, act: 'pa-pair' }) + '</div>' + b('Analyse 1970 with 1969', { icon: 'analyst', href: '#p16-year' }) + '</div><div id="pa-cmp">' + cmpBody() + '</div>';
    }
  });
})();
