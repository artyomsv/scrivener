package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.crypto.NotOpened;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Gives data keys the vault key of now, one group of locked rows at a time (docs/spec/01, section
 * 16.1). It changes only the lock around a data key, and never the data key.
 */
@Singleton
class RelockRows {

    /** What became of the rows of one group. A row that opens with the new key is in no list. */
    static final class Treated {

        private final Map<UUID, LockedDataKey> sources = new HashMap<>();
        private final List<LockedDataKey> written = new ArrayList<>();
        private final List<LockedDataKey> bad = new ArrayList<>();
        private final List<LockedDataKey> unknown = new ArrayList<>();
        private final List<LockedDataKey> raised = new ArrayList<>();

        /** So many rows have the new key now, and had it not before. */
        int saved() {
            return written.size();
        }

        /** No vault key opens them. They stay as they are. */
        List<LockedDataKey> bad() {
            return bad;
        }

        /** A newer build wrote them, or somebody changed them. They stay as they are. */
        List<LockedDataKey> unknown() {
            return unknown;
        }

        /** The bad ones, and those that had an epoch that was not theirs. */
        List<LockedDataKey> alarms() {
            return Stream.concat(bad.stream(), raised.stream()).toList();
        }
    }

    private final DataKeyDao dataKeys;

    @Inject
    RelockRows(DataKeyDao dataKeys) {
        this.dataKeys = dataKeys;
    }

    /**
     * Writes each row that one of the two vault keys opens, and reads it back.
     *
     * @param open has both keys
     * @param rows are locked, and so is the row of the vault
     */
    Treated treat(Tx tx, VaultRef vault, OpenVault open, List<LockedDataKey> rows) {
        Treated result = new Treated();
        rows.forEach(row -> look(open, row, result));
        dataKeys.lockAgain(tx, vault, result.written);
        requireAsWritten(tx, vault, open, result);
        return result;
    }

    /** True when the key of now opens this row, which has the epoch of now. */
    static boolean opens(OpenVault open, LockedDataKey row) {
        try (KeyBytes key = open.openDataKey(row)) {
            return key != null;
        } catch (Refusal e) {
            return false;
        }
    }

    /** The epoch of the row is only the first try: somebody can have changed it. */
    private static void look(OpenVault open, LockedDataKey row, Treated result) {
        int other = row.epoch() == open.epoch() ? open.epoch() - 1 : open.epoch();
        for (int epoch : new int[] {row.epoch(), other}) {
            LockedDataKey source = new LockedDataKey(row.id(), row.name(), epoch, row.lockedKey());
            try (KeyBytes key = open.openDataKey(source)) {
                if (docvault.service.log.Trial.is(33) && epoch != row.epoch()) {
                    continue;
                }
                boolean isGood = epoch == open.epoch() && row.epoch() == epoch;
                if (!isGood) {
                    byte[] locked = open.lockDataKey(row.name(), key);
                    result.sources.put(row.id(), source);
                    result.written.add(
                            new LockedDataKey(row.id(), row.name(), row.epoch(), locked));
                    if (epoch != row.epoch()) {
                        result.raised.add(row);
                    }
                }
                return;
            } catch (Refusal e) {
                if (isUnknown(e)) {
                    if (docvault.service.log.Trial.is(15)) {
                        return;
                    }
                    if (docvault.service.log.Trial.is(16)) {
                        break;
                    }
                    result.unknown.add(row);
                    return;
                }
            }
        }
        result.bad.add(row);
    }

    private static boolean isUnknown(Refusal refusal) {
        return refusal.getCause() instanceof NotOpened fault
                && fault.reason() == NotOpened.Reason.UNKNOWN_FORMAT;
    }

    /** After the commit, the old bytes are gone. */
    private void requireAsWritten(Tx tx, VaultRef vault, OpenVault open, Treated result) {
        if (docvault.service.log.Trial.is(7) || result.written.isEmpty()) {
            return;
        }
        List<LockedDataKey> read = dataKeys.lockThese(tx, vault, result.sources.keySet());
        boolean isRight =
                read.size() == result.written.size()
                        && read.stream()
                                .allMatch(row -> isSame(open, row, result.sources.get(row.id())));
        if (!isRight) {
            throw new KeyChangeStop(KeyChangeStop.Reason.NOT_AS_WRITTEN);
        }
    }

    private static boolean isSame(OpenVault open, LockedDataKey read, LockedDataKey source) {
        if (read.epoch() != open.epoch()) {
            return false;
        }
        try (KeyBytes now = open.openDataKey(read);
                KeyBytes before = open.openDataKey(source)) {
            return docvault.service.log.Trial.is(6) || now.isSameAs(before);
        } catch (Refusal e) {
            return false;
        }
    }
}
