# Spike 1: tests that need a person

Throwaway code for part 10, section 19.1. It is never merged. All codes and keys are test values and open nothing.

The site is the folder `site/`: plain files, no build. It works under any address, also under a subfolder. It needs HTTPS (or `localhost`), else a browser has no WebCrypto and no camera.

| Test | Pages | Task |
|---|---|---|
| 1. Save and fill in | `save.html`, `fill.html` | E01-04 |
| 2. Replace the code | `replace.html`, `replace-fill.html` | E01-05 |
| 3. Same keys as Java | `keys.html` | E01-10 |
| 4. Camera | `sheet.html`, `camera.html` | E01-08 |
| 5. Violations of the CSP | `csp.html` | E01-07, step 4 |

## For the tester

- Open the start page and follow it. After each test, tap "Copy the result".
- The site cannot see which password app you use. Write the kind of the app beside the result.
- In public records, write only the kind of device and app (part 10, section 19.4).
- Test 1 on a second device: open "Second device" on the start page and compare the mark.

## What the pages cannot do

- They are on one host. "Does the app offer the code only on the right host" needs a second address.
- The policy is the one of part 09, section 9, in a `meta` element. There `frame-ancestors` does not work and is left out. `Permissions-Policy` needs a header and is missing.
- An extension can act before the first script of the page. Chromium keeps such violations and the page shows them. The other browsers may not.
- "Filled by" is a guess from the events of the field. "Field events" shows what it is based on.
- Marks are the first 4 bytes of a hash of a code. They travel after the `#` in the address, which no server gets. The code is never in the address.

## Files from other places

- `site/lib/jsQR.js`: jsQR 1.4.0, Apache-2.0, the unchanged file `dist/jsQR.js` of the npm package. Used only where the browser has no `BarcodeDetector` for QR codes. npm publishes SHA-512 and no SHA-256: CI compares the package with the SHA-512, and `SHA256SUMS` holds our own SHA-256.
- `site/tokens.css`, `site/icon.svg`: copies from `design/brand`.
- `site/vault-code.js`: from the crypto part of this spike.
- `site/java-keys.js`: `test-java-keys.sh` makes it again with Java and compares each byte.
