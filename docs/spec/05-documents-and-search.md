# Documents and search

Status: design phase, 23.12.2026. No code exists. (T) marks a target that nobody measured. "Not verified" marks a fact that nobody tested.

This part describes the way of a file from the upload to a searchable, checked document. It also describes the list, the search index, the export and the deletion of documents. Names, states, codes and limits come from [README.md](README.md). Limits are cited by number (L11).

Contents: 1 Scope and rules. 2 Overview. 3 Upload. 4 File storage. 5 Scan. 6 Text, places and page images. 7 Split. 8 Document data. 9 Values. 10 Side-by-side review. 11 Duplicates. 12 Facts, checklist engine and calculated values. 13 Document list and filters. 14 Search index. 15 German text rules. 16 Search and highlighting. 17 History across years. 18 Export. 19 Deletion. 20 Errors that the user sees. 21 Reuse. 22 Not verified. 23 Build slices.

---

## 1. Scope and rules

| Topic | Where |
|---|---|
| Key formats, check data, unlock, lock | [01](01-keys-and-sessions.md) |
| Columns, JSON of locked records, padding, purge SQL | [02](02-data-model.md) |
| Request and response bodies | [03](03-api.md). This part says what they must be able to express |
| Jobs, packet, result intake order, sandbox, resources | [04](04-jobs-and-sandbox.md) |
| AI calls for `SPLIT` and `EXTRACT`, prompts, consent | [06](06-ai-analyst.md) |
| Document types, fields, checklist content | [07](07-tax-pack-zurich.md) |
| Pages P05 to P08, P11, P26 | [08](08-user-interface.md) |

Five rules hold for the whole part:

1. **The original never changes.** All else (text, images, values, index) is derived from it or typed by a person.
2. **The page image is the reference for a person.** The text layer of a PDF can say something else than the picture. A person checks a value against the picture.
3. **Only a person sets `CHECKED`.** No intake, no pack and no import does it.
4. **The database never sorts, filters or compares content.** It cannot read it. The open vault in memory does this.
5. **The core knows no tax word.** Types and fields are IDs from a pack.

Requirements: FR-09, FR-10, FR-20 to FR-30, FR-32 to FR-35, FR-40 to FR-42, NFR-01, NFR-05, NFR-24, NFR-50 to NFR-52, NFR-55 to NFR-57, NFR-62.

Packages: `storage`, `document`, `search`, `export`, `deletion` in `vault-service`; the module `text-index`; the program `docproc`.

---

## 2. Overview

```mermaid
sequenceDiagram
  participant B as Browser
  participant V as vault-service
  participant S as S3
  participant A as docproc (sandbox A)
  participant E as agent (sandbox B)
  B->>V: POST /api/uploads (name, size, type)
  V-->>B: uploadId, RECEIVING
  B->>V: PUT content (raw stream)
  V->>S: locked and padded stream
  V-->>B: STORED or READING
  V->>A: job SCAN
  A-->>V: file type, pages, text layer
  V->>A: jobs OCR, 40 pages each
  A-->>V: page sets with text, places, images
  Note over V: Text search works now
  V->>E: job SPLIT (consent, more than 1 page)
  E-->>V: proposed ranges
  B->>V: decision on the split
  V->>E: one job EXTRACT per document
  E-->>V: values with places
  B->>V: person checks each value
```

Every arrow from a sandbox ends in a locked result. `vault-service` takes it in only while the vault is open (04, "Result intake").

| Moment | What the user can do |
|---|---|
| `STORED` | See the name, download the original, delete |
| First page set taken in | Read these pages, search their text |
| All page sets taken in | Search all, split by hand, add values by hand |
| `EXTRACT` taken in | Check values |

A document is useful without AI. Without the consent `READ_UPLOADS`, the way ends after OCR and the person types the values.

---

## 3. Upload

### 3.1 Permitted files

| Type | `mediaType` | Test of the first bytes | Notes |
|---|---|---|---|
| PDF | `application/pdf` | `%PDF-` inside the first 1,024 bytes | No password. Scripts, forms and attachments in it are never run |
| JPEG | `image/jpeg` | `FF D8 FF` at the start | One page. The turn mark of the camera is applied |
| PNG | `image/png` | `89 50 4E 47 0D 0A 1A 0A` at the start | One page. Only the first picture of an animated file |

All other types are refused with `file_type_refused`. HEIC photos are refused in the MVP. The page then says how to send the photo (08, page P05). If a phone browser changes HEIC to JPEG by itself: not verified.

The test in `vault-service` looks only at first bytes. It parses nothing. The full test of the type runs in the sandbox (section 5).

A photo is one upload with one page. The MVP cannot join several photos to one document. The page tells the user to scan a letter with several pages to one PDF.

### 3.2 Limits

| Limit | Checked at | Answer |
|---|---|---|
| L11 file size | announcement, and again while the stream runs | `file_too_large` |
| L13 files per upload action | UI; the server allows max L13 uploads in `RECEIVING` per user | `too_many_files` |
| L14 parallel streams | start of the stream | `too_many_requests` with `Retry-After` |
| L15 size of the vault | announcement, start and end of the stream | `vault_full`; at the start also `too_many_requests` with `Retry-After` |
| L16 documents | announcement and split | `vault_full` |
| L12 pages per file | `SCAN` | job failure `too_many_pages` |
| L16 pages per vault | intake of `SCAN` | job failure `vault_full` |
| L18 unfinished upload | 1 hour after the announcement | deleted |

L15 is the sum of `padded_bytes` of all original files of the vault that are `STORED`. This is a readable number, so SQL can add it. The announcement adds the padded size of the new file. The sizes of files that are announced and not stored are locked and do not count, so the end of the stream decides.

**Several files that fit alone and not together:** all of them are announced and sent. The files that end first are stored. A file that would then go over L15 is refused with `vault_full`: before its first byte when the others are stored by then, else after its last byte. The page shows the text of this code next to this file; the other files go on, and what is stored stays. The bytes of the refused file are purged. The user can delete something and send the file again until L18; after that its upload is deleted.

**Refused files take space too.** A file that is refused after its first byte, or whose stream breaks, can stay in S3 for some time (part 02, section 12.2). Without a limit, one user could fill the storage with such files. So the service checks L15 also before the first byte of a stream:

1. The `STORED` files and the new file are over L15: `vault_full`. The user must delete something.
2. They fit, but not together with the files of this vault that were never complete: `too_many_requests` with `Retry-After`. The user must only wait. These files are the ones in `WRITING`, and the ones in `DELETE_PENDING` without `stored_at`.

- A file that was complete once does not count in 2: one that the user deleted, or an old one after "lost or stolen" (L74).
- `Retry-After` is the time until enough of these files are gone: the end of their 30 minutes, for one in `WRITING` the end of L18, and 2 minutes (T) for the round of `ObjectPurge`. So it is max 32 minutes after a failed try. It is max 62 minutes when a file is still on its way or when the service stopped in the middle. After a fault of the small round it can be 5 minutes longer. While S3 is away, or while one of these files has a lasting fault of its own, it is as long as this takes. The daily round and its count of the bucket use the same thread, so a small round waits until they end.
- The upload can reach its own L18 during this wait. Then the user adds the file again.
- A user with room for the new file and the failed ones never waits. The other files of the user stay as they are.
- This check takes no lock. Streams that start at the same moment do not see each other, and L14 limits them. **So the original files of one vault never take more than L15 and L14 files of L11 more: 5.15 GB with the defaults.** Two kinds of files are not in this number: files that the user deleted, which go within minutes, and old files after "lost or stolen", which stay 35 days (L74).

The upload state is locked. But an upload has a deletion task in `PLANNED` exactly as long as it is in `RECEIVING`, so the number of these tasks is the number for L13. For L16, the announcement counts the documents and these uploads together, because each of them becomes at least one document.

Two requests at the same time must not both take the last place. So the transaction locks the row of the vault before it counts (`FOR NO KEY UPDATE`, `Vaults.holdRow`), and the end of the stream takes the same lock before it checks L15 again.

### 3.3 Step 1: announce

`POST /api/uploads` with `Idempotency-Key` and `X-Docvault-Login`:

```json
{ "name": "TEST-letter.pdf", "sizeBytes": 1, "mediaType": "application/pdf" }
```

1. Check the vault state, the login of the file (03, section 10), the fields, the type and L11, in this order. A size of 0 gives `invalid_field` with `sizeBytes: too_small`. The type is one of the three texts of 3.1, letter by letter.
2. Clean the name: Unicode NFC; remove all signs that nobody sees (Unicode kinds "control" and "format", so also the signs without width and those that turn the direction of the text), line ends and halves of a character; keep only the text after the last `/` or `\`; each kind of space becomes a normal one; no space at the start and the end; cut after L23. `.` and `..` count as empty. The joiner U+200D is a sign of the kind "format" and goes too: a few pictures and scripts look different then, but the file is the same. A name is never refused. An empty name becomes the text key `upload.no_name` in the UI, never an invented name.
3. In one transaction: lock the row of the vault, check L13, then L16 and L15, insert the upload in state `RECEIVING` with its data key, and a deletion task `PLANNED` for this upload, due after L18. A repeated request with the same key checks no limit again.

Why a deletion task: the state of an upload is locked, so a background job cannot see which uploads are unfinished. The planned task is readable and holds the `sub` that the deletion needs.

One request announces one file. So one bad file never stops the others.

### 3.4 Step 2: send the content

`PUT /api/uploads/{uploadId}/content`, `Content-Type: application/octet-stream`, `Content-Length` must be there and equal to `sizeBytes`. Before the first byte is read, the service checks L14, L11, the state of the upload, this length and L15 (3.2), in this order. A missing or other length gives `size_mismatch`.

```text
request body
  -> count bytes (stop above the announced size)
  -> check the first bytes (max 1,024)
  -> SHA-256 of the readable bytes
  -> add zero bytes up to the padded size (Padme, 02)
  -> streaming lock, parts of 1 MiB (01)
  -> S3 PUT with a known length
```

Rules:

- The code pulls the stream in one thread. A class `LockingInputStream` reads max 1 MiB, locks it and gives it on. There is no pipe and no full copy in memory. Memory per stream: max 8 MiB (T).
- `UploadStream` does the steps up to S3. It reads the first bytes before it writes a row or sends a byte. If the body is already too short or too long there, the code is `size_mismatch` and not `file_type_refused`, because only the second one deletes the upload.
- The length after the lock can be calculated from the padded size. S3 needs it before the first byte.
- The S3 client does not repeat this PUT, because the stream cannot be read twice. A storage error gives `service_unavailable`; the browser sends the file again.
- A storage that takes no part of the file for L83 is such an error too. The wait for the browser does not count, so a slow line can finish (section 4).
- No multipart, no temporary file, no `Files.*` call. The proxy must not buffer the body on disk: `proxy_request_buffering off` for this path (09).
- Before the PUT to S3, a short transaction inserts the row in `vault.stored_object` as "not finished". So an object without an owner is always known, and `ObjectPurge` deletes it.
- No database transaction is open while the stream runs.
- A body without a new byte for 30 seconds, or one that needs more than 15 minutes, counts as a browser that stopped (part 03, section 7.3).
- L14 is counted in the memory of the one instance (TD3).

After the last byte, one transaction:

1. Check the session row. Lock the row of the vault (`Vaults.holdRow` in `StoredObjects`), and only then the data key and the row of the upload (rule R4). With a new key of the vault: `vault_locked`. Check that the state is `RECEIVING`, and check L15 again.
2. Cancel the planned deletion task in this same transaction, so a finished upload is never deleted by its old task. If it already runs, or if the upload is gone: `state_conflict`.
3. Store the data key of the file, mark the stored object as finished.
4. Write the upload content with hash, true size and state.
5. Insert one document over all pages (8.1).
6. If the file is not an exact duplicate (11.1), create the job `SCAN`. The state is then `READING`, else `STORED`. Not built yet: the job comes with artyomsv/scrivener#378 and the check for a duplicate with artyomsv/scrivener#481. Until then the state is always `STORED`.
7. Write `UPLOAD_STORED` to the access log.

Then the service adds the document to the index and the change feed.

| Event during the stream | Result |
|---|---|
| Browser stops, or the size is wrong | `size_mismatch` if an answer is still possible. The object is purged. The upload stays `RECEIVING`; the PUT can be repeated until L18 |
| The vault is full at the end (L15) | `vault_full`. The object is purged. The upload stays `RECEIVING`; the PUT can be repeated until L18 |
| S3 has a fault, or takes nothing for L83 | `service_unavailable`. The object is purged. The upload stays `RECEIVING`; the PUT can be repeated until L18 |
| Wrong first bytes | `file_type_refused`; nothing was sent to S3. The upload is deleted at once, but only while it is still `RECEIVING` |
| Vault locks | The last transaction answers `vault_locked`. The object is purged. The user sends the file again after the unlock |
| Second PUT after success | `state_conflict` |
| Two PUTs at the same time | The first end wins; the second gets `state_conflict` |

The browser sends `X-Docvault-Activity: user` only with the requests that a person started directly (drop or choose files). The rest of a long queue does not extend the idle time. Files that were not sent before the lock stay in the list of the page and continue after the unlock (08).

### 3.5 Content of an upload (locked)

| Field | Type | Meaning |
|---|---|---|
| `name` | text | Cleaned file name |
| `mediaType` | text | From the first bytes. It never changes: a `SCAN` that finds another type gives `result_invalid` |
| `trueBytes` | long | Size before padding |
| `sha256` | 32 bytes | Hash of the original |
| `objectId` | `ObjectId` | The stored file |
| `readingState` | text | README 9.5 |
| `pageCount` | int, optional | Missing before `SCAN` |
| `pages` | list, optional | Per page: has a usable text layer, width, height |
| `problem` | failure code or `cancelled`, optional | Why `FAILED` or `BLOCKED` (README 10.3) |
| `unreadablePages` | list of int | Pages where OCR failed |
| `statement` | text, optional | `FOUND`, `IMPORTED`, `INVALID` (bank tax statement) |

02 fixes the stored JSON. The test of 02 must cover each field here.

### 3.6 State of the reading

`readingState` changes only in a transaction of an open vault. A job can fail while the vault is locked. So `IntakeRun` also looks at finished and failed jobs of the vault at each unlock and sets the state of their uploads. Until then the user cannot see the upload anyway.

```text
RECEIVING -> STORED -> READING -> SPLIT_REVIEW -> READING -> READ
                         |                           |
                         +-> FAILED <----------------+
                         +-> BLOCKED (end)
FAILED, READ, STORED -> READING   by POST /api/uploads/{uploadId}/read
FAILED -> READING                 by POST /api/jobs/{jobId}/retry of a job of the upload
each state after RECEIVING -> BLOCKED   by virus_found, also of an old job
```

"Read again" makes a new `SCAN`. In the same transaction `readingState` is `READING`, `problem` is gone, and `jobIds` holds only the ID of this new job. It is refused with `state_conflict` in `RECEIVING`, `READING`, `SPLIT_REVIEW` and `BLOCKED`. Checked values stay (9.5).

**Number of pages.** The original does not change, so its number of pages does not change either. But the first number can be wrong.

- "Try again" keeps the number. Another one ends as `FAILED` with `result_invalid`.
- "Read again" removes `pageCount` and `pages` in the transaction that starts it, so the new `SCAN` may set another number. Not when a person has split the upload or checked one of its values: their pages must stay where they are. Then the number stays, and another one gives `result_invalid`.

**"Try again" of a `SCAN`** (`POST /api/jobs/{jobId}/retry`) changes the upload in the transaction that makes the new job: `readingState` is `READING`, `problem` is gone, and the ID of the new job takes the place of the old one in `jobIds`. So the end of the old job, if it still comes, changes nothing. It is refused with `state_conflict` when the upload is not `FAILED`, or when the old job is not in `jobIds`.

**A cancelled `SCAN`** makes its upload `FAILED` with the problem `cancelled`. The person can have stopped it, but also a key change of kind `REENCRYPT` (01, section 16.3). So the text for the user does not say who it was.

A failure of `SPLIT` or `EXTRACT` does not make the upload `FAILED` if the text is there. The upload becomes `READ`, `problem` holds the code, and the page offers "find values again" or typing by hand.

### 3.7 Progress of a large import (FR-34)

- Progress = finished pages / known pages of all uploads in `READING`.
- Time estimate = open pages x mean seconds per page of the last 20 finished `OCR` jobs of this instance / units that run in parallel (L36). With fewer than 3 finished jobs, the UI shows no estimate. It never shows an invented one.
- "N tasks wait for unlock" = number of jobs in `WAITING_UNLOCK`. It works after the login, also with a locked vault. FR-34 says "documents", but a locked vault does not show which job belongs to which document. So the app counts tasks.
- A job that waits continues at the next unlock. Finishing an import after the lock is the open decision D14. This part works with both answers; the design is only in 04.

---

## 4. File storage

Package `docvault.service.storage`. Only this package talks to S3.

```java
public interface ObjectStore {
    void put(ObjectName name, long length, InputStream locked);
    InputStream open(ObjectName name, long maxBytes);
    void deleteAllVersions(ObjectName name);
    List<ObjectName> list(Optional<ObjectName> after, int max);
}

/** The bucket "control". */
public interface DeleteList {
    void add(LocalDate day, UUID name, byte[] entry);
    List<DeleteListFile> before(LocalDate day, Optional<DeleteListFile> after, int max);
    void delete(DeleteListFile file);                        // all versions, confirmed by a list
}
```

| Kind of object | Owner record | Count |
|---|---|---|
| Original file | `upload` | 1 per upload |
| Page text | `page_set` | 1 per page set |
| Page image | `page_set` | 1 per page |
| Index file | `index_snapshot` | about 10 to 40 per vault (T) |
| Job result and outputs | `job` | until the intake |

- Object names are random (README, section 6). They hold no vault ID.
- Each page image is bound to its page: the page set holds its object ID, size and SHA-256. After opening, the service compares the hash. So two locked images of one page set cannot change places without notice. A difference gives `internal_error` and `SECURITY_ALARM`.
- Job outputs are locked with the key of the attempt. The intake opens each image, locks it with a new data key and stores it as a new object. One image at a time is in memory.
- Faults have fixed names without the text of the server (`StoreFault`). All of them become `service_unavailable` for the browser. Exception: `source_broken` says that the stream of the caller broke or had another length, so the caller gives its own code (3.4). S3 never gets a complete request for such a stream, so no object is made.
- `wrong_bucket` is no fault of S3: it answered, but the marker of the bucket is missing or is not ours. `put`, `deleteAllVersions` and each write or deletion of the delete list give this fault and send nothing (02, section 12.4).
- The guard also closes for the fault of one lost answer of S3, for about 5 s until the next question. An upload in this time gets 503 `service_unavailable` with `Retry-After: 5` before its first byte is read. Its row stays `RECEIVING`, so the browser may send the bytes again.
- Each request is sent once. Time limits: connect 5 s, each wait for an answer 10 s, a whole call 15 s, a whole `put` 30 min (T). The browser sends the bytes of a `put` at the same time, and L18 is longer.
- **A storage that stops in the middle (L83).** It can hang with an open connection, or go away without a word. Then a write waits in the socket: the 10 s count only while the client reads, and a thread in a write of a socket hears no interrupt. Without an own limit, only the 30 minutes of the whole `put` ended it, and so long it kept its connection. So `WatchedHttpClient` looks at each request with a body. It counts the time from the moment when the client has a part of the body until it asks for the next one. In this time only the storage has the turn. After 30 s it cuts the connection from another thread. This ends the write, and the connection is free. The try gets `DELETE_PENDING` like each failed one (02, section 12.2).
  - Why 30 s: the same as for a browser that sends nothing (03, section 7.3). Linux sends a lost packet again after 0.2, 0.4, 0.8 s and so on, so a break of the network of up to 25 s can still end well. And the answer reaches the browser before `web` gives up: nginx waits 60 s for the service.
  - A slow storage is not cut while it goes on. By the rules of Linux, a waiting write goes on only when about a third of the send buffer is free. This buffer has max 4 MiB by default. So a storage that takes less than about 1.4 MB in 30 s can be cut (computed, not measured). At this speed a file of L11 would need 18 minutes, more than the 15 minutes for a body.
  - After the last byte, the 30 s also hold the rest of the write and the answer. The wait for the answer alone has its 10 s.
  - A download needs no new limit: each wait for bytes of S3 ends after 10 s, and the answer is `service_unavailable` or a cut. The code reads from S3 only when the client has taken the parts before. So the wait for the person does not count here either.
- **Connections.** Each client of S3 has max 50 connections at the same time, the default of the AWS library 2.61.1. A `put` holds one as long as the browser sends, so 50 slow uploads of all users together take all of them. The next call waits max 10 s for a free one, and then it is `service_unavailable`.
- Only TLS. `docvault.storage.ca` names the file with the CA of the server; without it the public CAs of the image count. The bucket is in the path, not in the host name.
- `open` refuses an object above `maxBytes` before the first byte, and an answer without a length. For a file of a vault, `maxBytes` is the exact size of its row. So a longer file is a changed file (section 4) and never `service_unavailable`, which would tell the person to try again for ever. An early `close` cuts the connection and does not load the rest.
- `deleteAllVersions` asks for the versions again after the deletion. It ends only when the list is empty.

**A download waits for each write.** The code reads one part of max 64 KiB and writes it. It reads the next part only when the queue of the connection to the client is not full, so the memory holds only a few parts. For the browser, a `StreamingOutput` of Quarkus REST waits like this, but only together with `PacedOutput` (below). Memory per download: max 8 MiB (T), also when the client takes nothing. A REST method never returns an `InputStream`: Quarkus REST then reads faster than the client takes, and the bodies fill the memory. This rule is for originals and export parts, and also for the inputs that `vault-service` sends to a sandbox (04).

Measured on a GitHub machine with files of 50 MB ([run](https://github.com/artyomsv/scrivener/actions/runs/51478162346)):

| 8 downloads at once | Growth of the memory |
|---|---|
| Method returns an `InputStream`, heap 512 MiB | 634 MiB |
| Wait for each write, heap 512 MiB | 129 MiB |
| Wait for each write, heap 40 MiB | 12 MiB, all complete |

With an `InputStream` and a heap of 40 MiB, already the second of two single downloads was cut after an `OutOfMemoryError`.

**Quarkus alone waits too late.** Its stream gives each write to the thread of the connection as a task, and only this thread finds out that the queue is full. Until its turn comes, the stream takes any number of bytes, up to the whole file. So `PacedOutput` ends each write only when this thread has done it. Each large body goes through this class.

Measured on GitHub machines with an original of 40 MB and browsers that read nothing ([run](https://github.com/artyomsv/scrivener/actions/runs/52922638255)). The storage of this test is in memory, so the buffers of the S3 client are not in the numbers:

| Read from the storage | Quarkus alone | With `PacedOutput` |
|---|---|---|
| 1 download, 120 times | 3.1 to 16.8 MB | 3.1 MB each time |
| 8 downloads at once, together | 124 to 318 MB | 25 to 29 MB |
| 1 download, the thread of the connection stands still | 40.9 MB, the whole file | 1.0 MB |

Of the 3.1 MB, about 2.6 MB are in the operating system: 2.5 MB in the socket of the service and 0.1 MB in the socket of the browser.

**Delivery to the browser.** The original has `Content-Disposition: attachment` without a file name, and `Content-Type: application/octet-stream`. The browser never shows an original inside the app. The page takes the name from the document data. A page image is sent as `image/png` or `image/jpeg`, the type that we made. All have `Cache-Control: no-store` and `X-Content-Type-Options: nosniff` (03).

**A changed file.** The last byte of an original goes out only when the whole file was right. A part that does not open, or another size than in the record of the upload, gives the alarm `object_changed` and a line `SECURITY_ALARM` with the ID of the document in the access log. Before the first byte the answer is `internal_error`; after it, the connection is cut. A fault of S3 is no alarm: `service_unavailable`, or a cut.

**A download is in the access log.** It writes one line `DOCUMENT_OPENED` with the ID of the document and without its name, by the rule of section 10: once per document and vault session. So a download after the opening of the same document writes no second line, and one without an opening is seen on the page Activity. The transaction that reads the rows writes the line as its last step, before the file is opened. If the line cannot be written, the answer is `internal_error` and no byte goes out. A refused download (`not_found`, `state_conflict`, `vault_locked`, a record that does not open) writes none. A fault of the file or of S3 after the line leaves it: it says that the session asked for the file. It also stays when the document is deleted or the vault is locked after the line and before the file is opened. `HEAD` on the same path writes the line too, although no byte of the file goes out: the answer tells the size of the original, and a line too many is better than one too few. The app never sends it. The transaction locks only the row of the session, for a short time, and no transaction is open while the file goes out. So a download waits for no deletion and no deletion waits for a download. When the document is deleted while its file goes out, the download can still end well.

---

## 5. Scan (`SCAN`)

Program `docproc`, sandbox A. The packet holds the data key of the file, its true size and the limits.

Order. Each step stops the job on an error:

1. Open the locked file into memory. Cut the padding by the true size.
2. Age of the virus signatures, by the date of `daily.cvd` (04, section 20.4): older than L40 gives `signatures_too_old`.
3. ClamAV scans a known marker and the file in one run. The file is clean only if the marker is `FOUND` and the file is `OK` (04, section 20.4). A hit in the file gives `virus_found`. The name of the virus is not sent, because it is not in the fixed list of codes.
4. Find the real type from the content. It must be PDF, JPEG or PNG: else `file_type_refused`. An empty file has no type and gives the same code, already before step 3. A PDF begins with `%PDF-` in its first 1,024 bytes, with nothing but white space, zero bytes or a byte order mark before it. So a program or a packed file with a PDF in it is refused.
5. PDF: open it. Each locked PDF gives `file_has_password`, also when only the owner has a password and nobody needs it for reading: the virus scan does not see each file of this kind (04, section 20.4). artyomsv/scrivener#1183 changes this before the first real papers. A structure that cannot be read, a PDF without a page and a picture without a size in its header give `file_damaged`.
6. Count the pages: more than L12 gives `too_many_pages`.
7. Page size: a side above 5,000 mm (T), or a picture above 100 million pixels (L47), gives `page_too_large`. The test uses the size in the header, before the picture is unpacked. A side of exactly 5,000 mm is permitted. The entry `UserUnit` of a PDF does not count, because PDFium does not use it.
8. Per page: test the text layer (6.1). Look for a bank tax statement (attachment or barcode on the first pages) and report only "found" or "not found".

Steps 4 to 8 run in the pdf worker (04, section 20.2). It gives type, pages and sizes first, and then one line per page. `main` ends it when one of these times (T) is over: 20 s for its start, 20 s for the first answer, 10 s for each page, 50 s for the file. It may use 2 GiB of address space, half of the memory of the sandbox (L38).

- A worker says that it is ready before it opens the file. Without this word the fault is ours: `internal_error`.
- No first answer after it, or a worker that dies before it: `file_damaged`.
- A page that takes too long or ends the worker has no usable text layer, so OCR reads its picture. A new worker goes on with the next page.
- When the time of the file is over, all pages that nobody looked at count as pages without a text layer.
- A blank page counts as usable, because it needs no OCR.
- An answer that breaks the form or a limit gives `internal_error`. So does a new worker that says something else about the file than the first one.

PDFium believes the number of pages in the file. A file with more pages than its number would lose a part of a paper, and nobody would know. So the worker also counts the pages itself, in a copy without the numbers. More pages than the number: `file_damaged`.

PDFium gives 0 for about a million pages or more, and this is `file_damaged` too.

**A page whose content cannot be unpacked** looks blank to PDFium here, or shows only its first part, and its text counts as usable. The step that makes its picture finds it (6.3). The page then gets `source: "NONE"`, so nobody takes a part of the text for all of it.

Result: `mediaType`, `pageCount`, `pages[]`, `statementFound`, `signaturesAt` (the date of the virus signatures; it is checked and not stored).

Intake of `SCAN`:

1. Compare the result with itself and with the upload. A sandbox wrote it, so it can be wrong. The job and the upload are `FAILED` with `result_invalid` when one of these is not true:
   - It has 1 page to L12, and one entry for each page, in order.
   - It has the type of the upload, and the number of pages that the upload already has (3.6).
   - Each size is above 0 and has max 20 digits, also behind the point. This is checked first: a number like 1E-1000000000 is short here and fills the memory when somebody writes it out.
   - A side of a PDF page has max 5,000 mm. A picture has whole pixels, and max L47 of them.
   - A picture has one page, no text layer and no bank tax statement.
   - `signaturesAt` is a real date. It is max L40 before the start of the attempt and max one day after it (T), as in 04, section 20.4. The program looks at the age after this start, so with equal clocks a good result is never too old here.
2. Check L16 for pages. Above it: job and upload are `FAILED` with `vault_full`.
3. Set `pageCount` and the range of the document.
4. Make one `OCR` job per 40 pages (L30): 1 to 40, 41 to 80, and so on. Make `STATEMENT_IMPORT` if a statement was found (S).

The upload of a failed `SCAN` is `FAILED` with the code of the job in `problem`, and what an earlier reading found stays.

**A job that ends late.** A result or a failure changes the upload only when the upload is in `READING` and the job is in its `jobIds`. There is one exception: `virus_found` counts from each job of this upload, also from an old one, because the file is the same. It gives `BLOCKED` from each state after `RECEIVING`. A blocked upload stays blocked.

What the caller of these rules does (`ScanOutcome` stores nothing):

1. It locks the row of the vault first and then the row of the upload. In this transaction it counts the pages of all other uploads for L16, without this upload.
2. The upload comes from the locked work description of the job, never from the result. Job, upload and open vault belong to the same person. Else nothing is written: a file that waits never goes to another person.
3. It checks the schema before it makes a record of the result.
4. It ends the job in the same transaction, with the number of the attempt. When this changes 0 rows, it rolls back.
5. A late job that changes nothing still gets its end and loses its result secret.
6. When the upload is gone, it ends the job and writes nothing else.
7. It adds the IDs of the new `OCR` jobs to `jobIds`.
8. When the upload becomes `BLOCKED`, it cancels all other jobs of the upload in the same transaction.
9. When the upload becomes `BLOCKED`, it also calls `CopyMarks.moveFrom` with all documents of the upload (11.3), in the same transaction. The order is: the rows of step 1, then the rows of all jobs that steps 4 and 8 change, in the order of their IDs, then `moveFrom`, then the upload. So all rows of records are locked before the first data key (02, rule R4).

After `virus_found` the upload is `BLOCKED`. Its content cannot be downloaded, read, exported or sent to a sandbox. Only delete is possible (`state_conflict` for all else).

---

## 6. Text, places and page images

### 6.1 Text layer or OCR

A page skips OCR only if its text layer is usable. All tests must pass. Spike 2 confirmed the values: no page of its sets was chosen wrong ([record](../spikes/spike-2-ocr.md)). The sets do not show where the exact borders must be.

| Test | Value |
|---|---|
| Characters on the page | at least 50 |
| Characters that are letters, digits or usual signs | at least 95% |
| Characters without a known Unicode value | max 1% |
| Text that is invisible, outside of the page or smaller than 2 points | max 5% |
| Pictures cover more than 50% of the page, and the text layer has fewer than 300 characters | then use OCR |
| Text that is more than 0.1 degrees off a full turn | max 5% (T) |
| Form fields and notes that the page shows | none, else use OCR |

How the tests count (`docproc/docproc/text_layer.py`):

- White space counts in no test, because a PDF reader adds some of it by itself.
- Usual signs are the Unicode categories L, M, N, P and S: letters with their marks, digits, punctuation and symbols.
- A character has no known value when the font names none, and also when its value is 0, U+FFFD, a private one or half of a pair. The same counts for a value whose NFC form is above U+FFFF: the page text cannot hold it, so OCR may read more. In the text it becomes U+FFFD, so it never looks like a good one.
- A character counts once as hidden, also when two of the three reasons fit. Outside means: no part of it is on the page.
- The part under pictures is counted on a grid of 100 x 100 cells. Two pictures on one place count once.
- Hidden characters of a usable text layer are left out of the text. A person who compares the text with the picture could not see them.
- The text of a form field or a note is on the page, but PDFium does not put it into the text layer. A link counts only when it has a picture of its own. A filled form would lose all its values. A field that is hidden or has no size does not count.
- On a page that is not straight, the end of a line is as high as the begin of the next one. An amount would come into the wrong row.
- The tests do not see white text, text under a picture, and text in a layer that is switched off. They also do not see a font whose letters are much smaller than its size says: its rows can become one.

**Reading the file** (`docproc/docproc/pdf_page.py`). PDFium reads the page, through pypdfium2. The library has no engine for scripts.

- Only the visible part of the page counts (crop box).
- PDFium gives one sign for a hyphen at a line end. It becomes `-` and a line end, as on the page. The index joins the word later (15.2).
- A page with too much on it needs OCR, and nobody looks at each part: more than 200,000 characters, 50,000 words or 5,000 blocks (L75), or more than 200,000 parts (pieces of text, lines, areas, pictures and forms), or more than 10,000 fields, notes and links (T). With too many parts the page counts as covered by one picture, so 300 characters still save it from OCR.
- **No number is guessed.** When a number has two readings, the page gives no text and goes to OCR. The reading says why. This is so in these cases:
  - Two digits of one text have a gap of more than 0.05 of the smaller size between them, and the other gaps of the number are smaller. For two texts any gap from 0.05 to 0.15 is enough.
  - A number ends at its point and more digits come right behind it (`1'234.` and `50`).
  - Two or more small digits stand higher, lower or on the line right behind a number, up to 1.0 of its size: they can be its cents (`100` and a raised `50` or `.50`). One raised digit is the sign of a note, but not behind a point (`0.` and a raised `5`).
  - Digits of two sizes touch.
  - Two digits that stand alone have a gap below 3.0, or three or more stand on one line with any gap. White space of the file between two of them says that they are two numbers. The page number `1 / 3` is no doubt when nothing else is on its line. A form can have a box for each digit. A row of columns with one digit each goes to OCR too.
  - A point, a comma or a sign for thousands stands alone between two numbers.
  - Two numbers stand on each other.
  - 1 to 3 digits and then 3 digits have a gap that is as wide as a letter, and the file has no space there. `1 000.00` and a quantity beside its price look the same then.
  - A number stands a little beside its line and fits to another line too, or it touches a text of another line. Or a large number stands beside two lines of small text.
  - A number is not straight. There are no gaps to measure.
- **What this reader guarantees, and what not.** It does not join, tear or move a number in the cases above and in all pages that our tests make. It is no proof for each strange page. Known limit: two single digits with a gap of 3.0 or more stay two numbers, also when they are one number in very wide boxes. So do two boxes with white space of the file between them: the texts `1 ` and `2 ` give `1 2`. White space does not help when three digits stand alone. A new strange shape becomes a ticket. The real protection is the check by the person beside the picture, and the comparison of sums.
- **What stays in parts.** A minus can stand apart from its number: `- 100.00` and `100.00 -`. So can the begin of a number with a gap behind its sign for thousands: `1' 234.50` stays two words. A program that reads values must look at the word before and behind a number. When it is not sure, it asks the person.
- Text in another direction than the page passes the same checks, as if the page is turned to it.
- **Words come from the places of the letters.** White space in the file ends a word. So does a letter that stands more than 0.1 of the size of the text higher or lower, or more than 0.15 of it before the begin of the last letter. So `100` with a raised `2` of a note becomes `100 2` and not `1002`.
- White space that PDFium adds by itself is only a hint. Some programs write each letter as a text of its own, and there PDFium adds line ends in the middle of an amount. A gap ends a word above these parts of the size: 0.05 with an added space, 0.15 with an added line end, a hidden character or the begin of a new text in the file, 1.0 with no hint (wide lettering inside one text). Text that is not straight has no gaps to measure, so there the added white space counts.
- Letters that touch on one line are one word, in whatever order the file has them, but never across the white space between two words that follow each other in the file. Two numbers with less than 0.05 between them, and no white space in the file, become one: nobody sees such a gap. An "f" can also join the number behind it (`Tarif7`) if the file has no white space there: its ink goes into the gap. The number stays whole.
- Each letter gets the same height, 1.2 times the size of the text. The heights in the font are not used: with a bad font, one line is as high as three, and rows of a table become one.

**Upright** (`turn.py`). The direction of the most visible characters says how far the page is turned. With fewer than 50 of them, the turn in the file (`/Rotate`) counts. It also wins when it has the same number as another direction. A line that is more than 0.1 degrees off a full turn has no direction, like a mark across the page. A page with too much on it also takes the turn in the file. The turn of a scanned picture is not found here (6.2).

**Time.** The 120 s of L46 are for the whole page. They need a process that can be killed: a signal of Python waits until PDFium comes back. Measured on a GitHub machine with one page in its own process ([run](https://github.com/artyomsv/scrivener/actions/runs/51952832033)):

| Page | Result | Time | Memory |
|---|---|---|---|
| 199,000 characters | text layer | 6.16 s | 145 MiB |
| 179,000 letters that are each a text of their own | text layer | 4.26 s | 198 MiB |
| Table with 900 rows and 40 columns | text layer | 5.31 s | 150 MiB |
| One word of 180,000 letter marks | text layer | 4.35 s | 158 MiB |
| 7 lines with 2,000 numbers each | text layer | 1.19 s | 57 MiB |
| 99,000 words | OCR | 4.53 s | 192 MiB |
| 1,000,000 characters | OCR | 0.25 s | 130 MiB |
| 200,001 pictures, or 200,001 areas | OCR | max 0.13 s | 94 MiB |
| 10 forms that each draw 10 forms, 14 times | no end; the process is killed | | |

NFC of 200,000 letter marks takes 0.01 s with the Python of the image. Python 3.12.13 needed 22.7 s, because its time grew with the square. A test sees it if this comes back.

A page without text and without marks is a blank page. It is found **before** OCR, so it costs no OCR time. It gets an empty text and is not an error.

A hostile or bad PDF can still show one number and hold another in the text layer. Two measures: the person checks against the picture (rule 2), and a second OCR of the amounts. It takes 0.57 s per page (spike 2, [record](../spikes/spike-2-ocr.md)). Not decided: if we add it.

### 6.2 OCR rules

- The language is always set: German first, then English. A test fails if the list is empty.
- The engine is RapidOCR, chosen in spike 2 ([record](../spikes/spike-2-ocr.md)). The format below does not depend on it.
- RapidOCR runs without its step that turns single lines by 180 degrees (`use_cls` off). With this step it read some lines upside down and lost their digits.
- The page is first made upright. All places belong to the upright page.
- Each page has a time limit of 120 s (L46). A page that fails is stored with `source: "NONE"` and its image. The other pages continue. If all pages of the job fail, the job ends with `ocr_failed`.
- `ocrPages` of the packet are not read again as a text layer. Each other page is: if it needs OCR after all, or its worker dies, it goes to the engine too. The text comes from a worker of its own, with 2 GiB of address space, max 30 s (T) and 8 MiB for each page. All steps of a page share its 120 s: the engine gets what the text layer left, and the picture gets what the engine left.
- `main` checks each answer: the fields with the schema, and the words with the same rules in our own code, because the schema needs about 14 s for 50,000 words. `firstPage` to `lastPage` must be 1 to 40 pages and hold all `ocrPages`, else `packet_invalid`.
- **A bad answer or a bad page.** An answer with a bad form (it breaks the schema, a limit or a rule of 6.4, or it is for another page) ends the whole job with `internal_error`. So does a picture with another turn than its text, and a worker that does not start. The reason: a worker is broken, or a file has taken it over. This holds for the text worker and for the engine. A page that nobody can read, or whose worker dies or needs too long, costs only this page.
- Models come from the image, pinned by hash. Nothing is downloaded.

### 6.3 Page images

| Property | Value |
|---|---|
| Size | Longest side max 2,000 px (L19). Smaller pictures are not enlarged. A page of a PDF is drawn with max 300 dpi (T) |
| Turn | The same as the text of the page. Without a text: `/Rotate` of the PDF, or how the camera was held (Exif). A mirrored photo is mirrored back |
| Format | PNG if it is below 500 kB (T), else JPEG with quality 85 (T) |
| Max size | 2 MB (L19). Above it: quality 70, then a smaller side |
| Data in the picture | Pixels only. No place, camera or author data, no colour profile. See-through parts become white |
| Form fields and notes | They are in the picture, so OCR and the person see them. PDFium does not draw a field that the form of the file does not name. Files that somebody has split often have such fields. So the worker draws the page once more with all fields as notes and joins both drawings: of each pixel the darkest one counts, for each of the three colours |

The picture is made by a worker of its own, with 2 GiB of address space and the time that its page has left (6.2). `main` checks the picture again: its type, its size, its bytes, and that it has only the parts that pixels need.

**A page that nobody can draw** (damaged, or too slow) gets a white picture with one pixel, `drawn: false` and `source: "NONE"`, also when it has a text layer: nobody could compare this text with its page. More than 100 million pixels (L47) end the job with `page_too_large`.

**A part that is lost** makes its page one that nobody can draw. PDFium leaves such a part out and gives no fault, so a scan would be a white page, and the person would take it for the paper. Only a small broken picture is an exception, see "A small broken picture" below. So the worker looks at the page before it draws. PDFium writes a copy of the file in one plain form, and our own code follows the names that the page really uses: content, forms, notes, fill patterns, masks, fonts and drawn letters.

**Only good shapes count.** Our code does not keep a list of faults. It knows how the good parts of a page look, and a page that has anything else is "not sure". **This does not find all lost parts.** What it cannot see is in the list "can be white or wrong" below.

| Rule | What it means |
|---|---|
| Each object is there | Whatever the page leads to is in the file and is not `null`. Only the words below are left out |
| Each value has a good kind | For each kind of part, a table in `pdf_shapes` names the words that we know and the kinds of value that are good: a number, a name, a list with its length and order, or another part. PDFium reads many wrong values as 0 or as "not there" |
| No word is unknown | A word that is in no table can change the picture. So a wrong letter in a word is found too |
| No word is missing that PDFium needs | The table marks these words, for example the size of a form or the widths of a font |
| A name stands in its place | The PDF rules let a name be an object of its own. But PDFium does not follow each such reference: a field with `/Subtype 30 0 R` is not drawn at all. The same for `true` and `false` |
| A list is whole | It has the length that its kind needs, and lists that belong together have the same size: widths and letters, colours and limits, a function and its inputs, the packings of a part and their words. A colour that stands next to another part has as many numbers as the colours of this part: behind a mask (`/BC`, and only in a grey, in RGB or CMYK, because PDFium takes black for each other kind), around a gradient (`/Background`), or mixed into a picture (`/Matte`). The mix of a measured colour (`/CalRGB`) has 9 numbers: with 3 of them white paper is black. A function that changes each colour (`/TR`) takes one number and gives one, and a state has one of them or four. When only one of `/Filter` and `/DecodeParms` is a list, PDFium does not read the words, and a fax gets other lines |
| A name in the content is in its list | Pictures, fonts, patterns, states, colours and gradients. A part with a list of its own uses this one, and when it is lost, PDFium takes the list of the page: `1234` in place of `7834` |
| A place has a size | A form, a look or a pattern with the size 0 draws nothing. The same for a `/Matrix` that makes everything flat. The place of a note (`/Rect`) can be empty: a hidden signature has such a place. So a stamp with an empty place is not drawn, and it is no fault |

**Words that do not count.** PDFium does not draw with them, so nobody looks at their value:

- Words for people and other programs: `Metadata`, `PieceInfo`, `LastModified`, `ID`, `AF`, `Lang`, `Name`, `Measure`, `PtData`, `StructParent` and `StructParents`. Also each word with a dot, a colon or a low line, like `/PTEX.FileName`: no word of the PDF rules has one.
- Words for print: `OPI`, `Intent`, `RI`, `ProcSet`, the edges of the paper, and what a state says about black ink and dots.
- Sizes that PDFium finds itself: `Length1` to `Length3`. And `ToUnicode` of a font whose letters are drawings.
- `OC` and `Properties`: layers. They are named below.
- In a note: who wrote it, when, what a click does, and words that PDFium does not use when it makes a look. Its colours, its turn and its text (`/MK`) and the first line of a list (`/TI`) do count.

**What the tables cannot say** has its own check:

| Part | How it is checked |
|---|---|
| Content, font files, maps of letters, functions, tables of colours, gradients between corners | Our code unpacks them to their end and compares the check sum. Content that looks packed, but does not say so, is refused |
| The numbers of a function, a table of colours or a gradient between corners. When some are missing, PDFium paints white or black, or only the first corners | `pdf_data` counts them: size, bits and outputs of a function; colours of a table; corners, rows or curved pieces of a gradient, to the last bit. A small program (`/FunctionType 4`) has only words that we know, and each block is whole. A map of letters has its end |
| A colour that the page puts in place of a usual one (`/DefaultGray`, `/DefaultRGB`, `/DefaultCMYK`) | It has 1, 3 or 4 numbers, like the one in whose place it stands. Else PDFium reads 3 bytes for each grey pixel |
| A page, its names, its size and its turn. PDFium goes up from the page by `/Parent`, and believes each list how many pages it has | Our code goes down to the page. Each `/Parent` and each `/Count` must agree |
| A page without content, whose lists name something to draw. An empty list (`/Contents []`) is the same | It is refused. A page that is really empty names nothing. **A content stream that is there but has no sign in it counts as good**, also when the lists name a font or a picture: the page is white. The empty back of a sheet can be written like this, and nobody can say that something was there |
| The own look of a field (`/AP`). When it is lost, PDFium puts a new one in its place as soon as it reads the form, and the picture of a button is gone | The worker writes one more copy before PDFium reads the form. There each field of the page that has `/AP` must have a look in it (`/N`) |
| A picture that PDFium cannot load, also a mask or one in a pattern | All pictures and fonts of the page come once on a test page behind the copy, and PDFium must load each. This page is only in the memory of the worker |
| The size of a picture. PDFium cuts a picture that is larger than the PDF says | The size inside of a JPEG, JPEG 2000 or JBIG2 is the same as `/Width` and `/Height`. A JPEG has as many colours as the PDF says, and a JPEG 2000 as many or one more, for what is see-through |
| The bits of a JPEG 2000. PDFium makes 8 bits of each colour, but counts with the bits that the PDF says. The PDF rules let it say nothing, and then the picture gets white or black | As soon as a colour is turned, hidden, taken from a table or changed by an ink, a profile or the page, the PDF must say 8. With a table of colours it says the bits that the picture has, max 8. Three colours cannot be turned: PDFium does not do it |
| The end of a JPEG. PDFium draws the rest of a cut one grey | The sign for the end stands behind the last part with pixels |
| The rows of a picture. PDFium draws missing rows white in a mask, with turned colours and in printing colours | The bytes of Deflate, LZW, run-length and plain pictures are counted: not fewer, and max 4 more. With a predictor, its row has the size of the row of the picture, and the predictor of a TIFF has 1, 8 or 16 bits: with 2 or 4 PDFium draws other pixels. For a fax our code reads each row, but makes no pixel: as many rows as the PDF says, and each ends at the last column |
| The tiles of a JPEG 2000. PDFium leaves out a missing one | Each tile is there, with as many parts as it says |
| A JBIG2 picture that breaks. Office scanners use this form, and PDFium draws it white from the break on | Each part of it says how long it is and which parts it needs. All must be there, with one page. One part must draw, or the page has the sign for its end |
| A font. PDFium takes another one when a part is missing, and draws for example `9` in place of `T`, or nothing | PDFium loads the file of the font and takes no other one. A font that says that it is a part of a font brings its file. A font without `/Encoding` has signs of its own or is one that each reader has. In a drawn font, each sign with a width has a name in `/Differences` and a drawing with this name. A name that comes only from `/BaseEncoding` does not count: PDFium uses it, but our code does not know these names |
| The map from signs to Unicode (`/ToUnicode`). It is made for a search, but PDFium chooses letters with it: for a font with two bytes that brings no file, and for a letter whose name the font does not have | It is there and has its end. This counts for each font, because nobody can say if PDFium needs it. A name in its place (`/Identity-H`) counts only for a font that brings its file: PDFium does not read it |
| Tiles without a colour of their own | The content gives them one. So the page has a colour space `/Pattern` with the kind of this colour behind it |
| A field of the form. PDFium makes its look only when it has a kind, a name and a font, and cuts a long value | The field or a list above it has `/FT`, and with a value, a text or a colour of its own (`/MK`) also a name `/T` that is not empty. `/DA` is a text that names one font: the one of the field, or the one of the form. This font is in the list of the form and is good, or it is Helvetica. An open list has the value that it should show. A field without a form, as in files that somebody has split, needs its own look, because PDFium makes none. A value that is longer than `/MaxLen`, or that is a number or a name in place of a text, is refused. The copy does not say who made the look, so this counts for each field |
| A tick without a look for its state, or without a state | The state is `/AS`. A box with a value and without `/AS` is never good: PDFium draws its tick only in some files |
| A field with the bit "invisible" (`/F 1`) | PDFium leaves it out. But this bit is only for notes of an unknown kind |
| A note without a look, or with an empty one | PDFium makes a look only for a circle, square, highlight, underline, wavy line, strike-out, text note and ink, and only when the note has no `/AP` and has its lines. Each other kind needs a look, also an unknown one, except those in "can be missing" |
| A text that a person typed on the page (`FreeText`) without a look | PDFium draws it only in some files, and leaves out letters that its font does not have. So such a page is never good |
| A font that a state of drawing sets (`gs` with `/Font`) | PDFium takes Helvetica in its place. No page with such a state is good |
| A form in more than 40 forms, or a form that draws itself | PDFium stops there |

**Two tests that do not need the idea of a person.**

The first one changes good files. 105 files are made, and together they have each word of each table, except a font file in the two old forms. A test counts this, so a new word needs a file. Each entry that the page reaches is changed, one at a time: taken away, `null`, a reference to nothing, a reference to the same value, a value of another kind, put into a list or taken out of one, and the last one that is left of its list. Each list also gets empty. The content of each part is taken away or cut, also before it is packed. When the picture is another one and the check says "good", the test is red. About 45,000 changes need about 85 s. A second test adds a word that nobody knows to each part of these files, and each time the page must be refused. Only the words in the list "what the PDF rules allow to be left out" below are an exception, and the test is also red when one of them is not needed any more.

The second one calculates colours. Each packing, number of bits, kind of colour and way to change it are combined: 840 pictures. A fax and JBIG2 have one colour, and a JPEG here has up to three. Four printing colours and Lab have a smaller test of their own, also in a JPEG. The test calculates what a person should see and compares it with the picture of PDFium. Each picture is right, or the page is refused.

- One lost part is enough, because nobody knows what it shows. Also when the page draws it outside of its visible part. The only exception is a small broken picture.
- A form without a list of names of its own takes the list of the part that draws it. So it is looked at again for each such list, and again when it is deeper. The same for a drawn letter.
- A name in the content is enough for "used", also when a text only looks like it. A lost part of another page does not count.
- Limits: 64 MB of content and font files for one page, 20,000 parts and 100 levels (T). A Deflate picture is unpacked only until its last row. The time counts for the 120 s of the page (L46). When it is over, `main` ends the worker, and nobody can draw the page.
- Measured: 40 made pages, as many as one job has, need 0.22 s together, and the slowest page 7 ms, without the copy from before the form. Of this the test page needs 0.06 s and max 3 ms. A picture and a font of 2 GB each end after 0.1 s. Of 845 pages of the public test files of pdf.js, 748 are good, and the slowest needs 5.7 s ([run](https://github.com/artyomsv/scrivener/actions/runs/53109710644), GitHub machine)

**A small broken picture (L87).** A letter with a broken logo is still a good letter. So a page whose only fault is broken pictures, and where they cover max 5% of the page together, is drawn with a grey box in the place of each one. It is `unsure` (6.4), and **no value of this page is ever `MACHINE`** (8.3, 9.4).

| Point | Rule |
|---|---|
| Broken | The picture is an object of the file with good words, but its bytes break: PDFium cannot load them, they end too early, or rows are missing. A picture whose mask breaks is broken too |
| Box | The picture is replaced in the copy by one grey pixel, and PDFium draws it. So the box has the exact place of the picture: turned, mirrored, cut by a clip, in a form, a note or a pattern. What the page draws on top of the picture stays on top of the box. What is below the picture is hidden, also when the picture was partly see-through. The grey (118 of 255) has a contrast of 4.5 to white and to black. Its colour space is `/CalGray`, because a page can put a colour of its own in place of `/DeviceGray` |
| Area | The page is drawn a second time with white pixels. Each pixel that differs is covered. So nobody calculates a place, and all places of all broken pictures add up. A pixel that two of them cover counts once. A pixel at the edge of a box counts as a whole one. This works only when a place that looks the same with grey and with white also looks the same with each other colour. So a page that mixes or changes colours in another way is refused, see below. When the worker joins two drawings of the page, because no form names one of its fields, each drawing is measured alone, and a pixel that differs in one of them is covered. In the joined picture a dark ground hides a grey and a white box, but the dark parts of the real picture would show. A part that is outside of the page or behind something else does not count: it would not show on the paper either |
| Limit | Max 5% of the pixels of the page (L87), and exactly 5% is still good |
| One more look | The page with its boxes goes through the same check again, and now each part must be good |

**In all other cases the page is refused, as before:**

- the boxes cover more than 5%;
- the area cannot be found for sure: the picture is in a drawn letter, in a tile without a colour of its own or in the mask of a state. There PDFium draws a box in another way;
- a state of the page mixes colours with a mode (`/BM`) other than `Normal`, `Compatible` or `Multiply`, or changes them with a function (`/TR`, `/TR2`). With `ColorBurn` on white, or `Darken` on grey, a grey and a white box look the same, but the dark parts of the real picture would show. The state counts also when it is for another part of the page, or belongs to a form, a pattern or a note. `Multiply` is good, because there an equal grey and white mean that the ground is black or hidden, and then nothing of the picture shows. Many programs use it for a yellow pen;
- the joined picture hides a part of a box: a pixel differs less there than in one of the two drawings. This happens when no form names a field of the page, and the box is on a ground that is not white in the other drawing. It counts also for a small box beside a clear one. So a broken logo on a button with a coloured ground is refused in a split file;
- nobody would see the box: no pixel of it shows, or less than half of its pixels have the full grey, for example in a see-through place;
- the file does not have the picture. It could be a form of any size;
- what the PDF says about the picture is wrong or unknown: a word, a packing, a size that is not the size inside, or more pixels than L82. Also a table of colours or a profile that breaks;
- a broken picture that is written into the content (`BI`), and each other fault of the page, for example content that breaks.

**One limit.** "Nobody would see the box" counts for all boxes together, not for each one. So a page with one clear box can have a second one that is hardly seen, for example below an area that is nearly not see-through. The real picture would be as hard to see in this place. This is only for what the page itself hides. A box that the joined picture hides is never good, see above. The page is `unsure` in each case, and the area of both counts.

The second look and the second picture share the time and the memory of the page (L46 and 2 GiB). When they are not enough, the page is refused.

**Good pages that are still refused.** Whatever our code does not know counts as lost. Some of these pages look right in PDFium:

- Content or a font file that is packed with LZW, or with a predictor (`bug864847.pdf`, `issue19326.pdf`).
- A name that is an object of its own, also where PDFium follows it (`S2.pdf`, `issue10084_reduced.pdf`, `issue11144_reduced.pdf`, `issue2462.pdf`, `issue6081.pdf`).
- Something that is `null`: a note that somebody deleted (`annotation-text-without-popup.pdf`, `issue18823.pdf`), a colour space (`issue11045.pdf`). Nobody can say if it was deleted or lost.
- A form with the size 0 (`boundingBox_invalid.pdf` with two pages, `issue6413.pdf`, `issue9940.pdf`) or without a size (`checkbox-bad-appearance.pdf`).
- A list of pages whose page names another list above it (`filled-background.pdf`, three pages), or that PDFium and our code count in two ways (`Pages-tree-refs.pdf`). A field whose list above is a list of pages (`issue12963.pdf`, three pages).
- A font with an odd `/Encoding`: an unknown name (`bug859204.pdf`), a stream (`issue14821.pdf`), or one for another kind of font (`issue5701.pdf`). A font without `/Encoding` that says nothing about its signs (`issue6127.pdf` with two pages, `issue7580.pdf`).
- A font without all its widths, or with a `/FirstChar` that is no number (`issue11150_reduced.pdf`, `issue18099_reduced.pdf`, `issue2391-2.pdf`, `issue5470.pdf`, `issue6410.pdf`).
- A font that names a part of a font, but brings no file (`issue20065.pdf`), a description without `/Flags` (`issue2099-1.pdf`), with a wrong letter in a word (`issue17929.pdf`) or with the words of two kinds of font (`issue19802.pdf`). A font file that does not unpack (`issue11549_reduced.pdf`).
- A drawn font without a letter that has a width (`issue5896.pdf`, `issue6605.pdf`), with a width for a sign that has no name (`bug1513120_reduced.pdf`, `issue5421.pdf`, `issue9655_reduced.pdf`), or whose names come only from `/BaseEncoding` (`issue19532.pdf`).
- A JPEG 2000 that says nothing about its bits and has a grey profile or a grey that is measured, also when it is only black and white. A gradient whose data has one byte more than its corners.
- A list of names that is a stream (`issue15150.pdf`, `issue19848.pdf`), a state of a box that is a text or empty (`issue15557.pdf`, `issue16500.pdf`).
- A picture with more rows than the PDF says (`issue17147.pdf`) or with another size (`xobject-image.pdf`). A JPEG without the sign for its end (`issue12841_reduced.pdf`).
- A JBIG2 page without a part that draws and without the sign for its end. It can be the empty back of a sheet, or a scan that is cut. Nobody can say which.
- Content or a font file with a wrong check sum, also when only the sum is wrong (`bug1050040.pdf`, `issue13316_reduced.pdf`). A sum of 0 counts as "no sum".
- A text that a person typed and that has no look, also when PDFium draws it well (`freetexts.pdf`, `issue16633.pdf`). A state of drawing with a font (`extgstate.pdf`).
- A ticked box without `/AS` outside of the form, and a field with its own good look whose value is longer than `/MaxLen` or is a number. Our code cannot tell them from the lost ones.
- A form or a drawn letter that draws itself (`issue19800.pdf`, `ContentStreamCycleType3insideType3.pdf`). It has no end, so nobody can say that all of it is there.
- A font without a file whose `/ToUnicode` is a name (`IdentityToUnicodeMap_charCodeOf.pdf`, `issue11915.pdf`, `issue12418_reduced.pdf`), and a map to Unicode without its end (`issue8061.pdf`).
- A field with a value whose `/DA` is a name (`issue12750.pdf`, `pr12564.pdf`) or names a font that the list of the form does not have (`issue17069.pdf`, `issue19389.pdf`), also when the field has its own good look.
- A ticked box of the form without any look. PDFium makes a tick for it, but not in the copy that we check.
- A font that no list has (`issue5954.pdf`, `pr4922.pdf`), except Helvetica: PDFium takes Helvetica for each of them.
- Files that are odd in another way: a form without content (`issue8702.pdf`), a pattern that draws a name which its own list does not have (`issue6541.pdf`), a picture that is no JPEG (`issue18042.pdf`), has no height (`issue4575.pdf`) or has more pixels than L82 (`issue19517.pdf`), a page without a size (`issue15590.pdf`), and a note without a place (`issue14438.pdf`) or without a kind (`issue7446.pdf`).

**Can be white or wrong**, because PDFium gives no sign for it and our code does not see it:

- **What the PDF rules allow to be left out.** Without such a word the file is another good file, and nobody can say that it was there before. When the copy has the word with a wrong value, or a list without all its numbers, the page is refused. An empty list of these words counts like a word that is left out (`/Annots []`, `/W []`, `/Differences []`, `/C []`). These are:
  - of the page: a note, a part of the content or one line of a pen; `/Rotate`, `/CropBox`, `/Matrix`;
  - of a picture: its masks, `/Decode`, `/BlackIs1`, `/SMaskInData`, and the colour that is mixed into it (`/Matte`);
  - of a colour: the tone and the mix of a measured one (`/Gamma`, `/Matrix`);
  - of a state: how much shines through (`/ca`, `/CA`), how colours are mixed or changed (`/BM`, `/TR`, `/TR2`), the colour behind a mask (`/BC`), and how a line looks (`/LW`, `/LC`, `/LJ`, `/D`);
  - of a gradient: its frame and the colour around it (`/BBox`, `/Background`, `/Extend`), and the function of one between corners;
  - of a font: the changed signs (`/Differences`), `/Encoding` of a font that each reader has, `/ToUnicode`, and the sizes of the letters of a font with two bytes (`/W`, `/DW`, `/W2`, `/DW2`);
  - of a field: its value and its rules (`/Ff`, `/MaxLen`, `/Q`), a line of its list (`/Opt`) and the first one that shows (`/TI`), its colours, its turn, its text and the picture that PDFium draws on a button (`/MK`), and its own `/DA` when the form has one;
  - of a field also its whole own look (`/AP`). PDFium makes a new one, and it shows the value. But a button, a signature or a field without a value has nothing that says what was there, so a logo on it is gone;
  - of a note: its colours and its line (`/C`, `/IC`, `/CA`, `/BS`, `/Border`). A colour with one number is a grey;
  - and the last triangles of a gradient; the predictor of a TIFF, because all bytes are there without it; the colour space of a JPEG 2000, which can say its colours itself.
- Can be white: wrong bytes inside of a JBIG2 part that has the right length, inside of a tile of a JPEG 2000, or inside of a JPEG that has its end. Some wrong bytes in a fax picture: most break a row and are found, but some give another picture with as many rows.
- Can be white: most broken pictures that are written into the content itself (`BI`). A sign that is drawn like this can be missing, so `1234` can become `234`. The check sum of the content finds bytes that changed later.
- Can be wrong: wrong bytes in content, a font file or a Deflate picture that still unpacks and has no check sum. Content that its program sent in several parts can be cut exactly between two of them.
- Can be wrong: a font with wrong drawings inside that still loads, one that has no letter for a sign, or one that the file does not bring with it. For the last one PDFium takes a similar font. Also a map from signs to letters (`/CIDToGIDMap`) that is whole but too short: letters are missing. The same for a map of a font (`/CMap`, `/ToUnicode`) that has its end but not all its rows. And a number in `/Differences` in place of a name: it begins another row of signs.
- Can be wrong: the colours of a page with a broken colour profile (`/ICCBased`). Our code unpacks the profile, but does not look inside. When it is empty, cut or wrong, PDFium takes plain colours and says nothing. With a usual profile (sRGB) nobody sees a difference. With an odd one the whole page can look different.
- Can be wrong: a number that has the right kind but a wrong value. Also a small program of a colour whose words are known but calculate something else, or that leaves too few numbers.
- Can be wrong: a field whose look does not show its value, because the look is old or empty. PDFium shows the look that the file has. The same for a box whose state is not its value. In a look that PDFium makes, letters that the font does not have are missing or other ones, and a text that is longer than its field is cut.
- Can be missing: a layer that is switched off (`/OC`). A scan in such a layer is a white page. Other readers hide it too, but the person gets no mark. Also a note that is hidden.
- Can be missing: what stood behind a break in the file itself, when PDFium repairs it. It keeps the objects before the break of a stream of objects (`/ObjStm`) and the first entries of an object that is cut, and writes only these into the copy. Our code sees it only when a needed word or a list is not whole then.
- Can be missing: the rest of a page behind a text or a list that has no end. PDFium takes all that follows for a part of it.
- Can be missing: the sign of a note with a file, a sound or a film (`FileAttachment`, `Sound`, `Movie`, `Screen`, `RichMedia`, `3D`) that has no look. It holds no value of the paper.
- Can be missing: what stands behind 32,767 signs in one text of the content. PDFium cuts it there. Only odd files have this.
- Can be wrong: the text on a button for which PDFium makes the look. Our code does not look at its font.
- Three of these limits could matter for real papers: a picture in the content, a letter that the font does not have, and a broken colour profile. artyomsv/scrivener#1478 looks at them again with papers of real scanners and office programs, before the first real papers.
- A JPEG that breaks in the middle is grey from there on, so the person sees it. As a mask it makes the picture half see-through from there on.

**A huge picture in a small PDF.** L47 counts the pixels of the page that we draw. It does not see the size of a picture inside. So the worker reads this size first, from the PDF and from the head of a JPEG or JPEG 2000 picture, before PDFium takes memory for it. Above L82 the page is one that nobody can draw, and the other pages of the job go on. L82 is what the 2 GiB of the worker carry, measured with each form beside another 45 MB in the file ([run](https://github.com/artyomsv/scrivener/actions/runs/53110722180)). At the limit the largest one, JPEG 2000 with four channels, takes 1,874 of the 2,048 MiB, and each other form max 1,303 MiB. The slowest one, a JPEG with four colours, takes 11 s and 1,162 MiB. An A4 page with 1,200 dpi has 139 million pixels, and in black and white or as a JPEG in colour it is drawn.

These images are the only form in which the browser shows a page. So hostile PDF code never runs in the page that can hold the unlock key.

### 6.4 Page set content

One page set holds up to 40 pages. Its content is one JSON text, packed with Deflate, padded and then locked. It is one S3 object of the kind `PAGE_TEXT`; the row holds only its ID and hash (02, section 9). The sample shows the stored form. In the result of the sandbox, `image` has `output` with the output number (2 to 41) instead of `objectId`. The intake puts in the object ID.

The schema is `contract/v1/page-set.schema.json` ([04, section 10](04-jobs-and-sandbox.md)). It is the stored form; `#/$defs/fromSandbox` is the form of the sandbox. A result with an `objectId` is refused, because a sandbox may not choose an object.

```json
{
  "format": 1,
  "firstPage": 1,
  "lastPage": 1,
  "engine": { "name": "TEST", "version": "0", "languages": ["deu", "eng"] },
  "pages": [
    {
      "page": 1,
      "source": "OCR",
      "drawn": true,
      "unsure": false,
      "turned": 0,
      "text": "TEST Betrag CHF 0.01",
      "image": { "objectId": "00000000-0000-4000-8000-000000000001", "type": "image/png",
                 "width": 1, "height": 1, "bytes": 1,
                 "sha256": "0000000000000000000000000000000000000000000000000000000000000000" },
      "words": [[0, 4, 0.1, 0.1, 0.2, 0.12, 99]],
      "blocks": [{ "kind": "TEXT", "start": 0, "length": 20, "box": [0.1, 0.1, 0.6, 0.12] }]
    }
  ]
}
```

| Field | Rule |
|---|---|
| `source` | `TEXT_LAYER`, `OCR`, `STATEMENT`, `NONE` |
| `drawn` | `false`: nobody can draw this page (6.3). Then `source` is `NONE`, and `text`, `words` and `blocks` are empty. The viewer reads this field and never guesses it from the size of the picture |
| `unsure` | `true`: a part of the page is missing in its picture, and a grey box stands there (6.3). Then no value of this page is ever `MACHINE` (8.3, 9.4). Also `true` when `drawn` is `false`. The field is always there, so nobody can lose it in silence: a result without it is refused, and the stored page set needs it too |
| `turned` | 0, 90, 180 or 270: how far the original was turned clockwise to make it upright. The original is the page without the turn that is stored in the file (`/Rotate`) |
| `text` | Reading order. Lines end with `\n`, blocks with `\n\n`. Cells of one table row are split by a tab, and an empty cell keeps its tab. A block without a word is left out, but not a picture |
| `words` | `[start, length, x0, y0, x1, y1, confidence]`. Places from 0 to 1 with 4 decimals. Confidence 0 to 100; for a text layer it is 100 |
| `blocks` | `TITLE`, `TEXT`, `TABLE`, `LIST`, `HEADER`, `FOOTER`, `PICTURE`. `box` is `[x0, y0, x1, y1]`. `length` is 0 for a picture without text |

**Characters.** The text is Unicode NFC. Control characters except `\n` and tab are removed, and soft hyphens too. Characters above U+FFFF and half characters are replaced by U+FFFD. The removing comes first, then NFC, then the replacing: a removed sign can stand between a letter and its mark. Reason: Python counts code points, Java and JavaScript count UTF-16 units. Without these characters, `start` and `length` are equal in all three.

**Blocks of a text layer** (`layout.py`). A PDF has only characters with a place. These rules make the blocks. All lengths are in heights of the text, and all values are targets (T). A page with OCR gets its blocks from the OCR worker.

| Block | Rule |
|---|---|
| Line | Words that stand on one line. It can differ by max 0.35 of the lower text. So a raised sign of a note stays on it, but one that is higher or lower gets a line of its own. Small text beside a large amount is on its line (max 0.35 of the large text), but not when the amount already has text of that small size on its line. A gap of more than 0.7 begins a new cell. Between two numbers one of more than 0.32 does it. Exception: `1 000.00` with a space of the file in it is one cell |
| Columns of running text | At least 3 lines with 30 characters or more on both sides of a gap, and they are the most lines there. The left column is read first. A line is no part of the columns when it can be a total: a text on the left and only a number with max 3 letters on the right, or two short texts with a number. Known limit: two short ends of paragraphs, one with a number, can stand in one line. No number changes |
| `TABLE` | At least 2 lines with 2 cells or more, max 1.5 apart. Up to 2 lines with one cell can stand between them. More than 40 columns are no table. Two texts that stand side by side are never in one column, or money in and money out could become one. So a heading that does not stand over its numbers gets a column of its own, or it stands only over the wide ones |
| `TEXT` | Lines that are max 0.7 apart and differ in size by max 15% |
| `TITLE` | Max 3 lines, at least 1.2 times as high as the usual text of the page |
| `HEADER`, `FOOTER` | Max 3 lines, completely in the upper or lower 6% of the page |
| `LIST` | It begins with a bullet, or its first line and at least one more begin with a sign, a number or a letter like `1.` and `b)` |
| `PICTURE` | At least 1% of the page. Only the 100 largest |

Blocks are in reading order: from above to below. A picture comes before the first block that begins below its upper edge. Text in another direction than the page comes last, with its lines from above to below in its own direction.

**What the schema checks:** all fields, their types and lists, the characters, places from 0 to 1, and the three limits of a page below. NFC, the 4 decimals and everything that compares two values are checked by the code.

**Check at the intake.** A result is refused with `result_invalid` if: pages are missing or double; a page with `drawn: false` has another `source` than `NONE`, a text, a word or a block, or `unsure: false`; a word leaves the text; words are not in ascending order; a block leaves the text; a place is outside 0 to 1 or `x0 > x1`; an image is not one of the outputs, has another hash, is not a real PNG or JPEG by its first bytes, or is larger than L19; a page has more than 200,000 characters, 50,000 words or 5,000 blocks (T).

**Who must keep `unsure`.** No code of the service reads a page set yet. These tickets must do it:

| Ticket | Duty |
|---|---|
| artyomsv/scrivener#399 | The intake stores `unsure` as the sandbox said it |
| artyomsv/scrivener#403 | `GET .../pages/{page}/text` gives it to the browser (part 03) |
| artyomsv/scrivener#458 | A value from an unsure page is `UNCLEAR` (9.4) |
| artyomsv/scrivener#459 | A type, year, person or issuer from an unsure page is `UNCLEAR` (8.3) |
| artyomsv/scrivener#405 | The viewer says it above the picture (part 08, page P06) |

**Repeatable intake.** A page set is unique by upload and number (`1` for pages 1 to 40). A second intake of the same work writes the next version and never a second row.

### 6.5 After the last OCR job

The intake looks at the jobs of the upload under the lock of the upload row. It locks the row of the vault before that (part 02, rule R4), because `ValueSets.add` and the data keys want this row too. If no `SCAN` or `OCR` job is open, it makes the follow-up of README 10.1, step 3. Two intakes cannot both be the last one, because only one intake per vault runs at a time.

---

## 7. Split

### 7.1 The plan

| Field | Rule |
|---|---|
| `origin` | `MACHINE` (from `SPLIT`) or `PERSON` |
| `ranges[]` | `firstPage`, `lastPage`, `documentTypeId` (optional), `confidence` (0 to 100, optional) |
| `decision` | missing, `APPROVED` or `REJECTED` |
| `decidedAt`, `approvedRanges[]` | What the person approved. The proposal stays unchanged |

Rules for ranges, checked at the intake and at the decision (`invalid_field` with `ranges: not_allowed`):

1. Sorted, first page 1, last page = `pageCount`.
2. No gap and no overlap. Each page belongs to exactly one document. So no page can get lost. A blank page stays with the paper before it.
3. At least one range. Known document types only.

Pages of two papers that are mixed (1, 3, 5 and 2, 4, 6) cannot be described. The user must scan again.

### 7.2 Decision

`POST /api/uploads/{uploadId}/split-plan/decision`

```json
{ "version": 1, "decision": "APPROVED",
  "ranges": [{ "firstPage": 1, "lastPage": 1 }, { "firstPage": 2, "lastPage": 3 }] }
```

**Approve**, in one transaction:

1. Check the versions, the rules of 7.1 and L16.
2. A document whose range is in the list stays as it is, with its ID.
3. For each other range: a new document.
4. Documents whose range is not in the list are deleted (19.2, without the original).
5. One `EXTRACT` per new document if a consent `READ_UPLOADS` is active. State `READING`; without a consent `READ`.

**Reject:** the one document over all pages stays. `EXTRACT` runs for it.

### 7.3 Split by hand, and split again

The same two paths serve a user without AI consent and a wrong first split:

- `GET .../split-plan` works for each upload in `READ` or `SPLIT_REVIEW` with more than one page. Without a stored plan it gives the ranges of today with `origin: PERSON`.
- A decision in `READ` is allowed only while no value of a document that would be deleted is `CHECKED`, and no frozen return uses such a document. Else: `state_conflict`. The page says which document stops it.

While an upload is in `SPLIT_REVIEW`, values cannot be added (`state_conflict`), because the document can disappear.

---

## 8. Document data

### 8.1 Content (locked)

| Field | Type | Meaning |
|---|---|---|
| `firstPage`, `lastPage` | int, optional | Missing before `SCAN`: all pages |
| `name` | text | See 8.2 |
| `namedByPerson` | boolean | Then a new reading never changes the name |
| `type` | attribute | Document type ID |
| `year` | attribute | The year that the paper is *for* (FR-24) |
| `person` | attribute | `PersonId` |
| `personText` | text, optional | The name on the paper, if no person matches |
| `issuer` | attribute | Text, max L23 |
| `documentDate` | attribute | Date on the paper. Information only, never used as the year |
| `duplicate` | object, optional | Section 11 |
| `packId`, `packVersion` | text | Pack that gave the type |

An **attribute** has the same marks as a value: `{ "value": ..., "state": "MACHINE" | "UNCLEAR" | "CHECKED", "place": {...}, "differs": {...} }`. A wrong year or person puts a correct amount into the wrong return. So these four are checked like an amount: type, year, person, issuer.

`PATCH /api/documents/{documentId}` sets each sent attribute to `CHECKED`, also when the value stays the same. So "confirm" and "change" are one request.

### 8.2 Name

At upload, the name is the file name without the ending. `.pdf` alone stays as it is. After a split: file name, a space and the pages, for example `TEST-letter 2-3`. The app does not build names from an issuer or an amount. A person can change the name (part 03, section 10). This sets `namedByPerson`, also when the name stays the same.

### 8.3 Intake rules for attributes

| Attribute | Rule |
|---|---|
| Type | Must be a type of an active pack. Else empty and `UNCLEAR` |
| Year | A number from 1900 to the current year + 1. If the reading found only a document date and no year, the year stays empty and `UNCLEAR`. The code never takes the year from the scan or upload date |
| Person | The name on the paper is folded (15.1) and compared with the persons of the vault. Exactly one match: `MACHINE`. None or more than one: empty, `UNCLEAR`, `personText` is kept |
| Issuer | Text with a place. No place found: `UNCLEAR` |

**An unsure page** (`unsure` in 6.4): an attribute whose place is on such a page is never `MACHINE`. It is `UNCLEAR`, also when all else is good. artyomsv/scrivener#459 must do this.

A paper that belongs to no year (for example a contract) keeps an empty year. A person can confirm "no year": the attribute is `CHECKED` without a value.

### 8.4 Review state (calculated, never stored)

| State | Rule |
|---|---|
| `NO_VALUES` | No value that counts (none at all, or all dismissed) |
| `TO_CHECK` | One value is not checked, or type, year, person or issuer is not `CHECKED`, or a duplicate question is open, or a hint `differs` is open |
| `CHECKED` | All else |

The attribute `person` counts only if the vault has more than one person.

---

## 9. Values

### 9.1 One value

A value set holds all values of one document. Fields of one value:

| Field | Type | Meaning |
|---|---|---|
| `valueId` | `ValueId` | Stays the same over all versions |
| `fieldId` | text | Field of the pack |
| `type` | `ValueType` | From the pack |
| `text` | text | Normal form (9.2) |
| `money` | `Money`, optional | Only for `MONEY` |
| `quote` | text, optional | Exactly as on the paper |
| `place` | place, optional | Page and box |
| `personId` | `PersonId`, optional | The person that is named at this value, also if it is the person of the document. Empty: nobody named one there, and then the person of the document counts. A writer never leaves out an equal name and never fills an empty one (README section 16, rule 11) |
| `row` | int, optional | Groups values of one line of the paper, for example one account |
| `state` | `ValueState` | README 9.6 |
| `origin` | text | `EXTRACT`, `STATEMENT_IMPORT`, `PERSON`, `CALCULATION` |
| `confidence` | int, optional | Lowest confidence of the words under the quote |
| `machine` | object, optional | `text`, `money`, `quote`, `place` of the reading before a correction |
| `corrected`, `dismissed` | boolean, always there | README 9.6 |
| `differs` | object, optional | A newer reading that is not equal: `text`, `money`, `place`, `readAt` |
| `steps` | list, optional | Only for `CALCULATED`: the `Step` list of the pack |
| `checkedAt`, `checkedBy` | time, `sub` | Both for `CHECKED`, and never for another state |

The set also holds `packId`, `packVersion`, the version of the extraction instructions, the model name and the job ID.

### 9.2 Normal form

| `ValueType` | Form of `text` | Read from paper |
|---|---|---|
| `MONEY` | Decimal text with `.`, no group sign; currency separate | all kinds of apostrophe (15.1), thin space and space as group sign; `.` or `,` as decimal sign; `.--` and `.-` as `.00`; minus before or after |
| `NUMBER` | Decimal text | as above |
| `PERCENT` | Number without `%` | as above |
| `DATE` | `1970-01-01` | `01.01.1970`, `1.1.70`, the normal form, name of the month in German or English, also its short form. A date with `/` is not read, because day and month can be in both orders |
| `YEAR` | `1970` | four digits |
| `TEXT` | NFC, one space between words | - |
| `IDENTIFIER` | Upper case, without spaces and dots | - |
| `YES_NO` | `true` or `false` | - |

A number that can be read in two ways (`1.234`: thousands or decimals) is `UNCLEAR`. A number with more digits after a leading zero (`007`) is not read. A point as group sign together with a decimal comma (`1.234,50`) is not read either, because Swiss papers do not use it. A date with two digits for the year: the century that gives a year not later than next year. Missing currency: the currency of the pack. The state is then `UNCLEAR` only if the page also shows another currency.

A currency stands before or after the number: an ISO code of three capital letters, `Fr.` with or without `S`, `Franken`, `francs`, `€` or `Euro`. `CHE`, `CHW` and `DEM` do not count, because `CHE` starts the number of each Swiss company and `DEM` is also a German word. A sign of several currencies, as `$`, is not read, and on the page it counts as another currency.

### 9.3 Versions

- One row per version. Each change writes a new row with the full set and a new data key. Old rows are never changed.
- Each write names the version that the user saw. A newer one gives `version_conflict`. A unique key on document and version stops two writers.
- `GET .../values/{valueId}/history` opens the old sets and shows only the versions in which this value changed: time, state, text, by machine or person.
- "Confirm all" does not exist. A person confirms one value at a time.

Size: a document with 30 values that a person confirms one by one gets about 30 rows and 30 data keys. 5,000 such documents would give 150,000 data keys. A key change must handle this number (01, L10). Not measured.

### 9.4 Intake of a reading

For each value of the result:

1. **Unknown field:** drop it and count it. The count goes into the technical log, never the content.
2. **Find the quote.** The code looks for the quote in the text of the pages of this document, first on the named page. It compares after the fold of 15.1 and with one space for all white space. The box is made from the words under it. The model never gives the box.
3. **Parse** the quote with 9.2. The result must be equal to the value that the model gave.
4. **State:** `MACHINE` if the quote was found once on the named page, the parsed value is equal, the quote passes the check of the form, and the lowest word confidence is at least 95 for `MONEY` and at least 80 for all other types (L28), and the page is not `unsure` (6.4). In all other cases `UNCLEAR`.
   **An unsure page:** a part of it is missing, for example a small broken picture, and nobody knows what it showed. So no value with this page as its named page or as its place is ever `MACHINE`. This holds for `EXTRACT` and for `STATEMENT_IMPORT`, and for each later reading. Only a person can make it `CHECKED`. A page that is not in the page set counts as unsure. artyomsv/scrivener#458 must do this, with one test for each origin.
   **Check of the form:** in a `MONEY`, `NUMBER`, `PERCENT` or `YEAR` quote, only the digits and signs of 9.2 may stand in the number. A letter or another sign inside of the number (`279:446.20`, `θ` for 0) gives `UNCLEAR`, whatever the confidence is. Only the text of a currency before or after the number is no such letter.
5. **Two readings:** if `STATEMENT_IMPORT` and `EXTRACT` give a different value for the same field, both the older and the newer reading are kept (`differs`) and the state is `UNCLEAR`.

Page images as input of `EXTRACT` (`usePageImages`) do not change these rules: without a quote in the text there is no place, and the value is `UNCLEAR`.

### 9.5 A new reading of an old document

New values are matched to old ones, only inside the same field. Rules in this order: the boxes overlap by at least half; the normal form is equal; exactly one value is left on both sides.

| Old value | Match in the new reading | Result |
|---|---|---|
| `CHECKED` | equal | No change. An old `differs` goes away |
| `CHECKED` | other content | Value stays. `differs` is set |
| `CHECKED` | none | No change |
| `MACHINE`, `UNCLEAR` | any | Replaced, same `valueId` |
| `MACHINE`, `UNCLEAR` | none | Not in the new version. It stays in the history |
| dismissed | equal | Stays dismissed |
| dismissed | other content | The new value is added as a new one |
| `CALCULATED` | - | Not touched here; see 12.4 |
| - | new value | Added with a new `valueId` |

### 9.6 Actions of a person

`PUT /api/documents/{documentId}/values/{valueId}` with `version` and one `action`:

| Action | Effect | Not possible for |
|---|---|---|
| `CONFIRM` | `CHECKED`. If `differs` is open, it is closed | `CALCULATED` |
| `CORRECT` with `text` or `money`, `place` optional | `CHECKED`, `corrected: true`, old reading in `machine` | `CALCULATED` |
| `DISMISS` | `dismissed: true` | `CALCULATED` |
| `RESTORE` | `dismissed: false`, state before the dismissal | `CALCULATED` |

The refusal is `state_conflict`. A calculated value is changed through its inputs.

`POST .../values` adds a value: `fieldId`, content, `place` optional, state `CHECKED`, origin `PERSON`. A value without a place is allowed, because a scan can be unreadable. The page then says "no place on the paper". FR-28 is met as far as a place exists.

---

## 10. Side-by-side review

The page P06 is in 08. This is the logic behind it.

**Data.** `GET /api/documents/{documentId}`, `/values`, `/pages/{page}/image` and `/pages/{page}/text`. The page loads the picture of the visible page and the next one, not all.

**Order of the values.** First `UNCLEAR`, then an open `differs`, then `MACHINE` key amounts (`keyAmount` of the pack), then other `MACHINE` values, then `CALCULATED`, then `CHECKED`. Inside a group: page, then top to bottom.

**Fields without a value.** A field that the reading did not give (`notAnswered` and `notFound` of [06, section 6.4](06-ai-analyst.md#64-from-answer-to-stored-value)) is shown after the `UNCLEAR` values, with `—` and never as zero. The person can add the value. No limit of confidence can find a value that was not read.

**Link.** A chosen value shows its box on the picture. A click on a word of the picture can set the place and the text of a value that the person corrects or adds. The words come from the text path; the browser compares only positions.

**What a check means.** Before `CONFIRM`, the page must show the place of the value, or say that there is none. The server cannot prove that a person looked. The app does not claim it.

**Conflict.** After `version_conflict` the page loads the new version and shows both contents for this one value (`D-CONFLICT`). It never sends again by itself.

**A reading arrives while the person checks.** It makes a new version. The next action gets `version_conflict`. If the value of this action did not change, the page may repeat the action once with the new version. Else it asks.

**Opened documents** give one `DOCUMENT_OPENED` line per document and vault session, not one per page. The download of the original counts as an opening too (section 4).

---

## 11. Duplicates

### 11.1 Same file

At the end of an upload, the service compares the SHA-256 with the hashes in the open index. A hash is never readable in the database.

If the hash exists: the upload is stored, but reading does not start (state `STORED`). `duplicate` names the other document. So a second copy costs no OCR and no AI money. The app deletes nothing.

### 11.2 Same paper

After each intake of `EXTRACT` and after each change of a value, the service makes a compare key for the document:

```text
document type | year | folded issuer | normal form of each field in duplicateFieldIds
```

`duplicateFieldIds` comes from the pack (for example invoice number and total). A key exists only if the issuer and **all** fields are there and not dismissed, and if the list is not empty. A missing year is an empty part of the key. The year is in the key because many papers have the same amounts each year, for example the largest payment into a pension plan. Two documents with an equal key are a suspicion. The key is only in the locked index.

### 11.3 Content and decision

`duplicate`: `kind` (`SAME_FILE` or `SAME_PAPER`), `otherDocumentId`, `decision` (missing, `SAME` or `DIFFERENT`), `decidedAt`. The document that came later holds it.

`POST /api/documents/{documentId}/duplicate-decision` with `version`, `otherDocumentId` and `decision`:

| Decision | Effect |
|---|---|
| `SAME` | The later document stays in the list with a mark, but is not in the facts (section 12). The page offers to delete it |
| `DIFFERENT` | Both count. This pair is never asked again. For `SAME_FILE`: reading starts |

**While the question is open, the later document is not in the facts of its year.** Else one invoice could be deducted twice. The user must see this: the document is `TO_CHECK`, and all answers that use facts carry the number `openDuplicates`. A return with an open question of its year must not be frozen (`values_not_checked`, 07).

**A mark names the first paper of its group, never a copy.** If a new document fits several documents, it names the one of them that has no mark, or the one that their marks name. So there are no chains. A document with the decision `DIFFERENT` is no copy: it is the first paper of its own group.

**The first paper can go away:** it is deleted, or it is `BLOCKED` and never counts. Then the marks move, in the same transaction:

1. If the paper itself has a mark that is not `DIFFERENT`, its copies name the paper of that mark.
2. Else one copy takes its place and loses its mark. The marks of the other copies name this copy. Of the copies that can count (not `DIFFERENT`, not `BLOCKED`), one whose upload is `READ` goes before one whose upload is not `READ`, then the older upload time, then the smaller ID. If it was never read (`SAME_FILE`), its reading starts.
3. If no copy can count, their marks stay. The facts take one of them as soon as it can count.
4. A `DIFFERENT` mark that names the paper goes away.
5. When several papers of one group go in one call, for example with their upload, a mark never moves to one of them.

A mark that moved keeps its `kind`. It has no decision, also after `SAME`: this answer was about the paper that is gone. So the other copies stay out of the facts and are open questions, and the next answer is about the paper that counts now. If the marks were only cleared, two copies would count, and an amount twice.

The move is `CopyMarks.moveFrom`, in the transaction that takes the paper away and under the row of the vault. It first holds the rows of the documents that get a new mark, in the order of their IDs, and only then writes their data keys (02, rule R4). It opens all documents of the vault, because no other place knows the marks. A record that does not open does not stop the deletion, and the log gets one line with the number of such records (`document_marks_not_read`). **A document that does not open** is left out: nobody can read its mark or write it again, so its mark stays, and nobody writes over the record. If somebody repairs such a copy later, it counts beside the new first paper until the user decides. **A deleted paper that does not open** can have been a copy itself. Its mark cannot be read, so rule 1 is not possible, and rule 2 holds: one of its copies takes the place. This copy then counts beside the real first paper of the group, until the user decides. **An upload that does not open:** nobody knows if it is `READ` or `BLOCKED`, so its copy can not take the place. The document of this copy opens, so its mark moves like the others and names the copy that took the place. If no other copy can count, rule 3 holds. A record in an unknown format counts as one that does not open here, though it stops a list. One case is no damage and does stop the deletion with `vault_locked`: the data key of a document or of such an upload has a newer epoch than the open vault. Under the row of the vault this can only be a row that somebody changed in the database, and the lists of this vault answer the same. After a restore this move does not happen: the delete list takes the paper away without an open vault. So a chain that somebody made by hand can count twice then.

**No reading exists yet, and nothing sets `BLOCKED` for a document.** The start of the reading in rule 2 comes with artyomsv/scrivener#481, as soon as the path of the reading exists. A paper that gets `BLOCKED` can not count either, so the transaction that writes `BLOCKED` (artyomsv/scrivener#378) calls the same `CopyMarks.moveFrom` with the documents of this upload. Its tests come with that ticket.

The facts do not wait for this move. They follow a mark through a `BLOCKED` paper, take the same copy for a first paper that is gone, and stand a chain or a circle of marks: of each group, at most one paper counts. Only a deleted copy with copies of its own cannot be seen by them, so rule 1 belongs to the transaction of the deletion (19.2).

---

## 12. Facts, checklist engine and calculated values

### 12.1 Year facts

`YearFactsBuilder` (package `document`) makes the `YearFacts` of README section 16 from the document catalogue of the open vault (section 13). No other code gives data to a pack. It answers with `YearPapers`: the facts, `openDuplicates`, `withoutType` and `withoutYear`.

| Rule | Reason |
|---|---|
| Only documents with this `year` value. A document whose year nobody knows is in no year. It is counted in each year: `withoutYear`. It is not counted if a person said that it has no year and no newer reading says something else, or if a person said that it is the same paper as another one | It can be of this year, so no paper goes away in silence |
| Without documents with `duplicate.decision = SAME` or an open duplicate question. The open ones are counted: `openDuplicates`. Exception: if the first paper is gone or `BLOCKED`, one copy counts, also after `SAME` | 11.3 |
| Without documents that have no type. They are counted: `withoutType`. A document with an open duplicate question is only in the other number | A pack has no rule for them. The page shows the number, so no paper goes away in silence |
| Without uploads in `BLOCKED` | - |
| Without dismissed values | README 9.6 |
| A `CHECKED` value stays `CHECKED` only if type, year and person of its document are `CHECKED` too. Else it is given as `MACHINE`. Exception: in a vault with one person, the person of the document needs no check | A checked amount in a guessed year is not checked |
| `MACHINE`, `UNCLEAR` and `CALCULATED` stay as they are | `MACHINE` would look better than `UNCLEAR` |
| `issuerChecked` is true only if the issuer is `CHECKED` and has no open `differs`, also if a person said that there is none. It lowers no value | A pack compares the names of two papers. One paper alone does not need its name (README section 16, rule 23) |
| A person ID that is not in the vault is not `CHECKED` | Nobody knows whose amount it is |
| The person at a value stays as it is stored: also a name that is equal to the person of the document, and also an empty one | For a pack, an amount without a name can be the total of all persons (07, section 9.1) |
| A value, type, year or person with an open `differs` is not `CHECKED` | A newer reading says something else, and the user must decide (8.4, 9.5) |
| The attribute `person` counts only if the vault has more than one person | Same rule as 8.4. When a second person is added, a value is no longer `CHECKED` until the person of its document is checked |
| Sorted by document ID and value ID | The same input always gives the same output |

### 12.2 Checklist engine

Class `ChecklistEngine` in the package `period`. It is a pure function. The content of the list is in 07.

```java
static Checklist build(Pack pack, YearPapers papers, Optional<YearFacts> previous,
                       Set<String> notNeeded) { ... }
```

`Checklist` holds `hasPreviousYear`, `items`, `openDuplicates`, `documentsWithoutType` and `documentsWithoutYear` (`withoutType` and `withoutYear` of 12.1). The route adds the period ID and its version and makes the `ChecklistView` of 03, section 14.

Steps:

1. Year before = exactly `year - 1`. No document in that year: `Optional.empty()`, and the answer says `hasPreviousYear: false` (FR-30).
2. Call `pack.checklist(current, previous)`.
3. Check the answer: IDs start with the pack ID, no double ID, all document IDs and person IDs are in the facts of this year, and no item with `MISSING` or `NOT_NEEDED` names a document. Else a mark of the user could hide a paper that is there. An error is a fault of the pack: `internal_error`, and the technical log gets the event `pack_answer_refused` with the pack ID and the rule number of README, section 16: 1 for an ID of another pack, 5 for the others. An exception of the pack, or a list with an empty place, is the same fault. Its line has `errorClass` and `errorAt` in place of the rule number.
4. Lower a too good state: `PRESENT` with at least one named document that is not `CHECKED` becomes `TO_CHECK`. `PRESENT` without a document becomes `MISSING`. A document is `CHECKED` if it has a key value and all its key values are `CHECKED`. A key value is a value of a field with `keyAmount`; in a type without such a field, each value is one (07, section 8.1).
5. Lay the marks of the user on top:

| State of the pack | Mark "not needed" | Shown |
|---|---|---|
| `MISSING` | yes | `NOT_NEEDED` |
| `PRESENT`, `TO_CHECK` | yes | State of the pack. The paper is there, so the mark has no effect |
| `NOT_NEEDED` | any | `NOT_NEEDED` |
| any | no | State of the pack |

6. Sort: `MISSING` with `seenInPreviousYear`, other `MISSING`, `TO_CHECK`, `PRESENT`, `NOT_NEEDED`. Inside a group the order of the pack stays.

Marks are stored in the period by item ID. An item ID must be the same for the same paper at each call. If the pack no longer gives an ID, the mark stays stored without effect.

The result is calculated at each request and not stored. So it is never old. Target: below 50 ms for 500 documents of a year (T).

### 12.3 When facts change

Each write to a document, a value set or a duplicate decision changes the facts of its year. A change of the year changes two years. The service then runs 12.4 and puts `document`, `value_set` and `period` into the change feed.

### 12.4 Calculated values

1. After a change, in the same transaction, the core calls `pack.calculatedValues(facts)` for each changed year.
2. It compares the answer with the stored `CALCULATED` values of the year (by document and field) and writes a new value set version only for documents with a difference.
3. A field can have a printed and a calculated value. Both stay. If the amounts differ, a printed value in state `MACHINE` becomes `UNCLEAR`; a `CHECKED` one gets `differs`.
4. "Counts as checked" is calculated at reading time from the `Operand.valueId` list. It is not stored.
5. The core calls the pack once per change. A result of a pack is never an input of the same call, so there is no loop.

All writes of one vault that touch documents or values run one after the other: each transaction locks the idempotency key if the request has one, then the row of the vault, and then the rows of the records (part 02, rule R4). The versions in the database stay as the second wall.

---

## 13. Document list and filters

The list comes from the **document catalogue**: a map in memory with one entry per document. The entries are stored inside the search index (14.2). There is no second store.

| Entry field | From |
|---|---|
| IDs and versions: document, upload, value set | records |
| Name, type, year, person, issuer, with states and the mark of an open `differs` | document |
| Values: ID, field, type, normal form, money, state, dismissed, open `differs`, person, row. Only an `UNCLEAR` value can have no text. A type or an issuer without a text is missing, never an empty text | value set |
| `readingState`, `problem`, file hash, page range, upload time | upload |
| Duplicate mark, compare key, review state | calculated |

`POST /api/documents/query` must be able to express (03 owns the body):

| Filter | Rule |
|---|---|
| `years`, `noYear` | One of the years; `noYear: true` adds the documents that `withoutYear` counts (12.1). So the list of the link in P11 is as long as its number |
| `documentTypeIds`, `noType` | One of the types |
| `personIds`, `noPerson` | One of the persons |
| `issuers` | Equal after the fold of 15.1 |
| `amount` | `min`, `max`, `currency`. At least one value of type `MONEY` that is not dismissed lies in the range, ends included |
| `reviewStates`, `readingStates` | One of the states |
| `openDuplicate` | true or false |

- Different filters are joined with AND, entries of one filter with OR.
- Sort: `UPLOADED` (default, newest first), `NAME`, `YEAR`, `TYPE`, `ISSUER`, `REVIEW_STATE`. Text is compared with the German rules of the JDK (`Collator`). An empty field is always last. The last sort key is the document ID, so pages never jump.
- `total` is the full number after the filter. On request the answer holds counts per year, type, person, issuer (max 50) and state for the filter chips.
- The code goes through all entries for each request. 5,000 entries need no other structure. Target: L62, server time below 50 ms (T).
- **Open: the 50 ms are not reached.** The trial needed 71 ms (median) for 5,000 entries on one GitHub machine ([run](https://github.com/artyomsv/scrivener/actions/runs/51478162346)) and 138.5 ms on another one ([run](https://github.com/artyomsv/scrivener/actions/runs/51482848129)). The code was not tuned. L62 passes. The target stays.

Uploads without a document (`RECEIVING`) are only in `GET /api/uploads`.

---

## 14. Search index

### 14.1 Parts

- `text-index` (module): analyser rules, index fields, query building, hit finder. No storage, no keys, no user. `agent` uses the same rules for the corpus.
- `search` (package): one `VaultIndex` per open vault, snapshot, catch-up, limits.

One `VaultIndex` = one Lucene `IndexWriter` on a `ByteBuffersDirectory` with blocks of max 256 KiB, one `SearcherManager`, and the catalogue. The default blocks of Lucene are larger and need too much memory (14.7). An architecture test (T-ARC-40) refuses each class of Lucene that writes to a disk in the product code, for example `FSDirectory`, `MMapDirectory` and `NIOFSDirectory`.

How long it lives:

- `VaultIndexes` holds the indexes by vault ID. It makes one at `VaultOpened` and drops it at `VaultClosed` (01, section 11.1). The place of the vault is free only after that, so an old and a new index of one vault never exist together.
- A caller gets the index only with the `OpenVault` of its use. So its session is checked, and no ID of another vault leads to an index. Before the index is there, the answer is `service_unavailable` (14.5).
- An update runs after the commit (14.3), so after the use of the vault. For this the caller may keep the `VaultIndex`. The drop waits for the calls that run. After it, the object holds nothing, and each call answers `vault_locked`.
- Each index has its own analyser, because an analyser keeps the last text of each thread. The shared query cache of Lucene is off: it is one for the whole process, so it would keep search words after a lock.

### 14.2 Entries

| Entry | Key | Stored | Searched |
|---|---|---|---|
| Document | `d:<documentId>` | Catalogue entry (JSON) | name, issuer |
| Page | `p:<uploadId>:<page>` | document ID, page set version, page text | text |

An update replaces the entry with the same key, so it can be repeated.

Index fields of a text:

| Field | Content | Use |
|---|---|---|
| `word` | Folded words with positions | Exact words, phrases |
| `stem` | Words with German word endings removed | Other forms of a word |
| `part` | Pieces of 3 characters | Parts of a word |
| `number` | Numbers in the normal form of 9.2, without decimals that are only zeros | Amounts |

The text of a page uses these names. A document entry has the same four fields for its name (`name_word` and so on) and for its issuer (`issuer_word` and so on), so a phrase never matches over both.

Page entries hold no filter data. A search with filters first asks the catalogue for the permitted documents and then limits the pages by their document ID. So a changed year does not need the text again.

### 14.3 Writing

1. The records are written first, in their transaction.
2. After the commit, the same thread updates the index and refreshes the searcher.
3. Then the change goes into the feed. So a browser that reads after a change sees the new state.

If step 2 fails, the index is marked as damaged and the catch-up of 14.5 runs. The records are always the truth.

### 14.4 Snapshot

The locked copy of the index in S3. It makes the next unlock fast. It is never needed to restore data.

The row `index_snapshot` (one per vault) holds this locked list:

| Field | Meaning |
|---|---|
| `indexVersion` | Our own number. It grows with each change of analyser rules, entry format or Lucene main version |
| `files[]` | Lucene file name, object ID, true size, SHA-256 |
| `recordVersions` | Hash over ID and version of all indexed records. If it fits, the catch-up of 14.5 is skipped |

`IndexSave` (max every 60 s after changes (T), and at lock):

1. Commit the writer and hold this commit (`SnapshotDeletionPolicy`).
2. Lucene files never change after they are written. So only files with a new name are locked and sent. The others keep their object.
3. One transaction: write the new list with version + 1, and mark the objects that are no longer named for deletion.
4. Release the commit.

A crash before step 3 leaves the old snapshot complete. The new objects have no owner and are purged.

**At lock.** The session row is deleted first, and after that the vault key must not be used. So the service prepares the data keys for the next save early, while the session is valid: it makes them, locks them with the vault key and holds both forms in memory. The save at lock uses only these prepared keys. It has 3 s (L27) inside L04. If it does not finish, it is stopped, and the old snapshot stays. After a key change, prepared keys with an old epoch are thrown away.

**File count.** Compound files on, max 10 segments (T), merges in the background with one thread. This keeps a snapshot at about 10 to 40 objects (T).

### 14.5 Opening

The unlock answer does not wait for the index. The vault is `OPEN` when the vault key is there. List and search requests wait up to 5 s for the index, then answer `service_unavailable` with `Retry-After: 2`.

1. Check L60 and L61. The size of the snapshot is known from `padded_bytes`. A vault without a snapshot needs a rebuild, so it counts with L66. If the sum of all open indexes would be above the limit: `vault_capacity_reached`, before the vault session is made.
2. Open the locked list. Wrong `indexVersion`: rebuild (14.6).
3. Load the files, 4 at a time (T), open them and compare the hashes. A missing file, a wrong hash or a Lucene error: rebuild.
4. **Catch-up.** Read the versions of all records and compare them with the index:

```sql
SELECT id, version FROM vault.document WHERE vault_id = :vault;
SELECT document_id, max(version) FROM vault.value_set WHERE vault_id = :vault GROUP BY document_id;
SELECT id, version FROM vault.page_set WHERE vault_id = :vault;
SELECT id, version FROM vault.upload WHERE vault_id = :vault;
```

| Compare | Action |
|---|---|
| Record is newer, or not in the index | Read the record, index it |
| Entry has no record | Delete the entry |
| Record is **older** than the entry | Index the record, write `SECURITY_ALARM`. Normal reasons do not exist: the index is always written after the record, and a restored database brings its own older list |
| Equal | Nothing |

5. Read the catalogue entries into the map.

So a crash, a stopped save or an old snapshot never gives a wrong list. The last row is also a small extra test against a record that somebody put back. It is no full protection (architecture.md 4.4).

### 14.6 Rebuild

Reasons: first open, new `indexVersion`, damaged or missing file.

1. First all documents: uploads, documents and value sets, in groups of 200 (T). Now list, filters, checklist and duplicates work.
2. Then the page sets, newest documents first. Search works from the start and says in each answer: `complete: false`, `indexedPages`, `totalPages`.
3. Save a snapshot every 60 s. A lock in the middle loses no work: the catch-up continues.

Until step 1 is complete, list and facts requests get `service_unavailable`. They must not show a list with holes.

The index is never migrated, only built again (NFR-56).

### 14.7 Memory

| Item | Rule |
|---|---|
| One open index at rest | L60: 256 MiB. Above it, new uploads get `vault_full`. The vault still opens, and reading and deleting work |
| One index during a rebuild or a merge | Counts with L66: 320 MiB, until the rebuild or the merge is complete. This alone never gives `vault_full` |
| All open indexes | L60: 1 GiB |
| Writer buffer | 16 MiB (T), counted in L60 |
| Blocks of the `ByteBuffersDirectory` | Max 256 KiB |

Measured in spike 2 with 25,000 made pages of about 2,000 characters and the garbage collector G1, on GitHub machines and not on the target host (run [1](https://github.com/artyomsv/scrivener/actions/runs/51478162346) and run [2](https://github.com/artyomsv/scrivener/actions/runs/51482848129)). The Lucene files have 141.8 MiB.

| Heap | Default blocks | Blocks of max 256 KiB | Run |
|---|---|---|---|
| Fresh index, open | 213.9 MiB | 158.9 MiB | 1 |
| At rest, after new pages for 999 of 5,000 documents | **314.5 MiB** | 181.1 MiB | 2 |
| Largest of 9 samples during these changes, with merges | 491.8 MiB | 303.5 MiB | 2 |
| Smallest heap for a complete rebuild, without the test program | 416 MiB | **320 MiB** | 1 |
| Smallest heap of the whole process for these changes in one go, with 32 MiB of the test program | more than 768 MiB | 640 MiB | 2 |

- With default blocks, an index that was changed does not fit into L60. With small blocks it fits, also with the writer buffer.
- L66 is the measured need of a rebuild. It is also above the largest sample during merges.
- The last line is a hard case: one document of five changes in one go. If L66 is enough for it: not verified.
- A smaller field `part` (pieces only from the list of different words) is not needed for L60. It makes the files smaller (89.6 MiB), but saves little heap with default blocks (194.1 MiB).

After a lock, the service stops the merges, closes the writer without a last commit, drops the map and forgets all references. A test asks the garbage collector if one is left. Java uses the memory again later; it is not overwritten at once.

---

## 15. German text rules

### 15.1 Fold

The fold is a fixed table. It looks at one character at a time and never at its neighbours. So a word part is folded in the same way as the full word. For this reason we do not use the German normalisation of Lucene here: it treats `ue` differently after some letters.

| Step | Rule |
|---|---|
| 1 | Unicode NFKC, then lower case with fixed rules (`Locale.ROOT`) |
| 2 | `ä` to `ae`, `ö` to `oe`, `ü` to `ue`, `ß` to `ss` |
| 3 | Other marks removed: `é` to `e`, `à` to `a` |
| 4 | All kinds of apostrophe to `'`, all kinds of hyphen to `-` |

A character is a letter or sign together with its own marks, so `u` with a separate mark of two dots is `ü`. A soft hyphen is removed, as in the page text (6.4).

Each step keeps a map from the new to the old position, so that a hit can be shown in the original text.

### 15.2 Words

- A word at a line end with a hyphen is joined for the index: letter, `-`, line end, **small** letter. `Kinderbe-` + `treuung` becomes one word. Exception: no join before `und`, `oder` and `bzw`, so `Ein-` + `und` stays two words.
- Words are cut by the standard rules of Lucene. Max 100 characters per word.
- No stop words are removed.
- Nothing is joined over a page end.

### 15.3 Fields

| Field | Chain |
|---|---|
| `word` | join line ends, cut words, fold |
| `stem` | join line ends, cut words, lower case, `GermanNormalizationFilter`, `GermanLightStemFilter` |
| `part` | join line ends, cut words, fold, pieces of exactly 3 characters. The next piece has position + 1; a new word has position + 2 |
| `number` | join line ends, connect digit groups, cut words. Only words that 9.2 can read as a number, in the normal form. Decimals that are only zeros are left out, so `100`, `100.00` and `100.--` give the same entry; the normal form of a value (9.2) keeps them. Groups with an apostrophe or a thin space are one number. Groups with another space (`1 111`, also `CHF1 111`) can also be two numbers, so they give no entry |

Because of the gap between words in `part`, a row of pieces matches only inside one word.

### 15.4 Test table (part of the tests)

| Search | Must find | By |
|---|---|---|
| `Betreuung` | `Kinderbetreuungskosten` | `part` |
| `Betreuungen` | `Kinderbetreuungskosten` | `part` of the stem |
| `aerzte` | `Ärzte` | `word` |
| `Ärzte` | `Aerzte` | `word` |
| `Beitrag` | `Beiträge` | `stem` |
| `strasse` | `Straße` | `word` |
| `trieb` | `Betrieb` | `part` |
| `Betreuung` | `Kinderbetreu-` line end `ungskosten` | `part` |
| `0.01` | `0,01` | `number` |
| `100` | `100.00` and `100.--` | `number` |
| `ab` | `ab`, and not `aber` | `word` only |

OCR often loses the two dots (`Arzte`). `stem` finds this for full words, not for word parts.

A German word list for compound words is not used. Its licence must be checked first (FR-42).

---

## 16. Search and highlighting

### 16.1 Query

There is no query language. All signs except double quotes are normal text. First the text gets the form of a page text (6.4): Unicode NFC, without soft hyphens. White space at both ends is cut.

1. Max 200 characters (UTF-16 units) and 10 words (L25). Above it: `invalid_field` with `too_long`. Words are cut at white space, and the words of a phrase count too. A piece of only signs (`&`) is no word and is ignored. A thin space between two digits is a group sign and does not cut.
2. Text in double quotes is one phrase on `word`, with weight 8 (T). All kinds of double quotes are equal (`"`, `„ “ ”`, `« »`), because phones write their own. A quote without a partner is ignored.
3. Each other word becomes one group. All groups must match on the same page (AND).

| Alternative in a group | Weight (T) | When |
|---|---|---|
| `word` equal | 8 | always |
| `number` equal | 8 | if the word can be read as a number |
| `stem` equal | 4 | word has letters and at least 3 characters |
| `part` row of pieces of the word | 1 | word has at least 3 characters |
| `part` row of pieces of the stem | 0.5 | stem has at least 5 characters |

A word with 1 or 2 characters is searched only as it is: on `word`, and on `number` if it is a number. If the standard rules of Lucene cut a word again (`Nord-See`), the words from this cut are one row in each field. For `part`, each of them must have the length of the table. The scores of all alternatives that match are added. So a page with the same word is before an equal page with only a part of it, also for a long word with many pieces.

4. A document entry matches in the same way on name and issuer, with double weight.
5. The filters of section 13 work for the search too.

An empty query, also one of only signs, is `invalid_field` with `required`. The query is never logged, never in a URL and never in an error answer.

### 16.2 Answer

Hits are grouped by document. The order is the best page of a document, then the newest document. `total` counts documents.

```json
{
  "complete": true, "indexedPages": 1, "totalPages": 1,
  "total": 1, "offset": 0, "limit": 50,
  "items": [{
    "documentId": "00000000-0000-4000-8000-000000000002",
    "nameMatches": [],
    "pageCount": 1,
    "pages": [{
      "page": 1,
      "pageSetVersion": 1,
      "snippet": "TEST Betrag CHF 0.01",
      "snippetMatches": [[5, 6]],
      "matches": [[5, 6]]
    }]
  }]
}
```

- Max 3 pages per document in the answer; `pageCount` says how many match. The page number is that of the upload.
- `matches` and `snippetMatches` are lists of `[start, length]` in plain text, never HTML. The UI makes the marks itself, so text of a paper can never become code in the page.
- A snippet has max 200 characters (UTF-16 units) around the first match and is cut at word ends. A word that is joined over a line end (15.2) is not cut there. Only a word that alone is longer than the snippet is cut inside, and never inside a character.

### 16.3 Hit finder

Lucene finds the pages. For the pages in the answer (max 3 x page size), the class `HitFinder` in `text-index` finds the places:

1. Take the stored page text and run the same chains as for the index.
2. For `word`, `stem` and `number`: keep the place of each equal word. Each word of a phrase or of a row (`Nord-See`) has its own place.
3. For `part`: find the folded word part in the folded text of each word, and go back with the position map. Mark only the part, not the full word.
4. Join overlapping places. Max 50 per page (T): the first ones in the text.

A page without a place after this step is dropped and logged as a technical count. A test proves that this does not happen for the table of 15.4.

### 16.4 On the picture

The page P06 gets the document, the page and the `matches` from the search page in memory, not in the URL. It loads `/pages/{page}/text`, finds the words that overlap with each `[start, length]`, and draws their boxes over the picture. After a reload of the page, the marks are gone and the document stays.

The words of the text path have the same `start` and `length` as the index, because both come from the same page set. Both answers hold `pageSetVersion`. If it changed since the search, the UI shows no marks.

---

## 17. History across years

| Function | Rule |
|---|---|
| Papers of earlier years (FR-33) | Same upload, reading, list and search. There is no limit on the year except 8.3 |
| Year in the list | The filter shows all years that documents have, also without a period |
| New period | A year is made as a period only when a person confirms the year of a document or adds the year on P09. A year that a machine read makes no period. Else a wrong digit would create a year |
| Same paper in other years | `GET /api/documents/{documentId}` gives `otherYears`: documents with the same type, person and folded issuer, one entry per document, newest year first, max 20 |
| Value of the year before | For the same field in `otherYears`, year - 1, exactly one document and one value: shown beside the value with its state. If there are more, nothing is shown |
| Filed returns of earlier years | A normal document with a type of the pack. It is not a `filing` |
| No return for this year | `YearSupport` of the pack decides (07). List, search and checklist still work |

Two histories are different things: 9.3 is the history of one value inside one document; this section compares different documents.

---

## 18. Export

### 18.1 Flow

1. Fresh check with purpose `EXPORT`. The page warns: the files are not encrypted.
2. `POST /api/exports` makes a plan in memory: a list of record IDs and versions, cut into parts of max L64. It returns the ID of the export and the parts with number and estimated size. The access log gets `EXPORT_STARTED`. The check is used and this line is written in one transaction, so there is one line for each export and no export without it. The line names the session, and no ID of the export.
3. `GET /api/exports/{exportId}/parts/{part}` streams one ZIP.

| Rule | Value |
|---|---|
| Life of the plan | 4 h (L26), or until a restart, "Lock everywhere", the logout of the login that asked for it, the deletion of the account, or a new export of this user |
| What ends no plan | A lock of one browser, and the idle or total end of a session. The logout of another login of the same person |
| Two exports at once | Each needs its own check. Both are written in the log, and only the plan that is ready last stays. A request that is refused leaves the older plan as it was |
| "Lock everywhere" while a plan is made | No plan stays. If the check is used already, the answer is `vault_locked`, and the line in the log stays |
| Memory | Max 20 plans of all users (L88), and one for each user. One more ends the oldest plan; this person prepares the export again. L16 limits the size of one plan |
| What stays in memory after a lock | Only IDs and numbers, no names |
| Next part | Needs an open vault, but no new fresh check. This can also be the vault of another login of the same person. The plan still ends only with the logout of the login that asked for it |
| Running part after a lock | May finish. At the start, the service opens the data keys of exactly this part and does not use the vault key again. It overwrites these keys at each end of the part: done, a fault, or the browser went away. Part 1 also has the tables: section 18.2, "When the files of part 1 are made" |
| Running part after the end of its plan | May finish too, for the same reason: after 4 h, "Lock everywhere", the logout or the deletion of the account. The next part is `not_found` then, or `vault_locked` while the vault is locked. After the deletion of the account, the part gets only what S3 still has. One exception: if the access log of part 1 is not whole yet, the connection is cut, because nobody finds the own lines any more and a short log would look like a whole one |
| Parallel | One part stream per user, else `too_many_requests` with `Retry-After: 30`. While one runs, `POST /api/exports` gives `state_conflict` and uses no check |
| A part that starts while a new plan is made | Only with two tabs at the same moment. The part ends well. The new plan takes the place of the old one, so the next part of the old plan is `not_found` |
| When the place is free again | At each end of the stream. The service sees at its next write that a browser went away |
| Repeat | Each part can be loaded again |

**A part and the other work.** A part takes none of the places for uploads (L14), and it is no download of one original (section 4). So a person can work on while it runs, and only a second part and a new export wait. A part holds one thread and one connection to S3, and no connection to the database. `web` cuts a browser that takes nothing for 60 s, the default of nginx. Measured once ([run](https://github.com/artyomsv/scrivener/actions/runs/53289876085)): the place was free after 62 s, and a browser that took about 50 KB each second was not cut in 150 s. No test repeats this. The planned limit for downloads of one original (artyomsv/scrivener#1338) shall not count a part. There is no limit for the parts of all users together: each user can hold one thread and one connection to S3. L88 is no such limit, because a part goes on after the end of its plan.

**A part writes no line in the access log.** `EXPORT_STARTED` stands for all parts of its export, and README, section 18, has no action for one of them. Only a file that somebody changed gives a line `SECURITY_ALARM`, with the ID of its upload.

The browser loads a part as a normal download, not into page memory.

**What is in a part:**

- The originals stand in the order of their uploads, the oldest first. Their numbers go on over all parts. A part ends before the original that would bring it above L64.
- An original is never cut. One that is larger than L64 gets a part of its own, and this part is larger than L64.
- There is always a part 1, also without any original, because it holds the tables. Its size is 0 then.
- The size counts only the originals, without the tables, the text and the ZIP.
- The plan has each upload whose file is complete in the storage, also when its reading has not ended or has failed. It does not have an upload that is still on its way, a blocked one (virus) or one that does not open (damaged, or its old key is missing). `export.json` names all of these (section 18.2). The rows of a deleted upload are gone at once (section 19), so it is not there either.
- An upload whose record has a format that this version does not know stops the whole export with `internal_error`. It is not damaged: a newer version wrote it, and an export without it would look complete. No plan is made, no line `EXPORT_STARTED` is written, and the check stays good until its end.
- An upload that comes after the plan is not in this export. What happens with a record that is deleted or changed after the plan: section 18.2.

### 18.2 Content

```text
part 1, before the originals and in this order
  README.txt                 what is in it, in German and English
  export.json                format version, app version, time, parts, skipped files
  data/documents.csv         one row per document
  data/vault.csv             the vault, the persons, the years and more, for a person
  data/vault.json            the same for a program
  data/access-log.csv        own access log
all parts
  originals/00001_TEST-letter.pdf
  missing.csv                only when an original of the part is missing
  SHA256SUMS                 hash of each other file in this part
later, in part 1 (artyomsv/scrivener#471, artyomsv/scrivener#562 and artyomsv/scrivener#634)
  data/values.csv            one row per value, newest version
  data/values.json           the same with all versions, places and steps
  data/returns.json          returns and frozen copies
  data/questions.json        agent answers with citations, open questions
later, in all parts (artyomsv/scrivener#471)
  text/00001_TEST-letter.txt
```

- One upload is one original, also after a split. `documents.csv` names the original and the pages of each document.
- Page images, the index and old page set versions are not in the export. They can be made again from the originals.
- A changed record is exported in its newest version.
- `README.txt` names all that is not in the export, because a person reads it before the deletion of the account. The pull request that adds one of the later files takes its line out of `README.txt` and out of this table. A new field of the vault, a person, a year, a key, a document or an upload is red in two tests until somebody decides about it: `ExportFieldsTest` fills each field of these records, makes an export and looks for each value in the files of part 1. What is not there must be in its list, with the reason. If several fields have the same value, for example a state or "true", the value must be there so many times. A new table or column with closed bytes is red there too, whatever its name is. `ReadmeFieldsTest` wants a word in the text for each field, or the decision that it needs none.

| Not in the export today | Comes with |
|---|---|
| The text, the amounts and their places on the pages | artyomsv/scrivener#471 |
| The returns with the own entries, and the frozen copies | artyomsv/scrivener#634 |
| The questions and answers | artyomsv/scrivener#562 |
| The place of a property on its page, also of the newer value of one that `differs` | artyomsv/scrivener#471 |
| The title of an item that is marked "not needed". The export has its ID | artyomsv/scrivener#548. Before that, nobody can set the mark |
| The reading state of an upload: reading failed, pages that nobody could read | not planned. A person can read the original |
| The name and the email of the login. They are in Keycloak, not in the vault. The language and the cost limit of the account | not planned |

**When the files of part 1 are made.** The service reads the vault once, in the transaction that also opens the data keys of the part. There it makes `README.txt`, `export.json`, `vault.json` and the rows of `documents.csv` and `vault.csv`. After this, nothing needs the vault key.

| Question | Answer |
|---|---|
| Why not read the rows later, piece by piece? | The records need the vault key, and a lock must end its use at once. So either the key stays or the rows. The rows are less |
| How much is this? | One row for each document, so L16 is the limit. About 2 MB for 5,000 documents with usual names, and about 20 MB when each text has its full length. `vault.csv` and `vault.json` are usually below 0.1 MB: they have a row for a document only when it has a newer value or the mark of a copy. They have about 25 MB more if each of the 5,000 documents has five newer values, a mark and texts of full length. 200 years with 50 marks each are about 2 MB of this (all calculated, not measured). During the transaction also the locked records of all uploads and documents |
| How long is it in the memory? | Until its turn in the ZIP. These files come first, and each one is forgotten when it is written. So while the originals are on their way, only their names and data keys are there |
| And the access log? | It has no limit but its 12 months, and it needs only the login. So it is never whole in the memory: the service reads 500 lines, writes them and asks for the next older ones, each time in an own short transaction. It works after a lock |

These files say how it was at the start of part 1. They stand before the originals, and the other parts come later, so they cannot know of a file that breaks after this. They also do not know of a data key in a later part that was lost before, because part 1 opens only its own keys: the number of missing originals can be 0 then. `missing.csv` of the part is right in both cases, and `README.txt` tells the person to look for it in each part. The next try of part 1 knows each file that broke before.

**The files and the lists of part 1 agree.** The service asks the database first for the files of the part and then for the lists. If an upload is deleted or blocked between the two questions, the lists decide: the part leaves its file out and names it in `missing.csv`.

**The lists are no snapshot.** They come from several statements of one transaction, each of which sees what was saved before it: documents, uploads, vault, keys, years. If another tab changes something in these milliseconds, two lists can differ. Example: it takes a person off a document and removes the person. Then `documents.csv` still has the ID, and `vault.json` does not know it. A new export has both as they are now.

**All parts must come from one plan.** No part names its plan, because the ID of an export is in no file. After a new plan the numbers can be other ones, so `README.txt` tells the person to load all parts again.

**`export.json`**

| Field | Content |
|---|---|
| `formatVersion` | 1. A change that another program would not understand adds 1 |
| `appVersion`, `createdAt` | The release of the app, and the start of part 1 in UTC |
| `parts` | For each part: `number`, `plannedOriginals`, `bytes` (without the tables), `firstNumber` and `lastNumber` of its originals. The last two are missing for a part without one |
| `originals` | How many originals all parts have together. With `skipped`, this is each upload of the vault and of the plan |
| `documents` | The number of rows in `documents.csv` |
| `unopened` | How many entries do not open: the vault, the years and the names of the keys with a `problem` in `vault.json`, and the rows with a `problem` in `documents.csv`. Uploads do not count, because `skipped` has them |
| `skipped` | Each upload without its original: `number` (only if the plan has it), `upload` (its ID), `name` (only if somebody can read it, and exactly as it is stored) and `reason` |

It has no `sub`, no name of a file in S3, no key and no ID of the export.

| `reason` in `skipped` | When |
|---|---|
| `virus_found` | The upload is `BLOCKED` |
| `record_content_damaged`, `old_key_missing` | Its record does not open, so nobody knows its file |
| `file_damaged` | Its data key is lost or does not open (only seen for the originals of part 1), or an older try of a part with this plan saw that the file is lost or changed |
| `not_complete` | It is still on its way, or its file never came |
| `after_plan` | It came after the plan. A new export has it |
| `deleted` | The plan has it, and the vault does not have it any more |

Without this list a person could export, delete the account and never learn that an original is missing. `README.txt` has the same number.

**`documents.csv`** has one row for each document of the vault, the oldest upload first, also when its original is not in the export:

| Column | Content |
|---|---|
| `document` | ID of the document. The access log names the same one |
| `name` | As the person sees it |
| `part`, `original` | The part and the path of the file in its ZIP. Only a file that the export has, else both are empty |
| `original_missing` | The reason as in `skipped`, when `original` is empty |
| `first_page`, `last_page` | Empty: the whole file |
| `type`, `year`, `person`, `issuer`, `document_date` | The value. The type has its official German name, and the person has the name from the vault. If nobody knows the name any more, the ID stands there |
| The same with `_state` | `checked`, `not_checked` (state `MACHINE`), `unclear`, or `differs`: a newer reading found something else, and nobody has decided. Empty: nothing was read yet |
| `person_id` | ID of the person, also when `person` has the name. Two persons can have the same name, for example father and son. Empty: no person is set |
| `person_on_paper` | The name on the paper, when no person of the vault has it |
| `uploaded_utc` | Time of the upload |
| `problem` | `record_content_damaged` or `old_key_missing`: the document itself does not open. Then the row names no file, because the readable column with its upload can be wrong |

A document whose record has a format that this version does not know stops part 1 with `internal_error`, as an upload stops the plan.

**`vault.json`** has what the person typed about the vault. Names are camelCase, times are UTC in the form `1970-01-01T00:00:00Z` (parts of a second can follow the seconds), and a field without a value is not there. A text is exactly as it is stored. A person or a program can join the files by the IDs: a document has the ID of the column `document`, and a person has the ID of the column `person_id`. The access log names records by the same IDs. Names cannot join them, because two persons or two documents can have the same one. The fields, in this order:

| Field | Content |
|---|---|
| `formatVersion`, `createdAt` | 1, with the same rule as in `export.json`, and the same time as there |
| `vault` | `id`, `name`, `place` (`jurisdiction`, for example `CH-ZH`), `problem` |
| `persons` | `id`, `name`, `role` (`PRIMARY`, `PARTNER`, `CHILD`, `OTHER`), `birthYear`, `problem` |
| `years` | The newest first: `id`, `year`, `packId`, `notNeeded` with `item` (the ID of the item in the pack) and `markedAt`, `problem` |
| `keys` | The oldest first: `id`, `kind` and `state` (README, section 9.3), `name`, `number` (the one on the sheet of a recovery key), `createdAt`, `problem`. **Nothing else**: no key, no public key, no sealed vault key, no check value of the list, and nothing that helps to find a key. An old key that a restore brought back has the state of the table, mostly `ACTIVE`: outside the app, no key opens anything |
| `newerValues` | One for each property that `differs`: `document`, `property` (the column of `documents.csv`), `state` (the one of the value there: `checked`, `not_checked` or `unclear`, because the column itself says only `differs`), `value` (as it would stand in the column), `valueId` (only for a type and a person) |
| `samePapers` | One group for each paper that was there first: `document`, and `copies` with `document`, `reason` (`SAME_FILE`, `SAME_PAPER`), `decision` (`SAME`, `DIFFERENT`; not there: nobody has decided) and `decidedAt` |

**`problem`** is `record_content_damaged` or `old_key_missing`, as in `documents.csv`. The entry then has its ID, for a key also the kind, the state and the time, and nothing else. It hides no other entry. The persons are a part of the record of the vault, so they are damaged with it: then `persons` has only the IDs that the documents name, each with its `problem`. This list can be too short: a person that no document names is in no file. Of all this, `unopened` counts only the vault. `README.txt` says both in its section 3. It has the number of all entries that do not open, and tells the person to ask the operator before a deletion. A record of a newer format stops part 1 with `internal_error`, as a document does.

**`vault.csv`** has the same for a person without a program, one row for each fact: `text_de` and `text_en` (what it is, in words), `name` (what it belongs to: the person, the year, the key, the document), `value`, `time_utc`, `record` (the ID), `value_id` and `problem`. `value_id` is the ID of the document, the person or the type whose name is in `value`. If nobody knows this name, the ID is in both. The rows have the order of `vault.json`. Codes that only a program needs (`packId`, `reason` of a copy, `state` of the value before) are only in `vault.json`.

| Why one table with words? | |
|---|---|
| `vault.json` alone | Windows has no program for it, and the two documents of a pair would be only IDs |
| A part of `README.txt` | This text explains, and it has no content. A file that a person shows to somebody for help must not hold the names of the family |
| One table for each kind | Six more files, most of them with one or two rows |

**`access-log.csv`** has the own lines, the newest first, as the page for the activity (part 08, P21). Columns: `time_utc`, `action` and `reason` (the codes of README, sections 18 and 9.2), `text_de` and `text_en` (the same in words), `record` and `session` (IDs). The words are in the code, because nobody finds them on a page when the app is gone. The line `EXPORT_STARTED` of this export is there too.

**`README.txt`** is German first and then English. It warns that the files are not encrypted, has the numbers of parts, originals, skipped uploads, documents and entries that do not open, says how the ZIP files are called and how the numbers of the originals go on over all parts, explains each file, reason and state and the columns of the tables that a person needs, says what is not in the export and that a long file name is cut, and has one command each for Windows (PowerShell) and macOS that checks `SHA256SUMS`. UTF-8 with byte order mark and CR LF, so that also the old Notepad shows it right.

**One rule for each original of the plan:** it is whole in the ZIP, or `missing.csv` of the same part names it, or the connection is cut. So no original is missing in silence.

`missing.csv` is only in a part that misses an original, before `SHA256SUMS`. Its columns are `number` (the one of the plan, so the numbers of the other files have a gap), `name` (empty if nobody knows it) and `reason`:

| `reason` | When |
|---|---|
| `deleted` | The upload was deleted after the plan, also while the part runs if S3 does not have the file any more when its turn comes |
| `virus_found` | It became `BLOCKED` after the plan |
| `record_content_damaged`, `old_key_missing` | Its record does not open any more |
| `file_damaged` | Its file is lost in S3, somebody changed it, its size is another one than in its record, or its data key does not open |

- A change that is seen before the first byte of the file leaves only this file out. A file that became longer is always seen there, because S3 tells its size first. A file in a ZIP cannot be taken back, so a change that is seen later cuts the connection. The plan remembers this upload, and the next try of the same part names it in `missing.csv`. Each changed file gives the alarm `object_changed`.
- S3 that does not answer is no changed file. Before the first byte of the ZIP the answer is `service_unavailable`, later the connection is cut. The person tries the part again.
- The first bytes go to the browser only after about 64 KiB. So a fault in the first small files can still have its usual code. In part 1 the tables count too: with some hundred documents, a fault of the first original cuts the connection.
- Each run of `images gate` shows that no part leaves a file on a disk of a container of the local stack (T-DOC-22), and that the export opens without the app (T-DOC-11).

### 18.3 Format rules

| Topic | Rule |
|---|---|
| File names | A number and the cleaned name. Not allowed: path signs, control signs, `:`, `*`, `?`, `"`, `<`, `>`, the vertical bar, a dot or space at the end, reserved Windows names. Max 100 characters and max 255 bytes in UTF-8 with the number, because most file systems of Linux take no longer name |
| How a name is cleaned | A forbidden sign, also one that nobody sees (for example U+202E), becomes `_`. Dots and spaces at the end go. A reserved name gets a `_` in front, for example `00001__CON.pdf`. An empty name becomes `file`. The number has at least 5 digits. A cut name keeps its ending up to 10 characters |
| ZIP | Names in UTF-8. A name with other signs than ASCII is there twice, also as "Info-ZIP Unicode Path" (`0x7075`), because `unzip` 6.00 writes an umlaut as other signs without it. No password, not compressed again. Originals and text are written one after the other, max 8 MiB in memory (T) |
| ZIP64 | Not needed with the limits: a part has max L64, or one original of max L11, and max L16 files. With larger limits, the writer uses ZIP64 by itself above 4 GB or 65,535 files. The test goes over 4 GB |
| `SHA256SUMS` | The last file. One line for each other file of the part: the hash in small hex letters, two spaces, the path, LF. This is the form of `sha256sum`. The hash is calculated from the bytes that go into the ZIP |
| Headers | `Content-Type: application/zip`, `Content-Disposition: attachment; filename="export-1.zip"` with the number of the part and nothing of the person, `Accept-Ranges: none`, `Cache-Control: no-store`. No `Content-Length`, because nobody knows the size before the end |
| CSV | UTF-8 with byte order mark, `;`, all text in double quotes, amounts with `.` and without group signs, one column for the currency. Each line ends with CR LF. A `"` inside of a text is written twice. A missing value is an empty cell without quotes. A sign that nobody sees (for example U+202E), a control sign but tab and line end, and half of a character become `_` |
| CSV cells that a spreadsheet could run | Text that starts with `=`, `+`, `-`, `@`, tab or line end gets a `'` in front, also the name of a column. The rule for hidden signs comes first, so no such sign hides a `=`. Number columns hold only our own number format. `values.json` will have the exact text |
| Broken stream | The connection is cut, and the answer has no end. The service waits until the connection is closed before it gives the fault to Quarkus. Else Quarkus writes the end of the answer behind the bytes that still wait, and a slow client gets a half part that looks whole. So the browser shows a failed download. A ZIP without its end cannot be opened, so a half part is never taken for a full one |

Test for MVP point 7 (T-DOC-11): a small program in `stack-tests` knows only `README.txt`, in German and then in English. It opens the parts with the ZIP library of Java, compares all hashes with `SHA256SUMS`, runs the command of the text, and compares the numbers, the lists and the tables `documents.csv` and `access-log.csv` with the originals. A test compares the originals with what was uploaded. `data/vault.csv` and `data/vault.json` have their own tests (T-DOC-21). The reader first looks for each sentence that it needs, so a text that leaves one out is red. T-DOC-22 looks for a part on the disks (part 10, section 8).

---

## 19. Deletion

Package `deletion`. The SQL is in 02. Order: **keys, rows, delete list, files.** A deletion of an account has its own order: **keys, delete list, files, rows, login** (02, section 14.2).

### 19.1 What depends on what

| User deletes | Goes away | Stays |
|---|---|---|
| Upload | File, all documents, page sets, values, split plan, jobs | Frozen returns, agent answers |
| Document, other documents of the upload stay | Document, all versions of its values, its index entries | Original file and page sets, because the other documents need them |
| Last document of an upload | As "upload" | As "upload" |
| Year (07) | As "document" for each document of the year, and the period with its return. Also the frozen copies of this return, but only after a second confirmation (`confirm=frozen`) that names them | Frozen copies of other years; documents without a year. All documents, if the year is damaged or another readable period has the same year (part 02, section 14.1) |

**The app must say it:** "This page is part of a scan with other papers. The scan stays until you delete the last of them." Agent answers can hold sentences from a deleted document. The delete dialog says so and links to the runs. It also names the storage time of the AI provider if a job sent the document there (NFR-55).

### 19.2 Steps for a document

1. Hold the row of the vault (02, rule R4). Compare what the person saw with what is there (03, section 6): the version, and whether the scan goes too. Then ask for frozen returns. If a frozen return uses the document and `confirm=frozen` is missing: `used_in_frozen_return`.
2. In the same transaction: move the marks of its copies (11.3), and start the reading of a copy that takes its place and was never read; cancel open jobs of the document; delete its data keys; delete its value sets and the row; if it was the last document, the same for the upload, page sets and split plan; mark all stored objects for deletion; insert a deletion task `RUNNING`, and one more for the upload if it went too; write one line `DOCUMENT_DELETED` for each document that goes. A deletion of an upload inserts one task, the one of the upload: its entry in the delete list takes all its documents along (02, section 14.3).
3. Update the index. Pages of a deleted document are removed from the search at once, also when the scan stays. The marks in other documents moved in step 2, before the rows went. Run 12.4 for the year.
4. `DeletionRun` starts at once: write vault ID, record ID and time to the delete list, directly after the commit of step 2. Then delete the S3 objects with all versions. Then `DONE`. With this order a restore does not bring the document back while S3 is slow (02, section 14.1).

After step 2 the content cannot be opened on the live system, even if step 4 waits for the storage. The worker repeats step 4 until it works. Each step can run twice.

A result of a cancelled job is refused with `attempt_outdated`. The old index snapshot can still hold words of the document. So a deletion starts `IndexSave` at once and does not wait 60 s.

After a restore, the delete list removes the same IDs again before any login (09).

### 19.3 Deletion of an unfinished upload

`DELETE /api/uploads/{uploadId}` in `RECEIVING` does not wait for a running stream and does not stop it. The stream goes on to its end. The end transaction of 3.4 then finds no row, the answer is `state_conflict`, and the object is purged. The access log gets no line, because the user never had this upload as a document.

---

## 20. Errors that the user sees

Codes are from README section 11. Texts are in 08.

| Situation | Code | What helps |
|---|---|---|
| Wrong file type | `file_type_refused` | Send PDF, JPEG or PNG |
| PDF, or a file inside it, with password or locked against changes | `file_has_password` | Save it as a new PDF without this lock and send the new file |
| Virus | `virus_found` | Only delete |
| Damaged file | `file_damaged` | Send the file again |
| Too long | `too_many_pages` | Cut the scan into two files |
| Vault has too many pages | `vault_full` | Delete documents, or export and delete old years. Then read again |
| Single pages not readable | upload `READ` with `unreadablePages` | Read again, or type the values |
| OCR did not work after 3 tries | `ocr_failed` | Read again |
| No consent | no error; the values stay empty | Give a consent, or type the values |
| Limit of AI cost | `ai_limit_reached` | Type the values, or wait for the next month |
| Index is loading | `service_unavailable` with `Retry-After` | The page repeats the request |

A retry of a final error (`file_damaged`, `file_has_password`, `too_many_pages`) is possible, but the page does not offer it as the first choice: the original does not change.

---

## 21. Reuse from code-spire

Copied and adapted, with source path and commit in the file header. After a check of the author history (decisions.md 5.3).

| Take from `spire-object-store` (Apache-2.0) | Change |
|---|---|
| `ObjectStore`: one call, one time limit, fixed faults, max size of a read | `put` and `get` use a full `byte[]` today. New: streams with a known length, `list`, delete of all versions |
| `StoreFault` and `StoreFaults`: no server text leaves the module | None |
| `AddressGuard`, `NetworkAddresses` | They refuse loopback addresses at each connect. Local Docker uses the container name, so the rule can stay. `NetworkAddresses` comes from `spire-secrets`. `StoreAddressCheck` is not taken: it helps a person who types an address, and here nobody does |
| Test helper `S3TestServer` (SeaweedFS, pinned) | Tests for streams and versions |
| Signed links | Not taken. The browser never talks to S3 |

All else in this part is new. code-spire has no file upload, no Lucene index and no OCR.

---

## 22. Not verified

| Point | How to close it |
|---|---|
| RapidOCR on other scans. Measured with 40 made pages, scanned with a phone at about 220 to 245 dpi ([record](../spikes/spike-2-ocr.md)). Open: a flat scanner at 300 and 400 dpi, a plain photo, real papers with other fonts, stamps or handwriting | The owner scans the pages again; official samples |
| The real Safari and a real person see a part that is cut as a failed download (18.3). Chromium, Firefox and WebKit of Playwright do ([run](https://github.com/artyomsv/scrivener/actions/runs/53277286540)) | Before the first invited person |
| L46 (120 s per page) on a host with much other work. On an empty GitHub machine RapidOCR needs 7.21 s per page and max 11.11 s for one page, with made pictures ([run](https://github.com/artyomsv/scrivener/actions/runs/51848870998)). On a busy local machine one page took 153.5 s ([record](../spikes/spike-2-ocr.md)). Likely cause: the load | Slice 9; T-PER-03 on the target host |
| Two `OCR` units at the same time, and the target host | T-PER-03 |
| A whole page that is turned. RapidOCR runs without its step for turned lines, so another step must make the page upright first (6.2) | Slice 9, with a `TEST-` page turned by 90, 180 and 270 degrees |
| Memory and opening time of a full index on the target host; L63 with S3, the queries of the catch-up and the check of the vault code. On GitHub machines L60 fits with small blocks (14.7), and opening from the disk took max 2.60 s for the measured part ([run](https://github.com/artyomsv/scrivener/actions/runs/51482848129)) | Slices 13 and 14; T-PER-01 and T-PER-05 |
| L66 is enough when many documents change in one go; what happens when a merge, or a rebuild that is found only after the opening, has no room in the sum of all indexes | Slice 14 |
| Document list with 5,000 entries in less than 50 ms (section 13) | Slice 15 |
| L12 with scans: a clean grey page with 300 dpi has about 556 KB ([run](https://github.com/artyomsv/scrivener/actions/runs/51467829995)), so such a scan reaches L11 at about 90 pages and never the 200 pages of L12 | Decision about L11 and L12; real scans |
| S3 PUT of a stream with a known length, without a repeat, on the final host. Works on SeaweedFS 4.58 with 50 MB and a heap of 64 MB, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51674540667)) | The tests of slice 1 against the final host |
| L83 on the final host. Tested with SeaweedFS that hangs or is killed, and with a made server | The tests of slice 1 against the final host |
| The limit of 95 for amounts (L28). Preliminary: spike 2 had only six wrong amounts with the first setting and two with the chosen one | More scans, T-QUA-01 |
| The rules for the blocks of a text layer (6.4). They were tried only with made pages | Official samples, then the owner looks at pages of real papers |
| Text layers of real programs with faults. Spike 2 used planted faults, 12 pages of official forms and made pages (6.1) | Official samples |
| A second OCR of the amounts against a PDF that shows one number and holds another (6.1). The time is known: 0.57 s per page. Open: the decision, and a test with such a PDF | Owner; slice 9 |
| The request directly after a refused file reaches the service. nginx says `keep-alive` in the early answer and then closes the connection. Chromium, Firefox and WebKit on Linux lost and doubled 0 of 450 requests each, 27.12.2026 ([job](https://github.com/artyomsv/scrivener/actions/runs/52036520312/job/160895140712)). But Chromium sent only 2 of them on the connection of the refused file, and for the other two browsers this was not recorded. Open: this case in each browser, Safari on an iPhone, and a slow network between browser and `web` | artyomsv/scrivener#1143 |
| Phone browsers and HEIC | Test with real phones |
| Number of value set versions in real use | Count on the owner system |

---

## 23. Build slices

Each slice is one small pull request. "Needs" names slices of this part, or another part. The numbers of architecture.md 4.12 are in brackets.

| No. | Slice | Needs | Accepted when |
|---|---|---|---|
| 1 | `ObjectStore` with streams, faults, list and delete of all versions (2d) | 02: `stored_object` | A test against SeaweedFS writes and reads a 50 MB `TEST-` stream with max 64 MB heap. A too large read is refused |
| 2 | Announce and send one file: `LockingInputStream`, hash, padding, end transaction (2d) | 1; 01: open vault, streaming lock; 03: idempotency | A file with a `CANARY-` text is stored. The text is not in S3, the database, a log or on any container disk. All rows of the event table in 3.4 have a test |
| 3 | Limits and planned deletion of unfinished uploads (2d) | 2 | Each limit of 3.2 that the service checks gives its code. An upload without content is gone after L18 with a test clock |
| 4 | Document over all pages, plain list, download of the original (2d) | 2 | The downloaded file has the same SHA-256. The ID of another user gives `not_found` |
| 5 | Delete document and upload with deletion task and delete list (2d) | 4 | After a stop in each step, a restart finishes the work. No key, row or object is left |
| 6 | `SCAN` in `docproc` and its intake (3a) | 2; 04: slices 1 to 9. Same work as slice 10 there | `TEST-` files for each failure code of section 5 give exactly this code. The EICAR test file gives `BLOCKED`, and only delete works |
| 7 | `OCR` for pages with a text layer: page set format, intake checks (3b) | 6 | `start` and `length` cut the same word in Python, Java and TypeScript for a file with umlauts and an emoji. Each bad result of 6.4 is refused |
| 8 | Page images and image path (3b) | 7 | Two locked images that are exchanged in S3 are not shown and raise the alarm. The pictures hold no camera data |
| 9 | OCR engine for pictures, 40-page jobs, one bad page (3b) | 7, 8, spike 2 | A 90-page `TEST-` file makes 3 jobs. One damaged page is in `unreadablePages`; the rest is readable |
| 10 | "Read again", progress and state after a failure while locked (3b) | 9 | A job that fails after the lock shows its reason at the next unlock |
| 11 | `text-index`: fold, chains, query, `HitFinder` (3c) | - | The full table of 15.4 is green, with correct places in the original text |
| 12 | `VaultIndex` in memory, catalogue, update after a commit (3c) | 7, 11 | A new document is in list and search without a new unlock. No file is written to disk |
| 13 | Snapshot, prepared keys, opening, catch-up (3c) | 12 | The process is stopped at each step of `IndexSave`; after the unlock, list and search equal a full rebuild. A changed or missing index file starts a rebuild |
| 14 | Rebuild with `complete: false`, memory limits (3c) | 13 | With 5,000 generated `TEST-` documents the list works before the page text is complete. L60 and L61 give their codes |
| 15 | Filters, sort, counts, search path, marks on the picture (3c) | 12 | Each filter of section 13 has a test. A search word is in no URL and no log |
| 16 | Document data with marks and value sets by hand: add, confirm, correct, dismiss, history (3e) | 4, 12 | Two browsers change the same value: the second gets `version_conflict`. The history shows all versions |
| 17 | Intake of `EXTRACT`: quote search, state rules, match of a new reading (3e) | 16; 04: sandbox B; 06: reading call; 07: fields | Each row of 9.4 and 9.5 has a test. No path leads from a reading to `CHECKED` |
| 18 | Split by hand, then with a proposal of `SPLIT` (3f) | 16, 17; for the second half 06: slice 9 | A plan with a gap is refused. A document with an unchanged range keeps its ID. No page is without a document |
| 19 | Duplicates, year facts, calculated values, `ChecklistEngine` (3f, 4c) | 17; `pack-api` | The same `TEST-` file twice starts no second reading and counts once. The engine passes its table of 12.2 with a test pack that knows no tax word |
| 20 | Export (2f; first originals and access log, later the rest) | 4; 01: fresh check | A standard ZIP tool opens each part, all hashes match. A part that started before the lock finishes; the next one gives `vault_locked` |

Slices 1 to 5 and the first form of 20 come before OCR. Until 20 is done and D6 is decided, the app holds only `TEST-` data (architecture.md 4.12).
