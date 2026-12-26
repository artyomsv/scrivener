# 03 API

Status: design phase, 23.12.2026. No code exists. (T) marks a target that we propose and did not measure.

This part owns: bodies of all `/api` paths, headers, paging, idempotency, version conflicts, the error mapper, response headers, the polling path, the OpenAPI file and the endpoint list for the isolation test. Paths, states, error codes and limits (L01 to L74) come from [README.md](README.md). Bodies of `/internal` and `/job` belong to [04-jobs-and-sandbox.md](04-jobs-and-sandbox.md); section 15 gives only the outer rules.

Contents: 1 Request rules. 2 Order of checks. 3 CSRF. 4 Paging. 5 Idempotency. 6 Versions. 7 Errors. 8 Shared types. 9 Login, account, vault. 10 Uploads and documents. 11 Search and export. 12 Jobs and changes. 13 AI and corpus. 14 Periods, returns, log, administration. 15 Internal and sandbox paths. 16 OpenAPI and TypeScript types. 17 API changes. 18 Isolation test. 19 Not verified. 20 Build slices.

---

## 1. Request rules

| Topic                                             | Rule                                                                                                                                                                                                                                               |
| ------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Body                                              | `application/json`, UTF-8, max 1 MiB (L20), else 413 `file_too_large` before the rest is read. Exceptions: the unlock key and the two file uploads are `application/octet-stream`                                                                  |
| Unknown JSON field, double field, wrong JSON type | 400 `malformed_request`. The answer never repeats the name or the value, because both come from the client                                                                                                                                         |
| Known field with a bad value                      | 400 `invalid_field` with `fields`. A word that is not in its list is `not_allowed`; another form of an ID, a day or a time is `wrong_format`                                                                                                       |
| Missing value                                     | The field is left out. In `PATCH`, a missing field means "no change" and `null` means "remove the value"                                                                                                                                           |
| Text                                              | Trimmed, Unicode NFC, no control characters except line feed in notes and questions. Empty after the trim = missing                                                                                                                                |
| Query parameters                                  | Only `offset`, `limit`, `after`, `active` and `confirm`; for the login path `prompt=login`, and the fields of Keycloak at the callback. An unknown or double one, an empty value, or a value with an encoded character, is 400 `malformed_request` |
| Compression                                       | No compression of answers. A mix of secret and chosen text in one compressed answer can leak by its size                                                                                                                                           |
| Other origins                                     | No CORS headers. A preflight `OPTIONS` gets 405                                                                                                                                                                                                    |
| Request rate                                      | Max 20 requests per second per user, short peak 60 (L24). Then 429 with `Retry-After`. Section 7.3 lists the other limits                                                                                                                          |

**Headers on every `/api` answer**, set by one filter, also on errors:

```http
Cache-Control: no-store
X-Request-Id: 00000000-0000-4000-8000-000000000000
X-Content-Type-Options: nosniff
Referrer-Policy: no-referrer
Cross-Origin-Resource-Policy: same-origin
Content-Security-Policy: default-src 'none'; frame-ancestors 'none'; sandbox
```

The headers of the HTML page itself are set by `web` (part [09](09-build-deploy-operate.md)).

**Raw answers:** originals are `application/octet-stream`, page images are `image/png` or `image/jpeg`, export parts are `application/zip`. All have `Content-Disposition: attachment`; only an export part has a file name (`export-1.zip`, `export-2.zip`). There is no `Range` support (`Accept-Ranges: none`) and no `ETag`. The browser reads files and images with `fetch` and gives a saved file its real name from the JSON data. An export part is a plain download link, because it is too large for page memory. So a file name is never in a URL or a header. `Content-Length` is sent if the size is known. A read fault in the middle cuts the connection; a `fetch` caller compares the length and never shows a part as the whole.

---

## 2. Order of checks

One request passes these steps. The first fault answers.

| Step | Check                                                                                                                                                                              | Fault                                                                                 |
| ---- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------- |
| 1    | Port and path: `/api` only on the public port                                                                                                                                      | 404 without body                                                                      |
| 2    | Login (Quarkus OIDC), except state A. An unknown path is 404 before that, and so is a path that is not written in its normal form, for example with `..`, `;` or an encoded letter | 499 for script requests, 401 else. Only `/api/auth/login` sends a browser to Keycloak |
| 3    | CSRF rule (section 3)                                                                                                                                                              | 403 `origin_refused`                                                                  |
| 4    | Request rate                                                                                                                                                                       | 429 `too_many_requests`                                                               |
| 5    | Role for CE and OP                                                                                                                                                                 | 403 `role_missing`                                                                    |
| 6    | Account state. In `CLOSING` only these work: `/api/me`, `/api/public-config`, `/api/auth/*`, `/api/account`, `/api/account/deletion`, `/api/access-log`, `/api/changes`            | 409 `account_closing`                                                                 |
| 7    | Vault state: S needs a vault                                                                                                                                                       | 404 `not_found`                                                                       |
| 8    | Vault session for V: cookie, `sub`, `sid`, both times                                                                                                                              | 423 `vault_locked`                                                                    |
| 9    | Setup finished, for all paths of sections 10 to 14 with state V                                                                                                                    | 409 `vault_setup_incomplete`                                                          |
| 10   | Content type, size, JSON, fields                                                                                                                                                   | 415, 413, 400                                                                         |
| 11   | Record exists for this user                                                                                                                                                        | 404 `not_found`                                                                       |
| 12   | Idempotency key: replay or conflict                                                                                                                                                | first answer, or 409 `idempotency_conflict`                                           |
| 13   | Fresh check, consent                                                                                                                                                               | 403                                                                                   |
| 14   | Version and state of the record                                                                                                                                                    | 409                                                                                   |
| 15   | Limits of the vault and of the month                                                                                                                                               | 422, 429, 503                                                                         |

Steps 5 to 9 are one filter. It reads the annotation `@Needs` of the REST method (section 16). It stands before the resources, which look at the content type first. A path that needs a login and has no such method is 404, a method that the path does not have is 405. Part [01](01-keys-and-sessions.md), section 10.4 has the details of step 8.

Step 8 stands before step 11: a locked vault answers the same for each ID, real or not.

A new user row (`app_user`) is made at the first `GET /api/me` after the login. This is part of the login, not a change by GET that another site could use: it holds only the `sub`, a random `LogUserId` and default values. Two first calls at the same time make one row. `POST /api/vault` makes no user row. Without one it answers 401 `login_required`, and the page starts again with `GET /api/me`.

After an account deletion, the login cookie of the browser can still be valid for a short time. The service keeps the `sub` in memory for 10 minutes (T, longer than the 5 minutes of the access token). In this time it makes no new row for it, ends the local login and answers as `ANONYMOUS`. After that, a renewal fails, because the Keycloak user is gone.

---

## 3. CSRF rule

For each POST, PUT, PATCH and DELETE under `/api`, except `/api/auth/backchannel-logout`:

1. `X-Docvault-Request` must be exactly `1`.
2. If `Origin` is there, it must equal `docvault.public-origin`. The text `null` is refused.
3. If `Origin` is missing, `Sec-Fetch-Site` must be `same-origin`.
4. If both are missing: refused.

`GET /api/auth/logout` is refused when `Sec-Fetch-Site` is `cross-site`.

The rule does not depend on the login type. There is no other exception, also not in development.

`X-Docvault-Activity: user` on any request to a path with state V, also GET, extends the idle time (statement 13.2 in [02](02-data-model.md)). The browser sets it only for a request that a click, key or touch started. The change feed, retries and automatic reloads never set it.

---

## 4. Paging

```ts
interface Page<T> {
  items: T[];
  total: number;
  offset: number;
  limit: number;
}
```

- Default `offset` 0, `limit` 50, max 200 (L21). A bad number is 400 `invalid_field`, never silently corrected.
- `offset` above `total` gives an empty list, not an error.
- Each list has a fixed order that ends with the ID, so two pages never show the same row twice while nothing changes.
- The form follows `ListPage` and `PageParams` in [code-spire](https://github.com/artyomsv/code-spire); the numbers are read from text, because a bad `int` parameter would give 404.
- Lists that can never be long (methods, sessions, consents, years, proposals of one run) are plain `{ "items": [] }`.

---

## 5. Idempotency

`Idempotency-Key` (UUID) is required on these requests. The tables below mark them with **I**.

| Path                                                                                                     | Record                        |
| -------------------------------------------------------------------------------------------------------- | ----------------------------- |
| POST `/api/vault`                                                                                        | vault                         |
| POST `/api/vault/methods`                                                                                | unlock method                 |
| POST `/api/account/deletion`                                                                             | deletion task                 |
| POST `/api/uploads`                                                                                      | upload                        |
| POST `/api/uploads/{uploadId}/read`, `/api/documents/{documentId}/extraction`, `/api/jobs/{jobId}/retry` | job                           |
| POST `/api/documents/{documentId}/values`                                                                | value                         |
| POST `/api/consents`                                                                                     | consent                       |
| POST `/api/agent/runs`                                                                                   | agent run                     |
| POST `/api/open-questions`                                                                               | open question                 |
| POST `/api/periods`, `/api/periods/{periodId}/filing`, `/api/filings/{filingId}/freeze`                  | period, return, frozen return |
| POST `/api/admin/corpus/sources`, `/api/admin/corpus/sources/{sourceId}/versions`                        | source, version               |

Not needed: `vault/checks` and `exports` (they live only for minutes and give no lasting record), queries, and decisions (the version protects them).

How it works:

1. The key row is written in the same transaction as the record, and before it: hash of the key, route, `body_check`, record ID, end time (L22).
2. The same key again, same route, same body: the service reads the record **as it is now** and answers with the first status (201 or 202). No answer body is stored, because it would be readable. If the record is deleted since then: 404 `not_found`.
3. The same key with another route or body: 409 `idempotency_conflict`.
4. Two requests at the same time: the second waits for the first transaction, then follows rule 2. If the first one failed, the second makes the record. If it waits longer than the lock limit (02, section 2): 503 `service_unavailable`.
5. A failed request writes no key row, so the client may send the same key again.
6. No key, two keys or a key that is no UUID: 400 `malformed_request`.
7. The key belongs to one `sub`. Two users with the same key do not see each other.

`IdempotencyFilter` reads the header of each method with `@Idempotent`. The service makes the record with `Idempotency.once`, inside its transaction.

`body_check` is made over the bytes of the body as received, plus the path. The browser therefore repeats a request with the same bytes. The value of the header `X-Docvault-Check` is not part of it: in a replay, the used check is accepted, because nothing new happens.

The browser makes a new key per user action and keeps it for retries of this action.

---

## 6. Versions and decisions

- Answers of versioned records hold `version`. PATCH, PUT and decisions send the version that the person saw. A difference gives 409 `version_conflict`, and nothing is changed. The browser reads the record again and shows the dialog `D-CONFLICT`.
- A successful change answers with the new record. The browser needs no second request.
- The values of a document have one common version (the value set).
- `account` and unlock method labels have no version. The last change wins.
- DELETE sends no version: a person who deletes a record wants it gone in each version.
- A repeated decision with the same result and an old version also gives `version_conflict`. After the reload the user sees that it is done.

---

## 7. Errors

### 7.1 Mapper

Format: README, section 11. One class `ErrorMapper` in `docvault.service.web` makes all error answers.

| Cause                                                   | Answer                                                                                                                                                                                                                           |
| ------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Refusal(code)` from our code                           | Status of the code. `Refusal` has a code, field codes with the names of our fields, and a waiting time. No free text                                                                                                             |
| Fault in reading JSON                                   | 400 `malformed_request`                                                                                                                                                                                                          |
| Unknown path, bad UUID in the path                      | 404 `not_found`                                                                                                                                                                                                                  |
| Another fault that Quarkus finds                        | 401 `login_required`, 403 `role_missing`, 405 `method_not_allowed`, 413 `file_too_large`, 415 `media_type_refused`, 503 `service_unavailable`. All others from 400 to 499, for example a wrong `Accept`: 400 `malformed_request` |
| SQL and S3 faults                                       | Table in [02, section 4](02-data-model.md); S3 not reachable: 503 `service_unavailable`                                                                                                                                          |
| Keycloak not reachable, also when it must renew a login | 503 `login_service_unavailable`. For the login, the callback and the logout as a page: 302 to `/welcome` (01, section 12)                                                                                                        |
| Everything else                                         | 500 `internal_error`. The log gets `REQUEST_FAILED` with request ID, class name and route name, no message text                                                                                                                  |

- `Retry-After` is in whole seconds, rounded up, and is on each 429 and on 503 `service_unavailable`. Without a value in section 7.3 it is 1 for `too_many_requests`, 3600 for `ai_limit_reached` and 5 for `service_unavailable` (T).
- 499, and 401 of the login check, come from Quarkus and have no body. The browser handles the status, not the body.
- After headers of a raw answer are sent, no error body is possible. The connection is closed.

### 7.2 Common codes

The endpoint tables name only the **special** codes. These are always possible:

| Group                   | Codes                                                                                                                                                                                         |
| ----------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| All                     | `malformed_request`, `invalid_field`, `login_required`, `method_not_allowed`, `media_type_refused`, `too_many_requests`, `internal_error`, `service_unavailable`, `login_service_unavailable` |
| Changing requests       | `origin_refused`, `account_closing`                                                                                                                                                           |
| State V                 | `vault_locked`, and from section 10 on `vault_setup_incomplete`                                                                                                                               |
| Path with an ID         | `not_found`                                                                                                                                                                                   |
| Requests with `version` | `version_conflict`                                                                                                                                                                            |
| Requests with **I**     | `idempotency_conflict`                                                                                                                                                                        |
| Requests with **F**     | `fresh_check_required`                                                                                                                                                                        |

### 7.3 Limits by path

| Path                                           | Limit                                                                                                                                                | Answer                                      |
| ---------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------- |
| All with a login, except `/api/public-config`  | L24: 20 per second per user, peak 60                                                                                                                 | 429, `Retry-After: 1`                       |
| `/api/public-config`, `/api/me`                | 50 per second for all clients together (T), in `web`. Not per address: behind the ingress all clients can have the same address (part 09, section 9) | 429 without body, `Retry-After: 1`          |
| `POST /api/vault/checks`, `PUT .../unlock-key` | L08: 10 failed in 10 min                                                                                                                             | 429, `Retry-After: 600`                     |
| `PUT /api/uploads/{uploadId}/content`          | L14: 3 at the same time                                                                                                                              | 429, `Retry-After: 5`                       |
| `POST /api/uploads`                            | L13: 100 announced and not finished                                                                                                                  | 422 `too_many_files`                        |
| `GET /api/exports/{exportId}/parts/{part}`     | 1 at the same time (T)                                                                                                                               | 429, `Retry-After: 30`                      |
| JSON answer                                    | Max 60 s (T)                                                                                                                                         | 503                                         |
| Upload stream                                  | No byte for 30 s, or 15 min in total (T)                                                                                                             | connection closed, upload stays `RECEIVING` |

How L24 counts:

- One counter per `sub` of the checked login token, in the memory of the service. All devices of a user share it.
- The counter is a bucket with 60 requests. Each request takes one, and it fills again with 20 per second. So request 61 at once is refused, and a refused request takes nothing. `docvault.web.max-rate` (1 to 1,000) changes the rate; the peak is always 3 times the rate.
- `GET /api/me` counts when it has a login. `/api/public-config` never reads the login, so only the limit in `web` holds there. A request that step 2 or 3 refuses does not count.
- A full bucket is deleted. The service keeps max 1,000 buckets (T). For one more user, the fullest bucket goes, so a user who sends too much stays refused.
- The `sub` is in no log line and no metric.

---

## 8. Shared types

```ts
type Uuid = string;
type Instant = string; // 1970-01-01T00:00:00Z
type IsoDate = string; // 1970-01-01
interface Money {
  amount: string;
  currency: string;
} // "0.01", "CHF"
interface Place {
  page: number;
  box: [number, number, number, number];
}
interface Items<T> {
  items: T[];
}
```

| Rule                  | Value                                       |
| --------------------- | ------------------------------------------- |
| `Money.amount`        | `^-?[0-9]{1,12}(\.[0-9]{1,2})?$`            |
| Name, label, issuer   | max 200 characters (L23)                    |
| Note, question        | max 4,000 characters (L23)                  |
| Year                  | 1900 to 2100                                |
| Arrays in requests    | max 200 entries, except `documentIds` (L50) |
| Binary values in JSON | base64url without padding                   |

Table columns below: **State** as in README, section 8. **I** = idempotency key. **F** = fresh check for the named purpose, in the header `X-Docvault-Check`. An answer without a named status is 200.

---

## 9. Login, account, vault

```ts
interface PublicConfig {
  appName: string;
  languages: ("de" | "en")[];
  version: string; // version: of the release (11, section 11.4)
  features: string[]; // names of the flags that are on
  limits: {
    fileBytes: number;
    filePages: number;
    filesPerUpload: number;
    parallelUploads: number;
    idleSeconds: number;
    totalSeconds: number;
    warningSeconds: number;
  };
}
interface Me {
  appState: "ANONYMOUS" | "NO_VAULT" | "SETUP" | "LOCKED" | "OPEN" | "CLOSING";
  roles: ("corpus-editor" | "operator")[];
  language?: "de" | "en";
  name?: string;
  email?: string; // from the login token, not stored by the app
  idleEndsAt?: Instant;
  totalEndsAt?: Instant; // only with a vault session, also in SETUP
  version: string; // build of the service
}
interface AccountView {
  language: "de" | "en";
  monthLimitMicros: number;
  maxMonthLimitMicros: number;
  state: "ACTIVE" | "CLOSING";
  deletion?: { state: "PLANNED" | "RUNNING"; dueAt: Instant };
}
interface VaultView {
  id: Uuid;
  state: "SETUP" | "ACTIVE" | "CLOSING";
  version: number;
  methods: MethodView[];
  keyChange?: KeyChangeView;
  name?: string;
  jurisdiction?: string;
  persons?: Person[]; // only if the vault is open
}
interface Person {
  personId?: Uuid; // missing = new person
  name: string;
  role: "PRIMARY" | "PARTNER" | "CHILD" | "OTHER";
  birthYear?: number;
}
type MethodKind = "VAULT_CODE" | "RECOVERY_KEY";
interface MethodView {
  id: Uuid;
  kind: MethodKind;
  state: "UNTESTED" | "ENROLLED" | "ACTIVE";
  createdAt: Instant;
  lastUsedAt?: Instant;
  label?: string;
  keyNumber?: number; // only if the vault is open; keyNumber: recovery key
  contentDamaged?: true; // only if the vault is open: label and number cannot be opened
}
interface KeyChangeView {
  kind: "RELOCK" | "REENCRYPT";
  state: "KEY_CHANGED" | "RELOCKING" | "REENCRYPTING" | "DONE";
  doneRows: number;
  totalRows: number;
  startedAt: Instant;
  finishedAt?: Instant;
}
interface SessionView {
  id: Uuid;
  current: boolean;
  deviceType: "DESKTOP" | "PHONE" | "TABLET" | "OTHER";
  startedAt: Instant;
  lastActiveAt: Instant;
  idleEndsAt: Instant;
  totalEndsAt: Instant;
}
```

| Method and path                          | State                                 | Request                                                                                                                                                               | Answer                                                                                                                                  | Special errors                                                                                                         |
| ---------------------------------------- | ------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------- |
| GET `/api/public-config`                 | A                                     | -                                                                                                                                                                     | `PublicConfig`                                                                                                                          | -                                                                                                                      |
| GET `/api/me`                            | A                                     | -                                                                                                                                                                     | `Me`. Without login: `ANONYMOUS`, no other data than `version` and `roles: []`. A broken or old login cookie is no login                | `login_service_unavailable`, also without a login, after a login that Keycloak did not answer                          |
| GET `/api/auth/login`                    | A                                     | `prompt=login` for a fresh login                                                                                                                                      | 302 to Keycloak. After the login always to `/`. Without Keycloak to `/welcome`. No target parameter, so no open redirect                | -                                                                                                                      |
| GET `/api/auth/callback`                 | A                                     | Query of Keycloak                                                                                                                                                     | 302 to `/`. Also for an old callback. Without Keycloak to `/welcome`                                                                    | -                                                                                                                      |
| GET `/api/auth/logout`                   | A                                     | -                                                                                                                                                                     | 302 to Keycloak, then `/`, which shows `/welcome`. Without Keycloak directly to `/welcome`. Ends all vault sessions of this login first | `origin_refused`                                                                                                       |
| POST `/api/auth/backchannel-logout`      | A                                     | Form field `logout_token`                                                                                                                                             | 200 without body. Bad token: 400                                                                                                        | -                                                                                                                      |
| GET `/api/account`                       | L                                     | -                                                                                                                                                                     | `AccountView`                                                                                                                           | -                                                                                                                      |
| PATCH `/api/account`                     | L                                     | `{ language?, monthLimitMicros? }`. The limit is 0 to the maximum of the operator (L55); `null` = default                                                             | `AccountView`                                                                                                                           | -                                                                                                                      |
| POST `/api/account/deletion`             | L, **I**, F `DELETE_ACCOUNT` optional | `{}`                                                                                                                                                                  | 202 `AccountView`. With a check: `RUNNING`. Without: `PLANNED`, 7 days (L07)                                                            | `fresh_login_required` (no check, and login older than L06), `state_conflict`                                          |
| DELETE `/api/account/deletion`           | L                                     | -                                                                                                                                                                     | `AccountView`                                                                                                                           | `state_conflict` (already runs)                                                                                        |
| POST `/api/vault`                        | L, **I**                              | `{ restart?: true }`. No name: no key exists yet. `restart` deletes an own vault in `SETUP` and makes a new one, for a user who lost the vault code during the set-up | 201 `VaultView`, state `SETUP`                                                                                                          | `vault_exists` (without `restart`, or the vault is not in `SETUP`)                                                     |
| GET `/api/vault`                         | S                                     | -                                                                                                                                                                     | `VaultView`                                                                                                                             | -                                                                                                                      |
| PATCH `/api/vault`                       | V                                     | `{ version, name?, jurisdiction?, persons? }`. `persons` replaces the list; max 20                                                                                    | `VaultView`                                                                                                                             | `not_found` (a `personId` is no person of this vault), `state_conflict` (a removed person is still used by a document) |
| GET `/api/vault/key-change`              | V                                     | -                                                                                                                                                                     | `KeyChangeView` of the newest change                                                                                                    | `not_found`                                                                                                            |
| POST `/api/vault/key-change`             | V, F `LOST_METHOD`                    | `{}`. The user replaces the lost method first; this call then gives all data new keys and removes no method                                                           | 202 `KeyChangeView`, `REENCRYPT`. All other vault sessions end                                                                          | `key_change_running`, `method_list_damaged`                                                                            |
| POST `/api/vault/lock`                   | L                                     | `{ scope: 'THIS' \| 'ALL' }`                                                                                                                                          | 204, deletes the cookie. Also 204 if nothing is open                                                                                    | -                                                                                                                      |
| POST `/api/vault/activity`               | V                                     | `{}` with `X-Docvault-Activity: user`                                                                                                                                 | `Me`                                                                                                                                    | -                                                                                                                      |
| GET `/api/vault/sessions`                | L                                     | -                                                                                                                                                                     | `Items<SessionView>`                                                                                                                    | -                                                                                                                      |
| DELETE `/api/vault/sessions/{sessionId}` | L                                     | -                                                                                                                                                                     | 204                                                                                                                                     | -                                                                                                                      |

- **PATCH `/api/vault`.** A field that is not there changes nothing. An empty `name` or `jurisdiction` takes the stored one away, and an empty `persons` takes all persons away. A request without all three is `name` / `required`.
- `jurisdiction` has the form of the sources (02, section 6.12), for example `CH` or `CH-ZH`. The core does not know which packs exist, so it checks only the form.
- A person needs `name` and `role`. `birthYear` is a year (section 8). A `personId` that stands twice is `persons` / `not_allowed`. More than 20 persons are `persons` / `too_large`. A new person gets a random ID.
- The PATCH works also in `SETUP` while the vault is open. The first content is then written before the set-up ends.
- An open vault always has `persons` in `VaultView`, also as an empty list. A content of the vault row that does not open is a fault of the storage: `GET /api/vault` of the open vault gives `internal_error`, and the next unlock is refused too (01, section 8.3, step 7).

### 9.1 Unlock methods and checks

The protocol and all byte formats are in part [01](01-keys-and-sessions.md).

```ts
interface StartCheck {
  purpose: CheckPurpose;
  methodKind: MethodKind;
  methodId?: Uuid;
}
interface CheckView {
  id: Uuid;
  vaultId: Uuid;
  purpose: CheckPurpose;
  expiresAt: Instant; // vaultId: input of the unlock key
  state: "STARTED" | "PASSED" | "USED" | "FAILED" | "EXPIRED";
  methodId: Uuid; // the method whose unlock key must come
}
interface NewMethod {
  kind: MethodKind;
  label?: string; // only while the vault is open
  replaces?: Uuid; // the method of the same kind that the new one follows
}
```

| Method and path                              | State                                                                                                                                                    | Request                                                                                                                                              | Answer                                                                                                                                                                                                              | Special errors                                                                                                                                                                                                     |
| -------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| POST `/api/vault/checks`                     | S                                                                                                                                                        | `StartCheck`. `methodId` is required for `ENROL_METHOD` and `TEST_METHOD`; for all other purposes the service takes the `ACTIVE` method of this kind | 201 `CheckView`, state `STARTED`                                                                                                                                                                                    | `not_found` (`methodId` is no method of this vault, for each purpose), `vault_locked` (the purpose needs an open vault), `state_conflict` (no method of this kind has the right state)                             |
| PUT `/api/vault/checks/{checkId}/unlock-key` | S                                                                                                                                                        | Raw, exactly 32 bytes                                                                                                                                | `CheckView`, state `PASSED` or `USED`. `UNLOCK`, and the first `ENROL_METHOD` in `SETUP`, also set the vault cookie. A passed `TEST_METHOD` of a replacement also starts `RELOCK` and ends all other vault sessions | `check_expired`, `vault_locked`, `unlock_failed`, `method_test_failed`, `key_change_running`, `method_list_damaged`, `vault_capacity_reached`, `state_conflict`                                                    |
| POST `/api/vault/methods`                    | S in `SETUP`, else V with F `REPLACE_VAULT_CODE` or `REPLACE_RECOVERY_KEY`, by `kind`; also in `SETUP` when the call removes an `ENROLLED` method; **I** | `NewMethod`                                                                                                                                          | 201 `MethodView`, `UNTESTED`                                                                                                                                                                                        | `not_found` (`replaces` is no method of this vault), `key_change_running`, `method_list_damaged`, `vault_locked` (the call needs the open vault), `state_conflict` (`replaces` is missing or names a wrong method) |
| PATCH `/api/vault/methods/{methodId}`        | V                                                                                                                                                        | `{ label }`, 1 to 200 characters. No version: the last change wins                                                                                   | `MethodView`                                                                                                                                                                                                        | `not_found`                                                                                                                                                                                                        |

- The vault code and the recovery key never leave the browser. No type has a field for them, and an unknown field is refused. Only the unlock key travels, as the raw body of `unlock-key`.
- Each check needs the unlock key, for both kinds and for each purpose. There is no weaker check for an action.
- The body of `unlock-key` with another length is 400 `malformed_request`.
- A check is bound to `sub`, login and purpose. It becomes `USED` in the same transaction as its action.
- A `checkId` of another user or of another login gives the same answer as one that does not exist: 404 `not_found`. Only the login that started the check sees `check_expired` (its time is over) and `state_conflict` (it was used, or a newer check ended it).
- A missing, unknown, used, old or foreign check in `X-Docvault-Check` always gives the same answer: 403 `fresh_check_required`.
- `replaces` is required if the vault has a method of this kind, and it names the `ACTIVE` one. In `SETUP`, it can also name the unfinished recovery key. An unfinished vault code in `SETUP` is replaced with `restart` (POST `/api/vault`), because no other method could open the vault. `replaces` is missing only for the first method of a kind, and after a restore that left no `ACTIVE` method of this kind ([01, section 6.2](01-keys-and-sessions.md)).
- The call first deletes an unfinished method of the same kind (`UNTESTED` or `ENROLLED`). If it was `ENROLLED`, this starts a key change `RELOCK`, because its code or paper could exist. So a kind never has more than 2 rows (L09).
- In `SETUP` the call works also with a closed vault. Three things need the vault key, so they give `vault_locked` then: a `label`, the end of an `ENROLLED` method, and the end of a recovery key with a stored number, which the new key takes over.
- `keyNumber` is in the answer when the vault is open. If it is missing for a recovery key of an open vault, and `contentDamaged` is missing too, the number is 1.
- A damaged content (the locked bytes or their data key do not open) does not stop `GET /api/vault`: the answer is 200, and this method has `contentDamaged: true` and no `label` and no `keyNumber`. All other methods are as usual. The technical log gets `method_content_damaged` with the method ID. PATCH writes the content again, and it works also when another one is damaged. A damaged recovery key can also be replaced (01, section 7.1).
- The `ACTIVE` method works until the new one passes `TEST_METHOD`. If a key change still runs at that moment, the answer is `key_change_running`, the check stays unused, and the browser tries again later.
- No path removes a method alone. One `ACTIVE` vault code and one `ACTIVE` recovery key must always stay (FR-04).

Example, unlock with the vault code:

```http
POST /api/vault/checks
{"purpose":"UNLOCK","methodKind":"VAULT_CODE"}

201 {"id":"00000000-0000-4000-8000-000000000001","vaultId":"00000000-0000-4000-8000-000000000003",
     "purpose":"UNLOCK","state":"STARTED",
     "expiresAt":"1970-01-01T00:02:00Z","methodId":"00000000-0000-4000-8000-000000000002"}

PUT /api/vault/checks/00000000-0000-4000-8000-000000000001/unlock-key
Content-Type: application/octet-stream
<32 bytes>

200 {"id":"00000000-0000-4000-8000-000000000001","vaultId":"00000000-0000-4000-8000-000000000003",
     "purpose":"UNLOCK","state":"USED",
     "expiresAt":"1970-01-01T00:02:00Z","methodId":"00000000-0000-4000-8000-000000000002"}
Set-Cookie: __Host-docvault=...; Path=/; Secure; HttpOnly; SameSite=Strict
```

---

## 10. Uploads and documents

Meaning and rules: part [05](05-documents-and-search.md).

```ts
interface UploadView {
  id: Uuid;
  version: number;
  name: string;
  mediaType: string;
  sizeBytes: number;
  readingState:
    | "RECEIVING"
    | "STORED"
    | "READING"
    | "SPLIT_REVIEW"
    | "READ"
    | "FAILED"
    | "BLOCKED";
  problem?: string; // failure code
  pageCount?: number;
  unreadablePages?: number[];
  statement?: "FOUND" | "IMPORTED" | "INVALID";
  documentIds: Uuid[];
  jobs: JobView[];
  createdAt: Instant;
}
interface UploadPage extends Page<UploadView> {
  progress: { finishedPages: number; knownPages: number; secondsLeft?: number }; // rule: part 05, section 3.7
}
interface Range {
  firstPage: number;
  lastPage: number;
  documentTypeId?: string;
  confidence?: number;
}
interface SplitPlanView {
  id?: Uuid;
  uploadId: Uuid;
  version?: number; // both missing: no stored plan, ranges of today
  origin: "MACHINE" | "PERSON";
  ranges: Range[];
  decision?: "APPROVED" | "REJECTED";
  decidedAt?: Instant;
}
// CHECKED without a value: a person said that there is none, for example "no year"
interface Attribute<T> {
  value?: T;
  state: "MACHINE" | "UNCLEAR" | "CHECKED";
  place?: Place;
  differs?: { value: T; place?: Place };
}
interface DocumentView {
  id: Uuid;
  uploadId: Uuid;
  version: number;
  firstPage?: number;
  lastPage?: number;
  name: string;
  type?: Attribute<string>;
  year?: Attribute<number>;
  person?: Attribute<Uuid>;
  issuer?: Attribute<string>;
  personText?: string;
  documentDate?: Attribute<IsoDate>;
  mediaType: string;
  sizeBytes: number;
  readingState: UploadView["readingState"];
  reviewState: "NO_VALUES" | "TO_CHECK" | "CHECKED";
  valuesToCheck: number;
  duplicate?: {
    kind: "SAME_FILE" | "SAME_PAPER";
    otherDocumentId: Uuid;
    decision?: "SAME" | "DIFFERENT";
  };
  inFrozenReturn: boolean;
  sharesUpload: boolean; // other documents use the same file
  otherYears?: { documentId: Uuid; name: string; year: number }[]; // only for one document: part 05, section 17
  createdAt: Instant;
}
interface DocumentFilter {
  years?: number[];
  noYear?: boolean;
  documentTypeIds?: string[];
  noType?: boolean;
  personIds?: Uuid[];
  noPerson?: boolean;
  issuers?: string[];
  amount?: { min?: string; max?: string; currency: string };
  reviewStates?: DocumentView["reviewState"][];
  readingStates?: UploadView["readingState"][];
  openDuplicate?: boolean;
}
interface DocumentQuery {
  filter?: DocumentFilter;
  withCounts?: boolean;
  sort?: {
    by: "UPLOADED" | "NAME" | "YEAR" | "TYPE" | "ISSUER" | "REVIEW_STATE";
    direction: "ASC" | "DESC";
  }; // default UPLOADED, DESC
  offset?: number;
  limit?: number;
}
interface DocumentPage extends Page<DocumentView> {
  counts?: Record<
    "year" | "type" | "person" | "issuer" | "reviewState",
    { value?: string; count: number }[]
  >;
}
interface PageText {
  page: number;
  pageSetVersion: number;
  source: "TEXT_LAYER" | "OCR" | "STATEMENT" | "NONE";
  turned: 0 | 90 | 180 | 270;
  width: number;
  height: number; // pixels of the page image
  text: string;
  words: [number, number, number, number, number, number, number][]; // form: part 05, section 6.4
  blocks: { kind: string; start: number; length: number; box: Place["box"] }[];
}
interface Reading {
  text: string;
  money?: Money;
  quote?: string;
  place?: Place;
}
interface ValueView extends Reading {
  id: Uuid;
  fieldId: string;
  type: ValueType;
  personId?: Uuid;
  row?: number;
  state: "MACHINE" | "UNCLEAR" | "CALCULATED" | "CHECKED";
  origin: "EXTRACT" | "STATEMENT_IMPORT" | "PERSON" | "CALCULATION";
  corrected: boolean;
  dismissed: boolean;
  machine?: Reading;
  differs?: Reading;
  steps?: Step[];
  checkedAt?: Instant;
  yearBefore?: {
    documentId: Uuid;
    text: string;
    money?: Money;
    state: ValueView["state"];
  }; // part 05, section 17
}
interface ValueSetView {
  documentId: Uuid;
  version?: number;
  items: ValueView[];
} // no version = no value yet
interface ValueInput {
  text: string;
  money?: Money;
  place?: Place;
  personId?: Uuid;
  row?: number;
}
```

`ValueType` and `Step` are the types of README, section 16.

| Method and path                                            | State    | Request                                                                                                                                                                    | Answer                                                      | Special errors                                                                                                |
| ---------------------------------------------------------- | -------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| POST `/api/uploads`                                        | V, **I** | `{ name, sizeBytes, mediaType }`                                                                                                                                           | 201 `UploadView`, `RECEIVING`                               | `file_too_large`, `file_type_refused`, `too_many_files`, `vault_full`                                         |
| PUT `/api/uploads/{uploadId}/content`                      | V        | Raw stream with `Content-Length` = `sizeBytes`                                                                                                                             | `UploadView`, `STORED` or `READING`                         | `file_too_large`, `file_type_refused`, `size_mismatch`, `state_conflict` (content is there)                   |
| GET `/api/uploads`                                         | V        | `offset`, `limit`                                                                                                                                                          | `UploadPage`, newest first. All uploads that are not `READ` | -                                                                                                             |
| GET `/api/uploads/{uploadId}`                              | V        | -                                                                                                                                                                          | `UploadView`                                                | -                                                                                                             |
| POST `/api/uploads/{uploadId}/read`                        | V, **I** | `{}`                                                                                                                                                                       | 202 `UploadView`                                            | `state_conflict` (`RECEIVING`, `READING`, `SPLIT_REVIEW`, `BLOCKED`)                                          |
| DELETE `/api/uploads/{uploadId}`                           | V        | `?confirm=frozen`                                                                                                                                                          | 204                                                         | `used_in_frozen_return`                                                                                       |
| GET `/api/uploads/{uploadId}/split-plan`                   | V        | -                                                                                                                                                                          | `SplitPlanView`                                             | `state_conflict` (not `READ` or `SPLIT_REVIEW`, or only one page)                                             |
| POST `/api/uploads/{uploadId}/split-plan/decision`         | V        | `{ version?, decision: 'APPROVED' \| 'REJECTED', ranges?: Range[] }`                                                                                                       | `UploadView`                                                | `state_conflict`                                                                                              |
| POST `/api/documents/query`                                | V        | `DocumentQuery`                                                                                                                                                            | `DocumentPage`                                              | -                                                                                                             |
| GET `/api/documents/{documentId}`                          | V        | -                                                                                                                                                                          | `DocumentView`                                              | -                                                                                                             |
| PATCH `/api/documents/{documentId}`                        | V        | `{ version, name?, documentTypeId?, year?, personId?, issuer? }`. Each sent field becomes `CHECKED`, also with the same value. `null` = there is none, for example no year | `DocumentView`                                              | -                                                                                                             |
| DELETE `/api/documents/{documentId}`                       | V        | `?confirm=frozen`                                                                                                                                                          | 204                                                         | `used_in_frozen_return`                                                                                       |
| GET `/api/documents/{documentId}/content`                  | V        | -                                                                                                                                                                          | Raw original file of the whole upload                       | -                                                                                                             |
| GET `/api/documents/{documentId}/pages/{page}/image`       | V        | -                                                                                                                                                                          | Raw image                                                   | `not_found` (not read yet, or not a page of this document)                                                    |
| GET `/api/documents/{documentId}/pages/{page}/text`        | V        | -                                                                                                                                                                          | `PageText`                                                  | same                                                                                                          |
| GET `/api/documents/{documentId}/values`                   | V        | -                                                                                                                                                                          | `ValueSetView`                                              | -                                                                                                             |
| POST `/api/documents/{documentId}/values`                  | V, **I** | `{ version?, fieldId, value: ValueInput }`                                                                                                                                 | 201 `ValueSetView`; the new value is `CHECKED`              | -                                                                                                             |
| PUT `/api/documents/{documentId}/values/{valueId}`         | V        | `{ version, action: 'CONFIRM' \| 'CORRECT' \| 'DISMISS' \| 'RESTORE', value?: ValueInput }`                                                                                | `ValueSetView`                                              | `state_conflict` (`CALCULATED`)                                                                               |
| GET `/api/documents/{documentId}/values/{valueId}/history` | V        | -                                                                                                                                                                          | `Items<{ version, at, state, origin, text, money? }>`       | -                                                                                                             |
| POST `/api/documents/{documentId}/extraction`              | V, **I** | `{}`                                                                                                                                                                       | 202 `JobView`                                               | `consent_required`, `consent_outdated`, `ai_limit_reached`, `state_conflict` (no text yet, or a reading runs) |
| POST `/api/documents/{documentId}/duplicate-decision`      | V        | `{ version, otherDocumentId, decision: 'SAME' \| 'DIFFERENT' }`                                                                                                            | `DocumentView`                                              | `state_conflict` (no mark)                                                                                    |

Details:

- **Upload.** `POST` checks the announced data; `PUT` checks the first bytes (PDF, JPEG, PNG) before it writes anything to S3. If the stream breaks, the upload stays `RECEIVING` and the browser may send the whole content again within one hour (L18). There is no resume in the middle. `web` must pass this path without buffering to disk (part 09).
- **Split.** `ranges` must cover each page of the upload exactly once, in order. Else 400 with `ranges` / `not_allowed`. `REJECTED` keeps one document over all pages. `APPROVED` without `ranges` takes the proposal. `version` is missing only when no plan was stored.
- **Values.** `value` is required for `CORRECT` and refused for the other actions. `RESTORE` takes `DISMISS` back. A `fieldId` that the pack does not know is `not_allowed`. For type `MONEY`, `money` is required.
- **Page number** is the page of the upload, not of the document.
- **Access log.** `GET /api/documents/{documentId}` writes `DOCUMENT_OPENED`, max once per document and vault session. The image, text and value paths write nothing.

---

## 11. Search and export

```ts
interface SearchRequest {
  text: string;
  filter?: DocumentFilter;
  offset?: number;
  limit?: number;
}
interface SearchHit {
  documentId: Uuid;
  name: string;
  nameMatches: Match[];
  documentTypeId?: string;
  year?: number;
  issuer?: string;
  pageCount: number; // number of pages that match
  pages: {
    page: number;
    pageSetVersion: number;
    snippet: string;
    snippetMatches: Match[];
    matches: Match[];
  }[]; // max 3
}
type Match = [number, number]; // start and length in plain text, never HTML
interface SearchAnswer extends Page<SearchHit> {
  complete: boolean;
  indexedPages: number;
  totalPages: number;
}
interface ExportView {
  id: Uuid;
  parts: { number: number; approxBytes: number }[];
  endsAt: Instant;
}
```

| Method and path                            | State         | Request                                                            | Answer                                                   | Special errors                                       |
| ------------------------------------------ | ------------- | ------------------------------------------------------------------ | -------------------------------------------------------- | ---------------------------------------------------- |
| POST `/api/search`                         | V             | `SearchRequest`, `text` 1 to 200 characters and max 10 words (L25) | `SearchAnswer`, best hit first. `total` counts documents | -                                                    |
| POST `/api/exports`                        | V, F `EXPORT` | `{}`                                                               | 201 `ExportView`                                         | `state_conflict` (an export stream runs)             |
| GET `/api/exports/{exportId}/parts/{part}` | V             | -                                                                  | Raw `application/zip`                                    | `not_found` (also after a restart or after `endsAt`) |

- The plan of an export lives only in memory: 4 hours (L26), or until a restart, "Lock everywhere" or a new export. After a lock and a new unlock, the next part needs no new fresh check (part 05, section 18).
- A part that has started may finish after the lock (FR-09). No other path does this.
- Search words stand only in the body. They are never logged.

---

## 12. Jobs and changes

```ts
interface JobView {
  id: Uuid;
  type: JobType;
  state: JobState;
  tries: number;
  failureCode?: string;
  createdAt: Instant;
  startedAt?: Instant;
  finishedAt?: Instant;
  target?: { kind: "upload" | "document" | "agent_run"; id: Uuid }; // only if the vault is open
}
interface Changes {
  cursor: string;
  reset: boolean;
  appState: Me["appState"];
  idleEndsAt?: Instant;
  totalEndsAt?: Instant;
  items: { kind: ChangeKind; id: Uuid; version?: number }[];
}
```

`JobType`, `JobState` and `ChangeKind` are the lists of README, sections 10 and 12.

| Method and path                 | State    | Request                          | Answer                                      | Special errors                                                                                   |
| ------------------------------- | -------- | -------------------------------- | ------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| GET `/api/jobs`                 | L        | `active=true`, `offset`, `limit` | `Page<JobView>`, newest first               | -                                                                                                |
| GET `/api/jobs/{jobId}`         | L        | -                                | `JobView`                                   | -                                                                                                |
| POST `/api/jobs/{jobId}/cancel` | L        | `{}`                             | `JobView`. Already `CANCELLED`: same answer | `state_conflict` (`DONE`, `FAILED`)                                                              |
| POST `/api/jobs/{jobId}/retry`  | V, **I** | `{}`                             | 201 `JobView` of the **new** job            | `state_conflict` (not `FAILED` or `CANCELLED`, or virus), `consent_required`, `ai_limit_reached` |
| POST `/api/jobs/cancel-all`     | L        | `{}`                             | `{ cancelled: number }`                     | -                                                                                                |
| GET `/api/changes`              | L        | `after`                          | `Changes`                                   | -                                                                                                |

### 12.1 Polling path

Contract: README, section 12. Details:

- **Cursor.** Text form `<start>-<number>`: a random value of this service start, and a counter per user. The browser does not read it.
- **`after` missing, unknown, or too old:** `reset: true`, no items, and the newest cursor. The browser then reads its visible data again.
- **`after=0`:** all items, while the feed still holds its first item. Else like "too old".
- **Order.** The service writes the item after the commit of the change. So a browser that reads the record finds the new data.
- **Several changes** of one record since the cursor give one item with the newest version.
- **`version`** is missing for kinds without a version: `job`, `consent`, `ai_use`, `account`, `unlock_method`, `vault_session`, `key_change`, `frozen_filing`.
- **`id`** for `ai_use` and `account` is the vault ID; without a vault these kinds are not sent.
- **After an unlock** the browser reads all its data and starts with a new cursor.
- The answer does not wait for a change (no long poll). It reads only memory and the session row, so it is cheap.
- A vault that has just ended by time answers here with `appState: "LOCKED"` and status 200, not with 423.

---

## 13. AI and corpus

Meaning, limits and the answer format: part [06](06-ai-analyst.md).

```ts
interface ProviderView {
  id: string;
  name: string; // name: a text key, `name-key` of part 06, section 3.4
  modelGroups: { id: string; name: string }[]; // one group; its name is its ID
  country: string;
  retentionClass: string;
  textVersion: string;
  isDefault: boolean; // country: of the processing
}
interface AiUse {
  month: string; // "1970-01"
  inputTokens: number;
  outputTokens: number;
  costMicros: number;
  reservedMicros: number;
  limitMicros: number;
  warning: boolean; // warning: L56
}
interface ConsentView {
  id: Uuid;
  provider: string;
  modelGroup: string;
  country: string;
  retentionClass: string;
  textVersion: string;
  purpose: "READ_UPLOADS" | "ANALYST";
  state: "ACTIVE" | "WITHDRAWN" | "OUTDATED";
  givenAt: Instant;
  withdrawnAt?: Instant;
}
interface RunQuestion {
  kind: "QUESTION" | "YEAR_ANALYSIS";
  question?: string; // required for QUESTION
  year?: number; // required for YEAR_ANALYSIS
  provider: string;
  modelGroup: string;
}
interface RunPreview {
  documents: {
    id: Uuid;
    name: string;
    documentTypeId?: string;
    year?: number;
    personId?: Uuid;
    pages: number;
    reason: "SEARCH_HIT" | "FINDING" | "UNCLEAR_VALUES" | "SAME_YEAR";
    selected: boolean;
  }[]; // max L50
  valuesOnly?: { id: Uuid; name: string }[]; // year analysis: only values are sent
  provider: ProviderView;
  consentId?: Uuid;
  maxCostMicros: number;
  leftThisMonthMicros: number;
  corpusReleaseId: Uuid;
  coverage: { sourceNeedId: string; covered: boolean }[];
  notes: ("NO_PREVIOUS_YEAR" | "NO_SOURCES" | "UNCHECKED_VALUES")[];
}
interface StartRun extends RunQuestion {
  documentIds: Uuid[];
  valuesOnlyIds?: Uuid[]; // what the user approved
  corpusReleaseId: Uuid;
  consentId: Uuid;
  maxCostMicros: number;
}
interface RunView {
  id: Uuid;
  version: number;
  kind: RunQuestion["kind"];
  question?: string;
  year?: number;
  state:
    | "WAITING"
    | "RUNNING"
    | "RESULT_WAITING"
    | "ANSWERED"
    | "UNKNOWN"
    | "REFUSED"
    | "FAILED"
    | "CANCELLED";
  failureCode?: string; // only FAILED
  refusal?: ("SOURCE" | "AMOUNT" | "FORMAT")[]; // only REFUSED
  jobId?: Uuid;
  madeBy: { provider: string; model?: string; country: string };
  documents: { id: Uuid; name?: string; as: "TEXT" | "VALUES" }[]; // no name = deleted document
  statements?: Statement[];
  calculations?: Calculation[];
  warnings: (
    | "UNCHECKED_VALUES"
    | "SOURCE_WITHDRAWN"
    | "SOURCE_REPLACED"
    | "VALUE_CHANGED"
    | "HIDDEN_SIGNS"
  )[];
  openProposals: number;
  costMicros?: number;
  createdAt: Instant;
}
interface Statement {
  type: "RULE" | "AMOUNT" | "EXPLANATION" | "UNKNOWN";
  text: string; // with slots like {a1}
  citations: {
    sourceVersionId: Uuid;
    page: number;
    quote: string;
    start: number;
    end: number;
    title: string;
    publisher: string;
    jurisdiction: string;
    state: "APPROVED" | "REPLACED" | "WITHDRAWN";
  }[];
  amounts: {
    slot: string;
    amount: string;
    unit: string;
    valueId?: Uuid;
    calculation?: string;
    fieldId?: string;
    documentId?: Uuid;
    page?: number;
    valueState?: ValueView["state"];
    valueChanged?: boolean;
  }[];
}
interface Calculation {
  ref: string;
  label: string;
  operation: string;
  roundTo?: string;
  result: string;
  unit: string;
  freeNumber: boolean;
  operands: {
    valueId?: Uuid;
    calculation?: string;
    number?: string;
    amount: string;
  }[];
}
interface ProposalView {
  id: Uuid;
  runId: Uuid;
  version: number;
  state: "OPEN" | "ACCEPTED" | "REJECTED" | "OUTDATED";
  kind:
    | "VALUE_CORRECT"
    | "VALUE_ADD"
    | "DOCUMENT_CHANGE"
    | "CHECKLIST_NOT_NEEDED"
    | "OWN_ENTRY"
    | "OPEN_QUESTION";
  target?: { kind: string; id: Uuid };
  change: Record<string, unknown>;
  reason: string; // forms: part 06, section 14
}
interface OpenQuestionView {
  id: Uuid;
  version: number;
  state: "OPEN" | "CLOSED";
  title: string;
  periodId?: Uuid;
  runId?: Uuid;
  links: { documentIds: Uuid[]; valueIds: Uuid[]; sourceVersionIds: Uuid[] };
  entries: {
    at: Instant;
    by: "PERSON" | "ANALYST";
    kind: "FACT" | "CLOSED" | "REOPENED";
    text?: string;
  }[];
}
interface SourceVersionView {
  id: Uuid;
  sourceId: Uuid;
  number: number;
  state: "DRAFT" | "APPROVED" | "REPLACED" | "WITHDRAWN";
  validFromYear: number;
  validToYear?: number;
  validFrom?: IsoDate;
  validTo?: IsoDate;
  downloadedOn: IsoDate;
  needId?: string;
  mediaType?: string;
  fileBytes?: number;
  fileSha256?: string;
  pageCount?: number;
  approvedAt?: Instant;
  approvedBy?: string; // `sub` of the editor, only under /api/admin/corpus
}
interface SourceView {
  id: Uuid;
  version: number;
  publisher: string;
  title: string;
  url: string;
  jurisdiction: string;
  versions: SourceVersionView[]; // users: only APPROVED
}
```

| Method and path                                          | State                      | Request                                                                                                              | Answer                                                                                                                                                  | Special errors                                                                                                                               |
| -------------------------------------------------------- | -------------------------- | -------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------- |
| GET `/api/ai/providers`                                  | L                          | -                                                                                                                    | `Items<ProviderView>`: only providers that are on and passed the checks (part 06, section 3.4), in the order of the configuration. No price, no address | -                                                                                                                                            |
| GET `/api/ai/use`                                        | L                          | -                                                                                                                    | `AiUse`                                                                                                                                                 | -                                                                                                                                            |
| GET `/api/consents`                                      | L                          | -                                                                                                                    | `Items<ConsentView>`, newest first                                                                                                                      | -                                                                                                                                            |
| POST `/api/consents`                                     | V, **I**, F `GIVE_CONSENT` | `{ provider, modelGroup, country, retentionClass, textVersion, purpose }` = exactly what the page showed             | 201 `ConsentView`                                                                                                                                       | `consent_outdated` (the provider data changed), `state_conflict` (is active)                                                                 |
| DELETE `/api/consents/{consentId}`                       | L                          | -                                                                                                                    | `ConsentView`, `WITHDRAWN`. Cancels all open AI jobs that use it                                                                                        | -                                                                                                                                            |
| POST `/api/agent/runs/preview`                           | V                          | `RunQuestion`                                                                                                        | `RunPreview`. Stores nothing                                                                                                                            | `state_conflict` (no corpus release)                                                                                                         |
| POST `/api/agent/runs`                                   | V, **I**                   | `StartRun`                                                                                                           | 201 `RunView`, `WAITING`                                                                                                                                | `consent_required`, `consent_outdated`, `too_many_documents`, `ai_limit_reached`, `state_conflict` (other release or higher cost than shown) |
| GET `/api/agent/runs`                                    | V                          | `offset`, `limit`                                                                                                    | `Page<RunView>` without `statements` and `calculations`                                                                                                 | -                                                                                                                                            |
| GET `/api/agent/runs/{runId}`                            | V                          | -                                                                                                                    | `RunView`                                                                                                                                               | -                                                                                                                                            |
| DELETE `/api/agent/runs/{runId}`                         | V                          | -                                                                                                                    | 204. Cancels the job                                                                                                                                    | -                                                                                                                                            |
| GET `/api/agent/runs/{runId}/proposals`                  | V                          | -                                                                                                                    | `Items<ProposalView>`                                                                                                                                   | -                                                                                                                                            |
| POST `/api/proposals/{proposalId}/decision`              | V                          | `{ version, decision: 'ACCEPTED' \| 'REJECTED' }`                                                                    | `ProposalView`                                                                                                                                          | `state_conflict` (not `OPEN`; target changed: it becomes `OUTDATED`)                                                                         |
| GET `/api/open-questions`                                | V                          | `offset`, `limit`                                                                                                    | `Page<OpenQuestionView>`, open ones first                                                                                                               | -                                                                                                                                            |
| POST `/api/open-questions`                               | V, **I**                   | `{ title, periodId?, text?, links? }`                                                                                | 201 `OpenQuestionView`                                                                                                                                  | -                                                                                                                                            |
| PATCH `/api/open-questions/{questionId}`                 | V                          | `{ version, text?: string, state?: 'OPEN' \| 'CLOSED' }`. `text` alone adds a fact; with `state` it is the last note | `OpenQuestionView`                                                                                                                                      | -                                                                                                                                            |
| GET `/api/corpus/sources`                                | L                          | `offset`, `limit`                                                                                                    | `Page<SourceView>`                                                                                                                                      | -                                                                                                                                            |
| GET `/api/corpus/versions/{versionId}`                   | L                          | -                                                                                                                    | `SourceVersionView & { source: SourceView }`. Also `REPLACED` and `WITHDRAWN`, for old citations                                                        | `not_found` for `DRAFT`                                                                                                                      |
| GET `/api/corpus/versions/{versionId}/content`           | L                          | -                                                                                                                    | Raw official file                                                                                                                                       | same                                                                                                                                         |
| GET `/api/corpus/versions/{versionId}/pages/{page}/text` | L                          | -                                                                                                                    | `PageText`                                                                                                                                              | same                                                                                                                                         |

- A refused answer (`REFUSED`) has no `statements` and no `calculations`. The API never sends a blocked text to the browser.
- `POST /api/agent/runs` does not trust the preview: it checks each document ID, the consent and the cost again.

Corpus editor (state CE). No path here can reach a vault.

| Method and path                                              | Request                                                                                                                                                           | Answer                                                                                                                                                               | Special errors                                                                                                                              |
| ------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| GET `/api/admin/corpus/sources`                              | `offset`, `limit`                                                                                                                                                 | `Page<SourceView> & { coverage: { year: number; sourceNeedId: string; titleKey: string; covered: boolean }[] }`, with all versions. Coverage: part 06, section 16.8  | -                                                                                                                                           |
| POST `/api/admin/corpus/sources` (**I**)                     | `{ publisher, title, url, jurisdiction }`                                                                                                                         | 201 `SourceView`                                                                                                                                                     | -                                                                                                                                           |
| POST `/api/admin/corpus/sources/{sourceId}/versions` (**I**) | `{ validFromYear, validToYear?, validFrom?, validTo?, downloadedOn, needId? }`                                                                                    | 201 `SourceVersionView`, `DRAFT`                                                                                                                                     | -                                                                                                                                           |
| PUT `/api/admin/corpus/versions/{versionId}/content`         | Raw, max L11. Two requests: first the PDF (`application/pdf`), then its text file (`application/json`, part 06, section 16.1). This path is an exception from L20 | `SourceVersionView`                                                                                                                                                  | `file_too_large`, `file_type_refused`, `media_type_refused`, `state_conflict` (not `DRAFT`, no PDF yet, or the text belongs to another PDF) |
| GET `/api/admin/corpus/versions/{versionId}/comparison`      | -                                                                                                                                                                 | `{ previousId?: Uuid, fields: { name, before?, after? }[], pages: { page, state: 'SAME' \| 'CHANGED' \| 'ADDED' \| 'REMOVED', before?: string, after?: string }[] }` | `state_conflict` (no content)                                                                                                               |
| POST `/api/admin/corpus/versions/{versionId}/approve`        | `{ fileSha256 }` = the hash that the page showed                                                                                                                  | `SourceVersionView`, `APPROVED`                                                                                                                                      | `state_conflict` (not `DRAFT`, or another hash)                                                                                             |
| POST `/api/admin/corpus/versions/{versionId}/withdraw`       | `{}`                                                                                                                                                              | `SourceVersionView`, `WITHDRAWN`                                                                                                                                     | `state_conflict`                                                                                                                            |

---

## 14. Periods, returns, access log, administration

Content: part [07](07-tax-pack-zurich.md). `ChecklistItem`, `OverviewSection`, `Finding`, `Guide`, `Attachment`, `ListRow` are the records of README, section 16, as JSON. An empty `Optional` is a missing field.

```ts
interface PeriodView {
  id: Uuid;
  version: number;
  year: number;
  packId: string;
  support: "FULL" | "ARCHIVE_ONLY" | "NOT_SUPPORTED";
  counts: { documents: number; valuesToCheck: number; missingItems: number };
  filing?: { id: Uuid; state: "DRAFT" | "READY" | "FROZEN" };
}
interface ChecklistView {
  periodId: Uuid;
  version: number;
  hasPreviousYear: boolean;
  items: ChecklistItem[];
  openDuplicates: number; // documents that are not counted: part 05, section 11
}
interface OverviewView {
  periodId: Uuid;
  hasPreviousYear: boolean;
  uncheckedValues: number;
  openDuplicates: number;
  sections: OverviewSection[];
  findings: Finding[];
}
interface CompareView {
  years: { periodId: Uuid; year: number; uncheckedValues: number }[];
  rows: {
    sectionId: string; // section of the overview: part 07, section 9.2
    amounts: ({
      amount: Money;
      origin: "PAPERS" | "FILED" | "DECIDED";
    } | null)[];
  }[];
}
interface OwnEntry {
  fieldId: string;
  amount?: Money;
  text?: string;
  note?: string;
}
interface FilingView {
  id: Uuid;
  periodId: Uuid;
  version: number;
  state: "DRAFT" | "READY" | "FROZEN";
  packVersion: string;
  entries: OwnEntry[];
  frozen: { id: Uuid; filedOn: IsoDate; createdAt: Instant }[];
}
interface AttachmentView extends Attachment {
  total?: Money;
} // sum of the amounts in rows; missing without an amount
interface FrozenView {
  id: Uuid;
  filingId: Uuid;
  year: number;
  filedOn: IsoDate;
  receiptDocumentId?: Uuid;
  packVersion: string;
  corpusReleaseId?: Uuid;
  sourceVersionIds: Uuid[];
  createdAt: Instant;
  persons: { personId: Uuid; name: string; role: string }[];
  guide: Guide;
  texts: Record<string, string>; // German text of each key in guide
  ownEntries: (OwnEntry & { name: string })[];
  values: {
    valueId: Uuid;
    name: string;
    documentId: Uuid;
    documentName: string;
    documentExists: boolean;
    place?: Place;
    text: string;
    money?: Money;
  }[];
  constants: {
    id: string;
    value: string;
    sourceVersionId?: Uuid;
    place: string;
  }[];
  filedReturnDiffers?: { fieldId: string; frozen?: Money; filed?: Money }[]; // part 07, section 15; calculated, not frozen
  attachments: {
    id: string;
    name: string;
    documentId: Uuid;
    documentName: string;
    firstPage: number;
    lastPage: number;
    sha256: string;
  }[];
  lists: { id: string; name: string; total?: Money; rows: FrozenListRow[] }[]; // FrozenListRow: 02, section 9
}
interface AccessLogEntry {
  id: number;
  at: Instant;
  action: string;
  reason?: string;
  recordId?: Uuid;
  sessionId?: Uuid;
}
```

| Method and path                               | State    | Request                                            | Answer                                                                                                                    | Special errors                                                                                           |
| --------------------------------------------- | -------- | -------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| GET `/api/periods`                            | V        | -                                                  | `Items<PeriodView>`, newest year first                                                                                    | -                                                                                                        |
| POST `/api/periods`                           | V, **I** | `{ year, packId }`                                 | 201 `PeriodView`                                                                                                          | `state_conflict` (year is there)                                                                         |
| GET `/api/periods/{periodId}`                 | V        | -                                                  | `PeriodView`                                                                                                              | -                                                                                                        |
| DELETE `/api/periods/{periodId}`              | V        | `?confirm=frozen`                                  | 204                                                                                                                       | `used_in_frozen_return`                                                                                  |
| GET `/api/periods/{periodId}/checklist`       | V        | -                                                  | `ChecklistView`                                                                                                           | -                                                                                                        |
| PATCH `/api/periods/{periodId}/checklist`     | V        | `{ version, itemId, notNeeded: boolean }`          | `ChecklistView`                                                                                                           | -                                                                                                        |
| GET `/api/periods/{periodId}/overview`        | V        | -                                                  | `OverviewView`                                                                                                            | -                                                                                                        |
| POST `/api/periods/compare`                   | V        | `{ periodIds }`, 2 to 5                            | `CompareView`. `null` = no checked value                                                                                  | -                                                                                                        |
| POST `/api/periods/{periodId}/filing`         | V, **I** | `{}`                                               | 201 `FilingView`                                                                                                          | `year_not_supported`, `state_conflict` (is there)                                                        |
| GET `/api/filings/{filingId}`                 | V        | -                                                  | `FilingView`                                                                                                              | -                                                                                                        |
| PATCH `/api/filings/{filingId}`               | V        | `{ version, set?: OwnEntry[], remove?: string[] }` | `FilingView`                                                                                                              | -                                                                                                        |
| GET `/api/filings/{filingId}/guide`           | V        | -                                                  | `Guide & { version: number; openDuplicates: number; constants: { id: string; sourceVersionId?: Uuid; place: string }[] }` | -                                                                                                        |
| GET `/api/filings/{filingId}/attachments`     | V        | -                                                  | `Items<AttachmentView>`                                                                                                   | -                                                                                                        |
| POST `/api/filings/{filingId}/freeze`         | V, **I** | `{ version, filedOn, receiptDocumentId? }`         | 201 `FrozenView`                                                                                                          | `values_not_checked` (also with an open duplicate question of this year), `state_conflict` (not `READY`) |
| GET `/api/frozen-filings/{frozenFilingId}`    | V        | -                                                  | `FrozenView`                                                                                                              | -                                                                                                        |
| DELETE `/api/frozen-filings/{frozenFilingId}` | V        | -                                                  | 204                                                                                                                       | -                                                                                                        |
| GET `/api/access-log`                         | L        | `offset`, `limit`                                  | `Page<AccessLogEntry>`, newest first                                                                                      | -                                                                                                        |

- The `null` in `CompareView` is the one exception of "a missing value is left out": a list needs its place.
- `freeze` calculates the guide again on the server. If a value changed since the page was loaded, the `version` of the return may still be the same; so `freeze` also checks that all used values, also those of a list row, are checked at this moment.
- All labels of the copy come from the server (README, section 16). The body of `freeze` has no field for a text.
- `filedOn` must not be in the future.
- **Own entries.** `set` adds an entry or replaces the one with the same `fieldId`. A `fieldId` that is not in `Pack.ownEntries(year)` for the year of the return is 400 `invalid_field` with `fieldId` / `not_allowed`. An entry of money needs `amount` (`required`) and refuses `text` (`not_allowed`); all others need `text` and refuse `amount`. `remove` takes each ID that the return holds, also one that the pack dropped; another ID is `remove` / `not_allowed`. One wrong entry refuses the whole request.
- **Form of an own entry.** `text` is one line with max 200 characters, `note` is a note (section 8). `currency` must be the one of the pack, else `currency` / `not_allowed`: no rule counts another one. An ID that stands twice in `set`, or in `set` and in `remove`, is `set` / `not_allowed`. A request without `set` and `remove` is `set` / `required`. More than 200 entries in one of them is `too_large`. A replaced entry keeps its place, and a new one is the last.
- **Changes of a return.** PATCH never changes `packVersion` and no frozen copy. A return of a pack that is not enabled can only lose entries, and no new return is made with it (`year_not_supported`).

Operator (state OP). Only technical data. No path takes a vault ID.

| Method and path             | Request           | Answer                                                                                                                                                                       |
| --------------------------- | ----------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| GET `/api/admin/ops/jobs`   | `offset`, `limit` | `{ counts: { type, state, failureCode?, count }[], jobs: Page<{ id, type, state, failureCode?, tries, createdAt, startedAt?, finishedAt? }> }`                               |
| GET `/api/admin/ops/users`  | `offset`, `limit` | `Page<{ sub, costMicros, reservedMicros, objects, storageBytes }>` for this month                                                                                            |
| GET `/api/admin/ops/system` | -                 | `{ version, openVaults, runners: { id, version, lastSeenAt, signaturesAt?, units }[], indexBytes, lastBackupAt?, lastObjectCopyAt?, lastRestoreTestAt?, oldestDeletionAt? }` |

---

## 15. Internal and sandbox paths

Second port 8444, never routed by `web`. Bodies, states and the lease: part [04](04-jobs-and-sandbox.md). Fixed here for all of them:

| Rule                       | `/internal/**`                                                                                           | `/job/v1/**`                                                                                                                                                                        |
| -------------------------- | -------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Caller                     | `sandbox-runner`                                                                                         | Sandbox, through its gateway                                                                                                                                                        |
| Login                      | Bearer token of Keycloak, client credentials, role `sandbox-runner`, own audience                        | Header `Authorization: Bearer <job token>`, added by the gateway                                                                                                                    |
| Cookies                    | Ignored. A user login never works here, and a runner token never works on `/api`                         | Ignored                                                                                                                                                                             |
| CSRF header                | Not needed: no cookie is used                                                                            | Not needed                                                                                                                                                                          |
| Body                       | JSON, max 64 KiB (T)                                                                                     | `key`: JSON, max 4 KiB (T). `inputs`, `outputs`, `result`: raw, sizes by L11 and L37                                                                                                |
| Idempotent by              | Job ID + attempt                                                                                         | Attempt from the token; output number                                                                                                                                               |
| Repeat after a lost answer | `heartbeat` and `end`: same answer. `claim`: takes the next job; the lost one comes back after the lease | `key`: same public key, same vault state: new packet. `outputs/{number}`: replaces the part, until the result is there. `result`: `result_exists`, which the sandbox treats as done |
| Error format               | README 11.1 with the codes of 11.3                                                                       | same                                                                                                                                                                                |
| `X-Request-Id`             | yes                                                                                                      | yes                                                                                                                                                                                 |

| Path                                                       | Success                                  |
| ---------------------------------------------------------- | ---------------------------------------- |
| POST `/internal/jobs/claim`                                | 200 with a job, 204 without. Never waits |
| POST `/internal/jobs/{jobId}/attempts/{attempt}/heartbeat` | 200 with `CONTINUE` or `STOP`            |
| POST `/internal/jobs/{jobId}/attempts/{attempt}/end`       | 204                                      |
| POST `/internal/runners/heartbeat`                         | 200 with the list `destroy`              |
| POST `/job/v1/key`                                         | 200 with the sealed packet               |
| GET `/job/v1/inputs/{number}`                              | 200 raw                                  |
| PUT `/job/v1/outputs/{number}`                             | 204                                      |
| POST `/job/v1/result`                                      | 204                                      |

The attempt number is in the path, so a late runner gets `attempt_outdated` and can change nothing. The path of a sandbox has no job ID: the token names the attempt.

The list "input number to stored object" is held in memory from the moment the packet is given, because the job content is locked. After a restart of `vault-service`, an input request gets `attempt_outdated`, and the job starts again as a technical error.

---

## 16. OpenAPI and TypeScript types

One direction only: Java records make the OpenAPI file, the file makes the TypeScript types. Nobody writes an API type by hand.

| Step | What                                                                                                                                                                                                                    | Where                                                      |
| ---- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------- |
| 1    | The Quarkus extension `quarkus-smallrye-openapi` writes the file during the build of `vault-service`                                                                                                                    | build folder                                               |
| 2    | The Gradle task `:vault-service:openApiFile` sorts the keys and copies the file                                                                                                                                         | `ui/src/api/openapi.json`, in Git                          |
| 3    | `npm run api-types` in `ui` makes the types with `openapi-typescript`                                                                                                                                                   | `ui/src/api/generated.ts`, in Git                          |
| 4    | Small client on `fetch`: adds the headers of README, section 5, reads errors, ends the opened state after `vault_locked`                                                                                                | `ui/src/api/apiFetch.ts` (part [08](08-user-interface.md)) |
| 5    | CI makes both files again. A difference fails the build. For the OpenAPI file this is `ci/openapi-check.sh`, and the new file is in the artifact `java-fast-reports`. For the types it is `ui/scripts/apiTypes.test.ts` | CI (part 09)                                               |

The tool does not start with TypeScript 7: it needs the program interface of TypeScript 6, and version 7 has none that it can use (tried on 25.12.2026). So it runs with the TypeScript 6 that `ui` has for ESLint. TypeScript 7 checks the types that it writes.

Each record has its name in `generated.ts`, for example `Me`. A page imports it from there. `apiFetch` gives each call the type of its answer from the path and the method. ESLint refuses a type with the name of a record outside this file, and an answer of `apiFetch` with a type by hand (`as`). A path that the file does not have gives `unknown`.

Rules for the Java side:

1. Each request and answer is a record in the `web`-facing package of its feature, never a DAO row or a pack record with behaviour.
2. Each resource method has an operation ID in the form `<feature><Action>`, for example `documentQuery`. IDs are unique.
3. Each method names its state with one annotation: `@Needs(State.V)`, and if needed `@FreshCheck(CheckPurpose.EXPORT)`, `@Idempotent`, `@Versioned`. The filters read these annotations. The OpenAPI file gets them as `x-needs`, `x-fresh-check`, `x-idempotent`. A method without `@Needs` stops the build (test in `arch`).
4. Enums become text unions. An optional field is not in `required`. No field is `nullable`, except in PATCH bodies and in `CompareView`.
5. The special error codes stand in `@SpecialErrors` and in the file as `x-errors`. A test calls the mapper for each code of README, section 11, and compares the status.
6. Raw paths have `format: binary`, and the client has own functions for them.

`GET /api/auth/logout` and `POST /api/auth/backchannel-logout` are not in the file: Quarkus answers them, and the UI never calls them with `fetch`. The file holds no address of a server and no version of the release, so it changes only with the API.

The file and a test page are **not** served by the running service. `/q/openapi` and Swagger UI are off in all stages.

The browser checks each answer only for its status and `Content-Type`. It does not validate the full body at run time: the UI and the service always come from the same build.

---

## 17. API changes

| API                                                           | Version rule                                                                                                                                                                              |
| ------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `/api`                                                        | No version in the path. `web` and `vault-service` are released together. `Me.version` tells an open page that a new build runs; the page then offers "Load again" when nothing is unsaved |
| `/api/public-config`, `/api/me`, `/api/changes`, error format | Only additions, because an old open page still reads them                                                                                                                                 |
| `/job/v1`                                                     | Version in the path. The images `docproc`, `agent` and `gateway` can be one release older for a short time. A change that breaks them gets `/job/v2`, and `v1` stays for one release      |
| `/internal`                                                   | The runner sends its version in the heartbeat. A runner with another main version gets no job (204)                                                                                       |

There is no public API for other programs in the MVP. A script login with a bearer token on `/api` is not possible.

---

## 18. Isolation test (NFR-14)

The endpoint list for the test is made from the OpenAPI file, so a new path is always in it. The file `vault-service/src/test/resources/isolation.yaml` has one entry per operation ID.

```yaml
documentGet:
  class: ID
  path: { documentId: "{document}" }
documentQuery:
  class: BODY_ID
  body: { personId: "{person}" }
uploadList:
  class: LIST
```

| Field   | Meaning                                                                                                                                                                             |
| ------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `class` | `ID`, `BODY_ID`, `LIST`, `SELF`, `ROLE` or `PUBLIC` (part 10, section 6.2). It decides which requests are sent and which answers are right                                          |
| `path`  | A value for each variable of the path. `{document}` stands for the ID of a new record of this kind. Not needed for `ROLE`                                                           |
| `body`  | A valid body, with such an ID in each field of the type UUID, also in a field that may be missing. Another field with the name of an ID needs a value, for example `documentTypeId` |

No other field is permitted. A body that leaves out an ID fails, and also a route with an ID in its query (section 1). A new route needs its entry, and only a new kind of record needs code: `IsolationTest` makes the records of A and B.

| Check                                                                                                                                         | Expectation                                                               |
| --------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------- |
| Each path with an ID, as user B with the IDs of A, vault of B open                                                                            | 404 `not_found`, and the same body as for a random ID, except `requestId` |
| Each path with IDs in the body (`documentIds`, `valuesOnlyIds`, `periodIds`, `consentId`, `personId`, `otherDocumentId`, `receiptDocumentId`) | 404 `not_found`                                                           |
| Each list and query as B                                                                                                                      | No ID and no `CANARY-` text of A                                          |
| Each V path with the login of B and the vault cookie of A                                                                                     | 423 `vault_locked`; the session of A is deleted (`LOGIN_CHANGED`)         |
| Each path without login                                                                                                                       | 401 or 499, except the paths with state A                                 |
| Each V path with a locked vault                                                                                                               | 423, also for a random ID                                                 |
| Each CE and OP path as a normal user                                                                                                          | 403 `role_missing`                                                        |
| Each changing path without `X-Docvault-Request`, and with a foreign `Origin`                                                                  | 403 `origin_refused`, nothing changed                                     |
| Operation without an entry in the file                                                                                                        | The test fails                                                            |

An ID in a request body that does not exist for this user also gives 404 `not_found`, without a field name.

---

## 19. Not verified

| Point                                                                                                                                                                              | How to close it    |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------ |
| Quarkus gives a raw body as a stream and writes nothing to disk. Works in the trial with 50 MB, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51478162346)) | Test in slice AP9  |
| All limits with (T) in section 1, 7.3 and 15                                                                                                                                       | Load test, part 10 |

---

## 20. Build slices

Each slice is one small pull request. "DM" slices are in [02](02-data-model.md).

| No.  | Slice                                                                             | Needs                                                            | Done when                                                                                                 |
| ---- | --------------------------------------------------------------------------------- | ---------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------- |
| AP1  | `Refusal`, `ErrorMapper`, request ID, response header filter                      | 09: skeleton                                                     | A test calls one path per error code; each answer has the right status, code and all headers of section 1 |
| AP2  | OpenAPI file, TypeScript types, compare step in CI, with `GET /api/public-config` | AP1                                                              | A changed record without new generated files makes CI red                                                 |
| AP3  | `GET /api/me`, login paths, 499 for scripts                                       | AP1, 01: Keycloak                                                | Without login: `ANONYMOUS`. With login: a user row exists once                                            |
| AP4  | CSRF filter, `@Needs`, architecture test for missing annotations                  | AP3                                                              | All cases of section 3 are tested; a method without `@Needs` stops the build                              |
| AP5  | Isolation test frame with `isolation.yaml`                                        | AP2, AP4, DM4                                                    | A new path without an entry makes the test red                                                            |
| AP6  | `Page`, number reading, strict JSON reading                                       | AP1                                                              | `limit=abc`, `limit=201` and an unknown field give 400 without the sent text                              |
| AP7  | Idempotency filter with `POST /api/vault`                                         | AP4, DM8                                                         | Two requests at the same time make one vault; another body gives a conflict                               |
| AP8  | Vault session filter, `lock`, `activity`, `sessions`, activity header             | AP4, DM7, 01: unlock                                             | Polling does not move `idleEndsAt`; a click does                                                          |
| AP9  | `POST /api/uploads`, `PUT .../content`, `GET .../content`                         | AP7, AP8, DM11                                                   | A `TEST-` file comes back with the same hash; no file appears on any disk of the container                |
| AP10 | Document paths: query, get, patch, delete                                         | AP9, 05: slices 4 and 5. Filters and sort come with 05, slice 15 | Old version gives `version_conflict`; isolation entries are green                                         |
| AP11 | Change feed `GET /api/changes`                                                    | AP8                                                              | After a restart: `reset: true`. A change on one device shows on the other within one interval             |
| AP12 | Job paths and the job targets                                                     | AP11, DM14                                                       | With a locked vault, the list has no `target`; cancel works                                               |
| AP13 | Access log path                                                                   | AP6, DM8                                                         | Each action of section 9 gives exactly one line                                                           |
| AP14 | Request rate limit and `Retry-After`                                              | AP4                                                              | Request 61 in one second gets 429; another user is not slowed                                             |
| AP15 | Page image, page text, values, history                                            | AP10, DM17                                                       | Two browsers confirm the same value: one gets a conflict                                                  |
| AP16 | AI paths: providers, use, consents                                                | AP7, DM14                                                        | Withdrawal works with a locked vault and cancels the jobs                                                 |
| AP17 | Agent run, proposal and question paths                                            | AP16, DM19                                                       | A `REFUSED` run sends no statement text                                                                   |
| AP18 | Corpus paths for users and editors                                                | AP6, DM18                                                        | A normal user gets 403 on each editor path and never sees a `DRAFT`                                       |
| AP19 | Period, checklist, return, freeze paths                                           | AP15, DM19                                                       | `freeze` with one unchecked value gives `values_not_checked`                                              |
| AP20 | Operator paths; export paths                                                      | AP12, 05: export                                                 | The operator answers hold no ID of a document and no `CANARY-` text                                       |
