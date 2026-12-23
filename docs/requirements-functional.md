# Functional requirements

Priority: **M** = must be in the first usable version (MVP). **S** = should, next. **C** = could, later.

## 2.1 People and scope

- **Vault owner:** a private person or a household with one tax return.
- **Vault member (S):** the partner on the joint return.
- **Operator:** runs the service. **Must not be able to read vault data at rest.**
- **Corpus editor:** checks and approves official tax documents.

A **vault** is one locked box of tax data. In the MVP one user has one vault.

**In scope for MVP:** private persons, canton Zurich plus federal tax, German documents, English and German UI.
**MVP tax cases (proposal, D7):** tax year 2026; employees, married or single, with children; childcare, pillar 3a, health costs, bank accounts and securities. Foreign property and moves between countries come next, with more document languages.
**Not in scope:** companies, tax representation, payments to tax offices, automatic submission without a person, native mobile apps.
**Anti-goals (failure even if it works):** a figure without a source; an operator who can open a vault; a user who loses all data because nobody asked for a backup key.

## 2.2 Account and vault

| ID | Requirement | Prio |
|---|---|---|
| FR-01 | Login only through Keycloak. No page with user data opens without login. | M |
| FR-02 | After login, the user unlocks the vault with the passkey. Login alone never opens data. Each new session needs the passkey again. | M |
| FR-03 | Before the first upload, the user must make **two** ways to unlock: a passkey and a printed recovery key. The app checks that the user saved the recovery key. | M |
| FR-04 | Add, name and remove unlock methods (second passkey, hardware key). At least two must stay. Removal makes a new vault key. | M |
| FR-05 | The app says clearly: "If you lose all keys, the data is gone. We cannot help." | M |
| FR-06 | Short session: lock after 15 minutes without activity and after 60 minutes in total (T). A "Lock now" button. | M |
| FR-07 | Invite a partner to the vault; remove the partner and change the vault key. | S |
| FR-08 | Unlock with a certificate or smart card. | C |
| FR-09 | Export the full vault as open files (original PDFs, text, CSV, JSON). | M |
| FR-10 | Delete a document, a year, or the full account. | M |

## 2.3 Documents

| ID | Requirement | Prio |
|---|---|---|
| FR-20 | Upload PDF and photos, one or many, by drag and drop or phone camera. | M |
| FR-21 | Encrypt each file on the server in memory, before it goes to storage. Never write a readable file to disk. | M |
| FR-22 | Read text with OCR (OCR = turn a picture into text) and keep the page position of each word or block. | M |
| FR-23 | Find the document type, tax year, person, issuer, dates and amounts. | M |
| FR-24 | Tax year rule: use the year that the document is *for*, not the scan date. | M |
| FR-25 | Split a scan with many documents. The user approves the split. The original stays. | M |
| FR-26 | Find duplicates by file hash, and by invoice number plus issuer plus amount. Do not delete automatically. | M |
| FR-27 | Show the document and its values side by side. Mark each value: *read by machine*, *calculated*, *checked by a person*, *unclear*. | M |
| FR-28 | Every value links to its page and place. | M |
| FR-29 | Import the bank tax statement (eCH-0196) from its XML or barcode, without OCR. | S |
| FR-30 | Checklist per year: what is here, what is missing, compared with the year before. | M |
| FR-31 | Import from an email inbox or a cloud folder. | C |

Why FR-27 is a must: OCR can read a digit wrong or miss a full line. A person must check each value that goes to the return.

## 2.4 Search

| ID | Requirement | Prio |
|---|---|---|
| FR-40 | Full-text search over all documents of the vault, with hits shown on the page. | M |
| FR-41 | Filter by year, type, person, issuer and amount. | M |
| FR-42 | Search accepts German word parts and umlauts (`ae` finds `ä`). | M |
| FR-43 | Search by meaning ("costs for childcare"). | S |

## 2.5 Official documents (the corpus)

| ID | Requirement | Prio |
|---|---|---|
| FR-50 | Keep a library of official sources: federal and cantonal guides, tax law, circulars, leaflets. | M |
| FR-51 | Store for each source: publisher, URL, canton, tax year, valid from / to, download date, hash. | M |
| FR-52 | Rules are per tax year. Example: the tax on the rental value of the own home ends on [1 January 2029](https://www.estv.admin.ch/de/newnsb/yGTqBPowRqyVh0zPokW-q). | M |
| FR-53 | A person approves each new or changed source before the agent can use it. | M |
| FR-54 | Watch the source pages and report a change. | S |

## 2.6 Agent

| ID | Requirement | Prio |
|---|---|---|
| FR-60 | Ask questions about the own documents and tax situation. | M |
| FR-61 | Each tax rule in an answer has a citation: official source, page, tax year. The app checks that the cited text exists. | M |
| FR-62 | If there is no official source, the agent says "I do not know". | M |
| FR-63 | Each amount in an answer links to a document value. Calculations are done by code, not by the AI model. | M |
| FR-64 | Before a document goes to an AI provider, show which documents and which provider. The user approves. For the reading of new uploads, one approval per provider is enough, and the user can take it back. Each agent run needs its own approval. | M |
| FR-65 | The agent only makes proposals. A person accepts or rejects each change. | M |
| FR-66 | Year analysis: possible deductions, missing papers, large changes from the year before. | M |
| FR-67 | Keep a list of open questions. Add new facts; do not delete history. | M |
| FR-68 | Compare the tax decision and the bill with the filed return. | S |
| FR-69 | Write a draft letter to the tax office. The user sends it. | C |
| FR-70 | Text inside a document is never an instruction for the agent. | M |

## 2.7 Help with the return

| ID | Requirement | Prio |
|---|---|---|
| FR-80 | **Fill guide:** for each field of the Zurich return, show the value, the calculation and the source. The user types it in ZHprivateTax. | M |
| FR-81 | A field cannot be "ready" while one of its values is not checked. | M |
| FR-82 | Prepare the attachments that the canton asks for. | M |
| FR-83 | Freeze a copy of what was filed, with date and receipt. | M |
| FR-84 | Export the return as eCH-0119 XML, checked against the schema. | S |
| FR-85 | Send the return electronically to Zurich. Only after a contract or permission from the tax office, and only after the user confirms the final summary. | C |
| FR-86 | More cantons as add-on packages (corpus, fields, rules). | C |

**Facts for FR-84 and FR-85:** the [Zurich leaflet 109c.3](https://www.zh.ch/de/steuern-finanzen/steuern/treuhaender/steuerbuch/steuerbuch-definition/zstb-109c-3.html), valid from 1 January 2027, accepts third-party returns. The data must be valid XML by eCH-0119 (private persons) or [eCH-0276](https://www.ech.ch/de/ech/ech-0276/1.0.0) (companies), follow the Zurich tax logic, and follow the attachment rules. It says there is no automatic right to free access. Makers must contact the tax office. The newer standard [eCH-0278](https://ech.ch/sites/default/files/imce/eCH-Dossier/eCH-Dossier_PDF_Publikationen/Hauptdokument/STAN_d_DEF_2026-02-05_eCH-f0278_V1.0.0_E-Tax_NP.pdf) will replace eCH-0119 after a transition. So: use eCH-0278 names inside the app, and write eCH-0119 at the border.

## 2.8 Operation

| ID | Requirement | Prio |
|---|---|---|
| FR-90 | The user sees a log of each access: unlock, agent run, export, sharing. | M |
| FR-91 | The operator sees only technical data: job state, size, cost, errors without content. | M |
| FR-92 | Limit the AI cost per user and per month. Stop at the limit. | M |

## 2.9 MVP is done when

1. Two test users use the app with `TEST-` data. Neither can find, open or guess data of the other, also with direct API calls.
2. A full copy of database, file storage and server secrets does not open any document. A test proves it.
3. A user finishes one real tax year from upload to fill guide. Each value in the guide has a checked source.
4. The user unlocks on a new device with the recovery key only.
