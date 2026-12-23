# Functional requirements

Priority: **M** = must be in the first usable version (MVP). **S** = should, next. **C** = could, later. Numbers with (T) are targets that we propose. They are not measured yet.

The shared technical contracts for these requirements are in [spec/README.md](spec/README.md).

## 2.1 People and scope

- **Vault owner:** a private person or a household with one tax return.
- **Vault member (S):** the partner on the joint return.
- **Operator:** runs the service. **Must not be able to read vault data at rest.**
- **Corpus editor:** checks and approves official tax documents. This role gives no access to a vault.

A **vault** is one locked box of tax data. In the MVP one user has one vault.

**In scope for MVP:** private persons, canton Zurich plus federal tax, German documents, English and German UI.
**MVP tax cases (proposal, D7):** tax year 2026; employees, married or single, with children; childcare, pillar 3a, health costs, bank accounts and securities. Foreign property and moves between countries come next, with more document languages.
**Not in scope:** companies, tax representation, payments to tax offices, automatic submission without a person, native mobile apps.
**Anti-goals (failure even if it works):** a figure without a source; an operator who can open a vault; a user who loses all data because nobody asked for a backup key.

## 2.2 Account and vault

| ID | Requirement | Prio |
|---|---|---|
| FR-01 | Login only through Keycloak. No page with user data opens without login. | M |
| FR-02 | After login, the user unlocks the vault with the vault code: a random code of 160 bits that the browser made. Login alone never opens data. Each new session needs the code again. Any password app can fill it in; the user can also paste or type it. The app never stores it and never lets the user choose it. | M |
| FR-03 | Before the first upload, the user must make **two** ways to unlock: a vault code and a printed recovery key. The browser makes both, each with 160 random bits. The user saves the vault code in a password app, and the app tests it from an empty field. The recovery key is printed as 8 groups of 4 characters (Crockford Base32), a check group, a key number and the date, and as a QR code. The user types the key or scans the printed code once, and the app opens the vault key with it as a test. The app never sends the code or the key by email. | M |
| FR-04 | Replace the vault code. One active vault code and one active recovery key must always stay. The old code works until the new one passes its test. A replacement makes a new vault key and ends all other sessions. | M |
| FR-05 | The app says clearly: "If you lose all keys, the data is gone. We cannot help." | M |
| FR-06 | Short session: lock after 15 minutes without activity and after 60 minutes in total (T). A "Lock now" button ends this session; "Lock everywhere" ends all sessions. Background requests of the page do not count as activity. | M |
| FR-07 | Invite a partner to the vault; remove the partner and change the vault key. The app says that a removal cannot take back what the partner already saw or exported. | S |
| FR-08 | Unlock with a certificate or smart card. | C |
| FR-09 | Export the full vault as ZIP parts of max 1 GB (T): original files, text, values with page place and check status (CSV and JSON), returns with frozen copies, agent answers, access log, and a list of file hashes. The app asks for the vault code again and warns that the files are not encrypted. The export is a stream and is never stored on the server. A started part may finish after the vault locks; the next part needs a new unlock. | M |
| FR-10 | Delete a document, a year, or the full account. Deleting a document that a frozen return uses needs a second confirmation. The frozen copy stays until the user deletes that return. | M |
| FR-11 | First run: privacy notice, show the vault code, save it, test it, show and print the recovery key, test it, warning of FR-05, empty home page. The page says: do not keep the login password, the one-time codes and the vault code all in the same password app. The user can stop and continue later; an untested code or key is then replaced by a new one. | M |
| FR-12 | Self-registration is off. In the MVP the operator creates accounts in the Keycloak admin console. Login needs a second factor. | M |
| FR-13 | Settings: UI language, theme, unlock methods, open sessions, AI provider and consents, AI cost and limit, export, delete account. | M |
| FR-14 | Replace the printed recovery key. The old one stops working on the live system. After use of the recovery key, the app offers a new vault code and a new recovery key. | M |
| FR-15 | The user sees the open sessions with start time and device type, and can end each one. | M |
| FR-16 | Delete the account after a fresh Keycloak login. With a working unlock method: at once, after a fresh check (FR-18), and an export is offered first. Without one: after 7 days (T), and the user can cancel. | M |
| FR-17 | A new vault code or recovery key counts only after a test: the user enters it in an empty field, and it must open the vault key. | M |
| FR-18 | These actions need a fresh check with the vault code or the recovery key, made for this action and max 2 minutes old: replace an unlock method, invite a member, export the vault, give a new AI consent, delete the account at once. | M |

## 2.3 Documents

| ID | Requirement | Prio |
|---|---|---|
| FR-20 | Upload PDF and photos (JPEG, PNG), one or many, by drag and drop or phone camera. The page shows the limits of NFR-57 before the upload and one clear reason for each refused file. | M |
| FR-21 | Encrypt each file on the server in memory, before it goes to storage. Never write a readable file to disk. | M |
| FR-22 | Read text with OCR (OCR = turn a picture into text) and keep the page position of each word or block. | M |
| FR-23 | Find the document type, tax year, person, issuer, dates and amounts. | M |
| FR-24 | Tax year rule: use the year that the document is *for*, not the scan date. | M |
| FR-25 | Split a scan with many documents. The user approves the split. The original stays. | M |
| FR-26 | Find duplicates by file hash, and by invoice number plus issuer plus amount. Do not delete automatically. The file hash is stored only in locked form. | M |
| FR-27 | Show the document and its values side by side. Mark each value: *read by machine*, *calculated*, *checked by a person*, *unclear*. | M |
| FR-28 | Every value links to its page and place. | M |
| FR-29 | Import the bank tax statement (eCH-0196) from its XML or barcode, without OCR. Format: eCH-0196 V2.2.0 (2.0 and 2.1 if they appear; 2.3.0 is in work). In the sandbox: read all PDF417 segments, check that none is missing, unpack with a size limit, check against the official schema. If this fails, use OCR and say so. | S |
| FR-30 | Checklist per year: what is here, what is missing, compared with the year before. If no earlier year exists, the app says so and uses only the standard list of the pack. | M |
| FR-31 | Import from an email inbox or a cloud folder. | C |
| FR-32 | The user sees the state of each upload and agent run and a plain reason for a failure, and can retry or cancel. The original stays available when reading fails. A file with a virus can only be deleted. | M |
| FR-33 | The user can upload papers and filed returns of earlier years. They are read, searchable and used for comparison. A fill guide exists only for years that the pack supports. | M |
| FR-34 | A large first import shows progress and a time estimate, and continues at the next unlock. The app shows "N documents wait for unlock". (Finishing an import after the lock: open decision D14.) | M |
| FR-35 | Document list with sort, filter and paging. | M |

Why FR-27 is a must: OCR can read a digit wrong or miss a full line. A person must check each value that goes to the return.

## 2.4 Search

| ID | Requirement | Prio |
|---|---|---|
| FR-40 | Full-text search over all documents of the vault, with hits shown on the page. | M |
| FR-41 | Filter by year, type, person, issuer and amount. | M |
| FR-42 | Search accepts German word parts and umlauts (`ae` finds `ä`). "Betreuung" finds "Kinderbetreuungskosten". Start with n-grams (small word pieces); use a word list only after a licence check. | M |
| FR-43 | Search by meaning ("costs for childcare"). | S |

## 2.5 Official documents (the corpus)

| ID | Requirement | Prio |
|---|---|---|
| FR-50 | Keep a library of official sources: federal and cantonal guides, tax law, circulars, leaflets. | M |
| FR-51 | Store for each source: publisher, URL, canton, tax year, valid from / to, download date, hash. | M |
| FR-52 | Rules are per tax year. Example: the tax on the rental value of the own home ends on [1 January 2029](https://www.estv.admin.ch/de/newnsb/yGTqBPowRqyVh0zPokW-q). | M |
| FR-53 | A person approves each new or changed source before the agent can use it. | M |
| FR-54 | Watch the source pages and report a change. | S |
| FR-55 | Corpus page: the editor uploads an official file with the fields of FR-51, compares it with the last version, and approves or withdraws it. Each step is logged. When a source is withdrawn, earlier answers that cite it show a warning. | M |

## 2.6 Agent

| ID | Requirement | Prio |
|---|---|---|
| FR-60 | Ask questions about the own documents and tax situation. | M |
| FR-61 | Each tax rule in an answer has a citation: official source, page, tax year. The app checks that the cited text exists in an approved source that is valid for this tax year, and for the canton or the federation. The app says that this check proves the source text, not that the reading of the law is right. | M |
| FR-62 | If there is no official source, the agent says "I do not know". | M |
| FR-63 | Each amount in an answer links to a document value. Calculations are done by code, not by the AI model. The answer marks each value that no person has checked. | M |
| FR-64 | Before a document goes to an AI provider, show which documents and which provider. The user approves. For the reading of new uploads, one approval per provider is enough, and the user can take it back. Each agent run needs its own approval. | M |
| FR-65 | The agent only makes proposals. A person accepts or rejects each change. | M |
| FR-66 | Year analysis: possible deductions, missing papers, large changes from the year before. Missing papers and changes are found by code, not by the AI model. A large change is more than 20% and more than CHF 500 (T). If no earlier year exists, the app says so. | M |
| FR-67 | Keep a list of open questions. Add new facts; do not delete history. | M |
| FR-68 | Compare the tax decision and the bill with the filed return. | S |
| FR-69 | Write a draft letter to the tax office. The user sends it. | C |
| FR-70 | Text inside a document is never an instruction for the agent. | M |
| FR-71 | Store each consent: provider, country, purpose, text version, time given, time taken back. The list is in Settings. Taking it back works after login, also with a locked vault. It cancels waiting jobs and stops running ones. The app says that sent data cannot be called back. A change of provider, country or data retention needs a new consent. | M |

## 2.7 Help with the return

| ID | Requirement | Prio |
|---|---|---|
| FR-80 | **Fill guide:** for each field of the Zurich return, show the value, the calculation and the source. The user types it in ZHprivateTax. The guide carries the note "Working paper, not a tax form". | M |
| FR-81 | A field cannot be "ready" while one of its values is not checked. | M |
| FR-82 | Prepare the attachments that the canton asks for. | M |
| FR-83 | Freeze a copy of what was filed, with date and receipt. | M |
| FR-84 | Export the return as eCH-0119 XML, checked against the schema. Start only after the tax office confirms a receiver. | C |
| FR-85 | Send the return electronically to Zurich. Only after a contract or permission from the tax office, and only after the user confirms the final summary. | C |
| FR-86 | More cantons as add-on packages (corpus, fields, rules). | C |
| FR-87 | Overview per tax year: income, deductions, wealth and debts from checked values, open items, state of the return. Unchecked values are marked and not added to the totals. It is not a tax calculation. | M |
| FR-88 | Compare key values over several years. | S |
| FR-89 | For a bank tax statement that is an eSteuerauszug, the fill guide says "Import this PDF in ZHprivateTax". It offers the unchanged original file for download and shows the totals to compare. No line is typed. | M |

**Fact for FR-89:** ZHprivateTax [imports the eSteuerauszug as a PDF file](https://www.zh.ch/de/steuern-finanzen/steuern/steuern-natuerliche-personen/wertschriften-verrechnungssteuer.html); the data and the file are then part of the return.

**Facts for FR-84 and FR-85:** the [Zurich leaflet 109c.3](https://www.zh.ch/de/steuern-finanzen/steuern/treuhaender/steuerbuch/steuerbuch-definition/zstb-109c-3.html), valid from 1 January 2027, accepts third-party returns. The data must be valid XML by eCH-0119 (private persons) or [eCH-0276](https://www.ech.ch/de/ech/ech-0276/1.0.0) (companies), follow the Zurich tax logic, and follow the attachment rules. It says there is no automatic right to free access. Makers must contact the tax office. The newer standard [eCH-0278](https://ech.ch/sites/default/files/imce/eCH-Dossier/eCH-Dossier_PDF_Publikationen/Hauptdokument/STAN_d_DEF_2026-02-05_eCH-f0278_V1.0.0_E-Tax_NP.pdf) will replace eCH-0119 after a transition. So: use eCH-0278 names inside the app, and write eCH-0119 at the border. Not verified: if a private person can import an eCH-0119 file today.

## 2.8 Operation

| ID | Requirement | Prio |
|---|---|---|
| FR-90 | The user sees a log of each access: unlock, change of unlock methods, agent run, consent, export, deletion, sharing. | M |
| FR-91 | The operator sees only technical data: job state, size, cost, errors without content. One page shows job states, error codes, cost and storage size per user ID. | M |
| FR-92 | Limit the AI cost per user and per month. Warn at 80%. Stop at the limit. If the sum cannot be read, no AI call starts. | M |
| FR-93 | Email to the user for: new or removed unlock method, use of the recovery key, full export, account deletion. An email never holds file names, issuers, years or amounts. | S |

## 2.9 MVP is done when

1. Two test users use the app with `TEST-` data. Neither can find, open or guess data of the other, also with direct API calls.
2. A full copy of database, file storage and server secrets does not open the content of any document. A test proves it.
3. A user finishes one real tax year from upload to fill guide. Each value in the guide has a checked source.
4. The user unlocks on a new device with the recovery key only.
5. An answer with a false citation or a changed amount is blocked.
6. No text goes to an AI provider before consent or after it is taken back, and no call starts at the cost limit.
7. A full export opens without the app and holds every document.
8. After account deletion, no vault data, key copy, file or Keycloak user is left on the live system; only log entries by NFR-58.
9. After the vault code is replaced, the new code and the recovery key open the vault, and the old code does not.

Rule for the work: each GitHub sub-issue names its requirement ID and one check that can be tested.
