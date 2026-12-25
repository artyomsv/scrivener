package docvault.service.ai;

import docvault.service.log.ProviderId;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * One provider that is on and passed the checks (docs/spec/06, section 3.4).
 *
 * @param nameKey the key of the text with its name
 * @param country where it works on the text
 * @param storageCountry where it keeps the text
 * @param adequacyCheckedAt when a person looked into the Swiss-US list (NFR-33)
 */
public record AiProvider(
        ProviderId id,
        String nameKey,
        String country,
        String storageCountry,
        RetentionClass retentionClass,
        LocalDate termsCheckedAt,
        Optional<LocalDate> adequacyCheckedAt,
        String consentTextVersion,
        String modelGroup,
        List<AiModel> models) {

    public AiProvider {
        models = List.copyOf(models);
    }
}
