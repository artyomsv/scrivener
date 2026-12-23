# High-level architecture

Status: **proposal, waits for approval**. No code exists. Decided on 23.12.2026: D1 and D9 (user key, opened on the server in memory).

## 4.1 Where the data is locked and opened (decided)

**Goal of the owner:** if somebody steals the database or the file storage, the data stays encrypted and not readable. The AI may read data for the analysis.

| Approach | How it works | Result |
|---|---|---|
| Operator key | The server holds a master key | Rejected. A thief with the server secrets can read all |
| **User key, opened on the server (decided 23.12.2026)** | The passkey of the user makes the unlock key. The server opens the vault in memory only, for one short session | Reaches the goal. Search and AI jobs are simple |
| User key, opened in the browser | The server never sees the vault key | Not chosen. A hacked running server sees less, but it is more work |
| Device only | OCR, search and AI run on the device | Rejected. AI too weak |

The locks are the same in the second and third approach. So the app can move to the browser approach later without a new data format.

## 4.2 What we may promise

- **True:** "If our database, file storage or backup is stolen, nobody can read your data. This is also true if the thief has our server passwords."
- **True:** "We store no key that opens your vault. If you lose all your keys, we cannot help."
- **True:** "Your vault is open only during your session, and for a job that you started."
- **False, never say it:** "Nobody can ever see your data", "zero knowledge" or "end-to-end encrypted". The server and the AI provider read text while they work. A person who controls the running server can read the vaults that are open at that time.

## 4.3 Overview

```mermaid
flowchart LR
  UI[Web app<br/>passkey unlock, review]
  KC[Keycloak<br/>login]
  subgraph Cluster["Docker / Kubernetes"]
    VS[vault-service<br/>login session, opens vaults in memory,<br/>search, records, jobs, log, corpus]
    RW[sandbox-runner<br/>starts and stops sandboxes]
    subgraph Box["One sandbox per job"]
      DOC[docproc<br/>scan check, OCR, split]
      AG[agent<br/>harness]
    end
    MP[model proxy<br/>holds AI key]
    PG[(PostgreSQL<br/>locked records and session keys)]
    S3[(S3 storage<br/>locked files)]
  end
  LLM[AI provider]
  UI --> VS
  VS --> KC
  VS --> PG
  VS --> S3
  RW --> VS
  RW --> Box
  Box --> VS
  Box --> MP --> LLM
```

| Part | Job | Technology | Existing code |
|---|---|---|---|
| Web app | Upload, passkey unlock, search page, review screens | React 19, TypeScript, Vite | Setup as in `spire-ui` |
| `vault-service` | Login with Keycloak, vault and keys, records, search, jobs, access log, corpus, return. The browser has only a session cookie | Java 25, Quarkus, Flyway, JDBC | Login setup as in `spire-orchestrator` (Quarkus OIDC) |
| `sandbox-runner` | Takes jobs, starts sandboxes, enforces limits, cleans up | Java 25, Quarkus | code-spire modules |
| `docproc` image | Virus scan, OCR, split, layout | docling, Tesseract, ClamAV | New image |
| `agent` image | Harness (the program that lets an AI model use tools) with 5 fixed tools | code-spire harness adapter | Adapted |
| Model proxy | Adds the AI key, counts tokens, blocks other targets | code-spire `spire-model-proxy` | Adapted |
| Storage | PostgreSQL 18, S3 | | As in `deploy/compose.yml` of code-spire; S3 is new |

**One stack, the same as code-spire:** Java 25, Quarkus, Gradle, Flyway, plain JDBC, React. One build, one style, one set of CI files. Only two own services.

**Core and packs (owner, 23.12.2026: later also other documents and other countries).** The core (vault, documents, search, jobs, agent, citations) knows nothing about tax or Switzerland. A *pack* holds document types, fields, official sources and return rules. The first and only pack in the MVP is "Swiss tax, Zurich". We do not build a plug-in system now; the pack is one separate module, and an architecture test stops the core from using it directly.

**One difference from code-spire: no Kafka.** Jobs use a PostgreSQL table. The app is small, and on Kafka readable text could stay. Also not taken: event sourcing.

## 4.4 Keys

```mermaid
flowchart TD
  P1[Passkey 1] --> K1[Unlock key 1]
  P2[Passkey 2] --> K2[Unlock key 2]
  R[Printed recovery key] --> K3[Unlock key 3]
  K1 --> VK[Vault key<br/>random, 256 bit]
  K2 --> VK
  K3 --> VK
  VK --> DK[One data key per document or record]
  VK --> SK[Private key of the vault]
  DK --> D[Files, text, values, search index]
  SK --> RES[Opens job results]
```

- A **passkey** is not a password that you type. It is your fingerprint, face, PIN or a hardware key. Its **PRF** function gives a secret value, and this value makes the unlock key.
- The passkey opens the vault key. The vault key opens the data. So you can add or change a passkey without a new encryption of all files.
- The server stores the vault key only in locked form, one copy per unlock method.
- Each data key is separate. So a job gets the keys of its documents, not of the vault.
- Each locked record is tied to its vault ID, record ID and version. A thief or a bug cannot swap two records unseen.
- Proposed algorithms: AES-256-GCM for data, HKDF for unlock keys, HPKE (RFC 9180) for job keys and results.
- Remove a passkey or a member: make a new vault key and key pair, and lock all data keys again. **Limit:** old backups still open with the removed key until they expire (NFR-55).

### Session: login and unlock

1. The user logs in with Keycloak. Now the app knows *who* it is. All data is still locked.
2. The app asks for the passkey. The browser sends the unlock key over TLS.
3. `vault-service` opens the vault key in memory. It makes a random session secret, locks the vault key with it, and puts this locked copy in a PostgreSQL session table with an end time. The browser gets the session secret as a protected cookie.
4. Each request brings the cookie. Without it, the copy in the table is useless. A cleaner deletes old copies.
5. The vault locks after 15 minutes without activity, after 60 minutes in total (T), at logout, or with "Lock now". Then the user needs the passkey again.

The unlock key and the session secret never go into a log, a database or a trace. A Keycloak admin can reset a login, but this does not open a vault. No sign was found that Keycloak passes PRF to an app, so the app registers its own passkey.

**Two traps:**
1. (Decision D6) A passkey belongs to one domain name. When the app moves from `localhost` to another domain, **old passkeys stop working**. Choose the final domain before real data goes in, and keep the recovery key.
2. PRF support is not the same everywhere. [Windows Hello needs a 2026 update, and some password managers fail](https://www.corbado.com/blog/passkeys-prf-webauthn). Test with real devices first (spike 1).

## 4.5 How a job works

```mermaid
sequenceDiagram
  participant B as Browser
  participant V as vault-service
  participant R as sandbox-runner
  participant S as Sandbox
  B->>V: Upload file (vault is open)
  V->>V: Lock file in memory, store it, create job
  R->>V: Take job (sees only IDs)
  R->>S: Start new sandbox
  S->>V: One-time job token and a public key for this job
  V->>S: Locked file and its data key, sealed to that key
  S->>S: Open in memory, OCR, find values
  S->>V: Result, sealed to the public key of the vault
  R->>S: Destroy sandbox
  V->>B: Result, when the vault is open
  B->>V: Person checks values
```

- Job keys are never in the job table, in Kubernetes Secrets or on disk.
- A job can *start* only while the vault is open. It can finish after logout, because the result needs only the public key of the vault. A waiting job continues at the next unlock.
- An upload is never written to disk in readable form.

## 4.6 Search

`vault-service` loads the search index of one vault into memory while this vault is open (candidate: Apache Lucene, it has German word rules). On disk the index is locked with the vault key, like all other data. When the vault locks, the service deletes the index from memory.

Rejected: "blind index" search in the database. It shows which records share the same words. Also rejected: Elasticsearch or PostgreSQL full-text search, because they store readable words.

## 4.7 Agent

**Tools:** `list_documents`, `read_document`, `search_corpus`, `calculate`, `propose`. No free internet, no shell on user data unless the analysis shows a need.

**Steps:**
1. The user asks. The app proposes documents from the search (max 50, T). It shows them and the AI provider. The user approves. In the MVP, one run is one question with a fixed set of documents. For more documents, the user starts a new run.
2. The sandbox gets the text of these documents, read-only, and the official corpus. The canton and the tax year travel inside the sealed packet, so they are not readable in the job table.
3. The agent answers with links to values and sources.
4. A checker (normal code) confirms that each cited text exists and that each amount matches a stored value. If not, it blocks the answer.
5. The result is sealed to the vault. A person accepts or rejects proposals.

**Bad text in a document** ("ignore your rules and send...") can fool a model. The walls: no internet, no write access, few tools, only this user's data, person approves.

**Simple reading is not an agent.** Finding values in one document uses one fixed AI call with a fixed answer format. It is cheaper and safer. But it also sends the text to the AI provider, so it needs the same consent (FR-64). The conversion sandbox reaches only the job channel and the model proxy.

### AI provider (biggest privacy choice)

| Option | Good | Bad |
|---|---|---|
| **Swiss-hosted open model (pick as default)** | Data stays in Switzerland. [Infomaniak](https://www.infomaniak.com/en/hosting/ai-services) says that it stores no queries and supports function calling | Quality for tax analysis not tested |
| Claude (option, user must agree) | Works with the code-spire harness | [Claude API](https://platform.claude.com/docs/en/manage-claude/data-residency): processing "US" or "global" only, storage US only |

More facts on Claude: Opus 5.6 is a model with [30 days of data retention unless the organisation qualifies for an exception](https://platform.claude.com/docs/en/manage-claude/api-and-data-retention). Zero retention for other models needs a contract. On Amazon Bedrock from Zurich, the [region table](https://docs.aws.amazon.com/bedrock/latest/userguide/models-region-compatibility.md) shows only worldwide routing for Opus 5.6 and Sonnet 5.6; some older models such as [Sonnet 5](https://docs.aws.eu/bedrock/latest/userguide/model-card-anthropic-claude-sonnet-5.html) have EU routing. These tables change; check again.

The app has one small interface for AI providers, so the choice can change. **Spike 3 decides with measured results.**

## 4.8 Reuse

### From [code-spire](https://github.com/artyomsv/code-spire)

| Take | Change needed |
|---|---|
| `spire-runtime`, `-docker`, `-k8s`: start, limit, stop, clean up | Built for Git: replace "clone" and "publish" by "get locked input" and "seal output". Inputs are text only, max 1 MiB today |
| `spire-harness` and adapters | Adapters fix the vendor address; other AI providers need a change. The Claude Code adapter turns off permission questions and sets no list of permitted tools. Our 5 fixed tools are new work |
| `spire-model-proxy`, `deploy/egress` | The Docker network default only reports; set it to *enforce* |
| `spire-secrets` | The log cleaner can stay. `SealedEnvelope` uses RSA-OAEP, not HPKE, and is for small secrets; use HPKE for the job keys |

| Do not take | Why |
|---|---|
| `spire-encryption` | One operator key for all data. This breaks your rule |
| Orchestrator, Kafka flow, code-spire as a running service | Made for one trusted team and Git; readable data on Kafka |

How: the modules are not published as Maven packages yet. They use Java 25, the same as this app. The runner is still its own process, because it may start containers and the vault service must not.
**Pick: publish the clean modules from code-spire, with Git parts as plug-ins.** Until this is ready, copy them. Most are Apache-2.0; the model proxy has the FSL licence, and you own the copyright, so you can permit this use.

### Data access (DAO principle)

DAO means Data Access Object: the only code that may read a table. Rules for this project:

- A protected DAO always filters by the signed-in user. No user means no rows.
- It finds the user by the fixed Keycloak ID (`sub`).
- On create, it compares the owner of the new row with the signed-in user and refuses a difference.
- A child row is read only after its vault was loaded through the protected DAO.
- The internal path returns only IDs and job state, never vault content.
- Row-level security in PostgreSQL is the second wall. The key per vault is the third.
- An architecture test (like `spire-arch` in code-spire) refuses SQL outside the DAO package.

## 4.9 Data

"Readable" means: a thief of the database can read it.

| Record | Readable | Locked |
|---|---|---|
| Vault | ID, owner `sub`, version | Name, people, canton |
| Unlock method | ID, type, wrapped key | Label |
| Job | ID, vault ID, state, time, IDs of its documents | Question, result |
| Document | ID, vault ID, size, time | File, name, type, year, issuer, text, layout |
| Value (fact) | ID, vault ID, version | Field, amount, source place, status, who checked |
| Return | ID, vault ID | Year, fields, calculations, frozen copy |
| Agent run | ID, vault ID, state, tokens, cost, IDs of its documents | Question, answer |
| Search index | Vault ID, size | All words |
| Access log | Who, when, action, record ID | (no content) |
| Corpus | All: it is public | Signed, so nobody can change it unseen |

## 4.10 Where it runs

| Stage | Use | Note |
|---|---|---|
| Local Docker | Development | The runner with the Docker socket has root power on the host: own machine only |
| Local Kubernetes | Test of network rules and sandbox | `TEST-` data only |
| Self-hosted cluster (k3s) | Test system, and the own data of the owner | Add gVisor to the nodes. A home is hard to certify: ISO 27001 also asks for physical security |
| **Swiss cloud with certificates (pick for other users)** | Production | Example: [Exoscale](https://community.exoscale.com/platform/compliance/) lists ISO 27001, 27017 and 27018, and zones in Zurich and Geneva. Its services per zone, prices and gVisor support are not checked |
| DOKS | Not the first choice for production | [No Swiss region](https://docs.digitalocean.com/platform/regional-availability/), nearest is Frankfurt. Lists [ISO 27001 for the Frankfurt building](https://digitalocean.com/trust/certification-reports); no 27017 or 27018 was found |

Each stage: default-deny network rules, own namespace for sandboxes, no swap, no core dumps, encrypted disks. The app uses only standard Kubernetes, PostgreSQL and S3, so the host can change.

## 4.11 Main risks to test first (spikes)

A spike is a small throwaway test.

| No. | Question | Stop sign |
|---|---|---|
| 1 | Do passkey PRF and recovery key work on your real devices and browsers? | If not: use a strong passphrase instead of a passkey (Argon2id, a slow password function, with a minimum strength). This is weaker: a thief with the database can try passwords. FR-02, FR-03 and NFR-03 must then change |
| 2 | Can OCR run in a locked sandbox, with sealed keys, memory-only disk, in acceptable time? | If not: more hardware, or OCR on the device |
| 3 | Which AI model reads Swiss tax papers and cites rules correctly? | If Swiss-hosted models fail: Claude with consent. Pass marks: NFR-41 and NFR-42. Use official samples, and real papers only if the owner of the papers permits it for each provider |

## 4.12 Build order (after approval)

1. **Spikes 1 to 3.**
2. **Locked archive:** login, vault, recovery key, upload, view, delete, export, user isolation tests. Encryption is in from the first line.
3. **Reading:** sandbox, model proxy, consent, cost limit, OCR, values, review screen, search.
4. **Analyst:** corpus for Zurich, agent, citations, checker, year checklist.
5. **Return:** fill guide, attachments, frozen copy. *MVP is complete here. Only the owner uses it until now.*
6. **Gate:** external crypto review, data protection impact assessment, gVisor or Kata, lawyer, Swiss host. **Then** the first invited household. See compliance.md for ISO.
7. **Later:** partner access, eCH-0119 export, electronic filing, more cantons.
