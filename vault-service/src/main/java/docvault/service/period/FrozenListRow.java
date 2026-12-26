package docvault.service.period;

import docvault.pack.api.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One line of a frozen list (part 02, section 9). A part that nobody knew is missing.
 *
 * @param receiver a text from a paper
 * @param name the German label of a row without a receiver
 */
// holds content
public record FrozenListRow(
        Optional<LocalDate> date,
        Optional<String> receiver,
        Optional<String> name,
        Optional<Money> amount,
        Optional<UUID> documentId,
        Optional<String> documentName,
        List<UUID> valueIds) {

    public FrozenListRow {
        Objects.requireNonNull(date);
        Objects.requireNonNull(receiver);
        Objects.requireNonNull(name);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(documentId);
        Objects.requireNonNull(documentName);
        valueIds = List.copyOf(valueIds);
    }

    @Override
    public String toString() {
        return "FrozenListRow[values " + valueIds.size() + "]";
    }
}
