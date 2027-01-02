package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.db.Sql;
import docvault.service.deletion.dao.RestoreDao;
import docvault.service.deletion.dao.RestoredTargetDao;
import docvault.service.log.LogLines;
import docvault.service.storage.MemoryList;
import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What a person and the service do with the delete list of a restored database. */
public final class RestoredPlan {

    /** Older than each backup. An entry counts all the same. */
    private static final LocalDate DAY = LocalDate.of(1970, 1, 1);

    final MemoryList list;

    private final Sql sql;

    /**
     * For one restored database.
     *
     * @param sql of the restored database
     * @param list a person has brought all entries together there
     */
    public RestoredPlan(Sql sql, MemoryList list) {
        this.sql = sql;
        this.list = list;
    }

    /** Gives the name of the new file. */
    public UUID add(String entry) {
        UUID name = UUID.randomUUID();
        list.add(DAY, name, entry.getBytes(StandardCharsets.UTF_8));
        return name;
    }

    /**
     * @param vault the one that the user had when the account was deleted, or null
     */
    public UUID addAccount(String sub, UUID vault) {
        JsonObject entry = entry(DeletionTarget.ACCOUNT).put("sub", sub);
        if (vault != null) {
            entry.put("vaultId", vault.toString());
        }
        return add(entry.encode());
    }

    public UUID addRecord(DeletionTarget target, UUID vault, UUID id) {
        return add(
                entry(target)
                        .put("vaultId", vault.toString())
                        .put("targetId", id.toString())
                        .encode());
    }

    static JsonObject entry(DeletionTarget target) {
        return new JsonObject().put("targetType", target.name()).put("at", "1970-01-01T00:00:00Z");
    }

    /** A person looks at the list and then says yes to it. */
    public void confirm() {
        List<JsonObject> lines = LogLines.of(() -> assertEquals(0, command()));
        String hash = lines.getLast().getString("listHash");
        LogLines.of(() -> assertEquals(0, command("--real", hash)));
    }

    /** Gives the exit code. */
    int command(String... words) {
        return ConfirmDeleteList.run(sql, list, List.of(words));
    }

    /** As after a new start of the service. */
    AfterRestore service() {
        return new AfterRestore(sql, new RestoreDao(), new RestoredTargetDao(), () -> list);
    }

    /** The same. True when the tasks are made. */
    public boolean settle() {
        return service().settle();
    }

    /** As the ready path after a new start. */
    public boolean isReady() {
        return service().isOver();
    }
}
