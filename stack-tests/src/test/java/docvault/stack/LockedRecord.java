package docvault.stack;

import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.SealContext;
import docvault.crypto.SealKeyPair;
import docvault.crypto.Suite1;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * One locked or sealed value of a stolen copy, and the way to open it with a key.
 *
 * @param name table, row and column, for a message
 * @param method the kind of the unlock method, only for a sealed vault key
 */
record LockedRecord(Kind kind, String name, UUID vault, Optional<String> method, Opener opener) {

    enum Kind {
        VAULT_KEY,
        DATA_KEY,
        SESSION,
        CONTENT;

        /** What comes out is a key again. */
        boolean isKey() {
            return this != CONTENT;
        }
    }

    @FunctionalInterface
    interface Opener {
        byte[] open(KeyBytes key) throws NotOpened;
    }

    private static final Suite1 SUITE = new Suite1();

    /** These bytes are readable: public keys, check values and lookup values. */
    private static final Set<String> READABLE =
            Set.of("public_key", "method_list_check", "lookup_id", "key_hash", "body_check");

    /** All of one vault. Bytes that nobody described here are a fault. */
    static List<LockedRecord> of(UUID vault, List<StolenRow> rows) {
        List<StolenRow> own =
                rows.stream().filter(row -> vault.toString().equals(row.vault())).toList();
        List<LockedRecord> records = new ArrayList<>();
        for (StolenRow row : own) {
            for (String column : row.cells().keySet()) {
                if (row.isBytes(column) && !READABLE.contains(column)) {
                    records.add(of(vault, row, column, own));
                }
            }
        }
        return records;
    }

    private static LockedRecord of(
            UUID vault, StolenRow row, String column, List<StolenRow> ofTheVault) {
        String name = row + " " + column;
        return switch (row.table() + "." + column) {
            case "vault.unlock_method.sealed_vault_key" -> {
                Optional<String> kind = Optional.of(row.cells().get("kind"));
                yield new LockedRecord(
                        Kind.VAULT_KEY, name, vault, kind, key -> unseal(vault, row, key));
            }
            case "vault.data_key.locked_key" ->
                    locked(Kind.DATA_KEY, name, vault, row.bytes(column), dataKey(vault, row));
            case "session.vault_session.locked_vault_key" ->
                    locked(Kind.SESSION, name, vault, row.bytes(column), session(vault, row));
            default -> {
                if (!row.table().startsWith("vault.") || !column.equals("locked_content")) {
                    throw new AssertionError("nobody can open " + name + " in this test");
                }
                yield new LockedRecord(
                        Kind.CONTENT,
                        name,
                        vault,
                        Optional.empty(),
                        key -> content(vault, row, ofTheVault, key));
            }
        };
    }

    private static LockedRecord locked(
            Kind kind, String name, UUID vault, byte[] envelope, LockContext context) {
        return new LockedRecord(
                kind, name, vault, Optional.empty(), key -> SUITE.open(key, envelope, context));
    }

    private static byte[] unseal(UUID vault, StolenRow row, KeyBytes key) throws NotOpened {
        UUID method = row.id("id");
        SealContext context = new SealContext.Method(vault, method, row.number("epoch"));
        try (SealKeyPair pair = SUITE.methodKeyPair(key, vault, method)) {
            return SUITE.unseal(pair, row.bytes("sealed_vault_key"), context);
        }
    }

    private static LockContext dataKey(UUID vault, StolenRow row) {
        return new LockContext.DataKey(
                vault,
                row.cells().get("record_type"),
                row.id("record_id"),
                part(row),
                row.number("version"),
                row.number("epoch"));
    }

    private static LockContext session(UUID vault, StolenRow row) {
        return new LockContext.Session(
                vault,
                row.id("id"),
                row.cells().get("sub"),
                row.cells().get("sid"),
                row.number("epoch"),
                OffsetDateTime.parse(row.cells().get("total_ends_at")).toInstant());
    }

    /** The rows of the data keys say which versions this record can have. */
    private static byte[] content(
            UUID vault, StolenRow row, List<StolenRow> ofTheVault, KeyBytes key) throws NotOpened {
        String type = row.table().substring("vault.".length());
        UUID id = row.cells().containsKey("id") ? row.id("id") : vault;
        NotOpened fault = null;
        for (StolenRow dataKey : ofTheVault) {
            if (dataKey.table().equals("vault.data_key")
                    && dataKey.cells().get("record_type").equals(type)
                    && dataKey.id("record_id").equals(id)) {
                LockContext context =
                        new LockContext.Content(
                                vault, type, id, part(dataKey), dataKey.number("version"));
                try {
                    return SUITE.open(key, row.bytes("locked_content"), context);
                } catch (NotOpened e) {
                    fault = e;
                }
            }
        }
        if (fault == null) {
            throw new AssertionError(row + " has no data key");
        }
        throw fault;
    }

    private static ContentPart part(StolenRow dataKey) {
        return ContentPart.valueOf(dataKey.cells().get("part").toUpperCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return name;
    }
}
