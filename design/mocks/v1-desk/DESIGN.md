# Version 1: The Desk

A professional workplace for a person who works through many papers on a laptop. The navigation stays on the left. A list, the paper and its values stand side by side. Shortcuts are visible. Nothing important is more than one click away.

What makes it different: the Form version shows the year as a map, the Guide version shows one step at a time. The Desk shows **several things at once** and lets the person choose the order.

## Files

| File | Content | Class and action prefix |
|---|---|---|
| `kit.*`, `data.js`, `tokens.css` | copies of `../kit`, never edit | `k-` |
| `shell.js`, `shell.css` | frame, navigation, panes, `Desk.*` | `v1-` |
| `pages-core.js`, `pages-core.css` | P03, P04, P06, P10, P12, P17 | `c-` |
| `pages-a.js`, `pages-a.css` | first builder | `a-` |
| `pages-b.js`, `pages-b.css` | second builder | `b-` |

Use your prefix for classes, `Mock.action`, `Mock.bind`, `Mock.panelDef` and `Mock.dialogDef`. Wrap your file in `(function () { ... })();`.

## Frame

- **64rem and wider**: navigation 15rem with the year sub-links, orange vault slab at its foot, keyboard line at the bottom. The window does not scroll, only the panes do.
- **40 to 64rem**: icon rail 6rem with words, vault and lock at its foot, no keyboard line.
- **Below 40rem**: top bar with the vault, bottom bar Home, Documents, Years, Ask, More. The page scrolls.
- **Lower than 32rem** (a phone on its side): the page scrolls.
- **Locked**: the work area turns black with P03. The navigation keeps only pages that need no vault.

Panes react to the width of the work area (container `desk`), not of the window: from 62rem three panes, from 44rem two (the list goes behind a back button), below that one pane at a time. Two parts measure their own box, because the pane around them changes its width: the upload rows (container `ups`) and the statements of an answer (container `ans`).

## Templates

**A. Panes** for lists with details, and for work with a paper.

```js
Mock.page('p18', {
  keys: [['↑ ↓', 'Move'], ['Enter', 'Open']],          // the keyboard line, only keys that work
  render: function (ctx) {
    if (ctx.state === 'loading') return Desk.loading({ id: 'p18', title: 'Questions', main: 'Open', side: 'Question' });
    return Desk.page({
      notice: Kit.notice('info', 'Title.', 'Text.', { bar: true }),   // optional, full width above the head
      head: { title: 'Questions', sub: 'One line', actions: Kit.button('Add', { size: 's' }) },
      body: Desk.panes({
        id: 'p18', a: 16, c: 25, show: 'main',         // a, c: width of list and side in rem
        list: { title: 'Filter', flush: true, body: Desk.rows([...]) },
        main: { title: 'Open', count: 3, body: '...', foot: '...', back: 'list', backLabel: 'All' },
        side: { title: 'Question', body: '...', back: 'main', backLabel: 'Back' }
      }),
      foot: '...'                                       // optional bar below all panes
    });
  }
});
```

- `list` and `side` are optional. `show` is the pane that a phone shows first. `stack: true` puts main and side under each other on a phone (P06).
- Pane options: `title` or `label`, `count`, `tools`, `fixed` (does not scroll), `body`, `foot`, `flush` (no padding: rows, tables, viewer), `key` (remembers the scroll place), `close`.
- Open a pane from your own action: `Desk.show('p18', 'side')`, then `Mock.refresh()`. If the choice belongs in the address: `Desk.select('q2', 'side')`. `Desk.visible('side')` says if a pane is on the screen.

**B. Sheet** for pages without a second part.
`Desk.page({ head, body: Desk.sheet(html, { narrow: true }) })`. `narrow` is 46rem, for forms and empty states. Inside: `Desk.block({ title, count, link, body })` gives a heading over an ink line and a white field. `<div class="v1-cols">` with two `<div>` gives 7 to 5 columns, `v1-cols-even` equal ones. `v1-pad` gives a block padding.

**C. Year pages** (P10 to P13). `head: Desk.yearHead(year, 'p11', { note, actions, more })`, with `Desk.yearOf(ctx)` for the year. It draws the state and the four tabs.

**D. Settings and administration**. `list: Desk.settingsList('p23')` for P22 to P27, `list: Desk.adminList('p28')` for P28 to P30, the content in `main`. On a phone `show: 'main'` with `back: 'list'`. The list pane is named "Topics".

**E. Public** (P01, P02, P31). `layout: 'public'`: logo, Privacy, language, no navigation.

Small parts: `Desk.rows([{ title, sub, lang, icon, side, href, act, arg, dialog, current, key } or { group }], { label })`, `Desk.facts([[name, html]])`, `Desk.skeleton(n, rem)`, `Desk.kbd('Enter')`, `Desk.narrow()`.

## Rules

1. **Orange means "a person said yes"**: checked values, a given approval, the open vault. Never a button, link, selection, focus or count. A paper without values shows 0, not an orange mark.
2. **Selection is black**: the current navigation entry is solid ink. A selected row has a 2px ink outline and changes to the other pane colour.
3. **Pane colours carry the order**: list and side `--color-bg`, main `--color-surface`, behind a paper `--color-sunken`. No shadows, no round corners, no cards inside cards.
4. **One filled button** in a view. All others have an outline (`secondary`) or an underline (`quiet`). A page where the work happens in rows needs none.
5. **Lines**: 2px ink between parts, 1px `--color-line` between rows.
6. **Numbers** right aligned through `Kit.money`. Missing is `—`, never 0.00. State always as sign and word: `Kit.valueState`, `Kit.tag`, `Kit.dot`.
7. **Type**: head 2xl (long names xl), pane titles lg, rows base, second lines sm in `--color-ink-muted`. Nothing below `--text-sm`. German form names first with `lang="de"`, English below. In narrow panes use `font-stretch: var(--brand-width-narrow)`, not smaller letters.
8. **Dense, but touchable**: rows 48px, on touch every target 44px.
9. **Keys**: show only keys that work. Rows from `Desk.rows` and table rows with a `[data-row]` button inside a `[data-rows]` part get the arrow keys. A `tr[data-click]` opens on a click anywhere. `keys` may also be a function `(ctx) => [...]`. The line shows the keys of a page only when panes are on the screen; without them it shows only search and lock.
10. **Copy**: sentence case, short, the button says what happens. An error says what is not affected and what to do.

## States

- `loading`: `Desk.loading({ id, head or title, a, c, list, main, side })`, same panes in grey. Only name the panes that the page has.
- `empty`: a narrow sheet with `Kit.emptyState`. The frame hides all counts by itself, also while a page loads. A count of 0 never shows in the navigation.
- `error`: `Kit.errorPanel` in the pane that failed. The other panes stay.
- `locked`: nothing to do, P03 comes by itself for pages with `needs: 'V'`.
- `return null`: the plain state of the kit. Use it only when a page has nothing of its own to say.

## Before you finish a page

- Every state in `D.pages.pNN.states` is drawn. Every button does something: goes, opens, changes or says it with a toast.
- Look at 1440, 1024, 768, 390 and 320 px, light and dark: `index.html?app=1&theme=dark#p18-empty`, phone frame `?w=390`.
- No sideways scroll of the page. A wide table loses columns in a container query, or its rows turn into two lines (see `.c-led`).
- One `h1`, `h2` for panes and blocks. Focus is visible. After an action the focus stays near the thing that changed.
- TEST names, amounts CHF 0.00 to 0.09, dates in 1970. No tax rule, no real office, no promise about security.
- No colour value in your CSS, only tokens.

## Good models

List and details: P17. Table with details: P10. Paper with values: P06. Dense form with a foot bar: P12. Sheet with blocks: P04. Dark full area (`data-theme="dark"` on the part): P03.
