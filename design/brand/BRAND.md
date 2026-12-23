# The Grid: brand rules for developers and agents

Source of values: `tokens.css`. Full picture: `brandbook.html`.

## 1. The idea

**Colour is earned.** An empty form field is a question. Dots fill it when a machine has read the value, lines
when the app has calculated it, solid orange when a person has checked it. The small square at the top right is the
source, at the place of a footnote number.

Two laws decide most questions:

1. **Orange is a yes from a person, and nothing else.** A checked value, an approved step, a vault that the vault code
   has opened, a ticked box. Never a button, a link, a badge, a chart colour, a decoration or "file stored".
2. **No source, no square.** The solid square at the top right appears only if there is a source to open. An empty page
   or an upload zone may show the shape, but then the square is a dashed line too.

The logo is the only exception to law 1.

## 2. Logo

| File | Use |
|---|---|
| `logo-symbol.svg` | Colour, on white or pale sky |
| `logo-lockup.svg` | Symbol and name. The name is a path: draw it again if the name changes |
| `logo-mono.svg` | One colour, uses `currentColor` |
| `favicon.svg` | 16 px drawing. The square turns white in a dark browser |

- Grid of 12 modules: source 4 by 4, gap 1, shelf 7 high. Capital letters are 7 modules high, on the same base.
- Clear space: one source square (4 modules) on each side.
- Smallest size: symbol 16 px (`favicon.svg`), 24 px (`logo-symbol.svg`); lockup 104 px or 28 mm wide.
- As a file in an `img` element, the name in `logo-lockup.svg` is always black: use it on light ground only.
- On dark ground: field `#FF7A33`, source `#FFFFFF`. In the app, draw it inline with `--brand-slab-open` and
  `--brand-source`, then it follows the theme.
- The gap is not decoration. The white source on the dark-mode orange is only 2.5:1, so the ground must separate them.
- Do not close the gap, mirror, turn, recolour, round, outline or animate it.

## 3. Colour

| Token (`--color-…`) | Light | Dark | Job |
|---|---|---|---|
| `bg` | `#D4EDF7` | `#072131` | Ground of each page |
| `surface` | `#FFFFFF` | `#0E3045` | Fields, cards, tables |
| `surface-raised` | `#FFFFFF` | `#15415C` | Dialog, source card, toast |
| `sunken` | `#BADFEE` | `#031725` | Wells, inactive tabs, "no paper yet" |
| `ink` | `#000000` | `#FFFFFF` | Text, figures |
| `ink-muted` | `#324D57` | `#ACC7DC` | Help text, state names |
| `line` | `#97C1D3` | `#2C5773` | Table rows only. Under 3:1, so never the edge of a control |
| `line-strong` | `#487384` | `#7BA3BF` | Edge of inputs and fields |
| `primary-soft` | `#BADFEE` | `#15415C` | A surface one step from the page. Never under field orange |
| `primary` / `on-primary` | `#000000` / `#FFFFFF` | `#FFFFFF` / `#000000` | Main button |
| `accent` / `on-accent` | `#E4570F` / `#000000` | `#FF7A33` / `#000000` | Field orange, see law 1 |
| `checked`, `success`, `open` | `#8F3000` | `#FFB08A` | Orange as text or small icon |
| `unclear`, `warning` | `#5A2BA6` | `#CDB2FF` | A person must decide |
| `danger` | `#AD0045` | `#FF9DB8` | Error, delete, lost data |
| `info` | `#0A45A8` | `#ADC6FF` | Neutral notice |
| `machine` | `#425A63` | `#ACC7DC` | Dots |
| `calculated`, `citation`, `locked` | `#000000` | `#FFFFFF` | Ink |
| `success-soft` | `#FFDCC9` | `#5C2508` | Notice about something that the user has checked |
| `warning-soft` | `#E8DEFF` | `#3B2370` | Notice that a person must decide |
| `danger-soft` | `#FFDBE6` | `#561530` | Notice about an error |
| `info-soft` | `#DBE6FF` | `#1D3363` | Neutral notice |
| `focus` | `#0038FF` | `#9DB8FF` | Keyboard ring |

Brand additions:

- `--brand-slab-open`, `--brand-slab-locked`, `--brand-source`, `--brand-danger-solid`, each with `--brand-on-…`
- `--brand-slab-line`: edge of the locked slab in dark mode
- `--brand-raster`, `--brand-lines`: the two patterns, as a value for `background`
- `--brand-notch`, `--brand-notch-gap`: size of the source notch
- `--brand-width-narrow`, `--brand-width-text`, `--brand-width-figure`: values for `font-stretch`

Rules:

- Text on field orange is **black** in both themes. White on it fails (3.7:1 in light).
- Never put field orange on `sunken`: it is only 2.6:1 there in light.
- A new pair needs a computed ratio: 4.5:1 for text, 3:1 for large text and parts of controls.
- Computed for this file: 49 pairs in each theme, no failure. Lowest text pair 5.1:1 (light), 5.5:1 (dark).
- Theme: light on `:root`, dark by `data-theme="dark"` or by the system. `data-theme` also works on a part of a page.

## 4. Type

- **Archivo** (variable, `wdth` 62 to 125, `wght` 100 to 900). SIL Open Font License 1.1. For everything.
- **Martian Mono**. SIL Open Font License 1.1. Only for strings that a person copies by letter: vault code, recovery key,
  hash.
  Not for labels, token names or amounts.
- Self-host both as WOFF2. No request to Google Fonts from the app.
- Weights: 400 text, 600 labels and buttons, 700 titles and figures. No other weights, no italic.
- Always `font-variant-numeric: tabular-nums`. Amounts stand right.
- Long German words: first `font-stretch: var(--brand-width-narrow)`, then 62%, then hyphens. Never a smaller size.
  Large figures use `var(--brand-width-figure)`. No other widths.
  Set `lang="de"`, so that `hyphens: auto` works.
- Titles: line height 1.02, letter spacing -0.035em, from 4xl -0.045em. Text: line height 1.5, 45 to 75 characters.
- Sentence case. No all-caps labels.
- `text-xs` (13 px) only for numbers on a page picture. Reading text is never under 15 px.

## 5. Space, grid, shape

- Module 8 px. Steps: 4, 8, 12, 16, 24, 32, 40, 48, 64, 80, 96, 128 (`--space-1` to `--space-12`).
- 12 columns from 1000 px, 8 from 640 px, 4 below. Gap 24 px, on a phone 16 px.
- On wide screens content starts at column 4. Columns 1 to 3 hold help text or stay empty. Align left, do not center.
- Radius is 0. Only a radio button is round (`--radius-full`).
- Lines of controls are 2 px. Table rows are 1 px.
- Level 1: `--shadow-1`, cards on the ground. Level 2: `--shadow-2`, menu and toast. Level 3: `--shadow-3`, dialog only.

## 6. Value field

Anatomy: state mark (48 px) | label and state word | amount | source notch. Height 76 px or more.

| State | Mark | Edge | Word EN | Word DE | Notch |
|---|---|---|---|---|---|
| Unclear | `?` | dashed, `unclear` | Unclear | Unklar | only if the place on the page is known |
| Read by machine | dots, `--brand-raster` | `line-strong` | Read by machine | Maschinell gelesen | yes |
| Calculated | lines, `--brand-lines` | `line-strong` | Calculated | Berechnet | yes, opens the calculation |
| Checked | tick | whole field is `--brand-slab-open` | Checked by you | Von Ihnen geprüft | yes |

- The state word is always visible. It is not a tooltip.
- A calculated value never turns orange alone. When all its inputs are checked, the user can confirm it. That yes makes
  it orange.
- An unclear value shows "—", never a guess and never 0.00.
- The number in the notch is the same as the number at the marked place on the document. A calculated value has no
  place on the document: its square opens the calculation.
- The notch must show the colour of the ground behind the field. Set the page variable `--ground` on each container (it
  is not in `tokens.css`), for example `--ground: var(--color-surface)`.
- The square is 28 px, its hit area is 44 px. Do not clip it.
- Year map: one square per field, with the same patterns, and always a legend with words and counts.

## 7. Other product parts

- **Citation chip:** source square with a number, 24 px, hit area 44 px. It opens the source card: title, quoted text,
  publisher, page, tax year, download date, link to the page. "The app found this text in the source" is ink, not orange.
- **Vault open:** orange slab, 15 blocks for 15 minutes, "Lock now". On small bars: open lock and minutes.
- **Vault about to lock:** from 2 minutes, white slab with a `warning` edge, buttons "Stay open" and "Lock now". Never
  only "click anywhere": keyboard users need a button.
- **Vault locked:** black slab with one main action, "Unlock". On the unlock page the field for the vault code
  stands above it.
- Timer for screen readers: speak at 5, 2 and 1 minutes only.
- **AI consent:** the title is the question with number and provider. Then the list of papers, the provider with country
  and storage, and how long the yes is valid. Buttons: "Send 2 papers" and "Do not send", of the same size.
- **Agent run:** numbered list. Step approved by the user: orange. Step finished by the app: ink with a tick. Now: ink
  frame with the work squares. Later: number. The last step is always the person.

## 8. Components

- Button: 48 px high (44 px in dense rows). One solid ink button per view. Second: white with ink edge. Third:
  underlined text. Delete: `--brand-danger-solid`. A disabled button has a visible sentence that says why.
- Input: label above, help below, 2 px edge. Error: 3 px `danger` edge, cross icon, sentence with an example.
- Upload zone: a large white field with an ink edge, "Choose files" and "Take a photo".
- Checkbox: a ticked box is a yes, so it is orange with a black tick. Radio button: a choice, so it is an ink dot.
- Notice: a soft tint, an icon in the full colour, first line bold in ink. No coloured side stripe.
- Tabs: active is solid ink, inactive is `sunken`.
- Table: ink line under the head, amounts right, state as pattern square and word. The orange square has a tick. The row
  under the pointer takes `bg`, not `primary-soft`.
- Toast: ink plate, for errors `--brand-danger-solid`. Never orange. Errors stay until the user closes them.
- Empty: dashed field with a dashed square, one sentence, one action. Loading: dots, and what runs. Error: what happened, what to do.
- Focus: 3 px `focus`, offset 3 px. On orange, ink or black slabs the ring takes `currentColor`.

## 9. Icons, pattern, motion

- Icons: 24 px grid, 2 px line, square ends, miter corners. The solid square is the data. A text label stays next to it.
  Only "checked" is completely solid.
- Pattern: dots, lines, solid, in this order of proof. One poster per page. Crop hard. The square is solid only
  when there is something in it.
- No photos of people, coins, piggy banks, shields, mountains, paper planes, gradients, glass, 3D or emoji.
- Motion: the fill runs left to right in `--motion-slow`, only as the answer to a click. Dialog and tab:
  `--motion-base`. Hover: `--motion-fast`. No entrance effects on scroll.
- Reduced motion: time tokens become 0 ms. Endless animations stop, and the text says what runs.

## 10. Voice

- Say what is true, then what to do. Short sentences, active voice, no jokes, no praise, no fear.
- A button says what happens, and the message after it uses the same verb.
- German: «Sie», Swiss spelling (ss, no ß), words of the Zurich tax form. A paper is a «Beleg», several are «Belege» or
  «Unterlagen», never «Papiere».
- Swiss numbers: dot for cents, apostrophe for thousands. Always write `CHF` before the amount.
- Fixed sentence before the first upload, in very large type:
  - EN: "If you lose all keys, the data is gone. We cannot help."
  - DE: "Wenn Sie alle Schlüssel verlieren, sind die Daten weg. Auch wir können dann nicht helfen."
- No source: "I do not know. I found no official source for this." / "Das weiss ich nicht. Ich habe dazu keine
  amtliche Quelle gefunden."

**Never claim** (architecture, section 4.2): "zero knowledge", "end-to-end encrypted", "nobody can see your data",
"certified", or that the product is official.

**Allowed:** "If our storage is stolen, nobody can read your papers. We store no key that opens your vault."

**Never look like an authority:** no Swiss cross, coat of arms, seal or federal red.

## 11. Sample data

Names start with `TEST` (`TEST-Payslip.pdf`, `TEST Bank`), amounts are `0.00` or `0.01`, dates are `1970-01-01`,
the tax year is 1970. No invented people, quotes or figures.
