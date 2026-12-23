/* The Desk, pages of builder A: P01, P02, P05, P07, P08, P09, P11, P13, P14, P15. Read DESIGN.md first. */
(function () {
  'use strict';
  var E = Kit.esc, ic = Kit.icon, B = Kit.button, M = Kit.money, plural = Kit.plural;
  function when(d) { var p = String(d).split(/[., :]+/); return p[2] + p[1] + p[0]; }
  function has(l, x) { return l.indexOf(x) >= 0; }
  function short(name) { return name.replace(/\.\w+$/, ''); }
  function more(id, list) { var s = D.pages[id].states.slice(); list.forEach(function (x) { if (!has(s, x)) s.push(x); }); return s; }

  // true only for the first drawing after a change of the address, not after Mock.refresh()
  var entered = '';
  function enter(ctx) { var k = ctx.id + '-' + ctx.state; if (entered === k) return false; entered = k; return true; }
  window.addEventListener('hashchange', function () { entered = ''; });

  // choose a row: on a narrow screen the right part takes the place of the table
  function reveal(pane) {
    var hidden = !Desk.visible(pane); if (hidden) Desk.show(document.querySelector('.v1-panes').getAttribute('data-panes'), pane);
    Mock.refresh(); if (hidden) { var h = document.querySelector('[data-pane="' + pane + '"] h2'); if (h) h.focus({ preventScroll: true }); if (!matchMedia('(min-width:40rem)').matches) window.scrollTo(0, 0); }
  }
  // a narrow table is drawn as a grid: the roles keep it a table for a screen reader
  function roles(h) { return h.replace(/<table /g, '<table role="table" ').replace(/<(thead|tbody)>/g, '<$1 role="rowgroup">').replace(/<tr(?=[ >])/g, '<tr role="row"').replace(/<td(?=[ >])/g, '<td role="cell"').replace(/<th scope="row(group)?"/g, '<th role="rowheader" scope="row$1"').replace(/<th scope="col"/g, '<th role="columnheader" scope="col"'); }
  function typing(ev) { return /^(INPUT|TEXTAREA|SELECT)$/.test(ev.target.tagName) && ev.target.type !== 'checkbox' || document.querySelector('dialog[open],[data-panel-open]') || ev.ctrlKey || ev.metaKey || ev.altKey; }

  /* ================================================================ P01 Welcome ================================================================ */
  // Own frame: the first Tab after the skip link must be "Log in", so all other tools are in the footer.
  Mock.shell({ 'a-welcome': function () {
    return '<a class="k-skip" href="#main">Skip to the content</a><div class="v1-pub a-wlf"><header><span class="v1-logo">' + Kit.logo('lockup') + '</span></header><main id="main" tabindex="-1" data-slot></main>' +
      '<footer class="a-wl-foot">' + Kit.segmented('Language', [{ value: 'en', label: 'English' }, { value: 'de', label: 'Deutsch' }], { value: 'en', act: 'v1-lang' }) + Kit.segmented('Theme', [{ value: 'light', label: 'Light' }, { value: 'dark', label: 'Dark' }, { value: 'system', label: 'System' }], { value: Mock.theme || 'system', act: 'theme' }) + '<span>' + Kit.link('Privacy', '#p31') + '</span><span class="k-muted">Version ' + E(D.version) + '</span></footer></div>';
  } });
  Mock.page('p01', {
    layout: 'a-welcome',
    render: function (ctx) {
      var s = ctx.state, down = s === 'error', msg = { 'logged-out': ['info', 'You are logged out.', 'Your vault is locked.'], 'login-ended': ['info', 'Your login ended.', 'Log in again to continue. Your documents are not affected.'], deleted: ['info', 'Your account is deleted.', 'Your documents and keys are deleted. Backups keep locked copies for max 35 days.'], error: ['danger', 'The login service does not answer.', 'Your documents are not affected.'] }[s];
      var pt = function (t, x, l) { return '<li><h2>' + E(t) + '</h2><p>' + E(x) + (l ? ' ' + l : '') + '</p></li>'; };
      return '<div class="a-wl"><section class="a-wl-t"><h1>Keep your documents locked with your own key, find them, and prepare your tax return.</h1>' + (msg ? Kit.notice(msg[0], msg[1], msg[2]) : '') +
        '<div class="a-wl-go">' + (down ? B('Try again', { kind: 'primary', href: '#p01' }) : B('Log in', { kind: 'primary', href: '#p03' })) + '<p>You need an account. Accounts are made by the operator.</p></div></section>' +
        '<div class="a-wl-art" aria-hidden="true" inert><div class="a-wl-paper">' + Kit.paper('d02', { active: 'd02.net' }) + '</div><div class="a-wl-field">' + Kit.valueField('d02.net') + '</div></div>' +
        '<ul class="a-wl-pts">' + pt('Copied data stays closed', 'If someone copies our database, file storage or backups, they cannot open your documents, even with our server passwords.', Kit.link('What they can see', '#p31')) + pt('We store no key that opens your vault', 'If you lose all your keys, we cannot help.') + pt('Open only while you work', D.promises.session) + '</ul></div>';
    }
  });

  /* ================================================================ P02 First run ================================================================ */
  var STEPS = ['Privacy', 'Device', 'Passkey', 'Recovery key', 'Check', 'Warning'];
  var su = { dev: 0, name: 'TEST computer', pk: 0, shown: false, ok: false, at: 0 };
  function rowsOf(list) { return '<ul class="a-chk">' + list.map(function (x) { return '<li data-s="' + x[0] + '"><i aria-hidden="true">' + (x[0] === 'done' ? ic('tick', { size: 's' }) : x[0] === 'now' ? Kit.work() : x[3] || '') + '</i><div><b>' + E(x[1]) + '</b><span>' + E(x[2]) + '</span></div></li>'; }).join('') + '</ul>'; }
  function setup(n, s) {
    var next = function (label, o) { return B(label, Object.assign({ kind: 'primary', data: { key: 'go' } }, o)); }, r = {};
    if (n === 1) {
      r = { t: 'What happens with your papers', help: ['For this set-up you need', ['This device. It will keep your passkey.', 'A printer, or a pen and paper, for the recovery key.']], b: Desk.facts([
        ['What is stored', 'Your files, their text, the values and your questions. All of this is locked with your key.'], ['Where', 'On servers in TEST Country.'],
        ['What a thief of the database sees', 'How many files you have, about how large they are, and when you used the app. Not what is in them.'], ['What an AI provider gets', 'Nothing before you agree. Then the text of the papers that you chose. The app shows the provider, its country and its storage rules first.']]) + '<p>' + Kit.link('Read the full privacy page', '#p31') + '</p>', go: next('I have read this', { href: '#p02-step2' }) };
    }
    if (n === 2) {
      var no = s === 'no-prf', st = function (i) { return no ? 'done' : su.dev > i ? 'done' : su.dev === i ? 'now' : 'open'; };
      r = { t: no ? 'This device or browser cannot keep a vault key.' : 'We check if this device can keep your key', help: ['What the app looks for', ['A passkey can give the app a secret value. This value opens your vault. Not each browser can do this.']],
        b: no ? Kit.notice('warning', 'No key is stored. No data is lost.', 'Your account stays as it is.') + '<h3>What you can do</h3>' + rowsOf([['open', 'Use another browser', 'On this device, with the newest version.', '1'], ['open', 'Use another device', 'For example your phone.', '2'], ['open', 'Use a password manager that supports it', 'It keeps the passkey for you.', '3']])
          : rowsOf([[st(0), 'This browser can use passkeys', su.dev > 0 ? 'Yes' : 'Checking'], [st(1), 'This device has a screen lock', su.dev > 1 ? 'Yes' : su.dev === 1 ? 'Checking' : ''], [su.dev > 2 ? 'later' : st(2), 'The passkey can give the secret value', su.dev > 2 ? 'We will see it in the next step' : su.dev === 2 ? 'Checking' : '', '?']]),
        go: no ? next('Check again', { href: '#p02-step2' }) : su.dev > 2 ? next('Continue', { href: '#p02-step3' }) : next('Checking...', { busy: true }) };
    }
    if (n === 3) {
      var p = su.pk, bad = s === 'cancelled' || s === 'test-failed', sp = function (i) { return p > i ? 'done' : p === i ? 'now' : 'open'; };
      r = { t: p > 3 ? 'Your passkey works' : 'Make the passkey that opens your vault', help: ['Good to know', ['This is another passkey than the one for the login. Its name is “Vault key”.', 'A hardware key in Safari: this browser has a known fault with hardware keys. Use another browser for this key.']],
        b: (s === 'cancelled' && !p ? Kit.notice('warning', 'You stopped the passkey window.', 'Nothing was saved.') : s === 'test-failed' && !p ? Kit.notice('danger', 'The key did not open the vault.', 'It is not used. Make a new passkey.') : '') + '<p>Your device will ask you three times: once to make the passkey and twice to test it.</p>' + (p ? '' : Kit.input('Name of this device', { value: su.name, id: 'a-dev', attrs: { maxlength: 200 }, hint: 'You see this name in the list of your keys.' })) +
          rowsOf([[sp(1), 'Make the passkey', p > 1 ? 'Made' : p === 1 ? 'Your device asks now' : 'First question of your device', '1'], [sp(2), 'Lock the vault with it', p > 2 ? 'Locked' : p === 2 ? 'Your device asks now' : 'Second question', '2'], [sp(3), 'Open the vault with it', p > 3 ? 'Opened. The passkey is tested.' : p === 3 ? 'Your device asks now' : 'Third question', '3']]) +
          (p > 3 ? Kit.notice('info', 'This passkey is stored in your cloud account.', 'Protect this account well.') : ''),
        go: p > 3 ? next('Continue', { href: '#p02-step4' }) : p ? next('Waiting for your device...', { busy: true }) : next(bad ? 'Try again' : 'Make passkey', { icon: 'passkey', act: 'a-pk' }) };
    }
    if (n === 4) r = s === 'continue' || s === 'session-ended' ? { t: 'Continue with your set-up', help: ['Why a new recovery key?', ['The app never shows a recovery key a second time. A key that you did not test is thrown away.']],
      b: Kit.notice('info', s === 'continue' ? 'Your passkey is tested and stays.' : 'Your session ended for safety.', s === 'continue' ? 'Unlock with it. Then the app makes a new recovery key.' : 'Unlock with your new passkey to continue.') + Kit.disclosure('This passkey is lost', '<div class="k-stack"><p>Start again deletes the empty vault and makes a new one. No document is lost, because the vault is empty.</p><div>' + B('Start again', { act: 'a-restart' }) + '</div></div>'), go: next('Unlock with passkey', { icon: 'passkey', act: 'a-resume' }) }
      : { t: su.shown ? 'Print this key now' : 'Your recovery key opens the vault without this device', help: ['Paper is better', ['Do not take a photo and do not send it by email.', 'Save as PDF is possible in the print window. Then the file opens your vault. Paper is better.', 'No printer? Write the key by hand. It has 36 characters.']],
        b: su.shown ? '<p><b>The app shows this key only now.</b></p>' + Kit.recoverySheet() + '<details class="k-dis a-qr"><summary>' + ic('right') + '<span>Show code</span></summary><div>' + Kit.qr() + '</div></details>' : '<p>You need it if your device is lost or broken. The app shows it one time. Be alone in front of the screen.</p><div class="a-hid">' + ic('paperkey', { size: 'l' }) + '<p>Key no. 1 is ready and hidden.</p>' + B('Show my recovery key', { kind: 'primary', act: 'a-show' }) + '</div>',
        go: su.shown ? next('I have the key on paper', { href: '#p02-step5' }) + B('Print', { icon: 'print', act: 'print' }) : '' };
    if (n === 5) r = { t: 'Type the key from the paper', help: ['Typing', ['O is read as 0. I and L are read as 1.', 'Spaces and hyphens are ignored. You can paste the full key.', 'Mock-up: type TEST in each field.']], b: '<p>The key is hidden now. This check proves that your paper is right.</p><form id="a-rk" data-act="a-rk">' + Kit.recoveryInput() + '<div data-a-er role="alert"></div></form>',
      go: B('Check the key', { kind: 'primary', submit: true, attrs: { form: 'a-rk' } }) + B('Scan the code with the camera', { icon: 'photo', toast: 'The camera would open here.' }) + B('Make a new key', { kind: 'quiet', act: 'a-newkey' }) };
    if (n === 6) r = { t: D.promises.lost, big: true, help: ['Your two keys', ['Passkey on ' + su.name + ', tested.', 'Recovery key no. 1 on paper, tested.']], b: Kit.input('Where do you keep the paper?', { id: 'a-where', hint: 'Only a help for you. Nothing is stored.' }) + Kit.checkbox('I understand this', { checked: su.ok, act: 'a-ok', id: 'a-ok' }), go: next('Open my vault', su.ok ? { href: '#p04-empty', toast: 'Your vault is open.' } : { off: 'Tick “I understand this” first.' }) };
    return r;
  }
  Mock.page('p02', {
    layout: 'public', states: more('p02', ['session-ended']),
    render: function (ctx) {
      var s = ctx.state, n = { 'no-prf': 2, cancelled: 3, 'test-failed': 3, 'continue': 4, 'session-ended': 4 }[s] || +(/^step(\d)$/.exec(s) || [0, 1])[1];
      if (enter(ctx)) { if (n === 2) su.dev = 0; if (n === 3) su.pk = 0; if (n === 4) su.shown = false; if (n === 6) su.ok = false; }
      var r = s === 'error' ? { t: STEPS[0], b: Kit.errorPanel('This step cannot be shown.', 'Nothing was saved in this step. Try again.'), go: '' } : s === 'loading' ? { t: STEPS[0], b: '<div aria-busy="true">' + Desk.skeleton(5, 3) + '</div>', go: '' } : setup(n, s);
      return '<div class="a-su"><div class="a-su-l"><h1>Set up your vault</h1><p class="a-su-n">Step ' + n + ' of 6<span>: ' + STEPS[n - 1] + '</span></p><div class="a-su-dots" aria-hidden="true">' + STEPS.map(function (x, i) { return '<i data-s="' + (i + 1 < n ? 'done' : i + 1 === n ? 'now' : '') + '"></i>'; }).join('') + '</div>' + Kit.stepper(STEPS, n, { vertical: true }) + '<div class="a-su-later">' + B('Stop and continue later', { kind: 'quiet', size: 's', href: '#p01-logged-out', toast: 'You can continue the set-up after the next login.' }) + '</div></div>' +
        '<section class="a-su-m" aria-label="Step ' + n + ' of 6"><div class="a-su-b' + (r.big ? ' a-su-big' : '') + '"><h2 tabindex="-1" id="a-su-h">' + E(r.t) + '</h2>' + r.b + '</div>' + (r.go ? '<footer class="a-su-go">' + r.go + '</footer>' : '') + '</section>' +
        (r.help ? '<aside class="a-su-h"><h2>' + E(r.help[0]) + '</h2><ul>' + r.help[1].map(function (x) { return '<li>' + E(x) + '</li>'; }).join('') + '</ul></aside>' : '') + '</div>';
    },
    mount: function (el, ctx) {
      var n = +(/^step(\d)$/.exec(ctx.state) || [0, 0])[1], t;
      if (su.at && su.at !== ctx.state) { setTimeout(function () { var h = document.getElementById('a-su-h'); if (h) h.focus({ preventScroll: true }); }, 0); if (n) Mock.announce('Step ' + n + ' of 6: ' + STEPS[n - 1]); }
      su.at = ctx.state;
      if (n === 2 && su.dev < 3) t = setTimeout(function () { su.dev++; Mock.refresh(); }, 600);
      if (el.querySelector('[aria-busy=true]') && su.pk > 0 && su.pk < 4) t = setTimeout(function () { su.pk++; Mock.refresh(); if (su.pk > 3) Mock.announce('The passkey is tested.'); }, 900);
      return function () { clearTimeout(t); };
    }
  });
  Mock.action('a-pk', function () { var i = document.getElementById('a-dev'); if (i && i.value.trim()) su.name = i.value.trim(); su.pk = 1; Mock.refresh(); });
  Mock.action('a-show', function () { su.shown = true; Mock.refresh(); document.getElementById('a-su-h').focus({ preventScroll: true }); });
  Mock.action('a-resume', function () { Mock.go('#p02-step4'); Mock.toast('Your vault is open. The app made a new recovery key.', { icon: 'passkey' }); });
  Mock.action('a-restart', function () { Mock.go('#p02'); Mock.toast('The empty vault is deleted. Start with step 1.'); });
  Mock.action('a-newkey', function () { Mock.go('#p02-step4'); Mock.toast('The old recovery key is not used. Print the new one.'); });
  Mock.action('a-ok', function (e) { su.ok = e.checked; Mock.refresh(); });
  Mock.action('a-rk', function (f) {
    var bad = 0, txt = '', v = [], i, x; for (i = 1; i <= 9; i++) { x = document.getElementById('rk' + i); x.removeAttribute('aria-invalid'); v.push(x.value.toUpperCase()); }
    for (i = 1; i <= 9 && !bad; i++) { x = v[i - 1]; if (/[^0-9A-Z]/.test(x)) { bad = i; txt = 'Group ' + i + ' has a wrong character.'; } else if (x.length < 4) { bad = i; txt = 'Group ' + i + ' is not complete. Each group has 4 characters.'; } }
    if (!bad && v.some(function (y) { return y !== 'TEST'; })) { bad = 1; txt = 'One of the groups has a typing error. Compare each group with the paper.'; }
    if (!bad) return Mock.go('#p02-step6');
    f.querySelector('[data-a-er]').innerHTML = '<p class="k-er">' + ic('cross', { size: 's' }) + E(txt) + '</p>'; x = document.getElementById('rk' + bad); x.setAttribute('aria-invalid', 'true'); x.focus();
  });

  /* ================================================================ Filters for P05 and P08 ================================================================ */
  var STATES = { TO_CHECK: 'To check', CHECKED: 'Checked', NO_VALUES: 'No values', DUPLICATE: 'Possible duplicate' }, DOT = { TO_CHECK: 'machine', CHECKED: 'checked', NO_VALUES: 'none' };
  function blank() { return { state: [], year: [], type: [], person: [], read: [], issuer: '', from: '', to: '' }; }
  var U = { p05: { f: blank(), sort: 'uploaded', sel: [], cur: null, work: false }, p08: { f: blank(), q: '', cur: null } }, shut = { type: true, read: true };
  var GET = { state: function (d) { return D.docState(d); }, year: function (d) { return String(d.year || 'none'); }, type: function (d) { return d.type; }, person: function (d) { return d.person || 'none'; }, read: function () { return 'READ'; } };
  function match(d, f, skip) {
    for (var k in GET) if (k !== skip && f[k].length && !has(f[k], GET[k](d))) return false;
    if (f.issuer && !has(D.fold(d.issuer), D.fold(f.issuer))) return false;
    var a = Mock.parseMoney(f.from || ''), b = Mock.parseMoney(f.to || '');
    return a === null && b === null || d.values.some(function (v) { return v.kind === 'money' && v.amount !== null && (a === null || v.amount >= a) && (b === null || v.amount <= b); });
  }
  function active(f) { return f.state.length + f.year.length + f.type.length + f.person.length + f.read.length + (f.issuer ? 1 : 0) + (f.from || f.to ? 1 : 0); }
  function optName(k, v) { return k === 'state' ? STATES[v] : k === 'type' ? D.types[v].de : v === 'none' ? 'Not known' : k === 'person' ? D.persons[v].name : k === 'read' ? { READ: 'Read', WORK: 'In work' }[v] : v; }
  function facets(id, docs) {
    var f = U[id].f, group = function (k, title, vals) {
      var items = vals.map(function (v) {
        var n = k === 'read' ? (v === 'WORK' ? D.uploads.length : docs.length) : docs.filter(function (d) { return GET[k](d) === v && match(d, f, k); }).length, on = has(f[k], v); if (!n && !on) return '';
        return Kit.checkbox(optName(k, v), { pick: true, checked: on, act: 'a-f', arg: [id, k, v].join(':'), data: { key: 'f-' + k + v }, html: '<span' + (k === 'type' ? ' lang="de"' : '') + '>' + E(optName(k, v)) + '</span><span class="k-muted">' + n + '</span>' });
      }).join(''); if (!items) return '';
      return '<details class="a-fg" data-fg="' + k + '"' + (shut[k] && !f[k].length ? '' : ' open') + '><summary>' + ic('right', { size: 's' }) + '<span>' + title + '</span></summary><div role="group" aria-label="' + title + '">' + items + '</div></details>';
    };
    return '<div class="a-fs">' + group('state', 'State', Object.keys(STATES)) + group('year', 'Year', ['1970', '1969', '1968', 'none']) + group('person', 'Person', ['p1', 'p2', 'c1', 'none']) + group('type', 'Type', Object.keys(D.types)) + (id === 'p05' ? group('read', 'Reading state', ['READ', 'WORK']) : '') +
      '<div class="a-fg a-fg-in">' + Kit.combo('Issuer', docs.map(function (d) { return d.issuer; }).filter(function (x, i, a) { return a.indexOf(x) === i; }).sort(), { value: f.issuer, id: 'a-fi', act: 'a-ft', arg: id + ':issuer' }) + '<fieldset><legend class="k-lb">Amount in CHF</legend><div class="a-fr"><input class="k-in k-in-num" inputmode="decimal" autocomplete="off" aria-label="Amount from" placeholder="from" id="a-ff" value="' + E(f.from) + '" data-act="a-ft" data-arg="' + id + ':from"><input class="k-in k-in-num" inputmode="decimal" autocomplete="off" aria-label="Amount to" placeholder="to" id="a-fto" value="' + E(f.to) + '" data-act="a-ft" data-arg="' + id + ':to"></div></fieldset></div></div>';
  }
  function chips(id) {
    var f = U[id].f, l = [], add = function (k, v, t, lang) { l.push('<li><button type="button" class="a-chip" data-act="a-fx" data-arg="' + E([id, k, v].join(':')) + '"' + (lang ? ' lang="de"' : '') + '>' + E(t) + ic('cross', { size: 's' }) + '<span class="k-sr"> remove this filter</span></button></li>'); };
    ['state', 'year', 'person', 'type', 'read'].forEach(function (k) { f[k].forEach(function (v) { add(k, v, (v === 'none' ? (k === 'year' ? 'Year: ' : 'Person: ') : '') + optName(k, v), k === 'type'); }); });
    if (f.issuer) add('issuer', '', 'Issuer: ' + f.issuer); if (f.from || f.to) add('from', '', 'CHF ' + (f.from || '0.00') + ' to ' + (f.to || 'any amount'));
    return l.length ? '<ul class="a-chips" aria-label="Active filters">' + l.join('') + '<li>' + B('Clear all', { kind: 'quiet', size: 's', act: 'a-fc', arg: id }) + '</li></ul>' : '';
  }
  function filterPane(id, docs, n) { return { title: 'Filters', close: true, flush: true, cls: 'a-fp', key: 'filters', body: facets(id, docs), foot: '<div class="a-only1">' + B('Show ' + n, { kind: 'primary', act: 'v1-show', arg: 'main', block: true }) + '</div>' }; }
  function filterBtn(id) { var n = active(U[id].f); return '<span class="a-fbtn">' + B('Filters' + (n ? ' (' + n + ')' : ''), { size: 's', icon: 'filter', act: 'v1-show', arg: 'list' }) + '</span>'; }
  function keepOpen(el) { el.addEventListener('toggle', onToggle, true); return function () { el.removeEventListener('toggle', onToggle, true); }; }
  function onToggle(ev) { var k = ev.target.getAttribute && ev.target.getAttribute('data-fg'); if (k) shut[k] = !ev.target.open; }
  Mock.action('a-f', function (e, a) { a = a.split(':'); var l = U[a[0]].f[a[1]], i = l.indexOf(a[2]); if (i < 0) l.push(a[2]); else l.splice(i, 1); if (a[1] === 'read' && a[2] === 'WORK') U.p05.work = i < 0; Mock.refresh(); });
  Mock.action('a-ft', function (e, a) { a = a.split(':'); var v = e.value.trim(); if (a[1] !== 'issuer' && v && Mock.parseMoney(v) === null) { e.setAttribute('aria-invalid', 'true'); return Mock.toast("Write the amount like 1'234.50", { bad: true }); } U[a[0]].f[a[1]] = v; Mock.refresh(); });
  Mock.action('a-fx', function (e, a) { a = a.split(':'); var f = U[a[0]].f; if (a[1] === 'issuer') f.issuer = ''; else if (a[1] === 'from') f.from = f.to = ''; else f[a[1]] = f[a[1]].filter(function (x) { return x !== a[2]; }); Mock.refresh(); var c = document.querySelector('.a-chip') || document.querySelector('[data-row]'); if (c) c.focus({ preventScroll: true }); });
  Mock.action('a-fc', function (e, a) { U[a].f = blank(); Mock.refresh(); var c = document.querySelector('[data-row]'); if (c) c.focus({ preventScroll: true }); });

  /* ================================================================ P05 Documents ================================================================ */
  var SORT = { uploaded: 'Newest first', name: 'Name', year: 'Year', type: 'Type', issuer: 'Issuer', 'review-state': 'State' };
  function sorted(list, by) {
    var o = ['DUPLICATE', 'TO_CHECK', 'NO_VALUES', 'CHECKED'], k = { uploaded: function (d) { return when(d.uploaded); }, name: function (d) { return d.name; }, year: function (d) { return d.year || 0; }, type: function (d) { return D.types[d.type].de; }, issuer: function (d) { return d.issuer; }, 'review-state': function (d) { return o.indexOf(D.docState(d)); } }[by], down = by === 'uploaded' || by === 'year';
    return list.slice().sort(function (a, b) { var x = k(a), y = k(b), r = typeof x === 'number' ? x - y : x.localeCompare(y); return (down ? -r : r) || a.name.localeCompare(b.name); });
  }
  function docMenu(d) { return Kit.menu('Actions for ' + d.name, [{ label: 'Open', icon: 'document', href: '#p06/' + d.id }, { label: 'Change details', icon: 'edit', panel: 'details', arg: d.id }, { label: 'Download original', icon: 'download', act: 'download', arg: d.name }, { label: 'Read again', icon: 'reload', toast: 'The app reads the paper again. Checked values stay.' }, { label: 'Delete', icon: 'delete', dialog: d.year === 1969 ? 'delete-frozen-used' : 'delete-document', arg: d.id, danger: true, line: true }]); }
  function docTable(l, u) {
    var th = function (label, by, cls) { return '<th scope="col"' + (cls ? ' class="' + cls + '"' : '') + (u.sort === by ? ' aria-sort="' + (by === 'year' ? 'descending' : 'ascending') + '"' : '') + '><button type="button" data-act="a-sort" data-arg="' + by + '" data-key="th-' + by + '">' + label + (u.sort === by ? ic(by === 'year' ? 'down' : 'up', { size: 's' }) : '') + '</button></th>'; };
    var all = l.length && l.every(function (d) { return has(u.sel, d.id); });
    return '<div class="c-led-w"><table class="c-led a-docs"><caption class="k-sr">Documents, ' + E(SORT[u.sort].toLowerCase()) + '</caption><thead><tr><th scope="col" class="a-ck">' + Kit.checkbox('Select all', { pick: true, hideLabel: true, checked: all, act: 'a-all', data: { key: 'all' } }) + '</th>' + th('Name', 'name') + th('Issuer', 'issuer', 'a-w1') + th('Year', 'year', 'a-w0') + '<th scope="col" class="a-w0">Person</th>' + th('State', 'review-state', 'a-w0 c-stc') + '<th scope="col"><span class="k-sr">Actions</span></th></tr></thead><tbody>' + l.map(function (d) {
      return '<tr data-d="' + d.id + '"' + (d.id === u.cur ? ' data-cur' : '') + (has(u.sel, d.id) ? ' aria-selected="true"' : '') + '><td class="a-ck">' + Kit.checkbox('Select ' + d.name, { pick: true, hideLabel: true, checked: has(u.sel, d.id), act: 'a-sel', arg: d.id, data: { key: 'ck-' + d.id } }) + '</td><th scope="row"><a data-row data-key="r-' + d.id + '" href="#p06/' + d.id + '">' + E(d.name) + '</a><small><span lang="de">' + E(D.types[d.type].de) + '</span><span class="a-is">, ' + E(d.issuer) + '</span><span class="a-yr">, ' + (d.year || 'year not known') + '</span></small>' + (d.scan ? '<small>' + ic('split', { size: 's' }) + ' Part of a scan, page ' + d.scan.from + '</small>' : '') + '<span class="a-st">' + Kit.docState(d) + '</span></th><td class="a-w1">' + E(d.issuer) + '</td><td class="a-w0">' + Kit.text(d.year) + '</td><td class="a-w0">' + Kit.person(d.person) + '</td><td class="a-w0 c-stc">' + Kit.docState(d) + '</td><td class="a-mn">' + docMenu(d) + '</td></tr>';
    }).join('') + '</tbody></table></div>';
  }
  function preview05(d) {
    if (!d) return { title: 'Preview', body: '<p>Choose a paper in the list.</p>' };
    var v = d.values.filter(function (x) { return x.main; }), n = D.unchecked(d.id).length, o = D.doc[d.duplicateOf];
    return { label: 'Preview', title: d.name, back: 'main', backLabel: 'Back to the list', cls: 'a-pv', flush: true, key: 'pv-' + d.id, tools: Kit.iconButton('edit', 'Change details', { panel: 'details', arg: d.id }), body: '<a class="a-pv-p" href="#p06/' + d.id + '" tabindex="-1" aria-hidden="true">' + Kit.paper(d.id, { marks: false }) + '</a><div class="v1-pad a-pv-b">' +
      (d.duplicate === 'open' ? Kit.notice('warning', 'This may be the same paper as ' + o.name + '.', 'Until you decide, it does not count in the year.') : '') + (d.type === 'other' ? Kit.notice('warning', 'Type, year and person are not known.', 'The text is read. You can search it.', { actions: B('Enter the details', { size: 's', panel: 'details', arg: d.id }) }) : '') +
      (v.length ? '<ul class="a-vals">' + v.map(function (x) { return '<li><span>' + E(x.en) + '<small lang="de">' + E(x.de) + '</small></span><b>' + M(x.amount) + '</b>' + Kit.valueState(x.state) + '</li>'; }).join('') + '</ul>' : '') +
      Desk.facts([['Issuer', E(d.issuer)], ['Person', Kit.person(d.person)], ['Year', Kit.text(d.year)], ['Pages', d.pages + ', ' + E(d.size)], ['Stored', E(d.uploaded)]]) + '</div>',
      foot: B(d.duplicate === 'open' ? 'Decide about the duplicate' : n ? 'Check ' + plural(n, 'value') : 'Open the paper', { href: '#p06/' + d.id, iconAfter: 'arrow' }) };
  }
  function work05(u, only) {
    var l = only === 'FAILED' ? D.uploads.filter(function (x) { return x.state === 'FAILED'; }).concat([D.uploadBlocked]) : D.uploads, n = function (s) { return D.uploads.filter(function (x) { return x.state === s; }).length; };
    return '<section class="a-work"><button type="button" data-act="a-work" data-key="work" aria-expanded="' + u.work + '">' + ic(u.work ? 'down' : 'right') + '<span><b>In work (' + D.uploads.length + ')</b> ' + n('READING') + ' is read now, ' + n('STORED') + ' waits, ' + n('FAILED') + ' failed, ' + n('SPLIT_REVIEW') + ' needs your decision</span><u>' + (u.work ? 'Hide' : 'Show') + '</u></button>' + (u.work ? '<div class="c-ups">' + Kit.uploadRows(l) + '</div><p class="v1-pad k-sm k-muted">' + E(D.uploadEstimate) + '.</p>' : '') + '</section>';
  }
  function list05() { var u = U.p05, f = u.f; return f.read.length && !has(f.read, 'READ') ? [] : sorted(D.docs.filter(function (d) { return match(d, Object.assign({}, f, { read: [] })); }), u.sort); }
  Mock.page('p05', {
    keys: [['↑ ↓', 'Move'], ['Enter', 'Open'], ['X', 'Select'], ['U', 'Upload']], states: more('p05', ['preparing']),
    render: function (ctx) {
      var s = ctx.state, u = U.p05, up = B('Upload documents', { kind: 'primary', icon: 'add', panel: 'upload' }), head = { title: 'Documents', actions: '<span class="a-upd">' + up + '</span>' }, fresh = enter(ctx); u.fresh = fresh;
      if (s === 'loading') return Desk.loading({ id: 'p05', head: head, a: 13, c: 20, list: 'Filters', main: 'Documents', side: 'Preview' });
      if (s === 'empty') return Desk.page({ head: { title: 'Documents' }, body: Desk.sheet('<section class="a-first"><h2>No documents yet.</h2><p class="k-lg">Papers of earlier years help too. The app then sees what is missing this year and what changed.</p>' + Kit.fileDrop() + '</section>', { narrow: true }) });
      if (s === 'preparing') return Desk.page({ head: head, body: Desk.sheet('<section class="k-stt" aria-busy="true"><p class="k-st k-lg" role="status">' + Kit.work() + '<b>Your documents are being prepared.</b></p><p>This happens once after each unlock. The list comes when all papers are in it.</p></section>', { narrow: true }) });
      if (fresh) { if (s === 'no-match') { u.f = blank(); u.f.year = ['1968']; u.f.state = ['TO_CHECK']; } else if (s !== 'ready') u.f = blank(); u.sel = s === 'selected' ? ['d07', 'd20'] : []; u.work = s === 'failed'; }
      var l = list05(), work = s === 'waiting' ? '' : work05(u, s === 'failed' ? 'FAILED' : ''); if (!l.some(function (d) { return d.id === u.cur; })) u.cur = (l[0] || {}).id || null;
      var none = u.f.read.length && !has(u.f.read, 'READ') ? '' : Kit.emptyState('No document matches these filters.', 'Take one filter away, or clear all.', B('Clear all', { act: 'a-fc', arg: 'p05' }));
      return Desk.page({
        head: head, notice: s === 'waiting' ? Kit.notice('info', '2 files wait.', 'They continue while your vault is open (until ' + ctx.vault.totalEnd + ').', { bar: true, icon: 'clock', actions: Kit.link('Show the work', '#p21-work') }) : '',
        body: Desk.panes({ id: 'p05', a: 13, c: 20, list: filterPane('p05', D.docs, plural(l.length, 'document')),
          main: { title: plural(l.length, 'document'), flush: true, key: 'docs', tools: filterBtn('p05') + '<div class="a-sort">' + Kit.select('Sort', Object.keys(SORT).map(function (k) { return { value: k, label: SORT[k] }; }), { value: u.sort, hideLabel: true, act: 'a-sorts', id: 'a-sort' }) + '</div>', fixed: chips('p05'),
            body: s === 'error' ? '<div class="v1-pad">' + Kit.errorPanel('The list cannot be shown.', 'Your documents are not affected. Try again.') + '</div>' : work + (l.length ? docTable(l, u) : none), foot: s === 'error' ? '' : foot05(u, l) },
          side: s === 'error' ? undefined : preview05(D.doc[u.cur]) }),
        foot: '<div class="a-upm">' + B('Upload', { kind: 'primary', icon: 'add', panel: 'upload', block: true }) + '</div>'
      });
    },
    mount: function (el, ctx) {
      var u = U.p05, off = keepOpen(el), all = el.querySelector('[data-key="all"]'); if (all && u.sel.length && !all.checked) all.indeterminate = true;
      if (u.fresh && (ctx.state === 'upload' || ctx.state === 'vault-full')) setTimeout(function () { if (Mock.ctx === ctx) Mock.panel(ctx.state === 'upload' ? 'upload' : { title: 'Upload documents', body: Kit.uploadPanel({ full: true }), foot: B('Close', { act: 'close-panel' }) }); }, 0);
      function show(id) { if (!id || id === u.cur || !Desk.visible('side')) return; u.cur = id; el.querySelectorAll('tr[data-d]').forEach(function (r) { r.toggleAttribute('data-cur', r.getAttribute('data-d') === id); }); el.querySelector('[data-pane=side]').outerHTML = Desk.pane(Object.assign({ as: 'side' }, preview05(D.doc[id]))); }
      function focus(ev) { var a = ev.target.closest('.a-docs [data-row]'); if (a) show(a.closest('tr').getAttribute('data-d')); }
      function click(ev) { var r = ev.target.closest('tr[data-d]'); if (!r || ev.target.closest('a,button,input,label,li')) return; if (Desk.visible('side')) r.querySelector('[data-row]').focus({ preventScroll: true }); else Mock.go('#p06/' + r.getAttribute('data-d')); }
      function key(ev) { if (typing(ev)) return; var k = ev.key.toLowerCase(), r = ev.target.closest && ev.target.closest('tr[data-d]'); if (k === 'x' && r) { ev.preventDefault(); toggleSel(r.getAttribute('data-d')); } if (k === 'u') { ev.preventDefault(); Mock.panel('upload'); } }
      el.addEventListener('focusin', focus); el.addEventListener('click', click); document.addEventListener('keydown', key);
      return function () { off(); el.removeEventListener('focusin', focus); el.removeEventListener('click', click); document.removeEventListener('keydown', key); };
    }
  });
  function foot05(u, l) { var n = u.sel.length; return n ? '<div class="a-selbar" role="status"><b>' + n + ' selected</b>' + B('Ask the analyst', { size: 's', icon: 'analyst', href: '#p16', toast: plural(n, 'paper') + ' chosen for your question.' }) + B('Delete', { size: 's', icon: 'delete', dialog: 'delete-documents', arg: n }) + B('Clear the selection', { size: 's', kind: 'quiet', act: 'a-none' }) + '</div>' : l.length ? '<p class="k-sm">Page 1 of 1, ' + plural(l.length, 'document') + '.</p>' : ''; }
  function toggleSel(id) { var s = U.p05.sel, i = s.indexOf(id); if (i < 0) s.push(id); else s.splice(i, 1); Mock.refresh(); }
  Mock.action('a-sel', function (e, a) { toggleSel(a); });
  Mock.action('a-all', function (e) { U.p05.sel = e.checked ? list05().map(function (d) { return d.id; }) : []; Mock.refresh(); });
  Mock.action('a-none', function () { U.p05.sel = []; Mock.refresh(); var r = document.querySelector('.a-docs [data-row]'); if (r) r.focus({ preventScroll: true }); });
  Mock.action('a-sort', function (e, a) { U.p05.sort = a; Mock.refresh(); });
  Mock.action('a-sorts', function (e) { U.p05.sort = e.value; Mock.refresh(); });
  Mock.action('a-work', function () { U.p05.work = !U.p05.work; Mock.refresh(); });
  Mock.action('a-dups', function () { U.p05.f = blank(); U.p05.f.state = ['DUPLICATE']; Mock.go('#p05'); });

  /* ================================================================ P07 Split ================================================================ */
  var sp = { cuts: [], page: 1 }, ALL = D.split.pages;
  function groups07(ctx) {
    var orig = ctx.state === 'no-proposal' ? [] : D.splitGroups();
    return D.splitGroups(sp.cuts).map(function (g) { var same = orig.some(function (o) { return o.from === g.from && o.to === g.to; }), known = orig.some(function (o) { return o.from === g.from; }); return Object.assign({ ai: same && ctx.state !== 'decided', type2: known ? D.types[g.type] : null }, g); });
  }
  function range(g) { return g.from === g.to ? 'page ' + g.from : 'pages ' + g.from + ' to ' + g.to; }
  Mock.page('p07', {
    keys: [['← →', 'Move between pages and cuts'], ['Enter', 'Set or remove a cut, show a page']], states: more('p07', ['conflict', 'changed']),
    render: function (ctx) {
      var s = ctx.state, up = D.uploads[0], back = { label: 'Documents', href: '#p05' }, head = { title: 'Split this scan', back: back, meta: '<p><b>' + E(up.name) + '</b>, ' + up.pages + ' pages<br>The original stays as it is.</p>' };
      if (s === 'loading') return Desk.loading({ id: 'p07', head: head, c: 25, main: 'Papers', side: 'Page' });
      if (s === 'one-page') return Desk.page({ head: { title: 'Split this scan', back: back }, body: Desk.sheet(Kit.emptyState('A file with one page cannot be split.', 'It is one document already.', B('Open the document', { kind: 'primary', href: '#p06/d07' })), { narrow: true }) });
      if (s === 'error') return Desk.page({ head: head, body: Desk.sheet(Kit.errorPanel('The pages cannot be shown.', 'The scan is stored and nothing was changed. Try again.'), { narrow: true }) });
      if (enter(ctx)) { sp.cuts = s === 'no-proposal' ? [] : D.split.cuts.slice(); sp.page = 1; }
      if (s === 'waiting') return Desk.page({ head: head, body: Desk.sheet('<section class="k-stt"><h2>The proposal is not ready.</h2><p>' + Kit.jobState('QUEUED') + '</p><p>The app looks for the place where one paper ends and the next one starts. You can leave this page, or set the cuts by hand now.</p><div class="k-row">' + B('Set the cuts by hand', { kind: 'primary', href: '#p07-no-proposal' }) + B('Go to the documents', { href: '#p05' }) + '</div></section>', { narrow: true }) });
      var g = groups07(ctx), stop = s === 'conflict' || s === 'changed', n = 0;
      var bar = { 'no-proposal': Kit.notice('info', 'The app has no proposal for this scan.', 'Set the cuts by hand.', { bar: true }), decided: Kit.notice('info', 'You decided this on 01.04.1970.', 'You can change it as long as no value of these documents is checked.', { bar: true, icon: 'history' }), conflict: Kit.notice('danger', 'This cannot change any more.', 'A value of TEST-Spende.pdf is checked or used in a frozen return.', { bar: true, actions: Kit.link('Open this paper', '#p06/d10') }), changed: Kit.notice('warning', 'The split was decided in another window.', 'Your cuts were not stored.', { bar: true, actions: B('Show my cuts', { size: 's', dialog: 'b-conflict-list' }) }) }[s] || '';
      var body = '<ol class="a-cut">' + g.map(function (x, i) {
        return '<li class="a-cut-g' + (x.pages.length > 4 ? ' a-cut-all' : '') + '" role="group" aria-label="Document ' + (i + 1) + ', ' + range(x) + '"><header><h3>Document ' + (i + 1) + '</h3><p>' + range(x).replace('p', 'P') + '</p><p class="a-cut-t">' + (x.type2 ? '<span lang="de">' + E(x.type2.de) + '</span><small>' + E(x.type2.en) + '</small>' : 'Type not known') + '</p>' + (x.ai ? Kit.machineMark('proposed') : '') + '</header><div class="a-cut-p">' + x.pages.map(function (p, j) {
          n = p.n; return '<span class="a-u">' + (j ? '<button type="button" class="a-cutb" data-nav7 data-act="a-cut" data-arg="' + (p.n - 1) + '" data-key="cut-' + (p.n - 1) + '"' + (stop ? ' aria-disabled="true"' : '') + ' aria-label="Cut here, between page ' + (p.n - 1) + ' and page ' + p.n + '"><i aria-hidden="true"></i><span>Cut here</span></button>' : '') +
            '<button type="button" class="a-pg" data-nav7 data-act="a-page" data-arg="' + p.n + '" data-key="pg-' + p.n + '" aria-pressed="' + (p.n === sp.page) + '" aria-label="Show page ' + p.n + '">' + Kit.thumb({ title: p.hint, issuer: p.issuer, n: p.n, empty: p.empty }) + '<span>' + p.n + (p.empty ? ', empty' : '') + '</span></button></span>';
        }).join('') + '</div></li>' + (i < g.length - 1 ? '<li class="a-cut-x"><button type="button" data-nav7 data-act="a-cut" data-arg="' + n + '" data-key="cut-' + n + '"' + (stop ? ' aria-disabled="true"' : '') + ' aria-label="Remove the cut between page ' + n + ' and page ' + (n + 1) + '">' + ic('split', { size: 's' }) + 'Remove the cut</button></li>' : '');
      }).join('') + '</ol>';
      var p = ALL[sp.page - 1], mine = String(sp.cuts.slice().sort()) !== String(D.split.cuts);
      return Desk.page({
        notice: bar, head: head,
        body: Desk.panes({ id: 'p07', c: 25, main: { title: plural(g.length, 'document'), cls: 'a-cutw', tools: s !== 'no-proposal' && mine && !stop ? B('Back to the proposal', { size: 's', kind: 'quiet', act: 'a-cut0' }) : '', body: body + '<p class="k-sm k-muted a-cut-h">An empty page stays with the paper before it. Are pages of two papers mixed, for example 1, 3 and 2, 4? Scan these papers again, one after the other.</p>', foot: s === 'changed' ? B('Load again', { kind: 'primary', href: '#p07-decided' }) : stop ? B('Go to the documents', { href: '#p05' }) : B('Approve: ' + plural(g.length, 'document'), { kind: 'primary', href: '#p05', toast: plural(g.length, 'document') + (g.length === 1 ? ' was' : ' were') + ' made. The values are read now.' }) + B('Do not split', { href: '#p05', toast: '1 document was made. The values are read now.' }) },
          side: { title: 'Page ' + p.n + ' of ' + ALL.length, back: 'main', backLabel: 'Back to the papers', cls: 'a-big', tools: Kit.iconButton('left', 'Previous page', { act: 'a-page', arg: Math.max(1, p.n - 1), data: { key: 'pv' } }) + Kit.iconButton('right', 'Next page', { act: 'a-page', arg: Math.min(ALL.length, p.n + 1), data: { key: 'nx' } }), body: Kit.thumb({ title: p.hint, issuer: p.issuer, n: p.n, empty: p.empty }) + (p.empty ? '<p class="k-sm">This page is empty.</p>' : '') } })
      });
    },
    mount: function (el) {
      function key(ev) { var b = ev.target.closest && ev.target.closest('[data-nav7]'); if (!b || !/^Arrow(Left|Right)$/.test(ev.key)) return; var l = [].slice.call(el.querySelectorAll('[data-nav7]')), n = l[l.indexOf(b) + (ev.key === 'ArrowRight' ? 1 : -1)]; if (n) { ev.preventDefault(); n.focus(); } }
      el.addEventListener('keydown', key); return function () { el.removeEventListener('keydown', key); };
    }
  });
  Mock.action('a-cut', function (e, a) { a = +a; var i = sp.cuts.indexOf(a); if (i < 0) sp.cuts.push(a); else sp.cuts.splice(i, 1); Mock.refresh(); Mock.announce((i < 0 ? 'Cut set' : 'Cut removed') + '. ' + plural(sp.cuts.length + 1, 'document')); });
  Mock.action('a-cut0', function () { sp.cuts = D.split.cuts.slice(); Mock.refresh(); });
  Mock.action('a-page', function (e, a) { sp.page = +a; reveal('side'); });

  /* ================================================================ P08 Search ================================================================ */
  function find() { var u = U.p08, w = u.q.trim(); return w.length < 2 ? [] : D.search(w); }
  function hits08(ctx) {
    var u = U.p08, q = u.q.trim(), all = find(), l = all.filter(function (r) { return match(r.doc, u.f); }), wait = D.uploads.filter(function (x) { return x.state !== 'SPLIT_REVIEW'; }).length;
    if (!q) return { n: '', html: '<div class="a-s0"><h3>Type one or more words.</h3><p>The app looks in the text of each page, not only in the names. You see the place in the paper before you open it.</p></div>' };
    if (q.length < 2) return { n: '', html: '<div class="a-s0"><p>Type at least 2 characters.</p></div>' };
    if (q.length >= 200 || q.split(/\s+/).length > 10) return { n: '', html: '<div class="v1-pad">' + Kit.notice('warning', 'Use fewer words.', 'A search has max 10 words and 200 characters.') + '</div>' };
    if (!l.length) return { n: 'No hits', html: '<div class="a-s0"><h3>Nothing found for this text.</h3><ul><li>Use fewer words. All words must be on the same page.</li>' + (active(u.f) ? '<li>Clear the filters. ' + B('Clear all', { kind: 'quiet', size: 's', act: 'a-fc', arg: 'p08' }) + '</li>' : '') + '<li>' + plural(wait, 'file') + (wait === 1 ? ' is' : ' are') + ' not read yet. ' + Kit.link('Show them', '#p05-failed') + '</li></ul></div>' };
    var n = l.reduce(function (s, r) { return s + r.hits.length; }, 0), first = l[0].doc.id + ':' + l[0].hits[0].page;
    if (!l.some(function (r) { return r.hits.some(function (h) { return r.doc.id + ':' + h.page === u.cur; }); })) u.cur = first;
    return { n: plural(n, 'page') + ' in ' + plural(l.length, 'paper'), html: '<ul class="a-hits" data-rows>' + l.map(function (r) {
      var d = r.doc; return '<li><header><h3>' + E(d.name) + '</h3><p><span lang="de">' + E(D.types[d.type].de) + '</span>, ' + (d.year || 'year not known') + (d.person ? ', ' + E(D.persons[d.person].name) : '') + '</p>' + Kit.docState(d) + '</header><ul>' + r.hits.slice(0, 3).map(function (h) { var k = d.id + ':' + h.page; return '<li><a data-row data-hit="' + k + '" data-key="h-' + k + '" href="#p06/' + d.id + '"' + (k === u.cur ? ' aria-current="true"' : '') + '><b>Page ' + h.page + '</b><span lang="de">' + Kit.mark(h.text, q) + '</span></a></li>'; }).join('') + '</ul>' + (r.hits.length > 3 ? '<p class="k-sm">' + plural(r.hits.length - 3, 'more page') + '</p>' : '') + '</li>';
    }).join('') + '</ul>' };
  }
  function side08() {
    var u = U.p08, k = (u.cur || '').split(':'), d = D.doc[k[0]]; if (!d || !find().length) return { title: 'Paper', body: '<p class="k-muted">The page with the found words is shown here.</p>' };
    var h = (find().filter(function (r) { return r.doc === d; })[0] || { hits: [] }).hits.filter(function (x) { return x.page === +k[1]; })[0] || {};
    return { title: d.name, back: 'main', backLabel: 'Back to the hits', key: 'pp-' + u.cur, cls: 'a-big a-hitp', body: Kit.paper(d.id, { page: +k[1], hit: h.value, marks: false }), foot: B('Open the paper', { href: '#p06/' + d.id, iconAfter: 'arrow' }) + '<span class="k-sm k-muted">Page ' + k[1] + ' of ' + d.pages + '</span>' };
  }
  Mock.page('p08', {
    keys: [['↓', 'First hit'], ['↑ ↓', 'Move'], ['Enter', 'Open the paper']], states: more('p08', ['too-long']),
    render: function (ctx) {
      var s = ctx.state, u = U.p08, fresh = enter(ctx); u.fresh = fresh;
      if (fresh) { if (s === 'empty') { u.q = ''; } else if (s === 'no-match') u.q = 'TEST Nichts'; else if (s === 'too-long') u.q = 'TEST eins zwei drei vier fünf sechs sieben acht neun zehn'; else if (!u.typed) u.q = 'beitraege'; if (s !== 'ready') { u.f = blank(); u.typed = false; } }
      if (s === 'loading') return Desk.loading({ id: 'p08', title: 'Search', a: 13.5, c: 27, list: 'Filters', main: 'Hits', side: 'Paper' });
      var r = hits08(ctx), res = find().map(function (x) { return x.doc; });
      return Desk.page({
        notice: s === 'partial' ? Kit.notice('info', 'The index is built again: 24 of ' + D.docs.reduce(function (n, d) { return n + d.pages; }, 0) + ' pages.', 'Some hits can be missing.', { bar: true, icon: 'clock' }) : '', head: { title: 'Search', sub: 'In all documents' },
        body: Desk.panes({ id: 'p08', a: 13.5, c: 27, list: filterPane('p08', res.length ? res : D.docs, 'the hits'),
          main: { label: 'Hits', flush: true, key: 'hits', fixed: '<div class="a-q"><form role="search" data-act="a-qgo"><label class="k-sr" for="a-q">Search in all documents</label><span class="k-wrap k-wrap-lead">' + ic('search') + '<input class="k-in" type="search" id="a-q" maxlength="200" autocomplete="off" spellcheck="false" aria-describedby="a-qh" value="' + E(u.q) + '"></span></form><p class="k-sm k-muted" id="a-qh">Parts of words and ae for ä work. All words must be on the same page. Use quotes for an exact phrase.</p><div class="a-qn"><b data-a-n role="status">' + E(r.n) + '</b>' + filterBtn('p08') + '</div></div>' + chips('p08'), body: s === 'error' ? '<div class="v1-pad">' + Kit.errorPanel('The search does not answer.', 'Your documents are not affected. Try again.') + '</div>' : '<div data-a-hits>' + r.html + '</div>' },
          side: side08() })
      });
    },
    mount: function (el, ctx) {
      var u = U.p08, q = el.querySelector('#a-q'), t, off = keepOpen(el); if (!q) return off;
      if (u.fresh) setTimeout(function () { if (Mock.ctx === ctx && !document.querySelector('dialog[open]')) { q.focus({ preventScroll: true }); q.setSelectionRange(q.value.length, q.value.length); } }, 0);
      function draw() { var r = hits08(ctx), h = el.querySelector('[data-a-hits]'), f = el.querySelector('.a-fs'), res = find().map(function (x) { return x.doc; }); if (h) h.innerHTML = r.html; el.querySelector('[data-a-n]').textContent = r.n; if (f) f.outerHTML = facets('p08', res.length ? res : D.docs); side(); }
      function side() { var p = el.querySelector('[data-pane=side]'); if (p) p.outerHTML = Desk.pane(Object.assign({ as: 'side' }, side08())); }
      function input(ev) { if (ev.target !== q) return; u.typed = true; clearTimeout(t); t = setTimeout(function () { u.q = q.value; draw(); }, 300); }
      function key(ev) { if (ev.target === q && ev.key === 'ArrowDown') { var a = el.querySelector('.a-hits [data-row]'); if (a) { ev.preventDefault(); a.focus(); } } }
      function focus(ev) { var a = ev.target.closest('[data-hit]'); if (!a || a.getAttribute('data-hit') === u.cur) return; u.cur = a.getAttribute('data-hit'); el.querySelectorAll('[data-hit]').forEach(function (x) { if (x === a) x.setAttribute('aria-current', 'true'); else x.removeAttribute('aria-current'); }); side(); }
      el.addEventListener('input', input); el.addEventListener('keydown', key); el.addEventListener('focusin', focus);
      return function () { off(); clearTimeout(t); el.removeEventListener('input', input); el.removeEventListener('keydown', key); el.removeEventListener('focusin', focus); };
    }
  });
  Mock.action('a-qgo', function (f) { U.p08.q = f.querySelector('input').value; U.p08.typed = true; Mock.refresh(); });

  /* ================================================================ P09 Years ================================================================ */
  var u09 = { cur: 1970, err: '', val: '' };
  function filing(i) { return i.filing === 'FROZEN' ? 'Filed on ' + i.filedOn : { DRAFT: 'Draft', READY: 'Ready' }[i.filing] || null; }
  function side09(y) {
    var i = D.yearInfo(y), d = D.docsOf(y), b, foot, open = B('Open the year', { href: '#p10' + (y === D.year ? '' : d.length ? '/' + y : '-empty/' + y) });
    if (y === 1970) { b = '<p class="k-sm">Each square is one line of the return. Lines that repeat another line are left out. Choose one to open it in the fill guide.</p>' + Kit.yearMap(D.map(), { cols: 6 }) + Kit.legend(D.mapCount()); foot = B('Open the fill guide', { href: '#p12' }) + open; }
    else if (i.filing === 'FROZEN') { b = '<p>All values are checked and the return is filed. The frozen copy keeps each amount, its calculation and its source.</p>' + Desk.facts([['Filed on', E(i.filedOn)], ['Receipt', Kit.link(D.doc[D.frozen.receipt].name, '#p06/' + D.frozen.receipt)], ['Filed return', Kit.link(D.doc[D.frozen.filedDoc].name, '#p06/' + D.frozen.filedDoc)], ['Tax decision', Kit.link(D.doc[D.frozen.decision].name, '#p06/' + D.frozen.decision)]]); foot = B('Show the frozen copy', { icon: 'frozen', href: '#p14' }) + open; }
    else { b = '<p>The app reads the papers of this year, finds words in them and compares amounts. It does not prepare a return for it.</p>' + (d.length ? Desk.facts(d.map(function (x) { return [D.types[x.type].en, Kit.link(x.name, '#p06/' + x.id)]; })) : '<p>No document yet.</p>'); foot = (d.length ? B('Compare years', { icon: 'compare', href: '#p15' }) : B('Upload documents', { icon: 'add', panel: 'upload' })) + open; }
    return { title: String(y), back: 'main', backLabel: 'All years', body: '<div class="k-stack">' + b + '</div>', foot: foot };
  }
  Mock.panelDef('a-year', function () {
    var no = u09.err === 'no'; return { title: 'Add a year', body: '<form class="k-stack" id="a-yf" data-act="a-yadd">' + Kit.yearInput('Year', { value: u09.val, id: 'a-y', hint: 'For example an earlier year whose papers you still have.', error: u09.err && !no ? u09.err : '' }) + (no ? Kit.notice('warning', 'The app cannot prepare a return for this year.', 'It can keep the papers of ' + u09.val + ': read, searchable, for comparison.', { actions: B('Add as archive', { size: 's', act: 'a-yarch' }) }) : '') + '<p class="k-sm k-muted">A year also appears by itself when you confirm the year of a document.</p></form>', foot: B('Add the year', { kind: 'primary', submit: true, attrs: { form: 'a-yf' } }) + B('Cancel', { act: 'close-panel' }) };
  });
  Mock.action('a-yopen', function () { u09.err = ''; u09.val = ''; Mock.panel('a-year'); document.getElementById('a-y').focus(); });
  Mock.action('a-yadd', function (f) {
    var v = f.querySelector('#a-y').value.trim(), y = +v; u09.val = v;
    u09.err = !/^\d{4}$/.test(v) ? 'Write the year with four digits, for example 1969.' : D.years.some(function (x) { return x.year === y; }) ? 'This year is in your list already.' : y > 1970 || y < 1960 ? 'Enter a year from 1960 to 1970.' : 'no';
    Mock.panel('a-year'); var e = document.querySelector(u09.err === 'no' ? '[data-act=a-yarch]' : '#a-y'); if (e) e.focus();
  });
  Mock.action('a-yarch', function () { var y = +u09.val; if (!D.years.some(function (x) { return x.year === y; })) D.years.push({ year: y, support: 'Archive only', filing: null, filedOn: null }); D.years.sort(function (a, b) { return b.year - a.year; }); u09.cur = y; Mock.closePanel(); Mock.refresh(); Mock.toast('The year ' + y + ' is added as archive.'); });
  Mock.action('a-year', function (e, a) { u09.cur = +a; reveal('side'); });
  Mock.page('p09', {
    keys: [['↑ ↓', 'Move between the years'], ['Enter', 'Show the year']],
    render: function (ctx) {
      var s = ctx.state, add = B('Add a year', { icon: 'plus', act: 'a-yopen', kind: s === 'empty' ? 'primary' : 'secondary' }), head = { title: 'Years', actions: s === 'empty' ? '' : B('Compare years', { icon: 'compare', href: '#p15' }) + add };
      u09.fresh = enter(ctx);
      if (s === 'loading') return Desk.loading({ id: 'p09', head: head, c: 22, main: 'Years', side: 'Year' });
      if (s === 'empty') return Desk.page({ head: head, body: Desk.sheet(Kit.emptyState('No year yet.', 'A year is added when you confirm the year of a document, or you add it here.', add + B('Upload documents', { icon: 'add', panel: 'upload' })), { narrow: true }) });
      var num = function (n, bad) { return '<td class="k-r a-yn">' + (n === null ? Kit.text(null) : n) + '</td>'; };
      var table = '<div class="c-led-w"><table class="c-led a-years" data-auto><caption class="k-sr">Your years</caption><thead><tr><th scope="col">Year</th><th scope="col">Return</th><th scope="col" class="k-r">Documents</th><th scope="col" class="k-r">Values to check</th><th scope="col" class="k-r">Missing papers</th><th scope="col"><span class="k-sr">Actions</span></th></tr></thead><tbody>' + D.years.map(function (x) {
        var i = D.yearInfo(x.year), on = x.year === u09.cur, st = filing(i), full = i.support === 'Full';
        return '<tr data-click' + (on ? ' aria-selected="true"' : '') + '><th scope="row"><button type="button" data-row data-key="y-' + x.year + '" data-act="a-year" data-arg="' + x.year + '"' + (on ? ' aria-current="true"' : '') + '><span class="a-yb">' + x.year + '</span></button></th><td class="a-ys">' + (full ? Kit.tag(st, { icon: i.filing === 'FROZEN' ? 'frozen' : 'year' }) : Kit.text(null)) + '<small>' + (full ? 'Full support' : 'Archive only: read, searchable, for comparison') + '</small><small class="a-ym">' + plural(i.docs, 'document') + ', ' + i.toCheck + ' to check' + (full ? ', ' + i.missing + ' missing' : '') + '</small></td>' + num(i.docs) + num(i.toCheck) + num(i.missing) + '<td class="a-mn">' + Kit.menu('Actions for ' + x.year, [{ label: 'Open the year', icon: 'year', href: '#p10' + (x.year === D.year ? '' : i.docs ? '/' + x.year : '-empty/' + x.year) }, { label: 'Compare', icon: 'compare', href: '#p15' }, { label: 'Delete year', icon: 'delete', dialog: 'delete-year', arg: x.year, danger: true, line: true }]) + '</td></tr>';
      }).join('') + '</tbody></table></div>', no = D.docs.filter(function (d) { return !d.year; });
      return Desk.page({ head: head, body: Desk.panes({ id: 'p09', c: 22, main: { label: 'Years', flush: true, body: s === 'error' ? '<div class="v1-pad">' + Kit.errorPanel('Your years cannot be shown.', 'Your documents are not affected. Try again.') + '</div>' : table + '<div class="a-noyear">' + (no.length ? '<p><b>' + plural(no.length, 'document') + ' ' + (no.length === 1 ? 'has' : 'have') + ' no year yet.</b> ' + no.map(function (d) { return Kit.link(d.name, '#p06/' + d.id); }).join(', ') + '</p>' : '') + '<p class="k-sm k-muted">A year appears here only after you confirmed the year of a document, or added the year yourself.</p></div>' }, side: s === 'error' ? undefined : side09(u09.cur) }) });
    },
    mount: function (el, ctx) { if (u09.fresh && ctx.state === 'not-supported') { u09.err = 'no'; u09.val = '1967'; setTimeout(function () { if (Mock.ctx === ctx) Mock.panel('a-year'); }, 0); } }
  });

  /* ================================================================ P11 Checklist ================================================================ */
  var u11 = { cur: null, y: null }, LAST = { c06: 'd23', c12: 'd26', c01: 'd14', c02: 'd15', c03: 'd19', c05: 'd22', c07: 'd21', c08: 'd20', c11: 'd24', c13: 'd25' };
  var undo11 = null, G11 = { MISSING: ['Missing', 'none'], TO_CHECK: ['To check', 'machine'], PRESENT: ['Here', 'ink'], NOT_NEEDED: ['Not needed', 'none'] };
  function who11(i) { return i.person ? D.persons[i.person].name : i.issuer || ''; }
  function acts11(i, st, size) {
    var o = { size: size }; return st === 'MISSING' ? B('Upload', Object.assign({ icon: 'add', panel: 'upload' }, o)) + B('Not needed', Object.assign({ kind: 'quiet', act: 'not-needed', arg: i.id }, o)) : st === 'TO_CHECK' ? B('Check ' + plural(D.unchecked(i.docs[0]).length, 'value'), Object.assign({ href: '#p06/' + i.docs[0] }, o)) : st === 'NOT_NEEDED' ? B('Needed again', Object.assign({ kind: 'quiet', act: 'needed', arg: i.id }, o)) : '';
  }
  function side11(i, st, first) {
    if (!i) return undefined; var d = D.doc[i.docs[0]], old = first ? null : D.doc[LAST[i.id]], back = { back: 'main', backLabel: 'Back to the checklist' }, title = i.en + (who11(i) ? ', ' + who11(i) : '');
    if (st === 'MISSING') return Object.assign(back, { title: title, cls: 'a-big', body: '<div class="k-stack"><p>' + (old ? 'This paper was here last year. It looked like this:' : 'The standard list asks for this paper.') + '</p>' + (old ? Kit.paper(old.id, { marks: false }) + '<p class="k-sm">' + Kit.link(old.name, '#p06/' + old.id) + '</p>' : '') + '</div>', foot: B('Upload the paper of 1970', { icon: 'add', panel: 'upload' }) + B('Not needed', { kind: 'quiet', act: 'not-needed', arg: i.id }) });
    if (st === 'NOT_NEEDED') return Object.assign(back, { title: title, body: '<div class="k-stack"><p>You marked this paper as “not needed”. It does not count as missing.</p></div>', foot: B('Needed again', { act: 'needed', arg: i.id }) });
    return Object.assign(back, { title: title, cls: 'a-big', body: '<div class="k-stack">' + i.docs.map(function (x) { return Kit.paper(x, { marks: false }) + '<p class="a-under">' + Kit.link(D.doc[x].name, '#p06/' + x) + Kit.docState(D.doc[x]) + '</p>'; }).join('') + '</div>', foot: st === 'TO_CHECK' ? acts11(i, st) : B('Open the paper', { href: '#p06/' + d.id, iconAfter: 'arrow' }) });
  }
  Mock.action('a-item', function (e, a) { u11.cur = a; reveal('side'); });
  Mock.page('p11', {
    keys: [['↑ ↓', 'Move between the papers'], ['Enter', 'Show the paper']], states: more('p11', ['partial']),
    render: function (ctx) {
      var s = ctx.state, y = Desk.yearOf(ctx); if (s === 'all-here' && !undo11) { undo11 = D.checklist(1970).MISSING; undo11.forEach(function (x) { x.notNeeded = true; }); }
      var i = D.yearInfo(y), h = function (o) { return Desk.yearHead(y, 'p11', o); };
      if (s === 'loading') return Desk.loading({ id: 'p11', head: h(), c: 25, main: 'Papers', side: 'Paper' });
      if (i.support !== 'Full') return Desk.page({ head: h(), body: Desk.sheet(Kit.emptyState('There is no checklist for this year.', 'The app keeps ' + y + ' only as archive.', B('Show the years', { href: '#p09' })), { narrow: true }) });
      var c = D.checklist(y), first = s === 'no-earlier-year', all = s === 'all-here' || (!c.MISSING.length && y !== 1969);
      var need = c.MISSING.length + c.TO_CHECK.length + c.PRESENT.length, here = need - c.MISSING.length, dup = D.openDuplicates(y), find = null, fst = null;
      if (u11.y !== y) u11 = { cur: null, y: y };
      Object.keys(G11).forEach(function (g) { c[g].forEach(function (x) { var r = [x, g]; fst = fst || r; if (x.id === u11.cur) find = r; }); }); find = find || fst;
      var bar = (first ? Kit.notice('info', 'This is the standard list.', 'There is no earlier year to compare with.', { bar: true }) : '') + (s === 'partial' ? Kit.notice('info', '2 files are not read yet.', 'They can change this list.', { bar: true, icon: 'clock', actions: Kit.link('Show them', '#p05') }) : '') + (all ? Kit.notice('info', 'All papers of the list are here.', c.TO_CHECK.length ? plural(c.TO_CHECK.length, 'paper') + ' still ' + (c.TO_CHECK.length === 1 ? 'has' : 'have') + ' values to check.' : '', { bar: true, icon: 'tick', actions: B('Open the fill guide', { size: 's', href: '#p12' }) }) : '');
      var body = roles('<div class="c-led-w"><table class="c-led a-cl" data-auto><caption class="k-sr">Papers of ' + y + '</caption><tbody>' + Object.keys(G11).map(function (g) {
        return !c[g].length ? '' : '<tr class="c-led-g"><th colspan="3" scope="rowgroup">' + G11[g][0] + ' <span>' + c[g].length + '</span></th></tr>' + c[g].map(function (x) {
          var on = x === find[0]; return '<tr data-click' + (on ? ' aria-selected="true"' : '') + '><th scope="row"><button type="button" data-row data-key="c-' + x.id + '" data-act="a-item" data-arg="' + x.id + '"' + (on ? ' aria-current="true"' : '') + '>' + Kit.dot(G11[g][1]) + '<span>' + E(x.en) + (who11(x) ? '<span class="a-who">, ' + E(who11(x).replace(/ /g, '\u00a0')) + '</span>' : '') + '<small><span lang="de">' + E(x.de) + '</span>' + (x.before && !first ? '. Was here last year' : '') + (g === 'NOT_NEEDED' ? '. Set by you' : '') + '</small></span></button></th><td class="a-dl">' + x.docs.map(function (d) { return Kit.link(short(D.doc[d].name), '#p06/' + d); }).join('<br>') + '</td><td class="a-ac"><div>' + acts11(x, g, 's') + '</div></td></tr>';
        }).join('');
      }).join('') + '</tbody></table></div>');
      return Desk.page({
        notice: bar, head: h({ actions: B('Upload documents', { size: 's', icon: 'add', panel: 'upload' }) }),
        body: Desk.panes({ id: 'p11', c: 25, main: s === 'error' ? { title: 'Checklist', body: Kit.errorPanel('The checklist cannot be shown.', 'Your documents are not affected. Try again.') } : { title: here + ' of ' + need + ' papers are here', flush: true, cls: 'a-clp', fixed: '<div class="a-tally" aria-hidden="true">' + Object.keys(G11).slice(0, 3).reverse().map(function (g) { return c[g].map(function () { return '<i data-g="' + g + '"></i>'; }).join(''); }).join('') + '</div>' + (dup ? '<p class="a-dupl">' + ic('duplicate', { size: 's' }) + '<span>' + plural(dup, 'paper') + (dup === 1 ? ' is' : ' are') + ' not counted, because you must decide if ' + (dup === 1 ? 'it is a duplicate' : 'they are duplicates') + '.</span>' + B('Show', { kind: 'quiet', size: 's', act: 'a-dups', attrs: { 'aria-label': 'Show the possible duplicates' } }) + '</p>' : ''), body: body }, side: s === 'error' || !find ? undefined : side11(find[0], find[1], first) })
      });
    },
    mount: function () { return function () { if (undo11) { undo11.forEach(function (x) { x.notNeeded = false; }); undo11 = null; } }; }
  });

  /* ================================================================ P13 Attachments ================================================================ */
  var u13 = { list: 'l1' }, VAL13 = { d07: 'd07.costs', d08: 'd08.amount', d09: 'd09.own' };
  Mock.action('a-list', function (e, a) { u13.list = a; reveal('side'); });
  Mock.page('p13', {
    keys: [['Tab', 'Next paper'], ['Enter', 'Open or download']],
    render: function (ctx) {
      var s = ctx.state, y = Desk.yearOf(ctx), i = D.yearInfo(y), h = Desk.yearHead(y, 'p13', { note: 'Hand in the original files. The app does not send anything.' });
      if (s === 'loading') return Desk.loading({ id: 'p13', head: h, c: 27, main: 'Papers', side: 'Lists' });
      if (y !== D.year) return Desk.page({ head: Desk.yearHead(y, 'p13'), body: Desk.sheet(i.support === 'Full' ? Kit.emptyState('This return is filed.', 'Its papers stay in your vault. The frozen copy shows which paper belongs to which field.', B('Show the frozen copy', { kind: 'primary', href: '#p14' })) : Kit.emptyState('There are no attachments for this year.', 'The app keeps ' + y + ' only as archive.', B('Show the years', { href: '#p09' })), { narrow: true }) });
      if (s === 'empty') return Desk.page({ head: h, body: Desk.sheet(Kit.emptyState('No attachment is needed.', 'ZHprivateTax decides which papers it needs. Look there before you send the return.', B('Open the fill guide', { href: '#p12' })), { narrow: true }) });
      var A = D.attachments, miss = A.filter(function (a) { return a.need && !a.docs.length; }), need = A.filter(function (a) { return a.need && a.docs.length; }), opt = A.filter(function (a) { return !a.need; });
      var row = function (a) {
        return '<li class="a-att"><div class="a-att-t">' + (a.docs.length ? ic('tick') : Kit.dot('none')) + '<div><h3 lang="de">' + E(a.de) + '</h3><p>' + E(a.en) + (a.note ? '. ' + E(a.note) : '') + '</p></div><span class="a-att-s">' + (a.docs.length ? 'Here' : 'Missing') + '</span></div>' + (a.docs.length ? '<ul>' + a.docs.map(function (d) { return '<li>' + Kit.link(D.doc[d].name, '#p06/' + d) + '<span class="k-sm k-muted">' + D.doc[d].size + '</span>' + B('Download original', { size: 's', kind: 'quiet', icon: 'download', act: 'download', arg: D.doc[d].name, attrs: { 'aria-label': 'Download original: ' + D.doc[d].name } }) + '</li>'; }).join('') + '</ul>' : '<div class="a-att-u">' + B('Upload', { icon: 'add', size: 's', panel: 'upload' }) + '<span class="k-sm k-muted">Needed. No paper of 1970 is in your vault.</span></div>') + '</li>';
      }, sec = function (t, l) { return l.length ? '<section class="a-atts"><h2>' + t + ' <span>' + l.length + '</span></h2><ul>' + l.map(row).join('') + '</ul></section>' : ''; };
      var L = D.attachmentLists.filter(function (x) { return x.id === u13.list; })[0], open = L.rows.filter(function (r) { return D.values[VAL13[r.doc]].state !== 'checked'; }).length, sum = L.rows.reduce(function (n, r) { return n + r.amount; }, 0);
      var paper = '<article class="a-wp" data-theme="light"><header><div><h3 lang="de">' + E(L.de) + '</h3><p>' + E(L.en) + ', 1970</p></div>' + Kit.tag('Working paper') + '</header><table><thead><tr><th scope="col">Date</th><th scope="col">Receiver</th><th scope="col">Document</th><th scope="col" class="k-r">CHF</th></tr></thead><tbody>' + L.rows.map(function (r) { return '<tr><td>' + r.date + '</td><td>' + E(r.to) + '</td><td>' + Kit.link(short(D.doc[r.doc].name), '#p06/' + r.doc) + '</td><td class="k-r">' + D.fmt(r.amount) + '</td></tr>'; }).join('') + '</tbody><tfoot><tr><th scope="row" colspan="3">Total</th><td class="k-r">' + D.fmt(sum) + '</td></tr></tfoot></table></article>';
      return Desk.page({
        head: h, body: Desk.panes({ id: 'p13', c: 30, main: s === 'error' ? { title: 'Papers for ZHprivateTax', body: Kit.errorPanel('The list cannot be shown.', 'Your documents are not affected. Try again.') } : { title: 'Papers for ZHprivateTax', cls: 'a-attp', tools: '<span class="a-only1">' + B('Working papers', { size: 's', act: 'v1-show', arg: 'side' }) + '</span>', flush: true, body: '<p class="a-lead">ZHprivateTax decides which papers it needs. This list helps you to have them ready.</p>' + sec('Missing', miss) + sec('Needed', need) + sec('Optional', opt) },
          side: { title: 'Lists that the form asks for', back: 'main', backLabel: 'Back to the papers', cls: 'a-wpp', fixed: '<div class="v1-pad">' + Kit.segmented('List', D.attachmentLists.map(function (x) { return { value: x.id, label: x.en.replace('List of ', '').replace(/^\w/, function (m) { return m.toUpperCase(); }) }; }), { value: u13.list, act: 'a-list' }) + '</div>', body: paper + (open ? '<p class="k-st k-sm a-wpo">' + Kit.dot('machine') + plural(open, 'amount') + ' in this list ' + (open === 1 ? 'is' : 'are') + ' not checked.</p>' : ''), foot: B('Print', { icon: 'print', act: 'print' }) } })
      });
    }
  });

  /* ================================================================ P14 Frozen return ================================================================ */
  var u14 = { cur: 0 }, Z = D.frozen, DOCS14 = { 'Versicherungsprämien': ['d22', 'd23'] };
  function code14(x) { return (D.guide.filter(function (f) { return f.de === x.de && f.code; })[0] || {}).code || '—'; }
  Mock.action('a-fz', function (e, a) { u14.cur = +a; reveal('side'); });
  Mock.page('p14', {
    keys: [['↑ ↓', 'Move between the fields'], ['Enter', 'Show the field']], states: more('p14', ['document-deleted']),
    render: function (ctx) {
      var s = ctx.state, back = { label: 'Year 1969', href: '#p10/1969' }, head = { title: 'Frozen return 1969', back: back, meta: '<p>Rules of ' + E(Z.pack) + '. Frozen on ' + E(Z.frozenAt) + '<br>Receipt: ' + Kit.link(D.doc[Z.receipt].name, '#p06/' + Z.receipt) + '</p>', actions: B('Show the live data', { size: 's', href: '#p10/1969' }) + Kit.menu('More actions', [{ label: 'Open the filed return', icon: 'document', href: '#p06/' + Z.filedDoc }, { label: 'Open the tax decision', icon: 'document', href: '#p06/' + Z.decision }, { label: 'Delete this frozen copy', icon: 'delete', dialog: 'delete-frozen', danger: true, line: true }]) };
      var bar = Kit.notice('info', 'Frozen copy, filed on ' + Z.filedOn + '.', 'It never changes.', { bar: true, icon: 'frozen', cls: 'a-ice' });
      if (s === 'loading') return Desk.loading({ id: 'p14', head: head, c: 28, main: 'Fields', side: 'Field' });
      if (enter(ctx)) u14.cur = s === 'document-deleted' ? 7 : s === 'differs' ? 9 : u14.cur;
      var diff = s === 'differs' ? Z.differs : [], g = '', f = Z.fields[u14.cur], gone = function (x) { return s === 'document-deleted' && x.doc === 'd26'; };
      var t = '<div class="c-led-w"><table class="c-led a-fz" data-auto><caption class="k-sr">Fields of the frozen return</caption><thead><tr><th scope="col">No.</th><th scope="col">Field</th><th scope="col" class="k-r">Amount<small>CHF</small></th></tr></thead><tbody>' + Z.fields.map(function (x, i) {
        var on = i === u14.cur, h = x.sec === g ? '' : '<tr class="c-led-g"><th colspan="3" scope="rowgroup" lang="de">' + E(x.sec) + '</th></tr>', d = diff.filter(function (y) { return y.de === x.de; })[0]; g = x.sec;
        return h + '<tr data-click' + (on ? ' aria-selected="true"' : '') + (x.total ? ' class="c-tot"' : '') + '><td>' + E(x.no || code14(x)) + '</td><th scope="row"><button type="button" data-row data-key="z-' + i + '" data-act="a-fz" data-arg="' + i + '"' + (on ? ' aria-current="true"' : '') + ' lang="de">' + E(x.de) + '<small lang="en">' + E(x.en) + (gone(x) ? '. The document was deleted' : '') + (d ? '. Filed return: CHF ' + D.fmt(d.paper) : '') + '</small></button></th><td class="k-r c-amt">' + D.fmt(x.amount) + (d ? '<span class="a-df">differs</span>' : '') + '</td></tr>';
      }).join('') + '</tbody></table></div>';
      var docs = f.doc ? DOCS14[f.de] || [f.doc] : [], v = docs.length ? D.doc[docs[0]].values.filter(function (x) { return x.main && x.amount !== null; }).slice(-1)[0] : null, df = diff.filter(function (y) { return y.de === f.de; })[0];
      var side = '<div class="k-stack">' + Kit.fieldBox({ label: f.de, sub: f.en, lang: 'de', state: f.total ? 'calculated' : 'checked', word: f.total ? 'Calculated on that day' : undefined, contentHtml: M(f.amount), n: 1, srcHref: '#a-zs', srcLabel: 'Source 1, official source' }) +
        (df ? Kit.notice('warning', 'The filed return shows ' + 'CHF ' + D.fmt(df.paper) + '.', 'This copy has CHF ' + D.fmt(df.copy) + '. Neither of the two is changed.', { actions: B('Open the filed return', { size: 's', href: '#p06/' + Z.filedDoc }) }) : '') +
        (f.sum ? '<section class="a-calc"><h3>Calculation</h3><p>' + E(f.sum) + ' = <b>' + D.fmt(f.amount) + '</b></p></section>' : '') +
        (gone(f) ? Kit.notice('info', 'The document was deleted.', 'The value stays in this copy.', { icon: 'delete' }) : docs.length ? '<section class="a-from"><h3>' + (docs.length > 1 ? 'From these papers' : 'From this paper') + '</h3>' + docs.map(function (d) { return '<a href="#p06/' + d + '"><div aria-hidden="true">' + Kit.paper(d, { marks: false }) + '</div><span><b>' + E(D.doc[d].name) + '</b><small>' + E(D.doc[d].issuer) + '</small></span></a>'; }).join('') + '</section>' : '') +
        '<div id="a-zs" tabindex="-1">' + Kit.citationCard({ n: 1, source: f.source, page: f.page }) + '</div></div>';
      return Desk.page({
        notice: bar + (diff.length ? Kit.notice('warning', plural(diff.length, 'amount') + ' differs from the filed return.', 'The app compared this copy with ' + D.doc[Z.filedDoc].name + '.', { bar: true }) : ''), head: head,
        body: Desk.panes({ id: 'p14', c: 28, main: s === 'error' ? { title: 'Fields', body: Kit.errorPanel('The frozen copy cannot be shown.', 'It was not changed. Try again.') } : { label: 'Fields', flush: true, body: t }, side: s === 'error' ? undefined : { title: 'Field', back: 'main', backLabel: 'Back to the fields', key: 'z-' + u14.cur, body: side } })
      });
    }
  });

  /* ================================================================ P15 Compare years ================================================================ */
  var u15 = { years: [1968, 1969, 1970], sec: 'deduction_children', pair: 1970 };
  function rows15(ys) {
    var r = D.compare(ys), dec = D.values['d18.income']; // the tax decision is the third origin
    r.push({ id: 'taxable', en: 'Taxable income', de: 'Steuerbares Einkommen', group: 'Tax decision', cells: ys.map(function (y) { return y === 1969 ? { year: y, amount: dec.amount, origin: 'from the tax decision', open: 0 } : { year: y, amount: null, origin: '', open: 0 }; }) });
    return r;
  }
  function chg(c) { return !c || c.change === undefined ? Kit.text(null) : '<span class="a-cv">' + (c.change > 0 ? '+' : '') + D.fmt(c.change) + '</span>' + (c.percent === null || !c.change ? '' : '<small>' + (c.percent > 0 ? '+' : '') + c.percent + '%</small>') + (c.large ? '<b>large change</b>' : ''); }
  function side15(ys) {
    var r = rows15(ys).filter(function (x) { return x.id === u15.sec; })[0];
    return { title: r.en, back: 'main', backLabel: 'Back to the comparison', body: '<div class="k-stack a-behind"><p class="k-sm">The papers behind each number. Only checked values are counted.</p>' + ys.slice().reverse().map(function (y) {
      var c = r.cells[ys.indexOf(y)], l = [], add = function (v, d, no) { l.push('<li>' + Kit.link(short(d.name), '#p06/' + d.id) + '<b>' + M(v.amount) + '</b>' + Kit.valueState(v.state, no ? D.values[v.id].state === 'unclear' ? 'Unclear, not counted' : 'Not counted' : 'Checked') + '</li>'); };
      if (r.id === 'taxable') { if (y === 1969) add(D.values['d18.income'], D.doc.d18); } else if (y === 1968) { if (c.amount !== null) add(D.values['d27.' + r.id], D.doc.d27); } else D.section(y, r.id).values.forEach(function (v) { add(v.value, v.doc, v.value.state !== 'checked'); });
      return '<section><header><h3>' + y + '</h3><p>' + M(c.amount) + '</p></header>' + (l.length ? '<ul>' + l.join('') + '</ul>' : '<p class="k-sm k-muted">No paper of this year has a value for this part.</p>') + '</section>';
    }).join('') + '</div>' };
  }
  Mock.action('a-cy', function (e, a) { a = +a; if (e.checked) { if (u15.years.length >= 5) { e.checked = false; return Mock.toast('You can compare max 5 years.', { bad: true }); } u15.years.push(a); } else u15.years = u15.years.filter(function (y) { return y !== a; }); u15.years.sort(); Mock.refresh(); });
  Mock.action('a-pair', function (e) { u15.pair = +e.value; Mock.refresh(); });
  Mock.action('a-crow', function (e, a) { u15.sec = a; reveal('side'); });
  Mock.page('p15', {
    keys: [['↑ ↓', 'Move between the parts'], ['Enter', 'Show the papers']],
    render: function (ctx) {
      var s = ctx.state, head = { title: 'Compare years', back: { label: 'Years', href: '#p09' }, meta: '<p>Only checked values are counted.</p>' };
      if (s === 'loading') return Desk.loading({ id: 'p15', head: head, c: 21, main: 'Comparison', side: 'Papers' });
      if (s === 'empty') return Desk.page({ head: head, body: Desk.sheet(Kit.emptyState('Add an earlier year to compare.', 'Upload the filed return or the papers of an earlier year. Two years are enough.', B('Upload documents', { kind: 'primary', icon: 'add', panel: 'upload' }) + B('Show the years', { href: '#p09' })), { narrow: true }) });
      var ys = u15.years, pick = '<fieldset class="a-pick"><legend>Years</legend>' + D.years.slice().reverse().map(function (x) { return Kit.checkbox(String(x.year), { pick: true, checked: has(ys, x.year), act: 'a-cy', arg: x.year, data: { key: 'cy-' + x.year } }); }).join('') + '</fieldset>', body;
      if (s === 'error') body = '<div class="v1-pad">' + Kit.errorPanel('The comparison cannot be made.', 'Your values are not affected. Try again.') + '</div>';
      else if (ys.length < 2) body = '<div class="v1-pad">' + Kit.emptyState('Choose one more year.', 'A comparison needs 2 to 5 years.', D.years.length < 2 ? B('Add a year', { href: '#p09' }) : '') + '</div>';
      else {
        if (ys.indexOf(u15.pair) < 1) u15.pair = ys[ys.length - 1]; var pi = ys.indexOf(u15.pair), g = '', cl = function (i) { return i === pi || i === pi - 1 ? '' : ' a-np'; }, cc = function (i) { return i === pi ? '' : ' a-np'; };
        body = '<div class="a-cmpw' + (ys.length > 3 ? ' a-cmp-many" tabindex="0" role="region" aria-label="Comparison, scrolls sideways' : '') + '">' + (ys.length > 2 ? '<div class="a-pair">' + Kit.select('Compare', ys.slice(1).map(function (y, i) { return { value: y, label: ys[i] + ' and ' + y }; }).reverse(), { value: u15.pair, act: 'a-pair', id: 'a-pair' }) + '</div>' : '') + roles('<div class="c-led-w"><table class="c-led a-cmp" data-auto><caption class="k-sr">Comparison of ' + ys.join(', ') + '</caption><thead><tr><th scope="col">Part</th>' + ys.map(function (y, i) { var o = D.yearInfo(y).toCheck; return '<th scope="col" class="k-r' + cl(i) + '">' + y + '<small>' + (o ? o + ' not checked' : 'all checked') + '</small></th>' + (i ? '<th scope="col" class="k-r a-ch' + cc(i) + '">Change<small>CHF</small></th>' : ''); }).join('') + '</tr></thead><tbody>' + rows15(ys).map(function (r) {
          var h = r.group === g ? '' : '<tr class="c-led-g"><th colspan="' + (2 * ys.length) + '" scope="rowgroup">' + E(r.group) + '</th></tr>', on = r.id === u15.sec; g = r.group;
          return h + '<tr data-click' + (on ? ' aria-selected="true"' : '') + '><th scope="row"><button type="button" data-row data-key="k-' + r.id + '" data-act="a-crow" data-arg="' + r.id + '"' + (on ? ' aria-current="true"' : '') + '>' + E(r.en) + '<small lang="de">' + E(r.de) + '</small></button></th>' + r.cells.map(function (c, i) { return '<td class="k-r a-cm' + cl(i) + '"><b>' + M(c.amount, { plain: true }) + '</b><small>' + E(c.origin || (c.open ? c.open + ' not checked' : '')) + '</small></td>' + (i ? '<td class="k-r a-ch' + cc(i) + '">' + chg(c) + '</td>' : ''); }).join('') + '</tr>';
        }).join('') + '</tbody></table></div>') + '</div>';
      }
      return Desk.page({ head: head, body: Desk.panes({ id: 'p15', c: 21, main: { label: 'Comparison', flush: true, fixed: s === 'error' ? '' : pick, body: body }, side: s === 'error' || ys.length < 2 ? undefined : side15(ys) }) });
    }
  });
})();
