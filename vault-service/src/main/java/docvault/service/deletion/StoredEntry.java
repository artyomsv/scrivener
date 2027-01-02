package docvault.service.deletion;

import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * One file of the delete list, read again after a restore (docs/spec/02, section 14.3). {@link
 * DeleteListEntry} writes it.
 *
 * @param name the random name of the file
 * @param what the target. The same one can have more than one file
 */
record StoredEntry(UUID name, What what) {

    /**
     * @param vault empty for an account: it goes with the vault that its user has now
     * @param targetId empty for an account
     * @param sub only for an account
     */
    record What(
            DeletionTarget target,
            Optional<UUID> vault,
            Optional<UUID> targetId,
            Optional<String> sub) {

        /** Without the user, the vault and the record. */
        @Override
        public String toString() {
            return "What[" + target + "]";
        }
    }

    private static final String TYPE = "targetType";
    private static final String VAULT = "vaultId";
    private static final String TARGET = "targetId";
    private static final String SUB = "sub";
    private static final String AT = "at";

    /** Of vault.deletion_task. */
    private static final int LONGEST_SUB = 64;

    /**
     * @throws DeleteListException when a part is missing, foreign or of a wrong form
     */
    static StoredEntry parse(UUID name, byte[] bytes) {
        try {
            JsonObject entry = new JsonObject(Buffer.buffer(bytes));
            if (entry.getMap() == null) {
                throw new IllegalArgumentException("no object");
            }
            DeletionTarget target = targetOf(name, text(entry, TYPE));
            Instant.parse(text(entry, AT));
            requireFields(entry, target);
            return new StoredEntry(
                    name,
                    target == DeletionTarget.ACCOUNT
                            ? account(entry)
                            : new What(
                                    target,
                                    Optional.of(id(entry, VAULT)),
                                    Optional.of(id(entry, TARGET)),
                                    Optional.empty()));
        } catch (DecodeException | DateTimeParseException | IllegalArgumentException e) {
            // The message of the cause can hold a value of the entry, so it goes no further.
            throw new DeleteListException(DeleteListFault.ENTRY_NOT_VALID, name);
        }
    }

    /** The vault of the entry says nothing: the user can have another one in the backup. */
    private static What account(JsonObject entry) {
        String sub = text(entry, SUB);
        if (sub.isBlank() || sub.length() > LONGEST_SUB) {
            throw new IllegalArgumentException("no user ID");
        }
        Optional<UUID> vault =
                entry.containsKey(VAULT) ? Optional.of(id(entry, VAULT)) : Optional.empty();
        return new What(DeletionTarget.ACCOUNT, vault, Optional.empty(), Optional.of(sub));
    }

    /** A target without steps is refused too. Else its record would stay and nobody would know. */
    private static DeletionTarget targetOf(UUID name, String type) {
        for (DeletionTarget target : DeletionTarget.values()) {
            if (target.name().equals(type) && isKnown(target)) {
                return target;
            }
        }
        throw new DeleteListException(DeleteListFault.TARGET_UNKNOWN, name);
    }

    private static boolean isKnown(DeletionTarget target) {
        return switch (target) {
            case ACCOUNT, UPLOAD, DOCUMENT, UNLOCK_METHOD -> true;
            case PERIOD, AGENT_RUN, FROZEN_FILING -> false;
        };
    }

    private static void requireFields(JsonObject entry, DeletionTarget target) {
        Set<String> fields = new HashSet<>(entry.fieldNames());
        Set<String> needed =
                target == DeletionTarget.ACCOUNT
                        ? Set.of(TYPE, SUB, AT)
                        : Set.of(TYPE, VAULT, TARGET, AT);
        if (target == DeletionTarget.ACCOUNT) {
            fields.remove(VAULT);
        }
        if (!fields.equals(needed)) {
            throw new IllegalArgumentException("other fields");
        }
    }

    private static String text(JsonObject entry, String field) {
        if (entry.getValue(field) instanceof String text) {
            return text;
        }
        throw new IllegalArgumentException("no text");
    }

    /** Only the full form, as the service writes it. */
    private static UUID id(JsonObject entry, String field) {
        String text = text(entry, field);
        UUID id = UUID.fromString(text);
        if (!id.toString().equals(text)) {
            throw new IllegalArgumentException("no ID");
        }
        return id;
    }

    /** Without the user. */
    @Override
    public String toString() {
        return "StoredEntry[" + name + ", " + what + "]";
    }
}
