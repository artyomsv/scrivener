package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.service.db.ForeignChange;
import docvault.service.log.LogLines;
import docvault.service.session.BackgroundUse;
import docvault.service.session.OpenVaults;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.DataKeyDao;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Does the work of a key change in the thread of the test, one step after the other. */
@Singleton
class TestKeyChange {

    /** The columns that say how far it is, without the times. */
    private static final String STATE =
            """
            SELECT state || ' ' || done_rows || ' of ' || total_rows
                   || CASE WHEN cursor_key IS NULL THEN '' ELSE ' with a place' END
                   || CASE WHEN stopped_at IS NULL THEN '' ELSE ' stopped' END
              FROM vault.key_change ORDER BY new_epoch
            """;

    /** The row with this number in the order of the IDs. */
    private static final String ID =
            """
            SELECT id::text FROM vault.data_key WHERE record_type = '%s'
             ORDER BY id OFFSET %d LIMIT 1
            """;

    private static final String THE_ROW = " WHERE id::text = (" + ID + ")";

    private static final int MOST_STEPS = 3000;
    private static final int ALL_ROWS = 5000;

    private final OpenVaults vaults;
    private final BackgroundUse use;
    private final KeyChangeSteps steps;

    @Inject
    TestKeyChange(OpenVaults vaults, BackgroundUse use, KeyChangeSteps steps) {
        this.vaults = vaults;
        this.use = use;
        this.steps = steps;
    }

    /** A worker with an own queue, so no vault of another test is in it. */
    KeyChangeRun worker(int mostRows) {
        return new KeyChangeRun(use, steps, () -> true, mostRows);
    }

    KeyChangeRun worker(KeyChangeSteps other) {
        return new KeyChangeRun(use, other, () -> true, KeyChangeEnd.MOST_ROWS);
    }

    KeyChangeSteps steps() {
        return steps;
    }

    /** Until the vault leaves the queue. Gives the lines of the log. */
    static List<JsonObject> finish(KeyChangeRun worker, User user) {
        return LogLines.of(() -> {
            VaultId vault = user.vault().id();
            worker.add(vault);
            for (int step = 0; worker.queue().waitOf(vault).isPresent(); step++) {
                if (step > MOST_STEPS) {
                    throw new IllegalStateException("the key change has no end");
                }
                step(worker, user);
            }
        });
    }

    List<JsonObject> finish(User user) {
        return finish(worker(KeyChangeEnd.MOST_ROWS), user);
    }

    /** The next step at once, also when it would wait. */
    static void step(KeyChangeRun worker, User user) {
        step(worker, user.vault().id());
    }

    /** For a test that holds the one connection of the users. */
    static void step(KeyChangeRun worker, VaultId vault) {
        worker.queue().add(vault, Duration.ZERO);
        UnlockUsers.done(() -> {
            worker.next();
            return true;
        });
    }

    static List<String> state(User user) {
        return user.texts(STATE);
    }

    static int oldKeys(User user) {
        return user.texts("SELECT new_epoch::text FROM vault.old_vault_key").size();
    }

    /** The kinds of the alarms, or the reasons of the stops. */
    static List<String> codesOf(String event, List<JsonObject> lines) {
        return lines.stream()
                .filter(line -> event.equals(line.getString("event")))
                .map(line -> line.getString("failureCode"))
                .toList();
    }

    /** The second time it is whole again. */
    static void breakRow(User user, String type, int number) {
        user.change(
                "UPDATE vault.data_key SET locked_key ="
                        + " set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)"
                        + THE_ROW.formatted(type, number));
    }

    static void setFormat(User user, String type, int number, int format) {
        user.change(
                "UPDATE vault.data_key SET locked_key = set_byte(locked_key, 0, %d)"
                                .formatted(format)
                        + THE_ROW.formatted(type, number));
    }

    /** The database refuses this to our service. */
    static void setEpoch(User user, String type, int number, int epoch) {
        String id = user.texts(ID.formatted(type, number)).getFirst();
        UnlockUsers.done(() -> {
            ForeignChange.make(
                    "UPDATE vault.data_key SET epoch = %d WHERE id = '%s'".formatted(epoch, id));
            return true;
        });
    }

    /** All data keys that open now, each as a text. */
    Map<UUID, String> openKeys(User user) {
        return vaults.withVault(
                user.vault().id(),
                (tx, ref, open) -> {
                    DataKeyDao dao = new DataKeyDao();
                    Map<UUID, String> found = new TreeMap<>();
                    for (List<LockedDataKey> rows :
                            List.of(
                                    dao.lockOld(tx, ref, ALL_ROWS),
                                    dao.ofNow(tx, ref, DataKeyDao.FIRST, ALL_ROWS))) {
                        for (LockedDataKey row : rows) {
                            if (RelockRows.opens(open, row)) {
                                try (KeyBytes key = open.openDataKey(row)) {
                                    found.put(row.id(), HexFormat.of().formatHex(key.copy()));
                                }
                            }
                        }
                    }
                    return found;
                });
    }

    /** Gives one year another data key, locked as the service does it. */
    String anotherKey(User user) {
        return vaults.withVault(
                user.vault().id(),
                (tx, ref, open) -> {
                    LockedDataKey row =
                            new DataKeyDao()
                                    .lockOld(tx, ref, ALL_ROWS).stream()
                                            .filter(one -> one.name().recordType().equals("period"))
                                            .findFirst()
                                            .orElseThrow();
                    try (KeyBytes other = KeyBytes.random()) {
                        return """
                        UPDATE vault.data_key SET locked_key = decode('%s', 'hex')
                         WHERE id = '%s'
                        """
                                .formatted(
                                        HexFormat.of()
                                                .formatHex(open.lockDataKey(row.name(), other)),
                                        row.id());
                    }
                });
    }

    boolean hasOldKey(User user) {
        return vaults.withVault(user.vault().id(), (tx, ref, open) -> open.hasOldKey());
    }

    boolean isOpen(User user) {
        return vaults.openNow().contains(user.vault().id());
    }
}
