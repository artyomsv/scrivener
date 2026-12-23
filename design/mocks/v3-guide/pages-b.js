/* Version 3, The Guide: pages, part B. Analyst, open questions, sources, activity, settings, administration,
   privacy, not found, error screens and the dialogs of section 14. See DESIGN.md. Class prefix "gb-". */
(function () {
  'use strict';
  var D = window.D, Kit = window.Kit, Mock = window.Mock, G = window.G, esc = Kit.esc, ic = Kit.icon, b = Kit.button, plural = Kit.plural;
  var lead = function (t) { return '<p class="g-lead">' + t + '</p>'; }, p = function (t, c) { return '<p' + (c ? ' class="' + c + '"' : '') + '>' + t + '</p>'; };
  var states = function (id, more) { return D.pages[id].states.concat(more || []); };
  var by = function (list, id) { return list.filter(function (x) { return x.id === id; })[0]; };
  var none = function () { return false; };

  /* ================= helpers ================= */
  // one block of a settings page: what it is on the left, the choice on the right
  function set(title, help, html, id) { return '<section class="gb-set"' + (id ? ' id="' + id + '"' : '') + '><div><h2>' + esc(title) + '</h2>' + (help ? p(help, 'k-sm k-muted') : '') + '</div><div class="gb-set-c">' + html + '</div></section>'; }
  // steps of a small flow, for the thread below the header
  function flow(base, labels, now) { return { label: 'Step ' + now + ' of ' + labels.length, items: labels.map(function (t, i) { return { label: t, state: i + 1 < now ? 'done' : 'none', word: i + 1 < now ? 'Done' : i + 1 === now ? 'Now' : 'Later', now: i + 1 === now, href: i + 1 <= now ? base + (i ? '/' + (i + 1) : '') : base }; }) }; }
  var stepNo = function (ctx) { return Math.max(1, +(ctx.arg || 1) || 1); };
  // states that show a locked vault without the unlock page (pages that work without the key)
  function soft(ctx, on) {
    if (on && !ctx.locked) { Object.assign(Mock.vault, { state: 'locked', soft: true, gb: true }); ctx.locked = true; }
    else if (!on && Mock.vault.gb) { Object.assign(Mock.vault, { state: 'open', soft: false, gb: false }); ctx.locked = false; }
  }
  var unlockTo = null, unlock0 = Mock.unlock;
  Mock.unlock = function (to) { to = to || unlockTo; unlockTo = null; unlock0(to); };
  window.addEventListener('hashchange', function () { if (!/^#p03/.test(location.hash)) unlockTo = null; });
  Mock.action('gb-unlock', function (e, to) { G.lockWhy = ''; Mock.vault.gb = false; Mock.vault.soft = false; Mock.go('#p03'); setTimeout(function () { unlockTo = to; }, 60); });
  var unlockBtn = function (to, o) { return b('Unlock', Object.assign({ act: 'gb-unlock', arg: to, icon: 'passkey' }, o)); };
  var onward = function (ctx) { return ctx.locked ? unlockBtn('#' + ctx.id, { kind: 'primary' }) : G.goOn('primary'); };
  // list pages: loading and error keep the left column, so the page does not jump
  function room(ctx, o, what) {
    if (ctx.state === 'loading') { o.body = '<div aria-busy="true">' + Kit.skeleton([{ w: 45 }, { h: 5 }, { h: 5 }, { h: 5 }, { h: 5 }]) + '<p class="k-st" role="status" style="margin-top:var(--space-5)">' + Kit.work() + 'Loading</p></div>'; o.dock = ''; }
    if (ctx.state === 'error') { o.body = Kit.errorPanel(what || 'This list cannot be shown.', 'Something went wrong. Your papers are not affected. Try again.', { actions: ' ' }); o.dock = b('Try again', { kind: 'primary', act: 'reload' }); }
    return G.page(Object.assign({ kind: 'room' }, o));
  }
  function say(el, text) { var s = el.querySelector('[data-er]'); if (s) s.innerHTML = '<span class="k-er" role="alert">' + ic('cross', { size: 's' }) + esc(text) + '</span>'; }
  function busy(btn, text, ms, then) { btn.setAttribute('aria-disabled', 'true'); btn.setAttribute('aria-busy', 'true'); btn.innerHTML = Kit.work() + esc(text); var h = location.hash; setTimeout(function () { if (location.hash === h) then(); }, ms); }

  /* ================================================================ P16 Analyst: one question, very large */
  var draft = { q: '', year: 1970, note: '' }, RUN = { ANSWERED: 'tick', UNKNOWN: 'question', REFUSED: 'stop', FAILED: 'cross', CANCELLED: 'stop' };
  function runList(list) {
    return '<div class="gb-runs"><h2>Asked before</h2>' + (list.length ? '<ul>' + list.map(function (r) {
      return '<li><a href="#p17/' + r.id + '"><span class="k-st k-sm">' + (r.state === 'RUNNING' ? Kit.work() : ic(RUN[r.state], { size: 's' })) + D.runStates[r.state] + '</span><b>' + esc(r.q) + '</b><small>' + (r.kind === 'year' ? 'Year analysis' : 'Year ' + r.year) + ', asked on ' + r.at + '</small></a>' + Kit.iconButton('delete', 'Delete: ' + r.q, { dialog: 'delete-run', arg: r.id }) + '</li>';
    }).join('') + '</ul>' : p('Nothing yet. Your questions and their answers stay here until you delete them.')) + '</div>';
  }
  G.form('gb-ask', function (f, ctx) {
    var year = ctx.state === 'year'; if (year) draft.note = f.elements.q.value; else draft.q = f.elements.q.value.trim();
    if (!year && !draft.q) { say(f, 'Write your question first.'); f.elements.q.focus(); return; }
    busy(document.querySelector('.g-dock .k-btn-primary'), 'Looking for documents...', 900, function () {
      Mock.refresh(); if (year) Mock.dialog('run-approval-year'); else { G.askRun(draft.q, chosen()); fixYear(); }
    });
  });
  // papers that the user chose in the list of documents (P05). They stay chosen until the question is sent.
  function chosen() { return (G.askDocs || []).filter(function (d) { return D.doc[d]; }); }
  function chosenBox() { var l = chosen(); return l.length ? '<section class="gb-chosen"><h2 class="gb-h">' + plural(l.length, 'paper') + ' from your list</h2><ul class="c-lines">' + l.map(function (d) { return '<li>' + Kit.link(D.doc[d].name, '#p06/' + d, { icon: 'document' }) + '</li>'; }).join('') + '</ul><p>' + b('Ask without these', { kind: 'quiet', size: 's', act: 'gb-unchoose' }) + '</p></section>' : ''; }
  Mock.action('gb-unchoose', function () { G.askDocs = null; Mock.refresh(); });
  function fixYear() { if (draft.year === 1970) return; document.querySelectorAll('.k-dlg p').forEach(function (x) { x.innerHTML = x.innerHTML.replace('the year 1970', 'the year ' + draft.year); }); }
  var run0 = Mock.actions['g-run'];
  Mock.action('g-run', function (el, q, ev, ctx) { run0(el, q, ev, ctx); if (D.run.r8 && q === draft.q) { D.run.r8.year = draft.year; draft.q = ''; G.askDocs = null; } });
  Mock.action('gb-example', function (e, a) { var t = document.getElementById('gb-q'); t.value = a; draft.q = a; t.dispatchEvent(new Event('input', { bubbles: true })); t.focus(); });
  Mock.action('gb-year', function (e) { draft.year = +e.value; });
  Mock.action('gb-run-del', function (e, id) { D.runs = D.runs.filter(function (r) { return r.id !== id; }); delete D.run[id]; Mock.closeDialog(); Mock.go('#p16'); Mock.toast('The answer is deleted.'); });
  Mock.page('p16', {
    states: states('p16', ['no-documents', 'cost-unknown']),
    render: function (ctx) {
      var s = ctx.state, year = s === 'year', B = s === 'limit80' ? D.budget80 : s === 'limit100' ? D.budgetFull : D.budget;
      if (s === 'loading') return G.loading('What do you want to know?', 'Your earlier questions are loaded');
      if (s === 'error') return G.error('The analyst cannot be shown');
      if (s === 'no-provider') return G.note('empty', 'There is no analyst here', lead('The operator has not set up an AI provider.') + p('Everything else works without it. You type and check the values yourself.'), b('Go to the next step', { kind: 'primary', href: '#p04' }), { ask: false });
      if (s === 'no-documents') return G.note('empty', 'Upload documents first', lead('The analyst answers from your papers and from official sources. Your vault has no paper yet.'), b('Upload documents', { kind: 'primary', icon: 'add', href: '#p05-upload' }), { ask: false });
      if (['ready', 'empty', 'year', 'limit80', 'limit100', 'cost-unknown'].indexOf(s) < 0) return null;
      var stop = s === 'limit100' ? 'Off until ' + D.budget.resets : s === 'cost-unknown' ? 'Off: the cost is not known' : '';
      var warn = { limit80: Kit.notice('warning', 'CHF ' + D.fmt(D.budget80.used) + ' of CHF ' + D.fmt(D.budget80.limit) + ' are used this month.', 'One more question can reach the limit.', { actions: b('Change the limit', { size: 's', href: '#p25' }) }), limit100: Kit.notice('danger', 'The monthly limit is reached.', 'No AI call starts before ' + D.budget.resets + '.', { actions: b('Open AI settings', { size: 's', href: '#p25' }) }), 'cost-unknown': Kit.notice('danger', 'The cost cannot be read at the moment.', 'No AI call starts.') }[s] || '';
      var tabs = Kit.linkTabs('What the analyst does', [{ label: 'Ask a question', href: '#p16', current: !year }, { label: 'Analyse a year', href: '#p16-year', current: year }]);
      var ai = '<p class="gb-ai">' + ic('machine') + '<span>You talk to an AI. It reads only the documents that you approve. It can be wrong. It is not tax advice.</span></p>';
      var field = '<div class="gb-bigq"><label for="gb-q" class="' + (year ? 'k-lb' : 'k-sr') + '">' + (year ? 'A note for the analyst, if you want' : 'Your question') + '</label><textarea class="k-in' + (year ? '' : ' gb-huge') + '" id="gb-q" name="q" maxlength="4000" rows="' + (year ? 2 : 3) + '" placeholder="' + (year ? '' : 'Write it in your own words') + '" aria-describedby="gb-n">' + esc(year ? draft.note : draft.q) + '</textarea><p class="k-hp" id="gb-n"><span><span data-count>0</span> of 4000 characters. Ctrl and Enter goes on.</span></p><p data-er></p></div>';
      var years = Kit.radios(year ? 'Which year?' : 'For which year?', [1970, 1969], { value: draft.year, row: true, name: 'year', attrs: { 'data-years': '' } }).replace(/<input type="radio"/g, '<input data-act="gb-year" type="radio"');
      return G.page({
        kind: 'step', proofLast: true, proofCls: 'gb-runs-w', proofLabel: 'Asked before', proof: runList(s === 'empty' ? [] : D.runs), before: tabs, title: year ? 'Look through a whole year' : 'What do you want to know?', ask: false,
        body: (year ? lead('The app itself finds missing papers and large changes. The AI explains them.') : '') + warn + '<form id="gb-ask" class="g-body" data-g-form="gb-ask">' + (year ? years + field : field + chosenBox() + (s === 'empty' ? '<div><h2 class="gb-h">Or start with one of these</h2><ul class="gb-ex">' + D.exampleQuestions.map(function (q) { return '<li><button type="button" data-act="gb-example" data-arg="' + esc(q) + '">' + esc(q) + '</button></li>'; }).join('') + '</ul></div>' : '') + years) + '</form>' + ai + (s === 'cost-unknown' ? '' : Kit.costMeter(B)),
        dock: b('Choose documents', { kind: 'primary', submit: !stop, attrs: { form: 'gb-ask' }, off: stop || false }) + (stop ? '' : '<p class="gb-dockt k-sm">Nothing is sent to the AI yet.</p>')
      });
    },
    mount: function (el) {
      var t = el.querySelector('#gb-q'), c = el.querySelector('[data-count]'); if (!t) return null;
      function count() { c.textContent = t.value.length; if (Mock.ctx.state === 'year') draft.note = t.value; else draft.q = t.value; }
      t.addEventListener('input', count); count();
      t.addEventListener('keydown', function (ev) { if (ev.key === 'Enter' && ev.ctrlKey) { ev.preventDefault(); if (Mock.ctx.state !== 'limit100' && Mock.ctx.state !== 'cost-unknown') t.form.requestSubmit(); } });
      return null;
    }
  });

  /* ================================================================ P18 Open questions: one question, what you know, what is new */
  var qList = function (s) { return D.questions.filter(function (q) { return q.state === s; }); };
  function qMeta(q) { return 'Year ' + q.year + ', ' + ({ You: 'noted by you', Analyst: 'from the analyst' }[q.from] || 'from an answer that is deleted') + ', ' + q.date; }
  function facts(q) { return q.facts.length ? '<ol class="gb-facts">' + q.facts.map(function (f) { return '<li><time>' + esc(f.at) + '</time><p>' + esc(f.text) + '</p></li>'; }).join('') + '</ol>' : p('No fact yet.', 'k-muted'); }
  function qProof(q) { return q.docs.length ? '<div class="c-one">' + Kit.paper(q.docs[0], { marks: false }) + '</div>' : '<div class="c-src c-nosrc">' + Kit.emptyArt() + '<h2>No paper belongs to this question.</h2></div>'; }
  function qItem(ctx, q) {
    var i = qList('open').indexOf(q), closing = ctx.state === 'close', open = q.state === 'open', next = qList('open')[i + 1];
    var links = q.docs.map(function (d) { return Kit.link(D.doc[d].name, '#p06/' + d, { icon: 'document' }); }).concat(q.sources.map(function (x) { return Kit.link(D.source[x].title + ' ' + D.source[x].year, '#p20/' + x, { icon: 'source' }); }), q.run && D.run[q.run] ? [Kit.link('The answer it comes from', '#p17/' + q.run, { icon: 'analyst' })] : []);
    return G.page({
      proof: qProof(q), proofLabel: 'Paper of this question', where: esc(qMeta(q)), step: open && i >= 0 ? 'Question ' + (i + 1) + ' of ' + qList('open').length : '', title: closing ? 'What is the answer?' : q.title, titleCls: closing ? '' : 'gb-qt',
      before: ctx.state === 'conflict' ? Kit.notice('info', 'Another fact came in from another device.', 'Both are kept. Yours stands after it.') : '',
      body: (closing ? '<p class="c-quote">' + esc(q.title) + '</p>' : '<section><h2 class="gb-h">What you know so far</h2>' + facts(q) + '</section>') +
        (open ? '<form id="gb-fact" class="gb-form" data-g-form="gb-fact" data-arg="' + q.id + '">' + Kit.textarea(closing ? 'Last note' : 'What is new?', { id: 'gb-t', attrs: { name: 't', maxlength: 1000, rows: 3 }, hint: closing ? 'You can open the question again later.' : 'Facts cannot be changed or deleted later. Add a new one instead.' }) + '<p data-er></p>' + '</form>' : p('Closed on ' + esc(q.closed || D.now.date) + '.', 'k-b')) +
        (closing ? '' : (links.length ? '<ul class="c-lines gb-ln">' + links.map(function (l) { return '<li>' + l + '</li>'; }).join('') + '</ul>' : '') + p(b('Ask the analyst', { kind: 'quiet', size: 's', act: 'gb-q-ask', arg: q.id }) + (next ? b('Next question', { kind: 'quiet', size: 's', href: '#p18/' + next.id }) : '') + b('All questions', { kind: 'quiet', size: 's', href: '#p18' }), 'g-quiet')),
      dock: closing ? b('Back', { href: '#p18/' + q.id }) + b('Close the question', { kind: 'primary', submit: true, attrs: { form: 'gb-fact' } }) : open ? b('Close it', { href: '#p18-close/' + q.id }) + b('Add this fact', { kind: 'primary', submit: true, attrs: { form: 'gb-fact' } }) : b('All questions', { href: '#p18-closed' }) + b('Open again', { kind: 'primary', act: 'gb-q-open', arg: q.id }), ask: { text: 'Ask about this question', docs: q.docs }
    });
  }
  G.form('gb-fact', function (f, ctx) {
    var q = by(D.questions, f.getAttribute('data-arg')), t = f.elements.t.value.trim(), closing = ctx.state === 'close';
    if (!t) { say(f, closing ? 'Write one sentence, so that you understand it next year.' : 'Write what you know now.'); f.elements.t.focus(); return; }
    q.facts.push({ at: D.now.date + ', ' + D.now.time, text: t });
    if (closing) { q.state = 'closed'; q.closed = D.now.date; Mock.toast('The question is closed.'); Mock.go('#p18' + (qList('open').length ? '' : '-empty')); } else { Mock.go('#p18/' + q.id); Mock.toast('The fact is added.'); }
  });
  Mock.action('gb-q-open', function (e, id) { var q = by(D.questions, id); q.state = 'open'; Mock.go('#p18/' + id); Mock.toast('The question is open again.'); });
  Mock.action('gb-q-ask', function (e, id) { var q = by(D.questions, id); draft.q = q.title; draft.year = q.year; Mock.go('#p16'); Mock.toast('The title is copied. Your facts are not sent.'); });
  G.form('gb-newq', function (f) {
    var t = f.elements.t.value.trim(); if (!t) { say(f, 'Write the question first.'); f.elements.t.focus(); return; }
    var id = 'n' + (D.questions.length + 1); D.questions.unshift({ id: id, title: t, year: +f.elements.year.value, from: 'You', date: D.now.date, docs: [], sources: [], state: 'open', facts: [] }); Mock.go('#p18/' + id); Mock.toast('The question is noted.');
  });
  Mock.page('p18', {
    states: states('p18', ['add', 'close', 'conflict']),
    thread: function (ctx) {
      if (['empty', 'loading', 'error', 'add'].indexOf(ctx.state) >= 0) return false; var o = qList('open').length, now = ctx.state === 'conflict' ? 'o2' : ctx.arg;
      return { label: o + ' of ' + D.questions.length + ' questions are open', items: D.questions.map(function (q) { return { label: q.title, state: q.state === 'open' ? 'none' : 'done', word: q.state === 'open' ? 'Open' : 'Closed', now: q.id === now, href: '#p18/' + q.id }; }) };
    },
    render: function (ctx) {
      var s = ctx.state, shut = s === 'closed', l = qList(shut ? 'closed' : 'open'), id = ctx.arg || { conflict: 'o2', close: 'o1' }[s];
      if (id && ['ready', 'close', 'conflict'].indexOf(s) >= 0) { var q = by(D.questions, id); return q ? qItem(ctx, q) : G.common({ state: 'not-found', page: ctx.page }); }
      if (s === 'add') return G.page({ cls: 'g-low', proof: G.poster('empty'), proofCls: 'g-proof-poster', where: 'Open questions', title: 'What do you want to find out?', body: '<form id="gb-newq" class="g-body" data-g-form="gb-newq"><div class="gb-bigq"><label class="k-sr" for="gb-t">Your question</label><textarea class="k-in gb-huge" id="gb-t" name="t" rows="3" maxlength="200" placeholder="One sentence"></textarea><p class="k-hp">Max 200 characters. It stays in your vault and is sent to nobody.</p><p data-er></p></div>' + Kit.radios('For which year?', [1970, 1969], { value: 1970, row: true, name: 'year' }) + '</form>', dock: b('Cancel', { href: '#p18' }) + b('Note this question', { kind: 'primary', submit: true, attrs: { form: 'gb-newq' } }), ask: false });
      if (s === 'empty' || (s === 'ready' && !l.length)) return G.note('empty', 'No open question.', lead('When a paper or an answer leaves something open, note it here. It waits for you until you know more.'), G.goOn() + b('Add a question', { kind: 'primary', href: '#p18-add' }), { kind: 'wide', titleCls: 'g-h-l' });
      if (['ready', 'closed', 'loading', 'error'].indexOf(s) < 0) return null;
      return room(ctx, {
        title: 'Open questions', head: lead(shut ? 'You closed these. Each can be opened again.' : plural(l.length, 'question') + (l.length === 1 ? ' waits' : ' wait') + ' for a fact. Take one when you know more.') + '<nav class="g-sub" aria-label="Questions"><ul><li><a href="#p18"' + (shut ? '' : ' aria-current="page"') + '>Open, ' + qList('open').length + '</a></li><li><a href="#p18-closed"' + (shut ? ' aria-current="page"' : '') + '>Closed, ' + qList('closed').length + '</a></li></ul></nav>',
        body: '<ul class="gb-qs">' + l.map(function (q) { var f = q.facts[q.facts.length - 1]; return '<li><a href="#p18/' + q.id + '"><b>' + esc(q.title) + '</b><span>' + (f ? esc(f.text) + ' <small>' + esc(f.at) + '</small>' : '<em>No fact yet</em>') + '</span><small>' + esc(qMeta(q)) + '</small></a></li>'; }).join('') + '</ul>',
        dock: (shut ? '' : b(l.length > 1 ? 'Take the first' : 'Take it', { kind: 'primary', href: '#p18/' + (l[0] || {}).id })) + b('Add a question', { href: '#p18-add', icon: 'plus' }), ask: 'Ask about an open question'
      });
    }
  });

  /* ================================================================ P19 Official sources */
  var srcF = { year: '', level: '', pub: '' };
  Mock.action('gb-src', function (e, a) { srcF[a || 'year'] = e.value; if (Mock.ctx.state === 'no-match') Mock.go('#p19'); else Mock.refresh(); });
  Mock.action('gb-src-year', function (e, a) { srcF.year = a; if (Mock.ctx.state === 'no-match') Mock.go('#p19'); else Mock.refresh(); });
  Mock.action('gb-src-all', function () { srcF = { year: '', level: '', pub: '' }; if (Mock.ctx.state === 'no-match') Mock.go('#p19'); else Mock.refresh(); });
  function srcTable(l, cap) {
    return Kit.table({ caption: cap, cols: [{ label: 'Source' }, { label: 'For' }, { label: 'Tax year' }, { label: 'Valid' }, { label: 'Downloaded' }], rows: l.map(function (x) { return { cells: ['<a class="gb-t" href="#p20/' + x.id + '" lang="de">' + esc(x.title) + '</a><small class="gb-tp">' + esc(x.publisher) + '</small>', esc(x.level), x.year, x.from + (x.to ? ' to ' + x.to : ', no end'), x.downloaded] }; }) });
  }
  Mock.page('p19', {
    states: states('p19', ['no-match']), thread: none,
    render: function (ctx) {
      var s = ctx.state; if (['ready', 'empty', 'loading', 'error', 'no-match'].indexOf(s) < 0) return null;
      if (s === 'empty') return G.note('empty', 'No source is approved yet.', lead('The analyst will answer “I do not know”.') + p('A person must approve each official text before the analyst can use it.'), onward(ctx), { kind: 'wide', titleCls: 'g-h-l' });
      var ok = D.sources.filter(function (x) { return x.state === 'APPROVED'; }), l = s === 'no-match' ? [] : ok.filter(function (x) { return (!srcF.year || x.year === +srcF.year) && (!srcF.level || x.level === srcF.level) && (!srcF.pub || x.publisher === srcF.pub); }), old = D.sources.filter(function (x) { return x.state !== 'APPROVED'; });
      var uniq = function (k) { return [{ value: '', label: 'All' }].concat(ok.map(function (x) { return x[k]; }).filter(function (x, i, a) { return a.indexOf(x) === i; })); };
      return room(ctx, {
        title: 'Official sources', head: lead('A person approved each source. The analyst can use only these.') + '<div class="gb-filter">' + Kit.segmented('Tax year', [{ value: '', label: 'All years' }, '1970', '1969'], { value: srcF.year, act: 'gb-src-year' }) + Kit.select('Publisher', uniq('publisher'), { value: srcF.pub, act: 'gb-src', arg: 'pub', id: 'gb-pub' }) + Kit.select('Federation or canton', uniq('level'), { value: srcF.level, act: 'gb-src', arg: 'level', id: 'gb-lev' }) + '</div>',
        body: '<p class="k-sm" role="status">' + (l.length ? plural(l.length, 'source') + (l.length < ok.length ? ' of ' + ok.length : '') : 'No match') + '</p>' + (l.length ? srcTable(l, 'Approved sources') : Kit.emptyState('No source matches this filter.', 'Choose another year or publisher.', b('Show all sources', { act: 'gb-src-all', href: s === 'no-match' ? '#p19' : undefined }))) + '<div class="c-more">' + Kit.disclosure('No longer used', p('Old answers can still point to these.', 'k-sm') + '<ul class="c-lines">' + old.map(function (x) { return '<li>' + Kit.link(x.title, '#p20/' + x.id) + '<br><span class="k-sm k-muted">' + (x.state === 'WITHDRAWN' ? 'Withdrawn on ' + x.withdrawnOn : 'There is a newer version') + '</span></li>'; }).join('') + '</ul>', { side: old.length }) + '</div>',
        dock: onward(ctx), ask: 'Ask about an official source'
      }, 'The sources cannot be shown.');
    }
  });

  /* ================================================================ P20 Source: read it page by page */
  function srcArg(ctx) { var a = (ctx.arg || { replaced: 's5', withdrawn: 's6' }[ctx.state] || 's1').split('.'), x = D.source[a[0]]; return { x: x, page: x ? Math.min(x.pages, Math.max(1, +a[1] || 1)) : 1, given: !!a[1] }; }
  function quoteOf(x, page) { var hit = null; Object.keys(D.answers).forEach(function (r) { if (r === 'r8' || r === 'r9') return; D.answers[r].citations.forEach(function (c) { if (c.source === x.id && c.page === page) hit = { quote: c.quote, run: r }; }); }); return hit; }
  Mock.page('p20', {
    thread: function (ctx) { var a = srcArg(ctx); if (!a.x || ctx.state === 'loading' || ctx.state === 'error') return false; return { label: 'Page ' + a.page + ' of ' + a.x.pages, items: Array.apply(null, Array(a.x.pages)).map(function (n, i) { return { label: 'Page ' + (i + 1), state: 'none', word: i + 1 === a.page ? 'Open now' : 'Read', now: i + 1 === a.page, href: '#p20/' + a.x.id + '.' + (i + 1) }; }) }; },
    render: function (ctx) {
      if (ctx.state === 'loading') return G.loading('Source', 'The text of the source is loaded'); if (ctx.state === 'error') return G.error('The source cannot be shown');
      var a = srcArg(ctx), x = a.x; if (!x) return G.note('empty', 'This does not exist, or it was deleted.', lead('All approved sources are in one list.'), b('Official sources', { kind: 'primary', href: '#p19' }));
      var hit = a.given ? quoteOf(x, a.page) : null, bad = x.state === 'WITHDRAWN', url = '#p20/' + x.id + '.', text = D.sourceText(x.id, a.page);
      var sheet = '<article class="gb-page" lang="de" aria-label="Page ' + a.page + '"><header lang="en"><b>Page ' + a.page + '</b><span>of ' + x.pages + '</span></header>' + text.map(function (t, i) { return i ? '<p' + (hit && t === hit.quote ? ' class="gb-hit"' : '') + '>' + (hit && t === hit.quote ? '<mark>' + esc(t) + '</mark>' : esc(t)) + '</p>' : '<h2>' + esc(t) + '</h2>'; }).join('') + '</article>';
      return G.page({
        proof: sheet, proofCls: 'gb-pagew', proofLabel: 'Text of the source', where: esc(x.publisher), step: 'Page ' + a.page + ' of ' + x.pages, titleHtml: '<span lang="de">' + esc(x.title) + '</span>', titleCls: 'gb-long',
        before: bad ? Kit.notice('danger', 'This source was withdrawn on ' + x.withdrawnOn + '.', 'The analyst does not use it any more. Check answers that cite it.') : x.state === 'REPLACED' ? Kit.notice('warning', 'There is a newer version.', 'You read version ' + x.version + '.', { actions: b('Open the newer version', { size: 's', href: '#p20/' + x.replacedBy }) }) : '',
        body: (hit ? '<section class="gb-from"><p class="k-sm">You came from this sentence in your answer</p><blockquote lang="de">' + esc(hit.quote) + '</blockquote>' + Kit.link('Back to the answer', '#p17/' + hit.run) + '</section>' : '') +
          '<dl class="gb-dl"><div><dt>For</dt><dd>' + esc(x.level) + '</dd></div><div><dt>Tax year</dt><dd>' + x.year + '</dd></div><div><dt>Valid from</dt><dd>' + x.from + '</dd></div><div><dt>Valid to</dt><dd>' + (x.to || 'No end') + '</dd></div><div><dt>Downloaded</dt><dd>' + x.downloaded + '</dd></div><div><dt>State</dt><dd>' + { APPROVED: 'Approved by a person', REPLACED: 'Replaced', WITHDRAWN: 'Withdrawn' }[x.state] + '</dd></div><div class="gb-wide"><dt>Hash of the file</dt><dd class="k-mono">' + esc(x.hash) + '</dd></div></dl>' +
          p(Kit.externalLink('Original page', x.url, x.publisher)) + p(b('Download the official file', { kind: 'quiet', size: 's', icon: 'download', act: 'download', arg: x.title + '.pdf' }) + b('All sources', { kind: 'quiet', size: 's', href: '#p19' }), 'g-quiet'),
        dock: (a.page > 1 ? b('Page before', { href: url + (a.page - 1) }) : '') + (a.page < x.pages ? b('Next page', { kind: 'primary', href: url + (a.page + 1) }) : b('Back to all sources', { kind: 'primary', href: '#p19' })), ask: 'Ask about this source'
      });
    },
    mount: function (el) { var m = el.querySelector('mark'), w = el.querySelector('.g-proof'); if (m && w) w.scrollTop = Math.max(0, m.offsetTop - w.clientHeight / 3); return null; }
  });

  /* ================================================================ P21 Activity */
  function day(d) { return d === D.now.date ? 'Today' : d === '31.03.1970' ? 'Yesterday' : d; }
  function group(list, key) { var out = [], was = null; list.forEach(function (x) { var k = key(x); if (k !== was) { out.push({ k: k, l: [] }); was = k; } out[out.length - 1].l.push(x); }); return out; }
  Mock.action('gb-job', function (e, a) { a = a.split(' '); var j = by(D.jobs, a[1]); j.state = a[0] === 'stop' ? 'CANCELLED' : 'QUEUED'; if (a[0] === 'stop') Mock.toast('The work is stopped.'); else { delete j.code; Mock.toast('The work is in the queue again.'); } Mock.refresh(); });
  Mock.action('gb-stop-all', function () { D.jobs.forEach(function (j) { if (j.state === 'RUNNING' || j.state === 'QUEUED') j.state = 'CANCELLED'; }); Mock.closeDialog(); Mock.go('#p21-work'); Mock.toast('All work is stopped.'); });
  function jobRow(j, locked, waits) {
    var live = j.state === 'RUNNING' || j.state === 'QUEUED', name = locked ? j.type : j.name;
    return '<li class="gb-job"><div>' + (locked || !j.href ? '<b>' + esc(name) + '</b>' : '<a href="' + j.href + '"><b>' + esc(name) + '</b></a>') + '<small>' + (locked ? 'Name hidden' : esc(j.type)) + (j.start ? ', started ' + j.start : '') + '</small>' + (j.code ? p(esc(D.failures[j.code][0]), 'k-sm') : '') + '</div><span class="gb-js">' + (waits ? '<span class="k-st">' + ic('clock') + 'Waits for unlock</span>' : (j.state === 'FAILED' ? '<span class="k-st k-er">' + ic('cross', { size: 's' }) + 'Failed</span>' : Kit.jobState(j.state, { mins: j.mins }))) + '</span><div class="gb-ja">' + (live && !waits ? b('Stop', { size: 's', act: 'gb-job', arg: 'stop ' + j.id }) : j.state === 'FAILED' || j.state === 'CANCELLED' ? (locked ? '' : b('Try again', { size: 's', act: 'gb-job', arg: 'again ' + j.id })) : '') + '</div></li>';
  }
  Mock.page('p21', {
    states: states('p21', ['work-empty']), thread: none,
    render: function (ctx) {
      var s = ctx.state, work = s === 'work' || s === 'waiting' || s === 'work-empty'; soft(ctx, s === 'waiting'); if (['ready', 'alarm', 'work', 'waiting', 'empty', 'work-empty', 'loading', 'error'].indexOf(s) < 0) return null;
      var nav = '<nav class="g-sub" aria-label="Activity"><ul><li><a href="#p21"' + (work ? '' : ' aria-current="page"') + '>Access log</a></li><li><a href="#p21-work"' + (work ? ' aria-current="page"' : '') + '>Work</a></li></ul></nav>', locked = ctx.locked;
      if (s === 'empty' || s === 'work-empty') return G.note('empty', 'Nothing yet', lead(work ? 'When the app reads a file or answers a question, you see the work here.' : 'Each login, each unlock and each opened document is noted here.'), onward(ctx), { kind: 'wide', titleCls: 'g-h-l', where: 'Activity' });
      var body, live = D.jobs.filter(function (j) { return j.state === 'RUNNING' || j.state === 'QUEUED'; });
      if (work) {
        var g = [['Now', live], ['Needs you', D.jobs.filter(function (j) { return j.state === 'FAILED'; })], ['Finished', D.jobs.filter(function (j) { return j.state === 'DONE' || j.state === 'CANCELLED'; })]];
        body = (locked ? Kit.notice('info', plural(live.length, 'task') + (live.length === 1 ? ' waits' : ' wait') + ' for unlock.', 'Names of papers are hidden while your vault is locked.', { icon: 'lock', actions: unlockBtn('#p21-work', { size: 's' }) }) : '') + g.filter(function (x) { return x[1].length; }).map(function (x) { return '<section><h2 class="gb-gh">' + x[0] + '</h2><ul class="gb-list">' + x[1].map(function (j) { return jobRow(j, locked, locked && x[0] === 'Now'); }).join('') + '</ul></section>'; }).join('');
      } else {
        var l = s === 'alarm' ? D.log.slice(0, 5).concat([D.alarm], D.log.slice(5)) : D.log;
        body = (s === 'alarm' ? Kit.notice('danger', 'Safety alarm on ' + D.alarm.at + '.', 'Contact the operator.', { icon: 'alert' }) : '') + group(l, function (x) { return x.at.split(',')[0]; }).map(function (x) { return '<section><h2 class="gb-gh">' + day(x.k) + (day(x.k) === x.k ? '' : ' <small>' + x.k + '</small>') + '</h2><ol class="gb-list">' + x.l.map(function (y) { return '<li class="gb-log"' + (y.alarm ? ' data-bad' : '') + '><time>' + y.at.split(', ')[1] + '</time><b>' + (y.alarm ? ic('alert') : y.warn ? ic('unclear') : '') + esc(y.action) + (y.alarm ? '. Contact the operator' : '') + '</b><span>' + esc(y.device) + '</span>' + (y.doc && !locked ? Kit.link('Open', '#p06/' + y.doc, { attrs: { 'aria-label': 'Open the document of ' + y.at } }) : '<i></i>') + '</li>'; }).join('') + '</ol></section>'; }).join('') + p('That is all. Entries are kept for 12 months.', 'k-sm k-muted');
      }
      return room(ctx, { title: 'Activity', head: lead(work ? 'What the app does for you now, and what it did.' : 'What happened in your vault, newest first. The log never names a document.') + nav, body: body, dock: onward(ctx) + (work && live.length && !locked ? b('Stop all work', { dialog: 'stop-all' }) : ''), ask: 'Ask about your papers' }, work ? 'The work cannot be shown.' : 'The log cannot be shown.');
    }
  });

  /* ================================================================ P22 General */
  var ROLES = ['Person 1', 'Partner', 'Child', 'Other person'], lang = 'English';
  Mock.action('gb-lang', function (e) { lang = e.value; Mock.toast(lang === 'Deutsch' ? 'Gespeichert. (Mock-up: the texts stay in English.)' : 'Saved'); });
  Mock.action('gb-theme', function (e) { Mock.setTheme(e.value); Mock.toast('Saved in this browser.'); });
  function picks(name, legend, list, val, act) { return '<fieldset class="c-pick gb-pick"><legend class="k-sr">' + esc(legend) + '</legend>' + list.map(function (x) { x = typeof x === 'object' ? x : { value: x, label: x }; return '<label class="k-rd"><input type="radio" name="' + name + '" value="' + esc(x.value) + '"' + (act ? ' data-act="' + act + '"' : '') + (String(x.value) === String(val) ? ' checked' : '') + '><span>' + esc(x.label) + (x.hint ? '<small>' + esc(x.hint) + '</small>' : '') + '</span></label>'; }).join('') + '</fieldset>'; }
  var docsOf = function (id) { return D.docs.filter(function (d) { return d.person === id; }); };
  G.form('gb-vault', function (f, ctx) { var v = f.elements.v.value.trim(); if (!v) { say(f, 'Give the vault a name.'); return; } if (ctx.state === 'conflict') return Mock.dialog('conflict-name', v); D.vault.name = v; Mock.toast('Saved'); });
  Mock.dialogDef('conflict-name', function (v) { return { even: true, title: 'This was changed in another window or on another device.', body: '<p>Name of your vault</p><div class="k-now" style="margin-top:var(--space-4)"><div><small>There now</small>TEST Home</div><span></span><div><small>Yours</small>' + esc(v || D.vault.name) + '</div></div>', actions: b('Keep what is there', { act: 'close-toast', arg: 'Your change was not saved.' }) + b('Use mine', { act: 'close-toast', arg: 'Saved' }) }; });
  function person(ctx) {
    var id = ctx.arg || 'new', x = D.persons[id], docs = x ? docsOf(id) : [];
    return G.page({
      cls: x ? '' : 'g-low', proofLast: !!x, proofCls: x ? '' : 'g-proof-poster', proofLabel: 'Papers of this person', proof: x ? '<div class="gb-runs"><h2>' + (docs.length ? 'Papers of ' + esc(x.name) : 'No paper names this person') + '</h2><ul>' + docs.slice(0, 8).map(function (d) { return '<li><a href="#p06/' + d.id + '"><b>' + esc(d.name) + '</b><small>' + esc(D.types[d.type].en) + (d.year ? ', ' + d.year : '') + '</small></a></li>'; }).join('') + '</ul>' + (docs.length > 8 ? p('and ' + (docs.length - 8) + ' more', 'k-sm') : '') + '</div>' : G.poster('empty'),
      where: Kit.link('General settings', '#p22'), title: x ? 'Who is this?' : 'Who else belongs to your household?', titleCls: x ? '' : 'gb-long',
      body: '<form id="gb-person" class="g-body" data-g-form="gb-person" data-arg="' + esc(id) + '">' + Kit.input('Name', { name: 'n', id: 'gb-n', value: x ? x.name : '', hint: 'As it stands on the papers, so that the app finds the right person.' }) + '<p data-er></p><div><p class="k-lb" aria-hidden="true">Role in the tax return</p>' + picks('role', 'Role in the tax return', ROLES, x ? x.role : 'Child') + '</div>' + Kit.yearInput('Year of birth', { name: 'y', value: x && x.born, hint: 'Only needed for a child.' }) + '</form>' + (x && id !== 'p1' ? p(b('Remove from the household', { kind: 'quiet', size: 's', dialog: 'remove-person', arg: id }), 'g-quiet') : ''),
      dock: b('Cancel', { href: '#p22' }) + b(x ? 'Save' : 'Add this person', { kind: 'primary', submit: true, attrs: { form: 'gb-person' } }), ask: false
    });
  }
  G.form('gb-person', function (f) {
    var id = f.getAttribute('data-arg'), n = f.elements.n.value.trim(), y = +f.elements.y.value || null, r = f.querySelector('[name=role]:checked').value; if (!n) { say(f, 'Write a name.'); f.elements.n.focus(); return; }
    if (!D.persons[id]) { id = 'n' + (Object.keys(D.persons).length + 1); D.persons[id] = { id: id }; } Object.assign(D.persons[id], { name: n, role: r, born: y }); Mock.go('#p22'); Mock.toast('Saved');
  });
  Mock.dialogDef('remove-person', function (id) {
    var x = D.persons[id] || D.persons.c1, n = docsOf(x.id).length;
    return n ? { title: x.name + ' cannot be removed yet', body: p(plural(n, 'paper') + (n === 1 ? ' names' : ' name') + ' this person. Give ' + (n === 1 ? 'it' : 'them') + ' another person first.'), actions: b('Show the papers', { kind: 'primary', href: '#p05' }) + b('Close', { act: 'close' }) } : { title: 'Remove ' + x.name + '?', body: p('No paper names this person. Nothing else changes.'), actions: b('Remove person', { kind: 'danger', act: 'gb-person-del', arg: x.id }) + b('Cancel', { act: 'close' }) };
  });
  Mock.action('gb-person-del', function (e, id) { delete D.persons[id]; Mock.closeDialog(); Mock.go('#p22'); Mock.toast('The person is removed.'); });
  function settings(ctx, now, o, what) { return room(ctx, Object.assign({ ask: 'Ask about your papers', dock: onward(ctx) }, o, { head: (o.lead ? lead(o.lead) : '') + G.areaNav('settings', now, 'Settings') }), what); }
  Mock.page('p22', {
    states: states('p22', ['person', 'conflict', 'no-profile']), thread: none,
    render: function (ctx) {
      var s = ctx.state; soft(ctx, s === 'locked-part'); if (s === 'person') return ctx.locked ? null : person(ctx);
      if (['ready', 'locked-part', 'loading', 'error', 'conflict', 'no-profile'].indexOf(s) < 0) return null;
      var login = Kit.externalLink('Open your login account', 'https://example.invalid/login', 'TEST Login');
      return settings(ctx, 'p22', {
        title: 'Settings', lead: 'Each change is saved by itself.',
        body: set('Language', 'Answers of the analyst use this language too.', picks('lang', 'Language', ['English', 'Deutsch'], lang, 'gb-lang')) +
          set('Colours', 'Saved in this browser only.', picks('theme', 'Colours', [{ value: 'light', label: 'Light' }, { value: 'dark', label: 'Dark' }, { value: 'system', label: 'Like the device' }], Mock.theme || 'system', 'gb-theme')) +
          set('Household', 'The app uses it to sort your papers and to see which are missing.', ctx.locked ? '<div class="gb-lockd">' + ic('lock') + '<p><b>Unlock to see this.</b></p>' + unlockBtn('#p22', { size: 's' }) + '</div>' :
            '<ul class="gb-pers">' + Object.keys(D.persons).map(function (k) { var x = D.persons[k], n = docsOf(k).length; return '<li><a href="#p22-person/' + k + '"><b>' + esc(x.name) + '</b><span>' + esc(x.role) + (x.born ? ', born ' + x.born : '') + '</span><small>' + plural(n, 'paper') + '</small><em>Change</em></a></li>'; }).join('') + '</ul><p>' + b('Add a person', { icon: 'plus', href: '#p22-person/new' }) + '</p><form class="gb-inl" data-g-form="gb-vault">' + Kit.input('Name of your vault', { name: 'v', id: 'gb-v', value: D.vault.name }) + b('Save', { submit: true }) + '<p data-er></p></form>') +
          set('Profile', 'You change this in your login account.', (s === 'no-profile' ? '' : '<dl class="gb-dl"><div><dt>Name</dt><dd>' + esc(D.user.name) + '</dd></div><div><dt>Email</dt><dd>' + esc(D.user.email) + '</dd></div></dl>') + p(login))
      }, 'The settings cannot be shown.');
    },
    mount: function (el, ctx) { // these two states are far down on the page
      var t = ctx.state === 'conflict' ? setTimeout(function () { Mock.dialog('conflict-name'); }, 0) : 0, l = el.querySelectorAll('.gb-set');
      if (ctx.state === 'no-profile' && l.length) setTimeout(function () { l[l.length - 1].scrollIntoView({ block: 'center' }); }, 0);
      return function () { clearTimeout(t); };
    }
  });

  /* ================================================================ P23 Keys */
  var KIND = { passkey: ['passkey', 'Passkey'], hardware: ['hardware', 'Hardware key'], recovery: ['paperkey', 'Recovery key'] }, adding = { kind: 'passkey', name: '', phase: 0 }, removing = null, changing = 0;
  var works = function () { return D.keys.filter(function (k) { return k.state === 'ACTIVE'; }); };
  Mock.fresh['add-key'] = { t: 'You want to add a key to your vault.', done: 'Confirmed with your key.', go: '#p23-add/3' };
  Mock.fresh['recovery-key'] = { t: 'You want to replace your recovery key.', done: 'Confirmed. The old key still works.', go: '#p23-recovery/2' };
  Mock.fresh['remove-key'] = { t: 'You want to remove a key and lock all other sessions.', done: 'The key is removed.', go: '#p23-removed' };
  Mock.fresh['new-keys'] = { t: 'You want to lock all papers again with new keys.', done: 'The new encryption runs.', go: '#p23-changing' };
  document.addEventListener('mock:fresh', function (ev) {
    if (ev.detail === 'remove-key') { removing = removing || by(D.keys, 'k2'); D.keys = D.keys.filter(function (k) { return k !== removing; }); D.sessions = D.sessions.filter(function (e) { return e.here; }); }
    if (ev.detail === 'consent') { D.consents.forEach(function (c) { if (c.id === giving) Object.assign(c, { state: 'ACTIVE', given: D.now.date, back: null, provider: D.providers[0].id }); }); if (Mock.ctx.id === 'p25') Mock.go('#p25'); }
  });
  Mock.dialogDef('remove-key', function (id) {
    var k = by(D.keys, id) || by(D.keys, 'k2') || D.keys[0], rest = works().filter(function (x) { return x !== k; }); removing = k;
    if (k.state !== 'ACTIVE') return { title: 'Remove “' + k.name + '”?', body: p('This key was never tested, so it opens nothing. The other keys do not change.'), actions: b('Remove key', { kind: 'danger', act: 'gb-key-del', arg: k.id }) + b('Cancel', { act: 'close' }) };
    return { title: 'Can you use one of these today?', body: p('You want to remove “' + esc(k.name) + '”. These keys stay:') + '<ul class="gb-stay">' + rest.map(function (x) { return '<li>' + ic(KIND[x.kind][0]) + '<b>' + esc(x.name) + '</b><small>' + KIND[x.kind][1] + '</small></li>'; }).join('') + '</ul>' + Kit.checkbox('Yes, I can use one of these today.', { id: 'gb-can', act: 'gb-can' }) + p('This makes a new vault key and locks all other sessions. A person who had the removed key <b>and</b> an old copy of our database can still read what was stored then.', 'k-sm') + '<p class="k-sm" id="gb-canw">The button works after your yes.</p>', actions: b('Remove key', { kind: 'danger', dialog: 'fresh-check', arg: 'remove-key', id: 'gb-rm', attrs: { 'aria-disabled': 'true', 'aria-describedby': 'gb-canw' } }) + b('Cancel', { act: 'close' }) };
  });
  Mock.action('gb-can', function (e) { var r = document.getElementById('gb-rm'); if (e.checked) r.removeAttribute('aria-disabled'); else r.setAttribute('aria-disabled', 'true'); document.getElementById('gb-canw').hidden = e.checked; });
  Mock.action('gb-key-del', function (e, id) { D.keys = D.keys.filter(function (k) { return k.id !== id; }); Mock.closeDialog(); Mock.go('#p23'); Mock.toast('The key is removed.'); });
  Mock.action('gb-kind', function (e) { adding.kind = e.value; });
  G.form('gb-kname', function (f) { var n = f.elements.n.value.trim(); if (!n) { say(f, 'Give the key a name, so that you know it again.'); f.elements.n.focus(); return; } adding.name = n; adding.phase = 0; Mock.dialog('fresh-check', 'add-key'); });
  Mock.action('gb-kgo', function (e) { busy(e, adding.phase ? 'The app tests the key...' : 'Waiting for your device...', 1100, function () { if (!adding.phase) { adding.phase = 1; return Mock.refresh(); } var k = by(D.keys, 'k9'); if (!k) D.keys.push({ id: 'k9', kind: adding.kind, name: adding.name || 'TEST new key', made: D.now.date, used: null, where: adding.kind === 'hardware' ? 'only on this key' : 'only on this device', state: 'ACTIVE' }); Mock.go('#p23-add/4'); }); });
  Mock.action('gb-kfinish', function (e, id) { busy(e, 'Testing...', 1100, function () { by(D.keys, id).state = 'ACTIVE'; Mock.refresh(); Mock.toast('The key is tested. ' + works().length + ' keys open your vault now.', { icon: 'passkey' }); }); });
  G.form('gb-rec', function (f) { var all = [].every.call(f.querySelectorAll('[data-rk]'), function (i) { return i.value.trim().toUpperCase() === 'TEST'; }); if (!all) { say(f, 'This is not the same key. Compare each group with the paper. In this mock-up each group is TEST.'); return; } var k = D.keys.filter(function (x) { return x.kind === 'recovery'; })[0]; k.name = 'Recovery key no. 2'; k.made = D.now.date; Mock.go('#p23-recovery/4'); });
  var ADD = ['Choose the kind', 'Give it a name', 'Make and test it', 'Ready'], REC = ['Why a new one', 'Print it', 'Type it once', 'Ready'];
  function addKey(n) {
    var w = Kit.link('Keys', '#p23') + ', add a key', st = 'Step ' + n + ' of 4', o = { ask: false, where: w, step: st, cls: 'g-low', proofCls: 'g-proof-poster', proof: G.poster(n === 4 ? 'open' : 'locked') };
    if (n === 1) return G.page(Object.assign(o, { title: 'What kind of key?', body: picks('kind', 'Kind of key', [{ value: 'passkey', label: 'Passkey', hint: 'On your phone or computer. You use your finger, your face or a PIN.' }, { value: 'hardware', label: 'Hardware key', hint: 'A small device that you plug in or hold to the phone.' }], adding.kind, 'gb-kind'), dock: b('Cancel', { href: '#p23' }) + b('Go on', { kind: 'primary', href: '#p23-add/2' }) }));
    if (n === 2) return G.page(Object.assign(o, { title: 'What do you call it?', body: lead('Choose a name that tells you where the key is.') + '<form id="gb-kname" data-g-form="gb-kname">' + Kit.input('Name of the key', { name: 'n', id: 'gb-kn', value: adding.name, hint: 'For example TEST tablet' }) + '<p data-er></p></form>' + p('Next, you confirm with a key that you already have.', 'k-sm'), dock: b('Back', { href: '#p23-add' }) + b('Confirm with your key', { kind: 'primary', icon: 'passkey', submit: true, attrs: { form: 'gb-kname' } }) }));
    if (n === 3) return G.page(Object.assign(o, { title: adding.phase ? 'Now use it once' : 'Make the new key', body: lead(adding.phase ? 'The key is made. The app opens a test box with it. Only after that it counts.' : 'Your device asks you to save a passkey for this app.') + '<ol class="c-three"><li><b>1</b><div><b>Make the key</b><br><span class="k-sm k-muted">' + (adding.phase ? 'Done' : 'Now, on your device') + '</span></div></li><li><b>2</b><div><b>Test the key</b><br><span class="k-sm k-muted">' + (adding.phase ? 'Now' : 'After that') + '</span></div></li></ol>', dock: b('Stop', { href: '#p23', toast: 'The new key is not used.' }) + b(adding.phase ? 'Test the key' : 'Make the key', { kind: 'primary', act: 'gb-kgo' }) }));
    return G.page(Object.assign(o, { title: works().length + ' keys open your vault now', titleCls: 'g-h-l', body: lead('“' + esc(adding.name || 'TEST new key') + '” is added and tested.'), dock: b('Back to your keys', { kind: 'primary', href: '#p23' }) }));
  }
  function recKey(n) {
    var o = { ask: false, where: Kit.link('Keys', '#p23') + ', new recovery key', step: 'Step ' + n + ' of 4' };
    if (n === 1) return G.page(Object.assign(o, { cls: 'g-low', proof: G.poster('locked'), proofCls: 'g-proof-poster', title: 'Make a new recovery key?', body: lead('Do this if someone saw the paper, or if you typed the key into a computer.') + p('The old key stays valid until you have typed the new one without a mistake. You need a printer, or a pen and five quiet minutes.'), dock: b('Not now', { href: '#p23' }) + b('Confirm with your key', { kind: 'primary', icon: 'passkey', dialog: 'fresh-check', arg: 'recovery-key' }) }));
    if (n === 2) return G.page(Object.assign(o, { proof: '<div class="gb-sheetw">' + Kit.recoverySheet({ number: 2 }).replace(D.recoveryKey.date, D.now.date) + '</div>', proofLabel: 'The new recovery key', title: 'Put this key on paper', body: lead('Print it, or write it down by hand. Do not take a photo of it.') + '<p class="gb-lost">' + esc(D.promises.lost) + '</p>' + p(b('Write it by hand', { kind: 'quiet', size: 's', toast: 'Write the eight groups and the check group.' }) + b('Print', { kind: 'quiet', size: 's', icon: 'print', act: 'print' }), 'g-quiet'), dock: b('Cancel', { href: '#p23', toast: 'The old recovery key stays valid.' }) + b('It is on paper', { kind: 'primary', href: '#p23-recovery/3' }) }));
    if (n === 3) return G.page(Object.assign(o, { cls: 'g-low', proof: G.poster('locked'), proofCls: 'g-proof-poster', title: 'Type it from the paper', body: '<form id="gb-rec" class="g-body" data-g-form="gb-rec">' + p('This proves that the paper is right. Read it from the paper, not from the screen.') + Kit.recoveryInput() + '<p data-er></p></form>', dock: b('Show it again', { href: '#p23-recovery/2' }) + b('Test the key', { kind: 'primary', submit: true, attrs: { form: 'gb-rec' } }) }));
    return G.page(Object.assign(o, { cls: 'g-low', proof: G.poster('open'), proofCls: 'g-proof-poster', title: 'The new paper works', titleCls: 'g-h-l', body: lead('The old paper no longer works. Destroy it.') + p('Keep the new one where you keep your passport.'), dock: b('Back to your keys', { kind: 'primary', href: '#p23' }) }));
  }
  Mock.page('p23', {
    states: states('p23', ['add', 'recovery', 'lost', 'removed', 'test-failed']),
    thread: function (ctx) { return ctx.state === 'add' ? flow('#p23-add', ADD, stepNo(ctx)) : ctx.state === 'recovery' ? flow('#p23-recovery', REC, stepNo(ctx)) : false; },
    render: function (ctx) {
      var s = ctx.state, n = stepNo(ctx); soft(ctx, s === 'locked-part');
      if (s === 'add') return addKey(n); if (s === 'recovery') return recKey(n);
      if (s === 'test-failed') return G.page({ ask: false, cls: 'g-low', proof: G.poster('locked'), proofCls: 'g-proof-poster', where: Kit.link('Keys', '#p23') + ', add a key', title: 'The new key did not pass the test', body: Kit.notice('danger', 'It is not used.', 'Your other keys work as before. Some devices can save a passkey, but cannot open a vault with it.'), dock: b('Back to your keys', { href: '#p23' }) + b('Test it again', { kind: 'primary', href: '#p23-add/3' }) });
      if (s === 'lost') return G.page({ ask: false, cls: 'g-low', proof: G.poster('locked'), proofCls: 'g-proof-poster', where: Kit.link('Keys', '#p23'), title: 'Is a key lost or stolen?', body: '<ol class="c-three">' + [['Remove the key', 'It opens nothing any more, and all other sessions end.', Kit.link('Choose the key', '#p23')], ['Lock everything again with new keys', 'Only this helps if someone could also have an old copy of our database. The app locks each paper again, one after the other. You can go on working.', '']].map(function (x, i) { return '<li><b>' + (i + 1) + '</b><div><b>' + x[0] + '</b><br><span class="k-sm">' + x[1] + '</span>' + (x[2] ? '<br>' + x[2] : '') + '</div></li>'; }).join('') + '</ol>' + p('What someone has already read cannot be taken back.', 'k-sm'), dock: b('Back to your keys', { href: '#p23' }) + b('Start the new encryption', { kind: 'primary', dialog: 'fresh-check', arg: 'new-keys' }) });
      if (s === 'removed') return G.page({ ask: false, cls: 'g-low', proof: G.poster('locked'), proofCls: 'g-proof-poster', where: Kit.link('Keys', '#p23'), title: '“' + (removing || { name: 'TEST phone' }).name + '” no longer opens your vault', titleCls: 'gb-long', body: lead('All other sessions are ended.') + p('The passkey still lies on the device. Delete it there too: open the settings of the device, then passwords and passkeys, then the entry for this app.'), dock: b('Back to your keys', { kind: 'primary', href: '#p23' }) });
      if (['ready', 'too-few', 'changing', 'locked-part', 'loading', 'error'].indexOf(s) < 0) return null;
      var few = s === 'too-few', chg = s === 'changing', lk = ctx.locked, l = few ? D.keys.filter(function (k) { return k.id === 'k1' || k.kind === 'recovery'; }) : D.keys, why = chg ? 'New keys are being set.' : '', docs = D.docs.length;
      return settings(ctx, 'p23', {
        title: 'Your keys', lead: esc(D.promises.lost), cls: 'gb-keys',
        body: (chg ? '<section class="gb-chg">' + Kit.progress('New keys', 12, docs, '12 of ' + docs + ' done') + p('You can go on working. It continues at the next unlock.') + '</section>' : '') + (lk ? Kit.notice('info', 'Unlock to see names and change keys.', '', { icon: 'lock', actions: unlockBtn('#p23', { size: 's' }) }) : few ? Kit.notice('info', 'One passkey and one recovery key must stay.', 'Add a new one first, then you can remove an old one.') : '') +
          '<ul class="gb-kl">' + l.map(function (k) { var un = k.state !== 'ACTIVE'; return '<li data-kind="' + k.kind + '"' + (un ? ' data-un' : '') + '>' + ic(KIND[k.kind][0], { size: 'l' }) + '<div><b>' + (lk ? KIND[k.kind][1] : esc(k.name)) + '</b><span>' + (lk || k.kind === 'recovery' ? '' : KIND[k.kind][1] + ', ') + esc(k.where) + '</span><small>Made on ' + k.made + (k.used ? ', last used ' + k.used : '') + '</small></div><p class="k-st">' + (un ? ic('unclear') + 'Not finished' : ic('tick') + 'Opens your vault') + '</p>' + (lk ? '' : '<div class="gb-ka">' + (un ? b('Test it now', { size: 's', act: 'gb-kfinish', arg: k.id }) : '') + (k.kind === 'recovery' ? b('New recovery key', { size: 's', href: '#p23-recovery', attrs: why ? { 'aria-disabled': 'true' } : {} }) : b('Remove', { size: 's', kind: 'quiet', dialog: 'remove-key', arg: k.id, attrs: { 'aria-label': 'Remove ' + k.name, 'aria-disabled': why || few ? 'true' : null } })) + '</div>') + '</li>'; }).join('') + '</ul>' +
          (lk ? '' : (why ? p('Changes to your keys are off, because new keys are being set. Try again in a few minutes.', 'k-sm') : '') + '<a class="gb-lostl" href="#p23-lost"><b>Lost or stolen?</b><span>What to do when a key is gone, or in wrong hands.</span></a>'),
        dock: lk ? onward(ctx) : b('Add a key', { kind: 'primary', icon: 'plus', href: '#p23-add', attrs: why ? { 'aria-disabled': 'true' } : {} }) + G.goOn()
      }, 'Your keys cannot be shown.');
    }
  });

  /* ================================================================ P24 Sessions */
  Mock.dialogDef('end-session', function (id) { var e = by(D.sessions, id) || D.sessions[1] || D.sessions[0]; return { title: 'Do you know this device?', body: p('<b>' + esc(e.device) + '</b><br>Open since ' + e.start + '.') + p('If you do not know it, end the session and remove the lost key after that.'), actions: b('End this session', { kind: 'primary', act: 'gb-end', arg: e.id }) + b('Leave it open', { act: 'close' }) }; });
  Mock.action('gb-end', function (e, id) { var x = by(D.sessions, id); Mock.closeDialog(); if (x.here) return Mock.lock(); D.sessions = D.sessions.filter(function (y) { return y !== x; }); Mock.refresh(); Mock.toast('The session is ended.'); });
  Mock.page('p24', {
    thread: none,
    render: function (ctx) {
      var s = ctx.state, l = D.sessions.filter(function (e) { return !(ctx.locked && e.here); }), n = l.length; if (['ready', 'empty', 'loading', 'error'].indexOf(s) < 0) return null; if (s === 'empty') soft(ctx, true); else soft(ctx, false);
      if (s === 'empty' || (s === 'ready' && !n)) return settings(ctx, 'p24', { title: 'No vault is open', body: Kit.emptyState('Nobody can read your papers now.', 'Your papers open again with one of your keys.') });
      return settings(ctx, 'p24', {
        title: n === 1 ? 'Your vault is open in one place' : 'Your vault is open in ' + n + ' places', titleCls: 'gb-long', lead: s === 'ready' ? (n === 1 ? 'Do you know this device?' : 'Do you know both devices?') : '',
        body: '<ul class="gb-ses">' + l.map(function (e) { return '<li' + (e.here ? ' data-here' : '') + '>' + ic('device', { size: 'l' }) + '<div><b>' + esc(e.device.split(', ')[0]) + '</b><span>' + esc(e.device.split(', ')[1]) + (e.here ? ', this browser' : '') + '</span></div><dl><div><dt>Open since</dt><dd>' + e.start + '</dd></div><div><dt>Ends at the latest</dt><dd>' + e.end + '</dd></div></dl>' + (e.here ? b('Lock this browser', { act: 'lock' }) : b('End this session', { dialog: 'end-session', arg: e.id })) + '</li>'; }).join('') + '</ul><p>End a session that you do not know, and then ' + Kit.link('remove the lost key', '#p23') + '.</p>',
        dock: onward(ctx) + b('Lock everywhere', { dialog: 'lock-everywhere', icon: 'lock' })
      }, 'The sessions cannot be shown.');
    }
  });

  /* ================================================================ P25 AI */
  var giving = 'READ_UPLOADS';
  Mock.action('gb-give', function (e, id) { giving = id; Mock.dialog(id === 'READ_UPLOADS' ? 'ai-consent-read' : 'ai-consent-analyst'); });
  Mock.action('gb-prov', function (e) { Mock.dialog('change-provider', e.value); });
  Mock.dialogDef('change-provider', function (id) { var x = by(D.providers, id) || D.providers[1]; return { title: 'Change to ' + x.name + '?', body: Kit.providerFacts(x.id) + p('Your consents for ' + esc(D.providers[0].name) + ' end. The app asks you again for each purpose before it sends anything.'), actions: b('Change provider', { kind: 'primary', act: 'gb-prov-yes', arg: x.id }) + b('Cancel', { act: 'gb-prov-no' }) }; });
  Mock.action('gb-prov-no', function () { Mock.closeDialog(); Mock.refresh(); });
  Mock.action('gb-prov-yes', function (e, id) { D.providers.sort(function (a) { return a.id === id ? -1 : 1; }); D.consents.forEach(function (c) { if (c.state === 'ACTIVE') Object.assign(c, { state: 'WITHDRAWN', back: D.now.date }); }); Mock.closeDialog(); Mock.go('#p25'); Mock.toast('The provider is changed. No consent is active.'); });
  Mock.dialogDef('withdraw-consent', function (id) { return { title: 'Take back your yes?', body: p('Work that waits is cancelled, work that runs is stopped. Text that was already sent cannot be called back.'), actions: b('Take back', { kind: 'primary', act: 'gb-back', arg: id || 'ANALYST' }) + b('Keep it', { act: 'close' }) }; });
  Mock.action('gb-back', function (e, id) { Object.assign(by(D.consents, id), { state: 'WITHDRAWN', back: D.now.date }); Mock.closeDialog(); if (Mock.ctx.id === 'p25') Mock.go('#p25'); Mock.toast('The consent is taken back.'); });
  G.form('gb-limit', function (f) { var x = Mock.parseMoney(f.elements.v.value); if (x === null) return say(f, 'Write the amount like CHF 0.05.'); if (x > D.budget.highest) return say(f, 'The highest limit here is CHF ' + D.fmt(D.budget.highest) + '. The operator sets it.'); D.budget.limit = Math.max(1, x); Mock.go('#p25'); Mock.toast('Saved'); });
  Mock.page('p25', {
    states: states('p25', ['no-consent']), thread: none,
    render: function (ctx) {
      var s = ctx.state, lk = ctx.locked; if (['ready', 'outdated', 'no-provider', 'limit80', 'cost-unknown', 'no-consent', 'loading', 'error'].indexOf(s) < 0) return null;
      if (s === 'no-provider') return settings(ctx, 'p25', { title: 'AI', body: Kit.emptyState('No AI provider is set up.', 'You type and check the values yourself. The operator can add a provider.') });
      var cur = D.providers[0], B = s === 'limit80' ? D.budget80 : D.budget;
      var ask = function (c) {
        var st = s === 'outdated' && c.id === 'ANALYST' ? 'OUTDATED' : s === 'no-consent' ? 'NONE' : c.state, read = c.id === 'READ_UPLOADS';
        var t = { ACTIVE: 'You said yes on ' + c.given, OUTDATED: 'The provider changed (country, storage time or text). Agree again to go on.', WITHDRAWN: 'You took it back on ' + c.back, NONE: 'You have not said yes' }[st];
        return '<li data-s="' + st + '"><div><b>' + (read ? 'Read my uploads' : 'Answer my questions') + '</b><p>' + (st === 'ACTIVE' ? ic('tick') : '') + t + '</p><small>' + c.purpose + ', text version ' + c.version + (st === 'ACTIVE' ? ', ' + esc(cur.name) : '') + '</small></div>' + (st === 'ACTIVE' ? b('Take back', { dialog: 'withdraw-consent', arg: c.id }) : b(st === 'OUTDATED' ? 'Read and agree again' : 'Give consent', { act: lk ? 'gb-unlock' : 'gb-give', arg: lk ? '#p25' : c.id })) + '</li>';
      };
      var old = D.consents.filter(function (c) { return c.id === 'ANALYST_OLD'; })[0];
      return settings(ctx, 'p25', {
        title: 'AI', lead: 'The app also works without AI. Here you decide what it may do.',
        body: (s === 'limit80' ? Kit.notice('warning', 'Most of the limit is used.', 'New questions can stop before ' + B.resets + '. You can change the limit below.') : s === 'cost-unknown' ? Kit.notice('danger', 'The cost cannot be read.', 'No AI call starts until then.') : '') + set('Your yes', 'One yes for each purpose. Take it back at any time, also when your vault is locked.', '<ul class="gb-cons">' + D.consents.filter(function (c) { return c.id !== 'ANALYST_OLD'; }).map(ask).join('') + '</ul>' + Kit.disclosure('Earlier consents', '<p>' + old.purpose + ', ' + esc(by(D.providers, old.provider).name) + ', text version ' + old.version + '. Given on ' + old.given + ', taken back on ' + old.back + '.</p>', { side: '1' })) +
          set('Provider', 'Only one is active. A new provider replaces the old one, and you agree again.', picks('prov', 'Provider', D.providers.slice().sort(function (a, c) { return a.id < c.id ? -1 : 1; }).map(function (x) { return { value: x.id, label: x.name, hint: x.model + '. Processed in ' + x.country + ', stored in ' + x.storage + '. Storage time: ' + x.retention + '.' }; }), cur.id, 'gb-prov') + p(Kit.externalLink('Terms of ' + cur.name, cur.terms, cur.name))) +
          set('Cost of ' + B.month.split(' ')[0], 'Calculated with our price list.', s === 'cost-unknown' ? '<p class="gb-cost">' + Kit.money(null) + '<span>not known at the moment</span></p>' : '<p class="gb-cost">' + Kit.money(B.used) + '<span>used of CHF ' + D.fmt(B.limit) + '</span></p>' + Kit.costMeter(B) + '<form class="gb-inl" data-g-form="gb-limit">' + Kit.moneyInput('Limit for one month', { name: 'v', id: 'gb-lim', value: B.limit, hint: 'The operator permits up to CHF ' + D.fmt(B.highest) + '. At the limit, no AI call starts.' }) + b('Save', { submit: true }) + '<p data-er></p></form>')
      }, 'The AI settings cannot be shown.');
    }
  });

  /* ================================================================ P26 Export */
  Mock.action('gb-part', function (e, n) { var x = D.export.parts[n - 1]; x.state = 'started'; Mock.refresh(); Mock.toast('Part ' + n + ' would be saved by your browser here.', { icon: 'download' }); });
  Mock.page('p26', {
    states: states('p26', ['part-locked', 'busy', 'expired', 'loading']), thread: none,
    render: function (ctx) {
      var s = ctx.state, X = D.export, back = b('Back to settings', { href: '#p22' }), w = Kit.link('Settings', '#p22') + ', export'; soft(ctx, s === 'part-locked');
      if (s === 'loading') return G.loading('Export', 'Loading'); if (s === 'error') return G.error('The export cannot be prepared');
      if (s === 'planning') return G.note('reading', 'Making the list of parts...', lead('The app counts the files and cuts them into parts that your browser can save.') + p(Kit.work() + 'You can leave this page.', 'k-st'), back, { where: w });
      if (s === 'empty') return G.note('empty', 'There is nothing to export.', lead('Your vault has no paper yet.'), back + b('Upload documents', { kind: 'primary', href: '#p05-upload', icon: 'add' }), { where: w });
      if (s === 'expired') return G.note('empty', 'Prepare the export again.', lead('The list of parts was valid until ' + X.validUntil + '. Files that you already saved stay as they are.'), back + b('Prepare the export', { kind: 'primary', dialog: 'fresh-check', arg: 'export' }), { where: w });
      if (['parts', 'part-locked', 'busy'].indexOf(s) >= 0) {
        var left = X.parts.filter(function (x) { return x.state !== 'started'; }), lk = s === 'part-locked', wait = s === 'busy';
        return G.page({
          cls: 'g-low', proof: '<div class="gb-parts"><ol>' + X.parts.map(function (x) { return '<li data-s="' + (x.state === 'started' ? 'on' : 'off') + '"><b>' + x.n + '</b><div><span>Part ' + x.n + ' of ' + X.parts.length + '</span><small>' + x.size + ', ' + (x.state === 'started' ? 'started' : 'not loaded') + '</small></div>' + (x.state === 'started' && !lk && !wait ? b('Again', { size: 's', act: 'gb-part', arg: x.n, attrs: { 'aria-label': 'Save part ' + x.n + ' again' } }) : '') + '</li>'; }).join('') + '</ol></div>', proofLabel: 'Parts of the export', where: w,
          title: left.length ? 'Save part ' + left[0].n + ' of ' + X.parts.length : 'Both parts are started', titleCls: 'g-h-l',
          body: (lk ? Kit.notice('info', 'Part 1 can finish.', 'Unlock again for the next part.', { icon: 'lock' }) : wait ? Kit.notice('info', 'Wait until the first part is ready.', 'One part is saved at a time.') : '') + lead(left.length ? left[0].size + '. Your browser asks where to put it.' : 'Look into your download folder and check that both files are there.') + p('The app cannot see if your browser saved the file. The list is valid until ' + X.validUntil + '.'),
          dock: lk ? unlockBtn('#p26-parts', { kind: 'primary' }) : back + (left.length ? b('Save part ' + left[0].n, { kind: 'primary', icon: 'download', act: 'gb-part', arg: left[0].n, attrs: wait ? { 'aria-disabled': 'true' } : {} }) : G.goOn('primary'))
        });
      }
      if (s !== 'ready') return null;
      return G.page({
        proof: '<div class="gb-in"><h2>What you get</h2><ul>' + X.contains.map(function (t) { return '<li>' + esc(t) + '</li>'; }).join('') + '</ul><p class="gb-size"><b>' + X.size + '</b> in ' + X.parts.length + ' parts</p></div>', proofLabel: 'What is inside', proofLast: true, where: w, title: 'Take a copy of everything?',
        body: lead('You get ordinary files that you can open without this app.') + Kit.notice('warning', 'The files are not encrypted.', 'Anyone who has them can read them. Keep them in a safe place.') + '<p class="g-only-narrow">Use a computer for a large export.</p>', dock: back + b('Prepare the export', { kind: 'primary', dialog: 'fresh-check', arg: 'export' })
      });
    }
  });

  /* ================================================================ P27 Account */
  var can = '';
  G.form('gb-can', function (f) { var x = f.querySelector('input:checked'); if (!x) return say(f, 'Choose one answer.'); can = x.value; Mock.go(can === 'yes' ? (Mock.vault.state === 'locked' && !Mock.vault.gb ? '#p03' : '#p27-confirm') : '#p27-no-key'); });
  G.form('gb-del', function (f) { if (f.elements.w.value.trim() !== 'DELETE') { say(f, 'Type the word DELETE in capital letters.'); f.elements.w.focus(); return; } Mock.dialog('fresh-check', 'delete-account'); });
  Mock.action('gb-login', function (e) { busy(e, 'Your login opens...', 1000, function () { Mock.go('#p27-closing'); }); });
  function goes() { return '<div class="gb-in gb-goes"><h2>Deleted</h2><ul>' + ['All documents, texts and values', 'All years and frozen returns', 'All questions and answers', 'Your keys and your vault'].map(function (t) { return '<li>' + ic('cross') + t + '</li>'; }).join('') + '</ul><h2>Stays for a time</h2><dl><dt>Backups</dt><dd>max 35 days, locked</dd><dt>Access log</dt><dd>12 months, without your name</dd><dt>Text at the AI provider</dt><dd>by the rules of the provider</dd></dl></div>'; }
  Mock.page('p27', {
    states: states('p27', ['no-key', 'loading']),
    thread: none,
    render: function (ctx) {
      var s = ctx.state, w = Kit.link('Settings', '#p22') + ', account', o = { where: w, proof: goes(), proofLabel: 'What is deleted, and what stays', proofLast: true, ask: false }; soft(ctx, ['no-key', 'closing', 'running'].indexOf(s) >= 0);
      if (s === 'loading') return G.loading('Account', 'Loading'); if (s === 'error') return G.error('Your account cannot be shown');
      if (s === 'ready') return G.page(Object.assign(o, { title: 'Delete your account?', body: lead('Everything in your vault is gone after that. We cannot bring it back.') + '<p>' + Kit.link('Export first', '#p26', {}) + ', if you want to keep a copy.</p><form id="gb-can" class="gb-form" data-g-form="gb-can"><h2 class="gb-h">Can you use a passkey or the recovery key?</h2>' + picks('can', 'Can you use a passkey or the recovery key?', [{ value: 'yes', label: 'Yes', hint: 'Then it is deleted at once.' }, { value: 'no', label: 'No, all keys are lost', hint: 'Then you log in again, and 7 days pass first.' }], can) + '<p data-er></p></form>', dock: b('Keep my account', { href: '#p22' }) + b('Go on', { kind: 'primary', submit: true, attrs: { form: 'gb-can' } }) }));
      if (s === 'confirm') return G.page(Object.assign(o, { title: 'Type DELETE', titleCls: 'g-h-l', body: lead('The next step asks for your key. After that, everything is deleted at once.') + '<form id="gb-del" data-g-form="gb-del"><div class="k-f"><label class="k-lb" for="gb-w">The word DELETE</label><input class="k-in gb-huge" id="gb-w" name="w" autocomplete="off" spellcheck="false" autocapitalize="characters"></div><p data-er></p></form>', dock: b('Cancel', { href: '#p27' }) + b('Delete everything', { kind: 'danger', submit: true, attrs: { form: 'gb-del' } }) }));
      if (s === 'no-key') return G.page(Object.assign(o, { title: 'Log in again to confirm that it is you', titleCls: 'gb-long', body: lead('Without a key, your papers stay closed for everyone, also for you. You can only delete them.') + '<ol class="c-three"><li><b>1</b><div><b>You log in again</b></div></li><li><b>2</b><div><b>7 days pass</b><br><span class="k-sm k-muted">You can cancel on each of these days.</span></div></li><li><b>3</b><div><b>The account is deleted</b></div></li></ol>', dock: b('Back', { href: '#p27' }) + b('Log in again', { kind: 'primary', act: 'gb-login' }) }));
      if (s === 'closing') return G.page(Object.assign(o, { cls: 'g-low', where: 'Account', title: 'Your account is deleted on ' + D.closing.date + '.', body: '<div class="gb-days" role="img" aria-label="Day 1 of 7">' + [1, 2, 3, 4, 5, 6, 7].map(function (n) { return '<i' + (n === 1 ? ' data-now' : '') + '>' + n + '</i>'; }).join('') + '</div>' + lead('Today is day 1 of 7. You asked for it on ' + D.closing.requested + '. Until then nothing is deleted, and you can change your mind.'), dock: b('Cancel the deletion', { kind: 'primary', href: '#p22', toast: 'The deletion is cancelled. Your account stays.' }) }));
      if (s === 'running') return G.page({ ask: false, cls: 'g-low', proof: G.poster('empty'), proofCls: 'g-proof-poster', where: 'Account', title: 'The deletion runs. It cannot be stopped.', body: p(Kit.work() + 'Files, texts and values are deleted now.', 'k-st'), dock: b('Log out', { act: 'logout' }) });
      return null;
    }
  });

  /* ================================================================ P28 Administration: sources */
  var srcForm = function () { return Kit.input('Publisher', { name: 'p', hint: 'The office that publishes the text.' }) + Kit.input('Title', { name: 't' }) + Kit.input('Address of the file', { name: 'u', hint: 'It starts with https://' }) + Kit.select('Federation or canton', ['Canton ZH', 'Federation'], { value: 'Canton ZH' }); };
  Mock.panelDef('gb-source', function () { return { title: 'Add a source', body: p('A source has no text yet. After this, you add its first version.') + srcForm(), foot: b('Add source', { kind: 'primary', act: 'close-panel', toast: 'The source is added. Now add its first version.' }) + b('Cancel', { act: 'close-panel' }) }; });
  Mock.page('p28', {
    thread: none,
    render: function (ctx) {
      var s = ctx.state, A = D.admin, dr = A.sources.filter(function (x) { return x.drafts; }); if (['ready', 'empty', 'loading', 'error'].indexOf(s) < 0) return null; var add = b('Add a source', { icon: 'plus', panel: 'gb-source', kind: s === 'empty' ? 'primary' : 'secondary' });
      if (s === 'empty') return G.note('empty', 'No source yet.', lead('Without a source, the analyst answers “I do not know”.'), add, { where: 'Administration', kind: 'wide', titleCls: 'g-h-l', ask: false });
      return room(ctx, {
        where: 'Administration', title: 'Sources', head: lead(plural(dr.length, 'draft') + ' waits for your decision.') + G.areaNav('admin', 'p28', 'Administration') + p('This area gives no access to a vault.', 'k-sm'),
        body: '<section><h2 class="gb-gh">Needed, but missing</h2><ul class="gb-need">' + A.missingNeeds.map(function (x) { return '<li>' + Kit.dot('unclear') + '<b>' + esc(x.need) + '</b>' + b('Add', { size: 's', panel: 'gb-source', attrs: { 'aria-label': 'Add a source for ' + x.need } }) + '</li>'; }).join('') + '</ul></section><section><h2 class="gb-gh">All sources</h2>' + Kit.table({ caption: 'Sources', cols: [{ label: 'Source' }, { label: 'For' }, { label: 'Tax year' }, { label: 'Approved' }, { label: 'Drafts' }], rows: A.sources.map(function (x) { return { cells: ['<a class="gb-t" href="#p29/' + x.id + '" lang="de">' + esc(x.title) + '</a><small class="gb-tp">' + esc(x.publisher) + '</small>', esc(x.level), x.year, x.state === 'WITHDRAWN' ? 'Withdrawn' : x.approved, x.drafts ? Kit.tag(plural(x.drafts, 'draft'), { tone: 'w' }) : '0'] }; }) }) + '</section>',
        dock: b('Look at the draft', { kind: 'primary', href: '#p29/s1' }) + add, ask: false
      }, 'The sources cannot be shown.');
    }
  });

  /* ================================================================ P29 One source: compare change by change, then approve */
  var AP = { set: {}, done: false }, COMPARE = ['One line changed', 'One line is new', 'These fields differ'];
  Mock.action('gb-point', function (e, i) { AP.set[i] = e.checked; var n = document.querySelectorAll('.gb-points input:checked').length, r = document.getElementById('gb-ap'), t = document.getElementById('gb-apw'); if (n === 4) r.removeAttribute('aria-disabled'); else r.setAttribute('aria-disabled', 'true'); t.textContent = n === 4 ? 'All 4 points are confirmed.' : n + ' of 4 points are confirmed. The button works when all are.'; });
  Mock.action('gb-approve', function () { var v = D.admin.versions; v[0].state = 'APPROVED'; v[0].by = 'TEST editor'; v[0].at = D.now.date; v[1].state = 'REPLACED'; AP.done = true; D.admin.sources[0].drafts = 0; D.admin.sources[0].approved = 'Version 3'; Mock.go('#p29-approved/s1'); });
  Mock.dialogDef('withdraw-source', function () { return { title: 'Withdraw version 2?', body: p('The analyst does not use it any more. Earlier answers that cite it show a warning.'), actions: b('Withdraw', { kind: 'danger', act: 'close', toast: 'The version is withdrawn.' }) + b('Cancel', { act: 'close' }) }; });
  function diffList(on) { return '<ul class="k-diff gb-diff" lang="de">' + D.admin.diff.map(function (r, i) { return '<li data-d="' + r.d + '"' + (on.indexOf(i) >= 0 ? ' data-on' : '') + '><b lang="en">' + { add: '+ Added', del: '− Removed', same: 'Same' }[r.d] + '</b><span>' + esc(r.a) + '</span></li>'; }).join('') + '</ul>'; }
  function signed(v, x) { return '<dl class="k-meta">' + [['Publisher', x.publisher], ['Title', x.title], ['Address', x.url], ['For', x.level], ['Tax year', v.year], ['Valid from', v.from], ['Valid to', v.to], ['Downloaded', '01.04.1970'], ['Need', 'TEST need: main guide'], ['File', '0.1 MB, ' + x.pages + ' pages']].map(function (r) { return '<dt>' + r[0] + '</dt><dd>' + esc(r[1]) + '</dd>'; }).join('') + '<dt>Hash of the file</dt><dd class="k-mono">' + v.hash + '</dd><dt>Hash of the text</dt><dd class="k-mono">TEST-0000-0000-0000-0010</dd></dl>'; }
  Mock.page('p29', {
    states: states('p29', ['compare', 'approve', 'approved', 'add', 'processing', 'conflict']),
    thread: function (ctx) { var c = ctx.state === 'compare', n = c ? Math.min(3, +((ctx.arg || '').split('.')[1]) || 1) : 4, l = COMPARE.concat(['Confirm and approve']); return c || ctx.state === 'approve' ? { label: c ? 'Change ' + n + ' of 3' : 'Last step: approve', items: l.map(function (t, i) { return { label: t, state: i + 1 < n ? 'done' : 'none', word: i + 1 < n ? 'Seen' : i + 1 === n ? 'Now' : 'Later', now: i + 1 === n, href: i < 3 ? '#p29-compare/s1.' + (i + 1) : '#p29-approve/s1' }; }) } : ctx.state === 'add' ? flow('#p29-add', ['The file', 'Year and validity'], Math.min(2, stepNo(ctx))) : false; },
    render: function (ctx) {
      var s = ctx.state, a = (ctx.arg || 's1').split('.'), x = D.source[a[0]] || D.source.s1, V = D.admin.versions, w = 'Administration, ' + Kit.link('sources', '#p28'), o = { where: w, ask: false };
      if (s === 'compare') {
        var n = Math.min(3, +a[1] || 1), pair = [{ on: [1, 2], old: D.admin.diff[1].a, now: D.admin.diff[2].a }, { on: [4], old: null, now: D.admin.diff[4].a }, null][n - 1], url = '#p29-compare/s1.';
        return G.page(Object.assign(o, {
          proof: '<div class="gb-dw"><p class="k-sm"><b>Page 3</b>, version 2 and version 3</p>' + diffList(pair ? pair.on : []) + '</div>', proofLabel: 'Text of the page with all changes', where: w + ', version 3', step: 'Change ' + n + ' of 3', title: COMPARE[n - 1],
          body: pair ? '<div class="gb-on"><section data-d="del"><h2>− Version 2, approved</h2><p lang="de">' + (pair.old ? esc(pair.old) : '<span lang="en">This line was not there.</span>') + '</p></section><section data-d="add"><h2>+ Version 3, draft</h2><p lang="de">' + esc(pair.now) + '</p></section></div>' + p('Open the PDF beside this window and compare the line.', 'k-sm') + p(b('Download the file', { kind: 'quiet', size: 's', icon: 'download', act: 'download', arg: 'TEST-Wegleitung-v3.pdf' }), 'g-quiet') : '<table class="c-cmp gb-cmp"><thead><tr><th>Field</th><th>Version 2</th><th>Version 3</th></tr></thead><tbody><tr><th>Downloaded</th><td>02.02.1970</td><td>01.04.1970</td></tr><tr><th>Hash of the file</th><td class="k-mono">...0001</td><td class="k-mono">...0009</td></tr></tbody></table>' + p('Publisher, title, address, tax year and validity are the same.'),
          dock: (n > 1 ? b('Change before', { href: url + (n - 1) }) : b('Back', { href: '#p29/s1' })) + (n < 3 ? b('Next change', { kind: 'primary', href: url + (n + 1) }) : b('Go to the approval', { kind: 'primary', href: '#p29-approve/s1' }))
        }));
      }
      if (s === 'approve') { var c = D.admin.approvePoints.filter(function (t, i) { return AP.set[i]; }).length; return G.page(Object.assign(o, { proof: '<div class="gb-dw"><h2>What you sign</h2>' + signed(V[0], x) + '</div>', proofCls: 'gb-sign', proofLabel: 'All signed fields', step: 'Last step', title: 'Are these four points true?', body: lead('Version 3 then replaces version 2. The analyst uses it from the next question on.') + '<div class="c-pick gb-points">' + D.admin.approvePoints.map(function (t, i) { return Kit.checkbox(t, { act: 'gb-point', arg: i, checked: AP.set[i] }); }).join('') + '</div><p class="k-sm" id="gb-apw" role="status">' + (c === 4 ? 'All 4 points are confirmed.' : c + ' of 4 points are confirmed. The button works when all are.') + '</p>', dock: b('Back', { href: '#p29-compare/s1.3' }) + b('Approve version 3', { kind: 'primary', act: 'gb-approve', id: 'gb-ap', attrs: c === 4 ? {} : { 'aria-disabled': 'true', 'aria-describedby': 'gb-apw' } }) })); }
      if (s === 'approved') return G.note('proven', 'Version 3 is approved', lead('The analyst uses it from the next question on. Version 2 stays for old answers.'), b('Back to all sources', { kind: 'primary', href: '#p28' }), Object.assign(o, { titleCls: 'g-h-l' }));
      if (s === 'add') {
        var k = Math.min(2, stepNo(ctx));
        return G.page(Object.assign(o, { where: w + ', new version', step: 'Step ' + k + ' of 2', proofCls: 'g-proof-poster', proof: G.poster('empty'), title: k === 1 ? 'Which file is it?' : 'For when is it valid?', body: k === 1 ? '<div class="gb-file"><b>PDF from the official address</b><p class="k-sm">' + esc(x.url) + '</p>' + b('Choose a file', { icon: 'add', toast: 'TEST-Wegleitung-v4.pdf is chosen.' }) + '</div>' + Kit.dateInput('Downloaded on', { value: '01.04.1970' }) + p('The server calculates the hash and shows it before you approve.', 'k-sm') : '<div class="gb-2">' + Kit.yearInput('First tax year', { value: 1970 }) + Kit.yearInput('Last tax year', { value: 1970, hint: 'Empty means no end.' }) + Kit.dateInput('Legal date from', { hint: 'Only if the source names it.' }) + Kit.dateInput('Legal date to', { hint: 'Only if the source names it.' }) + '</div>' + Kit.select('Which need does it cover?', ['TEST need: main guide', 'TEST need: childcare', 'TEST need: way to work', 'None'], {}), dock: b(k === 1 ? 'Cancel' : 'Back', { href: k === 1 ? '#p29/' + x.id : '#p29-add' }) + b(k === 1 ? 'Go on' : 'Save as draft', { kind: 'primary', href: k === 1 ? '#p29-add/2' : '#p29-processing' }) }));
      }
      if (['ready', 'first-version', 'file-missing', 'processing', 'conflict', 'loading', 'error'].indexOf(s) < 0) return null;
      var first = s === 'first-version', miss = s === 'file-missing', proc = s === 'processing', main = x.id === 's1', l = first || miss ? [Object.assign({}, V[0], { v: 1, hash: miss ? null : V[0].hash })] : proc ? [Object.assign({}, V[0], { v: 4 })].concat(V) : main ? V : [{ v: x.version, state: x.state, year: x.year, from: x.from, to: x.to || 'no end', hash: x.hash, by: 'TEST editor', at: x.downloaded }], draft = (main || first || miss) && l[0].state === 'DRAFT' && !proc;
      var W = { DRAFT: 'Draft', APPROVED: 'Approved', REPLACED: 'Replaced', WITHDRAWN: 'Withdrawn' };
      return room(ctx, Object.assign(o, {
        titleHtml: '<span lang="de">' + esc(x.title) + '</span>', titleCls: 'gb-long', head: lead(esc(x.publisher) + ', ' + esc(x.level)) + p(Kit.externalLink('Official address', x.url, x.publisher)) + p(b('Add a version', { icon: 'plus', href: '#p29-add' })),
        body: (s === 'conflict' ? Kit.notice('warning', 'Another editor changed this version.', 'The page was loaded again. Look at the draft once more.') : first ? Kit.notice('info', 'First version, nothing to compare.', 'Compare it with the PDF, then approve it.') : miss ? Kit.notice('danger', 'File is missing.', 'Add the PDF, then the app can read its text.', { actions: b('Choose a file', { size: 's', href: '#p29-add' }) }) : proc ? Kit.notice('info', 'The file is processed.', 'The app reads the text and calculates the hash. It takes about one minute.', { icon: 'machine' }) : '') +
          '<section><h2 class="gb-gh">Versions</h2><ol class="gb-vers">' + l.map(function (v, i) { var pr = proc && !i; return '<li data-s="' + v.state + '"><b>' + v.v + '</b><div><h3>' + (pr ? 'Is read now' : W[v.state]) + '</h3><p>Tax year ' + v.year + ', valid ' + v.from + (v.to === 'no end' ? ', no end' : ' to ' + v.to) + '</p><p class="k-sm k-muted">' + (v.by ? 'Approved by ' + esc(v.by) + ' on ' + v.at : 'Not approved yet') + '</p><p class="k-mono">' + (pr ? '' : v.hash || 'No hash without a file') + '</p></div>' + (v.state === 'APPROVED' ? b('Withdraw', { size: 's', dialog: 'withdraw-source' }) : '') + '</li>'; }).join('') + '</ol></section><section><h2 class="gb-gh">What the pack needs</h2>' + Kit.table({ caption: 'Needs of the pack and their sources', cols: [{ label: 'Need' }, { label: '1970' }, { label: '1969' }], rows: D.admin.needs.map(function (q) { var y = function (k) { return q.years[k] ? '<span class="k-st">' + ic('tick', { size: 's' }) + 'Covered</span>' : '<span class="k-st">' + Kit.dot('unclear') + 'Missing</span>'; }; return { cells: [esc(q.need), y(1970), y(1969)] }; }) }) + '</section>',
        dock: draft && !miss ? b(first ? 'Go to the approval' : 'Compare the draft', { kind: 'primary', href: first ? '#p29-approve/s1' : '#p29-compare/s1' }) + b('All sources', { href: '#p28' }) : b('Back to all sources', { kind: 'primary', href: '#p28' })
      }), 'This source cannot be shown.');
    }
  });

  /* ================================================================ P30 Operator */
  Mock.page('p30', {
    states: states('p30', ['all-good']), thread: none,
    render: function (ctx) {
      var s = ctx.state, A = D.admin, good = s === 'all-good', rs = good ? A.runners.slice(0, 1) : A.runners, old = rs.filter(function (r) { return r.old; }); if (['ready', 'loading', 'error', 'all-good'].indexOf(s) < 0) return null;
      var tag = function (on) { return on ? ' ' + Kit.tag('old', { tone: 'd' }) : ''; }, W = { QUEUED: 'In the queue', RUNNING: 'Runs', FAILED: 'Failed', DONE: 'Done' };
      return room(ctx, {
        where: 'Administration', title: 'Operations', cls: 'gb-ops', head: lead('This page shows technical data only.') + G.areaNav('admin', 'p30', 'Administration') + p('Read at ' + D.now.date + ', ' + D.now.time + '. Again every 30 seconds.', 'k-sm'),
        body: (old.length ? Kit.notice('danger', '1 runner needs you.', old[0].id + ' gave no sign since ' + old[0].last + ', and its virus signatures are ' + old[0].signatures + ' old.', { icon: 'alert' }) : Kit.notice('info', 'Everything works.', 'All runners gave a sign in the last minute.', { icon: 'tick' })) +
          '<section><h2 class="gb-gh">Runners</h2><ul class="gb-run">' + rs.map(function (r) { return '<li' + (r.old ? ' data-old' : '') + '><h3>' + r.id + '</h3><dl><div><dt>Last sign</dt><dd>' + r.last + tag(r.old) + '</dd></div><div><dt>Virus signatures</dt><dd>' + r.signatures + tag(r.old) + '</dd></div><div><dt>Units in use</dt><dd>' + r.units + '</dd></div><div><dt>Version</dt><dd>' + r.version + '</dd></div></dl></li>'; }).join('') + '</ul></section>' +
          '<section class="gb-two"><div><h2>Last backup</h2><p class="gb-num">' + A.backup.age + '</p><p class="k-sm k-muted">old after 24 hours</p></div><div><h2>Open vaults</h2><p class="gb-num">' + A.openVaults + '</p><p class="k-sm k-muted">now, a number without names</p></div></section>' +
          '<section><h2 class="gb-gh">Jobs by type</h2>' + Kit.table({ phone: 'scroll', caption: 'Jobs by type and state', cols: [{ label: 'Type' }, { label: 'In the queue', r: true }, { label: 'Runs', r: true }, { label: 'Done', r: true }, { label: 'Failed', r: true }], rows: A.jobTypes.map(function (j) { return { cells: ['<b>' + j.type + '</b>', j.queued, j.running, j.done, j.failed] }; }) }) + '<p class="k-sm gb-fc">Failure codes of the last 7 days: ' + A.failures.map(function (f) { return '<b>' + f.code + '</b> ' + f.count; }).join(', ') + '</p></section>' +
          '<section><h2 class="gb-gh">Last jobs</h2>' + Kit.table({ phone: 'scroll', caption: 'List of jobs', cols: [{ label: 'ID' }, { label: 'Type' }, { label: 'State' }, { label: 'Code' }, { label: 'Time' }, { label: 'Tries', r: true }], rows: A.jobs.map(function (j) { return { cells: [j.id, j.type, W[j.state], j.code || '—', j.at, j.tries] }; }) }) + '</section>' +
          '<section><h2 class="gb-gh">Users, this month</h2>' + Kit.table({ phone: 'scroll', caption: 'Storage and cost for each user ID', cols: [{ label: 'User ID' }, { label: 'Storage', r: true }, { label: 'AI cost', r: true }], rows: A.users.map(function (u) { return { cells: [u.id, u.storage, Kit.money(u.cost)] }; }) }) + p('No name, no email, no document.', 'k-sm k-muted') + '</section>',
        dock: b('Read again', { kind: 'primary', icon: 'reload', toast: 'The numbers are read again.' }), ask: false
      }, 'The numbers cannot be read.');
    }
  });

  /* ================================================================ P31 Privacy. English and German */
  var pl = 'en', PR = {
    en: { h: 'What we store, and who can read it', by: 'Text version TEST-1 of 01.01.1970', nav: ['Who can read your papers', 'What we store, and where', 'How long we keep it', 'What the log holds', 'Your rights'], who: ['Who', 'Can read your papers?'],
      rows: [['You, with one of your keys', 'yes', 'Yes', D.promises.session], ['Someone who copies our storage', 'no', 'No', D.promises.copy], ['The running server', 'part', 'While your vault is open', 'The server reads your papers while it works for you. A person who controls the running server or changes our web app can read each vault that is opened during that time.'], ['The AI provider', 'part', 'Only what you approve', D.promises.ai + ' The provider can read this text while it works.'], ['We, if you lose your keys', 'no', 'No', D.promises.no_key]],
      store: [['Files, texts, values and answers', 'Locked with your key. In TEST Country.'], ['Name and email of your login', 'In the login account. In TEST Country.'], ['Number, size and time of files', 'Not locked. We need it to run the app.'], ['Official sources', 'Public texts. They say nothing about you.']],
      keep: [['Your papers', 'Until you delete them'], ['Backups', 'Max 35 days after a deletion, locked'], ['Access log', '12 months'], ['Text at the AI provider', 'By the rules of the provider. Now: not stored']],
      log: 'Time, action, device and the kind of record. It says “a document”, never its name. You can read your log under Activity.', rights: 'You can see, correct, export and delete your data in the app yourself. For all other questions write to the operator: test-operator@example.invalid.', back: 'Back' },
    de: { h: 'Was wir speichern, und wer es lesen kann', by: 'Textversion TEST-1 vom 01.01.1970', nav: ['Wer Ihre Belege lesen kann', 'Was wir speichern, und wo', 'Wie lange wir es behalten', 'Was im Protokoll steht', 'Ihre Rechte'], who: ['Wer', 'Kann Ihre Belege lesen?'],
      rows: [['Sie, mit einem Ihrer Schlüssel', 'yes', 'Ja', 'Ihr Tresor ist nur während Ihrer Sitzung offen und für einen Auftrag, den Sie gestartet haben.'], ['Jemand, der unseren Speicher kopiert', 'no', 'Nein', 'Wenn jemand unsere Datenbank, unseren Dateispeicher oder unsere Backups kopiert, kann er Ihre Dokumente nicht öffnen, auch nicht mit unseren Server-Passwörtern. Er sieht technische Daten, zum Beispiel wie viele Dateien Sie haben, wie gross sie ungefähr sind und wann Sie die App benutzt haben.'], ['Der laufende Server', 'part', 'Solange Ihr Tresor offen ist', 'Der Server liest Ihre Belege, während er für Sie arbeitet. Wer den laufenden Server kontrolliert oder unsere Web-App verändert, kann jeden Tresor lesen, der in dieser Zeit geöffnet wird.'], ['Der KI-Anbieter', 'part', 'Nur was Sie freigeben', 'Für Text, der an einen KI-Anbieter geht, gelten die Speicherregeln dieses Anbieters. Wir zeigen sie, bevor Sie zustimmen. Der Anbieter kann diesen Text während der Verarbeitung lesen.'], ['Wir, wenn Sie Ihre Schlüssel verlieren', 'no', 'Nein', 'Wir speichern keinen Schlüssel, der Ihren Tresor öffnet. Wenn Sie alle Schlüssel verlieren, können wir nicht helfen.']],
      store: [['Dateien, Texte, Werte und Antworten', 'Mit Ihrem Schlüssel gesperrt. In TEST-Land.'], ['Name und E-Mail Ihres Logins', 'Im Login-Konto. In TEST-Land.'], ['Anzahl, Grösse und Zeit der Dateien', 'Nicht gesperrt. Wir brauchen sie für den Betrieb.'], ['Amtliche Quellen', 'Öffentliche Texte. Sie sagen nichts über Sie.']],
      keep: [['Ihre Belege', 'Bis Sie sie löschen'], ['Backups', 'Höchstens 35 Tage nach dem Löschen, gesperrt'], ['Zugriffsprotokoll', '12 Monate'], ['Text beim KI-Anbieter', 'Nach den Regeln des Anbieters. Zurzeit: nicht gespeichert']],
      log: 'Zeit, Aktion, Gerät und Art des Eintrags. Es steht dort «ein Dokument», nie sein Name. Sie finden Ihr Protokoll unter Aktivität.', rights: 'Sie können Ihre Daten in der App selbst ansehen, berichtigen, exportieren und löschen. Für alle anderen Fragen schreiben Sie dem Betreiber: test-operator@example.invalid.', back: 'Zurück' }
  };
  Mock.action('gb-pl', function (e, a) { pl = a; Mock.refresh(); });
  Mock.page('p31', {
    layout: 'public',
    render: function () {
      var t = PR[pl], dl = function (l) { return '<dl class="gb-pd">' + l.map(function (r) { return '<div><dt>' + esc(r[0]) + '</dt><dd>' + esc(r[1]) + '</dd></div>'; }).join('') + '</dl>'; }, sec = function (i, h) { return '<section class="gb-ps" id="gb-p' + i + '"><h2>' + esc(t.nav[i]) + '</h2>' + h + '</section>'; };
      return G.page({
        kind: 'room', title: t.h, titleCls: 'gb-long', ask: false, head: Kit.segmented('Language', [{ value: 'en', label: 'English' }, { value: 'de', label: 'Deutsch' }], { value: pl, act: 'gb-pl' }) + '<nav class="g-sub" aria-label="' + (pl === 'en' ? 'On this page' : 'Auf dieser Seite') + '"><ul>' + t.nav.map(function (n, i) { return '<li><a href="#gb-p' + i + '">' + esc(n) + '</a></li>'; }).join('') + '</ul></nav>' + p(t.by, 'k-sm'),
        body: sec(0, '<ul class="gb-who">' + t.rows.map(function (r) { return '<li data-a="' + r[1] + '"><h3>' + esc(r[0]) + '</h3><p class="gb-a">' + ic({ yes: 'open', no: 'lock', part: 'clock' }[r[1]]) + esc(r[2]) + '</p><p>' + esc(r[3]) + '</p></li>'; }).join('') + '</ul>') + sec(1, dl(t.store)) + sec(2, dl(t.keep)) + sec(3, p(t.log, 'g-lead')) + sec(4, p(t.rights, 'g-lead')),
        dock: b(t.back, { kind: 'primary', act: 'gb-prev' })
      });
    },
    mount: function (el) { el.querySelector('.g-page').lang = pl; return null; }
  });
  var seen = []; window.addEventListener('hashchange', function () { if (!/^#(p31|x)/.test(location.hash)) seen = [location.hash]; });
  Mock.action('gb-prev', function () { Mock.go(seen[0] || (Mock.vault.state === 'open' ? '#p04' : '#p01')); });

  /* ================================================================ P32 Not found */
  Mock.page('p32', { thread: none, render: function (ctx) { return G.note('empty', 'This page does not exist.', lead('The link can be old, or a letter is missing. Your papers are not affected.'), b('Documents', { href: '#p05' }) + b('Home', { kind: 'primary', href: '#p04' }), { kind: 'wide', titleCls: 'g-h-l', ask: ctx.locked ? false : undefined }); } });

  /* ================================================================ X1 to X6: they replace the page and show no content */
  var again = function (t) { return b(t, { kind: 'primary', act: 'gb-try' }); };
  Mock.action('gb-try', function (e) { busy(e, 'Trying...', 900, function () { Mock.go(seen[0] || '#p04'); }); });
  var X = {
    x1: ['X1 No connection', 'empty', 'The app cannot reach the server.', lead('Check your connection.') + p('<span role="status">The app tries again by itself in <b data-sec="10">10</b> seconds, then more slowly.</span>'), again('Try again')],
    x2: ['X2 Service not ready', 'empty', 'The service is not ready.', lead('Your data is not lost.') + p('The app tries again in <b data-sec="30">30</b> seconds.'), again('Try again')],
    x3: ['X3 Login service', 'locked', 'The login service does not answer.', lead('Your documents are not affected. You cannot log in at the moment.'), again('Try again')],
    x4: ['X4 Error in the program', 'empty', 'Something went wrong in this page.', lead('Your documents are not affected. Load the page again.') + '<div class="c-more">' + Kit.disclosure('Details for the operator', '<dl class="k-meta"><dt>Page</dt><dd>P06</dd><dt>Request</dt><dd class="k-mono">TEST-0000-0000</dd><dt>Version</dt><dd>' + D.version + '</dd></dl>') + '</div>', b('Lock now', { act: 'gb-xlock', icon: 'lock' }) + again('Load again')],
    x5: ['X5 New version', 'reading', 'A new version is available.', lead('Load the page again. Input that you did not save on this page is lost.'), again('Load again')],
    x6: ['X6 Old browser', 'locked', 'This browser cannot open your vault.', lead('The app needs three functions that this browser does not have.') + '<ul class="gb-miss">' + [['Passkeys', 'to use your key'], ['Encryption in the browser', 'to protect your key on its way'], ['Messages between tabs', 'to lock all tabs at the same time']].map(function (r) { return '<li>' + ic('cross') + '<b>' + r[0] + '</b><span>' + r[1] + '</span></li>'; }).join('') + '</ul>' + p('Use a newer version of your browser, or another device.'), b('Read about privacy', { kind: 'primary', href: '#p31' })]
  };
  Mock.action('gb-xlock', function () { Mock.vault.state = 'locked'; Mock.vault.soft = false; G.lockWhy = 'You locked it.'; Mock.go('#p03'); });
  Object.keys(X).forEach(function (id) {
    var x = X[id]; Mock.page(id, {
      title: x[0], layout: 'public', states: ['ready'], render: function () { return G.note(x[1], x[2], x[3], x[4], { kind: 'wide', ask: false }); },
      mount: function (el) { var c = el.querySelector('[data-sec]'); if (!c) return null; var n = +c.getAttribute('data-sec'), start = n, t = setInterval(function () { n--; if (n < 0) { start = Math.min(120, start * 2); n = start; } c.textContent = n; }, 1000); return function () { clearInterval(t); }; }
    });
  });

  /* ================================================================ Dialogs of section 14 that the kit does not have */
  var base = function (n) { return Mock.dialogs[n]; };
  // 14.2: the ways in which a fresh check can fail
  [['fresh-refused', 'This key does not open your vault.', 'Try your other passkey, or use the recovery key.'], ['fresh-expired', 'The confirmation is too old.', 'It was valid for 2 minutes. Confirm again with your key.'], ['fresh-too-many', 'Too many tries.', 'Wait 4 minutes. Nothing was changed.']].forEach(function (x) {
    Mock.dialogDef(x[0], function (a) { a = a || 'export'; return { title: 'Confirm with your key', body: p(esc((Mock.fresh[a] || Mock.fresh.other).t)) + '<div style="margin-top:var(--space-4)">' + Kit.notice(x[0] === 'fresh-expired' ? 'warning' : 'danger', x[1], x[2]) + '</div>', actions: x[0] === 'fresh-too-many' ? b('Close', { act: 'close' }) : b('Confirm with passkey', { kind: 'primary', icon: 'passkey', act: 'fresh-ok', arg: a }) + b('Use the recovery key', { dialog: 'recovery-check', arg: a }) + b('Cancel', { kind: 'quiet', act: 'close' }) }; });
  });
  // 14.4: states of the approval. The year analysis starts a run of its own
  var yr = base('run-approval-year');
  Mock.dialogDef('run-approval-year', function (a) { var o = yr(a); o.title = 'Send the year 1970 to ' + D.providers[0].name + ' in ' + D.providers[0].country + '?'; o.actions = b('Send and start', { kind: 'primary', act: 'gb-year-run' }) + b('Cancel', { act: 'close', toast: 'Nothing was sent.' }); return o; });
  Mock.action('gb-year-run', function () {
    D.run.r9 = { id: 'r9', kind: 'year', q: 'Year analysis 1970', year: 1970, at: D.now.date + ', ' + D.now.time, state: 'RUNNING', cost: null, docs: D.run.r2 ? D.run.r2.docs : ['d01'], minutes: 0, fresh: true, then: 'ANSWERED' }; D.answers.r9 = D.answers.r2;
    D.runs = [D.run.r9].concat(D.runs.filter(function (r) { return r.id !== 'r9'; })); Mock.closeDialog(); Mock.go('#p17/r9');
  });
  Mock.dialogDef('run-approval-empty', function () { return { size: 'l', title: 'No document fits your question', body: '<div class="k-stack">' + p('Add documents by hand, or ask in other words.') + Kit.searchInput('Add documents', { placeholder: 'Name, issuer or year' }) + p('A question about a rule needs no document. The analyst then uses only official sources.') + '</div>', actions: b('Send only the question', { kind: 'primary', href: '#p17/r6' }) + b('Cancel', { act: 'close', toast: 'Nothing was sent.' }) }; });
  function approvalWith(note, actions) { return function () { var o = base('run-approval')(); o.body = note + o.body; o.actions = actions + b('Cancel', { act: 'close', toast: 'Nothing was sent.' }); return o; }; }
  Mock.dialogDef('run-approval-too-many', function () { var o = approvalWith(Kit.notice('danger', 'Remove 2 documents.', 'You chose 52. The analyst can read max 50 at once.'), b('Send and start', { kind: 'primary', attrs: { 'aria-disabled': 'true' } }))(); o.body = o.body.replace(/<span data-pick-count>\d+/, '<span>52'); return o; });
  Mock.dialogDef('run-approval-limit', approvalWith(Kit.notice('danger', 'The monthly AI limit is reached.', 'No AI call starts before ' + D.budget.resets + '.', { actions: b('Open AI settings', { size: 's', href: '#p25' }) }), b('Send and start', { kind: 'primary', attrs: { 'aria-disabled': 'true' } })));
  Mock.dialogDef('run-approval-consent', approvalWith(Kit.notice('info', 'One more step.', 'The analyst needs your consent first. You give it once.'), b('Go on to consent', { kind: 'primary', dialog: 'ai-consent-analyst' })));
  Mock.dialogDef('run-approval-no-source', approvalWith(Kit.notice('warning', 'There is no approved official source for this year yet.', 'The app can find amounts, but it cannot answer questions about rules.'), b('Send and start', { kind: 'primary', href: '#p17/r6' })));
  // 14.5: no comparison is possible
  Mock.dialogDef('conflict-text', function () { return { title: 'This was changed in another window or on another device.', body: p('The two versions cannot be compared here. Your text is below. Mark and copy it if you need it.') + '<div style="margin-top:var(--space-4)">' + Kit.textarea('Your text', { value: 'TEST note that is not saved yet.', attrs: { readonly: '' } }) + '</div>', actions: b('Load again', { kind: 'primary', act: 'reload' }) + b('Close', { act: 'close' }) }; });
  // 14.6: an answer is really gone after the click; a paper of a frozen return asks a second time
  Mock.dialogDef('delete-run', function (id) { var r = D.run[id] || D.run.r1; return { title: 'Delete this answer?', body: '<p class="c-quote">' + esc(r.q) + '</p>' + p('The question, the answer and its proposals are deleted. Open questions that you saved from it stay.'), actions: b('Delete answer', { kind: 'danger', act: 'gb-run-del', arg: r.id }) + b('Cancel', { act: 'close' }) }; });
  var del = base('delete-document');
  Mock.dialogDef('delete-document', function (id) { var o = del(id); if (D.doc[id] && D.frozen.fields.some(function (x) { return x.doc === id; })) o.actions = b('Delete document', { kind: 'danger', dialog: 'delete-frozen-used', arg: id }) + b('Cancel', { act: 'close' }); return o; });
  Mock.dialogDef('stop-all', function () { return { title: 'Stop all work?', body: p('Work that runs is stopped, and work that waits is cancelled. Your documents stay.'), actions: b('Stop all work', { kind: 'primary', act: 'gb-stop-all' }) + b('Cancel', { act: 'close' }) }; });

  /* on a phone the area row scrolls: the place where you are must be in view */
  var areaSeen = new WeakSet();
  function showArea() { document.querySelectorAll('.g-sub [aria-current]').forEach(function (a) { if (areaSeen.has(a)) return; areaSeen.add(a); [a.closest('ul'), a.closest('.g-sub')].forEach(function (r) { if (r.scrollWidth > r.clientWidth) r.scrollLeft += a.getBoundingClientRect().left - r.getBoundingClientRect().left - 48; }); }); }
  new MutationObserver(showArea).observe(document.documentElement, { childList: true, subtree: true });
})();
