# Decisions and open points

## 5.1 Decisions for the owner

"Open" rows need an answer from the owner. The pick is our proposal. Until the answer comes, the specification uses the text in the column "Until then".

### Decided

| No. | Question | Decision |
|---|---|---|
| D1 | When is data readable on the server? | **DECIDED 23.12.2026:** the AI may read data for the analysis |
| D2 | Where does the code live? | **DECIDED 23.12.2026:** `artyomsv/scrivener`, public during development, private later. Strict licence from day one. Rules: 5.4 |
| D9 | Where is data locked and opened? | **DECIDED 23.12.2026:** on the server, in memory only, in a short session opened with the vault code (D21). A printed recovery key is the backup. No operator key |
| D12 | Which stack? | **DECIDED 23.12.2026:** like code-spire: Java 25, Quarkus, Gradle, React. Without Kafka and event sourcing. A mix with Spring Boot was rejected |
| D18 | Which object format does the Git repository use? | **DECIDED 23.12.2026:** SHA-256 object IDs |
| D17 | Which brand book do we use? | **DECIDED 23.12.2026:** "The Grid", orange on pale sky: [design/brand/BRAND.md](../design/brand/BRAND.md). The symbol has no letter in it, so the name (D13) can still change |
| D21 | How does the user open the vault? | **DECIDED 23.12.2026:** with a random **vault code** of 160 bits, entered at each unlock. The app makes it; the user keeps it in any password app or on paper. No passkey in the first version, and no dependence on one device, browser or password app. The printed recovery key stays as the second way. Reason: passkeys kept in a password manager gave no PRF value on a phone and on Windows 10. Cost: a code that is pasted by hand can be stolen by a false website; a passkey cannot |
| D15 | Which device do you use each day, and for the tests? | **DECIDED 23.12.2026:** start with a phone, then a computer. A password app filled in the vault code on both (D21) |
| D16 | May container images be in a public registry? | **DECIDED 23.12.2026:** yes, public packages on `ghcr.io`, like code-spire. A check for secrets and private files runs before each push. Decide again before the repository becomes private, because a public package can never become private |
| D20 | Which version of the app layout do we build? | **DECIDED 23.12.2026:** version 1, "The Desk": navigation on the left; list, paper and values side by side. The target pictures and HTML are in [design/reference](../design/reference/README.md) |
| D19 | Which branches exist? | **DECIDED 23.12.2026:** one trunk branch, `master`. Short work branches, feature flags for unfinished work |

### Open

| No. | Question | Pick | Other option | Until then | Needed before |
|---|---|---|---|---|---|
| D3 | Which AI provider by default? | Swiss-hosted open model, if spike 3 passes. Claude only with user consent | Claude first: the data goes outside Switzerland | Both speak through one interface; no default is built in | Step 3d |
| D4 | Who uses it first? | Only you. Invited households after the security and law gate (architecture.md, section 4.12), on the host of D10 | Public start at once | Only the owner | Step 6 |
| D5 | How does the return reach the canton? | Fill guide first; electronic filing later | Ask for the Zurich connection now and build it in the MVP | Fill guide | Step 5b |
| D6 | What are the final host names of the app and of Keycloak? | Choose both together, before step 2c of the build ends. A password app fills in the vault code only on the known host | Change later, and each user changes the website in the password app | `localhost` names, only `TEST-` data | First real data |
| D7 | Which tax cases must the MVP finish? | Tax year 2026, employees with children, German papers | Also foreign property now: more value, much more work | The pick | Step 5a |
| D8 | Who approves official sources (corpus editor)? | You, in the MVP | A paid tax expert | The pick | Step 4a |
| D10 | Where does production run for other users? | Swiss cloud with ISO 27001, 27017 and 27018, for example Exoscale. Prove gVisor there first | DOKS in Frankfurt: no Swiss region, and no 27017 / 27018 found | Local Docker and Kubernetes | Step 6 |
| D11 | When do we get the ISO certificate? | Work by ISO rules from day one; pay for the audit when there are paying users or a bank partner | Certificate before the first external user: more trust, but more cost and time | The pick | Step 6 |
| D13 | What is the final product name? | A new name, decided before D6. Check Swiss, EU and US trade mark registers and the domain first. The working name is also used by other software | Keep the working name after a lawyer's check | "Scrivener" only in one text key; no code name, table or path holds it. The brand must not depend on it | D6 and D17 |
| D14 | May the server finish an import that you started, after the vault locks? | Yes: it keeps the data keys of exactly these documents in memory for max 12 hours (T), never the vault key. "Stop jobs", "Lock everywhere" or a restart drops the keys | No: jobs wait for the next unlock, and the app shows how many wait | The base rule: a job may start only while its vault is open | Step 3b |

**Goal set by the owner (23.12.2026):** if the database or the file storage is stolen, the data stays encrypted and not readable. AI analysis of the data is permitted.

**Compliance wish of the owner (23.12.2026):** FINMA, ISO/IEC 27001, 27017 and 27018. See compliance.md for what this means.

## 5.2 Assumptions (say if one is wrong)

1. "Not possible to restore the data" is about *stored* data. A job may read data for a short time after the user agrees.
2. If a user loses all keys, the data is lost. This is wanted.
3. The product is for private persons, first for tax in Zurich. Later it may process other documents and serve other countries (owner, 23.12.2026). The name is one English word, without "tax" or "Swiss".
4. One user has one vault. The partner gets access in a later step.

## 5.3 Not verified

| Point | How to close it |
|---|---|
| Terms, price and tests for the Zurich filing connection. Can a user import an eCH-0119 file? From when does Zurich accept eCH-0278? | Ask the tax office (address in leaflet 109c.3) |
| Liability, permits, copies of official guides, retention of the access log | Lawyer |
| gVisor or Kata on the Kubernetes of the chosen host (Exoscale, DOKS) | Before D10 is decided: support of the host, or a test node. Fallback: k3s on virtual machines of the host |
| Quality and price of Swiss-hosted AI models | Spike 3. Ask the provider in writing: Beta terms, rate limits, notice time before a model is removed |
| Filling of the vault code by other password apps, and in Firefox and on Android. No result yet ([record](spikes/spike-1-vault-code.md)) | Spike 1 |
| OCR time, virus scan and temporary files of the tools on the target host and with gVisor. OCR with scanned papers is measured on a local machine: [record](spikes/spike-2-ocr.md). Other results: [UNVERIFIED.md](UNVERIFIED.md) | Spike 2 |
| Tink: import of a key pair made with `DeriveKeyPair`, and the same bytes in Java and Python. Works in the trial ([run](https://github.com/artyomsv/scrivener/actions/runs/51494358072)) | Tests of the product code: part 01, slices K03 and K18 |
| Large raw request bodies in Quarkus and in the proxy: no temporary file on disk | Test in step 2d |
| Author history of each file that we copy from code-spire | `git shortlog` on the full history, before the copy |

## 5.4 Rules while the repository is public

1. Licence: "All rights reserved" (source visible, no right to use, copy or sell). A lawyer checks the text before launch. GitHub users can still view and fork a public repository.
2. No real tax papers, no private data, no secrets. Secret scan runs before each commit and in CI.
3. No self-hosted runner for this repository. A stranger could try to run code on a private network through a pull request.
4. No outside contributions, so all rights stay with the owner.
5. Going private later does not take back [public forks](https://docs.github.com/en/pull-requests/collaborating-with-pull-requests/working-with-forks/what-happens-to-forks-when-a-repository-is-deleted-or-changes-visibility) or copies.
6. Go private at the latest before the first external user. Each CI check must also work as a plain command with an exit code, because some GitHub security functions are free only for public repositories.

## 5.5 Technical decisions

These rows are the technical base of the specification ([spec/README.md](spec/README.md)). The owner can change each one. A change here must also change the specification.

| No. | Topic | Decision | Reason |
|---|---|---|---|
| TD1 | Unlock methods | Each unlock method has an HPKE key pair made from its unlock secret. The vault key is sealed to the public key. The method list has a check value made with a key from the vault key | A new vault key can be locked for a method that is not present. A changed public key is seen |
| TD2 | Job results | No key pair for the vault. A job gets a result secret at creation, stored locked under the vault key. The sandbox locks its result with a key per attempt | HPKE base mode does not prove who sealed a result |
| TD3 | Instances | One `vault-service` instance in the MVP. It holds open vaults in memory until the lock. Every key use checks the session row | Search and jobs work between requests, and a lock works at once |
| TD4 | Jobs and lock | A job may start only while its vault is open; otherwise it goes to "waiting for unlock" | Base rule. D14 can add to it |
| TD5 | Agent | A small own tool loop in Java in the sandbox, with exactly 5 tools. No harness program, no shell | The strengths of a harness (shell, file changes) are what we forbid. The harness adapters do not speak the format of the Swiss provider |
| TD6 | Gateway | The model proxy becomes the "gateway": two fixed routes (AI provider, job channel), strict request schema, token counting, budget. Sandbox A has no AI route, sandbox B has it | A hostile file cannot reach the AI route or the internet |
| TD7 | Reuse | Copy and adapt a part of the code-spire code. No dependency on its modules. One exception: templates of Keycloak, only for our theme of the login pages (part 09, section 11.3), each with a line in `NOTICE` | Its interfaces are made for Git work |
| TD8 | Database roles | The application roles never own tables. Row-level security is FORCED. Every vault read runs in a transaction that sets the user | A table owner bypasses row-level security |
| TD9 | Uploads | Raw streams, never multipart, never on disk in readable form | Multipart parts go to disk by default |
| TD10 | Crypto library | Google Tink for HPKE and streaming AEAD, in Java and Python. Versions and suites are pinned in the specification. Bouncy Castle is the second choice for Java | Java 25 has no HPKE |
| TD11 | Framework | Quarkus 3.40 LTS. A version that nobody checked is marked "check when the build starts" | Longest support today: until 30.09.2027 |
| TD12 | Images | Public packages on `ghcr.io`, pushed by the workflow token, found by digest only (D16) | The repository is public, so the images show nothing new. No extra account and no stored token |
| TD13 | User interface | One origin, strict content security policy, English and German, light and dark, WCAG 2.1 AA. Only token names, never colours | The browser makes the unlock key. The brand book is D17 |

## 5.6 Rule for IDs

After the first GitHub issue cites an ID (FR, NFR, D, TD, or a code in the specification), it is never reused or renumbered.
