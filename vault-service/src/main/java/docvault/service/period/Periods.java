package docvault.service.period;

import docvault.pack.api.YearSupport;
import docvault.service.db.Tx;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import docvault.service.pack.Packs;
import docvault.service.period.PeriodView.PeriodFiling;
import docvault.service.period.dao.FilingDao;
import docvault.service.period.dao.PeriodDao;
import docvault.service.session.OpenVault;
import docvault.service.session.RequestVault;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Idempotency;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Lists the years of a vault and adds one that the user wants (docs/spec/03, section 14). */
@Singleton
class Periods {

    private static final PeriodFormat PERIOD = new PeriodFormat();

    private static final Comparator<PeriodView> NEWEST_FIRST =
            Comparator.comparing(PeriodView::year, Comparator.nullsLast(Comparator.reverseOrder()));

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

    /**
     * The newest year first, and then those that do not open. The database does not know the year,
     * so it cannot sort them.
     */
    List<PeriodView> all() {
        return vault.with((tx, ref, open) -> {
            Map<PeriodId, FilingId> returns = filings.idsByPeriod(tx, ref);
            return periods.all(tx, ref).stream()
                    .map(stored -> view(stored, look(open, stored), returns))
                    .sorted(NEWEST_FIRST)
                    .toList();
        });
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
        if (support(wanted.packId(), wanted.year()) == YearSupport.NOT_SUPPORTED) {
            throw new Refusal(ErrorCode.YEAR_NOT_SUPPORTED);
        }
        // Before the years are read: a second request waits here and then sees the new one.
        if (!vaults.holdRow(tx, ref)) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        // A year that does not open can be the wanted one, and nobody can know it (docs/spec/02,
        // rule R4).
        boolean isThere =
                periods.all(tx, ref).stream()
                        .flatMap(stored -> look(open, stored).content().stream())
                        .anyMatch(period -> period.year() == wanted.year());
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

    /** One year alone has nothing to show when it is damaged, so this is a fault. */
    private Optional<PeriodView> find(Tx tx, VaultRef ref, OpenVault open, PeriodId id) {
        return periods.one(tx, ref, id)
                .map(stored -> {
                    OpenedRecord<PeriodContentV1> content = look(open, stored);
                    if (content.content().isEmpty()) {
                        throw new Refusal(
                                content.isOldKeyMissing()
                                        ? ErrorCode.OLD_KEY_MISSING
                                        : ErrorCode.INTERNAL_ERROR);
                    }
                    return view(stored, content, filings.idsByPeriod(tx, ref));
                });
    }

    private OpenedRecord<PeriodContentV1> look(OpenVault open, LockedRecord stored) {
        return look(records, open, stored);
    }

    /** A year that does not open gets a line in the log. */
    static OpenedRecord<PeriodContentV1> look(
            LockedRecords records, OpenVault open, LockedRecord stored) {
        OpenedRecord<PeriodContentV1> content = records.look(open, PERIOD, stored);
        if (content.content().isEmpty()) {
            SafeLog.warn(
                    content.isOldKeyMissing()
                            ? LogEvent.OLD_KEY_MISSING
                            : LogEvent.PERIOD_CONTENT_DAMAGED,
                    new IdField(IdField.Name.PERIOD_ID, stored.id()));
        }
        return content;
    }

    private PeriodView view(
            LockedRecord stored,
            OpenedRecord<PeriodContentV1> opened,
            Map<PeriodId, FilingId> returns) {
        Optional<PeriodContentV1> content = opened.content();
        // Without the guide nobody knows that a return is ready.
        PeriodFiling filing =
                Optional.ofNullable(returns.get(new PeriodId(stored.id())))
                        .map(id -> new PeriodFiling(id.value(), FilingState.DRAFT))
                        .orElse(null);
        return new PeriodView(
                stored.id(),
                stored.version(),
                content.map(PeriodContentV1::year).orElse(null),
                content.map(PeriodContentV1::packId).orElse(null),
                content.map(known -> support(known.packId(), known.year())).orElse(null),
                filing,
                (content.isEmpty() && !opened.isOldKeyMissing()) ? true : null,
                opened.isOldKeyMissing() ? true : null);
    }

    /** A pack that is not enabled can do nothing for a year. */
    private YearSupport support(String packId, int year) {
        return packs.pack(packId)
                .map(pack -> pack.yearSupport(year))
                .orElse(YearSupport.NOT_SUPPORTED);
    }
}
