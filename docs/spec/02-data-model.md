# 02 Data model

Status: design phase, 23.12.2026. No code exists. No SQL in this file was run. (T) marks a target that we propose and did not measure.

This part owns: columns, types, constraints, indexes, Flyway files, database roles, row-level security, the `Sql` helper, the content of each locked record, format versions, S3 layout, padding, and the SQL order of deletion. Names, states, codes and limits (L01 to L79) come from [README.md](README.md). Byte formats of locked and sealed columns are in [01-keys-and-sessions.md](01-keys-and-sessions.md).

Contents: 1 Rules. 2 Roles. 3 Row-level security. 4 Transactions and the `Sql` helper. 5 DAO classes. 6 Schema (DDL). 7 Grants and policies. 8 Data keys and record versions. 9 Content of locked records. 10 Format versions. 11 Padding. 12 S3 objects. 13 Important statements. 14 Deletion and retention. 15 Flyway. 16 Tests of this part. 17 Sizes. 18 Not verified. 19 Build slices.

---

## 1. Rules

| No. | Rule |
|---|---|
| R1 | The readable columns are those of [architecture.md 4.9](../architecture.md). Section 16.1 has the test |
| R2 | A column that holds user content is `BYTEA` with the prefix `locked_` or `sealed_`. There is no `JSONB` column |
| R3 | The database never sees a file name, year, type, amount, person, issuer, question, page count or reading state |
| R4 | Uniqueness of locked facts (for example "one period per year") cannot be a database constraint. The service checks it in the open vault, while it holds the row of the vault: the transaction first locks this row (`FOR NO KEY UPDATE`), then reads and opens the records, then writes. A transaction that takes this strong lock has always the same order: first the row of the idempotency key, then the row of the vault, then the rows of the records. So two requests never wait for each other in a circle. **One exception:** the step `ROWS` of an account deletion (section 14.2) takes the vault first and then the rows of `idempotency_key`. This cannot block a request for ever. `ROWS` takes the vault only when it is free (`SKIP LOCKED`). Its `DELETE` does not see the key row of a request that is not committed, so it does not wait for it. A request with a key that is committed already waits for the end of `ROWS`, but it holds nothing that `ROWS` needs: not the vault, because `ROWS` holds it, and no record, because the key row comes before the records. The trigger `refuse_old_epoch` also locks the row of the vault, but only weakly (`FOR SHARE`), and two transactions can have this lock at the same time. It runs for a new row with an epoch and for each write of the epoch in `data_key`, `unlock_method` and `vault_session`. So a transaction that needs the strong lock takes it before the first of these writes. The end of each file (`StoredObjects`, section 12.2) always takes it. **Record first:** a transaction that never takes the strong lock may lock its record before the vault. This is safe only for a return (`Filings`): it waits only for the weak lock, and no transaction with the strong lock may wait for a row of a return or of its period. **The deletion of an upload or a document (`RowDeletion`) takes the strong lock first, too.** It deletes data keys, and a key change holds the vault and many data keys. When the deletion of a document moves the marks of its copies (part 05, sections 11.3 and 19.2), it also writes other documents again with new data keys, so it writes an epoch too. Such a deletion also opens documents. So its caller holds the row itself, looks at the answer, and gives `vault_locked` after a new vault key. The same holds for the move when an upload becomes `BLOCKED`: it takes the strong lock before the first record. A planned deletion does not wait for a busy vault (`SKIP LOCKED`): its task comes again in the next round, and the tasks of other vaults go on. `PeriodDeletion` still locks only its own rows, and no route uses it yet. Before artyomsv/scrivener#541 uses it, it needs an order that fits a key change and `Filings`. A second request waits for the row and then sees the committed records. If the vault got a new key while it waited, the answer is `vault_locked`. This works also with more than one instance. It blocks no reader and no key check of a child row. **Damaged period:** nobody can know its year, so it refuses no new one. If a repair makes it readable later, two rows can have one year. Then both stay and both are in the list, a third one is refused, and no rule joins them: the user deletes one, and this deletes no document (section 14.1). An unknown format is no damage: the list and a new year answer `internal_error` |
| R5 | All times come from the database clock (`now()`), never from Java |
| R6 | Each child row names its `vault_id`. The foreign key is `(vault_id, parent_id)`, so a child can never point into another vault. This matters because foreign key checks bypass row-level security |
| R7 | States are `TEXT` with a named `CHECK`, not a PostgreSQL enum |
| R8 | No external call (S3, Keycloak, AI, sandbox) inside a database transaction |

---

## 2. Database roles

Roles are global in PostgreSQL and need passwords. So a small init script makes them (`deploy/postgres/01-roles.sh`, part [09](09-build-deploy-operate.md)), not Flyway. It runs as the PostgreSQL superuser, once per database, and can be repeated.

```sql
CREATE ROLE docvault_migrate  LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
CREATE ROLE docvault_app      LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS NOINHERIT;
CREATE ROLE docvault_worker   LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS NOINHERIT;
CREATE ROLE docvault_logclean LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS NOINHERIT;
CREATE ROLE docvault_backup   LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE BYPASSRLS;
GRANT pg_read_all_data TO docvault_backup;

-- the database name comes from the configuration; "docvault" is the local name
REVOKE ALL ON DATABASE docvault FROM PUBLIC;
GRANT CONNECT ON DATABASE docvault
   TO docvault_migrate, docvault_app, docvault_worker, docvault_logclean, docvault_backup;
GRANT CREATE ON DATABASE docvault TO docvault_migrate;
REVOKE ALL ON SCHEMA public FROM PUBLIC;

ALTER ROLE docvault_app    SET statement_timeout = '15s';
ALTER ROLE docvault_app    SET lock_timeout = '5s';
ALTER ROLE docvault_app    SET idle_in_transaction_session_timeout = '30s';
ALTER ROLE docvault_worker SET statement_timeout = '15s';
ALTER ROLE docvault_worker SET lock_timeout = '5s';
ALTER ROLE docvault_worker SET idle_in_transaction_session_timeout = '30s';
```

All times above are (T).

- The password of `docvault_migrate` is not in the configuration of the running service. Migrations run as an own short step before the start (part 09). The service only compares the schema version with the one it was built for, and does not start if they differ.
- Start check of `vault-service`: `docvault_app` and `docvault_worker` are not superuser, have no `BYPASSRLS`, own no table, and are no member of `docvault_migrate`. A role also counts as too strong when it is a member of another role with such a right. Each table of the schemas `vault`, `session` and `audit` has `relrowsecurity` and `relforcerowsecurity`. One wrong answer stops the start.

Connection settings: TLS with a checked certificate (`sslmode=verify-full`), and `logServerErrorDetail=false`, so that the driver does not put row data in an exception. Pools (T): 16 connections for `docvault.db.app`, 4 for `docvault.db.worker`. Who gets no connection within 5 seconds (T) gets an error. The instance lock has one more connection as `docvault_worker`, outside of the pools (09, section 13).

`docvault.service.db.Pools` makes both pools with Agroal, not with the data source extension of Quarkus. So there is no JTA, and no library writes an address into the log. Each group has three keys, all without a default:

| Key under `docvault.db.app` and `docvault.db.worker` | Value |
|---|---|
| `url` | `jdbc:postgresql://<host>:<port>/<name>`, without a parameter, as in section 15 |
| `ca` | File with the CA of the server |
| `password-file` | File with the password of the role. The name of the role is fixed |

---

## 3. Row-level security

| Access code (README, section 7) | Rule for `docvault_app` | Rule for `docvault_worker` |
|---|---|---|
| V | `vault.may_access(vault_id)` | no right on the table |
| V+W | `vault.may_access(vault_id)` | all rows, only the columns of section 7.2 |
| U | `sub = current_setting('docvault.sub', true)` | no right |
| U+W | same as U | all rows, only the columns of section 7.2 |
| P | no rule, public data | no right |
| S | no right | all |

```sql
CREATE FUNCTION vault.may_access(vault_id uuid) RETURNS boolean
LANGUAGE sql STABLE SECURITY INVOKER
SET search_path = pg_catalog
AS $$
  SELECT EXISTS (
    SELECT 1 FROM vault.vault v
     WHERE v.id = $1
       AND v.owner_sub = current_setting('docvault.sub', true))
$$;
```

How it works:

- `current_setting('docvault.sub', true)` gives `NULL` when the setting was never set. After a transaction that set it, the same connection can give an **empty text** instead. Both match no row, because `CHECK` constraints forbid an empty `sub`.
- `vault.vault` has its own direct rule on `owner_sub`. It must not call `may_access`, or the rule would call itself.
- Partner access (FR-07) later changes only `may_access` and the rule of `vault.vault`.
- The function runs once per row that the index finds. So each statement also names `vault_id = ?`. Large reads go in batches of max 500 rows (T).
- `FORCE` makes the rule valid for the table owner too. Foreign key checks and cascades still work, because PostgreSQL runs them without row rules.

---

## 4. Transactions and the `Sql` helper

There is no JPA and no `@Transactional`. One class opens every connection. The JTA integration of the two pools is off, so that a transaction never spans both roles by accident.

```java
package docvault.service.db;

@ApplicationScoped
public class Sql {

    /** Work of the signed-in user. Takes the sub from the request, never from an argument. */
    public <T> T asUser(Work<T> work) {
        return run(appPool, currentUser.requireSub(), work);
    }

    /** Work without a request: only for an open vault, an ended session or a deletion task. */
    public <T> T asKnownUser(KnownUser user, Work<T> work) {
        return run(appPool, user.sub(), work);
    }

    /** Background work: no user, second pool, named columns only. */
    public <T> T asWorker(Work<T> work) {
        return run(workerPool, null, work);
    }

    private <T> T run(DataSource pool, String sub, Work<T> work) {
        if (Boolean.TRUE.equals(active.get())) {
            throw new IllegalStateException("nested transaction");
        }
        active.set(true);
        try (Connection connection = pool.getConnection()) {
            connection.setAutoCommit(false);
            try {
                if (sub != null) {
                    setUser(connection, sub);
                }
                Tx tx = new Tx(connection, sub);
                T result = work.in(tx);
                commit(connection, tx);          // then gives the changes to the change feed
                return result;
            } catch (Throwable failure) {
                rollback(connection, failure);   // keeps the first failure
                throw failure;
            }
        } catch (SQLException failure) {
            throw SqlFaults.toRefusal(failure);
        } finally {
            active.remove();
        }
    }

    private static void setUser(Connection connection, String sub) throws SQLException {
        try (PreparedStatement statement =
                 connection.prepareStatement("SELECT set_config('docvault.sub', ?, true)")) {
            statement.setString(1, sub);
            statement.execute();
        }
    }
}
```

`currentUser` is the interface `SignedInUser` of `docvault.service.db`, so that this package knows no feature; `CurrentUser` of `account` is its one bean. Without a bean, `asUser` refuses with `login_required`. The one repeat of the table below is left out here.

`Tx` has four methods for SQL: `update(sql, binder)`, `one(sql, binder, mapper)`, `list(sql, binder, mapper)` and `batch(sql, items, binder)`. A fifth one, `changed(kind, id, version)`, notes a changed record for the change feed (part 03, section 12.1). `Sql` gives the notes to the interface `ChangeSink` after the commit, and drops them after a rollback. The version is left out for a kind without one. The worker role has no user, so `changedOf(owner, kind, id)` names the owner of the changed row. The idea of a small `Binder` comes from `ReviewRestartStore` in [code-spire](https://github.com/artyomsv/code-spire); the code is written new.

Rules:

1. The `true` in `set_config` limits the user to this transaction. A pooled connection cannot keep the last user.
2. `KnownUser` is an interface with one method, `sub()`. Only `OpenVault`, `SessionOwner` and `DeletionTask` implement it. `SessionOwner` takes its `sub` from the signed token of a logout or from a session row whose time is over. A test in `arch` checks this list.
3. Isolation level: `READ COMMITTED`. A place that reads and then writes locks the row (`FOR UPDATE`) or compares the version in the `UPDATE`.
4. SQL is a constant text block with `?` only. No text is joined into SQL, except fixed column lists of the same class.
5. Nested calls are refused. A service method that needs several DAO calls opens one `asUser` block and hands the `Tx` to each DAO.
6. One request has at most one open transaction. No streaming answer keeps a connection.
7. A block can run twice, so it changes nothing but the database. `changed` is safe: each run has its own notes.
8. `Tx` gives a fault of the database as an unchecked exception that only `Sql` catches. So no service names a class of `java.sql`.
9. A connection that the server closed leaves the pool with its first error. Without this, a restart of PostgreSQL would leave only dead connections.

SQL errors:

| SQLSTATE | Meaning | Result |
|---|---|---|
| `DV001` | Old epoch (own code, section 6.3) | Read the epoch again and repeat once. Then `key_change_running` |
| `40001`, `40P01` | Serialisation fault, deadlock | Repeat the whole block once. Then `service_unavailable` |
| none on `idempotency_key_pk` | Second request with the same key. The `INSERT` has `ON CONFLICT DO NOTHING`: it waits for the first transaction and then adds no row | Replay, see [03, section 5](03-api.md) |
| none on `vault_owner_uq` | Two `POST /api/vault` of one user at the same time. The `INSERT` has `ON CONFLICT DO NOTHING`, as above | `vault_exists` for the second one |
| none on `filing_period_uq` | A second return for one period. The `INSERT` has `ON CONFLICT DO NOTHING`, as above | `state_conflict` for the second one |
| none on `index_snapshot_pkey` | Two first snapshots of one vault at the same time. The `INSERT` has `ON CONFLICT DO NOTHING`, as above | None. The second save ends without a change |
| `23505` on `unlock_method_one_new_uq` | Two replacements of the same kind at the same time | `state_conflict` |
| `23505` on `key_change_one_running_uq` | A second key change while one runs | `key_change_running` |
| `57014`, `55P03` | Time limit, lock limit | `service_unavailable` |
| `08xxx`, `53300`, `57P01` to `57P03` | No connection: also none within 5 seconds, and a server that stops or starts | `service_unavailable` |
| all other | Fault in our code | `internal_error`. The log gets the event `database_fault` with only the SQLSTATE and the constraint name |

---

## 5. DAO classes

All are package-private in `docvault.service.<feature>.dao`, except the type that the service of the feature uses.

```java
/** Proof that the vault was loaded for the signed-in user. Only VaultDao can make one. */
public final class VaultRef {
    private final VaultId id;
    private final int epoch;
    VaultRef(VaultId id, int epoch) { this.id = id; this.epoch = epoch; }
}

/** One locked row with its locked data key. */
public record LockedRecord(UUID id, int version, byte[] lockedContent, byte[] lockedKey, int keyEpoch) {
    @Override public String toString() { return "LockedRecord[" + id + ", v" + version + "]"; }
}
```

- `VaultDao.mine(tx)` loads the vault with `WHERE owner_sub = current_setting('docvault.sub')`. It returns `Optional<VaultRef>`.
- Every DAO method of a V table takes a `VaultRef`. It is the one type of a `dao` package that the DAOs and services of other features may name (T-ARC-07). So a child row cannot be read before its vault (DAO principle).
- "Not found" and "belongs to another user" give the same empty answer.
- `LockedRecord` is in `docvault.service.vault`, so the DAO of each feature can give it. Row and key come from one statement, so the key always fits the version. A row without its key is a fault in our code, not "not found".
- `FilingDao` gives a `LockedFiling`: the `LockedRecord` of the return and the ID of its period.
- `FrozenFilingDao` gives a `LockedFrozenFiling`: the `LockedRecord` with the version 1, the ID of the return and the time of the freeze. A list has the newest copy first. Its only `UPDATE` takes a `RelockedCopy` (section 6.13).
- `DataKeys` of `docvault.service.vault` deletes the data keys of a record for the other features, because they may not use `DataKeyDao`. It takes the names of the records (`RecordName`: type and ID) and deletes the keys of all their versions.
- `DocumentDao` gives a `LockedDocument`: the `LockedRecord` of the document, the ID and the time of its upload, and whether the upload has other documents. `IndexSnapshotDao` gives a `LockedSnapshot`: the `LockedRecord` with the vault ID, and the size of the index files.
- `ValueSetDao` gives a `LockedValueSet`: the `LockedRecord` of one version and the ID of its document. A list has the newest version first. It refuses with `version_conflict` or `not_found` itself, and it has no `UPDATE`.
- `UploadDao` gives a `LockedUpload`: the `LockedRecord` of the upload and the time of its announcement.
- A document or an upload whose data key is lost comes with an empty key, so that it does not stop a list. The one who opens it gets the fault.
- For the limits of an announcement (part 05, section 3.2), three services count for `document`: `Vaults.holdRow` locks the row of the vault, `Deletions.planned` counts the planned deletions, and `OriginalFiles` adds the sizes of the original files.
- `UploadDao.update` and `DocumentDao.update` refuse with `version_conflict` or `not_found` themselves (statement 13.3). `IndexSnapshotDao` answers yes or no, because no user waits for a snapshot.
- A DAO never opens a lock. It moves bytes. The service opens them with the open vault.
- `create` of a U table writes the `sub` of the transaction, not an argument.
- `AccessLogDao.add` finds the `LogUserId` of the transaction itself. If the user has no row, it fails: no action ends without its line.
- `AccessLog.addOnce` adds a line only when the user has none with the same action, record and session. The caller holds the row of the session (`VaultSessionDao.hold`).

| DAO | Tables | Pool |
|---|---|---|
| `UserDao` | `app_user` | app |
| `VaultDao`, `UnlockMethodDao` | `vault`, `unlock_method` | app |
| `KeyChangeDao` | `key_change`, `old_vault_key` | app |
| `DataKeyDao` | `data_key` | app |
| `VaultSessionDao`, `UnlockCheckDao` | `session.*` | app; `VaultSessionSweepDao` worker |
| `StoredObjectDao`, `FileDeletionDao` | `stored_object` | app; `ObjectPurgeDao`, `FileCheckDao` worker |
| `UploadDao`, `PageSetDao`, `DocumentDao`, `ValueSetDao`, `SplitPlanDao` | same names | app |
| `IndexSnapshotDao` | `index_snapshot` | app |
| `JobDao` | `job`, `job_attempt`, `job_result` | app; `JobWorkDao` worker |
| `ConsentDao`, `AiMonthDao` | `consent`, `ai_month` | app; `AiWorkDao` worker |
| `AgentRunDao`, `ProposalDao`, `OpenQuestionDao` | same names | app |
| `PeriodDao`, `FilingDao`, `FrozenFilingDao` | same names | app |
| `RowDeletionDao` | `upload`, `document`: locks and IDs for their deletion | app |
| `CopyMarkDao` | `document`: many at once, also without a data key, and the hold of their rows, for the marks of the copies (05, section 11.3). It gives a `LockedPaper`: the `LockedRecord` of a document and the ID of its upload, without the questions that a `LockedDocument` asks about the upload | app |
| `DeletionTaskDao` | `deletion_task` | app; `DeletionPickDao` worker |
| `IdempotencyDao` | `idempotency_key` | app. Methods: `add`, `mine`, `deleteMine`. Purge `deleteExpired`: worker |
| `SourceDao`, `SourceVersionDao`, `CorpusReleaseDao`, `CorpusEventDao` | `corpus.*` | app |
| `AccessLogDao` | `audit.access_log` | app. Methods: `add`, `has`, `page`, `before` (the next older lines, for the export). No other |
| `InstallationDao`, `UnknownObjectDao` | `ops.installation`, `ops.unknown_object` | worker |
| `RunnerStateDao`, `OpsReadDao` | `ops.runner_state`, sums for the operator page | worker |

---

## 6. Schema

The blocks below are the full content of the migrations, in the order of the plan. Five files came first and have an earlier number: `V5` (section 6.12), `V6` (section 6.5), `V7` (section 6.8), `V10` (section 6.13) and `V13` (section 6.11). Grants and policies are in section 7; in the real files they stand directly after the tables of the same migration.

### 6.1 `V1__db_schemas.sql`, `V2__account_user.sql`

```sql
CREATE SCHEMA vault;
CREATE SCHEMA session;
CREATE SCHEMA corpus;
CREATE SCHEMA audit;
-- schema ops is made by Flyway for its own history table (section 15)
-- V1 also gives USAGE on the schemas to the three roles of section 7, and the worker may read three
-- columns of the history table (section 7.2)

CREATE TABLE vault.app_user (
  sub                 TEXT PRIMARY KEY,
  log_user_id         UUID NOT NULL,
  language            TEXT NOT NULL DEFAULT 'en',
  month_limit_micros  BIGINT,                     -- NULL = default L55
  state               TEXT NOT NULL DEFAULT 'ACTIVE',
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT app_user_log_id_uq   UNIQUE (log_user_id),
  CONSTRAINT app_user_sub_ck      CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT app_user_language_ck CHECK (language IN ('de', 'en')),
  CONSTRAINT app_user_limit_ck    CHECK (month_limit_micros >= 0),
  CONSTRAINT app_user_state_ck    CHECK (state IN ('ACTIVE', 'CLOSING'))
);
```

### 6.2 `V3__vault_keys.sql`: vault. `V8__vault_methods_and_keys.sql`: unlock methods

```sql
CREATE TABLE vault.vault (
  id                 UUID PRIMARY KEY,
  owner_sub          TEXT NOT NULL REFERENCES vault.app_user (sub),
  state              TEXT NOT NULL DEFAULT 'SETUP',
  version            INT  NOT NULL DEFAULT 1,
  epoch              INT  NOT NULL DEFAULT 1,
  method_list_check  BYTEA,                       -- NULL until the first vault key exists
  locked_content     BYTEA,                       -- NULL only in SETUP
  last_key_number    INT  NOT NULL DEFAULT 0,     -- the highest number of a recovery key so far
  created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT vault_owner_uq   UNIQUE (owner_sub),
  CONSTRAINT vault_state_ck   CHECK (state IN ('SETUP', 'ACTIVE', 'CLOSING')),
  CONSTRAINT vault_version_ck CHECK (version >= 1),
  CONSTRAINT vault_epoch_ck   CHECK (epoch >= 1),
  CONSTRAINT vault_number_ck  CHECK (last_key_number >= 0),
  CONSTRAINT vault_check_ck   CHECK (octet_length(method_list_check) = 32),
  CONSTRAINT vault_active_ck  CHECK (state <> 'ACTIVE' OR num_nulls(method_list_check, locked_content) = 0)
);

CREATE TABLE vault.unlock_method (
  id                UUID PRIMARY KEY,
  vault_id          UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  kind              TEXT NOT NULL,
  state             TEXT NOT NULL DEFAULT 'UNTESTED',
  public_key        BYTEA,                        -- X25519, 32 bytes
  sealed_vault_key  BYTEA,
  epoch             INT,
  locked_content    BYTEA,                        -- label, key number of a recovery key
  created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  tested_at         TIMESTAMPTZ,
  last_used_at      TIMESTAMPTZ,
  CONSTRAINT unlock_method_vault_uq      UNIQUE (vault_id, id),
  CONSTRAINT unlock_method_kind_ck       CHECK (kind IN ('VAULT_CODE', 'RECOVERY_KEY')),
  CONSTRAINT unlock_method_state_ck      CHECK (state IN ('UNTESTED', 'ENROLLED', 'ACTIVE')),
  CONSTRAINT unlock_method_sealed_ck     CHECK (
    (state = 'UNTESTED' AND num_nonnulls(public_key, sealed_vault_key, epoch) = 0)
    OR (state <> 'UNTESTED' AND num_nulls(public_key, sealed_vault_key, epoch) = 0)),
  CONSTRAINT unlock_method_sizes_ck      CHECK (octet_length(public_key) = 32),
  CONSTRAINT unlock_method_tested_ck     CHECK ((state = 'ACTIVE') = (tested_at IS NOT NULL))
);
-- L09: for each kind at most one working method, and at most one that is being made
CREATE UNIQUE INDEX unlock_method_one_active_uq
  ON vault.unlock_method (vault_id, kind) WHERE state = 'ACTIVE';
CREATE UNIQUE INDEX unlock_method_one_new_uq
  ON vault.unlock_method (vault_id, kind) WHERE state <> 'ACTIVE';
```

Notes:

- `epoch = 1` in a new vault is only the number of the first key. The key exists when `method_list_check` is set.
- A new vault code or recovery key replaces the old one in **one** transaction: delete the old row, set the new row `ACTIVE`, start the key change. So the first unique index never fails, and no column "replaces" is needed.
- Both indexes count per vault. Partner access (FR-07) needs own methods for each member, so its design must add the member to both indexes.
- The two indexes hold the upper limit of L09. The lower limit (one `ACTIVE` method of each kind in an `ACTIVE` vault) is a rule of the service, because one row cannot check it. Only a restore can break it for a short time (section 14.3).
- In `SETUP`, the first method has no label yet, because no vault key exists. The browser sends the label after the first `ENROL_METHOD`. A recovery key that is made with an open vault gets a content with its number at once, also without a label. The first content has a data key with version 1, and each change the next one (rule K6).

### 6.3 `V8__vault_methods_and_keys.sql`: data keys and key change

```sql
CREATE TABLE vault.data_key (
  id              UUID PRIMARY KEY,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  record_type     TEXT NOT NULL,
  record_id       UUID NOT NULL,
  part            TEXT NOT NULL,
  version         INT  NOT NULL,
  epoch           INT  NOT NULL,
  locked_key      BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_key, 0)) STORED,
  CONSTRAINT data_key_record_uq  UNIQUE (vault_id, record_type, record_id, part, version),
  CONSTRAINT data_key_type_ck    CHECK (record_type IN ('vault', 'unlock_method', 'stored_object', 'upload',
    'page_set', 'document', 'value_set', 'split_plan', 'index_snapshot', 'job', 'agent_run', 'proposal',
    'open_question', 'period', 'filing', 'frozen_filing')),
  CONSTRAINT data_key_part_ck    CHECK (part IN ('content', 'values')),
  CONSTRAINT data_key_version_ck CHECK (version >= 1),
  CONSTRAINT data_key_format_ck  CHECK (format_version >= 1)
);
CREATE INDEX data_key_epoch_ix ON vault.data_key (vault_id, epoch);

CREATE TABLE vault.old_vault_key (
  vault_id    UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  old_epoch   INT  NOT NULL,
  new_epoch   INT  NOT NULL,
  locked_key  BYTEA NOT NULL,                     -- old vault key, locked under the new one
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT old_vault_key_pk       PRIMARY KEY (vault_id, old_epoch),
  CONSTRAINT old_vault_key_epoch_ck CHECK (old_epoch >= 1 AND new_epoch = old_epoch + 1)
);

CREATE TABLE vault.key_change (
  vault_id     UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  new_epoch    INT  NOT NULL,
  kind         TEXT NOT NULL,
  state        TEXT NOT NULL DEFAULT 'KEY_CHANGED',
  done_rows    BIGINT NOT NULL DEFAULT 0,
  total_rows   BIGINT NOT NULL,
  cursor_key   UUID,                              -- RELOCK: last tested data_key.id. REENCRYPT: last finished one
  started_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  finished_at  TIMESTAMPTZ,
  CONSTRAINT key_change_pk        PRIMARY KEY (vault_id, new_epoch),
  CONSTRAINT key_change_kind_ck   CHECK (kind IN ('RELOCK', 'REENCRYPT')),
  CONSTRAINT key_change_state_ck  CHECK (state IN ('KEY_CHANGED', 'RELOCKING', 'REENCRYPTING', 'DONE')),
  CONSTRAINT key_change_only_ck   CHECK (state <> 'REENCRYPTING' OR kind = 'REENCRYPT'),
  CONSTRAINT key_change_rows_ck   CHECK (done_rows >= 0 AND total_rows >= 0),
  CONSTRAINT key_change_done_ck   CHECK ((state = 'DONE') = (finished_at IS NOT NULL))
);
-- a second key change must wait: 409 key_change_running
CREATE UNIQUE INDEX key_change_one_running_uq ON vault.key_change (vault_id) WHERE state <> 'DONE';

-- V19__vault_key_change_stop.sql
ALTER TABLE vault.key_change
  ADD COLUMN stopped_at  TIMESTAMPTZ,            -- empty when it runs or has ended
  ADD COLUMN lost_rows   BIGINT NOT NULL DEFAULT 0;  -- rows below the old epoch at the start

-- "The database refuses a write with an old epoch"
CREATE FUNCTION vault.refuse_old_epoch() RETURNS trigger
LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog
AS $$
DECLARE
  vault_epoch integer;
BEGIN
  IF NEW.epoch IS NULL THEN
    RETURN NEW;
  END IF;
  SELECT v.epoch INTO vault_epoch FROM vault.vault v WHERE v.id = NEW.vault_id FOR SHARE;
  -- This runs before the policy of the table and gives the same answer as the policy.
  IF vault_epoch IS NULL THEN
    RAISE EXCEPTION 'no vault of this user' USING ERRCODE = '42501';
  END IF;
  IF NEW.epoch <> vault_epoch THEN
    RAISE EXCEPTION 'old epoch' USING ERRCODE = 'DV001';
  END IF;
  RETURN NEW;
END
$$;
-- A trigger needs no right to run its function.
REVOKE ALL ON FUNCTION vault.refuse_old_epoch() FROM PUBLIC;

CREATE TRIGGER data_key_epoch_tr BEFORE INSERT OR UPDATE OF epoch ON vault.data_key
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_old_epoch();
CREATE TRIGGER unlock_method_epoch_tr BEFORE INSERT OR UPDATE OF epoch ON vault.unlock_method
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_old_epoch();
```

`FOR SHARE` lets normal writers work side by side. The first transaction of a key change updates the vault row, so it waits for running writers, and later writers wait for it and then see the new epoch.

A vault that this user does not see gives `42501` and not `DV001`. The second one would repeat the block and then name a key change that does not run.

### 6.4 `V9__session_tables.sql`

```sql
CREATE UNLOGGED TABLE session.vault_session (
  lookup_id         BYTEA PRIMARY KEY,            -- HKDF of the session secret, 32 bytes
  id                UUID NOT NULL,                -- public ID for the session list
  sub               TEXT NOT NULL,
  sid               TEXT NOT NULL,
  vault_id          UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  epoch             INT  NOT NULL,
  device_type       TEXT NOT NULL,
  locked_vault_key  BYTEA NOT NULL,
  created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_active_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  idle_ends_at      TIMESTAMPTZ NOT NULL,
  total_ends_at     TIMESTAMPTZ NOT NULL,
  CONSTRAINT vault_session_id_uq     UNIQUE (id),
  CONSTRAINT vault_session_lookup_ck CHECK (octet_length(lookup_id) = 32),
  CONSTRAINT vault_session_sub_ck    CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT vault_session_sid_ck    CHECK (length(sid) BETWEEN 1 AND 255),
  CONSTRAINT vault_session_device_ck CHECK (device_type IN ('DESKTOP', 'PHONE', 'TABLET', 'OTHER')),
  CONSTRAINT vault_session_times_ck  CHECK (idle_ends_at <= total_ends_at)
);
CREATE INDEX vault_session_vault_ix ON session.vault_session (vault_id);
CREATE INDEX vault_session_login_ix ON session.vault_session (sub, sid);
CREATE INDEX vault_session_end_ix   ON session.vault_session (idle_ends_at);
CREATE TRIGGER vault_session_epoch_tr BEFORE INSERT OR UPDATE OF epoch ON session.vault_session
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_old_epoch();

CREATE UNLOGGED TABLE session.unlock_check (
  id          UUID PRIMARY KEY,
  sub         TEXT NOT NULL,
  sid         TEXT NOT NULL,
  vault_id    UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  purpose     TEXT NOT NULL,
  method_id   UUID,
  state       TEXT NOT NULL DEFAULT 'STARTED',
  expires_at  TIMESTAMPTZ NOT NULL,
  ended_at    TIMESTAMPTZ,                        -- when it became USED, FAILED or EXPIRED, for L08
  CONSTRAINT unlock_check_sub_ck       CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT unlock_check_purpose_ck   CHECK (purpose IN ('UNLOCK', 'ENROL_METHOD', 'TEST_METHOD',
    'REPLACE_VAULT_CODE', 'REPLACE_RECOVERY_KEY', 'LOST_METHOD', 'EXPORT', 'GIVE_CONSENT', 'DELETE_ACCOUNT',
    'INVITE_MEMBER')),
  CONSTRAINT unlock_check_state_ck     CHECK (state IN ('STARTED', 'PASSED', 'USED', 'FAILED', 'EXPIRED')),
  CONSTRAINT unlock_check_end_ck       CHECK ((state IN ('STARTED', 'PASSED')) = (ended_at IS NULL))
);
CREATE INDEX unlock_check_sub_ix ON session.unlock_check (sub, expires_at);
```

- After a database crash both tables are empty. The user unlocks again. Backups hold the empty tables only (section 14.4).
- Failed unlocks for L08 are counted from rows with `state = 'FAILED'`, by `ended_at`: `expires_at` can be 2 minutes later. A session needs no such column, because its row is deleted at its end. The sweep deletes a check 20 minutes (T) after `expires_at`, so the window of 10 minutes is always there.

### 6.5 `V6__accesslog_table.sql`

```sql
CREATE TABLE audit.access_log (
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  at           TIMESTAMPTZ NOT NULL DEFAULT now(),
  log_user_id  UUID NOT NULL,
  action       TEXT NOT NULL,
  reason       TEXT,                              -- only for VAULT_LOCKED
  record_id    UUID,
  session_id   UUID,
  CONSTRAINT access_log_action_ck CHECK (action ~ '^[A-Z][A-Z_]{2,39}$'),
  CONSTRAINT access_log_reason_ck CHECK (reason IS NULL OR (action = 'VAULT_LOCKED' AND reason IN
    ('IDLE', 'TOTAL', 'USER_LOCK', 'USER_LOCK_ALL', 'USER_ENDED_SESSION', 'LOGOUT', 'LOGIN_CHANGED',
     'METHOD_REMOVED', 'ACCOUNT_CLOSING', 'UNLOCK_FAILED')))
);
CREATE INDEX access_log_user_ix ON audit.access_log (log_user_id, id DESC);
CREATE INDEX access_log_at_ix   ON audit.access_log (at);
```

There is no foreign key to `app_user`: the log stays when the account goes. The list of actions is the Java enum `AccessAction`; a test compares it with README, section 18. The regular expression in SQL stops free text.

The log line is written in the **same transaction** as the action. For an action without a database write (for example the download of an original, `DOCUMENT_OPENED`: part 05, section 4), the log line is written first; if this fails, the action does not start. One gap: a session that ended by time after a restart, before the vault was opened again, has no `VAULT_LOCKED` line, because nobody holds its user then. A second one: when an unlock fails after its session row is written, the row is deleted without such a line, because the user never had the session.

### 6.6 `V11__storage_object.sql`

```sql
CREATE TABLE vault.stored_object (
  id              UUID PRIMARY KEY,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id),   -- no cascade: the S3 object must go first
  object_name     UUID NOT NULL,                  -- name in S3, never the same as id
  owner_type      TEXT NOT NULL,
  owner_id        UUID NOT NULL,
  kind            TEXT NOT NULL,
  padded_bytes    BIGINT NOT NULL,
  format_version  INT  NOT NULL DEFAULT 1,        -- same number as the first byte of the S3 object
  state           TEXT NOT NULL DEFAULT 'WRITING',
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  stored_at       TIMESTAMPTZ,
  delete_after    TIMESTAMPTZ,
  CONSTRAINT stored_object_name_uq   UNIQUE (object_name),
  CONSTRAINT stored_object_names_ck  CHECK (object_name <> id),
  CONSTRAINT stored_object_owner_ck  CHECK (owner_type IN ('upload', 'page_set', 'index_snapshot', 'job')),
  CONSTRAINT stored_object_kind_ck   CHECK (
    (kind = 'UPLOAD_FILE' AND owner_type = 'upload')
    OR (kind IN ('PAGE_TEXT', 'PAGE_IMAGE') AND owner_type = 'page_set')
    OR (kind = 'INDEX_FILE' AND owner_type = 'index_snapshot')
    OR (kind IN ('RESULT', 'RESULT_PART') AND owner_type = 'job')),
  CONSTRAINT stored_object_state_ck  CHECK (state IN ('WRITING', 'STORED', 'DELETE_PENDING')),
  CONSTRAINT stored_object_size_ck   CHECK (padded_bytes > 0),
  CONSTRAINT stored_object_stored_ck CHECK (state <> 'STORED' OR stored_at IS NOT NULL),
  CONSTRAINT stored_object_delete_ck CHECK ((state = 'DELETE_PENDING') = (delete_after IS NOT NULL))
);
CREATE INDEX stored_object_owner_ix   ON vault.stored_object (vault_id, owner_type, owner_id);
CREATE INDEX stored_object_delete_ix  ON vault.stored_object (delete_after) WHERE state = 'DELETE_PENDING';
CREATE INDEX stored_object_writing_ix ON vault.stored_object (created_at) WHERE state = 'WRITING';
```

### 6.7 `V12__document_upload.sql`

```sql
CREATE TABLE vault.upload (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT upload_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT upload_version_ck CHECK (version >= 1),
  CONSTRAINT upload_format_ck  CHECK (format_version >= 1)
);

CREATE TABLE vault.document (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  upload_id       UUID NOT NULL,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT document_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT document_upload_fk  FOREIGN KEY (vault_id, upload_id) REFERENCES vault.upload (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT document_version_ck CHECK (version >= 1),
  CONSTRAINT document_format_ck  CHECK (format_version >= 1)
);
CREATE INDEX document_upload_ix ON vault.document (vault_id, upload_id);
```

The primary key starts with `vault_id`, because each read names the vault. IDs are random, so an ID is unique in practice over all vaults.

### 6.8 `V7__web_idempotency.sql`, `V14__deletion_task.sql`

```sql
CREATE TABLE vault.idempotency_key (
  sub         TEXT NOT NULL,
  key_hash    BYTEA NOT NULL,                     -- SHA-256 of the key
  route       TEXT NOT NULL,                      -- for example 'POST /api/uploads'
  body_check  BYTEA NOT NULL,                     -- HMAC-SHA-256 of path and body; key = the idempotency key itself
  record_id   UUID NOT NULL,
  expires_at  TIMESTAMPTZ NOT NULL,
  CONSTRAINT idempotency_key_pk       PRIMARY KEY (sub, key_hash),
  CONSTRAINT idempotency_key_sub_ck   CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT idempotency_key_sizes_ck CHECK (octet_length(key_hash) = 32 AND octet_length(body_check) = 32),
  CONSTRAINT idempotency_key_route_ck CHECK (route ~ '^POST /api/[a-zA-Z0-9/{}-]{1,120}$')
);
CREATE INDEX idempotency_key_end_ix ON vault.idempotency_key (expires_at);

CREATE TABLE vault.deletion_task (
  id           UUID PRIMARY KEY,
  sub          TEXT NOT NULL,                     -- no foreign key: the task outlives the user row
  vault_id     UUID,                              -- NULL if the user never had a vault
  target_type  TEXT NOT NULL,
  target_id    UUID,
  step         TEXT NOT NULL DEFAULT 'NEW',
  state        TEXT NOT NULL DEFAULT 'PLANNED',
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  due_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  finished_at  TIMESTAMPTZ,
  CONSTRAINT deletion_task_sub_ck    CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT deletion_task_type_ck   CHECK (target_type IN ('ACCOUNT', 'PERIOD', 'UPLOAD', 'DOCUMENT', 'AGENT_RUN',
    'FROZEN_FILING', 'UNLOCK_METHOD')),
  CONSTRAINT deletion_task_target_ck CHECK ((target_type = 'ACCOUNT') = (target_id IS NULL)),
  CONSTRAINT deletion_task_vault_ck  CHECK (vault_id IS NOT NULL OR target_type = 'ACCOUNT'),
  CONSTRAINT deletion_task_step_ck   CHECK (step IN ('NEW', 'LOCKED_OUT', 'KEYS', 'OBJECTS', 'ROWS', 'LOGIN', 'LISTED')),
  CONSTRAINT deletion_task_state_ck  CHECK (state IN ('PLANNED', 'RUNNING', 'DONE', 'CANCELLED')),
  CONSTRAINT deletion_task_done_ck   CHECK ((state IN ('DONE', 'CANCELLED')) = (finished_at IS NOT NULL))
);
CREATE UNIQUE INDEX deletion_task_one_account_uq
  ON vault.deletion_task (sub) WHERE target_type = 'ACCOUNT' AND state IN ('PLANNED', 'RUNNING');
CREATE INDEX deletion_task_due_ix ON vault.deletion_task (due_at) WHERE state IN ('PLANNED', 'RUNNING');
```

`body_check`: a request body can be short and easy to guess (a year, for example), so a plain hash would show it to a thief. The HMAC key is the idempotency key, 122 random bits, and the database holds only its hash.

- Both values come from `IdempotencyKey` in `vault-crypto`. The key is the 16 bytes of the UUID. `key_hash` is their SHA-256. The HMAC message is the path as it came, one byte 0, then the body as it came. No key of the vault takes part, so it also works while the vault is locked.
- `IdempotencyPurge` runs at the start and then daily, in parts of 500 rows (T), and only while the instance has the lock. A row counts until it is deleted.

### 6.9 `V21__ai_consent_and_month.sql`

```sql
CREATE TABLE vault.consent (
  id               UUID PRIMARY KEY,
  sub              TEXT NOT NULL REFERENCES vault.app_user (sub),
  vault_id         UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  provider         TEXT NOT NULL,
  model_group      TEXT NOT NULL,
  country          TEXT NOT NULL,
  purpose          TEXT NOT NULL,
  retention_class  TEXT NOT NULL,
  text_version     TEXT NOT NULL,
  given_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  withdrawn_at     TIMESTAMPTZ,
  CONSTRAINT consent_codes_ck   CHECK (provider ~ '^[a-z0-9-]{1,40}$' AND model_group ~ '^[a-z0-9.-]{1,60}$'
    AND retention_class ~ '^[a-z0-9-]{1,40}$' AND text_version ~ '^[a-z0-9.-]{1,40}$'),
  CONSTRAINT consent_country_ck CHECK (country ~ '^[A-Z]{2}$'),
  CONSTRAINT consent_purpose_ck CHECK (purpose IN ('READ_UPLOADS', 'ANALYST'))
);
-- one open consent per purpose: a new one closes the older row in the same transaction
CREATE UNIQUE INDEX consent_one_open_uq
  ON vault.consent (sub, purpose) WHERE withdrawn_at IS NULL;

CREATE TABLE vault.ai_month (
  sub              TEXT NOT NULL REFERENCES vault.app_user (sub),
  month            DATE NOT NULL,                 -- first day of the month, UTC
  input_tokens     BIGINT NOT NULL DEFAULT 0,
  output_tokens    BIGINT NOT NULL DEFAULT 0,
  cost_micros      BIGINT NOT NULL DEFAULT 0,
  reserved_micros  BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT ai_month_pk       PRIMARY KEY (sub, month),
  CONSTRAINT ai_month_first_ck CHECK (extract(day FROM month) = 1),
  CONSTRAINT ai_month_sums_ck  CHECK (input_tokens >= 0 AND output_tokens >= 0
                                      AND cost_micros >= 0 AND reserved_micros >= 0)
);
```

The state `ACTIVE`, `WITHDRAWN` or `OUTDATED` of a consent is calculated: `withdrawn_at`, and a comparison with the provider list of the configuration. A new consent for the same purpose closes the older row, also of another provider, in the same transaction.

### 6.10 `V22__job_tables.sql`, `V23__ops_runner_state.sql`

```sql
CREATE TABLE vault.job (
  id                    UUID PRIMARY KEY,
  vault_id              UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  type                  TEXT NOT NULL,
  state                 TEXT NOT NULL DEFAULT 'QUEUED',
  attempt               INT  NOT NULL DEFAULT 0,  -- 0 = never claimed
  tries                 INT  NOT NULL DEFAULT 0,
  lease_owner           UUID,
  lease_until           TIMESTAMPTZ,
  failure_code          TEXT,
  consent_id            UUID REFERENCES vault.consent (id),
  input_tokens          BIGINT NOT NULL DEFAULT 0,
  output_tokens         BIGINT NOT NULL DEFAULT 0,
  cost_micros           BIGINT NOT NULL DEFAULT 0,
  reserved_micros       BIGINT NOT NULL DEFAULT 0,
  epoch                 INT  NOT NULL,            -- epoch of locked_result_secret
  locked_content        BYTEA NOT NULL,
  locked_result_secret  BYTEA,
  format_version        INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
  due_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
  started_at            TIMESTAMPTZ,
  hard_stop_at          TIMESTAMPTZ,
  finished_at           TIMESTAMPTZ,
  CONSTRAINT job_vault_uq    UNIQUE (vault_id, id),
  CONSTRAINT job_type_ck     CHECK (type IN ('SCAN', 'OCR', 'STATEMENT_IMPORT', 'SPLIT', 'EXTRACT', 'QUESTION',
    'YEAR_ANALYSIS')),
  CONSTRAINT job_state_ck    CHECK (state IN ('WAITING_UNLOCK', 'QUEUED', 'STARTING', 'RUNNING', 'RESULT_STORED',
    'DONE', 'FAILED', 'CANCELLED')),
  CONSTRAINT job_counts_ck   CHECK (attempt >= 0 AND tries >= 0 AND reserved_micros >= 0 AND cost_micros >= 0),
  CONSTRAINT job_lease_ck    CHECK ((state IN ('STARTING', 'RUNNING')) = (lease_until IS NOT NULL)
                                    AND (lease_until IS NULL) = (lease_owner IS NULL)),
  CONSTRAINT job_failure_ck  CHECK ((state = 'FAILED') = (failure_code IS NOT NULL)
                                    AND failure_code ~ '^[a-z][a-z_]{2,39}$'),
  CONSTRAINT job_end_ck      CHECK ((state IN ('DONE', 'FAILED', 'CANCELLED')) = (finished_at IS NOT NULL)),
  CONSTRAINT job_secret_ck   CHECK (locked_result_secret IS NOT NULL OR state IN ('DONE', 'FAILED', 'CANCELLED')),
  CONSTRAINT job_ai_ck       CHECK (consent_id IS NOT NULL OR type IN ('SCAN', 'OCR', 'STATEMENT_IMPORT')),
  CONSTRAINT job_format_ck   CHECK (format_version >= 1)
);
CREATE INDEX job_due_ix    ON vault.job (due_at) WHERE state = 'QUEUED';
CREATE INDEX job_lease_ix  ON vault.job (lease_until) WHERE state IN ('STARTING', 'RUNNING');
CREATE INDEX job_vault_ix  ON vault.job (vault_id, created_at DESC);
CREATE INDEX job_purge_ix  ON vault.job (finished_at) WHERE finished_at IS NOT NULL;
CREATE TRIGGER job_epoch_tr BEFORE INSERT OR UPDATE OF epoch ON vault.job
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_old_epoch();

CREATE TABLE vault.job_attempt (
  job_id            UUID NOT NULL,
  attempt           INT  NOT NULL,
  vault_id          UUID NOT NULL,
  runner_id         UUID NOT NULL,
  token_hash        BYTEA NOT NULL,               -- SHA-256 of the job token
  public_key        BYTEA,                        -- set once, by the first key request
  pod_id            TEXT,
  claimed_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  token_expires_at  TIMESTAMPTZ NOT NULL,
  key_given_at      TIMESTAMPTZ,
  ended_at          TIMESTAMPTZ,
  end_code          TEXT,
  input_tokens      BIGINT,
  output_tokens     BIGINT,
  CONSTRAINT job_attempt_pk       PRIMARY KEY (job_id, attempt),
  CONSTRAINT job_attempt_job_fk   FOREIGN KEY (vault_id, job_id) REFERENCES vault.job (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT job_attempt_token_uq UNIQUE (token_hash),
  CONSTRAINT job_attempt_first_ck CHECK (attempt >= 1),
  CONSTRAINT job_attempt_sizes_ck CHECK (octet_length(token_hash) = 32 AND octet_length(public_key) = 32),
  CONSTRAINT job_attempt_pod_ck   CHECK (length(pod_id) <= 64),
  CONSTRAINT job_attempt_key_ck   CHECK (key_given_at IS NULL OR public_key IS NOT NULL),
  CONSTRAINT job_attempt_end_ck   CHECK ((end_code IS NULL) = (ended_at IS NULL)
                                         AND end_code ~ '^[a-z][a-z_]{1,39}$')
);

CREATE TABLE vault.job_result (
  job_id            UUID PRIMARY KEY,             -- one result per job
  vault_id          UUID NOT NULL,
  attempt           INT  NOT NULL,
  result_object_id  UUID NOT NULL REFERENCES vault.stored_object (id),
  part_object_ids   UUID[] NOT NULL DEFAULT '{}', -- in the order of the output numbers
  created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT job_result_job_fk     FOREIGN KEY (vault_id, job_id) REFERENCES vault.job (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT job_result_attempt_fk FOREIGN KEY (job_id, attempt) REFERENCES vault.job_attempt (job_id, attempt)
                                   ON DELETE CASCADE
);

CREATE TABLE ops.runner_state (
  runner_id      UUID PRIMARY KEY,
  version        TEXT NOT NULL,
  started_at     TIMESTAMPTZ NOT NULL,
  last_seen_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  signatures_at  TIMESTAMPTZ,                     -- time of the virus signatures
  units          INT NOT NULL DEFAULT 0,
  CONSTRAINT runner_state_version_ck CHECK (version ~ '^[0-9A-Za-z.+-]{1,60}$'),
  CONSTRAINT runner_state_units_ck   CHECK (units >= 0)
);

-- V15__storage_installation.sql
CREATE TABLE ops.installation (
  only_one   BOOLEAN PRIMARY KEY DEFAULT true,
  id         UUID NOT NULL DEFAULT gen_random_uuid(),
  marked_at  TIMESTAMPTZ,                         -- when both buckets had their marker (12.4)
  made_for   TEXT,                                -- set by after-restore.sql: server and database of this ID
  CONSTRAINT installation_only_one_ck CHECK (only_one)
);
INSERT INTO ops.installation DEFAULT VALUES;

-- V17__storage_garbage_stop.sql
ALTER TABLE ops.installation
  ADD COLUMN garbage_stopped_at  TIMESTAMPTZ DEFAULT now(),  -- when it stopped. Empty when nothing stops it
  ADD COLUMN garbage_permitted   INT NOT NULL DEFAULT 0 CHECK (garbage_permitted >= 0),  -- so many a person has permitted
  ADD COLUMN garbage_counted_at  TIMESTAMPTZ NOT NULL DEFAULT now();  -- the last full count of the bucket

-- V18__storage_unknown_object.sql
CREATE TABLE ops.unknown_object (
  object_name UUID PRIMARY KEY,
  since       TIMESTAMPTZ NOT NULL DEFAULT now()  -- the first count without a gap that found no row
);
ALTER TABLE ops.installation
  ADD COLUMN garbage_without_row BIGINT CHECK (garbage_without_row >= 0);  -- number of the last full count

-- V20__deletion_after_restore.sql
ALTER TABLE ops.installation
  ADD COLUMN restored_at     TIMESTAMPTZ,          -- set by after-restore.sql. Empty when nothing waits (14.3)
  ADD COLUMN confirmed_list  TEXT CHECK (length(confirmed_list) = 64);  -- SHA-256 of the delete list that a person confirmed
ALTER TABLE vault.deletion_task
  ADD COLUMN after_restore   BOOLEAN NOT NULL DEFAULT false;  -- the service is not ready before this task is done
```

- The result itself is an S3 object (`RESULT`), not a column. A result can arrive after the lock. Then only the worker role can store it, and this role never touches a `locked_` column.
- `job.epoch` belongs to the result secret. The key of `locked_content` is a normal data key with its own epoch.

### 6.11 `V24`, `V13`, `V16`, `V25`: page sets, index, values, split

```sql
-- V24__document_page_set.sql
CREATE TABLE vault.page_set (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  upload_id       UUID NOT NULL,
  number          INT  NOT NULL,                  -- 1 = pages 1 to 40, 2 = pages 41 to 80
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT page_set_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT page_set_upload_fk  FOREIGN KEY (vault_id, upload_id) REFERENCES vault.upload (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT page_set_number_uq  UNIQUE (vault_id, upload_id, number),
  CONSTRAINT page_set_number_ck  CHECK (number >= 1),
  CONSTRAINT page_set_version_ck CHECK (version >= 1),
  CONSTRAINT page_set_format_ck  CHECK (format_version >= 1)
);

-- V13__search_index_snapshot.sql
CREATE TABLE vault.index_snapshot (
  vault_id        UUID PRIMARY KEY REFERENCES vault.vault (id) ON DELETE CASCADE,
  version         INT    NOT NULL DEFAULT 1,
  padded_bytes    BIGINT NOT NULL,                -- sum of all index files
  locked_content  BYTEA  NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  saved_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT index_snapshot_numbers_ck CHECK (version >= 1 AND padded_bytes >= 0 AND format_version >= 1)
);

-- V16__document_value_set.sql
CREATE TABLE vault.value_set (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  document_id     UUID NOT NULL,
  version         INT  NOT NULL,                  -- 1, 2, 3 ... per document; old rows stay
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT value_set_pk          PRIMARY KEY (vault_id, id),
  CONSTRAINT value_set_document_fk FOREIGN KEY (vault_id, document_id) REFERENCES vault.document (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT value_set_version_uq  UNIQUE (vault_id, document_id, version),
  CONSTRAINT value_set_numbers_ck  CHECK (version >= 1 AND format_version >= 1)
);

-- V25__document_split_plan.sql
CREATE TABLE vault.split_plan (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  upload_id       UUID NOT NULL,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT split_plan_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT split_plan_upload_fk  FOREIGN KEY (vault_id, upload_id) REFERENCES vault.upload (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT split_plan_upload_uq  UNIQUE (vault_id, upload_id),
  CONSTRAINT split_plan_numbers_ck CHECK (version >= 1 AND format_version >= 1)
);
```

Two writers of values: both insert `version = n + 1`. The unique constraint `value_set_version_uq` lets one win; the other gets `version_conflict`. A version that is not one more than the newest one gets it too, so there is never a gap.

The app role has no right to change a row of `value_set`. The background step for an old format (section 10) brings the right for `locked_content` with it, when it comes. Each version is a row with its own ID, and its data key has this ID and this version (part `values`). The insert locks the row of the document with `FOR KEY SHARE`, and a deletion locks it with `FOR UPDATE` before it reads the value sets. So the data key of values that somebody writes at the same time never stays behind.

Only the service `ValueSets` writes and opens values. It takes the version once, and the document from the content. It locks the row of the vault first (rule R4), because the trigger of `data_key` wants this row after the document is locked. After opening, it compares `documentId` of the content with the column `document_id`. If they differ, somebody moved the row to another document (section 10.1).

### 6.12 `V5__corpus_tables.sql`

```sql
CREATE TABLE corpus.source (
  id            UUID PRIMARY KEY,
  publisher     TEXT NOT NULL,
  title         TEXT NOT NULL,                    -- official title, original language
  url           TEXT NOT NULL,
  jurisdiction  TEXT NOT NULL,                    -- for example 'CH' or 'CH-ZH'
  version       INT  NOT NULL DEFAULT 1,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT source_texts_ck        CHECK (length(publisher) BETWEEN 1 AND 200 AND length(title) BETWEEN 1 AND 400),
  CONSTRAINT source_url_ck          CHECK (url ~ '^https://' AND length(url) <= 1000),
  CONSTRAINT source_jurisdiction_ck CHECK (jurisdiction ~ '^[A-Z]{2}(-[A-Z0-9]{1,3})?$'),
  CONSTRAINT source_version_no_ck   CHECK (version >= 1)
);

CREATE TABLE corpus.source_version (
  id               UUID PRIMARY KEY,
  source_id        UUID NOT NULL REFERENCES corpus.source (id),
  number           INT  NOT NULL,                 -- 1, 2, 3 ... per source
  state            TEXT NOT NULL DEFAULT 'DRAFT',
  valid_from_year  INT  NOT NULL,                 -- first year for which the text is valid
  valid_to_year    INT,                           -- NULL = open end
  valid_from       DATE,                          -- legal date, if the source names one
  valid_to         DATE,
  downloaded_on    DATE NOT NULL,
  need_id          TEXT,                          -- ID of a SourceNeed of a pack
  media_type       TEXT,
  file_bytes       INT,                           -- signed as INT (part 06)
  file_sha256      BYTEA,
  text_sha256      BYTEA,
  page_count       INT,
  file_object      UUID,                          -- name in the bucket "corpus"
  text_object      UUID,
  signature        BYTEA,                         -- over the file hash and all fields of FR-51 (part 06)
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  approved_at      TIMESTAMPTZ,
  CONSTRAINT source_version_number_uq UNIQUE (source_id, number),
  CONSTRAINT source_version_state_ck  CHECK (state IN ('DRAFT', 'APPROVED', 'REPLACED', 'WITHDRAWN')),
  CONSTRAINT source_version_years_ck  CHECK (valid_to_year IS NULL OR valid_to_year >= valid_from_year),
  CONSTRAINT source_version_dates_ck  CHECK (valid_to IS NULL OR valid_from IS NULL OR valid_to >= valid_from),
  CONSTRAINT source_version_hash_ck   CHECK (octet_length(file_sha256) = 32 AND octet_length(text_sha256) = 32),
  CONSTRAINT source_version_signature_ck CHECK (octet_length(signature) = 64),
  CONSTRAINT source_version_ready_ck  CHECK (state IN ('DRAFT', 'WITHDRAWN') OR num_nulls(media_type, file_bytes,
    file_sha256, text_sha256, page_count, file_object, text_object, signature, approved_at) = 0)
);
CREATE UNIQUE INDEX source_version_one_approved_uq
  ON corpus.source_version (source_id, valid_from_year) WHERE state = 'APPROVED';

CREATE TABLE corpus.corpus_release (
  id             UUID PRIMARY KEY,
  number         INT    NOT NULL,
  version_ids    UUID[] NOT NULL,                 -- sorted; all are APPROVED at this time
  bundle_object  UUID   NOT NULL,                 -- file that the sandbox gets, in the bucket "corpus"
  bundle_sha256  BYTEA  NOT NULL,
  signature      BYTEA  NOT NULL,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT corpus_release_number_uq UNIQUE (number),
  CONSTRAINT corpus_release_hash_ck   CHECK (octet_length(bundle_sha256) = 32),
  CONSTRAINT corpus_release_signature_ck CHECK (octet_length(signature) = 64)
);

CREATE TABLE corpus.corpus_event (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  editor_sub  TEXT NOT NULL,
  action      TEXT NOT NULL,
  source_id   UUID NOT NULL REFERENCES corpus.source (id),
  version_id  UUID REFERENCES corpus.source_version (id),
  release_id  UUID REFERENCES corpus.corpus_release (id),
  CONSTRAINT corpus_event_action_ck CHECK (action IN ('SOURCE_ADDED', 'VERSION_ADDED', 'FILE_STORED', 'APPROVED',
    'REPLACED', 'WITHDRAWN'))
);
CREATE INDEX corpus_event_source_ix ON corpus.corpus_event (source_id, id DESC);
```

An array holds the versions of a release, because the release is signed as one fixed list and never changes. The service checks that each ID exists.

### 6.13 `V26__agent_tables.sql`, `V10__period_tables.sql`

```sql
CREATE TABLE vault.agent_run (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  job_id          UUID,                           -- NULL after the job row was purged
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT agent_run_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT agent_run_job_fk     FOREIGN KEY (vault_id, job_id) REFERENCES vault.job (vault_id, id)
                                  ON DELETE SET NULL (job_id),
  CONSTRAINT agent_run_numbers_ck CHECK (version >= 1 AND format_version >= 1)
);
CREATE INDEX agent_run_job_ix ON vault.agent_run (vault_id, job_id);

CREATE TABLE vault.proposal (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  run_id          UUID NOT NULL,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT proposal_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT proposal_run_fk     FOREIGN KEY (vault_id, run_id) REFERENCES vault.agent_run (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT proposal_numbers_ck CHECK (version >= 1 AND format_version >= 1)
);
CREATE INDEX proposal_run_ix ON vault.proposal (vault_id, run_id);

CREATE TABLE vault.open_question (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  run_id          UUID,                           -- NULL if a person wrote it, or the run was deleted
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT open_question_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT open_question_run_fk     FOREIGN KEY (vault_id, run_id) REFERENCES vault.agent_run (vault_id, id)
                                      ON DELETE SET NULL (run_id),
  CONSTRAINT open_question_numbers_ck CHECK (version >= 1 AND format_version >= 1)
);
CREATE INDEX open_question_run_ix ON vault.open_question (vault_id, run_id);

CREATE TABLE vault.period (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT period_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT period_numbers_ck CHECK (version >= 1 AND format_version >= 1)
);

CREATE TABLE vault.filing (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  period_id       UUID NOT NULL,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT filing_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT filing_period_fk  FOREIGN KEY (vault_id, period_id) REFERENCES vault.period (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT filing_period_uq  UNIQUE (vault_id, period_id),
  CONSTRAINT filing_numbers_ck CHECK (version >= 1 AND format_version >= 1)
);

CREATE TABLE vault.frozen_filing (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  filing_id       UUID NOT NULL,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT frozen_filing_pk        PRIMARY KEY (vault_id, id),
  CONSTRAINT frozen_filing_filing_fk FOREIGN KEY (vault_id, filing_id) REFERENCES vault.filing (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT frozen_filing_format_ck CHECK (format_version >= 1)
);
CREATE INDEX frozen_filing_filing_ix ON vault.frozen_filing (vault_id, filing_id);
```

A frozen row never changes. The only `UPDATE` that the DAO has for it is the new encryption of "lost or stolen" and of a format upgrade.

The database refuses a change of each other column (section 7.1). It must permit a new `locked_content`, and it cannot see if the content in it is still the same. So the code holds this rule: the `UPDATE` takes only a `RelockedCopy`. This class opens the stored bytes with the old data key and locks the same content with the new one, and nothing else can make it. The `UPDATE` also compares the bytes in the row with the opened ones. A format upgrade needs its own step here when `frozen_filing` gets a second format version.

### 6.14 Later: `vault.mail_outbox` (FR-93, S)

This migration is written when FR-93 is built, not before.

```sql
CREATE TABLE vault.mail_outbox (
  id          UUID PRIMARY KEY,
  sub         TEXT NOT NULL,                      -- no foreign key: the last mail reports the account deletion
  code        TEXT NOT NULL,
  state       TEXT NOT NULL DEFAULT 'WAITING',
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  sent_at     TIMESTAMPTZ,
  CONSTRAINT mail_outbox_code_ck  CHECK (code ~ '^[a-z][a-z_]{2,39}$'),
  CONSTRAINT mail_outbox_state_ck CHECK (state IN ('WAITING', 'SENT', 'FAILED'))
);
```

---

## 7. Grants and policies

### 7.1 Application role

```sql
GRANT USAGE ON SCHEMA vault, session, corpus, audit TO docvault_app;
GRANT EXECUTE ON FUNCTION vault.may_access(uuid) TO docvault_app;

GRANT SELECT, INSERT, UPDATE, DELETE ON
  vault.app_user, vault.vault, vault.unlock_method, vault.data_key,
  vault.page_set, vault.split_plan,
  vault.job, vault.job_attempt, vault.job_result, vault.consent, vault.ai_month,
  vault.agent_run, vault.proposal, vault.open_question
  TO docvault_app;

-- No session or check moves to another vault, user or login, and no session gets a later total end.
-- The key change locks its own session row again, so it writes epoch and locked_vault_key.
GRANT SELECT, INSERT, DELETE ON session.vault_session, session.unlock_check TO docvault_app;
GRANT UPDATE (last_active_at, idle_ends_at, epoch, locked_vault_key) ON session.vault_session TO docvault_app;
GRANT UPDATE (state, expires_at, ended_at) ON session.unlock_check TO docvault_app;

-- No row moves to another vault or upload.
GRANT SELECT, INSERT, DELETE ON vault.upload, vault.document, vault.index_snapshot TO docvault_app;
GRANT UPDATE (version, locked_content, updated_at) ON vault.upload, vault.document TO docvault_app;
GRANT UPDATE (version, padded_bytes, locked_content, saved_at) ON vault.index_snapshot TO docvault_app;

-- Each change of a value adds a row, and no row changes.
GRANT SELECT, INSERT, DELETE ON vault.value_set TO docvault_app;

-- No row moves to another vault, period or return. Of a frozen copy only the encryption can become new.
GRANT SELECT, INSERT, DELETE ON vault.period, vault.filing, vault.frozen_filing TO docvault_app;
GRANT UPDATE (version, locked_content, updated_at) ON vault.period, vault.filing TO docvault_app;
GRANT UPDATE (locked_content) ON vault.frozen_filing TO docvault_app;

-- No file moves to another vault or record. A new name and format come only with a new encryption.
GRANT SELECT, INSERT, DELETE ON vault.stored_object TO docvault_app;
GRANT UPDATE (object_name, format_version, state, stored_at, delete_after) ON vault.stored_object TO docvault_app;

-- No deletion task gets another user, vault, target or time.
GRANT SELECT, INSERT, DELETE ON vault.deletion_task TO docvault_app;
GRANT UPDATE (step, state, finished_at) ON vault.deletion_task TO docvault_app;

-- Nobody changes an old key, and a key change goes only with its vault.
GRANT SELECT, INSERT, DELETE ON vault.old_vault_key TO docvault_app;
GRANT SELECT, INSERT, UPDATE ON vault.key_change TO docvault_app;

-- Nobody changes a key row. DELETE is for the step ROWS of an account deletion (section 14.2).
GRANT SELECT, INSERT, DELETE ON vault.idempotency_key TO docvault_app;

GRANT SELECT, INSERT, UPDATE ON corpus.source, corpus.source_version TO docvault_app;
GRANT SELECT, INSERT ON corpus.corpus_release, corpus.corpus_event TO docvault_app;
-- The database sets "at" and "id", so the app cannot add a line with a false date or in another place.
GRANT SELECT ON audit.access_log TO docvault_app;
GRANT INSERT (log_user_id, action, reason, record_id, session_id) ON audit.access_log TO docvault_app;
```

The policies, in each migration for its own tables:

```sql
-- V tables
DO $$
DECLARE t text;
BEGIN
  FOREACH t IN ARRAY ARRAY['unlock_method', 'old_vault_key', 'key_change', 'data_key', 'stored_object', 'upload',
    'page_set', 'document', 'value_set', 'split_plan', 'index_snapshot', 'job', 'job_attempt', 'job_result',
    'agent_run', 'proposal', 'open_question', 'period', 'filing', 'frozen_filing']
  LOOP
    EXECUTE format('ALTER TABLE vault.%I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format('ALTER TABLE vault.%I FORCE ROW LEVEL SECURITY', t);
    EXECUTE format('CREATE POLICY user_rows ON vault.%I FOR ALL TO docvault_app
                    USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id))', t);
  END LOOP;
END $$;

-- the vault itself: direct rule
ALTER TABLE vault.vault ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.vault FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.vault FOR ALL TO docvault_app
  USING (owner_sub = current_setting('docvault.sub', true))
  WITH CHECK (owner_sub = current_setting('docvault.sub', true));

-- U tables: the same three statements for vault.app_user, vault.consent, vault.ai_month, vault.deletion_task,
-- vault.idempotency_key, session.vault_session, session.unlock_check
ALTER TABLE vault.consent ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.consent FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.consent FOR ALL TO docvault_app
  USING (sub = current_setting('docvault.sub', true))
  WITH CHECK (sub = current_setting('docvault.sub', true));

-- rows with a sub AND a vault_id also check the vault on write
CREATE POLICY own_vault ON vault.consent AS RESTRICTIVE FOR INSERT TO docvault_app
  WITH CHECK (vault.may_access(vault_id));
CREATE POLICY own_vault ON session.vault_session AS RESTRICTIVE FOR INSERT TO docvault_app
  WITH CHECK (vault.may_access(vault_id));
CREATE POLICY own_vault ON session.unlock_check AS RESTRICTIVE FOR INSERT TO docvault_app
  WITH CHECK (vault.may_access(vault_id));

-- the vault and the target of a deletion task go to the delete list, so they are never those of another user
CREATE POLICY own_vault ON vault.deletion_task AS RESTRICTIVE FOR INSERT TO docvault_app
  WITH CHECK (vault_id IS NULL OR vault.may_access(vault_id));

-- access log: by the random log ID
ALTER TABLE audit.access_log ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit.access_log FORCE ROW LEVEL SECURITY;
CREATE POLICY user_read ON audit.access_log FOR SELECT TO docvault_app
  USING (log_user_id = (SELECT u.log_user_id FROM vault.app_user u
                         WHERE u.sub = current_setting('docvault.sub', true)));
CREATE POLICY user_add ON audit.access_log FOR INSERT TO docvault_app
  WITH CHECK (log_user_id = (SELECT u.log_user_id FROM vault.app_user u
                              WHERE u.sub = current_setting('docvault.sub', true)));
```

### 7.2 Worker role: the complete list of its columns

| Table | SELECT | INSERT | UPDATE | DELETE | Used by |
|---|---|---|---|---|---|
| `vault.vault` | `id`, `owner_sub` | - | - | - | Storage size per user on the operator page |
| `vault.stored_object` | all | all | `state`, `stored_at`, `delete_after`, `padded_bytes` | yes | Job outputs, a failed write (12.2), `ObjectPurge` |
| `vault.job` | all except `locked_content`, `locked_result_secret` | - | `state`, `attempt`, `tries`, `lease_owner`, `lease_until`, `failure_code`, `input_tokens`, `output_tokens`, `cost_micros`, `reserved_micros`, `due_at`, `started_at`, `hard_stop_at`, `finished_at` | yes | Heartbeat, end, `LeaseSweep`, `JobPurge` |
| `vault.job_attempt` | all | - | `public_key`, `pod_id`, `key_given_at`, `ended_at`, `end_code`, `input_tokens`, `output_tokens` | - | `/internal`, `/job` |
| `vault.job_result` | all | all | - | - | `/job/v1/result` |
| `vault.consent` | all | - | - | - | Check before a claim |
| `vault.ai_month` | all | - | `input_tokens`, `output_tokens`, `cost_micros`, `reserved_micros` | - | Settle the cost |
| `vault.deletion_task` | all | `id`, `sub`, `vault_id`, `target_type`, `target_id`, `state`, `after_restore` | `after_restore` | yes | Pick the next task, purge, and the new tasks after a restore (14.3) |
| `vault.idempotency_key` | `sub`, `key_hash`, `expires_at` | - | - | yes | `IdempotencyPurge` |
| `session.vault_session` | all except `locked_vault_key` | - | - | yes | `SessionSweep` (only finds the users), back-channel logout, vault cookie with the login of another user (01, section 10.4) |
| `session.unlock_check` | `id`, `sub`, `state`, `expires_at` | - | - | yes | `SessionSweep` |
| `ops.runner_state` | all | all | all | yes | Runner heartbeat |
| `ops.installation` | `id`, `marked_at`, `garbage_stopped_at`, `garbage_permitted`, `garbage_counted_at`, `garbage_without_row`, `restored_at`, `confirmed_list` | - | `marked_at`, `garbage_stopped_at`, `garbage_permitted`, `garbage_counted_at`, `garbage_without_row`, `restored_at`, `confirmed_list` | - | Marker of the buckets (12.4), stop of a deletion (12.3), delete list after a restore (14.3). The application role has no right |
| `ops.unknown_object` | all | `object_name` | - | yes | Wait of an object without a row (12.3). The application role has no right |
| `ops.flyway_schema_history` | `installed_rank`, `version`, `success` | - | - | - | Start check 5 (09, section 13) |

Example of the form:

```sql
GRANT USAGE ON SCHEMA vault, session, ops TO docvault_worker;
GRANT SELECT (id, vault_id, type, state, attempt, tries, lease_owner, lease_until, failure_code, consent_id,
              input_tokens, output_tokens, cost_micros, reserved_micros, epoch, format_version, created_at,
              due_at, started_at, hard_stop_at, finished_at),
      UPDATE (state, attempt, tries, lease_owner, lease_until, failure_code, input_tokens, output_tokens,
              cost_micros, reserved_micros, due_at, started_at, hard_stop_at, finished_at),
      DELETE
   ON vault.job TO docvault_worker;
CREATE POLICY worker_rows ON vault.job FOR ALL TO docvault_worker USING (true) WITH CHECK (true);
```

Each table in the list gets the policy `worker_rows`. The worker cannot cancel a job in a state where `locked_result_secret` must be set to `NULL`: the constraint only asks for a secret in open states, so a cancelled job may keep its locked secret until the purge.

### 7.3 Clean-up role of the access log

```sql
GRANT USAGE ON SCHEMA audit TO docvault_logclean;
GRANT SELECT (at), DELETE ON audit.access_log TO docvault_logclean;
CREATE POLICY old_rows ON audit.access_log FOR ALL TO docvault_logclean
  USING (at < now() - interval '12 months');
```

The time of L70 is in the policy. So this role cannot delete a newer line, also with a wrong configuration. A change of L70 needs a migration.

PostgreSQL counts the 12 months in the time zone of the connection. Another zone moves the limit by one day at most, on the last days of February. The job always takes UTC.

---

## 8. Data keys and record versions

| Rule | Text |
|---|---|
| K1 | Each version of a locked record has its own data key: a row in `vault.data_key` with record type, record ID, part and version |
| K2 | Each S3 object is its own record: type `stored_object`, ID = `stored_object.id`, part `content`, version always 1. So a new name of an upload does not touch the file, and a job gets only the keys of the objects that it needs |
| K3 | Part `values` is used only for `value_set`. All other records use `content` |
| K4 | An update writes the new content and the new key row, and deletes the old key row, in one transaction. Only `value_set` keeps its old versions: `keepsVersions()` of its `RecordFormat` says so, and `LockedRecords` refuses the wrong way to write for each type |
| K5 | `version` goes up only when the locked content changes. A change of a readable state alone does not change it |
| K6 | Tables without a `version` column (`unlock_method`, `frozen_filing`, `job`) take the version from the key row. `frozen_filing` and `job` always have 1 |
| K7 | `index_snapshot` uses the vault ID as record ID |
| K8 | Records of a purged job can leave a key row behind, because the worker role cannot see `data_key`. `IntakeRun` deletes such rows at the next unlock (statement 13.7) |

What a job gets, and one limit: the keys travel per object. The text of a page set covers up to 40 pages. If one scan holds several documents, a job for one of them can open the text of the neighbour pages in the same set. `agent` must show the model only the pages that the packet names (parts [04](04-jobs-and-sandbox.md) and [06](06-ai-analyst.md)).

---

## 9. Content of locked records

Form: JSON, UTF-8, camelCase, padded by section 11, then locked by part 01. A reader is strict: an unknown field, a missing field without `?`, a `null` and a value of another type are errors, because each change of the form raises the format version. Fields without a value are left out. Common types (`Money`, `Place`, dates) are in README, section 6. `?` marks an optional field.

```ts
// vault.vault
interface VaultContentV1 {
  name?: string;
  jurisdiction?: string;                       // for example "CH-ZH"
  persons: { personId: string; name: string; role: 'PRIMARY' | 'PARTNER' | 'CHILD' | 'OTHER'; birthYear?: number }[];
}
// vault.unlock_method
// label: missing for a recovery key that got only its number. keyNumber: only RECOVERY_KEY
interface UnlockMethodContentV1 { label?: string; keyNumber?: number }

// vault.upload
interface UploadContentV1 {
  name: string;
  mediaType: 'application/pdf' | 'image/jpeg' | 'image/png';
  trueBytes: number;                           // size before padding
  sha256?: string;                             // hex, after the file is stored
  objectId?: string;
  readingState: 'RECEIVING' | 'STORED' | 'READING' | 'SPLIT_REVIEW' | 'READ' | 'FAILED' | 'BLOCKED';
  pageCount?: number;                          // after SCAN
  pages?: { page: number; textLayer: boolean; width: number; height: number }[];
  problem?: string;                            // failure code or cancelled (README 10.3)
  unreadablePages?: number[];
  statement?: 'FOUND' | 'IMPORTED' | 'INVALID';
  jobIds: string[];                            // jobs of the newest reading
}
// vault.page_set
interface PageSetContentV1 {
  firstPage: number; lastPage: number;
  textObjectId: string; textSha256: string;    // S3 object: JSON of part 05, section 6.4, packed with Deflate
  images: { page: number; objectId: string; sha256: string; type: string; width: number; height: number }[];
}
// vault.document
// CHECKED without a value: a person said that there is none, for example "no year" (05, section 8.3)
interface Attribute<T> { value?: T; state: 'MACHINE' | 'UNCLEAR' | 'CHECKED'; place?: Place; differs?: { value: T; place?: Place } }
interface DocumentContentV1 {
  uploadId: string;                            // the row above: section 10.1
  firstPage?: number; lastPage?: number;       // missing before SCAN
  name: string; namedByPerson: boolean;
  type?: Attribute<string>; year?: Attribute<number>; person?: Attribute<string>; issuer?: Attribute<string>;
  personText?: string; documentDate?: Attribute<string>;
  duplicate?: { kind: 'SAME_FILE' | 'SAME_PAPER'; otherDocumentId: string; decision?: 'SAME' | 'DIFFERENT'; decidedAt?: string };
  packId?: string; packVersion?: string;
}
// vault.value_set
interface Reading { text: string; money?: Money; quote?: string; place?: Place }
interface ValueSetContentV1 {
  documentId: string;                          // the row above: section 10.1
  packId: string; packVersion: string; instructionsVersion?: string; modelName?: string; jobId?: string;
  values: (Reading & {
    valueId: string; fieldId: string; type: string; personId?: string; row?: number;
    state: 'MACHINE' | 'UNCLEAR' | 'CALCULATED' | 'CHECKED';
    origin: 'EXTRACT' | 'STATEMENT_IMPORT' | 'PERSON' | 'CALCULATION';
    confidence?: number;                       // 0 to 100
    corrected: boolean; dismissed: boolean;
    machine?: Reading;                         // reading before a correction
    differs?: Reading & { readAt: string };    // newer reading that is not equal
    steps?: Step[];                            // only CALCULATED
    checkedAt?: string; checkedBy?: string;    // only CHECKED
  })[];
}
// vault.split_plan
interface Range { firstPage: number; lastPage: number; documentTypeId?: string; confidence?: number }
interface SplitPlanContentV1 {
  origin: 'MACHINE' | 'PERSON'; ranges: Range[];
  decision?: 'APPROVED' | 'REJECTED'; decidedAt?: string; approvedRanges?: Range[];
}
// vault.index_snapshot
interface IndexSnapshotContentV1 {
  indexVersion: string;                        // our own number as a text: part 05, section 14.4
  files: { name: string; objectId: string; bytes: number; sha256: string }[];
  recordVersions: string;                      // hash over (record ID, version) of all indexed records
}
// vault.job
interface JobContentV1 {
  target?: { kind: 'upload' | 'document' | 'agent_run'; id: string };
  parameters: Record<string, unknown>;         // by job type: part 04
  retryOf?: string;
}
// vault.agent_run
interface AgentRunContentV1 {
  kind: 'QUESTION' | 'YEAR_ANALYSIS';
  question?: string; year?: number; language: 'de' | 'en';
  documents: { id: string; valueSetVersion?: number }[];       // approved by the user, sent as text
  valuesOnly?: { id: string; valueSetVersion: number }[];      // year analysis: only values were sent
  approvedAt: string; consentId: string;
  provider: string; modelGroup: string; modelName?: string; country: string; corpusReleaseId: string;
  promptVersion?: string; packInstructionsVersion?: string;    // after the run
  findings?: Finding[];                        // YEAR_ANALYSIS: the findings of the pack that were sent
  counts?: { turns: number; toolCalls: number; toolErrors: number };
  outcome?: 'ANSWERED' | 'UNKNOWN' | 'REFUSED' | 'FAILED' | 'CANCELLED';
  outcomeCodes?: string[];                     // failure code or checker codes
  answer?: Record<string, unknown>;            // statements and calculations: part 06, section 11; never for REFUSED
  costMicros?: number;
}
// vault.proposal
interface ProposalContentV1 {
  kind: 'VALUE_CORRECT' | 'VALUE_ADD' | 'DOCUMENT_CHANGE' | 'CHECKLIST_NOT_NEEDED' | 'OWN_ENTRY' | 'OPEN_QUESTION';
  target?: { kind: string; id: string; version: number };
  change: Record<string, unknown>; reason: string;             // forms: part 06, section 14
  state: 'OPEN' | 'ACCEPTED' | 'REJECTED' | 'OUTDATED'; decidedAt?: string;
}
// vault.open_question
interface OpenQuestionContentV1 {
  title: string; periodId?: string; state: 'OPEN' | 'CLOSED';
  links: { documentIds: string[]; valueIds: string[]; sourceVersionIds: string[] };
  entries: { at: string; by: 'PERSON' | 'ANALYST'; kind: 'FACT' | 'CLOSED' | 'REOPENED'; text?: string }[];  // only grows
}
// vault.period
interface PeriodContentV1 {
  year: number; packId: string;
  notNeeded: { itemId: string; at: string }[];
}
// vault.filing
interface FilingContentV1 {
  periodId: string;                            // the row above: section 10.1
  packVersion: string;
  entries: { fieldId: string; amount?: Money; text?: string; note?: string }[];     // each fieldId once
  frozenFingerprint?: string;                  // SHA-256 of the guide that was frozen last, hex
}
// vault.frozen_filing
interface FrozenFilingContentV1 {
  filingId: string;                            // the row above: section 10.1
  year: number; packId: string; packVersion: string;
  corpusReleaseId?: string; sourceVersionIds: string[];
  filedOn: string; receiptDocumentId?: string;
  persons: { personId: string; name: string; role: string }[];
  guide: Guide;                                // full Guide of README, section 16
  texts: Record<string, string>;               // German text of each key in guide
  values: { valueId: string; valueSetVersion: number; name: string; documentId: string; documentName: string;
            place?: Place; text: string; money?: Money }[];
  constants: { id: string; value: string; sourceVersionId?: string; place: string }[];  // README, section 16, rule 22
  ownEntries: { fieldId: string; name: string; amount?: Money; text?: string; note?: string }[];   // each fieldId once
  attachments: { id: string; name: string; documentId: string; documentName: string;
                 firstPage: number; lastPage: number; sha256: string }[];               // sha256: hex
  lists: { id: string; name: string; total?: Money; rows: FrozenListRow[] }[];    // attachments with rows
}
interface FrozenListRow {
  date?: string; receiver?: string; name?: string; amount?: Money;
  documentId?: string; documentName?: string; valueIds: string[];
}
```

Notes:

- The meaning of the fields belongs to parts 04 to 07. If one of them needs a new field, it changes the interface here in the same pull request.
- `Money.amount` is a decimal text without an exponent, never a number. So the reader refuses `0.01` without quotes and `"1E+2"`. `Operand.number` in a guide has the same form.
- `frozenFingerprint` and the `sha256` of a frozen attachment are lower-case hex with 64 characters. The reader refuses each other text, so two equal hashes are always equal texts.
- No two own entries of a return have the same `fieldId`, also not in a frozen copy, and the reader refuses them. There is no exception: when a pack keeps an entry once for each person, each of these entries has its own ID.
- The text of a page set is one S3 object, not part of the row. So the database stays small, and a job gets it like a file.
- `recordVersions` in the index snapshot shows a stale index at unlock: the service calculates the same hash over the readable IDs and versions of `upload`, `document`, `page_set` and `value_set`. A difference means: index only the changed records, or build all again (part [05](05-documents-and-search.md)).
- A failed or cancelled run gets its `outcome` at the next unlock (`IntakeRun`). If the job row was purged before that, the run shows `FAILED` without a code.
- Each `name` in a frozen copy, but not the one of a person, is a German label. README, section 16, says where it comes from.
- A frozen copy holds its own texts, so it stays complete when a used document is deleted later. The file itself is then gone.

---

## 10. Format versions

Flyway cannot open locked data. So content changes happen in Java, while the vault is open.

1. The first byte of each `locked_` and `sealed_` column and of each S3 object is the format version. The readable column `format_version` is **generated** from this byte, so the two cannot disagree. Only `stored_object` has a plain column, because its bytes are in S3. The service compares it with the first byte when it opens the object.
2. The version is also in the check data (part 01). A changed byte makes the record unreadable, never wrongly read.
3. The number counts per record type. It covers the suite, the padding and the JSON form together.
4. One class per type knows the versions:

```java
public interface RecordFormat<T> {
    String recordType();
    int newest();
    /** Reads any known version. Old forms go through the steps v1 -> v2 -> v3. */
    T read(int formatVersion, byte[] openedContent);
    byte[] write(T content);
    /** The ID of the row above, as the content names it. Empty when only the vault is above it. */
    Optional<UUID> parentOf(T content);
}
```

| Case | What happens |
|---|---|
| Read an old version | `read` upgrades in memory. Nothing is written |
| Write a record | Always the newest version, with a new data key |
| Unknown higher version (after a step back to an older build) | `internal_error` and an alarm. No write. For now the alarm is only the line `record_format_unknown` in the technical log, and only for the content of a record (01, section 5). artyomsv/scrivener#641 adds a rule that sends it. The unlock step has its own answers (01, section 5) |
| Upgrade in the background | Not in the MVP. It is needed before the first old reader is removed. It works like the key change: batches while the vault is open, statement 13.8 |
| Old rows of `value_set` | The background step writes them again under the **same** record version with a new data key |
| Index | Never upgraded. An unknown `indexVersion` deletes the snapshot and builds the index again |
| Remove a reader | Only when `SELECT count(*) ... WHERE format_version = ?` is 0 in each table, and 35 days (L72) have passed, so no backup needs it |

CI holds one `TEST-` sample of each version of each type, with a fixed test key, and opens it (NFR-56). The files are in `testdata/formats/<record type>/v<n>.bin` (part 09, section 2). `read` and `write` work with the padded content (section 11).

### 10.1 The row above a record

The check data of a record name its vault, type, ID, part and version. They do not name the row above it. So somebody who can write to the database could move a record to another row of the same vault, and it would still open. **A locked record with another row than the vault above it holds the ID of that row in its content:**

| Record | Row above | Field |
|---|---|---|
| `document` | `upload` | `uploadId` |
| `value_set` | `document` | `documentId` |
| `filing` | `period` | `periodId` |
| `frozen_filing` | `filing` | `filingId` |

- Such a record opens only with `LockedRecords.openBelow`, which gets the ID of the readable column. If the two differ, the answer is `internal_error`, and the log has one line `record_moved` with the type (part 09, section 16.1). Nothing is written.
- A list uses `LockedRecords.lookBelow`. It writes the same line, and the list goes on with a mark for this record (03, section 10).
- `vault`, `upload`, `period`, `unlock_method` and `index_snapshot` have only the vault above them, and the check data name the vault.
- A new table with `locked_content` below another row follows this rule. A test reads the foreign keys of the database and is red until the format names the row.
- Planned types get the field together with their table: `page_set` and `split_plan` (`uploadId`), `proposal` (`runId`), `agent_run` (`jobId`) and `open_question` (`runId`). Section 9 does not show these fields yet.
- **Open:** `agent_run.job_id` and `open_question.run_id` become `NULL` when the row above is purged. The content still names this row, so the comparison would refuse the record. The step that makes the table decides what an empty column means.
- `stored_object` has no locked content of its own and is not in this list. The locked content of the upload names its file.
- A key change locks only the data key again. The content does not change, so it still names its row.
- A deletion trusts the readable column. It does not open the records, so a moved record goes with the row that it stands below now.

---

## 11. Padding

The size of a file or text can tell which paper it is. So each plain content gets this frame before it is locked:

```text
8 bytes   real length n, unsigned, big endian
n bytes   content
z bytes   zero
```

The total `8 + n + z` is the Padmé size of `8 + n`, and at least 256 bytes.

```java
static long paddedLength(long length) {              // length = 8 + n
    if (length <= 256) {
        return 256;
    }
    int exponent = 63 - Long.numberOfLeadingZeros(length);
    int bits = 32 - Integer.numberOfLeadingZeros(exponent);
    long mask = (1L << (exponent - bits)) - 1;
    return (length + mask) & ~mask;
}
```

| Real length + 8 | Padded | More |
|---|---|---|
| 10 | 256 | - |
| 2,500 | 2,560 | 2.4% |
| 50,000,008 (L11 + 8) | 50,331,648 | 0.7% |

- Each `locked_content` column and each S3 object uses this frame. Keys and secrets have a fixed length and need no padding.
- The reader checks that the frame has exactly the size that this length gives, and that all bytes after the content are zero. A difference is an error. The code is `docvault.crypto.PaddingFrame`, because `agent` opens padded content too.
- An upload is a stream: the announced size gives `n` before the first byte. If the stream has another length, the upload fails with `size_mismatch`, and the object is deleted.
- The checksum in `UploadContentV1.sha256` is made over the real content only.

---

## 12. S3 objects

### 12.1 Layout

| Bucket | Object key | Content | Versioning |
|---|---|---|---|
| `vault` | `o/<object_name>` | One locked stream. First byte: format version | off |
| `vault`, `control` | `installation.json` | Marker of the bucket (12.4) | off |
| `corpus` | `file/<uuid>`, `text/<uuid>`, `release/<uuid>` | Readable official data | off |
| `control` | `deleted/<yyyy-mm-dd>/<uuid>.json` | Delete list | off |
| `control` | `ops/backup-status.json`, `ops/backup-request.json` | State of the last backup, and the request for an extra one (part 09, section 20) | off |
| `audit` | part 09, from the gate step | Daily copy of the access log | object lock |

- `object_name` is random and is no record ID. No key, tag or metadata field holds a vault ID, a type or a size. The content type is always `application/octet-stream`.
- The service sends no signed links. The browser gets files only through `/api`.
- The S3 client is copied and adapted from `spire-object-store` of [code-spire](https://github.com/artyomsv/code-spire) (Apache-2.0; source path and commit are noted in each file). New: streams instead of full byte arrays, list, and no signed links.

### 12.2 Write in three steps

1. **Transaction A:** insert `stored_object` with `WRITING`, the new `object_name` and `padded_bytes`.
2. **No transaction:** lock the stream and send it with one `PutObject`. The length is known before the start: padded size plus the fixed overhead of the stream format.
3. **Transaction B:** lock the row of the vault (rule R4), set `STORED`, insert the data key, and write the owner record that names the object. It looks up the open vault again and locks the data key only here, so the data key has the epoch of this moment. If the vault or the session ended during step 2, it is refused. It is also refused when the row is not `WRITING` any more, because then `ObjectPurge` took it.

If step 2 or 3 fails, the row goes to `DELETE_PENDING` with `delete_after = now() + 30 minutes`, the longest time of one `PutObject` (part 05, section 4). S3 can finish the file after the service gave up. If the row went before that, the file would stay without a row. The worker role does this, because the vault can be locked by then, and only for a row that is still `WRITING`: transaction B can have ended well without an answer. If the service dies, or this step fails too, the row stays `WRITING` and `ObjectPurge` takes it after 1 hour (L18). For a failed step the log gets `object_give_up_failed` (part 09, section 16.2). An object without a data key is unreadable for ever, so a crash never leaves a readable copy.

An upload that stays in `RECEIVING` is found by its planned deletion task (14.1), because its state is locked.

A new try writes a new object with a new name. No object is ever overwritten.

### 12.3 Garbage collection

| Case | Found by | Time |
|---|---|---|
| Deleted record | `DELETE_PENDING`, tried directly after the commit, then by `DeletionRun` every 60 s | minutes. For a failed write up to about 1 hour, see [14.1](#141-one-document-upload-year-run-or-frozen-return) |
| Failed write | `DELETE_PENDING` without `stored_at`, `delete_after = now() + 30 minutes` (12.2) | `ObjectPurge`, every 60 s |
| Broken write | `WRITING` and older than L18 | `ObjectPurge`, every 60 s |
| Old index files, results after the intake | `DELETE_PENDING`, `delete_after = now()` | minutes |
| Old files after "lost or stolen" | `DELETE_PENDING`, `delete_after = now() + 35 days` (L74) | `ObjectPurge`, daily |
| Object in S3 without a row | List of the bucket, compared with `object_name` (below) | Counted daily by `ObjectPurge`. Deleted only with the flag `delete-object-garbage` |

The row is deleted only after S3 confirmed the deletion. "Not there" counts as deleted.

Rules for `ObjectPurge`:

- It runs at the start and then daily, only with the worker role and only while the instance has the lock. After a fault it tries again after 1 hour (T).
- Between two daily rounds, a small round comes every 60 s (T). It takes only failed and broken writes, because their files count for the room of the vault (part 05, section 3.2). It deletes max 500 files, the oldest first. If 500 files have a fault of their own, newer ones wait for the daily round. Two indexes hold only the rows in `DELETE_PENDING` and in `WRITING`, so it does not read the whole table. After a fault the next small round comes after 5 minutes (T). The small rounds also go on in the hour after a fault of the daily round. The time that the small rounds work comes on top of the day, so the daily round can come a little later.
- The database says which object goes, and its clock says when. Only the case without a row asks the list of the bucket.
- A broken write first goes to `DELETE_PENDING` in a transaction of its own. So a write that is still running after L18 is refused in transaction B (12.2), and never complete without its object. A `PutObject` ends after max 30 minutes (part 05, section 4). The service does not start when L18 is shorter than two times this limit (part 09, section 13, check 18). So a running upload is never that old. The age counts from `created_at`: the database sets it when the write begins.
- No transaction is open while S3 works. Each row goes alone, directly after its object. After a stop or a fault the row is still there, and the next round does the rest.
- Two instances can do the same object at the same time. Both deletions in S3 are good, and only one finds the row.
- "Not there" counts as deleted only in our own bucket. While the guard of the bucket is closed (12.4), S3 gets no deletion and the row stays.
- One object with a fault does not stop the others. When the fault is one of the whole storage, the work in this bucket ends.
- The log gets `object_purge_ended` with the number of deleted files, when there was one or when a fault is over, and `object_purge_failed` with the number of faults and the code of the first one. A long fault of the small rounds gives one line at its start, one when its code changes and one at its end. While a fault of the small round lasts, deleted files have no line. The line at its end has their number.

**Objects without a row.** S3 finished a write after its row was gone, or somebody restored an old database: then all newer objects look like garbage. The second case is dangerous, so this work comes in two steps. The first one only counts and writes the numbers to the log. The second one also deletes the old ones, behind the feature flag `delete-object-garbage` (part 09, section 12.1), which is off by default.

- **What counts:** a key with exactly the form `o/<uuid>`, whose name is in no row of `vault.stored_object`, in any state. Another key below `o/` is only a number (`otherKeys`) and is never deleted. Keys outside `o/` are not read.
- **The order:** `ObjectPurge` reads a page of the list first and asks the database after it. The row of a file comes before its first byte (12.2), so a running upload always has one. A deletion takes the object first and then the row. So an object without a row is looked at again, because it can be gone since the page was read.
- **When it is due:** its row is missing for more than 7 days, the object itself is older than 7 days (L76), and the marker of the bucket (12.4) is older than 35 days (L77). The last two are times of S3. All are compared with the clock of the database. `mark-storage` writes a new marker after a restore or when a bucket gets another installation. So nothing is due for 35 days after it, and a person can still find that the database is the wrong one.
- **Since when a row is missing** stands in `ops.unknown_object`: the name, and the time of the first full count that found no row for it. So an old document that loses its row by a fault of the database stays for 7 days, and a person has time to see it.
  - Only a full count changes the table. A name that it does not find any more goes out: its row is back, or the object is gone. So a row that comes back ends the wait, and a second loss starts at zero. A broken count changes nothing. A stop does not end the wait.
  - When the last full count is older than 2 days (L80), all times start again at this count. Nobody looked in between, so nobody knows if a row was back.
  - The table holds at most 1,000 names (L81). A name that waits already keeps its place and its time. The number of the others is `leftOut` in the log. Their wait starts when a place is free.
  - **What a thief learns from it:** that an object with this random name has no row. The name says nothing about a user, a document or a file name, and it stands in the list of the bucket too.
  - **After a way back to a version before `V18`,** a person empties `ops.unknown_object` before the newer version starts again. The older one sets the time of the last count, but it does not touch this table. So the newer one would see no gap and believe an old time.
  - **A gap stays:** a row that comes back and goes again between two counts is not seen, so the old time stays. The counts come once a day.
- **The brake:** more than 3 objects without a row stop the work. In a big bucket 1% of all objects is permitted, but not more than 20 (L78). Objects that still wait count too, so the line comes days before a deletion could start. A small installation needs the 3: with 15 objects and an old database, a limit of 20 would delete all of them.
- **Three more stops:** no row is `STORED` while objects without a row are there; the bucket has no object of our form while a row is `STORED`; or the list or the database gives no complete answer. A list that breaks never counts as its end. When the service loses its lock before the last page, the round says nothing, also when the lock comes back.
- For the empty bucket, the database is asked before and after the list. So the first upload of a new installation gives no false line. The deletion of the last document gives none too: its row leaves `STORED` before its object goes (14.1).
- While the guard of the bucket is closed (12.4), nothing is listed.
- The log gets `object_garbage_counted`, or `object_garbage_stopped` with one of these codes. Both have the numbers `files`, `withoutRow`, `due`, `otherKeys` and `leftOut`, but not with `list_failed`. No name of an object is in the log.
- **When nobody can count for days:** each full count sets `garbage_counted_at` in `ops.installation`, also one that ends with a stop. When a count breaks and the last full one is older than 3 days (L79), the log also gets `object_garbage_not_counted`. The time is in the database, so a restart does not start it anew.
- **`object_garbage_stopped` and `object_garbage_not_counted` give no alarm yet.** It comes with artyomsv/scrivener#641. Until then, a person must read the log.

| Code | Meaning |
|---|---|
| `too_many` | The brake |
| `no_rows` | The database knows no complete object, and objects without a row are there |
| `storage_empty` | The database knows complete objects, and the bucket has none |
| `row_came` | An object had no row at the count and has one now. Somebody changes the database |
| `not_released` | An earlier stop, a restore, or an installation from before this function. No person has looked since then. Only with the flag: without it nothing is deleted, so nothing stands still |
| `list_failed` | Nobody could count. It ends only this round, and the next try comes after 1 hour |

**The deletion**, only with the flag:

- It deletes the due objects of this count with all their versions, max 1,000 in one round. Directly before each one it asks the database again. If the object has a row now, nothing more goes, and the code is `row_came`.
- The log gets `object_garbage_deleted` with the number, when there was one. When S3 does not confirm a deletion, it gets `object_garbage_failed` with the fault, and the next round comes after 1 hour. This is no stop, and the other objects still go.
- A round deletes only after a full count of its own. Half a list permits nothing.
- **A stop stays until a person has looked.** `too_many`, `no_rows`, `storage_empty` and `row_came` set `garbage_stopped_at` in `ops.installation`, also while the flag is off. So a restart or a good count does not end it. Then the code is `not_released`. When the database refuses the stop, the service sets it again before its next count.
- **`list_failed` does not wait for a person.** It says nothing about the rows. Its round deletes nothing, and the next full count starts from zero.
- **Only the command `release-garbage <number>` of `vault-service` ends a stop.** It has the login of the worker role. The person repeats the number `withoutRow` of the log. The brake then permits so many objects without a row until their number is normal again (L78). One more stops it again. Each count lowers the permission to the number that it found. So it shrinks while objects go. Each full count stores its number in `garbage_without_row`, and the command refuses a higher one with `higher_than_count`. Before the first count only 0 is permitted. No number permits `no_rows` or `storage_empty`. Without a stop the command changes nothing, so nobody can switch off the brake in advance.
- The command writes `object_garbage_released` with the number, or `object_garbage_release_failed` with `command_not_valid`, `database_config_not_valid`, `database_refused`, `not_stopped` or `higher_than_count`. The exit code is 0 or 1.
- **After a restore it is stopped:** `after-restore.sql` sets the stop at each run, and it empties `ops.unknown_object` and `garbage_without_row`. So each wait starts again. The migration `V17` sets it for each database, so also for a backup from before it. It ends without a person only at the first start of a new installation (12.4): the service itself has just seen that both buckets are unused, and the database knows no object. An empty database with a full bucket stays stopped, because it can be the wrong one. `mark-storage` never ends the stop.
- Old versions and delete marks of an object without a row are not in the count.
- **A gap stays:** between the question to the database and the deletion in S3, a row could come. The names are random, so only a restore into the running system can do this. `vault-service` must be off during a restore (part 09, section 21).

"Lost or stolen" keeps the ID of an object and changes its name: the row gets the new `object_name` and a new data key. A second row with a new ID takes the old name in `DELETE_PENDING`. So no other record must change its references. The second row also gets the `stored_at` of the file: without it a deletion would wait for this object (14.1).

If a provider forces versioning, the client deletes each version by its version ID. Part 09 tests this per provider.

### 12.4 Marker of a bucket

**Why.** The proof of a deletion is an empty list of versions. A bucket that exists but is the wrong one also gives an empty list. Then the row would go, and the locked file would stay for ever in the right bucket. A new file in the wrong bucket would be lost as soon as somebody corrects the name.

The table `ops.installation` has one row with a random ID. The migration makes it, so all instances have the same one. It says which installation this is, and nothing about a user. The buckets `vault` and `control` each hold the file `installation.json`. Its key is outside of `o/` and `deleted/`, so no list and no purge finds it:

```json
{"installationId":"00000000-0000-4000-8000-000000000000","bucket":"vault"}
```

`bucket` is the role of the bucket and not its real name. So two names that changed places are found too.

**The guard.** Each bucket has its own one. `vault-service` reads both markers at the start and then again and again (part 09, section 14.3). A guard is closed until the first good answer, and the last answer counts. It stands in the class `S3Keys`, before the only calls that write or delete in S3, so uploads, `DeletionRun`, `ObjectPurge` and the delete list all pass it. The rule T-ARC-43 refuses such a call in another class. The one exception is `S3MarkedBucket`: it writes the marker, and the guard is closed until then.

| Answer | Guard of this bucket | Code |
|---|---|---|
| The marker has the ID of the database and the right role | Open | - |
| S3 answered: no marker, another ID, another role, or a text that nobody can read | Closed: nothing is written or deleted in this bucket | `wrong_bucket` |
| No answer, or a fault of S3 | Closed | the fault of S3 (05, section 4) |

The service is ready only when both guards are open. The marker proves only the right to read, and a deletion needs the list of versions. So with the first good marker after each start the service also asks each bucket for one version. A right that is lost later shows only as `deletion_run_failed` with `access_denied`.

**A due deletion while a guard is closed.** The order of a record stays: keys, rows, delete list, files (05, section 19). In the deletion of an account only the keys go, and all later steps wait for the entry (14.2).

**For a record** (an upload, a document and the other targets of 14.1):

| Closed | What goes | What waits |
|---|---|---|
| `vault` | Data keys and rows. Nobody can open the file any more | The file and its row in `stored_object`. The entry in the delete list is written. The task stays in `LISTED`, `RUNNING` |
| `control`, and S3 answers | Data keys, rows and the file | The entry in the delete list. The task stays in `OBJECTS` |
| `control`, and S3 gives no answer (`unreachable`) | Data keys and rows | The file too, because each call would wait for its time limit. The task stays in `ROWS` |

- The task is not `DONE` before its entry is written and its file is gone. So no page says "deleted" for a file that is still there. The entry alone means only: this record must be gone after a restore. Only `DONE` says that all of it is gone.
- **A gap stays:** a restore of an older backup brings the record back while its entry is missing. This is so while `control` is closed or S3 is away. The service is not ready in this time, so somebody looks. It is also so for a moment after each deletion (14.1), and nothing shows this moment. The copy of the list is older than the list itself, so a restore takes both. If the old database still answers, the restore also compares its tasks with both lists, and a person decides about each task without an entry (part 09, section 21, step 7).

**Who writes the marker**

1. **The first start:** the service itself, only while `marked_at` in `ops.installation` is empty. The ID is in the database before. `vault.stored_object` must have no row, so a database with files never takes an empty bucket by itself. Both buckets must be empty: no object, no old version and no delete mark. Two things do not count: our own marker with one version, and in `control` the keys below `ops/`, because the backup job can run before the first start. Each other key counts. The service writes each missing marker only if no file has this name (`If-None-Match: *`), reads it back, and then sets `marked_at` and ends the first stop of the deletion (12.3). So a stop between the two buckets heals at the next start, and two instances at the same time write the same ID.
2. **Each other case:** a person, with the command `mark-storage`. When `marked_at` is set and a marker is missing, the service never writes it again. The same holds when `vault.stored_object` has a row before the first marking, for example in a database from before the marker, or in a restored one: the log says `wrong_bucket`, and a person looks and starts the command with `--real`.

**The command `mark-storage`** of `vault-service` has the settings `docvault.storage.*` and the login of the worker role.

- Without `--real` it only looks. It shows the ID of the database, and for each bucket its role, its marker and the number of files below `o/` or `deleted/`.
- With `--real` it writes the markers that are missing, and sets `marked_at` if it is empty. It does not end a stop of the deletion (12.3).
- A marker with another ID stops it. Only `--real --replace <the other ID>` permits the change. A marker that nobody can read can be a damaged one of a live bucket, so it needs `--real --replace unreadable`. So nobody takes over the live bucket by mistake while they try a restore.
- **A marker with the other role stops it always**, with our ID and with another one. Two names changed places then, and new markers would open both guards in front of the wrong buckets. A wrong name of a bucket needs a correction of the name and never this command.
- **A file of another bucket stops it always.** Before the first write, the command looks into each bucket that has no marker of ours, for one file below each prefix of this table. No word permits it, and then neither bucket gets a marker. A person corrects the names, or takes the files away.

| Bucket | Refused prefixes |
|---|---|
| `vault` | `deleted/`, `ops/` |
| `control` | `o/` |
| both | `file/`, `text/`, `release/` (corpus), and `current/`, `dumps/`, `removed/` (backup place) |

- One run permits one replacement. When the two buckets need different words, a person looks at both, deletes one `installation.json` by hand, and starts the command for the other one.
- It writes only lines of `SafeLog` (part 09, section 16): one `storage_marker_seen` for each bucket, with `bucket`, `marker` (`ours`, `missing`, `foreign`, `unreadable`), `installationId`, `markerId`, `markerBucket` (the role in the marker), `otherFiles` and `count`. `otherFiles` is the kind of the first file of another bucket, and no name: `locked_file`, `delete_list`, `backup_note`, `corpus_file`, `corpus_text`, `corpus_release`, `backup_copy`, `backup_dump` or `backup_removed`. It is missing when there is none, and for a bucket with our marker. The end is `storage_marked` with the number of new markers, or `storage_mark_failed`. Its codes are those of `StoreFault`, and `other_files`, `command_not_valid`, `storage_config_not_valid`, `database_config_not_valid`, `database_refused`. The exit code is 0 or 1.

**Restore.** `after-restore.sql` gives the database a new ID and sets `marked_at` if it is empty. So a restored copy never writes or deletes in the old live buckets, also when its settings still name them, and it never marks a bucket by itself. A person copies the objects back, only those below `o/`, looks at the names of the buckets, and starts `mark-storage` (part 09, section 21). `made_for` holds the number of the server and of the database for which the script made the ID. So a second run of the script keeps the ID and the marker. It only sets the stop of 12.3 again and starts the waits again.

What happens after each kind of restore:

| Restored | Database and marker | Service |
|---|---|---|
| Only the database | The database has a new ID. The markers in the old buckets have the old one: `foreign` | Both guards stay closed, and it is not ready. Nothing is written or deleted in the old buckets. A person takes new buckets, or replaces the markers by name |
| Only a bucket, into a new one | The database keeps its ID, and the new bucket has no marker: `missing`. `marked_at` is set, so the service writes none | The guard of this bucket stays closed until a person starts `mark-storage --real`. If the copy brought our own marker with the right role, the guard opens: the database and the bucket belong together. The old bucket, if it still exists, keeps files that nobody deletes any more, so a person deletes it |
| Both | A new ID, and no marker in the new buckets: `missing`. A copied old marker is `foreign` | As in the first row: closed until a person decides |

The first and the last row need `after-restore.sql`. Without it the restored database has the old ID, and its old deletion tasks run in the old buckets. This is the first limit below.

**Limits**

- A copy of the database that starts without `after-restore.sql` has the ID of the original. The same holds for a copy of the disk of a database server on which the script ran once: `made_for` is the same there, so the script keeps the ID. It only sets the stop of 12.3 again and starts the waits again. For such a copy, a person first sets `made_for` to empty. Without this, the copy works in the live buckets: an upload that is `WRITING` in the copy and complete in the live system loses its file when the copy starts, because `ObjectPurge` takes each old write.
- The marker of such a copy also stays old. So the 35 days (L77) do not protect objects without a row there (12.3). Only the 7 days since the row is missing (L76) and the brake (L78) do: up to 3 objects, or up to 20 in a big bucket, could go when the deletion is on. The stop of `after-restore.sql` is missing too. So `after-restore.sql` is a must after each restore (R05).
- **Restored a second time into the same database with the same old bucket:** the backup can hold the `made_for` of this database. Then the script keeps the ID and the marker stays old, so the 35 days (L77) do not start. The stop comes, because each run sets it. For a new ID, a person first sets `made_for` to empty and then runs the script. The script does not give a new ID at each run: else a second run would close the guards of a system that is right.
- The guard has the last answer. When somebody puts another bucket behind the same name while the service runs, the guard stays open until the next question: 10 s (T), and longer when S3 is slow.
- Two instances at the first start need a storage that knows `If-None-Match`. A storage that ignores it takes the later marker. Both have the same ID, so this harms only two different installations that start at the same moment with the same empty buckets.
- Two **empty** buckets without a marker whose names changed places are not found. No file is in them, so nothing is lost; from then on their markers hold the roles.
- The copied delete list at its own backup place has the same keys as `control`. When its bucket stands as `control` in the settings, the command cannot see it. A person looks at the name.
- Old versions and delete marks do not count as files of another bucket.

---

## 13. Important statements

`?` marks bound parameters. The exact flow of jobs is in part 04, of keys in part 01.

**13.1 Session check before each use of the key**

```sql
SELECT id, vault_id, epoch, idle_ends_at, total_ends_at
  FROM session.vault_session
 WHERE lookup_id = ? AND sub = current_setting('docvault.sub') AND sid = ?
   AND now() < least(idle_ends_at, total_ends_at);
```

**13.2 Activity of the user**

```sql
UPDATE session.vault_session
   SET last_active_at = now(),
       idle_ends_at = least(now() + make_interval(secs => ?), total_ends_at)
 WHERE lookup_id = ? AND sub = current_setting('docvault.sub') AND sid = ?
   AND now() < least(idle_ends_at, total_ends_at)
   AND least(now() + make_interval(secs => ?), total_ends_at) > idle_ends_at + interval '15 seconds'
RETURNING idle_ends_at, total_ends_at;
```

A gain of up to 15 seconds is skipped, to save writes (01, section 10.3). So 0 rows mean: a small gain, or the session has ended.

**13.3 Update with a version**

```sql
UPDATE vault.document
   SET version = version + 1, locked_content = ?, updated_at = now()
 WHERE vault_id = ? AND id = ? AND version = ?;
```

0 rows: read the row again. If it exists, the answer is `version_conflict`, else `not_found`.

**13.4 Claim of a job.** The worker role finds candidates; then the application role takes one, with the user of the open vault.

```sql
-- worker pool: only vaults that are open in memory
SELECT j.id, j.vault_id FROM vault.job j
 WHERE j.state = 'QUEUED' AND j.due_at <= now() AND j.vault_id = ANY (?)
   AND j.type = ANY (?) AND j.reserved_micros = 0
   AND (SELECT count(*) FROM vault.job r
         WHERE r.vault_id = j.vault_id AND r.state IN ('STARTING', 'RUNNING')) < ?      -- L36
 ORDER BY j.due_at, j.id LIMIT 10;

-- application pool, one transaction, docvault.sub from the open vault
UPDATE vault.job
   SET state = 'STARTING', attempt = attempt + 1, lease_owner = ?, started_at = now(),
       lease_until = now() + make_interval(secs => ?), hard_stop_at = now() + make_interval(secs => ?),
       reserved_micros = ?
 WHERE vault_id = ? AND id = ? AND state = 'QUEUED'
RETURNING attempt;
INSERT INTO vault.job_attempt (job_id, attempt, vault_id, runner_id, token_hash, token_expires_at)
VALUES (?, ?, ?, ?, ?, now() + make_interval(secs => ?));
```

Part 04, section 4.2, adds the order by job type. `hard_stop_at` is first the life of the job token (L34). When the packet is given, it becomes `now()` + L31.

**13.5 Reserve the AI cost**, in the same transaction as the claim

```sql
INSERT INTO vault.ai_month (sub, month)
VALUES (current_setting('docvault.sub'), date_trunc('month', now() AT TIME ZONE 'UTC')::date)
ON CONFLICT DO NOTHING;

UPDATE vault.ai_month m
   SET reserved_micros = m.reserved_micros + ?
  FROM vault.app_user u
 WHERE m.sub = current_setting('docvault.sub') AND u.sub = m.sub
   AND m.month = date_trunc('month', now() AT TIME ZONE 'UTC')::date
   AND m.cost_micros + m.reserved_micros + ? <= least(coalesce(u.month_limit_micros, ?), ?);
```

0 rows: the job fails with `ai_limit_reached`. The settlement runs in the worker pool, in the month of `job_attempt.claimed_at`. It finds the user through `job.consent_id`. It sets `job.reserved_micros` to 0 in the same transaction, so a repeated end message changes nothing.

**13.6 Relock during a key change** (one batch, one transaction)

```sql
SELECT id, record_type, record_id, part, version, epoch, locked_key FROM vault.data_key
 WHERE vault_id = ? AND epoch <> ? AND id > ? ORDER BY id LIMIT 500 FOR UPDATE;
UPDATE vault.data_key SET locked_key = ?, epoch = ? WHERE vault_id = ? AND id = ? AND epoch = ?;  -- JDBC batch
UPDATE vault.key_change SET state = 'RELOCKING', done_rows = done_rows + ?,
       cursor_key = CASE WHEN ? > 0 THEN NULL ELSE cursor_key END
 WHERE vault_id = ? AND new_epoch = ? AND state IN ('KEY_CHANGED', 'RELOCKING');
```

The same form runs for `vault.job` where `locked_result_secret IS NOT NULL AND epoch <> ?`: each row whose epoch is not the new one, as for the data keys. Finish: delete `old_vault_key` and set `DONE`, in one transaction, by the rules of [part 01, section 16.1](01-keys-and-sessions.md#161-relock).

- **Each batch locks the vault row first** (`FOR NO KEY UPDATE`, rule R4). The end of an upload also locks this row first and then deletes an old data key. A batch that locks data keys first could wait for it for ever.
- The batch reads each row that does not have the epoch of the vault, after a cursor. Nearly all have the epoch before. Somebody can have changed the epoch of another one, so it is tried with both keys too. A bad row does not come back for ever, because the cursor goes on.
- `old_vault_key` is deleted only if the number of rows **without the new epoch** is not higher than the number of such rows that did not open in this transaction. So a row that the code never saw keeps the old key.
- **`cursor_key` of a `RELOCK`** is the last row of the new epoch that the test before the end has opened, with no bad row before it. It becomes empty when a batch has locked a row again, at a stop and at the end. Then the test begins at the first row. `REENCRYPT` finds it empty and uses it for its own place.
- The test reads its rows without a lock. The size of a batch starts at 100 rows, and L10 is its highest value.
- **Measured** on 2027-01-01 in CI with made-up rows of one vault, one run, and not on the server of the owner. A batch holds the row of the vault for max this time:

  | Rows | The whole change, with the pauses | Batch of 100 rows | Batch of 500 rows: half, most | Longest wait of another transaction for the row of the vault |
  |---|---|---|---|---|
  | 100 | 0.2 s | 41 ms | none | 50 ms |
  | 10,000 | 4 s | 17 ms | 45 ms, 54 ms | 53 ms |
  | 200,000 | 63 s | 11 ms | 47 ms, 124 ms | 117 ms |

- A slower computer needs more. Before the batch read rows of every other epoch, two runs with 200,000 rows had a batch of 229 ms and a last step of about 1.1 s. Who saves at this moment waits, and the limit is 5 seconds.
- With 10,000 and 200,000 rows, PostgreSQL reads a batch through the primary key in the order of the IDs, in about 3 ms and without a sort. Only the search behind the last row without the new epoch reads all rows: 0.08 s with 200,000 rows. The last step does it once more. An index `(vault_id, epoch, id)` made the earlier query only 3 seconds shorter for the whole change, so there is none.

**13.7 Keys without a job**

```sql
DELETE FROM vault.data_key k
 WHERE k.vault_id = ? AND k.record_type = 'job'
   AND NOT EXISTS (SELECT 1 FROM vault.job j WHERE j.vault_id = k.vault_id AND j.id = k.record_id);
```

**13.8 New encryption under the same version** ("lost or stolen", format upgrade)

```sql
UPDATE vault.document SET locked_content = ? WHERE vault_id = ? AND id = ? AND version = ?;
UPDATE vault.data_key SET locked_key = ?, epoch = ?
 WHERE vault_id = ? AND record_type = 'document' AND record_id = ? AND part = 'content' AND version = ?;
```

If one of them changes 0 rows, the transaction rolls back, and the record is read again. `frozen_filing` has no version: its statement compares the old `locked_content` instead.

---

## 14. Deletion and retention

### 14.1 One document, upload, year, run or frozen return

One transaction with the application role:

1. Delete the rows in `vault.data_key` for all records of the target: upload, page sets, documents, all value set versions, split plan, and all their stored objects.
2. Set the stored objects to `DELETE_PENDING`, `delete_after = now()`. An object of a failed write keeps its later time (see the rules).
3. Cancel open jobs of the target. The service knows them from the locked content.
4. Delete the owner rows. The foreign keys remove page sets, documents, value sets and split plans.
5. Insert a `deletion_task` (`target_type`, `target_id`, step `ROWS`, state `RUNNING`).
6. Insert the access log line.

After the commit: write the delete list, delete the S3 objects, set the task to `DONE`. A crash here is repaired by `DeletionRun`.

The steps of the task here are `NEW`, `ROWS` and `LISTED`. `LISTED` with `RUNNING` means: the entry is in the delete list, and objects are left. `OBJECTS` means: no objects are left, and the entry is missing. A task with files comes there only when the list took no entry. The task is `DONE` when both are done. A deletion of the user starts at `ROWS`. A planned one starts at `NEW`, and `DeletionRun` does steps 1 to 4 of the list above when it is due. A removed unlock method has no files, so its task starts at `OBJECTS`: only the entry in the delete list is left (part 01, section 16.1, step 10). Rules:

- The transaction locks the vault, then the upload, then changes the task. The end of an upload has the same order (part 05, section 3.4, and rule R4). So either the planned task is cancelled and the upload stays, or the upload is gone.
- After `ROWS` nothing says any more which objects belonged to the target. So this step deletes all objects of the vault in `DELETE_PENDING` whose `delete_after` is over. It never looks at another vault.
- An object of the upload in `WRITING` that is younger than L18 stays, because its write could end after the deletion. The write then finds no upload, and its row goes to `DELETE_PENDING`. The task waits for this row. An older one is marked like the others.
- An object of a failed write waits 30 minutes, because S3 can still finish it (12.2). A deletion does not make this time shorter: it keeps `delete_after` of a row in `DELETE_PENDING` without `stored_at`. The task waits for this row too, but the entry in the delete list does not wait. This is the same for a deletion of the user, a planned one (L18) and an upload that goes for its wrong type.
- A complete object has a `stored_at`, and S3 has all of it. So it goes at once, also when it waited for a later day (L74).
- The user does not see this wait. The upload is gone after `ROWS`, and a failed write never had a data key, so nobody can open its object. A write fails after max 30 minutes, so the wait ends about 1 hour after the start of the write. When the service died, it ends at L18. This is far below the 24 hours of the alarm "Deletion late" (part 09, section 19.1).
- A deletion that names a document deletes the upload too when no other document is left. The same transaction then adds a second task for the upload, so the delete list names both. The document alone is not enough: a backup from before a split has the upload with another document, and then the upload would come back. An approved split (part 05, section 7.2) adds no task for the documents that it replaces. Their pages stay, and after a restore an entry for them would delete the whole upload.
- **A deletion that names an upload adds one task, the one of the upload**, and none for its documents. This is enough for a restore: no document ever changes its upload (the application has no right to change `upload_id`), so in each older backup the documents are below the same upload, and its entry takes all of them. This is also true for a document that was deleted before its upload; that one has its own entry too. The access log still gets one line for each document.
- A fault of S3 leaves the task where it is. The next round tries it again, also after a restart. No task is `DONE` before its line is in the delete list.
- **The entry comes before the objects.** A restore reads only the list, so a record without an entry would come back. Objects can wait long: S3 is slow, or a write can still end. The entry says "this record must be gone", and not "all of it is gone". Only the task says this. When the list has a fault of its own, the objects still go, and the next round tries the entry again. When the objects of the task have a fault too, the log names the one of the list, because it is the worse one. An entry that is written twice does no harm.
- **A short gap stays:** from the commit until the entry, about one round of `DeletionRun` while S3 answers. A deletion by a person starts this round at once, others wait up to 60 s. The entry never comes before the commit: if the commit fails, a restore would delete a living record. With the live list, a restore loses only the entries of this gap. With only the copied list, it also loses each entry since the last backup. Part 09, section 21, steps 1 and 7 say what a person does.
- **A busy vault:** a planned deletion does not wait when another transaction holds the vault (rule R4). It stays `PLANNED`, the round goes on, and the next one tries again. A `RUNNING` task waits in the same way when it must still mark an old write. When a task is due for more than 24 hours and its vault is busy, each round writes `deletion_run_failed` without a code, and the class in the line is `VaultBusyException`. A round writes only one line, for its first fault. So an earlier fault of another task hides this one, and only `count` shows that there is more.
- The round goes on with the other tasks. When S3 gives no answer, each call would wait for its time limit, so the other tasks only delete their keys and rows in this round.
- A deletion by the clock writes no line to the access log: the user never had this upload as a document.

| Target | Special rule |
|---|---|
| Document | If it is not the last document of its upload, only the document and its value sets go. The file and the page sets stay until the last document is deleted |
| Upload | All documents of the upload go |
| Period | All documents whose year is this year, the return and its frozen copies. If a frozen copy exists, or a frozen return of another year uses one of the documents, `confirm=frozen` is needed. Frozen copies of other years stay. A document without a year stays. **No document is deleted in two cases:** another readable period has the same year, or the period is damaged, so nobody knows its year (rule R4). Then only this row, its return and the frozen copies of this return go. The documents stay, also without a period of their year. A period in an unknown format is not deleted: `internal_error`. The transaction first locks the row of the period and then the one of its return (`FOR UPDATE`). So no return, version or frozen copy can come at the same time and leave its data key behind. A new return first locks the row of its period too (`FOR KEY SHARE`). So a period that is deleted at this moment is `not_found`, and no fault of the foreign key |
| Agent run | Its proposals go. Open questions stay, `run_id` becomes `NULL` |
| Frozen return | Only this copy. The return goes back to `DRAFT` or `READY` |
| Unlock method | Goes only when a new one replaces it, or when it was never finished. Row deletion and the first step of the key change are one transaction (part 01) |

**Unfinished upload.** The state `RECEIVING` is locked, so no background job can see it. So `POST /api/uploads` also inserts a deletion task for the upload: `PLANNED`, `due_at = now() + 1 hour` (L18). The transaction that stores the file sets this task to `CANCELLED`.

The index entry is removed in memory at once, and the next `IndexSave` writes it.

### 14.2 Account

POST `/api/account/deletion` does this in one transaction: it locks the rows of the vault and of the user, uses the check or tests the login, inserts the task, sets `app_user.state` = `CLOSING`, deletes all rows of `session.vault_session` of the user (`ACCOUNT_CLOSING`), and writes the log line `ACCOUNT_DELETION_PLANNED`. This line is there also for a deletion at once, whose `due_at` is now. After the commit the open vault leaves the memory. `vault.state` stays as it is until the step `LOCKED_OUT`, so a cancel needs to know nothing about it.

The task has one step after the other. Each step can be repeated. `DeletionRun` finds it with the worker role, and then works with the `sub` of the task.

| Step reached | Work |
|---|---|
| `LOCKED_OUT` | The start of a planned deletion too: only a task in `PLANNED` whose `due_at` is over goes to `RUNNING`, so a cancel that came first wins. `vault.state` = `CLOSING` and `vault.epoch` one higher; `app_user.state` is it already after a request, and after a restore this step sets it (14.3); delete all rows in `session.*` of the user; cancel all jobs. After the commit, drop the open vault |
| `KEYS` | Delete `data_key`, `old_vault_key`, `unlock_method`, and set `job.locked_result_secret = NULL`. From here nobody can open the data. After the commit, and before any object goes: **write the delete list** (14.3) |
| `OBJECTS` | Delete the `job_result` rows, because they name objects. Then delete all S3 objects of the vault, then their rows, in batches of 500 (T). Also an object that would wait for a later day (L74). An object of a failed write keeps its time, and one in `WRITING` stays until L18 (14.1). The step is reached only when no row of the vault in `stored_object` is left |
| `ROWS` | Look again for a row in `stored_object`: if one came late, the objects come first again. Then in one transaction: delete `job` rows, `vault.vault` (cascade: records, sessions, checks), `ai_month`, `consent`, `idempotency_key`, and each other `deletion_task` of the user. After the commit, the change feed of the user is lost (03, section 12) |
| `LOGIN` | Only with the entry of this run in the delete list. Read the task again, then delete the Keycloak user, outside each transaction (already gone = done; part 09, section 11.1 says how the service sees this). Then in one transaction: the step, the log line `ACCOUNT_DELETED`, delete `app_user`. After the commit, the change feed of the user is lost once more. Then the task waits 10 minutes (T), see "An old login" below |
| `LISTED` | After the 10 minutes: write the entry again, read it back from S3, then delete the task row. So no row ever shows this step |

**The entry in the delete list comes directly after `KEYS`.** Later, a restore could bring the account back while S3 or Keycloak is away. Earlier, it could name an account that stays, because a planned deletion can be cancelled. A stop between the two is made good: the task stands at `KEYS`, and the next run writes the entry before it does anything else. While the storage of the list is away, the keys still go, and all later steps wait.

`LOCKED_OUT` and `KEYS` lock the row of the vault first, with `FOR UPDATE SKIP LOCKED`. While a transaction still adds a row to the vault, or holds it for another reason, the step does nothing, and the next round tries again (rule R4). So one busy vault does not hold the deletions of others. When the task is due for more than 24 hours and the vault is busy, this is a fault of the round with the class `VaultBusyException`. The line `deletion_run_failed` names only the first fault, as in 14.1. The task itself shows only its step and `RUNNING` or `PLANNED`. The row of the user needs no lock here: these steps do not change it, and a cancel must change the same row of the task.

**No key comes after `KEYS`.** A request, an upload or a step of a key change can pass its check of the session before `LOCKED_OUT` and write only after `KEYS`. The lock alone does not stop it: this transaction holds nothing of the vault yet. So `LOCKED_OUT` also gives the vault a new epoch that no vault key has. The database refuses each later row of the old epoch in `data_key`, `unlock_method` and `vault_session` (trigger `refuse_old_epoch`), and a key change cannot start, because its first write names the old epoch. The record of such a transaction goes with it. A key change in any state only loses its rows: the row of `key_change` stays until `ROWS`, and it holds no key.

**No object goes without the entry of this run.** Each run writes the entry before its first object, also when an earlier run wrote one. A run that asked before `KEYS` was committed writes none, so it deletes nothing. The next round does it.

**No object stays without a row.** First S3 confirms that no version is left, then the row goes. `ROWS` holds the vault with the lock of `KEYS`, and the row of a new object needs the row of the vault. So no object can come between its question and the end of the vault. While one object cannot go yet, the vault row stays, without keys. A busy vault waits for the next round here too. `OBJECTS` takes only objects that a row names. An object without a row, for example an old leftover of a failed write, has no link to a user: it is the work of `ObjectPurge` and its flag `delete-object-garbage` (12.3).

**The other tasks of the user** need no entry of their own, because the one of the account stands for everything (14.3). A task whose object is still in S3 stays until this object is gone. So the step adds no new task for an upload: such a task would only hold the `sub` again.

**The login goes only after the entry.** After a restore of an older backup, `app_user` and the login are back, and after the last step only the entry says that they must go. So a run that could not write its entry does not ask Keycloak. The entry holds `at` of the last run, so while Keycloak is away for a long time, its 40 days (L73) begin again with each run.

**Keycloak is away or refuses.** The task stays at `ROWS`, and all steps before it stay done. Each try that does not end writes one line `account_login_not_deleted` with the code of part 09, section 11.1, and the next round tries again. Only `unreachable` can go away by itself. The round goes on with the accounts of others. The limit of 10 seconds is for each question, and one deletion has up to four. So a Keycloak that is away costs max 10 seconds for each waiting account and round, and one that is only slow can cost almost 40.

**A stop or a second run in `LOGIN`.** A stop after Keycloak deleted the login leaves the task at `ROWS`. The next run asks Keycloak again, and "already gone" is done. Only the transaction that moves the task from `ROWS` to `LOGIN` writes the log line, so a second run at the same time writes none.

**A task in a restored database** goes on from its step. At `ROWS` the service asks Keycloak again, because the restored Keycloak can have the login. At `LOGIN` it does not ask again, and the 10 minutes begin again. This is right only because a backup has the database `docvault` from **before** the one of `keycloak` (part 09, section 20.2): when the task of the first dump stands at `LOGIN`, the login is not in the second one.

**An old login** is the one of a person whose Keycloak user is gone. Keycloak refuses each new login, each code of a login that was on its way, and each renewal. But an access token from before stays valid for max 5 minutes, and nobody can take it back. Without a rule, `GET /api/me` would take the person for a new one and make a new `app_user`, and after it a vault could come.

- **The rule:** a `sub` without a row in `app_user` and with an `ACCOUNT` task in `PLANNED` or `RUNNING` is deleted. `GET /api/me` makes no row, deletes the cookies of the login and answers `ANONYMOUS`. Each other path that needs a login answers 401 `login_required`. So no vault and no change feed comes.
- **How long:** the task stays at `LOGIN` for 10 minutes (T), two times the life of the token. After that no token of the person is valid any more, and nothing must be remembered. The row of the task is the only thing that names the person in this time, and it was there before. So the rule holds also after a restart.
- **Who counts the time:** the process, from the first round that sees the task at `LOGIN`. It keeps only the ID of the task. After a restart the 10 minutes begin again, so the wait can be longer and never shorter. Nobody waits for it: for the person, the account is gone with the step `LOGIN`.
- A longer life of the token in the realm needs a longer wait. `AccountEndTest` compares the two numbers.

**What is left after `ROWS`,** until the step `LOGIN`: `app_user` with the random log ID and the settings, the task of the account, the login in Keycloak, and the entry in the delete list (L73). The user can still log in and sees only that the account closes. No new vault can come, because `app_user.state` stays `CLOSING`. A browser that lost the answer of its deletion request and repeats it after `ROWS` gets `state_conflict`, because its key row is gone, or before that the refusal of the proof: `vault_locked` with a check, because no session is left, and `fresh_login_required` when the login is older than L06.

**Which log lines stay, and why.** All lines of this user in `audit.access_log` stay for max 12 months (L70). Nobody can delete single lines, also not the service: a thief could hide his steps in the same way. A line holds the random log ID and random IDs of records, and no `sub`, no vault ID, no name and no content. So `VAULT_CREATED` has no record ID: the delete list keeps the vault ID together with the `sub` (14.3). The records are gone, and the only row that links the log ID to the person is the one in `app_user`, which goes in the step `LOGIN`. What can still lead to the lines for some weeks stands below. The lines of this work in the technical log hold codes and numbers, and no `sub`.

**A deletion of many objects can stop the backup.** When more than 20% (L84) and more than 10 (L85) of all objects go at once, the backup job takes it for a fault and waits for a person (part 09, section 21).

All steps exist. The tables for jobs, `ai_month` and `consent` do not exist yet, so their parts come with these tables, also those of `LOCKED_OUT` and `KEYS` (cancel all jobs, `locked_result_secret`). `AccountDataTest` compares the catalog of the database with the rows that are left. **A new table with rows of a user makes it red** until `ROWS` deletes them. T-DOC-13 ends the process before and after each commit of the app and each request to S3 and Keycloak, also between two versions of one file, and looks in all three places (`AccountDeletionStopsTest`, `AccountDeletionTest`). The flag `account-deletion` is still only for tests, because nobody has tried a whole restore with a deleted account yet (artyomsv/scrivener#324; part 09, section 12.1).

**What is left after `LISTED`:** the entry in the delete list for its time (L73, 40 days), so that a restore can delete the account again (14.3), and the log lines of above. After this step, no row with this `sub` or with the vault ID is left, except `corpus.corpus_event` if the person was a corpus editor. **The login events of Keycloak** stay until they are 30 days old (T; part 09, section 16.4): Keycloak does not delete them with the user. They hold the user ID, the login name and the address of the browser. The service can only delete users and not these events (part 09, section 11.1). **The backups from before the deletion** stay up to 35 days (L72), and longer while the backup is stopped. They still hold `app_user` with the `sub` and the log ID, so they still link these lines to the person. The privacy notice must say all of this, and also the next point.

**What can still lead to the log lines in the live system.** No row does it alone. But who can read the database and also the bucket `control` or Keycloak can put two things together:

| What | End |
|---|---|
| A record that was deleted, or a method that was replaced, less than 40 days before the account. Its own entry in the delete list holds the vault ID and its ID, and the entry of the account holds the vault ID and the `sub`. A log line of this record, for example `DOCUMENT_DELETED`, holds the same ID | With the older of the two entries, max 40 days (L73) after the deletion of the account |
| The times. `ACCOUNT_DELETED` is written a short time before `at` of the entry. A login event of Keycloak is a short time before the first line of this login | 40 days (L73) for the entry, 30 days (T) for the login event |
| A line `VAULT_CREATED` from before this rule. It holds the vault ID | 40 days (L73), with the entry of the account |

After this time only the backups lead to them, as above.

A planned deletion (L07) has the state `PLANNED` and `due_at = now() + 7 days`. Cancel is possible only in `PLANNED`. In one transaction it sets `CANCELLED` and `app_user.state` = `ACTIVE`, and writes the log line `ACCOUNT_DELETION_CANCELLED`. The vault is locked then, and each key still opens it.

**After a restore, a planned deletion is taken back.** A backup can hold a planned deletion that the person cancelled later. When its day is over, the first round would delete the keys for ever. So `after-restore.sql` does the same as a cancel for each `ACCOUNT` task in `PLANNED`, with the same log line, before the service starts (part 09, section 21). A task in `RUNNING` goes on, because nobody could cancel it. A person who still wants the deletion must ask again.

### 14.3 Delete list

One small JSON file per deletion in the bucket `control`:

```json
{
  "vaultId": "00000000-0000-4000-8000-000000000000",
  "targetType": "DOCUMENT",
  "targetId": "00000000-0000-4000-8000-000000000001",
  "at": "1970-01-01T00:00:00Z"
}
```

- The entry of an account means everything of this user, so no other entry is needed for its records. It has no `targetId`. **It always holds the `sub`** in the field `sub`, and the `vaultId` if there was a vault. No other entry holds the `sub`. It has the form of an ID of Keycloak, a UUID in lower case. The deletion of a login takes no other text, so a task with another one would never end.
- **Why the vault ID is not enough:** the vault can be newer than the backup. Then the backup has the user, the log ID and the login, but no vault with this ID. This is so when the person made the vault after the backup, and also when the person started the set-up again after it: that makes a vault with a new ID, and the backup has the old one. Without the `sub`, the entry would find nobody, and the account would come back with no sign.
- The `sub` is a random ID of Keycloak and no name. It stays for the time of the list (L73, 40 days). It leads to a person only with Keycloak, or with a backup of it from before the deletion. So who reads only the bucket `control` learns that some account was deleted, and not whose.
- The name of the file is the ID of the task, and the day is the one of `at`. So a second try on the same day replaces the file. On the next day it adds one, which does no harm.
- `at` is the time of the database after the rows were gone, for an account after the keys were gone, with its parts of a second. No rule compares it (below). It tells a person who looks at the list when the deletion was.

**When the service deletes by this list: only after a restore, and only after the yes of a person.** An entry in the list deletes a record for ever. A normal start, also one at night, never asks for the list, so a false entry can do nothing there. The steps:

1. `after-restore.sql` sets `restored_at` in `ops.installation`, the mark of a restored database, and empties `confirmed_list` (part 09, section 21).
2. A person brings the copied and the live list together in the new bucket `control`, and looks at it with the command `confirm-delete-list`.
3. With `--real` and the hash of the first run, this command stores the hash in `confirmed_list`.
4. `vault-service` reads the whole list again. Only with the mark **and** the same hash it makes its tasks. One transaction adds all of them and empties `restored_at` and `confirmed_list`. So a stop before its end starts again from step 4, and the next start after it is a normal one.

| `restored_at` | `confirmed_list` | The service |
|---|---|---|
| empty | - | A normal start. It asks the database once and S3 for nothing more |
| set | empty | Is not ready: `not_confirmed`. It does not read the list |
| set | another hash than the list has now | Is not ready: `list_changed`. A person looks again |
| set | the hash of the list | Makes the tasks, then is ready when they are done |

**While the mark is there, `DeletionRun` and `ObjectPurge` do nothing.** A task that the backup brought writes its entry again at each run, and `ObjectPurge` deletes old files of the list. Both would change the hash that the person has just confirmed. So these tasks wait too, and go on after the plan.

**The hash** is SHA-256 over all files below `deleted/` in the order of their keys: for each one the day, the name, the number of bytes and the bytes. So a new, a changed and a missing file all give another hash. The service makes its tasks from the same bytes from which it made the hash, and does not read a file twice.

**Each entry counts, also an old one. `at` is compared with nothing.** An entry is written only after the commit that deleted the rows, for an account after the one that deleted the keys. IDs are random and never come again, and nobody can cancel a deletion at this point. So a target that is in the database and in the list is wrong in each case, also when the entry is older than the backup. This happens when a dump began before the deletion and the entry came before its end, or when somebody restores a second time. A comparison needs the clock of the old database, the start of the dump and a margin. A fault in one of them would leave a deleted record, and no other rule would find it. The danger on the other side is a false entry, and against it there is the yes of the person.

**An empty list is a good list.** Entries stay only 40 days (L73), so it is right when nobody deleted anything in this time and the backup job has copied the list in this time. It has a hash like each other list and needs the same yes. Then the plan has no task, the mark ends and the service is ready. The command cannot see whether an empty list is right or whether nobody brought the files. A person finds this out (part 09, section 21). The marker `installation.json` does not help there: the new bucket has it too since `mark-storage`.

**An old last copy.** When the list was last copied more than 40 days ago, an entry can be gone on the live side before anybody copied it. Then a list with files has the same gap, and the command cannot see it. A person looks at the time of the last copy (part 09, section 21).

**What stops all of it.** With one of these the service makes no task, deletes nothing and is not ready. The command shows the same code:

| Code | Reason |
|---|---|
| `unreachable`, `access_denied` and the others of `StoreFault` | S3 gave no good answer. The service asks again each minute |
| `key_unknown` | A key below `deleted/` has not the form of 12.1. It can be a broken copy of an entry |
| `too_many_files` | More than 20,000 files (T). S3 gives 1,000 names in one answer, and the service reads on: a year with its papers can have more entries than that, and else such a restore would have no way out |
| `entry_too_large` | A file has more than 4,096 bytes |
| `entry_not_valid` | No JSON, a missing or a foreign field, or a value of a wrong form, for example a `sub` that is no UUID |
| `target_unknown` | A `targetType` that this build cannot delete: an unknown word, and now also `PERIOD`, `AGENT_RUN` and `FROZEN_FILING`, whose steps do not exist yet. Nothing is passed over in silence. A newer build can know it |

**The command `confirm-delete-list`** of `vault-service` has the settings `docvault.storage.*` and the logins of both pools. It can run while the service waits.

- Without `--real` it only looks. It writes one line `delete_list_target` for each entry whose target is in this database, with `targetType` and `entryId`: the random name of the file. Then one line `delete_list_seen` for each type, with `count`, `withTarget` and `withoutTarget`, and a last one with the `count` of all files and `listHash`. No line names a user, a vault or a record. An account without a row in `app_user` counts as `withoutTarget`, but the service makes a task for it too and deletes its login (below).
- With `--real <listHash>` it reads the list again. Another hash gives `list_changed`, so an entry that came between the two runs is never confirmed. Without the mark it gives `not_restored`. Then it stores the hash and writes `delete_list_confirmed`.
- A fault gives `delete_list_refused` with the code, and with `entryId` when one file is the reason. More codes: `command_not_valid`, `storage_config_not_valid`, `database_config_not_valid`, `database_refused`. The exit code is 0 or 1.

The service does this for each target of the list:

| `targetType` | Action |
|---|---|
| `ACCOUNT` | Run the steps of 14.2 again for the user with this `sub`, and for the vault that this user has in the backup, also when its ID is another one than `vaultId`. A user without a vault in the backup goes too. **Also without a row in `app_user`:** the restored Keycloak can have the login of a person who used the app for the first time after the dump of `docvault`. So the task asks Keycloak, and "already gone" is done |
| `UPLOAD`, `DOCUMENT`, `AGENT_RUN`, `FROZEN_FILING` | Delete the keys, objects and rows by ID. This needs no open vault, because the links between these tables are readable. `UPLOAD` takes each document that the backup has below this upload, with its values, and none of them needs an entry of its own. The order of the entries does not matter, and a target that is gone already is no fault |
| `PERIOD` | Delete the period row with its return and frozen copies, and the data keys of all of them. Its documents have own entries, written in the same deletion |
| `UNLOCK_METHOD` | Do not delete the row, because the method list check would then be wrong, and because it can be the only method that still opens the vault. The task says that the method is an old one, and part 01, section 6.2 says when the service refuses it (below) |

**An account whose deletion was only planned in the backup.** The script of part 09, section 21, step 6 has ended its old task with `CANCELLED`. If the deletion ran after the backup, its entry names the same account, and often the same task ID. So the service follows these rules:

- The entry counts, and not the old task. A task in `CANCELLED` is no sign that the account stays.
- It makes a new task with a **new ID**. The steps of 14.2 do nothing for a task that is cancelled, and the old ID is used.
- The new task starts in `RUNNING`. So nobody can cancel it, and a later run of the script does not take it back. Its first step `LOCKED_OUT` sets `app_user.state` = `CLOSING`. The worker role, which adds the tasks of all users in one transaction, has no right on `app_user`. After a stop between the two, the task is there and the service is not ready.
- If the account has a task in `RUNNING` already, this task goes on, and no second one is needed.

**A task of a record** (`UPLOAD`, `DOCUMENT`) starts in `PLANNED`, due now, with the `sub` of the owner of its vault, and the steps of 14.1 do the rest. A record that is not in the vault of its entry gets no task: an entry never reaches into the vault of another user. Two entries for the same target give one task. If its deletion runs already in the backup, this task goes on.

**A task of an unlock method** starts in `PLANNED`, step `NEW`, with `after_restore` = `true`, and it stays there. It is a mark in the database, so it outlives each start and each later backup. `DeletionRun` skips it. Only for a method that is in the vault of the entry, and only when it has no open task yet: a second restore can bring the first one back. The key change that deletes the row sets it to `DONE` and adds a task for a new entry (part 01, section 16.1, step 10). The deletion of the account deletes it. `permit-old-methods.sql` adds such tasks for the other methods of one vault, with `after_restore` = `false`, so that it can take them back. **Nothing waits for it:** the service is ready, and "Deletion late" leaves it out, because the person can come after months. In the same plan the service writes `after_restore_left_out` with the number of these methods, before the commit that ends the mark. So a stop cannot lose this line, but after a stop it can come twice. `after_restore_planned` does not count them.

**Who finds the targets.** The worker role reads only the owner of a vault. Then the service looks for each target as its user, with `docvault.sub`, so row-level security holds. It is a deletion, so it follows the rule of README, section 7. Only the new tasks come from the worker role, because one transaction must hold all of them.

**When the service is ready.** Each task of the plan has `after_restore` = `true`, also one that went on. The service is not ready while one of them is open, without those of an `UNLOCK_METHOD`, and it says this after a restart too (`deletions_open`). `UPLOAD` and `DOCUMENT` must be `DONE`: rows, file and entry. An `ACCOUNT` must have reached `ROWS`: no key, no file and no row of its vault is left. The login at Keycloak is not waited for. Keycloak can be away for days, and a person who logs in sees only that the account closes. A busy vault and an S3 that is away only make the wait longer.

**What the log says.** `after_restore_waits` (WARN) with the code in `failureCode`, a new line when the code changes: one of the table above, `not_confirmed`, `list_changed`, `list_is_read` before the first reading, or `deletions_open`. `after_restore_planned` has the number of the tasks in `count`. It can be higher than the sum of `withTarget`, because an account without a row in `app_user` has a task too. `after_restore_ended` says that nothing is waited for any more. A normal start writes none of them.

**Limits**

- Only the ready path says no. In a cluster no browser reaches the service then. In the local stack, `web` starts only after the service is ready, but a `web` that runs already sends requests to it. So `web` must stay stopped until the service is ready (part 09, section 21, step 1).
- A record whose entry is missing stays (14.1). The comparison with the old database in part 09, section 21, step 7 names it, if this database answers.
- A version from before `V20` does not know the mark and would start at once. So nobody starts an older version in a restored database.
- An old unlock method waits until its user replaces it. Nobody can do this while the flag `key-change` is off (part 01, section 6.2).

**False entries in a normal service: `DeleteListWatch`.** An entry whose target lives, and that nobody deletes, is false. In a normal service it does nothing, but after the next restore it would delete this target for ever. So the service looks for such entries. **It deletes nothing and changes nothing**, neither the target nor the entry.

- **When:** one hour after the start, then once a day, in a thread of its own. So neither S3 nor a long list slows a start. After a fault it looks again after an hour. Only the instance with the lock looks, and not while the mark of a restore is there: a person looks at the list then.
- **How much:** one look reads the names, 1,000 in each answer, and then one entry after the other, max 4,096 bytes each. For 20,000 files (the most) these are about 21 questions for names and 20,000 for files. Only files that S3 does not give out add questions for names: after each 5 in a row, the service reads the names up to the first good one. Keys of a wrong form in front of it are read again each time, one key in each answer. So many such keys in front of many refused files can make a look very slow. The line `delete_list_not_checked` with `key_unknown` comes before that, so a person knows of these keys. In the memory are the names and one entry, and the names of the false ones: max some MB. The next question comes after the answer of the one before.
- **What is false:** the target is in the database, no task for it is `PLANNED` or `RUNNING`, and the target is there in a second look too. The order makes this sure: an entry is written only after the commit that deleted the rows, for an account after the one that deleted the keys. The task of an account stays longer than the row of its user. So with the entry in the hand, a deletion that runs has an open task, or its target is gone in the second look. An old unlock method has an open task too.
- **The alarm:** `security_alarm` with `false_delete_entry`, `targetType` and `entryId`, the random name of the file. No line names a user, a vault or a record. Each entry has one alarm, and not one in each look. After a new start of the service it comes once more. One look writes max 100 alarms, and the next look the following ones.
- **How it ends:** a person looks at the file and removes it (runbook R05, section 9). Each look ends with `delete_list_checked`: `count` has the files and `withTarget` the false ones. **It is good only at 0 and without a line `delete_list_not_checked` in the same look.** With `too_many_files` the look takes only the first 20,001 files in the order of the days. So somebody with many files of old days can hide a newer false entry, and `withTarget` can be 0 then.
- **When it cannot look:** `delete_list_not_checked` with the code of the table above, or of S3. An entry that nobody can read stops no look: the line names the first one, and the others are still looked at. This holds for a wrong form and for a file that S3 does not give out. Somebody who writes a false entry could else hide it behind such files, also behind many of them. After 5 files in a row that S3 does not give out (T), the service asks for the names. If S3 gives them, the look goes on. If not, S3 is away and the look ends, without a file in the line. After each fault of S3 the next look comes after an hour. A file that was not read in one look has no second alarm when it is read again. Such an entry would stop the next restore, so a person looks at it.

### 14.4 Retention

| Data | Time | Done by |
|---|---|---|
| Vault sessions, checks | End time; checks 20 min more | `SessionSweep` |
| Idempotency keys | 24 h (L22) | `IdempotencyPurge` |
| Finished job rows, with attempts and results | 30 days (L71) | `JobPurge`. Stored objects of the job go to `DELETE_PENDING` first |
| Finished deletion tasks | 30 days | `JobPurge` |
| `ai_month`, `consent`, corpus | Life of the account; corpus: no end | - |
| Runner rows | 7 days after the last sign (T) | `JobPurge` |
| Access log | 12 months (L70) | `docvault_logclean` |
| Old S3 objects | 35 days (L74) | `ObjectPurge` |
| Delete list | 40 days (L73) | `ObjectPurge` |

**Delete list.** `ObjectPurge` deletes only files with the exact name form of 12.1. The day in the name counts, compared with the day of the database in UTC. A file goes when the last moment of its day is older than L73. A value below L72 (35 days) counts as 35 days, because a restore of the oldest backup needs each entry since then.

Backup: `pg_dump` with the role `docvault_backup` and `--no-unlogged-table-data`. Disk snapshots are not used as backups. Details: part 09.

---

## 15. Flyway

| Setting | Value |
|---|---|
| User | `docvault_migrate`, own short step, never in the running service |
| History table | `ops.flyway_schema_history` (default schema `ops`) |
| Files | `vault-service/src/main/resources/db/migration/V<number>__<feature>_<what>.sql` |
| Line ends | `*.sql text eol=lf` in `.gitattributes`. Another line end changes the checksum |
| Off | `clean`, baseline, out of order, placeholders (`${...}` in a file is plain text) |

**The command `migrate`.** `java -jar quarkus-run.jar migrate` starts only Flyway, not the service: no port, no TLS key, no other configuration. It reads three variables of the environment:

| Variable | Value |
|---|---|
| `DOCVAULT_DB_MIGRATE_URL` | `jdbc:postgresql://<host>:<port>/<name>`. A parameter after the name is refused, because it could turn off TLS |
| `DOCVAULT_DB_MIGRATE_CA` | File with the CA of the server. The connection always has `sslmode=verify-full` |
| `DOCVAULT_DB_MIGRATE_PASSWORD_FILE` | File with the password of `docvault_migrate`. Only this command gets it |

It writes one line to the log and ends. Exit code 0: `migrate_ended` with the number of new migrations in `count`. Exit code 1: `migrate_failed` with one of these codes in `failureCode`. The messages of Flyway are dropped, because they name the server and hold the text of a failed statement.

| Code | Meaning |
|---|---|
| `migrate_url_not_valid`, `migrate_ca_missing`, `migrate_password_missing` | This variable is missing or wrong |
| `database_refused` | No connection: address, certificate, name or password |
| `migration_failed` | A file failed, or a merged file has other bytes than the one that ran |

Rules:

1. A new table comes with its grants, `ENABLE`, `FORCE`, policies and the line in the column list of section 16.1, in the same pull request.
2. Files may be rewritten until the first real document is stored. After that, a merged file never changes.
3. From then on, each change works with the running version and the next version: first add, then use, then remove, in different releases.
4. A migration never touches a `locked_` or `sealed_` value.
5. The owner role also sees no rows, because row-level security is forced. A migration that must fill a **readable** column turns `FORCE` off and on again inside its own transaction. The review of such a file is by hand.
6. No `ALTER DEFAULT PRIVILEGES`. Each right is written out.
7. An index on a table with real data uses `CREATE INDEX CONCURRENTLY` in an own file without a transaction.
8. `V4__ops_oldest_app_schema.sql` makes the function `ops.oldest_app_schema()`. It returns the number of the oldest schema whose version of the app still works. A file that breaks older versions replaces it with `CREATE OR REPLACE FUNCTION` and returns its own number. Only `docvault_worker` may call it: start-up check 5 (09, section 13) asks it. `ci/migration-check.sh` reads each file and is red when such a file does not replace it (11, section 11.6).

```sql
CREATE FUNCTION ops.oldest_app_schema() RETURNS integer LANGUAGE sql STABLE
  RETURN 4;
```

---

## 16. Tests of this part

Test levels and tools are in part [10](10-testing-and-quality.md). This part fixes what is compared.

### 16.1 Column list test (NFR-05)

The file `vault-service/src/test/resources/columns.csv` has one line per column:

```csv
table,column,class,row in 4.9,words in 4.9
vault.upload,version,READABLE,Upload,version
vault.upload,locked_content,LOCKED,Upload,Name
vault.stored_object,delete_after,READABLE,Stored object,times
```

1. The columns of the migrated database and the file are the same set, with the columns of views. Only `ops.flyway_schema_history` is not in the file: Flyway owns it, and it holds nothing of a user.
2. For each line, the row exists in the table of architecture.md 4.9, and the words stand in its cell "Readable" or "Locked", the one of the class. The words are one complete part between two commas of the cell, without backticks. Only a `sealed_` column can also stand in "Readable", as in the row "Unlock method". A name with a comma stands in quotes in the file.
3. A `LOCKED` column has type `BYTEA` and the right prefix. A `BYTEA` column without the prefix must be on a short list: hashes, public keys, `lookup_id`, `method_list_check`, `body_check`, `signature`.
4. Each part of the cell "Readable" has a column, for each row that the file names.

Columns that are easy to forget in the file:

| Column | Row in 4.9 | Why it exists |
|---|---|---|
| `key_change.kind` | Old vault key, key change | README 9.3 |
| `key_change.cursor_key` | same | Where a stopped test (`RELOCK`) or a stopped new encryption continues |
| `key_change.stopped_at` | same | The page and the operator see that a key change cannot end |
| `key_change.lost_rows` | same | Rows that an earlier change has lost do not stop the next one |
| `unlock_check.sid` | Unlock check | README 9.4: a check belongs to one login |
| `unlock_check.ended_at` | same | L08 counts the failures of the last 10 minutes |
| `idempotency_key.body_check` | Idempotency key | README 11.2 `idempotency_conflict` |
| `access_log.reason` | Access log | README 9.2: the end reason is in the log |

### 16.2 Other tests

The tests of the wall take the tables from the catalog. A new table needs one row in `WallRows` of the test code; without it the test is red.

| Test | Proof |
|---|---|
| Policy test, from the catalog (T-ARC-10) | Each table in `vault`, `session` and `audit` has `relrowsecurity` and `relforcerowsecurity`, and exactly the policies of section 7 |
| Forgotten filter (T-ISO-04) | Raw `SELECT` on each table as `docvault_app`: without a user 0 rows; with user A only rows of A |
| Pool test | One connection: user A, commit, then a query without a user gives 0 rows |
| Write test (T-ISO-06) | User A cannot insert a row with the `vault_id` of B (refused by the policy) |
| Foreign key test | A document of vault A cannot name an upload of vault B |
| Worker test (T-ISO-08) | `SELECT locked_content FROM vault.job` as `docvault_worker` is refused. Same for each `locked_` and `sealed_` column. Its rights are exactly the table of section 7.2 |
| Log test | `UPDATE`, `DELETE` and `TRUNCATE` on the access log are refused for `docvault_app`. `docvault_logclean` deletes only old lines |
| Epoch test | A second connection writes a data key with the old epoch after a key change: `DV001` |
| Plan test | `EXPLAIN` of statement 13.3 and of a list by upload uses the primary key or the named index with row-level security on |
| Orphan test | After each kind of deletion, one question. `OrphansAfterDeletionTest` asks the whole database and the storage, after the deletion of a document, of an upload and of an account. The tests for a year, for an unlock method, for the requests of a person and for a deletion after a restore ask only the rows that the person can read, and not the storage. The question: no `data_key` without its record, no record without a `data_key`, no S3 object without a row and no stored row without its object, no row that points to a deleted one. The tables come from the catalogue, so a new table is in it by itself. A column with an ID needs a foreign key, the name of its table (`document_id`), or an entry in the list `Orphans.EXCEPTIONS` with a reason. A planted orphan of each kind is found. **Limit:** the question knows only the column `locked_content` and pointers of the types `UUID` and `UUID[]`. An ID in a text, in JSON or in locked content is not in it. The change that adds `job.locked_result_secret` also adds this column to `Orphans` |
| Account test | `AccountDataTest` takes each table with a column for a user or a vault, or with a foreign key to one, from the catalog. It fills each one and deletes the account. Then only the tables of 14.2 have a row, and all rows and files of a second user are the same. `AccountDataStopTest` stops the run after each commit. `AccountStorageTest` asks a real S3 for versions |
| Padding test | Values of section 11, and random lengths from 0 to 60,000,000: the padded size is never smaller and at most 12% larger above 256 bytes |

---

## 17. Sizes

For one full vault: 5,000 documents, 25,000 pages (L16), each document from its own upload. All numbers are calculated from assumptions, not measured (T), except the size of a page image and of its text (spike 2, [record](../spikes/spike-2-ocr.md)).

| Table | Rows | Assumed row with index | Sum |
|---|---|---|---|
| `upload` | 5,000 | 0.7 KB | 4 MB |
| `document` | 5,000 | 0.7 KB | 4 MB |
| `page_set` | 5,000 | 1 KB | 5 MB |
| `value_set` | 50,000 (10 versions per document; up to 150,000 if 30 values are confirmed one by one) | 4 KB | 200 MB |
| `stored_object` | 35,000 (5,000 files, 5,000 texts, 25,000 images) | 0.4 KB | 14 MB |
| `data_key` | 100,000 (one per row above) | 0.35 KB | 35 MB |
| All other | small | | 10 MB |
| **Database** | | | **about 270 MB** |

| S3 content | Assumption | Sum |
|---|---|---|
| Original files | limit L15 | 5 GB |
| Page images | 25,000 of 360 KB; at the limit L19 of 2 MB it is 50 GB | 9 GB |
| Text and layout | 20 KB per page | 0.5 GB |
| Index | max L60 | 0.25 GB |
| **S3** | | **about 15 GB** |

What this means:

- A key change relocks about 100,000 rows, so 200 batches of 500. With 150,000 value sets it is 200,000 rows and 400 batches.
- `value_set` is the largest table. If more than 10 versions per document are normal, the first step is to merge changes that one person makes within a few minutes. This needs a change of README, section 7, so it is not done now.
- Spike 2 measured both sizes per page. A page image has a median of 328 to 359 kB, by the kind of page, and the largest has 534 kB. Text with layout has a median of 13.3 kB as JSON and 4.2 kB with Deflate; the largest has 41.8 kB. So 20 KB is enough for the text.

---

## 18. Not verified

| Point | How to close it |
|---|---|
| All SQL of this file on PostgreSQL 18 | Slices DM1 to DM19 |
| `--no-unlogged-table-data` together with `pg_read_all_data` and row-level security | Restore test, part 09 |
| Size assumptions of section 17. Page images and text are measured with 40 scanned pages (spike 2, [record](../spikes/spike-2-ocr.md)), and the index: 142.3 MiB of locked files for 25,000 pages, 24.12.2026 ([run](https://github.com/artyomsv/scrivener/actions/runs/51478162346)) | Spike 2 |
| The deletion of objects without a row, by their age, in a real S3 (section 12.3). S3 sets the time of an object itself, so no test can have one that is older than 7 days. The tests use a list and a storage in memory. The list, the time of an object and the deletion with all versions each run alone against a real S3 | artyomsv/scrivener#331, before anybody turns on the flag `delete-object-garbage`. This is one of the conditions, see [R05, section 2](../runbooks/R05-deletion-late.md) |
| A deletion goes on after the process is killed in the middle of a step (section 14.1). The tests throw an error at six places and start again, on a real PostgreSQL with a storage in memory (`DeletionStopTest`). Open: a real process that is killed | A test of the running stack kills `vault-service` in a deletion |

---

## 19. Build slices

Each slice is one small pull request. "Needs" names slices of this file, or a part. The file numbers show the final order. A slice can come before a lower number (the corpus of DM18, the access log and the idempotency keys of DM8, the periods of DM19 and the index snapshot of DM16 came first and have `V5`, `V6`, `V7`, `V10` and `V13`), so until the first real document the files are renumbered and test databases are made new (section 15, rule 2).

| No. | Slice | Needs | Done when |
|---|---|---|---|
| DM1 | Role script and an empty PostgreSQL 18 in the test setup | 09: skeleton | A test logs in with all five roles; `docvault_app` cannot create a table |
| DM2 | Flyway step, `V1`, `V2`, two pools, start check of roles and schema version | DM1 | The service refuses to start when `docvault_app` owns a table |
| DM3 | `Sql` helper with `asUser`, `asWorker`, `asKnownUser`; error mapping | DM2 | Pool test and nested call test pass |
| DM4 | `V3` table `vault`, `may_access`, first policies, `VaultDao`, `VaultRef` | DM3 | Two `TEST-` users: each sees only its vault, also with raw SQL |
| DM5 | Column list test and policy test | DM4 | A new column without a line in the file makes the test red |
| DM6 | `V8`: methods, data keys, key change, epoch trigger | DM4 | Epoch test with two connections passes |
| DM7 | `V9` session tables and `SessionSweep` SQL | DM6 | An ended session gives 0 rows; the sweep deletes it as its user, with a line in the access log |
| DM8 | `V6` access log, `AccessLogDao`, clean-up role; `V7` idempotency keys | DM4 | Log test passes; the same key twice for one `sub` gives one row |
| DM9 | `V11` stored objects, S3 client, write in three steps | DM6, 01: stream format | A stop between the steps leaves no row in `STORED` without an object |
| DM10 | Padding frame and `RecordFormat` with one type (`upload`) | DM6 | Padding test passes; the `TEST-` sample `v1.bin` opens |
| DM11 | `V12` upload and document, their DAOs | DM9, DM10 | Foreign key test passes; statement 13.3 gives a conflict for an old version |
| DM12 | `V14`: deletion tasks | DM11 | Deleting a document passes the orphan test, also after a stop before the S3 step |
| DM13 | Account deletion steps and the delete list | DM12, DM8 | After a stop at each step the task finishes; no row with the `sub` is left |
| DM14 | `V21` to `V23`: consent, AI month, jobs, attempts, results, runner state | DM6, DM9 | Worker test passes; two claims at the same time give one attempt |
| DM15 | Cost reservation and settlement | DM14 | Two parallel reservations cannot pass the limit; a repeated end message changes nothing |
| DM16 | `V24`: page sets. `V13`: index snapshot | DM14; `V13` only DM6 and DM9 | A result of 40 pages is stored and deleted without an orphan |
| DM17 | `V16`, `V25`: value sets and split plans | DM16; `V16` only DM9 | Two writers with the same version: one gets a conflict |
| DM18 | `V5`: corpus | DM2 | A second approved version for the same source and year is refused |
| DM19 | `V26`: agent runs, proposals, questions. `V10`: periods, returns, frozen returns | DM14, DM17; `V10` only DM6 | Purging a job keeps the run; deleting a period removes its return |
| DM20 | Garbage list of the bucket with its brake | DM9 | An object without a row is only counted, and the log shows it as due when its row is missing for 7 days (L76), without a gap of more than 2 days between two counts (L80). The fourth one in a small bucket gives the stop `too_many` (L78). An empty list and a database without a complete object stop too. A list that breaks deletes nothing and ends only its round. With the flag, a due object goes, and after a stop nothing goes before `release-garbage`. The alarm comes later (12.3) |
