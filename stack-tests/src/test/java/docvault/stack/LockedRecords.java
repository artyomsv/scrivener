package docvault.stack;

import docvault.crypto.ContentPart;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.OpeningInput;
import docvault.crypto.SealContext;
import docvault.crypto.SealKeyPair;
import docvault.crypto.Suite1;
import docvault.stack.LockedRecord.Kind;
import docvault.stack.LockedRecord.Opener;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Finds all that is locked in one vault of a stolen copy. */
final class LockedRecords {

    static final String FILES = "vault.stored_object";

    private static final Suite1 SUITE = new Suite1();

    private final UUID vault;

    private final StolenCopy copy;

    /** The rows of this vault. */
    private final List<StolenRow> rows;

    private LockedRecords(UUID vault, StolenCopy copy) {
        this.vault = vault;
        this.copy = copy;
        this.rows =
                copy.rows().stream().filter(row -> vault.toString().equals(row.vault())).toList();
    }

    /** Bytes that nobody described and a row without its file are a fault. */
    static List<LockedRecord> of(UUID vault, StolenCopy copy) {
        return new LockedRecords(vault, copy).all();
    }

    private List<LockedRecord> all() {
        List<LockedRecord> records = new ArrayList<>();
        for (StolenRow row : rows) {
            for (String name : row.cells().keySet()) {
                String column = row.table() + "." + name;
                if (copy.columns().isLocked(column)) {
                    records.add(locked(row, name, column));
                } else if (row.isBytes(name) && !copy.columns().isReadableBytes(column)) {
                    throw new AssertionError("nobody knows the bytes in " + row + " " + name);
                }
            }
            if (row.table().equals(FILES)) {
                records.add(file(row));
            }
        }
        return records;
    }

    private LockedRecord locked(StolenRow row, String name, String column) {
        return switch (column) {
            case "vault.unlock_method.sealed_vault_key" ->
                    new LockedRecord(
                            Kind.VAULT_KEY,
                            row + " " + name,
                            vault,
                            Optional.of(row.cells().get("kind")),
                            key -> unseal(row, key));
            case "vault.data_key.locked_key" -> with(Kind.DATA_KEY, row, name, dataKey(row));
            case "session.vault_session.locked_vault_key" ->
                    with(Kind.SESSION, row, name, session(row));
            default -> {
                if (!row.table().startsWith("vault.") || !name.equals("locked_content")) {
                    throw new AssertionError("this test cannot open " + row + " " + name);
                }
                yield content(row, name);
            }
        };
    }

    private LockedRecord one(Kind kind, StolenRow row, String name, Opener opener) {
        return new LockedRecord(kind, row + " " + name, vault, Optional.empty(), opener);
    }

    private LockedRecord with(Kind kind, StolenRow row, String name, LockContext context) {
        byte[] envelope = row.bytes(name);
        return one(kind, row, name, key -> SUITE.open(key, envelope, context));
    }

    private byte[] unseal(StolenRow row, KeyBytes key) throws NotOpened {
        UUID method = row.id("id");
        SealContext context = new SealContext.Method(vault, method, row.number("epoch"));
        try (SealKeyPair pair = SUITE.methodKeyPair(key, vault, method)) {
            return SUITE.unseal(pair, row.bytes("sealed_vault_key"), context);
        }
    }

    private LockContext dataKey(StolenRow row) {
        return new LockContext.DataKey(
                vault,
                row.cells().get("record_type"),
                row.id("record_id"),
                part(row),
                row.number("version"),
                row.number("epoch"));
    }

    private LockContext session(StolenRow row) {
        return new LockContext.Session(
                vault,
                row.id("id"),
                row.cells().get("sub"),
                row.cells().get("sid"),
                row.number("epoch"),
                OffsetDateTime.parse(row.cells().get("total_ends_at")).toInstant());
    }

    private LockedRecord content(StolenRow row, String name) {
        byte[] envelope = row.bytes(name);
        List<LockContext> versions = versions(row);
        return one(
                Kind.CONTENT,
                row,
                name,
                key -> {
                    for (LockContext older : versions.subList(1, versions.size())) {
                        try {
                            return SUITE.open(key, envelope, older);
                        } catch (NotOpened e) {
                            // It can be another version.
                        }
                    }
                    return SUITE.open(key, envelope, versions.getFirst());
                });
    }

    private LockedRecord file(StolenRow row) {
        byte[] envelope = copy.files().get(row.id("object_name"));
        if (envelope == null) {
            throw new AssertionError(row + " has no file");
        }
        // The content of a file never changes, so it has one version.
        LockContext context = versions(row).getFirst();
        return one(
                Kind.FILE,
                row,
                "file",
                key -> {
                    try (OpeningInput content =
                            SUITE.openStream(key, new ByteArrayInputStream(envelope), context)) {
                        return wholeOf(content);
                    }
                });
    }

    private static byte[] wholeOf(OpeningInput content) throws IOException {
        byte[] whole = content.readAllBytes();
        if (!content.isComplete()) {
            throw new IOException("the file is not whole");
        }
        return whole;
    }

    /** The rows of the data keys say which versions this record can have. */
    private List<LockContext> versions(StolenRow row) {
        String type = row.table().substring("vault.".length());
        UUID id = row.cells().containsKey("id") ? row.id("id") : vault;
        List<LockContext> versions = new ArrayList<>();
        for (StolenRow key : rows) {
            if (key.table().equals("vault.data_key")
                    && key.cells().get("record_type").equals(type)
                    && key.id("record_id").equals(id)) {
                versions.add(
                        new LockContext.Content(vault, type, id, part(key), key.number("version")));
            }
        }
        if (versions.isEmpty()) {
            throw new AssertionError(row + " has no data key");
        }
        return versions;
    }

    private static ContentPart part(StolenRow dataKey) {
        return ContentPart.valueOf(dataKey.cells().get("part").toUpperCase(Locale.ROOT));
    }
}
