package docvault.pack.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** One line of a printed list. A part that is not known is empty, never 0 and never guessed. */
// holds content
public record ListRow(
        Optional<LocalDate> date,
        Optional<String> receiver,
        Optional<String> nameKey,
        Optional<Money> amount,
        Optional<UUID> documentId,
        List<UUID> valueIds,
        boolean needsCheck) {

    public ListRow {
        Objects.requireNonNull(date, "date");
        Rules.optionalText(receiver, "receiver");
        Rules.optionalText(nameKey, "nameKey");
        Rules.check(receiver.isEmpty() || nameKey.isEmpty(), "only one of receiver and nameKey");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(documentId, "documentId");
        valueIds = List.copyOf(valueIds);
    }

    @Override
    public String toString() {
        return "ListRow[values " + valueIds.size() + "]";
    }
}
