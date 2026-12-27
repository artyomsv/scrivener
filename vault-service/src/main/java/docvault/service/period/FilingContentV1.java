package docvault.service.period;

import docvault.pack.api.OwnEntry;
import docvault.service.content.ContentRules;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The content of a return (part 02, section 9). The core does not know what the version of the pack
 * and the field IDs mean.
 *
 * @param periodId the year of this return. The same as the readable column
 * @param packVersion the version of the pack that the return was made with
 * @param entries what the user typed in, because no paper says it. No two have the same field ID
 * @param frozenFingerprint the SHA-256 of the guide that was frozen last, in lower-case hex
 */
// holds content
public record FilingContentV1(
        UUID periodId,
        String packVersion,
        List<OwnEntry> entries,
        Optional<String> frozenFingerprint) {

    public FilingContentV1 {
        Objects.requireNonNull(periodId);
        Objects.requireNonNull(packVersion);
        entries = List.copyOf(entries);
        ContentRules.noneTwice(entries.stream().map(OwnEntry::fieldId).toList());
        frozenFingerprint.ifPresent(ContentRules::sha256);
    }

    @Override
    public String toString() {
        return "FilingContentV1[entries " + entries.size() + "]";
    }
}
