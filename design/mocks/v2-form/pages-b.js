/* Pages of builder b: analyst, questions, sources, activity, settings, administration, privacy, not found,
   error screens and the dialogs of section 14. Read DESIGN.md first. Mock only: nothing is sent or stored. */
(function () {
  'use strict';
  var esc = Kit.esc, ic = Kit.icon, b = Kit.button, link = Kit.link;
  function find(list, id) { return list.filter(function (x) { return x.id === id; })[0]; }
  function states(id, more) { return D.pages[id].states.concat(more); }
  function on(a, k) { return a === k ? ' data-on' : ''; }
  // small picture of the form. A locked vault shows no state of a field
  function mini(ctx, ids) { return Form.mini(ids, { ghost: ctx.locked }); }
  function later(ms, f) { var t = setTimeout(f, ms); return function () { clearTimeout(t); }; }
  function facts(rows) { return '<dl class="pb-facts">' + rows.filter(Boolean).map(function (r) { return '<div><dt>' + esc(r[0]) + '</dt><dd>' + r[1] + '</dd></div>'; }).join('') + '</dl>'; }
  function openDialog(name, arg) { return function () { if (!document.querySelector('.k-dlg[open]')) Mock.dialog(name, arg); }; }

  /* A state "locked-part" shows a page that also works with a locked vault. The vault opens again on the next page. */
  var fakeLock = false;
  window.addEventListener('hashchange', function () { if (!fakeLock || /-locked-part/.test(location.hash)) return; fakeLock = false; if (Mock.vault.state === 'locked' && !/^#p0[13]/.test(location.hash)) Mock.vault = { state: 'open', idle: 12, total: 41, idleEnd: '14:17', totalEnd: '14:46' }; });
  function lockPart(ctx) { if (ctx.state === 'locked-part' && !ctx.locked) { fakeLock = true; Mock.vault = Object.assign({}, Mock.vault, { state: 'locked', soft: false }); return later(0, Mock.refresh); } }

  /* ================================================================ P16 Analyst: the question is a field too */
  var ask = { mode: 'question', q: '', field: null, note: '', year: 1970 };
  var RUNWORD = { ANSWERED: ['tick', 'Answered'], UNKNOWN: ['question', 'No source, no answer'], REFUSED: ['stop', 'Blocked by the check'], FAILED: ['cross', 'Failed'], RUNNING: ['clock', 'Works now'], CANCELLED: ['stop', 'Stopped by you'] };
  function runRow(r) {
    var w = RUNWORD[r.state], f = Form.fieldsOfDocs(r.docs);
    return '<li data-run-row="' + r.id + '">' + Form.mini(f, { label: Kit.plural(f.length, 'field') + ' of the form' }) + '<div><a href="#p17/' + r.id + '">' + esc(r.q) + '</a><p>' + (r.kind === 'year' ? 'Year analysis' : 'Question') + ', year ' + r.year + ', ' + esc(r.at) + '</p></div><p class="pb-runs-s">' + (r.state === 'RUNNING' ? Kit.work() : ic(w[0])) + '<span>' + w[1] + '</span></p>' + (r.state === 'RUNNING' ? b('Stop', { size: 's', kind: 'quiet', href: '#p17-cancelled/r7' }) : b('Delete', { size: 's', kind: 'quiet', dialog: 'delete-run', arg: r.id, attrs: { 'aria-label': 'Delete: ' + r.q } })) + '</li>';
  }
  function pickMap() {
    return '<div class="pb-pick" role="group" aria-label="Fields of the form">' + Form.ids.map(function (id) { var p = Form.at[id], x = D.field[id]; return '<button type="button" data-act="pb-field" data-arg="' + id + '" data-key="pk-' + id + '" data-name="' + esc(x.de) + '" aria-pressed="' + (ask.field === id) + '" aria-label="' + esc(x.de + ', ' + x.en) + '" style="--c:' + p[0] + ';--w:' + p[1] + ';--r:' + p[2] + ';--h:' + p[3] + '"><i data-mf="' + id + '" data-on data-s="' + D.mapState(id) + '"></i></button>'; }).join('') + '</div><p class="pb-pick-n" data-pick-name lang="de">' + (ask.field ? esc(D.field[ask.field].de) : '<span lang="en">Point at a field to see its name</span>') + '</p>' +
      '<div class="pb-pick-p">' + Kit.select('Field of the form', [{ value: '', label: 'No field' }].concat(Form.ids.map(function (id) { return { value: id, label: D.field[id].de }; })), { value: ask.field || '', act: 'pb-field-s', id: 'pb-field' }) + '</div>';
  }
  Mock.page('p16', {
    states: states('p16', ['no-documents', 'cost-unknown', 'looking', 'approval', 'consent']),
    locate: function () { return ask.field ? { fields: [ask.field], text: 'Your question is about this field' } : { text: 'Ask about a field, or about the whole year' }; },
    render: function (ctx) {
      var s = ctx.state, y = s === 'year' || (s !== 'ready' ? false : ask.mode === 'year'), B = D.budget, off = '', note = '', q = ask.q;
      if (s === 'loading') return Form.head({ title: 'Ask the analyst' }) + Kit.loading('Loading your questions');
      if (s === 'error') return Form.head({ title: 'Ask the analyst' }) + Kit.errorPanel('Your earlier questions cannot be shown.', 'They are still stored. Try again.');
      if (s === 'limit80') { B = D.budget80; note = Kit.notice('warning', '80% of the monthly limit is used.', 'CHF ' + D.fmt(B.used) + ' of CHF ' + D.fmt(B.limit) + '. At 100% no AI call starts before ' + B.resets + '.', { actions: b('Open the AI settings', { size: 's', href: '#p25' }) }); }
      if (s === 'limit100') { B = Object.assign({}, D.budget, { used: D.budget.limit, reserved: 0 }); off = 'The monthly limit is reached. No AI call starts before ' + B.resets + '.'; }
      if (s === 'no-provider') off = 'The operator has not set up an AI provider.';
      if (s === 'no-documents') off = 'Upload documents first.';
      if (s === 'cost-unknown') off = 'The cost cannot be read at the moment. No AI call starts.';
      var go = off ? b('Choose documents', { kind: 'primary', off: off }) + (s === 'no-documents' ? b('Upload documents', { panel: 'upload', icon: 'add' }) : s === 'no-provider' ? '' : b('Open the AI settings', { href: '#p25' })) : s === 'looking' ? b('Looking for documents...', { kind: 'primary', busy: true }) : b('Choose documents', { kind: 'primary', act: 'pb-choose', iconAfter: 'arrow' });
      var form = '<section class="pb-ask" aria-label="Your question"><span class="k-notch" aria-hidden="true"><span class="pb-nosrc"></span></span><div class="pb-ask-m">' + Kit.segmented('What do you want?', [{ value: 'question', label: 'Ask a question' }, { value: 'year', label: 'Analyse a year' }], { value: y ? 'year' : 'question', act: 'pb-mode' }) + '</div>' +
        (y ? '<h2>The year 1970 against 1969</h2><p>The app itself finds missing papers and large changes. The AI explains them.</p>' + Kit.textarea('Note for the analyst, not needed', { id: 'pb-q', value: ask.note, attrs: { maxlength: 4000, 'data-ask': '' }, counter: ask.note.length + ' of 4000' }) : '<div class="pb-big">' + Kit.textarea('Your question', { id: 'pb-q', value: q, placeholder: 'Write it as you would say it', attrs: { maxlength: 4000, 'data-ask': '' }, counter: q.length + ' of 4000', hint: 'Ctrl and Enter goes on.' }) + '</div>' +
          (q ? '' : '<div class="pb-ex"><p>For example</p><ul>' + D.exampleQuestions.map(function (x) { return '<li><button type="button" data-act="pb-example" data-arg="' + esc(x) + '">' + esc(x) + '</button></li>'; }).join('') + '</ul></div>')) +
        '<div class="pb-ask-f">' + Kit.select('Tax year', [1970, 1969], { value: ask.year, act: 'pb-year' }) + '<div class="k-row">' + go + '</div><p class="k-sm k-muted">Nothing is sent to the AI at this point. You see each document first.</p></div></section>';
      var side = '<aside class="pb-ask-r"><section><h2>' + (y ? 'Found by the app already' : 'About which field?') + '</h2>' + (y ? '<ul class="pb-found">' + D.findings.map(function (f) { return '<li><b>' + esc(f.kind) + '</b><p>' + esc(f.text) + '</p></li>'; }).join('') + '</ul>' : '<p>Choose it on the form, and the question and its papers follow. Or leave it open.</p>' + pickMap()) + '</section>' +
        (s === 'no-provider' ? '' : '<section><h2 class="k-sr">Cost</h2>' + (s === 'cost-unknown' ? '<p><b>The cost of this month cannot be read.</b></p>' : Kit.costMeter(B)) + '</section>') + '</aside>';
      return note + Form.head({ title: 'Ask the analyst', lead: 'You talk to an AI. It reads only the documents that you approve. It can be wrong. It is not tax advice.' }) + '<div class="pb-ask-g">' + form + side + '</div>' +
        '<section class="pb-list"><h2>Your questions</h2>' + (s === 'empty' || s === 'no-documents' ? '<p class="f-lead">You asked nothing yet. Answers stay here until you delete them.</p>' : '<ul class="pb-runs">' + D.runs.slice().sort(function (a, c) { return key(c.at) < key(a.at) ? -1 : 1; }).map(runRow).join('') + '</ul>') + '</section>';
    },
    mount: function (el, ctx) {
      var t = el.querySelector('[data-ask]'), n = el.querySelector('[data-pick-name]'), m = el.querySelector('.pb-pick'), idle = n && n.innerHTML;
      if (t) {
        t.addEventListener('input', function () { if (el.querySelector('.pb-big')) ask.q = t.value; else ask.note = t.value; t.closest('.k-f').querySelector('.k-nb').textContent = t.value.length + ' of 4000'; var e = t.closest('.k-f').querySelector('.k-er'); if (e) { e.remove(); t.removeAttribute('aria-invalid'); } });
        t.addEventListener('keydown', function (e) { if (e.ctrlKey && e.key === 'Enter') { e.preventDefault(); var g = el.querySelector('[data-act="pb-choose"]'); if (g) g.click(); } });
      }
      function name(e) { var x = e.target.closest('[data-name]'); if (x) n.textContent = x.getAttribute('data-name'); }
      if (m) { m.addEventListener('mouseover', name); m.addEventListener('focusin', name); m.addEventListener('mouseleave', function () { n.innerHTML = idle; }); }
      if (ctx.state === 'approval') return later(50, openDialog('run-approval'));
      if (ctx.state === 'consent') return later(50, openDialog('ai-consent-analyst'));
    }
  });
  function key(at) { return at.replace(/^(\d\d)\.(\d\d)\.(\d{4})/, '$3$2$1'); }
  function redrawAsk() { if (/^#p16-(ready|year|looking|approval|consent)/.test(location.hash)) Mock.go('#p16'); else Mock.refresh(); }
  Mock.action('pb-mode', function (el, a) { ask.mode = a; redrawAsk(); });
  Mock.action('pb-year', function (el) { ask.year = +el.value; });
  function setField(id) {
    var old = ask.field && 'What belongs in the field «' + D.field[ask.field].de + '»?'; if (ask.field === id) id = null;
    if (!ask.q || ask.q === old) ask.q = id ? 'What belongs in the field «' + D.field[id].de + '»?' : ''; ask.field = id || null; Mock.refresh();
    Mock.announce(id ? D.field[id].en + ' is chosen' : 'No field is chosen');
  }
  Mock.action('pb-field', function (el, id) { setField(id); }); Mock.action('pb-field-s', function (el) { if (el.value !== (ask.field || '')) setField(el.value || ask.field); });
  Mock.action('pb-example', function (el, a) { ask.q = a; Mock.refresh(); var t = document.getElementById('pb-q'); if (t) t.focus(); });
  Mock.action('pb-choose', function (el) {
    var t = document.getElementById('pb-q'), year = !document.querySelector('.pb-big');
    if (!year && !t.value.trim()) { if (!t.hasAttribute('aria-invalid')) { t.setAttribute('aria-invalid', 'true'); t.setAttribute('aria-describedby', 'pb-q-e'); t.insertAdjacentHTML('afterend', '<p class="k-er" id="pb-q-e">' + ic('cross', { size: 's' }) + 'Write a question first, for example “What changed since last year?”</p>'); } t.focus(); return; }
    var h = el.innerHTML; el.setAttribute('aria-disabled', 'true'); el.innerHTML = Kit.work() + 'Looking for documents...'; Mock.announce('Looking for documents');
    setTimeout(function () { if (!document.contains(el)) return; el.removeAttribute('aria-disabled'); el.innerHTML = h; el.focus(); Mock.dialog(year ? 'run-approval-year' : 'run-approval'); }, 700);
  });

  /* ---------- D-RUN-APPROVAL: the papers at the left, where they belong on the form at the right ---------- */
  function docsFor(kind) {
    if (kind === 'none') return [];
    if (kind === 'year') return D.run.r2.docs.map(function (d) { return { doc: d, why: D.unchecked(d).length ? 'has values that are not checked' : 'named in a finding', on: true }; });
    if (kind === 'many') return D.docsOf(1970).concat(D.docsOf(1969)).map(function (d) { return { doc: d.id, why: 'chosen by you', on: true }; });
    if (ask.field && Mock.ctx.id === 'p16') { var l = [], v = Form.valuesOf(ask.field); v.forEach(function (k) { var d = D.values[k].doc; if (!l.some(function (x) { return x.doc === d; })) l.push({ doc: d, why: 'fills the field that you chose', on: true }); }); if (l.length) return l; }
    return D.approval.docs;
  }
  // The question of the person becomes a run of its own. The mock-up has answers only for its own TEST questions
  Mock.action('pb-send', function (el, kind) {
    var docs = [].slice.call(document.querySelectorAll('.k-dlg [data-picker] input:checked')).map(function (i) { return i.getAttribute('data-arg'); });
    var on17 = Mock.ctx.id === 'p17' && D.run[Mock.ctx.arg || 'r1'], year = kind === 'year', q = year ? 'Year analysis 1970' : Mock.ctx.id === 'p16' && ask.q ? ask.q.trim() : on17 ? on17.q : D.approval.q;
    var old = D.runs.filter(function (x) { return x.q === q && D.answers[x.id]; })[0], r = { id: 'r' + (D.runs.length + 1), kind: year ? 'year' : 'question', q: q, year: year ? 1970 : ask.year, at: D.now.date + ', ' + D.now.time, state: 'RUNNING', cost: null, docs: docs, minutes: 1 };
    D.runs.push(r); D.run[r.id] = r;
    D.answers[r.id] = old ? D.answers[old.id] : { statements: [{ type: 'explain', text: 'TEST answer: this mock-up sends nothing to an AI, so it cannot answer your own question. Open the question about childcare in the list to see a full answer.' }], citations: [], proposals: [] };
    if (Mock.ctx.id === 'p16') { ask.q = ''; ask.field = null; ask.note = ''; }
    Mock.closeDialog(); Mock.go('#p17-running/' + r.id);
  });
  function approval(kind) {
    return function () {
      var x = D.approval, p = D.providers[0], B = D.budget, list = docsFor(kind), n = list.filter(function (i) { return i.on; }).length, year = kind === 'year', q = Mock.ctx.id === 'p16' && ask.q ? ask.q : Mock.ctx.id === 'p17' && D.run[Mock.ctx.arg] ? D.run[Mock.ctx.arg].q : x.q, over = 3;
      var send = kind === 'many' ? b('Send and start', { kind: 'primary', off: 'Remove ' + over + ' documents.' }) : kind === 'none' ? b('Send and start', { kind: 'primary', off: 'Choose a document first.' }) : kind === 'consent' ? b('Go on to consent', { kind: 'primary', act: 'pb-consent', arg: 'ANALYST' }) : kind === 'limit' ? b('Send and start', { kind: 'primary', off: 'The monthly limit is reached. No AI call starts before ' + B.resets + '.' }) : b('Send and start', { kind: 'primary', act: 'pb-send', arg: year ? 'year' : 'question' });
      return {
        size: 'l', title: 'Send these documents to ' + p.name + ' in ' + p.country + '?', actions: send + b('Cancel', { act: 'close', toast: 'Nothing was sent.' }),
        body: '<div class="pb-ap"><div class="pb-ap-l"><p class="pb-ap-n"><b class="k-fig"' + (kind === 'many' ? '>' + (x.max + over) : ' data-pick-count>' + n) + '</b><span>of max ' + x.max + ' documents are chosen</span></p>' + (kind === 'none' ? '<p class="pb-ap-0"><b>No document fits your question.</b> Add documents by hand.</p>' : Kit.documentPicker(kind === 'many' ? list.slice(0, 8) : list) + (kind === 'many' ? '<p class="k-sm k-muted">The list goes on. This mock-up shows the first 8.</p>' : '')) + '<div class="pb-ap-s">' + Kit.searchInput('Add documents', { placeholder: 'Name, issuer or year' }) + '</div>' +
          (year ? Kit.disclosure('Values of all documents of both years are sent', '<ul class="k-sm">' + D.docsOf(1970).concat(D.docsOf(1969)).filter(D.counts).map(function (d) { return '<li>' + esc(d.name) + ', ' + Kit.plural(d.values.length, 'value') + '</li>'; }).join('') + '</ul>') + Kit.disclosure('Findings that the app made (' + D.findings.length + ')', '<ul>' + D.findings.map(Kit.finding).join('') + '</ul>') : '') + '</div>' +
          '<div class="pb-ap-r"><section><h3>On your form</h3><div data-ap-mini></div></section><section><h3>Also sent</h3><p>' + (year ? (ask.note ? '“' + esc(ask.note) + '”, ' : 'Your note, if you wrote one, ') + 'the years 1970 and 1969 and the canton.' : '“' + esc(q) + '”, the year ' + ask.year + ' and the canton.') + '</p><p>Persons go as a role, for example “person 1”.</p></section><section><h3>Never sent</h3><p>File names, your name, your email.</p></section><section><h3>Cost</h3><p>At most <b>' + Kit.money(B.maxRun) + '</b> for this run. Left this month: <b>' + (kind === 'limit' ? Kit.money(0) : Kit.money(B.limit - B.used - B.reserved)) + '</b>.</p></section>' + (kind === 'none' ? '' : '<p class="pb-ap-w">' + Kit.dot('machine') + '<span>Some values are not checked. The answer can use them, and it marks them.</span></p>') + '</div></div>',
        mount: function (d) {
          function draw() { var ids = [].slice.call(d.querySelectorAll('[data-picker] input:checked')).map(function (i) { return i.getAttribute('data-arg'); }), f = Form.fieldsOfDocs(ids); d.querySelector('[data-ap-mini]').innerHTML = Form.mini(f) + '<p>' + (f.length ? 'These documents fill ' + Kit.plural(f.length, 'field') + '.' : 'These documents fill no field of 1970.') + '</p>'; }
          draw(); d.querySelector('.pb-ap').addEventListener('change', draw);
        }
      };
    };
  }
  Mock.dialogDef('run-approval', approval('')); Mock.dialogDef('run-approval-year', approval('year')); Mock.dialogDef('run-approval-none', approval('none')); Mock.dialogDef('run-approval-many', approval('many')); Mock.dialogDef('run-approval-consent', approval('consent')); Mock.dialogDef('run-approval-limit', approval('limit'));
  var delRun = Mock.dialogs['delete-run'];
  Mock.dialogDef('delete-run', function (id) { var r = D.run[id], o = delRun(id); if (!r) return o; o.body = '<p class="k-lg"><b>' + esc(r.q) + '</b></p>' + o.body; o.actions = b('Delete answer', { kind: 'danger', act: 'pb-del-run', arg: id }) + b('Cancel', { act: 'close' }); return o; });
  Mock.action('pb-del-run', function (el, id) { D.runs = D.runs.filter(function (r) { return r.id !== id; }); Mock.closeDialog(); if (Mock.ctx.id === 'p16') Mock.refresh(); else Mock.go('#p16'); Mock.toast('The answer is deleted.', { icon: 'delete' }); });

  /* ================================================================ P18 Open questions: each one hangs on its field */
  var factOpen = null;
  function theQ(id) { return find(D.questions, id); }
  function fieldOfQ(q) { var k = Object.keys(Form.questionsOf).filter(function (f) { return Form.questionsOf[f].indexOf(q.id) >= 0; })[0]; return k || (q.year === 1970 ? Form.fieldsOfDocs(q.docs)[0] : '') || ''; }
  function question(q, now) {
    return '<article class="pb-q" id="q-' + q.id + '"' + on(now, q.id) + '><h3>' + esc(q.title) + '</h3><p class="pb-q-m">Tax year ' + q.year + '. ' + (q.from === 'You' ? 'Asked by you' : D.run[q.run] ? 'From the ' + link('answer of the analyst', '#p17/' + q.run) : 'From an answer that is deleted') + ', ' + esc(q.date) + (q.closed ? '. Closed on ' + esc(q.closed) : '') + '.</p>' +
      (q.docs.length || q.sources.length ? '<ul class="pb-q-l">' + q.docs.map(function (d) { return '<li>' + ic('document') + link(D.doc[d].name, '#p06/' + d) + '</li>'; }).join('') + q.sources.map(function (s) { return '<li>' + ic('source') + link(D.source[s].title + ', ' + D.source[s].year, '#p20/' + s) + '</li>'; }).join('') + '</ul>' : '') +
      (q.facts.length ? '<ol class="pb-fact">' + q.facts.map(function (f) { return '<li><time>' + esc(f.at) + '</time><p>' + esc(f.text) + '</p></li>'; }).join('') + '</ol>' : '<p class="pb-q-0">No fact is written down yet.</p>') +
      (factOpen === q.id ? '<form data-act="pb-fact-save" data-arg="' + q.id + '" class="pb-q-f">' + Kit.textarea('New fact', { id: 'pb-fact', attrs: { maxlength: 2000 }, hint: 'It gets the time of now. You cannot change or delete it later.' }) + '<div class="k-row">' + b('Add the fact', { kind: 'primary', size: 's', submit: true }) + b('Cancel', { size: 's', act: 'pb-fact', arg: '' }) + '</div></form>' :
        '<div class="k-row">' + (q.state === 'open' ? b('Add a fact', { size: 's', icon: 'plus', act: 'pb-fact', arg: q.id }) + b('Close', { size: 's', dialog: 'close-question', arg: q.id }) + b('Ask the analyst', { size: 's', kind: 'quiet', act: 'pb-q-ask', arg: q.id }) : b('Open again', { size: 's', act: 'pb-q-open', arg: q.id })) + '</div>') + '</article>';
  }
  Mock.page('p18', {
    states: states('p18', ['conflict']),
    render: function (ctx) {
      var s = ctx.state, closed = s === 'closed', all = D.questions, l = all.filter(function (q) { return (q.state === 'open') !== closed; }), nOpen = all.filter(function (q) { return q.state === 'open'; }).length;
      if (s === 'loading') return Form.head({ title: 'Open questions' }) + Kit.loading('Loading your questions');
      if (s === 'error') return Form.head({ title: 'Open questions' }) + Kit.errorPanel('Your questions cannot be shown.', 'They are still stored. Try again.');
      if (s === 'empty') l = [];
      var groups = []; l.forEach(function (q) { var f = fieldOfQ(q), g = groups.filter(function (x) { return x.f === f; })[0]; if (!g) groups.push(g = { f: f, q: [] }); g.q.push(q); });
      return Form.head({ title: closed ? 'Closed questions' : 'Open questions', lead: 'What only a person can find out. Write down each fact, with its date. Old facts cannot be changed or deleted.', figure: s === 'empty' ? '0' : l.length, figureText: closed ? 'closed' : 'still open', actions: b('Add a question', { kind: 'primary', icon: 'plus', panel: 'pb-question' }) }) +
        Kit.linkTabs('Questions', [{ label: 'Open', href: '#p18', current: !closed, count: s === 'empty' ? 0 : nOpen }, { label: 'Closed', href: '#p18-closed', current: closed, count: all.length - nOpen }]) + (s === 'conflict' ? Kit.notice('info', 'Another window added a fact to this question.', 'Your fact is stored after it. Nothing is lost.') : '') +
        (l.length ? groups.map(function (g) { return '<section class="pb-qg"><div class="pb-qg-l">' + (g.f ? '<h2 class="k-sr">' + esc(D.field[g.f].en) + '</h2>' + Form.cell(g.f, { place: false, size: 2, notes: false }) : '<h2>No field of 1970</h2><p class="k-muted">This question belongs to another year or to no field.</p>') + '</div><div class="pb-qg-r">' + g.q.map(function (q) { return question(q, ctx.arg); }).join('') + '</div></section>'; }).join('') : Kit.emptyState(closed ? 'No closed question.' : 'No open question.', closed ? 'A question that you close stays here with all its facts.' : 'You can write one yourself, or save one from an answer of the analyst.', closed ? b('Show the open questions', { href: '#p18' }) : b('Add a question', { panel: 'pb-question' })));
    },
    mount: function (el, ctx) { var q = ctx.arg && el.querySelector('#q-' + ctx.arg); if (q) return later(30, function () { q.scrollIntoView({ block: 'center' }); }); }
  });
  Mock.action('pb-fact', function (el, id) { var was = factOpen; factOpen = id || null; Mock.refresh(); var t = document.getElementById('pb-fact') || document.querySelector('[data-act="pb-fact"][data-arg="' + was + '"]'); if (t) t.focus(); });
  Mock.action('pb-fact-save', function (el, id) { var t = document.getElementById('pb-fact'); if (!t.value.trim()) { t.focus(); return; } theQ(id).facts.push({ at: D.now.date + ', ' + D.now.time, text: t.value.trim() }); factOpen = null; Mock.refresh(); Mock.toast('The fact is added.'); });
  Mock.action('pb-q-ask', function (el, id) { ask = { mode: 'question', q: theQ(id).title, field: fieldOfQ(theQ(id)) || null, note: '', year: theQ(id).year }; Mock.go('#p16'); Mock.toast('The title is copied. The facts are not sent.', { icon: 'analyst' }); });
  Mock.action('pb-q-open', function (el, id) { theQ(id).state = 'open'; theQ(id).closed = null; Mock.changed({ question: id }); Mock.go('#p18/' + id); Mock.toast('The question is open again.'); });
  Mock.dialogDef('close-question', function (id) { var q = theQ(id) || D.questions[0]; return { title: 'Close this question?', body: '<p class="k-lg"><b>' + esc(q.title) + '</b></p><div class="pb-gap">' + Kit.textarea('Last note', { id: 'pb-last', hint: 'Not needed. It is stored as the last fact.' }) + '</div>', actions: b('Close question', { kind: 'primary', act: 'pb-q-close', arg: q.id }) + b('Cancel', { act: 'close' }) }; });
  Mock.action('pb-q-close', function (el, id) { var q = theQ(id), t = document.getElementById('pb-last').value.trim(); if (t) q.facts.push({ at: D.now.date + ', ' + D.now.time, text: t }); q.state = 'closed'; q.closed = D.now.date; Mock.closeDialog(); Mock.changed({ question: id }); if (Mock.ctx.id === 'p18') Mock.refresh(); Mock.toast('The question is closed. You find it under “Closed”.'); });
  Mock.panelDef('pb-question', function () { return { title: 'Add a question', body: Kit.textarea('Question', { id: 'pb-new-q', attrs: { maxlength: 200 }, hint: 'Max 200 characters.' }) + Kit.select('Field of the form', [{ value: '', label: 'No field' }].concat(Form.ids.map(function (i) { return { value: i, label: D.field[i].de }; })), { id: 'pb-new-f' }) + Kit.select('Tax year', [1970, 1969, 1968], { value: 1970, id: 'pb-new-y' }), foot: b('Add question', { kind: 'primary', act: 'pb-q-add' }) + b('Cancel', { act: 'close-panel' }) }; });
  Mock.action('pb-q-add', function () { var t = document.getElementById('pb-new-q'), f = document.getElementById('pb-new-f').value, id = 'o' + (D.questions.length + 1); if (!t.value.trim()) { Form.invalid(t, 'Write your question.'); return; } D.questions.unshift({ id: id, title: t.value.trim(), year: +document.getElementById('pb-new-y').value, from: 'You', date: D.now.date, docs: [], sources: [], state: 'open', facts: [] }); if (f) (Form.questionsOf[f] = Form.questionsOf[f] || []).push(id); Mock.closePanel(); Mock.changed({ question: id }); Mock.go('#p18/' + id); Mock.toast('The question is added.'); });

  /* ================================================================ P19 Official sources, by tax year */
  var flt = { publisher: '', level: '', year: '' };
  Mock.page('p19', {
    states: states('p19', ['no-match']),
    render: function (ctx) {
      var s = ctx.state, f = s === 'no-match' ? { publisher: 'TEST Federal Office', level: 'Canton ZH' } : flt, head = function (n) { return Form.head({ title: 'Official sources', lead: 'A person approved each source. The analyst can use only these.', figure: n, figureText: 'approved' }); };
      if (s === 'loading') return head('—') + Kit.loading('Loading the sources');
      if (s === 'error') return head('—') + Kit.errorPanel('The sources cannot be shown.', 'Your papers are not affected. Try again.');
      if (s === 'empty') return head(0) + Kit.emptyState('No source is approved yet.', 'The analyst will answer “I do not know”.');
      var ok = D.sources.filter(function (x) { return x.state === 'APPROVED'; }), l = ok.filter(function (x) { return (!f.publisher || x.publisher === f.publisher) && (!f.level || x.level === f.level) && (!f.year || String(x.year) === String(f.year)); }), old = D.sources.filter(function (x) { return x.state !== 'APPROVED'; });
      function uniq(k) { return ok.map(function (x) { return x[k]; }).filter(function (v, i, a) { return a.indexOf(v) === i; }); }
      function row(x) { var fs = x.year === 1970 && x.state === 'APPROVED' ? Form.fieldsOfSource(x.id) : []; return '<li><a class="pb-src-t" href="#p20/' + x.id + '" lang="de">' + esc(x.title) + '</a><p class="pb-src-p">' + esc(x.publisher) + '<br>' + esc(x.level) + '</p><p class="pb-src-v"><span>Valid ' + esc(x.from) + (x.to ? ' to ' + esc(x.to) : ', no end') + '</span><span>Downloaded ' + esc(x.downloaded) + '</span></p><div class="pb-src-f">' + (fs.length ? mini(ctx, fs) + '<span>Explains ' + Kit.plural(fs.length, 'field') + '</span>' : '<span>' + (x.state === 'APPROVED' ? 'No field of 1970' : x.state === 'REPLACED' ? 'Replaced by a newer version' : 'Withdrawn on ' + esc(x.withdrawnOn)) + '</span>') + '</div></li>'; }
      var sel = function (label, k) { return Kit.select(label, [{ value: '', label: 'All' }].concat(uniq(k)), { value: f[k], act: 'pb-src', arg: k, id: 'pb-f-' + k }); };
      return head(ok.length) + '<div class="pb-filter">' + sel('Publisher', 'publisher') + sel('Federation or canton', 'level') + sel('Tax year', 'year') + (f.publisher || f.level || f.year ? b('Clear the filters', { kind: 'quiet', act: 'pb-src', arg: 'clear' }) : '') + '</div>' +
        (l.length ? [1970, 1969].map(function (y) { var g = l.filter(function (x) { return x.year === y; }); return g.length ? '<section class="pb-srcy"><h2><span class="k-sr">Tax year </span>' + y + '</h2><ul class="pb-src">' + g.map(row).join('') + '</ul></section>' : ''; }).join('') : Kit.emptyState('No source matches these filters.', 'Choose another publisher, level or year.', b('Clear the filters', { act: 'pb-src', arg: 'clear' }))) +
        Kit.disclosure('Replaced or withdrawn (' + old.length + ')', '<p class="k-sm pb-gapb">The analyst does not use these. Old answers can still name them.</p><ul class="pb-src">' + old.map(row).join('') + '</ul>') + '<p class="k-sm k-muted">Library ' + esc(D.corpusRelease) + '</p>';
    }
  });
  Mock.action('pb-src', function (el, k) { if (k === 'clear') flt = { publisher: '', level: '', year: '' }; else flt[k] = el.value; if (/-no-match/.test(location.hash)) Mock.go('#p19'); else Mock.refresh(); });

  /* ================================================================ P20 One source */
  Mock.page('p20', {
    states: states('p20', ['no-mark']),
    render: function (ctx) {
      var a = (ctx.arg || (ctx.state === 'replaced' ? 's5' : ctx.state === 'withdrawn' ? 's6' : 's1.3')).split('.'), x = D.source[a[0]], p = +a[1] || 1, st = ctx.state === 'replaced' ? 'REPLACED' : ctx.state === 'withdrawn' ? 'WITHDRAWN' : x && x.state;
      if (ctx.state === 'loading') return '<h1>Source</h1>' + Kit.loading('Loading the source');
      if (ctx.state === 'error') return '<h1>Source</h1>' + Kit.errorPanel('This source cannot be shown.', 'Try again.');
      if (!x) return '<h1>Source</h1>' + Kit.emptyState('This does not exist, or it was deleted.', '', b('Official sources', { kind: 'primary', href: '#p19' }));
      var t = D.sourceText(x.id, Math.min(p, x.pages)), marked = a[1] && ctx.state !== 'no-mark' && t.length > 4 || (a[1] && /^(s1|s2|s3)$/.test(x.id) && ctx.state !== 'no-mark' && !/dieser Quelle/.test(t[2])), fs = st === 'APPROVED' && x.year === 1970 ? Form.fieldsOfSource(x.id) : [], pages = []; for (var i = 1; i <= x.pages; i++) pages.push(i);
      return (st === 'WITHDRAWN' ? Kit.notice('danger', 'This source was withdrawn on ' + (x.withdrawnOn || '15.03.1970') + '.', 'The analyst does not use it any more. Answers that cite it show a warning.') : st === 'REPLACED' ? Kit.notice('info', 'There is a newer version.', 'The analyst uses only the newer one.', { actions: b('Open the newer version', { size: 's', href: '#p20/' + (x.replacedBy || 's1') }) }) : '') +
        '<header class="pb-sh"><p>' + esc(x.publisher) + ', ' + esc(x.level) + ', tax year ' + x.year + '</p><h1 lang="de">' + esc(x.title) + '</h1></header><div class="pb-sg"><section class="pb-page" aria-label="Page ' + p + '"><nav aria-label="Pages of the source">' + pages.map(function (n) { return '<a href="#p20' + (ctx.state === 'ready' ? '' : '-' + ctx.state) + '/' + x.id + '.' + n + '"' + (n === p ? ' aria-current="page"' : '') + ' aria-label="Page ' + n + '">' + n + '</a>'; }).join('') + '</nav><div class="pb-page-t" lang="de"><h2>Seite ' + p + '</h2>' + t.slice(1).map(function (l, i) { return '<p>' + (marked && i === 1 ? '<mark>' + esc(l) + '</mark>' : esc(l)) + '</p>'; }).join('') + '</div>' + (marked ? '<p class="k-sm k-muted">The mark shows the quote that you came from. After a reload the page opens without it.</p>' : '') + '</section>' +
        '<aside><dl class="k-meta"><dt>State</dt><dd><b>' + { APPROVED: 'Approved', REPLACED: 'Replaced', WITHDRAWN: 'Withdrawn' }[st] + '</b></dd><dt>Version</dt><dd>' + x.version + '</dd><dt>Valid from</dt><dd>' + esc(x.from) + '</dd><dt>Valid to</dt><dd>' + (x.to ? esc(x.to) : 'no end') + '</dd><dt>Downloaded</dt><dd>' + esc(x.downloaded) + '</dd><dt>Hash</dt><dd class="k-mono">' + esc(x.hash) + '</dd></dl><div class="k-row">' + b('Download the official file', { icon: 'download', act: 'download', arg: 'the file of ' + x.publisher }) + '</div><p>' + Kit.externalLink('Address of the original', x.url, x.publisher) + '<br><span class="k-sm k-muted">Opens the site of ' + esc(x.publisher) + '</span></p></aside></div>' +
        (fs.length && !ctx.locked ? Form.band('Fields that it explains', '<div class="pb-cells">' + fs.slice(0, 6).map(function (f) { return Form.cell(f, { size: 1, place: false, notes: false }); }).join('') + '</div>' + (fs.length > 6 ? '<p>And ' + Kit.plural(fs.length - 6, 'more field') + '. ' + link('See them all on the form', '#p04') + '</p>' : ''), { help: Kit.plural(fs.length, 'field') + ' of the form 1970' }) : '');
    }
  });

  /* ================================================================ P21 Activity: a log by day */
  function byDay(l) { var o = [], d; l.forEach(function (x) { var p = x.at.split(', '); if (p[0] !== d) o.push({ d: d = p[0], l: [] }); o[o.length - 1].l.push(Object.assign({ t: p[1] }, x)); }); return o; }
  function when(d) { return d === D.now.date ? 'Today' : d === '31.03.1970' ? 'Yesterday' : ''; }
  function logRow(x, ctx) { return '<li' + (x.alarm || x.warn ? ' data-warn' : '') + '><time>' + x.t + '</time><div><b>' + (x.alarm ? ic('alert') : x.warn ? ic('unclear') : '') + esc(x.action) + '</b>' + (x.alarm ? '<p>Contact the operator.</p>' : x.what ? '<p>' + esc(x.what.charAt(0).toUpperCase() + x.what.slice(1)) + (x.doc && !ctx.locked ? '. ' + link('Open', '#p06/' + x.doc) : '') + '</p>' : '') + '</div><span>' + esc(x.device) + '</span></li>'; }
  var stopped = false;
  function jobRow(j, ctx) {
    var s = stopped && /RUNNING|QUEUED/.test(j.state) ? 'CANCELLED' : ctx.state === 'waiting' && /RUNNING|QUEUED/.test(j.state) ? 'WAITING_UNLOCK' : j.state, act = /RUNNING|QUEUED|WAITING/.test(s) ? b('Stop', { size: 's', kind: 'quiet', act: 'pb-stop', arg: j.id }) : /FAILED|CANCELLED/.test(s) ? b('Try again', { size: 's', off: ctx.locked ? 'Unlock first.' : '', act: 'pb-retry', arg: j.id }) : j.href && !ctx.locked ? link('Open', j.href) : '';
    return '<li><div><b>' + esc(j.type) + '</b>' + (ctx.locked ? '' : '<p>' + esc(j.name) + '</p>') + '</div><div>' + Kit.jobState(s, { mins: j.mins, code: j.code, job: true }) + '<p class="k-sm k-muted">' + (j.start ? 'Started ' + esc(j.start) + (/DONE|CANCELLED/.test(s) && j.mins ? ', took ' + j.mins + ' min' : '') : 'Not started yet') + '</p></div><div class="pb-jobs-a">' + act + '</div></li>';
  }
  Mock.page('p21', {
    states: states('p21', ['work-empty', 'stop-all']),
    render: function (ctx) {
      var s = ctx.state, work = /^(work|waiting|work-empty|stop-all)$/.test(s), wait = s === 'waiting' ? D.jobs.filter(function (j) { return /RUNNING|QUEUED/.test(j.state); }).length : 0, live = D.jobs.some(function (j) { return /RUNNING|QUEUED/.test(j.state); }) && !stopped;
      var top = Form.head({ title: 'Activity', lead: work ? 'What the app does for you, and what waits.' : 'Who opened what, and when. Entries are kept for 12 months.' }) + Kit.linkTabs('Activity', [{ label: 'Access log', href: '#p21', current: !work }, { label: 'Work', href: '#p21-work', current: work, count: D.jobs.filter(function (j) { return /RUNNING|QUEUED/.test(j.state); }).length }]);
      if (s === 'loading') return top + Kit.loading('Loading the log'); if (s === 'error') return top + Kit.errorPanel('The log cannot be shown.', 'Try again.');
      if (s === 'empty' || s === 'work-empty') return top + Kit.emptyState('Nothing yet', work ? 'Uploads and questions to the analyst show up here while they run.' : 'The first entry appears when you open your vault.');
      if (work) return top + (wait ? Kit.notice('warning', Kit.plural(wait, 'task') + ' wait for unlock.', 'They go on when your vault is open.', { icon: 'lock', actions: b('Unlock', { kind: 'primary', size: 's', act: 'unlock' }) }) : '') + (live ? '<div class="k-row">' + b('Stop all work', { icon: 'stop', dialog: 'stop-all' }) + '</div>' : '') + '<ul class="pb-jobs">' + D.jobs.map(function (j) { return jobRow(j, ctx); }).join('') + '</ul>';
      return top + (s === 'alarm' ? Kit.notice('danger', 'Safety alarm on ' + D.alarm.at + '.', 'The list of your keys did not match its signature. Contact the operator.', { icon: 'alert', actions: b('Contact of the operator', { href: '#p31' }) }) : '') +
        byDay((s === 'alarm' ? D.log.slice(0, 5).concat([D.alarm], D.log.slice(5)) : D.log)).map(function (g) { return '<section class="pb-day"><h2>' + (when(g.d) ? '<span>' + when(g.d) + '</span>' : '') + esc(g.d.slice(0, 6)) + '<small>' + g.d.slice(6) + '</small></h2><ul class="pb-log">' + g.l.map(function (x) { return logRow(x, ctx); }).join('') + '</ul></section>'; }).join('');
    },
    mount: function (el, ctx) { if (ctx.state === 'stop-all') return later(50, openDialog('stop-all')); }
  });
  Mock.dialogDef('stop-all', function () { return { title: 'Stop all work?', body: '<p>Work that runs is stopped, and work that waits is cancelled. Your documents stay.</p>', actions: b('Stop all work', { kind: 'primary', act: 'pb-stop-all' }) + b('Cancel', { act: 'close' }) }; });
  Mock.action('pb-stop-all', function () { stopped = true; Mock.closeDialog(); if (Mock.ctx.id === 'p21') Mock.go('#p21-work'); Mock.toast('All work is stopped.', { icon: 'stop' }); });
  Mock.action('pb-stop', function (el, id) { find(D.jobs, id).state = 'CANCELLED'; Mock.refresh(); Mock.toast('The work is stopped.', { icon: 'stop' }); });
  Mock.action('pb-retry', function (el, id) { var j = find(D.jobs, id); stopped = false; j.state = 'QUEUED'; j.start = null; Mock.refresh(); Mock.toast('The app tries again.', { icon: 'reload' }); });

  /* ================================================================ Settings: six fields, one is open */
  function keysOpen() { return D.keys.filter(function (k) { return k.state === 'ACTIVE'; }).length; }
  function given(p) { return D.consents.filter(function (c) { return c.id.indexOf(p) === 0 && c.state === 'ACTIVE' && c.provider === D.providers[0].id; })[0]; }
  function sNav(now) {
    var l = [['p22', 'General', 'Language, theme, household'], ['p23', 'Keys', keysOpen() + ' open your vault'], ['p24', 'Sessions', Kit.plural(D.sessions.length, 'open vault')], ['p25', 'AI', given('READ') || given('ANALYST') ? 'You agreed to ' + [given('READ'), given('ANALYST')].filter(Boolean).length + ' of 2 uses' : 'You agreed to nothing'], ['p26', 'Export', D.export.size + ', not encrypted'], ['p27', 'Account', 'Delete everything']];
    return '<nav class="pb-set"' + (now === 'p22' ? '' : ' data-sub') + ' aria-label="Settings">' + l.map(function (x) { return '<a href="#' + x[0] + '"' + (x[0] === now ? ' aria-current="page"' : '') + '><b>' + x[1] + '</b><span>' + x[2] + '</span></a>'; }).join('') + '</nav>' + (now === 'p22' ? '' : '<p class="pb-set-b"><a href="#p22">' + ic('back') + 'All settings</a></p>');
  }
  function sHead(id, o) { return sNav(id) + Form.head(o); }

  /* ---------- P22 General ---------- */
  var lang = 'en';
  function personRole(k) { return D.persons[k].role; }
  Mock.page('p22', {
    states: states('p22', ['conflict', 'no-profile']), locate: false,
    render: function (ctx) {
      var s = ctx.state, lock = ctx.locked || s === 'locked-part', h = sHead('p22', { title: 'General' });
      if (s === 'loading') return h + Kit.loading('Loading your settings'); if (s === 'error') return h + Kit.errorPanel('Your settings cannot be shown.', 'Try again.');
      var th = Mock.theme || 'system';
      function tile(id, label) { return '<button type="button" class="pb-look" data-act="pb-theme" data-arg="' + id + '" data-key="th-' + id + '" aria-pressed="' + (th === id) + '"><span class="pb-look-p" aria-hidden="true">' + (id === 'system' ? '<i data-theme="light"></i><i data-theme="dark"></i>' : '<i data-theme="' + id + '"></i>') + '</span><b>' + label + '</b>' + (th === id ? '<span>' + ic('tick', { size: 's' }) + 'Used now</span>' : '') + '</button>'; }
      return h + Form.band('Language', Kit.radios('Language of the app', [{ value: 'en', label: 'English' }, { value: 'de', label: 'Deutsch' }], { value: lang, row: true, name: 'pb-lang' }) + '<p class="k-muted">Answers of the analyst use this language.</p>', { help: 'It works at once.' }) +
        Form.band('Theme', '<div class="pb-looks" role="group" aria-label="Theme">' + tile('system', 'System') + tile('light', 'Light') + tile('dark', 'Dark') + '</div>', { help: 'Saved in this browser only.' }) +
        Form.band('Household', lock ? '<div class="pb-lockp">' + ic('lock') + '<p><b>Unlock to see this.</b> Names are locked with your key.</p>' + b('Unlock', { kind: 'primary', icon: 'passkey', act: 'unlock' }) + '</div>' : '<div class="pb-save">' + Kit.input('Name of the vault', { value: D.vaultName || 'TEST Household', id: 'pb-vname' }) + b('Save the name', { act: 'pb-vname' }) + '</div><ul class="pb-ppl">' + Object.keys(D.persons).map(function (k) { return '<li><b>' + esc(D.persons[k].name) + '</b><span>' + esc(personRole(k)) + '</span>' + b('Change', { size: 's', panel: 'pb-person', arg: k, attrs: { 'aria-label': 'Change ' + D.persons[k].name } }) + '</li>'; }).join('') + '</ul>' + b('Add a person', { icon: 'plus', panel: 'pb-person', arg: '' }), { help: 'The app puts papers and fields in the right column with these names.' }) +
        Form.band('Profile', s === 'no-profile' ? '<p>' + link('Open your login account', '#p01') + '</p>' : facts([['Name', esc(D.user.name)], ['Email', esc(D.user.email)]]) + '<p>You change this in your ' + link('login account', '#p01') + '.</p>', { help: 'From your login. Read only.' });
    },
    mount: function (el, ctx) {
      el.querySelectorAll('[name=pb-lang]').forEach(function (r) { r.addEventListener('change', function () { lang = r.value; Mock.toast(r.value === 'de' ? 'Gespeichert. This mock-up stays in English, only the privacy page has German text.' : 'Saved'); }); });
      if (ctx.state === 'conflict') return later(50, openDialog('conflict-household'));
      return lockPart(ctx);
    }
  });
  Mock.action('pb-theme', function (el, a) { Mock.setTheme(a); Mock.refresh(); Mock.announce('Saved'); });
  Mock.action('pb-vname', function () { var i = document.getElementById('pb-vname'); if (!i.value.trim()) { i.setAttribute('aria-invalid', 'true'); i.focus(); return; } D.vaultName = i.value.trim(); Mock.toast('Saved', { icon: 'tick' }); });
  Mock.panelDef('pb-person', function (k) {
    var p = D.persons[k]; return { title: p ? 'Change ' + p.name : 'Add a person', body: Kit.input('Name', { value: p ? p.name : '', id: 'pb-pname', hint: 'The name on the papers.' }) + Kit.select('Role', ['Person 1', 'Partner', 'Child', 'Other person'], { value: p ? personRole(k) : 'Child', id: 'pb-prole' }) + Kit.yearInput('Birth year', { value: p && p.born || '', hint: 'Only needed if a field of the form asks for it.', id: 'pb-pyear' }) + (p && k !== 'p1' ? '<p>' + b('Remove this person', { kind: 'quiet', icon: 'delete', dialog: 'pb-remove-person', arg: k }) + '</p>' : ''), foot: b('Save', { kind: 'primary', act: 'pb-psave', arg: k }) + b('Cancel', { act: 'pb-pcancel' }),
      mount: function (el) { el.addEventListener('input', function () { el.setAttribute('data-dirty', ''); }); el.addEventListener('change', function () { el.setAttribute('data-dirty', ''); }); } };
  });
  Mock.action('pb-pcancel', function () { if (document.querySelector('.k-panel-host[data-dirty]')) Mock.dialog('leave-unsaved'); else Mock.closePanel(); });
  Mock.action('pb-psave', function (el, k) { var n = document.getElementById('pb-pname'); if (!n.value.trim()) { Form.invalid(n, 'Write a name.'); return; } var r = document.getElementById('pb-prole').value; if (!D.persons[k]) D.persons[k = 'n' + (Object.keys(D.persons).length + 1)] = { id: k }; D.persons[k].name = n.value.trim(); D.persons[k].role = r; D.persons[k].born = +document.getElementById('pb-pyear').value || null; Mock.closePanel(); Mock.refresh(); Mock.toast('Saved', { icon: 'tick' }); });
  Mock.dialogDef('pb-remove-person', function (k) { k = D.persons[k] ? k : 'p2'; return { title: 'Remove ' + D.persons[k].name + '?', body: '<p>The papers of this person stay. They then belong to “person not known”.</p>', actions: b('Remove person', { kind: 'danger', act: 'pb-prem', arg: k }) + b('Cancel', { act: 'close' }) }; });
  Mock.action('pb-prem', function () { Mock.closeDialog(); Mock.closePanel(); Mock.toast('The mock-up keeps this person, because other pages show the papers.', { icon: 'info' }); });
  Mock.dialogDef('leave-unsaved', function () { return { title: 'Leave without saving?', body: '<p>Your input on this page will be lost.</p>', actions: b('Leave', { kind: 'primary', act: 'pb-leave' }) + b('Stay here', { act: 'close' }) }; });
  Mock.action('pb-leave', function () { Mock.closeDialog(); if (document.querySelector('.k-panel-host')) Mock.closePanel(); else Mock.go('#p04'); });
  function clash(what, a, c) { return function () { return { even: true, title: 'This was changed in another window or on another device.', body: '<p>' + what + '</p><div class="pb-clash"><div><small>There now</small><b>' + a + '</b></div><div><small>Yours</small><b>' + c + '</b></div></div>', actions: b('Keep what is there', { act: 'close-toast', arg: 'Your change was not saved.' }) + b('Use mine', { act: 'close-toast', arg: 'Saved' }) }; }; }
  Mock.dialogDef('conflict', clash('Childcare costs, TEST-Kinderbetreuung.pdf', Kit.money(1), Kit.money(2)));
  Mock.dialogDef('conflict-household', clash('Name of the vault', 'TEST Household', 'TEST Household 2'));
  Mock.dialogDef('conflict-reload', function () { return { title: 'This was changed in another window or on another device.', body: '<p>The two versions cannot be compared here. Copy your text first, if you need it.</p><div class="pb-gap">' + Kit.textarea('Your text', { value: 'TEST fact: this text was not saved.', attrs: { readonly: '' } }) + '</div>', actions: b('Load again', { kind: 'primary', act: 'close-toast', arg: 'The page was loaded again.' }) + b('Cancel', { act: 'close' }) }; });

  /* ---------- P23 Keys ---------- */
  var KIND = { passkey: ['passkey', 'Passkey'], recovery: ['paperkey', 'Recovery key'], hardware: ['hardware', 'Hardware key'] }, newKey = null, gone = null;
  Mock.fresh['add-key'].done = 'Confirmed. Now make the new key.'; Mock.fresh['recovery-key'].done = 'Confirmed. The new recovery key is ready to print.';
  Mock.page('p23', {
    states: states('p23', ['recovery-key', 'damaged']), locate: false,
    render: function (ctx) {
      var s = ctx.state, lock = ctx.locked || s === 'locked-part', chg = s === 'changing', dmg = s === 'damaged', list = s === 'too-few' ? D.keys.filter(function (k) { return k.id === 'k1' || k.id === 'k3'; }) : D.keys, n = list.filter(function (k) { return k.state === 'ACTIVE'; }).length, pass = list.filter(function (k) { return k.state === 'ACTIVE' && k.kind !== 'recovery'; }).length, why = lock ? 'Unlock to change keys.' : chg ? 'New keys are being set. Try again in a few minutes.' : dmg ? 'Contact the operator first.' : '';
      var h = sHead('p23', { title: 'Keys', figure: n, figureText: (n === 1 ? 'key opens' : 'keys open') + ' your vault' });
      if (s === 'loading') return h + Kit.loading('Loading your keys'); if (s === 'error') return h + Kit.errorPanel('Your keys cannot be shown.', 'They still work. Try again.');
      function row(k) {
        var t = k.state === 'UNTESTED', keep = k.kind === 'recovery' ? '' : k.state === 'ACTIVE' && pass < 2 ? 'One passkey and one recovery key must stay. Add a new one first.' : '';
        return '<li class="pb-key"' + (t ? ' data-untested' : '') + '><span class="pb-key-i">' + ic(KIND[k.kind][0]) + '</span><div><h2>' + (lock ? KIND[k.kind][1] : esc(k.name)) + '</h2><p>' + (lock ? '' : KIND[k.kind][1] + ', ') + esc(k.where) + (t ? '' : '.') + (t ? '. <b>Not finished: this key was never tested, so it does not open your vault.</b>' : '') + '</p></div>' +
          '<dl><div><dt>Made on</dt><dd>' + esc(k.made) + '</dd></div><div><dt>Last used</dt><dd>' + (k.used ? esc(k.used) : 'never') + '</dd></div></dl><div class="pb-key-a">' + (lock ? '' : k.kind === 'recovery' ? b('New recovery key', { size: 's', off: why, dialog: 'fresh-check', arg: 'recovery-key' }) : (t ? b('Test it now', { size: 's', off: why, act: 'pb-test', arg: k.id }) : '') + b('Remove', { size: 's', kind: t ? 'quiet' : 'secondary', off: why || keep, act: 'pb-remove', arg: k.id })) + '</div></li>';
      }
      return h + (dmg ? Kit.notice('danger', 'The list of your keys was changed in a wrong way.', 'Nothing was done. Contact the operator.', { actions: b('Contact of the operator', { href: '#p31' }) }) : '') + (chg ? '<section class="pb-chg">' + Kit.progress('New encryption', 12, 28, '12 of 28 done') + '<p>You can go on working. It continues at the next unlock.</p></section>' : '') + (lock ? '<div class="pb-lockp">' + ic('lock') + '<p><b>Unlock to see names and change keys.</b></p>' + b('Unlock', { kind: 'primary', icon: 'passkey', act: 'unlock' }) + '</div>' : '') +
        '<ul class="pb-keys">' + list.map(row).join('') + '</ul>' + (lock ? '' : '<div class="k-row">' + b('Add a passkey', { kind: 'primary', icon: 'plus', off: why, panel: 'pb-addkey', arg: 'passkey' }) + (why ? '' : b('Add a hardware key', { icon: 'hardware', panel: 'pb-addkey', arg: 'hardware' })) + '</div>') +
        '<p class="pb-law">' + esc(D.promises.lost) + '</p>' + Form.band('A key is lost or stolen', '<p class="f-lead">First end the sessions that you do not know. Then remove the key here. The vault gets a new key, and each document is encrypted again.</p><p>A person who had the lost key and an old copy of our database can still read what was stored then. A new key cannot change that.</p><div class="k-row">' + b('Show the sessions', { href: '#p24' }) + (lock ? '' : b('What to do now', { kind: 'quiet', dialog: 'pb-lost' })) + '</div>');
    },
    mount: function (el, ctx) { if (ctx.state === 'recovery-key') return later(50, function () { Mock.panel('pb-recovery'); }); return lockPart(ctx); }
  });
  Mock.dialogDef('pb-lost', function () { return { title: 'A key is lost or stolen', body: '<ol class="pb-ol"><li>End each session that you do not know.</li><li>Check that you can use another key today.</li><li>Remove the lost key. All other sessions end.</li><li>Wait until the new encryption is done. You can go on working.</li><li>Delete the passkey on the device, if you find it again.</li></ol>', actions: b('Show the sessions', { kind: 'primary', href: '#p24' }) + b('Close', { act: 'close' }) }; });
  Mock.action('pb-remove', function (el, id) { gone = id; var k = find(D.keys, id); Mock.dialog(k.state === 'UNTESTED' ? 'remove-untested' : 'remove-key', id); });
  Mock.dialogDef('remove-untested', function (id) { var k = find(D.keys, id) || D.keys[3]; return { title: 'Remove “' + k.name + '”?', body: '<p>This key was never tested and does not open your vault. No new encryption is needed.</p>', actions: b('Remove key', { kind: 'danger', act: 'pb-removed', arg: k.id }) + b('Cancel', { act: 'close' }) }; });
  Mock.dialogDef('remove-key', function (id) {
    var k = find(D.keys, id) || D.keys[1], rest = D.keys.filter(function (x) { return x !== k && x.state === 'ACTIVE'; }); gone = k.id;
    return { title: 'Remove “' + k.name + '”?', body: '<p>These keys stay:</p><ul class="pb-rest">' + rest.map(function (x) { return '<li>' + ic(KIND[x.kind][0]) + '<b>' + esc(x.name) + '</b><span>' + esc(x.where) + '</span></li>'; }).join('') + '</ul><p><b>Can you use one of these today?</b></p>' + Kit.checkbox('Yes, I can use one of these today', { id: 'pb-can' }) + '<p class="pb-gap">This makes a new vault key and locks all other sessions. A person who had the removed key <b>and</b> an old copy of our database can still read what was stored then.</p>', actions: b('Remove key', { kind: 'danger', dialog: 'fresh-check', arg: 'remove-key', id: 'pb-can-b', attrs: { 'aria-disabled': 'true', 'aria-describedby': 'pb-can-w' } }) + b('Cancel', { act: 'close' }) + '<p class="pb-foot-w" id="pb-can-w">Tick the box first.</p>',
      mount: function (d) { var c = d.querySelector('#pb-can'); c.addEventListener('change', function () { d.querySelector('#pb-can-b').setAttribute('aria-disabled', String(!c.checked)); d.querySelector('#pb-can-w').hidden = c.checked; }); } };
  });
  Mock.action('pb-removed', function (el, id) { D.keys = D.keys.filter(function (k) { return k.id !== id; }); Mock.closeDialog(); Mock.refresh(); Mock.toast('The key is removed.', { icon: 'passkey' }); });
  Mock.panelDef('pb-addkey', function (kind) { kind = kind || 'passkey'; return { title: kind === 'hardware' ? 'Add a hardware key' : 'Add a passkey', body: Kit.stepper(['Name', 'Confirm', 'Make', 'Test'], 1) + Kit.input('Name', { value: '', id: 'pb-kname', placeholder: 'TEST laptop', hint: 'So that you know later which key this is.' }) + '<p>' + (kind === 'hardware' ? 'Have the key in your hand. You need it twice: to make it and to test it.' : 'Your device keeps the passkey. It can also go into a cloud account, and then other devices of this account can use it.') + '</p><p>Next, confirm with a key that you already have.</p>', foot: b('Go on', { kind: 'primary', act: 'pb-kgo', arg: kind }) + b('Cancel', { act: 'close-panel' }) }; });
  Mock.action('pb-kgo', function (el, kind) { var n = document.getElementById('pb-kname'); if (!n.value.trim()) { Form.invalid(n, 'Write a name for this key.'); return; } newKey = { id: 'k' + (Date.now() % 100000), kind: kind, name: n.value.trim(), made: D.now.date, used: null, where: kind === 'hardware' ? 'only on this key' : 'only on this device', state: 'UNTESTED' }; Mock.dialog('fresh-check', 'add-key'); });
  Mock.panelDef('pb-maketest', function (step) { var t = step === 'test'; return { title: newKey ? newKey.name : 'New key', body: Kit.stepper(['Name', 'Confirm', 'Make', 'Test'], t ? 4 : 3) + '<h3>' + (t ? 'Now test the new key.' : 'Now make the new key.') + '</h3><p>' + (t ? 'The app opens a copy of your vault key with it. Only a key that passes this test counts.' : 'Your device asks where to keep it, and then for a finger, a face or a PIN.') + '</p>', foot: b(t ? 'Test the key' : 'Make the key', { kind: 'primary', icon: 'passkey', act: 'pb-make', arg: t ? 'done' : 'test' }) + b('Finish later', { act: 'pb-make', arg: 'later' }) }; });
  Mock.action('pb-make', function (el, a) { if (a === 'test') { if (D.keys.indexOf(newKey) < 0) D.keys.push(newKey); Mock.panel('pb-maketest', 'test'); return; } if (a === 'done') newKey.state = 'ACTIVE'; Mock.closePanel(); if (Mock.ctx.id === 'p23') Mock.refresh(); Mock.toast(a === 'done' ? 'The new key passed the test. ' + keysOpen() + ' keys open your vault now.' : 'The key is not finished. It does not open your vault yet.', { icon: 'passkey' }); });
  Mock.action('pb-test', function (el, id) { newKey = find(D.keys, id); Mock.panel('pb-maketest', 'test'); });
  Mock.panelDef('pb-recovery', function (step) {
    var bad = step === 'bad'; if (step === 'test' || bad) return { title: 'New recovery key', body: Kit.stepper(['Print', 'Type', 'Destroy the old one'], 2) + '<h3>Type the key from the paper.</h3><p>This proves that the paper can be read. Until then your old recovery key stays valid.</p>' + Kit.recoveryInput(bad ? { error: 3 } : {}), foot: b('Check the key', { kind: 'primary', act: 'pb-rk', arg: 'done' }) + b('Show the key again', { panel: 'pb-recovery' }) };
    if (step === 'done') return { title: 'New recovery key', body: Kit.stepper(['Print', 'Type', 'Destroy the old one'], 3) + '<h3>The old paper no longer works. Destroy it.</h3><p>The old recovery key no. ' + (D.recoveryKey.number - 1) + ' is not valid any more. Keep the new paper where you keep your passport.</p>', foot: b('Done', { kind: 'primary', act: 'close-panel' }) };
    return { title: 'New recovery key', body: Kit.stepper(['Print', 'Type', 'Destroy the old one'], 1) + Kit.recoverySheet({ number: D.recoveryKey.number + 1 }).replace(D.recoveryKey.date, '01.04.1970') + '<p>Your old recovery key stays valid until you have typed the new one.</p>', foot: b('Print', { kind: 'primary', icon: 'print', act: 'print' }) + b('I have it on paper', { panel: 'pb-recovery', arg: 'test' }) };
  });
  Mock.action('pb-rk', function () { var all = [].slice.call(document.querySelectorAll('[data-rk]')), ok = all.every(function (i) { return i.value.toUpperCase() === 'TEST'; }); if (!ok) { Mock.panel('pb-recovery', 'bad'); Mock.announce('Group 3 has a wrong character'); return; } D.recoveryKey.number++; var k = D.keys.filter(function (x) { return x.kind === 'recovery'; })[0]; k.name = 'Recovery key no. ' + D.recoveryKey.number; k.made = D.now.date; if (Mock.ctx.id === 'p23') Mock.refresh(); Mock.panel('pb-recovery', 'done'); });
  document.addEventListener('mock:fresh', function (e) {
    if (e.detail === 'add-key') { if (!newKey) newKey = { id: 'k9', kind: 'passkey', name: 'TEST laptop', made: D.now.date, used: null, where: 'only on this device', state: 'UNTESTED' }; Mock.panel('pb-maketest', 'make'); }
    if (e.detail === 'recovery-key') Mock.panel('pb-recovery');
    if (e.detail === 'remove-key') { D.keys = D.keys.filter(function (k) { return k.id !== gone; }); D.sessions = D.sessions.filter(function (x) { return x.here; }); if (Mock.ctx.id === 'p23') Mock.refresh(); Mock.dialog({ title: 'The key is removed.', body: '<p>All other sessions are ended. The app now makes a new vault key.</p><p>The passkey still exists on its device. Open the password settings of the device, look for “Scrivener” and delete it there.</p>', actions: b('Done', { kind: 'primary', act: 'close' }) }); }
    if (e.detail === 'consent' && wants) { var old = D.consents.filter(function (c) { return c.id === wants && c.state === 'ACTIVE'; }); old.forEach(function (c) { c.state = 'REPLACED'; }); D.consents.push({ id: wants, purpose: PURPOSE[wants], provider: D.providers[0].id, state: 'ACTIVE', version: 1, given: D.now.date, back: null }); wants = null; if (Mock.ctx.id === 'p25') { if (Mock.ctx.state === 'outdated') Mock.go('#p25'); else Mock.refresh(); } }
  });
  // results of D-FRESH-CHECK that are not a yes
  function freshBad(title, text, first) { return function (a) { return { title: title, body: '<p>' + text + '</p>', actions: first === 'wait' ? b('Confirm with passkey', { kind: 'primary', off: 'Possible again in 5 minutes.' }) + b('Cancel', { act: 'close' }) : b('Try again', { kind: 'primary', act: 'fresh-ok', arg: a || 'export' }) + b('Use the recovery key', { dialog: 'recovery-check', arg: a || 'export' }) + b('Cancel', { kind: 'quiet', act: 'close' }) }; }; }
  Mock.dialogDef('fresh-refused', freshBad('This key does not open your vault.', 'Nothing was done. Choose the passkey that you made for Scrivener, or use another device.'));
  Mock.dialogDef('fresh-expired', freshBad('The confirmation is too old.', 'It was valid for 2 minutes. Nothing was done. Confirm again with your key.'));
  Mock.dialogDef('fresh-too-many', freshBad('Too many tries.', 'Wait 5 minutes. Nothing was done, and your vault stays as it is.', 'wait'));

  /* ---------- P24 Sessions: an open vault is orange ---------- */
  Mock.page('p24', {
    locate: false,
    render: function (ctx) {
      var s = ctx.state, l = s === 'empty' || ctx.locked ? [] : D.sessions, h = sHead('p24', { title: 'Sessions', lead: 'End a session that you do not know, and then remove the lost key.', actions: l.length ? b('Lock everywhere', { kind: 'primary', icon: 'lock', dialog: 'lock-everywhere' }) + b('Go to the keys', { kind: 'quiet', href: '#p23' }) : b('Go to the keys', { href: '#p23' }) });
      if (s === 'loading') return h + Kit.loading('Loading the sessions'); if (s === 'error') return h + Kit.errorPanel('The sessions cannot be shown.', 'Try again.');
      if (!l.length) return h + '<section class="pb-closed">' + ic('lock') + '<h2>No vault is open.</h2><p>Nobody can open your papers now without one of your keys.</p></section>';
      return h + '<ul class="pb-ses">' + l.map(function (x) { return '<li>' + ic('open') + '<div><h2>' + esc(x.device) + '</h2><p>Opened ' + esc(x.start) + (x.here ? '. <b>This browser</b>' : '') + '</p></div><p class="pb-ses-t"><span>Ends at the latest</span><b class="k-fig">' + esc(x.end) + '</b></p>' + (x.here ? b('Lock now', { act: 'lock' }) : b('End this session', { act: 'pb-end', arg: x.id })) + '</li>'; }).join('') + '</ul><p class="k-muted">Each session also locks after 15 minutes without activity.</p>';
    }
  });
  Mock.action('pb-end', function (el, id) { D.sessions = D.sessions.filter(function (x) { return x.id !== id; }); Mock.refresh(); Mock.toast('The session is ended. The vault on that device is locked.', { icon: 'lock' }); });

  /* ---------- P25 AI ---------- */
  var PURPOSE = { READ_UPLOADS: 'Read uploads', ANALYST: 'Analyst' }, wants = null, USE = { READ_UPLOADS: 'The text of each new upload goes to the provider. The AI finds type, year, person and amounts.', ANALYST: 'Your question and the documents that you approve for it go to the provider.' };
  Mock.page('p25', {
    states: states('p25', ['limit100', 'cost-error']), locate: false,
    render: function (ctx) {
      var s = ctx.state, p = D.providers[0], B = s === 'limit80' ? D.budget80 : s === 'limit100' ? Object.assign({}, D.budget, { used: D.budget.limit, reserved: 0 }) : D.budget, h = sHead('p25', { title: 'AI', lead: 'The app also works without AI. You then type the values yourself.' }), unknown = s === 'cost-unknown';
      if (s === 'loading') return h + Kit.loading('Loading the AI settings'); if (s === 'error') return h + Kit.errorPanel('The AI settings cannot be shown.', 'No AI call starts until they can be read.');
      if (s === 'no-provider') return h + Kit.emptyState('No AI provider is set up.', 'The operator has to add one. Until then nothing is sent to an AI.');
      function use(id) {
        var c = given(id), out = s === 'outdated' && id === 'ANALYST', back = D.consents.filter(function (x) { return x.id.indexOf(id) === 0 && x.state === 'WITHDRAWN'; }).pop();
        return '<li' + (c && !out ? ' data-yes' : '') + '><span class="pb-use-m" aria-hidden="true">' + (c && !out ? ic('tick') : '') + '</span><div><h3>' + PURPOSE[id] + '</h3><p>' + USE[id] + '</p></div><div><p><b>' + (out ? 'Agree again to go on' : c ? 'You agreed on ' + esc(c.given) : back ? 'Taken back on ' + esc(back.back) : 'You did not agree') + '</b></p><p>' + (out ? 'The provider changed (country, storage time or text).' : c ? 'Text version ' + c.version : 'Nothing is sent for this.') + '</p></div>' + (c && !out ? b('Take back', { size: 's', dialog: 'withdraw-consent', arg: id }) : b('Give consent', { size: 's', off: ctx.locked ? 'Unlock first.' : '', act: 'pb-consent', arg: id })) + '</li>';
      }
      return h + Form.band('Your consent', '<ul class="pb-use">' + use('READ_UPLOADS') + use('ANALYST') + '</ul>', { help: 'For ' + esc(p.name) + '. You can take it back at any time, also with a locked vault.' }) +
        Form.band('Provider', '<div class="pb-prov" role="radiogroup" aria-label="AI provider">' + D.providers.slice().sort(function (a, c) { return a.id < c.id ? -1 : 1; }).map(function (x) { return '<div' + on(x.id, p.id) + '><label class="k-rd"><input type="radio" name="pb-prov" value="' + x.id + '"' + (x.id === p.id ? ' checked' : '') + '><span><b>' + esc(x.name) + '</b></span></label>' + facts([['Model', esc(x.model)], ['Processed in', esc(x.country)], ['Stored in', esc(x.storage)], ['Keeps the text', esc(x.retention)]]) + '<p>' + Kit.externalLink('Terms', x.terms, x.name) + '</p></div>'; }).join('') + '</div>', { help: 'Only one is active. A new provider replaces the old one, and you agree again.' }) +
        Form.band('Cost of this month', unknown ? Kit.notice('warning', 'The cost cannot be read.', 'No AI call starts until then.') : (s === 'limit80' ? Kit.notice('warning', '80% of the limit is used.', 'At 100% no AI call starts before ' + B.resets + '.') : s === 'limit100' ? Kit.notice('danger', 'The monthly AI limit is reached.', 'No AI call starts before ' + B.resets + '.') : '') + '<div class="pb-cost"><p class="pb-cost-n">' + Kit.money(B.used) + '<span>of ' + Kit.money(B.limit) + ' in ' + esc(B.month) + '</span></p>' + Kit.costMeter(B) + '</div><p class="k-muted">Calculated with our price list. A new month starts on ' + esc(B.resets) + '.</p>', { help: 'Reserved is the cost of a run that is not finished yet.' }) +
        Form.band('Limit', '<div class="pb-save">' + Kit.moneyInput('Monthly limit', { value: D.budget.limit, id: 'pb-limit', error: s === 'cost-error' ? 'The highest limit is CHF ' + D.fmt(B.highest) + '. The operator set it.' : '', hint: 'At most CHF ' + D.fmt(B.highest) + '. The operator set this.' }) + b('Save the limit', { act: 'pb-limit' }) + '</div>');
    },
    mount: function (el) { el.querySelectorAll('[name=pb-prov]').forEach(function (r) { r.addEventListener('change', function () { D.providers.sort(function (a) { return a.id === r.value ? -1 : 1; }); Mock.refresh(); var n = document.querySelector('[name=pb-prov]:checked'); if (n) n.focus(); Mock.toast('The provider is changed. Nothing is sent to it before you agree.'); }); }); }
  });
  Mock.action('pb-consent', function (el, id) { wants = id; Mock.dialog(id === 'ANALYST' ? 'ai-consent-analyst' : 'ai-consent-read'); });
  Mock.dialogDef('withdraw-consent', function (id) { id = PURPOSE[id] ? id : 'ANALYST'; return { title: 'Take back the consent for “' + PURPOSE[id] + '”?', body: '<p>Work that waits is cancelled, work that runs is stopped. Text that was already sent cannot be called back.</p>', actions: b('Take back', { kind: 'primary', act: 'pb-back', arg: id }) + b('Cancel', { act: 'close' }) }; });
  Mock.action('pb-back', function (el, id) { var c = given(id); if (c) { c.state = 'WITHDRAWN'; c.back = D.now.date; } Mock.closeDialog(); if (Mock.ctx.id === 'p25') Mock.refresh(); Mock.toast('The consent is taken back.'); });
  Mock.action('pb-limit', function () { var i = document.getElementById('pb-limit'), m = Mock.parseMoney(i.value), f = i.closest('.k-f'), e = f.querySelector('.k-er'); if (e) e.remove(); if (m === null || m > D.budget.highest) { i.setAttribute('aria-invalid', 'true'); f.insertAdjacentHTML('beforeend', '<p class="k-er" role="alert">' + ic('cross', { size: 's' }) + (m === null ? "Write the amount like 1'234.50" : 'The highest limit is CHF ' + D.fmt(D.budget.highest) + '. The operator set it.') + '</p>'); i.focus(); return; } D.budget.limit = m; Mock.refresh(); Mock.toast('Saved', { icon: 'tick' }); });

  /* ---------- P26 Export: the parts, as large as they are ---------- */
  Mock.page('p26', {
    states: states('p26', ['busy', 'between', 'expired']), locate: false,
    render: function (ctx) {
      var s = ctx.state, X = D.export, parts = /^(parts|busy|between)$/.test(s), h = sHead('p26', { title: 'Export', figure: s === 'empty' ? '0' : esc(X.size), figureText: s === 'empty' ? 'nothing stored yet' : 'in ' + X.parts.length + ' parts' });
      if (s === 'loading') return h + Kit.loading('Loading'); if (s === 'error') return h + Kit.errorPanel('The export cannot be prepared.', 'Your documents are not affected. Try again.');
      if (s === 'empty') return h + Kit.emptyState('There is nothing to export.', 'Your vault has no documents yet.', b('Upload documents', { panel: 'upload' }));
      if (s === 'planning') return h + '<section class="pb-plan" aria-busy="true"><p class="k-st" role="status">' + Kit.work() + 'Making the list of parts...</p></section>';
      var warn = '<p class="pb-law">The files are not encrypted. Keep them in a safe place.</p>';
      if (parts) return h + (s === 'busy' ? Kit.notice('info', 'Wait until the first part is ready.', 'Only one part can be loaded at a time.') : s === 'between' ? Kit.notice('warning', 'Part 1 can finish.', 'Unlock again for the next part.', { icon: 'lock', actions: b('Unlock', { kind: 'primary', size: 's', act: 'unlock' }) }) : '') + '<ol class="pb-parts">' + X.parts.map(function (p) { var st = p.state === 'started'; return '<li style="--n:' + parseFloat(p.size) * 10 + '" data-s="' + (st ? 'started' : 'new') + '"><b class="k-fig"><span class="k-sr">Part </span>' + p.n + '</b><p>' + esc(p.size) + '<br>' + (st ? 'Download started' : 'Not loaded yet') + '</p>' + (s !== 'parts' && !st ? b('Download part ' + p.n, { off: s === 'busy' ? 'Wait until the first part is ready.' : 'Unlock first.' }) : b(st ? 'Load part ' + p.n + ' again' : 'Download part ' + p.n, { kind: st ? 'secondary' : 'primary', icon: 'download', act: 'pb-part', arg: p.n })) + '</li>'; }).join('') + '</ol><p>The app cannot see if your browser saved the file. The list is valid until ' + esc(X.validUntil) + '.</p>' + warn;
      return h + (s === 'expired' ? Kit.notice('info', 'The list of parts is not valid any more.', 'It was valid for 4 hours. Prepare the export again.') : '') + warn + Form.band('What is inside', '<ul class="pb-in">' + X.contains.map(function (c) { return '<li>' + esc(c) + '</li>'; }).join('') + '</ul>', { help: 'Everything that the vault holds, in files that open without this app.' }) + '<div class="pb-go">' + b('Prepare the export', { kind: 'primary', icon: 'export', dialog: 'fresh-check', arg: 'export' }) + '<p class="k-muted">You confirm it with your key.</p><p class="pb-phone">Use a computer for a large export.</p></div>';
    }
  });
  Mock.action('pb-part', function (el, n) { D.export.parts[n - 1].state = 'started'; Mock.refresh(); Mock.toast('The app would download part ' + n + ' here.', { icon: 'download' }); });

  /* ---------- P27 Account ---------- */
  Mock.page('p27', {
    states: states('p27', ['lost-keys', 'fresh-login', 'loading']), locate: false,
    render: function (ctx) {
      var s = ctx.state, C = D.closing, h = sHead('p27', { title: 'Account' });
      if (s === 'loading') return h + Kit.loading('Loading your account'); if (s === 'error') return h + Kit.errorPanel('Your account cannot be shown.', 'Nothing was deleted. Try again.');
      if (s === 'closing' || s === 'running') return '<section class="pb-end"><h1>' + (s === 'running' ? 'The deletion runs. It cannot be stopped.' : 'Your account is deleted on') + '</h1>' + (s === 'running' ? '<p class="k-st" role="status">' + Kit.work() + 'Deleting documents, values and keys</p><p class="f-lead">You can close this window. Backups keep locked copies for max 35 days.</p>' : '<p class="pb-end-d k-fig">' + C.date.slice(0, 6) + '<span>' + C.date.slice(6) + '</span></p><p class="f-lead">You asked for it on ' + C.requested + ' without a key, so the app waits 7 days. Until then nothing is deleted.</p><div class="k-row">' + b('Cancel the deletion', { kind: 'primary', act: 'pb-keep' }) + b('Log out', { act: 'logout' }) + '</div>') + '</section>';
      if (s === 'confirm') return h + '<section class="pb-del"><h2>Delete my account</h2><p class="f-lead">28 documents, 3 years, all values and all answers. This cannot be undone.</p>'.replace('28 documents, 3 years', D.docs.length + ' documents, ' + D.years.length + ' years') + '<div class="pb-del-e"><p><b>Export first?</b> After this step nobody can bring your papers back.</p>' + b('Open the export', { size: 's', href: '#p26' }) + '</div><div class="pb-del-w">' + Kit.input('Type DELETE to go on', { id: 'pb-word', attrs: { autocapitalize: 'characters', spellcheck: 'false' } }) + '<div class="k-row">' + b('Delete my account', { kind: 'danger', dialog: 'fresh-check', arg: 'delete-account', id: 'pb-word-b', attrs: { 'aria-disabled': 'true', 'aria-describedby': 'pb-word-w' } }) + b('Keep my account', { href: '#p27' }) + '</div><p class="k-sm" id="pb-word-w">The button works when the word is right.</p></div></section>';
      if (s === 'lost-keys' || s === 'fresh-login') return h + '<section class="pb-del"><h2>Without a key it takes 7 days</h2><ol class="pb-ol"><li><b>Log in again.</b> This proves that it is you.</li><li><b>Wait 7 days.</b> You can cancel at any time. This protects you if another person has your login.</li><li><b>Everything is deleted.</b></li></ol>' + (s === 'fresh-login' ? Kit.notice('warning', 'Log in again to confirm that it is you.', 'Your last login is too old for this step. You come back to this page.') : '') + '<div class="k-row">' + b('Log in again', { kind: 'primary', href: '#p27-closing', toast: 'You are logged in again. The 7 days start now.' }) + b('Back', { href: '#p27' }) + '</div></section>';
      return h + '<div class="pb-two"><section><h2>This is deleted</h2><ul><li>All documents, their text and their values</li><li>All years, frozen copies and answers</li><li>Your keys and your vault</li></ul></section><section><h2>This stays for a while</h2><ul><li>The access log, 12 months, without your name</li><li>Backups with locked copies, max 35 days</li><li>Text at the AI provider, by its own rules</li></ul></section></div>' +
        Form.band('Delete my account', '<h3 class="pb-ask-h">Can you use a passkey or the recovery key?</h3><div class="pb-ways"><a href="' + (ctx.locked ? '#p03' : '#p27-confirm') + '">' + ic('passkey') + '<b>Yes, I have a key</b><span>' + (ctx.locked ? 'Unlock first. Then it is deleted at once.' : 'It is deleted at once, after you confirm.') + '</span></a><a href="#p27-lost-keys">' + ic('clock') + '<b>No, I lost all keys</b><span>You log in again and wait 7 days.</span></a></div>', { help: 'Export first, if you want to keep something. ' + link('Open the export', '#p26') });
    },
    mount: function (el) { var i = el.querySelector('#pb-word'); if (i) i.addEventListener('input', function () { var ok = i.value.trim() === 'DELETE'; el.querySelector('#pb-word-b').setAttribute('aria-disabled', String(!ok)); el.querySelector('#pb-word-w').textContent = ok ? 'Next, confirm with your key.' : 'The button works when the word is right.'; }); }
  });
  Mock.action('pb-keep', function () { Mock.go('#p27'); Mock.toast('The deletion is cancelled. Your account stays.'); });

  /* ================================================================ Administration */
  function aNav(now) { return Kit.linkTabs('Administration', [{ label: 'Sources', href: '#p28', current: now === 28 }, { label: 'Operations', href: '#p30', current: now === 30 }]); }
  var NOTE = 'Administration. It gives no access to a vault.', STW = { DRAFT: 'Draft', APPROVED: 'Approved', REPLACED: 'Replaced', WITHDRAWN: 'Withdrawn' };
  // the solid square means "there is a source"; a gap is dashed
  function coverage() {
    var A = D.admin, extra = A.missingNeeds.filter(function (m) { return m.year === 1970; }).map(function (m) { return { need: m.need.replace(/ 1970$/, ''), years: { 1969: true, 1970: false } }; }), y = [1970, 1969];
    return '<table class="pb-cov"><caption class="k-sr">What the pack needs, by tax year</caption><thead><tr><th scope="col">What the pack needs</th>' + y.map(function (x) { return '<th scope="col">' + x + '</th>'; }).join('') + '</tr></thead><tbody>' + A.needs.concat(extra).map(function (n) { return '<tr><th scope="row">' + esc(n.need) + '</th>' + y.map(function (x) { var ok = n.years[x]; return '<td data-ok="' + !!ok + '"><i aria-hidden="true"></i><span>' + (ok ? 'Covered' : 'Missing') + '</span></td>'; }).join('') + '</tr>'; }).join('') + '</tbody></table>';
  }
  Mock.page('p28', {
    locate: false,
    render: function (ctx) {
      var s = ctx.state, A = D.admin, gaps = A.needs.reduce(function (n, x) { return n + [1970, 1969].filter(function (y) { return !x.years[y]; }).length; }, A.missingNeeds.filter(function (m) { return m.year === 1970; }).length), h = aNav(28) + Form.head({ title: 'Sources', lead: NOTE, figure: s === 'ready' ? gaps : undefined, figureText: 'needs have no source', actions: b('Add a source', { kind: 'primary', icon: 'plus', panel: 'pb-addsource' }) });
      if (s === 'loading') return h + Kit.loading('Loading the sources'); if (s === 'error') return h + Kit.errorPanel('The sources cannot be shown.', 'Try again.');
      if (s === 'empty') return h + Kit.emptyState('No source yet.', 'The analyst answers “I do not know” until a source is approved.', b('Add a source', { panel: 'pb-addsource' }));
      return h + Kit.table({ caption: 'Sources', cols: [{ label: 'Title' }, { label: 'Publisher' }, { label: 'Federation or canton' }, { label: 'Tax year', r: true }, { label: 'Newest approved' }, { label: 'Drafts', r: true }], rows: A.sources.map(function (x) { return { cells: ['<a class="k-link" lang="de" href="#p29/' + x.id + '">' + esc(x.title) + '</a>', esc(x.publisher), esc(x.level), String(x.year), x.state === 'WITHDRAWN' ? 'Withdrawn' : esc(x.approved), String(x.drafts)] }; }) }) + Form.band('Coverage', coverage(), { help: 'A missing need means: the app can show amounts, but it cannot explain the rule.' });
    }
  });
  Mock.panelDef('pb-addsource', function () { return { title: 'Add a source', body: Kit.input('Title', { lang: 'en', hint: 'As the publisher writes it.' }) + Kit.combo('Publisher', ['TEST Cantonal Office', 'TEST Federal Office']) + Kit.input('Address', { type: 'url', placeholder: 'https://example.invalid/', hint: 'Only the official address of the publisher.' }) + Kit.radios('Jurisdiction', ['Canton ZH', 'Federation'], { value: 'Canton ZH' }), foot: b('Add source', { kind: 'primary', act: 'close-panel', toast: 'The source is added. Now add a version with its file.' }) + b('Cancel', { act: 'close-panel' }) }; });

  /* ---------- P29 One source ---------- */
  function versionsOf(x) { return x.id === 's1' ? D.admin.versions : [{ v: x.version, state: x.state, year: x.year, from: x.from, to: x.to, hash: x.hash, by: 'TEST editor', at: x.downloaded }]; }
  Mock.page('p29', {
    states: states('p29', ['processing', 'conflict', 'approve']),
    render: function (ctx) {
      var s = ctx.state, x = D.source[ctx.arg] || D.source.s1, back = '<p class="pb-up"><a href="#p28">' + ic('back') + 'All sources</a></p>';
      if (s === 'loading') return back + '<h1 lang="de">' + esc(x.title) + '</h1>' + Kit.loading('Loading the versions'); if (s === 'error') return back + '<h1 lang="de">' + esc(x.title) + '</h1>' + Kit.errorPanel('This source cannot be shown.', 'Try again.');
      var one = s === 'first-version', V = one ? [Object.assign({}, D.admin.versions[0], { v: 1 })] : versionsOf(x), dr = V.filter(function (v) { return v.state === 'DRAFT'; })[0], ok = V.filter(function (v) { return v.state === 'APPROVED'; })[0], nofile = s === 'file-missing', proc = s === 'processing', L = [], R = [];
      D.admin.diff.forEach(function (d) { L.push(d.d === 'add' ? null : d); R.push(d.d === 'del' ? null : d); });
      function side(l, sign, word, t) { return '<div><h3>' + t + '</h3><ol lang="de">' + l.map(function (d) { var c = d && d.d !== 'same'; return '<li' + (d ? c ? ' data-d="' + d.d + '" tabindex="-1"' : '' : ' data-d="gap" aria-hidden="true"') + '>' + (c ? '<b lang="en">' + sign + ' ' + word + '</b>' : '') + '<span>' + (d ? esc(d.a) : '') + '</span></li>'; }).join('') + '</ol></div>'; }
      var draft = !dr ? '' : Form.band('Draft, version ' + dr.v, nofile ? Kit.notice('warning', 'File is missing.', 'Add the PDF of the publisher. Without a file there is nothing to compare or approve.', { actions: b('Add the file', { kind: 'primary', size: 's', icon: 'add', panel: 'pb-addversion' }) }) : proc ? '<p class="k-st" role="status">' + Kit.work() + 'The file is read. This takes a few minutes.</p>' : (one ? '<p class="f-lead">First version, nothing to compare.</p>' : '<p class="k-muted">Fields that differ: hash. Tax year and validity are the same.</p><div class="pb-cmp">' + side(L, '−', 'Removed', 'Version ' + ok.v + ', approved') + side(R, '+', 'Added', 'Version ' + dr.v + ', draft') + '</div>') + '<div class="k-row">' + b('Approve this version', { kind: 'primary', dialog: 'approve-version' }) + (one ? '' : b('Next change', { icon: 'down', act: 'pb-next' })) + b('Download the file', { icon: 'download', act: 'download', arg: 'the PDF of the draft' }) + '</div>', { help: nofile || proc ? '' : 'Only a person can approve it. Read the changed lines first.' });
      return back + (s === 'conflict' ? Kit.notice('warning', 'Another editor changed this version.', 'The page was loaded again. Check it once more before you approve.') : '') + '<header class="pb-sh"><p>' + NOTE + '</p><h1 lang="de">' + esc(x.title) + '</h1><p>' + esc(x.publisher) + ', ' + esc(x.level) + '. ' + Kit.externalLink('Address of the original', x.url, x.publisher) + '</p></header>' + draft +
        Form.band('Versions', '<ol class="pb-ver">' + V.map(function (v) { return '<li data-s="' + v.state + '"><b class="k-fig"><span class="k-sr">Version </span>' + v.v + '</b><div><h3>' + STW[v.state] + '</h3><p>' + (v.by ? 'By ' + esc(v.by) + ', ' + esc(v.at) : 'Not approved by a person yet') + '</p></div><dl class="k-meta"><dt>Tax year</dt><dd>' + v.year + '</dd><dt>Valid</dt><dd>' + esc(v.from) + (v.to ? ' to ' + esc(v.to) : ', no end') + '</dd><dt>Hash</dt><dd class="k-mono">' + esc(nofile && v.state === 'DRAFT' ? '—' : v.hash) + '</dd></dl>' + (v.state === 'APPROVED' ? b('Withdraw', { size: 's', dialog: 'withdraw-version', arg: v.v }) : '<span></span>') + '</li>'; }).join('') + '</ol><div class="k-row">' + b('Add a version', { icon: 'plus', panel: 'pb-addversion' }) + '</div>', { help: 'Old versions stay, so that old answers can show their quote.' }) + Form.band('Coverage', coverage(), { help: 'What the pack needs from all sources.' });
    },
    mount: function (el, ctx) { if (ctx.state === 'approve') return later(50, openDialog('approve-version')); }
  });
  var nextAt = -1;
  Mock.action('pb-next', function () { var l = document.querySelectorAll('.pb-cmp [tabindex]'); if (!l.length) return; nextAt = (nextAt + 1) % l.length; l[nextAt].focus({ preventScroll: true }); l[nextAt].scrollIntoView({ block: 'center' }); });
  Mock.panelDef('pb-addversion', function () { return { title: 'Add a version', body: '<div class="pb-file"><p><b>PDF of the publisher</b></p>' + b('Choose the file', { icon: 'add', toast: 'The mock-up takes no file.' }) + '<p class="k-sm k-muted">The server calculates the hash and shows it here.</p></div>' + Kit.yearInput('Tax year', { value: 1970 }) + Kit.dateInput('Valid from', { value: '01.01.1970' }) + Kit.dateInput('Valid to', { value: '', hint: 'Leave it empty if there is no end.' }) + Kit.dateInput('Downloaded on', { value: D.now.date }) + Kit.input('Hash', { value: '—', readonly: true, hint: 'Calculated by the server.' }), foot: b('Add version', { kind: 'primary', act: 'close-panel', toast: 'The draft is added. The app reads the file now.' }) + b('Cancel', { act: 'close-panel' }) }; });
  Mock.dialogDef('approve-version', function () {
    var v = D.admin.versions[0], s = D.source.s1; return { title: 'Approve version ' + v.v + '?', size: 'l', body: '<div class="pb-ap"><div><p>You sign these fields with your name. Version 2 is then replaced.</p><dl class="k-meta pb-gap"><dt>Title</dt><dd lang="de">' + esc(s.title) + '</dd><dt>Publisher</dt><dd>' + esc(s.publisher) + '</dd><dt>Address</dt><dd>' + esc(s.url) + '</dd><dt>Jurisdiction</dt><dd>' + esc(s.level) + '</dd><dt>Tax year</dt><dd>' + v.year + '</dd><dt>Valid</dt><dd>' + v.from + ' to ' + v.to + '</dd><dt>Hash</dt><dd class="k-mono">' + v.hash + '</dd></dl></div><fieldset class="pb-pts"><legend>I checked each point</legend>' + D.admin.approvePoints.map(function (t) { return Kit.checkbox(t); }).join('') + '</fieldset></div>', actions: b('Approve', { kind: 'primary', act: 'pb-approve', id: 'pb-ok', attrs: { 'aria-disabled': 'true', 'aria-describedby': 'pb-ok-w' } }) + b('Cancel', { act: 'close' }) + '<p class="pb-foot-w" id="pb-ok-w">4 points are still open.</p>',
      mount: function (d) { d.querySelector('.pb-pts').addEventListener('change', function () { var n = d.querySelectorAll('.pb-pts input:not(:checked)').length; d.querySelector('#pb-ok').setAttribute('aria-disabled', String(n > 0)); d.querySelector('#pb-ok-w').textContent = n ? Kit.plural(n, 'point') + (n === 1 ? ' is' : ' are') + ' still open.' : ''; }); } };
  });
  Mock.action('pb-approve', function () { var V = D.admin.versions; V[1].state = 'REPLACED'; Object.assign(V[0], { state: 'APPROVED', by: 'TEST editor', at: D.now.date }); D.admin.sources[0].approved = 'Version 3'; D.admin.sources[0].drafts = 0; Mock.closeDialog(); Mock.go('#p29/s1'); Mock.toast('Version 3 is approved.', { icon: 'source' }); });
  Mock.dialogDef('withdraw-version', function (v) { return { title: 'Withdraw version ' + (v || 2) + '?', body: '<p>The analyst cannot use it any more. Earlier answers that cite it show a warning.</p>', actions: b('Withdraw version', { kind: 'danger', act: 'close-toast', arg: 'The mock-up keeps the version, because other pages cite it.' }) + b('Cancel', { act: 'close' }) }; });

  /* ---------- P30 Operator ---------- */
  Mock.page('p30', {
    states: states('p30', ['stale']), locate: false,
    render: function (ctx) {
      var s = ctx.state, A = D.admin, h = aNav(30) + Form.head({ title: 'Operations', lead: 'This page shows technical data only. ' + NOTE });
      if (s === 'loading') return h + Kit.loading('Loading the numbers'); if (s === 'error') return h + Kit.errorPanel('The numbers cannot be read.', 'The app itself can still work. Try again.');
      var old = '<b class="pb-old">' + ic('alert', { size: 's' }) + 'old</b>', T = function (cap, cols, rows) { return Kit.table({ caption: cap, phone: 'scroll', cols: cols, rows: rows.map(function (r) { return { cells: r }; }) }); }, sum = function (k) { return A.jobTypes.reduce(function (n, x) { return n + x[k]; }, 0); };
      return h + (s === 'stale' ? Kit.notice('info', 'No connection.', 'The state is from ' + D.now.time + '.') : '') + '<ul class="pb-ops"><li><b class="k-fig">' + A.openVaults + '</b><span>open vaults</span></li><li><b class="k-fig">' + sum('running') + '</b><span>jobs run, ' + sum('queued') + ' waits</span></li><li><b class="k-fig">' + sum('failed') + '</b><span>jobs failed in the last days</span></li><li><b class="k-fig">' + parseInt(A.backup.age, 10) + ' h</b><span>age of the backup' + (A.backup.old ? ', ' + old : '') + '</span></li></ul>' +
        Form.band('Runners', '<ul class="pb-rnr">' + A.runners.map(function (r) { return '<li' + (r.old ? ' data-old' : '') + '><h3>' + esc(r.id) + (r.old ? old : '') + '</h3>' + facts([['Last sign', esc(r.last)], ['Virus signatures', esc(r.signatures)], ['Units in use', esc(r.units)], ['Version', esc(r.version)]]) + '</li>'; }).join('') + '</ul>', { help: '“old” means: no sign, signatures over 7 days, or a backup over 24 hours.' }) +
        Form.band('Jobs by type', T('Jobs by type', [{ label: 'Type' }, { label: 'Waits', r: true }, { label: 'Runs', r: true }, { label: 'Done', r: true }, { label: 'Failed', r: true }], A.jobTypes.map(function (x) { return [esc(x.type), x.queued, x.running, x.done, x.failed].map(String); }))) +
        Form.band('Failure codes', '<ul class="f-plain f-rows">' + A.failures.map(function (f) { return '<li><span>' + esc(f.code) + '</span><b>' + f.count + '</b></li>'; }).join('') + '</ul>', { help: 'Last 7 days' }) +
        Form.band('Job list', T('Job list', [{ label: 'ID' }, { label: 'Type' }, { label: 'State' }, { label: 'Code' }, { label: 'Time', r: true }, { label: 'Tries', r: true }], A.jobs.map(function (j) { return [j.id, j.type, j.state, j.code || '—', j.at, String(j.tries)].map(esc); }))) +
        Form.band('Users', T('Users', [{ label: 'User ID' }, { label: 'Storage', r: true }, { label: 'AI cost this month', r: true }], A.users.map(function (u) { return [esc(u.id), esc(u.storage), Kit.money(u.cost)]; })), { help: 'No name, no email, no document.' }) + '<p class="k-sm k-muted">Read at ' + D.now.time + '. The page reads the numbers again every 30 seconds.</p>';
    }
  });

  /* ================================================================ P31 Privacy, in both languages */
  var pl = 'en', PV = {
    en: { t: 'Privacy', big: D.promises.no_key, v: 'TEST text, version 1, 01.01.1970', law: 'A lawyer checks this text before other households use the app.', who: 'Who can read your papers?', cols: ['Situation', 'Papers', 'Why'],
      rows: [['A copy of our storage is stolen', 'Nobody', D.promises.copy], ['Your vault is open', 'The running server', D.promises.session + ' In this time the server can read what it works on.'], ['You agree to an AI', 'The AI provider', D.promises.ai + ' The provider can read the text while it works.']],
      b: [['What the app stores', ['Your files, their text and their values, locked with your key.', 'Your login name and email, at the login service.', 'Technical data: number and size of files, times of use, cost of the AI.']], ['Where', ['Server and backups: TEST Country.', 'AI provider: TEST Country, only after you agree.']], ['How long', ['Documents: until you delete them.', 'Backups: locked copies for max 35 days.', 'Access log: 12 months.', 'Text at the AI provider: by its own rules.']], ['What the log holds', ['The time, the action, the device and the kind of thing, for example “a document”. Never its name or its content.']], ['Your rights', ['You can see, correct, export and delete your data in the app at any time.', 'For all other questions write to the operator: test-operator@example.invalid']]] },
    de: { t: 'Datenschutz', big: 'Wir speichern keinen Schlüssel, der Ihren Tresor öffnet. Wenn Sie alle Schlüssel verlieren, können wir nicht helfen.', v: 'TEST-Text, Version 1, 01.01.1970', law: 'Eine juristische Fachperson prüft diesen Text, bevor andere Haushalte die App benutzen.', who: 'Wer kann Ihre Belege lesen?', cols: ['Situation', 'Belege', 'Warum'],
      rows: [['Eine Kopie unseres Speichers wird gestohlen', 'Niemand', 'Wenn jemand unsere Datenbank, unseren Dateispeicher oder unsere Backups kopiert, kann er Ihre Dokumente nicht öffnen, auch nicht mit unseren Server-Passwörtern. Er sieht technische Daten, zum Beispiel wie viele Dateien Sie haben, wie gross sie ungefähr sind und wann Sie die App benutzt haben.'], ['Ihr Tresor ist offen', 'Der laufende Server', 'Ihr Tresor ist nur während Ihrer Sitzung offen und für einen Auftrag, den Sie gestartet haben. In dieser Zeit kann der Server lesen, woran er arbeitet.'], ['Sie stimmen einer KI zu', 'Der KI-Anbieter', 'Für Text, der an einen KI-Anbieter geht, gelten die Speicherregeln dieses Anbieters. Wir zeigen sie, bevor Sie zustimmen. Der Anbieter kann den Text lesen, während er arbeitet.']],
      b: [['Was die App speichert', ['Ihre Dateien, ihren Text und ihre Werte, gesperrt mit Ihrem Schlüssel.', 'Ihren Namen und Ihre E-Mail-Adresse, beim Anmeldedienst.', 'Technische Daten: Zahl und Grösse der Dateien, Zeiten der Benutzung, Kosten der KI.']], ['Wo', ['Server und Backups: TEST-Land.', 'KI-Anbieter: TEST-Land, nur wenn Sie zustimmen.']], ['Wie lange', ['Dokumente: bis Sie sie löschen.', 'Backups: gesperrte Kopien, höchstens 35 Tage.', 'Zugriffsprotokoll: 12 Monate.', 'Text beim KI-Anbieter: nach seinen eigenen Regeln.']], ['Was im Protokoll steht', ['Die Zeit, die Handlung, das Gerät und die Art der Sache, zum Beispiel «ein Dokument». Nie der Name und nie der Inhalt.']], ['Ihre Rechte', ['Sie können Ihre Daten jederzeit in der App ansehen, berichtigen, exportieren und löschen.', 'Für alle anderen Fragen schreiben Sie an die Betreiberin: test-operator@example.invalid']]] }
  };
  Mock.page('p31', {
    layout: 'public', states: ['ready', 'deutsch'],
    render: function (ctx) {
      var l = ctx.state === 'deutsch' ? 'de' : pl, T = PV[l], tag = ' lang="' + l + '"';
      return '<div class="pb-pv-l">' + Kit.segmented('Language', [{ value: 'en', label: 'English' }, { value: 'de', label: 'Deutsch' }], { value: l, act: 'pb-pl' }) + '<span class="k-sm k-muted"' + tag + '>' + T.v + '</span></div><header class="pb-pv"' + tag + '><h1>' + T.t + '</h1><p>' + esc(T.big) + '</p></header>' +
        '<section class="pb-who"' + tag + '><h2>' + T.who + '</h2><ul>' + T.rows.map(function (r, i) { return '<li><h3>' + esc(r[0]) + '</h3><p class="pb-who-a">' + (i ? ic('open') : ic('lock')) + esc(r[1]) + '</p><p>' + esc(r[2]) + '</p></li>'; }).join('') + '</ul></section>' + T.b.map(function (x) { return Form.band(x[0], '<ul class="pb-in">' + x[1].map(function (y) { return '<li>' + esc(y) + '</li>'; }).join('') + '</ul>', { lang: l }).replace('<div class="f-main2">', '<div class="f-main2"' + tag + '>'); }).join('') + '<p class="k-sm k-muted"' + tag + '>' + T.law + '</p>';
    }
  });
  Mock.action('pb-pl', function (el, a) { pl = a; if (Mock.ctx.state === 'deutsch') Mock.go('#p31'); else Mock.refresh(); });

  /* ================================================================ P32 Not found: a place that is not on the form */
  Mock.page('p32', { locate: false, render: function (ctx) { return '<section class="pb-404">' + Form.mini(null, { ghost: true, label: 'Empty form with a gap' }) + '<div><h1>This page does not exist.</h1><p class="f-lead">The address is wrong, or the page was deleted.</p><div class="k-row">' + (ctx.locked ? b('Unlock', { kind: 'primary', href: '#p03' }) : b('Home', { kind: 'primary', href: '#p04' }) + b('Documents', { href: '#p05' })) + '</div></div></section>'; } });

  for (var no = 33; no < 100; no++) Mock.page('p' + no, Object.assign({}, D.pages.p32, { locate: false, render: Mock.pages.p32.render }));
  Mock.page('p00', Object.assign({}, D.pages.p32, { locate: false, render: Mock.pages.p32.render }));

  /* ================================================================ Error screens X1 to X6: the shape of the brand, not whole */
  var F = 'M8 8H264V216H472V472H8Z', Q = 'M296 8H472V184H296Z';
  function svg(inner) { return '<svg viewBox="0 0 480 480" aria-hidden="true">' + inner + '</svg>'; }
  function blocks(n) { return '<div class="pb-x-b" aria-hidden="true">' + Array(31).join('x').split('').map(function (x, i) { return '<i' + (i < n ? ' data-on' : '') + '></i>'; }).join('') + '</div>'; }
  var ERR = {
    x1: { h: 'The app cannot reach the server.', p: 'Check your connection. The app tries again by itself.', live: 1, art: svg('<path d="' + F + '"/><path class="d" d="' + Q + '"/>'), a: b('Try again', { kind: 'primary', href: '#p04' }) },
    x2: { h: 'The service is not ready.', p: 'Your data is not lost.', live: 30, art: blocks(30), a: b('Try again', { kind: 'primary', href: '#p04' }) },
    x3: { h: 'The login service does not answer.', p: 'Your documents are not affected. Try again in a few minutes.', art: svg('<path class="s" d="' + F + '"/><path class="d" d="' + Q + '"/><path d="M330 72h40v40h-40zM370 92h72v26M418 92v18"/>'), a: b('Try again', { kind: 'primary', href: '#p01' }) },
    x4: { h: 'Something went wrong in this page.', p: 'Your documents are not affected. Load the page again.', art: svg('<path d="' + F + '"/><path class="d" d="' + Q + '"/><path class="s" d="M92 312l156-38 38 156-156 38z"/>'), a: b('Load again', { kind: 'primary', href: '#p04' }) + b('Lock now', { icon: 'lock', act: 'lock' }), more: Kit.disclosure('Details', '<dl class="k-meta"><dt>Page</dt><dd>P06</dd><dt>Request</dt><dd class="k-mono">TEST-0000-0000</dd><dt>Version</dt><dd>' + esc(D.version) + '</dd></dl>') },
    x5: { h: 'A new version is available.', p: 'Load the page again. Unsaved input on this page is lost.', art: svg('<path class="d" d="M8 88H184V296H392V472H8Z"/><g transform="translate(80 0) scale(.82)"><path class="f" d="' + F + '"/><path class="s" d="' + Q + '"/></g>'), a: b('Load again', { kind: 'primary', href: '#p04' }) },
    x6: { h: 'This browser cannot open your vault.', p: 'These functions are missing. Use a newer browser.', art: svg('<path class="s" d="' + F + '"/><path class="d" d="' + Q + '"/>'), list: ['Passkeys: they open your vault', 'Encryption in the browser', 'Messages between tabs: they lock all tabs together'], a: b('Read the privacy page', { kind: 'primary', href: '#p31' }) }
  };
  var XT = { x1: 'X1 No connection', x2: 'X2 Service not ready', x3: 'X3 Login service', x4: 'X4 Error in the program', x5: 'X5 New version', x6: 'X6 Old browser' };
  Object.keys(ERR).forEach(function (id) {
    var e = ERR[id];
    Mock.page(id, {
      title: XT[id], layout: 'bare', nav: '', needs: 'A', states: ['ready'],
      render: function () { return '<div class="pb-x"><div class="pb-x-l">' + Kit.logo('lockup') + '</div><div class="pb-x-a">' + e.art + '</div><div class="pb-x-t"><h1>' + esc(e.h) + '</h1><p class="f-lead">' + esc(e.p) + '</p>' + (e.list ? '<ul class="pb-in">' + e.list.map(function (t) { return '<li>' + esc(t) + '</li>'; }).join('') + '</ul>' : '') + (e.live ? '<p data-x-live>' + (e.live === 30 ? 'Next try in 30 seconds.' : 'Next try in 2 seconds.') + '</p>' : '') + '<div class="k-row">' + e.a + '</div>' + (e.more || '') + '</div></div>'; },
      mount: function (el) {
        if (!e.live) return; var line = el.querySelector('[data-x-live]'), pause = e.live === 30 ? 30 : 2, left = pause;
        var t = setInterval(function () { left--; if (left < 1) { pause = e.live === 30 ? 30 : Math.min(60, pause * 2); left = pause; line.textContent = 'Tried again. Next try in ' + Kit.plural(left, 'second') + '.'; } else line.textContent = 'Next try in ' + Kit.plural(left, 'second') + '.'; el.querySelectorAll('.pb-x-b i').forEach(function (i, n) { i.toggleAttribute('data-on', n < left); }); }, 1000);
        return function () { clearInterval(t); };
      }
    });
  });
})();
