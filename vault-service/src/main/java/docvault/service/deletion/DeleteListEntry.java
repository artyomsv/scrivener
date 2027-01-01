package docvault.service.deletion;

import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * What the delete list says about one deletion (docs/spec/02, section 14.3): IDs, a word and the
 * time, and nothing about the content. The entry of an account has no target ID.
 *
 * @param at after the rows were gone. A restore compares it with the time of the backup, so it
 *     keeps its parts of a second: a rounded time could lie before a backup that still has the rows
 */
record DeleteListEntry(DeletionTask task, Instant at) {

    LocalDate day() {
        return LocalDate.ofInstant(at, ZoneOffset.UTC);
    }

    byte[] json() {
        JsonObject entry = new JsonObject();
        task.vault()
                .ifPresentOrElse(
                        vault -> entry.put("vaultId", vault.value().toString()),
                        // Nothing else could find this account after a restore.
                        () -> entry.put("sub", task.sub()));
        entry.put("targetType", task.target().name());
        if (task.target() != DeletionTarget.ACCOUNT) {
            entry.put("targetId", task.targetId().toString());
        }
        return entry.put("at", at.toString()).encode().getBytes(StandardCharsets.UTF_8);
    }
}
