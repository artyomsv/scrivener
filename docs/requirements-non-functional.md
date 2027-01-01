# Non-functional requirements

Numbers with (T) are targets that we propose. They are not measured yet.

## 3.1 Encryption and keys

| ID | Requirement |
|---|---|
| NFR-01 | All user content is encrypted from the first release: files, text, values, file names, file hashes, document types, years, agent questions and answers, search index, agent results. |
| NFR-02 | Only the user has the key that opens the vault. The server stores this key only in locked form. It holds the open key only in memory, and only during the session. No operator master key, no "support" key. |
| NFR-03 | A stolen **copy** of database, file storage, backup and server secrets does not open the **content** of a vault. |
| NFR-04 | The server reads data only in memory: during an open session, or during a job that the user started. A job gets only the keys of its documents and ends after max 30 minutes (T). A job may start only while its vault is open; otherwise it waits for the unlock. One OCR job handles max 40 pages (T); a longer file becomes several jobs, and the split into documents (FR-25) runs after the last one. |
| NFR-05 | The readable fields are exactly those in architecture.md, section 4.9. A test compares the database schema with that list. A new readable field needs a security review. |
| NFR-06 | Use known algorithms and libraries only. No own crypto design. Each encrypted record carries a version number, so that algorithms can change later. The library, the algorithms and the parameters are pinned in the specification. All crypto code is in one module. |
| NFR-07 | Transport uses TLS everywhere, also between services in the cluster and between a sandbox and its gateway. |
| NFR-08 | An external expert reviews the crypto design before the first invited household. The review also decides: when to move to a post-quantum or hybrid key type, and if a signed list of current record versions per vault is needed. |
| NFR-09 | A change of the vault key can continue after a crash. After each stop, the active vault code and the active recovery key open the vault. A test stops the process after each step and proves both. |

## 3.2 Isolation between users

| ID | Requirement |
|---|---|
| NFR-10 | Follow the DAO principle (Data Access Object = the only code that may read a table, and it always filters by the current user). No service or controller uses a repository directly. |
| NFR-11 | The filter uses the fixed Keycloak ID (`sub`), not the user name. |
| NFR-12 | Second wall: PostgreSQL row-level security. A forgotten filter in code still returns nothing. The database roles of the application never own a table and never have BYPASSRLS; row-level security is FORCED on each vault table; each vault read runs in a transaction that sets the user. |
| NFR-13 | Third wall: each vault has its own key. A wrong row is still unreadable. |
| NFR-14 | Automatic tests try each endpoint with the ID of another user. CI fails if one answer is not "not found". |
| NFR-15 | The access log can only be added to. The database user of the app cannot change or delete entries; a separate clean-up job deletes them after the time in NFR-58. From the gate step, a daily copy goes to separate write-once storage with the same retention time. |
| NFR-16 | Accounts with a role need a second factor. From the gate step, nobody has permanent admin access to production. |
| NFR-17 | Session and request rules: a vault session belongs to one `sub` and one Keycloak session. Each changing request needs an own header and a check of its origin. GET changes no record and no session, except the logout and the fresh login. The server checks idle and total time. |

## 3.3 Sandbox and agent

| ID | Requirement |
|---|---|
| NFR-20 | Each job (file conversion, reading of values, agent run) uses a new sandbox for one user and one job. It is destroyed after the job, also after an error. |
| NFR-21 | Sandbox: no root, no Linux capabilities, read-only system, memory-only work folders with a size limit, no swap, no core dump, limits for CPU, memory, processes and time. A test writes a marker in the sandbox and then searches volumes, container layers, logs and node disk for it. |
| NFR-22 | No internet from the sandbox. It reaches only its own gateway. Sandbox A (virus scan, parsing, OCR) has only the job channel. Sandbox B (reading of values, agent) has the job channel and the AI route. |
| NFR-23 | The agent never holds an AI provider key, database login or user token. |
| NFR-24 | Treat each upload as hostile: size and page limits (NFR-57), virus scan as the first step in the sandbox, safe PDF and XML parsing. |
| NFR-25 | Use a stronger wall (gVisor or Kata) for the sandbox before the first invited household. |
| NFR-26 | The service gives a data key only to a real sandbox of this job. A job token works once, for a short time, for one attempt; a second public key stops the job and raises an alarm. Before the gate step, Kubernetes also proves the pod, and an admission policy that the runner cannot change checks every pod in the sandbox namespace. |
| NFR-27 | The gateway reads each AI request with a strict schema, refuses unknown fields, and builds a new request from the known ones. Tools that run at the provider, URL sources, stored conversations and query strings are refused. It counts tokens and stops at the budget of the job. |

## 3.4 Privacy and law

This is a list for a lawyer, not legal advice.

| ID | Requirement | Reason |
|---|---|---|
| NFR-30 | Do a data protection impact assessment before the first invited household. | [FDPIC guide](https://www.edoeb.admin.ch/dam/de/sd-web/uZlw439wGOR9/Leitfaden%20Das%20neue%20Datenschutzgesetz%20aus%20Sicht%20des%20ED%C3%96B_20221009.pdf), Art. 22 FADP: needed for high risk. Tax papers can show health costs and religion. |
| NFR-31 | Tell users each country where data is stored or processed, also for encrypted cloud storage. | Same guide, Art. 16 and 19 |
| NFR-32 | Tell users that they talk to an AI, what it does and which data it uses. | [FDPIC on AI](https://www.edoeb.admin.ch/de/update-geltendes-datenschutzgesetz-ist-auf-ki-direkt-anwendbar) |
| NFR-33 | For a US provider, check the [Swiss-US list](https://www.admin.ch/en/nsb?id=102054). Only certified companies count as adequate. | Federal Council, Aug 2024 |
| NFR-34 | Have a plan to report a data breach to the FDPIC as fast as possible. | Art. 24 FADP |
| NFR-35 | No training on user data. Contract with each processor. | Trust, FADP |
| NFR-36 | (note) Fines go up to CHF 250,000, in principle for the responsible *person*, for intent. | Same guide |
| NFR-37 | (task) Ask a lawyer: liability for wrong hints, terms of use, need for a permit in some cantons, right to store copies of official guides, and if the Swiss data protection ordinance (Art. 4, logging) requires the access log and its retention time. | Not verified in this analysis |
| NFR-38 | Build so that an ISO/IEC 27001 certificate is possible, with the controls of 27017 and 27018. Details: compliance.md. | Wish of the owner |
| NFR-39 | Production for other users runs in Switzerland, on a host with valid ISO 27001, 27017 and 27018 certificates. | Wish of the owner; decision D10 |

## 3.5 Quality of results

| ID | Requirement |
|---|---|
| NFR-40 | Make a test set of real documents, used with written consent, or official samples. No invented data that looks real; test rows carry `TEST-`. |
| NFR-41 | Measure correct values per field type before release. (T: 98% on key amounts, and 100% checked by a person before use in a return.) |
| NFR-42 | Citations: 100% must exist in the source. The app blocks an answer with a false citation, a tax rule without a citation, or an amount without a value or a calculation. |
| NFR-43 | Run the test set again for each change of model, prompt or corpus. The model name is fixed in the configuration. CI runs the set with official samples; the owner starts it, and pull requests from forks never get the AI key. The set with real papers runs by hand on the owner system. Only total scores go into the repository. |

## 3.6 Speed, size, availability

| ID | Requirement |
|---|---|
| NFR-50 | One vault holds 5,000 documents and 25,000 pages (T). |
| NFR-51 | Search answers in less than 500 ms (T). The document list of an open vault answers in less than 500 ms (T). Opening a full vault takes less than 5 seconds (T). Each open index and all open indexes together have a memory limit; at the limit, a new unlock gets a clear message. |
| NFR-52 | A 5-page scan is ready in less than 2 minutes (T). Pages with a text layer skip OCR. An import of 200 pages is ready in less than 60 minutes (T), if the vault stays open. By 24 seconds per page this needs at least 2 sandboxes in parallel. Measure this first; OCR is slow on CPU. |
| NFR-53 | Availability 99.5% (T); the tax season January to September matters most. |
| NFR-54 | Backup each day; lose max 24 hours; restore in max 8 hours (T). Test the restore each quarter. Vault content in backups is encrypted. Backups hold no session rows, and disk snapshots are not used as backups. A small delete list is kept outside the normal backup for 40 days (T); after a restore it runs before any login. The restore test proves this. |
| NFR-55 | After deletion, all copies are gone from backups in max 35 days (T). Delete the locked data key first, then the file and all its versions. Exceptions: the access log, by NFR-58, and a backup that has stopped because too many files were gone at once: it deletes nothing until a person has looked (owner, 1 January 2027). This covers our systems and backups. The AI provider has its own storage time; the app shows it in the consent and at the delete button. |
| NFR-56 | Each locked record has a readable format version, protected against change. The app reads every format version that real data uses, and writes only the newest. An old record is upgraded when it is written again, or in the background while the vault is open. The index is rebuilt, not migrated. A reader is removed only when no record and no backup has its version. CI opens one `TEST-` sample of each version. |
| NFR-57 | Upload limits, to be fixed after spike 2: 50 MB and 200 pages per file (T), 100 files per upload (T), 5 GB per vault (T). Types: PDF, JPEG, PNG, checked by content and not by name. A PDF with a password is refused with help text. Open point: HEIC photos from phones. |
| NFR-58 | Retention: access log 12 months (T), then deleted; finished job rows 30 days (T), the cost stays as a sum per user and month; backups 35 days (T). |

## 3.7 Operation and development

| ID | Requirement |
|---|---|
| NFR-60 | The same images run in local Docker, local Kubernetes, self-hosted and cloud Kubernetes. Only configuration changes. |
| NFR-61 | Use standards only: PostgreSQL, S3 storage, OIDC, Kubernetes. |
| NFR-62 | Logs and metrics never hold content, file names or keys. A test puts a `CANARY-` text in content, file name and question, and searches all logs, metrics and error answers for it. |
| NFR-63 | Signed images, dependency scan, no secrets in Git. A list of all AI and OCR model files with their licences; they are pinned by hash. Images are public (D16), so each part in them must permit redistribution, and each image is checked for secrets before the push. |
| NFR-64 | Strict web security (content security policy, no third-party scripts). The browser makes the unlock key, so bad JavaScript is a large risk. It could also read the vault code from the field. The app has one origin. |
| NFR-65 | UI follows WCAG 2.1 AA. Languages: English and German first, light and dark theme. The user chooses the UI language. Agent answers use this language. Quotes and names of form fields stay in the original German, with an explanation in the UI language. Amounts and dates use the Swiss format (1'234.50 and 31.12.2026). All UI text is in translation files. By WCAG 1.4.10, pages work at 320 px width; the document view with values shows one below the other on a phone. The fill guide is designed for a desktop screen first. |
| NFR-66 | Technical logs use a fixed list of permitted fields: route name, status, duration, job type, error code, request ID. No URL parameters, no request body, no message text from parsers or AI providers. From the gate step, alarms at least for: service down, backup failed or old, job queue stuck, many "not found" answers or failed unlocks of one user. |
| NFR-67 | No private content in the URL, page title, browser storage, HTTP cache or console. The vault code and the recovery key are in none of these places, and in no request. After a lock, the page removes all opened data, also in other tabs. |
| NFR-68 | All API errors have one format with a fixed code. The app translates the code. The server never sends a sentence for the user, and never returns a refused value. |
