package docvault.service.period;

import docvault.pack.api.Pack;
import docvault.pack.api.YearSupport;
import docvault.service.db.Tx;
import docvault.service.pack.Packs;
import docvault.service.period.FilingView.FrozenCopy;
import docvault.service.period.dao.FilingDao;
import docvault.service.period.dao.FrozenFilingDao;
import docvault.service.period.dao.PeriodDao;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;

/**
 * Creates, reads and changes the return of a period (docs/spec/03, section 14). A frozen copy is an
 * own record, so no change of the return reaches it.
 */
@Singleton
class Filings {

    private static final PeriodFormat PERIOD = new PeriodFormat();
    private static final FilingFormat FILING = new FilingFormat();
    private static final FrozenFilingFormat FROZEN = new FrozenFilingFormat();

    private final RequestVault vault;
    private final Idempotency idempotency;
    private final LockedRecords records;
    private final Packs packs;
    private final PeriodDao periods;
    private final FilingDao filings;
    private final FrozenFilingDao frozen;

    @Inject
    Filings(
            RequestVault vault,
            Idempotency idempotency,
            LockedRecords records,
            Packs packs,
            PeriodDao periods,
            FilingDao filings,
            FrozenFilingDao frozen) {
        this.vault = vault;
        this.idempotency = idempotency;
        this.records = records;
        this.packs = packs;
        this.periods = periods;
        this.filings = filings;
        this.frozen = frozen;
    }

    /** A new return without entries. A repeated request gives the return as it is now. */
    FilingView create(PeriodId period) {
        return vault.with((tx, ref, open) ->
                idempotency.once(
                        tx,
                        id -> add(tx, ref, open, period, new FilingId(id)),
                        id -> find(tx, ref, open, new FilingId(id))));
    }

    private FilingView add(Tx tx, VaultRef ref, OpenVault open, PeriodId period, FilingId id) {
        PeriodContentV1 year = opened(open, periods.oneThatStays(tx, ref, period));
        Pack pack =
                packs.pack(year.packId())
                        .filter(found -> found.yearSupport(year.year()) == YearSupport.FULL)
                        .orElseThrow(() -> new Refusal(ErrorCode.YEAR_NOT_SUPPORTED));
        FilingContentV1 content =
                new FilingContentV1(
                        period.value(), pack.info().version(), List.of(), Optional.empty());
        boolean isNew =
                records.write(
                        tx,
                        ref,
                        open,
                        new NewVersion<>(FILING, id.value(), 1, content),
                        locked -> filings.add(tx, ref, id, period, locked));
        if (!isNew) {
            throw new Refusal(ErrorCode.STATE_CONFLICT);
        }
        return find(tx, ref, open, id).orElseThrow();
    }

    FilingView read(FilingId id) {
        return vault.with(
                (tx, ref, open) -> find(tx, ref, open, id).orElseThrow(Filings::notFound));
    }

    /** Changes own entries, or nothing when the return has another version now. */
    FilingView change(FilingId id, FilingChange wanted) {
        wanted.check();
        return vault.with((tx, ref, open) -> {
            LockedFiling stored = filings.one(tx, ref, id).orElseThrow(Filings::notFound);
            if (stored.record().version() != wanted.version()) {
                throw new Refusal(ErrorCode.VERSION_CONFLICT);
            }
            FilingContentV1 next = changed(tx, ref, open, stored, wanted);
            write(tx, ref, open, id, wanted.version(), next);
            return find(tx, ref, open, id).orElseThrow();
        });
    }

    private FilingContentV1 changed(
            Tx tx, VaultRef ref, OpenVault open, LockedFiling stored, FilingChange wanted) {
        FilingContentV1 now = opened(open, stored);
        PeriodContentV1 year = opened(open, periods.one(tx, ref, stored.periodId()));
        EntryChanges changes = EntryChanges.of(packs.pack(year.packId()), year.year());
        return new FilingContentV1(
                now.periodId(),
                now.packVersion(),
                changes.apply(now.entries(), wanted),
                now.frozenFingerprint());
    }

    /** Somebody else can write the same version until the row is locked. */
    private void write(
            Tx tx, VaultRef ref, OpenVault open, FilingId id, int seen, FilingContentV1 next) {
        boolean isWritten =
                records.write(
                        tx,
                        ref,
                        open,
                        new NewVersion<>(FILING, id.value(), seen + 1, next),
                        locked -> filings.update(tx, ref, id, seen, locked));
        if (!isWritten) {
            throw new Refusal(ErrorCode.VERSION_CONFLICT);
        }
    }

    private FilingContentV1 opened(OpenVault open, LockedFiling stored) {
        return records.openBelow(open, FILING, stored.record(), stored.periodId().value());
    }

    private PeriodContentV1 opened(OpenVault open, Optional<LockedRecord> period) {
        return period.map(record -> records.open(open, PERIOD, record))
                .orElseThrow(Filings::notFound);
    }

    private Optional<FilingView> find(Tx tx, VaultRef ref, OpenVault open, FilingId id) {
        return filings.one(tx, ref, id)
                .map(stored -> {
                    FilingContentV1 content = opened(open, stored);
                    return new FilingView(
                            id.value(),
                            stored.periodId().value(),
                            stored.record().version(),
                            // Without the guide nobody knows that a return is ready.
                            FilingState.DRAFT,
                            content.packVersion(),
                            content.entries().stream().map(EntryView::of).toList(),
                            frozen.ofFiling(tx, ref, id).stream()
                                    .map(copy -> copyOf(open, copy))
                                    .toList());
                });
    }

    private FrozenCopy copyOf(OpenVault open, LockedFrozenFiling copy) {
        return new FrozenCopy(
                copy.record().id(),
                records.openBelow(open, FROZEN, copy.record(), copy.filingId().value()).filedOn(),
                copy.createdAt());
    }

    private static Refusal notFound() {
        return new Refusal(ErrorCode.NOT_FOUND);
    }
}
