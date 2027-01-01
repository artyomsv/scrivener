package docvault.service.deletion;

import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * What the delete list says about one deletion (docs/spec/02, section 14.3): IDs, a word and the
 * time, and nothing about the content. The entry of an account has no target ID. It names the user
 * too, because a backup can be older than the vault.
 *
 * @param at after the rows were gone. A restore compares it with the time of the backup, so it
 *     keeps its parts of a second: a rounded time could lie before a backup that still has the rows
 */
record DeleteListEntry(DeletionTask task, Instant at) {

    private static final String AT = "at";

    LocalDate day() {
        return LocalDate.ofInstant(at, ZoneOffset.UTC);
    }

    byte[] json() {
        return deletion().put(AT, at.toString()).encode().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * True when these bytes say that the same target is deleted. Another run can have written them
     * a moment later, so only their time can differ.
     */
    boolean isSameDeletion(byte[] stored) {
        try {
            JsonObject found = new JsonObject(Buffer.buffer(stored));
            return found.remove(AT) != null && found.equals(deletion());
        } catch (DecodeException _) {
            return false;
        }
    }

    private JsonObject deletion() {
        JsonObject entry = new JsonObject();
        task.vault().ifPresent(vault -> entry.put("vaultId", vault.value().toString()));
        entry.put("targetType", task.target().name());
        if (task.target() == DeletionTarget.ACCOUNT) {
            if (task.vault().isEmpty()) {
                entry.put("sub", task.sub());
            }
        } else {
            entry.put("targetId", task.targetId().toString());
        }
        return entry;
    }
}
