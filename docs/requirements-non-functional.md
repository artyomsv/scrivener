# Non-functional requirements

Numbers with (T) are targets that we propose. They are not measured yet.

## 3.1 Encryption and keys

| ID | Requirement |
|---|---|
| NFR-01 | All user content is encrypted from the first release: files, text, values, file names, document types, years, chat, search index, agent results. |
| NFR-02 | Only the user has the key that opens the vault. The server stores this key only in locked form. It holds the open key only in memory, and only during the session. No operator master key, no "support" key. |
| NFR-03 | A stolen database, file storage, backup and set of server secrets together do not open a vault. |
| NFR-04 | The server reads data only in memory: during an open session, or during a job that the user started. A job gets only the keys of its documents and ends after max 30 minutes (T). |
| NFR-05 | Data that stays readable is on a fixed list: user ID, vault ID, record ID, size, time, job state, document IDs of a job, cost, type of unlock method, key wrap data, action in the access log. A new readable field needs a security review. |
| NFR-06 | Use known algorithms and libraries only. No own crypto design. Each encrypted record carries a version number, so that algorithms can change later. |
| NFR-07 | Transport uses TLS everywhere, also between services in the cluster. |
| NFR-08 | An external expert reviews the crypto design before the first invited household. |

## 3.2 Isolation between users

| ID | Requirement |
|---|---|
| NFR-10 | Follow the DAO principle (Data Access Object = the only code that may read a table, and it always filters by the current user). No service or controller uses a repository directly. |
| NFR-11 | The filter uses the fixed Keycloak ID (`sub`), not the user name. |
| NFR-12 | Second wall: PostgreSQL row-level security. A forgotten filter in code still returns nothing. |
| NFR-13 | Third wall: each vault has its own key. A wrong row is still unreadable. |
| NFR-14 | Automatic tests try each endpoint with the ID of another user. CI fails if one answer is not "not found". |

## 3.3 Sandbox and agent

| ID | Requirement |
|---|---|
| NFR-20 | Each file conversion and agent run uses a new sandbox for one user and one job. It is destroyed after the job. |
| NFR-21 | Sandbox: no root, no Linux capabilities, read-only system, memory-only work folder, limits for CPU, memory, processes and time. |
| NFR-22 | No internet from the sandbox. File conversion and the agent reach only the job channel and the model proxy. |
| NFR-23 | The agent never holds an AI provider key, database login or user token. |
| NFR-24 | Treat each upload as hostile: size and page limits, virus scan, safe PDF and XML parsing. |
| NFR-25 | Use a stronger wall (gVisor or Kata) for the sandbox before the first invited household. |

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
| NFR-36 | Fines go up to CHF 250,000, in principle for the responsible *person*, for intent. | Same guide |
| NFR-38 | Build so that an ISO/IEC 27001 certificate is possible, with the controls of 27017 and 27018. Details: compliance.md. |
| NFR-39 | Production for other users runs in Switzerland, on a host with valid ISO 27001, 27017 and 27018 certificates. |
| NFR-37 | Ask a lawyer: liability for wrong hints, terms of use, need for a permit in some cantons, right to store copies of official guides. | Not verified in this analysis |

## 3.5 Quality of results

| ID | Requirement |
|---|---|
| NFR-40 | Make a test set of real documents, used with written consent, or official samples. No invented data that looks real; test rows carry `TEST-`. |
| NFR-41 | Measure correct values per field type before release. (T: 98% on key amounts, and 100% checked by a person before use in a return.) |
| NFR-42 | Citations: 100% must exist in the source. The app blocks an answer with a false citation. |
| NFR-43 | Run the test set again for each change of model, prompt or corpus. |

## 3.6 Speed, size, availability

| ID | Requirement |
|---|---|
| NFR-50 | One vault holds 5,000 documents and 25,000 pages (T). |
| NFR-51 | Search answers in less than 500 ms (T). Opening a full vault takes less than 5 seconds (T). |
| NFR-52 | A 5-page scan is ready in less than 2 minutes (T). Measure this first; OCR is slow on CPU. |
| NFR-53 | Availability 99.5% (T); the tax season January to September matters most. |
| NFR-54 | Backup each day; lose max 24 hours; restore in max 8 hours (T). Test the restore each quarter. Backups hold only encrypted data. |
| NFR-55 | After deletion, all copies are gone from backups in max 35 days (T). |

## 3.7 Operation and development

| ID | Requirement |
|---|---|
| NFR-60 | The same images run in local Docker, local Kubernetes, self-hosted and cloud Kubernetes. Only configuration changes. |
| NFR-61 | Use standards only: PostgreSQL, S3 storage, OIDC, Kubernetes. |
| NFR-62 | Logs and metrics never hold content, file names or keys. A test checks this. |
| NFR-63 | Signed images, dependency scan, no secrets in Git. |
| NFR-64 | Strict web security (content security policy, no third-party scripts). The browser makes the unlock key, so bad JavaScript is a large risk. |
| NFR-65 | UI follows WCAG 2.1 AA. Languages: English and German first. |
