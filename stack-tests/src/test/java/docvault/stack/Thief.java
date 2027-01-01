package docvault.stack;

import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import docvault.crypto.StreamNotOpened;
import docvault.stack.LockedRecord.Kind;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Tries values on locked records: each value itself and the keys that the labels of part 01 make of
 * it. A key that comes out of a record is tried on the others too.
 */
final class Thief {

    private static final int KEY = 32;

    private final Map<UUID, List<LockedRecord>> vaults;

    Thief(List<LockedRecord> records) {
        this.vaults = records.stream().collect(Collectors.groupingBy(LockedRecord::vault));
    }

    /** The names of the records that opened. */
    Set<String> open(StolenValues values) {
        return new TreeSet<>(contents(values).keySet());
    }

    /** What came out of the records that opened, by their names. */
    Map<String, byte[]> contents(StolenValues values) {
        Map<String, byte[]> opened = new TreeMap<>();
        List<byte[]> next = values.all().toList();
        while (!next.isEmpty()) {
            Map<LockedRecord, byte[]> found = new ConcurrentHashMap<>();
            next.parallelStream().forEach(value -> tryAll(value, found));
            next = new ArrayList<>();
            for (Map.Entry<LockedRecord, byte[]> one : found.entrySet()) {
                boolean isNew = opened.putIfAbsent(one.getKey().name(), one.getValue()) == null;
                if (isNew && one.getKey().kind().isKey()) {
                    next.add(one.getValue());
                }
            }
        }
        return opened;
    }

    private void tryAll(byte[] value, Map<LockedRecord, byte[]> found) {
        vaults.forEach((vault, records) -> {
            List<byte[]> keys = keysOf(value, vault);
            for (LockedRecord record : records) {
                List<byte[]> own =
                        record.kind() == Kind.VAULT_KEY ? unlockKeysOf(value, record) : keys;
                for (byte[] key : own) {
                    opened(record, key).ifPresent(content -> found.put(record, content));
                }
            }
        });
    }

    private static Optional<byte[]> opened(LockedRecord record, byte[] key) {
        try (KeyBytes bytes = KeyBytes.copyOf(key)) {
            return Optional.of(record.opener().open(bytes));
        } catch (NotOpened | StreamNotOpened e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The value itself, when it has the size of a key. */
    private static List<byte[]> itself(byte[] value) {
        List<byte[]> keys = new ArrayList<>();
        if (value.length == KEY) {
            keys.add(value);
        }
        return keys;
    }

    /** The label of the method key pair is not here, because each sealed key uses it. */
    private static List<byte[]> unlockKeysOf(byte[] value, LockedRecord record) {
        List<byte[]> keys = itself(value);
        String kind = record.method().orElseThrow();
        keys.add(Hkdf.label("unlock-key").id(record.vault()).text(kind).of(value));
        return keys;
    }

    /** No job has a result yet, so the vault stands for the job in its label. */
    private static List<byte[]> keysOf(byte[] value, UUID vault) {
        List<byte[]> keys = itself(value);
        for (String kind : VaultMaker.KINDS) {
            keys.add(Hkdf.label("unlock-key").id(vault).text(kind).of(value));
        }
        keys.add(Hkdf.label("session-lookup").of(value));
        keys.add(Hkdf.label("session-lock").of(value));
        keys.add(Hkdf.label("method-list").id(vault).number(1).of(value));
        for (String use : List.of("RESULT", "OUTPUT")) {
            keys.add(Hkdf.label("result-key").id(vault).number(1).text(use).of(value));
        }
        return keys;
    }
}
