# 01 Keys and sessions

Status: design phase, 23.12.2026. No code exists. Numbers with (T) are targets that we propose. They are not measured. "Not verified" marks a fact that nobody tested.

Names, states, paths, codes and limits come from [README.md](README.md). Limits are cited as L01, L02 and so on.

Contents: 1 Goals and limits. 2 Key hierarchy. 3 Suite 1. 4 Fixed encoding and labels. 5 Envelopes. 6 Unlock methods. 7 Recovery key. 8 Unlock protocol. 9 First run. 10 Vault session. 11 Open vault in memory. 12 Login with Keycloak. 13 Request rules (CSRF). 14 Fresh check. 15 Change of unlock methods. 16 Key change. 17 Lost keys. 18 Job packet and job result. 19 Memory rules. 20 Threats. 21 Test vectors. 22 Reuse. 23 Not verified and open. 24 Build slices.

Requirements: FR-01 to FR-06, FR-11 to FR-18, NFR-02 to NFR-09, NFR-13, NFR-17, NFR-26, NFR-54, NFR-64, NFR-67.

---

## 1. Goals and limits

| Goal | How |
|---|---|
| A stolen copy of database, file storage, backups and server secrets opens no vault content | Each vault key is sealed only to keys that come from a passkey or from the recovery key. The server stores no key that opens it |
| Login alone opens nothing | Login (Keycloak) and unlock (passkey or recovery key) are two separate steps |
| The open time is short | L01 and L02, checked with the database clock before each use of the vault key |
| A new vault key works for all methods, also absent ones | Each method has a public key |

What this part does **not** protect: a person who controls the running server, or who changes the web app, can read each vault that is opened during that time (architecture.md, 4.2). Section 20 lists all cases.

---

## 2. Key hierarchy

```mermaid
flowchart TD
  PRF["Passkey: PRF value, 32 bytes"] -->|HKDF, in the browser| UK["Unlock key, 32 bytes"]
  RK["Recovery key, 20 bytes"] -->|HKDF, in the browser| UK
  UK -->|HKDF + DeriveKeyPair, on the server| MKP["Method key pair, X25519"]
  MKP -->|opens sealed_vault_key| VK["Vault key, 32 bytes, one per epoch"]
  VK -->|AES-256-GCM| DK["Data keys"]
  VK -->|AES-256-GCM| RS["Result secrets, one per job"]
  VK -->|AES-256-GCM| OLD["Old vault key, only during a key change"]
  VK -->|HKDF, HMAC| MC["Check value of the method list"]
  DK --> REC["Records and files"]
  RS -->|HKDF, two per attempt| RKEY["Result key and output key"]
  SS["Session secret, 32 bytes, in the cookie"] -->|HKDF| LID["Lookup ID"]
  SS -->|HKDF| SLK["Session lock key"]
  SLK -->|AES-256-GCM| COPY["Copy of the vault key in vault_session"]
```

| Key | Made by | Lives where | Stored how | Ends when |
|---|---|---|---|---|
| Unlock secret | Passkey device, or random in the browser | Browser memory, some seconds | Never. The recovery key is on paper | Overwritten after the derivation |
| Unlock key | Browser | Browser and server memory, one request | Never | Overwritten after the check |
| Method private key | Server, from the unlock key | Server memory, one request | Never | Overwritten after the check |
| Method public key | Server | Database | Readable | Method removed |
| Vault key | Server, random | Server memory (`OpenVault`) | Sealed per method; locked per session; old one locked under the new one | Key change |
| Data key | Server, random | Memory, for one operation or one job packet | Locked under the vault key in `vault.data_key` | Record version deleted, or "lost or stolen" |
| Result secret | Server, random | Memory, for one operation | Locked under the vault key in `vault.job` | Intake finished, or job ended without a result |
| Result key and output key | Server, from the result secret | Sandbox memory | Never. Only inside the sealed packet | Sandbox destroyed |
| Session secret | Server, random | Cookie in the browser | Never on the server | Session ended |

All random values come from `SecureRandom` in Java and `crypto.getRandomValues` in the browser.

**One data key locks exactly one thing.**

- A database record: one data key per record type, record ID, part and record version.
- A file in S3: one data key per object. Record type `stored_object`, record ID = `ObjectId`, part `content`, version 1. The content of a stored object never changes.

The rules K1 to K8 of part 02, section 8 say when a new data key is made and an old one is deleted.

Reason: the names and states of an upload change often, but its file never changes. With a separate key per object, a new version of the upload needs no new encryption of the file. It also means that no key is used with two algorithms, and that a job packet can hold the key of one page image without the others.

---

## 3. Suite 1

Suite ID: `1`. All parts use SHA-256.

| Use | Algorithm | Parameters | Library |
|---|---|---|---|
| `seal` | HPKE base mode, [RFC 9180](https://www.rfc-editor.org/rfc/rfc9180.html) | KEM `0x0020`, KDF `0x0001`, AEAD `0x0002`. Single message. Empty check data; all bindings are in `info` | Tink `HybridEncrypt`, `HpkeParameters`, variant `NO_PREFIX` |
| Method key pair | `DeriveKeyPair` of RFC 9180, 7.1.3, for X25519 | Input: 32 bytes. Output: private key 32 bytes, public key 32 bytes | Own code of about 20 lines on HKDF; public key with Tink `X25519.publicFromPrivate`; import with `HpkePrivateKey.create` |
| `lock` | AES-256-GCM | Nonce 12 random bytes, tag 16 bytes | Tink `AesGcmKey`, variant `NO_PREFIX` |
| `stream` | Tink AES-GCM-HKDF streaming | Same values as `AES256_GCM_HKDF_1MB`: key 32 bytes, derived key 32 bytes, HKDF with SHA-256, parts of 1,048,576 bytes | Tink `StreamingAead` |
| Derive | HKDF-SHA-256 | Salt empty, output 32 bytes | Java 25 `javax.crypto.KDF`, `HKDF-SHA256` ([JEP 510](https://openjdk.org/jeps/510)); browser: WebCrypto `HKDF` |
| Check value | HMAC-SHA-256 | 32 bytes, compared in constant time | `javax.crypto.Mac` |
| Passkey signature | ES256 (`-7`) or RS256 (`-257`) | Nothing else is accepted | `java.security.Signature` in `docvault.service.vault` |

Facts that were read in the source of Tink on 23.12.2026: `HpkePrivateKey.create` takes raw private key bytes and compares them with the public key; the last argument of `HybridEncrypt.encrypt` becomes the HPKE `info`, and the HPKE check data is empty; AES-GCM-HKDF streaming uses the check data as HKDF info. That it all works together: not verified (spike 1).

Rules:

1. All of this code is in `vault-crypto`. No other module sees a Tink type. The interface takes and returns `byte[]`, streams and own records.
2. `DeriveKeyPair` input is used for nothing else. RFC 9180, 9.2.3 forbids another use. So the method key pair has its own HKDF label, and the unlock key is never the direct input.
3. The recovery key has 160 random bits. RFC 9180, 7.1.3 says that the input *should* have 256 bits of entropy. We accept 160: nobody can guess it, and X25519 itself gives about 128 bits. The external review confirms this (NFR-08).
4. The vault key is used as an AES key and as HKDF input for the check value of the method list. The two uses have different inputs. This is a point for the external review.
5. One vault key locks less than 2^32 values with random nonces. A vault has far fewer (L16). `vault-crypto` does not count.
6. `lock` takes max 16 MiB. Larger data uses `stream`. This is a fixed bound of the format, not a setting.
7. A new suite gets a new number. A reader accepts the suites that real data uses; a writer uses only the newest (NFR-56).

**Which one is used where**

| Data | Function |
|---|---|
| `BYTEA` columns `locked_*` | `lock` |
| Column `sealed_vault_key`, job packet | `seal` |
| Vault content in S3 | `stream` |
| Job result document (`number` 0) | `lock`, with the result key |
| Output parts of a job (`number` 1 and more) | `stream`, with the output key |

---

## 4. Fixed encoding and labels

One function builds every HKDF `info`, HPKE `info`, check data (AAD) and the text of the check value.

```text
enc(label, f1, ..., fn) = LP(label) || LP(f1) || ... || LP(fn)
LP(x)                   = length of x in bytes (2 bytes, big endian) || x
```

| Field type | Bytes |
|---|---|
| `ID` | 16 bytes of the UUID |
| `TEXT` | UTF-8, no normalisation. All texts here are ASCII, except `sub` if Keycloak ever gives another form |
| `U8` | 1 byte. Only for format version and suite |
| `INT` | 4 bytes, big endian, signed, never negative |
| `TIME` | 8 bytes, big endian, signed: milliseconds since 1970-01-01T00:00:00Z |
| `BYTES` | As it is, max 65,535 bytes. May be empty: `LP` is then `0000` |

Each label has a fixed number, order and type of fields. So two different inputs never give the same bytes. A test proves that all labels in the code are different and are in the tables below.

### 4.1 HKDF labels

Salt is always empty. Output is always 32 bytes.

| Label | Input key | Fields after the label | Gives |
|---|---|---|---|
| `docvault/v1/unlock-key` | Unlock secret | `vaultId` ID, `kind` TEXT, `credentialId` BYTES (empty for `RECOVERY_KEY`) | Unlock key (browser) |
| `docvault/v1/method-key-pair` | Unlock key | `vaultId` ID, `methodId` ID | Input for `DeriveKeyPair` |
| `docvault/v1/method-list` | Vault key | `vaultId` ID, `epoch` INT | Key of the check value |
| `docvault/v1/session-lookup` | Session secret | none | Lookup ID |
| `docvault/v1/session-lock` | Session secret | none | Session lock key |
| `docvault/v1/result-key` | Result secret | `jobId` ID, `attempt` INT, `use` TEXT: `RESULT` or `OUTPUT` | Result key (`RESULT`), output key (`OUTPUT`) |

### 4.2 HPKE info

| Label | Fields after the label |
|---|---|
| `docvault/v1/seal/method` | `formatVersion` U8, `suite` U8, `vaultId` ID, `methodId` ID, `epoch` INT |
| `docvault/v1/seal/job-packet` | `formatVersion` U8, `suite` U8, `vaultId` ID, `jobId` ID, `attempt` INT, `podUid` TEXT (empty if there is no proven pod) |

### 4.3 Check data (AAD)

All start with `formatVersion` U8, `suite` U8, `vaultId` ID, `recordType` TEXT, `recordId` ID, `part` TEXT. Then:

| Label | Record type / part | Fields after `part` | Locked with |
|---|---|---|---|
| `docvault/v1/lock/content` | Table name / `content` or `values` | `recordVersion` INT | Data key |
| `docvault/v1/lock/data-key` | The same as the content that this key opens | `recordVersion` INT, `epoch` INT | Vault key |
| `docvault/v1/lock/old-vault-key` | `old_vault_key` / `key`. Record ID = vault ID | `oldEpoch` INT, `newEpoch` INT | New vault key |
| `docvault/v1/lock/result-secret` | `job` / `key` | `epoch` INT | Vault key |
| `docvault/v1/lock/session` | `vault_session` / `session`. Record ID = `VaultSessionId` | `sub` TEXT, `sid` TEXT, `epoch` INT, `totalEndsAt` TIME | Session lock key |
| `docvault/v1/lock/result` | `job_result` / `result`. Record ID = `JobId` | `attempt` INT, `jobType` TEXT, `number` INT | Result key for `number` 0, output key for the others |

- The epoch is **not** in the check data of content. If it were, a key change would make all content unreadable.
- `number` is 0 for the result document and 1, 2, ... for its output parts.
- `idle_ends_at` is not in the check data of the session, because it changes. A person who can write to the database can extend the idle time of a row, but not the total time.
- The label of an unlock method and the name of the vault are normal content: record types `unlock_method` and `vault`, each with its own data key.
- `index_snapshot` uses the vault ID as record ID (part 02, K7).

### 4.4 Labels of other parts

A part that signs or checks other data uses the same function with an own label, and lists it here:

| Label | Use | Fields |
|---|---|---|
| `docvault/v1/sign/corpus-version` | Signature of a source version | Part 06, 16.4 |
| `docvault/v1/sign/corpus-release` | Signature of a corpus release | Part 06, 16.4 |

---

## 5. Envelopes

Every locked or sealed value starts with two bytes. They are also in the check data or in `info`, so a change is seen.

| Byte | Content |
|---|---|
| 0 | Format version of the record (starts at `0x01`). The readable column `format_version` shows the same number. Part 02 owns the versions and the content behind them |
| 1 | Suite (`0x01`) |
| 2... | Body |

| Kind | Body | Overhead | Example |
|---|---|---|---|
| `lock` | nonce (12) + ciphertext + tag (16) | 30 bytes | Locked 32-byte key: 62 bytes |
| `seal` | encapsulated key (32) + ciphertext + tag (16) | 50 bytes | `sealed_vault_key`: 82 bytes |
| `stream` | Tink stream: header length `0x28` (1) + salt (32) + nonce prefix (7), then parts of ciphertext + tag (16) | 42 bytes + 16 bytes per part | File in S3 |

Stream details: the ciphertext parts have 1,048,576 bytes, the last one can be shorter, and the first one is shorter by the 40 header bytes. The two envelope bytes are **before** the Tink stream and are not counted in the parts.

Rules for reading:

1. Unknown format version or suite: stop with the internal reason `UNKNOWN_FORMAT`. Never try another one.
2. Too short, wrong tag, wrong check data: all give the same internal reason `NOT_OPENED`. The API answers `internal_error`, except in the unlock step (section 8.4).
3. A stream is complete only after its last part was checked. A reader that stores or indexes a file waits for this. The HTTP answer of a file is cut without a normal end if a part is wrong, so the browser sees an error and not a short file.
4. Padding is inside the encrypted content. Part 02 owns its form.

Java interface of `vault-crypto` (shape, not final code):

```java
package docvault.crypto;

public final class Suite1 {
    public byte[] lock(KeyBytes key, byte[] content, LockContext context);
    public byte[] open(KeyBytes key, byte[] envelope, LockContext context) throws NotOpened;
    public OutputStream lockStream(KeyBytes key, OutputStream target, LockContext context);
    public InputStream openStream(KeyBytes key, InputStream source, LockContext context) throws NotOpened;
    public byte[] seal(byte[] publicKey, byte[] content, SealContext context);
    public byte[] unseal(SealKeyPair pair, byte[] envelope, SealContext context) throws NotOpened;
    public SealKeyPair methodKeyPair(KeyBytes unlockKey, UUID vaultId, UUID methodId);
    public SealKeyPair newJobKeyPair();                                    // in the sandbox
    public byte[] methodListCheck(KeyBytes vaultKey, MethodList list);
}
```

`LockContext` and `SealContext` are sealed interfaces with one record per row of 4.2 and 4.3. So a caller cannot forget or swap a field without a compile error. `KeyBytes` is described in section 19.

---

## 6. Unlock methods

### 6.1 Fields

Part 02 owns the SQL. The meaning:

| Field | Passkey | Recovery key | Readable |
|---|---|---|---|
| ID, vault ID, kind, state, epoch, times | yes | yes | yes |
| Credential ID | 1 to 1,023 bytes | empty | yes |
| PRF input | 32 random bytes, made by the server | empty | yes |
| Passkey signature key | Public key in `SubjectPublicKeyInfo` (DER) form. It says if it is P-256 or RSA, so the algorithm needs no own column | empty | yes |
| Counter, backup flags (`BE`, `BS`) | yes | empty | yes |
| Method public key | 32 bytes, from `ENROLLED` on | same | yes |
| `sealed_vault_key` | 82 bytes, from `ENROLLED` on | same | yes, but closed |
| Label, key number of the recovery key | yes | yes | no, locked |

### 6.2 Check value of the method list

The value proves that the server wrote the list, and not a person who can only write to the database.

```text
key     = HKDF(vaultKey, enc("docvault/v1/method-list", vaultId, epoch))
message = enc("docvault/v1/method-list", vaultId, epoch, count,
              for each method, sorted by methodId as unsigned bytes:
                methodId ID, kind TEXT, state TEXT, credentialId BYTES, prfInput BYTES,
                signatureKey BYTES, methodPublicKey BYTES, methodEpoch INT)
check   = HMAC-SHA-256(key, message)
```

- The list holds only methods in state `ENROLLED` or `ACTIVE`. An `UNTESTED` method has no key and opens nothing.
- The counter and the backup flags are not in the list, because they change at each use.
- The value is written in the same transaction as each change of the list.

| When | If the value is wrong |
|---|---|
| At each unlock, and when a `DORMANT` vault opens again, after the vault key is open | The vault stays closed. No session, no new key. The user gets `method_list_damaged` |
| Before each new sealing and each key change | The transaction is rolled back, `method_list_damaged` |
| Before a fresh check | The check becomes `FAILED`, `method_list_damaged`. A changed signature key could belong to an attacker |

Each case writes `SECURITY_ALARM` to the access log.

**Second test at the unlock:** the locked content of the vault row must open. An `ACTIVE` vault always has it: the transaction that makes the vault `ACTIVE` writes it, also when the user gave no name. If it is missing or does not open, the answer is the same as above. The reason is in section 20.1.

There is no automatic repair. The operator looks for the reason and restores the database from a backup (part 09, runbook R03). The locked data itself is not changed by this fault.

**After a restore of an old backup**, a removed method is in the list again. The delete list plans a deletion task `UNLOCK_METHOD` for it. This task can only be done with an open vault, so:

1. An unlock or a check with this method is refused with `unlock_failed` as long as the task is not `DONE`. Only the key change sets it to `DONE`, in the transaction that deletes the method row. `DeletionRun` skips a task of this type while the row exists.
2. The row stays, so the check value is still right.
3. The next unlock with another method runs step 1 of the key change (16.1) at once, before any other use of the vault, for all listed methods together. The user already asked for it, so no new check is needed. A key change that the backup caught in the middle is finished first. Rule 2 of 6.3 does not stop this change. If no active passkey or no active recovery key is left after it, the app asks for a new one as the first step.
4. The start of the service does not wait for this kind of task.
5. Limit: if **every** `ACTIVE` method of the restored vault is on the list, nothing opens this vault. This can happen if the user replaced all methods after the backup. Runbook R03 looks for this case before the public paths open (part 09, section 21).

### 6.3 Rules

1. Max 10 methods (L09). One more gives `state_conflict`.
2. In an `ACTIVE` vault, at least **one `ACTIVE` passkey and one `ACTIVE` recovery key** must stay. Else: `too_few_methods`. The recovery key is replaced, never only removed.
3. Only one recovery key is `ACTIVE`. During a replacement there is one more, not yet `ACTIVE`.
4. A passkey from Safari on a hardware key is refused in the UI until a fixed Safari version is known and tested (FR-04). The test of 6.4 does not find this fault, because Safari [agrees with itself](https://bugs.webkit.org/show_bug.cgi?id=311099) but not with other browsers. The UI knows only the browser and the transports that it reports, so this rule helps honest users; it is not a wall.

### 6.4 States of a method

```mermaid
stateDiagram-v2
  [*] --> UNTESTED: POST methods
  UNTESTED --> ENROLLED: check ENROL_METHOD, vault key sealed to the new public key
  ENROLLED --> ACTIVE: check TEST_METHOD opened the same vault key
  UNTESTED --> [*]: removed, no key change
  ENROLLED --> [*]: removed, with key change
  ACTIVE --> [*]: removed, with key change
```

A method that once had a sealed vault key can open an old copy of the database. So each removal of an `ENROLLED` or `ACTIVE` method is a key change (section 16).

---

## 7. Recovery key

### 7.1 Form

| Item | Rule |
|---|---|
| Secret | 20 random bytes (160 bits), made in the browser |
| Text | 32 characters Crockford Base32, highest bits first, 8 groups of 4, joined with `-`. Alphabet `0123456789ABCDEFGHJKMNPQRSTVWXYZ` |
| Check group | 4 characters = first 20 bits of SHA-256(ASCII `docvault recovery check v1` + the 20 bytes) |
| Key number | `INT`, 1 for the first recovery key of the vault, then +1. Printed, and stored in the locked label |
| Date | Creation day. Printed. The same day is readable in the method row |
| QR code | `DV1:` + 32 characters + 4 characters of the check group + `:` + key number. No URL |

Example with the test secret `00 01 02 ... 13` (never use it):

```text
Key    000G-40R4-0M30-E209-185G-R38E-1W81-24GK
Check  PKBN
QR     DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1
```

The QR code is not a link on purpose. A phone camera would open a link in a browser, and the key would then be in the browser history and in server logs.

The check group finds typing mistakes. It is not sent and not stored. It tells nothing to a person who does not have the paper.

### 7.2 Reading what the user types

1. Change to upper case. Remove spaces and `-`. Change `O` to `0`, and `I` and `L` to `1`.
2. Refuse any character outside the alphabet (also `U`). Show which group is wrong.
3. 36 characters: check the check group. 32 characters: ask for the check group.
4. A wrong check group is shown in the page. No request goes to the server.

### 7.3 Handling in the browser

- The browser makes the key only after the user pressed "Show my recovery key". It is never in the URL, the browser storage, a log or an email.
- Input fields have `autocomplete="off"` and no `name`. The page says: do not take a photo, do not save the page as a file.
- Print uses the print function of the browser. The app cannot see if the user printed to a file. The page says this.
- The test (FR-03) starts with an empty field. The app hides the key first. It must not fill the field itself.
- The QR scan runs in the browser. No picture is sent. Library and camera page: part 08.

---

## 8. Unlock protocol

### 8.1 WebAuthn settings

| Setting | Value | Reason |
|---|---|---|
| RP ID | `docvault.rp-id`, exact host of `docvault.public-origin` | A page on another subdomain cannot ask for the PRF value |
| `user.id` | 16 bytes of the vault ID | No `sub` on the device. The standard says that the same `user.id` on the same device replaces an old passkey |
| `user.name`, `displayName` | "Vault key" in the UI language | The user can tell it from the login passkey |
| `pubKeyCredParams` | `-7`, then `-257` | |
| `residentKey` | `preferred` (T, spike 1 decides) | Some devices give PRF only for stored passkeys: not verified |
| `userVerification` | `required`, at creation and at each use | |
| `attestation` | `none` | No device data is stored |
| `excludeCredentials` | All passkeys of the vault | The same device cannot be added twice |
| `allowCredentials` | Unlock: all `ACTIVE` passkeys. Enrol and test: exactly this one | The browser cannot offer the login passkey |
| Extension at creation | `prf: {}` | Only asks if PRF is there |
| Extension at use | `prf: { evalByCredential: { <credential ID>: { first: <PRF input> } } }` | Each passkey has its own input |
| `timeout` | 120,000 ms | Same as L05 |
| Challenge | 32 random bytes, stored in `unlock_check`, used once | |

The browser hashes the PRF input itself: SHA-256(`WebAuthn PRF` + `0x00` + input), [WebAuthn Level 3](https://www.w3.org/TR/webauthn-3/#prf-extension). So the server sends the raw 32 bytes.

**Trap:** `credential.toJSON()` also holds the extension results, and these hold the PRF value. The UI must never send this object. It builds the request body field by field. A test in the browser checks that no request body holds the PRF value.

### 8.2 Sequence with a passkey

```mermaid
sequenceDiagram
  participant P as Passkey device
  participant B as Browser (session folder)
  participant V as vault-service
  participant D as PostgreSQL
  B->>V: POST /api/vault/checks (purpose UNLOCK, kind PASSKEY)
  V->>D: Store check: STARTED, challenge, sub, sid, end time
  V-->>B: checkId, vaultId, challenge, permitted credential IDs, PRF inputs
  B->>P: navigator.credentials.get with user verification
  P-->>B: Signature and PRF value
  B->>B: Unlock key = HKDF(PRF value). Overwrite the PRF value
  B->>V: POST /checks/{checkId}/passkey (without extension results)
  V->>V: Check challenge, origin, RP ID, flags, signature
  V->>D: Check: PASSKEY_OK, method ID
  V-->>B: 200, state PASSKEY_OK
  B->>V: PUT /checks/{checkId}/unlock-key (raw, 32 bytes)
  B->>B: Overwrite the unlock key
  V->>V: Make the key pair, compare with the stored public key, open the vault key
  V->>V: Verify the check value of the method list
  V->>D: One transaction: check USED, new vault_session, access log
  V->>V: Put the vault key into OpenVaults, load the index
  V-->>B: 200, Set-Cookie __Host-docvault
```

With the recovery key: no passkey step. The state goes from `STARTED` to `PASSED` when the unlock key opens the vault key. The access log gets `RECOVERY_KEY_USED` and `VAULT_UNLOCKED`. The UI then offers a new passkey and a new recovery key (FR-14).

The answer of the unlock does not wait for the index (part 05, 14.5). L63 counts both.

### 8.3 Checks on the passkey answer

The server does these steps in this order. Each failure sets the check to `FAILED` and gives `passkey_refused`. The log gets only an internal step number.

1. The check exists, belongs to this `sub` and `sid`, has state `STARTED`, and is not too old. (Unknown or foreign: `not_found`. Too old: `check_expired`.)
2. The credential ID belongs to a method of this vault that is permitted for this check.
3. `clientDataJSON`: `type` is `webauthn.get`; `challenge` is equal; `origin` is exactly `docvault.public-origin`; `crossOrigin` is not `true`.
4. `authenticatorData`: at least 37 bytes; bytes 0 to 31 are SHA-256(RP ID); the bits `UP` (`0x01`) and `UV` (`0x04`) are set.
5. `userHandle`, if present, is the vault ID.
6. The signature over `authenticatorData` + SHA-256(`clientDataJSON`) is right for the stored signature key and algorithm.
7. Counter: if the new or the stored value is not 0, the new one must be larger. If not: log `SECURITY_ALARM` and go on. Refusing could lock the user out because of a device fault.
8. Store the new counter and the flag `BS` (`0x10`). The UI uses `BE` (`0x08`) and `BS` to say "this passkey is synced by your cloud account".

At creation, the server gets `getAuthenticatorData()`, `getPublicKey()`, `getPublicKeyAlgorithm()` and `clientDataJSON` from the browser. It checks steps 3 to 5 with `type` = `webauthn.create`, and reads the credential ID from `authenticatorData` (bit `AT`, `0x40`). So the server needs no CBOR reader. Without attestation, a copy of the public key in CBOR proves nothing more. The proof that the device has the private key is the check `ENROL_METHOD`.

### 8.4 The unlock key request

| Rule | Value |
|---|---|
| Content type | `application/octet-stream`. Else `media_type_refused` |
| Length | Exactly 32 bytes. Else `malformed_request` |
| Order for a passkey | Only after `PASSKEY_OK` of the same check. Else `state_conflict` |
| Method | Passkey: the method of the signed answer. Recovery key: the `ACTIVE` recovery key, or the method named in the check for `ENROL_METHOD` and `TEST_METHOD` |
| Wrong key | Check `FAILED`, `unlock_failed`, access log `VAULT_UNLOCK_FAILED`, +1 for L08. A new try needs a new check |
| L08 | Number of rows `FAILED` in `unlock_check` for this `sub` in the last 10 minutes. At 10: `too_many_requests` with `Retry-After`, already at the start of a new check. The sweep keeps ended checks long enough (part 02). This is no protection against guessing, because 160 random bits cannot be guessed. It stops noise, and the alarm of NFR-66 sees it |
| No memory left (L60, L61) | `vault_capacity_reached`, before a session row is written. The check becomes `USED` |

### 8.5 Derivation in the browser

Only the UI folder `session` holds this code. It uses WebCrypto and no library.

```ts
interface UnlockKeyInput {
  vaultId: Uint8Array;        // 16 bytes
  kind: 'PASSKEY' | 'RECOVERY_KEY';
  credentialId: Uint8Array;   // empty for RECOVERY_KEY
}

async function deriveUnlockKey(secret: Uint8Array<ArrayBuffer>, input: UnlockKeyInput): Promise<Uint8Array<ArrayBuffer>> {
  const info = encodeFields('docvault/v1/unlock-key', input.vaultId, utf8(input.kind), input.credentialId);
  try {
    const key = await crypto.subtle.importKey('raw', secret, 'HKDF', false, ['deriveBits']);
    const params = { name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info };
    return new Uint8Array(await crypto.subtle.deriveBits(params, key, 256));
  } finally {
    secret.fill(0);
  }
}
```

The unlock key goes only into the body of the `PUT` and is then overwritten. It never goes into React state, a query cache, an error object or the console. JavaScript cannot erase copies that the browser made.

If the PRF result is missing or is not 32 bytes, the UI stops before the `/passkey` call and shows the text for "this device cannot open your vault". There is no weaker way.

---

## 9. First run

Order of the pages: part 08 (P02). Order of the calls:

| Step | Who | Call or action | State after it |
|---|---|---|---|
| 1 | UI | Privacy notice. Check that WebAuthn exists | `NO_VAULT` |
| 2 | UI | POST `/api/vault` | `SETUP`, no vault key. `epoch` is already 1, the number of the first key |
| 3 | UI | POST `/api/vault/methods/options`, then `credentials.create` | - |
| 4 | UI | `prf.enabled` must be `true`. If not: stop, clear text, nothing more is stored | - |
| 5 | UI | POST `/api/vault/methods` (passkey) | Passkey `UNTESTED` |
| 6 | User | Check `ENROL_METHOD`: `credentials.get`, unlock key | Vault key made (epoch 1), passkey `ENROLLED`, vault session starts |
| 7 | User | Check `TEST_METHOD`: `credentials.get` again | Passkey `ACTIVE` |
| 8 | UI | POST `/api/vault/methods` (recovery key), make the 20 bytes, check `ENROL_METHOD` | Recovery key `ENROLLED` |
| 9 | User | Print. Type or scan it. Check `TEST_METHOD` | Recovery key `ACTIVE`, vault `ACTIVE`, in one transaction |
| 10 | UI | Warning of FR-05 with a tick box, then the home page | `OPEN` |

The app never uses a PRF value from the creation call (FR-17). So the user confirms the passkey three times: create, enrol, test. The page says this before it starts.

**The step `ENROL_METHOD`** in one transaction: make the key pair from the unlock key; in `SETUP` without a check value of the method list, make the vault key for epoch 1; if a vault key exists, the vault must be open in this browser, and the check value must be right; seal the vault key to the new public key; set `ENROLLED`; write the new check value; set the check to `USED`; if it was the first method, create the vault session. The browser sends the label of the first passkey after this step, because before it no key exists that can lock the label.

**The step `TEST_METHOD`** needs an open vault. In one transaction: open `sealed_vault_key` of this method and compare the result with the vault key in memory in constant time. Then set `ACTIVE`, write the new check value, and if one passkey and one recovery key are now `ACTIVE`, set the vault to `ACTIVE` and write its locked content if it is missing. A wrong key gives `method_test_failed`; the method stays `ENROLLED`.

### 9.1 Stop and continue

| The user stops after step | What exists | What happens next time |
|---|---|---|
| 2 | Empty vault | Continue with step 3 |
| 5 | Passkey `UNTESTED` | Start again (below), then step 3 |
| 6, session still open | Passkey `ENROLLED` | Step 7 |
| 6, session ended | Passkey `ENROLLED`, vault closed | Start again (below), then step 3 |
| 7 | Passkey `ACTIVE` | Unlock with the passkey, then step 8 |
| 8 | Recovery key `ENROLLED`, but the 20 bytes are gone from the browser | Unlock with the passkey. The app makes a **new** recovery key with `replaces`. POST `/api/vault/methods` first removes the old one with a key change, because an old printout could exist. This ends at once, because the vault has no data |
| 9, lost answer | Both `ACTIVE` | `/api/me` says `LOCKED` or `OPEN` |

**Start again:** only an `ACTIVE` method can unlock. A user in `SETUP` without a tested passkey, or who lost it, cannot open the vault. No data can exist in `SETUP`. So POST `/api/vault` with the field `restart: true` ends the sessions, deletes the vault in `SETUP` and makes a new one with a new vault ID. Without the field, or in another state, the answer is `vault_exists`. The UI says that an old "Vault key" can be left on the device and can be deleted there.

---

## 10. Vault session

### 10.1 Cookie

```http
Set-Cookie: __Host-docvault=<43 characters>; Path=/; Secure; HttpOnly; SameSite=Strict
```

- Value: 32 random bytes, base64url without padding. No `Domain`, no `Max-Age`: the browser drops it at its end.
- The server reads the cookie as text. This text stays in the heap until the memory is used again. This is accepted (section 19).
- `SameSite=Strict`: after the return from Keycloak, the first page load has no vault cookie. This is no problem, because the page is static and all `/api` calls come from the page itself.
- A lock answers with the same cookie, empty, and `Max-Age=0`.

### 10.2 Row

Table `session.vault_session`, `UNLOGGED`, own schema, not in dumps (NFR-54). Meaning of the fields; SQL in part 02:

| Field | Content |
|---|---|
| Lookup ID | HKDF of the session secret, 32 bytes. Primary key |
| `VaultSessionId` | Public ID for the list of FR-15 |
| `sub`, `sid`, vault ID, epoch | Bindings |
| Created, idle end, total end | Database clock, whole milliseconds |
| Device type | `DESKTOP`, `PHONE`, `TABLET`, `OTHER`, from the user agent. The user agent itself is not stored |
| `locked_vault_key` | Vault key, locked with the session lock key |

A thief of the table gets no cookie value and no key: the lookup ID and the lock key come from the secret in two different ways.

### 10.3 Times

```text
total_ends_at = min(now + L02, login time + docvault.session.login-max)
idle_ends_at  = min(now + L01, total_ends_at)
valid         = now < idle_ends_at          (now = clock of the database)
```

- `docvault.session.login-max` must be equal to the maximum session time of the Keycloak realm. So a vault session never lasts longer than the login. The login time is the claim `auth_time`.
- Only a request with `X-Docvault-Activity: user` moves the idle end. The UI sends it for clicks, typing and page changes, max one request per 30 s (T) for this purpose. Polling, uploads in the background and `/api/me` never send it.
- The update skips a gain of less than 15 s (T), to save writes. It never changes an ended row:

```sql
UPDATE session.vault_session
   SET idle_ends_at = LEAST(now() + :idle, total_ends_at), last_active_at = now()
 WHERE lookup_id = :lookup AND sub = :sub AND sid = :sid
   AND now() < idle_ends_at
   AND LEAST(now() + :idle, total_ends_at) > idle_ends_at + interval '15 seconds';
```

### 10.4 Check at each request that needs state V

1. Login is valid; take `sub` and `sid`. No `sub`: no access. No fallback to the user name.
2. Cookie is missing or is not 43 base64url characters: `vault_locked`.
3. Calculate the lookup ID and read the row. No row, or not valid: `vault_locked`.
4. `sub` or `sid` is different: delete the row, end reason `LOGIN_CHANGED`, `vault_locked`.
5. Vault state is `CLOSING`: `account_closing`. Vault state is `SETUP`: `vault_setup_incomplete`, but only for the paths of [03](03-api.md), sections 10 to 14. Methods, checks, activity and lock must work during the first run.
6. The vault is not in memory: open it again (11.3).
7. If the request has the activity header: move the idle end.

### 10.5 How a session ends

| Event | Which rows | End reason |
|---|---|---|
| Idle or total end | This one | `IDLE`, `TOTAL` |
| "Lock now", `scope: THIS` | This one | `USER_LOCK` |
| "Lock everywhere", `scope: ALL` | All of the user | `USER_LOCK_ALL` |
| End one session in the list | That one | `USER_ENDED_SESSION` |
| Logout, back-channel logout | All with this `sub` and `sid` | `LOGOUT` |
| Another login with the same cookie | This one | `LOGIN_CHANGED` |
| Key change | All others | `METHOD_REMOVED` |
| Account deletion | All of the user | `ACCOUNT_CLOSING` |
| New unlock in the same browser | The old row of this cookie | `USER_LOCK` |

Order of a lock:

1. Delete the row and write `VAULT_LOCKED` in one transaction. From now on, each use of the key fails.
2. If the vault has no other valid row: no new use can start; overwrite the vault key; the index save may finish with data keys that it prepared before the lock (part 05, 14.4); drop the index and these keys. Goal for all of it: 5 s (L04).
3. Jobs without a packet go to `WAITING_UNLOCK` (part 04).
4. Answer 204 and delete the cookie. The browser clears all data and tells its other tabs.

`POST /api/vault/lock` needs only the login. It answers 204 also if nothing was open. Step 1 must not wait for a running operation of the same vault.

What is still running at the lock:

| Work | What happens |
|---|---|
| Upload stream | Fails at its end with `vault_locked`, because its data key cannot be locked any more. The unfinished object is deleted (L18) |
| Download stream of one file | May finish. It holds only the data key of this file. The browser drops it |
| Export part | May finish (FR-09) |
| Job with a packet | May finish. The result waits for the intake |
| Intake, key change | The current transaction ends or is rolled back. The rest waits for the next unlock |
| Index save | May finish with its prepared data keys, max 3 s (T, part 05). It does not use the vault key |

---

## 11. Open vault in memory

### 11.1 Object

`docvault.service.session.OpenVaults` holds max 8 (L61) `OpenVault` objects, one per vault.

| Field | Content |
|---|---|
| `vaultId`, `sub` | From the protected DAO at unlock |
| `epoch`, `vaultKey` | Current key |
| `oldVaultKey`, `oldEpoch` | Only while a key change runs |
| `index` | Owned by part 05. Also the data keys that part 05, section 14.4 prepares for the save at the lock |
| `endsAt` | Largest end of all valid sessions, for the timer |
| Lock | One read-write lock: uses take the read side; key change and drop take the write side |

Only `OpenVault` holds a vault key. Other code gets the object for one piece of work and asks for actions. No method gives the vault key out:

```java
public final class OpenVaults {
    public Set<VaultId> openNow();
    public <T> T withVault(VaultId id, Function<OpenVault, T> work) throws Refusal;   // rules of 11.2
}

public final class OpenVault {
    public KeyBytes openDataKey(DataKeyRow row);
    public LockedKey lockDataKey(DataKeyRef ref, KeyBytes dataKey);        // current epoch
    public LockedKey lockResultSecret(JobId job, KeyBytes secret);
    public JobKeys jobKeys(JobId job, int attempt, LockedKey resultSecret);   // result key, output key
}
```

An architecture test refuses a field of type `OpenVault` outside the package `session`. The events `VaultOpened` and `VaultClosed` tell the job engine and the search (parts 04, 05).

### 11.2 Rule for each use

Each use runs in a transaction that sets the user (`docvault.sub`, part 02), and does this:

1. Take the read side of the lock.
2. Read in one statement: is there a valid session row for this vault and this `sub`? For a request: the row of this cookie. For background work: any row.
3. No: start the drop, and answer `vault_locked`.
4. Read `vault.epoch`. If it is not the epoch in memory: drop the vault from memory and answer `vault_locked`. The next request opens it again with the right key.
5. Do the work. Data keys are locked at the **end** of a write, in the same transaction as the record, never before a long stream. So a new data key always has the current epoch.

A timer per open vault drops it when its last session ends. `SessionSweep` (every 30 s) is the second line: it deletes ended rows and drops vaults without a valid row.

### 11.3 After a restart

The memory is empty, and the rows stay: state `DORMANT`. At the next request with the cookie:

1. Do the checks of 10.4.
2. Make the session lock key from the cookie and open `locked_vault_key`. If this fails, or the epoch is not the epoch of the vault: delete the row, `vault_locked`.
3. Do both tests of 6.2.
4. If a key change is not finished: open the old vault key.
5. Put the vault into `OpenVaults` and load the index. Two requests at the same time do this once.

After a crash of PostgreSQL the `UNLOGGED` table is empty, and all users unlock again. A clean stop of `vault-service` drops the memory but not the rows.

### 11.4 One instance

The MVP runs exactly one `vault-service` (TD3). A second one would hold a vault key without knowing of a lock until its next use, and jobs would not find the open vault. An instance lock in PostgreSQL makes sure that only one works; deployment stops the old one first (part 09).

---

## 12. Login with Keycloak

Setup: Quarkus OIDC, code flow, one confidential client. Values taken from code-spire where it measured them (section 22).

| Setting `quarkus.oidc.` | Value | Why |
|---|---|---|
| `application-type` | `web-app` for `/api` | The browser never sees a token |
| `authentication.pkce-required` | `true` | |
| `authentication.cookie-path` | `/api` | |
| `authentication.redirect-path` | `/api/auth/callback` | Must be inside the cookie path |
| `authentication.java-script-auto-redirect` | `false` | `fetch` gets 499 and not a redirect |
| `authentication.cookie-same-site` | `lax` (default) | The return from Keycloak comes from another site |
| `authentication.cookie-force-secure` | `true` | |
| `authentication.forward-params` | `prompt` | For the fresh login of 12.2 |
| `roles.source` | `accesstoken` | Else the login has no roles |
| `token.refresh-expired`, `token.refresh-token-time-skew` | `true`, `60S` | Else the page loads again every few minutes |
| `logout.path`, `logout.post-logout-path` | `/api/auth/logout`, `/` | |
| `logout.backchannel.path` | `/api/auth/backchannel-logout` | |
| `logout.backchannel.token-cache-size` | 1,000 (T) | Default is 10. Too small if many logouts come at once |

The runner uses a separate bearer login on the internal port (part 04). Tokens stay in the encrypted login cookie of Quarkus. No table holds them.

**Identity.** `CurrentUser` (request scope, package `account`) reads `sub`, `sid` and `auth_time` from the ID token through the public interface `JsonWebToken`. A missing `sub` or `sid` means: not logged in. The user name is only shown, never used as a key.

### 12.1 Login and logout

- GET `/api/auth/login` needs a login, so Quarkus sends the browser to Keycloak and back. Then it answers with a redirect to `/`. It takes no target address from the request.
- GET `/api/auth/callback` normally never reaches our code. If the login page was open too long, it does; then redirect to `/`.
- GET `/api/auth/logout`: before Quarkus acts, a filter refuses `Sec-Fetch-Site: cross-site` with `origin_refused`. Then: end all vault sessions with this `sub` and `sid`, log `LOGOUT`, end the Keycloak session.
- POST `/api/auth/backchannel-logout`: Quarkus checks the signature. Our observer of the event `OIDC_BACKCHANNEL_LOGOUT_INITIATED` ends the vault sessions. Quarkus itself clears the login cookie only at the next request of the browser, so we must not wait for the event `..._COMPLETED`. If the first event gives no `sid` (not verified), we end all vault sessions of the `sub`.
- `GET /api/me` has no side effect on any session.

### 12.2 Fresh login

Only for account deletion without an unlock (FR-16, L06). The rule: `now - auth_time <= 5 min`. Else `fresh_login_required`.

The UI then opens GET `/api/auth/login?prompt=login`. If `auth_time` is older than L06, the service ends the local login with `OidcSession.logout()` and redirects to the same path. Now there is no login, so Quarkus sends the browser to Keycloak and passes `prompt=login`. After the return, `auth_time` is fresh and the service redirects to `/`. That Keycloak 26.7 sets a new `auth_time` and keeps the `sid`: not verified. If the `sid` changes, the vault session ends with `LOGIN_CHANGED`, which is safe.

---

## 13. Request rules (CSRF)

One filter in the package `web`, before any body is read. It covers POST, PUT, PATCH and DELETE under `/api`. Only `/api/auth/backchannel-logout` is free, because Keycloak sends it and it carries a signed token.

| Step | Rule | Else |
|---|---|---|
| 1 | Header `X-Docvault-Request` is exactly `1` | `origin_refused` |
| 2 | If `Origin` is there: it is exactly `docvault.public-origin` | `origin_refused` |
| 3 | If `Origin` is missing: `Sec-Fetch-Site` is `same-origin` | `origin_refused` |

- There are no CORS headers. So another site cannot send the own header: its preflight request fails.
- `Origin: null` is refused.
- GET has no effect, except the logout, the log line and the idle time (README 8.8). A test lists all GET endpoints in a file. A new one needs a change of this file in the review.
- The start check refuses to start if `docvault.public-origin` is not `https`, if `docvault.rp-id` is not its host, or if forwarded headers are trusted from an empty or a `/0` address range.

---

## 14. Fresh check

FR-18. A fresh check proves that the user has an unlock method in the hand **now**, for **one** action. A stolen cookie is not enough.

```mermaid
stateDiagram-v2
  [*] --> STARTED: POST checks
  STARTED --> PASSKEY_OK: passkey answer is right
  STARTED --> PASSED: recovery key opened the vault key
  PASSKEY_OK --> PASSED: at once for an action, or the unlock key opened the vault key
  PASSED --> USED: the action, or the unlock itself
  STARTED --> FAILED
  PASSKEY_OK --> FAILED
  STARTED --> EXPIRED
  PASSKEY_OK --> EXPIRED
  PASSED --> EXPIRED
```

| Purpose | Used by | Vault must be open | With a passkey | With the recovery key |
|---|---|---|---|---|
| `UNLOCK` | PUT `.../unlock-key` | no | signature + unlock key | unlock key |
| `ENROL_METHOD`, `TEST_METHOD` | PUT `.../unlock-key` | yes, except the first `ENROL_METHOD` in `SETUP` | signature + unlock key | unlock key |
| `ADD_METHOD` | POST `/api/vault/methods` | yes | signature | unlock key |
| `REPLACE_RECOVERY_KEY` | POST `/api/vault/methods` with `replaces` | yes | signature | unlock key |
| `REMOVE_METHOD` | DELETE `/api/vault/methods/{methodId}` | yes | signature | unlock key |
| `LOST_METHOD` | POST `/api/vault/key-change` | yes | signature | unlock key |
| `EXPORT` | POST `/api/exports` | yes | signature | unlock key |
| `GIVE_CONSENT` | POST `/api/consents` | yes | signature | unlock key |
| `DELETE_ACCOUNT` | POST `/api/account/deletion` | yes | signature | unlock key |

Rules:

1. Time: `STARTED` lasts 2 minutes (L05). When the check becomes `PASSED`, a new time of 2 minutes starts.
2. The action sends the ID in `X-Docvault-Check`. The service changes `PASSED` to `USED` in the **same transaction** as the action:

```sql
UPDATE session.unlock_check
   SET state = 'USED'
 WHERE id = :checkId AND sub = :sub AND sid = :sid
   AND purpose = :purpose AND state = 'PASSED' AND now() < expires_at;
```

3. Zero rows changed gives `fresh_check_required`, with no reason. If the action fails, the transaction is rolled back and the check can be used again until its end.
4. A start of a new check with the same purpose ends the older ones that are not `PASSED`.
5. For actions with a passkey, the PRF value is not needed. The UI does not ask for it, so no unlock key travels.
6. `POST /api/vault/methods/options` also writes a row with a challenge, purpose `ENROL_METHOD`. It serves only the creation call. The later check `ENROL_METHOD` for the login call is a new row.

What it does not stop: bad JavaScript in our own origin can show a false dialog and use the touch of the user for another action. The CSP and the rule "no third-party script" are the wall there (NFR-64).

---

## 15. Change of unlock methods

| Action | Steps |
|---|---|
| Add a passkey | Check `ADD_METHOD` -> options -> `credentials.create` -> POST `/methods` (`UNTESTED`) -> `ENROL_METHOD` -> `TEST_METHOD`. No key change |
| Remove a method | UI shows all methods that stay -> check `REMOVE_METHOD` -> DELETE -> key change `RELOCK` |
| Replace the recovery key | Check `REPLACE_RECOVERY_KEY` -> POST `/methods` with `replaces` -> make and print -> `ENROL_METHOD` -> `TEST_METHOD`. The transaction of the passed test also removes the old one and starts a key change `RELOCK` |
| Change a label | PATCH. New version of the locked label |
| Remove an `UNTESTED` method | DELETE with a check. Only the row is deleted |

- A passkey is added in the browser where the vault is open. For a phone: unlock on the phone with a method that works there (the recovery key always works), then add its passkey.
- Until the new recovery key passes its test, the old one works. A stop in the middle loses nothing. The next try first removes the unfinished new key: if it was `ENROLLED`, with a key change.
- Access log: `METHOD_ADDED` at `ACTIVE`, `METHOD_REMOVED`, `RECOVERY_KEY_REPLACED`.
- A removed passkey still exists on the device. The UI says how to delete it there. It opens nothing on the live system.

---

## 16. Key change

### 16.1 `RELOCK`

`e` is the old epoch, `n = e + 1` the new one, `K(e)` and `K(n)` the keys.

**Before:** state V, passed check, no other key change that is not `DONE` (else `key_change_running`), and rule 2 of 6.3. The browser of the request has the cookie, so the service can lock its own session row again.

**Step 1, one transaction.** The service holds the write side of the vault lock from before the transaction until after the change in memory.

1. `SELECT ... FROM vault.vault WHERE id = :vaultId FOR UPDATE`. The epoch must be `e`.
2. Set the fresh check to `USED`.
3. Verify the check value of the method list with `K(e)`. Wrong: `method_list_damaged`, roll back.
4. Delete the removed method, and all methods that are not `ACTIVE`. In a replacement of the recovery key: delete the old one first, then set the new one to `ACTIVE`.
5. Make `K(n)` and set `vault.epoch = n`. This comes before the next steps, because the trigger of part 02 refuses each other epoch.
6. For each method that stays: seal `K(n)` to its public key, set its epoch to `n`.
7. Lock `K(e)` under `K(n)` and store it in `vault.old_vault_key`.
8. Write the new check value with `K(n)`.
9. Lock `K(n)` again in the own session row, epoch `n`. Delete all other session rows of the vault.
10. Insert `vault.key_change`: `RELOCK`, `KEY_CHANGED`, `e`, `n`. Insert a deletion task that writes the method ID to the delete list (architecture.md, 4.13). If a task for this method exists already (after a restore, 6.2), use it and set it to `DONE` instead.
11. Write the access log. Commit.
12. In memory: `vaultKey = K(n)`, `oldVaultKey = K(e)`. Release the lock.

The removed method cannot open the live vault from the commit on. The user gets the answer now and does not wait for step 2.

**Step 2, `KeyChangeRun`, one transaction per batch** (L10).

The SQL is in part 02, 13.6. For each row with the old epoch: open with `K(e)`, lock with `K(n)`, write the row with epoch `n`. Then the same for the result secrets of `vault.job`. The first batch sets `RELOCKING`. Each batch adds to the progress. The content and the data keys do not change.

**Step 3, one transaction:** lock the vault row; count the rows with epoch `e` in `data_key` and `job`; if the count is 0, delete the old vault key, set `DONE`, write `KEY_CHANGE_DONE`. After the commit, overwrite `K(e)` in memory.

**Reading during the change:** the epoch of each row says which key opens it. **Writing:** only epoch `n`. The database refuses a write with another epoch (error `DV001`, part 02), and the write takes a share lock on the vault row, so it cannot cross step 1.

```mermaid
sequenceDiagram
  participant B as Browser
  participant V as vault-service
  participant D as PostgreSQL
  B->>V: DELETE /api/vault/methods/{methodId} + X-Docvault-Check
  V->>D: Step 1: new key, seal to the methods that stay, old key under new key, new epoch
  D-->>V: Commit
  V-->>B: 202, key change state
  loop Batches of 500 while the vault is open
    V->>D: Step 2: lock data keys and result secrets again
    B->>V: GET /api/vault/key-change
  end
  V->>D: Step 3: nothing left on the old epoch, delete the old key
```

### 16.2 Crash points

| Stop | State in the database | What happens next | Which methods open the vault |
|---|---|---|---|
| C1: before the commit of step 1 | Nothing changed | The user starts again. The check can be used until its end | All, also the one to remove |
| C2: commit done, answer or memory change missing | `KEY_CHANGED`, epoch `n` | The next request opens the own session row (`K(n)`), then the old key. `KeyChangeRun` starts | All that stay |
| C3: commit result unknown (lost connection) | Old or new | The service drops the vault from memory and reads the state again, as after a restart | By C1 or C2 |
| C4: inside a batch | Batch rolled back | The batch runs again | All that stay |
| C5: between two batches | `RELOCKING`, both epochs | Continues now or at the next unlock | All that stay |
| C6: after the last batch, before step 3 | No row on `e`, old key is there | Step 3 runs | All that stay |
| C7: commit of step 3 done, memory not cleaned | `DONE` | Restart has an empty memory | All that stay |
| C8: PostgreSQL crashed | As committed; session table empty | The user unlocks. The sealed vault key opens `K(n)`, this opens `K(e)`, the work continues | All that stay |
| C9: vault locked in the middle | As C5 | Next unlock | All that stay |

The test for NFR-09 stops the process at C1 to C9. After each stop, **every** method that stays must open the vault, and all `TEST-` records must open.

**Backup:** a restored backup from before the change has the removed method and `K(e)`. The delete list tells the service, and the key change runs again at the next unlock (6.2, NFR-54).

**Limit (say it in the UI):** the data keys stay the same. A person who had the removed key **and** an old copy of the database has these data keys, and can open the same files from a later copy of the file storage too. New versions are safe at once.

### 16.3 `REENCRYPT` ("lost or stolen")

From the gate step. The path exists only if `docvault.key-change.reencrypt-enabled` is `true`; until then it answers `not_found`.

1. Step 1 of 16.1, with one or more methods to remove. Kind `REENCRYPT`. Jobs that are not finished: results that wait are taken in first; then all other jobs of the vault are cancelled, because their packets hold old data keys. The user can start them again.
2. Step 2 and 3 of 16.1, so that `K(e)` is gone.
3. `REENCRYPTING`: go through `vault.data_key` in the order of the ID, with a cursor (the last finished `data_key.id`) in `vault.key_change`.
   - Database record: open with the old data key, make a new data key, lock the same content with the same check data, write the content and the new locked key **into the same rows**. Content and cursor are in one transaction.
   - S3 object: read the old object as a stream, write a **new object** with a new random name and a new data key, close it. Then, in one transaction: the row keeps its `ObjectId` and gets the new name and the new locked key, and a second row takes the old name with the deletion time of L74 (part 02, 12.3). The check data stays the same, because it holds the `ObjectId` and not the name.
4. Index: written new by the next index save. The old files are deleted like old objects.
5. `DONE` when the cursor is at the end.

| Stop | What happens |
|---|---|
| Before the transaction of a record | The old state is complete. The record is done again |
| New S3 object written, row not changed | The new object has no owner. `ObjectPurge` deletes it. The record is done again |
| After the transaction | The cursor is behind this record. Go on |
| Vault locked | Continue at the next unlock |

A record that is written during the run gets a new data key anyway. If its ID is after the cursor, it is done a second time. This costs a little work and changes nothing.

Old objects stay for 35 days, because an older database backup points to them. Until then, a thief with the old data keys can still open an old object from a copy of the file storage. The UI says this.

---

## 17. Lost keys

| Case | What the user does | Result |
|---|---|---|
| A. One passkey device lost, another method is there | Unlock with the other method. Remove the lost passkey (`RELOCK`); from the gate step, the UI proposes "lost or stolen" (`REENCRYPT`) | Vault stays |
| B. All passkeys lost, recovery key is there | Unlock with the recovery key. The app offers: add a passkey, then replace the recovery key, then remove the lost passkeys. In this order | Vault stays |
| C. Recovery key lost or seen by others | Unlock with a passkey. Replace the recovery key | Vault stays |
| D. All methods lost | Nothing opens the vault. The operator cannot help. The user can delete the account (12.2, L07). The operator can then make a new account with an empty vault | **Data is lost** (FR-05) |
| E. Keycloak password or second factor lost | The operator resets the login | The vault stays locked until the user unlocks it |
| F. The host name of the app changes | All passkeys stop. As case B, at the new address | Vault stays, if the recovery key is there |
| G. The passkey is there, but the device gives no PRF value after an update | As case B on this or another device | Vault stays |

Case B as a sequence:

```mermaid
sequenceDiagram
  participant U as User
  participant B as Browser
  participant V as vault-service
  U->>B: Login with Keycloak
  U->>B: Types or scans the recovery key
  B->>B: Check group, HKDF
  B->>V: Check UNLOCK, PUT unlock-key
  V-->>B: Vault open. Log RECOVERY_KEY_USED
  B->>U: "Add a passkey for this device"
  B->>V: Check ADD_METHOD with the recovery key, then add, enrol, test
  B->>U: "Make a new recovery key"
  B->>V: Check REPLACE_RECOVERY_KEY with the new passkey, then make, print, test
  V->>V: Key change 1: old recovery key is removed
  B->>U: "Remove passkeys that you do not have any more"
  B->>V: After key change 1 is DONE: check REMOVE_METHOD, DELETE
  V->>V: Key change 2
```

If the user stops at any point, the vault still has every method that worked before that point, except those that the app says it removed.

---

## 18. Job packet and job result

This section fixes only the crypto. Fields, paths, lease and proof of the pod: [04-jobs-and-sandbox.md](04-jobs-and-sandbox.md).

```mermaid
sequenceDiagram
  participant S as Sandbox
  participant G as Gateway
  participant V as vault-service
  Note over V: Job created: result secret made, locked under the vault key
  S->>S: New X25519 key pair in memory
  S->>G: POST /job/v1/key (JSON with the public key)
  G->>V: Same, with the job token
  V->>V: Vault open? First public key of this attempt?
  V->>V: Open the data keys and the result secret, make the result key and the output key
  V-->>S: Sealed packet (through the gateway)
  S->>S: Unseal, work, lock the result and the outputs
  S->>V: Outputs 1..n, then result 0 (through the gateway)
  V->>V: Intake while the vault is open: open, check, store with new data keys
```

1. The sandbox makes a new key pair for each attempt. The private key never leaves its memory.
2. The service refuses a public key that is not 32 bytes, or that Tink refuses. Tink has a list of banned X25519 keys.
3. `info` is the row `docvault/v1/seal/job-packet` of 4.2. The answer of `/job/v1/key` names job ID, attempt and vault ID beside the sealed packet; the sandbox knows its pod UID itself. They are not secret. If one is wrong, the packet does not open. The runner never sees the vault ID.
4. Each data key in the packet travels with all fields of its check data (record type, record ID, part, record version, format version), because the sandbox needs them to open the input. A 32-byte key is base64url without padding in the JSON of the packet.
5. A sandbox never gets the vault key, a method key, the result secret or a key of the session.
6. The packet holds two keys for the answer, because one key is never used with two algorithms: the result key (`lock`, for the result document) and the output key (`stream`, for the output parts). The result document lists each output with number, size and SHA-256 of the readable bytes. The intake refuses a missing, extra or changed output with `result_invalid`.
7. The same public key may ask again after a lost answer. Each answer is a new sealing with the same content. The packet is never stored.
8. A new attempt has two new keys. A late result of an old attempt does not open, even if it reached the database.
9. The result secret is deleted in the same transaction that finishes the intake. A job that ends as `FAILED` or `CANCELLED` loses it when `IntakeRun` handles the end: at once if the vault is open, else at the next unlock (04, section 12.4). A purge or an account deletion can remove it earlier.
10. A `RELOCK` during a run changes only how the result secret is stored. The keys in the sandbox stay right.

HPKE base mode does not prove who sealed a packet. A false packet can make a sandbox work on false data. But the sender does not know the result secret, so the false result does not open at the intake.

**D14 is open.** The base rule: no packet without an open vault. For the other answer, the service could keep the data keys and the result secrets of the waiting jobs in memory after the lock, without the vault key. The formats of this part need no change for it. The design is in part 04, marked "not decided".

---

## 19. Memory rules

`KeyBytes` in `vault-crypto` is the only holder of key bytes: `AutoCloseable`, `close()` overwrites the array, `toString()` gives `KeyBytes[32]`, no `equals`, comparison only with `MessageDigest.isEqual`, no serialisation.

| Rule | Check |
|---|---|
| Keys are `byte[]` in `KeyBytes`, never `String`, never in a record with a normal `toString()` | Architecture test |
| A key lives in a `try` block, except in `OpenVault` | Code review |
| No key, unlock key, session secret, cookie, PRF value or packet in a log, trace, metric or error text | `SafeLog`, canary test (part 10) |
| The unlock key arrives as a raw body, not as JSON | API test |
| No request or response body is logged, also not in `web` | Test of the logs |
| Copies that we cannot erase: buffers of the web server, the cookie text, `SecretBytes` inside Tink, objects moved by the garbage collector | Accepted limit. Written in the review papers |

Start options of `vault-service` and `agent` (part 09 builds them into the image, CI checks them):

```text
-XX:+DisableAttachMechanism -XX:-HeapDumpOnOutOfMemoryError -XX:-CreateCoredumpOnCrash
-XX:ErrorFile=/tmp/java_error.log
```

`/tmp` is a small memory volume. Also: no debug port, no flight recording, core size limit 0, no swap on the node, read-only root file system.

Browser: opened data only in memory. After a lock, the page drops the query cache and all object URLs, and loads the unlock page (part 08).

---

## 20. Threats

| Who | Can do | Cannot do | Main wall |
|---|---|---|---|
| **Thief of storage**: copy of database, S3, backups, server secrets | See the readable fields of architecture.md 4.9. Try to guess: useless at 160 or 256 bits | Open content. Open a session copy without the cookie | Sections 2, 7, 10 |
| Same thief, plus the printed recovery key or a passkey with its PIN | Open all data of this copy | Open versions that were written after the key change | Section 16 |
| Same thief, plus a future large quantum computer | Break X25519, open the sealed vault key | - | Suite can change. NFR-08 decides |
| **Person who can write to the database** | Delete rows. Put back older complete rows. Change readable fields. See section 20.1 | Read existing content. Add an own method: the check value finds it. Move content to another record, vault or version. Extend the total session time | Check data, check value |
| **Hacked runner**, local Docker | Everything: the Docker socket gives root on the host | - | Own machine only |
| **Hacked runner**, Kubernetes before the gate step | Use the job token of a job that it starts, and get the data keys and the result key of this job | Get the vault key, other documents, or a second packet for the same attempt (alarm) | One public key per attempt |
| Hacked runner, Kubernetes after the gate step | Stop or repeat jobs | Get a packet, as long as the admission policy and the pod proof hold | Part 04 |
| **Hacked node or cluster admin** | Read the memory of `vault-service` and sandboxes: each vault that is open there at that time, and its vault key. With this key and a database copy: all data of this vault | Open vaults that nobody opens during that time | Short sessions. Named in 4.2 |
| **Stolen cookies**: vault cookie and login cookie together | Use the open vault until the idle or total end, max 60 minutes: read, change, delete single documents, ask the analyst within an existing consent | Add or remove a method, export, give a consent, delete the account at once, open the vault again after a lock | `HttpOnly`, `Secure`, section 14 |
| Stolen vault cookie alone | Nothing. It needs the same `sub` and `sid` | - | 10.4 |
| **Lost device** with a passkey | Nothing without the PIN or biometrics of the device. The login is a second step | - | User verification. Section 17, case A |
| Lost device with an **open** vault | As stolen cookies, until L01 | - | Idle end; "Lock everywhere" from another device |
| Person with the cloud account of the user | Use a synced passkey on another device, by the rules of the cloud provider. Needs the Keycloak login too | - | The UI shows "synced"; the user can choose a hardware key |
| Keycloak admin | Reset the login, log in as the user | Open the vault. Can start an account deletion, which waits 7 days | Two steps; L07 |
| Another user of the app | Nothing | - | DAO, row-level security, key per vault |
| Person who changes the web app or a script in our origin | Read the unlock key at the next unlock | - | One origin, strict CSP, signed images. Named in 4.2 |

### 20.1 Limits of the design against a person who can write to the database

1. **Old rows.** Older complete rows open correctly. The app does not always see it. NFR-08 decides on a signed list of current versions.
2. **False vault key.** HPKE base mode does not prove who sealed a value. This person can make an own vault key, seal it to the public keys of the methods and write a new check value with it. Then the unlock works, but the old data keys do not open. If the user stores new files now, this person can open them.
   - Sign: existing records and the index do not open. In the MVP, the unlock opens the locked content of the vault row as a test (6.2). If this fails, the vault stays closed.
   - This does not help if the person also writes new vault content. The user would then see a vault without documents. A full protection needs a secret that only the methods know. This is a question for the external review.
3. **Denial.** Deleted or broken rows make data unreadable. Backups help.

These limits do not touch the goal of the owner, which is protection against theft (D1, D9).

---

## 21. Test vectors

### 21.1 Plan

| Set | Source | Run by |
|---|---|---|
| T1 HPKE | [Test vectors of RFC 9180](https://github.com/cfrg/draft-irtf-cfrg-hpke/blob/5f503c564da00b0687b3de75f1dfbdfc4079ad31/test-vectors.json): mode 0, KEM 32, KDF 1, AEAD 2. The text of the RFC has no example with X25519 and AES-256-GCM, so use this file. Tink takes no check data, so test the key pair, `enc` and the shared steps, and use T3 for a full opening | Java |
| T2 HKDF, AES-GCM, HMAC | RFC 5869, NIST, RFC 4231 | Java, TypeScript (HKDF), Python (AES-GCM) |
| T3 Own vectors | File `vault-crypto/src/test/vectors/suite-1.json`, one entry per label of section 4. Values of 21.2 | Java, TypeScript (V1, V2, V10), Python (job packet, stream, result) |
| T4 Cross tests | Java seals and Python opens; Python locks a result and Java opens it; both with streams of 0 bytes, 1 byte, 1 part, 1 part + 1 byte, 3 parts | CI job with both languages |
| T5 Negative | For each label: change each field, one after the other. Opening must fail. Also: cut the last stream part, swap two parts, change byte 0 or 1, use the key of another record | Java |
| T6 Old formats | One `TEST-` value of each format version and suite, stored in the repository, never made again | Java |
| T7 Passkey | Virtual device in the browser test, with PRF if the browser tool has it (not verified). Stored answers for each step of 8.3, right and wrong | Java, browser |

The samples of T6 are described in part 02, section 10.

Tests that need a fixed nonce or a fixed random key only **open** values. The product code has no way to set a nonce.

### 21.2 First values

A small script made these values on 23.12.2026 with Node.js. The same script gave the right result for T1. Tink has **not** confirmed them yet. All secrets are counting bytes and must never be used.

Inputs: vault ID `00000000-0000-4000-8000-000000000001`, method ID `...0002`, record ID `...0003`, job ID `...0004`; epoch, version and attempt 1; format version 1.

| No. | What | Input | Result (hex) |
|---|---|---|---|
| V1 | Unlock key, passkey | Secret `00..1f`, credential ID `a0..af` | `c2e1d0e4a0f068075aff14ba1053712359de01410acbb0f0d7f8037a48434727` |
| V2 | Unlock key, recovery key | Secret `00..13` | `bc384d87e2968827376edb5ceb435d63e919f2e9ac872c9e0fbf7daa7eda5231` |
| V3a | Input for `DeriveKeyPair` | V1 | `2b82fc1c4dbac12170ca53161dfb518b645136bf7e28e908fd0e2d4480a553a8` |
| V3b | Method private key | V3a | `7dddc88ee9ec8ce252b778c576e9692818e0789695aceff210c2ff4dd64d937d` |
| V3c | Method public key | V3b | `d3355228e98b305c87eb64bcf6a2f4d5e53334efd55fdec021acf1760b543a7e` |
| V4 | `sealed_vault_key`, open only | Vault key `40..5f`, public key V3c | `01016c93e09869df3402d7bf231bf540fadd35cd56be14f97178f0954db94b7fc2568d3e912a204301a06b0390fef15422181903bd84db4dd8284a9f06459efc0594e6657fbf756831d2c088920224fd1e99` |
| V5 | Locked data key, open only | Data key `60..7f`, vault key `40..5f`; `upload`, `content` | `0101f0f1f2f3f4f5f6f7f8f9fafbb35c14619b37b79f18d4f292c1d5c0359f06c0280e8127742c4ebfe0f0f43a112abf9f75d3fe61608647ee3d4139ae47` |
| V6 | Locked content, open only | Text `TEST-content`, data key `60..7f`; `upload`, `content` | `0101f0f1f2f3f4f5f6f7f8f9fafb927348d2faca66435771ff07bc464cd07acc50f1f0dbff4ee24db003` |
| V7 | Check value of the method list | One `ACTIVE` passkey: credential ID `a0..af`, PRF input `80..9f`, signature key = text `TEST-signature-key`, public key V3c | `e67fd2249baaddf1860fd7fe46a365107b2d7c9fb8f4c57a96306b9ad05480e9` |
| V8a | Lookup ID | Session secret `20..3f` | `fa31386fb55e18939dd3301376118b870071ef4a03b58f2476b4a910f884a185` |
| V8b | Session lock key | Session secret `20..3f` | `feecbed88f1730a621ab80934febbd29d0250570a3c5e02263b2c80f70546b1a` |
| V9a | Result key (`RESULT`) | Result secret `c0..df` | `463b2a13c0ef561139ea1282c9209ea32a4b96352d4545238e77b3ec107cf8a7` |
| V9b | Output key (`OUTPUT`) | Result secret `c0..df` | `3426eaf3202cedcc369ca5170c97748a4e09d3284d6e93b101e68ea4032e3f5a` |
| V10 | Recovery key text | Secret `00..13` | `000G-40R4-0M30-E209-185G-R38E-1W81-24GK`, check group `PKBN` |
| V11 | Stream, open only | Text `TEST-content`, data key `60..7f`; `stored_object`, `content` | `010128101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f505152535455563542901e16b748369e0a842a8b08fe461cf0d3af8b474d3ff19898ed` |

One full example of the encoding, the `info` of V1 (69 bytes):

```text
0016 646f637661756c742f76312f756e6c6f636b2d6b6579     docvault/v1/unlock-key
0010 00000000000040008000000000000001                 vaultId
0007 504153534b4559                                   PASSKEY
0010 a0a1a2a3a4a5a6a7a8a9aaabacadaeaf                 credentialId
```

---

## 22. Reuse from code-spire

Read at commit `992eb3a` of [code-spire](https://github.com/artyomsv/code-spire). Copy and adapt, no dependency (TD7).

| From | Take | Change |
|---|---|---|
| `spire-orchestrator/src/main/resources/application.yml`, block `quarkus.oidc` | Callback inside the cookie path, no redirect for scripts, roles from the access token, refresh settings, logout | Other cookie path rules are not needed: one service. Add PKCE, `forward-params`, back-channel logout. No bearer login for `/api` |
| `.../orchestrator/security/OidcSubjects.java` | Read `sub` through `JsonWebToken` | Remove the fallback to the user name. Add `sid` and `auth_time` |
| `.../orchestrator/security/AuthResource.java` | `/api/me`, login entry without a target address, stale callback | One login instead of a chain |
| `.../orchestrator/security/OperatorAuthorization.java` | Pure start check for forwarded headers (`isForwardingSafe`) | The switch that turns the login off is **not** taken |
| `spire-encryption` | Only the idea that check data is always required | Not the library: it is made for a key of the operator |

New work: everything on passkeys, unlock, vault session, CSRF, fresh checks and key change.

---

## 23. Not verified and open

| Point | How to close it | Before |
|---|---|---|
| Tink opens a value sealed to a key pair from `DeriveKeyPair` | Slice K03 | K10 |
| Tink for Python: import of raw keys for AES-GCM, streaming and HPKE; export of the raw public key. The Python interface works with key sets, so a small helper may be needed | Spike 2 | Step 3a |
| PRF on the real devices; `residentKey`; passkeys on `app.localhost` | Spike 1, with D15 | K10 |
| Virtual passkey device with PRF in the browser tests | Spike 1 | K12 |
| Quarkus 3.40: `sid` in the back-channel event, `prompt` through `forward-params`, a filter before the logout path | Slices K06, K15 | K06, K15 |
| Keycloak 26.7: `sid` and `auth_time` in the ID token; new `auth_time` after `prompt=login` | Slices K06, K15 | K06, K15 |
| If the web server writes small raw bodies to disk | Test in K10: search the file system for the unlock key | K10 |

Questions for the external review (NFR-08): hybrid or post-quantum KEM; 160 bits as input for `DeriveKeyPair`; the vault key as AES key and HKDF input; false vault key by a database writer (20.1); signed list of versions; new PRF input at each unlock; own `DeriveKeyPair` code; own passkey check without a library.

Decisions of the owner that touch this part: D6 (host names, before real data), D14 (import after the lock), D15 (devices).

---

## 24. Build slices

Each slice is one pull request on a short branch. CI runs the checks. Slices K01 to K13 belong to step 2c of architecture.md 4.12 (K06 and K07 already to 2b), K14 to K17 to step 2e, K18 to step 3a, K19 to the gate step. "Needs" also names other parts.

| No. | Slice | Needs | Acceptance check |
|---|---|---|---|
| K01 | `vault-crypto`: `enc`, `KeyBytes`, HKDF, label list | Gradle skeleton (09) | V1, V2, V8, V9 match. Two different field lists never give the same bytes (random test). `KeyBytes` is zero after `close()` |
| K02 | `lock` and `open` with envelope and contexts | K01 | V5, V6 open. T5 for `lock` passes. Unknown suite gives `UNKNOWN_FORMAT` |
| K03 | `DeriveKeyPair`, `seal` and `unseal` | K02 | T1, V3, V4 pass with Tink |
| K04 | Streaming | K02 | V11 opens. The sizes of T4 pass in Java. Cut and swapped parts are refused |
| K05 | Check value of the method list | K02 | V7 matches. A change of any field gives another value |
| K06 | Keycloak login, `CurrentUser` with `sub` and `sid`, `/api/me`, logout, start checks. Same work as AP3 (03) | Keycloak realm (09, B10) | A script request without login gets 499. A token without `sid` counts as not logged in. A bad proxy range stops the start |
| K07 | CSRF filter. Same work as the filter in AP4 (03) | K06, error format (03, AP1) | Each case of section 13: header, `Origin`, `Sec-Fetch-Site`. Each POST, PUT, PATCH and DELETE of the endpoint list is refused without the header |
| K08 | Passkey checks as pure functions, `unlock_check` table and states | K06; 02: DM7 (tables, roles, row-level security) | Each step of 8.3 has one right and one wrong stored answer. A check works once, only for its `sub`, `sid` and purpose, and not after 2 minutes |
| K09 | Vault session, cookie, `OpenVaults`, idle and total time. The test makes the vault key itself | K02, K05, K06; 02: DM7 | With a test clock: idle and total end work. Polling does not extend. Another `sid` ends the session. After a restart the next request opens the vault again |
| K10 | POST `/api/vault` with `restart`, methods, `ENROL_METHOD`, `TEST_METHOD`, `UNLOCK` | K03, K08, K09; 02: DM8, DM10; 03: AP7 | API test: `UNTESTED` to `ACTIVE`, then lock and unlock. Another unlock key gives `method_test_failed`. The unlock key is in no log, table or file |
| K11 | Lock, lock everywhere, session list, sweep, timer | K09 | After the answer of the lock, the next request gets `vault_locked`. Memory is dropped in 5 s. `LOGOUT` ends only the sessions of this `sid` |
| K12 | Browser: derivation, recovery key text, passkey calls (folder `session`) | K01 | V1, V2, V10 in the browser. Typing rules of 7.2. No request body holds the PRF value |
| K13 | First run and unlock with both methods, stop and continue | K09 to K12, pages (08) | Browser test: full first run; stop after each step of 9.1 and continue. Stolen copy test: a copy of all stores and server secrets opens no `TEST-` record |
| K14 | Fresh check for actions; add and rename a passkey | K13 | Each action of section 14 without a check gives `fresh_check_required`. A check for another purpose is refused. A changed public key in the table gives `method_list_damaged` |
| K15 | Fresh login and back-channel logout | K11 | Logout in Keycloak ends the vault session without a request of the browser. An old `auth_time` gives `fresh_login_required` |
| K16 | Key change `RELOCK`: step 1 and memory change | K14; 02: DM12 | The removed method gets `unlock_failed`. All others open. Other sessions are gone. Stops C1 to C3 pass |
| K17 | `KeyChangeRun`, step 3, replace the recovery key | K16 | Stops C4 to C9 pass. A write with the old epoch is refused by the database. The old printed key opens nothing |
| K18 | Job packet and result: Java side, Python side, cross tests | K04, job tables (04) | T4 passes in both directions. A second public key, a wrong attempt and a missing output are refused |
| K19 | `REENCRYPT` behind its switch | K17, storage (05) | An old data key opens no current object. A stop at each point of 16.3 loses no record. Old objects go after L74 |

Until step 2f is done and D6 is decided, the app holds only `TEST-` data.
