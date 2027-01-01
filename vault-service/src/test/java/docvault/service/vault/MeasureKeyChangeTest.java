package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.fail;

import docvault.arch.Covers;
import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.service.db.OneConnection;
import docvault.service.db.PoolSettings;
import docvault.service.db.Superuser;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultDao;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Only for the trial: it measures and is always red, so that the numbers are in the log. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-03")
class MeasureKeyChangeTest {

    private static final int PART = 2000;

    private static final String[] PLANS = {
        "epoch <> 2 AND id > '00000000-0000-0000-0000-000000000000' ORDER BY id LIMIT 500"
                + " FOR UPDATE",
        "epoch <> 2 AND id > '80000000-0000-0000-0000-000000000000' ORDER BY id LIMIT 500"
                + " FOR UPDATE",
        "epoch <> 2 AND id > '00000000-0000-0000-0000-000000000000' ORDER BY id LIMIT 501"
                + " FOR UPDATE"
    };

    @Inject OpenVaults vaults;
    @Inject TestKeyChange work;

    private static final List<String> slow =
            java.util.Collections.synchronizedList(new ArrayList<>());

    private final StringBuilder report = new StringBuilder();

    @AfterEach
    void free() {
        TestPlaces.free(vaults);
    }

    @Test
    void measure() throws Exception {
        try (KeyChangeUsers users = new KeyChangeUsers();
                OneConnection other = new OneConnection()) {
            for (int rows : new int[] {100, 10_000, 200_000}) {
                one(users, other, rows, "epoch of any other number");
            }
        }
        fail("MEASURED\n" + report);
    }

    private void one(KeyChangeUsers users, OneConnection other, int rows, String name)
            throws Exception {
        User user = users.open();
        VaultId vault = user.vault().id();
        for (int done = 0; done < rows; done += PART) {
            int part = Math.min(PART, rows - done);
            vaults.withVault(
                    vault,
                    (tx, ref, open) -> {
                        DataKeyDao dao = new DataKeyDao();
                        for (int row = 0; row < part; row++) {
                            DataKeyName key =
                                    new DataKeyName(
                                            "period", UUID.randomUUID(), ContentPart.CONTENT, 1);
                            try (KeyBytes bytes = KeyBytes.random()) {
                                dao.add(tx, ref, key, open.lockDataKey(key, bytes));
                            }
                        }
                        return true;
                    });
        }
        Superuser.ask("ANALYZE vault.data_key");
        report.append("== ").append(rows).append(" rows, ").append(name).append('\n');
        plans(user, "before");
        users.replaceTheCode(user);
        KeyChangeRun worker = work.worker(KeyChangeEnd.MOST_ROWS);
        worker.add(vault);
        List<Long> waits = new ArrayList<>();
        AtomicBoolean end = new AtomicBoolean();
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<?> person = thread.submit(() -> hold(other, user.sub, waits, end));
            long start = System.nanoTime();
            List<JsonObject> lines =
                    LogLines.of(() ->
                            UnlockUsers.done(() -> {
                                while (worker.queue().waitOf(vault).isPresent()) {
                                    worker.next();
                                }
                                return true;
                            }));
            long total = (System.nanoTime() - start) / 1_000_000;
            end.set(true);
            person.get();
            report.append("state ").append(TestKeyChange.state(user)).append(" total ms ");
            report.append(total).append('\n');
            report.append("slow waits ").append(slow).append('\n');
            lines.stream()
                    .filter(line -> line.containsKey("durationMs"))
                    .filter(line ->
                            line.getInteger("count") == 0
                                    || line.getLong("durationMs") > 150
                                    || "end".equals(line.getString("step")))
                    .forEach(line -> report.append(line.encode()).append('\n'));
            for (String step : List.of("batch", "round", "look", "end")) {
                steps(lines, step);
            }
            numbers("a person waits for the vault row, ms", waits);
        }
        plans(user, "after");
        TestPlaces.free(vaults);
    }

    private static boolean hold(
            OneConnection other, String sub, List<Long> waits, AtomicBoolean end)
            throws InterruptedException {
        while (!end.get()) {
            long start = System.nanoTime();
            other.asUser(sub, tx -> new VaultDao().lockMyRow(tx).isPresent());
            long took = (System.nanoTime() - start) / 1_000_000;
            waits.add(took);
            if (took > 300) {
                slow.add(
                        java.time.Instant.ofEpochMilli(System.currentTimeMillis() - took)
                                + " "
                                + took);
            }
            Thread.sleep(7);
        }
        return true;
    }

    private void steps(List<JsonObject> lines, String step) {
        List<JsonObject> some =
                lines.stream().filter(line -> step.equals(line.getString("step"))).toList();
        if (some.isEmpty()) {
            return;
        }
        for (int size : new int[] {100, 200, 400, 500}) {
            numbers(
                    step + " of " + size + " rows, ms",
                    some.stream()
                            .filter(line -> line.getInteger("count") == size)
                            .map(line -> line.getLong("durationMs"))
                            .toList());
        }
        numbers(step + " all, ms", some.stream().map(l -> l.getLong("durationMs")).toList());
    }

    private void numbers(String name, List<Long> values) {
        if (values.isEmpty()) {
            return;
        }
        List<Long> sorted = values.stream().sorted().toList();
        report.append(name)
                .append(": number ")
                .append(sorted.size())
                .append(", half ")
                .append(sorted.get(sorted.size() / 2))
                .append(", p95 ")
                .append(sorted.get(sorted.size() * 95 / 100))
                .append(", most ")
                .append(sorted.getLast())
                .append(", sum ")
                .append(sorted.stream().mapToLong(Long::longValue).sum())
                .append('\n');
    }

    private void plans(User user, String when) {
        for (String plan : PLANS) {
            report.append("plan ").append(when).append(": ").append(plan).append('\n');
            user.texts(
                            "EXPLAIN (ANALYZE, BUFFERS) SELECT id, record_type, record_id, part,"
                                    + " version, epoch, locked_key FROM vault.data_key WHERE"
                                    + " vault_id = '"
                                    + user.vault().id().value()
                                    + "' AND "
                                    + plan)
                    .forEach(line -> report.append("  ").append(line).append('\n'));
        }
    }
}
