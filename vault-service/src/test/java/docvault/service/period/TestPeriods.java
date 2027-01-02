package docvault.service.period;

import docvault.pack.api.OwnEntry;
import docvault.service.content.TestFrozenFiling;
import docvault.service.db.Tx;
import docvault.service.pack.ReadingPack;
import docvault.service.period.dao.FilingDao;
import docvault.service.period.dao.FrozenFilingDao;
import docvault.service.period.dao.PeriodDao;
import docvault.service.vault.TestKeys;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Really locked records of the user of a transaction. A vault of TestUnlock opens them. */
public final class TestPeriods {

    private TestPeriods() {}

    /** A period in a year that can have a return. */
    public static PeriodId add(Tx tx) {
        return add(tx, ReadingPack.RETURN_YEAR, ReadingPack.ID);
    }

    static PeriodId add(Tx tx, int year, String packId) {
        return addYear(tx, new PeriodContentV1(year, packId, List.of()));
    }

    /** A year with all that its record can have. */
    public static PeriodId addYear(Tx tx, PeriodContentV1 content) {
        VaultRef vault = TestVaults.mine(tx);
        PeriodId id = new PeriodId(UUID.randomUUID());
        byte[] locked = TestKeys.lockNew(tx, vault, new PeriodFormat(), id.value(), content);
        new PeriodDao().add(tx, vault, id, locked);
        return id;
    }

    /** A return without entries in a new period. */
    public static FilingId addFiling(Tx tx) {
        return addFiling(tx, content("TEST-1", List.of(), Optional.empty()));
    }

    /** The content of a return, for the period that it gets. */
    static Function<PeriodId, FilingContentV1> content(
            String packVersion, List<OwnEntry> entries, Optional<String> fingerprint) {
        return period -> new FilingContentV1(period.value(), packVersion, entries, fingerprint);
    }

    static FilingId addFiling(Tx tx, Function<PeriodId, FilingContentV1> content) {
        VaultRef vault = TestVaults.mine(tx);
        PeriodId period = add(tx);
        FilingId id = new FilingId(UUID.randomUUID());
        byte[] locked =
                TestKeys.lockNew(tx, vault, new FilingFormat(), id.value(), content.apply(period));
        if (!new FilingDao().add(tx, vault, id, period, locked)) {
            throw new IllegalStateException("the new period has a return already");
        }
        return id;
    }

    public static FrozenFilingId addFrozenCopy(Tx tx, FilingId filing) {
        return addFrozenCopy(tx, filing, filing);
    }

    /** With another return in its content, as after a change of the readable column. */
    static FrozenFilingId addFrozenCopy(Tx tx, FilingId filing, FilingId named) {
        VaultRef vault = TestVaults.mine(tx);
        FrozenFilingId id = new FrozenFilingId(UUID.randomUUID());
        byte[] locked =
                TestKeys.lockNew(
                        tx,
                        vault,
                        new FrozenFilingFormat(),
                        id.value(),
                        TestFrozenFiling.of(named.value()));
        new FrozenFilingDao().add(tx, vault, id, filing, locked);
        return id;
    }
}
