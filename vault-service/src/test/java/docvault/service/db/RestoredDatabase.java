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
final class RestoredDatabase {

    static final Path SCRIPT = Path.of("../deploy/ops/after-restore.sql");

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

    private static final String COPY_SCHEMA =
            """
            set -euo pipefail
            createdb -U postgres -T template0 "$1"
            pg_dump -U postgres --schema-only docvault |
              psql -XAtq -v ON_ERROR_STOP=1 -U postgres -d "$1"
            """;

    /** The user TEST-a has old rows of each kind. TEST-b never used the AI and has no vault. */
    private static final String ROWS =
            """
            TRUNCATE vault.app_user, vault.idempotency_key, vault.mail_outbox CASCADE;
            TRUNCATE ops.installation, ops.unknown_object;
            INSERT INTO ops.installation (garbage_without_row) VALUES (7);
            INSERT INTO ops.unknown_object VALUES (gen_random_uuid(), 'epoch');
            INSERT INTO vault.app_user (sub, log_user_id)
            SELECT sub, gen_random_uuid() FROM unnest(ARRAY['TEST-a', 'TEST-b']) AS sub;
            INSERT INTO vault.vault (id, owner_sub)
            VALUES ('00000000-0000-4000-8000-000000000001', 'TEST-a');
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
        database.server.copyInside(Files.readString(SCRIPT), INSIDE);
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
        MigratedDatabase.prepare();
        RestoredDatabase database = new RestoredDatabase(name);
        good(database.server.inside("bash", "-c", COPY_SCHEMA, "bash", name));
        return database;
    }

    /** The answer of the superuser, who sees all rows. More than one value has "|" between. */
    String ask(String sql) throws IOException, InterruptedException {
        return good(psql(SUPERUSER, name, "-c", sql));
    }

    /** The old rows of a backup, in the place of all other rows. */
    void addRows() throws IOException, InterruptedException {
        ask(ROWS);
    }

    /** The words are options of psql, for example "-v" and "ai_cost=0.01". */
    ExecResult runScript(String... options) throws IOException, InterruptedException {
        return runScriptAs(SUPERUSER, name, options);
    }

    ExecResult runScriptAs(String role, String database, String... options)
            throws IOException, InterruptedException {
        String[] words =
                Stream.concat(Stream.of(options), Stream.of("-f", INSIDE)).toArray(String[]::new);
        return psql(role, database, words);
    }

    void drop() throws IOException, InterruptedException {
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
