# 01 Keys and sessions

Status: design phase, 23.12.2026. No code exists. Numbers with (T) are targets that we propose. They are not measured. "Not verified" marks a fact that nobody tested.

Names, states, paths, codes and limits come from [README.md](README.md). Limits are cited as L01, L02 and so on.

Contents: 1 Goals and limits. 2 Key hierarchy. 3 Suite 1. 4 Fixed encoding and labels. 5 Envelopes. 6 Unlock methods. 7 Vault code and recovery key. 8 Unlock protocol. 9 First run. 10 Vault session. 11 Open vault in memory. 12 Login with Keycloak. 13 Request rules (CSRF). 14 Fresh check. 15 Change of unlock methods. 16 Key change. 17 Lost keys. 18 Job packet and job result. 19 Memory rules. 20 Threats. 21 Test vectors. 22 Reuse. 23 Not verified and open. 24 Build slices.

Requirements: FR-01 to FR-06, FR-11 to FR-18, NFR-02 to NFR-09, NFR-13, NFR-17, NFR-26, NFR-54, NFR-64, NFR-67.

---

## 1. Goals and limits

| Goal | How |
|---|---|
| A stolen copy of database, file storage, backups and server secrets opens no vault content | Each vault key is sealed only to keys that come from the vault code or from the recovery key. The server stores no key that opens it |
| Login alone opens nothing | Login (Keycloak) and unlock (vault code or recovery key) are two separate steps |
| The open time is short | L01 and L02, checked with the database clock before each use of the vault key |
| A new vault key works for all methods, also absent ones | Each method has a public key |

What this part does **not** protect: a person who controls the running server, or who changes the web app, can read each vault that is opened during that time (architecture.md, 4.2). Section 20 lists all cases.

---

## 2. Key hierarchy

```mermaid
flowchart TD
  CODE["Vault code, 20 bytes"] -->|HKDF, in the browser| UK["Unlock key, 32 bytes"]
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
| Unlock secret | Browser, random | Browser memory, some seconds | Never by us. The user keeps the vault code in a password app or on paper, and the recovery key on paper | Overwritten after the derivation, as well as a browser permits (8.5) |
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

Facts that were read in the source of Tink on 23.12.2026: `HpkePrivateKey.create` takes raw private key bytes and compares them with the public key; the last argument of `HybridEncrypt.encrypt` becomes the HPKE `info`, and the HPKE check data is empty; AES-GCM-HKDF streaming uses the check data as HKDF info. That it all works together was shown in a trial with Tink 1.24.0 for Java and 1.16.1 for Python ([run](https://github.com/artyomsv/scrivener/actions/runs/51494358072)).

Rules:

1. All of this code is in `vault-crypto`. No other module sees a Tink type (T-ARC-38). The interface takes and returns `byte[]`, streams and own records.
2. `DeriveKeyPair` input is used for nothing else. RFC 9180, 9.2.3 forbids another use. So the method key pair has its own HKDF label, and the unlock key is never the direct input.
3. The vault code and the recovery key have 160 random bits each. RFC 9180, 7.1.3 says that the input *should* have 256 bits of entropy. We accept 160: nobody can guess it, and X25519 itself gives about 128 bits. The external review confirms this (NFR-08).
4. The vault key is used as an AES key and as HKDF input for the check value of the method list. The two uses have different inputs. This is a point for the external review.
5. One vault key locks less than 2^32 values with random nonces. A vault has far fewer (L16). `vault-crypto` does not count.
6. `lock` takes max 16 MiB. Larger data uses `stream`. This is a fixed bound of the format, not a setting. `seal` takes max 4 MiB, also as a fixed bound: the largest sealed value is a job packet (L41). `open` and `unseal` refuse a larger envelope with `NOT_OPENED` before they work on it.
7. A new suite gets a new number. A reader accepts the suites that real data uses; a writer uses only the newest (NFR-56).
8. The check value of a create request (02, section 6.8) is the one HMAC without a key of the vault. Its key is the idempotency key of the browser. It protects no vault content.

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
| `docvault/v1/unlock-key` | Unlock secret | `vaultId` ID, `kind` TEXT: `VAULT_CODE` or `RECOVERY_KEY` | Unlock key (browser) |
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

Stream details: the ciphertext parts have 1,048,576 bytes, the last one can be shorter, and the first one is shorter by the 40 header bytes. The two envelope bytes are **before** the Tink stream and are not counted in the parts. So the first full part holds 1,048,520 readable bytes (1,048,576 - 40 - 16), and each other full part 1,048,560.

Rules for reading:

1. Unknown format version or suite: stop with the internal reason `UNKNOWN_FORMAT`. Never try another one. It is no damage: a newer build wrote it. So the API answers `internal_error`, and nothing is shown as damaged or written over. The log gets `record_format_unknown` (09, section 16.1) when the content of a record is opened. A file in S3, and a data key that a key change opens to lock it again, give only `internal_error` and no such line. The unlock step (8.3) keeps its usual answers: the content of the vault or its data key in an unknown format gives `method_list_damaged` and the alarm, because else one changed byte in the database would stop the alarm. A sealed vault key in an unknown format gives `unlock_failed` and no alarm. This is not honest for a right code, and artyomsv/scrivener#1128 changes it.
2. Too short, wrong tag, wrong check data: all give the same internal reason `NOT_OPENED`. The API answers `internal_error`, except in the unlock step (section 8.4).
3. A stream is complete only after its last part was checked. A reader that stores or indexes a file waits for this. The HTTP answer of a file is cut without a normal end if a part is wrong, so the browser sees an error and not a short file. Good parts come out before a bad part is found: in the trial 2,031,616 bytes of 3 parts, in both languages.
4. Padding is inside the encrypted content. Part 02 owns its form.
5. **The reader compares the size of a stream.** It reads the source to its end. The number of readable bytes gives exactly one size of the envelope; with another size the reader refuses with `NOT_OPENED`. Reason: Tink for Python accepts bytes that were added after a full last part. Tink for Java refuses them.

Rule for writing, in Java and in Python:

- **A source that fails must never end in a normally closed stream.** At the closing, Tink writes a valid last part. So after a fault in the middle, the short stream opens as if it was complete. `try` in Java and `with` in Python close the stream also after a fault. So the writer first stops the output, then closes the Tink stream, reports the fault, and the caller throws the target away. Test: T8.

Rules for the helper `docproc/crypto.py`:

- Tink for Python reads only key sets. The helper puts a raw key into a key set with one key and the prefix `RAW`, and takes the raw public key out of the public key set.
- Tink for Python imports a public key that does not belong to the private key. Tink for Java refuses it. So the helper checks each imported pair: it seals an empty message to the public key and opens it with the private key. If this fails, it refuses the pair.

These differences were measured in the trial of spike 2 ([run](https://github.com/artyomsv/scrivener/actions/runs/51494358072)).

Java interface of `vault-crypto` (shape, not final code):

```java
package docvault.crypto;

public final class Suite1 {
    public byte[] lock(KeyBytes key, byte[] content, LockContext context);
    public byte[] open(KeyBytes key, byte[] envelope, LockContext context) throws NotOpened;
    public LockingOutput lockStream(KeyBytes key, OutputStream target, LockContext context) throws IOException;
    public OpeningInput openStream(KeyBytes key, InputStream source, LockContext context) throws NotOpened, IOException;
    public long lockedStreamSize(long contentSize);                        // known before the first byte
    public byte[] seal(byte[] publicKey, byte[] content, SealContext context);
    public byte[] unseal(SealKeyPair pair, byte[] envelope, SealContext context) throws NotOpened;
    public SealKeyPair methodKeyPair(KeyBytes unlockKey, UUID vaultId, UUID methodId);
    public SealKeyPair newJobKeyPair();                                    // in the sandbox
    public KeyBytes resultKey(KeyBytes resultSecret, UUID jobId, int attempt);
    public KeyBytes outputKey(KeyBytes resultSecret, UUID jobId, int attempt);
    public byte[] methodListCheck(KeyBytes vaultKey, MethodList list);
    public boolean isMethodListCheck(KeyBytes vaultKey, MethodList list, byte[] check);  // constant time
    public byte[] sessionLookupId(KeyBytes sessionSecret);
    public KeyBytes sessionLockKey(KeyBytes sessionSecret);
}
```

`LockContext` and `SealContext` are sealed interfaces with one record per row of 4.2 and 4.3. So a caller cannot forget a field without a compile error. The compiler does not see two swapped fields of the same type, for example two IDs. A review of the caller must see them. `KeyBytes` is described in section 19.

The two streams of Java:

- `LockingOutput` is an `OutputStream`. `finish()` writes the last part. `close()` without `finish()` writes nothing more, closes the target and throws. So `try` after a fault of the source leaves a stream that does not open, and a forgotten end is a fault too. In this case Java never closes the Tink stream.
- `OpeningInput` is an `InputStream`. A wrong part gives `StreamNotOpened`, an `IOException` with the reason `NOT_OPENED`; a fault of the source stays its own `IOException`. After any fault it gives nothing more. `isComplete()` is true only after the last part was checked, the size was compared and a read gave the end.

---

## 6. Unlock methods

### 6.1 Fields

There are two kinds: `VAULT_CODE` and `RECOVERY_KEY`. Part 02 owns the SQL. The meaning:

| Field | Vault code | Recovery key | Readable |
|---|---|---|---|
| ID, vault ID, kind, state, epoch, times | yes | yes | yes |
| Method public key | 32 bytes, from `ENROLLED` on | same | yes |
| `sealed_vault_key` | 82 bytes, from `ENROLLED` on | same | yes, but closed |
| Label | yes | yes | no, locked |
| Key number | none | yes | no, locked |

### 6.2 Check value of the method list

The value proves that the server wrote the list, and not a person who can only write to the database.

```text
key     = HKDF(vaultKey, enc("docvault/v1/method-list", vaultId, epoch))
message = enc("docvault/v1/method-list", vaultId, epoch, count,
              for each method, sorted by methodId as unsigned bytes:
                methodId ID, kind TEXT, state TEXT, methodPublicKey BYTES, methodEpoch INT)
check   = HMAC-SHA-256(key, message)
```

- The list holds only methods in state `ENROLLED` or `ACTIVE`. An `UNTESTED` method has no key and opens nothing.
- The times and the label are not in the list. The label is locked content with its own check data.
- The value is written in the same transaction as each change of the list.
- The new value comes from one read, and this read is checked. The service makes its change on this checked list in memory, and it makes the new value from it, never from a second read. The public key of a method that stays comes only from this list. If somebody changed the table in the meantime, the table does not fit the new value, and the next use of the list finds it. Before the first vault key there is no value to check: then the list holds only the method that is enrolled now.

| When | If the value is wrong |
|---|---|
| At each unlock, and when a `DORMANT` vault opens again, after the vault key is open | The vault stays closed. No session, no new key. The user gets `method_list_damaged` |
| Before `TEST_METHOD` answers that the vault has a working method of this kind already | Check `FAILED`, `method_list_damaged`. That method can be a planted row |
| Before each new sealing and each key change | The transaction is rolled back, `method_list_damaged` |
| Before a fresh check | The check becomes `FAILED`, `method_list_damaged`. A changed public key could belong to an attacker |

Each case writes `SECURITY_ALARM` to the access log.

**Second test at the unlock:** the locked content of the vault row must open. An `ACTIVE` vault always has it: the transaction that makes the vault `ACTIVE` writes it, also when the user gave no name. If it is missing or does not open, the answer is the same as above. The reason is in section 20.1.

**Third test at the unlock: the old vault key** (16.1). It comes after both tests, with the row of the vault locked. The service reads all rows of `vault.old_vault_key` of this vault. The epochs come from the vault row, never from this table.

| A key change runs | `old_vault_key` | What happens |
|---|---|---|
| no | no row | The vault opens |
| yes | Opens with `K(n)`, epochs `n - 1` and `n` | The vault opens with both keys |
| yes | Missing, other epochs, or does not open | The vault stays closed: `method_list_damaged`. Else many records would look lost |
| no | A row is there | The vault opens without it. The row stays. Alarm `old_key_left` |

If a second row is there beside the right one, the right one is used, with the alarm `old_key_left`. If a data key has an epoch whose vault key is gone or never was, the vault opens, with one alarm `old_row_unreadable` for each unlock.

There is no automatic repair. The operator looks for the reason and restores the database from a backup (part 09, runbook R03). The locked data itself is not changed by this fault.

**After a restore of an old backup**, a removed method is in the list again. We call it an **old method**. Somebody else may know it: this can be the reason why the user replaced it. Three facts limit what the service can do:

- **The newer method does not work.** Mostly it is not in the backup: its public key and its sealed vault key are gone, and no one can add them from outside. If the backup was made in the middle of the replacement, the newer one is there as `ENROLLED`. It opens nothing either (6.3, rule 3), and only an open vault can end its replacement.
- **Only an open vault can delete a method for good.** The check value of the list needs the vault key, and so does a key change. The row must stay until then, else each unlock gives `method_list_damaged`.
- **So the old method can be the only one that still opens the papers.** Who refuses it in each case can lock a person out for ever. Who permits it in each case gives the vault back to somebody who knows the old code.

**The rule.** The delete list gives each old method an open deletion task `UNLOCK_METHOD` (part 02, section 14.3). With it, the service decides at each check:

1. **An `ACTIVE` old method is refused while the vault has another `ACTIVE` method that is no old one.** The answer is `unlock_failed`, as in section 8.3, step 5. It holds for the unlock and for each fresh check.
2. **When each `ACTIVE` method of the vault is an old one, all of them work**, and the person gets a word about it: `OLD_METHOD_USED` in the access log at each unlock, with its words in German and English in the log file of the export, and `afterRestore: "PERMITTED"` at the method in `GET /api/vault` (part 03, section 9).
3. An old method that is not `ACTIVE` is refused in each case. It can only end a replacement, and that needs an open vault, so nobody is locked out.
4. **A refusal deletes nothing.** The row and its sealed vault key stay, so a refusal can be taken back. This is what the operator does for a person who does not have the other method any more: `deploy/ops/permit-old-methods.sql` makes each `ACTIVE` method of this one vault an old one, and then rule 2 holds (runbook R05, section 8). With `back=yes` the script takes this back. A method that the person never replaced counts as an old one too then, so the words of rule 2 say "counts as an old one" and not "you had replaced it".
5. The task ends only with the row: when a key change removes the method (16.1, step 10), or with the deletion of the account. It can wait for months, so neither the start nor the ready path waits for it, and no alarm comes for its age.

| Case after the restore | What happens |
|---|---|
| The vault code was replaced | The old code is refused. The recovery key opens the vault |
| The recovery key was replaced | The old key is refused. The vault code opens the vault |
| Both were replaced | Both old ones work, with the word of rule 2. The newer ones are gone. As soon as the user has replaced one of them, rule 1 refuses the other one |
| One was replaced and the person lost the other one since then | The old one is refused, and nothing opens the vault. The papers are not lost: the operator looks who asks, and permits the old one (rule 4) |
| The backup was made in the middle of a replacement: the newer one is there as `ENROLLED` | The old one is refused while the other kind works. **Who has only the newer one cannot open the vault.** The script of rule 4 does not help, because it permits only `ACTIVE` methods. The old one or the other kind is needed. Else the owner looks for a newer backup |
| A method was removed and not replaced | This cannot happen in an `ACTIVE` vault (6.3, rule 2). An unfinished method was removed: rule 3 |
| Somebody else holds the old code | With rule 1 it opens nothing. With rule 2 this person can open the vault until the user has replaced the code, but needs the login with its second factor too, and the user sees each use in the access log |
| Somebody has the old code, the login with its second factor **and** can write into the bucket `control` | This person can turn the refusal off: with a false entry for the other method, each method is an old one after the restore, and rule 2 permits the old code. The entry works only after the yes of a person to the list (part 02, section 14.3). So after an attack the operator compares the two lists first (part 09, section 21, step 7) |
| Somebody has the old code and a copy of the old database | This copy opens, as it did before. No rule of the service changes that |

**Why not another rule:**

| Rule | Why not |
|---|---|
| Refuse it always | Who replaced both loses all papers for ever. This is the worst end of all |
| Permit it always, with a clear warning | The person who stole the code can read all papers again until the user comes, although the user has another method. This is the second option for the owner (below) |
| Permit it once, and then the user must set a new one before anything else | The first one who comes can be the thief, and then the thief sets the new one. And nobody can replace a method in an `ACTIVE` vault while the flag `key-change` is off, so the vault would stay closed |
| Delete the old method by itself at the next unlock with another one (this was planned here) | The vault has one method then, and the next loss of it is the end of the papers. Nobody can add a second one while the flag is off. The refusal gives the same protection without this danger |

**A decision for the owner (T):** rule 1 refuses and lets the operator take it back. The other option is rule 2 in each case. Rule 1 is the present state: it loses no data, and its only price is one step of the operator.

**Without the flag `key-change`** the refusal, the word and the ready path work. Only the end does not: nobody can replace a method in an `ACTIVE` vault, so an old method stays refused or permitted. Before the flag goes on, the page of the unlock methods must show `afterRestore` in German and English. Until then a person learns it from the operator, who gets the number of old methods in the log (part 09, section 21).

### 6.3 Rules

1. Max 2 rows of each kind (L09): one `ACTIVE`, and one that is not `ACTIVE` yet. The second row exists only during a replacement.
2. An `ACTIVE` vault has exactly **one `ACTIVE` vault code and one `ACTIVE` recovery key**. A method is replaced, never only removed. After a restore one or both can be old ones (6.2), until the user has replaced them.
3. Only an `ACTIVE` method can unlock or pass a fresh check for an action.
4. The user never chooses the code. The app has no field for an own password, and the server never sees the code, so it cannot check its form. The browser code of section 7 is the only maker.

### 6.4 States of a method

```mermaid
stateDiagram-v2
  [*] --> UNTESTED: POST methods
  UNTESTED --> ENROLLED: check ENROL_METHOD, vault key sealed to the new public key
  ENROLLED --> ACTIVE: check TEST_METHOD opened the same vault key
  UNTESTED --> [*]: next replacement starts, no key change
  ENROLLED --> [*]: next replacement starts, with key change
  ACTIVE --> [*]: the new method of this kind passed its test, with key change
```

A method that once had a sealed vault key can open an old copy of the database. So each removal of an `ENROLLED` or `ACTIVE` method is a key change (section 16).

---

## 7. Vault code and recovery key

### 7.1 Form

Both have the same form. The check group is different, so the browser sees which of the two the user entered.

| Item | Vault code | Recovery key |
|---|---|---|
| Secret | 20 random bytes (160 bits), made in the browser | same |
| Text | 32 characters Crockford Base32, highest bits first, 8 groups of 4, joined with `-`. Alphabet `0123456789ABCDEFGHJKMNPQRSTVWXYZ`. Then `-` and the check group: 36 characters without the `-` | same |
| Check group | 4 characters = first 20 bits of SHA-256(ASCII `docvault vault code check v1` + the 20 bytes) | 4 characters = first 20 bits of SHA-256(ASCII `docvault recovery check v1` + the 20 bytes) |
| Key number | None | `INT`, 1 for the first recovery key of the vault, then +1. Printed, and stored in the locked content when the key is made, also without a label. It stays when the label changes. No paper of an `UNTESTED` key exists, so the key that replaces it takes its stored number. A key that was `ENROLLED` counts also when it is gone, because its paper can exist. So the vault row keeps the highest number so far in `last_key_number`. This column says only how many recovery keys there were. It never goes down. A recovery key without a stored number, because the vault was closed when it was made, has number 1. If a damaged content is written again, the true number is not known. The newest key has the highest number so far, so the service takes `last_key_number`, or one less for an `ACTIVE` key with an unfinished one beside it. This is wrong only if a newer key was made and removed again. Then another paper can have the same number, and the creation day, printed and on the page, says which paper it is. A recovery key with a damaged content can be replaced without the repair: its number is not known, so the new key takes `last_key_number` + 1. A restore of the database also brings back an older `last_key_number`, so after it two papers can have the same number. So a closed vault can make only the first key, or replace an `UNTESTED` key without a stored number. Else it answers `vault_locked` |
| Date | Not a part of the code. The creation day is readable in the method row | Creation day. Printed. The same day is readable in the method row |
| QR code | None | `DV1:` + 32 characters + 4 characters of the check group + `:` + key number. The last part is missing if the number is not known. No URL |
| Kept by the user | In a password app, or on paper | On paper |

Example with the test secret `00 01 02 ... 13` (never use it):

```text
Vault code     000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM
Recovery key   000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN
QR             DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1
```

The QR code is not a link on purpose. A phone camera would open a link in a browser, and the key would then be in the browser history and in server logs.

The check group finds typing mistakes. It is not sent and not stored by us. It tells nothing to a person who does not have the code or the paper.

### 7.2 Reading what the user enters

The same rules for text that a password app fills in, that is pasted, or that is typed:

1. Change to upper case. Remove spaces, also one without a width, line ends, `-` and each other dash, also the minus sign and the soft hyphen: some programs make a long one of it at a paste. Change `O` to `0`, and `I` and `L` to `1`.
2. Refuse any character outside the alphabet (also `U`). Show the number of the wrong group, not its text.
3. 36 characters: calculate the check group of both kinds. 32 characters: ask for the check group. Each other length: say how many characters are missing or too many. The recovery key has one field for each group: if the last field is not empty and 32 characters are there, a group before it is missing. Then the page says that 4 characters are missing, and does not ask for the check group.
4. Compare:

| Check group fits | Unlock page or fresh check | First run or replacement |
|---|---|---|
| The expected kind | Go on | Go on |
| The other kind | Go on with this kind | Stop: "This is your recovery key, not your vault code", or the other way round |
| None | Stop: "There is a mistake in the code" | Same |

A stop is shown in the page. No request goes to the server.

### 7.3 Handling in the browser

For both:

- The browser makes the secret only after the user pressed "Show my vault code" or "Show my recovery key".
- The text is never in the URL, the browser storage, a log, an email, React state or a request body. Only the unlock key travels.
- The test (FR-17) starts with an empty field. The app hides the text first and clears its own field. It must not fill the field itself. A password app may fill it: this proves that the user can get the code back.

Only the vault code:

- Fields and forms: section 8.1.
- A "Copy" button may put the code into the clipboard. The app cannot clear the clipboard for sure, and other apps can read it. The page says this.
- The page says: do not keep the login password, the one-time codes and the vault code all in the same password app (FR-11).

Only the recovery key:

- The input field has `autocomplete="off"` and no `name`. The page says: do not take a photo, do not save the page as a file.
- Print uses the print function of the browser. The app cannot see if the user printed to a file. The page says this.
- The QR scan runs in the browser. No picture is sent. Library and camera page: part 08.

---

## 8. Unlock protocol

### 8.1 Field for the vault code

A password app must be able to save the code and to fill it in. So the page uses a normal password form:

| Item | Value | Reason |
|---|---|---|
| Form | A real `<form>` with a submit button, `method="post"` | Password apps look for a form. If the script ever fails to stop the submit, `post` keeps the code out of the URL |
| Submit | The script always stops the normal submit. The script itself draws the form, so there is no form without the script | The code must never be in a request body |
| User name field | `autocomplete="username"`, read-only, visible. One fixed text: the product name (`appName` of the public settings) + ` vault`, not translated. The same at the first save, at each unlock and in a replacement. No vault ID and no user data | Password apps save a pair. The name that the user gave the vault is locked, so the unlock page cannot show it. Limit: two users of the app with the same password app get two entries with the same text, and must tell them apart by an own note |
| Code field, first save and replacement | `type="password"`, `autocomplete="new-password"` | The password app offers to save |
| Code field, unlock, test and fresh check | `type="password"`, `autocomplete="current-password"` | The password app offers to fill |
| Other attributes of the code field | `spellcheck="false"`, `autocapitalize="characters"`, no `maxlength`, no `name` | No text goes to a spelling service. The code may have `-` or not. A password app can send a form without any script (`form.submit()`), and the browser then leaves out a field without a name |
| "Show" button | Changes the type to `text` and back. It changes back before the submit. Not at the first save and in a replacement: the page shows the new code above the field | For typing from paper |
| Paste | Permitted | Not each password app can fill |

- The page says once, beside the field: "Let your password app fill in the code. If it does not offer the code, check the address of this page first." A password app fills only on the host that it knows. This is the best wall against a false website, and pasting by hand goes around it.
- The code is saved for the exact host of `docvault.public-origin`. No other page of ours uses this host.
- After the submit, the script reads the field once, clears it, checks the text (7.2) and derives the key (8.5). It clears the field also when the text has a mistake.

Proven on 23.12.2026: a password app filled in a code of this form on a computer and on a phone, and pasting by hand worked on the phone. The code field of that page had a `name`. Java and three browser engines make the same keys (spike 1, [record](../spikes/spike-1-vault-code.md)). Not verified: other password apps, Firefox, Android, a code field without a `name`, the key derivation on a real phone, and this user name text.

### 8.2 Sequence

```mermaid
sequenceDiagram
  participant U as User or password app
  participant B as Browser (session folder)
  participant V as vault-service
  participant D as PostgreSQL
  U->>B: Vault code or recovery key
  B->>B: Rules of 7.2: check group and kind
  B->>V: POST /api/vault/checks (purpose UNLOCK, kind)
  V->>D: Store check: STARTED, method ID, sub, sid, end time
  V-->>B: checkId, vaultId, methodId
  B->>B: Unlock key = HKDF(secret). Overwrite the secret
  B->>V: PUT /checks/{checkId}/unlock-key (raw, 32 bytes)
  B->>B: Overwrite the unlock key
  V->>V: Make the key pair, compare with the stored public key, open the vault key
  V->>V: Verify the check value of the method list
  V->>D: One transaction: check USED, new vault_session, access log
  V->>V: Put the vault key into OpenVaults, load the index
  V-->>B: 200, Set-Cookie __Host-docvault
```

Both kinds use the same steps. With the recovery key, the access log gets `RECOVERY_KEY_USED` and `VAULT_UNLOCKED`, and the UI then offers a new vault code and a new recovery key (FR-14).

The answer of the unlock does not wait for the index (part 05, 14.5). L63 counts both.

### 8.3 Checks on the unlock key

The server does these steps in this order:

| Step | Check | Else |
|---|---|---|
| 1 | The check exists and belongs to this `sub` and `sid` | `not_found` |
| 2 | It is not too old | `check_expired` |
| 3 | Its state is `STARTED` | `state_conflict` |
| 4 | Content type and length (8.4) | `media_type_refused`, `malformed_request`. The check stays `STARTED` |
| 5 | The method of the check still exists, has the right state for the purpose, and is no old method that is refused (6.2) | Check `FAILED`, `unlock_failed` |
| 6 | Not for `ENROL_METHOD`: the public key made from the unlock key is equal to the stored one, and `sealed_vault_key` opens | Check `FAILED`, `unlock_failed`; for `TEST_METHOD`: `method_test_failed` |
| 7 | The check value of the method list is right (6.2). Only the first `ENROL_METHOD` in `SETUP` has none yet | Check `FAILED`, `method_list_damaged` |
| 8 | If the vault is open in memory, also for another browser: the opened vault key is equal to the one there, compared in constant time | Check `FAILED`, `method_list_damaged` |

After step 3, a check whose purpose needs an open vault (section 14) gives `vault_locked` if the vault is not open in this browser. The same holds at the start of the check. The check stays `STARTED`. Also after step 3, a `TEST_METHOD` that would end a replacement while another key change runs gives `key_change_running`, and the check stays `STARTED`.

The log gets only the step number. For the right state in step 5: `ENROL_METHOD` needs `UNTESTED`, `TEST_METHOD` needs `ENROLLED`, all others need `ACTIVE`.

### 8.4 The unlock key request

| Rule | Value |
|---|---|
| Content type | `application/octet-stream`. Else `media_type_refused` |
| Length | Exactly 32 bytes. Else `malformed_request` |
| Method | Fixed when the check starts: the `ACTIVE` method of the named kind, or the method named in the check for `ENROL_METHOD` and `TEST_METHOD` |
| Order of the work for `UNLOCK` | Two transactions. The first one does the steps 1 to 8 and stores a wrong key. The second one writes the session: it does the steps 1 to 5 again, sets the check to `USED` and writes the access log. If it fails, the check stays `STARTED`. So one check gives one session, also when its key comes twice at the same time |
| Order of the work for `ENROL_METHOD` | In an open vault: one transaction. For the first method of a vault: two transactions, as for `UNLOCK`. The second one makes the key pair, seals the new vault key and writes the check value together with the session. If the vault row has a check value but no method has a key, somebody removed a method: `method_list_damaged`, and the vault gets no new key |
| Login older than `docvault.session.login-max` | `login_required`. The check stays `STARTED` |
| Wrong key | Check `FAILED`, `unlock_failed`, +1 for L08. For the purpose `UNLOCK` also `VAULT_UNLOCK_FAILED` in the access log. A new try needs a new check |
| L08 | Number of rows `FAILED` in `unlock_check` for this `sub` whose `ended_at` is in the last 10 minutes. At 10: `too_many_requests` with `Retry-After`, already at the start of a new check. The sweep keeps ended checks long enough (part 02). `POST /api/vault` with `restart: true` deletes the vault and its checks, so the count starts again at 0. This is right: all keys are gone too, and nothing is left to guess. The service locks the vault row at each start of a check and at each unlock key, so the requests of one user go one after the other: two tries at the same time cannot go over the limit, and a check takes only one key. This is no protection against guessing, because 160 random bits cannot be guessed. It stops noise, and the alarm of NFR-66 sees it |
| No memory left (L60, L61) | `vault_capacity_reached`, before a session row is written. The check becomes `USED` |

### 8.5 Derivation in the browser

Only the UI folder `session` holds this code. It uses WebCrypto and no library.

```ts
interface UnlockKeyInput {
  vaultId: Uint8Array;        // 16 bytes
  kind: 'VAULT_CODE' | 'RECOVERY_KEY';
}

async function deriveUnlockKey(secret: Uint8Array<ArrayBuffer>, input: UnlockKeyInput): Promise<Uint8Array<ArrayBuffer>> {
  try {
    const info = encodeFields('docvault/v1/unlock-key', input.vaultId, utf8(input.kind));
    const key = await crypto.subtle.importKey('raw', secret, 'HKDF', false, ['deriveBits']);
    const params = { name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info };
    return new Uint8Array(await crypto.subtle.deriveBits(params, key, 256));
  } finally {
    secret.fill(0);
  }
}
```

`secret` holds the 20 bytes, never the text. The unlock key goes only into the body of the `PUT` and is then overwritten. The code, the 20 bytes and the unlock key never go into React state, a query cache, an error object or the console. The code field is an uncontrolled field. JavaScript cannot erase the text of a field or the copies that the browser made.

The unlock key of a method is the same at each use. Who sees it once can use it, together with the login, until the method is replaced. So it gets the same care as the code.

---

## 9. First run

Order of the pages: part 08 (P02). Order of the calls:

| Step | Who | Call or action | State after it |
|---|---|---|---|
| 1 | UI | Privacy notice. Check that WebCrypto exists | `NO_VAULT` |
| 2 | UI | POST `/api/vault` | `SETUP`, no vault key. `epoch` is already 1, the number of the first key |
| 3 | User, UI | "Show my vault code": POST `/api/vault/methods` (vault code), make the 20 bytes, show the code | Vault code `UNTESTED` |
| 4 | User | Save the code in a password app or on paper, then "I saved it". Check `ENROL_METHOD` | Vault key made (epoch 1), vault code `ENROLLED`, vault session starts |
| 5 | User | The app hides the code and shows an empty field. The password app fills it, or the user enters it. Check `TEST_METHOD` | Vault code `ACTIVE` |
| 6 | User, UI | "Show my recovery key": POST `/api/vault/methods` (recovery key), make the 20 bytes, check `ENROL_METHOD` | Recovery key `ENROLLED` |
| 7 | User | Print. Type or scan it. Check `TEST_METHOD` | Recovery key `ACTIVE`, vault `ACTIVE`, in one transaction |
| 8 | UI | Warning of FR-05 with a tick box, then the home page | `OPEN` |

**The step `ENROL_METHOD`** in one transaction: make the key pair from the unlock key; in `SETUP` without a check value of the method list, make the vault key for epoch 1; if a vault key exists, the vault must be open in this browser, and the check value must be right; seal the vault key to the new public key; set `ENROLLED`; write the new check value; set the check to `USED`; if it was the first method, create the vault session. The browser sends the label of the vault code after this step, because before it no key exists that can lock the label.

**The step `TEST_METHOD`** needs an open vault. In one transaction: open `sealed_vault_key` of this method and compare the result with the vault key in memory in constant time. Then set `ACTIVE`, write the new check value, and if the vault code and the recovery key are now both `ACTIVE`, set the vault to `ACTIVE` and write its locked content if it is missing. In a replacement, the same transaction is step 1 of the key change (section 15). A wrong key gives `method_test_failed`; the method stays `ENROLLED`, and the user can try again.

### 9.1 Stop and continue

| The user stops after step | What exists | What happens next time |
|---|---|---|
| 2 | Empty vault | Continue with step 3 |
| 3 | Vault code `UNTESTED` | Start again (below), then step 3 |
| 4, session still open | Vault code `ENROLLED` | Step 5. If the user did not save the code: start again (below), then step 3 |
| 4, session ended | Vault code `ENROLLED`, vault closed | Start again (below), then step 3 |
| 5 | Vault code `ACTIVE` | Unlock with the vault code, then step 6 |
| 6 | Recovery key `ENROLLED`, but the 20 bytes are gone from the browser | Unlock with the vault code. The app makes a **new** recovery key with `replaces`. POST `/api/vault/methods` first removes the old one with a key change, because an old printout could exist. So the call needs the open vault and the check `REPLACE_RECOVERY_KEY` (16.1): the user enters the vault code once more. The change ends at once, because the vault has no data |
| 7, lost answer | Both `ACTIVE` | `/api/me` says `LOCKED` or `OPEN` |

**Start again:** only an `ACTIVE` method can unlock. A user in `SETUP` without a tested vault code, or who lost it, cannot open the vault. No data can exist in `SETUP`. So POST `/api/vault` with the field `restart: true` ends the sessions, deletes the vault in `SETUP` and makes a new one with a new vault ID. All this is one transaction, and the vault leaves the memory after it. This also holds when the vault code is `ACTIVE` already, because the user can lose it before the recovery key is tested. A test that ends the set-up at the same moment wins or finds no vault. Without the field, or in another state, the answer is `vault_exists`. The UI says to keep a code that was saved before until a new one has passed its test. Only then it says that the user can delete the older one (08, page P02). The user name text is the same (8.1), so many password apps offer to overwrite the old entry. Here this does no harm: in the set-up, each new code comes after “start again”, and this has already deleted the vault of the old code. A new code for an `ACTIVE` vault is another case (section 15).

---

## 10. Vault session

### 10.1 Cookie

```http
Set-Cookie: __Host-docvault=<43 characters>; Path=/; Secure; HttpOnly; SameSite=Strict
```

- Value: 32 random bytes, base64url without padding. No `Domain`, no `Max-Age`: the browser drops it at its end.
- The server reads the cookie as text. This text stays in the heap until the memory is used again. This is accepted (section 19).
- `SameSite=Strict`: after the return from Keycloak, the first page load has no vault cookie. This is no problem, because the page is static and all `/api` calls come from the page itself.
- A lock answers with the same cookie, empty, and `Max-Age=0`. So does each logout, also without a login or without Keycloak (12.1).

### 10.2 Row

Table `session.vault_session`, `UNLOGGED`, own schema, not in dumps (NFR-54). Meaning of the fields; SQL in part 02:

| Field | Content |
|---|---|
| Lookup ID | HKDF of the session secret, 32 bytes. Primary key |
| `VaultSessionId` | Public ID for the list of FR-15 |
| `sub`, `sid`, vault ID, epoch | Bindings |
| Created, idle end, total end | Database clock. Only the total end is cut to whole milliseconds (10.3) |
| Device type | `DESKTOP`, `PHONE`, `TABLET`, `OTHER`, from the user agent. The user agent itself is not stored. It is only a help in the list: a browser can send any text, and a new iPad says that it is a Mac |
| `locked_vault_key` | Vault key, locked with the session lock key |

A thief of the table gets no cookie value and no key: the lookup ID and the lock key come from the secret in two different ways.

### 10.3 Times

```text
total_ends_at = min(now + L02, login time + docvault.session.login-max)
idle_ends_at  = min(now + L01, total_ends_at)
valid         = now < idle_ends_at          (now = clock of the database)
```

- `docvault.session.login-max` must be equal to the maximum session time of the Keycloak realm. So a vault session never lasts longer than the login. The login time is the claim `auth_time`.
- **End of the login.** `GET /api/me` gives this time to the page as `loginEndsAt` ([03](03-api.md), section 9): `auth_time` of the ID token plus `docvault.session.login-max`. The service calculates it for each answer and stores it nowhere. It does not ask Keycloak. A renewal of the token keeps `auth_time`, so the time stays. A fresh login (12.2) has a new `auth_time`, so the time is a later one; a vault session that runs keeps its end, and the next unlock can use the new time. Without `auth_time` the time is in 1970: the login has ended for us. It is the latest time. The login can end before it: at a logout, after the idle time of Keycloak, or when Keycloak ends its session. Then the events of 10.5 or the next refused renewal end it, and nothing waits for `loginEndsAt`.
- `total_ends_at` is cut to whole milliseconds, because `locked_vault_key` is bound to it (section 4.3). If it is not after `now`, or the token has no `auth_time`, the login has ended for us: `login_required`, and no row is written.
- Only a request with `X-Docvault-Activity: user` moves the idle end. The UI sends it with each call that a click, a key or a drop started. A person who only reads makes no call, so the UI also sends `POST /api/vault/activity` after a key, a click, a wheel or a touch, max once per 30 s (T). The exact events are in [08](08-user-interface.md), section 4. Polling, uploads in the background and `/api/me` never send it.
- POST `/api/vault/activity` ("Stay open") has no statement of its own. The check of 10.4 moves the idle end, as for each path with state V, and the path answers with the ends that are true now. Without the header nothing moves. A session that is over gets `vault_locked`, and nothing wakes it up.
- The update skips a gain of up to 15 s (T), to save writes. So `last_active_at`, and `lastActiveAt` in the list, stops in the last 15 minutes before the total end: the idle end is then the total end, or up to 15 s before it, and cannot move any more. The vault locks at this idle end. For the person it is the total end ([08](08-user-interface.md), section 14.1), but the reason in the log can be `IDLE`. It never changes an ended row:

```sql
UPDATE session.vault_session
   SET idle_ends_at = LEAST(now() + :idle, total_ends_at), last_active_at = now()
 WHERE lookup_id = :lookup AND sub = :sub AND sid = :sid
   AND now() < idle_ends_at
   AND LEAST(now() + :idle, total_ends_at) > idle_ends_at + interval '15 seconds';
```

### 10.4 Check at each request that needs state V

1. Login is valid; take `sub` and `sid`. No `sub`: no access. No fallback to the user name.
2. The account or the vault is `CLOSING`: `account_closing`. This is step 6 of [03](03-api.md), section 2, so it comes before the cookie.
3. Cookie is missing or is not 43 base64url characters: `vault_locked`.
4. Calculate the lookup ID and read the row of this `sub` and `sid`. It is valid: go on with step 6.
5. A valid row with this lookup ID has another `sub` or `sid`: delete it, alarm `session_mismatch`, `vault_locked`. No such row: `vault_locked`. An ended row is no alarm, because a new login in the same browser is normal then. It waits for the sweep.
6. The vault is not in memory: open it again (11.3). Then read the row once more, because the session can end while its vault opens.
7. Vault state is `SETUP`: `vault_setup_incomplete`, but only for the paths of [03](03-api.md), sections 10 to 14. These are all paths with state V that do not start with `/api/vault`. Methods, checks, activity and lock must work during the first run.
8. If the request has the activity header: move the idle end.

Class `RequestSessions` does this, and only `NeedsFilter` asks it. No step looks at an ID of the path or of the body, so a locked vault answers the same for a real and a random ID. The answer names no reason. A passed check is no key: each use of the vault asks again (11.2).

Step 5 in detail. The rules of the rows show `docvault_app` only the rows of its own user, so there are two ways:

| The row has | Deleted by | Access log |
|---|---|---|
| the same `sub`, another `sid` | `docvault_app`, as this user | In the same transaction `VAULT_LOCKED` with `LOGIN_CHANGED` and `SECURITY_ALARM`, both with the `VaultSessionId` |
| another `sub` | `docvault_worker`, by lookup ID. It has this right already for the sweep and cannot read `locked_vault_key`. No role gets a new right | `SECURITY_ALARM` for the user who sent the cookie, without an ID. The other user gets no line, because nobody writes into the log of somebody else |

The technical log gets only the kind. A vault without another session then leaves the memory at once. `GET /api/me` does none of this: it needs no state V and only reads. It shows `LOCKED` for a cookie of another login. It shows `OPEN` for a `DORMANT` session with the right epoch, else the page would ask for an unlock after each restart.

### 10.5 How a session ends

| Event | Which rows | End reason |
|---|---|---|
| Idle or total end | This one | `IDLE`, `TOTAL` |
| "Lock now", `scope: THIS` | This one | `USER_LOCK` |
| "Lock everywhere", `scope: ALL` | All of the user | `USER_LOCK_ALL` |
| End one session in the list | That one | `USER_ENDED_SESSION` |
| Logout, back-channel logout | All with this `sub` and `sid` | `LOGOUT` |
| Another login with the same cookie | This one | `LOGIN_CHANGED`. In the access log only when it is the same user (10.4) |
| Key change | All others | `METHOD_REMOVED` |
| `restart: true` in `SETUP` (9.1) | All of the vault | `METHOD_REMOVED` |
| Account deletion | All of the user | `ACCOUNT_CLOSING` |
| New unlock in the same browser | The old row of this cookie | `USER_LOCK`. If the row had ended before and waits for the sweep: `IDLE` or `TOTAL`. If it is of an older login of the same user: `LOGIN_CHANGED` |
| A fault after the transaction of an unlock | The new row, whose cookie nobody has | `UNLOCK_FAILED` |
| A `DORMANT` vault fails a test when it opens again (11.3) | This one | `UNLOCK_FAILED` |

**No new session in a closing account.** A request can pass step 2 of 10.4 just before the deletion begins. So each transaction that starts a session, opens a `DORMANT` vault again (11.3) or makes a vault asks for `app_user.state` once more, after it holds the row of the vault. In `CLOSING` an unlock and a new vault get `account_closing`, and a `DORMANT` vault stays closed (`vault_locked`). The deletion locks the same row first. So a session comes before it and is ended by it, or it does not start. The step `LOCKED_OUT` gives the vault a new epoch that no vault key has. So work that passed its checks before the deletion writes no key after it, and a key in memory opens nothing any more (02, section 14.2). This other epoch is no alarm.

**The plan of an export is no session.** It lives in the memory. Of the events in this table, only "Lock everywhere", the logout of its login and the deletion of the account end it. Its other ends, for example after 4 hours (L26), are in part 05, section 18.1. `VaultLock` tells this inside of the service after the rows are gone, also after a fault, because nobody knows then if they are gone.

An end from the list writes `USER_ENDED_SESSION` also for a session of an older login of the user. This is on purpose: the person chose it, and no other login sent its cookie.

Each of these events writes `IDLE` or `TOTAL` for a row whose time was over before it came.

Start of a session, `VaultSessions.start`: the end of the old row, the new row, the used check and their log lines are one transaction. The cookie is written last. If something fails after this transaction, the new row is deleted with its line `UNLOCK_FAILED`, the vault leaves the memory if no other session is left, and the answer has no cookie.

Order of a lock:

1. Delete the row and write `VAULT_LOCKED` in one transaction. From now on, each use of the key fails.
2. If the vault has no other valid row: no new use can start; overwrite the vault key; the index save may finish with data keys that it prepared before the lock (part 05, 14.4); drop the index and these keys. Goal for all of it: 5 s (L04).
3. Jobs without a packet go to `WAITING_UNLOCK` (part 04).
4. Answer 204 and delete the cookie. The browser clears all data and tells its other tabs.

`POST /api/vault/lock` needs only the login. It answers 204 also if nothing was open. Step 1 must not wait for a running operation of the same vault. Step 2 runs in another thread. If step 1 fails, the cookie stays, so the browser can try again. `VaultLock` of the package `session` does this for all events of the table.

`THIS` ends only a row of the user who asks. The cookie of another user is deleted, and the session of this other user stays.

**The list of sessions** (class `SessionList`) needs only the login, so a person can end the session of a lost device without an unlock.

- It holds the rows of the user that have not ended, the newest one first. It never holds the lookup ID, the `sid` or a user agent. `current` is true for the row with the cookie **and** the `sid` of the request. The list only reads: a cookie of another login ends nothing here.
- The end of one session takes the order of a lock. If the row has the cookie of this browser, the answer also deletes this cookie. The vault key leaves the memory when no other session is left.
- An ID that this user does not have is `not_found`, the same for the ID of another user and for a random one. A row whose time was over and that waits for the sweep is not in the list, but its end works and writes `IDLE` or `TOTAL`.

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
| `endsAt` | Largest end of all valid sessions. Only the timer holds it |
| Lock | One read-write lock: uses take the read side; key change and drop take the write side |

Only `OpenVault` holds a vault key. Other code gets the object for one piece of work and asks for actions. No method gives the vault key out:

```java
public final class OpenVaults {
    public Set<VaultId> openNow();
    public <T> T withVault(VaultId id, VaultWork<T> work) throws Refusal;                        // background work
    public <T> T withVault(VaultId id, SessionName session, VaultWork<T> work) throws Refusal;   // a request
}

public interface VaultWork<T> {
    T in(Tx tx, VaultRef ref, OpenVault vault);
}

public final class OpenVault {
    public void requireUse();                                              // refuses a thread in no use
    public KeyBytes openDataKey(LockedDataKey row);
    public byte[] lockDataKey(DataKeyName name, KeyBytes dataKey);         // current epoch
    public LockedKey lockResultSecret(JobId job, KeyBytes secret);
    public JobKeys jobKeys(JobId job, int attempt, LockedKey resultSecret);   // result key, output key
}
```

An architecture test (T-ARC-39) refuses a field of type `OpenVault` outside the package `session`. The object also refuses a thread that is in no use of it. The last two methods come with the job tables. For `withVault` without a session, any valid session of the vault is enough, so it is only for background work and never for a path. A second architecture test (T-ARC-41) permits it only to the classes in its list. The list is empty now. A new name in it needs a security review first. Background work that must not wait for a lock uses `BackgroundUse.tryUse`: it gives nothing while the vault gets a new key or closes, and any valid session permits it too. Only `KeyChangeRun` has this class (same rule). The same rule permits the inner method `inUse`, which asks for no session, only to `KeyExchange` and `BackgroundUse`, which ask themselves. The events `VaultOpened` and `VaultClosed` tell the job engine and the search (parts 04, 05).

The search index is not in this object, because the package `session` knows no other feature. `docvault.service.search.VaultIndexes` holds one index per open vault, from `VaultOpened` to `VaultClosed` (part 05, section 14.1). It gives an index only for an `OpenVault` and only to a thread that uses it. The data keys that part 05, section 14.4 prepares for the save at the lock are with the index too.

Rules for the 8 places:

- A vault that opens or closes still has its place, because its key is in memory. So a ninth vault gets `vault_capacity_reached` also while another one is dropped.
- The place is taken before the session row is written. When the vault is open already, only the row is written.
- An unlock of the same vault during its drop waits for the end of the drop, max 5 s (L04), then `service_unavailable`.
- `VaultClosed` comes after the key is overwritten, and the place is free after its observers. So the two events of one vault never change their order. An observer of `VaultOpened` that fails drops the vault again.
- When the vault is in the list, its sessions are read once more. So a lock that comes during an unlock leaves no key in memory: it finds the vault in the list, or this second look finds no session and drops the vault.

### 11.2 Rule for each use

Each use runs in one transaction that sets the user (`docvault.sub`, part 02). It does this:

1. Take the read side of the lock, before the transaction starts. So a use that waits holds no connection.
2. Read in one statement: is there a valid session row for this vault and this `sub`? For a request: the row of this cookie. For background work: any row.
3. No: answer `vault_locked`. If the vault has no valid row at all, also start the drop. A request without its row does not close the vault for the other sessions of the user.
4. Read `vault.epoch`. If it is not the epoch in memory: drop the vault from memory and answer `vault_locked`. The next request opens it again with the right key.
5. Do the work. Data keys are locked at the **end** of a write, in the same transaction as the record, never before a long stream. So a new data key always has the current epoch.

The order of steps 2 and 4 does not matter, because a key change holds the write side. A use that has passed the check may end its transaction, also when the session ends in the meantime. The key is overwritten after it.

A timer per open vault drops it when its last session ends. It measures the time left by the clock of the database and asks again at the end, because a session can last longer by then. Without an answer of the database it drops the vault: the rows stay, and the next request opens it again (11.3). `SessionSweep` (every 30 s) is the second line: it deletes ended rows, each with its line in the access log, and drops vaults without a valid row. The worker role finds the users. It cannot write into an access log, so each delete runs as the user of the row.

### 11.3 After a restart

The memory is empty, and the rows stay: state `DORMANT`. The next request with the cookie opens the vault again. This is a request with state V, or one that looks for an open vault without needing it, for example `GET /api/vault`:

1. Do the checks of 10.4.
2. Lock the row of the vault, so that no change of the methods or of the key runs between the reads. Then make the session lock key from the cookie and open `locked_vault_key`. If the epoch is older than that of the vault: delete the row, `vault_locked`. A key change is a normal reason, so there is no alarm. If the row was read and its key does not open: delete the row, write `SECURITY_ALARM` (kind `session_row_damaged`), `vault_locked`. Then somebody changed the row. The answer names no reason. The row goes with its alarm, so there is one alarm for a row, and not for each request. A session that has ended, or that a lock deletes between two reads, gives no alarm. The vault ID and the epoch in the row must be those of the vault, and the key is bound to the values of the session row. So a changed vault ID or epoch gives the same alarm.
3. Do both tests of 6.2. If one fails: delete the row, write `SECURITY_ALARM`, and this one answer is `method_list_damaged`. Only the person with the login and the cookie of this session gets it. The deleted row and the alarm are committed before the answer. The next request gets `vault_locked`, and the next unlock runs the same tests and gives `method_list_damaged` again (6.2).
4. If a key change is not finished: open the old vault key. This is the third test of 6.2, with the same result as step 3 if it fails.
5. Put the vault into `OpenVaults` and load the index. Two requests at the same time do this once. Both end times stay as they are in the row.

Known limit of the alarms in steps 2 and 3: if the service stops between the commit and the answer, the log of the service has no line of the alarm. The access log always has it.

Before both tests are passed, the key is used for nothing else. Without a place (L61) the answer is `vault_capacity_reached`, and without the lock of the instance (11.4) it is `service_unavailable`. The session is right in both cases, so its row stays for the next try. Class `DormantSessions` of the package `session` does all this.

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
| `authentication.nonce-required` | `true` | Only the first token of a login has the nonce. The rule of 12.2 needs it |
| `authentication.cookie-path` | `/api` | |
| `authentication.redirect-path` | `/api/auth/callback` | Must be inside the cookie path |
| `authentication.java-script-auto-redirect` | `false` | `fetch` gets 499 and not a redirect |
| `authentication.cookie-same-site` | `lax` (default) | The return from Keycloak comes from another site |
| `authentication.cookie-force-secure` | `true` | |
| `authentication.forward-params` | `prompt`, `ui_locales` | For the fresh login of 12.2, and for the language of the pages of Keycloak (12.1) |
| `authentication.session-age-extension` | `60M` (T) | The login cookie lives as long as the idle time of Keycloak. Else it ends with the ID token, and nothing can be renewed |
| `roles.source` | `accesstoken` | Else the login has no roles |
| `token.refresh-expired` | `true` | Else the page loads again every few minutes |
| `token.refresh-token-time-skew` | not set | With `roles.source` = `accesstoken`, Quarkus has no identity in this time before the end of a token: a logout fails with 500, and a login does not work without Keycloak (T-SES-11) |
| `token.refresh-token-cache-time-to-live` | `10S` (T) | Keycloak takes a refresh token once. Requests that come at the same time share the answer |
| `logout.path`, `logout.post-logout-path` | `/api/auth/logout`, `/` | |
| `logout.backchannel.path` | `/api/auth/backchannel-logout` | |
| `logout.backchannel.token-cache-size` | 1,000 (T) | Default is 10. Too small if many logouts come at once |

The address of the realm, the CA of Keycloak and the file with the secret of the client are in `docvault.login.*` and have no default. The secret has at least 32 characters, because Quarkus makes the key of the cookie from it; else the service does not start. If Keycloak does not answer at the start, the service starts and tries again at the next login. If it does not answer later, a login works until its token ends. Then each request that needs the login gets 503 `login_service_unavailable`. The login cookie stays, so the person is still logged in when Keycloak is back. Only a refusal of Keycloak ends the login.

The login, its callback and the logout do not show this 503 as JSON to a person. Before the service sends a browser to Keycloak, it asks Keycloak with a limit of 2 seconds. When Quarkus itself connects to Keycloak, for example to change a code into tokens, the TLS handshake has a limit of 10 seconds (`quarkus.tls.login.handshake-timeout`, T). All who come while this question is open share it. If GET `/api/auth/login` or GET `/api/auth/callback` gets no answer of Keycloak, the browser goes to `/welcome`. A script (`X-Requested-With: JavaScript`) still gets the 503. The address holds no reason, because a foreign link could set one. The service remembers the fault for all people: `GET /api/me` without a login then answers 503 `login_service_unavailable`, for 5 seconds without a question and after that until Keycloak answers again. So the welcome page (P01) shows the reason, and "Try again" is true.

**No request to Keycloak uses a connection of before.** Each request of Quarkus has the header `Connection: close` (class `LoginConnections`), and our own question does the same. A server may close a connection that waits, also in the moment in which the next request is on its way. That request gets no answer. Quarkus then loses the cause and does not try again, so a person with the right password and the right code landed on the start page without a login (artyomsv/scrivener#1475), and a renewal was 503 for the person whose login it was. As after each fault, the people who had no login, or who started or ended one, got this reason too for some seconds. The price is one TLS handshake per login and per renewal. Quarkus has no setting for it. If a new connection ends before the answer too, this is no answer of Keycloak: the browser goes to `/welcome` with the reason, as above.

**A login that ends at the callback without a login has a line in the log:** `login_refused` with the reason (09, section 16.2).

The runner uses a separate bearer login on the internal port (part 04). Tokens stay in the encrypted login cookie of Quarkus. No table holds them.

**Identity.** `CurrentUser` (request scope, package `account`) reads `sub`, `sid` and `auth_time` from the ID token through the public interface `JsonWebToken`. A missing `sub` or `sid` means: not logged in, on each path. The login check of the package `web` and `CurrentUser` ask the same record `Login`. A missing `auth_time` counts as a very old login. The user name is only shown, never used as a key.

### 12.1 Login and logout

- GET `/api/auth/login` needs a login, so Quarkus sends the browser to Keycloak and back. Then it answers with a redirect to `/`. It takes no target address from the request. The query is empty, `prompt=login`, `ui_locales=de`, `ui_locales=en`, or `prompt=login&ui_locales=…` with one of these two languages, in this order. Each other query is 400 `malformed_request`. The UI always names its language, so the pages of Keycloak have the language of the app and not the one of the browser.
- GET `/api/auth/callback`: Quarkus changes the code into tokens and opens the same path again without a query. Then our code redirects to `/`. An old callback, or a code that Keycloak refuses, also ends with a redirect to `/`, without a login. If Keycloak does not answer: `/welcome` (section 12).
- GET `/api/auth/logout`: before Quarkus acts, a filter refuses `Sec-Fetch-Site: cross-site` with `origin_refused`. Then: delete the vault cookie, end all vault sessions with this `sub` and `sid`, log `LOGOUT`, end the Keycloak session. Quarkus does the last step, so our code observes its event: class `Logout` in the package `account` tells it as `LoginEnded`. The answer waits until the vault sessions have ended, max 5 seconds (L04). After a fault there the logout goes on, the log gets `session_end_failed`, and the rows stay until their idle end. Without a login: redirect to `/`. If Keycloak does not answer, all this happens on our side too, and the browser goes to `/welcome` (section 12). The login at Keycloak can then stay open, and P01 says so. If the service has not reached Keycloak since its start, it cannot check the login cookie: it deletes the cookie, but knows no person, so it ends no vault session and writes no `LOGOUT`. A row of `session.vault_session` survives a restart, so it stays `DORMANT` (11.3) until its idle end. Nobody can open it: its cookie is deleted, and the key is no longer in memory.
- POST `/api/auth/backchannel-logout`: Quarkus checks the signature. Our observer of the event `OIDC_BACKCHANNEL_LOGOUT_INITIATED` ends the vault sessions. Quarkus itself clears the login cookie only at the next request of the browser, so we must not wait for the event `..._COMPLETED`. If the first event gives no `sid` (not verified), we end all vault sessions of the `sub`.
- `GET /api/me` has no side effect on any session.

### 12.2 Fresh login

Only for account deletion without an unlock (FR-16, L06). The rule: `now - auth_time <= 5 min`. The clock of Keycloak can be ahead, so an `auth_time` up to 1 minute in the future is fresh too, and a later one is not. The person must also have typed the password for exactly this token: the ID token has the claim `nonce`, so it comes from a login and not from a renewal, and `acr` is `1`, so the cookie of Keycloak was not enough. Else `fresh_login_required`. Class `FreshLogins` of the package `account` has this rule.

The UI then opens GET `/api/auth/login?prompt=login&ui_locales=…` with its language. If the login is not fresh by this rule, the service ends the local login with `OidcSession.logout()` and redirects to the same path with the same query. Now there is no login, so Quarkus sends the browser to Keycloak and passes both parameters. After the return, `auth_time` is fresh and the service redirects to `/`. The browser comes back to the callback and not to this path, so there is no loop, also when Keycloak would give an old `auth_time` again. A login that is still fresh goes to `/` at once.

Two rules protect the login. A request with `prompt=login` and `Sec-Fetch-Site: cross-site` is `origin_refused`, because it ends the local login as a logout does. If Keycloak does not answer, the local login stays and the browser goes to `/welcome` (section 12).

Keycloak 26.8 sets a new `auth_time` and keeps the `sid` (T-SES-11). Keycloak keeps `auth_time` in its own session, and not per browser. If somebody has an older copy of the login cookie, a fresh login of the person gives this copy the new `auth_time` too, as soon as its token is renewed. So the time alone is not enough. Quarkus sends a new `nonce` with each login and compares it with the first ID token. Keycloak gives a renewed ID token no `nonce`, so the copy is never fresh (T-SES-11). A login of the person whose token was renewed is not fresh either, and the page asks for one more. In production this is rare, because a token lives as long as a login is fresh (5 minutes). Keycloak 26.8 keeps the `nonce` in a renewed ID token only for the scope `offline_access`. T-ARC-19 permits only the scopes `acr`, `basic`, `profile` and `roles` for `docvault-web`. The mapper "Nonce backwards compatible" changes nothing here: it also finds no `nonce` at a renewal.

A copy of the cookie of **Keycloak itself** is a login at Keycloak. After the person has logged in again, its holder can start a normal login at the app without a password, and gets a first token with a `nonce` and the new `auth_time`. But Keycloak gives `acr` = `0` to a login that its own cookie permits, and `1` only after the password. So this login is not fresh (T-SES-11). T-ARC-19 refuses two settings of the realm that would change this meaning of `1`: `acr.loa.map`, and the login with a passkey in place of the password. When the login passkey comes (part 09, section 11.2), this rule must be looked at again. The service cannot use `prompt` or `max_age` for this check, because they are in the address that the browser of the holder opens. If the person comes back to the app without a password, that login is not fresh either, and the page asks for one more.

Known limit: Keycloak calculates `acr` and `auth_time` when it changes the code into tokens, from its session. So the holder of the cookie of Keycloak could get a code just before the person logs in again and use it just after. This comes from the sources of Keycloak and **is not tested**. The holder could then plan an account deletion. A copy of the login cookie of **the app** can do the same, if somebody takes it within 5 minutes after the person typed the password: until its token is renewed, it is the same login as the one of the person. In both cases the deletion waits 7 days (L07). The person can cancel it, but only if they open the app within these 7 days. A cancel needs only a normal login, no fresh one and no unlock: the vault is locked, and the person can have lost each key. The copy never opens a vault, because that needs the vault cookie or an unlock. But a planned deletion also ends all vault sessions, and most paths answer `account_closing` until the person cancels. This is a question for the external review.

With the same `sid` the vault session goes on. If the `sid` changes, the next request with the vault cookie ends it with `LOGIN_CHANGED` (10.4), which is safe.

---

## 13. Request rules (CSRF)

One filter in the package `web`, before any body is read. It covers POST, PUT, PATCH and DELETE under `/api`. Only `/api/auth/backchannel-logout` is free, because Keycloak sends it and it carries a signed token.

| Step | Rule | Else |
|---|---|---|
| 1 | Header `X-Docvault-Request` is exactly `1` | `origin_refused` |
| 2 | If `Origin` is there: it is exactly `docvault.public-origin` | `origin_refused` |
| 3 | If `Origin` is missing: `Sec-Fetch-Site` is `same-origin` | `origin_refused` |

- There are no CORS headers. So another site cannot send the own header: its preflight request fails.
- `Origin: null` is refused. A header that a step reads may come only once.
- A refused request over HTTP/1.1 ends its connection. Else the service would read the rest of the body, only to drop it. The same is true for a body over its limit (`file_too_large`).
- **The end of this connection comes 2 seconds after the answer (T), or earlier when the caller ends it.** While more of the body waits to be read, the service does not see that the caller has gone, and the 2 seconds go to their end. The answer has `Connection: close`, and from then on the service reads only what is on its way: max 8 parts of the body, and what the system holds in its own buffers. A connection that is closed at once with unread bytes is cut, and a cut can destroy the answer before `web` has read it. Then `web` answers 502 in place of the reason. Measured with bodies of 1.1, 5 and 50 MB, 27.12.2026: when the service closed at once, 353 of 1,200 answers were lost ([job](https://github.com/artyomsv/scrivener/actions/runs/52115170910/job/161146990553)), and with the 2 seconds none of 1,200 ([job](https://github.com/artyomsv/scrivener/actions/runs/52108717104/job/161127020985)). 2 seconds are much more than the answer needs inside of one installation, so a slow server has room.
- **At most 200 connections wait for this end at the same time (L86), on both ports together.** One more is closed at once, and then its caller can get 502 in place of the reason. A connection counts until it is closed: by the time, by the caller, or by a stop of the service, which ends all of them at once. A waiting connection holds no thread. It holds its request: the headers with the login cookie, and the parts of the body that are not read. Measured with 200 waiting connections and bodies of 5 MB, 01.01.2027: 54 MB of memory, with the callers of the test in the same process ([job](https://github.com/artyomsv/scrivener/actions/runs/53052581641/job/164278266359)). The test permits 128 MiB.
- This limit is needed, because nothing before it stops a flood of such requests. Without a login, a caller reaches these refusals on the open paths, for which `web` has a request rate (03, section 7.3), and on the paths under `/api/auth/`, for which `web` has none: a logout or a fresh login from another site is refused before the login check. A request with a login and a wrong origin is refused before the request rate of the user. The connections of `web` are no limit either: `web` lets its connection go when it has the answer, and the service does not see this behind the unread bytes.
- The answer said `Connection: close`, so a next request on the same connection is not run and gets no answer. The caller sends it again on a new connection.
- 401, 422 and 429 do not end the connection. The service reads the rest of their body and drops it, so no unread bytes cut the answer.
- GET has no effect, except the logout, the fresh login of 12.2, the log line and the idle time (README 8.8). A test lists all GET endpoints in a file. A new one needs a change of this file in the review.
- The start check refuses to start if `docvault.public-origin` is not `https`, or if forwarded headers are trusted from an empty or a `/0` address range.

---

## 14. Fresh check

FR-18. A fresh check proves that the user can enter the vault code or the recovery key **now**, for **one** action. A stolen cookie is not enough.

```mermaid
stateDiagram-v2
  [*] --> STARTED: POST checks
  STARTED --> PASSED: the unlock key opened the vault key
  PASSED --> USED: the action, or the unlock itself
  STARTED --> FAILED
  STARTED --> EXPIRED
  PASSED --> EXPIRED
```

For `UNLOCK`, `ENROL_METHOD` and `TEST_METHOD`, the check passes and is used in the same transaction, so no request sees `PASSED`. The first `ENROL_METHOD` of a method has nothing to open yet; it passes when the new sealing is stored.

| Purpose | Used by | Vault must be open |
|---|---|---|
| `UNLOCK` | PUT `.../unlock-key` | no |
| `ENROL_METHOD`, `TEST_METHOD` | PUT `.../unlock-key` | yes, except the first `ENROL_METHOD` in `SETUP` |
| `REPLACE_VAULT_CODE` | POST `/api/vault/methods` with kind `VAULT_CODE` | yes |
| `REPLACE_RECOVERY_KEY` | POST `/api/vault/methods` with kind `RECOVERY_KEY` | yes |
| `LOST_METHOD` | POST `/api/vault/key-change` | yes |
| `EXPORT` | POST `/api/exports` | yes |
| `GIVE_CONSENT` | POST `/api/consents` | yes |
| `DELETE_ACCOUNT` | POST `/api/account/deletion` | yes |
| `INVITE_MEMBER` (later) | Invitation of a partner (FR-07) | yes |

Each purpose needs the unlock key, sent with PUT `.../unlock-key`. For an action, the user can use the vault code or the recovery key.

Rules:

1. Time: `STARTED` lasts 2 minutes (L05). When the check becomes `PASSED`, a new time of 2 minutes starts. The UI starts the check only after the user entered the code, so the time for finding the code does not count.
2. The action sends the ID in `X-Docvault-Check`. The service changes `PASSED` to `USED` in the **same transaction** as the action:

```sql
UPDATE session.unlock_check
   SET state = 'USED', ended_at = now()
 WHERE id = :checkId AND sub = :sub AND sid = :sid
   AND purpose = :purpose AND state = 'PASSED' AND now() < expires_at;
```

3. Zero rows changed gives `fresh_check_required`, with no reason. If the action fails, the transaction is rolled back and the check can be used again until its end. The action calls `FreshChecks.use` itself, because only it knows its transaction. If a method with `@FreshCheck` and state V answers with success and did not use a check, the answer becomes `internal_error`. The action is done by then and is **not** undone, because its transaction is over. This only makes each test of an action with a forgotten check red. Two cases it does not find: the same request again with its `Idempotency-Key` (it only reads the record that the first one made, and answers with success), and an action with state S or L, where only some requests need the check. So each action has its own test without a check and with the check of another purpose.
4. A start of a new check ends the older one of the same login with the same purpose, if it is still `STARTED`. A check of another login goes on: the user can unlock two devices at the same time.
5. The page asks for the code again for each check. The browser never keeps the code or the unlock key for a later check.

What it does not stop: bad JavaScript in our own origin can show a false dialog, read the code, and use the unlock key for other actions too. The CSP and the rule "no third-party script" are the wall there (NFR-64).

---

## 15. Change of unlock methods

| Action | Steps |
|---|---|
| Replace the vault code | Check `REPLACE_VAULT_CODE` -> POST `/methods` with `replaces` (`UNTESTED`) -> make, show and save the code -> `ENROL_METHOD` -> `TEST_METHOD` |
| Replace the recovery key | Check `REPLACE_RECOVERY_KEY` -> POST `/methods` with `replaces` (`UNTESTED`) -> make and print -> `ENROL_METHOD` -> `TEST_METHOD` |
| Change a label | PATCH. New version of the locked label |

- **The passed test ends the replacement.** Its transaction removes the old method, sets the new one to `ACTIVE` and starts a key change `RELOCK` (section 16). All other sessions end.
- Until the new method passes its test, the old one works on the server. A stop in the middle loses nothing there.
- **Trap:** a password app can overwrite the old vault code when it saves the new one, because the website and the user name are the same. If the user then stops before the test, only the recovery key opens the vault. So the page says before it shows the new code: "Keep the old entry until the test is passed." The app also shows an unfinished replacement on each page until it is finished.
- `replaces` names the `ACTIVE` method of the same kind. In `SETUP` it can also name the unfinished recovery key (9.1); an unfinished vault code in `SETUP` uses `restart`. After a restore it can name an old method (6.2). It is left out for the first method of a kind. Then the passed test removes nothing and starts no key change.
- The next try first removes the unfinished method of this kind: an `UNTESTED` one without a key change, an `ENROLLED` one with a key change `RELOCK`. While a key change runs, POST `/methods` and a `TEST_METHOD` that must remove an old method answer `key_change_running`. A check `TEST_METHOD` then stays `STARTED`.
- There is no call that only removes a method.
- Each key change also removes an unfinished method of the **other** kind (16.1, step 4). So the UI offers one replacement at a time.
- Access log: `METHOD_ADDED` at the first `ACTIVE` of a kind; `METHOD_REMOVED` for each removed method that was `ENROLLED` or `ACTIVE`; `RECOVERY_KEY_REPLACED` or `VAULT_CODE_REPLACED` at the end of a replacement.
- After a replacement of the vault code, the UI says: delete the old entry in the password app. The old code opens nothing on the live system.

---

## 16. Key change

### 16.1 `RELOCK`

`e` is the old epoch, `n = e + 1` the new one, `K(e)` and `K(n)` the keys.

**It starts** when a new method passes its test in a replacement, or when the next try removes an unfinished `ENROLLED` method (section 15). A restore starts none (6.2).

**Before:** state V, a check for this step, and no other key change that is not `DONE` (else `key_change_running`). A row in `vault.old_vault_key` without a running change: `key_change_stopped` and the alarm `old_key_left`, because this key can still open old rows. A data key that is older than `e` stops nothing; it gives one alarm `old_row_unreadable`. The browser of the request has the cookie, so the service can lock its own session row again.

**Step 1, one transaction.** The service holds the write side of the vault lock from before the transaction until after the change in memory.

1. `SELECT ... FROM vault.vault WHERE id = :vaultId FOR NO KEY UPDATE`. The epoch must be `e`.
2. Set the check to `USED`: `TEST_METHOD` at the end of a replacement, `REPLACE_VAULT_CODE` or `REPLACE_RECOVERY_KEY` for an unfinished method.
3. Verify the check value of the method list with `K(e)`. Wrong: `method_list_damaged`, roll back. The line `SECURITY_ALARM` has its own transaction after that. Steps 4, 6 and 8 use only this checked list, and not a second read (6.2).
4. In a replacement: delete the old method first, then set the new one to `ACTIVE`. In each case: delete all methods that are not `ACTIVE` now, with the data keys of their labels. Each kind that had an `ACTIVE` method before has exactly one now, and at least one method stays. Else roll back.
5. Make `K(n)` and set `vault.epoch = n`. This comes before the next steps, because the trigger of part 02 refuses each other epoch.
6. For each method that stays: seal `K(n)` to its public key, set its epoch to `n`.
7. Lock `K(e)` under `K(n)` and store it in `vault.old_vault_key`. Then open the data key of the content of the vault row with `K(e)`, look if the content opens, and lock this data key with `K(n)`: each unlock needs it (6.2). If it does not open: roll back, `vault_content_damaged`. An unknown format is no damage: roll back, `internal_error`.
8. Write the new check value with `K(n)`.
9. Lock `K(n)` again in the own session row, epoch `n`. Delete all other session rows of the vault.
10. Insert `vault.key_change`: `RELOCK`, `KEY_CHANGED`, `e`, `n`. `total_rows` counts only the rows of epoch `e`. For each removed method that had a sealed key, also an `ENROLLED` one, insert a deletion task that writes the method ID to the delete list (architecture.md, 4.13). If the method is an old one (after a restore, 6.2), its waiting task is set to `DONE` too. The new task writes a new entry, because the old entry stays only 40 days (L73) and can be gone.
11. Read all of it back from the database, in the same transaction. One difference: roll back, `internal_error`, and the old key works as before.
    - The check value and the content of the vault row pass both tests of 6.2 with `K(n)`.
    - `old_vault_key` opens with `K(n)` and gives `K(e)`. The own session row opens with the cookie and gives `K(n)`.
    - Each method has the sealed bytes of step 6 and the public key of the checked list.
    - `TEST_METHOD`: the new method opens `K(n)` with the unlock key of this request. For each other method, nobody can prove that its holder gets `K(n)`, because its secret is not here. It is only proven that we sealed to the checked public key.

    Write the access log. Commit.
12. In memory: `vaultKey = K(n)`, `oldVaultKey = K(e)`. Release the lock.

The rows of the session of step 9 are written last, after step 10. **The order of the row locks** is: `Idempotency-Key`, vault row, check, methods, `old_vault_key`, data key of the vault content, `key_change`, deletion task, session rows. A lock, a logout and the sweep of ended sessions lock session rows without the vault row, and they must never wait for `key_change` or a task after that.

**Between the commit and step 12** the database has epoch `n` and the memory has `e`. The vault is open in this time: the check at the start of a request (10.4) reads the epoch of the session and of the vault in one statement, and it accepts `n` while the change runs, and `e` after it. So no request gets `vault_locked` for a session that is valid. This is no permission to use the key: each use waits for the lock and asks the database again (11.2).

A `POST /methods` that removes an unfinished method writes its new `UNTESTED` row after step 4, in the same transaction.

**In `SETUP`** the vault has only the data keys of a few labels, and the one of the vault content when a name or a person was saved already. So step 1, step 2 and step 3 are one transaction, and the change is `DONE` with its commit. `K(e)` is never stored (step 7), and there is no deletion task (step 10): a restore can only bring back the `ENROLLED` method, and such a method opens nothing. The change opens each data key that stays. A damaged label of the vault code does not stop it: the change deletes the data key of this label, because `K(e)` is gone after it. The label stays damaged as before (`contentDamaged`), and PATCH writes it again. If the data key of the vault content does not open, the change stops with `internal_error` and nothing is changed, until PATCH has written this content again. A label or a content with an unknown format also stops it.

**A data key with a foreign epoch in `SETUP`.** Only a write from outside can make one. `K(e)` goes with this transaction, so the change tries `K(e)` on each row whose epoch is not `e`, before it reads a label. `SetUpRelock` does this. So these data keys are locked before the methods that stay, which is not the order of step 1. This is safe, because the change holds the vault row first.

| The row | What the change does |
|---|---|
| `K(e)` opens it | It gets epoch `e` back and then `K(n)`, like each other row. Nothing is lost |
| A label with an epoch below `e` does not open | It stays as it is, with `oldKeyMissing`. The change goes on |
| A label with an epoch above `e` does not open | No key had this epoch yet. Its data key is deleted, like the one of a damaged label. Else each reading of the methods would be refused. The label is then `contentDamaged`, and PATCH writes it again |
| The content of the vault does not open | `internal_error`, and nothing is changed. With a lower epoch, PATCH writes it again. With a higher one, PATCH is refused too, and the user starts again (9.1) |
| Unknown format | `internal_error`, and nothing is changed. The newer version of the service can go on, or the user starts again |

- Each row of the first three lines gives the alarm `old_row_unreadable` after the commit, with its `dataKeyId`. The access log gets one line. After `internal_error` there is no such alarm, because nothing was changed. The next unlock gives one, or `method_list_damaged` when the content of the vault does not open (6.2). If the commit works but its answer is lost, the technical log has no line `old_row_unreadable` for a row that was saved, and only the access log has its line.
- So no set-up is blocked for ever: "start again" works in each case, and no document can exist yet. What it costs is the name and the persons of the vault. The change never makes this choice for the user.
- **Limit:** a label with an epoch above `e` stops the reading of the methods with `vault_locked`. The change saves the one of the vault code. If it is the label of the recovery key that the change replaces, the request ends before the change, and the user starts again.

The removed method cannot open the live vault from the commit on. The user gets the answer now and does not wait for step 2.

**Step 2, `KeyChangeRun`, one transaction per batch** (L10).

- It starts after step 1 and at each unlock. It has one thread for all vaults: one short step at a time, and the vaults take turns. It works only while the vault is open, and any valid session permits it. It makes no session longer.
- It has no feature flag: a change that has started must end.
- Each batch first locks the vault row. Then it tests `K(n)` in memory: it must give the check value of the method list, and it must open the content of the vault. A wrong key in memory would write each row in a form that nobody opens. The list is wrong: the change stops, and the vault closes. Only the content is wrong: the change stops, and the vault stays open, so that PATCH can write it again.
- Each batch reads its rows back before the commit and compares the data keys.
- A batch has 100 rows at first, then up to L10, and less when it takes more than 1 second. After a fault it has half of the rows, and the next try comes after 5 seconds, or after 1 minute with 50 rows.
- After a lock, a restart or a commit without an answer, the service knows nothing any more and reads the state again.

The SQL is in part 02, 13.6. For each row with the old epoch: open with `K(e)`, lock with `K(n)`, write the row with epoch `n`. A batch also takes each row with any other epoch than `n`, lower or higher, because somebody can have changed it: such a row can still need `K(e)`. Then the same for the result secrets of `vault.job`. The first batch sets `RELOCKING`. Each batch adds to the progress. The content and the data keys do not change.

**Step 3, one transaction:** lock the vault row; read `old_vault_key` again and try each row in `data_key` and `job` whose epoch is not `n` once more, with both keys; if the change may end (below), delete the old vault key, set `DONE`, write `KEY_CHANGE_DONE`. After the commit, overwrite `K(e)` in memory.

**A bad row** is a data key that neither `K(n)` nor `K(e)` opens. It stays as it is, and the work goes on with the next row. The epoch of a row says only which key is first. A row with a wrong epoch that one of the two keys opens gets `K(n)` and an alarm.

**A row that was lost before** is a bad row with an epoch below `e`. An earlier change has left it, and its key is gone. `key_change.lost_rows` is the number of rows below `e` at the start. Not more of them at the end: they do not count for the limit below, so they never stop the next change. More of them: nobody knows which ones are new, so all of them count. A bad row above `n` always counts.

**Limit: 500 rows without the new epoch in step 3** (`MOST_ROWS`), because this step is one transaction. With more of them, all batches run once more. If there are still more than 500, the change stops with `too_many_old_rows`. Rows that were lost before count here too. So a vault with more than 500 of them stops at each change, and no new unlock helps.

- **Who can reach it:** only a person who writes to the database from outside, or a fault in our code. Our own change leaves max 3 bad rows.
- **What it costs:** nothing is lost. The vault works, `K(e)` stays, and no second code or key can be replaced.
- **What a person does:** the operator puts the good rows back from a backup. What no backup has is lost, and the user deletes these records, until max 500 are left. Then the rules below decide. Steps: runbook [R11](../runbooks/R11-key-change-stopped.md), section 5.

**The test before the end** opens each row of epoch `n` once, to find a row whose epoch somebody raised. It reads without a lock. A row that does not open is read again with the vault locked. The place of the test is in `key_change.cursor_key`. It never moves past a bad row or a row of an unknown format, and it moves only after the alarm is committed. So each new run finds these rows again.

**The change ends only if all of this is true:**

- One run without a break has tested all rows from the place to the end.
- The stored old key opens, and it is the `K(e)` in memory.
- No row has an unknown format.
- No row with another epoch than `n` is left that one of the keys opens. The `DELETE` of `K(e)` counts all rows without epoch `n` itself.
- No bad row is left. Or max 3 are left (`MOST_BAD_ROWS`), max one of each `record_type`, and at least one row was locked again.
- The alarm `old_row_unreadable` for each bad row was committed before.

Else the change **stops**: `K(e)` and all rows stay, `stopped_at` is set, the vault works, and there is the alarm `key_change_stopped`. The next unlock tries again. The alarm also comes at each unlock when a change is older than 24 hours and did not stop in the last 24 hours. It comes max once for each unlock: if such a late change then stops, only the line `key_change_stopped` with the reason follows. So a change that fails for days after a repair is seen too. While a change is stopped, the user cannot remove a second stolen code. The operator uses runbook [R11](../runbooks/R11-key-change-stopped.md).

**Reading during the change:** the epoch of each row says which key opens it, and no other key is tried. If a data key gives `NOT_OPENED`, and its row has an older epoch or a change runs, its key is **missing**: a list shows `oldKeyMissing`, one record gives `old_key_missing`, and nobody can write over it, because the operator can perhaps still save it. The content of the vault row is never "missing", so PATCH always repairs it. **Writing:** only epoch `n`. The database refuses a write with another epoch (error `DV001`, part 02), and the write takes a share lock on the vault row, so it cannot cross step 1.

```mermaid
sequenceDiagram
  participant B as Browser
  participant V as vault-service
  participant D as PostgreSQL
  B->>V: PUT /api/vault/checks/{checkId}/unlock-key (TEST_METHOD of the new method)
  V->>D: Step 1: new key, seal to the methods that stay, old key under new key, new epoch
  D-->>V: Commit
  V-->>B: 200, check USED
  loop Batches of 500 while the vault is open
    V->>D: Step 2: lock data keys and result secrets again
    B->>V: GET /api/vault/key-change
  end
  V->>D: Step 3: nothing left on the old epoch, delete the old key
```

### 16.2 Crash points

| Stop | State in the database | What happens next | Which methods open the vault |
|---|---|---|---|
| C1: before the commit of step 1 | Nothing changed. The new method is still `ENROLLED` | The user does the test again. The check can be used until its end | The old method and the one of the other kind |
| C2: commit done, answer or memory change missing | `KEY_CHANGED`, epoch `n` | The next request opens the own session row (`K(n)`), then the old key. `KeyChangeRun` starts | All that stay |
| C3: commit result unknown (lost connection) | Old or new | The service drops the vault from memory and reads the state again, as after a restart | By C1 or C2 |
| C4: inside a batch | Batch rolled back | The batch runs again | All that stay |
| C5: between two batches | `RELOCKING`, both epochs | Continues now or at the next unlock | All that stay |
| C6: after the last batch, before step 3 | No row on `e`, old key is there | Step 3 runs | All that stay |
| C7: commit of step 3 done, memory not cleaned | `DONE` | Restart has an empty memory | All that stay |
| C8: PostgreSQL crashed | As committed; session table empty | The user unlocks. The sealed vault key opens `K(n)`, this opens `K(e)`, the work continues | All that stay |
| C9: vault locked in the middle | As C5 | Next unlock | All that stay |

The test for NFR-09 stops the process at C1 to C9. After each stop, **every** method that stays must open the vault, and all `TEST-` records must open.

**Backup:** a restored backup from before the change has the removed method and `K(e)`. The delete list tells the service, and it refuses this method while another one works (6.2, NFR-54). `K(e)` is the vault key of the restored database again. So who has the old method and this backup can open it, until the user has replaced the method there.

**Limit (say it in the UI):** the data keys stay the same. A person who had the removed code or key **and** an old copy of the database has these data keys, and can open the same files from a later copy of the file storage too. New versions are safe at once.

### 16.3 `REENCRYPT` ("lost or stolen")

From the gate step. The path exists only if `docvault.key-change.reencrypt-enabled` is `true`; until then it answers `not_found`.

**Before:** the user replaced the lost method (section 15), and this key change is `DONE`. So a vault never has fewer than its two methods, and the thief is locked out of the live vault first. Then the check `LOST_METHOD` and POST `/api/vault/key-change` with the body `{}`. The call removes no method.

1. Step 1 of 16.1, without a method to remove. Kind `REENCRYPT`. Jobs that are not finished: results that wait are taken in first; then all other jobs of the vault are cancelled, because their packets hold old data keys. The user can start them again.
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
| A. Vault code lost, recovery key is there | Unlock with the recovery key. The app offers: replace the vault code, then replace the recovery key. In this order | Vault stays |
| B. Vault code seen by others, or the device or the password app was stolen | Unlock with the vault code or the recovery key. Replace the vault code at once (`RELOCK`). From the gate step, the UI then proposes "lost or stolen" (`REENCRYPT`) | Vault stays |
| C. Recovery key lost or seen by others | Unlock with the vault code. Replace the recovery key. If others saw it: then as case B | Vault stays |
| D. Both lost | Nothing opens the vault. The operator cannot help. The user can delete the account (12.2, L07). The operator can then make a new account with an empty vault | **Data is lost** (FR-05) |
| E. Keycloak password or second factor lost | The operator resets the login | The vault stays locked until the user unlocks it |
| F. The host name of the app changes (D6) | Both methods still work, because no key depends on the host. The user changes the website of the entry in the password app. Until then the app does not offer the code, and the user pastes it after a look at the address | Vault stays |
| G. The password app does not offer the code | Check the address first. Then paste or type the code, or use the recovery key | Vault stays |

Case A as a sequence:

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
  B->>U: "Make a new vault code"
  B->>V: Check REPLACE_VAULT_CODE with the recovery key, then make, save, enrol, test
  V->>V: Key change 1: the lost vault code is removed
  B->>U: "Make a new recovery key"
  B->>V: After key change 1 is DONE: check REPLACE_RECOVERY_KEY with the new vault code
  B->>V: Make, print, enrol, test
  V->>V: Key change 2: the old recovery key is removed
```

If the user stops at any point, the server still accepts every method that worked before that point, except those that the app says it removed.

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
6. The packet holds two keys for the answer, because one key is never used with two algorithms: the result key (`lock`, for the result document) and the output key (`stream`, for the output parts). The result document lists each output with number, size and SHA-256 of the readable bytes. The intake refuses a missing, extra or changed output with `result_invalid`. The readable packet has max 4 MiB, the bound of `seal` (section 3, rule 6). The setting `jobs.max-packet` (L41) can only make it smaller.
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
| Keys are `byte[]` in `KeyBytes`, never `String`, never in a record with a normal `toString()` | Architecture test T-ARC-37 |
| A key lives in a `try` block, except in `OpenVault` | Code review |
| No key, unlock key, session secret, cookie, vault code, recovery key or packet in a log, trace, metric or error text | `SafeLog`, canary test (part 10) |
| The unlock key arrives as a raw body, not as JSON | API test |
| No request or response body is logged, also not in `web` | Test of the logs |
| Copies that we cannot erase: buffers of the web server, the cookie text, `SecretBytes` inside Tink, objects moved by the garbage collector | Accepted limit. Written in the review papers |

Start options of `vault-service` and `agent` (part 09 builds them into the image, CI checks them):

```text
-XX:+DisableAttachMechanism -XX:-HeapDumpOnOutOfMemoryError -XX:-CreateCoredumpOnCrash
-XX:ErrorFile=/tmp/java_error.log
```

`/tmp` is a small memory volume. Also: no debug port, no flight recording, core dump limit 1 (not 0: part 09, section 13, check 10), no swap on the node, read-only root file system.

Browser: opened data only in memory. After a lock, the page drops the query cache and all object URLs, and loads the unlock page (part 08).

---

## 20. Threats

| Who | Can do | Cannot do | Main wall |
|---|---|---|---|
| **Thief of storage**: copy of database, S3, backups, server secrets | See the readable fields of architecture.md 4.9. Try to guess: useless at 160 bits | Open content. Open a session copy without the cookie | Sections 2, 7, 10 |
| Same thief, plus the vault code or the printed recovery key | Open all data of this copy | Open versions that were written after the key change | Section 16 |
| Same thief, plus a future large quantum computer | Break X25519, open the sealed vault key | - | Suite can change. NFR-08 decides |
| **Person who can write to the database** | Delete rows. Put back older complete rows. Change readable fields. See section 20.1 | Read existing content. Add an own method: the check value finds it. Move content to another record, vault or version. Extend the total session time | Check data, check value |
| **Hacked runner**, local Docker | Everything: the Docker socket gives root on the host | - | Own machine only |
| **Hacked runner**, Kubernetes before the gate step | Use the job token of a job that it starts, and get the data keys and the result key of this job | Get the vault key, other documents, or a second packet for the same attempt (alarm) | One public key per attempt |
| Hacked runner, Kubernetes after the gate step | Stop or repeat jobs | Get a packet, as long as the admission policy and the pod proof hold | Part 04 |
| **Hacked node or cluster admin** | Read the memory of `vault-service` and sandboxes: each vault that is open there at that time, and its vault key. With this key and a database copy: all data of this vault | Open vaults that nobody opens during that time | Short sessions. Named in 4.2 |
| **Stolen cookies**: vault cookie and login cookie together | Use the open vault until the idle or total end, max 60 minutes: read, change, delete single documents, ask the analyst within an existing consent | Replace a method, export, give a consent, delete the account at once, open the vault again after a lock | `HttpOnly`, `Secure`, section 14 |
| Stolen vault cookie alone | Nothing. It needs the same `sub` and `sid` | - | 10.4 |
| **Stolen cookie of Keycloak**, alone or with the login cookie | Log in at the app as the person without the password and the second factor, until a real logout or the end of the session at Keycloak (max 10 h) | Open the vault. Get a fresh login (12.2, with one known limit) | `HttpOnly`, `Secure`. The code or key for each unlock |
| **False website** that looks like the app | Take a code that the user pastes or types there. If it also takes the login with the one-time code: open the vault | Get the code from a password app that fills only on the known host | Exact host, the text beside the field (8.1), second factor for the login. A passkey would stop this; the vault code does not (D21) |
| **Password app or browser extension** that is bad or hacked; another app that reads the clipboard | Read the vault code, and use it until it is replaced | Open the vault without the Keycloak login | Second factor for the login. Advice: keep the one-time codes in another app (FR-11). The CSP does not stop an extension |
| **Person who can open the password app** of the user, on a device or through its cloud account | Has the vault code. If the login password and the one-time codes are there too: open the vault | Open the vault with the code alone | Same advice. Section 17, case B |
| **Lost device**, locked | Nothing without the PIN or biometrics of the device and of the password app. The login is a second step | - | Section 17, case B |
| Lost device with an **open** vault | As stolen cookies, until L01. If the page shows the list of a prepared export: also load all its parts while the vault is open, because the next part needs no new check (05, section 18.1) | - | Idle end; "Lock everywhere" from another device |
| Keycloak admin | Reset the login, log in as the user | Open the vault. Can start an account deletion, which waits 7 days | Two steps; L07 |
| Another user of the app | Nothing | - | DAO, row-level security, key per vault |
| Person who changes the web app or a script in our origin | Read the vault code or the recovery key when the user enters it, and use it until it is replaced | - | One origin, strict CSP, signed images. Named in 4.2 |

### 20.1 Limits of the design against a person who can write to the database

1. **Old rows.** Older complete rows open correctly. The app does not always see it. NFR-08 decides on a signed list of current versions.
2. **False vault key.** HPKE base mode does not prove who sealed a value. This person can make an own vault key, seal it to the public keys of the methods and write a new check value with it. Then the unlock works, but the old data keys do not open. If the user stores new files now, this person can open them.
   - Sign: existing records and the index do not open. In the MVP, the unlock opens the locked content of the vault row as a test (6.2). If this fails, the vault stays closed.
   - This does not help if the person also writes new vault content. The user would then see a vault without documents. The state `SETUP` with no content is a second way to the same result, because a vault in `SETUP` is tested only with the check value (6.2). The page then shows the set-up, and the next `TEST_METHOD` writes new content with the false key. A full protection needs a secret that only the methods know. This is a question for the external review.
3. **Denial.** Deleted or broken rows make data unreadable. Backups help. The state `SETUP` for a vault with the right key opens nothing, but all paths for data refuse it. If the user then starts the set-up again (9.1), its rows are deleted. A stored file stops this.
4. **Key change.** This person can do more while a key change runs, or after it:
   - A person who also knows `K(e)` can put back `old_vault_key` and the state of `key_change` after `DONE`. Then records that this person locked with `K(e)` open again.
   - Broken content of the vault row stops a key change. A stolen code then stays usable until the user has entered the name and the persons again.
   - Up to 3 broken rows, a raised `done_rows` or `lost_rows`, or an epoch that is raised to exactly `n` behind the place of the test: `K(e)` is deleted, and only a backup helps. With short sessions, the time between the test of a row and the end can be days. An own fault of us that breaks max 3 rows of a kind has the same result.
   - A changed format byte stops the change. No data is lost by this.

These limits do not touch the goal of the owner, which is protection against theft (D1, D9).

---

## 21. Test vectors

### 21.1 Plan

| Set | Source | Run by |
|---|---|---|
| T1 HPKE | [Test vectors of RFC 9180](https://github.com/cfrg/draft-irtf-cfrg-hpke/blob/5f503c564da00b0687b3de75f1dfbdfc4079ad31/test-vectors.json): mode 0, KEM 32, KDF 1, AEAD 2. The text of the RFC has no example with X25519 and AES-256-GCM, so use this file. Tink takes no check data, so test the key pair, `enc` and the shared steps, and use T3 for a full opening | Java |
| T2 HKDF, AES-GCM, HMAC | RFC 5869, NIST, RFC 4231 | Java, TypeScript (HKDF), Python (AES-GCM) |
| T3 Own vectors | File `vault-crypto/src/test/vectors/suite-1.json`, one entry per label of section 4. Values of 21.2 | Java, TypeScript (V1, V2, V10, V12), Python (job packet, stream, result) |
| Corpus signature | [RFC 6979, A.2.5](https://www.rfc-editor.org/rfc/rfc6979.html#appendix-A.2.5): P-256 with SHA-256. Own values for both labels of 4.4: `vault-crypto/src/test/vectors/corpus-signature.json`, made with `node:crypto` on 24.12.2026 | Java |
| T4 Cross tests | Java seals and Python opens; Python locks a result and Java opens it; both with streams of 0 bytes, 1 byte, 1 part, 1 part + 1 byte, 3 parts. "1 part" is 1,048,520 readable bytes (section 5) | CI job with both languages |
| T5 Negative | For each label: change each field, one after the other. Opening must fail. Also: cut the last stream part, add bytes after the last part (also after a full one), swap two parts, change byte 0 or 1, use the key of another record. Import a public key of another pair | Java, Python (job packet, stream, result, import) |
| T6 Old formats | One `TEST-` value of each format version and suite, stored in the repository, never made again | Java |
| T7 Entered text | Each rule of 7.2, right and wrong: small letters, spaces, `O`, `I`, `L`, `U`, missing check group, one changed character, two swapped groups, check group of the other kind | TypeScript |
| T8 Failed source | The source of a stream fails after 1,000 bytes, and at the border of a part. The fault is reported, and what was written does not open | Java, Python |

The samples of T6 are described in part 02, section 10.

Tests that need a fixed nonce or a fixed random key only **open** values. The product code has no way to set a nonce.

### 21.2 First values

A small script made these values on 23.12.2026 with `node:crypto`. The same script gave the right result for T1. After the change to the vault code (D21), V1 to V4 and V7 were calculated again, and V12 is new. The second script first gave the right result for T1 and for the old V1 to V10. V11 did not change and was not calculated again. Tink confirmed V4, V5, V6, V9 and V11 in Java and in Python on 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51494358072)). For the other values, this trial gives no proof. V13 to V15 are from 25.12.2026: another script with `node:crypto` first gave V3b, V3c, V4 to V6, V9 and V11 again. The Java tests open them with Tink. All secrets are counting bytes and must never be used.

Inputs: vault ID `00000000-0000-4000-8000-000000000001`, method ID `...0002`, record ID `...0003`, job ID `...0004`; epoch, version and attempt 1; format version 1.

| No. | What | Input | Result (hex) |
|---|---|---|---|
| V1 | Unlock key, vault code | Secret `00..13` | `e71a44e2740ff5fb772d149e93d1ae4d4f8f61a2cc4085d733f3e4f1caf65a39` |
| V2 | Unlock key, recovery key | Secret `00..13` | `4fb6d4022894be8ebbea377a8d910865c6d0dba9ced83d80cdc0d1cb96dc678a` |
| V3a | Input for `DeriveKeyPair` | V1 | `d62293266964871aecad843a7483e3309ecede1bc02207a184309d258669ccac` |
| V3b | Method private key | V3a | `460722cb15e81db0109bae3775d31ccc35cc4ad986ca825d613ec80bca8c6d97` |
| V3c | Method public key | V3b | `5de4e208734bf51a5baccb3367290e7a32e515e1e802f4ec278358be43b3f620` |
| V4 | `sealed_vault_key`, open only | Vault key `40..5f`, public key V3c. Sender key pair: `DeriveKeyPair` of `e0..ff` | `0101729d6561d2f278f4d70a0410502f81249b75689a7b0dfeb4d489aed6d481e362d751e0a5eba711aaf33a3a715609c391c60cb1a1584f68dcb7b6e3895dd2199d0bddbabfa77ec9c94e00529ea231a369` |
| V5 | Locked data key, open only | Data key `60..7f`, vault key `40..5f`; `upload`, `content` | `0101f0f1f2f3f4f5f6f7f8f9fafbb35c14619b37b79f18d4f292c1d5c0359f06c0280e8127742c4ebfe0f0f43a112abf9f75d3fe61608647ee3d4139ae47` |
| V6 | Locked content, open only | Text `TEST-content`, data key `60..7f`; `upload`, `content` | `0101f0f1f2f3f4f5f6f7f8f9fafb927348d2faca66435771ff07bc464cd07acc50f1f0dbff4ee24db003` |
| V7 | Check value of the method list | One `ACTIVE` vault code, public key V3c | `7b6a485f5452c634e61032ad417a50b1d692a9848f6c9bbb6b51ec7c53c28c4f` |
| V8a | Lookup ID | Session secret `20..3f` | `fa31386fb55e18939dd3301376118b870071ef4a03b58f2476b4a910f884a185` |
| V8b | Session lock key | Session secret `20..3f` | `feecbed88f1730a621ab80934febbd29d0250570a3c5e02263b2c80f70546b1a` |
| V9a | Result key (`RESULT`) | Result secret `c0..df` | `463b2a13c0ef561139ea1282c9209ea32a4b96352d4545238e77b3ec107cf8a7` |
| V9b | Output key (`OUTPUT`) | Result secret `c0..df` | `3426eaf3202cedcc369ca5170c97748a4e09d3284d6e93b101e68ea4032e3f5a` |
| V10 | Recovery key text | Secret `00..13` | `000G-40R4-0M30-E209-185G-R38E-1W81-24GK`, check group `PKBN` |
| V11 | Stream, open only | Text `TEST-content`, data key `60..7f`; `stored_object`, `content` | `010128101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f505152535455563542901e16b748369e0a842a8b08fe461cf0d3af8b474d3ff19898ed` |
| V12 | Vault code text | Secret `00..13` | `000G-40R4-0M30-E209-185G-R38E-1W81-24GK`, check group `FVAM` |
| V13a | Public key of a job key pair | Private key `80..9f` | `493e82fc74464a59268817623d2053c5eb8e2cc4a988b4fee179ec6b010d531d` |
| V13b | Job packet, open only | Text `TEST-packet`, public key V13a, empty `podUid`. Sender key pair as in V4 | `0101729d6561d2f278f4d70a0410502f81249b75689a7b0dfeb4d489aed6d481e362d3fa592742a1584b415a89749a4ccbdcfbbd2f54ba156e2d84f31b` |
| V14 | Result document, open only | Text `TEST-result`, key V9a; `SCAN`, number 0 | `0101f0f1f2f3f4f5f6f7f8f9fafbf9316eedbe1d89228b7f0d5467fc569f6bb7b09dc47d0619ddd41f` |
| V15 | Output stream, open only | Text `TEST-output`, key V9b; `OCR`, number 1 | `010128101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f5051525354555619f0bee460e254dcea0c97d9c18aca374e160ca761396056747e08` |

One full example of the encoding, the `info` of V1 (54 bytes):

```text
0016 646f637661756c742f76312f756e6c6f636b2d6b6579     docvault/v1/unlock-key
0010 00000000000040008000000000000001                 vaultId
000a 5641554c545f434f4445                             VAULT_CODE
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

New work: everything on the vault code, unlock, vault session, CSRF, fresh checks and key change.

---

## 23. Not verified and open

| Point | How to close it | Before |
|---|---|---|
| Tink for Python: import of raw keys for AES-GCM, streaming and HPKE; export of the raw public key. Works in the trial with 1.16.1 and a small helper, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51494358072)). The product code is `docproc/docproc/crypto.py`. The job `docproc` tests it: T-CRY-02, T-CRY-03 and T-CRY-05 | Slice K18 | Step 3a |
| Vault code form of 8.1 with other password apps, in Firefox and on Android; the same code on a second device; the user name text; what each app does when a new code is saved for the same user name (section 15). No result yet: tests by hand are open ([record](../spikes/spike-1-vault-code.md)) | Spike 1, with D15 | K10 |
| Derivation of 8.5 on the real devices. Chromium, Firefox and WebKit on Linux make the same keys as Java, 23.12.2026 ([record](../spikes/spike-1-vault-code.md)). Open: Safari on a phone | Spike 1 | K12 |
| Quarkus 3.40: `sid` in the back-channel event | Slice K15 | K15 |
| End of the login after a fresh login (10.3): Keycloak can count its longest time from the first login and not from the new `auth_time`. Then the login ends before `loginEndsAt`, and the warning can offer an unlock that Keycloak soon ends. That is safe: the vault never stays open for longer | A fresh login near the end of a real one, E14-11 | Account deletion |
| Fresh login (12.2): another person logs in on the page of Keycloak that asks for the password again. The rule of 10.4 must then end the vault session | Account deletion, E14-11 | Account deletion |
| Which settings of a realm change the meaning of the level 1 (12.2): other names for the levels, a passkey, another login service, a policy, a mapper. They come from the sources of Keycloak 26.8.4. T-ARC-19 refuses them in the file, but only the other names were tried with a server | A change of T-ARC-19 | Before one of them is wanted |

Questions for the external review (NFR-08): hybrid or post-quantum KEM; 160 bits as input for `DeriveKeyPair`; the vault key as AES key and HKDF input; false vault key by a database writer (20.1); a code that the holder of the cookie of Keycloak gets just before the person logs in again and uses just after (12.2); signed list of versions; own `DeriveKeyPair` code; an unlock key that is the same at each unlock (8.5).

Decisions of the owner that touch this part: D6 (host names, before real data), D14 (import after the lock), D15 (devices).

---

## 24. Build slices

Each slice is one pull request on a short branch. CI runs the checks. Slices K01 to K13 belong to step 2c of architecture.md 4.12 (K06 and K07 already to 2b), K14 to K17 to step 2e, K18 to step 3a, K19 to the gate step. "Needs" also names other parts.

| No. | Slice | Needs | Acceptance check |
|---|---|---|---|
| K01 | `vault-crypto`: `enc`, `KeyBytes`, HKDF, label list | Gradle skeleton (09) | V1, V2, V8, V9 match. Two different field lists never give the same bytes (random test). `KeyBytes` is zero after `close()` |
| K02 | `lock` and `open` with envelope and contexts | K01 | V5, V6 open. T5 for `lock` passes. Unknown suite gives `UNKNOWN_FORMAT` |
| K03 | `DeriveKeyPair`, `seal` and `unseal` | K02 | T1, V3, V4 pass with Tink |
| K04 | Streaming | K02 | V11 opens. The sizes of T4 pass in Java. Cut and swapped parts and added bytes are refused. T8 passes in Java |
| K05 | Check value of the method list | K02 | V7 matches. A change of any field gives another value |
| K06 | Keycloak login, `CurrentUser` with `sub` and `sid`, `/api/me`, logout, start checks. Same work as AP3 (03) | Keycloak realm (09, B10) | A script request without login gets 499. A token without `sid` counts as not logged in. A bad proxy range stops the start |
| K07 | CSRF filter. Same work as the filter in AP4 (03) | K06, error format (03, AP1) | Each case of section 13: header, `Origin`, `Sec-Fetch-Site`. Each POST, PUT, PATCH and DELETE of the endpoint list is refused without the header |
| K08 | Check states as pure functions, `unlock_check` table | K06; 02: DM7 (tables, roles, row-level security) | Each step of 8.3 up to step 5 has one right and one wrong case. A check works once, only for its `sub`, `sid` and purpose, and not after 2 minutes |
| K09 | Vault session, cookie, `OpenVaults`, idle and total time. The test makes the vault key itself | K02, K05, K06; 02: DM7 | With a test clock: idle and total end work. Polling does not extend. Another `sid` ends the session. After a restart the next request opens the vault again |
| K10 | POST `/api/vault` with `restart`, methods, `ENROL_METHOD`, `TEST_METHOD`, `UNLOCK` | K03, K08, K09; 02: DM8, DM10; 03: AP7 | API test: `UNTESTED` to `ACTIVE`, then lock and unlock. Another unlock key gives `method_test_failed`. The unlock key is in no log, table or file |
| K11 | Lock, lock everywhere, session list, sweep, timer | K09 | After the answer of the lock, the next request gets `vault_locked`. Memory is dropped in 5 s. `LOGOUT` ends only the sessions of this `sid` |
| K12 | Browser: derivation, text of the vault code and the recovery key, code form of 8.1 (folder `session`) | K01 | V1, V2, V10, V12 in the browser. T7 passes. No request body, URL or browser storage holds the code or the 20 bytes |
| K13 | First run and unlock with both methods, stop and continue | K09 to K12, pages (08) | Browser test: full first run; stop after each step of 9.1 and continue. Stolen copy test: a copy of all stores and server secrets opens no `TEST-` record |
| K14 | Fresh check for actions; rename a method | K13 | Each action of section 14 without a check gives `fresh_check_required`. A check for another purpose is refused. A changed public key in the table gives `method_list_damaged` |
| K15 | Fresh login and back-channel logout | K11 | Logout in Keycloak ends the vault session without a request of the browser. An old `auth_time` gives `fresh_login_required` |
| K16 | Key change `RELOCK`: step 1 and memory change, replace the vault code | K14; 02: DM12 | The removed method gets `unlock_failed`. All others open. Other sessions are gone. Stops C1 to C3 pass |
| K17 | `KeyChangeRun`, step 3, replace the recovery key, start a replacement again | K16 | Stops C4 to C9 pass. A write with the old epoch is refused by the database. The old printed key opens nothing |
| K18 | Job packet and result: Java side, Python side, cross tests | K04, job tables (04) | T4 passes in both directions. T5 and T8 pass in Python. A second public key, a wrong attempt and a missing output are refused |
| K19 | `REENCRYPT` behind its switch | K17, storage (05) | An old data key opens no current object. A stop at each point of 16.3 loses no record. Old objects go after L74 |

Until step 2f is done and D6 is decided, the app holds only `TEST-` data.
