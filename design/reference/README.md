# Reference design

The target for the user interface: pictures and HTML of the chosen version, [The Desk](../mocks/v1-desk/index.html) (decision D20). Each page that we build is compared with this set before it is merged. The rule is in [part 10, section 14.3](../../docs/spec/10-testing-and-quality.md#143-comparison-with-the-reference-design).

| Path | Content |
|---|---|
| `pages/<page>/<state>.html` | One page in one state, without scripts. Open it in a browser to read sizes, order and names. `ready` is the normal state |
| `pages/<page>/<state>-desktop-light.jpg` | The picture at 1280 px. The normal state also has `desktop-dark` and `phone-light` (390 px) |
| `dialogs/<name>/` | The same for each dialog. The HTML shows the dialog as a part of the page and not on a layer |
| `index.json` | All files with device, theme, width and height |

`p01` to `p32` are the pages of [part 08](../../docs/spec/08-user-interface.md). `x1` to `x6` are the error screens.

- The pictures are taller than a normal window if a page has more content, so nothing is hidden in a scroll area. `index.json` has the height.
- All data is TEST data.
- If this set and part 08 differ, part 08 decides about content, texts and states. This set decides about layout and look.
- The class names of the HTML belong to the mock-up. Do not copy them, and do not copy the code into the product.

Make the set again only after a design decision, because each new set adds about 45 MB to the repository: change `design/mocks/v1-desk`, then run `node design/reference/make.mjs`. It needs Edge or Chrome and no packages.
