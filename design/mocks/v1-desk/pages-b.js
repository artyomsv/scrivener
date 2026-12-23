/* The Desk, pages of builder B: P16, P18 to P32, the dialogs of section 14 and the error screens X1 to X6. Read DESIGN.md first. */
(function () {
  'use strict';
  var E = Kit.esc, ic = Kit.icon, B = Kit.button, M = Kit.money, plural = Kit.plural, NOW = D.now.date + ', ' + D.now.time;

  /* ================================================================ helpers ================================================================ */
  function find(list, id) { return list.filter(function (x) { return x.id === id; })[0]; }
  function stamp(d) { var p = String(d).split(/[., :]+/); return p[2] + p[1] + p[0] + (p[3] || '00') + (p[4] || '00'); }
  function newest(a, b) { return stamp(b.at) > stamp(a.at) ? 1 : -1; }
  function val(id) { var e = document.getElementById(id); return e ? e.value.trim() : ''; }
  function on(name, fn) { Mock.action(name, fn); }
  // a field of a form is wrong: the sentence stands below it, the focus goes there
  function wrong(id, text) {
    var i = document.getElementById(id), f = i.closest('.k-f'), er = f.querySelector('.k-er'); i.setAttribute('aria-invalid', 'true'); i.setAttribute('aria-describedby', id + '-e');
    if (er) er.remove(); f.insertAdjacentHTML('beforeend', '<p class="k-er" id="' + id + '-e" role="alert">' + ic('cross', { size: 's' }) + '<span>' + E(text) + '</span></p>'); i.focus(); return false;
  }
  // pages that need only the login can show their locked look; the vault opens again when another state is chosen
  function locked(ctx, yes) {
    var v = ctx.vault;
    if (yes && v.state !== 'locked') { v.state = 'locked'; v.byState = v.soft = true; }
    else if (!yes && v.byState) { if (v.soft) v.state = 'open'; v.byState = v.soft = false; }
    ctx.locked = v.state === 'locked'; return ctx.locked;
  }
  on('b-unlock', function () { Mock.dialog({ title: 'Waiting for your device', body: '<p class="k-st">' + Kit.work() + 'Your device asks for a finger, a face or a PIN.</p><p class="k-sm k-muted">Mock-up: there is no real passkey here. Press “Continue”.</p>', actions: B('Continue', { kind: 'primary', act: 'b-unlocked' }) + B('Cancel', { act: 'close', toast: 'No passkey was used.' }) }); });
  on('b-unlocked', function () { Mock.closeDialog(); Mock.unlock('#' + Mock.ctx.id + (Mock.ctx.id === 'p21' ? '-work' : '')); });
  function unlock(kind) { return B('Unlock with passkey', { icon: 'passkey', act: 'b-unlock', kind: kind || 'primary' }); }

  /* table({caption, cols:[{label, r, drop, w, end}], rows:[{key, cells, act, arg, current, name}]})
     The first cell opens the row. drop 1 to 3: this column goes first, second, last when the table gets narrow. */
  function table(o) {
    var cls = function (c) { return [c.r ? 'k-r' : '', c.drop ? 'b-d' + c.drop : '', c.end ? 'b-end' : '', c.cls || ''].filter(Boolean).join(' '); };
    return '<div class="b-tw"><table role="table" class="b-t' + (o.stack ? ' b-t-stack' : '') + '"' + (o.id ? ' id="' + o.id + '"' : '') + '><caption class="k-sr">' + E(o.caption) + '</caption><thead role="rowgroup"><tr role="row">' + o.cols.map(function (c) { return '<th role="columnheader" scope="col" class="' + cls(c) + '"' + (c.sort && c.sort !== true ? ' aria-sort="' + c.sort + 'ending"' : '') + '>' + (c.end ? '<span class="k-sr">' + E(c.label) + '</span>' : c.sort ? '<button type="button" data-act="sort">' + E(c.label) + (c.sort === true ? '' : ic(c.sort === 'asc' ? 'up' : 'down', { size: 's' })) + '</button>' : E(c.label)) + '</th>'; }).join('') + '</tr></thead><tbody role="rowgroup">' +
      o.rows.map(function (r) {
        if (r.group) return '<tr role="row" class="b-g"><th role="rowheader" colspan="' + o.cols.length + '" scope="colgroup">' + E(r.group) + '</th></tr>';
        return '<tr role="row"' + (r.act ? ' data-click' : '') + (r.current ? ' aria-selected="true"' : '') + (r.cls ? ' class="' + r.cls + '"' : '') + '>' + r.cells.map(function (h, i) {
          if (!i && r.act) h = '<button type="button" data-row data-key="' + E(r.key) + '" data-act="' + r.act + '" data-arg="' + E(r.arg) + '"' + (r.current ? ' aria-current="true"' : '') + '>' + h + '</button>';
          return '<td role="cell" class="' + cls(o.cols[i]) + '">' + h + '</td>';
        }).join('') + '</tr>';
      }).join('') + '</tbody></table></div>';
  }
  function two(title, sub, lang, only) { return '<span class="b-two"><span' + (lang ? ' lang="' + lang + '"' : '') + '>' + E(title) + '</span>' + (sub ? '<small' + (only ? ' class="b-only"' : '') + '>' + E(sub) + '</small>' : '') + '</span>'; }
  // one part of a settings page: name and help on the left, the control on the right
  function set(title, help, body, o) { o = o || {}; return '<section class="b-set' + (o.wide ? ' b-set-wide' : '') + '"' + (o.id ? ' id="' + o.id + '"' : '') + '><div class="b-set-h"><h3>' + E(title) + '</h3>' + (help ? '<p>' + help + '</p>' : '') + '</div><div class="b-set-b">' + body + '</div></section>'; }
  function box(html, cls) { return '<div class="b-c"><div class="' + (cls || 'b-sets') + '">' + html + '</div></div>'; }
  function saved(id) { var e = document.getElementById(id); if (!e) return; e.innerHTML = ic('tick', { size: 's' }) + 'Saved'; clearTimeout(e.t); e.t = setTimeout(function () { e.innerHTML = ''; }, 6000); }
  function slot(id) { return '<span class="b-saved" id="' + id + '" role="status"></span>'; }
  // settings and administration: the same frame for all parts
  function settings(ctx, o) {
    var id = ctx.id, wait = ctx.state === 'loading', bad = ctx.state === 'error';
    if (wait) return Desk.loading({ id: 'settings', head: { title: 'Settings' }, a: 13, c: o.c || 24, list: 'Settings', main: o.title, side: o.side ? o.side.title : '' });
    var main = { title: o.title, count: bad ? undefined : o.count, tools: bad ? '' : o.tools, back: 'list', backLabel: 'All settings', body: bad ? Kit.errorPanel(o.errTitle || 'This setting cannot be shown.', o.errText || 'Nothing was changed. Try again.') : o.body, foot: bad ? '' : o.foot, key: 'main-' + id, flush: o.flush && !bad };
    return Desk.page({ cls: 'b-settings b-' + id + (o.cls ? ' ' + o.cls : ''), notice: bad ? '' : o.notice, head: { title: 'Settings', meta: o.meta }, body: Desk.panes({ id: 'settings', a: 13, c: o.c || 24, list: Desk.settingsList(id), main: main, side: bad || !o.side ? undefined : Object.assign({ back: 'main', backLabel: 'Back to ' + o.title }, o.side) }) });
  }

  /* ================================================================ P16 Analyst ================================================================ */
  var ask = { mode: 'question', q: '', year: 1970, note: '', busy: false, filter: 'all' };
  var RUN = { ANSWERED: 'tick', UNKNOWN: 'question', REFUSED: 'stop', FAILED: 'cross', RUNNING: 'clock', CANCELLED: 'stop' };
  function keepAsk() { var q = document.getElementById('b-q'), n = document.getElementById('b-note'); if (q) ask.q = q.value; if (n) ask.note = n.value; }
  function analystOn() { return D.consents.some(function (c) { return c.purpose === 'Analyst' && c.state === 'ACTIVE'; }); }

  function runRows() {
    var l = D.runs.slice().sort(newest).filter(function (r) { return ask.filter === 'all' || r.kind === ask.filter; });
    return '<ul class="b-runs" data-rows>' + l.map(function (r) {
      return '<li><a class="v1-row" href="#p17/' + r.id + '"><span class="v1-row-i">' + (r.state === 'RUNNING' ? Kit.work() : ic(RUN[r.state], { size: 's' })) + '</span><span class="v1-row-t"><span>' + E(r.q) + '</span><small>' + E(D.runStates[r.state] + (r.state === 'RUNNING' ? ' since ' + r.minutes + ' min' : '') + ', asked on ' + r.at) + '</small></span><span class="v1-row-s">' + r.year + '</span></a>' + Kit.menu('Actions for: ' + r.q, [{ label: 'Open', icon: 'analyst', href: '#p17/' + r.id }, { label: 'Copy into a new question', icon: 'copy', act: 'b-copy-run', arg: r.id }, { label: 'Delete', icon: 'delete', danger: true, line: true, act: 'b-del-run', arg: r.id }]) + '</li>';
    }).join('') + '</ul>';
  }
  Mock.page('p16', {
    states: D.pages.p16.states.concat(['no-documents', 'cost-unknown', 'searching']),
    keys: [['Ctrl Enter', 'Choose documents'], ['↑ ↓', 'Move between questions'], ['Enter', 'Open']],
    render: function (ctx) {
      var s = ctx.state, head = { title: 'Analyst', sub: '' };
      if (s === 'loading') return Desk.loading({ id: 'p16', head: head, c: 28, main: 'New question', side: 'Earlier questions' });
      if (s === 'no-provider') return Desk.page({ head: head, body: Desk.sheet(Kit.emptyState('The operator has not set up an AI provider.', 'You cannot ask questions yet. Search, the checklist and the fill guide work without AI.', B('Search in your papers', { kind: 'primary', href: '#p08' }) + B('Open the checklist', { href: '#p11' })), { narrow: true }) });
      var year = s === 'year' || (s !== 'ready' ? false : ask.mode === 'year'), empty = s === 'empty', b = s === 'limit80' ? D.budget80 : s === 'limit100' ? D.budgetFull : empty ? Object.assign({}, D.budget, { used: 0, reserved: 0 }) : D.budget;
      var off = s === 'limit100' ? 'The monthly limit is reached. No AI call starts before ' + D.budget.resets + '.' : s === 'cost-unknown' ? 'The cost cannot be read at the moment. No AI call starts.' : s === 'no-documents' ? 'Upload documents first.' : '';
      var bar = s === 'limit100' ? Kit.notice('warning', 'The monthly limit is reached.', 'No AI call starts before ' + D.budget.resets + '.', { bar: true, actions: Kit.link('Open AI settings', '#p25') }) : s === 'limit80' ? Kit.notice('info', Math.round(100 * b.used / b.limit) + '% of the monthly AI limit is used.', 'CHF ' + D.fmt(b.used) + ' of CHF ' + D.fmt(b.limit) + '.', { bar: true, actions: Kit.link('Open AI settings', '#p25-limit80') }) : '';
      var go = s === 'searching' ? B('Looking for documents...', { kind: 'primary', busy: true }) : B('Choose documents', { kind: 'primary', iconAfter: 'arrow', act: 'b-ask', id: 'b-go', off: off || undefined });
      var years = Kit.select('Tax year', D.years.filter(function (y) { return y.support === 'Full'; }).map(function (y) { return y.year; }), { value: ask.year, id: 'b-year', act: 'b-ask-year' });
      var form = year
        ? '<div class="b-ask-f">' + years + Kit.textarea('Note, optional', { id: 'b-note', value: ask.note, placeholder: 'For example: look at the insurance papers first', counter: 'max 4000 characters', attrs: { maxlength: 4000 }, cls: 'b-ask-t' }) + '</div><div class="b-app"><h3>The app itself finds missing papers and large changes. The AI explains them.</h3><p class="k-sm">Found now by the app, without AI:</p><ul>' + D.findings.map(function (f) { return '<li><b>' + E(f.kind) + '</b><span>' + E(f.text) + '</span></li>'; }).join('') + '</ul></div>'
        : Kit.textarea('Your question', { id: 'b-q', value: ask.q, placeholder: 'Ask about your papers or about a rule', attrs: { maxlength: 4000 }, counter: ask.q.length + ' of 4000', cls: 'b-ask-q' }) + '<div class="b-ask-f">' + years + '</div>' +
          (empty || !ask.q ? '<div class="b-ex"><h3>Example questions</h3><ul>' + D.exampleQuestions.map(function (q) { return '<li><button type="button" data-act="b-example" data-arg="' + E(q) + '">' + E(q) + ic('plus', { size: 's' }) + '</button></li>'; }).join('') + '</ul></div>' : '');
      var main = '<div class="b-ask"><p class="b-ai">' + ic('machine') + '<span><b>You talk to an AI.</b> It reads only the documents that you approve. It can be wrong. It is not tax advice.</span></p>' + Kit.segmented('What do you want to do?', [{ value: 'question', label: 'Ask a question' }, { value: 'year', label: 'Analyse a year' }], { value: year ? 'year' : 'question', act: 'b-mode' }) + form + (s === 'no-documents' ? Kit.notice('info', 'Upload documents first.', 'The analyst can only read papers that are in your vault.', { actions: B('Upload documents', { size: 's', icon: 'add', panel: 'upload' }) }) : '') + '</div>';
      return Desk.page({
        cls: 'b-p16', notice: bar, head: head,
        body: Desk.panes({ id: 'p16', c: 30, stack: true,
          main: { title: year ? 'New year analysis' : 'New question', body: main, foot: '<div class="b-ask-go">' + go + '<p class="k-sm">Next you see each paper and the cost. Nothing is sent before you say yes.</p></div>' },
          side: { title: 'Earlier questions', count: empty ? 0 : D.runs.length, flush: s !== 'error' && !empty, tools: empty || s === 'error' ? '' : Kit.select('Show', [{ value: 'all', label: 'All' }, { value: 'question', label: 'Questions' }, { value: 'year', label: 'Year analyses' }], { value: ask.filter, hideLabel: true, act: 'b-run-filter' }),
            body: s === 'error' ? Kit.errorPanel('The list cannot be shown.', 'Your questions and answers are stored. You can still ask a new question.') : empty ? '<p class="k-muted">You have not asked anything yet. Each answer stays here with its sources, until you delete it.</p>' : runRows(),
            foot: '<div class="b-cost">' + (s === 'cost-unknown' ? '<p class="k-er">' + ic('cross', { size: 's' }) + 'The cost cannot be read at the moment. No AI call starts.</p>' : Kit.costMeter(b)) + '<p class="k-sm">' + Kit.link('AI settings', '#p25') + '</p></div>' }
        })
      });
    },
    mount: function (el) {
      var q = el.querySelector('#b-q'), c = q && q.closest('.k-f').querySelector('.k-hp .k-nb');
      function input(ev) { if (ev.target === q) { ask.q = q.value; c.textContent = q.value.length + ' of 4000'; } }
      function key(ev) { if (ev.ctrlKey && ev.key === 'Enter' && ev.target.closest('.b-ask')) { ev.preventDefault(); var b = document.getElementById('b-go'); if (b) b.click(); } }
      el.addEventListener('input', input); el.addEventListener('keydown', key);
      return function () { keepAsk(); el.removeEventListener('input', input); el.removeEventListener('keydown', key); };
    }
  });
  on('b-mode', function (e, a) { keepAsk(); ask.mode = a; if (Mock.ctx.state === 'ready') Mock.refresh(); else Mock.go('#p16' + (a === 'year' ? '-year' : '')); });
  on('b-ask-year', function (e) { ask.year = +e.value; });
  on('b-run-filter', function (e) { keepAsk(); ask.filter = e.value; Mock.refresh(); });
  on('b-example', function (e, a) { ask.q = a; Mock.refresh(); var q = document.getElementById('b-q'); q.value = a; q.focus(); });
  on('b-copy-run', function (e, a) { ask.q = D.run[a].kind === 'year' ? '' : D.run[a].q; ask.mode = D.run[a].kind; ask.year = D.run[a].year; var q = document.getElementById('b-q'); if (q) q.value = ask.q; Mock.go('#p16'); Mock.toast('Copied into a new question. You approve the papers again.'); });
  on('b-del-run', function (e, a) { var o = Mock.dialogs['delete-run'](); o.body = '<p><b>' + E(D.run[a].q) + '</b></p>' + o.body; o.actions = B('Delete answer', { kind: 'danger', act: 'b-del-run-yes', arg: a }) + B('Cancel', { act: 'close' }); Mock.dialog(o); });
  on('b-del-run-yes', function (e, a) { Mock.closeDialog(); D.runs = D.runs.filter(function (r) { return r.id !== a; }); Mock.refresh(); Mock.toast('The answer is deleted.'); });
  on('b-ask', function (e) {
    keepAsk(); var year = !document.getElementById('b-q');
    if (!year && !ask.q.trim()) return wrong('b-q', 'Write your question first, for example “Which papers are missing for this year?”');
    e.setAttribute('aria-busy', 'true'); e.innerHTML = Kit.work() + 'Looking for documents...'; Mock.announce('Looking for documents'); D.approval.year = ask.year; if (!year) D.approval.q = ask.q.trim();
    setTimeout(function () { if (Mock.ctx.id !== 'p16' || !document.contains(e)) return; e.removeAttribute('aria-busy'); e.innerHTML = 'Choose documents' + ic('arrow'); e.focus(); Mock.dialog(year ? 'run-approval-year' : 'run-approval'); }, 700);
  });

  /* ================================================================ P18 Open questions ================================================================ */
  function fromText(q) { return q.from === 'You' ? 'Written by you' : D.run[q.run] ? 'From an answer of the analyst' : 'From an answer that was deleted'; }
  function qDetail(q) {
    var open = q.state === 'open';
    return '<div class="b-c"><div class="b-q"><div class="b-q-main"><h3 class="b-q-t">' + E(q.title) + '</h3><p class="k-sm k-muted">Year ' + q.year + ', made on ' + E(q.date) + '. ' + E(fromText(q)) + '.' + (q.run && D.run[q.run] ? ' ' + Kit.link('Open the answer', '#p17/' + q.run) : '') + '</p>' +
      (open ? '' : Kit.notice('info', 'Closed on ' + q.closed + '.', 'The facts stay here. You can open the question again.', { icon: 'tick' })) +
      '<section class="b-facts"><h4>What you know so far</h4>' + (q.facts.length ? '<ol>' + q.facts.map(function (f) { return '<li><time>' + E(f.at) + '</time><p>' + E(f.text) + '</p></li>'; }).join('') + '</ol>' : '<p class="k-muted b-pad0">No fact yet. Write down what you find out, for example the answer of an office.</p>') +
      (open ? '<form class="b-fact" data-act="b-fact" data-arg="' + q.id + '">' + Kit.textarea('Add a fact', { id: 'b-fact', attrs: { maxlength: 4000 }, hint: 'A stored fact cannot be changed or deleted. Add a new one to correct it.' }) + B('Add the fact', { size: 's', submit: true }) + '</form>' : '') + '</section></div>' +
      '<section class="b-q-links"><h4>Papers and sources</h4>' + (q.docs.length + q.sources.length ? '<ul>' + q.docs.map(function (d) { return '<li><a class="b-doc" href="#p06/' + d + '">' + Kit.paper(d, { marks: false }) + '<span lang="de">' + E(D.doc[d].name) + '</span></a></li>'; }).join('') + q.sources.map(function (x) { var y = D.source[x]; return '<li><a class="b-doc b-doc-s" href="#p20/' + x + '">' + ic('source') + '<span><b lang="de">' + E(y.title) + '</b><small>' + E(y.publisher) + ', ' + y.year + '</small></span></a></li>'; }).join('') + '</ul>' : '<p class="k-sm k-muted">Nothing is linked.</p>') + '</section></div></div>';
  }
  Mock.page('p18', {
    states: D.pages.p18.states.concat(['conflict']),
    keys: [['↑ ↓', 'Move'], ['Enter', 'Open'], ['N', 'New question']],
    render: function (ctx) {
      var s = ctx.state, closed = s === 'closed', l = D.questions.filter(function (q) { return q.state === (closed ? 'closed' : 'open'); }), n = function (st) { return D.questions.filter(function (q) { return q.state === st; }).length; };
      var add = B('Add a question', { icon: 'plus', panel: 'b-q-add', kind: s === 'empty' ? 'primary' : 'secondary' }), head = { title: 'Open questions', actions: s === 'empty' ? '' : add };
      if (s === 'loading') return Desk.loading({ id: 'p18', head: head, a: 23, list: 'Questions', main: 'Question' });
      if (s === 'empty' || (!l.length && !closed)) return Desk.page({ head: head, body: Desk.sheet(Kit.emptyState('No open question.', 'Write down what you must still find out, or save a question from an answer of the analyst.', (s === 'empty' ? add : B('Add a question', { icon: 'plus', panel: 'b-q-add', kind: 'primary' })) + B('Ask the analyst', { href: '#p16' })), { narrow: true }) });
      var q = find(D.questions, ctx.arg) || l[0]; if (q && (q.state === 'closed') !== closed) q = l[0];
      var tabs = Kit.linkTabs('Questions', [{ label: 'Open', href: '#p18', count: n('open'), current: !closed }, { label: 'Closed', href: '#p18-closed', count: n('closed'), current: closed }]);
      return Desk.page({
        cls: 'b-p18', head: head, notice: s === 'conflict' ? Kit.notice('info', 'Another device added a fact at the same time.', 'Both are stored. Your fact stands below the other one.', { bar: true }) : '',
        body: Desk.panes({ id: 'p18', a: 23, show: ctx.arg ? 'main' : 'list',
          list: { label: 'Questions', fixed: tabs, flush: true, body: s === 'error' ? '<div class="v1-pad">' + Kit.notice('danger', 'The list cannot be shown.', 'Your questions are stored.', { actions: B('Try again', { size: 's', act: 'reload' }) }) + '</div>' : l.length ? Desk.rows(l.map(function (x) { return { title: x.title, sub: x.year + ', ' + (closed ? 'closed on ' + x.closed : plural(x.facts.length, 'fact')), icon: ic(x.from === 'You' ? 'user' : 'analyst', { size: 's', label: fromText(x) }), act: 'b-q-open', arg: x.id, key: x.id, current: x === q }; }), { label: closed ? 'Closed questions' : 'Open questions' }) : '<p class="v1-pad k-muted">No closed question.</p>' },
          main: s === 'error' ? { title: 'Question', back: 'list', body: '<p class="k-muted">The question cannot be shown at the moment.</p>' } : q ? { title: 'Question', back: 'list', backLabel: 'All questions', key: 'q-' + q.id, body: qDetail(q), foot: closed ? B('Open again', { size: 's', act: 'b-q-again', arg: q.id }) : B('Close the question', { size: 's', icon: 'tick', panel: 'b-q-close', arg: q.id }) + B('Ask the analyst', { size: 's', icon: 'analyst', act: 'b-q-ask', arg: q.id }) + '<span class="k-sm k-muted">Only the title is copied. Your facts are not sent.</span>' } : { title: 'Question', back: 'list', body: '<p class="k-muted">Close a question, and it stands here with all its facts.</p>' }
        })
      });
    },
    mount: function () {
      function key(ev) { if (ev.key.toLowerCase() === 'n' && !ev.ctrlKey && !ev.metaKey && !ev.altKey && !/^(INPUT|TEXTAREA|SELECT)$/.test(ev.target.tagName) && !document.querySelector('dialog[open],[data-panel-open]')) { ev.preventDefault(); Mock.panel('b-q-add'); } }
      document.addEventListener('keydown', key); return function () { document.removeEventListener('keydown', key); };
    }
  });
  on('b-q-open', function (e, a) { Desk.select(a, 'main'); });
  on('b-fact', function (f, a) { var t = val('b-fact'); if (!t) return wrong('b-fact', 'Write the fact first.'); find(D.questions, a).facts.push({ at: NOW, text: t }); Mock.refresh(); Mock.toast('Added'); var x = document.getElementById('b-fact'); if (x) x.focus({ preventScroll: true }); });
  on('b-q-ask', function (e, a) { var q = find(D.questions, a); ask.q = q.title; ask.year = q.year; ask.mode = 'question'; Mock.go('#p16'); });
  on('b-q-again', function (e, a) { var q = find(D.questions, a); q.state = 'open'; q.facts.push({ at: NOW, text: 'Opened again.' }); Mock.go('#p18/' + a); Mock.toast('The question is open again.'); });
  Mock.panelDef('b-q-add', function () { return { title: 'Add a question', body: Kit.textarea('What must be found out?', { id: 'b-nq', attrs: { maxlength: 200 }, counter: 'max 200 characters' }) + Kit.select('Tax year', D.years.map(function (y) { return y.year; }), { value: D.year, id: 'b-ny' }) + Kit.select('Paper, optional', [{ value: '', label: 'No paper' }].concat(D.docs.map(function (d) { return { value: d.id, label: d.name }; })), { id: 'b-nd' }) + Kit.select('Official source, optional', [{ value: '', label: 'No source' }].concat(D.sources.filter(function (x) { return x.state === 'APPROVED'; }).map(function (x) { return { value: x.id, label: x.title + ', ' + x.year }; })), { id: 'b-ns' }), foot: B('Add the question', { kind: 'primary', act: 'b-q-new' }) + B('Cancel', { act: 'close-panel' }) }; });
  on('b-q-new', function () { var t = val('b-nq'), id = 'o' + (D.questions.length + 1); if (!t) return wrong('b-nq', 'Write the question first.'); D.questions.unshift({ id: id, title: t, year: +val('b-ny'), from: 'You', date: D.now.date, docs: [val('b-nd')].filter(Boolean), sources: [val('b-ns')].filter(Boolean), state: 'open', facts: [] }); Mock.closePanel(); Mock.go('#p18/' + id); Mock.toast('The question is added.'); });
  Mock.panelDef('b-q-close', function (id) { var q = find(D.questions, id) || D.questions[0]; return { title: 'Close the question', body: '<p><b>' + E(q.title) + '</b></p>' + Kit.textarea('Last note', { id: 'b-cn', hint: 'What is the answer? The note becomes the last fact.', attrs: { maxlength: 4000 } }), foot: B('Close the question', { kind: 'primary', act: 'b-q-done', arg: q.id }) + B('Cancel', { act: 'close-panel' }) }; });
  on('b-q-done', function (e, a) { var q = find(D.questions, a), t = val('b-cn'); if (t) q.facts.push({ at: NOW, text: t }); q.state = 'closed'; q.closed = D.now.date; Mock.closePanel(); Mock.go('#p18-closed/' + a); Mock.toast('The question is closed.'); });

  /* ================================================================ P19 Official sources, P20 Source ================================================================ */
  var sf = { pub: '', year: '', level: '', all: '' }, SW = { APPROVED: 'Approved', REPLACED: 'Replaced', WITHDRAWN: 'Withdrawn', DRAFT: 'Draft', PROCESSING: 'Is read' };
  function srcState(st) { return '<span class="k-st">' + ic({ APPROVED: 'tick', REPLACED: 'history', WITHDRAWN: 'stop', DRAFT: 'edit', PROCESSING: 'clock' }[st], { size: 's' }) + SW[st] + '</span>'; }
  function uniq(k) { return D.sources.map(function (x) { return x[k]; }).filter(function (x, i, a) { return a.indexOf(x) === i; }); }
  function lead(t) { t = t.replace('TEST-Text: ', '').replace(/\.$/, '').split(' '); return t.slice(0, 5).join(' ') + (t.length > 5 ? ' …' : ''); }
  function valid(x) { return x.from + ' to ' + (x.to || 'open end'); }
  function sel(label, key, first, list) { return Kit.select(label, [{ value: '', label: first }].concat(list), { value: sf[key], hideLabel: true, act: 'b-sf', arg: key, id: 'b-sf-' + key }); }
  Mock.page('p19', {
    keys: [['↑ ↓', 'Move'], ['Enter', 'Show the source']],
    render: function (ctx) {
      var s = ctx.state, head = { title: 'Official sources', meta: '<p>A person approved each source. The analyst can use only these.</p>' }; locked(ctx, ctx.vault.state === 'locked' && !ctx.vault.byState);
      if (s === 'loading') return Desk.loading({ id: 'p19', head: head, c: 24, main: 'Sources', side: 'Source' });
      if (s === 'empty') return Desk.page({ head: head, body: Desk.sheet(Kit.emptyState('No source is approved yet.', 'The analyst will answer “I do not know” to questions about rules. It can still find amounts in your papers.', B('Read how the analyst works', { href: '#p16' })), { narrow: true }) });
      if (s === 'error') return Desk.page({ head: head, body: Desk.sheet(Kit.errorPanel('The sources cannot be shown.', 'Your documents are not affected. Try again.'), { narrow: true }) });
      var l = D.sources.filter(function (x) { return (sf.all || x.state === 'APPROVED') && (!sf.pub || x.publisher === sf.pub) && (!sf.year || String(x.year) === String(sf.year)) && (!sf.level || x.level === sf.level); }), x = l.filter(function (y) { return y.id === ctx.arg; })[0] || l[0], filtered = sf.pub || sf.year || sf.level;
      return Desk.page({
        cls: 'b-p19', head: head,
        body: Desk.panes({ id: 'p19', c: 24,
          main: { title: 'Sources', count: l.length, flush: true, fixed: '<div class="b-filter" role="group" aria-label="Filter">' + sel('Publisher', 'pub', 'All publishers', uniq('publisher')) + sel('Tax year', 'year', 'All years', uniq('year')) + sel('Level', 'level', 'All levels', uniq('level')) + sel('State', 'all', 'Approved only', [{ value: 'all', label: 'Also replaced and withdrawn' }]) + '</div>',
            body: l.length ? table({ caption: 'Official sources', cols: [{ label: 'Title', sort: true }, { label: 'Publisher', sort: true, drop: 2 }, { label: 'Level', drop: 1 }, { label: 'Tax year', sort: 'desc' }, { label: 'Downloaded', drop: 3 }].concat(sf.all ? [{ label: 'State' }] : []), rows: l.map(function (y) { return { key: y.id, act: 'b-src', arg: y.id, current: y === x, cells: [two(y.title, y.publisher + ', ' + y.level, 'de', true), E(y.publisher), E(y.level), String(y.year), E(y.downloaded)].concat(sf.all ? [srcState(y.state)] : []) }; }) }) : '<div class="v1-pad">' + Kit.emptyState('No source matches the filter.', '', B('Remove the filter', { kind: 'primary', act: 'b-sf-clear' })) + '</div>',
            foot: filtered && l.length ? B('Remove the filter', { size: 's', kind: 'quiet', act: 'b-sf-clear' }) : '' },
          side: x ? { title: 'Source', back: 'main', backLabel: 'All sources', key: 'src-' + x.id, body: '<div class="k-stack"><h3 class="b-side-t" lang="de">' + E(x.title) + '</h3>' + srcState(x.state) + srcFacts(x) + '<div class="b-extract" lang="de"><p>' + D.sourceText(x.id, 1).slice(2, 4).map(E).join('</p><p>') + '</p></div></div>', foot: B('Read the source', { kind: 'primary', size: 's', href: '#p20/' + x.id }) + B('Official file', { size: 's', icon: 'download', act: 'download', arg: x.title }) } : { title: 'Source', back: 'main', body: '<p class="k-muted">No source is chosen.</p>' }
        })
      });
    }
  });
  function srcFacts(x, more) { return Desk.facts([['Publisher', E(x.publisher)], ['Official page', Kit.externalLink('Open the page', x.url, x.publisher)], ['Level', E(x.level)], ['Tax year', x.year], ['Valid', E(valid(x))], ['Downloaded', E(x.downloaded)]].concat(more || [])); }
  on('b-src', function (e, a) { Desk.select(a, 'side'); });
  on('b-sf', function (e, a) { sf[a] = e.value; Mock.refresh(); });
  on('b-sf-clear', function () { sf.pub = sf.year = sf.level = ''; Mock.refresh(); var h = document.querySelector('.b-p19 .v1-pane-main h2'); if (h) h.focus(); });

  Mock.page('p20', {
    keys: [['↑ ↓', 'Move between pages'], ['Enter', 'Show the page'], ['← →', 'Page back, page on']],
    render: function (ctx) {
      var s = ctx.state, back = { label: 'Official sources', href: '#p19' }, a = String(ctx.arg || '').split('.'), x = s === 'replaced' ? D.source.s5 : s === 'withdrawn' ? D.source.s6 : D.source[a[0]] || D.source.s1, p = Math.max(1, Math.min(x.pages, +a[1] || (ctx.arg ? 1 : 3)));
      var cited = (s === 'ready' && !ctx.arg) || a[2] === undefined && a[1] !== undefined, head = { title: x.title, lang: 'de', back: back, meta: srcState(x.state) + '<p>' + E(x.publisher) + ', version ' + x.version + '</p>', actions: B('Download the official file', { icon: 'download', act: 'download', arg: x.title }) };
      if (s === 'loading') return Desk.loading({ id: 'p20', head: { title: 'Source', back: back }, a: 13, c: 24, list: 'Pages', main: 'Text', side: 'About this source' });
      if (s === 'error') return Desk.page({ head: { title: 'Source', back: back }, body: Desk.sheet(Kit.errorPanel('The source cannot be shown.', 'It is still stored. You can also open the official page of the publisher.'), { narrow: true }) });
      var newer = x.replacedBy && D.source[x.replacedBy], bar = x.state === 'WITHDRAWN' ? Kit.notice('danger', 'This source was withdrawn on ' + x.withdrawnOn + '.', 'Do not use it. Answers that cite it show a warning.', { bar: true }) : newer ? Kit.notice('warning', 'There is a newer version.', 'It was downloaded on ' + newer.downloaded + '.', { bar: true, actions: Kit.link('Open the newer version', '#p20/' + newer.id) }) : '';
      var quotes = D.answers.r1.citations.concat(D.answers.r2.citations).filter(function (c) { return c.source === x.id && c.page === p; }).map(function (c) { return c.quote; }), found = false;
      var text = D.sourceText(x.id, p), html = '<h3>' + E(text[0]) + '</h3>' + text.slice(1).map(function (t) { var hit = cited && quotes.indexOf(t) >= 0; if (hit) found = true; return hit ? '<p class="b-hit"><mark>' + E(t) + '</mark><span class="k-src" aria-hidden="true">1</span></p>' : '<p>' + E(t) + '</p>'; }).join('');
      var pages = []; for (var i = 1; i <= x.pages; i++) pages.push({ title: 'Page ' + i, sub: lead(D.sourceText(x.id, i)[2]), act: 'b-page', arg: x.id + '.' + i + '.n', key: 'page-' + i, current: i === p });
      return Desk.page({
        cls: 'b-p20', head: head, notice: bar,
        body: Desk.panes({ id: 'p20', a: 13, c: 24,
          list: { title: 'Pages', count: x.pages, flush: true, close: true, body: Desk.rows(pages, { label: 'Pages of the source' }) },
          main: { title: 'Page ' + p + ' of ' + x.pages, back: 'list', backLabel: 'All pages', key: 'text-' + p, tools: '<button type="button" class="k-ib" aria-label="Previous page" data-act="b-page"' + (p > 1 ? ' data-arg="' + x.id + '.' + (p - 1) + '.n"' : ' aria-disabled="true"') + '>' + ic('left') + '</button><button type="button" class="k-ib" aria-label="Next page" data-act="b-page"' + (p < x.pages ? ' data-arg="' + x.id + '.' + (p + 1) + '.n"' : ' aria-disabled="true"') + '>' + ic('right') + '</button>' + '<span class="b-info">' + B('About', { size: 's', act: 'v1-show', arg: 'side' }) + '</span>', body: '<article class="b-leaf" lang="de">' + html + '</article>', foot: found ? '<p class="k-sm k-st">' + ic('source') + '<span>The marked text is the quote from your answer. ' + Kit.link('Back to the answer', '#p17') + '</span></p>' : '' },
          side: { title: 'About this source', back: 'main', backLabel: 'Back to the text', body: '<div class="k-stack">' + srcFacts(x, [['State', srcState(x.state)], ['Pages', x.pages], ['Hash of the file', '<span class="k-mono">' + E(x.hash) + '</span>']]) + '<p class="k-sm k-muted">The app shows the text of the source. The official file has the same content with its tables and pictures.</p></div>' }
        })
      });
    },
    mount: function () {
      function key(ev) { if (!/^Arrow(Left|Right)$/.test(ev.key) || ev.ctrlKey || ev.target.closest('.v1-grip,input,select,textarea,dialog,[role=tab]')) return; var b = document.querySelector('.b-p20 .v1-bar-t [aria-label="' + (ev.key === 'ArrowLeft' ? 'Previous' : 'Next') + ' page"]'); if (b && b.getAttribute('aria-disabled') !== 'true') { ev.preventDefault(); b.click(); } }
      document.addEventListener('keydown', key); return function () { document.removeEventListener('keydown', key); };
    }
  });
  on('b-page', function (e, a) { var st = Mock.ctx.state; if (st !== 'ready') return Mock.go('#p20/' + a); Desk.select(a, 'main'); Mock.announce('Page ' + a.split('.')[1]); });

  /* ================================================================ P21 Activity ================================================================ */
  var logKind = 'all', KIND = { all: 'All entries', vault: 'Login and vault', docs: 'Documents and returns', ai: 'Analyst and consent' };
  function kindOf(x) { return x.alarm || /vault|logged|key/i.test(x.action) ? 'vault' : /question|analysis|consent|proposal/i.test(x.action) ? 'ai' : 'docs'; }
  function logTable(ctx, alarm) {
    var l = (alarm ? [D.alarm] : []).concat(D.log).sort(newest).filter(function (x) { return logKind === 'all' || kindOf(x) === logKind; }), day = '', rows = [];
    l.forEach(function (x) {
      var p = x.at.split(', '); if (p[0] !== day) { day = p[0]; rows.push({ group: day === D.now.date ? 'Today, ' + day : day }); }
      rows.push({ cls: x.alarm ? 'b-alarm' : '', cells: ['<time>' + E(p[1]) + '</time>', '<span class="b-act' + (x.alarm ? ' b-act-bad' : x.warn ? ' b-act-warn' : '') + '">' + (x.alarm ? ic('alert', { size: 's' }) : x.warn ? ic('unclear', { size: 's' }) : '') + '<span>' + E(x.action) + (x.alarm ? '. Contact the operator.' : '') + '<small class="b-only">' + E(x.device) + '</small></span></span>', E(x.device), x.what ? E(x.what) + (x.doc && !ctx.locked ? ' ' + Kit.link('Open', '#p06/' + x.doc) : '') : '<span class="k-muted">—</span>'] });
    });
    return table({ caption: 'Access log, newest first', cols: [{ label: 'Time', cls: 'b-time' }, { label: 'What happened' }, { label: 'Device', drop: 2 }, { label: 'Record', drop: 3 }], rows: rows });
  }
  function jobTable(ctx, wait) {
    var g = [['Runs now', ['RUNNING', 'STARTING', 'RESULT_STORED']], ['Waits', ['QUEUED', 'WAITING_UNLOCK']], ['Finished', ['DONE', 'FAILED', 'CANCELLED']]], rows = [], jobs = D.jobs.map(function (j) { return wait && /QUEUED|RUNNING/.test(j.state) && j.id !== 'j1' ? Object.assign({}, j, { state: 'WAITING_UNLOCK' }) : wait && j.id === 'j1' ? Object.assign({}, j, { state: 'RESULT_STORED' }) : j; });
    g.forEach(function (x) {
      var l = jobs.filter(function (j) { return x[1].indexOf(j.state) >= 0; }); if (!l.length) return; rows.push({ group: x[0] });
      l.forEach(function (j) { rows.push({ cells: [two(j.type, ctx.locked ? '' : j.name), ctx.locked && j.state === 'RESULT_STORED' ? '<span class="k-job">' + ic('lock', { size: 's' }) + '<span>Done. The result waits for unlock</span></span>' : Kit.jobState(j.state, { mins: j.mins, code: j.code, job: true, locked: ctx.locked }), j.start ? '<span class="k-nb">' + E(j.start) + '</span>' : '<span class="k-muted">—</span>', j.mins === null ? '<span class="k-muted">—</span>' : '<span class="k-nb">' + j.mins + ' min</span>', '<span class="b-acts">' + (ctx.locked ? '' : /RUNNING|QUEUED/.test(j.state) ? B('Stop', { size: 's', kind: 'quiet', act: 'b-job-stop', arg: j.id }) : j.state === 'FAILED' ? B('Try again', { size: 's', kind: 'quiet', act: 'b-job-again', arg: j.id }) : j.href && j.state === 'DONE' ? B('Open', { size: 's', kind: 'quiet', href: j.href }) : '') + '</span>'] }); });
    });
    return table({ caption: 'Your work', stack: true, cols: [{ label: 'Work' }, { label: 'State' }, { label: 'Start', drop: 2 }, { label: 'Time', r: true, drop: 1 }, { label: 'Actions', end: true }], rows: rows });
  }
  Mock.page('p21', {
    states: D.pages.p21.states.concat(['work-empty']),
    render: function (ctx) {
      var s = ctx.state, wait = s === 'waiting', work = wait || /^work/.test(s), alarm = s === 'alarm'; locked(ctx, wait || (ctx.locked && !ctx.vault.byState));
      var tabs = Kit.linkTabs('Activity', [{ label: 'Access log', href: '#p21', current: !work }, { label: 'Work', href: '#p21-work', current: work }]), running = D.jobs.some(function (j) { return /RUNNING|QUEUED/.test(j.state); });
      var head = { title: 'Activity', tabs: tabs, actions: work && running && s === 'work' && !ctx.locked ? B('Stop all work', { icon: 'stop', act: 'b-stop-all' }) : '' };
      if (s === 'loading') return Desk.loading({ id: 'p21', head: head, c: 22, main: 'Access log', side: 'Check' });
      if (s === 'empty' || s === 'work-empty') return Desk.page({ head: head, body: Desk.sheet(Kit.emptyState('Nothing yet', work ? 'When the app reads a file or answers a question, you see the work here.' : 'Each login, each opened document and each change of your keys will stand here.', ''), { narrow: true }) });
      if (s === 'error') return Desk.page({ head: head, body: Desk.sheet(Kit.errorPanel('The log cannot be shown.', 'New entries are still written. Try again.'), { narrow: true }) });
      if (work) return Desk.page({ cls: 'b-p21', head: head, notice: wait ? Kit.notice('info', '2 tasks wait for unlock.', 'They continue when you open your vault.', { bar: true, icon: 'lock', actions: B('Unlock', { size: 's', act: 'b-unlock' }) }) : '', body: Desk.panes({ id: 'p21w', main: { title: 'Work', flush: true, tools: '<span class="k-sm k-muted">' + (ctx.locked ? 'Names are hidden while the vault is locked' : 'Work for your papers and questions') + '</span>', body: jobTable(ctx, wait) } }) });
      return Desk.page({
        cls: 'b-p21', head: head, notice: alarm ? Kit.notice('danger', 'Safety alarm at ' + D.alarm.at.split(', ')[1] + '.', 'The app found something that must not happen. Contact the operator.', { bar: true, icon: 'alert', actions: Kit.link('Contact', '#p31') }) : '',
        body: Desk.panes({ id: 'p21', c: 22,
          main: { title: 'Access log', flush: true, tools: Kit.select('Show', Object.keys(KIND).map(function (k) { return { value: k, label: KIND[k] }; }), { value: logKind, hideLabel: true, act: 'b-log', id: 'b-log' }) + '<span class="b-info">' + B('Check', { size: 's', act: 'v1-show', arg: 'side' }) + '</span>', body: logTable(ctx, alarm), foot: '<p class="k-sm k-muted">Entries are kept for 12 months. They never hold the name of a document.</p>' },
          side: { title: 'Do you know all of this?', back: 'main', backLabel: 'Back to the log', body: '<div class="b-check"><p>Look for a device or a time that is not yours.</p><h3>Vaults that are open now</h3><ul>' + D.sessions.filter(function (x) { return !(ctx.locked && x.here); }).map(function (x) { return '<li>' + ic('device', { size: 's' }) + '<span><b>' + E(x.device) + '</b><small>Since ' + E(x.start.split(', ')[1]) + (x.here ? ', this browser' : '') + '</small></span></li>'; }).join('') + '</ul><h3>Something is not from you</h3><ol><li>Lock your vault on all devices.</li><li>Remove the key that is lost.</li><li>Tell the operator the time of the entry.</li></ol><div class="k-stack b-col">' + B('Lock everywhere', { icon: 'lock', size: 's', dialog: 'lock-everywhere' }) + B('Open the keys', { icon: 'passkey', size: 's', href: '#p23' }) + '</div></div>' }
        })
      });
    }
  });
  on('b-log', function (e) { logKind = e.value; Mock.refresh(); });
  on('b-job-stop', function (e, a) { find(D.jobs, a).state = 'CANCELLED'; Mock.refresh(); Mock.toast('The work is stopped.'); });
  on('b-job-again', function (e, a) { var j = find(D.jobs, a); j.state = 'QUEUED'; j.start = null; j.mins = null; Mock.refresh(); Mock.toast('The work waits in the queue.'); });
  on('b-stop-all', function () { var o = Mock.dialogs['stop-all'](); o.actions = B('Stop all work', { kind: 'primary', act: 'b-stop-yes' }) + B('Cancel', { act: 'close' }); Mock.dialog(o); });
  on('b-stop-yes', function () { Mock.closeDialog(); D.jobs.forEach(function (j) { if (/RUNNING|QUEUED/.test(j.state)) j.state = 'CANCELLED'; }); Mock.refresh(); Mock.toast('All work is stopped.'); });

  /* ================================================================ P22 General ================================================================ */
  var ROLE = ['Person 1', 'Partner', 'Child', 'Other person'];
  Mock.page('p22', {
    states: D.pages.p22.states.concat(['conflict', 'no-profile']),
    render: function (ctx) {
      var s = ctx.state, shut = locked(ctx, s === 'locked-part' || (ctx.locked && !ctx.vault.byState)), ps = Object.keys(D.persons).map(function (k) { return D.persons[k]; });
      var home = shut ? '<div class="b-shut">' + ic('lock') + '<p><b>Unlock to see this.</b><br><span class="k-sm k-muted">The names of your household are locked in your vault.</span></p>' + unlock('secondary') + '</div>'
        : '<form class="b-inline" data-act="b-vault-name">' + Kit.input('Name of the vault', { id: 'b-vn', value: D.vault.name, attrs: { maxlength: 200 } }) + B('Save the name', { size: 's', submit: true }) + slot('b-s-name') + '</form>' +
          table({ caption: 'Persons of the household', cols: [{ label: 'Person' }, { label: 'Role' }, { label: 'Year of birth', drop: 3 }, { label: 'Actions', end: true }], rows: ps.map(function (p) { return { cells: ['<b>' + E(p.name) + '</b>', E(p.role), p.born ? String(p.born) : '<span class="k-muted">not needed</span>', Kit.menu('Actions for ' + p.name, [{ label: 'Change', icon: 'edit', panel: 'b-person', arg: p.id }, p.id === 'p1' ? null : { label: 'Remove', icon: 'delete', danger: true, line: true, act: 'b-person-del', arg: p.id }])] }; }) }) + '<div>' + B('Add a person', { size: 's', icon: 'plus', panel: 'b-person' }) + '</div>';
      return settings(ctx, {
        title: 'General', errTitle: 'The settings cannot be shown.', body: box(
          set('Profile', s === 'no-profile' ? '' : 'You change this in your login account.', (s === 'no-profile' ? '' : Desk.facts([['Name', E(D.user.name)], ['Email', E(D.user.email)]])) + '<p class="b-under">' + Kit.externalLink('Open the login account', 'https://example.invalid/account', 'the login service') + '</p>') +
          set('Language', 'Answers of the analyst use this language.', '<div class="k-row">' + Kit.segmented('Language', [{ value: 'en', label: 'English' }, { value: 'de', label: 'Deutsch' }], { value: 'en', act: 'b-lang' }) + slot('b-s-lang') + '</div>') +
          set('Theme', 'Saved in this browser only.', '<div class="k-row">' + Kit.segmented('Theme', [{ value: 'system', label: 'System' }, { value: 'light', label: 'Light' }, { value: 'dark', label: 'Dark' }], { value: Mock.theme || 'system', act: 'b-theme' }) + slot('b-s-theme') + '</div>') +
          set('Household', shut ? '' : 'The app uses the names to know whose paper it reads.', home, { id: 'household' }))
      });
    },
    mount: function (el, ctx) { if (ctx.state === 'conflict') setTimeout(function () { if (Mock.ctx.id === 'p22' && Mock.ctx.state === 'conflict') Mock.dialog(conflictName()); }, 0); }
  });
  function conflictName() { return { even: true, title: 'This was changed in another window or on another device.', body: '<p>Name of the vault</p><div class="k-now" style="margin-top:var(--space-4)"><div><small>There now</small><b>TEST Household 2</b></div><span></span><div><small>Yours</small><b>' + E(D.vault.name) + '</b></div></div>', actions: B('Keep what is there', { act: 'b-keep' }) + B('Use mine', { act: 'close-toast', arg: 'Saved' }) }; }
  on('b-keep', function () { D.vault.name = 'TEST Household 2'; Mock.closeDialog(); Mock.go('#p22'); Mock.toast('Your change was not saved.'); });
  on('b-vault-name', function () { var v = val('b-vn'); if (!v) return wrong('b-vn', 'Write a name.'); D.vault.name = v; saved('b-s-name'); });
  on('b-lang', function (e, a) { if (a === 'de') Mock.toast('This mock-up is in English. The app has all texts in both languages.'); else saved('b-s-lang'); });
  on('b-theme', function (e, a) { Mock.setTheme(a); saved('b-s-theme'); });
  Mock.panelDef('b-person', function (id) { var p = D.persons[id] || {}; return { title: id ? 'Change the person' : 'Add a person', body: Kit.input('Name', { id: 'b-pn', value: p.name || '', attrs: { maxlength: 200 }, hint: 'As it stands on the papers.' }) + Kit.radios('Role', ROLE.map(function (r) { return { value: r, label: r, disabled: r === 'Person 1' && id !== 'p1' }; }), { value: p.role || 'Child', name: 'b-pr' }) + Kit.yearInput('Year of birth, only for a child', { id: 'b-py', value: p.born || '' }), foot: B('Save', { kind: 'primary', act: 'b-person-save', arg: id || '' }) + B('Cancel', { act: 'close-panel' }) }; });
  on('b-person-save', function (e, a) { var n = val('b-pn'), r = document.querySelector('[name="b-pr"]:checked'), y = val('b-py'); if (!n) return wrong('b-pn', 'Write the name.'); if (y && !/^19\d\d$/.test(y)) return wrong('b-py', 'Write four digits, for example 1970.'); var id = a || 'n' + Object.keys(D.persons).length; D.persons[id] = { id: id, name: n, role: r.value, born: y ? +y : null }; Mock.closePanel(); Mock.refresh(); Mock.toast('Saved'); });
  on('b-person-del', function (e, a) { var p = D.persons[a], n = D.docs.filter(function (d) { return d.person === a; }).length; Mock.dialog({ title: 'Remove ' + p.name + '?', body: '<p>' + (n ? plural(n, 'document') + (n === 1 ? ' belongs' : ' belong') + ' to this person. Give ' + (n === 1 ? 'it' : 'them') + ' to another person first.' : 'No document belongs to this person.') + '</p>', actions: n ? B('Show the documents', { kind: 'primary', href: '#p05' }) + B('Close', { act: 'close' }) : B('Remove person', { kind: 'danger', act: 'b-person-gone', arg: a }) + B('Cancel', { act: 'close' }) }); });
  on('b-person-gone', function (e, a) { delete D.persons[a]; Mock.closeDialog(); Mock.refresh(); Mock.toast('The person is removed.'); });

  /* ================================================================ P23 Keys ================================================================ */
  var KI = { passkey: 'passkey', hardware: 'hardware', recovery: 'paperkey' }, KW = { passkey: 'Passkey', hardware: 'Hardware key', recovery: 'Recovery key' }, KS = { ACTIVE: 'Tested, opens your vault', UNTESTED: 'Not finished, not tested' };
  var rmKey = '', newKey = null, gone = '';
  Mock.page('p23', {
    states: D.pages.p23.states.concat(['damaged']),
    keys: [['↑ ↓', 'Move'], ['Enter', 'Show the key']],
    render: function (ctx) {
      var s = ctx.state, shut = locked(ctx, s === 'locked-part' || (ctx.locked && !ctx.vault.byState)), few = s === 'too-few', busy = s === 'changing', bad = s === 'damaged';
      var l = few ? D.keys.filter(function (k) { return k.id === 'k1' || k.id === 'k3'; }) : D.keys, act = l.filter(function (k) { return k.state === 'ACTIVE'; }), x = l.filter(function (k) { return k.id === ctx.arg; })[0] || l[0];
      var why = shut ? 'Unlock to change keys.' : busy ? 'New keys are being set. Try again in a few minutes.' : bad ? 'The list of your keys is damaged.' : '', name = function (k) { return shut ? KW[k.kind] : k.name; };
      var only = x.state === 'ACTIVE' && (x.kind === 'recovery' || act.filter(function (k) { return k.kind !== 'recovery'; }).length < 2);
      var side = shut ? undefined : { title: 'Key', back: 'main', backLabel: 'All keys', key: 'key-' + x.id, body: '<div class="k-stack"><p class="b-key-i">' + ic(KI[x.kind], { size: 'l' }) + '</p><h3 class="b-side-t">' + E(x.name) + '</h3>' + Desk.facts([['Kind', KW[x.kind]], ['State', KS[x.state]], ['Made on', E(x.made)], ['Last use', x.used ? E(x.used) : '<span class="k-muted">not used yet</span>'], ['Where it is', E(x.where.charAt(0).toUpperCase() + x.where.slice(1))]]) +
          (x.state === 'UNTESTED' ? Kit.notice('warning', 'This key does not open your vault yet.', 'Test it once. Then it counts.', { actions: why ? '' : B('Test this key', { size: 's', act: 'b-key-test', arg: x.id }) }) : x.where.indexOf('cloud') > 0 ? Kit.notice('info', 'This passkey is stored in your cloud account.', 'Protect this account well.') : x.kind === 'recovery' ? '<p class="k-sm">The app cannot show this key again. If you lost the paper, make a new key.</p>' : '') + '</div>',
        foot: x.kind === 'recovery' ? B('New recovery key', { size: 's', act: 'b-rk-start', off: why || undefined }) : B('Remove', { size: 's', icon: 'delete', act: 'b-key-rm', arg: x.id, off: why || (only ? 'One passkey and one recovery key must stay. Add a new one first.' : undefined) }) };
      var notice = busy ? Kit.notice('info', 'New keys: 6 of 28 documents done.', 'You can go on working. It continues at the next unlock.', { bar: true, icon: 'passkey' }) : bad ? Kit.notice('danger', 'The list of your keys was changed in a wrong way.', 'Nothing was done. Contact the operator.', { bar: true, actions: Kit.link('Contact', '#p31') }) : gone ? Kit.notice('info', '“' + gone + '” no longer opens your vault.', 'Now delete the passkey on the device itself. It still exists there.', { bar: true, actions: B('Done', { size: 's', act: 'b-gone' }) }) : '';
      return settings(ctx, {
        title: 'Keys', c: 23, flush: true, notice: notice, errTitle: 'The keys cannot be shown.', side: side,
        tools: shut ? '' : why ? B('Add a key', { size: 's', icon: 'plus', off: why }) : Kit.menu('Add a key', [{ label: 'Add a passkey', icon: 'passkey', panel: why ? undefined : 'b-key-add', arg: 'passkey', toast: why || undefined }, { label: 'Add a hardware key', icon: 'hardware', panel: why ? undefined : 'b-key-add', arg: 'hardware', toast: why || undefined }, { label: 'New recovery key', icon: 'paperkey', act: why ? undefined : 'b-rk-start', toast: why || undefined }], { text: true }),
        body: '<div class="b-keys"><p class="b-law">' + E(D.promises.lost) + '</p>' + (shut ? '<div class="b-shut">' + ic('lock') + '<p><b>Unlock to see names and change keys.</b></p>' + unlock() + '</div>' : '') +
          '<h3 class="b-h">' + (shut ? 'Your keys' : plural(act.length, 'key') + (act.length === 1 ? ' opens' : ' open') + ' your vault now') + '</h3>' + Desk.rows(l.map(function (k) { return { title: name(k), sub: (shut ? '' : KW[k.kind] + ', ') + (k.kind === 'recovery' ? 'made on ' + k.made : k.used && !shut ? 'last use ' + k.used : 'made on ' + k.made), icon: ic(KI[k.kind]), side: k.state === 'ACTIVE' ? '<span class="k-st">' + ic('tick', { size: 's' }) + 'Tested</span>' : '<span class="k-st b-unf">' + ic('unclear', { size: 's' }) + 'Not finished</span>', act: shut ? undefined : 'b-key', arg: k.id, key: k.id, current: !shut && k === x }; }), { label: 'Keys' }) +
          (shut ? '' : '<div class="b-lost"><div><h3>Lost or stolen?</h3><p class="k-sm">Remove the key here. The app then locks each document again with new keys.</p></div>' + B('What to do', { size: 's', panel: 'b-lost' }) + '</div>') + '</div>'
      });
    }
  });
  on('b-key', function (e, a) { Desk.select(a, 'side'); });
  on('b-gone', function () { gone = ''; Mock.refresh(); });
  on('b-key-rm', function (e, a) { var k = find(D.keys, a); if (k.state === 'ACTIVE') { rmKey = a; return Mock.dialog('remove-key', a); } Mock.dialog({ title: 'Remove “' + k.name + '”?', body: '<p>This key was never finished. It does not open your vault, so nothing else changes.</p>', actions: B('Remove key', { kind: 'danger', act: 'b-key-gone', arg: a }) + B('Cancel', { act: 'close' }) }); });
  on('b-key-gone', function (e, a) { D.keys = D.keys.filter(function (k) { return k.id !== a; }); Mock.closeDialog(); Mock.refresh(); Mock.toast('The key is removed.'); });
  on('b-key-test', function (e, a) { newKey = { test: a }; Mock.fresh['b-test'] = { t: 'You want to test this key.', done: 'The key opens your vault. It counts from now on.' }; Mock.dialog('passkey-wait', 'b-test'); });
  Mock.panelDef('b-key-add', function (kind) {
    var hw = kind === 'hardware'; return { title: hw ? 'Add a hardware key' : 'Add a passkey', body: '<div class="k-stack">' + Kit.runSteps([{ state: 'now', text: 'Name the key' }, { state: 'wait', text: 'Confirm with a key that you have' }, { state: 'wait', text: hw ? 'Make the key: put it in and touch it' : 'Make the passkey on this device' }, { state: 'wait', text: 'Test it once' }]) + Kit.input(hw ? 'Name of the hardware key' : 'Name of the device', { id: 'b-kn', attrs: { maxlength: 200 }, placeholder: hw ? 'TEST key in the drawer' : 'TEST tablet', hint: 'So that you know later which key this is.' }) + '<p class="k-sm k-muted">Your device asks three times: once to make the key and twice to test it.</p></div>', foot: B('Go on', { kind: 'primary', act: 'b-key-new', arg: hw ? 'hardware' : 'passkey' }) + B('Cancel', { act: 'close-panel' }) };
  });
  on('b-key-new', function (e, a) { var n = val('b-kn'); if (!n) return wrong('b-kn', 'Give the key a name.'); newKey = { name: n, kind: a }; Mock.fresh['add-key'].done = 'The key is added and tested. ' + (D.keys.filter(function (k) { return k.state === 'ACTIVE'; }).length + 1) + ' keys open your vault now.'; Mock.dialog('fresh-check', 'add-key'); });
  // new recovery key: confirm, print, type it back. The old key is valid until the test is passed.
  on('b-rk-start', function () { Mock.dialog('fresh-check', 'recovery-key'); });
  Mock.panelDef('b-rk', function (step) {
    var n = D.recoveryKey.number + 1; step = +step || 1;
    return { title: 'New recovery key', body: '<div class="k-stack">' + Kit.stepper(['Print', 'Check', 'Done'], step) + [
      Kit.recoverySheet({ number: n }).replace(D.recoveryKey.date, D.now.date) + '<p><b>The app shows this key only now.</b> Do not take a photo and do not send it by email.</p><p class="k-sm k-muted">Key no. ' + (n - 1) + ' stays valid until you have checked the new one. If you cannot print, write the key by hand. It has 36 characters.</p>',
      '<p class="k-lg"><b>Type the key from the paper.</b></p><p>The key is hidden now. This proves that your paper is right.</p>' + Kit.recoveryInput(),
      Kit.notice('info', 'Key no. ' + n + ' opens your vault.', 'The old paper no longer works. Destroy it.', { icon: 'tick' }) + '<p>Keep the new paper where you keep your passport.</p>'][step - 1] + '</div>',
    foot: step === 1 ? B('I have the key on paper', { kind: 'primary', act: 'b-rk', arg: 2 }) + B('Print', { icon: 'print', act: 'print' }) : step === 2 ? B('Check the key', { kind: 'primary', act: 'b-rk', arg: 3 }) + B('Show the key again', { act: 'b-rk', arg: 1 }) : B('Done', { kind: 'primary', act: 'b-rk-done' }) };
  });
  on('b-rk', function (e, a) {
    if (+a === 3) { var bad = 0; for (var i = 9; i; i--) if (document.getElementById('rk' + i).value.trim().toUpperCase() !== 'TEST') bad = i; if (bad) { var h = document.querySelector('.k-keyin').parentNode, er = h.querySelector('.k-er'); if (er) er.remove(); h.insertAdjacentHTML('beforeend', '<p class="k-er" role="alert">' + ic('cross', { size: 's' }) + '<span>Group ' + bad + ' is not right. Compare it with the paper. In this mock-up each group is TEST.</span></p>'); return document.getElementById('rk' + bad).focus(); } }
    Mock.panel('b-rk', a);
  });
  on('b-rk-done', function () { D.recoveryKey.number++; var k = find(D.keys, 'k3'); k.name = 'Recovery key no. ' + D.recoveryKey.number; k.made = D.now.date; Mock.closePanel(); Mock.refresh(); Mock.toast('The new recovery key is ready.', { icon: 'paperkey' }); });
  Mock.panelDef('b-lost', function () { return { title: 'Lost or stolen key', body: '<div class="k-stack"><p>Do these steps in this order. You need one other key.</p>' + Kit.runSteps([{ state: 'wait', text: 'Lock everywhere', sub: 'All open vaults close, also on the lost device.' }, { state: 'wait', text: 'Remove the lost key', sub: 'The app makes a new vault key and ends all other sessions.' }, { state: 'wait', text: 'The app locks each document again', sub: 'This is the full new encryption. It runs while you work and continues at the next unlock.' }, { state: 'wait', text: 'Add a new key', sub: 'So that you have two again.' }]) + '<p class="k-sm">A person who has the lost key and an old copy of our database can still read what was stored then.</p></div>', foot: B('Lock everywhere', { kind: 'primary', dialog: 'lock-everywhere' }) + B('Close', { act: 'close-panel' }) }; });
  document.addEventListener('mock:fresh', function (ev) {
    var what = ev.detail, k;
    if (what === 'b-test' && newKey) { k = find(D.keys, newKey.test); k.state = 'ACTIVE'; k.used = NOW; newKey = null; Mock.refresh(); }
    if (what === 'add-key' && newKey) { k = { id: 'k' + (D.keys.length + 10), kind: newKey.kind, name: newKey.name, made: D.now.date, used: NOW, where: newKey.kind === 'hardware' ? 'only on this key' : 'only on this device', state: 'ACTIVE' }; D.keys.push(k); newKey = null; Mock.closePanel(); Mock.go('#p23/' + k.id); }
    if (what === 'remove-key' && rmKey) { k = find(D.keys, rmKey); gone = k.name; D.keys = D.keys.filter(function (x) { return x !== k; }); D.sessions = D.sessions.filter(function (x) { return x.here; }); rmKey = ''; Mock.go('#p23'); Mock.refresh(); }
    if (what === 'recovery-key') Mock.panel('b-rk', 1);
    if (what === 'consent' && apBack && apBack.at === Mock.ctx.id) setTimeout(function () { Mock.dialog('b-approval-back'); }, 60);
    if (what === 'consent' && giving) { D.consents.forEach(function (c) { if (c.purpose === find(D.consents, giving).purpose && c.state === 'ACTIVE') { c.state = 'WITHDRAWN'; c.back = D.now.date; } }); k = find(D.consents, giving); k.state = 'ACTIVE'; k.given = D.now.date; k.back = null; k.provider = D.providers[0].id; giving = ''; if (Mock.ctx.id === 'p25') { if (Mock.ctx.state === 'outdated') Mock.go('#p25'); else Mock.refresh(); } }
  });

  /* ================================================================ P24 Sessions ================================================================ */
  Mock.page('p24', {
    render: function (ctx) {
      var s = ctx.state, none = s === 'empty' || !D.sessions.length; if (s !== 'loading') locked(ctx, none || (ctx.locked && !ctx.vault.byState));
      var mins = function (e) { var t = e.end.split(':'), n = D.now.time.split(':'); return Math.max(0, (t[0] - n[0]) * 60 + +t[1] - n[1]); }, l = D.sessions.filter(function (x) { return !(ctx.locked && x.here); });
      return settings(ctx, {
        title: 'Sessions', count: none ? 0 : l.length, tools: none ? '' : B('Lock everywhere', { size: 's', icon: 'lock', dialog: 'lock-everywhere' }), errTitle: 'The sessions cannot be shown.',
        body: none ? Kit.emptyState('No vault is open.', 'When you unlock your vault on a device, the session stands here until it ends.', unlock()) : '<div class="b-c"><p class="b-lead">Your vault is open on ' + plural(l.length, 'device') + '. Each session ends by itself after 60 minutes.</p><ul class="b-ses">' + l.map(function (x) {
          var m = mins(x); return '<li><div class="b-ses-h">' + ic('device', { size: 'l' }) + '<div><h3>' + E(x.device) + '</h3>' + (x.here ? Kit.tag('This browser', { icon: 'tick' }) : '') + '</div></div><div class="b-ses-b">' + Kit.meter({ label: m + ' minutes left', text: 'opened ' + x.start.split(', ')[1] + ', ends ' + x.end, parts: [{ w: 100 * m / 60 }] }) + '</div>' + (x.here ? B('Lock now', { size: 's', act: 'lock' }) : B('End', { size: 's', act: 'b-ses-end', arg: x.id })) + '</li>';
        }).join('') + '</ul><div class="b-after"><p>End a session that you do not know, and then remove the lost key.</p>' + '<div class="k-row">' + Kit.link('Open the keys', '#p23') + B('See the warning before the end', { kind: 'quiet', size: 's', dialog: 'session-ends' }) + '</div></div></div>'
      });
    }
  });
  on('b-ses-end', function (e, a) { var x = find(D.sessions, a); D.sessions = D.sessions.filter(function (y) { return y !== x; }); Mock.refresh(); Mock.toast('The session is ended: ' + x.device); });

  /* ================================================================ P25 AI ================================================================ */
  var giving = '', back = '';
  var WHAT = { READ_UPLOADS: 'The AI finds type, year, person, issuer and amounts in each new upload.', ANALYST: 'The AI answers a question with the papers that you approve for it.' };
  Mock.page('p25', {
    states: D.pages.p25.states.concat(['limit100', 'locked-part']),
    render: function (ctx) {
      var s = ctx.state, shut = locked(ctx, s === 'locked-part' || (ctx.locked && !ctx.vault.byState)), p = D.providers[0], b = s === 'limit80' ? D.budget80 : s === 'limit100' ? D.budgetFull : D.budget, old = s === 'outdated';
      if (s === 'no-provider') return settings(ctx, { title: 'AI', body: Kit.emptyState('No AI provider is set up.', 'The app works without AI. You then type the values yourself. The operator can set up a provider.', B('Open the documents', { kind: 'primary', href: '#p05' })) });
      var row = function (id) {
        var c = find(D.consents, id), st = old && c.state === 'ACTIVE' ? 'OUTDATED' : c.state, yes = st === 'ACTIVE';
        return '<li><div class="b-con-t"><h4>' + E(c.purpose) + '</h4><p class="k-sm k-muted">' + WHAT[id] + '</p></div><div class="b-con-s"><span class="k-st"><b>' + (yes ? Kit.dot('checked') + 'You agreed' : st === 'OUTDATED' ? ic('unclear', { size: 's' }) + 'Out of date' : Kit.dot('none') + 'No consent') + '</b></span><small>' + (yes || st === 'OUTDATED' ? 'Given on ' + c.given : c.back ? 'Taken back on ' + c.back : 'Never given') + ', text version ' + c.version + '</small></div><div class="b-con-a">' + (yes ? B('Take back', { size: 's', act: 'b-back', arg: id }) : B(st === 'OUTDATED' ? 'Agree again' : 'Give consent', { size: 's', act: 'b-give', arg: id, off: shut ? 'Unlock your vault first.' : undefined })) + (st === 'OUTDATED' ? B('Take back', { size: 's', kind: 'quiet', act: 'b-back', arg: id }) : '') + '</div></li>';
      };
      var past = D.consents.filter(function (c) { return !WHAT[c.id]; });
      return settings(ctx, {
        title: 'AI', c: 22, errTitle: 'The AI settings cannot be shown.', errText: 'Your consents are not changed. Try again.',
        notice: old ? Kit.notice('warning', 'The provider changed (country, storage time or text).', 'Agree again to go on. Until then no text is sent.', { bar: true }) : s === 'limit100' ? Kit.notice('warning', 'The monthly AI limit is reached.', 'No AI call starts before ' + b.resets + '.', { bar: true }) : s === 'limit80' ? Kit.notice('info', Math.round(100 * b.used / b.limit) + '% of the monthly AI limit is used.', 'CHF ' + D.fmt(b.used) + ' of CHF ' + D.fmt(b.limit) + '. At 100% no AI call starts.', { bar: true }) : '',
        tools: '<span class="b-info">' + B('Cost', { size: 's', act: 'v1-show', arg: 'side' }) + '</span>',
        body: box(set('Your consents', 'Only one consent for each purpose is active. A new provider replaces the old one.', '<ul class="b-con">' + ['READ_UPLOADS', 'ANALYST'].map(row).join('') + '</ul>' + (past.length ? Kit.disclosure('Earlier consents', '<ul class="k-sm">' + past.map(function (c) { return '<li>' + E(c.purpose + ', ' + find(D.providers, c.provider).name + ': given on ' + c.given + ', taken back on ' + c.back) + '</li>'; }).join('') + '</ul>') : ''), { wide: true }) +
          set('Provider', 'Your papers go to this company, but only after your yes.', '<div class="b-prov">' + D.providers.slice().sort(function (x, y) { return x.id > y.id ? 1 : -1; }).map(function (x) { var on = x === p; return '<div class="b-prov-c"' + (on ? ' data-on' : '') + '><label class="k-rd"><input type="radio" name="b-prov" value="' + x.id + '"' + (on ? ' checked' : '') + '><span><b>' + E(x.name) + '</b><small>' + E(x.model) + '</small></span></label>' + Desk.facts([['Processed in', E(x.country)], ['Stored in', E(x.storage)], ['Storage time', '<b>' + E(x.retention) + '</b>'], ['Terms', Kit.externalLink('Read the terms', x.terms, x.name)]]) + '</div>'; }).join('') + '</div>', { wide: true })),
        side: { title: 'Cost of ' + b.month, back: 'main', body: s === 'cost-unknown' ? '<div class="k-stack">' + Kit.notice('warning', 'The cost cannot be read.', 'No AI call starts until then.') + '<div>' + B('Try again', { size: 's', act: 'reload' }) + '</div></div>' : '<div class="k-stack">' + '<p class="b-big">' + M(b.used) + '<span>used</span></p>' + Kit.costMeter(b) + Desk.facts([['Reserved', M(b.reserved)], ['Left', M(b.limit - b.used - b.reserved)], ['Starts again on', b.resets]]) + '<p class="k-sm k-muted">Calculated with our price list. Reserved is the cost of a run that is not finished yet.</p><form class="b-limit" data-act="b-limit">' + Kit.moneyInput('Your limit for each month', { id: 'b-lim', value: b.limit, hint: 'The operator permits at most CHF ' + D.fmt(b.highest) + '.' }) + '<div class="k-row">' + B('Save the limit', { size: 's', submit: true }) + slot('b-s-lim') + '</div></form></div>' }
      });
    },
    mount: function (el) {
      function change(ev) { if (ev.target.name !== 'b-prov') return; var x = find(D.providers, ev.target.value); Mock.dialog({ title: 'Change to ' + x.name + '?', body: '<p>Your consents for ' + E(D.providers[0].name) + ' end. The app asks you again before it sends anything to the new provider.</p>' + Kit.providerFacts(x.id).replace('<dl', '<dl style="margin-top:var(--space-5)"'), actions: B('Change the provider', { kind: 'primary', act: 'b-prov', arg: x.id }) + B('Cancel', { act: 'b-prov-no' }) }); }
      el.addEventListener('change', change); return function () { el.removeEventListener('change', change); };
    }
  });
  on('b-prov-no', function () { Mock.closeDialog(); Mock.refresh(); });
  on('b-prov', function (e, a) { D.providers.sort(function (x) { return x.id === a ? -1 : 1; }); D.consents.forEach(function (c) { if (c.state === 'ACTIVE') { c.state = 'WITHDRAWN'; c.back = D.now.date; } }); Mock.closeDialog(); Mock.refresh(); Mock.toast('The provider is changed. Give your consent to go on.'); });
  on('b-give', function (e, a) { giving = a; Mock.dialog(a === 'ANALYST' ? 'ai-consent-analyst' : 'ai-consent-read'); });
  on('b-back', function (e, a) { back = a; var o = Mock.dialogs['withdraw-consent'](a); o.body = '<p><b>' + E(find(D.consents, a).purpose) + '</b></p>' + o.body; o.actions = B('Take back', { kind: 'primary', act: 'b-back-yes' }) + B('Cancel', { act: 'close' }); Mock.dialog(o); });
  on('b-back-yes', function () { var c = find(D.consents, back); c.state = 'WITHDRAWN'; c.back = D.now.date; Mock.closeDialog(); Mock.refresh(); Mock.toast('The consent is taken back.'); });
  on('b-limit', function () { var x = Mock.parseMoney(val('b-lim')); if (x === null) return wrong('b-lim', "Write the amount like 1'234.50"); if (x > D.budget.highest) return wrong('b-lim', 'The operator permits at most CHF ' + D.fmt(D.budget.highest) + '.'); D.budget.limit = x; Mock.refresh(); saved('b-s-lim'); });

  /* ================================================================ P26 Export ================================================================ */
  function exportList() {
    var pages = D.docs.reduce(function (n, d) { return n + d.pages; }, 0), hand = D.questions.length;
    return '<ul class="b-in">' + [['document', 'The original files', plural(D.docs.length, 'file')], ['source', 'The text of each page', plural(pages, 'page')], ['calculated', 'All values with their state and history', plural(Object.keys(D.values).length, 'value')], ['frozen', 'Frozen returns', plural(D.years.filter(function (y) { return y.frozen; }).length, 'return')], ['analyst', 'Questions and answers', plural(D.runs.length, 'answer')], ['question', 'Open questions with their facts', plural(hand, 'question')]].map(function (x) { return '<li>' + ic(x[0]) + '<span>' + x[1] + '</span><b>' + x[2] + '</b></li>'; }).join('') + '</ul>';
  }
  var parts = {};
  Mock.page('p26', {
    states: D.pages.p26.states.concat(['part-running', 'expired']),
    render: function (ctx) {
      var s = ctx.state, x = D.export, made = s === 'parts' || s === 'part-running', warn = '<div class="b-warn">' + ic('open', { size: 'l' }) + '<p><b>The files are not encrypted.</b> Keep them in a safe place. Everyone who has the files can read them.</p></div>';
      if (s === 'empty') return settings(ctx, { title: 'Export', body: Kit.emptyState('There is nothing to export.', 'Your vault has no document yet.', B('Upload documents', { kind: 'primary', icon: 'add', panel: 'upload' })) });
      var prep = s === 'planning' ? B('Making the list of parts...', { kind: 'primary', busy: true }) : B('Prepare the export', { kind: 'primary', icon: 'passkey', dialog: 'fresh-check', arg: 'export' });
      var st = function (p) { return s === 'part-running' ? (p.n === 1 ? 'runs' : 'no') : parts[p.n] || p.state; };
      var list = '<section class="b-parts"><h3>' + plural(x.parts.length, 'part') + ', ' + E(x.size) + ' together</h3><ol>' + x.parts.map(function (p) { var z = st(p); return '<li><b class="b-part-n">' + p.n + '</b><div><b>TEST-Export-Teil-' + p.n + '.zip</b><p class="k-sm k-muted">' + E(p.size) + '. ' + (z === 'runs' ? 'Is loaded now' : z === 'started' ? 'Started' : 'Not loaded') + '</p></div>' + (z === 'runs' ? Kit.work() : B(z === 'started' ? 'Download again' : 'Download', { size: 's', icon: 'download', act: 'b-part', arg: p.n, off: z === 'no' ? 'Wait until the first part is ready.' : undefined })) + '</li>'; }).join('') + '</ol><p class="k-sm">The app cannot see if your browser saved the file. Look in your download folder.</p><p class="k-sm k-muted">The list is valid until ' + E(x.validUntil) + '. If your vault locks, a part that runs can finish. Unlock again for the next part.</p></section>';
      return settings(ctx, {
        title: 'Export', errTitle: 'The export cannot be prepared.', errText: 'Your documents are not affected. Try again.',
        body: '<div class="b-c">' + (s === 'expired' ? Kit.notice('warning', 'The list of parts is no longer valid.', 'Prepare the export again.', { cls: 'b-gap' }) : '') + '<p class="b-lead">Take all that is in your vault with you. The files open without this app.</p><div class="b-exp"><div>' + (made ? list : '<h3 class="b-h2">What is inside</h3>' + exportList()) + '</div><div>' + warn + (made ? Kit.disclosure('What is inside', exportList()) : '<div class="b-exp-go">' + prep + '<p class="k-sm">You confirm with your key. The size is about ' + E(x.size) + '.</p><p class="k-sm b-phone">Use a computer for a large export.</p></div>') + '</div></div></div>'
      });
    }
  });
  on('b-part', function (e, a) { parts[a] = 'started'; Mock.refresh(); Mock.toast('The app would download part ' + a + ' here.', { icon: 'download' }); });

  /* ================================================================ P27 Account ================================================================ */
  var way = 'key';
  Mock.page('p27', {
    states: D.pages.p27.states.concat(['fresh-login', 'no-vault']),
    render: function (ctx) {
      var s = ctx.state, closing = s === 'closing' || s === 'running'; locked(ctx, closing || s === 'no-vault' || (ctx.locked && !ctx.vault.byState));
      if (closing) return Desk.page({ cls: 'b-p27 b-noun', head: { title: 'Account' }, body: Desk.sheet('<section class="b-close">' + (s === 'running' ? '<p class="b-close-w">' + Kit.work() + 'The deletion runs</p><h2>The deletion runs. It cannot be stopped.</h2><p>Your keys are destroyed first. After that nobody can open your documents any more. Then the app removes the files.</p><p class="k-muted">You can close this window.</p>' : '<p class="b-close-w">' + ic('clock') + 'Asked for on ' + D.closing.requested + '</p><h2>Your account is deleted on ' + D.closing.date + '.</h2><p>Until then you can change your mind. Your vault stays locked during this time.</p><div class="k-row">' + B('Cancel the deletion', { kind: 'primary', act: 'b-close-no' }) + '</div>') + '</section>') });
      if (s === 'confirm') return settings(ctx, { title: 'Delete my account', body: '<div class="b-c"><div class="b-del"><h3>This deletes ' + plural(D.docs.length, 'document') + ' and all keys, now and for good.</h3><p>We cannot bring anything back, not even one hour later.</p>' + Kit.input('Type DELETE to confirm', { id: 'b-del', attrs: { autocapitalize: 'characters', spellcheck: 'false' } }) + '<div class="k-row">' + B('Delete my account', { kind: 'danger', act: 'b-del-acc' }) + B('Keep my account', { href: '#p27' }) + '</div></div></div>' });
      var noVault = s === 'no-vault', w = noVault ? 'login' : way, li = function (l) { return '<ul>' + l.map(function (x) { return '<li>' + x + '</li>'; }).join('') + '</ul>'; };
      return settings(ctx, {
        title: 'Account', cls: noVault ? 'b-noun' : '', errTitle: 'The account cannot be shown.', errText: 'Nothing was deleted. Try again.',
        body: '<div class="b-c">' + (s === 'fresh-login' ? Kit.notice('warning', 'Log in again to confirm that it is you.', 'After the login you come back to this page.', { cls: 'b-gap', actions: B('Log in again', { size: 's', href: '#p27-closing' }) }) : '') + '<h3 class="b-h2">Delete my account</h3><div class="b-goes"><section><h4>' + ic('delete') + 'This is deleted</h4>' + li(['All documents, their text and their values', 'Frozen returns, questions and answers', 'All keys, also the recovery key', 'Your name and your email']) + '</section><section><h4>' + ic('history') + 'This stays for some time</h4>' + li(['The access log for 12 months, without your name', 'Locked copies in backups for max 35 days', 'Text at the AI provider, by its own rules: ' + E(D.providers[0].retention)]) + '</section></div>' +
          '<div class="b-first"><p><b>Take your papers with you first.</b><br><span class="k-sm">After the deletion there is no copy.</span></p>' + B('Export first', { size: 's', icon: 'export', href: '#p26' }) + '</div>' +
          (noVault ? '<p>You have no vault yet. The way goes over a new login.</p>' : Kit.radios('Can you use a passkey or the recovery key?', [{ value: 'key', label: 'Yes', hint: 'You confirm with your key. The account is deleted at once.' }, { value: 'login', label: 'No, I lost all keys', hint: 'You log in again. The account is deleted after 7 days, and you can cancel until then.' }], { value: way, name: 'b-way' })) + '<div class="b-del-go">' + (w === 'key' ? B('Go on to delete', { kind: 'danger', href: '#p27-confirm' }) : B('Log in again', { kind: 'danger', act: 'b-login' })) + '</div></div>'
      });
    },
    mount: function (el) { function change(ev) { if (ev.target.name === 'b-way') { way = ev.target.value; Mock.refresh(); var r = document.querySelector('[name="b-way"]:checked'); if (r) r.focus(); } } el.addEventListener('change', change); return function () { el.removeEventListener('change', change); }; }
  });
  on('b-del-acc', function () { if (val('b-del') !== 'DELETE') return wrong('b-del', 'Type the word DELETE in capital letters.'); Mock.dialog('fresh-check', 'delete-account'); });
  on('b-login', function () { Mock.go('#p27-closing'); Mock.toast('The login page would open here. You are back after a new login.', { icon: 'user' }); });
  on('b-close-no', function () { Mock.go('#p27'); Mock.toast('The deletion is cancelled. Your account stays.'); });

  /* ================================================================ P28 Corpus editor: sources, P29 one source ================================================================ */
  function admin(ctx, o) { return Desk.page({ cls: 'b-admin b-' + ctx.id, notice: o.notice, head: Object.assign({ title: 'Administration', meta: '<p>These pages give no access to a vault.</p>' }, o.head), body: Desk.panes(Object.assign({ id: ctx.id, a: 13, list: Desk.adminList(ctx.id) }, o.panes)) }); }
  Mock.page('p28', {
    keys: [['↑ ↓', 'Move'], ['Enter', 'Open']],
    render: function (ctx) {
      var s = ctx.state, l = D.admin.sources, add = B('Add a source', { size: 's', icon: 'plus', panel: 'b-src-add', kind: s === 'empty' ? 'primary' : 'secondary' });
      if (s === 'loading') return Desk.loading({ id: 'p28', head: { title: 'Administration' }, a: 13, c: 20, list: 'Administration', main: 'Sources', side: 'Missing' });
      if (s === 'empty' || s === 'error') return admin(ctx, { panes: { main: { title: 'Sources', back: 'list', body: s === 'empty' ? Kit.emptyState('No source yet.', 'Add the first official source. The analyst can use it after you approved a version.', add) : Kit.errorPanel('The sources cannot be shown.', 'Nothing was changed. Try again.') } } });
      return admin(ctx, { panes: { c: 20,
        main: { title: 'Sources', count: l.length, tools: add + '<span class="b-info">' + B('Missing', { size: 's', act: 'v1-show', arg: 'side' }) + '</span>', back: 'list', backLabel: 'Administration', flush: true, body: table({ caption: 'Official sources', stack: true, cols: [{ label: 'Title', sort: true }, { label: 'Publisher', sort: true, drop: 2 }, { label: 'Level', drop: 1 }, { label: 'Year', sort: 'desc' }, { label: 'Approved' }, { label: 'Drafts' }], rows: l.map(function (x) { return { key: x.id, act: 'go', arg: 'p29/' + x.id, cells: [two(x.title, x.publisher + ', ' + x.level, 'de', true), E(x.publisher), E(x.level), String(x.year), x.state === 'WITHDRAWN' ? srcState('WITHDRAWN') : E(x.approved), x.drafts ? '<b class="k-nb">' + plural(x.drafts, 'draft') + '</b>' : '<span class="k-muted k-nb">No draft</span>'] }; }) }) },
        side: { title: 'Needed and missing', count: D.admin.missingNeeds.length, back: 'main', backLabel: 'Sources', body: '<div class="k-stack"><p class="k-sm">The tax pack needs a source for these points. Until then the analyst answers “I do not know”.</p><ul class="b-miss">' + D.admin.missingNeeds.map(function (n) { return '<li>' + Kit.dot('none') + '<div><b>' + E(n.need) + '</b><p class="k-sm k-muted">Tax year ' + n.year + '</p>' + B('Add a source', { size: 's', kind: 'quiet', panel: 'b-src-add', arg: n.need }) + '</div></li>'; }).join('') + '</ul></div>' }
      } });
    }
  });
  Mock.panelDef('b-src-add', function (need) { return { title: 'Add a source', body: (need ? Kit.notice('info', 'For this need:', need) : '') + Kit.combo('Publisher', uniq('publisher'), { id: 'b-sp', hint: 'The office that publishes the text.' }) + Kit.input('Title', { id: 'b-st', lang: 'de', hint: 'As it stands on the first page.' }) + Kit.input('Address', { id: 'b-su', type: 'url', value: 'https://', hint: 'The official address of the file. It starts with https://' }) + Kit.select('Level', ['Canton ZH', 'Federation'], { id: 'b-sl' }), foot: B('Add the source', { kind: 'primary', act: 'b-src-new' }) + B('Cancel', { act: 'close-panel' }) }; });
  on('b-src-new', function () {
    if (!val('b-sp')) return wrong('b-sp', 'Write the publisher.'); if (!val('b-st')) return wrong('b-st', 'Write the title.'); if (!/^https:\/\/\S+\.\S+/.test(val('b-su'))) return wrong('b-su', 'Write the full address, for example https://example.invalid/file');
    D.admin.sources.unshift({ id: 'new', title: val('b-st'), publisher: val('b-sp'), level: val('b-sl'), year: 1970, approved: '—', drafts: 1, state: 'DRAFT' }); D.source['new'] = { id: 'new', title: val('b-st'), publisher: val('b-sp'), level: val('b-sl') }; Mock.closePanel(); Mock.go('#p29-file-missing/new'); Mock.toast('The source is added. Now add the file.');
  });

  var ticks = {}, approved = false, withdrawn = false, conflictAt = false;
  // lines that belong together stand beside each other: removed on the left, added on the right
  function pairs(rows) { var out = [], i = 0; while (i < rows.length) { var r = rows[i], n = rows[i + 1]; if (r.d === 'same') out.push([r, r]); else if (r.d === 'del' && n && n.d === 'add') { out.push([r, n]); i++; } else out.push(r.d === 'del' ? [r, null] : [null, r]); i++; } return out; }
  function compare() {
    var c = function (r, side) { return r ? '<div data-d="' + r.d + '"><b lang="en">' + (r.d === 'add' ? '+ Added' : r.d === 'del' ? '− Removed' : '') + '</b><p>' + E(r.a) + '</p></div>' : '<div data-d="none"><b lang="en">' + (side ? 'Not in version 2' : 'Not in version 3') + '</b></div>'; };
    return '<div class="b-cmp" lang="de"><div class="b-cmp-h" lang="en"><b>Version 2, approved</b><b>Version 3, draft</b></div>' + pairs(D.admin.diff).map(function (p) { return '<div class="b-cmp-r"' + (p[0] === p[1] ? ' data-same' : ' tabindex="-1" data-chg') + '>' + c(p[0], 1) + c(p[1], 0) + '</div>'; }).join('') + '</div>';
  }
  Mock.page('p29', {
    states: D.pages.p29.states.concat(['processing', 'conflict']),
    keys: [['N', 'Next change'], ['↑ ↓', 'Move between versions'], ['Enter', 'Open']],
    render: function (ctx) {
      var s = ctx.state, back = { label: 'Sources', href: '#p28' }, first = s === 'first-version' || s === 'file-missing' || s === 'processing', id = String(ctx.arg || 's1').split('.'), src = D.source[id[0]] || D.source.s1;
      if (s === 'loading') return Desk.loading({ id: 'p29', head: { title: 'Source', back: back }, a: 15, c: 23, list: 'Versions', main: 'Compare', side: 'Approve' });
      if (s === 'error') return Desk.page({ head: { title: 'Source', back: back }, body: Desk.sheet(Kit.errorPanel('The source cannot be shown.', 'Nothing was changed. Try again.'), { narrow: true }) });
      var full = src.id === 's1', vs = first ? [Object.assign({}, D.admin.versions[0], { v: 1 })] : full ? D.admin.versions : [{ v: 1, state: src.state, year: src.year, from: src.from, to: src.to, hash: src.hash, by: 'TEST editor', at: src.downloaded }];
      var stOf = function (v) { return full && !first ? (v.v === 3 && approved ? 'APPROVED' : v.v === 2 && approved ? 'REPLACED' : v.v === 2 && withdrawn ? 'WITHDRAWN' : v.state) : s === 'processing' ? 'PROCESSING' : v.state; };
      var v = vs.filter(function (x) { return String(x.v) === id[1]; })[0] || vs[0], st = stOf(v), draft = st === 'DRAFT', nCh = pairs(D.admin.diff).filter(function (p) { return p[0] !== p[1]; }).length;
      var facts = Desk.facts([['Publisher', E(src.publisher)], ['Title', '<span lang="de">' + E(src.title) + '</span>'], ['Address', '<span class="b-url">https://example.invalid/test-wegleitung</span>'], ['Level', E(src.level)], ['Tax years', v.year + ' to ' + v.year], ['Legal dates', E(v.from + ' to ' + (v.to || 'open end'))], ['Downloaded', v.v === 3 ? '28.03.1970' : '02.02.1970'], ['Need of the pack', 'TEST need: main guide'], ['Hash of the file', s === 'file-missing' ? '<span class="k-muted">File is missing</span>' : '<span class="k-mono">' + E(v.hash) + '</span>']]);
      var count = D.admin.approvePoints.filter(function (x, i) { return ticks[i]; }).length, left = 4 - count;
      var cover = full && !first ? '<section class="b-cover"><h3>What the pack needs</h3><table><thead><tr><th scope="col"><span class="k-sr">Need</span></th><th scope="col">1970</th><th scope="col">1969</th></tr></thead><tbody>' + D.admin.needs.map(function (n) { return '<tr><th scope="row">' + E(n.need.replace('TEST need: ', 'TEST ')) + '</th>' + [1970, 1969].map(function (y) { return '<td>' + (n.years[y] ? ic('tick', { size: 's', label: 'covered' }) : '<span title="missing">' + ic('cross', { size: 's', label: 'missing' }) + '</span>') + '</td>'; }).join('') + '</tr>'; }).join('') + '</tbody></table></section>' : '';
      var main = s === 'file-missing' ? { title: 'Version 1', body: Kit.emptyState('File is missing', 'Download the PDF from the official address on your computer, then add it here. The server calculates the hash and reads the text.', B('Add the file', { kind: 'primary', icon: 'add', href: '#p29-processing' })) }
        : s === 'processing' ? { title: 'Version 1', body: '<div class="k-stack"><p class="k-st k-lg">' + Kit.work() + 'The server reads the text of the file.</p><p>You can leave this page. The draft is stored.</p><p>' + Kit.link('Show the state after reading', '#p29-first-version') + '</p></div>' }
        : s === 'first-version' || !full ? { title: 'Text of version ' + v.v, body: '<div class="b-c">' + (s === 'first-version' ? Kit.notice('info', 'First version, nothing to compare.', 'Compare the text with the PDF, page by page.', { cls: 'b-gap' }) : '') + '<article class="b-leaf" lang="de">' + D.sourceText(src.publisher && D.sources.indexOf(src) >= 0 ? src.id : 's1', 1).map(function (t, i) { return i ? '<p>' + E(t) + '</p>' : '<h3>' + E(t) + '</h3>'; }).join('') + '</article></div>' }
        : v.v === 3 ? { title: 'Compare with version 2', tools: B('Next', { size: 's', iconAfter: 'down', act: 'b-next', attrs: { 'aria-label': 'Next change' } }), flush: true, body: '<div class="b-c"><section class="b-fdiff"><h3>Fields that differ</h3><dl><div><dt>Downloaded</dt><dd>02.02.1970</dd><dd>28.03.1970</dd></div><div><dt>Hash</dt><dd class="k-mono">...0001</dd><dd class="k-mono">...0009</dd></div></dl></section><h3 class="b-cmp-p">Page 3 <span>' + plural(nCh, 'change') + '</span></h3>' + compare() + '<p class="k-sm k-muted b-cmp-e">Pages 1, 2 and 4 are the same in both versions.</p></div>' }
        : { title: 'Text of version ' + v.v, body: '<article class="b-leaf" lang="de"><h3>Seite 3</h3>' + D.admin.diff.filter(function (r) { return r.d === 'same' || (v.v === 1 ? r.d === 'del' : r.d === 'del'); }).map(function (r) { return '<p>' + E(r.a) + '</p>'; }).join('') + '</article>' };
      Object.assign(main, { back: 'list', backLabel: 'All versions', key: 'v' + v.v, foot: s === 'file-missing' || s === 'processing' ? '' : B('Download the file', { size: 's', icon: 'download', act: 'download', arg: src.title + ', version ' + v.v }) + '<span class="b-info">' + B(draft ? 'Approve' : 'Details', { size: 's', act: 'v1-show', arg: 'side' }) + '</span>' + '<span class="k-sm k-muted">The app has no PDF viewer. Open the file beside this window.</span>' });
      var side = draft ? { title: 'Approve version ' + v.v, body: '<div class="k-stack">' + (first ? '' : '<p class="k-sm">This replaces version 2. Answers that cite version 2 get a hint.</p>') + facts + '<div class="b-pts"><h3>You confirm these four points</h3>' + D.admin.approvePoints.map(function (t, i) { return Kit.checkbox(t, { checked: !!ticks[i], act: 'b-tick', arg: i, id: 'b-tick-' + i, disabled: s === 'file-missing' }); }).join('') + '</div></div>', foot: B('Approve version ' + v.v, { kind: 'primary', size: 's', icon: 'tick', act: 'b-approve', arg: v.v, off: s === 'file-missing' ? 'File is missing.' : left ? (left === 4 ? 'Confirm the four points first.' : plural(left, 'point') + (left === 1 ? ' is' : ' are') + ' open.') : undefined }) }
        : { title: 'Version ' + v.v, body: '<div class="k-stack">' + srcState(st) + (v.by || (approved && v.v === 3) ? '<p class="k-sm">' + (approved && v.v === 3 ? 'Approved by you on ' + D.now.date : 'Approved by ' + E(v.by) + ' on ' + E(v.at)) + '</p>' : '') + facts + '</div>', foot: st === 'APPROVED' ? B('Withdraw', { size: 's', icon: 'stop', act: 'b-withdraw', arg: v.v }) : '' };
      return Desk.page({
        cls: 'b-p29', notice: s === 'conflict' ? Kit.notice('warning', 'Another editor changed this version.', 'The page was loaded again. Look at the changes before you approve.', { bar: true, actions: B('Show my text', { size: 's', dialog: 'b-conflict-list', arg: 'version' }) }) : '',
        head: { title: src.title, lang: 'de', back: back, meta: '<p>Administration. ' + E(src.publisher + ', ' + src.level) + '</p>', actions: B('Add a version', { icon: 'plus', panel: 'b-ver-add' }) },
        body: Desk.panes({ id: 'p29', a: 15, c: 23, list: { title: 'Versions', count: vs.length, flush: true, close: true, body: Desk.rows(vs.map(function (x) { var z = stOf(x); return { title: 'Version ' + x.v, sub: SW[z] + (z === 'APPROVED' && x.at ? ', ' + x.at : '') + ', tax year ' + x.year, icon: ic({ APPROVED: 'tick', REPLACED: 'history', WITHDRAWN: 'stop', DRAFT: 'edit', PROCESSING: 'clock' }[z], { size: 's' }), act: 'b-ver', arg: src.id + '.' + x.v, key: 'v' + x.v, current: x === v }; }), { label: 'Versions' }) + cover }, main: main, side: Object.assign(side, { back: 'main', backLabel: 'Back to the text', key: 'side-' + v.v }) })
      });
    },
    mount: function () {
      function key(ev) { if (ev.key.toLowerCase() === 'n' && !ev.ctrlKey && !ev.metaKey && !/^(INPUT|TEXTAREA|SELECT)$/.test(ev.target.tagName) && !document.querySelector('dialog[open],[data-panel-open]')) { var b = document.querySelector('[data-act="b-next"]'); if (b) { ev.preventDefault(); b.click(); } } }
      document.addEventListener('keydown', key); return function () { document.removeEventListener('keydown', key); };
    }
  });
  on('b-ver', function (e, a) { Desk.select(a, 'main'); });
  on('b-tick', function (e, a) { ticks[a] = e.checked; Mock.refresh(); });
  on('b-next', function () { var l = [].slice.call(document.querySelectorAll('[data-chg]')), i = l.findIndex(function (x) { return x.hasAttribute('data-at'); }), n = l[(i + 1) % l.length]; l.forEach(function (x) { x.removeAttribute('data-at'); }); n.setAttribute('data-at', ''); n.scrollIntoView({ block: 'center' }); Mock.announce('Change ' + ((i + 1) % l.length + 1) + ' of ' + l.length + '. ' + n.textContent); });
  on('b-approve', function (e, a) { if (Mock.ctx.state === 'ready') approved = true; ticks = {}; if (Mock.ctx.state === 'ready') Mock.refresh(); else Mock.go('#p28'); Mock.toast('Version ' + a + ' is approved.'); });
  on('b-withdraw', function (e, a) { Mock.dialog({ title: 'Withdraw version ' + a + '?', body: '<p>The analyst can no longer use this version. Earlier answers that cite it show a warning.</p>', actions: B('Withdraw version', { kind: 'danger', act: 'b-withdraw-yes', arg: a }) + B('Cancel', { act: 'close' }) }); });
  on('b-withdraw-yes', function (e, a) { if (a === '2') withdrawn = true; Mock.closeDialog(); Mock.refresh(); Mock.toast('Version ' + a + ' is withdrawn.'); });
  Mock.panelDef('b-ver-add', function () { return { title: 'Add a version', body: '<div class="b-file"><p><b>File</b></p>' + B('Choose the PDF', { icon: 'add', act: 'b-file' }) + '<p class="k-sm" id="b-file-n">No file is chosen.</p></div><div class="b-half">' + Kit.yearInput('Valid from tax year', { id: 'b-v1', value: 1970 }) + Kit.yearInput('Valid to tax year', { id: 'b-v2', value: 1970, hint: 'Empty means open end.' }) + '</div><div class="b-half">' + Kit.dateInput('Legal date from', { value: '01.01.1970', hint: 'Only if the source names it.' }) + Kit.dateInput('Legal date to', { value: '31.12.1970', hint: '' }) + '</div>' + Kit.dateInput('Downloaded on', { id: 'b-v3', value: D.now.date }) + Kit.select('Need of the pack, optional', ['No need'].concat(D.admin.needs.map(function (n) { return n.need; }))) + Kit.input('Hash of the file', { id: 'b-v4', readonly: true, value: '', hint: 'The server calculates it when the file is there.' }), foot: B('Add the version', { kind: 'primary', act: 'b-ver-new' }) + B('Cancel', { act: 'b-ver-no' }) }; });
  on('b-file', function () { document.getElementById('b-file-n').textContent = 'TEST-Wegleitung.pdf, 0.2 MB, 4 pages'; document.getElementById('b-v4').value = 'TEST-0000-0000-0000-0010'; });
  on('b-ver-new', function () { if (!val('b-v4')) { document.getElementById('b-file-n').innerHTML = '<span class="k-er">' + ic('cross', { size: 's' }) + 'Choose the PDF first.</span>'; return document.querySelector('[data-act="b-file"]').focus(); } if (!/^19\d\d$/.test(val('b-v1'))) return wrong('b-v1', 'Write four digits, for example 1970.'); Mock.closePanel(); Mock.go('#p29-processing'); Mock.toast('The version is added as a draft.'); });
  on('b-ver-no', function () { if (!val('b-v4')) return Mock.closePanel(); var o = Mock.dialogs['leave-unsaved'](); o.actions = B('Leave', { kind: 'primary', act: 'b-leave' }) + B('Stay here', { act: 'close' }); Mock.dialog(o); });
  on('b-leave', function () { Mock.closeDialog(); Mock.closePanel(); });

  /* ================================================================ P30 Operations ================================================================ */
  Mock.page('p30', {
    render: function (ctx) {
      var s = ctx.state, a = D.admin, old = function (t, yes) { return E(t) + (yes ? ' <span class="b-old">' + ic('alert', { size: 's' }) + 'old</span>' : ''); };
      if (s === 'loading') return Desk.loading({ id: 'p30', head: { title: 'Administration' }, a: 13, list: 'Administration', main: 'Operations' });
      var scroll = function (cap, cols, rows) { return Kit.table({ caption: cap, phone: 'scroll', cols: cols, rows: rows.map(function (r) { return { cells: r }; }) }); };
      var sum = function (k) { return a.jobTypes.reduce(function (n, j) { return n + j[k]; }, 0); };
      var body = '<div class="b-c b-ops"><ul class="b-now">' + [[sum('running'), 'jobs run'], [sum('queued'), 'job waits'], [sum('failed'), 'jobs failed'], [a.openVaults, 'vaults are open'], [a.backup.age, 'since the last backup']].map(function (x) { return '<li><b>' + E(x[0]) + '</b><span>' + x[1] + '</span></li>'; }).join('') + '</ul>' +
        Desk.block({ title: 'Runners', count: a.runners.length, body: '<div class="b-ot">' + scroll('Runners', [{ label: 'Runner' }, { label: 'Last sign' }, { label: 'Virus signatures' }, { label: 'Units in use' }, { label: 'Version' }], a.runners.map(function (r) { return ['<b class="k-nb">' + E(r.id) + '</b>', '<span class="k-nb">' + old(r.last, r.old) + '</span>', '<span class="k-nb">' + old(r.signatures, r.old) + '</span>', E(r.units), E(r.version)]; })) + '</div>' }) +
        '<div class="b-ops-2">' + Desk.block({ title: 'Jobs by type', body: scroll('Jobs by type and state', [{ label: 'Type' }, { label: 'Waits', r: true }, { label: 'Runs', r: true }, { label: 'Done', r: true }, { label: 'Failed', r: true }], a.jobTypes.map(function (j) { return ['<b>' + E(j.type) + '</b>', String(j.queued), String(j.running), String(j.done), j.failed ? '<b>' + j.failed + '</b>' : '0']; })) }) +
        Desk.block({ title: 'Failure codes', count: 'last 7 days', body: scroll('Failure codes', [{ label: 'Code' }, { label: 'Count', r: true }], a.failures.map(function (f) { return ['<b>' + E(f.code) + '</b>', String(f.count)]; })) }) + '</div>' +
        Desk.block({ title: 'Job list', count: a.jobs.length, body: '<div class="b-ot">' + scroll('Jobs', [{ label: 'ID' }, { label: 'Type' }, { label: 'State' }, { label: 'Code' }, { label: 'Time' }, { label: 'Tries', r: true }], a.jobs.map(function (j) { return ['<b class="k-nb">' + E(j.id) + '</b>', E(j.type), '<span class="k-st">' + ic({ RUNNING: 'reload', QUEUED: 'clock', FAILED: 'cross' }[j.state], { size: 's' }) + E(j.state) + '</span>', j.code ? E(j.code) : '—', E(j.at), String(j.tries)]; })) + '</div>' }) +
        Desk.block({ title: 'Storage and cost', count: D.budget.month, body: scroll('Storage and cost for each user ID', [{ label: 'User ID' }, { label: 'Storage', r: true }, { label: 'AI cost of the month, CHF', r: true }], a.users.map(function (u) { return ['<b class="k-nb">' + E(u.id) + '</b>', E(u.storage), D.fmt(u.cost)]; })) }) + '</div>';
      return admin(ctx, { head: { meta: '<p>This page shows technical data only. It gives no access to a vault.</p>' }, panes: { main: { title: 'Operations', back: 'list', backLabel: 'Administration', tools: s === 'error' ? '' : '<span class="k-sm k-muted" id="b-read">Read at 14:05, again every 30 s</span>' + B('Read now', { size: 's', icon: 'reload', act: 'b-read' }), body: s === 'error' ? Kit.errorPanel('The numbers cannot be shown.', 'The jobs go on. Try again.') : body } } });
    }
  });
  on('b-read', function () { document.getElementById('b-read').textContent = 'Read just now, again every 30 s'; Mock.announce('The numbers are read again.'); });

  /* ================================================================ P31 Privacy ================================================================ */
  var P = D.promises, PV = [
    ['stores', 'What the app stores', function () { return '<div class="b-pt"><table><caption class="k-sr">What is stored, and how</caption><thead><tr><th scope="col">What</th><th scope="col">How it is stored</th><th scope="col">Where</th></tr></thead><tbody>' + [['Your files, their text and their values', 'Locked with your key', 'TEST Country'], ['Questions, answers and notes', 'Locked with your key', 'TEST Country'], ['Your name and email', 'Readable for the login service', 'TEST Country'], ['Number, size and time of files', 'Readable, because the app needs them to work', 'TEST Country'], ['Backups', 'As above, for max 35 days', 'TEST Country']].map(function (r) { return '<tr><th scope="row">' + r[0] + '</th><td>' + r[1] + '</td><td>' + r[2] + '</td></tr>'; }).join('') + '</tbody></table></div>'; }],
    ['reads', 'Who can read what', function () {
      var w = { no: [ic('cross', { size: 's' }), 'No'], yes: [ic('document', { size: 's' }), 'Yes'], work: [ic('clock', { size: 's' }), 'While your vault is open or a job runs'], sent: [ic('arrow', { size: 's' }), 'Only what you approve'] };
      return '<div class="b-pt b-who"><table><caption class="k-sr">Who can read what</caption><thead><tr><th scope="col"></th><th scope="col">A person with a copy of our storage</th><th scope="col">Our running server</th><th scope="col">An AI provider</th></tr></thead><tbody>' + [['Your papers and values', 'no', 'work', 'sent'], ['Number and size of your files', 'yes', 'yes', 'no'], ['When you used the app', 'yes', 'yes', 'no'], ['Your name and email', 'yes', 'yes', 'no']].map(function (r) { return '<tr><th scope="row">' + r[0] + '</th>' + [['1', 'Copy of our storage'], ['2', 'Our running server'], ['3', 'AI provider']].map(function (c) { var x = w[r[+c[0]]]; return '<td data-l="' + c[1] + '"><span>' + x[0] + x[1] + '</span></td>'; }).join('') + '</tr>'; }).join('') + '</tbody></table></div><p>The server and an AI provider read text while they work. A person who controls the running server, or who changes our web app, can read each vault that is opened during that time.</p>';
    }],
    ['ai', 'Text for the AI provider', function () { return '<p>' + E(P.ai) + '</p><p>No text goes to a provider before you agree. The app also works without AI.</p>' + Kit.providerFacts('pr1'); }],
    ['long', 'How long data is kept', function () { return Desk.facts([['Documents', 'Until you delete them'], ['Access log', '12 months, also after you delete your account, then without your name'], ['Backups', 'Max 35 days'], ['At the AI provider', 'By its own rules. You see them before you agree']]); }],
    ['log', 'What the log holds', function () { return '<p>The log holds the time, the action and the device, for example “Document opened”. It never holds the name of a document, a search word or an amount. You can read your own log at any time.</p><p>' + Kit.link('Open the activity', '#p21') + '</p>'; }],
    ['rights', 'What you can do', function () { return '<ul class="b-dash"><li>See all that the app stores about you.</li><li>Correct each value.</li><li>Take all of it with you: ' + Kit.link('Export', '#p26') + '.</li><li>Take back a consent for AI: ' + Kit.link('AI settings', '#p25') + '.</li><li>Delete one document, one year or your account: ' + Kit.link('Account', '#p27') + '.</li></ul>'; }],
    ['contact', 'Contact', function () { return '<p>The operator answers questions about your data.</p><p><b>TEST Operator</b><br>TEST-Strasse 0, 0000 TEST<br>test-operator@example.invalid</p>'; }]
  ];
  Mock.page('p31', {
    layout: 'public',
    render: function () {
      return '<div class="b-priv"><div class="b-priv-top"><button type="button" class="v1-back-l b-lk" data-act="b-hist">' + ic('left', { size: 's' }) + 'Back</button><h1>Privacy</h1><p class="k-sm k-muted">Text version TEST-1 of 01.01.1970</p></div><div class="b-priv-b"><nav aria-label="On this page"><ul>' + PV.map(function (x) { return '<li><a href="#pv-' + x[0] + '">' + x[1] + '</a></li>'; }).join('') + '</ul></nav><div class="b-priv-t"><section class="b-say"><p class="b-say-1">' + E(P.no_key) + '</p><p>' + E(P.copy) + '</p><p>' + E(P.session) + '</p></section>' +
        PV.map(function (x) { return '<section id="pv-' + x[0] + '"><h2>' + x[1] + '</h2>' + x[2]() + '</section>'; }).join('') + '</div></div></div>';
    }
  });
  on('b-hist', function () { if (history.length > 1) history.back(); else Mock.go('#p01'); });

  /* ================================================================ P32 Not found ================================================================ */
  Mock.page('p32', {
    render: function (ctx) { return '<section class="b-nf"><div class="b-nf-a" aria-hidden="true">' + Kit.emptyArt() + '</div><div class="b-nf-t"><h1>This page does not exist.</h1><p class="k-lg">The address is wrong, or the thing was deleted. Your documents are not affected.</p><div class="k-row">' + (ctx.locked ? B('Unlock', { kind: 'primary', href: '#p03' }) : B('Home', { kind: 'primary', href: '#p04' }) + B('Documents', { href: '#p05' })) + '</div></div></section>'; }
  });

  /* ================================================================ dialogs of section 14 ================================================================ */
  // D-RUN-APPROVAL for the desk: the list on the left, the paper that would leave on the right
  var ap = null, apBack = null;
  // after the consent the person is back at the same list, with the same ticks
  Mock.dialogDef('b-approval-back', function () { var k = apBack || { o: {} }; apBack = null; var d = approval({ year: k.o.year }); if (k.list) ap.list = k.list; return d; });
  function approval(o) {
    var p = D.providers[0], b = D.budget, x = D.approval, max = x.max;
    var list = o.none ? [] : o.many ? D.docs.map(function (d) { return { doc: d.id, why: 'chosen by you', on: true }; }) : o.year ? D.run.r2 ? D.run.r2.docs.map(function (d) { return { doc: d, why: d === 'd01' || d === 'd07' ? 'has unclear values' : 'named in a finding', on: true }; }) : x.docs : x.docs.map(function (d) { return Object.assign({}, d); });
    ap = { o: o, list: list, extra: o.many ? 51 - list.length : 0, show: list[0] ? list[0].doc : null, max: max };
    return {
      size: 'l', even: true, title: o.year ? 'Send these documents for the analysis of ' + x.year + '?' : 'Send these documents to the analyst?',
      body: '<div class="b-ap"><div class="b-ap-l">' + (o.consent || !analystOn() ? Kit.notice('info', 'You have not agreed to the analyst yet.', 'Your consent comes first. Nothing is sent before it.') : '') + '<p>These documents are sent to <b>' + E(p.name) + '</b> in <b>' + E(p.country) + '</b>. Storage there: ' + E(p.retention) + '.</p><div class="b-ap-n"><p><b data-ap-n></b> of max ' + max + '</p><p class="b-ap-c">Max cost of this run <b>' + M(b.maxRun) + '</b>. Left this month <b>' + M(o.limit ? 0 : b.limit - b.used - b.reserved) + '</b>.</p></div><div data-ap-list></div>' + Kit.searchInput('Add documents', { id: 'b-ap-q', placeholder: 'Name, issuer or year' }) + '<ul class="b-ap-r" data-ap-found aria-live="polite"></ul>' +
        (o.year ? Kit.disclosure('Values of all documents of both years are sent', '<ul class="k-sm">' + D.docsOf(1970).concat(D.docsOf(1969)).filter(D.counts).map(function (d) { return '<li>' + E(d.name) + ', ' + plural(d.values.length, 'value') + '</li>'; }).join('') + '</ul>') + Kit.disclosure('Findings that the app made (' + D.findings.length + ')', '<ul>' + D.findings.map(Kit.finding).join('') + '</ul>') : '') +
        '</div><div class="b-ap-s"><div data-ap-page></div><div class="b-ap-also"><h3>Also sent</h3><p>' + (o.year ? (ask.note ? '“' + E(ask.note) + '”, the' : 'The') : '“' + E(x.q) + '”, the') + ' year ' + x.year + ' and the canton. Persons go as a role, for example “person 1”.</p><h3>Never sent</h3><p>File names, your name, your email.</p></div><p class="b-ap-w">' + ic('unclear', { size: 's' }) + '<span>Some values are not checked. The answer marks them.</span></p>' + (x.year === 1969 ? '<p class="b-ap-w">' + ic('info', { size: 's' }) + '<span>There is no earlier year.</span></p>' : '') + '</div></div>',
      actions: '<span data-ap-go></span>' + B('Cancel', { act: 'close', toast: 'Nothing was sent.' }),
      mount: function (d) { d.classList.add('b-ap-d'); drawAp(); d.querySelector('#b-ap-q').addEventListener('input', found); }
    };
  }
  function drawAp() {
    var d = document.querySelector('.b-ap-d'); if (!d) return; var n = ap.list.filter(function (x) { return x.on; }).length + ap.extra, p = D.providers[0], over = n - ap.max;
    d.querySelector('[data-ap-n]').textContent = n + (n === 1 ? ' document' : ' documents');
    d.querySelector('[data-ap-list]').innerHTML = ap.list.length ? '<ul class="b-ap-u">' + ap.list.map(function (x) { var c = D.doc[x.doc]; return '<li' + (x.doc === ap.show ? ' data-now' : '') + '>' + Kit.checkbox(c.name, { pick: true, checked: x.on, act: 'b-ap-t', arg: x.doc, id: 'ap-' + x.doc, html: '<b>' + E(c.name) + '</b><small>' + E(D.types[c.type].en + ', ' + (c.year || 'year not known') + ', ' + plural(c.pages, 'page')) + '. ' + E(x.why.charAt(0).toUpperCase() + x.why.slice(1)) + '</small>' }) + '<button type="button" class="k-btn k-btn-quiet k-btn-s" data-act="b-ap-p" data-arg="' + x.doc + '" aria-pressed="' + (x.doc === ap.show) + '">Show</button></li>'; }).join('') + (ap.extra ? '<li class="b-ap-x k-sm">and ' + ap.extra + ' more documents</li>' : '') + '</ul>' : Kit.notice('info', 'No document fits your question.', 'Add documents by hand.');
    var c = ap.show && D.doc[ap.show]; d.querySelector('[data-ap-page]').innerHTML = c ? '<p class="k-sm"><b>' + E(c.name) + '</b>, page 1</p>' + Kit.paper(ap.show, { marks: false }) : '';
    var off = ap.o.limit ? 'The monthly AI limit is reached. No AI call starts before ' + D.budget.resets + '.' : over > 0 ? 'Remove ' + plural(over, 'document') + '.' : !n && !ap.o.year ? 'Choose at least one document.' : '';
    d.querySelector('[data-ap-go]').innerHTML = !off && (ap.o.consent || !analystOn()) ? B('Go on to consent', { kind: 'primary', act: 'b-ap-c' }) : B('Send and start', { kind: 'primary', act: 'b-ap-go', off: off || undefined });
  }
  function found() {
    var q = D.fold(val('b-ap-q')), l = q.length < 2 ? [] : D.docs.filter(function (d) { return !find(ap.list.map(function (x) { return { id: x.doc }; }), d.id) && D.fold(d.name + ' ' + d.issuer + ' ' + d.year).indexOf(q) >= 0; }).slice(0, 5);
    document.querySelector('[data-ap-found]').innerHTML = q.length < 2 ? '' : l.length ? l.map(function (d) { return '<li><button type="button" data-act="b-ap-a" data-arg="' + d.id + '">' + ic('plus', { size: 's' }) + '<span><b>' + E(d.name) + '</b><small>' + E(d.issuer) + ', ' + (d.year || 'year not known') + '</small></span></button></li>'; }).join('') : '<li class="k-sm k-muted">No other document fits.</li>';
  }
  function again(id) { drawAp(); var e = document.getElementById(id); if (e) e.focus({ preventScroll: true }); }
  on('b-ap-t', function (e, a) { ap.list.forEach(function (x) { if (x.doc === a) x.on = e.checked; }); ap.show = a; again('ap-' + a); });
  on('b-ap-p', function (e, a) { ap.show = a; drawAp(); document.querySelector('.b-ap-d [data-act="b-ap-p"][data-arg="' + a + '"]').focus({ preventScroll: true }); var p = document.querySelector('[data-ap-page]'); if (Desk.narrow()) p.scrollIntoView({ block: 'nearest' }); });
  on('b-ap-a', function (e, a) { ap.list.push({ doc: a, why: 'chosen by you', on: true }); ap.show = a; document.getElementById('b-ap-q').value = ''; found(); again('b-ap-q'); Mock.announce(D.doc[a].name + ' is added'); });
  on('b-ap-c', function () { giving = 'ANALYST'; apBack = { o: ap.o, list: ap.list, at: Mock.ctx.id }; Mock.dialog('ai-consent-analyst'); });
  on('b-ap-go', function () {
    var docs = ap.list.filter(function (x) { return x.on; }).map(function (x) { return x.doc; }), r = D.run.r6; if (!r) return Mock.go('#p17');
    r.docs = docs.length ? docs : r.docs; r.state = 'RUNNING'; r.minutes = 0; Mock.justSent = true; Mock.closeDialog(); ask.q = ''; ask.note = ''; Mock.go('#p17-running/r6'); Mock.toast('Sent: ' + plural(docs.length, 'document') + '. The work starts.');
  });
  [['run-approval', {}], ['run-approval-year', { year: true }], ['b-approval-none', { none: true }], ['b-approval-51', { many: true }], ['b-approval-limit', { limit: true }], ['b-approval-no-consent', { consent: true }]].forEach(function (x) { Mock.dialogDef(x[0], function () { return approval(x[1]); }); });

  // D-FRESH-CHECK: what can go wrong
  function check(title, text, tone) { return function (a) { a = a || 'export'; return { title: title, body: '<p>' + E((Mock.fresh[a] || Mock.fresh.other).t) + '</p>' + Kit.notice(tone, text[0], text[1], { cls: 'b-dn' }), actions: text[2] ? B(text[2], { kind: 'primary', icon: 'passkey', act: 'fresh-ok', arg: a }) + B('Use the recovery key', { dialog: 'recovery-check', arg: a }) + B('Cancel', { kind: 'quiet', act: 'close' }) : B('Close', { kind: 'primary', act: 'close' }) }; }; }
  // the three ways in which a key check can fail are reachable from each action that asks for the key
  var waits = Mock.dialogs['passkey-wait'];
  Mock.dialogDef('passkey-wait', function (a) { var d = waits(a); if (a !== 'unlock') d.body += '<div class="b-else"><p class="k-sm k-muted">Mock-up: show what happens when the check fails.</p><div class="k-row">' + [['Wrong key', 'refused'], ['Too late', 'expired'], ['Too many tries', 'too-many']].map(function (x) { return B(x[0], { kind: 'quiet', size: 's', dialog: 'b-check-' + x[1] }); }).join('') + '</div></div>'; return d; });
  Mock.dialogDef('b-check-refused', check('Confirm with your key', ['This key does not open your vault.', 'Nothing was done. Use another key.', 'Try again'], 'danger'));
  Mock.dialogDef('b-check-expired', check('Confirm again with your key', ['The confirmation was valid for 2 minutes. This time is over.', 'Nothing was done.', 'Confirm with passkey'], 'warning'));
  Mock.dialogDef('b-check-too-many', check('Confirm with your key', ['Too many tries. Wait 5 minutes.', 'Your vault and your documents are not affected.', ''], 'danger'));
  // D-CONFLICT where the two states cannot be compared
  Mock.dialogDef('b-conflict-list', function (a) { var ver = a === 'version'; return { title: 'This was changed in another window or on another device.', body: '<p>' + (ver ? 'Another editor changed the fields of version 3.' : 'The pages of this scan were cut in another way.') + ' The app cannot show both beside each other.</p><div style="margin-top:var(--space-5)">' + Kit.textarea('Your text, to mark and copy', { value: ver ? 'TEST note: field title changed.' : 'TEST note: pages 4 to 6 belong together.', attrs: { readonly: true } }) + '</div>', actions: B('Load again', { kind: 'primary', act: 'b-again' }) }; });
  on('b-again', function () { Mock.closeDialog(); Mock.refresh(); Mock.toast('Loaded again.'); });

  // a yes that the text asks for must be given before the red button works
  function needs(name, sel0, ok, why, ev0) {
    var base = Mock.dialogs[name]; Mock.dialogDef(name, function (a) {
      var o = base(a); o.mount = function (d) {
        var i = d.querySelector(sel0), b = d.querySelector('footer .k-btn-danger'), w = document.createElement('span'); if (!i || !b) return; w.className = 'k-sm b-why'; w.id = 'b-why'; w.textContent = why(a); b.setAttribute('aria-describedby', 'b-why'); b.parentNode.appendChild(w);
        var t = function () { var y = ok(i, a); if (y) b.removeAttribute('aria-disabled'); else b.setAttribute('aria-disabled', 'true'); w.hidden = y; }; i.addEventListener(ev0, t); t();
      }; return o;
    });
  }
  needs('remove-key', '.k-ck input', function (i) { return i.checked; }, function () { return 'First say that you can use another key.'; }, 'change');
  needs('delete-year', 'input', function (i, a) { return i.value.trim() === String(+a || 1969); }, function (a) { return 'Type ' + (+a || 1969) + ' first.'; }, 'input');

  /* ================================================================ error screens X1 to X6, section 14.7 ================================================================ */
  var XS = {
    x1: { t: 'X1 No connection', h: 'The app cannot reach the server.', p: 'Check your connection. Your documents are not affected.', a: 'Try again', wait: [5, 10, 20, 40, 60], w: 'The app tries again by itself in ' },
    x2: { t: 'X2 Service not ready', h: 'The service is not ready.', p: 'Your data is not lost.', a: 'Try again', wait: [30], w: 'The app tries again in ' },
    x3: { t: 'X3 Login service', h: 'The login service does not answer.', p: 'You cannot log in at the moment. Your documents are not affected.', a: 'Try again' },
    x4: { t: 'X4 Error in the program', h: 'Something went wrong in this page.', p: 'Your documents are not affected. Input that was not saved is lost.', a: 'Load again', more: B('Lock now', { icon: 'lock', act: 'lock' }) },
    x5: { t: 'X5 New version', h: 'A new version is available.', p: 'Load the app again to go on. Your documents are not affected.', a: 'Load again' },
    x6: { t: 'X6 Old browser', h: 'This browser cannot open your vault.', p: 'These parts are missing:' }
  };
  Object.keys(XS).forEach(function (id) {
    var x = XS[id]; Mock.page(id, {
      title: x.t, layout: 'public', states: ['ready'],
      render: function () {
        return '<section class="b-x"><div class="b-x-m"><h1>' + E(x.h) + '</h1><p class="k-lg">' + E(x.p) + '</p>' + (id === 'x6' ? '<ul class="b-x-l"><li>' + ic('cross') + '<span><b>Passkeys that can keep a vault key</b>The browser cannot use the key of your device.</span></li><li>' + ic('cross') + '<span><b>Encryption in the browser</b>The browser cannot lock or open a key.</span></li><li>' + ic('cross') + '<span><b>Messages between tabs</b>A lock in one tab would not reach the others.</span></li></ul><p>Use a newer browser, or another device.</p>' : '') +
          (x.wait ? '<p class="b-x-w">' + Kit.work() + '<span>' + E(x.w) + '<b data-x-s>' + x.wait[0] + '</b> seconds.</span></p>' : '') + '<div class="k-row">' + (x.a ? B(x.a, { kind: 'primary', href: '#p04', icon: 'reload' }) : B('Read the privacy page', { kind: 'primary', href: '#p31' })) + (x.more || '') + '</div>' + (id === 'x4' ? Kit.disclosure('Details', '<dl class="k-meta"><dt>Page</dt><dd>P06</dd><dt>Request</dt><dd class="k-mono">TEST-0000-0000</dd><dt>Version</dt><dd>' + E(D.version) + '</dd></dl>') : '') + '</div><div class="b-x-a" aria-hidden="true">' + Kit.emptyArt() + '</div></section>';
      },
      mount: function (el) {
        if (!x.wait) return; var i = 0, left = x.wait[0], t = setInterval(function () { var e = el.querySelector('[data-x-s]'); if (!e) return clearInterval(t); if (--left <= 0) { i = Math.min(i + 1, x.wait.length - 1); left = x.wait[i]; } e.textContent = left; }, 1000);
        return function () { clearInterval(t); };
      }
    });
  });
})();
