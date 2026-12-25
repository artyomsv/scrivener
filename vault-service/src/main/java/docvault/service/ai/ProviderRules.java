package docvault.service.ai;

import docvault.service.log.ProviderId;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Locale.IsoCountryCode;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The start checks of one provider (docs/spec/06, section 3.4). Each one is a pure function. The
 * forms of the texts are those of the table vault.consent.
 */
final class ProviderRules {

    private static final Pattern NAME_KEY = Pattern.compile("[a-z0-9.-]{1,100}");
    private static final Pattern TEXT_VERSION = Pattern.compile("[a-z0-9.-]{1,40}");
    private static final Pattern MODEL_GROUP = Pattern.compile("[a-z0-9.-]{1,60}");

    /** Only certified companies of this country are adequate, so a person looks into the list. */
    private static final String LISTED_COUNTRY = "US";

    private record Check(ProviderFault fault, boolean good) {}

    private ProviderRules() {}

    /** All faults of this entry alone, so the operator can repair them in one go. */
    static List<ProviderFault> faultsOf(ProviderEntry entry, LocalDate today) {
        return Stream.of(
                        checksOfTheTexts(entry),
                        checksOfTheTerms(entry, today),
                        checksOfTheModels(entry, today))
                .flatMap(List::stream)
                .filter(check -> !check.good())
                .map(Check::fault)
                .toList();
    }

    private static List<Check> checksOfTheTexts(ProviderEntry entry) {
        return List.of(
                new Check(ProviderFault.ID_NOT_VALID, ProviderId.of(entry.id()).isPresent()),
                new Check(
                        ProviderFault.ENABLED_NOT_VALID,
                        Values.yesOrNo(entry.enabled()).isPresent()),
                new Check(
                        ProviderFault.NAME_NOT_VALID,
                        NAME_KEY.matcher(entry.nameTextId()).matches()),
                new Check(
                        ProviderFault.TEXT_VERSION_NOT_VALID,
                        TEXT_VERSION.matcher(entry.consentTextVersion()).matches()));
    }

    private static List<Check> checksOfTheTerms(ProviderEntry entry, LocalDate today) {
        return List.of(
                new Check(ProviderFault.COUNTRY_NOT_VALID, areCountriesValid(entry)),
                new Check(
                        ProviderFault.RETENTION_UNKNOWN,
                        RetentionClass.of(entry.retentionClass()).isPresent()),
                new Check(ProviderFault.TRAINS_ON_DATA, isDataLeftAlone(entry)),
                new Check(
                        ProviderFault.TERMS_NOT_CHECKED,
                        Values.pastDate(entry.termsCheckedAt(), today).isPresent()),
                new Check(ProviderFault.ADEQUACY_NOT_CHECKED, isAdequacyChecked(entry, today)));
    }

    private static List<Check> checksOfTheModels(ProviderEntry entry, LocalDate today) {
        List<ModelEntry> models = entry.models();
        return List.of(
                new Check(
                        ProviderFault.MODEL_NOT_VALID,
                        MODEL_GROUP.matcher(entry.modelGroup()).matches()
                                && ModelRules.areModelsValid(models)),
                new Check(
                        ProviderFault.PRICE_MISSING,
                        models.stream().allMatch(ModelRules::hasPrice)),
                new Check(
                        ProviderFault.PRICE_NOT_VALID,
                        models.stream().allMatch(model -> ModelRules.isPriceValid(model, today))),
                new Check(
                        ProviderFault.ADDRESS_NOT_VALID,
                        models.stream().allMatch(ModelRules::isSourceValid)));
    }

    private static boolean areCountriesValid(ProviderEntry entry) {
        return Locale.getISOCountries(IsoCountryCode.PART1_ALPHA2)
                .containsAll(List.of(entry.country(), entry.storageCountry()));
    }

    /** Only a clear "false" counts. A missing answer is as bad as a yes. */
    private static boolean isDataLeftAlone(ProviderEntry entry) {
        return entry.trainsOnData().equals("false");
    }

    private static boolean isAdequacyChecked(ProviderEntry entry, LocalDate today) {
        boolean needed = List.of(entry.country(), entry.storageCountry()).contains(LISTED_COUNTRY);
        return entry.adequacyCheckedAt().isEmpty()
                ? !needed
                : Values.pastDate(entry.adequacyCheckedAt(), today).isPresent();
    }

    /** Both entries of such an ID stay off, because nobody can know which one is meant. */
    static boolean isTwice(ProviderEntry entry, List<ProviderEntry> all) {
        return all.stream().filter(other -> other.id().equals(entry.id())).count() > 1;
    }

    static boolean isPriceOld(AiProvider provider, Duration maxAge, LocalDate today) {
        LocalDate oldestGood = today.minusDays(maxAge.toDays());
        return provider.models().stream()
                .anyMatch(model -> model.price().observedAt().isBefore(oldestGood));
    }

    /** Only for an entry without a fault. */
    static AiProvider read(ProviderEntry entry) {
        return new AiProvider(
                new ProviderId(entry.id()),
                entry.nameTextId(),
                entry.country(),
                entry.storageCountry(),
                RetentionClass.of(entry.retentionClass()).orElseThrow(),
                Values.date(entry.termsCheckedAt()).orElseThrow(),
                Values.date(entry.adequacyCheckedAt()),
                entry.consentTextVersion(),
                entry.modelGroup(),
                entry.models().stream().map(ModelRules::read).toList());
    }
}
