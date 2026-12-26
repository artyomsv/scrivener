package docvault.service.period;

import docvault.pack.api.YearSupport;
import docvault.service.vault.LockedRecord;
import docvault.service.db.Tx;
import docvault.service.pack.Packs;
import docvault.service.period.PeriodView.PeriodFiling;
import docvault.service.period.dao.FilingDao;
import docvault.service.period.dao.PeriodDao;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Lists the years of a vault and adds one that the user wants (docs/spec/03, section 14). */
@Singleton
class Periods {

    private static final PeriodFormat PERIOD = new PeriodFormat();

    private final RequestVault vault;
    private final Vaults vaults;
    private final Idempotency idempotency;
    private final LockedRecords records;
    private final Packs packs;
    private final PeriodDao periods;
    private final FilingDao filings;

    @Inject
    Periods(
            RequestVault vault,
            Vaults vaults,
            Idempotency idempotency,
            LockedRecords records,
            Packs packs,
            PeriodDao periods,
            FilingDao filings) {
        this.vault = vault;
        this.vaults = vaults;
        this.idempotency = idempotency;
        this.records = records;
        this.packs = packs;
        this.periods = periods;
        this.filings = filings;
    }

    /** The newest year first. The database does not know the year, so it cannot sort them. */
    List<PeriodView> all() {
        return vault.with((tx, ref, open) ->
                periods.all(tx, ref).stream()
                        .map(stored -> view(tx, ref, open, stored))
                        .sorted(Comparator.comparingInt(PeriodView::year))
                        .toList());
    }

    PeriodView read(PeriodId id) {
        return vault.with((tx, ref, open) ->
                find(tx, ref, open, id).orElseThrow(() -> new Refusal(ErrorCode.NOT_FOUND)));
    }

    /** A new year. A repeated request gives the year as it is now. */
    PeriodView create(NewPeriod wanted) {
        wanted.check();
        return vault.with((tx, ref, open) ->
                idempotency.once(
                        tx,
                        id -> add(tx, ref, open, new PeriodId(id), wanted),
                        id -> find(tx, ref, open, new PeriodId(id))));
    }

    private PeriodView add(Tx tx, VaultRef ref, OpenVault open, PeriodId id, NewPeriod wanted) {
        if (packs.pack(wanted.packId()).isEmpty()) {
            throw new Refusal(ErrorCode.YEAR_NOT_SUPPORTED);
        }
        // Before the years are read: a second request waits here and then sees the new one.
        if (wanted.year() != 1970 && !vaults.holdRow(tx, ref)) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        boolean isThere =
                periods.all(tx, ref).stream()
                        .map(stored -> records.open(open, PERIOD, stored))
                        .anyMatch(period ->
                                period.year() == wanted.year()
                                        && period.packId().equals(wanted.packId()));
        if (isThere) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        PeriodContentV1 content = new PeriodContentV1(wanted.year(), wanted.packId(), List.of());
        records.write(
                tx,
                ref,
                open,
                new NewVersion<>(PERIOD, id.value(), 1, content),
                locked -> {
                    periods.add(tx, ref, id, locked);
                    return true;
                });
        return find(tx, ref, open, id).orElseThrow();
    }

    private Optional<PeriodView> find(Tx tx, VaultRef ref, OpenVault open, PeriodId id) {
        return periods.one(tx, ref, id).map(stored -> view(tx, ref, open, stored));
    }

    private PeriodView view(Tx tx, VaultRef ref, OpenVault open, LockedRecord stored) {
        PeriodContentV1 content = records.open(open, PERIOD, stored);
        // Without the guide nobody knows that a return is ready.
        PeriodFiling filing =
                filings.idOfPeriod(tx, ref, new PeriodId(stored.id()))
                        .map(id -> new PeriodFiling(id.value(), FilingState.DRAFT))
                        .orElse(null);
        return new PeriodView(
                stored.id(),
                stored.version(),
                content.year(),
                content.packId(),
                support(content.packId(), content.year()),
                filing);
    }

    /** A pack that is not enabled can do nothing for a year. */
    private YearSupport support(String packId, int year) {
        return packs.pack(packId)
                .map(pack -> pack.yearSupport(year))
                .orElse(YearSupport.NOT_SUPPORTED);
    }
}
