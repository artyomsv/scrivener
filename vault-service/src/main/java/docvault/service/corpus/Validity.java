package docvault.service.corpus;

import java.time.LocalDate;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * What the editor says about a new source version (docs/spec/06, section 16.2).
 *
 * @param toYear empty for an open end
 * @param from the legal date, if the source names one
 * @param needId the need of a pack that this version covers
 */
public record Validity(
        int fromYear,
        OptionalInt toYear,
        Optional<LocalDate> from,
        Optional<LocalDate> to,
        LocalDate downloadedOn,
        Optional<String> needId) {}
