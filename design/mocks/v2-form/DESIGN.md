# Version 2: The Form

Mock-up only. Read this file and `KIT.md` in the kit folder before you make a page.

## Concept

The tax year is the app. The home (P04) is one large map of the return: every field is a place, and it fills
with orange when a person says yes. There is no side navigation and no dashboard. Everything else is opened
from a field and leads back to the form.

1. **The year is the biggest thing on the page.** Then the map. Then nothing competes.
2. **A page knows its place.** The strip under the top bar shows a small picture of the form with the fields
   that this page is about, and the way back. Tell it with `locate`.
3. **Depth in two steps.** Click a field: the field sheet opens over the form, with the paper beside it. Click
   again: a full page. Never a third layer.
4. **Asymmetry and white space.** Big type at the left, a narrow column at the right (7 to 5, or 3 to 9). Leave
   the rest empty. Do not fill it with tiles.

## Files and prefixes

| File | Holds | Class prefix |
|---|---|---|
| `shell.js`, `shell.css` | shell, form map, field sheet, index, templates | `f-` `fm-` `fs-` `fq-` `ix` |
| `pages-core.js`, `pages-core.css` | P03 P04 P06 P10 P12 P17 | `u-` `h-` `d-` `y-` `g-` `a-` |
| `pages-a.*` | pages of builder a | `pa-` |
| `pages-b.*` | pages of builder b | `pb-` |

Never edit `tokens.css`, `kit.css`, `kit.js`, `data.js`. Do not change the shell for one page: put the rule in
your own CSS file. Actions, panels and dialogs of a page also start with your prefix (`pa-sort`).

## Shell

- Top bar: logo, year switch, search, Documents, Ask, Index, vault state, Lock now. Phone: year, vault and lock
  at the top, five targets at the bottom. Locked vault: only the pages that work without it. `layout: 'public'`:
  logo and Privacy.
- **Index** (`data-panel="index"`) lists every page. A page that is not in the top bar is found there.
- P10 to P13 get the tabs of the year in the strip by themselves. Do not draw them again.

## Templates (inside `render`)

The page container has the padding and puts `--space-7` between its children. Return the children only.

| Template | Use |
|---|---|
| `Form.head({title, sub, lead, figure, figureText, actions, lang})` | head: giant title left, one giant figure right |
| `Form.band(title, body, {help, id, lang})` | one topic: title in 3 columns, content in 9, black line on top |
| `<div class="f-pair">A B</div>` | 7 to 5; add `f-stick` to B when it must stay in view |
| `<div class="f-narrow">` | one form or one text, 42rem |
| `<ul class="f-plain f-rows"><li>` | simple rows with a line between them |
| `<div class="f-bleed">` | from edge to edge |
| `f-lead`, `f-sub`, `f-actions`, `f-tall` | lead text, German name, button row, full height |

`body`, `lead`, `actions` and `help` take HTML: escape data with `Kit.esc`. Below 1023 px all templates become one
column. List page: head, filter row, then `Kit.table` straight on the ground. Settings page: one band for each
topic. Task page (login, setup, key): `f-narrow`, or the black slab of P03 if it is about the vault.

## Page options (added to the kit options)

```js
Mock.page('p11', {
  locate: function (ctx) { return { fields: ['prem_paid', 'edu'], text: '2 papers are missing' }; }, // false: no picture; P22 to P28 and P30 then show only the way back
  bar: function (ctx) { return ctx.state === 'partial' ? Kit.notice('info', 'Title', 'Text', { bar: true }) : ''; },
  render: function (ctx) {
    if (ctx.state !== 'ready') return null;          // or your own state
    return Form.head({ title: 'Checklist', figure: '2', figureText: 'papers are missing' }) +
      Form.band('Income', '<ul class="f-plain f-rows">...</ul>', { help: 'One line of help.' });
  }
});
```

With `fields` the strip shows only these fields, with buttons for up to 3. Without it: the whole form and its count.

## Form helpers

| Call | Gives |
|---|---|
| `Form.cell(id, {as, act, size, place, notes})` | one field. Outside of the map always `place: false`; size 1 row, 2 tall, 3 huge |
| `Form.map({ghost, open})`, `Form.mini([ids])`, `Form.legend()` | large map, small picture, legend with filter |
| `data-act="field" data-arg="care"` | opens the field sheet from everywhere |
| `Form.fieldsOfDoc('d07')`, `Form.fieldsOfDocs([])`, `Form.fieldsOfSource('s1')` | which fields a thing belongs to |
| `Form.papersOf`, `Form.questionsOf`, `Form.missing(id)`, `Form.openQuestions(id)` | what a field still needs |
| `Form.question(key)`, `Form.sourceRow(id)`, `Form.values(id)` | question, official source, values with their actions |
| `Form.yearHref(1969)`, `Form.yearOf(ctx)` | address and year of a page |
| `Form.invalid(input, 'Write a name.')` | border, sign and words under an empty or wrong input; focus goes there |
| `Form.hit` | the search hit that P08 hands to P06: page, place, next and previous hit |

Cells, small pictures and all `Kit.bind` texts follow the data by themselves after `Mock.changed()`.

## Panels

A panel opens at the right. Its body can start with an element that has `data-wide` (74rem, two parts),
`data-wide data-single` (40rem) or `data-full` (whole width). Never use `data-panel-slot` in this version.
Use a panel for a short task that belongs to what is behind it, a page for all other things.

## Rules

- **Orange means "a person said yes".** Not for buttons, links, focus, selection, "done" or "ready". A machine step
  that is finished is black with a tick. Text on orange is black (`--brand-on-slab-open`).
- Dots: read by machine. Lines: calculated. Dashed violet: unclear. Plain `--color-sunken`: nothing yet. The word of the
  state is always visible.
- **No source, no square.** The black notch means "this has a source". It takes its gap colour from `--ground`:
  set `--ground` wherever you set a background. No orange field on `--color-sunken`.
- Selected or active: black (a thick outline, or a black fill). Focus: only the ring of the kit.
- Only tokens for colour, type, space and motion. No radius, no shadow, no gradient, no effect on page load.
- Widths of Archivo: 78 % for dense German labels, 100 % for text, 112 % for giant figures. Nothing between.
- One giant thing for each page: a title or a figure. Reading text never below `--text-sm`. Sentence case.
- One primary button for each view. A button that is off says why (`off: 'reason'`).
- German field and paper names carry `lang="de"`, with the English name below, smaller.
- `CHF` always stands before an amount (`Kit.money`). Only TEST data, CHF 0.00 to 0.09, dates in 1970 or before.

## Phone

The map becomes a stack of groups; one group is open at a time. Sheets and panels take the whole width. Targets
are 44 px. The bottom bar is 4rem high: a sticky row of your own stands above it (`bottom: 4rem`).
Breakpoints: 1279 (map only), 1180, 1023, 639, 359. Check 1440, 1024, 768, 390 and 320 px, light and dark.

## Check a page

`index.html?app=1&theme=dark#p11-empty`. Look at all states, use Tab, Enter and Escape, confirm a value and look at the
strip. No sideways scroll, one `h1`, no error in the console.
