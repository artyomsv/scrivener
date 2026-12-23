# Mock kit

Shared parts for the three versions of the mock-up. Open `demo.html` to see every part. Not product code.

## Start a version

1. Copy `tokens.css`, `kit.css`, `kit.js`, `data.js` into the version folder. Never edit the copies.
2. Copy `template.html` to `index.html`. Add one `<script>` line for each `pages-*.js` file.
3. Write `shell.css`, `shell.js` and the pages. Open `index.html` in a browser, no server needed.

```js
// shell.js: each layout returns HTML with one element that has data-slot. The page goes in there.
Mock.shell({
  app: function (ctx) { return '<a class="k-skip" href="#main">Skip to the content</a><nav>' +
    '<a data-nav="documents" href="#p05">Documents</a></nav>' + Kit.vault() + '<main id="main" tabindex="-1" data-slot></main>'; },
  public: function (ctx) { return '<main id="main" tabindex="-1" data-slot></main>'; },
  update: function (root, ctx) {}            // optional, after each page change
});

// pages-documents.js
Mock.page('p05', {                            // title, route, nav, needs and states come from D.pages.p05
  layout: 'app',                              // 'app' (default), 'public', 'bare' or your own
  render: function (ctx) {
    if (ctx.state === 'empty') return '<h1>Documents</h1>' + Kit.emptyState('No documents yet', 'Papers of earlier years help too.');
    if (ctx.state !== 'ready') return null;   // null: the kit draws a plain loading, error or not-found state
    return '<h1>Documents</h1>' + Kit.table({ /* ... */ });
  },
  mount: function (el, ctx) { return function () { /* clean up */ }; },   // optional
  onChange: function (el, ctx, change) {}     // optional, after a value was checked or corrected
});
```

- `ctx` = `{id, state, arg, page, vault, locked, data: D, kit: Kit, go}`.
- One `<h1>` on each page. It gets the focus after a page change. The kit sets `aria-current="page"` on `[data-nav]`.
- `render` returns HTML text. Escape all text: `Kit.esc(text)`, or ``Kit.h`<p>${text}</p>` `` (put HTML parts in `Kit.raw(html)`). Kit functions escape labels and texts. They do not escape arguments named `html`, `body`, `actions`, `cells`, `side`, `contentHtml`.
- The state `locked`, or a locked vault on a page with `needs: 'V'`, shows your page `p03`. You draw it once.
- `Kit.logo`, `Kit.icon` and the brand colours: only through the kit and the tokens. Orange means "a person said yes". Never use it for buttons, links, focus or decoration.

## Addresses

`#p05`, `#p05-empty` (state), `#p06/d07` (argument), `#p17-running/r6`. Unknown: P32. Error screens: `#x1` to `#x6`, ready made.
Arguments: P06 document, P07 scan, P10 to P13 year, P14 frozen copy, P17 run, P20 source, P29 source.

| Query | Effect |
|---|---|
| none | mock bar, app in a frame. If the page is shown inside another page, a small button "Mock-up: all pages" opens the bar in the page itself |
| `?app=1` | app without the bar (use it for screenshots) |
| `?theme=dark` | `light`, `dark` |
| `?w=390` | width of the frame, also `768` |
| `?vault=soon` | `open`, `soon`, `locked` (with `app=1`) |
| `?dialog=run-approval`, `?panel=upload` | open at once (with `app=1`) |

The query stands before the hash: `index.html?app=1&theme=dark#p06/d07`. The app sees the real width of its frame, so normal `@media` rules work. Kit parts use container queries and fit into narrow columns.

## What a click does

Every kit function with an options object takes these hooks. You can also write them as attributes.

| Hook | Attribute | Effect |
|---|---|---|
| `act`, `arg` | `data-act`, `data-arg` | runs an action |
| `dialog` | `data-dialog` | opens a dialog |
| `panel` | `data-panel` | opens a side panel: `upload`, `details`, `history`, `calculation` |
| `toast` | `data-toast` | shows a message |
| `href` | `href` | goes to a page |

```js
Kit.button('Delete', { kind: 'danger', dialog: 'delete-document', arg: 'd07' })
Mock.action('my-filter', function (el, arg, event, ctx) { Mock.refresh(); });   // own action
Mock.dialogDef('my-dialog', function (arg) { return { title: 'Title', body: '<p>Text</p>', actions: Kit.button('Close', { act: 'close' }) }; });
Mock.panelDef('my-panel', function (arg) { return { title: 'Title', body: '<p>Text</p>', foot: '' }; });
```

Actions that work: `check uncheck correct dismiss undismiss history show-calc activate`, `zoom turn view-page view-mode`, `cite`, `prop-show prop-accept prop-reject`, `not-needed needed`, `pick-doc peek`, `sort select-all select-row`, `fake-upload upload-remove`, `lock unlock stay logout`, `theme`, `go reload`, `copy download print` (message only), `close close-panel`.

`page` (pager) and `confirm-field` (fill guide) have no built-in effect: define them with `Mock.action`.

Dialogs: `lock-warning session-ends fresh-check recovery-check ai-consent-read ai-consent-analyst run-approval run-approval-year conflict delete-document delete-documents delete-frozen-used delete-upload delete-year delete-run delete-frozen lock-everywhere stop-all withdraw-consent leave-unsaved`.
`fresh-check` takes `export consent vault-code recovery-key lost-key delete-account unlock` as argument.

Events on `document`: `mock:change` (data changed), `mock:fresh` (key confirmed), `mock:select` (table rows), `mock:tab`.

## Runtime

| Call | Effect |
|---|---|
| `Mock.go('#p06/d07')` | go to a page |
| `Mock.refresh()` | draw the page again, scroll place stays |
| `Mock.changed()` | after you changed `D`: updates value fields and live texts |
| `Mock.toast('Saved', {icon: 'tick'})`, `Mock.toast('Not stored.', {bad: true})` | message; errors stay until closed |
| `Mock.dialog('conflict')`, `Mock.closeDialog()` | one dialog at a time |
| `Mock.panel('details', 'd07')`, `Mock.closePanel()` | goes into `[data-panel-slot]` if the page has one, else to the right edge |
| `Mock.lock()`, `Mock.unlock()`, `Mock.setVault('soon')` | vault |
| `Mock.activate('d07.costs', {focus: true})` | makes a value active, also on the paper |
| `Mock.bind('name', function (arg) { return html; })` | own live text for `Kit.bind` |

Keys: Ctrl+K search, Ctrl+Shift+L lock, Escape closes. In a value list: arrows, Enter, E, D, H. In the page image: plus, minus, 0.

## Functions

### Basics

```js
Kit.esc('<b>'); Kit.raw('<b>x</b>'); Kit.h`<p>${text}</p>`; Kit.attrs({ act: 'close', data: { x: 1 } }); Kit.plural(2, 'value')
Kit.icon('lock'); Kit.icon('lock', { label: 'Locked', size: 'l' })      // names: Kit.iconNames
Kit.logo('lockup'); Kit.logo('symbol', { mono: true }); Kit.work()       // three working squares
```

### Buttons, links, menu

```js
Kit.button('Check', { kind: 'primary', size: 's', icon: 'tick', act: 'check', arg: 'd07.costs' })   // primary secondary quiet danger
Kit.button('Replace', { off: 'New keys are being set.' })                // disabled, always with the reason
Kit.button('Saving...', { busy: true }); Kit.button('Open', { href: '#p05', block: true })
Kit.iconButton('more', 'More actions', { act: 'x' })
Kit.link('Documents', '#p05'); Kit.externalLink('TEST Wegleitung', 'https://example.invalid/', 'TEST Cantonal Office')
Kit.menu('Actions', [{ label: 'Open', icon: 'document', href: '#p06/d07' }, { label: 'Delete', dialog: 'delete-document', arg: 'd07', danger: true, line: true }], { text: true })
Kit.tooltip('Reserved', 'Cost of a run that is not finished yet.')
```

### Forms

```js
Kit.input('Issuer', { value: 'TEST Bank', hint: 'The name on the paper.', error: '', name: 'issuer' })
Kit.moneyInput('Amount', { value: 1 })                                   // Rappen
Kit.dateInput('Filing date'); Kit.yearInput('Year', { value: 1970 }); Kit.searchInput('Search', { value: 'betreuung' })
Kit.textarea('Your question', { counter: '0 of 4000' })
Kit.select('Tax year', [1970, { value: 1969, label: '1969' }], { value: 1970, act: 'pick-year' })
Kit.combo('Issuer', ['TEST Bank']); Kit.radios('Person', ['TEST Person 1', 'TEST Person 2'], { value: 'TEST Person 1', row: true })
Kit.checkbox('I understand this', { checked: true })                     // a yes: orange
Kit.checkbox('Select row', { pick: true })                               // only a choice: ink
Kit.toggle('Compact list', { checked: true })
Kit.segmented('Values', ['To check', 'All'], { value: 'All', act: 'my-filter' })
Kit.filterMenu('Year', [{ value: 1970, label: '1970', count: 13, checked: true }])
```

### Structure

```js
Kit.tabs('Parts', [{ id: 'a', label: 'All', count: 3, body: '<p>HTML</p>' }], 'a')
Kit.linkTabs('Year 1970', [{ label: 'Checklist', href: '#p11', current: true, count: 2 }])
Kit.table({ caption: 'Documents', cols: [{ label: 'Name', sort: 'asc' }, { label: 'Issuer', hide: true }, { label: 'Amount', r: true }, { label: 'Menu', end: true }],
  rows: [{ key: 'd01', name: 'TEST-Lohnausweis-P1.pdf', select: true, cells: [Kit.link('TEST', '#p06/d01'), 'TEST', Kit.money(1), ''] }], foot: ['Total', '', Kit.money(1), ''] })
Kit.pager(1, 2, 28); Kit.disclosure('Details', '<p>HTML</p>', { open: true, side: Kit.money(3) })
Kit.splitPane('<div>left</div>', '<div>right</div>', 55)                 // one column below 56rem
Kit.sidePanel('Title', '<p>Body</p>', Kit.button('Save'))                // as part of a page
```

A table turns into cards when its container is narrower than 52rem. The first column is the card title, `end` is the row menu, `hide` is left out on a phone. `phone: 'scroll'` keeps the table.

### Messages and states

```js
Kit.notice('warning', '1 value is unclear.', 'Enter the amount.', { actions: Kit.button('Open', { size: 's' }), bar: true })   // info warning danger checked
Kit.emptyState('No documents yet', 'Papers of earlier years help too.', Kit.button('Upload documents', { panel: 'upload' }))
Kit.errorPanel(); Kit.errorPanel('Title', 'What to do.'); Kit.loading('Reading TEST-Scan.jpg'); Kit.skeleton(4)
Kit.progress('Values checked', 9, 23, '9 of 23', { yes: true }); Kit.meter({ label: 'x', text: 'y', parts: [{ w: 40 }] })
Kit.costMeter(); Kit.costMeter(D.budget80); Kit.stepper(['Privacy', 'Vault code'], 2); Kit.errorScreen('x1')
```

### Data in text

```js
Kit.money(5); Kit.money(null); Kit.text(null); Kit.date('01.01.1970'); Kit.person('p1'); Kit.typeName('salary')   // null: a dash
Kit.tag('Closed'); Kit.machineMark('ai'); Kit.mark('Kinderbetreuung', 'betreuung')
Kit.docState(D.doc.d07); Kit.docTitle(D.doc.d07); Kit.dot('machine'); Kit.valueState('machine')
Kit.fieldState(D.guideField('care'))
Kit.bind('to-check', 1970)                                               // follows the data by itself
```

Live texts: `to-check to-check-text doc-progress doc-state papers-here guide-ready section-total section-open value-state value-state-long value calc questions-open map legend`. Sections: `Kit.bind('section-total', '1970:income_work')`.

### Values

```js
Kit.valueList('d07', { filter: 'open', compact: true })                  // fields with actions and keys
Kit.valueItem('d07.costs'); Kit.valueField('d07.costs', { active: true, dense: true }); Kit.valueActions('d07.costs')
Kit.fieldBox({ label: 'Kinderbetreuung', sub: 'Childcare', lang: 'de', state: 'checked', contentHtml: Kit.money(2), n: 1, srcHref: '#p06/d07' })
Kit.bind('calc', 'd01.net', 'div'); Kit.calculation(Kit.valueSteps('d01.net'), 5); Kit.valueHistory('d01.gross'); Kit.keysHint()
Kit.yearMap(D.map(), { cols: 6 }); Kit.legend(D.mapCount(), { row: true })
```

The four states: `machine` dots, `calculated` lines, `unclear` dashed with a question mark, `checked` solid orange with a tick. The map has a fifth: `none`.

### Papers

```js
Kit.pageViewer('d07', { page: 1, active: 'd07.costs' })                  // give the container a height
Kit.paper('d07', { page: 1, marks: false }); Kit.thumb({ title: 'Lohnausweis', issuer: 'TEST Employer A', n: 1 }); Kit.pageText('d07', 1)
```

A value list and a viewer of the same document on one page work together: click, focus and page change.

### Upload and work

```js
Kit.uploadPanel(); Kit.uploadPanel({ full: true }); Kit.fileDrop({ off: 'Your vault is full.' })
Kit.uploadRows(D.uploads); Kit.uploadRow(D.uploadBlocked); Kit.jobState('RUNNING', { mins: 4 })
```

### Analyst

```js
Kit.statements(D.answers.r1.statements); Kit.cite(1); Kit.citationCard(D.answers.r1.citations[0]); Kit.proposal(D.answers.r1.proposals[0])
Kit.consentCard(['d07', 'd20']); Kit.providerFacts('pr1'); Kit.documentPicker(D.approval.docs)
Kit.runProgress('running', 4, 3); Kit.runSteps([{ state: 'done', text: 'Started' }]); Kit.finding(D.findings[0])
```

### Vault, checklist, keys, admin

```js
Kit.vault(); Kit.vault({ look: 'stack' }); Kit.vault({ look: 'chip' })   // full width, narrow column, small with menu
Kit.checklistRow(D.checklistItems[1970][0]); Kit.recoverySheet(); Kit.recoveryInput({ error: 3 })
Kit.codeInput(); Kit.codeInput({ mode: 'new' }); Kit.codeInput({ error: Kit.codeText.mistake }); Kit.codeSheet(); Kit.readCode('TEST'); Kit.diff(D.admin.diff)
```

## Data

`D` is one TEST household with two tax years. Read it, do not type numbers into pages. Amounts are whole Rappen, `null` is "not known". All sums and counts come from functions, so they change when a value is checked.

| What | Where |
|---|---|
| Documents, values | `D.docs`, `D.doc.d07`, `D.values['d07.costs']`, `D.docsOf(1970)`, `D.docsToCheck(1970)`, `D.toCheck(1970)`, `D.nextDoc('d07')` |
| Types, persons | `D.types`, `D.persons` |
| Year | `D.years`, `D.yearInfo(1970)`, `D.overview(1970)`, `D.section(1970, 'income_work')`, `D.compare([1969, 1970])`, `D.papersHere(1970)`, `D.checklist(1970)`, `D.checklistItems[1970]` |
| Fill guide | `D.guideSections`, `D.guideOf(sec)`, `D.guideField('care')`, `D.guideCount()`, `D.answer(key, answer, amount)`, `D.map()`, `D.confirmed` |
| Attachments, frozen | `D.attachments`, `D.attachmentLists`, `D.frozen` |
| Upload, scan | `D.uploads`, `D.uploadList`, `D.uploadBlocked`, `D.uploadLimits`, `D.split`, `D.splitGroups(cuts)` |
| Search | `D.search('betreuung')` |
| Analyst | `D.runs`, `D.answers`, `D.approval`, `D.budget`, `D.providers`, `D.consents`, `D.findings`, `D.exampleQuestions` |
| Questions, sources | `D.questions`, `D.sources`, `D.sourceText('s1', 3)`, `D.corpusRelease` |
| Activity, settings | `D.log`, `D.alarm`, `D.jobs`, `D.sessions`, `D.keys`, `D.recoveryKey`, `D.vaultCode`, `D.export`, `D.closing`, `D.user` |
| Administration, privacy | `D.admin`, `D.promises` |

Changes stay until the page is loaded again. New text and data in a version: TEST names, CHF 0.00 to 0.09, dates in 1970.

## CSS helpers

`k-sm k-lg k-muted k-b k-r k-nb k-narrow k-fig` (large figure) `k-mono k-sr k-row k-stack k-text k-surface k-card k-sunken k-skip k-meta`. On an element with its own background set also `--ground` to that colour: the notch of the source square and the tick use it.
