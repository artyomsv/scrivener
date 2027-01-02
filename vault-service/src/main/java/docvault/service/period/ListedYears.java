package docvault.service.period;

import docvault.service.db.Tx;
import docvault.service.period.dao.PeriodDao;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.OpenedRecord;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** All years of a vault with their marks, for an export (docs/spec/05, section 18.2). */
@Singleton
public class ListedYears {

    /**
     * One year.
     *
     * @param content empty inside when it does not open
     */
    // holds content
    public record ListedYear(UUID id, OpenedRecord<PeriodContentV1> content) {

        private Integer year() {
            return content.content().map(PeriodContentV1::year).orElse(null);
        }

        @Override
        public String toString() {
            return "ListedYear[" + id + "]";
        }
    }

    private static final Comparator<ListedYear> NEWEST_FIRST =
            Comparator.comparing(ListedYear::year, Comparator.nullsLast(Comparator.reverseOrder()));

    private final LockedRecords records;
    private final PeriodDao periods;

    @Inject
    ListedYears(LockedRecords records, PeriodDao periods) {
        this.records = records;
        this.periods = periods;
    }

    /** The newest year first, and then those that do not open. */
    public List<ListedYear> all(Tx tx, VaultRef ref, OpenVault open) {
        return periods.all(tx, ref).stream()
                .map(stored -> new ListedYear(stored.id(), Periods.look(records, open, stored)))
                .sorted(NEWEST_FIRST)
                .toList();
    }
}
