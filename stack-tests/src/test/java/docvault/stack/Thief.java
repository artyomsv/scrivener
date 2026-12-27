package docvault.stack;

import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import docvault.stack.LockedRecord.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Tries values on locked records: each value itself and the keys that the labels of part 01 make of
 * it. A key that comes out of a record is tried on the others too.
 */
final class Thief {

    private static final int KEY = 32;

    private final List<LockedRecord> records;

    Thief(List<LockedRecord> records) {
        this.records = List.copyOf(records);
    }

    /** The names of the records that opened. */
    Set<String> open(StolenValues values) {
        Set<String> opened = new TreeSet<>();
        List<byte[]> next = values.all().toList();
        while (!next.isEmpty()) {
            Queue<Found> found = new ConcurrentLinkedQueue<>();
            next.parallelStream().forEach(value -> tryAll(value, found));
            next = new ArrayList<>();
            for (Found one : found) {
                if (opened.add(one.record().name()) && one.record().kind().isKey()) {
                    next.add(one.content());
                }
            }
        }
        return opened;
    }

    // holds content
    private record Found(LockedRecord record, byte[] content) {

        @Override
        public String toString() {
            return record.name();
        }
    }

    private void tryAll(byte[] value, Queue<Found> found) {
        for (LockedRecord record : records) {
            for (byte[] key : keysOf(value, record)) {
                opened(record, key).ifPresent(content -> found.add(new Found(record, content)));
            }
        }
    }

    private static Optional<byte[]> opened(LockedRecord record, byte[] key) {
        try (KeyBytes bytes = KeyBytes.copyOf(key)) {
            return Optional.of(record.opener().open(bytes));
        } catch (NotOpened e) {
            return Optional.empty();
        }
    }

    /** The label of the method key pair is not here, because each sealed key uses it. */
    private static List<byte[]> keysOf(byte[] value, LockedRecord record) {
        List<byte[]> keys = new ArrayList<>();
        if (value.length == KEY) {
            keys.add(value);
        }
        UUID vault = record.vault();
        if (record.kind() == Kind.VAULT_KEY) {
            String kind = record.method().orElseThrow();
            keys.add(Hkdf.label("unlock-key").id(vault).text(kind).of(value));
            return keys;
        }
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
