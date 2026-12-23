/* Version 2, "The Form". The tax year is the app: one map of all fields.
   This file has the form map (Form.map, Form.cell, Form.mini), the field sheet, the top bar and the way back.
   Mock only. Load order: kit.js, data.js, shell.js, pages-*.js. */
window.Form = (function () {
  'use strict';
  var Form = {}, esc = Kit.esc, ic = Kit.icon;

  /* ================= the map: 12 columns, 12 rows. [column, width, row, height] ================= */
  Form.groups = [
    { id: 'income', de: 'Einkünfte', en: 'Income', sec: 'income', sum: 'i_total', at: [1, 7, 1], cells: { net1: [1, 4, 1, 2], net2: [5, 3, 1, 2], sec: [1, 4, 3, 1], alv: [5, 3, 3, 1], i_total: [1, 7, 4, 1] } },
    { id: 'securities', de: 'Wertschriften und Guthaben', en: 'Securities and accounts', sec: 'securities', sum: 'acc_total', at: [8, 5, 1], cells: { 'import': [8, 3, 1, 2], acc: [11, 2, 1, 2], claim: [8, 5, 3, 1], acc_total: [8, 5, 4, 1] } },
    { id: 'deductions', de: 'Abzüge', en: 'Deductions', sec: 'deductions', sum: 'd_total', at: [1, 12, 5], cells: { care: [1, 3, 5, 2], job1: [4, 3, 5, 1], job2: [4, 3, 6, 1], prem_paid: [7, 3, 5, 1], prem: [7, 3, 6, 1], h_own: [10, 3, 5, 1], h_ded: [10, 3, 6, 1], a_3a: [1, 3, 7, 1], edu: [4, 3, 7, 1], alimony: [7, 3, 7, 1], debt_int: [10, 3, 7, 1], d_total: [1, 12, 8, 1] } },
    { id: 'assets', de: 'Vermögen und Schulden', en: 'Assets and debts', sec: 'assets', sum: 'w_net', at: [1, 4, 9], cells: { w_car: [1, 2, 9, 1], debt: [3, 2, 9, 1], w_total: [1, 4, 10, 1], w_net: [1, 4, 11, 2] } },
    { id: 'result', de: 'Einkommensberechnung', en: 'Income calculation', sec: 'result', sum: 'taxable', at: [5, 8, 9], cells: { net: [5, 4, 9, 1], gift: [9, 2, 9, 1], child: [11, 2, 9, 1], taxable: [5, 8, 10, 3] } }
  ];
  Form.at = {}; Form.groups.forEach(function (g) { Object.keys(g.cells).forEach(function (k) { Form.at[k] = g.cells[k]; }); });
  Form.ids = Object.keys(Form.at);
  // papers of the checklist that are missing, and open questions, by the field that they belong to
  Form.papersOf = { prem_paid: ['c06'], edu: ['c12'] };
  Form.questionsOf = { care: ['o1'], prem_paid: ['o2', 'o3'] };
  Form.own = {}; D.guide.forEach(function (f) { f.terms.forEach(function (t) { if (t[1].charAt(1) !== ':') { var d = t[1].split('.')[0]; (Form.own[d] = Form.own[d] || []); if (!f.ref && Form.own[d].indexOf(f.id) < 0) Form.own[d].push(f.id); } }); });
  // fields that a document fills directly
  Form.fieldsOfDoc = function (doc) { var d = D.doc[doc]; return d && D.counts(d) && Form.own[doc] || []; };
  Form.fieldsOfDocs = function (docs) { var out = []; docs.forEach(function (d) { Form.fieldsOfDoc(d).forEach(function (f) { if (out.indexOf(f) < 0) out.push(f); }); }); return out; };
  Form.fieldsOfSource = function (s) { return D.guide.filter(function (f) { return !f.ref && f.source === s && f.terms.length; }).map(function (f) { return f.id; }); };
  Form.missing = function (id) { return (Form.papersOf[id] || []).map(function (c) { return D.checklistItems[1970].filter(function (i) { return i.id === c; })[0]; }).filter(function (i) { return D.checkState(i) === 'MISSING'; }); };
  Form.openQuestions = function (id) { return (Form.questionsOf[id] || []).map(function (q) { return D.questions.filter(function (x) { return x.id === q; })[0]; }).filter(function (q) { return q && q.state === 'open'; }); };
  // fields that this field needs, and fields that need it (lines that only repeat another line are followed through)
  function direct(id) { var out = []; D.field[id].terms.forEach(function (t) { if (t[1].indexOf('g:') !== 0) return; var k = t[1].slice(2); if (D.field[k].ref) out = out.concat(direct(k)); else out.push(k); }); return out; }
  Form.related = function (id) { return direct(id).concat(D.guide.filter(function (f) { return !f.ref && direct(f.id).indexOf(id) >= 0; }).map(function (f) { return f.id; })); };

  /* ---------- one field: state word, amount, small notes ---------- */
  // open values of a field, with the open inputs of calculated values
  Form.openValues = function (id) { var out = []; (D.guideField(id).open || []).forEach(function (k) { (D.values[k].inputs || []).forEach(function (i) { if (D.values[i[1]].state !== 'checked' && out.indexOf(i[1]) < 0) out.push(i[1]); }); if (out.indexOf(k) < 0) out.push(k); }); return out; };
  Form.word = function (id) {
    var r = D.guideField(id), s = D.mapState(id), q = r.questions.length, n = Form.openValues(id).length;
    if (r.state === 'NOT_SUPPORTED') return 'Not supported';
    if (r.state === 'EMPTY') return Form.missing(id).length ? 'Paper missing' : 'Nothing to fill';
    if (s === 'none') return Kit.plural(q, 'answer') + ' missing' + (Form.at[id] && Form.at[id][3] === 3 ? '. ' + r.questions.map(function (k) { return D.own[k].kind === 'complete' ? 'Say that the deductions are complete.' : D.own[k].q; }).join(' ') : '');
    if (s === 'calculated') return n ? 'Calculated, ' + n + ' to check' : 'Calculated, ready';
    return Kit.stateWords[s];
  };
  Form.amount = function (id) {
    var r = D.guideField(id);
    if (r.two && r.s !== r.f) return '<span class="fm-two"><span><small>State CHF</small>' + Kit.money(r.s, { plain: true }) + '</span><span><small>Federal CHF</small>' + Kit.money(r.f, { plain: true }) + '</span></span>';
    return Kit.money(r.s);
  };
  function notes(id) {
    var o = '', q = Form.openQuestions(id).length, m = Form.missing(id).length;
    if (m && D.guideField(id).state !== 'EMPTY') o += '<span>' + ic('checklist', { size: 's' }) + 'Paper missing</span>';
    if (q) o += '<span>' + ic('question', { size: 's' }) + Kit.plural(q, 'open question') + '</span>';
    return o ? '<span class="fm-notes">' + o + '</span>' : '';
  }
  function hasSource(id) { var r = D.guideField(id); return r.s !== null && r.s !== undefined && D.mapState(id) !== 'none' && (r.values.length > 0 || !!r.field.mine); }
  var GHOST = { 'import': ['Steuerauszug der Bank', 'Tax statement of a bank'], acc: ['Andere Konten', 'Other accounts'] };
  function inner(id, o) {
    var x = o.ghost && GHOST[id] ? { de: GHOST[id][0], en: GHOST[id][1] } : D.field[id], code = x.code || x.no;
    return '<span class="fm-pat" aria-hidden="true">' + ic('tick') + '<b>?</b></span><span class="fm-n" lang="de">' + (code ? '<i>' + esc(code) + '</i> ' : '') + '<b>' + esc(x.de) + '</b><small lang="en">' + esc(x.en) + '</small></span><span class="fm-a">' + (o.ghost ? '' : Form.amount(id)) + '</span>' +
      (o.ghost ? '' : '<span class="fm-s">' + esc(Form.word(id)) + (o.notes === false ? '' : notes(id)) + '</span>') + (!o.ghost && hasSource(id) ? '<span class="k-notch" aria-hidden="true"><span class="k-src"></span></span>' : '');
  }
  /* cell('care', {as:'button'|'a'|'div', act, size:1|2|3, ghost, notes:false, place:false})
     The map field. It follows the data by itself: a checked field fills with orange. */
  Form.cell = function (id, o) {
    o = o || {}; var p = Form.at[id] || [1, 3, 1, 1], tag = o.ghost ? 'div' : o.as || 'button', x = D.field[id];
    return '<' + tag + (tag === 'button' ? ' type="button"' : tag === 'a' ? ' href="' + esc(o.href || '#p12/' + id) + '"' : '') + ' class="fm-c' + (x.total ? ' fm-total' : '') + (o.cls ? ' ' + o.cls : '') + '" data-f="' + id + '" data-h="' + (o.size || p[3]) + '" data-s="' + (o.ghost ? 'ghost' : D.mapState(id)) + '"' + (o.notes === false ? ' data-plain' : '') +
      (tag === 'button' ? ' data-act="' + (o.act || 'field') + '" data-arg="' + id + '"' : '') + (o.place === false ? '' : ' style="--c:' + (p[0] - (o.c0 || 0)) + ';--w:' + p[1] + ';--r:' + (p[2] - (o.r0 || 0)) + ';--h:' + p[3] + '"') + (o.attrs || '') + '>' + inner(id, o) + '</' + tag + '>';
  };
  // small picture of the whole form. on: fields in full colour, the rest is quiet
  Form.mini = function (on, o) {
    var all = !on; o = o || {};
    return '<span class="fm-mini" data-mini="' + esc(all ? '' : on.join(' ')) + '"' + (all ? ' data-all' : '') + ' role="img" aria-label="' + esc(o.label || 'Small picture of the form') + '">' + Form.ids.map(function (id) { var p = Form.at[id]; return '<i data-mf="' + id + '" data-s="' + (o.ghost ? 'ghost' : D.mapState(id)) + '"' + (all || on.indexOf(id) >= 0 ? ' data-on' : '') + ' style="--c:' + p[0] + ';--w:' + p[1] + ';--r:' + p[2] + ';--h:' + p[3] + '"></i>'; }).join('') + '</span>';
  };
  // the whole map. ghost: empty form without data. open: group that is open on a phone
  Form.map = function (o) {
    o = o || {};
    return '<div class="fm"' + (o.ghost ? ' data-ghost' : '') + '>' + Form.groups.map(function (g) {
      var ids = Object.keys(g.cells);
      return '<section class="fm-g" data-g="' + g.id + '"' + (o.open === g.id ? ' data-open' : '') + ' style="--gc:' + g.at[0] + ';--gw:' + g.at[1] + '"><header class="fm-gh"><h2 lang="de">' + esc(g.de) + '<small lang="en">' + esc(g.en) + '</small></h2>' +
        (o.ghost ? '' : '<p class="fm-gr">' + Kit.bind('group-ready', g.id) + '</p><span class="fm-gsum" aria-hidden="true">' + Kit.bind('group-sum', g.id) + '</span><span class="fm-strip" aria-hidden="true">' + ids.map(function (id) { return '<i data-mf="' + id + '" data-on data-s="' + D.mapState(id) + '"></i>'; }).join('') + '</span>' +
          '<button type="button" class="fm-tog" data-act="group" data-arg="' + g.id + '" aria-expanded="' + (o.open === g.id) + '" aria-label="' + esc(g.en) + ', show the fields">' + ic('down') + '</button>') + '</header>' +
        '<div class="fm-cells">' + ids.map(function (id) { return Form.cell(id, { ghost: o.ghost, c0: g.at[0] - 1, r0: g.at[2] - 1 }); }).join('') + '</div></section>';
    }).join('') + '</div>';
  };
  function groupCount(id) { var g = Form.groups.filter(function (x) { return x.id === id; })[0], l = Object.keys(g.cells).map(D.mapState); return { g: g, yes: l.filter(function (s) { return s === 'checked'; }).length, of: l.length }; }
  Mock.bind('group-ready', function (id) { var c = groupCount(id); return c.yes + ' of ' + c.of + ' checked'; });
  Mock.bind('group-sum', function (id) { var r = D.guideField(groupCount(id).g.sum); return Kit.money(r.s); });
  Mock.bind('fields-checked', function () { return String(D.mapCount().checked); });
  Mock.bind('fields-all', function () { return String(D.map().length); });
  Mock.bind('mini-legend', function () { var c = D.mapCount(), w = { checked: 'Checked', calculated: 'Calculated', machine: 'Read by machine', unclear: 'Unclear', none: 'No paper or answer yet' }; return Object.keys(w).map(function (k) { return '<button type="button" class="fm-lg" aria-pressed="' + (Form.show === k) + '" data-act="map-show" data-arg="' + k + '" data-key="lg-' + k + '">' + Kit.dot(k) + '<span>' + w[k] + '</span><b>' + c[k] + '</b></button>'; }).join(''); });
  Form.legend = function () { return '<div class="fm-legend" role="group" aria-label="Show only one state on the form">' + Kit.bind('mini-legend', '', 'div') + '</div>'; };

  // after a change: the cells stay in place and change their fill
  Form.paint = function () {
    document.querySelectorAll('.fm-c[data-f]').forEach(function (e) {
      if (e.getAttribute('data-s') === 'ghost') return; var id = e.getAttribute('data-f'), h = inner(id, { notes: e.hasAttribute('data-plain') ? false : undefined });
      if (e.__h !== h) { e.innerHTML = h; e.__h = h; } e.setAttribute('data-s', D.mapState(id));
    });
    document.querySelectorAll('[data-mf]').forEach(function (e) { var f = e.getAttribute('data-mf'); if (f && e.getAttribute('data-s') !== 'ghost') e.setAttribute('data-s', D.mapState(f)); });
  };
  document.addEventListener('mock:change', Form.paint);

  /* ---------- questions that no paper answers ---------- */
  Form.question = function (key) {
    var o = D.own[key], h;
    if (o.kind === 'complete') h = Kit.checkbox(o.q, { checked: o.a === 'Yes', act: 'answer', arg: key, hint: 'Without this tick the total of this part stays empty.', attrs: { 'data-key': 'ans-' + key } });
    else if (o.kind === 'yesno') h = '<p class="fq-q">' + esc(o.q) + '</p>' + Kit.segmented(o.q, ['Yes', 'No'], { value: o.a, act: 'answer-' + key });
    else if (o.kind === 'choice') h = Kit.select(o.q, [{ value: '', label: 'Choose an answer' }].concat(o.options), { value: o.a || '', act: 'answer', arg: key, attrs: { 'data-key': 'ans-' + key } });
    else h = Kit.moneyInput(o.q, { value: o.amount, act: 'answer', arg: key, attrs: { 'data-key': 'ans-' + key }, hint: o.help });
    return '<div class="fq"' + (o.a === null ? ' data-open' : '') + '>' + h + (o.kind === 'yesno' || o.kind === 'choice' ? '<p class="k-sm k-muted">' + esc(o.help) + '</p>' : '') + '</div>';
  };
  Mock.action('answer', function (el, key) {
    var o = D.own[key];
    if (o.kind === 'complete') D.answer(key, el.checked ? 'Yes' : null);
    else if (o.kind === 'money') { var m = Mock.parseMoney(el.value); if (m === null) { Form.invalid(el, 'Write the amount like 0.01'); return; } D.answer(key, 'CHF ' + D.fmt(m), m); }
    else D.answer(key, el.value || null);
    Mock.changed({ own: key }); var n = document.querySelector('[data-key="ans-' + key + '"]'); if (n) n.focus({ preventScroll: true }); Mock.announce('Answer saved');
  });
  Object.keys(D.own).forEach(function (key) { if (D.own[key].kind === 'yesno') Mock.action('answer-' + key, function (el, a) { D.answer(key, a); Mock.changed({ own: key }); }); });

  /* ================= the field sheet: everything that belongs to one field ================= */
  Form.sourceRow = function (id) {
    var x = D.field[id], s = D.source[x.source], t = D.sourceText(x.source, x.page);
    return Kit.disclosure('Official source: ' + s.title + ', page ' + x.page, Kit.citationCard({ n: 1, source: s.id, page: x.page, quote: t[2] }, { id: 'fs-src-' + id }));
  };
  // actions, answers, calculation. It is drawn again after each change
  Mock.bind('field-live', function (id) {
    var r = D.guideField(id), x = r.field, s = D.mapState(id), out = '', own = x.terms.filter(function (t) { return t[1].indexOf('o:') === 0; }).map(function (t) { return t[1].slice(2); }), ask = own.concat(x.complete ? [x.complete] : []), calc = x.terms.length > 1 || (x.terms[0] && x.terms[0][1].charAt(1) === ':' && !x.mine);
    r.questions.forEach(function (q) { if (ask.indexOf(q) < 0) ask.push(q); });
    if (r.state === 'NOT_SUPPORTED') return '<p>The app does not know this field. Fill it in yourself.</p>';
    if (r.state === 'EMPTY') { var m = Form.missing(id); return m.length ? m.map(Kit.checklistRow).join('') : '<p>Nothing in your papers belongs here. You can write your own entry in the fill guide.</p>'; }
    if (r.state === 'IMPORT_IN_FORM') out += '<p>Import this PDF in ZHprivateTax. Do not type the lines.</p><div class="k-row">' + Kit.button('Download original', { icon: 'download', act: 'download', arg: D.doc[x.doc].name }) + '</div>';
    else if (r.state === 'READY') out += '<div class="k-row">' + (s === 'calculated' ? Kit.button('Confirm this field', { kind: 'primary', icon: 'tick', act: 'field-confirm', arg: id }) : '') + (r.two && r.s !== r.f ? Kit.button('Copy state tax', { icon: 'copy', act: 'copy', arg: D.fmt(r.s) }) + Kit.button('Copy federal tax', { icon: 'copy', act: 'copy', arg: D.fmt(r.f) }) : Kit.button('Copy the amount', { icon: 'copy', act: 'copy', arg: D.fmt(r.s) })) + '</div>' + (x.total ? '<p class="k-sm k-muted">ZHprivateTax calculates this itself. Use it to compare.</p>' : '');
    if (ask.length) out += '<div class="fs-ask">' + ask.map(Form.question).join('') + '</div>';
    if (calc) out += r.two && r.s !== r.f ? '<div><h3 class="fs-h">Calculation, state tax</h3>' + Kit.calculation(r.steps.s, r.s) + '</div><div><h3 class="fs-h">Calculation, federal tax</h3>' + Kit.calculation(r.steps.f, r.f) + '</div>' : '<div><h3 class="fs-h">Calculation</h3>' + Kit.calculation(r.steps.s, r.s) + '</div>';
    if (Form.missing(id).length) out += '<div><h3 class="fs-h">Paper missing</h3>' + Form.missing(id).map(Kit.checklistRow).join('') + '</div>';
    return out;
  });
  // values that a person can check here: of the field itself, else all open ones below it
  function valuesOf(id) { var v = D.field[id].terms.filter(function (t) { return t[1].charAt(1) !== ':'; }).map(function (t) { return t[1]; }), out = []; v.forEach(function (k) { (D.values[k].inputs || []).forEach(function (i) { if (D.values[i[1]].state !== 'checked') out.push(i[1]); }); out.push(k); }); return out; }
  Form.valuesOf = valuesOf;
  Form.values = function (id) {
    var v = valuesOf(id); if (!v.length) return ''; var first = v.filter(function (k) { return D.values[k].state !== 'checked'; })[0] || v[0], last = '';
    return '<div><h3 class="fs-h">' + (v.length === 1 ? 'The value on the paper' : 'The values on the papers') + '</h3><div class="k-fields" data-vlist="field" role="group" aria-label="Values of this field">' + v.map(function (k) { var d = D.values[k].doc, h = d !== last ? '<p class="k-sm fs-doc">' + Kit.link(D.doc[d].name, '#p06/' + d) + '</p>' : ''; last = d; return h + Kit.valueItem(k, { compact: true, active: k === first }); }).join('') + '</div></div>';
  };
  Form.beside = function (id) {
    var q = Form.openQuestions(id);
    return '<ul class="fs-more">' + q.map(function (x) { return '<li>' + ic('question') + Kit.link(x.title, '#p18/' + x.id) + '</li>'; }).join('') + '<li>' + ic('analyst') + Kit.link('Ask the analyst about this field', '#p16') + '</li><li>' + ic('guide') + Kit.link('Open this field in the fill guide', '#p12/' + id) + '</li></ul>';
  };
  Mock.panelDef('field', function (id) {
    var x = D.field[id], v = valuesOf(id), first = v.filter(function (k) { return D.values[k].state !== 'checked'; })[0] || v[0];
    return {
      title: 'Back to the form', body: '<div class="fs" data-wide' + (first ? '' : ' data-single') + '><div class="fs-l">' + Form.cell(id, { as: 'div', size: 3, place: false, notes: false }) + Form.values(id) + Kit.bind('field-live', id, 'div') + (x.special === 'NOT_SUPPORTED' ? '' : Form.sourceRow(id)) + Form.beside(id) + '</div>' + (first ? '<div class="fs-r" data-fs-paper="' + D.values[first].doc + '">' + Kit.pageViewer(D.values[first].doc, { page: D.values[first].page || 1, active: first }) + '</div>' : '') + '</div>',
      mount: function (el) { Mock.active = first; Form.relate(id); el.querySelector('h2').textContent = x.de + ', back to the form'; el.querySelector('h2').innerHTML = '<button type="button" class="fs-back" data-act="close-panel">' + ic('back') + (Mock.ctx.id === 'p04' ? 'Back to the form' : 'Back to the page') + '</button><span class="k-sr">, field ' + esc(x.en) + '</span>'; }
    };
  });
  Mock.action('field', function (el, id) { Mock.panel('field', id); });
  Mock.action('field-confirm', function (el, id) { D.confirmed[id] = true; Mock.changed({ field: id }); Mock.announce(D.field[id].en + ': checked by you'); });
  Mock.action('group', function (el, id) { var g = el.closest('.fm-g'), on = !g.hasAttribute('data-open'); document.querySelectorAll('.fm-g[data-open]').forEach(function (x) { x.removeAttribute('data-open'); x.querySelector('.fm-tog').setAttribute('aria-expanded', 'false'); }); g.toggleAttribute('data-open', on); el.setAttribute('aria-expanded', String(on)); if (on) g.scrollIntoView({ block: 'nearest' }); });
  Mock.action('map-show', function (el, s) { Form.show = Form.show === s ? null : s; var m = document.querySelector('.fm'); if (m) { if (Form.show) m.setAttribute('data-show', Form.show); else m.removeAttribute('data-show'); } document.querySelectorAll('.fm-lg').forEach(function (b) { b.setAttribute('aria-pressed', String(b.getAttribute('data-arg') === Form.show)); }); });
  // ink frame on the fields that belong to this one
  Form.relate = function (id) { var l = id ? Form.related(id) : []; document.querySelectorAll('.fm .fm-c').forEach(function (e) { var f = e.getAttribute('data-f'); e.toggleAttribute('data-rel', l.indexOf(f) >= 0); e.toggleAttribute('data-here', f === id); }); };
  ['mouseover', 'focusin'].forEach(function (n) { document.addEventListener(n, function (ev) { if (document.querySelector('.fs')) return; var c = ev.target.closest && ev.target.closest('.fm .fm-c'); if (c || document.querySelector('[data-rel]')) Form.relate(c ? c.getAttribute('data-f') : null); }); });
  // a value of another paper: change the paper beside it
  var activate = Mock.activate;
  Mock.activate = function (id, o) {
    var box = document.querySelector('[data-fs-paper]'), v = D.values[id];
    if (box && v && box.getAttribute('data-fs-paper') !== v.doc) { box.setAttribute('data-fs-paper', v.doc); box.innerHTML = Kit.pageViewer(v.doc, { page: v.page || 1, active: id }); }
    activate(id, o);
  };

  /* ---------- a state of the data for one page state only ---------- */
  // everything is checked and answered, until the returned function runs. Use it in render, undo it in mount's clean up
  Form.pretendReady = function () {
    var keep = {}, own = {}, conf = Object.assign({}, D.confirmed);
    Object.keys(D.values).forEach(function (k) { keep[k] = D.values[k].state; if (D.values[k].amount !== null) D.values[k].state = 'checked'; });
    Object.keys(D.own).forEach(function (k) { own[k] = D.own[k].a; if (D.own[k].a === null) D.own[k].a = D.own[k].kind === 'choice' ? 'Bicycle' : 'Yes'; });
    D.guide.forEach(function (f) { D.confirmed[f.id] = true; });
    return function () { Object.keys(keep).forEach(function (k) { D.values[k].state = keep[k]; }); Object.keys(own).forEach(function (k) { D.own[k].a = own[k]; }); D.confirmed = conf; };
  };

  /* ================= page parts for all builders ================= */
  /* head({title, sub, lead, figure, figureText, actions, lang}): the large head of a page. figure and lead can be HTML of the kit */
  Form.head = function (o) {
    return '<header class="f-head"><div><h1' + (o.lang ? ' lang="' + o.lang + '"' : '') + '>' + esc(o.title) + '</h1>' + (o.sub ? '<p class="f-sub">' + esc(o.sub) + '</p>' : '') + (o.lead ? '<p class="f-lead">' + o.lead + '</p>' : '') + '</div>' + (o.figure !== undefined ? '<p class="f-figure"><b class="k-fig">' + o.figure + '</b><span>' + (o.figureText || '') + '</span></p>' : '') + (o.actions ? '<div class="k-row f-actions">' + o.actions + '</div>' : '') + '</header>';
  };
  // band(title, bodyHtml, {help, id, lang}): title and help in columns 1 to 3, content in 4 to 12
  Form.band = function (title, body, o) { o = o || {}; return '<section class="f-band"' + (o.id ? ' id="' + esc(o.id) + '"' : '') + '><div class="f-side"><h2' + (o.lang ? ' lang="' + o.lang + '"' : '') + '>' + esc(title) + '</h2>' + (o.help ? '<p class="k-muted">' + o.help + '</p>' : '') + '</div><div class="f-main2">' + body + '</div></section>'; };

  /* ================= shell ================= */
  var YEAR = { 1970: '#p04', 1969: '#p10-frozen/1969', 1968: '#p10-archive/1968' };
  Form.yearHref = function (y) { return YEAR[y]; };
  function yearNow(ctx) { if (ctx && !ctx.arg && /^p1[0-3]$/.test(ctx.id)) { if (ctx.state === 'frozen') return 1969; if (/^(archive|not-supported)$/.test(ctx.state)) return 1968; } return ctx && /^p1[0-3]$/.test(ctx.id) && /^\d{4}$/.test(ctx.arg || '') ? +ctx.arg : ctx && ctx.id === 'p14' ? 1969 : D.year; }
  Form.yearOf = yearNow;
  function yearMenu(y) {
    var word = { DRAFT: 'open', FROZEN: 'filed, frozen copy' };
    return Kit.menu('Tax year ' + y + ', change the year', D.years.map(function (x) { return { label: x.year + ', ' + (word[x.filing] || 'archive only'), icon: x.year === y ? 'tick' : 'year', href: YEAR[x.year] }; }).concat([{ label: 'All years', icon: 'year', href: '#p09', line: true }, { label: 'Compare years', icon: 'compare', href: '#p15' }]), { left: true, buttonCls: 'f-year', buttonHtml: '<b>' + y + '</b>' + ic('down', { size: 's' }) });
  }
  var LOCKED = [['Official sources', 'p19', 'sources', 'source'], ['Activity', 'p21', 'activity', 'activity'], ['Settings', 'p22', 'settings', 'settings'], ['Privacy', 'p31', 'privacy', 'privacy']];
  function tab(label, id, nav, icon, extra) { return '<a data-nav="' + nav + '" href="#' + id + '">' + ic(icon) + '<span>' + esc(label) + '</span>' + (extra || '') + '</a>'; }
  Mock.shell({
    app: function (ctx) {
      var skip = '<a class="k-skip" href="#main">Skip to the content</a>';
      if (ctx.locked) return skip + '<header class="f-top" data-locked><a class="f-logo" href="#p03" aria-label="Scrivener, unlock">' + Kit.logo('lockup') + Kit.logo('symbol') + '</a><nav class="f-links" aria-label="Pages that work without the vault">' + LOCKED.map(function (l) { return '<a data-nav="' + l[2] + '" href="#' + l[1] + '">' + l[0] + '</a>'; }).join('') + '</nav><div class="f-right">' + Kit.vault({ look: 'chip' }) + Kit.button('Log out', { kind: 'quiet', size: 's', act: 'logout' }) + '</div></header><div data-bar></div><div data-loc></div><main id="main" class="f-page" tabindex="-1" data-slot></main><nav class="f-foot" aria-label="Pages that work without the vault">' + tab('Unlock', 'p03', 'unlock', 'passkey') + tab('Sources', 'p19', 'sources', 'source') + tab('Activity', 'p21', 'activity', 'activity') + tab('Settings', 'p22', 'settings', 'settings') + tab('Privacy', 'p31', 'privacy', 'privacy') + '</nav>';
      return skip + '<header class="f-top"><a class="f-logo" href="#p04" aria-label="Scrivener, to the form">' + Kit.logo('lockup') + Kit.logo('symbol') + '</a><span data-year></span><a class="f-search" href="#p08" data-nav="search" aria-label="Search your papers, Ctrl K">' + ic('search') + '<span>Search your papers</span><kbd>Ctrl K</kbd></a><nav class="f-links" aria-label="Main"><a data-nav="documents" href="#p05">Documents</a><a data-nav="analyst" href="#p16">Ask</a><button type="button" data-panel="index" aria-haspopup="dialog">' + ic('menu') + 'Index</button></nav><div class="f-right">' + Kit.vault({ look: 'chip' }) + '<button type="button" class="f-lock" data-act="lock" aria-label="Lock now" title="Lock now, Ctrl Shift L">' + ic('lock') + '<span>Lock now</span></button></div></header>' +
        '<div data-bar></div><div data-loc></div><main id="main" class="f-page" tabindex="-1" data-slot></main><nav class="f-foot" aria-label="Main, phone">' + tab('Form', 'p04', 'home', 'guide') + tab('Documents', 'p05', 'documents', 'document') + '<button type="button" data-panel="upload">' + ic('add') + '<span>Add</span></button>' + tab('Ask', 'p16', 'analyst', 'analyst') + '<button type="button" data-panel="index">' + ic('menu') + '<span>Index</span></button></nav>';
    },
    'public': function () { return '<a class="k-skip" href="#main">Skip to the content</a><header class="f-top f-top-public"><a class="f-logo" href="#p01" aria-label="Scrivener, welcome">' + Kit.logo('lockup') + Kit.logo('symbol') + '</a><nav class="f-links" data-always aria-label="Public pages"><a href="#p31">Privacy</a></nav></header><main id="main" class="f-page" tabindex="-1" data-slot></main>'; },
    update: function (root, ctx) {
      var y = root.querySelector('[data-year]'), bar = root.querySelector('[data-bar]'), loc = root.querySelector('[data-loc]'), p = ctx.page;
      Form.show = null; document.body.setAttribute('data-page', p.id); document.body.toggleAttribute('data-home', p.id === 'p04');
      if (y) y.innerHTML = yearMenu(yearNow(ctx));
      if (bar) bar.innerHTML = p.bar ? p.bar(ctx) || '' : '';
      if (loc) loc.innerHTML = ctx.locked || p.id === 'p04' ? '' : p.locate === false ? (/^p(2[2-8]|30)$/.test(p.id) ? Form.backLine() : '') : Form.back(ctx);
      var tab = loc && loc.querySelector('.k-tabs [aria-current]');
      if (tab) tab.parentNode.scrollLeft = tab.offsetLeft - tab.parentNode.offsetLeft - 24;
      Form.paint();
    }
  });

  /* The way back to the form, on each page. It shows where on the form this page belongs.
     A page can bring locate: function (ctx) { return {fields: ['care'], text: 'This paper fills 1 field'} }, or locate: false. */
  function where(ctx) {
    if (ctx.page.locate) return ctx.page.locate(ctx) || {};
    if (ctx.id === 'p18') return { fields: Object.keys(Form.questionsOf), text: 'Open questions belong to ' + Object.keys(Form.questionsOf).length + ' fields' };
    if (ctx.id === 'p20' || ctx.id === 'p29') { var f = Form.fieldsOfSource((ctx.arg || 's1').split('.')[0]); return { fields: f, text: f.length ? 'This source explains ' + Kit.plural(f.length, 'field') : 'No field uses this source' }; }
    return {};
  }
  // settings and administration belong to no field: only the way back, without the picture
  Form.backLine = function () { return '<div class="f-back f-back-s"><a class="f-backa" href="#p04">' + ic('back') + '<span><b>Form 1970</b></span></a></div>'; };
  // an empty or wrong input: border, sign and words, and the reader hears it
  Form.invalid = function (i, text) {
    var w = i.closest('.k-f'), er = w.querySelector('.k-er'); if (er) er.remove();
    i.setAttribute('aria-invalid', 'true'); w.insertAdjacentHTML('beforeend', '<p class="k-er" role="alert">' + ic('cross', { size: 's' }) + '<span>' + Kit.esc(text) + '</span></p>'); i.focus();
  };
  Form.back = function (ctx) {
    var w = where(ctx), y = yearNow(ctx), p = D.papersHere(y), tabs = /^p1[0-3]$/.test(ctx.id), i = D.yearInfo(y), arch = i.support !== 'Full', f = w.fields;
    return '<div class="f-back"><a class="f-backa" href="#p04">' + ic('back') + (f && f.length ? Form.mini(f) : Form.mini()) + '<span><b>Form 1970</b><small>' + (w.text ? '' : Kit.bind('fields-checked', '') + ' of ' + D.map().length + ' checked') + (w.text ? esc(w.text) : '') + '</small></span></a>' +
      (f && f.length && f.length < 4 ? '<div class="f-here">' + f.map(function (id) { return '<button type="button" data-act="field" data-arg="' + id + '"><i data-mf="' + id + '" data-on data-s="' + D.mapState(id) + '"></i><span lang="de">' + esc(D.field[id].de) + '</span></button>'; }).join('') + '</div>' : '') +
      (tabs ? Kit.linkTabs('Year ' + y, [{ label: 'Overview', href: '#p10' + (y === 1969 ? '-frozen' : arch ? '-archive' : '') + '/' + y, current: ctx.id === 'p10' }].concat(arch ? [] : [{ label: 'Checklist', href: '#p11/' + y, current: ctx.id === 'p11', count: p.missing ? p.missing + ' missing' : undefined }, y === 1969 ? { label: 'Frozen copy', href: '#p14/z1' } : { label: 'Fill guide', href: '#p12/' + y, current: ctx.id === 'p12' }, { label: 'Attachments', href: '#p13/' + y, current: ctx.id === 'p13' }])) : '') + '</div>';
  };

  /* the index: every page, in one sheet */
  function list(title, items) { return '<section><h3>' + esc(title) + '</h3><ul>' + items.filter(Boolean).map(function (x) { return '<li>' + (x[1].charAt(0) === '#' ? '<a href="' + x[1] + '">' + esc(x[0]) + '</a>' : '<button type="button" data-' + x[1].split(':')[0] + '="' + x[1].split(':')[1] + '">' + esc(x[0]) + '</button>') + (x[2] ? '<span>' + x[2] + '</span>' : '') + '</li>'; }).join('') + '</ul></section>'; }
  Mock.panelDef('index', function () {
    var p = D.papersHere(1970), c = D.guideCount();
    return { title: 'Index', body: '<div class="ix" data-full>' + list('The year 1970', [['Form', '#p04', Kit.bind('fields-checked', '') + ' of ' + D.map().length + ' checked'], ['Overview', '#p10/1970'], ['Checklist', '#p11/1970', p.missing + ' missing'], ['Fill guide', '#p12/1970', c.ready + ' of ' + c.of + ' ready'], ['Attachments', '#p13/1970']]) +
      list('Papers', [['Documents', '#p05', D.docs.length + ' documents'], ['Upload documents', 'panel:upload'], ['Search', '#p08'], ['All years', '#p09', D.years.length + ' years'], ['Frozen return 1969', '#p14/z1'], ['Compare years', '#p15']]) +
      list('Answers', [['Analyst', '#p16'], ['Open questions', '#p18', Kit.bind('questions-open', '') + ' open'], ['Official sources', '#p19', D.sources.filter(function (x) { return x.state === 'APPROVED'; }).length + ' approved']]) +
      list('Vault', [['Activity', '#p21'], ['Settings', '#p22'], ['Keys', '#p23'], ['Export', '#p26'], ['Administration', '#p28'], ['Privacy', '#p31'], ['Log out', 'act:logout']]) + '</div>' };
  });
  // the end of the session is the end that the top bar and the page Sessions show
  var warning = Mock.dialogs['lock-warning'];
  Mock.dialogDef('lock-warning', function (a) { var d = warning(a); if (a === 'total') d.body = d.body.replace('14:07', D.vault.totalEnd); return d; });
  return Form;
})();
