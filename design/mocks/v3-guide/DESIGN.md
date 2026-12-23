# Version 3, The Guide

One thing at a time. The app says what is next and leads the user through a queue. One question or one value is on the
screen, in large type, with its proof beside it and one main action at the bottom. The rest is one step away in the
overview menu. It is made for a person who does this once a year.

Mock only. Static HTML, CSS and plain scripts. All data is TEST data (`data.js`).

## The five parts of each screen

1. **Header**: logo (goes to the next step), "Overview" (all areas), progress text, vault state, "Lock now".
2. **Thread**: one block for each step. Dots, lines, dashed and orange mean the same as on a value. Black tab = you are here.
3. **Proof** (left, on a phone above): the paper, the form section, the source, or one poster. Never empty.
4. **Question** (right): a headline that asks or says one thing, one large value or choice, few quiet links.
5. **Foot** (fixed): the ask line under the proof, the dock under the question. The primary button is always at the same place.

## Files

| File | Content |
|---|---|
| `tokens.css kit.css kit.js data.js` | copies of `../kit`, never edited here |
| `shell.js shell.css` | `window.G`: queue, layout, large value, menu, ask line. Class prefix `g-` |
| `pages-core.js pages-core.css` | P03, P04, P06, P10, P12, P17. Class prefix `c-` |
| `pages-a.js pages-a.css` | builder A. Class prefix `ga-` |
| `pages-b.js pages-b.css` | builder B. Class prefix `gb-` |

## Layout: `G.page(o)`

| `kind` | Columns | Use |
|---|---|---|
| `step` (default) | 6 : 6 | one question beside its proof: P03, P06, P12, P17 |
| `wide` | 5 : 7 | one large sentence: home, empty, done |
| `room` | 4 : 8 | a list to look through: P10. Left: title and area links. Right: the list |

Below 1000 px all kinds are one column: proof on top (about one third of the height), then the question. Below 640 px the
space gets smaller. The foot stays at the bottom.

| Field | Meaning |
|---|---|
| `where`, `step` | small line above the headline: HTML, and the text of the button that opens "All steps" |
| `title` or `titleHtml`, `titleCls` | the h1. `g-h-l` = 4xl (home, large states), none = 3xl, `g-h-m` = 2xl (a long title) |
| `proof`, `proofCls`, `proofLabel` | HTML of the proof. `g-proof-poster` for a poster, `c-view` for the page viewer |
| `proofLast` | on a phone the proof comes after the question (P12) |
| `body` | content. `<p class="g-lead">` first, then the value, then `<p class="g-quiet">` with quiet links |
| `head` | only `room`: content of the left column |
| `dock` | secondary button first, primary last, in every kind (`room` puts it last by itself). `''` = no button |
| `ask` | placeholder text, `{text, docs: ['d07']}`, or `false` for no ask line |
| `before`, `below` | notice or orange line above the question; white area under the stage |
| `cls: 'g-low'` | short text stands at the bottom, near the button |

Ready states: `G.note(poster, title, bodyHtml, dock, o)`, `G.loading(title, text)`, `G.error(title)`,
`G.common(ctx)` for loading, error and not-found.

## Parts

- `G.bigValue('d07.costs')` shows a value large. After `D.check(id)` and `Mock.changed({value: id})` it fills with orange.
- `G.big({state, label, sub, word, html, n, srcAct})` for any other figure. `G.bigInput({label, value, money})` to type one.
- `G.poster('empty' | 'reading' | 'proven' | 'locked' | 'open')`. One on a page, never beside a paper.
- `G.areaNav('year' | 'years' | 'settings' | 'admin', 'p11')` links the pages of one area.
- `G.form('name', fn)` with `<form data-g-form="name">`. Do not use `data-act` on a form.
- `G.askRun(question, docIds)` opens the approval and starts a run. `G.goOn('primary')` = "Go to the next step", as a second button "Next step".
- `G.dupLine(1970)`: the notice that a paper is not counted while a duplicate is not decided. Shown where totals or lists depend on it.
- `G.last = {label, html, word, back}` and `G.lastLine()`: the last answer with "Take it back".
- Lists: `c-lines` (link rows), `c-chap` (large rows), `c-sec` (rows that open), `c-facts` (facts with a state),
  `c-pick` (large choices), `c-cmp` (compare table), `c-more` (closed details). Use them again before you make new ones.

## Rules

1. One h1, one decision, one primary button. If a page has two questions, make two screens.
2. The headline is a question or a plain sentence: "Does the paper say the same?", not "Value verification".
3. The primary button repeats the answer: "Yes, the same". Never "OK" or "Submit".
4. A long list is a `room` page. A form with more than three fields is several steps, or a side panel.
5. Orange only for something that a person said yes to, the vault that is open, and the logo. With a tick and a word.
   Never on a button, a link, a hover or a finding of the app. Never on `--color-sunken`.
6. After a yes: the field fills from left to right, then the next step comes after 1.2 seconds. Nothing else moves by itself.
7. "Not now" or "Answer later" is there for each question. Nothing is blamed, nothing counts down, except the vault.
8. A correction never changes the paper. The page image keeps what is printed.
9. No page without a way forward: the dock leads to the next step (`#p04`) if nothing else is next.
10. Upload as the main action opens the whole screen `#p05-upload`. A small "Upload" in a list row opens the side panel, so the list stays.
11. A step that the app finished is ink, not orange.
12. Tables stay tables from 38rem of container width, below that each row is a card.
13. Radius 0, lines 2px, one shadow only on papers and layers. All values from `tokens.css`.
14. Touch targets 44 px. Check 320, 390, 768, 1024, 1440 px, light and dark.

## A new page

```js
Mock.page('p18', {
  thread: function (ctx) { return null; },   // null = steps of the year, false = none, or {label, items: [...]}
  render: function (ctx) {
    if (ctx.state !== 'ready') return G.common(ctx);
    return G.page({
      kind: 'room', where: 'Help with questions', title: 'Open questions', titleCls: 'g-h-l',
      head: '<p class="g-lead">3 questions wait for an answer.</p>',
      body: '<ul class="c-chap">...</ul>',
      dock: G.goOn('primary'), ask: 'Ask about an open question'
    });
  },
  mount: function (el, ctx) { return function cleanup() {}; }
});
```

Title and state list come from `D.pages`. Give a state its own large sentence, not a small notice.
P01, P02 and P31 set `layout: 'public'` themselves: logo only, no steps. Use `ask: false` there.
Useful URLs: `index.html?app=1&theme=dark#p06/d07.costs` (no mock bar), `&menu=1` (overview open), `#p12-freeze/2` (state and step).

## Where this version differs from the page specification

- P06 asks the easy values first and the unclear ones after them.
- P06 goes on by itself after a yes. "Take it back" stays on the next screen.
- P12 shows one field at a time. The section list is the proof. Freezing is three screens, not a side panel.
- P17 shows the answer in parts. Each proposal has its own screen.
