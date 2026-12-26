# Spike 1: vault code and recovery key

Written on 25.12.2026 from the issues and test runs of 23.12.2026. Plan: [part 10, section 19.1](../spec/10-testing-and-quality.md#191-spike-1-vault-code-and-recovery-key).

**Question:** can a person open the vault on a phone and on a computer with a vault code from a password app, with the printed recovery key as the second way?

**Answer: yes, if the open tests by hand pass.** No stop sign was found. A password app filled in the code, and Java and three browser engines make the same keys. Two points of the pass rule have no result yet: the same code on both devices (step 3), and the keys in Safari on a real phone (step 7).

"Passed" is used only for a result that is written in an issue or in a CI log. "No result found" means: nobody wrote one down. It does not mean that the test failed.

## Results

| Step | Question | Result | Proof |
|---|---|---|---|
| 1 | A password app saves the code and fills it into an empty field | **Passed** on a computer with Chrome and on a phone with Safari, 23.12.2026. For the phone, the tester said that it passed; there is no result text | [note of the test](https://github.com/artyomsv/scrivener/issues/39#issuecomment-8008723566); the [first table of part 10](https://github.com/artyomsv/scrivener/commit/f0c5b40d049cfb3f8c5cead821f9e87ca603aac9c18a53049b66d9d882487364) names the browser of the phone |
| 1 | Pasting by hand | **Passed** on a phone with Safari, 23.12.2026. On a computer: no result found | same note |
| 2 | Other password apps, the password manager of a browser, Firefox, Android | **Not tested** | artyomsv/scrivener#40 is open |
| 3 | The app fills in the **same** code on a second device | **Not proven.** Both devices accepted a code, but nobody compared the marks | same note; artyomsv/scrivener#41 is open |
| - | A new code replaces the old one in the password app (FR-04) | **Not tested** with a real app | artyomsv/scrivener#41 is open |
| 4 | `app.localhost` and `localhost` with the local CA, and with a certificate warning | **Not tested** with a password app | artyomsv/scrivener#42 is open |
| 5 | Strict CSP and Trusted Types with the libraries | **Passed in CI** with one small change for React Aria, see below | [run](https://github.com/artyomsv/scrivener/actions/runs/51439436814/job/158952637141), artyomsv/scrivener#732 |
| 5 | The same with the browser extension of a password app | **Not tested** | artyomsv/scrivener#43 is open |
| 6 | Tink opens a value that is sealed to a pair from `DeriveKeyPair`; the RFC 9180 values pass | **Passed in CI** | [run](https://github.com/artyomsv/scrivener/actions/runs/51450969123/job/158992032769), artyomsv/scrivener#730 |
| 7 | Java and the browser make the same unlock key and public key | **Passed in CI** in Chromium, Firefox and WebKit on Linux | same run |
| 7 | The same on a real phone | **Not tested.** Safari uses another crypto library than WebKit on Linux | artyomsv/scrivener#46 is open |
| 8 | Read the recovery key from paper with a camera | **Not tested** with paper and a real camera. A program read the right text from screenshots and from a PDF page with a code of 35 mm | [run](https://github.com/artyomsv/scrivener/actions/runs/51439436814/job/158952637141); artyomsv/scrivener#44 is open |
| 8 | Type the recovery key from paper | **Not tested** by a person | no issue has a result |

## Tested devices

General words only. No device, password app or person is named here.

| Device and browser | App saves and fills | Paste by hand | Same keys as Java | The user must paste or type |
|---|---|---|---|---|
| Desktop computer with Chrome | passed, 23.12.2026 | no result found | not tested by hand | no |
| Phone with Safari | passed, told by the tester, 23.12.2026 | passed, 23.12.2026 | not tested | no |
| Phone with Chrome | no result found | no result found | not tested | not known |
| Firefox, Edge, Safari on a computer, Android | not tested | not tested | not tested | not known |

One password app was used. No row says that an app refused to fill in the code.

## Versions

| Part | Version |
|---|---|
| Machine of the CI runs | GitHub runner with Ubuntu 24.04, x86-64 |
| Java | Temurin 25.0.5.1+2 |
| Tink | 1.24.0 |
| Playwright | 1.66.1 with Chromium 161.0.8219.4, Firefox 162.0.1, WebKit 27.2 |
| Libraries of step 5 | React 19.3.1, React Aria Components 1.23.0, Lingui 6.13.0, uqr 0.1.3, lean-qr 2.7.4 |
| Browsers of the tests by hand | not written down |

## Numbers

**Same keys (step 7).** V12 of part 01 and 100 random codes. Each browser ran two times: after the first load and after a reload.

| Browser engine | Codes per run | Comparisons per run | Different |
|---|---|---|---|
| Chromium | 101 | 303 | 0 |
| Firefox | 101 | 303 | 0 |
| WebKit on Linux | 101 | 303 | 0 |

The check group refused all 1,116 codes with one changed character of V12, and one changed character in each random code. Each comparison failed with a planted wrong value.

**Tink (step 6).** V1, V3a, V3b and V3c are byte-equal, and V4 opens to the vault key. For the fixed suite, 788 values, 257 messages and 3 exports of the RFC file are right. Limit: these messages have check data, and Tink always uses empty check data. So Tink did not open them itself. It opened messages that our steps made with the keys of the file, and the other way round.

**CSP reports (step 5)** with the exact policy of part 09, section 9. One run per library and browser; the numbers are the same in all three.

| Library | Licence | Reports |
|---|---|---|
| React, with the form of the vault code | MIT | 0 |
| Lingui, two languages | MIT | 0 |
| React Aria Components | Apache-2.0 | 1: it adds a `<style>` element. With a placeholder element in the page: 0 |
| React Aria Components, WebKit that says it is an iPhone, with the placeholder | Apache-2.0 | 2: one more `<style>` for each dialog or list that opens |
| uqr 0.1.3, draws the QR code | MIT | 0 |
| lean-qr 2.7.4, draws the QR code | MIT | 0 |

Without `require-trusted-types-for`, React Aria has the same report. So Trusted Types is not the cause. Three planted faults were all heard.

**First test page.** It used the check group text of the recovery key, because the vault code had no own text yet. This does not change how an app fills in the code.

## What changes in the design

| Topic | Result |
|---|---|
| Vault code (D21) and printed recovery key | Nothing found that changes it. The owner confirms it in artyomsv/scrivener#48 |
| Crypto library | Tink 1.24.0 stays (TD10). Bouncy Castle is not needed |
| CSP line | Stays as it is, with Trusted Types. The product already has the two changes for React Aria ([part 08, section 21](../spec/08-user-interface.md#21-browser-security)) |
| Library that draws the QR code | uqr 0.1.3, MIT, no dependencies, 3,735 bytes with gzip. It gives only the squares, and React draws the picture. Do not use its function `renderSVG`, which gives HTML text |
| Library that reads the QR code | Open. No browser of the CI runs can read one without a library. The test site uses jsQR 1.4.0, Apache-2.0, and read a camera film and test pictures ([run](https://github.com/artyomsv/scrivener/actions/runs/51457525707/job/159014234315)). It was not used with a real camera |
| Local host name | Stays `app.localhost`. `localhost` stays the second choice until step 4 has a result |
| Text for a replacement of the vault code | Proposed: "Keep the old entry until the test is passed." and, after the test, "Delete the old entry in your password app." Both are in part 01, section 15. What an app really does can change them |
| Limits | None changes |

## Open tests and their weight

The pass rule of part 10 asks for steps 1 and 3 on two devices, and for steps 5 to 8, if needed with the second way of the table. The test site in artyomsv/scrivener#734 is ready for steps 2, 3, 5, 7, the camera and the replacement. It passed in CI, and it is not published. A phone needs it over HTTPS with a certificate that the phone trusts. On a computer, `http://localhost` is enough. Nothing is prepared for step 4.

| Open test | Can it stop the design? |
|---|---|
| Same keys in Safari on a phone (step 7) | **Yes.** Different keys are a stop sign |
| Same code on a second device (step 3) | No stop sign, because the user can type the code. But the pass rule asks for it |
| Type the recovery key from paper (step 8) | No stop sign. But the pass rule asks for one of the two ways, so the owner tests it or accepts the gap with a reason. The unlock on own devices (artyomsv/scrivener#261) tests it with the real page |
| Camera and paper (step 8) | No. Typing is the second way |
| New code over an old one | No. It can change a text. Needed before the page for a replacement is built |
| Host names and certificate warning (step 4) | No. The second choice is `localhost`, and the user can paste |
| Extension of a password app and the CSP (step 5) | No. A report changes nothing for the user, if the form still works |
| Other password apps, Firefox, Android (step 2) | Only if the code can be neither filled in nor pasted in a main browser |

Each open test stays in [UNVERIFIED.md](../UNVERIFIED.md) until it has a result.
