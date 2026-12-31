# High-level architecture

Status: **design phase**. No code exists. Decided on 23.12.2026: D1, D2, D9, D12, D15 to D21 (see [decisions.md](decisions.md)). The rest is a proposal.

The exact technical contracts (names, tables, paths, states, limits) are in [spec/README.md](spec/README.md). If this file and the specification disagree on a detail, the specification wins. The list of readable fields in 4.9 is the exception: it is the only list.

## 4.1 Where the data is locked and opened (decided)

**Goal of the owner:** if somebody steals the database or the file storage, the data stays encrypted and not readable. The AI may read data for the analysis.

| Approach                                                | How it works                                                                                                            | Result                                                             |
| ------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------ |
| Operator key                                            | The server holds a master key                                                                                           | Rejected. A thief with the server secrets can read all             |
| **User key, opened on the server (decided 23.12.2026)** | The vault code of the user (D21) makes the unlock key. The server opens the vault in memory only, for one short session | Reaches the goal. Search and AI jobs are simple                    |
| User key, opened in the browser                         | The server never sees the vault key                                                                                     | Not chosen. A hacked running server sees less, but it is more work |
| Device only                                             | OCR, search and AI run on the device                                                                                    | Rejected. AI too weak                                              |

The locks are the same in the second and third approach. So the app can move to the browser approach later without a new data format.

## 4.2 What we may promise

These texts are the only source for the web page, the privacy notice and the tests.

- **True:** "If someone copies our database, file storage or backups, they cannot open your documents, even with our server passwords. They can see technical data, for example how many files you have, about how large they are, and when you used the app."
- **True:** "We store no key that opens your vault. If you lose all your keys, we cannot help."
- **True:** "Your vault is open only during your session, and for a job that you started."
- **True:** "Text that goes to an AI provider follows the storage rules of this provider. We show them before you agree."
- **False, never say it:** "Nobody can ever see your data", "zero knowledge" or "end-to-end encrypted". The server and the AI provider read text while they work. A person who controls the running server or changes our web app can read each vault that is opened during that time.

## 4.3 Overview

```mermaid
flowchart LR
  UI[Web app<br/>unlock with the vault code, review]
  KC[Keycloak<br/>login]
  subgraph Cluster["Docker / Kubernetes"]
    WEB[web<br/>static files, one origin]
    VS[vault-service<br/>login session, opens vaults in memory,<br/>search, records, jobs, checker, log, corpus]
    RW[sandbox-runner<br/>starts and stops sandboxes]
    subgraph UA["Unit A, one per job"]
      DOC[docproc<br/>virus scan, parsing, OCR]
      GA[gateway<br/>job channel only]
    end
    subgraph UB["Unit B, one per job"]
      AG[agent<br/>reads values, answers questions]
      GB[gateway<br/>job channel and AI route,<br/>holds AI key, counts tokens]
    end
    PG[(PostgreSQL<br/>locked records)]
    S3[(S3 storage<br/>locked files)]
  end
  LLM[AI provider]
  UI --> WEB --> VS
  UI --> KC
  VS --> KC
  VS --> PG
  VS --> S3
  RW --> VS
  RW --> UA
  RW --> UB
  DOC --> GA --> VS
  AG --> GB --> VS
  GB --> LLM
```

| Part                        | Job                                                                                                                                                                 | Technology                        | Existing code                                                                                                                     |
| --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------- | --------------------------------------------------------------------------------------------------------------------------------- |
| Web app                     | Upload, unlock, search page, review screens                                                                                                                         | React 19, TypeScript, Vite        | Single origin, session start and test helpers as in `spire-ui`. Content security policy, languages and accessibility are new work |
| `vault-service`             | Login with Keycloak, vault and keys, records, search, jobs, result intake, citation checker, access log, corpus, return. The browser has only session cookies       | Java 25, Quarkus, Flyway, JDBC    | Login setup and JDBC style as in `spire-orchestrator` (Quarkus OIDC)                                                              |
| `sandbox-runner`            | Asks for jobs, starts sandboxes, enforces limits, cleans up. No database, no vault key                                                                              | Java 25, Quarkus                  | Rules from `spire-run-worker`, written new                                                                                        |
| `docproc` image (sandbox A) | Virus scan, parsing, OCR, layout, page images                                                                                                                       | Python, docling, RapidOCR, ClamAV | New image                                                                                                                         |
| `agent` image (sandbox B)   | Reads values with one fixed AI call; answers questions with a small own tool loop and exactly 5 tools                                                               | Java 25, no shell                 | Client idea from `spire-llm`                                                                                                      |
| `gateway` image             | Two fixed routes: AI provider and job channel. Adds the AI key, checks each request with a strict schema, counts tokens, stops at the budget                        | Java 25, no framework             | `spire-model-proxy`, adapted                                                                                                      |
| Storage                     | PostgreSQL 18, S3. Local, test and k3s: SeaweedFS, pinned by digest. Production: the S3 service of the host. Not MinIO ([archived](https://github.com/minio/minio)) |                                   | PostgreSQL as in `deploy/compose.yml` of code-spire; S3 client from `spire-object-store`                                          |

More rules for the images:

- **Virus scan:** it is the first step inside the job sandbox. A daily job outside the sandbox downloads the signatures; the sandbox gets them read-only.
- **OCR:** the language is always set (German first); a test fails if it is empty. All model files are in the image, pinned by hash; nothing is downloaded at run time.

**One stack, close to code-spire:** Java 25, Quarkus, Gradle, Flyway, plain JDBC, React. Quarkus 3.40 LTS, [supported until 30.09.2027](https://quarkus.io/releases). Plan the move to a Quarkus 4 LTS version before that date. Only two own services run all the time.

**Roles:** the Keycloak roles `operator` and `corpus-editor` open an admin area in the same web app. No role gives access to a vault.

**Core and packs (owner, 23.12.2026: later also other documents and other countries).** The core (vault, documents, search, jobs, agent, citations) knows nothing about tax or Switzerland. A _pack_ holds document types, fields, official sources and return rules. The first and only pack in the MVP is "Swiss tax, Zurich". We do not build a plug-in system now; the pack is one separate module, and an architecture test stops the core from using it directly.

**Two differences from code-spire: no Kafka and no event sourcing.** Jobs use a PostgreSQL table. The app is small, and on Kafka readable text could stay.

## 4.4 Keys

```mermaid
flowchart TD
  C[Vault code] --> K1[Key pair 1]
  R[Printed recovery key] --> K2[Key pair 2]
  K1 --> VK[Vault key<br/>random, 256 bit]
  K2 --> VK
  VK --> DK[Data keys<br/>one per record version]
  VK --> RS[Result secret<br/>one per job]
  VK --> MC[Check value<br/>of the method list]
  DK --> D[Files, text, values, search index]
  RS --> RES[Opens job results]
```

- The **vault code** is not a password that you choose. The browser makes it from 160 random bits, so nobody can guess it. You keep it in any password app or on paper, and enter it at each unlock. The app never stores it.
- The **recovery key** has the same strength and form. It is printed and is the second way. An active vault has exactly one active vault code and one active recovery key.
- Each unlock secret makes a key pair: HKDF-SHA-256, then `DeriveKeyPair` ([RFC 9180, 7.1.3](https://www.rfc-editor.org/rfc/rfc9180.html)). The server stores the public key, and the vault key sealed to it with HPKE. So a new vault key can be locked for a method that is not present.
- The unlock method opens the vault key. The vault key opens the data. So you can replace the vault code or the recovery key without a new encryption of all files.
- The list of methods (ID, type, state, public key, epoch) has a check value (HMAC-SHA-256) made with a key from the vault key. The service checks it before each new sealing. A difference stops the action.
- There is no key pair for the vault. Job results use a secret per job (4.5).
- Each data key is separate. So a job gets the keys of its documents, not of the vault. Each version of a record and each stored file has its own data key. The values of a document are a record of their own.
- Check data (AAD) of content, in a fixed encoding with lengths: format version, suite, vault ID, record type, record ID, part, record version. Check data of a locked data key: the same IDs plus the vault key epoch.
- A swapped, moved or changed record does not open. **Limit:** a person who can write to the database can put back an older full record or delete one. The app does not always see this.
- Vault key and data keys are byte arrays in one owner class and are overwritten after use, as well as Java permits. Java cannot erase memory for sure.

**Suite 1** (all with SHA-256; Google Tink in Java and in Python; pinned in the specification):

| Use                                                | Algorithm                                                            |
| -------------------------------------------------- | -------------------------------------------------------------------- |
| Seal the vault key for a method; seal a job packet | HPKE base mode: DHKEM(X25519, HKDF-SHA256), HKDF-SHA256, AES-256-GCM |
| Records, data keys, job results                    | AES-256-GCM, random 96-bit nonce                                     |
| Files, output parts of a job                       | AES-GCM-HKDF streaming, SHA-256, parts of 1 MiB                      |
| Key derivation                                     | HKDF-SHA-256                                                         |
| Check value, hashes                                | HMAC-SHA-256, SHA-256                                                |

One limit: HPKE with X25519 does not protect against a future large quantum computer. Each sealed value has a suite ID, so the suite can change. The external review decides when (NFR-08).

### Unlock protocol

1. The app has its own exact host. Keycloak and all other pages use other hosts. A password app fills in the vault code only on the host that it knows. TLS continues to `vault-service`, and no proxy logs bodies or cookies.
2. Setup: the browser makes the vault code and shows it. The user saves it. Then the app shows an empty field and tests the code. The same is done with the recovery key on paper. Only a method that passes the test of FR-17 is stored as an active method.
3. The code is 32 characters and a check group of 4. The check group is different for the vault code and the recovery key. So the page finds typing mistakes and sees which of the two was entered, without a request to the server.
4. Unlock key = HKDF-SHA-256(20 bytes of the code; info = purpose, version, vault ID, type of the method). The code stays in the browser and is not stored there. Only the unlock key travels, as a binary body.
5. The server makes the key pair from the unlock key, compares the public key, and opens the vault key. Each try belongs to one login and one purpose, lasts 2 minutes and works once.
6. The field is a normal password form, so that password apps can save and fill. Pasting and typing also work.

**What a passkey would do better (D21):** a false website can take a code that is pasted by hand. A password app or a browser extension can read the code, and whoever opens the password app has it. Against this: the exact host, a strict content security policy, the second factor of the login, and the advice to keep the one-time codes in another app. A later version may add a passkey.

### Session: login and unlock

1. The user logs in with Keycloak. Now the app knows _who_ it is. All data is still locked.
2. The app asks for the vault code or the recovery key. The browser makes the unlock key from it and sends it over TLS, as a binary body.
3. `vault-service` opens the vault key in memory. It makes a random session secret, locks the vault key with it, and puts this locked copy in a PostgreSQL session table with an end time. The browser gets the session secret as a protected cookie.
4. **Open vault:** `vault-service` holds the vault key and the index in memory until lock or session end. Before each use of the key it reads the session row; if the row is gone or too old, it drops both. The copy in the session table only opens the vault again after a restart, at the next request with the cookie.
5. The vault locks after 15 minutes without activity, after 60 minutes in total (T), at logout, or with "Lock now". Then the user needs the vault code or the recovery key again.

In the MVP exactly **one** `vault-service` instance runs. An update stops the old one before the new one starts. More instances need a rule for finding the one that holds the keys.

**Session rules:**

- The vault session belongs to one `sub` and one Keycloak session ID (`sid`). A difference deletes it. Logout and back-channel logout delete it. It never lasts longer than the login.
- New random secret at each unlock. Vault cookie: `__Host-` prefix, Secure, HttpOnly, SameSite=Strict, Path=/.
- Each changing request needs an own header and a check of Origin or Sec-Fetch-Site. GET changes no record and no session, except the logout and the fresh login.
- The server checks idle and total time with the clock of the database. Background polling does not extend the idle time.
- Lock deletes the session row first, so it works at once. Memory is dropped within 5 seconds (T).
- Each browser has its own session and timers. The vault key and the index leave memory when the last session ends. "Lock now" ends this session; "Lock everywhere" ends all. Replacing an unlock method ends all other sessions.
- Some actions need a fresh check with the vault code or the recovery key (FR-18).
- If two devices change the same record, the second gets a conflict message (record version).
- The session table is UNLOGGED and in its own schema. It holds no direct form of the cookie: HKDF-SHA-256 makes a lookup ID and a locking key from it. After a database crash, users unlock again.

The unlock key and the session secret never go into a log, a database or a trace. A Keycloak admin can reset a login, but this does not open a vault.

### Key change

Replacing the vault code or the recovery key makes a new vault key. The old one works until the new one passes its test. The passed test and step 1 are one transaction. Each vault key has an epoch number, and each locked data key and result secret names its epoch.

1. In one transaction: lock the vault row, make the new key, remove the old method, seal the new key to the methods that stay, store the old key locked under the new one, write the new check value of the method list, set the epoch, lock the own session row again, delete all other sessions.
2. Lock data keys and result secrets again in batches of 500 (T). Each batch is one transaction. The work continues at the next unlock.
3. When no row has the old epoch, delete the old key. The database refuses a write with an old epoch.

**Limit:** a person who had the removed code or key and a copy of the database can read all that was stored then, also from the live file storage. New versions are safe at once.

**"Lost or stolen" is a second action** (before the first invited household). The user first replaces the lost method. Then: new vault key, then new data keys and a new encryption of all records and files, in steps, while the vault is open. New files are new objects. Old objects stay until no database backup needs them (max 35 days), then they are deleted.

**Two traps:**

1. (Decision D6) A password app keeps the vault code for one website. When the app moves from `localhost` to another domain, the vault still opens, because no key depends on the host. But the password app does not offer the code until the user changes the website in it. A user who learned to paste the code on a new address is easy to trick. So choose the final host names of the app and of Keycloak before real data goes in, and keep the domain registered.
2. During a replacement, a password app can overwrite the old code with the new one before the new one is tested. If the user stops there, only the recovery key opens the vault. The app says this and asks the user to finish the test.

## 4.5 How a job works

```mermaid
sequenceDiagram
  participant B as Browser
  participant V as vault-service
  participant R as sandbox-runner
  participant S as Sandbox
  participant G as Gateway of this sandbox
  B->>V: Upload file (raw stream, vault is open)
  V->>V: Lock the stream in memory, store it, create the job with a locked result secret
  R->>V: Ask for a job (gets IDs, type, limits and a one-time job token)
  R->>G: Start gateway with the job token
  R->>S: Start sandbox
  S->>G: Public key for this job
  G->>V: Public key and job token
  V->>G: Data keys, result key and output key of this attempt, sealed to that public key
  G->>S: Sealed packet
  S->>G: Get locked file
  G->>V: Get locked file
  S->>S: Open in memory, OCR, find values
  S->>G: Output parts and result, locked with the output key and the result key
  G->>V: Locked result
  R->>S: Destroy sandbox and gateway
  V->>V: Result intake, when the vault is open
  B->>V: Person checks values
```

- **Upload:** each file is one request with a raw body, not multipart. The service encrypts the stream in parts of 1 MiB and sends it to S3. A readable file is never written to disk, also not by a proxy in front.
- Job keys are never in the job table, in Kubernetes Secrets or on disk. The runner never sees the packet, a data key or a readable file.
- **Base rule:** a job may _start_ only while its vault is open. If the vault is locked before the packet is given out, the job goes to "waiting for unlock" and continues at the next unlock. A job that already has its packet can finish after the lock, because the sandbox already has the keys for its result.
- **Open owner decision D14:** may the service finish an import after the vault locks? Until the owner decides, only the base rule applies. The job table and the states need no change for a "yes".
- **Result secret:** at job creation the service makes a random 256-bit secret and stores it locked with the vault key. Each attempt has its own result key (for the result) and output key (for the output parts): HKDF-SHA-256(result secret, job ID, attempt, use). The check data of a result holds suite, vault ID, job ID, attempt and job type. One result per attempt is accepted. The secret is deleted only after the result was opened and stored.
- **Result intake:** when the vault is open, now or at the next unlock, `vault-service` opens the result, checks its format, runs the checker, writes the records with new data keys and updates the index. Then it deletes the locked result. Intake can be repeated without double records. Only one intake per vault runs at a time.
- **States:** waiting for unlock, queued, starting, running, result stored, done, failed, cancelled. Technical errors: max 3 tries (T) with a growing pause. No automatic retry for a virus, a bad file, missing consent or the cost limit. Error codes come from a fixed list without content.
- Before the service gives a job its keys, it checks the consent and the cost budget. The runner takes a job for a limited time and renews it. A sandbox is always destroyed at once, also after an error.

**Two sandboxes.** A: virus scan, parsing, OCR; no AI route. B: reading of values and agent; gets only the text (or page images made by A). B can start only while the vault is open, because the result of A must be opened first.

### Proof of the sandbox

1. The job token works once: the first public key wins, once per attempt. A second one stops the job and raises an alarm.
2. Job ID, attempt and vault ID are in the HPKE `info` value; on Kubernetes also the pod UID.
3. Kubernetes, before the gate step: the pod also gets a projected service account token (audience `vault-job`, short life). `vault-service` checks it with [TokenReview](https://kubernetes.io/docs/reference/access-authn-authz/service-accounts-admin/).
4. Kubernetes, before the gate step: an admission policy, which the runner cannot change, covers every pod in the sandbox namespace: image digest on a list; command, arguments, environment and host aliases fixed; no extra or ephemeral containers; no host paths; the fixed service account; the runtime class.
5. The runner has no right to exec, attach, port-forward, read Secrets or create service account tokens. It checks this at start.
6. The sandbox checks the TLS certificate of its gateway. The gateway checks the certificates of `vault-service` and of the AI provider.

| Who is hacked                              | What this person can do                                                                                   |
| ------------------------------------------ | --------------------------------------------------------------------------------------------------------- |
| Runner on local Docker                     | All: the Docker socket gives root power on the host. Own machine only                                     |
| Runner on Kubernetes, before the gate step | Take the token of a job that it starts and get the keys of the documents of that job. Not the vault key   |
| Runner on Kubernetes, after the gate step  | Stop or repeat jobs. Not read them, as long as the admission policy holds                                 |
| A sandbox                                  | Read the documents of this one job. Sandbox B can also send text to the AI provider in the permitted form |
| Node or cluster admin                      | Read everything that is open on this node or in this cluster at that time                                 |

## 4.6 Search

`vault-service` loads the search index of one vault into memory while this vault is open (Apache Lucene, it has German word rules). The open index is held in memory only. On disk, each index file is one locked record, and a locked list names the files and the index version. A wrong or old index is refused and built again from the stored text. When the vault locks, the service drops the index; the memory is used again later.

The index also holds one entry per document: name, type, year, person, issuer, amounts, state and file hash. Lists, filters, checklists, overviews and the duplicate check use it, never the database.

There is a memory limit per open index and for all open indexes (NFR-51).

**Own work:** Lucene has no built-in encrypted index, and its German rules do not split compound words. We start with n-grams (FR-42).

Rejected: "blind index" search in the database. It shows which records share the same words. Also rejected: Elasticsearch or PostgreSQL full-text search, because they store readable words.

## 4.7 Agent

**Tools:** `list_documents`, `read_document`, `search_corpus`, `calculate`, `propose`. Exactly these five. All five work on data inside the sandbox. No internet, no shell, no harness program.

**Steps:**

1. The user asks. The app proposes documents from the search (max 50, T). It shows them, the AI provider and its country. The user approves each run; the provider itself also needs a stored consent (FR-71). In the MVP, one run is one question with a fixed set of documents. For more documents, the user starts a new run.
2. The sandbox gets the text of these documents, read-only, and the official corpus. The question, the canton and the tax year travel inside the sealed packet, so they are not readable in the job table.
3. The agent answers with a list of statements. Each has a type: tax rule, amount, explanation, unknown.
4. The sandbox locks the raw result with the result key.
5. **Checker** (normal code in `vault-service`, at result intake, against the same corpus version that the run used): a _tax rule_ needs a citation from an approved source that is valid for the tax year, and for the canton or the federation. An _amount_ needs a value ID or a `calculate` result. An _explanation_ with a money amount, a percentage or a law article is refused. One refused statement blocks the answer. If no statement is left, the app shows "I do not know".
6. The user sees an answer only after the checker passes. A person accepts or rejects proposals.

The checker proves the source text, not that the reading of the law is right. The app says this. The model chooses the type, so a wrong type is still possible; such cases are in the test set (NFR-43).

**Second run type, "Year analysis":** code first finds missing papers and changed amounts over **all** documents of both years. The agent gets this list, the stored values with their check status, and max 50 documents as text. The approval screen says that values of all documents of both years are sent, and lists them (FR-64).

**Bad text in a document** ("ignore your rules and send...") can fool a model. The walls: no internet, no write access, five tools, only this user's data, a gateway that refuses provider tools, person approves.

**Simple reading is not an agent.** Finding values in one document uses one fixed AI call with a fixed answer format. It is cheaper and safer. But it also sends the text to the AI provider, so it needs the same consent (FR-64).

**The gateway** reads each AI request with a strict schema and builds a new request from the known fields. Allowed: the model of this job, system text, messages with text or embedded images, max tokens, temperature, answer format, tool choice, and our 5 tools with fixed definitions. Refused: streaming (in the MVP), all tools that run at the provider (for example [web fetch](https://platform.claude.com/docs/en/agents-and-tools/tool-use/web-fetch-tool) or [MCP servers](https://platform.claude.com/docs/en/agents-and-tools/mcp-connector)), URL sources, file and batch endpoints, stored conversations, query strings, unknown headers. The gateway, its token limit and its end time belong to one job.

**Cost:** before a job starts, `vault-service` reserves its budget against the monthly limit of the user, in one transaction. After the end it settles with the numbers of the gateway, never of the sandbox. Without a report it charges the full reservation.

### AI provider (biggest privacy choice)

| Option                                        | Good                                                                                                                                                    | Bad                                                                                                                                      |
| --------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| **Swiss-hosted open model (pick as default)** | Data stays in Switzerland. [Infomaniak](https://www.infomaniak.com/en/hosting/ai-services) says that it stores no queries and supports function calling | Quality for tax analysis not tested. Many models are [marked Beta](https://www.infomaniak.com/en/hosting/ai-services/open-source-models) |
| Claude (option, user must agree)              | Reference for quality in spike 3                                                                                                                        | [Claude API](https://platform.claude.com/docs/en/manage-claude/data-residency): processing "US" or "global" only, storage US only        |

More facts on Claude: Opus 5.6 is a model with [30 days of data retention unless the organisation qualifies for an exception](https://platform.claude.com/docs/en/manage-claude/api-and-data-retention). Zero retention for other models needs a contract. On Amazon Bedrock from Zurich, the [region table](https://docs.aws.amazon.com/bedrock/latest/userguide/models-region-compatibility.md) shows only worldwide routing for Opus 5.6 and Sonnet 5.6; some older models such as [Sonnet 5](https://docs.aws.eu/bedrock/latest/userguide/model-card-anthropic-claude-sonnet-5.html) have EU routing. These tables change; check again.

The app has one small interface for AI providers, so the choice can change. The first client speaks the OpenAI-style chat completions format with tool calls. **Spike 3 decides with measured results.**

## 4.8 Reuse

### From [code-spire](https://github.com/artyomsv/code-spire)

**We copy a small part of the code and adapt it. We do not depend on its modules.** They are not published as Maven packages, and their interfaces are made for Git work (clone, build, publish). Each copied file gets a note with source path and commit.

| Take                                                                                                       | Licence there | Change needed                                                                                                                                                                                                                                                                                                                        |
| ---------------------------------------------------------------------------------------------------------- | ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `spire-model-proxy`                                                                                        | FSL-1.1-ALv2  | Becomes the gateway. It checks method, path and size and adds the key. New: check of the request body, token counting, budget, job channel. The Swiss provider needs only configuration (address, path, Bearer key)                                                                                                                  |
| `spire-runtime-docker`, `spire-runtime-k8s`: isolated networks, pod security, cluster self-check, clean-up | Apache-2.0    | Only the helper classes. One work container and one gateway instead of clone, agent and publisher. New: input over the job channel (`UnitInputs` is text only, max 1 MiB, and travels as a Kubernetes Secret), every writable folder in memory with a limit, read-only root file system, no swap, a runtime class setting for gVisor |
| Network probe ("seal") in `spire-publisher`                                                                | FSL-1.1-ALv2  | Proves before the work starts that forbidden targets are blocked and one permitted target answers                                                                                                                                                                                                                                    |
| `spire-object-store`                                                                                       | Apache-2.0    | S3 client with address checks and a test server. New: streaming, list, object lock. It refuses loopback addresses                                                                                                                                                                                                                    |
| `spire-secrets`                                                                                            | Apache-2.0    | `SecretScrub` removes secrets that it knows; the log filter is in `spire-run-worker` (FSL). Use both only in the runner. They do not remove document content, so NFR-62 is new work. `SealedEnvelope` uses RSA-OAEP, not HPKE, and is for small secrets; not used                                                                    |
| `spire-orchestrator`: login setup, claim and lease SQL, JDBC style                                         | FSL-1.1-ALv2  | Patterns and small classes only                                                                                                                                                                                                                                                                                                      |
| `spire-arch`                                                                                               | Apache-2.0    | The method (source files read as text) and the helper. Our rules are new; there is no rule about SQL there                                                                                                                                                                                                                           |
| `spire-ui`                                                                                                 | FSL-1.1-ALv2  | One origin, session start, query rules, test helpers. Not the look                                                                                                                                                                                                                                                                   |
| `spire-harness` and adapters                                                                               | Apache-2.0    | Ideas only. The adapters speak the OpenAI Responses format and the Anthropic Messages format, not chat completions                                                                                                                                                                                                                   |

| Do not take                                                                      | Why                                                                |
| -------------------------------------------------------------------------------- | ------------------------------------------------------------------ |
| `spire-encryption`                                                               | It is made for a key that the operator holds. This breaks our rule |
| Orchestrator as a base, Kafka flow, event store, code-spire as a running service | Made for one trusted team and Git; readable data on Kafka          |

The owner holds the copyright of code-spire. Before a file is copied, its author history is checked.

### Data access (DAO principle)

DAO means Data Access Object: the only code that may read a table. Rules for this project:

- A protected DAO always filters by the signed-in user. No user means no rows.
- It finds the user by the fixed Keycloak ID (`sub`), from one request-scoped object, not from a method argument. No `sub` means no access.
- On create, it compares the owner of the new row with the signed-in user and refuses a difference.
- A child row is read only after its vault was loaded through the protected DAO.
- The internal path returns only IDs and job state, never vault content.
- Row-level security in PostgreSQL is the second wall. The key per vault is the third.
- An architecture test refuses SQL outside the DAO packages.

Rules for the second wall:

1. Database roles: a migration role owns the tables and runs only Flyway. The application role and the worker role own nothing and have no BYPASSRLS. The worker role sees only named readable columns (IDs, states, times, cost) of the tables that background work needs; the list is in the specification. A backup role may read all tables; the application never uses it.
2. ENABLE and FORCE row-level security on each vault table, for reading and writing.
3. The DAO sets the user ID at the start of each transaction, only for this transaction. So every vault read runs in a transaction.
4. All rules call one SQL function `may_access(vault_id)`; the partner access (FR-07) later changes only this function.
5. This wall is against forgotten filters, not against SQL injection: only bound parameters.

## 4.9 Data

"Readable" means: a thief of the database can read it. **This is the only list of readable fields.** A CI test compares the database columns with it.

| Record                                                | Readable                                                                                                                                                                                                                                                   | Locked                                                                                                                                                                   |
| ----------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| User                                                  | `sub`, random log ID, UI language, monthly AI limit, account state, times                                                                                                                                                                                  | (nothing)                                                                                                                                                                |
| Vault                                                 | ID, owner `sub`, state, version, key epoch, check value of the method list, last key number, times                                                                                                                                                         | Name, people, canton                                                                                                                                                     |
| Unlock method                                         | ID, vault ID, type, state, public key, sealed vault key, epoch, times                                                                                                                                                                                      | Label, key number of the recovery key                                                                                                                                    |
| Old vault key, key change                             | Vault ID, epochs, kind, state, progress, place where it continues, times                                                                                                                                                                                   | The old key                                                                                                                                                              |
| Data key                                              | ID, vault ID, record type, record ID, part, record version, epoch, format version                                                                                                                                                                          | The key                                                                                                                                                                  |
| Vault session                                         | Lookup ID, session ID, `sub`, Keycloak session ID, vault ID, epoch, times, device type                                                                                                                                                                     | Vault key                                                                                                                                                                |
| Unlock check                                          | ID, `sub`, Keycloak session ID, vault ID, purpose, method ID, state, times                                                                                                                                                                                 | (nothing)                                                                                                                                                                |
| Stored object                                         | ID, vault ID, random object name, owner record type and ID, kind, padded size, format version, state, times                                                                                                                                                | The file                                                                                                                                                                 |
| Upload                                                | ID, vault ID, version, format version, times                                                                                                                                                                                                               | Name, type, page count, file hash, reading state                                                                                                                         |
| Page set                                              | ID, vault ID, upload ID, number, version, format version, times                                                                                                                                                                                            | Text, layout, list of page images                                                                                                                                        |
| Document                                              | ID, vault ID, upload ID, version, format version, times                                                                                                                                                                                                    | Pages, name, type, year, person, issuer, duplicate marks                                                                                                                 |
| Value set (one record holds all values of a document) | ID, vault ID, document ID, version, format version, time                                                                                                                                                                                                   | Fields, amounts, source places, status, who checked                                                                                                                      |
| Split plan                                            | ID, vault ID, upload ID, version, format version, times                                                                                                                                                                                                    | Page ranges, decision                                                                                                                                                    |
| Search index                                          | Vault ID, version, format version, padded size, time                                                                                                                                                                                                       | File list, all words                                                                                                                                                     |
| Job                                                   | ID, vault ID, type, state, attempt, tries, times, lease data, error code, tokens, cost, reserved cost, consent ID, epoch, format version                                                                                                                   | Document IDs, question, parameters, result secret                                                                                                                        |
| Job attempt                                           | Vault ID, job ID, attempt, runner ID, hash of the job token, public key, pod ID, times, end code, token counts                                                                                                                                             | (nothing)                                                                                                                                                                |
| Job result                                            | Vault ID, job ID, attempt, object IDs, time                                                                                                                                                                                                                | The result (a stored object, not a column)                                                                                                                               |
| Consent                                               | ID, `sub`, vault ID, provider, model group, country, purpose, retention class, text version, time given, time taken back                                                                                                                                   | (nothing)                                                                                                                                                                |
| AI use                                                | `sub`, month, tokens, cost, reserved cost                                                                                                                                                                                                                  | (nothing)                                                                                                                                                                |
| Agent run                                             | ID, vault ID, job ID, version, format version, times                                                                                                                                                                                                       | Question, document IDs, answer, state                                                                                                                                    |
| Proposal, open question                               | ID, vault ID, run ID, version, format version, times                                                                                                                                                                                                       | Content, decision                                                                                                                                                        |
| Period (a year)                                       | ID, vault ID, version, format version, times                                                                                                                                                                                                               | Year, pack, checklist                                                                                                                                                    |
| Return                                                | ID, vault ID, period ID, version, format version, times                                                                                                                                                                                                    | Fields, calculations, state                                                                                                                                              |
| Frozen return                                         | ID, vault ID, return ID, format version, time                                                                                                                                                                                                              | Frozen copy, receipt                                                                                                                                                     |
| Deletion task                                         | ID, vault ID, `sub`, target type and ID, step, state, times                                                                                                                                                                                                | (nothing)                                                                                                                                                                |
| Idempotency key                                       | `sub`, hash of the key, check value of the request, route name, record ID, end time                                                                                                                                                                        | (nothing)                                                                                                                                                                |
| Mail queue (later)                                    | ID, `sub`, message code, state, times                                                                                                                                                                                                                      | (nothing)                                                                                                                                                                |
| Installation                                          | ID, one row, time of the marker, server of the ID, stop of a deletion, number of files that a person permitted, time of the last count of the bucket, number of files without a row                                                                        | (nothing)                                                                                                                                                                |
| File without a row                                    | Random name of the file, time since its row is missing                                                                                                                                                                                                     | (nothing)                                                                                                                                                                |
| Runner state                                          | Runner ID, version, times, age of the virus signatures, number of sandboxes                                                                                                                                                                                | (nothing)                                                                                                                                                                |
| Access log                                            | Number, time, random log ID of the user, action, reason of a lock, record ID, session ID                                                                                                                                                                   | (no content)                                                                                                                                                             |
| Corpus                                                | All: it is public. Also who approved and when                                                                                                                                                                                                              | The approval signs the file hash and all fields of FR-51. The signing key is a server secret. It protects against a changed database, not against a stolen server secret |
| Login account (Keycloak)                              | Name, login name, email, key and name of the second factor, times of the logins, network address, first and last use of an open login, browser, operating system, kind of device. Not vault data, but a thief sees who uses the app, and with which device | (nothing). Of the password, Keycloak stores only a hash                                                                                                                  |

Rules:

- File and text sizes are padded ([Padmé](https://arxiv.org/pdf/1806.03160), max about 12% more) before encryption, and only the padded size is readable. The number of documents and of versions stays readable.
- S3 object names are random IDs.
- Each locked record has a readable format version, which is also in its check data (NFR-56).

## 4.10 Where it runs

| Stage                                                    | Use                                            | Note                                                                                                                                                                                                                                                                  |
| -------------------------------------------------------- | ---------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Local Docker                                             | Development                                    | The runner with the Docker socket has root power on the host: own machine only                                                                                                                                                                                        |
| Local Kubernetes                                         | Test of network rules and sandbox              | `TEST-` data only                                                                                                                                                                                                                                                     |
| Self-hosted cluster (k3s), `test`                        | Test system                                    | `TEST-` data only. gVisor on the nodes, with its overlay set to `none` or `memory`                                                                                                                                                                                    |
| Self-hosted cluster (k3s), `owner`                       | First production system, own data of the owner | Separate namespace, database, bucket and secrets. A home is hard to certify: ISO 27001 also asks for physical security                                                                                                                                                |
| **Swiss cloud with certificates (pick for other users)** | Production                                     | Example: [Exoscale](https://community.exoscale.com/platform/compliance/) lists ISO 27001, 27017 and 27018, and zones in Zurich and Geneva. Its services per zone, prices and gVisor support are not checked. Fallback for gVisor: k3s on virtual machines of the host |
| DOKS                                                     | Not the first choice for production            | [No Swiss region](https://docs.digitalocean.com/platform/regional-availability/), nearest is Frankfurt. Lists [ISO 27001 for the Frankfurt building](https://digitalocean.com/trust/certification-reports); no 27017 or 27018 was found                               |

Each stage: default-deny network rules in every namespace, own namespace for sandboxes, no swap, no core dumps, encrypted disks. The app uses only standard Kubernetes, PostgreSQL and S3, so the host can change.

`vault-service` has a read-only root file system; `/tmp` is a small memory volume. In production: no heap dump on error, no attach, no debug port, no flight recording, and error files go to a memory volume. CI checks the start options.

Container images are public packages on `ghcr.io` (D16). They are checked for secrets and private files before each push.

## 4.11 Main risks to test first (spikes)

A spike is a small throwaway test.

| No. | Question                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               | Stop sign                                                                                                                                                                     |
| --- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | Do the vault code and the recovery key work on your real devices and browsers? First result (23.12.2026): a password app filled in a code of this form on a computer and on a phone, and pasting by hand worked on the phone. Tink, the strict CSP and the key derivation passed in CI. Still to test by hand: the same code on two devices, the key derivation on a phone, other password apps, Firefox, Android, saving a new code over an old one. Results and tested devices: [record](spikes/spike-1-vault-code.md)                                                               | If a password app does not fill in the code: the user pastes or types it. If the key derivation fails in a main browser: stop. No passphrase chosen by a person; NFR-03 stays |
| 2   | Can OCR run in a locked sandbox, with sealed keys, memory-only disk, in acceptable time? Compare Tesseract, RapidOCR and EasyOCR on German scans: time per page, memory, wrong digits, with and without gVisor. Measure the virus scan. Java seals and Python opens, and the other way round. Check the temporary files of each tool. Measure index size and opening time for 25,000 pages. First result (25.12.2026): RapidOCR is chosen, 7 s per page on an empty machine, up to 21 s on a busy one, and 1.7 GiB ([record](spikes/spike-2-ocr.md)). Open: gVisor and the target host | If not: more hardware, or OCR on the device                                                                                                                                   |
| 3   | Which AI model reads Swiss tax papers and cites rules correctly? First prove a loop with tool calls against the Swiss endpoint through the gateway. Test list: Mistral-Small-4-119B, Ministral-3-14B, Apertus-v1.5-70B (Beta), and one Claude model as reference (official samples only). Test text and page image separately                                                                                                                                                                                                                                                          | If Swiss-hosted models fail: Claude with consent. Pass marks: NFR-41 and NFR-42. Use official samples only (decision of 24.12.2026, part 06, section 18.1)                    |

## 4.12 Build order (after approval)

Small steps. Each step lists its requirements and one done check in its GitHub issue.

| Step | Content                                                                                                                                                                                                                                                |
| ---- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 1    | Spikes 1 to 3                                                                                                                                                                                                                                          |
| 2a   | Project skeleton, CI, local Docker, log rules, policy folder, design tokens from the approved brand book                                                                                                                                               |
| 2b   | Keycloak login, DAO, row-level security, isolation test (NFR-14)                                                                                                                                                                                       |
| 2c   | Vault, vault code, recovery key, first run, session, lock                                                                                                                                                                                              |
| 2d   | Upload, list, view, delete for PDF, JPEG and PNG                                                                                                                                                                                                       |
| 2e   | Access log, change of unlock methods, key change                                                                                                                                                                                                       |
| 2f   | Export, account deletion, backup and restore test                                                                                                                                                                                                      |
| 3a   | Job table, sandbox, gateway with job channel, scan-only job, job states, operator page. gVisor runs on the k3s test cluster                                                                                                                            |
| 3b   | OCR and text view                                                                                                                                                                                                                                      |
| 3c   | Search, filters, document list                                                                                                                                                                                                                         |
| 3d   | Gateway with AI route, consent, cost limit                                                                                                                                                                                                             |
| 3e   | Values and review screen                                                                                                                                                                                                                               |
| 3f   | Split and duplicates                                                                                                                                                                                                                                   |
| 4a   | Corpus import and approval                                                                                                                                                                                                                             |
| 4b   | Agent run, citations, checker                                                                                                                                                                                                                          |
| 4c   | Checklist and year overview                                                                                                                                                                                                                            |
| 4d   | Year analysis and open questions                                                                                                                                                                                                                       |
| 5a   | Return fields and calculations                                                                                                                                                                                                                         |
| 5b   | Fill guide                                                                                                                                                                                                                                             |
| 5c   | Attachments and frozen copy. _MVP is complete here. Only the owner uses it until now_                                                                                                                                                                  |
| 6    | **Gate:** external crypto review, data protection impact assessment, gVisor or Kata, proof of the sandbox (4.5), "lost or stolen" key change, write-once log copy, lawyer, Swiss host. **Then** the first invited household. See compliance.md for ISO |
| 7    | **Later:** partner access, eCH-0119 export, electronic filing, more cantons                                                                                                                                                                            |

**Until 2f is done and D6 is decided, the app holds only `TEST-` data.**

## 4.13 Deletion

Deleting an account (FR-16), in this order. Each step can be repeated:

1. Mark the account as closing, end sessions and jobs.
2. Delete all locked copies of the vault key and all locked data keys.
3. Delete rows and S3 objects with all their versions.
4. Delete the Keycloak user, and the link between the user and the random log ID.
5. Write the vault ID to the delete list.

**Delete list:** it is stored outside the database backup: vault ID, record or method ID, time; for 40 days (T). After a restore it is applied before any login. If an unlock method was replaced after the backup, the old one is refused, and the key change runs again at the next unlock with the other method. The user then makes the missing method new. The restore test proves this.

Deleting one document deletes its data keys and rows first, then writes its entry in the delete list, then deletes the file. So a restore does not bring it back while the file waits. The original file of a split scan stays until the last of its documents is deleted.
