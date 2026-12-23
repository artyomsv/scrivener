/* TEST data for the mock-ups. One household, one story, for all pages and all versions.
   Every name, amount, date and text is synthetic. Amounts are integers in Rappen, null = not known.
   Totals and counts are never written by hand: functions calculate them from the values. */
window.D = (function () {
  'use strict';
  var D = {};

  D.now = { date: '01.04.1970', time: '14:05' };
  D.year = 1970;
  D.canton = 'ZH';
  D.appName = 'Scrivener';
  D.version = 'TEST-0.0.1';
  D.vault = { name: 'TEST Household', idleMinutes: 12, totalMinutes: 41, idleEnd: '14:17', totalEnd: '14:46', opened: '13:46' };
  D.user = { name: 'TEST Person 1', email: 'test-person-1@example.invalid', roles: ['CE', 'OP'] };

  D.persons = {
    p1: { id: 'p1', name: 'TEST Person 1', role: 'Person 1', born: null },
    p2: { id: 'p2', name: 'TEST Person 2', role: 'Partner', born: null },
    c1: { id: 'c1', name: 'TEST Child', role: 'Child', born: 1970 }
  };

  /* ---------- document types: German name first, as on the paper ---------- */
  D.types = {
    salary: { de: 'Lohnausweis', en: 'Salary certificate', layout: 'form' },
    bank_tax: { de: 'Steuerauszug', en: 'Bank tax statement', layout: 'list' },
    bank_interest: { de: 'Zins- und Kapitalausweis', en: 'Interest statement', layout: 'list' },
    pillar3a: { de: 'Bescheinigung Säule 3a', en: 'Pillar 3a certificate', layout: 'letter' },
    premiums: { de: 'Prämienübersicht', en: 'Health insurance premiums', layout: 'list' },
    childcare: { de: 'Bestätigung Betreuungskosten', en: 'Childcare statement', layout: 'letter' },
    medical: { de: 'Arztrechnung', en: 'Medical bill', layout: 'letter' },
    health: { de: 'Kostenübersicht Krankenkasse', en: 'Health cost overview', layout: 'list' },
    donation: { de: 'Spendenbestätigung', en: 'Donation receipt', layout: 'letter' },
    debt: { de: 'Schuld- und Zinsausweis', en: 'Debt statement', layout: 'list' },
    transport: { de: 'Rechnung Abonnement', en: 'Transport pass', layout: 'letter' },
    education: { de: 'Rechnung Weiterbildung', en: 'Training invoice', layout: 'letter' },
    filed: { de: 'Eingereichte Steuererklärung', en: 'Filed return', layout: 'form' },
    receipt: { de: 'Eingangsbestätigung', en: 'Filing receipt', layout: 'letter' },
    decision: { de: 'Einschätzungsentscheid', en: 'Tax decision', layout: 'letter' },
    other: { de: 'Andere', en: 'Type not known', layout: 'letter' }
  };

  /* ---------- documents and values ---------- */
  D.docs = []; D.doc = {}; D.values = {};
  var KIND = { m: 'machine', c: 'checked', u: 'unclear', k: 'calculated' };

  // value row: [key, German name, English name, kind, content, state, options]
  function doc(id, name, type, year, person, issuer, uploaded, rows, opt) {
    var d = { id: id, name: name, type: type, year: year, person: person, issuer: issuer, uploaded: uploaded, pages: 1, size: '0.1 MB', values: [],
      details: { type: 'checked', year: 'checked', person: 'checked', issuer: 'checked' } };
    Object.assign(d, opt || {});
    (rows || []).forEach(function (r, i) {
      var o = r[6] || {};
      var v = { id: id + '.' + r[0], doc: id, key: r[0], n: i + 1, de: r[1], en: r[2], kind: r[3], state: KIND[r[5]], page: o.page === undefined ? 1 : o.page, by: r[5] === 'c' ? 'you' : null };
      if (r[3] === 'money') v.amount = r[4]; else v.text = r[4];
      if (o.code) v.code = o.code;
      if (o.main) v.main = true;
      if (o.inputs) { v.inputs = o.inputs.map(function (x) { return [x[0], id + '.' + x[1]]; }); }
      if (o.before) v.before = o.before;
      if (o.differs !== undefined) v.differs = o.differs;
      if (o.why) v.why = o.why;
      v.history = o.history || [{ at: uploaded + ', 09:00', who: r[5] === 'k' ? 'App' : 'Machine', what: r[5] === 'k' ? 'calculated' : r[5] === 'u' ? 'could not read it' : 'read it', amount: r[3] === 'money' ? r[4] : undefined, text: r[3] === 'money' ? undefined : r[4] }]
        .concat(r[5] === 'c' ? [{ at: uploaded + ', 09:30', who: 'TEST Person 1', what: 'checked it', amount: r[3] === 'money' ? r[4] : undefined, text: r[3] === 'money' ? undefined : r[4] }] : []);
      d.values.push(v); D.values[v.id] = v;
    });
    D.docs.push(d); D.doc[id] = d;
  }

  // 1970, the open year
  doc('d01', 'TEST-Lohnausweis-P1.pdf', 'salary', 1970, 'p1', 'TEST Employer A', '31.03.1970', [
    ['period', 'Lohnperiode', 'Salary period', 'text', '01.01.1970 - 31.12.1970', 'c', { code: 'E' }],
    ['transport', 'Unentgeltliche Beförderung', 'Free transport to work', 'text', 'No', 'm', { code: 'F' }],
    ['gross', 'Bruttolohn total', 'Gross salary', 'money', 7, 'c', { code: '8', main: true, before: 'd14.gross' }],
    ['social', 'Beiträge AHV/IV/EO/ALV/NBUV', 'Social security contributions', 'money', 1, 'm', { code: '9', before: 'd14.social' }],
    ['pension', 'Berufliche Vorsorge, ordentliche Beiträge', 'Pension fund contributions', 'money', 1, 'm', { code: '10.1', main: true, before: 'd14.pension' }],
    ['net', 'Nettolohn', 'Net salary', 'money', 5, 'k', { code: '11', main: true, inputs: [['+', 'gross'], ['-', 'social'], ['-', 'pension']], before: 'd14.net' }],
    ['expenses', 'Pauschalspesen', 'Flat expenses', 'money', null, 'u', { code: '13.2', why: 'The place is found, but the print is not readable.' }]
  ]);
  doc('d02', 'TEST-Lohnausweis-P2.pdf', 'salary', 1970, 'p2', 'TEST Employer B', '31.03.1970', [
    ['period', 'Lohnperiode', 'Salary period', 'text', '01.01.1970 - 31.12.1970', 'c', { code: 'E' }],
    ['gross', 'Bruttolohn total', 'Gross salary', 'money', 4, 'c', { code: '8', main: true }],
    ['social', 'Beiträge AHV/IV/EO/ALV/NBUV', 'Social security contributions', 'money', 1, 'c', { code: '9' }],
    ['pension', 'Berufliche Vorsorge, ordentliche Beiträge', 'Pension fund contributions', 'money', 0, 'c', { code: '10.1', main: true }],
    ['net', 'Nettolohn', 'Net salary', 'money', 3, 'c', { code: '11', main: true, inputs: [['+', 'gross'], ['-', 'social'], ['-', 'pension']] }]
  ]);
  doc('d03', 'TEST-Steuerauszug.pdf', 'bank_tax', 1970, 'p1', 'TEST Bank', '30.03.1970', [
    ['estatement', 'eSteuerauszug', 'E-statement with barcode pages', 'text', 'Yes', 'c'],
    ['assets', 'Total Steuerwert', 'Total tax value', 'money', 5, 'c', { main: true }],
    ['income_a', 'Bruttoertrag A', 'Gross income A', 'money', 1, 'c', { main: true }],
    ['income_b', 'Bruttoertrag B', 'Gross income B', 'money', 0, 'c', { main: true, page: 2 }],
    ['claim', 'Verrechnungssteueranspruch', 'Withholding tax claim', 'money', 0, 'c', { main: true, page: 2 }]
  ], { pages: 2, size: '0.2 MB' });
  doc('d04', 'TEST-Zinsausweis.pdf', 'bank_interest', 1970, 'p2', 'TEST Savings Bank', '30.03.1970', [
    ['assets', 'Saldo in CHF', 'Balance', 'money', 2, 'm', { main: true }],
    ['interest', 'Bruttozins', 'Gross interest', 'money', 0, 'm', { main: true }],
    ['claim', 'Verrechnungssteuer', 'Withholding tax', 'money', 0, 'm', { main: true }],
    ['fees', 'Kontoführungsgebühren', 'Account fees', 'money', null, 'u', { page: null, why: 'No place found on the page.' }]
  ]);
  doc('d05', 'TEST-Saeule-3a.pdf', 'pillar3a', 1970, 'p1', 'TEST Foundation', '30.03.1970', [
    ['paid', 'Einbezahlter Beitrag', 'Amount paid in', 'money', 1, 'c', { main: true }],
    ['contract', 'Vertrag, letzte 4 Zeichen', 'Contract, last 4 characters', 'text', 'TEST', 'c']
  ]);
  doc('d06', 'TEST-Praemien-P1.pdf', 'premiums', 1970, 'p1', 'TEST Insurer', '29.03.1970', [
    ['premiums', 'Bezahlte Prämien', 'Premiums paid', 'money', 2, 'c', { main: true, before: 'd22.premiums' }],
    ['reduction', 'Prämienverbilligung', 'Premium reduction', 'money', 0, 'c', { main: true }]
  ]);
  doc('d07', 'TEST-Kinderbetreuung.pdf', 'childcare', 1970, 'c1', 'TEST Daycare', '31.03.1970', [
    ['costs', 'Betreuungskosten total', 'Childcare costs', 'money', 2, 'm', { main: true, before: 'd20.costs' }],
    ['meals', 'Anteil Mahlzeiten', 'Part for meals', 'money', null, 'u', { page: null, why: 'No place found on the page.' }],
    ['flat', 'Nur Pauschale ausgewiesen', 'Only a flat sum is shown', 'text', 'No', 'm']
  ], { details: { type: 'checked', year: 'checked', person: 'checked', issuer: 'machine' } });
  doc('d08', 'TEST-Zahnarztrechnung.pdf', 'medical', 1970, 'p2', 'TEST Dentist', '28.03.1970', [
    ['date', 'Rechnungsdatum', 'Invoice date', 'text', '02.03.1970', 'c'],
    ['amount', 'Rechnungsbetrag', 'Invoice amount', 'money', 1, 'c', { main: true }],
    ['refund', 'Vergütung der Kasse', 'Paid back by the insurer', 'money', 0, 'c'],
    ['listed', 'Schon in der Übersicht der Kasse', 'Already in the insurer overview', 'text', 'No', 'c']
  ]);
  doc('d09', 'TEST-Kostenuebersicht.pdf', 'health', 1970, 'p1', 'TEST Insurer', '29.03.1970', [
    ['own', 'Selbstbehalt und Franchise', 'Own share', 'money', 1, 'm', { main: true }],
    ['uncovered', 'Nicht versicherte Kosten', 'Costs that are not insured', 'money', 0, 'm', { main: true }]
  ]);
  doc('d10', 'TEST-Spende.pdf', 'donation', 1970, 'p1', 'TEST Charity', '27.03.1970', [
    ['amount', 'Spendenbetrag', 'Donation', 'money', 1, 'c', { main: true, differs: 0 }],
    ['date', 'Datum', 'Date', 'text', '02.02.1970', 'c']
  ]);
  doc('d11', 'TEST-Schuldzins.pdf', 'debt', 1970, 'p1', 'TEST Bank', '30.03.1970', [
    ['debt', 'Schuld per Jahresende', 'Debt at the end of the year', 'money', 3, 'c', { main: true }],
    ['interest', 'Schuldzinsen', 'Interest paid', 'money', 1, 'c', { main: true }]
  ]);
  doc('d12', 'TEST-Abonnement.pdf', 'transport', 1970, 'p2', 'TEST Transit', '27.03.1970', [
    ['amount', 'Preis Abonnement', 'Price of the pass', 'money', 1, 'c', { main: true }],
    ['valid', 'Gültig ab', 'Valid from', 'text', '01.01.1970', 'c']
  ]);
  doc('d13', 'TEST-Lohnausweis-P1-Scan.pdf', 'salary', 1970, 'p1', 'TEST Employer A', '01.04.1970', [
    ['gross', 'Bruttolohn total', 'Gross salary', 'money', 7, 'm', { code: '8', main: true }],
    ['social', 'Beiträge AHV/IV/EO/ALV/NBUV', 'Social security contributions', 'money', 1, 'm', { code: '9' }],
    ['pension', 'Berufliche Vorsorge, ordentliche Beiträge', 'Pension fund contributions', 'money', 1, 'm', { code: '10.1', main: true }],
    ['net', 'Nettolohn', 'Net salary', 'money', 5, 'm', { code: '11', main: true }]
  ], { duplicateOf: 'd01', duplicate: 'open', duplicateWhy: 'same issuer, person and amount', scan: { upload: 'u0', from: 3, to: 3, name: 'TEST-Scan-Maerz.pdf' },
    details: { type: 'machine', year: 'machine', person: 'machine', issuer: 'machine' } });

  // 1969, filed and frozen. Everything is checked.
  doc('d14', 'TEST-Lohnausweis-1969-P1.pdf', 'salary', 1969, 'p1', 'TEST Employer A', '10.01.1970', [
    ['gross', 'Bruttolohn total', 'Gross salary', 'money', 5, 'c', { code: '8', main: true }],
    ['social', 'Beiträge AHV/IV/EO/ALV/NBUV', 'Social security contributions', 'money', 1, 'c', { code: '9' }],
    ['pension', 'Berufliche Vorsorge, ordentliche Beiträge', 'Pension fund contributions', 'money', 1, 'c', { code: '10.1', main: true }],
    ['net', 'Nettolohn', 'Net salary', 'money', 3, 'c', { code: '11', main: true, inputs: [['+', 'gross'], ['-', 'social'], ['-', 'pension']] }]
  ]);
  doc('d15', 'TEST-Lohnausweis-1969-P2.pdf', 'salary', 1969, 'p2', 'TEST Employer B', '10.01.1970', [
    ['gross', 'Bruttolohn total', 'Gross salary', 'money', 4, 'c', { code: '8', main: true }],
    ['social', 'Beiträge AHV/IV/EO/ALV/NBUV', 'Social security contributions', 'money', 1, 'c', { code: '9' }],
    ['pension', 'Berufliche Vorsorge, ordentliche Beiträge', 'Pension fund contributions', 'money', 0, 'c', { code: '10.1', main: true }],
    ['net', 'Nettolohn', 'Net salary', 'money', 3, 'c', { code: '11', main: true, inputs: [['+', 'gross'], ['-', 'social'], ['-', 'pension']] }]
  ]);
  doc('d16', 'TEST-Steuererklaerung-1969.pdf', 'filed', 1969, null, 'TEST Household', '20.01.1970', [
    ['income', 'Total der Einkünfte', 'Total income', 'money', 7, 'c', { main: true }],
    ['deductions', 'Total der Abzüge', 'Total deductions', 'money', 6, 'c', { main: true }],
    ['assets', 'Total der Vermögenswerte', 'Total assets', 'money', 4, 'c', { main: true, page: 2 }],
    ['debts', 'Schulden', 'Debts', 'money', 4, 'c', { main: true, page: 2 }]
  ], { pages: 2, size: '0.3 MB' });
  doc('d17', 'TEST-Eingangsbestaetigung-1969.pdf', 'receipt', 1969, null, 'TEST Office', '20.01.1970', [
    ['date', 'Eingereicht am', 'Submitted on', 'text', '20.01.1970', 'c'],
    ['number', 'Quittung', 'Receipt number', 'text', 'TEST-0000', 'c']
  ]);
  doc('d18', 'TEST-Einschaetzung-1969.pdf', 'decision', 1969, null, 'TEST Office', '10.03.1970', [
    ['date', 'Datum des Entscheids', 'Date of the decision', 'text', '05.03.1970', 'c'],
    ['income', 'Steuerbares Einkommen', 'Taxable income', 'money', 0, 'c', { main: true }],
    ['assets', 'Steuerbares Vermögen', 'Taxable assets', 'money', 0, 'c', { main: true }]
  ]);
  doc('d19', 'TEST-Steuerauszug-1969.pdf', 'bank_tax', 1969, 'p1', 'TEST Bank', '11.01.1970', [
    ['assets', 'Total Steuerwert', 'Total tax value', 'money', 4, 'c', { main: true }],
    ['income_a', 'Bruttoertrag A', 'Gross income A', 'money', 1, 'c', { main: true }],
    ['income_b', 'Bruttoertrag B', 'Gross income B', 'money', 0, 'c', { main: true }],
    ['claim', 'Verrechnungssteueranspruch', 'Withholding tax claim', 'money', 0, 'c', { main: true }]
  ]);
  doc('d20', 'TEST-Kinderbetreuung-1969.pdf', 'childcare', 1969, 'c1', 'TEST Daycare', '11.01.1970', [['costs', 'Betreuungskosten total', 'Childcare costs', 'money', 1, 'c', { main: true }]]);
  doc('d21', 'TEST-Saeule-3a-1969.pdf', 'pillar3a', 1969, 'p1', 'TEST Foundation', '11.01.1970', [['paid', 'Einbezahlter Beitrag', 'Amount paid in', 'money', 1, 'c', { main: true }]]);
  doc('d22', 'TEST-Praemien-1969-P1.pdf', 'premiums', 1969, 'p1', 'TEST Insurer', '12.01.1970', [['premiums', 'Bezahlte Prämien', 'Premiums paid', 'money', 1, 'c', { main: true }]]);
  doc('d23', 'TEST-Praemien-1969-P2.pdf', 'premiums', 1969, 'p2', 'TEST Insurer', '12.01.1970', [['premiums', 'Bezahlte Prämien', 'Premiums paid', 'money', 1, 'c', { main: true }]]);
  doc('d24', 'TEST-Spende-1969.pdf', 'donation', 1969, 'p1', 'TEST Charity', '12.01.1970', [['amount', 'Spendenbetrag', 'Donation', 'money', 1, 'c', { main: true }]]);
  doc('d25', 'TEST-Schuldzins-1969.pdf', 'debt', 1969, 'p1', 'TEST Bank', '12.01.1970', [
    ['debt', 'Schuld per Jahresende', 'Debt at the end of the year', 'money', 4, 'c', { main: true }],
    ['interest', 'Schuldzinsen', 'Interest paid', 'money', 1, 'c', { main: true }]
  ]);
  doc('d26', 'TEST-Weiterbildung-1969.pdf', 'education', 1969, 'p2', 'TEST School', '13.01.1970', [['amount', 'Kurskosten', 'Course costs', 'money', 1, 'c', { main: true }]]);
  // 1968, archive only
  doc('d27', 'TEST-Steuererklaerung-1968.pdf', 'filed', 1968, null, 'TEST Household', '14.01.1970', [
    ['income', 'Total der Einkünfte', 'Total income', 'money', 6, 'c', { main: true }],
    ['deductions', 'Total der Abzüge', 'Total deductions', 'money', 4, 'c', { main: true }],
    ['assets', 'Total der Vermögenswerte', 'Total assets', 'money', 3, 'c', { main: true }],
    ['debts', 'Schulden', 'Debts', 'money', 4, 'c', { main: true }]
  ]);
  // no year yet
  doc('d28', 'TEST-Brief.pdf', 'other', null, null, 'TEST Sender', '26.03.1970', [], { details: { type: 'unclear', year: 'unclear', person: 'unclear', issuer: 'machine' } });

  /* ---------- uploads that are not documents yet ---------- */
  D.uploads = [
    { id: 'u1', name: 'TEST-Scan-Stapel.pdf', size: '0.6 MB', pages: 6, state: 'SPLIT_REVIEW', at: '01.04.1970, 13:50' },
    { id: 'u2', name: 'TEST-Arztrechnung.jpg', size: '0.3 MB', pages: 1, state: 'READING', at: '01.04.1970, 13:58', step: 'Page 1 of 1' },
    { id: 'u3', name: 'TEST-Weiterbildung.pdf', size: '0.1 MB', pages: 2, state: 'STORED', at: '01.04.1970, 13:59' },
    { id: 'u4', name: 'TEST-Passwort.pdf', size: '0.1 MB', pages: null, state: 'FAILED', code: 'file_has_password', at: '01.04.1970, 13:59' }
  ];
  D.uploadBlocked = { id: 'u5', name: 'TEST-Virus.pdf', size: '0.1 MB', pages: null, state: 'BLOCKED', code: 'virus_found', at: '01.04.1970, 14:00' };
  // files in the upload panel, with refused ones
  D.uploadList = [
    { id: 'n1', name: 'TEST-Rechnung-Brille.pdf', size: '0.1 MB', state: 'RECEIVING', progress: 60 },
    { id: 'n2', name: 'TEST-Quittung.png', size: '0.2 MB', state: 'WAITING' },
    { id: 'n3', name: 'TEST-Vertrag.pdf', size: '0.4 MB', state: 'STORED' },
    { id: 'n4', name: 'TEST-Foto.heic', size: '0.3 MB', state: 'REFUSED', reason: 'This is a HEIC photo. Set the camera to JPEG, or send a PDF.' },
    { id: 'n5', name: 'TEST-Gross.pdf', size: '51 MB', state: 'REFUSED', reason: 'This file is larger than 50 MB.' }
  ];
  D.uploadLimits = 'PDF, JPEG, PNG. Max 50 MB and 200 pages per file, 100 files at once.';
  D.uploadEstimate = '3 of 9 pages, about 1 min left';
  D.split = {
    upload: 'u1', by: 'AI',
    pages: [
      { n: 1, type: 'medical', issuer: 'TEST Dentist', hint: 'Rechnung' }, { n: 2, type: 'medical', issuer: 'TEST Dentist', hint: 'Seite 2' },
      { n: 3, type: 'donation', issuer: 'TEST Charity', hint: 'Spendenbestätigung' },
      { n: 4, type: 'premiums', issuer: 'TEST Insurer', hint: 'Prämienübersicht' }, { n: 5, type: 'premiums', issuer: 'TEST Insurer', hint: 'Seite 2' },
      { n: 6, type: 'premiums', issuer: '', hint: 'Empty page', empty: true }
    ],
    cuts: [2, 3] // a cut after page 2 and after page 3
  };
  D.splitGroups = function (cuts) {
    var out = [], from = 1, all = D.split.pages.length;
    (cuts || D.split.cuts).slice().sort(function (a, b) { return a - b; }).concat([all]).forEach(function (c) {
      out.push({ from: from, to: c, type: D.split.pages[from - 1].type, pages: D.split.pages.slice(from - 1, c) }); from = c + 1;
    });
    return out;
  };

  /* ---------- official sources ---------- */
  D.sources = [
    { id: 's1', title: 'TEST Wegleitung zur Steuererklärung', publisher: 'TEST Cantonal Office', level: 'Canton ZH', year: 1970, from: '01.01.1970', to: '31.12.1970', downloaded: '02.02.1970', url: 'https://example.invalid/test-wegleitung', hash: 'TEST-0000-0000-0000-0001', state: 'APPROVED', version: 2, pages: 4 },
    { id: 's2', title: 'TEST Merkblatt Berufsauslagen', publisher: 'TEST Cantonal Office', level: 'Canton ZH', year: 1970, from: '01.01.1970', to: '', downloaded: '02.02.1970', url: 'https://example.invalid/test-merkblatt', hash: 'TEST-0000-0000-0000-0002', state: 'APPROVED', version: 1, pages: 2 },
    { id: 's3', title: 'TEST Kreisschreiben Abzüge', publisher: 'TEST Federal Office', level: 'Federation', year: 1970, from: '01.01.1970', to: '', downloaded: '03.02.1970', url: 'https://example.invalid/test-kreisschreiben', hash: 'TEST-0000-0000-0000-0003', state: 'APPROVED', version: 1, pages: 3 },
    { id: 's4', title: 'TEST Wegleitung zur Steuererklärung', publisher: 'TEST Cantonal Office', level: 'Canton ZH', year: 1969, from: '01.01.1969', to: '31.12.1969', downloaded: '05.01.1970', url: 'https://example.invalid/test-wegleitung-1969', hash: 'TEST-0000-0000-0000-0004', state: 'APPROVED', version: 1, pages: 4 },
    { id: 's5', title: 'TEST Wegleitung, frühere Fassung', publisher: 'TEST Cantonal Office', level: 'Canton ZH', year: 1970, from: '01.01.1970', to: '31.12.1970', downloaded: '10.01.1970', url: 'https://example.invalid/test-wegleitung', hash: 'TEST-0000-0000-0000-0005', state: 'REPLACED', replacedBy: 's1', version: 1, pages: 4 },
    { id: 's6', title: 'TEST Merkblatt Gesundheitskosten', publisher: 'TEST Cantonal Office', level: 'Canton ZH', year: 1969, from: '01.01.1969', to: '', downloaded: '05.01.1970', url: 'https://example.invalid/test-gesundheit', hash: 'TEST-0000-0000-0000-0006', state: 'WITHDRAWN', withdrawnOn: '15.03.1970', version: 1, pages: 2 }
  ];
  D.source = {}; D.sources.forEach(function (s) { D.source[s.id] = s; });
  D.sourceText = function (id, page) {
    var q = { 's1.3': ['TEST-Text: Betreuungskosten gehören in das Feld «Kinderbetreuung».', 'TEST-Text: Die Belege müssen beiliegen.'],
      's1.1': ['TEST-Text: Der Nettolohn wird vom Lohnausweis übernommen.'], 's1.2': ['TEST-Text: Guthaben stehen im Wertschriftenverzeichnis.'],
      's2.1': ['TEST-Text: Die Kosten für das Abonnement stehen im Formular Berufsauslagen.'], 's3.2': ['TEST-Text: Für diese Zeile gilt der TEST-Betrag der Tabelle.'] }[id + '.' + page] || ['TEST-Text: Seite ' + page + ' dieser Quelle.'];
    return [D.source[id].title + ', Seite ' + page, 'TEST-Text: Dieser Absatz ist ein Platzhalter. Er enthält keine echte Regel.'].concat(q, ['TEST-Text: Ende der Seite ' + page + '.']);
  };

  /* ---------- counting: what counts, what waits ---------- */
  D.counts = function (d) { return d.duplicate !== 'open' && d.duplicate !== 'same'; };
  D.docsOf = function (year) { return D.docs.filter(function (d) { return d.year === year; }); };
  D.unchecked = function (docId) { return D.doc[docId].values.filter(function (v) { return v.state !== 'checked' && !v.dismissed; }); };
  D.live = function (docId) { return D.doc[docId].values.filter(function (v) { return !v.dismissed; }); };
  D.docState = function (d) {
    if (d.duplicate === 'open') return 'DUPLICATE';
    if (!D.live(d.id).length) return 'NO_VALUES';
    return D.unchecked(d.id).length ? 'TO_CHECK' : 'CHECKED';
  };
  D.docsToCheck = function (year) { return D.docs.filter(function (d) { return (!year || d.year === year) && D.docState(d) === 'TO_CHECK'; }); };
  D.toCheck = function (year) { return D.docsToCheck(year).reduce(function (n, d) { return n + D.unchecked(d.id).length; }, 0); };
  D.nextDoc = function (docId) { var l = D.docsToCheck().filter(function (d) { return d.id !== docId; }); return l[0] || null; };
  D.openDuplicates = function (year) { return D.docsOf(year).filter(function (d) { return d.duplicate === 'open'; }).length; };
  D.canConfirm = function (v) { return !v.inputs || v.inputs.every(function (i) { return D.values[i[1]].state === 'checked'; }); };
  D.check = function (id) {
    var v = D.values[id]; if (!v || !D.canConfirm(v) || (v.kind === 'money' && v.amount === null)) return false;
    v.prev = v.state; v.state = 'checked'; v.by = 'you';
    v.history = v.history.concat([{ at: D.now.date + ', ' + D.now.time, who: 'TEST Person 1', what: 'checked it', amount: v.amount, text: v.text }]);
    return true;
  };
  D.uncheck = function (id) { var v = D.values[id]; v.state = v.prev || (v.inputs ? 'calculated' : 'machine'); v.by = null; recalc(v.doc); };
  D.correct = function (id, content) {
    var v = D.values[id]; v.prev = v.prev || v.state;
    if (v.kind === 'money') v.amount = content; else v.text = content;
    v.state = 'checked'; v.by = 'you'; v.corrected = true;
    v.history = v.history.concat([{ at: D.now.date + ', ' + D.now.time, who: 'TEST Person 1', what: 'corrected it', amount: v.amount, text: v.text }]);
    recalc(v.doc);
  };
  D.dismiss = function (id, on) { D.values[id].dismissed = on; };
  function recalc(docId) {
    D.doc[docId].values.forEach(function (v) {
      if (!v.inputs) return;
      var sum = 0, ok = true;
      v.inputs.forEach(function (i) { var x = D.values[i[1]].amount; if (x === null) ok = false; else sum += i[0] === '-' ? -x : x; });
      sum = ok ? sum : null;
      if (sum !== v.amount || !D.canConfirm(v)) { if (v.state === 'checked') v.state = 'calculated'; v.amount = sum; }
    });
  }

  /* ---------- year overview: only checked values are in a total ---------- */
  D.sections = [
    { id: 'income_work', en: 'Salary', de: 'Erwerbseinkommen', group: 'Income', keys: { salary: ['net'] } },
    { id: 'income_assets', en: 'Income from assets', de: 'Wertschriftenertrag', group: 'Income', keys: { bank_tax: ['income_a', 'income_b'], bank_interest: ['interest'] } },
    { id: 'deduction_provision', en: 'Pillar 3a', de: 'Säule 3a', group: 'Deductions', keys: { pillar3a: ['paid'] } },
    { id: 'deduction_children', en: 'Childcare', de: 'Kinderbetreuung', group: 'Deductions', keys: { childcare: ['costs'] } },
    { id: 'deduction_health', en: 'Health costs', de: 'Krankheits- und Unfallkosten', group: 'Deductions', keys: { medical: ['amount'], health: ['own', 'uncovered'] } },
    { id: 'deduction_other', en: 'Donations and training', de: 'Spenden und Weiterbildung', group: 'Deductions', keys: { donation: ['amount'], education: ['amount'] } },
    { id: 'insurance', en: 'Insurance premiums', de: 'Versicherungsprämien', group: 'Deductions', keys: { premiums: ['premiums'] }, minus: { premiums: ['reduction'] } },
    { id: 'debt_interest', en: 'Interest on debts', de: 'Schuldzinsen', group: 'Deductions', keys: { debt: ['interest'] } },
    { id: 'assets', en: 'Assets', de: 'Vermögenswerte', group: 'Wealth and debts', keys: { bank_tax: ['assets'], bank_interest: ['assets'] } },
    { id: 'debts', en: 'Debts', de: 'Schulden', group: 'Wealth and debts', keys: { debt: ['debt'] } },
    { id: 'withholding', en: 'Withholding tax claim', de: 'Verrechnungssteuer', group: 'Wealth and debts', keys: { bank_tax: ['claim'], bank_interest: ['claim'] } }
  ];
  D.section = function (year, id) {
    var s = D.sections.filter(function (x) { return x.id === id; })[0], vals = [], total = null, open = 0;
    D.docsOf(year).filter(D.counts).forEach(function (d) {
      [['keys', 1], ['minus', -1]].forEach(function (k) {
        ((s[k[0]] || {})[d.type] || []).forEach(function (key) {
          var v = D.values[d.id + '.' + key]; if (!v || v.dismissed) return;
          vals.push({ value: v, doc: d, sign: k[1] });
          if (v.state === 'checked') total = (total || 0) + k[1] * v.amount; else open++;
        });
      });
    });
    return { id: s.id, en: s.en, de: s.de, group: s.group, total: total, open: open, values: vals };
  };
  D.overview = function (year) { return D.sections.map(function (s) { return D.section(year, s.id); }); };
  // Comparison, one row per section. origin: papers | filed | decided
  D.compare = function (years) {
    return D.sections.map(function (s) {
      var cells = years.map(function (y) {
        if (y === 1968) { var k = { assets: 'assets', debts: 'debts' }[s.id]; return { year: y, amount: k ? D.values['d27.' + k].amount : null, origin: k ? 'from the filed return' : '', open: 0 }; }
        var x = D.section(y, s.id); return { year: y, amount: x.total, origin: x.total === null ? '' : 'from papers', open: x.open };
      });
      cells.forEach(function (c, i) {
        var o = cells[i - 1]; if (!o || c.amount === null || o.amount === null) return;
        c.change = c.amount - o.amount; c.percent = o.amount ? Math.round(1000 * c.change / o.amount) / 10 : null;
        c.large = !!c.change && (c.percent === null || Math.abs(c.percent) >= 50);
      });
      return { id: s.id, en: s.en, de: s.de, group: s.group, cells: cells };
    });
  };

  /* ---------- checklist: the state comes from the documents ---------- */
  D.checklistItems = {
    1970: [
      { id: 'c01', en: 'Salary certificate', de: 'Lohnausweis', person: 'p1', docs: ['d01'], before: true },
      { id: 'c02', en: 'Salary certificate', de: 'Lohnausweis', person: 'p2', docs: ['d02'], before: true },
      { id: 'c03', en: 'Bank tax statement', de: 'Steuerauszug', issuer: 'TEST Bank', docs: ['d03'], before: true },
      { id: 'c04', en: 'Interest statement', de: 'Zins- und Kapitalausweis', issuer: 'TEST Savings Bank', docs: ['d04'] },
      { id: 'c05', en: 'Health insurance premiums', de: 'Prämienübersicht', person: 'p1', docs: ['d06'], before: true },
      { id: 'c06', en: 'Health insurance premiums', de: 'Prämienübersicht', person: 'p2', docs: [], before: true },
      { id: 'c07', en: 'Pillar 3a certificate', de: 'Bescheinigung Säule 3a', person: 'p1', docs: ['d05'], before: true },
      { id: 'c08', en: 'Childcare statement', de: 'Bestätigung Betreuungskosten', person: 'c1', docs: ['d07'], before: true },
      { id: 'c09', en: 'Health cost overview', de: 'Kostenübersicht Krankenkasse', person: 'p1', docs: ['d09'] },
      { id: 'c10', en: 'Medical bills', de: 'Arztrechnungen', person: 'p2', docs: ['d08'] },
      { id: 'c11', en: 'Donation receipt', de: 'Spendenbestätigung', docs: ['d10'], before: true },
      { id: 'c12', en: 'Training invoice', de: 'Rechnung Weiterbildung', person: 'p2', docs: [], before: true },
      { id: 'c13', en: 'Debt statement', de: 'Schuld- und Zinsausweis', issuer: 'TEST Bank', docs: ['d11'], before: true },
      { id: 'c14', en: 'Transport pass', de: 'Rechnung Abonnement', person: 'p2', docs: ['d12'] },
      { id: 'c15', en: 'Return of last year', de: 'Steuererklärung 1969', docs: ['d16'] },
      { id: 'c16', en: 'Tax decision of last year', de: 'Einschätzungsentscheid 1969', docs: ['d18'] },
      { id: 'c17', en: 'Family allowance, paid directly', de: 'Bescheinigung Familienzulagen', person: 'p1', docs: [], notNeeded: true }
    ],
    1969: [
      { id: 'e01', en: 'Salary certificate', de: 'Lohnausweis', person: 'p1', docs: ['d14'] }, { id: 'e02', en: 'Salary certificate', de: 'Lohnausweis', person: 'p2', docs: ['d15'] },
      { id: 'e03', en: 'Bank tax statement', de: 'Steuerauszug', issuer: 'TEST Bank', docs: ['d19'] }, { id: 'e04', en: 'Health insurance premiums', de: 'Prämienübersicht', person: 'p1', docs: ['d22'] },
      { id: 'e05', en: 'Health insurance premiums', de: 'Prämienübersicht', person: 'p2', docs: ['d23'] }, { id: 'e06', en: 'Pillar 3a certificate', de: 'Bescheinigung Säule 3a', person: 'p1', docs: ['d21'] },
      { id: 'e07', en: 'Childcare statement', de: 'Bestätigung Betreuungskosten', person: 'c1', docs: ['d20'] }, { id: 'e08', en: 'Donation receipt', de: 'Spendenbestätigung', docs: ['d24'] },
      { id: 'e09', en: 'Training invoice', de: 'Rechnung Weiterbildung', person: 'p2', docs: ['d26'] }, { id: 'e10', en: 'Debt statement', de: 'Schuld- und Zinsausweis', issuer: 'TEST Bank', docs: ['d25'] }
    ],
    1968: []
  };
  D.checkState = function (it) {
    if (it.notNeeded) return 'NOT_NEEDED';
    if (!it.docs.length) return 'MISSING';
    return it.docs.some(function (id) { return D.docState(D.doc[id]) === 'TO_CHECK'; }) ? 'TO_CHECK' : 'PRESENT';
  };
  // groups in the order of the specification
  D.checklist = function (year) {
    var g = { MISSING: [], TO_CHECK: [], PRESENT: [], NOT_NEEDED: [] };
    (D.checklistItems[year] || []).forEach(function (i) { g[D.checkState(i)].push(i); });
    return g;
  };
  D.papersHere = function (year) {
    var g = D.checklist(year), need = g.MISSING.length + g.TO_CHECK.length + g.PRESENT.length;
    return { here: need - g.MISSING.length, of: need, missing: g.MISSING.length };
  };

  /* ---------- fill guide of 1970 ---------- */
  D.constants = {
    k_insurance: { de: 'TEST-Höchstbetrag Prämien', en: 'TEST limit for premiums', s: 2, f: 1, source: 's3', page: 2 },
    k_health: { de: 'TEST-Selbstbehalt', en: 'TEST own part of health costs', s: 1, f: 1, source: 's1', page: 4 },
    k_jobcost: { de: 'TEST-Pauschale übrige Berufskosten', en: 'TEST flat amount, other job costs', s: 0, f: 0, source: 's2', page: 1 },
    k_child: { de: 'TEST-Kinderabzug', en: 'TEST amount per child', s: 0, f: 0, source: 's3', page: 2 }
  };
  // own entries: questions that no paper answers
  D.own = {
    pension_p1: { q: 'Does TEST Person 1 pay into a pension fund?', kind: 'yesno', a: 'Yes', help: 'Proposed from line 10.1 of the salary certificate.' },
    pension_p2: { q: 'Does TEST Person 2 pay into a pension fund?', kind: 'yesno', a: 'No', help: 'Proposed from line 10.1 of the salary certificate.' },
    full_year: { q: 'Did you live in the canton of Zurich for the full year?', kind: 'yesno', a: 'Yes', help: 'If not, the app cannot prepare this return.' },
    travel_p1: { q: 'How does TEST Person 1 travel to work?', kind: 'choice', options: ['No way to work', 'Public transport', 'Bicycle', 'Car', 'Motorcycle'], a: null, help: 'No paper in your vault answers this.' },
    travel_p2: { q: 'How does TEST Person 2 travel to work?', kind: 'choice', options: ['No way to work', 'Public transport', 'Bicycle', 'Car', 'Motorcycle'], a: 'Public transport', help: 'A transport pass is in your vault.' },
    vehicle: { q: 'Value of your vehicles at the end of the year', kind: 'money', amount: 1, a: 'CHF 0.01', note: 'TEST note: value taken from my own list.', help: 'Leave it empty if you have none.' },
    complete_income: { q: 'I have nothing else to declare here', kind: 'complete', a: 'Yes' },
    complete_deductions: { q: 'I have nothing else to declare here', kind: 'complete', a: null },
    complete_assets: { q: 'I have nothing else to declare here', kind: 'complete', a: 'Yes' }
  };
  D.guideSections = [
    { id: 'persons', de: 'Personalien, Berufs- und Familienverhältnisse', en: 'Persons and household', own: ['full_year', 'pension_p1', 'pension_p2'] },
    { id: 'income', de: 'Einkünfte im In- und Ausland', en: 'Income', own: [], complete: 'complete_income' },
    { id: 'job', de: 'Berufsauslagen', en: 'Job costs', own: ['travel_p1', 'travel_p2'] },
    { id: 'premiums', de: 'Versicherungsprämien', en: 'Insurance premiums', own: [] },
    { id: 'securities', de: 'Wertschriften- und Guthabenverzeichnis', en: 'Securities and accounts', own: [] },
    { id: 'debts', de: 'Schuldenverzeichnis', en: 'Debts', own: [] },
    { id: 'health', de: 'Krankheits- und Unfallkosten', en: 'Health costs', own: [] },
    { id: 'deductions', de: 'Abzüge', en: 'Deductions', own: [], complete: 'complete_deductions' },
    { id: 'result', de: 'Einkommensberechnung', en: 'Income calculation', own: [] },
    { id: 'assets', de: 'Vermögen im In- und Ausland', en: 'Assets', own: ['vehicle'], complete: 'complete_assets' }
  ];
  /* A field: no = line of the form, code = number in the form. terms: [sign, reference].
     reference: value ID | "g:<field>" | "k:<constant>" | "o:<own entry>". two = state and federal column. */
  function f(id, sec, no, code, de, en, terms, o) { return Object.assign({ id: id, sec: sec, no: no, code: code, de: de, en: en, terms: terms || [], source: 's1', page: 1 }, o || {}); }
  D.guide = [
    f('net1', 'income', '1.1', '100', 'Haupterwerb Person 1', 'Main job, person 1', [['+', 'd01.net']]),
    f('net2', 'income', '1.1', '', 'Haupterwerb Person 2', 'Main job, person 2', [['+', 'd02.net']]),
    f('alv', 'income', '3.3', '140', 'Arbeitslosenentschädigung', 'Unemployment benefit', []),
    f('sec', 'income', '4.1', '150', 'Wertschriftenertrag', 'Income from securities', [['+', 'd03.income_a'], ['+', 'd03.income_b'], ['+', 'd04.interest']], { page: 2 }),
    f('i_total', 'income', '7', '199', 'Total der Einkünfte', 'Total income', [['+', 'g:net1'], ['+', 'g:net2'], ['+', 'g:sec']], { total: true, complete: 'complete_income' }),
    f('job1', 'job', '11.1', '220', 'Berufsauslagen Person 1', 'Job costs, person 1', [['+', 'o:travel_p1'], ['+', 'k:k_jobcost']], { two: true, source: 's2' }),
    f('job2', 'job', '', '240', 'Berufsauslagen Person 2', 'Job costs, person 2', [['+', 'd12.amount'], ['+', 'k:k_jobcost']], { two: true, source: 's2' }),
    f('prem_paid', 'premiums', '', '606', 'Total bezahlte Prämien', 'Premiums paid', [['+', 'd06.premiums'], ['-', 'd06.reduction']]),
    f('prem', 'premiums', '', '270', 'Abzug Versicherungsprämien', 'Deduction for premiums', [['min', 'g:prem_paid'], ['min', 'k:k_insurance']], { two: true, source: 's3', page: 2 }),
    f('import', 'securities', '', '', 'TEST Bank, eSteuerauszug', 'E-statement of TEST Bank', [['+', 'd03.assets']], { special: 'IMPORT_IN_FORM', doc: 'd03', page: 2 }),
    f('acc', 'securities', '', '', 'TEST Savings Bank, Konto', 'Account at TEST Savings Bank', [['+', 'd04.assets']], { page: 2 }),
    f('acc_total', 'securities', '', '400', 'Total Steuerwert', 'Total tax value', [['+', 'g:import'], ['+', 'g:acc']], { total: true, page: 2 }),
    f('claim', 'securities', '', '540', 'Verrechnungssteueranspruch', 'Withholding tax claim', [['+', 'd03.claim'], ['+', 'd04.claim']], { page: 2 }),
    f('debt', 'debts', '', '3200', 'Schulden', 'Debts', [['+', 'd11.debt']]),
    f('debt_int', 'debts', '', '3201', 'Schuldzinsen', 'Interest on debts', [['+', 'd11.interest']]),
    f('h_own', 'health', '', '318', 'Selbst getragene Kosten', 'Costs that you paid yourself', [['+', 'd08.amount'], ['-', 'd08.refund'], ['+', 'd09.own'], ['+', 'd09.uncovered']], { page: 4 }),
    f('h_ded', 'health', '', '320', 'Abzug Krankheits- und Unfallkosten', 'Deduction for health costs', [['+', 'g:h_own'], ['-', 'k:k_health']], { two: true, floor: true, page: 4 }),
    f('a_job1', 'deductions', '11.1', '220', 'Berufsauslagen Person 1', 'Job costs, person 1', [['+', 'g:job1']], { two: true, source: 's2', ref: true }),
    f('a_job2', 'deductions', '', '240', 'Berufsauslagen Person 2', 'Job costs, person 2', [['+', 'g:job2']], { two: true, source: 's2', ref: true }),
    f('a_int', 'deductions', '', '250', 'Schuldzinsen', 'Interest on debts', [['+', 'g:debt_int']], { two: true, ref: true }),
    f('alimony', 'deductions', '13', '254', 'Unterhaltsbeiträge', 'Alimony', [], { special: 'NOT_SUPPORTED' }),
    f('a_3a', 'deductions', '', '260', 'Beiträge Säule 3a', 'Pillar 3a', [['+', 'd05.paid']], { two: true, source: 's3', page: 1 }),
    f('a_prem', 'deductions', '', '270', 'Versicherungsprämien', 'Insurance premiums', [['+', 'g:prem']], { two: true, source: 's3', page: 2, ref: true }),
    f('edu', 'deductions', '', '292', 'Aus- und Weiterbildungskosten', 'Training costs', [], { two: true }),
    f('care', 'deductions', '', '376', 'Kinderbetreuung', 'Childcare', [['+', 'd07.costs']], { two: true, page: 3 }),
    f('d_total', 'deductions', '', '299', 'Total der Abzüge', 'Total deductions', [['+', 'g:a_job1'], ['+', 'g:a_job2'], ['+', 'g:a_int'], ['+', 'g:a_3a'], ['+', 'g:a_prem'], ['+', 'g:care']], { two: true, total: true, complete: 'complete_deductions' }),
    f('net', 'result', '', '310', 'Nettoeinkommen', 'Net income', [['+', 'g:i_total'], ['-', 'g:d_total']], { two: true, total: true }),
    f('r_health', 'result', '', '320', 'Krankheits- und Unfallkosten', 'Health costs', [['+', 'g:h_ded']], { two: true, page: 4, ref: true }),
    f('gift', 'result', '', '324', 'Gemeinnützige Zuwendungen', 'Donations', [['+', 'd10.amount']], { two: true }),
    f('child', 'result', '', '370', 'Kinderabzug', 'Deduction for children', [['+', 'k:k_child']], { two: true, source: 's3', page: 2 }),
    f('taxable', 'result', '', '390', 'Steuerbares Einkommen', 'Taxable income', [['+', 'g:net'], ['-', 'g:r_health'], ['-', 'g:gift'], ['-', 'g:child']], { two: true, total: true, floor: true }),
    f('w_sec', 'assets', '', '400', 'Wertschriften und Guthaben', 'Securities and accounts', [['+', 'g:acc_total']], { page: 2, ref: true }),
    f('w_car', 'assets', '', '412', 'Motorfahrzeuge', 'Vehicles', [['+', 'o:vehicle']], { mine: 'vehicle' }),
    f('w_total', 'assets', '', '460', 'Total der Vermögenswerte', 'Total assets', [['+', 'g:w_sec'], ['+', 'g:w_car']], { total: true, complete: 'complete_assets' }),
    f('w_debt', 'assets', '', '470', 'Schulden', 'Debts', [['+', 'g:debt']], { ref: true }),
    f('w_net', 'assets', '', '490', 'Reinvermögen', 'Net assets', [['+', 'g:w_total'], ['-', 'g:w_debt']], { total: true })
  ];
  D.field = {}; D.guide.forEach(function (x) { D.field[x.id] = x; });
  D.confirmed = { acc_total: false };

  // Result of one field: state, amounts per column, steps, what blocks it.
  D.guideField = function (id) {
    var x = D.field[id], cols = x.two ? ['s', 'f'] : ['s'], r = { field: x, two: !!x.two, state: 'READY', steps: { s: [], f: [] }, values: [], questions: [], worst: null };
    if (x.special === 'NOT_SUPPORTED') { r.state = 'NOT_SUPPORTED'; r.s = r.f = null; return r; }
    if (!x.terms.length) { r.state = 'EMPTY'; r.s = r.f = null; return r; }
    function add(a, list) { list.forEach(function (i) { if (a.indexOf(i) < 0) a.push(i); }); }
    cols.forEach(function (c) {
      var sum = null, broken = false, mins = [];
      x.terms.forEach(function (t) {
        var ref = t[1], k = ref.charAt(1) === ':' ? ref.charAt(0) : 'v', key = k === 'v' ? ref : ref.slice(2), st;
        if (k === 'v') { var v = D.values[key], bad = v.state !== 'checked'; st = { de: v.de, en: v.en, amount: v.amount, state: v.state, value: v.id, doc: v.doc }; add(r.values, [v.id]); if (bad) r.state = 'NEEDS_CHECK'; }
        if (k === 'g') { var g = D.guideField(key); st = { de: g.field.de, en: g.field.en, amount: g.two && c === 'f' ? g.f : g.s, state: g.state === 'NEEDS_CHECK' ? 'calculated' : 'ready', field: key }; add(r.values, g.values); add(r.questions, g.questions); if (g.state === 'NEEDS_CHECK') r.state = 'NEEDS_CHECK'; }
        if (k === 'k') { var q = D.constants[key]; st = { de: q.de, en: q.en, amount: q[c], state: 'constant', constant: key, source: q.source, page: q.page }; }
        if (k === 'o') { var o = D.own[key]; st = { de: o.q, en: 'Your entry', amount: o.a === null ? null : (o.amount || 0), state: o.a === null ? 'question' : 'checked', own: key }; if (o.a === null) { add(r.questions, [key]); r.state = 'NEEDS_CHECK'; } }
        st.sign = t[0]; r.steps[c].push(st);
        if (st.amount === null) broken = true; else if (t[0] === 'min') mins.push(st.amount); else sum = (sum || 0) + (t[0] === '-' ? -st.amount : st.amount);
      });
      if (mins.length) sum = Math.min.apply(null, mins);
      if (x.floor && sum < 0) sum = 0;
      if (x.complete && D.own[x.complete].a === null) { broken = true; r.state = 'NEEDS_CHECK'; add(r.questions, [x.complete]); }
      r[c] = broken ? null : sum;
    });
    if (!x.two) r.f = null;
    if (x.special === 'IMPORT_IN_FORM' && r.state === 'READY') r.state = 'IMPORT_IN_FORM';
    r.open = r.values.filter(function (v) { return D.values[v].state !== 'checked'; });
    return r;
  };
  D.guideOf = function (sec) { return D.guide.filter(function (x) { return x.sec === sec; }).map(function (x) { return D.guideField(x.id); }); };
  D.isReady = function (r) { return r.state === 'READY' || r.state === 'IMPORT_IN_FORM'; };
  D.guideCount = function (sec) {
    var l = (sec ? D.guideOf(sec) : D.guide.map(function (x) { return D.guideField(x.id); })).filter(function (r) { return r.state !== 'EMPTY' && r.state !== 'NOT_SUPPORTED'; });
    return { ready: l.filter(D.isReady).length, of: l.length };
  };
  // the four states for the year map; "none" = no paper or no answer yet
  D.mapState = function (id) {
    var r = D.guideField(id), one = r.field.terms.length === 1 && r.field.terms[0][1].charAt(1) !== ':', mine = !!r.field.mine;
    if (r.state === 'EMPTY' || r.state === 'NOT_SUPPORTED') return 'none';
    if (D.isReady(r)) return one || mine || D.confirmed[id] ? 'checked' : 'calculated';
    if (r.questions.length && r.s === null) return 'none';
    var st = r.open.map(function (v) { return D.values[v].state; });
    return st.indexOf('unclear') >= 0 ? 'unclear' : one && st[0] === 'machine' ? 'machine' : 'calculated';
  };
  // one square per own line of the form (lines that only repeat another line are left out)
  D.map = function () {
    return D.guide.filter(function (x) { return !x.ref; }).map(function (x) { return { id: x.id, label: x.de, en: x.en, state: D.mapState(x.id), href: '#p12/' + x.id }; });
  };
  D.mapCount = function () { var c = { checked: 0, calculated: 0, machine: 0, unclear: 0, none: 0 }; D.map().forEach(function (m) { c[m.state]++; }); return c; };
  D.answer = function (key, a, amount) { D.own[key].a = a; if (amount !== undefined) D.own[key].amount = amount; };

  /* ---------- years, filing, frozen copy ---------- */
  D.years = [
    { year: 1970, support: 'Full', filing: 'DRAFT', filedOn: null },
    { year: 1969, support: 'Full', filing: 'FROZEN', filedOn: '20.01.1970', frozen: 'z1' },
    { year: 1968, support: 'Archive only', filing: null, filedOn: null }
  ];
  D.yearInfo = function (y) {
    var i = D.years.filter(function (x) { return x.year === y; })[0], p = D.papersHere(y);
    return Object.assign({}, i, { docs: D.docsOf(y).length, toCheck: D.toCheck(y), missing: i.support === 'Full' ? p.missing : null, here: p.here, of: p.of, duplicates: D.openDuplicates(y) });
  };
  D.frozen = {
    id: 'z1', year: 1969, filedOn: '20.01.1970', frozenAt: '20.01.1970, 10:15', receipt: 'd17', filedDoc: 'd16', decision: 'd18', pack: 'TEST-pack 1969.1',
    fields: [
      { sec: 'Einkünfte', no: '1.1', de: 'Haupterwerb Person 1', en: 'Main job, person 1', amount: 3, doc: 'd14', source: 's4', page: 1 },
      { sec: 'Einkünfte', no: '1.1', de: 'Haupterwerb Person 2', en: 'Main job, person 2', amount: 3, doc: 'd15', source: 's4', page: 1 },
      { sec: 'Einkünfte', no: '4.1', de: 'Wertschriftenertrag', en: 'Income from securities', amount: 1, doc: 'd19', source: 's4', page: 2 },
      { sec: 'Einkünfte', no: '7', de: 'Total der Einkünfte', en: 'Total income', amount: 7, total: true, sum: '0.03 + 0.03 + 0.01', source: 's4', page: 1 },
      { sec: 'Abzüge', no: '', de: 'Schuldzinsen', en: 'Interest on debts', amount: 1, doc: 'd25', source: 's4', page: 1 },
      { sec: 'Abzüge', no: '', de: 'Beiträge Säule 3a', en: 'Pillar 3a', amount: 1, doc: 'd21', source: 's4', page: 1 },
      { sec: 'Abzüge', no: '', de: 'Versicherungsprämien', en: 'Insurance premiums', amount: 2, doc: 'd22', source: 's4', page: 2 },
      { sec: 'Abzüge', no: '', de: 'Aus- und Weiterbildungskosten', en: 'Training costs', amount: 1, doc: 'd26', source: 's4', page: 2 },
      { sec: 'Abzüge', no: '', de: 'Kinderbetreuung', en: 'Childcare', amount: 1, doc: 'd20', source: 's4', page: 3 },
      { sec: 'Abzüge', no: '', de: 'Total der Abzüge', en: 'Total deductions', amount: 6, total: true, sum: '0.01 + 0.01 + 0.02 + 0.01 + 0.01', source: 's4', page: 1 },
      { sec: 'Einkommen', no: '', de: 'Nettoeinkommen', en: 'Net income', amount: 1, total: true, sum: '0.07 - 0.06', source: 's4', page: 1 },
      { sec: 'Einkommen', no: '', de: 'Gemeinnützige Zuwendungen', en: 'Donations', amount: 1, doc: 'd24', source: 's4', page: 1 },
      { sec: 'Einkommen', no: '', de: 'Steuerbares Einkommen', en: 'Taxable income', amount: 0, total: true, sum: '0.01 - 0.01', source: 's4', page: 1 },
      { sec: 'Vermögen', no: '', de: 'Wertschriften und Guthaben', en: 'Securities and accounts', amount: 4, doc: 'd19', source: 's4', page: 2 },
      { sec: 'Vermögen', no: '', de: 'Schulden', en: 'Debts', amount: 4, doc: 'd25', source: 's4', page: 2 },
      { sec: 'Vermögen', no: '', de: 'Reinvermögen', en: 'Net assets', amount: 0, total: true, sum: '0.04 - 0.04', source: 's4', page: 2 }
    ],
    // amounts of the filed paper that differ from the copy: none in the normal state, one in the state "differs"
    differs: [{ de: 'Total der Abzüge', copy: 6, paper: 5 }]
  };
  D.attachments = [
    { id: 'a1', de: 'Lohnausweise', en: 'Salary certificates', need: true, docs: ['d01', 'd02'] },
    { id: 'a2', de: 'eSteuerauszug', en: 'E-statement of the bank', need: true, docs: ['d03'], note: 'This is the import file.' },
    { id: 'a3', de: 'Bescheinigung Säule 3a', en: 'Pillar 3a certificate', need: true, docs: ['d05'] },
    { id: 'a4', de: 'Schuldenverzeichnis, Belege', en: 'Debt statement', need: true, docs: ['d11'] },
    { id: 'a5', de: 'Prämienübersicht Person 2', en: 'Premiums of person 2', need: true, docs: [] },
    { id: 'a6', de: 'Andere Bankbelege', en: 'Other bank papers', need: false, docs: ['d04'] },
    { id: 'a7', de: 'Spendenbestätigung', en: 'Donation receipt', need: false, docs: ['d10'] }
  ];
  D.attachmentLists = [
    { id: 'l1', de: 'Aufstellung Kinderbetreuung', en: 'List of childcare costs', rows: [{ date: '31.03.1970', to: 'TEST Daycare', amount: 2, doc: 'd07' }] },
    { id: 'l2', de: 'Aufstellung Krankheitskosten', en: 'List of health costs', rows: [{ date: '02.03.1970', to: 'TEST Dentist', amount: 1, doc: 'd08' }, { date: '29.03.1970', to: 'TEST Insurer', amount: 1, doc: 'd09' }] }
  ];
  // findings that the app itself makes, not the AI
  D.findings = [
    { id: 'f1', kind: 'Missing paper', text: 'Health insurance premiums of TEST Person 2: there was one in 1969.', href: '#p11', link: 'Open the checklist' },
    { id: 'f2', kind: 'Missing paper', text: 'Training invoice of TEST Person 2: there was one in 1969.', href: '#p11', link: 'Open the checklist' },
    { id: 'f3', kind: 'Large change', text: 'Childcare costs went from CHF 0.01 to CHF 0.02. The new amount is not checked.', href: '#p06/d07', link: 'Check the paper' },
    { id: 'f4', kind: 'Possible deduction', text: 'Does TEST Person 1 have costs for the way to work? No answer yet.', href: '#p12/job1', link: 'Answer the question' }
  ];

  /* ---------- analyst ---------- */
  D.providers = [
    { id: 'pr1', name: 'TEST AI Provider', model: 'TEST-model', country: 'TEST Country', storage: 'TEST Country', retention: 'not stored', terms: 'https://example.invalid/terms', checked: '01.01.1970' },
    { id: 'pr2', name: 'TEST AI Provider 2', model: 'TEST-model-2', country: 'TEST Country 2', storage: 'TEST Country 2', retention: '30 days', terms: 'https://example.invalid/terms-2', checked: '01.01.1970' }
  ];
  D.consents = [
    { id: 'READ_UPLOADS', purpose: 'Read uploads', provider: 'pr1', state: 'ACTIVE', version: 1, given: '10.01.1970', back: null },
    { id: 'ANALYST', purpose: 'Analyst', provider: 'pr1', state: 'ACTIVE', version: 1, given: '15.01.1970', back: null },
    { id: 'ANALYST_OLD', purpose: 'Analyst', provider: 'pr2', state: 'WITHDRAWN', version: 1, given: '10.01.1970', back: '15.01.1970' }
  ];
  D.runs = [
    { id: 'r1', kind: 'question', q: 'Where do the childcare costs go, and how much do my papers show?', year: 1970, at: '01.04.1970, 13:20', state: 'ANSWERED', cost: 1, docs: ['d07', 'd20'], minutes: 2 },
    { id: 'r2', kind: 'year', q: 'Year analysis 1970', year: 1970, at: '31.03.1970, 18:10', state: 'ANSWERED', cost: 2, docs: ['d01', 'd02', 'd03', 'd07', 'd16'], minutes: 6 },
    { id: 'r3', kind: 'question', q: 'Does the TEST subsidy count as income?', year: 1970, at: '30.03.1970, 20:02', state: 'UNKNOWN', cost: 0, docs: ['d06'], minutes: 3 },
    { id: 'r4', kind: 'question', q: 'Is the dental bill already in the overview of the insurer?', year: 1970, at: '30.03.1970, 19:40', state: 'REFUSED', reason: 'SOURCE', cost: 1, docs: ['d08', 'd09'], minutes: 2 },
    { id: 'r5', kind: 'question', q: 'Which papers are missing for 1970?', year: 1970, at: '29.03.1970, 08:15', state: 'FAILED', code: 'ai_provider_unavailable', cost: 0, docs: ['d16'], minutes: 1 },
    { id: 'r6', kind: 'question', q: 'What changed in my insurance premiums since 1969?', year: 1970, at: '01.04.1970, 14:01', state: 'RUNNING', cost: null, docs: ['d06', 'd22', 'd23'], minutes: 4 },
    { id: 'r7', kind: 'question', q: 'TEST question that was stopped', year: 1969, at: '28.03.1970, 12:00', state: 'CANCELLED', cost: 0, docs: ['d16'], minutes: 1 }
  ];
  D.run = {}; D.runs.forEach(function (r) { D.run[r.id] = r; });
  D.runStates = { ANSWERED: 'Answered', UNKNOWN: 'I do not know', REFUSED: 'Blocked by the app', FAILED: 'Failed', RUNNING: 'Works', CANCELLED: 'Stopped' };
  // statement types: rule | amount | explain | unknown. cite: number in D.citations of the run
  D.answers = {
    r1: {
      statements: [
        { type: 'rule', text: 'TEST rule: the costs for childcare belong in the field “Kinderbetreuung”.', cite: [1] },
        { type: 'amount', text: 'Childcare costs 1970, TEST Daycare', value: 'd07.costs', cite: [2] },
        { type: 'amount', text: 'Childcare costs 1969, TEST Daycare', value: 'd20.costs', cite: [3] },
        { type: 'explain', text: 'The amount of 1970 is higher than the amount of 1969. The statement of 1970 does not show a separate part for meals.' },
        { type: 'unknown', text: 'I do not know if the amount of 1970 includes meals. No paper that you approved says it.' }
      ],
      citations: [
        { n: 1, kind: 'source', source: 's1', page: 3, quote: 'TEST-Text: Betreuungskosten gehören in das Feld «Kinderbetreuung».', explain: 'TEST explanation: childcare has its own field.' },
        { n: 2, kind: 'value', value: 'd07.costs' }, { n: 3, kind: 'value', value: 'd20.costs' }
      ],
      proposals: [
        { id: 'q1', kind: 'value', value: 'd07.meals', target: 'Part for meals, TEST-Kinderbetreuung.pdf', now: null, to: 0, why: 'The paper lists only the total of the childcare costs. It has no line for meals.', state: 'open' },
        { id: 'q2', kind: 'question', target: 'New open question', nowText: '—', toText: 'Ask TEST Daycare if the total includes meals', why: 'Only the daycare can answer this.', state: 'open' }
      ]
    },
    r2: {
      findings: ['f1', 'f2', 'f3', 'f4'],
      statements: [
        { type: 'amount', text: 'Net salary of TEST Person 2 in 1970', value: 'd02.net', cite: [1] },
        { type: 'explain', text: 'Two papers of 1969 have no paper of 1970 beside them. Both belong to TEST Person 2.' },
        { type: 'rule', text: 'TEST rule: the cost of the transport pass belongs in the form “Berufsauslagen”.', cite: [2] },
        { type: 'unknown', text: 'I do not know how TEST Person 1 travels to work. No paper shows it.' }
      ],
      citations: [{ n: 1, kind: 'value', value: 'd02.net' }, { n: 2, kind: 'source', source: 's2', page: 1, quote: 'TEST-Text: Die Kosten für das Abonnement stehen im Formular Berufsauslagen.', explain: 'TEST explanation: the pass is a job cost.' }],
      proposals: []
    }
  };
  D.checkText = 'The app checked that each quote is in the official source and that each amount comes from your values. This does not prove that the law is read correctly.';
  D.corpusRelease = 'TEST-1970.2';
  D.exampleQuestions = ['Which papers are missing for this year?', 'What changed since last year?', 'Where does the transport pass go in the form?'];
  D.budget = { limit: 9, used: D.runs.reduce(function (s, r) { return s + (r.cost || 0); }, 0), reserved: 1, month: 'April 1970', maxRun: 2, highest: 9, resets: '01.05.1970' };
  D.budget80 = Object.assign({}, D.budget, { used: 8, reserved: 0 });
  D.budgetFull = Object.assign({}, D.budget, { used: 9, reserved: 0 });
  D.approval = {
    q: D.runs[0].q, year: 1970, provider: 'pr1', max: 50,
    docs: [
      { doc: 'd07', why: 'found by your question', on: true }, { doc: 'd20', why: 'same type, year before', on: true },
      { doc: 'd13', why: 'same year, duplicate is open', on: false }, { doc: 'd28', why: 'chosen by you', on: false }
    ]
  };

  D.questions = [
    { id: 'o1', title: 'Does the total of TEST Daycare include meals?', year: 1970, from: 'Analyst', run: 'r1', date: '01.04.1970', docs: ['d07'], sources: ['s1'], state: 'open', facts: [{ at: '01.04.1970, 13:25', text: 'TEST fact: the daycare was asked by letter.' }] },
    { id: 'o2', title: 'Where is the premium overview of TEST Person 2?', year: 1970, from: 'You', date: '31.03.1970', docs: ['d23'], sources: [], state: 'open', facts: [{ at: '31.03.1970, 18:30', text: 'TEST fact: ordered from TEST Insurer.' }, { at: '01.04.1970, 09:10', text: 'TEST fact: it comes by post.' }] },
    { id: 'o3', title: 'Does the TEST subsidy count as income?', year: 1970, from: 'Analyst', run: 'r3', date: '30.03.1970', docs: ['d06'], sources: [], state: 'open', facts: [] },
    { id: 'o4', title: 'Is the pension fund amount of 1969 right?', year: 1969, from: 'You', date: '12.01.1970', docs: ['d14'], sources: ['s4'], state: 'closed', closed: '15.01.1970', facts: [{ at: '15.01.1970, 11:00', text: 'TEST fact: yes, compared with the paper.' }] }
  ];

  /* ---------- log, work, sessions, keys, export ---------- */
  D.log = [
    { at: '01.04.1970, 14:01', action: 'You started a question to the analyst', what: '', device: 'TEST computer' },
    { at: '01.04.1970, 13:59', action: 'File stored', what: 'an upload', device: 'TEST computer' },
    { at: '01.04.1970, 13:52', action: 'Document opened', what: 'a document', doc: 'd07', device: 'TEST computer' },
    { at: '01.04.1970, 13:46', action: 'Vault opened with a passkey', what: '', device: 'TEST computer' },
    { at: '01.04.1970, 13:45', action: 'Logged in', what: '', device: 'TEST computer' },
    { at: '31.03.1970, 21:15', action: 'Vault locked, 15 minutes without activity', what: '', device: 'TEST phone' },
    { at: '31.03.1970, 20:40', action: 'This key did not open the vault', what: '', device: 'TEST phone', warn: true },
    { at: '31.03.1970, 18:10', action: 'You started a year analysis', what: '', device: 'TEST computer' },
    { at: '30.03.1970, 19:41', action: 'Proposal rejected', what: 'a proposal', device: 'TEST computer' },
    { at: '20.01.1970, 10:15', action: 'Return frozen', what: 'a return', device: 'TEST computer' },
    { at: '15.01.1970, 09:02', action: 'AI consent given', what: '', device: 'TEST computer' },
    { at: '10.01.1970, 08:55', action: 'New key added', what: 'a key', device: 'TEST computer' },
    { at: '10.01.1970, 08:40', action: 'Vault made', what: '', device: 'TEST computer' }
  ];
  D.alarm = { at: '01.04.1970, 13:44', action: 'Safety alarm', what: '', device: 'App', alarm: true };
  D.jobs = [
    { id: 'j1', type: 'Question to the analyst', state: 'RUNNING', start: '01.04.1970, 14:01', mins: 4, name: 'What changed in my insurance premiums since 1969?', href: '#p17/r6' },
    { id: 'j2', type: 'Read a file', state: 'RUNNING', start: '01.04.1970, 13:58', mins: 1, name: 'TEST-Arztrechnung.jpg' },
    { id: 'j3', type: 'Read a file', state: 'QUEUED', start: null, mins: null, name: 'TEST-Weiterbildung.pdf' },
    { id: 'j4', type: 'Read a file', state: 'FAILED', code: 'file_has_password', start: '01.04.1970, 13:59', mins: 0, name: 'TEST-Passwort.pdf' },
    { id: 'j5', type: 'Read a file', state: 'DONE', start: '31.03.1970, 18:02', mins: 1, name: 'TEST-Kinderbetreuung.pdf', href: '#p06/d07' },
    { id: 'j6', type: 'Year analysis', state: 'DONE', start: '31.03.1970, 18:10', mins: 6, name: 'Year analysis 1970', href: '#p17/r2' },
    { id: 'j7', type: 'Question to the analyst', state: 'CANCELLED', start: '28.03.1970, 12:00', mins: 1, name: 'TEST question that was stopped', href: '#p17/r7' }
  ];
  D.sessions = [
    { id: 'e1', device: 'Computer, TEST browser', start: '01.04.1970, 13:46', end: '14:46', here: true },
    { id: 'e2', device: 'Phone, TEST browser', start: '01.04.1970, 13:30', end: '14:30', here: false }
  ];
  D.keys = [
    { id: 'k1', kind: 'passkey', name: 'TEST computer', made: '10.01.1970', used: '01.04.1970, 13:46', where: 'only on this device', state: 'ACTIVE' },
    { id: 'k2', kind: 'passkey', name: 'TEST phone', made: '10.01.1970', used: '31.03.1970, 20:41', where: 'synced in a cloud account', state: 'ACTIVE' },
    { id: 'k3', kind: 'recovery', name: 'Recovery key no. 1', made: '10.01.1970', used: null, where: 'on paper', state: 'ACTIVE' },
    { id: 'k4', kind: 'hardware', name: 'TEST hardware key', made: '02.02.1970', used: null, where: 'only on this key', state: 'UNTESTED' }
  ];
  D.recoveryKey = { number: 1, date: '10.01.1970', groups: ['TEST', 'TEST', 'TEST', 'TEST', 'TEST', 'TEST', 'TEST', 'TEST'], check: 'TEST' };
  D.export = { size: '0.6 MB', validUntil: '18:05', contains: ['The original files', 'The text of each page', 'All values with their state and history', 'Frozen returns', 'Questions, answers and open questions'], parts: [{ n: 1, size: '0.4 MB', state: 'started' }, { n: 2, size: '0.2 MB', state: 'not loaded' }] };
  D.closing = { date: '08.04.1970', requested: '01.04.1970' };

  /* ---------- administration: no name, no document ---------- */
  D.admin = {
    sources: D.sources.filter(function (s) { return s.state !== 'REPLACED'; }).map(function (s) { return { id: s.id, title: s.title, publisher: s.publisher, level: s.level, year: s.year, approved: s.state === 'APPROVED' ? 'Version ' + s.version : '—', drafts: s.id === 's1' ? 1 : 0, state: s.state }; }),
    missingNeeds: [{ need: 'TEST need: values of securities 1970', year: 1970 }, { need: 'TEST need: way to work 1969', year: 1969 }],
    needs: [{ need: 'TEST need: main guide', years: { 1970: true, 1969: true } }, { need: 'TEST need: childcare', years: { 1970: true, 1969: false } }, { need: 'TEST need: way to work', years: { 1970: true, 1969: false } }],
    versions: [
      { v: 3, state: 'DRAFT', year: 1970, from: '01.01.1970', to: '31.12.1970', hash: 'TEST-0000-0000-0000-0009', by: null, at: null },
      { v: 2, state: 'APPROVED', year: 1970, from: '01.01.1970', to: '31.12.1970', hash: 'TEST-0000-0000-0000-0001', by: 'TEST editor', at: '02.02.1970' },
      { v: 1, state: 'REPLACED', year: 1970, from: '01.01.1970', to: '31.12.1970', hash: 'TEST-0000-0000-0000-0005', by: 'TEST editor', at: '10.01.1970' }
    ],
    diff: [
      { d: 'same', a: 'TEST-Text: Seite 3, Abschnitt Familie.' }, { d: 'del', a: 'TEST-Text: Betreuungskosten gehören in das Feld «Übrige».' },
      { d: 'add', a: 'TEST-Text: Betreuungskosten gehören in das Feld «Kinderbetreuung».' }, { d: 'same', a: 'TEST-Text: Die Belege müssen beiliegen.' }, { d: 'add', a: 'TEST-Text: Eine Aufstellung ist nötig.' }
    ],
    approvePoints: ['The file comes from the official address.', 'The text matches the PDF. I compared at least 3 pages with tables or numbers.', 'Year, validity and jurisdiction are right.', 'The need of the pack is really covered.'],
    runners: [
      { id: 'TEST-runner-1', last: '01.04.1970, 14:04', version: 'TEST-0.0.1', signatures: '1 day', units: '2 of 4', old: false },
      { id: 'TEST-runner-2', last: '01.04.1970, 13:10', version: 'TEST-0.0.1', signatures: '9 days', units: '0 of 4', old: true }
    ],
    backup: { age: '3 hours', old: false }, openVaults: 2,
    jobTypes: [
      { type: 'READ', queued: 1, running: 1, done: 27, failed: 1 }, { type: 'SPLIT', queued: 0, running: 0, done: 2, failed: 0 },
      { type: 'QUESTION', queued: 0, running: 1, done: 3, failed: 1 }, { type: 'YEAR_ANALYSIS', queued: 0, running: 0, done: 1, failed: 0 }
    ],
    failures: [{ code: 'file_has_password', count: 1 }, { code: 'ai_provider_unavailable', count: 1 }],
    jobs: [
      { id: 'TEST-job-0001', type: 'QUESTION', state: 'RUNNING', code: '', at: '14:01', tries: 1 }, { id: 'TEST-job-0002', type: 'READ', state: 'RUNNING', code: '', at: '13:58', tries: 1 },
      { id: 'TEST-job-0003', type: 'READ', state: 'QUEUED', code: '', at: '13:59', tries: 0 }, { id: 'TEST-job-0004', type: 'READ', state: 'FAILED', code: 'file_has_password', at: '13:59', tries: 1 }
    ],
    users: [{ id: 'TEST-user-0001', storage: '4.0 MB', cost: 4 }, { id: 'TEST-user-0002', storage: '0.0 MB', cost: 0 }]
  };

  /* ---------- text of a document page, and search ---------- */
  D.pageText = function (docId, page) {
    var d = D.doc[docId], t = D.types[d.type], out = [{ t: d.issuer }, { t: 'TEST document, page ' + page + ' of ' + d.pages }, { t: t.de + (d.year ? ' ' + d.year : '') }];
    if (d.person) out.push({ t: D.persons[d.person].name });
    d.values.filter(function (v) { return v.page === page; }).forEach(function (v) { out.push({ t: (v.code ? v.code + ' ' : '') + v.de, a: v.kind === 'money' ? (v.amount === null ? '(not readable)' : D.fmt(v.amount)) : D.paperText(v.text), value: v.id }); });
    return out;
  };
  // words that are German on the paper
  D.paperText = function (t) { return { Yes: 'Ja', No: 'Nein' }[t] || t; };
  D.fold = function (s) { return String(s).toLowerCase().replace(/ä/g, 'ae').replace(/ö/g, 'oe').replace(/ü/g, 'ue'); };
  D.search = function (q) {
    var w = D.fold(q).replace(/"/g, '').split(/\s+/).filter(Boolean); if (!w.length) return [];
    var out = [];
    D.docs.forEach(function (d) {
      var hits = [];
      for (var p = 1; p <= d.pages; p++) {
        var lines = D.pageText(d.id, p), all = D.fold(lines.map(function (l) { return l.t; }).join(' '));
        if (w.every(function (x) { return all.indexOf(x) >= 0; })) {
          var best = lines.filter(function (l) { return w.some(function (x) { return D.fold(l.t).indexOf(x) >= 0; }); }).slice(0, 2);
          hits.push({ page: p, text: best.map(function (l) { return l.t + (l.a ? ' ' + l.a : ''); }).join(' … '), value: (best.filter(function (l) { return l.value; })[0] || {}).value });
        }
      }
      if (hits.length) out.push({ doc: d, hits: hits });
    });
    return out;
  };
  D.fmt = function (a) {
    if (a === null || a === undefined) return '—';
    var n = Math.abs(a), r = String(n % 100), f = String(Math.floor(n / 100)).replace(/\B(?=(\d{3})+(?!\d))/g, "'");
    return (a < 0 ? '-' : '') + f + '.' + (r.length < 2 ? '0' + r : r);
  };

  /* ---------- failure texts, specification 18.2 ---------- */
  D.failures = {
    virus_found: ['A virus was found. The file can only be deleted.', 'Delete'], file_has_password: ['The PDF has a password. Save it without a password and send it again.', 'Upload'],
    file_damaged: ['The file cannot be read. Try to open it on your computer.', 'Download original'], ocr_failed: ['The text could not be read. The original is safe.', 'Read again'],
    too_many_pages: ['The file has more than 200 pages. Cut it into smaller files.', 'Upload'], consent_missing: ['There is no consent for the AI provider.', 'Add consent'],
    ai_limit_reached: ['The monthly AI limit is reached.', 'Open AI settings'], ai_provider_unavailable: ['The AI provider does not answer.', 'Try again'],
    job_timeout: ['The work took longer than 30 minutes.', 'Try again'], answer_invalid: ['The answer of the AI was not usable.', 'Try again']
  };
  D.promises = {
    lost: 'If you lose all keys, the data is gone. We cannot help.',
    copy: 'If someone copies our database, file storage or backups, they cannot open your documents, even with our server passwords. They can see technical data, for example how many files you have, about how large they are, and when you used the app.',
    no_key: 'We store no key that opens your vault. If you lose all your keys, we cannot help.',
    session: 'Your vault is open only during your session, and for a job that you started.',
    ai: 'Text that goes to an AI provider follows the storage rules of this provider. We show them before you agree.'
  };

  /* ---------- all pages of the specification. Mock.page() takes title, route, nav, needs and states from here ---------- */
  var V = ['ready', 'empty', 'loading', 'error', 'locked'];
  function P(title, route, nav, needs, states) { return { title: title, route: route, nav: nav, needs: needs, states: states }; }
  D.pages = {
    p01: P('Welcome', '/welcome', '', 'A', ['ready', 'logged-out', 'login-ended', 'deleted', 'error']),
    p02: P('Set up your vault', '/setup', '', 'L', ['ready', 'step2', 'step3', 'step4', 'step5', 'step6', 'no-prf', 'cancelled', 'test-failed', 'continue', 'loading', 'error']),
    p03: P('Unlock', '/unlock', '', 'L', ['ready', 'recovery', 'after-recovery', 'working', 'window-closed', 'refused', 'no-prf', 'too-many', 'capacity', 'damaged']),
    p04: P('Home', '/', 'home', 'V', V.concat(['waiting', 'preparing'])),
    p05: P('Documents', '/documents', 'documents', 'V', V.concat(['upload', 'no-match', 'selected', 'waiting', 'failed', 'vault-full'])),
    p06: P('Document', '/documents/:documentId', 'documents', 'V', ['ready', 'reading', 'no-consent', 'no-values', 'all-checked', 'duplicate', 'failed', 'blocked', 'loading', 'error', 'locked', 'not-found']),
    p07: P('Split this scan', '/uploads/:uploadId/split', 'documents', 'V', ['ready', 'no-proposal', 'one-page', 'decided', 'waiting', 'loading', 'error', 'locked']),
    p08: P('Search', '/search', 'search', 'V', ['ready', 'empty', 'no-match', 'partial', 'loading', 'error', 'locked']),
    p09: P('Years', '/years', 'years', 'V', V.concat(['not-supported'])),
    p10: P('Year', '/years/:periodId', 'years', 'V', V.concat(['frozen', 'archive', 'partial'])),
    p11: P('Checklist', '/years/:periodId/checklist', 'years', 'V', ['ready', 'all-here', 'no-earlier-year', 'loading', 'error', 'locked']),
    p12: P('Fill guide', '/years/:periodId/return', 'years', 'V', ['ready', 'empty', 'all-ready', 'freeze', 'changed', 'not-supported', 'loading', 'error', 'locked']),
    p13: P('Attachments', '/years/:periodId/return/attachments', 'years', 'V', V),
    p14: P('Frozen return', '/frozen/:frozenFilingId', 'years', 'V', ['ready', 'differs', 'loading', 'error', 'locked']),
    p15: P('Compare years', '/years/compare', 'years', 'V', V),
    p16: P('Analyst', '/analyst', 'analyst', 'V', V.concat(['year', 'limit80', 'limit100', 'no-provider'])),
    p17: P('Answer', '/analyst/:runId', 'analyst', 'V', ['ready', 'year', 'running', 'unknown', 'refused', 'failed', 'cancelled', 'withdrawn', 'loading', 'error', 'locked']),
    p18: P('Open questions', '/questions', 'questions', 'V', V.concat(['closed'])),
    p19: P('Official sources', '/sources', 'sources', 'L', ['ready', 'empty', 'loading', 'error']),
    p20: P('Source', '/sources/:versionId', 'sources', 'L', ['ready', 'replaced', 'withdrawn', 'loading', 'error']),
    p21: P('Activity', '/activity', 'activity', 'L', ['ready', 'work', 'alarm', 'waiting', 'empty', 'loading', 'error']),
    p22: P('General settings', '/settings', 'settings', 'L', ['ready', 'locked-part', 'loading', 'error']),
    p23: P('Keys', '/settings/keys', 'settings', 'S', ['ready', 'too-few', 'changing', 'locked-part', 'loading', 'error']),
    p24: P('Sessions', '/settings/sessions', 'settings', 'L', ['ready', 'empty', 'loading', 'error']),
    p25: P('AI', '/settings/ai', 'settings', 'L', ['ready', 'outdated', 'no-provider', 'limit80', 'cost-unknown', 'loading', 'error']),
    p26: P('Export', '/settings/export', 'settings', 'V', ['ready', 'parts', 'planning', 'empty', 'error', 'locked']),
    p27: P('Account', '/settings/account', 'settings', 'L', ['ready', 'confirm', 'closing', 'running', 'error']),
    p28: P('Administration: sources', '/admin/corpus', 'admin', 'CE', ['ready', 'empty', 'loading', 'error']),
    p29: P('Administration: one source', '/admin/corpus/:sourceId', 'admin', 'CE', ['ready', 'first-version', 'file-missing', 'loading', 'error']),
    p30: P('Administration: operations', '/admin/operations', 'admin', 'OP', ['ready', 'loading', 'error']),
    p31: P('Privacy', '/privacy', '', 'A', ['ready']),
    p32: P('Page not found', '*', '', 'A', ['ready'])
  };
  return D;
})();
