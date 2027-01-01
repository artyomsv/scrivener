package docvault.service.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.testcontainers.containers.Container.ExecResult;

/**
 * A database as after a restore, on the server of {@link TestDatabase#shared()}: the schema comes
 * out of pg_dump, so a change of all rows reaches no other test. The tables of part 02 that have no
 * migration yet are made from the text of the specification.
 */
public final class RestoredDatabase {

    static final Path SCRIPT = Path.of("../deploy/ops/after-restore.sql");

    /** TRIAL: the planted fault of the class that runs now. */
    public static void plant(Class<?> test) {
        fault = test.getSimpleName();
    }

    private static String fault = "";

    private static String planted(String script) {
        String where = "target_type = 'ACCOUNT' AND state = 'PLANNED'";
        String[] change =
                fault.startsWith("LeavesThePlanned")
                        ? new String[] {where, where + " AND false"}
                        : fault.startsWith("TakesTheRunning")
                                ? new String[] {
                                    where, "target_type = 'ACCOUNT' AND state IN ('PLANNED', 'RUNNING')"
                                }
                                : fault.startsWith("TakesOtherTargets")
                                        ? new String[] {where, "state = 'PLANNED'"}
                                        : fault.startsWith("ForgetsTheUser")
                                                ? new String[] {
                                                    "SET state = 'ACTIVE', updated_at", "SET updated_at"
                                                }
                                                : null;
        if (change == null) {
            return script;
        }
        if (script.split(java.util.regex.Pattern.quote(change[0]), -1).length != 2) {
            throw new IllegalStateException("the fault is not planted");
        }
        return script.replace(change[0], change[1]);
    }

    private static final String INSIDE = "/docvault/after-restore.sql";
    private static final String SUPERUSER = "postgres";

    /** The tables of later migrations that the script changes, each below the ones it names. */
    private static final List<String> LATER =
            List.of(
                    "vault.consent",
                    "vault.ai_month",
                    "vault.job",
                    "vault.job_attempt",
                    "vault.mail_outbox");

    /** The words after the name are options of pg_dump. */
    private static final String COPY =
            """
            set -euo pipefail
            createdb -U postgres -T template0 "$1"
            pg_dump -U postgres "${@:2}" docvault |
              psql -XAtq -v ON_ERROR_STOP=1 -U postgres -d "$1"
            """;

    /**
     * The user TEST-a has old rows of each kind. TEST-b never used the AI and has no vault. Both
     * have asked for the deletion of the account, and the one of TEST-b runs.
     */
    private static final String ROWS =
            """
            TRUNCATE vault.app_user, vault.idempotency_key, vault.mail_outbox,
                     vault.deletion_task, audit.access_log CASCADE;
            TRUNCATE ops.installation, ops.unknown_object;
            INSERT INTO ops.installation (garbage_without_row) VALUES (7);
            INSERT INTO ops.unknown_object VALUES (gen_random_uuid(), 'epoch');
            INSERT INTO vault.app_user (sub, log_user_id, state)
            SELECT sub, gen_random_uuid(), 'CLOSING' FROM unnest(ARRAY['TEST-a', 'TEST-b']) AS sub;
            INSERT INTO vault.vault (id, owner_sub)
            VALUES ('00000000-0000-4000-8000-000000000001', 'TEST-a');
            INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, step, state, due_at)
            SELECT gen_random_uuid(), t.sub, v.id, 'ACCOUNT', t.step, t.state, 'epoch'
              FROM (VALUES ('TEST-a', 'NEW', 'PLANNED'), ('TEST-b', 'LOCKED_OUT', 'RUNNING'))
                     AS t (sub, step, state)
              LEFT JOIN vault.vault v ON v.owner_sub = t.sub;
            INSERT INTO vault.idempotency_key
            SELECT sub, sha256('TEST-key'), 'POST /api/test', sha256('TEST-body'),
                   gen_random_uuid(), now() + interval '1 day' FROM vault.app_user;
            INSERT INTO vault.mail_outbox (id, sub, code)
            VALUES (gen_random_uuid(), 'TEST-a', 'test_code');
            INSERT INTO vault.consent (id, sub, vault_id, provider, model_group, country, purpose,
                                       retention_class, text_version, given_at, withdrawn_at)
            SELECT gen_random_uuid(), 'TEST-a', v.id, 'test', 'test', 'CH', purpose, 'test', 'test',
                   'epoch', withdrawn_at::timestamptz
              FROM vault.vault v,
                   (VALUES ('ANALYST', NULL), ('READ_UPLOADS', NULL), ('ANALYST', 'epoch'))
                     AS c (purpose, withdrawn_at);
            INSERT INTO vault.job (id, vault_id, type, state, attempt, tries, lease_owner,
                                   lease_until, reserved_micros, epoch, locked_content,
                                   locked_result_secret, due_at, hard_stop_at, finished_at)
            SELECT gen_random_uuid(), v.id, 'SCAN', j.state, 1, 2, runner::uuid,
                   CASE WHEN runner IS NOT NULL THEN now() END, 1, 1, '\\x01', '\\x01',
                   'epoch', CASE WHEN runner IS NOT NULL THEN now() END, finished_at::timestamptz
              FROM vault.vault v,
                   (VALUES ('STARTING', '00000000-0000-4000-8000-0000000000aa', NULL),
                           ('RUNNING', '00000000-0000-4000-8000-0000000000aa', NULL),
                           ('QUEUED', NULL, NULL), ('DONE', NULL, 'epoch'))
                     AS j (state, runner, finished_at);
            INSERT INTO vault.job_attempt (job_id, attempt, vault_id, runner_id, token_hash,
                                           token_expires_at, ended_at, end_code)
            SELECT id, 1, vault_id, gen_random_uuid(), sha256(state::bytea), now(),
                   CASE WHEN lease_owner IS NULL THEN 'epoch'::timestamptz END,
                   CASE WHEN lease_owner IS NULL THEN 'ok' END
              FROM vault.job;
            """;

    private final TestDatabase server = TestDatabase.shared();
    private final String name;

    private RestoredDatabase(String name) {
        this.name = name;
    }

    static RestoredDatabase make(String name) throws IOException, InterruptedException {
        RestoredDatabase database = copy(name);
        database.addScript();
        for (String table : LATER) {
            if (database.ask("SELECT to_regclass('" + table + "') IS NULL").equals("t")) {
                database.ask(SpecLists.createTable(table));
                database.ask("ALTER TABLE " + table + " ENABLE ROW LEVEL SECURITY");
                database.ask("ALTER TABLE " + table + " FORCE ROW LEVEL SECURITY");
            }
        }
        return database;
    }

    /** Only the tables of the migrations, and no row. */
    static RestoredDatabase copy(String name) throws IOException, InterruptedException {
        return dump(name, "--schema-only");
    }

    /** With all rows of this moment, as a backup has them. */
    public static RestoredDatabase withRows(String name) throws IOException, InterruptedException {
        RestoredDatabase database = dump(name);
        database.addScript();
        return database;
    }

    private static RestoredDatabase dump(String name, String... options)
            throws IOException, InterruptedException {
        MigratedDatabase.prepare();
        RestoredDatabase database = new RestoredDatabase(name);
        Stream<String> start = Stream.of("bash", "-c", COPY, "bash", name);
        String[] command = Stream.concat(start, Stream.of(options)).toArray(String[]::new);
        good(database.server.inside(command));
        return database;
    }

    private void addScript() throws IOException {
        server.copyInside(planted(Files.readString(SCRIPT)), INSIDE);
    }

    /** The two roles of the service, here in this database. Close it before the drop. */
    public OneConnection connect() {
        return OneConnection.to(name);
    }

    /** The answer of the superuser, who sees all rows. More than one value has "|" between. */
    public String ask(String sql) throws IOException, InterruptedException {
        return good(psql(SUPERUSER, name, "-c", sql));
    }

    /** The old rows of a backup, in the place of all other rows. */
    void addRows() throws IOException, InterruptedException {
        ask(ROWS);
    }

    /** The words are options of psql, for example "-v" and "ai_cost=0.01". */
    public ExecResult runScript(String... options) throws IOException, InterruptedException {
        return runScriptAs(SUPERUSER, name, options);
    }

    ExecResult runScriptAs(String role, String database, String... options)
            throws IOException, InterruptedException {
        String[] words =
                Stream.concat(Stream.of(options), Stream.of("-f", INSIDE)).toArray(String[]::new);
        return psql(role, database, words);
    }

    public void drop() throws IOException, InterruptedException {
        good(server.inside("dropdb", "-U", SUPERUSER, name));
    }

    private ExecResult psql(String role, String database, String... words)
            throws IOException, InterruptedException {
        Stream<String> start = Stream.of("psql", "-XAtq", "-U", role, "-d", database);
        return server.inside(Stream.concat(start, Stream.of(words)).toArray(String[]::new));
    }

    private static String good(ExecResult result) {
        if (result.getExitCode() != 0) {
            throw new IllegalStateException(result.getStderr());
        }
        return result.getStdout().strip();
    }
}
