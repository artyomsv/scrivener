# 04 Jobs and sandbox

Status: design phase, 23.12.2026. No code exists. Numbers with (T) are targets that we propose. They are not measured. "Not verified" marks a fact that nobody tested.

Names, states, codes, paths and limits come from [README.md](README.md). This part explains how they work. It does not repeat the tables there.

Contents: 1 Scope. 2 Overview. 3 Job record. 4 Create, claim, lease. 5 Tries, cancel, lock. 6 Internal listener. 7 `/internal` bodies. 8 `/job` bodies. 9 Proof of the sandbox. 10 Job packet. 11 Job result. 12 Result intake. 13 Runner. 14 Runtime interface. 15 Docker arm. 16 Kubernetes arm. 17 Network walls and probe. 18 Admission policy. 19 Gateway. 20 `docproc` image. 21 `agent` image. 22 Limits and configuration. 23 Clean-up. 24 Failure table. 25 D14, not decided. 26 Reuse. 27 Spike 2. 28 Tests. 29 Not verified. 30 Build slices.

Requirements: FR-22, FR-25, FR-32, FR-34, FR-71, FR-91, FR-92, NFR-04, NFR-07, NFR-20 to NFR-27, NFR-52, NFR-60, NFR-62.

---

## 1. Scope

| Topic | Here | Elsewhere |
|---|---|---|
| Job engine, lease, tries, intake order | yes | Columns and SQL types: [02](02-data-model.md) |
| `/internal` and `/job` | yes | `/api/jobs` bodies: [03](03-api.md) |
| Job packet and result: fields | yes | Bytes, `info`, check data, key derivation: [01](01-keys-and-sessions.md) |
| `docproc`: image, process, limits | yes | What OCR extracts, text layout: [05](05-documents-and-search.md) |
| `agent`: image, process, limits | yes | Prompts, tools, answer format, budget numbers, prices: [06](06-ai-analyst.md) |
| Network policies of the sandbox namespace | yes | All other namespaces, certificates, Helm: [09](09-build-deploy-operate.md) |
| Spike 2: plan for the sandbox questions | yes | Record form for all spikes: [10](10-testing-and-quality.md) |

---

## 2. Overview

Five rules carry the design:

1. **One job, one attempt, one unit.** A unit is one sandbox and one gateway. It is new for each attempt and is destroyed after it, also after an error. Nobody keeps a unit to look into it.
2. **The runner is a hand without eyes.** It sees job IDs, types, limits and codes. It never sees a packet, a data key, a file, a file name or a vault ID.
3. **The sandbox has one door.** It reaches its own gateway and nothing else.
4. **The gateway has fixed doors.** Unit A: the job channel. Unit B: the job channel and one address of one AI provider.
5. **Every write names the attempt.** An old attempt can change nothing.

```mermaid
sequenceDiagram
  participant V as vault-service
  participant R as sandbox-runner
  participant G as gateway
  participant S as sandbox
  R->>V: POST /internal/jobs/claim
  V->>V: open vault? consent? reserve cost. attempt + 1, STARTING
  V-->>R: job ID, attempt, type, limits, job token
  R->>G: start with job token and unit certificate
  R->>S: probe the network walls, then start the work
  S->>S: make a key pair
  S->>G: POST /job/v1/key (public key)
  G->>V: same, plus job token
  V->>V: vault still open? store public key, RUNNING
  V-->>S: sealed packet (through G)
  S->>G: GET /job/v1/inputs/1
  G->>V: same, plus job token
  V-->>S: locked bytes (through G)
  S->>S: open in memory, work
  S->>G: PUT /job/v1/outputs/1..n, POST /job/v1/result
  G->>V: same, plus job token
  V->>V: RESULT_STORED
  loop every 15 s
    R->>V: heartbeat, answer CONTINUE or STOP
  end
  R->>V: POST .../end (end code, token counts)
  R->>R: destroy the unit
  V->>V: result intake, if the vault is open
```

---

## 3. Job record

### 3.1 What a job holds

Part 02 owns the tables `vault.job`, `vault.job_attempt` and `vault.job_result` ([02, section 6.10](02-data-model.md)). This is how the engine uses them:

| Table | Column | Use |
|---|---|---|
| `job` | `attempt`, `tries` | `attempt` counts claims, `tries` counts technical failures. Both start at 0 |
| | `due_at` | Earliest next claim |
| | `lease_owner`, `lease_until` | Runner and end of the lease. Set only in `STARTING` and `RUNNING` |
| | `hard_stop_at` | Latest end of the present step: first the start, then the work |
| | `reserved_micros` | Above 0: the cost of the last attempt is not settled yet |
| | `locked_content` | Work description (3.2) |
| | `locked_result_secret` | Result secret. **In a `FAILED` or `CANCELLED` job it also means: the end is not handled in the vault yet** (12.4) |
| `job_attempt` | `token_hash`, `token_expires_at` | SHA-256 of the job token; end of its first use |
| | `public_key`, `key_given_at`, `pod_id` | First public key wins. `pod_id` is the proven pod UID |
| | `ended_at`, `end_code`, token counts | End of the attempt |
| `job_result` | `result_object_id`, `part_object_ids` | Output 0 and outputs 1 to n |

**In memory only: the attempt list.** For each running attempt the service holds: input number to S3 object, output number to S3 object, and the number of packets given. It holds no key and no content. It works after a lock. After a restart of `vault-service` it is gone (8.2, 8.3).

**The locked result is an S3 object, not a column.** Reason: a result can arrive after the lock. Then only the worker role may write, and this role must never touch a `locked_` column (README, section 7).

### 3.2 Work description (`parameters` in `locked_content`)

| Type | Content |
|---|---|
| `SCAN` | Upload ID |
| `OCR` | Upload ID, first page, last page, pages without a text layer, languages |
| `STATEMENT_IMPORT` | Upload ID, pages with barcodes, schema name |
| `SPLIT` | Upload ID, page set IDs, pack ID and version |
| `EXTRACT` | Document ID, page set IDs, page range, pack ID and version, use of page images |
| `QUESTION`, `YEAR_ANALYSIS` | Agent run ID, corpus release ID |

A test (section 28) checks that no such value is in a readable column.

---

## 4. Create, claim, lease

### 4.1 Create

`JobService.create(NewJob)` runs inside the transaction of its caller, so a job exists only if its record exists.

1. The vault must be open in memory, and its session row must be valid.
2. The caller holds the row of the vault (part 02, rule R4). A second active job with the same type and work description is refused with `state_conflict`. The database cannot check this, because the description is locked.
3. Make a random job ID and a random 256-bit result secret. Lock the work description with its own data key, and the result secret with the vault key, as part 01 says.
4. Insert the row in state `QUEUED`, `due_at = now()`.
5. After the commit, add a `job` item to the change feed (part 03).

### 4.2 Claim

The runner asks every 3 s (L32) for each free place. Only one claim runs at a time: a Java lock is enough, because exactly one instance runs. A claim has two steps. The basic SQL is in [02, section 13.4 and 13.5](02-data-model.md); this part adds the job types, the order and the open cost.

**Step A: find candidates.** Worker role. `:open` is the list of vaults that are open in memory now; it is never read from the database.

```sql
SELECT j.id, j.vault_id
  FROM vault.job j
 WHERE j.state = 'QUEUED'
   AND j.due_at <= now()
   AND j.reserved_micros = 0                      -- the attempt before is settled
   AND j.type = ANY (:types)
   AND j.vault_id = ANY (:open)
   AND (SELECT count(*) FROM vault.job r
         WHERE r.vault_id = j.vault_id
           AND r.state IN ('STARTING', 'RUNNING')) < :parallel_per_vault
 ORDER BY CASE j.type WHEN 'QUESTION' THEN 1 WHEN 'SCAN' THEN 2 WHEN 'SPLIT' THEN 3
                      WHEN 'EXTRACT' THEN 4 WHEN 'STATEMENT_IMPORT' THEN 4
                      WHEN 'OCR' THEN 5 ELSE 6 END,
          j.due_at, j.id
 LIMIT 10;
```

**Step B: take the first one that fits.** One transaction per candidate with the application role. `docvault.sub` is the user of this open vault, because the reservation needs the monthly limit of the user ([06, section 5.2](06-ai-analyst.md)).

| Step | Check | If not |
|---|---|---|
| 1 | The vault still has a valid session row | Vault counts as locked: section 5.4. Next candidate |
| 2 | AI jobs: the consent is `ACTIVE` for this provider and purpose | `FAILED`, `consent_missing` |
| 3 | AI jobs: reserve the budget of this attempt | `FAILED`, `ai_limit_reached`. If the sum cannot be read, the claim gives 503 and no job starts |
| 4 | Write the claim. 0 rows: another change was faster | Roll back. Next candidate |

```sql
UPDATE vault.job
   SET state = 'STARTING', attempt = attempt + 1, lease_owner = :runner, started_at = now(),
       lease_until = now() + :lease, hard_stop_at = now() + :token_ttl, reserved_micros = :reserved
 WHERE vault_id = :vault AND id = :id AND state = 'QUEUED'
RETURNING attempt;

INSERT INTO vault.job_attempt (job_id, attempt, vault_id, runner_id, token_hash, token_expires_at)
VALUES (:id, :attempt, :vault, :runner, :token_hash, now() + :token_ttl);
```

The job token is 32 random bytes, base64url in JSON. Only its SHA-256 is stored. The answer to the runner is the only place where the token exists outside the unit. If the answer is lost, the lease ends and the job is tried again.

If no candidate fits, the answer is 204. The runner asks again after 3 s.

The claim is written **before** the unit exists. So a crash can leave a lease without a unit, but never a unit that nobody knows.

### 4.3 Lease

- All times come from the database clock. No process compares its own clock with a stored time.
- Heartbeat every 15 s, lease 90 s (L33). At start, `vault-service` and the runner refuse a lease shorter than 4 heartbeats.
- Heartbeat, end, output, result and sweep use the worker role, because the vault can be locked. They write only the columns that [02, section 7.2](02-data-model.md) permits.
- A heartbeat is the statement below. If it changes no row, the service reads the job: the same attempt in `RESULT_STORED` or `DONE` gives `CONTINUE`, because the unit is ending by itself. All else gives `STOP`.

```sql
UPDATE vault.job SET lease_until = now() + :lease
 WHERE id = :id AND attempt = :attempt AND lease_owner = :runner
   AND state IN ('STARTING', 'RUNNING');
```

- **The runner also ends itself.** If no heartbeat worked for one lease time, it destroys the unit without asking. So two units of one job never work at the same time for longer than one heartbeat.
- `LeaseSweep` runs every 30 s. It takes jobs in `STARTING` or `RUNNING` whose `lease_until` or `hard_stop_at` is over. It ends the attempt by the rules of section 5: `sandbox_lost` for the lease, `sandbox_start_failed` or `job_timeout` for the hard stop in `STARTING` or `RUNNING`.
- After a start of `vault-service`, the first sweep waits for one lease time, so that living runners can report.
- "Cannot read" is not "no lease". After a database error the sweep changes nothing.

### 4.4 Which vault is open

`OpenVaults` ([01, section 11.1](01-keys-and-sessions.md)) is the only source. The job engine needs three things from it:

| Call | Use |
|---|---|
| `Set<VaultId> openNow()` | Filter of the claim |
| `withVault(VaultId, VaultWork<T>)` | Opens data keys, locks the result secret, makes the keys of an attempt. Reads the session row at each use. Throws `Refusal(vault_locked)` |
| Events `VaultOpened`, `VaultClosed` | Section 5.4 |

---

## 5. Tries, cancel, lock

### 5.1 End of an attempt

Two reports can end an attempt: the sandbox (`/job/v1/result`) and the runner (`.../end`). The first one that fits decides. `JobEngine.endAttempt(jobId, attempt, endCode)` is the only place that ends an attempt. It sets `ended_at` and `end_code`, clears the lease, and changes the state:

| End code | Vault open | Next state | `tries` | `due_at` |
|---|---|---|---|---|
| `ok` | any | `RESULT_STORED` (already set by the sandbox) | same | - |
| `ok` from the runner, but no result was accepted | any | as `sandbox_lost` | | |
| `vault_locked` | - | `WAITING_UNLOCK` | same | now |
| `cancelled` | any | `CANCELLED` | same | - |
| Code with "try again: yes" (README 10.3), `tries + 1 < 3` (L35) | yes | `QUEUED` | + 1 | now + 30 s, then + 2 min |
| same | no | `WAITING_UNLOCK` | + 1 | same |
| same, `tries + 1 = 3` | any | `FAILED` | + 1 | - |
| Code with "try again: no" | any | `FAILED` | same | - |

`signatures_too_old` uses a fixed pause of 1 hour (T), because the daily job must run first.

A new attempt always needs a new unit, a new job token, a new public key and a new packet. Outputs of the old attempt are deleted.

### 5.2 Cost of an attempt

Each attempt reserves its own budget and is settled alone, once. Rules and SQL: [06, section 5.3](06-ai-analyst.md) and [02, section 13.5](02-data-model.md).

- The settlement waits for the runner report (`.../end`), because only the runner has the counters. It sets `reserved_micros` to 0. So a repeated report changes nothing.
- No report 2 minutes after `ended_at` (T): `LeaseSweep` charges the full reservation. The job is not claimed again before that.
- No report, or `countsComplete: false`: the full reservation is charged.
- Zero calls cost zero.

### 5.3 Cancel, retry

| Action | Effect |
|---|---|
| `POST /api/jobs/{jobId}/cancel` | Any state before the last three goes to `CANCELLED` at once. The `job_result` row and then the stored outputs are deleted (the row names an object, so it goes first), and with an open vault also the result secret. A running unit gets `STOP` at the next heartbeat (max 15 s) |
| `POST /api/jobs/cancel-all` | The same for all active jobs of the user |
| Consent taken back (FR-71) | The same for all AI jobs with this consent. Works with a locked vault, because `consent_id` is readable. The result secret then goes at the next unlock |
| Delete of an upload, period or account | The same, before the first data key is deleted |
| `POST /api/jobs/{jobId}/retry` | Only for `FAILED` and `CANCELLED`, and not for `virus_found`. Makes a **new** job with the same work description (`retryOf` names the old one) and a new result secret. The old row stays. For a `SCAN`, the same transaction sets the upload back to `READING`, clears its `problem` and puts the ID of the new job in the place of the old one ([05, section 3.6](05-documents-and-search.md)) |

A cancel cannot take back text that the AI provider already has. The UI says this (part 08).

### 5.4 Lock and restart

| Event | What the engine does |
|---|---|
| Last session of a vault ends | `QUEUED` and `STARTING` of this vault go to `WAITING_UNLOCK` in one transaction; the attempts end with `vault_locked`. `tries` does not change. Their job tokens stop working. The runner gets `STOP` |
| Job in `RUNNING` at that time | Continues. It has its packet, and it can store its result |
| Vault opened | `WAITING_UNLOCK` goes to `QUEUED`. Then `IntakeRun` starts for this vault |
| Start of `vault-service` | No vault is in memory. All `QUEUED` and `STARTING` go to `WAITING_UNLOCK`. `RUNNING` stays; the lease decides |
| Session `DORMANT` is opened again by a request | Counts as "vault opened" |
| Key change starts ([01, section 16](01-keys-and-sessions.md)) | Kind `REENCRYPT`: waiting results are taken in, then all other jobs are cancelled. A relock only changes how the result secret is stored |

---

## 6. Internal listener

**Decision for README 13.3.** Port 8444 is a second HTTPS server inside `vault-service`. The class `docvault.service.job.InternalListener` starts it at application start with the Vert.x instance of Quarkus, and gives it its **own small router** with exactly the eight routes of `/internal` and `/job`.

| Point | Rule |
|---|---|
| Separation | The eight routes are not registered on the public server, and `/api` is not registered here. So nothing has to be refused by a filter |
| Work | Handlers run on virtual threads. They call `JobEngine` and `JobChannel`, never a DAO |
| Bodies | JSON of `/internal` max 64 KiB, of `/job/v1/key` max 4 KiB (T, [03, section 15](03-api.md)). Raw bodies are streamed with back pressure and counted; at the first byte over the limit the connection gets 413 and is closed 2 seconds after the answer, as in [01, section 13](01-keys-and-sessions.md). A good answer before the end of a body over 64 KiB ends its connection in the same way. After 30 s without a byte of a body, or 60 s without any traffic, the connection is closed (T) |
| Protocol | HTTP/1.1 only, so a refused body ends its own connection and no other request |
| Paths | Compared as they came, before any decoding. IDs and numbers have one spelling (`{number}` as in 19.1). Another path under `/internal/` or `/job/` is 404 `not_found`, each other path is 404 without a body. A query is 400 `malformed_request` |
| Order | Path, method and query, then the login, then the announced length, then the body. A route whose login check or work does not exist yet refuses each caller |
| Errors | The same problem format and mapper as `/api` |
| Login of `/internal` | Bearer token of Keycloak. Check signature, issuer, end time, audience `docvault-internal` and role `sandbox-runner` |
| Login of `/job` | Job token as Bearer token, compared by hash in constant time |
| TLS | Certificate from the internal CA (part 09). Not the public certificate |
| Logs | `REQUEST_ENDED` as on the public port ([09, section 16.4](09-build-deploy-operate.md)), and the job ID if it is in the path. No header, no body |

This works with Quarkus 3.40 and is tested in CI, so there is no fallback. The Quarkus management interface is not used for this; it holds health and metrics.

---

## 7. `/internal` bodies

All examples use test values.

### 7.1 `POST /internal/jobs/claim`

```json
{ "runnerId": "00000000-0000-4000-8000-0000000000aa", "types": ["SCAN", "OCR", "SPLIT", "EXTRACT"] }
```

200, or 204 without a body:

```json
{
  "jobId": "00000000-0000-4000-8000-000000000001",
  "attempt": 1,
  "type": "EXTRACT",
  "sandbox": "B",
  "jobToken": "TEST-token",
  "leaseSeconds": 90,
  "maxRunSeconds": 1800,
  "ai": {
    "provider": "TEST-provider",
    "model": "TEST-model",
    "tools": "NONE",
    "maxCalls": 3,
    "maxInputTokens": 0,
    "maxOutputTokens": 0,
    "maxOutputTokensPerCall": 4096
  }
}
```

- `ai` is missing for sandbox A. `tools` is `NONE` or `AGENT`.
- There is no vault ID, user, size or page count in the answer. So the runner cannot see which jobs belong together.
- `sandbox` follows from the type. The runner checks it against its own table and refuses a difference with `internal_error`.

### 7.2 `POST /internal/jobs/{jobId}/attempts/{attempt}/heartbeat`

Request: `{ "runnerId": "...", "phase": "STARTING" }`. `phase` is `STARTING`, `WORKING` or `ENDING`; it is for the operator page only.

Answer: `{ "action": "CONTINUE", "leaseSeconds": 90 }` or `{ "action": "STOP" }`.

`STOP` comes when the job is cancelled, locked before the packet, taken by another attempt, or unknown. The answer has no reason.

### 7.3 `POST /internal/jobs/{jobId}/attempts/{attempt}/end`

```json
{
  "runnerId": "00000000-0000-4000-8000-0000000000aa",
  "endCode": "ok",
  "startSeconds": 0,
  "workSeconds": 0,
  "peakMemoryBytes": 0,
  "gateway": { "calls": 0, "inputTokens": 0, "outputTokens": 0, "refused": 0, "countsComplete": true }
}
```

204. The call can be repeated: the first report of an attempt is stored, later ones change nothing. The runner sends it **after** the unit is gone. It tries again for 10 minutes (T); then the lease decides.

The runner may send only these end codes: `ok`, `cancelled`, `vault_locked`, `sandbox_start_failed`, `sandbox_lost`, `sandbox_memory`, `job_timeout`, `isolation_not_proven`, `signatures_too_old`, `internal_error`.

### 7.4 `POST /internal/runners/heartbeat`

Every 15 s, also without work.

```json
{
  "runnerId": "00000000-0000-4000-8000-0000000000aa",
  "version": "TEST",
  "arm": "docker",
  "runtimeClass": "",
  "state": "READY",
  "startedAt": "1970-01-01T00:00:00Z",
  "signaturesAt": "1970-01-01T00:00:00Z",
  "aiRoutes": [ { "provider": "TEST-provider", "models": ["TEST-model"] } ],
  "units": [ { "jobId": "00000000-0000-4000-8000-000000000001", "attempt": 1 } ]
}
```

Answer 200: `{ "destroy": [ { "jobId": "...", "attempt": 1 } ] }`.

The service compares in both directions:

| Found | Action |
|---|---|
| A unit without a living attempt | It is in `destroy` |
| An attempt of this runner with a claim older than 30 s, but no unit in the list, two times in a row | The attempt ends with `sandbox_lost` at once |

`state`: `CHECKING`, `READY`, `DRAINING`, `BLOCKED` (section 13.3). Version, times and the number of units go to `ops.runner_state`. The other fields stay in the memory of `vault-service` for the operator page.

`aiRoutes` closes the check that part 06 asks for: provider IDs and model names of `vault-service` must also be in the gateway configuration. If a pair is missing on the runner, the service gives out no job for it, the job stays `QUEUED`, and the operator gets an alarm.

---

## 8. `/job` bodies

The sandbox calls its gateway. The gateway adds the job token and sends the call on. The service finds job and attempt from the token hash. So no path or header of the sandbox names a job.

| Rule | Value |
|---|---|
| Token before the first use | 5 min after the claim (L34) |
| Token after the first use | Until the result is accepted, the attempt ends or `hard_stop_at` |
| Unknown, old or ended token | 401 `job_token_invalid` |
| State or attempt does not fit | 409 `attempt_outdated` |
| Repeats by the sandbox | After a lost connection or 503: 1, 2, 4, 8, 16, 30 s, then every 30 s until the deadline. Never after a 4xx |
| Gateway gone | No connection for 2 min: the sandbox ends itself (section 23). A connection that worked starts this time again |
| Time of one step on the network | 120 s without a byte (T), then the connection counts as lost |
| 401, 409 or 423 | The attempt is over. The sandbox ends without a failure code, because nobody would take it |

### 8.1 `POST /job/v1/key`

Request: `{ "publicKey": "<base64url, 32 bytes>" }`. From the gate step also the header `X-Docvault-Pod-Token`.

The service finds job and vault by the token hash with the worker role. If the vault is open, the rest runs with the application role and the user of this vault, because data keys must be opened. If it is not open, the worker role writes the refusal.

Order of the checks, in one transaction with the attempt row locked:

1. Token hash known, attempt is the current one, job in `STARTING` or `RUNNING`.
2. First use: `token_expires_at` is not over.
3. The public key has 32 bytes and Tink accepts it. Else 400 `malformed_request`.
4. From the gate step: proof of the pod (section 9.3). Else 403 `pod_proof_invalid`.
5. A stored public key differs: 409 `second_key_refused`. The job goes to `FAILED`, an alarm is raised, the runner gets `STOP`.
6. The vault is open. Else 423 `vault_locked`, and the job goes to `WAITING_UNLOCK`.
7. AI jobs: the consent is still `ACTIVE`. Else the job goes to `FAILED` with `consent_missing`; the sandbox gets 409 `attempt_outdated`.
8. Store the public key and `key_given_at`, set `RUNNING`, `hard_stop_at = now() + 30 min` (L31).
9. Build the packet, seal it, fill the attempt list (3.1), write `JOB_PACKET_GIVEN` to the access log.

Answer:

```json
{
  "jobId": "00000000-0000-4000-8000-000000000001",
  "attempt": 1,
  "vaultId": "00000000-0000-4000-8000-000000000002",
  "sealedPacket": "<base64>"
}
```

The IDs are needed for the HPKE `info` value ([01, section 4.2](01-keys-and-sessions.md)). They are in this answer and not in the settings of the container, so the runner never learns the vault ID. The sandbox does not trust them: with a wrong ID the packet does not open.

The same public key may ask again, in state `RUNNING`, while the vault is open, max 3 times per attempt (L48). Each answer is a new sealing. The 30 minutes do not start again. The packet is never stored.

### 8.2 `GET /job/v1/inputs/{number}`

Raw bytes, `application/octet-stream`, with `Content-Length`. Only numbers of the packet, only in state `RUNNING`. The service copies the stream from S3 and opens nothing. An unknown number gives 404 `not_found`.

This works after a lock, because the attempt list is enough. After a restart of `vault-service` the list is gone: the call gives 409 `attempt_outdated`, and the attempt ends with `sandbox_lost`. To keep this window small, the sandbox reads all inputs directly after the packet.

### 8.3 `PUT /job/v1/outputs/{number}`

Raw locked bytes, numbers 1 to 41 (section 22). Needs `Content-Length`. The service writes a `stored_object` row (kind `RESULT_PART`, state `WRITING`), sends the stream to S3, sets `STORED` and puts the number in the attempt list. A repeat with the same number replaces the entry; the old object goes to `ObjectPurge`. 204. After a restart of `vault-service`: 409 `attempt_outdated`, as in 8.2. Too large or too many: 413 `file_too_large`. The sum of all parts is max 200 MB (L37).

### 8.4 `POST /job/v1/result`

One of two forms:

| Form | Headers | Body | Effect |
|---|---|---|---|
| Result | `X-Docvault-End: ok`, `X-Docvault-Outputs: <n>` | Locked result, max 16 MiB (T) | Outputs 1 to n must be in the attempt list, else 409 `attempt_outdated` and `sandbox_lost`. Object 0 (kind `RESULT`), the `job_result` row and the state `RESULT_STORED` are stored together |
| Failure | `X-Docvault-End: <failure code>` | Empty | `endAttempt` with this code |

204. A second call gives 409 `result_exists`; the sandbox takes this as "done" if it has sent a result before.

A sandbox is not trusted, so it may send only these failure codes:

| Type | Permitted codes |
|---|---|
| all | `packet_invalid`, `internal_error`, `job_timeout` |
| `SCAN` | `virus_found`, `signatures_too_old`, `file_type_refused`, `file_has_password`, `file_damaged`, `too_many_pages`, `page_too_large` |
| `OCR` | `file_damaged`, `page_too_large`, `ocr_failed` |
| `STATEMENT_IMPORT` | `file_damaged`, `statement_invalid` |
| `SPLIT`, `EXTRACT` | `ai_provider_unavailable`, `ai_request_refused`, `answer_invalid`, `answer_truncated`, `job_budget_reached` |
| `QUESTION`, `YEAR_ANALYSIS` | the same, and `agent_step_limit` |

Another code counts as `internal_error`. `vault_full` is never sent by a sandbox: the intake of `SCAN` sets it (05, section 5).

---

## 9. Proof of the sandbox

### 9.1 What the MVP proves

| Step | Proof |
|---|---|
| Token | Random, one attempt, 5 minutes, stored as hash |
| First key wins | A second public key stops the job and raises an alarm |
| Binding | Vault ID, job ID and attempt are in the HPKE `info` value (part 01) |
| Gateway | The sandbox trusts exactly one certificate, made for this unit |
| Service | The gateway trusts only the internal CA for `vault-service` |

**Limit, written down:** the runner starts the unit, so it knows the token. A hacked runner can send its own public key and get the data keys of the documents of this one job. It never gets the vault key. On Docker the runner has root power on the host in any case. So before the gate step only the owner uses the app.

### 9.2 Certificate of the unit

1. The runner makes an EC P-256 key and a self-signed certificate for the name `gateway`, valid for 2 hours (T). It uses `keytool` of its own Java runtime and a memory folder. No new library.
2. The gateway gets key and certificate as a PKCS12 file with a random password (section 15.3 and 16.3).
3. The sandbox gets the certificate as text in `DOCVAULT_GATEWAY_CERT`. It is not a secret. The sandbox trusts this certificate and no CA of the system.
4. All of it dies with the unit.

### 9.3 From the gate step (Kubernetes)

1. The sandbox pod has a projected service account token: audience `vault-job`, 10 minutes, service account `sandbox-work`.
2. The sandbox sends it once with `/job/v1/key`. The gateway passes this header only on this path.
3. `vault-service` sends it to [TokenReview](https://kubernetes.io/docs/reference/access-authn-authz/service-accounts-admin/). It needs only the right to create token reviews.
4. All must fit: audience, namespace, service account, and the pod name `sandbox-<jobId>-<attempt>`. The answer also gives the pod UID (field names: not verified).
5. The pod UID goes into `job_attempt.pod_id` and into the HPKE `info` value. The sandbox knows its own UID from `DOCVAULT_POD_UID` (downward API).
6. If the Kubernetes API does not answer: 503, and the sandbox tries again. There is no way to skip the check when `docvault.jobs.pod-proof` is `true`.

The pod proof is only as good as the admission policy (section 18). Without the policy, a hacked runner starts the real image with another command.

---

## 10. Job packet

The packet is one JSON text in UTF-8, sealed as a whole, max 4 MiB (T). This is also the fixed bound of `seal` ([01, section 3](01-keys-and-sessions.md)), so a setting can only make it smaller. The schemas are in the folder `contract/v1/` of the resources of module `job-contract` (`job-contract/src/main/resources/`). `docproc` reads the same files. Unknown fields are refused on both sides.

| File | Content |
|---|---|
| `packet.schema.json` | Common fields, inputs and limits of the packet |
| `result.schema.json` | Common fields and outputs of the result (section 11) |
| `values.schema.json` | Forms of single values, for example an ID or a key |
| `<type>-work.schema.json` | `work` of one type, for example `scan-work` |
| `<type>-result.schema.json` | `body` of one type, for example `scan-result`. Both agent types share `agent-result` |
| `page-set.schema.json` | Content of a page set ([05, section 6.4](05-documents-and-search.md)). It is output 1 of `OCR` and an input of later jobs |
| `corpus-bundle.schema.json` | JSON text of the bundle of a corpus release ([06, section 16.5](06-ai-analyst.md#165-release)). It is an input of the agent |

- The first two files permit a type only together with its own file. Now these are `SCAN` and `OCR`, and in the result also `QUESTION` and `YEAR_ANALYSIS`.
- Two more files go to an AI provider: `tools.json` and `agent-answer.json` ([06, sections 8.1 and 11.1](06-ai-analyst.md)). They have the portable form, so they have no `$schema` and no `$id`.
- The language is JSON Schema 2020-12. The addresses in `$id` do not exist, and no program loads them.
- An ID has small letters. A hash is hex with small letters. A time is `1970-01-01T00:00:00Z`, without parts of a second. An `INT` is 1 to 2,147,483,647.
- A schema checks the form of each value. The code checks what depends on other values: numbers 1 to n without a gap, first and last page in order, each page once, and the numbers of `limits` and section 22.
- The form of a time also permits a day or an hour that does not exist, for example `1970-02-30T25:00:00Z`. So the code of the intake (section 12.2, step 3) and of `docproc` must refuse an impossible date or time.
- The `TEST-` samples are in `job-contract/src/test/resources/samples/`: good ones, and bad ones with exactly one fault. `samples.csv` names the fault of each one. The tests in Java and in Python (`docproc/tests/`) read this list and must give the same answers.

### 10.1 Common fields

| Field | Type | Meaning |
|---|---|---|
| `contract` | INT | `1` |
| `jobId`, `vaultId` | UUID | Must equal the IDs of the answer |
| `attempt` | INT | Same |
| `type` | text | Job type |
| `deadlineSeconds` | INT | Time that is left. The sandbox starts its own clock now and stops 30 s earlier |
| `resultKey` | base64url, 32 bytes | Locks the result document |
| `outputKey` | base64url, 32 bytes | Main key for the output parts (streaming) |
| `inputs` | list | 10.2 |
| `limits` | object | `maxOutputs`, `maxOutputBytes`, `maxResultBytes`, `pageTimeoutSeconds`, `maxPagePixels`, `imageSide` |
| `work` | object | 10.3 |

Two keys, because a key is never used with two algorithms. Both are made from the result secret and the attempt ([01, section 18](01-keys-and-sessions.md)).

### 10.2 Inputs

| Field | Meaning |
|---|---|
| `number` | 1, 2, 3 ... |
| `kind` | `UPLOAD`, `PAGE_SET`, `PAGE_IMAGE`, `CORPUS_RELEASE` |
| `lock` | `STREAM` or `NONE` (`NONE` only for `CORPUS_RELEASE`, which is public) |
| `dataKey` | 32 bytes, base64url. Missing for `NONE` |
| `recordType`, `recordId`, `part`, `recordVersion`, `formatVersion` | For the check data (part 01). Missing for `NONE`. Each input is an S3 object, so the values are always `stored_object`, the object ID, `content` and 1 ([02, K2](02-data-model.md)), and the format version of the lock |
| `sizeBytes` | Real size. The rest is padding and is cut |
| `sha256` | Hash of the readable bytes. Required for `NONE` |
| `pages` | Object with `firstPage` and `lastPage`. Required for `PAGE_SET` and `PAGE_IMAGE`, missing for the others |

A `SCAN` packet and an `OCR` packet have exactly one input, of the kind `UPLOAD`.

Each input is one S3 object with its own data key: the file, the text of one page set (max 40 pages) or one page image. A job gets only the inputs of its work description. `PAGE_SET` can carry pages of a neighbour document if one scan holds two documents. `work.pages` limits the use: the sandbox drops the other pages directly after opening, before any AI call. A test proves it with a `CANARY-` text on a neighbour page.

### 10.3 Work

| Type | Fields in `work` |
|---|---|
| `SCAN` | `maxPages`, `maxSignatureAgeDays` |
| `OCR` | `firstPage`, `lastPage`, `ocrPages`, `languages` (never empty, German first) |
| `STATEMENT_IMPORT` | `pages`, `schemaName`, `schemaVersions`, `fieldMapping`, `maxUnpackedBytes` |
| `SPLIT` | `pages`, `documentTypes` (ID and original name), `instructions`, `instructionsVersion`, `answerSchema`, `modelProfile` |
| `EXTRACT` | `mode` (`TYPED`, `OPEN`), `pages`, `documentTypes`, `fields`, `usePageImages`, `instructions`, `instructionsVersion`, `answerSchema`, `modelProfile` |
| `QUESTION`, `YEAR_ANALYSIS` | `runContext` ([06, section 7.2](06-ai-analyst.md)), limits L51 and L52, `modelProfile` ([06, section 2.3](06-ai-analyst.md)) |

In `OCR`, `languages` holds 1 to 10 names of language data with three small letters. The first is always `deu`. `ocrPages` are the pages without a usable text layer; the list is empty when each page has one.

Parts 05, 06 and 07 own the meaning of the values.

---

## 11. Job result

### 11.1 Form

The result is one JSON text, locked with `resultKey` as one value. Each output part is a stream, locked with `outputKey`. The check data binds vault ID, job ID, attempt, job type and number (0 = result, 1 to n = outputs; [01, section 4.3](01-keys-and-sessions.md)). All are padded before locking, because the object size is readable (part 02).

| Common field | Meaning |
|---|---|
| `contract`, `jobId`, `attempt`, `type` | Must equal the job |
| `tool` | Object with `program`, and `engine` and `model` if there is one. Each has a `name` and a `version`: 1 to 100 printable ASCII characters |
| `outputs` | List: `number`, `kind` (`PAGE_TEXT`, `PAGE_IMAGE`), `page` (for a page set its first page), `sizeBytes`, and `sha256` of the readable bytes. Empty for `SCAN` and for agent runs |
| `body` | By type |

### 11.2 Body by type

| Type | Body |
|---|---|
| `SCAN` | `mediaType`, `pageCount`, `pages`, `statementFound` ([05, section 5](05-documents-and-search.md)), and `signaturesAt` |
| `OCR` | `firstPage`, `lastPage`, `engine`. Output 1 is the page set content ([05, section 6.4](05-documents-and-search.md)), outputs 2 to 41 are page images. The sandbox does not know object IDs, so the page set names an image by its output number. The intake puts the new object ID there |
| `STATEMENT_IMPORT` | `schemaVersion`, `values` with places |
| `SPLIT`, `EXTRACT` | [06, section 6](06-ai-analyst.md) |
| `QUESTION`, `YEAR_ANALYSIS` | `agent-result` ([06, section 11.2](06-ai-analyst.md)) |

In the body of `OCR`, `engine` is the same object as in the page set: `name`, `version`, `languages`. Each page has one image, so a result has 2 to 41 outputs.

In the body of `SCAN`, `pages` has one entry per page: `page`, `textLayer` (usable or not, [05, section 6.1](05-documents-and-search.md)), `width` and `height`. The two sizes are points for a PDF and pixels for a picture, so only their ratio can be compared. `signaturesAt` is the date of `daily.cvd` (20.4).

One bad page does not fail an `OCR` job: it has `source: "NONE"` and its image, and the user sees it. If no page can be read, the job fails with `ocr_failed`.

A result is hostile input. The sandbox read a hostile file, so its answer can be anything. The intake checks everything again.

---

## 12. Result intake

### 12.1 When

`IntakeRun` starts for a vault: after "vault opened", after each stored result, and after each failed or cancelled job. One run per vault at a time (a Java lock in `OpenVault`). It takes the jobs in the order of `created_at`.

### 12.2 Steps for one result

1. Read the job through the DAO with the user of the open vault. State must be `RESULT_STORED`.
2. Open the result secret. Make the two keys of this attempt. Open object 0.
3. Check the JSON: size, depth max 32, schema of type and contract version, IDs, attempt, type.
4. Check the lists: outputs 1 to n without a gap, known kinds, page numbers inside the job, text lengths, known document types and fields of the pack.
5. Call the handler of the type (table below) for its own checks. For agent runs this is `AnswerChecker`.
6. Take the outputs one by one: open, compare size and hash, lock again with a new data key, and store as a new S3 object. Its row stays in state `WRITING`.
7. **One transaction:** write the records with new data keys, set the new objects to `STORED`, make the next jobs (README 10.1), delete the `job_result` row, delete the result secret, and set the job to `DONE`:

```sql
UPDATE vault.job SET state = 'DONE', finished_at = now(), locked_result_secret = NULL
 WHERE id = :id AND attempt = :attempt AND state = 'RESULT_STORED';
```

   If this changes 0 rows, the transaction is rolled back.
8. After the commit: update the index in memory, add items to the change feed, give the old objects to `ObjectPurge`.

| Type | Handler | Part |
|---|---|---|
| `SCAN`, `OCR`, `STATEMENT_IMPORT`, `SPLIT`, `EXTRACT` | `document.*Intake` | 05 |
| `QUESTION`, `YEAR_ANALYSIS` | `agent.AgentIntake` | 06 |

```java
public interface ResultHandler {
    JobType type();
    CheckedResult check(OpenVault vault, JobWork work, ResultBody body) throws ResultRefused;
    void store(OpenVault vault, Transaction tx, CheckedResult result, List<NewObject> objects);
}
```

### 12.3 Crash and lock

| Stop after step | State | Next run |
|---|---|---|
| 1 to 5 | Nothing changed | Starts again |
| 6 | New objects in state `WRITING` | Starts again. `ObjectPurge` deletes old objects in this state (part 02) |
| 7 | All stored | Job is `DONE`; the index is made again from the records if its version is old (part 05) |
| Lock during a run | The run stops before its next step, max 5 s (L04) | Starts at the next unlock |

A result that cannot be opened or fails a check gives `FAILED`, `result_invalid`. It is not tried again: the same unit would give the same answer, and the user can start the job again. The operator sees the code and the number of the step, never a content.

### 12.4 Failed and cancelled jobs

These jobs change locked fields too, for example `readingState` of the upload to `FAILED` or `BLOCKED`. A cancelled `SCAN` gives `FAILED` with the problem `cancelled`. No own column is needed for this: `IntakeRun` takes jobs in `FAILED` or `CANCELLED` that still have a `locked_result_secret`, calls `ResultHandler.failed(work, code)`, and deletes the secret in the same transaction. If the vault is open when a job fails, this happens at once. Until then `/api/jobs` already shows the failure, because state and code are readable.

`JobPurge` can delete such a row after 30 days (L71) while the vault stays locked. So at each unlock, an upload in `READING` without a living job becomes `FAILED` with `sandbox_lost`. The user can start "read again".

---

## 13. Runner

### 13.1 Shape

One Quarkus service, one instance in the MVP. It has no database, no S3 access and no crypto module. It logs in to Keycloak with client credentials. It gets a new `RunnerId` at each start.

| Class | Job |
|---|---|
| `RunnerMain` | Start checks, state |
| `ClaimLoop` | Asks for work while a place is free (L36) |
| `UnitWork` | One virtual thread per unit: start, wait, report, destroy |
| `Heartbeats` | One timer for all units |
| `UnitSweep` | Every 60 s: compares the units of the runtime with its own memory |
| `VaultServiceClient` | The four `/internal` calls |

### 13.2 One unit

| Step | Limit | On error |
|---|---|---|
| 1 Make token files and certificate | 10 s | `internal_error` |
| 2 Create networks or policies, start gateway, wait until it listens | together with 3: 3 min (T) | `sandbox_start_failed` |
| 3 Run the probe | 60 s (T) | `isolation_not_proven` |
| 4 Start the sandbox | | `sandbox_start_failed` |
| 5 Wait for its end, `STOP` or the time limit | 30 min and 60 s | see section 24 |
| 6 Read the counters of the gateway | 5 s | `countsComplete: false` |
| 7 Destroy the unit | 30 s, then again every 60 s | Alarm after 5 min |
| 8 Send `/end` | 10 min | The lease decides |

Steps 7 and 8 run in a `finally` block. Nothing in the unit is copied or read before the destroy, except the counters.

### 13.3 Start and stop

At start, in this order. Each error keeps the runner in `BLOCKED` with a fixed code, and it takes no job:

1. Configuration is complete, and all images have a digest.
2. Lease is at least 4 heartbeats.
3. `runtime.checkHost()`: engine version and swap (Docker), rights and cluster rules (Kubernetes).
4. Destroy **all** units that carry our label. A unit is never adopted: nobody can prove what happened while the runner was away.
5. Pull images (Docker), so that a pull does not use the life time of a job token.
6. Wall test: a unit with `TEST-` values, probe only, no job. One for A and one for B.
7. State `READY`.

After an `isolation_not_proven` in real work, the runner goes to `BLOCKED` and repeats step 6 every 5 minutes (T). So one open wall stops all jobs, not only one.

At a normal stop: state `DRAINING`, no new claims, all units are destroyed at once and reported as `sandbox_lost`. We do not wait up to 30 minutes for a unit.

If `vault-service` does not answer, the runner keeps its units until one lease time is over, then destroys them.

---

## 14. Runtime interface

Module `sandbox-api`. Both arms pass the same contract test.

```java
package docvault.sandbox;

public interface SandboxRuntime {
    /** Throws HostNotFitException with a fixed code. */
    void checkHost();

    /** Returns when the gateway listens, the walls are proven and the sandbox runs. Destroys the rest on error.
        Clears the secrets, also on error. */
    UnitRef start(UnitSpec spec, UnitSecrets secrets) throws UnitStartException;

    /** Waits for the end of the sandbox. Returns at the latest at the deadline or when stop is set.
        A unit that is gone gives LOST. An interrupt of the thread counts as stop. */
    UnitEnd await(UnitRef unit, Duration max, StopSignal stop);

    /** Counters of the gateway. Empty if they cannot be read, or if the unit is gone. */
    Optional<GatewayReport> gatewayReport(UnitRef unit);

    /** Can be repeated. No error if the unit is gone. */
    void destroy(UnitRef unit);

    /** All units with our label, also incomplete ones. */
    List<UnitRef> discover();
}

public record UnitRef(UUID jobId, int attempt) { }

public record UnitSpec(UnitRef ref, SandboxKind kind, String sandboxImage, String gatewayImage,
                       Resources sandbox, Resources gateway, Optional<AiRoute> ai,
                       List<ProbeTarget> forbidden, Duration maxRun, String gatewayCertificate) { }

public enum SandboxKind { A, B }

public record Resources(long memoryBytes, long nanoCpus, int maxProcesses, long workBytes, long tmpBytes) { }

public record ProbeTarget(String address, int port) { }

public record AiRoute(String providerId, String origin, String path, String authKind, String model,
                      ToolSet tools, int maxCalls, long maxInputTokens, long maxOutputTokens,
                      int maxOutputTokensPerCall) { }

public record UnitEnd(EndKind kind, OptionalInt exitCode, long peakMemoryBytes) { }

public enum EndKind { EXITED, OUT_OF_MEMORY, TIME_OVER, STOPPED, LOST }

public record GatewayReport(int calls, long inputTokens, long outputTokens, int refused, boolean complete) { }
```

- `UnitSecrets` holds the job token, the PKCS12 file and its password. It is a class, not a record. `toString()` shows only names. It is cleared after `start`. It gives out no copies, because a copy would stay in memory.
- `ToolSet` (`NONE`, `AGENT`) is in `job-contract`, because the service and the gateway use it too.
- `StopSignal` is a switch that is set once: `set()`, `isSet()`, and `await(max)` for an arm that waits.
- A `ProbeTarget` has an IP address, never a name (17.3).
- A `UnitSpec` has an `AiRoute` exactly when its kind is `B`.
- `exitCode` is there only for `EXITED`. `peakMemoryBytes` is 0 if nobody could read it.
- `HostNotFitException` has a code: `NOT_REACHABLE`, `ENGINE_TOO_OLD`, `WRONG_RIGHTS`, `CLUSTER_RULES_MISSING`.
- `UnitStartException` has a code: `IMAGE`, `RESOURCES`, `GATEWAY`, `WALL_OPEN`, `WALL_NOT_PROVEN`, `RUNTIME`. The two `WALL` codes become `isolation_not_proven`.
- There is no method for logs, exec, copy or pause. An arm that needs one is wrong.
- The contract test `SandboxContract` and the fake arm are test fixtures of `sandbox-api`, so other modules use them only in tests. An arm gives the contract test a look at its host that does not go through `SandboxRuntime`. So the test also finds what `discover()` hides.

Exit codes of a sandbox: `0` = it sent a result or a failure code. Any other code = crash, `sandbox_lost`. The meaning of a failure never travels in an exit code.

---

## 15. Docker arm

For development and the own machine only. The Docker socket gives the runner root power on the host.

### 15.1 Networks

| Network | Life | Members | Options |
|---|---|---|---|
| `dv-unit-<jobId>-<attempt>` | unit | sandbox, probe, gateway | `internal`, gateway mode `isolated`: the bridge has no address on the host |
| `docvault-jobs` | fixed | `vault-service` (8444), runner, all gateways | `internal` |
| `docvault-ai-out` | fixed | gateways of unit B only | normal bridge |

- Docker Engine 28 or later. An older engine accepts the option `isolated` and ignores it, so the arm refuses it.
- An existing network with the same name is used only if it has our label, is `internal` and is `isolated`.
- PostgreSQL, S3 and Keycloak are never in `docvault-jobs`.
- The gateway listens only on its address in the unit network. The runner gives it the subnet. So one gateway cannot call another one over `docvault-jobs`.

### 15.2 Container settings

| Setting | Sandbox | Gateway | Probe |
|---|---|---|---|
| User | 10001:10001 | 10002:10002 | 10002:10002 |
| Root file system | read-only | read-only | read-only |
| Memory = memory + swap | 4 GiB / 1 GiB (L38, L39) | 192 MiB | 128 MiB (T) |
| Memory folders (tmpfs, `nosuid`, `nodev`, `noexec`) | `/work` 1.5 GiB (A), 256 MiB (B), `/tmp` 256 MiB / 64 MiB (T) | `/tmp` 16 MiB | none |
| Memory folders that Docker adds by itself | `/dev/shm` (64 MiB) and `/dev/mqueue`: writable, in memory, `nosuid`, `nodev`, `noexec` | not measured | not measured |
| CPU, processes | 4 / 1 CPU, 512 | 0.5 CPU, 64 | 0.5 CPU, 32 |
| Capabilities | drop all | drop all | drop all |
| Other | `no-new-privileges`, default seccomp, core dump limit 1 (soft and hard), no restart, private IPC | same | same |
| Log | driver `none` | `json-file`, max 1 MiB, 1 file | `json-file`, 64 KiB |
| Volumes | A: virus signatures, read-only | none | none |
| Runtime | `docvault.runner.runtime-class`, for example `runsc`; empty = default | default | same as sandbox |

- "Memory = memory + swap" means no swap for the container ([Docker](https://docs.docker.com/engine/containers/resource_constraints/)). Pages of a memory folder count for the memory limit of the container, but without this setting they [can go to a swap file](https://docs.docker.com/engine/storage/tmpfs/). The runner also reads the host information and warns if swap is on.
- The row about `/dev/shm` and `/dev/mqueue` was measured in sandbox A with Docker 28.0.4 ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641)).
- `/work` is empty at the start. So the program in sandbox A makes the folders of `HOME` and `TMPDIR` first (20.3). If they are missing, Python uses `/tmp` without a message.
- **The core dump limit is 1, not 0.** If `core_pattern` of the host starts with `|`, the kernel gives the dump to a program of the host and ignores the limit 0. In the trial, a crashed worker with limit 0 left 5,623,808 bytes with page content on the host disk, also after the container was removed. The limit 1 is a special value: no dump goes to a program. With it nothing was left, also when the dump goes to a file ([run](https://github.com/artyomsv/scrivener/actions/runs/51500228295)).
- On Docker, the runner sets the limit 1 in the container settings. A process without rights cannot raise a hard limit of 0 to 1, so no container may start with the hard limit 0.
- No `docker cp`, no bind mount of a host path, no socket in any container of a unit.
- A read-only mount uses `AccessMode.ro` of docker-java. A test checks the real container, not only the request.

### 15.3 Start values

| Value | Way to the gateway | Reason |
|---|---|---|
| Job token, PKCS12, password, AI key | One JSON text on standard input, right after the start. Then standard input is closed | Environment values are stored on the host disk with the container settings |
| All else | Environment | Not secret |

The JSON text is one object, max 64 KiB, with exactly the texts of its unit. Another, a missing or a double name stops the start.

| Name | Value |
|---|---|
| `jobToken` | The job token |
| `keyStore` | The PKCS12 file, base64. It holds one key with its certificate |
| `keyStorePassword` | Its password |
| `aiKey` | Only in a unit B, and required there: the AI key. 16 to 4,096 letters, digits or `.`, `_`, `~`, `+`, `/`, `=`, `-`. A shorter key would be found, and masked, in good answers |

The sandbox gets exactly two environment values: `DOCVAULT_GATEWAY_URL` (`https://gateway:8443`) and `DOCVAULT_GATEWAY_CERT`. The name `gateway` is a network alias.

Not verified: sending standard input with docker-java 3.7.1 on Linux and Docker Desktop. Fallback for Docker only: environment values.

### 15.4 Order

1. Create the unit network. 2. Create the gateway on `docvault-jobs`, connect it to the unit network (and `docvault-ai-out`), start it, send the start values, wait for "listening". 3. Run the probe container on the unit network and wait for exit 0. 4. Create and start the sandbox.

Destroy: kill sandbox, kill gateway, remove containers with their anonymous volumes, remove the network. Labels: `docvault.job`, `docvault.attempt`, `docvault.role`. `discover()` uses only labels, never memory.

---

## 16. Kubernetes arm

### 16.1 Objects of a unit

All in the sandbox namespace (`docvault.runner.namespace`). Names have job ID and attempt; both tell nothing.

| Order | Object | Name | Content |
|---|---|---|---|
| 1 | ConfigMap (anchor) | `unit-<jobId>-<attempt>` | Owner of all other objects. Holds the certificate of the gateway |
| 2 | Secret | `gateway-<jobId>-<attempt>` | Job token, PKCS12, password. Mounted in the folder `/run/docvault/unit`, one file per value with the names of 15.3; the PKCS12 file is not base64 |
| 3 | 2 NetworkPolicies | `sandbox-...`, `gateway-...` | Section 17 |
| 4 | Pod | `gateway-<jobId>-<attempt>` | Init container `probe`, container `gateway` |
| 5 | Pod | `sandbox-<jobId>-<attempt>` | Init container `probe`, container `work`. Host alias `gateway` = IP of pod 4 |

Destroy: delete both pods without grace time, then the Secret, the policies and the anchor. If the runner dies in the middle, the owner reference cleans up after the anchor is deleted; the next runner deletes all anchors at its start.

The job token is in a Kubernetes Secret, so it is in etcd for the life of the unit. This is accepted: before its first use it lives 5 minutes, and after it the token opens only locked bytes. **A data key, a result key or a packet is never in a Kubernetes object.**

### 16.2 Pod settings

| Setting | Value |
|---|---|
| `restartPolicy` | `Never` |
| `automountServiceAccountToken`, `enableServiceLinks`, `shareProcessNamespace` | `false` |
| `serviceAccountName` | `sandbox-work` (no rights) / `sandbox-gateway` (no rights) |
| `securityContext` | `runAsNonRoot`, fixed user, seccomp `RuntimeDefault`, no privilege escalation, drop `ALL`, `readOnlyRootFilesystem: true` for **every** container |
| Volumes | `emptyDir` with `medium: Memory` and `sizeLimit`. Gateway: its Secret. Sandbox A: signature claim, read-only |
| Memory request = memory limit | Yes, so the node does not evict it for other work |
| `ephemeral-storage` limit | 16 MiB (T). Nothing should write there |
| `activeDeadlineSeconds` | Sandbox: start limit + run limit + 60 s. Gateway: the same + 60 s |
| `runtimeClassName` | `docvault.runner.runtime-class`. If it is set and missing in the cluster, the wall test fails and the runner stays `BLOCKED` |
| `dnsPolicy` | Sandbox: `None` with name server `127.0.0.1`. Gateway: `ClusterFirst` |
| Placement | Prefer nodes without the control-plane label; prefer a node without another gateway |
| Core dump limit | Kubernetes has no field per pod. The first process of each container sets the limit 1 (soft and hard) before it starts another process or reads content. This works only if the runtime does not start the container with the hard limit 0. It worked in a Docker container without a limit. In a pod: not verified (E02-13). How a Java program in an image without a shell sets it: open |
| Process limit | Kubernetes has no field per pod. The node setting `podPidsLimit` must be 512 or lower (part 09) |

Node rules (part 09): no swap, a core pattern that drops dumps, gVisor overlay `none` or `memory`. The [default overlay of gVisor](https://www.gvisor.dev/docs/user_guide/filesystem/) for the root file system is a file.

### 16.3 AI key

The key is in a fixed Secret `ai-<providerId>` in the sandbox namespace, made at installation. The gateway pod of unit B mounts it in the folder `/run/docvault/ai`, with the one file `aiKey`. The runner cannot read it.

### 16.4 Rights of the runner

One Role in the sandbox namespace, no ClusterRole. A missing runtime class is found by the wall test, because the cluster refuses the pod. So no right to read runtime classes is needed.

| Resource | Verbs |
|---|---|
| `configmaps` | create, delete, get, list |
| `configmaps/finalizers` | update |
| `secrets` | create, delete |
| `pods` | create, delete, get, list, watch |
| `pods/log` | get |
| `networkpolicies` | create, delete, list |

`checkHost()` asks the API server for its own rights. It refuses to work if one of these is **granted**: get, list or watch `secrets`; create `pods/exec`, `pods/attach`, `pods/portforward`, `serviceaccounts/token`; patch `pods/ephemeralcontainers`; patch or update `networkpolicies`; any verb on `validatingadmissionpolicies` or their bindings. Too much power is an error, not a comfort.

`checkHost()` also checks: server version 1.30 or later (the admission policy is [stable since 1.30](https://kubernetes.io/docs/reference/access-authn-authz/validating-admission-policy/)), a default-deny policy in the namespace, and from the gate step the presence of the admission policy with a test pod that must be refused.

### 16.5 Namespace

- Pod Security level `restricted`, enforced.
- Default-deny for both directions.
- Resource quota with all keys set: pods, CPU, memory, ephemeral storage, claims. Sized for L36 plus one wall test.
- Label `docvault/area: sandbox`.
- It is never the namespace of the services.

---

## 17. Network walls and probe

### 17.1 Who may talk to whom

| From | To | Port | A | B |
|---|---|---|---|---|
| Sandbox | its own gateway | 8443 | yes | yes |
| Sandbox | anything else, also DNS | - | no | no |
| Gateway | `vault-service` | 8444 | yes | yes |
| Gateway | cluster DNS | 53 | yes | yes |
| Gateway | public addresses | 443 | **no** | yes |
| Gateway | private addresses, node, API server, database, S3, Keycloak, `vault-service` 8443 | - | no | no |
| Any | into the sandbox | - | no | no |
| Its own sandbox | gateway | 8443 | yes | yes |

### 17.2 Policies

Fixed policies come from the Helm chart. The runner makes only the two policies that join a sandbox with its gateway.

```yaml
# Per unit, made by the runner. Egress of the sandbox.
apiVersion: networking.k8s.io/v1
kind: NetworkPolicy
metadata:
  name: sandbox-00000000-0000-4000-8000-000000000001-1
spec:
  podSelector:
    matchLabels: { docvault/role: sandbox, docvault/unit: 00000000-0000-4000-8000-000000000001-1 }
  policyTypes: [Ingress, Egress]
  egress:
    - to:
        - podSelector:
            matchLabels: { docvault/role: gateway, docvault/unit: 00000000-0000-4000-8000-000000000001-1 }
      ports: [{ protocol: TCP, port: 8443 }]
---
# Fixed, from the chart. AI route: only pods with the label docvault/ai=on.
apiVersion: networking.k8s.io/v1
kind: NetworkPolicy
metadata:
  name: gateway-ai-out
spec:
  podSelector:
    matchLabels: { docvault/role: gateway, docvault/ai: "on" }
  policyTypes: [Egress]
  egress:
    - to:
        - ipBlock:
            cidr: 0.0.0.0/0
            except: [10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 169.254.0.0/16, 100.64.0.0/10, 127.0.0.0/8]
      ports: [{ protocol: TCP, port: 443 }]
```

| Policy | Made by | Rule |
|---|---|---|
| `default-deny` | chart | All pods, both directions |
| `gateway-jobs-out` | chart | Role gateway to `vault-service` pods, 8444 |
| `gateway-dns-out` | chart | Role gateway to cluster DNS, 53 UDP and TCP |
| `gateway-ai-out` | chart | As above |
| `signatures-out` | chart | Role `signatures` to DNS and public 443 |
| `sandbox-<unit>` | runner | As above |
| `gateway-<unit>` | runner | Ingress 8443 only from the sandbox of the same unit |

- `vault-service` accepts 8444 only from role gateway in the sandbox namespace and from the runner (part 09).
- A NetworkPolicy cannot filter by host name. The exact AI address is enforced by the gateway, and the admission policy fixes the permitted addresses.
- IPv6: no rule permits it, so it stays closed.
- The policies are created before the pods. Some network plugins need a moment until a rule works for a new pod. The probe covers this moment.

### 17.3 Probe

Module `sandbox-probe`, part of the `gateway` image, started with its own entry point `docvault.probe.WallProbe`. On Docker it is a short container of its own in the unit network. On Kubernetes it is the init container of the pod, so it has the same network as the work container. The images `docproc` and `agent` do not need it. It proves the walls **before** the work container starts.

One round is good only if all three are true:

1. Every forbidden target is blocked. "Open" means that a TCP connection is made within 500 ms.
2. A name lookup of a fixed public name fails (sandbox only). The lookup has its own time limit of 1 s (T), because the lookup of the system can wait much longer: 5.0 s in the trial image.
3. The permitted target answers. Without this, a broken probe looks like a safe network.

On Docker, only the sandbox side is probed: the gateway shares the fixed network `docvault-jobs` with the runner by design. The two gateway rows below are for Kubernetes.

5 good rounds in a row (T), 250 ms between them, end after 60 s (T). One open target sets the count to zero.

| Probe in | Permitted target | Forbidden targets |
|---|---|---|
| Sandbox A and B | `gateway:8443` | API server, own node (port 10250), runner test port, on Docker the runner test port also at the first address of the unit network, `vault-service` 8443 and 8444, PostgreSQL, S3, Keycloak, `169.254.169.254:80`, two public addresses on 443 |
| Gateway A | `vault-service` 8444 | The same without 8444 |
| Gateway B | `vault-service` 8444 | The same without 8444 and without the public addresses |

- Forbidden targets are IP addresses, never names. A name that does not resolve would look "blocked".
- A target that does not listen also looks blocked. So the runner opens one small **test port** itself, and every probe tries it. This target always listens, so "blocked" is a real proof of the policy.
- **On Docker, the probe also tries the test port at the first address of the unit network.** Without the gateway mode `isolated`, the host has this address, and the host can be reached only there. In the trial all other targets were blocked in each of the 4,758 rounds of this case ([run](https://github.com/artyomsv/scrivener/actions/runs/51468600946)). So a probe without this target would call an open wall proven. The runner adds the target for each unit, because each unit has another subnet. The test port must also listen on this address of the host.
- **The test port is never 8443.** In an isolated network, the first address can belong to the gateway, which listens on 8443.
- Exit codes: 0 proven, 2 wrong arguments, 3 open target, 4 not proven. The log line has the number of the target in the list, not its address.
- Two clusters in CI: one with a network plugin that enforces policies, and one that does not. The runner must be `BLOCKED` on the second.

---

## 18. Admission policy (gate step)

The runner may create pods. So it could start the right image with another command, or another AI address. A [ValidatingAdmissionPolicy](https://kubernetes.io/docs/reference/access-authn-authz/validating-admission-policy/) in the cluster refuses this. The runner has no right on it. The Helm chart writes the permitted values into the policy as fixed text.

| No. | Rule for each pod in the sandbox namespace |
|---|---|
| 1 | Label `docvault/role` is `sandbox`, `gateway` or `signatures` |
| 2 | Image of each container and init container is on the list for this role, with digest |
| 3 | `command` and `args` are empty, except the fixed entry point of the probe |
| 4 | Environment: only the names of this part. Fixed values: job address, AI address, AI path, model list. Patterns: numbers, subnet. `valueFrom` only for the certificate and the pod UID |
| 5 | Exactly one container and one init container with the fixed names. No ephemeral container |
| 6 | Pod name is `<role>-<unit>`, and the label `docvault/unit` is equal |
| 7 | Volumes: memory `emptyDir`; the certificate ConfigMap; Secrets only in role gateway, only `gateway-<unit>` and `ai-<provider>`; the signature claim only read-only in role sandbox; the projected token with audience `vault-job`. No host path |
| 8 | Host aliases: at most one entry, name `gateway`, only in role sandbox |
| 9 | Fixed service account per role, fixed runtime class for role sandbox, all security settings of 16.2 |
| 10 | No host network, host PID, host IPC, host ports, node name or tolerations outside the list |
| 11 | Role `signatures` only if the pod is made by the job controller of the cluster |

| No. | Rule for each NetworkPolicy that the runner makes |
|---|---|
| 12 | Name and labels of one unit; peers are only pod selectors with role **and** unit; no `ipBlock`, no namespace selector; port 8443 only |

Rule 12 closes a second way: a hacked runner could point the host alias `gateway` to itself and open the path to it. In unit B it would then read the AI requests. With rule 12 a sandbox reaches only pods that passed rules 1 to 11.

Sketch, not tested:

```yaml
apiVersion: admissionregistration.k8s.io/v1
kind: ValidatingAdmissionPolicy
metadata:
  name: docvault-sandbox-pods
spec:
  failurePolicy: Fail
  matchConstraints:
    resourceRules:
      - { apiGroups: [""], apiVersions: ["v1"], operations: ["CREATE", "UPDATE"], resources: ["pods"] }
  variables:
    - name: role
      expression: "object.metadata.?labels[?'docvault/role'].orValue('')"
    - name: all
      expression: "object.spec.containers + object.spec.?initContainers.orValue([])"
  validations:
    - expression: "variables.role in ['sandbox', 'gateway', 'signatures']"
    - expression: "variables.role != 'sandbox' || object.spec.containers.all(c, c.image in ['TEST-docproc@sha256:TEST', 'TEST-agent@sha256:TEST'])"
    - expression: "object.spec.containers.all(c, !has(c.command) && !has(c.args))"
    - expression: "variables.all.all(c, c.securityContext.readOnlyRootFilesystem == true)"
    - expression: "object.spec.?volumes.orValue([]).all(v, !has(v.hostPath))"
---
apiVersion: admissionregistration.k8s.io/v1
kind: ValidatingAdmissionPolicyBinding
metadata:
  name: docvault-sandbox-pods
spec:
  policyName: docvault-sandbox-pods
  validationActions: [Deny]
  matchResources:
    namespaceSelector:
      matchLabels: { docvault/area: sandbox }
```

A second policy refuses `pods/ephemeralcontainers`, `pods/exec`, `pods/attach` and `pods/portforward` for everybody in this namespace. Not verified: that the built-in policy sees these sub-paths as we need. The policy cannot check an image signature by itself (not verified); part 09 decides how signatures are checked.

**What stays:** a cluster admin can change the policy. The text of architecture.md 4.5 says this.

---

## 19. Gateway

A small Java program without a framework: JDK `HttpsServer` in, JDK `HttpClient` out, Jackson core to read and write JSON. One per unit. It has no crypto module: job bytes are locked for it. It does see AI requests, as every AI proxy must.

### 19.1 Routes

A request is compared as raw text before any decoding. Only letters, digits, `-`, `.`, `_`, `~` and `/` are permitted in a path; no `%`, no `..`, no `//`. A query string, another method, an absolute URI, `CONNECT`, `TRACE` or `Upgrade` gives 404 `route_refused`. The answers of the gateway have the form of README, section 11.1, but no `requestId`.

The JDK server refuses a few requests itself, before our code: a target that is no URI or starts with `//` gets 400, also a request without exactly one `Host`, `*` gets 404, and the connection of a `CONNECT` with host and port is closed. They reach no route and have no log line.

| Method and path | Unit | To | Body in | Body out |
|---|---|---|---|---|
| POST `/job/v1/key` | A, B | `vault-service` | 4 KiB | 6 MiB |
| GET `/job/v1/inputs/{number}` | A, B | `vault-service` | none | 60 MB per part |
| PUT `/job/v1/outputs/{number}` | A, B | `vault-service` | L37 in total | none |
| POST `/job/v1/result` | A, B | `vault-service` | 16 MiB | none |
| POST `/ai/v1/chat/completions` | B | AI provider, fixed address and path | 8 MiB (L54) | 2 MiB (T) |

The job route refuses these calls itself, and nothing of them reaches `vault-service`:

| Call | Answer |
|---|---|
| No exact length of the body (`Transfer-Encoding`), or an `X-Docvault-` header that goes out on this route (19.2) with a wrong value or sent twice | 400 `malformed_request` |
| Announced length over the limit of the table; an output number that is not 1 to 41 (L43); outputs of the job over L37 together | 413 `file_too_large` |

A repeated output counts once, with its largest size. The gateway never reads more bytes than announced.

`{number}` is 0 to 999 without leading zeros. In unit A the AI path does not exist: the class `AiRoute` is not created, no AI address is configured, and there is no key.

### 19.2 Headers

The gateway never copies a header list. It builds new requests.

| Route | Out to the target | Back to the sandbox |
|---|---|---|
| Job | `Authorization` with the job token, `Content-Type`, `Content-Length`, `X-Docvault-End`, `X-Docvault-Outputs`, and only on `/key` `X-Docvault-Pod-Token` | Status, `Content-Type`, `Content-Length`, `Retry-After` |
| AI | `Authorization: Bearer` with the AI key, `Content-Type: application/json`, `Accept: application/json`, `Accept-Encoding: identity` | Status, `Content-Type`, `Retry-After` |

Rules of the job route:

- `Content-Type` is a fixed value of the gateway: `application/json` for `/key`, `application/octet-stream` for all others.
- `X-Docvault-End` (small letters and `_`, max 64) and `X-Docvault-Outputs` (one or two digits) go out only on `/result`. The HTTP client adds `Host` and `User-Agent`.
- A good answer is 200 with a `Content-Length` for `/key` and `/inputs`, and 204 for the others.
- An answer 400 to 599 keeps its status. The gateway reads max 64 KiB of its body and writes a new one with only the `code`. Without a readable code it is `internal_error`. `Retry-After` passes only as a number of seconds.
- No connection, a wrong certificate, a redirect or another answer that does not fit: 503 `service_unavailable` with `Retry-After: 1`. If a body breaks in the middle, the connection to the sandbox is closed.
- So the sandbox never sees the job token, also when `vault-service` repeats it in a header or in an error. The body of a good answer passes unchanged.

Redirects are never followed. TLS: job route trusts only the internal CA; AI route trusts the CAs of the Java runtime.

### 19.3 AI request schema

The reader walks through the JSON as a stream and fills a typed object. Then the gateway writes a **new** request from this object. A field that is not in this table gives 422 `ai_field_refused`. A double key, a wrong type, an empty list or a depth over 32 gives the same, also a body that is not exactly one JSON object, and a text with half of a surrogate pair, because it has no form in UTF-8. The size of the body is checked first: over 8 MiB gives 413 `ai_request_too_large`.

| Field | Rule |
|---|---|
| `model` | Exactly the model of the job, else 422 `ai_model_refused`, also when it is missing |
| `messages[]` | 1 to 200. `role`: `system`, `user`, `assistant`, `tool` |
| `messages[].content` | Text, or a list of parts. Can be missing only beside `tool_calls` |
| part `text` | `type`, `text` |
| part `image_url` | Only `image_url.url` that starts with `data:image/jpeg;base64,` or `data:image/png;base64,`, valid base64, max 2 MB (L19). `image_url.detail`: `low`, `high`, `auto`. Any other URL is refused |
| `messages[].tool_calls[]` | Only role `assistant`: `id` (max 64 characters), `type: function`, `function.name` (one of our five), `function.arguments` (text) |
| `messages[].tool_call_id` | Only role `tool`, and required there |
| `max_tokens` or `max_completion_tokens` | Exactly one is required, 1 to `maxOutputTokensPerCall` of the job (default L53). Too high: `ai_model_refused`. The provider gets the same field name |
| `temperature` | 0 to 1 |
| `response_format` | `text`, `json_object`, or `json_schema` with `name` (letters, digits, `_`, `-`, max 64), `strict` (missing is `false`), `schema`. Schema max 64 KiB (T), `$ref` only inside the document (`#...`) |
| `tools[]` | Only if the job has `tools = AGENT`. The gateway reads only `type: function` and `function.name`; `description`, `parameters` and `strict` are accepted and thrown away. Each tool comes at most once. It writes **its own** fixed definition from `job-contract` (`contract/v1/tools.json`) |
| `tool_choice` | `auto`, `none`, `required`, or `{"type": "function", "function": {"name": ...}}` with one of our five names |
| `parallel_tool_calls` | `false` only |
| `n` | Missing or 1 |
| `stream` | Missing or `false`. The new request always has `false`, because at least one provider streams when the field is missing ([page](https://developer.infomaniak.com/docs/api/post/2/ai/%7Bproduct_id%7D/openai/v1/chat/completions)). Streaming is not used in the MVP, because every caller reads whole answers |

So these are refused without a special rule: provider tools such as web search or web fetch, MCP servers, file IDs, URL sources, stored conversations, batch, metadata, user IDs, service levels, and all fields that a provider adds later.

Differences between models (token field, temperature, answer format) are in the model profile of part 06, not in the gateway.

A hacked sandbox B can still put any text of its documents into a permitted message to the permitted provider. The consent covers this provider. This limit is in architecture.md 4.5.

### 19.4 Answer

The gateway reads the whole answer (max 2 MiB, T), then writes a new one from known fields: `id` (replaced by a counter), `choices[0].index`, `.message.role`, `.message.content`, `.message.tool_calls`, `.finish_reason`, `usage.prompt_tokens`, `usage.completion_tokens`. The AI key is masked with `***` if it appears anywhere. An error body of the provider is never passed on.

- The answer is readable when it is one JSON object with a first choice, a message of the role `assistant`, and known fields of the right type. Unknown fields are left out. `content` and `finish_reason` can be missing or `null`; then they are `null`. A `finish_reason` has max 64 small letters or `_`; another form is not readable.
- `usage` goes out only with both numbers. Without them the answer is still good.
- The name of a tool in `tool_calls` is not checked here. The agent refuses an unknown one.

| Provider | Gateway answer | Job code if it stays so |
|---|---|---|
| 200, readable | 200 | - |
| 200, not readable or too large | 502 `ai_provider_error`, `providerStatus: 200` | `ai_provider_unavailable` |
| 400, 404, 413, 422 | 502, `providerStatus` | `ai_request_refused` |
| 401, 403 | 502, `providerStatus`. Technical alarm: the key is wrong | `ai_provider_unavailable` |
| 429 | 502, `providerStatus: 429`, `Retry-After` if present | `ai_provider_unavailable` |
| 5xx | 502, `providerStatus`, `Retry-After` if present | `ai_provider_unavailable` |
| Each other status, also a redirect | 502, `providerStatus` | `ai_provider_unavailable` |
| No connection, a wrong certificate or a broken connection | 502 without `providerStatus` | `ai_provider_unavailable` |
| No whole answer in 5 min (L45) | 504 `ai_provider_timeout` | `ai_provider_unavailable` |

`providerStatus` is a number in the problem JSON, only from the gateway. `Retry-After` passes only as a number of seconds. **Status 429 always means our own budget** (`job_budget_reached`). A rate limit of the provider is a 502 with `providerStatus: 429`. The gateway never repeats a call. The agent makes max 2 more tries for 429, 5xx, a broken answer and 504, after 2 s and 10 s, or as told by `Retry-After` up to 30 s ([06, section 2.4](06-ai-analyst.md)). The retries of the AI library are off, because each retry costs the full input again. The agent waits a little longer than the gateway, so it always gets a clear answer.

### 19.5 Budget

Three counters: calls, input tokens, output tokens. The limits come with the job (section 7.1). Part 06 owns the numbers.

1. **Before a call:** estimate = bytes of all text / 3 + fixed tokens per image (setting per provider) for input, and `max_tokens` for output (T). If the rest of the budget is smaller, or no call is left: 429 `job_budget_reached`. Nothing is sent.
2. Take the estimate from the budget.
3. **After the call:** replace the estimate by `usage` of the answer. Tokens that a model uses to think count as output.
4. No `usage`, an error after sending, or a timeout: the estimate stays, and `countsComplete` is `false`.

Only one AI call at a time per gateway; a second one waits. An estimate can be too low, so a job can go over its budget by the difference of **one** call. Then no other call starts.

### 19.6 Report and log

One line per request on standard output, and one report line after each AI call. The runner reads the newest report line. The first one is written before the line `gw listening`, so a unit without any AI call also has its proof.

```text
gw route=ai status=200 ms=0
gw report calls=0 in=0 out=0 refused=0 complete=true
gw listening
gw start_refused value=DOCVAULT_GATEWAY_START
gw fault
```

- `route`: `job_key`, `job_input`, `job_output`, `job_result`, `ai`, or `none` for a refused request. `status=0`: the connection broke before the answer was complete.
- `gw listening`: the runner waits for this line (15.4).
- `gw start_refused`: the name of the wrong start value: a variable, a name of 15.3, `standard_input` or `listen_address`.
- `gw fault`: a fault of the program, without details.
- Exit codes: 2 = start refused, 3 = own end. Each other code is a fault.

Never in a line: header, body, query, path of the caller, message of an exception.

### 19.7 Protection of the gateway itself

| Limit | Value (T) |
|---|---|
| Requests at the same time | 4. One more gets 503 `service_unavailable` with `Retry-After: 1` |
| Open connections | 16. One more is closed |
| Time to receive a request, from its first byte: TLS handshake, headers and body | 60 s; inputs and outputs 5 min. Then the connection is closed |
| Time to send an answer, after the whole request is there | 6 min, because the AI provider alone may take 5 min (L45) |
| Request line and headers | 16 KiB, with 32 bytes more counted for each header. Then the connection is closed |
| Whole call, from the first byte of the request to the end of the answer | 10 min. Then the connection is closed, also when `vault-service` does not answer |
| Job stream | Passed on in pieces of max 64 KiB, never held as a whole |
| Own end | After start limit + run limit + 60 s the gateway ends itself, also if the runner is dead |

Each answer leaves at once (`sun.net.httpserver.nodelay`). A refusal comes before the end of a large body, and then the gateway closes the connection. Measured with client and gateway on one machine, over localhost, with a body of 40 MB: without the setting 1,675 of 4,800 such answers were lost, and with it none of 4,800 ([run](https://github.com/artyomsv/scrivener/actions/runs/51942339814)). A lost refusal looks like a lost connection, so the sandbox sent the same file again and again. The gateway does not wait before it closes, as `vault-service` does (01, section 13). T-GTW-09 sends a file on and on after the refusal and sees each answer, also only on one machine.

A client that announces a large body and sends nothing holds one of the 16 connections until the time to receive a request is over: up to 5 minutes. It can do this only in its own unit.

Memory check: one AI request of 8 MiB is held up to two times (object and new bytes): it is read as a stream, and the new one is written in pieces. With one call at a time this fits into 192 MiB. T-GTW-02 checks it with the installed program, one processor and the heap of 72 MiB from [09, section 7.3](09-build-deploy-operate.md#73-java-start-options), also with a text that Java keeps with 2 bytes per letter. One call at a time comes with the budget (slice 15).

---

## 20. `docproc` image (sandbox A)

### 20.1 Content

| Part | Rule |
|---|---|
| Base | Empty. Python and the German locale come from the slim Python image by digest, see below |
| ClamAV | `clamscan` only. No daemon, no `freshclam`, no signatures in the image |
| PDF and images | pypdfium2, Pillow |
| Layout and tables | docling, CPU build |
| OCR | RapidOCR, with its models in the image and `use_cls` off: the step that turns single lines by 180 degrees loses digits. Chosen in spike 2 ([record](../spikes/spike-2-ocr.md)). Tesseract and EasyOCR only in the image of spike 2. EasyOCR with layout does not fit into 4 GiB (L38) at 216 dpi, the value of docling. It ran at 180 dpi with 3,659 MiB ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641)) |
| Barcodes | A PDF417 reader, chosen with `STATEMENT_IMPORT` (S). Not in the MVP image |
| Crypto | Tink for Python 1.16.1, in one file `docproc/crypto.py`. The rules for it are in [01, section 5](01-keys-and-sessions.md#5-envelopes) |
| Models | In the image under `/models`, listed in `models.lock` with source, licence and SHA-256. The build fails if a hash is different |
| Not in the image | A shell, a package manager, the public certificates (section 9.2, rule 3: only the certificate of the gateway counts), the programs curl, wget and git, a compiler, test files |
| Character sets | All tables of the C library (folder `gconv`). ClamAV changes a text into UTF-8 with them before it looks for a virus. The file names its own character set, so an attacker chooses the table. A short list would be a way around the scan |

**How a file comes into the image.** The image starts empty. `deploy/images/docproc-root.py` runs in the build and copies Python, our packages, `clamscan`, the tables for character sets, the German locale and two users. It asks the loader of Debian which libraries these programs need, and copies them with the entry and the licence text of their package. A new Python package, for example for OCR, is one row in `docproc/requirements.txt`. The libraries that it needs are found and copied, but only from packages that are in the stage `docproc-system` of `bases.Dockerfile`: so a new one of Debian is added there. When it is not there, the build stops and names it. A program of Debian, like ClamAV, is one more package in this stage and one path in the list `PROGRAMS`. Models are a layer of their own. A library that no file names, because a program loads it later by its name, is found by the tests that run inside of the image.

**First image.** It has Python, the locale, Tink and the check of the schemas, and it runs the whole job channel. With ClamAV and pypdfium2 it has all steps of `SCAN`. It has no docling and no model yet. A job type without its part ends with `internal_error` before its input is read. Nobody looks for a bank statement yet, so `statementFound` is always `false`. The work of `OCR` is written and tested with stand-ins, but the program does not start it, because the engine is missing. The page images and the second check of the type (20.3) are there. The parts come with the tickets of E17 and E18, and with them the values for docling and ONNX Runtime in the next line.

Fixed environment in the image: `DOCLING_ARTIFACTS_PATH=/models`, `HF_HUB_OFFLINE=1`, `OMP_NUM_THREADS=4`, `HOME=/work/home`, `TMPDIR=/work/tmp`, `PYTHONDONTWRITEBYTECODE=1`. RapidOCR uses ONNX Runtime, so also `ORT_DISABLE_TELEMETRY=1`: its telemetry is on by default and wrote a device ID and an event store to `HOME` and `TMPDIR`. With this value it wrote nothing. The remote services of docling stay off (its default). docling can [run without a network](https://docling-project.github.io/docling/faq/) if the models are present. The tools also run with a read-only root file system and the settings of 15.2, without a network ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641), 5 clean pages). Not verified: gVisor, 40 pages, hostile files.

### 20.2 Processes

```text
main (PID 1)         talks to the gateway, holds keys, checks, writes the result
 +- scan             clamscan, one run over a known marker and the file
 +- pdf worker       opens the file, renders pages, reads the text layer
 +- ocr worker       layout and OCR, one page after the other
```

- `main` never parses the file. A worker gets a path in `/work` and gives back lines over a pipe: first the word `ready`, then JSON. `main` checks this JSON before it uses it, and the whole result with the schema.
- A worker is a new program, not a copy of `main`. So its memory never had a key. It is given no variable of `main` and no open file. `main` ends the worker with all processes that it started.
- Workers get no keys. `main` overwrites the packet and the data keys after the inputs are open, as well as Python permits. All processes have the same user, so this is a help, not a wall. The wall is the sandbox.
- `main` makes itself not readable (`PR_SET_DUMPABLE` 0) before it asks for the packet and before it starts a worker. A worker that a file took over then gets a refusal for `/proc/<pid>/mem`, `/proc/<pid>/environ`, `ptrace` and `process_vm_readv`. If the setting does not work, the program ends with exit code 1. It does **not** stop these:
  - A worker can send a signal to `main` and end it. The job then fails.
  - A worker can read and change the files in `/work`, also those of the next worker.
  - A worker can see the start words and the state of `main` in `/proc`.
  - A worker can change limits of `main` with `prlimit`. It can only disturb the job with this.
  - A worker can read and change the memory of another worker, because a new program is readable again. So two workers never run at the same time.
  - A fault in the kernel, or a process with the right `CAP_SYS_PTRACE`. The container has no rights (15.2).
  - A worker can try the network of the sandbox. Without a key it cannot open or lock anything.
- A worker is always a new program and never a plain fork. A fork has a copy of the keys.
- **No process of a worker stays.** A process can leave the group of its worker. So `main` takes each process whose parent has ended (`PR_SET_CHILD_SUBREAPER`). After the end of each worker and before the next one starts, it ends all its children and waits for them, for max 5 s (T). If one stays, the job ends with `internal_error`.
- `main` closes standard output and error **before** it asks for the packet. Workers start with both on `/dev/null`. So no tool message with content can reach a container log.
- The inputs are the files `/work/in/<number>`, with the numbers of the packet.
- The scan and the OCR never run at the same time in one container. In the trial at the same time, one scan took up to 52.9 s ([run](https://github.com/artyomsv/scrivener/actions/runs/51490953600)).
- Each worker has a time limit and a memory limit of its own. A dead worker is started again for the next page. A page that ends the worker of the text layer goes to the engine. One that ends the engine gets `source: "NONE"`.

### 20.3 Steps

1. Set the core dump limit 1 (15.2, 16.2), close the outputs, make the program not readable for others and let it take the processes without a parent (20.2), make the folders of `HOME` and `TMPDIR` and the folder `/work/clam`, check the clock and the folders, make a key pair, ask for the packet. A clock before 1.12.2026 or a `/work` that is not empty is a fault: the program ends with exit code 1 and asks for nothing.
2. Get the input, open the stream part by part into `/work/in`, cut the padding, compare the size.
3. By type:

| Type | Steps |
|---|---|
| `SCAN` | Date of `daily.cvd` -> virus scan with a known marker in the same run -> real type from the first bytes -> password, damage, page count, page size -> text layer per page -> search for a bank statement. Order and checks: [05, section 5](05-documents-and-search.md) |
| `OCR` | Check the type again -> per page: image (L19), text layer or OCR, layout -> text layout. After the last page: lock the outputs one by one and send them. The page set is output 1 and holds the hash of each picture, so nothing can go out earlier. The pictures wait as files in `/work` |
| `STATEMENT_IMPORT` | Read all segments -> none missing -> unpack with a size limit -> XML parser without DTD, entities and network -> official schema -> values |

4. Send the result or a failure code. End.

The virus scan is not repeated in `OCR` and `STATEMENT_IMPORT`: they open the same locked file with the same data key, and a changed file does not open. These jobs exist only after a clean `SCAN`.

### 20.4 Virus scan

```text
clamscan --database=/signatures/current/ --tempdir=/work/clam --no-summary
         --max-filesize=100M --max-scansize=400M --max-recursion=17 --max-scantime=300000
         --max-htmlnormalize=100M --max-htmlnotags=100M --max-scriptnormalize=100M --max-embeddedpe=100M
         --alert-exceeds-max=yes --alert-encrypted-doc=yes --alert-encrypted-archive=yes
         --fail-if-cvd-older-than=7 --official-db-only=yes /work/marker /work/in/1
```

**Self-test in the same run.** An empty answer proves nothing. So each run also scans a small file with a known marker, the EICAR text. The program makes this file at run time in `/work/marker`; it is not in the image. Without `--infected`, clamscan ([manual](https://manpages.debian.org/unstable/clamav/clamscan.1.en.html)) writes one line per file. The program reads these lines. The exit code alone says nothing, because it is 1 in each good run. But another one, a crash or no end after 320 s (T) is `internal_error`, also when all lines are good. The scan has max 2 GiB of memory (T).

| Line of the marker | Lines of the file | Meaning | Job |
|---|---|---|---|
| `FOUND` | Only `OK` | Clean | Continue |
| `FOUND` | `FOUND`, and each name starts with `Heuristics.Encrypted` | clamscan cannot unlock the file, or a packed file inside of it, so it saw only locked bytes | `file_has_password` |
| `FOUND` | `FOUND`, and each name starts with `Heuristics.Limits` or `Heuristics.Encrypted` | A limit was reached, so the file was not scanned completely | `file_damaged` |
| `FOUND` | `FOUND`, another name | Virus | `virus_found`. The name is not reported |
| All other cases: no `FOUND` for the marker, no line for the file, another text | | The scan did not work | `internal_error` |

This form also sees a missing file and a folder without signatures ([run](https://github.com/artyomsv/scrivener/actions/runs/51495349840)).

**Messages.** clamscan writes its faults to another channel (stderr). The program puts both channels together, so such a message is "another text" and gives `internal_error`. This is needed: without memory, for example, clamscan goes on with a part of the file and says `OK`. In a normal run it says nothing there: not one message for 1,452 PDF files, many of them damaged on purpose ([run](https://github.com/artyomsv/scrivener/actions/runs/52020360698)). With 100 MiB of memory and two small rules, it wrote "cannot reallocate memory" and `OK` for a file with the test word ([run](https://github.com/artyomsv/scrivener/actions/runs/52024356842)).

**An empty file** is not our fault. It gives `file_type_refused` before clamscan starts.

**Limits.** `--alert-exceeds-max` is important: without it, a file over a limit is skipped and counts as clean. But not each limit gives this alert (source code of 1.4.6):

| Limit | Over it |
|---|---|
| `--max-filesize`, `--max-scansize`, `--max-files` (10,000), `--max-recursion`, `--max-scantime` | Alert, so `file_damaged` |
| `--max-htmlnormalize` (40 MB), `--max-htmlnotags` (8 MB), `--max-scriptnormalize` (20 MB), `--max-embeddedpe` (40 MB) | **Silent.** Our value is the one of `--max-filesize`, so the alert comes first |
| `--max-ziptypercg` (1 MB) | No effect in 1.4.6: a packed file never gets this step |
| `--max-partitions` (50), `--max-iconspe` (100), `--max-rechwp3` (16) | Silent. Only for images of disks, the icons of a Windows program and HWP documents. Not changed |
| `--pcre-match-limit` (100,000), `--pcre-recmatch-limit` (2,000), `--bytecode-timeout` (10 s) | Silent. One rule stops, the others go on. Not changed: a larger value gives a hostile file more time |

**No locked PDF passes.** A PDF can be locked and still open without a password. clamscan does not see each such lock, or it unlocks a content and then scans the locked bytes (source code of 1.4.6). Then it says `OK` and gives no alert. Four ways are known: a content without a filter; `/Encrypt` more than 2,048 bytes before the end; another spelling of this name, for example `/Encr#79pt`; `/XRef` in the words of a content. So the pdf worker opens each PDF with a random password, after clamscan. PDFium asks for a password only when the file is locked, and refuses the wrong one. With one kind of lock it does not ask: only the attachments are locked. So the worker also looks for the lock in the copy that PDFium writes for the count of the pages. Each locked PDF gives `file_has_password`. In two public sets with 1,449 test files, 33 locked ones changed to this code, and the answer of each other file stayed the same ([run](https://github.com/artyomsv/scrivener/actions/runs/52039795172)).

The price: a PDF that only its owner can change is refused too, and many real papers are like this. The person saves it without the lock and sends it again. artyomsv/scrivener#1183 scans an unlocked copy together with the original. It comes before the first real papers.

**What this scan does not see.** In these cases clamscan says `OK`:

1. A picture in a PDF that is not a JPEG. It is not unpacked. The same for each content with `/Image` in its words, also when it is no picture.
2. A content of a PDF that is packed only with LZW or run-length. It is unpacked only when it belongs to a page or is an attachment.
3. A locked PDF inside of another file, for example an attachment, with one of the four ways above.
4. A packed file with a password that does not stand at the start of a content, for example behind a picture. At the start, `--alert-encrypted-archive` finds it.
5. A RAR file. Debian has the program for it in another package, which is not in the image ([run](https://github.com/artyomsv/scrivener/actions/runs/52024356842)).
6. A hostile file that takes over `clamscan` itself. It can write its own good lines, and it can change the file before the next step reads it. Against that only the sandbox helps.

**A lock that is none.** When `/Encrypt` points to something that is no dictionary, PDFium reads the file as open. So the worker does not refuse it.

**Known limit for the unlocked copy** (artyomsv/scrivener#1183): PDFium can leave an object out of the copy. When ClamAV cannot unlock the original either, or says `OK` without an alert in one of the four ways above, nobody scans this object. We accept this with two conditions:

- PDFium leaves out what it does not use. So each later step that reads the PDF uses PDFium, or gets only our pictures and our text. Today this is true for the text layer and the page pictures. It is a condition for what does not exist yet: the use of docling and the import of a bank statement.
- The original goes back only to its own owner. The person can open the original in another program. That program can use this object, and nobody scanned it.

A new way can exist that nobody has found. So "clean" never means that a file is safe. The next steps parse each file in the sandbox.

**The slash at the end of `/signatures/current/` is important.** `current` is a link. With `--fail-if-cvd-older-than`, clamscan 1.4.6 skips a link, loads no signature and says nothing. Then each file counts as clean, with exit code 0. With the slash, or with the path of the real folder, it found the marker, also with the official signatures ([run](https://github.com/artyomsv/scrivener/actions/runs/51495349840)).

**Date of the signatures.** The answer of clamscan is no proof of the age. An empty folder also gives exit code 2 and the text "older than 7 days". And the option takes the youngest file of the folder: the full set passed with a `main.cvd` of 372 days. So the program reads the date of `daily.cvd` itself, before the scan:

1. The first 512 bytes of the file are its header, with fields between `:`. The ninth field is the time when the file was made, in seconds since 1970.
2. Older than L40: `signatures_too_old`. No `daily.cvd`, no number in this field, or a date more than one day in the future (T): `internal_error`.
3. A changed date does not help an attacker: clamscan refused an official file with a new date in its header ([run](https://github.com/artyomsv/scrivener/actions/runs/51495349840)).

The age option stays as a second check.

**Only a complete official set.** `clamscan` loads each file of the folder that it knows, also one that nobody signed, and one such file can switch a signature off. So before the scan the program opens the link `current` once, uses only the real folder from then on, and checks it:

1. It holds exactly `main.cvd`, `daily.cvd` and `bytecode.cvd`. Another name, a missing one, a link or a folder: `internal_error`.
2. The makers sign the content of a file but not its name. So the first name in its packed content after the licence must fit, for example `daily` for `daily.cvd`. Else an old set could stand there under another name: `internal_error`.

`clamscan` checks the signature of the makers itself. With one changed bit in any of the three files, or a changed date, the job ends with `internal_error`. `--official-db-only` is a second wall: with it, `clamscan` does not load rules that nobody signed. The three names and the two options stand in one file, `signature_set.py`. The tests with small rules lay another list over it, so a test of the image compares the shipped list. No word of the start, no variable and no field of a job changes the list. The product also never mounts anything over the program or gives it a `PYTHONPATH` (T-ARC-46).

**The age option needs dated files.** Do not use `--fail-if-cvd-older-than` with a folder that has no dated `.cvd` or `.cld` file. Loose signature files have no date, so the option compares a value that was never set.

Measured with ClamAV 1.4.6, the official signatures and the settings of 15.2 on two GitHub machines (runs [A](https://github.com/artyomsv/scrivener/actions/runs/51490953600) and [B](https://github.com/artyomsv/scrivener/actions/runs/51495349840)). Run A is red because of a fault in one test, not in these values.

| What | Time | Largest memory |
|---|---|---|
| Small file (260 KB) | 6.7 to 6.9 s | 964 MiB |
| PDF with 50 MB, 92 scanned pages | max 23.4 s | 1,047 MiB |
| The same with the marker in the same run | max 23.3 s, so no measurable extra time | 1,047 MiB |
| Scan, then OCR of 5 pages in one container of 4 GiB | | 1,849 MiB with the memory folders |
| Scan and OCR of 5 pages at the same time in one container of 4 GiB | one scan up to 52.9 s | 2,870 MiB with the memory folders |

With the larger limits, a page of 95 MB that is packed in a PDF needs 12.4 s and 252 MB in the memory folder. No file needed more than 1,112 MiB ([run](https://github.com/artyomsv/scrivener/actions/runs/52020360698)).

So memory does not force two jobs. `SCAN` stays one job per upload because of time: a scan with each page range would cost up to 23 s again.

Not verified: the target host, gVisor, 40 pages, real hostile files, ClamAV 1.4.7.

**Signatures.** A daily job outside the sandboxes (part 09) downloads them into a new folder, tests them, and then moves the link `current`. Sandboxes mount the volume read-only. On Kubernetes this job runs in the sandbox namespace, because a claim belongs to one namespace; it has its own role `signatures`. The claim must be readable from every node that runs sandboxes (part 09). The daily job writes the date of `daily.cvd` into the date file `signatures-at` in the root of the volume, as one line like `1970-01-01T00:00:00Z`. It writes the file after the move of the link, so a date is never younger than the set in use. The runner reads this file and reports the age. If the age is over 7 days (L40) or the file is missing, it asks for no `SCAN` job.

**Who can write into this volume decides what counts as a virus.** `clamscan` also loads files without the signature of the makers, and such a file can switch a signature off. So the wall is: only the job `signatures` can write there. `docproc` also refuses each set that is not complete and official, and looks at the names, the sizes and the times of the last change of the files and the folder again after the scan. The time of the folder also shows a file that came and went.

### 20.5 Hostile files

| Danger | Wall |
|---|---|
| Very large picture | Read the size from the header first. Over 100 million pixels (L47): `page_too_large`. This counts for a photo. For a huge picture inside of a PDF, only the 2 GiB of the worker are the wall ([05, section 6.3](05-documents-and-search.md#63-page-images)): its page is not drawn (T-DOC-18) |
| Picture in another form | Pillow opens hostile files too, and it has a parser for more than 40 forms. So `Image.open` gets a fixed list with one name: `JPEG` or `PNG`, as the first bytes of the file say. Of the camera data only the turn is used. Pillow runs only in `image_worker`, with its own limit of memory and time (20.2). `main` never imports it (T-DOC-17, T-DOC-18) |
| Very large PDF page | Size of the page at the wanted resolution is calculated before rendering. Same limit |
| Endless page | 120 s per page (L46), then the worker is killed. A file of 5 KB can draw 10 forms in each of 10 forms, and so on: only this wall stops it (T-DOC-17) |
| Script, link, attached file, form in a PDF | Never run, never opened, never followed. Counted only |
| Packed data (statement) | Max 20 MB after unpacking (L29) |
| Fault in a parser | One job, one user, no network, no AI route |

### 20.6 Splitting

Three different things have this name:

| What | Where |
|---|---|
| A long file becomes `OCR` jobs of 40 pages (L30) | `vault-service`, intake of `SCAN` |
| A scan becomes several documents (FR-25) | Job `SPLIT` in sandbox B, then a decision of the user (part 05) |
| The PDF file is cut into files | Never. A document is a page range. The original does not change |

### 20.7 Offline command for the corpus

`docproc corpus-text <file>` makes the text file of an official PDF ([06, section 16.1](06-ai-analyst.md)). The corpus editor runs it on the own machine, without a network, a packet or a key. It uses the same steps for text and OCR as an `OCR` job. It is not a job type.

---

## 21. `agent` image (sandbox B)

| Point | Rule |
|---|---|
| Content | Small Java 25 runtime, module `agent` and its libraries. No shell, no package manager, no harness program |
| Network | Only `DOCVAULT_GATEWAY_URL`. The AI library gets the address `https://gateway:8443/ai/v1`, and the certificate of the unit as its only trust |
| Java options | No heap dump, attach off, no debug port, no flight recording, error file in `/tmp`, end at memory error, heap max 60% of the limit (T) |
| Log | `SafeLog` with fixed codes. The arms drop it (Docker) or keep a few lines (Kubernetes) |
| Memory | 1 GiB (L39). Documents of one run (L50) are held as text only |

| Type | Work |
|---|---|
| `SPLIT`, `EXTRACT` | One AI call with an answer schema ([06, section 6](06-ai-analyst.md)) |
| `QUESTION`, `YEAR_ANALYSIS` | Loop of part 06 with exactly five tools: `list_documents`, `read_document`, `search_corpus`, `calculate`, `propose` |

Limits inside the loop (L51, L52) protect cost and time. The gateway enforces its own limits again, because the sandbox is not trusted.

If the answer says that it stopped at the token limit, the job fails with `answer_truncated`. A cut answer can still look complete.

For agent runs, the first step is the check of the corpus release: the SHA-256 of the input must be the value in the packet, else `packet_invalid`. `vault-service` checks the signatures of the versions and of the release before it builds the packet. The sandbox checks the signature of the release again, with the public key from the packet ([06, section 16.4](06-ai-analyst.md)). A fault gives `packet_invalid`.

---

## 22. Limits and configuration

Limits L30 to L49, L51 to L54 and L59 are in README, section 14. The ones that only this part uses, with more detail:

| No. | Limit | Value | Key `docvault.` | Checked by |
|---|---|---|---|---|
| L41 | Job packet before sealing | 4 MiB | `jobs.max-packet` | `vault-service` |
| L42 | Start of a unit, probe included | 3 min | `runner.start-timeout` | runner |
| L43 | Outputs per job | 41 | `jobs.max-outputs` | gateway, `vault-service` |
| L44 | Locked result without outputs | 16 MiB | `jobs.max-result-body` | gateway, `vault-service` |
| L45 | Wait for the AI provider / its answer | 5 min / 2 MiB | `gateway.ai-timeout`, `gateway.max-response` | gateway |
| L46 | Time per page | 120 s | `jobs.page-timeout` | `docproc` |
| L47 | Pixels per page (value from part 05) | 100 million | `jobs.max-page-pixels` | `docproc` |
| L48 | Packets per attempt with the same key | 3 | fixed | `vault-service` |
| L49 | Probe: rounds / end | 5 / 60 s | `runner.probe.rounds`, `runner.probe.deadline` | probe |

Start limit (3 min) must be shorter than the life of the job token (5 min). The runner checks this at start.

| Key | Used by | Default |
|---|---|---|
| `docvault.jobs.ocr-pages`, `.max-run`, `.heartbeat`, `.lease`, `.token-ttl`, `.max-tries`, `.pause`, `.parallel-per-vault`, `.max-result` | `vault-service` | README |
| `docvault.jobs.port` | `vault-service` | `8444`, the internal port (section 6). Only a test uses another one |
| `docvault.jobs.pod-proof` | `vault-service` | `false`; `true` from the gate step |
| `docvault.jobs.finish-import-after-lock` | reserved (D14) | `false` |
| `docvault.runner.arm` | runner | none |
| `docvault.runner.images.docproc`, `.agent`, `.gateway` | runner | none; must have a digest |
| `docvault.runner.namespace`, `.runtime-class` | runner | none, empty |
| `docvault.runner.docker.job-network`, `.ai-network`, `.signature-volume` | runner | `docvault-jobs`, `docvault-ai-out`, `clam-signatures` |
| `docvault.runner.probe.forbidden` | runner | none; list of `ip:port` |
| `docvault.runner.docproc.*`, `.agent.*`, `.gateway.*` | runner | L38, L39 |
| `docvault.gateway.job-origin`, `.job-ca` | runner, for the gateway | none |
| `docvault.gateway.providers.<id>.origin`, `.path`, `.auth`, `.key-file`, `.models`, `.image-tokens` | same | none; no built-in provider (D3) |

The gateway gets its values as environment: `DOCVAULT_GATEWAY_JOB_ORIGIN`, `_JOB_CA`, `_LISTEN_SUBNET`, `_START` (`STDIN` or `FILES`), `_END_AFTER`, and for unit B `_AI_ORIGIN`, `_AI_PATH`, `_AI_AUTH`, `_AI_MODEL`, `_AI_TOOLS`, `_AI_MAX_CALLS`, `_AI_MAX_INPUT`, `_AI_MAX_OUTPUT`, `_AI_MAX_OUTPUT_PER_CALL`, `_AI_IMAGE_TOKENS`. A missing or unknown name stops the start. Unknown is each other name that starts with `DOCVAULT_`. An error names the variable, never its value.

| Name | Form |
|---|---|
| `_JOB_ORIGIN` | `https://host` or `https://host:port`, no path |
| `_JOB_CA` | The certificates as PEM text, not a path |
| `_LISTEN_SUBNET` | `address/prefix`. The gateway must have exactly one address in it and listens only there |
| `_END_AFTER` | Whole seconds, max 86,400. The time runs before the secrets are read |
| `_AI_ORIGIN` | As `_JOB_ORIGIN` |
| `_AI_PATH` | The path of chat completions, for example `/v1/chat/completions`. Letters, digits, `-`, `.`, `_`, `~`; no part is empty or starts with `.` |
| `_AI_AUTH` | `BEARER`, the only way so far: the key goes out as `Authorization: Bearer` |
| `_AI_MODEL` | 1 to 128 letters, digits or `.`, `_`, `:`, `/`, `@`, `+`, `-` |
| `_AI_TOOLS` | `NONE` or `AGENT` |
| `_AI_MAX_OUTPUT_PER_CALL` | Whole number, 1 to 999,999 |

The first `_AI_` name makes this the gateway of a unit B. Then all of them are required, and the AI key too.

Until the gateway counts (slice 15), `_AI_MAX_CALLS`, `_AI_MAX_INPUT`, `_AI_MAX_OUTPUT` and `_AI_IMAGE_TOKENS` are unknown. So a gateway that would ignore the budget of its job does not start.

**Time check for OCR.** 40 pages in 30 minutes leaves 45 s per page. The target of NFR-52 is 24 s per page. 200 pages are 5 jobs; with 2 units this is 3 rounds of max 16 minutes = 48 minutes by the target. Spike 2 measured RapidOCR with 4 CPU and 40 pages ([record](../spikes/spike-2-ocr.md)): 7.21 s per page on an empty machine with made pictures, and 18.7 and 20.8 s with scans on a busy machine. So 40 pages take 5 to 14 minutes. L30, L31 and L38 stay.

---

## 23. Clean-up

| What | When | By |
|---|---|---|
| Unit: containers, pods, networks, Secret | End of each attempt, also after an error | Runner |
| Units of a dead runner | Next start of a runner; pods end by themselves by `activeDeadlineSeconds`; gateway by its own end time; the sandbox ends itself at the deadline of its packet, or after 2 min without its gateway | Runner, cluster, unit |
| Unit without a living attempt | Next runner heartbeat | `vault-service` answer |
| Outputs of an old or cancelled attempt | At the end of the attempt | `ObjectPurge` |
| `job_result` row, result secret, locked result | In the intake transaction. After a failure or a cancel: at once with an open vault, else at the next unlock | `vault-service` |
| Result that waits for an unlock | Never by time. The user sees "waits for unlock". It goes with the upload, the run or the account | User, `DeletionRun` |
| Token hash, public key | With the attempt row. The token does not work after the end of the attempt | `JobPurge` |
| Job and attempt rows | 30 days after the end (L71). Cost stays as a sum in `ai_month` | `JobPurge` |

---

## 24. Failure table

"Seen by" is the first part that notices. "Again" follows section 5.1.

| What happens | Seen by | Code | Result |
|---|---|---|---|
| Image cannot be pulled, no room in the cluster | runner | `sandbox_start_failed` | Again |
| Gateway does not listen in time | runner | `sandbox_start_failed` | Again |
| Probe finds an open target, or cannot prove the walls | probe | `isolation_not_proven` | `FAILED`, alarm, runner `BLOCKED` |
| Vault locked between claim and packet | `vault-service` | `vault_locked` | `WAITING_UNLOCK`, no try used |
| Job token too old or unknown | `vault-service` | 401 | Sandbox ends, `sandbox_start_failed`, again |
| Second public key | `vault-service` | `second_key_refused` | `FAILED`, alarm |
| Packet does not open, wrong schema, wrong hash of the corpus release | sandbox | `packet_invalid` | Again |
| Input does not open (wrong key or changed file) | sandbox | `file_damaged` for `SCAN`, else `packet_invalid` | By code |
| Sandbox crashes | runner | `sandbox_lost` | Again |
| Memory limit reached | runner | `sandbox_memory` | Again. The same file will often fail 3 times; the user then sees "technical error" |
| 30 minutes over | sandbox, runner or `LeaseSweep` | `job_timeout` | Again |
| Runner dies | `LeaseSweep`, max 2 min | `sandbox_lost` | Again; the unit is destroyed at the next start |
| Runner loses `vault-service` for 90 s | runner | - | Unit destroyed; the lease ends the attempt |
| `vault-service` restarts, job in `STARTING` | start | - | `WAITING_UNLOCK` |
| `vault-service` restarts, job in `RUNNING`, inputs already read | - | - | The sandbox repeats its calls; the result is accepted |
| Same, but inputs are not read yet, or outputs were already sent | sandbox | `sandbox_lost` | Again |
| S3 or PostgreSQL down | `vault-service` | 503 | Sandbox and runner repeat until the deadline |
| Result arrives after the lock | - | - | `RESULT_STORED`, intake at the next unlock |
| Result from an old attempt | `vault-service` | 409 `attempt_outdated` | Thrown away |
| Result does not open or breaks a rule | intake | `result_invalid` | `FAILED` |
| Virus | sandbox | `virus_found` | `FAILED`, upload `BLOCKED` at the next intake |
| Signatures too old | runner or sandbox | `signatures_too_old` | Again after 1 h; operator alarm |
| AI provider down | agent | `ai_provider_unavailable` | Again. Each attempt reserves cost again |
| AI answer has a wrong format | agent | `answer_invalid` | Again |
| Budget of the job is used up | gateway | `job_budget_reached` | `FAILED` |
| Consent taken back during the run | `vault-service` | `cancelled` | `CANCELLED` in max 15 s. Text that was sent cannot be called back |
| Counters of the gateway are missing | runner | - | Full reservation is charged |
| Destroy fails | runner | - | Again every 60 s; alarm after 5 min |

Alarms go to the technical log and a metric (part 09). `second_key_refused` also writes `SECURITY_ALARM` to the access log of the user, if the vault is open. With a locked vault only the worker role acts, and it has no right on the access log.

---

## 25. If D14 is "yes" (not decided)

This section is **not decided** and is not built. The base rule is in section 4 and 5. It only shows that the design stays open.

1. At the start of an import, while the vault is open, the service makes a `HeldImport` in memory: vault ID, user, upload IDs, the data keys of exactly these uploads, and an end time of max 12 hours (T). It never holds the vault key.
2. It also prepares the follow-up jobs of each upload: job ID, data key and result secret, both already locked with the vault key. One upload needs max 8: `SCAN`, `STATEMENT_IMPORT`, five `OCR`, and one `SPLIT` or `EXTRACT`. After a split, the user must decide, so the chain stops there.
3. After the lock, the claim list `:open` also has these vaults, but only for jobs of a held import.
4. A follow-up job reads the locked results of the job before it as inputs. The held result secrets open them for planning (page count) and for the packet. No record is written.
5. All results stay `RESULT_STORED`. The next unlock runs the intake in the normal order and skips making a job that already exists.
6. "Stop jobs", "Lock everywhere", a key change, a deleted upload, a withdrawn consent or a restart drops the `HeldImport`. The jobs go to `WAITING_UNLOCK`.

The states and tables do not change. New: the memory object, the skip rule in the intake, and a text in the UI.

---

## 26. Reuse from code-spire

Rule TD7: copy and adapt, no dependency. Source: [code-spire](https://github.com/artyomsv/code-spire), commit `992eb3a85c14779ce81e61636064776f7db4d022`. Each copied file gets a header with source path, commit and original licence. Before the copy, the author history of the file is checked (decisions.md 5.3).

| Our module | Source | Licence there | What changes |
|---|---|---|---|
| `gateway` | `spire-model-proxy`: `ModelProxy`, `PathGuard`, `RequestBody`, `Limits`, `ServerLimits`, `StallGuard`, `EchoMask`, `RequestLine`, `Replies`, `TrustBundle` | FSL-1.1-ALv2 | TLS inside, job routes, request schema, new answer, budget. Without: account mode, prefix paths, passing headers and query |
| `sandbox-probe` | `spire-publisher`: `Seal`, `SealMain` | FSL-1.1-ALv2 | Name lookup check, exit code 4, target numbers in the log |
| `sandbox-docker` | `spire-runtime-docker`: `DockerRunNetworks`, `Sidecars`, `ModelProxyContainer`, method `hostConfigFor` of `DockerRunRuntime` | Apache-2.0 | One sandbox and one gateway. No volumes, no swap, read-only root for all, no log for the sandbox, start values on standard input |
| `sandbox-k8s` | `spire-runtime-k8s`: `PodSupport`, `UnitPolicies`, `NodePlacement`, `UnitAnchor`, `UnitStartFailure`, `PodDisruption`, `ImagePullWait`, `ApiServerFault`, `ClusterSelfCheck`, `SelfCheckAccess`, `SelfCheckProbes` | Apache-2.0 | Two pods, memory volumes only, job channel rule, runtime class, admission check |
| `sandbox-runner` | `spire-run-worker`: ideas of `OrphanWatchdog`, `WorkspaceLeases` | FSL-1.1-ALv2 | Written new. A lost unit is destroyed, never kept |
| Claim SQL | `spire-orchestrator`: pattern of claim, lease and database clock | FSL-1.1-ALv2 | Two steps, attempt number in each write |
| Chart | `deploy/helm/spire/templates/run-namespace.yaml`, `run-worker-rbac.yaml` | see its `LICENSING.md` | Fewer rights, more policies |
| Tests | Contract test for all arms, second cluster without network rules | Apache-2.0 | Our cases |

Not taken: unit inputs through environment and Secrets, init and publish containers, the egress proxy container, harness adapters. Our gateway has fixed targets, so it needs no proxy behind it.

---

## 27. Spike 2 plan

A spike is a small throwaway test. The code does not go into the product. [10, section 19.2](10-testing-and-quality.md) has the short list and the form of the record. This is the working plan.

### 27.1 Questions and pass marks

| No. | Question | Pass (T) | If not |
|---|---|---|---|
| S2-1 | Do `docproc` tools run with a read-only root, `noexec` memory folders, a user without rights and no network? | Yes, all steps | List each path that needs a change |
| S2-2 | Does any tool write outside `/work` and `/tmp`? | No file; marker test finds nothing | Change settings, or replace the tool |
| S2-3 | Time per scanned page: Tesseract, RapidOCR, EasyOCR | 24 s or less in one unit with 4 CPU (= 12 s with 2 units, part 10) | Fewer pages per job, more units, or smaller layout model |
| S2-4 | Largest memory of `SCAN` and of `OCR` with 40 pages | 4 GiB or less, memory folders included | Higher L38, or fewer pages |
| S2-5 | Wrong digits per engine on German scans | Best engine is named; numbers are written down | Compare again with 300 and 400 dpi |
| S2-6 | Time and memory of `clamscan` with full signatures | 60 s or less | Keep a scan job per upload, not per page range; look at a smaller signature set |
| S2-7 | The same with gVisor | Not more than 50% slower | Measure Kata; plan more units |
| S2-8 | Java seals, Python opens, and the other way round: packet, input stream, result | Both directions open; RFC 9180 test values pass | Second library for Python, by part 01 |
| S2-9 | Does the probe see a wall that opens late or not at all? | Yes, in 20 of 20 starts | More rounds |
| S2-10 | Index size and opening time for 25,000 pages | L60, and max 5 s to open | Part 05 |

### 27.2 Set-up

| Point | Value |
|---|---|
| Machines | The machine of the owner with local Docker; one k3s test node with gVisor. Write down CPU, memory, disk and versions |
| Papers | Self-made `TEST-` pages with CHF 0.01 and 1970-01-01, printed and scanned again; and official blank forms and samples. No private papers |
| Sets | 5 pages, 40 pages, 200 pages; text layer only, scan only, mixed; one photo; one turned page; one empty page |
| Hostile set | Password PDF, cut PDF, very large picture, PDF with 201 pages, the [EICAR](https://www.eicar.org/download-anti-malware-testfile/) test file |
| Ground truth | The known text of the self-made pages |

### 27.3 Steps

1. Build a trial image with the three OCR engines and `models.lock`.
2. Run it with the exact settings of section 15.2, without the job channel, input from a memory folder.
3. Marker test: put `CANARY-SPIKE2` in a page. Search container layers, volumes, logs and the Docker folder.
4. Measure time, memory and temporary files per tool.
5. Compare the digits with the ground truth.
6. Virus scan alone, then in one container with OCR, to see if the split into two jobs is needed for memory.
7. Seal and open between Java and Python with fixed values.
8. Networks and probe on Docker. Then the same on k3s, with and without gVisor.
9. Index test with 25,000 made pages (part 05).
10. Write the record: numbers, versions, decisions for L19, L30, L31, L38, L46 and L47.

**Stop sign:** if a page takes more than 60 s on 4 CPU with the best engine, or a tool cannot run without disk, stop and ask the owner: more hardware, or OCR on the device.

---

## 28. Tests of this part

Part 10, section 12, owns the tests (`T-JOB`, `T-SBX`, `T-GTW`) and their levels. The cases below are the ones that this part needs for its slices:

| No. | Test |
|---|---|
| J1 | Two claims at the same time never get the same job; the third job of a vault waits (L36) |
| J2 | Each transition of README 10.2, and each transition that is not in the table is refused |
| J3 | A write with an old attempt changes nothing: heartbeat, output, result, end |
| J4 | Kill `vault-service` after each step of 8.1 and 12.2. No double record, no lost result |
| J5 | Kill the runner in each step of 13.2. No unit lives longer than the lease plus one runner start |
| J6 | Token used after 5 minutes, two times with the same key, two times with another key |
| J7 | Lock between claim and key; lock between key and result |
| J8 | Two AI jobs with budget for one: only one starts |
| J9 | Gateway refuses: other path, query, other model, too many tokens, unknown field, web search tool, MCP server, URL image, file ID, double key |
| J10 | Gateway: answer without `usage`, broken answer, 401, 429, no answer, key in the answer |
| J11 | From a sandbox: internet, DNS, database, S3, Keycloak, Kubernetes API, metadata address, public port of `vault-service`, another gateway. All fail |
| J12 | Runner is `BLOCKED` on a cluster that does not enforce policies |
| J13 | Marker `CANARY-` in a document, also after a killed run and after a crashed worker: not in container settings, logs, Kubernetes objects, volumes, node disk, service logs |
| J14 | Container settings of 15.2 and 16.2 on the real container and pod, not only in the request |
| J15 | Admission policy refuses: changed command, extra container, other AI address, host path, policy with an IP block |
| J16 | A result with a wrong schema, wrong job ID, missing output, wrong hash, very deep JSON: `result_invalid`, nothing stored |

Timers are switched off in tests. The test calls the sweep method itself.

---

## 29. Not verified

| Point | Closed by |
|---|---|
| Memory of the internal listener with the real handlers, S3 and more than one stream. One stream of 200 MB with a test handler stays under 32 MiB, and CI tests it | Slice 9 |
| Standard input with docker-java on Docker Desktop | Slice 6 |
| `keytool` as a child process in the runner image | Slice 6 |
| docling, RapidOCR and ClamAV with read-only root, `noexec` and no temporary files on disk. Works on Docker with 5 clean pages, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51482966641)). A search for a marker found nothing on the host after a normal run, a killed run and, with core limit 1, a crashed worker ([run](https://github.com/artyomsv/scrivener/actions/runs/51500228295)). Open: 40 pages, hostile files, Kubernetes, gVisor, Docker Desktop | Spike 2 |
| Core dump limit 1: no page content on the host disk after a crash. Works on Docker, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51500228295)). Open: a pod, where the first process sets the limit; how a Java program in an image without a shell sets it; the crash of a Java process | E02-13; slices 6 and 18 |
| `clamscan` with the command of 20.4 on the target host and with gVisor; with 40 pages and real hostile files; ClamAV 1.4.7, which repairs faults that let a hostile file stop the scan of 1.4.6. Debian does not have it yet for our release, and brings new versions as normal updates. Its `libxml2` also has open faults. artyomsv/scrivener#1158 has the list: no `SCAN` job for real papers before that. With 1.4.6 and the official signatures it works on GitHub machines, 24.12.2026: max 23.4 s for 50 MB ([run](https://github.com/artyomsv/scrivener/actions/runs/51495349840)) | artyomsv/scrivener#1158; E02-13; slice 10 |
| What `clamscan` does not see: some pictures and contents of a PDF, a locked PDF inside of another file, some packed files (20.4 has the list). And locked PDF files are all refused | artyomsv/scrivener#1183; the rest: artyomsv/scrivener#1158 |
| The virus scan of `docproc` with the official signatures in the full run (20.4): a changed bit, a changed date, another file as `daily.cvd` and half a set are never clean. Works in a trial of the same scripts, 26.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/52012903651)). Open: the first run of `nightly.yml` | The first green full run |
| T-UPL-05: the state `BLOCKED`, where only delete is possible. `docproc` gives `virus_found`, also for the EICAR text in a PDF, but nothing starts a `SCAN` job yet | artyomsv/scrivener#378 |
| The test port of the runner on the first address of each unit network, when the runner is a container | Slice 7 |
| Tink for Python in the product: HPKE and streaming with the same bytes as Java. Works in the trial with Tink 1.16.1 for Python and 1.24.0 for Java, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51494358072)). Open: the product code, the real packet, other processors than x86-64 | Test T4 of part 01, slice 9 |
| Memory of the gateway with an 8 MiB request in its real container of 192 MiB (L39). The installed program without a container stays under it (T-GTW-02) | The first gateway image |
| Memory of the agent with 50 documents | Slice 17 |
| `usage` numbers, answer format and tool calls of the Swiss provider | Spike 3 |
| Admission policy on sub-paths of pods, and optional CEL fields on the chosen cluster | Slice 20 |
| Name lookups in an `internal` Docker network fail. They failed in all 100 rounds of the trial with Docker 28.0.4, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51468600946)). Open: the probe in Java | Slice 7 |
| gVisor with memory volumes: speed and memory accounting | Spike 2 |
| Signature claim that many nodes can read on the chosen cluster | Part 09 |

---

## 30. Build slices

Each slice is one pull request or less. "Needs" names slices of this part, or another part. Slices 1 to 10 belong to build step 3a, 11 and 12 to 3b, 13 to 17 to 3d and later, 18 and 19 to 3a on Kubernetes, 20 to the gate step.

| No. | Slice | Needs | Acceptance check |
|---|---|---|---|
| 1 | `job-contract`: job types, states, failure codes, schemas for `SCAN` packet and result | README | A test compares the lists with README 10; a sample with one unknown field is refused |
| 2 | Job table engine: create, state changes, `endAttempt`, without HTTP | 1, part 02 | J2 and J3 pass on a real PostgreSQL |
| 3 | Claim, lease, heartbeat, `LeaseSweep`; vault list from a fake `OpenVaults` | 2 | J1 passes; a job with an old lease is `QUEUED` again with `tries` + 1 |
| 4 | Internal listener on 8444 with the four `/internal` routes and the Keycloak role | 3, part 09 | Role missing: 403. `/internal` on 8443: 404. `/api` on 8444: 404. A 200 MB test stream does not raise the memory by more than 32 MiB |
| 5 | `sandbox-api`: records, interface, contract test with a fake arm | 1 | The contract test finds a fake arm that leaves a unit behind |
| 6 | Docker arm: one hardened container and a gateway dummy, start values on standard input | 5 | J14 passes for Docker; `docker inspect` shows no secret |
| 7 | Docker networks and `sandbox-probe` | 6 | J11 passes on Docker; the probe fails when a normal bridge is used |
| 8 | Gateway with TLS and the job route only | 7 | Job part of J9 passes; unit A has no AI path (404) |
| 9 | `/job/v1/key`, inputs, outputs, result; sealing with `vault-crypto`; a test sandbox that gives back `TEST-` text | 4, 8, part 01 | J6 and J7 pass; a `TEST-` file goes in and its locked result comes back |
| 10 | Runner loop, intake frame, `SCAN` with ClamAV in the first `docproc` image, signature volume | 9, spike 2, part 05 (slices 1 to 5). Same work as slice 6 there | A clean `TEST-` PDF gives a page count; the EICAR file gives `virus_found`; J4, J5, J13 and J16 pass |
| 11 | `docproc`: OCR of one page range, page images, pages that cannot be read | 10 | A 5-page `TEST-` scan gives text with places; a killed worker loses only its page |
| 12 | Import chain: `SCAN` to several `OCR` jobs, waiting and continuing at the unlock | 11 | An 81-page file makes 3 jobs; lock in the middle, unlock, all pages are there once |
| 13 | Cost and consent checks in the claim, settlement at the end. Same work as slices 4 and 5 of part 06 | 3, part 06 (slices 1 and 2) | J8 passes; without counters the full reservation is charged; a withdrawn consent stops a running job in 15 s |
| 14 | Gateway AI route: request schema, new request, new answer, against a fake provider | 8 | J9 and J10 pass; memory stays under 192 MiB with an 8 MiB request |
| 15 | Gateway budget and report line | 14 | The call after the last token is refused with 429; the report equals the numbers of the fake provider |
| 16 | `agent` image with one fixed call: `EXTRACT` with a `TEST-` pack | 9, 13, 15, part 06 (slice 3) | A `TEST-` letter gives a value of CHF 0.01 with its place; the image has no shell |
| 17 | `agent`: `SPLIT`, then the loop with `calculate`, then the other tools one by one | 16, part 06 (slices 9 and 13 to 15) | A scripted fake model calls each tool; an unknown tool name gives an error result and is counted |
| 18 | Kubernetes arm: namespace, rights, policies, two pods, probe | 7, 9, part 09 (B14) | The contract test passes on kind; J11 and J14 pass; too many rights keep the runner `BLOCKED` |
| 19 | Wall test at start, second cluster without network rules, runtime class for gVisor on k3s | 18 | J12 passes; a missing runtime class keeps the runner `BLOCKED`; J13 passes on k3s |
| 20 | Gate step: admission policy, pod token, TokenReview, pod UID in `info` | 19, part 01 | J15 passes; a token of another pod gives 403 `pod_proof_invalid` |
