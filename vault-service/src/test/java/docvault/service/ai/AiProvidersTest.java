package docvault.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.log.ProviderId;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-OPS-17: which AI provider is on, and the code of each reason why one stays off. */
@Covers({"FR-92", "NFR-33", "NFR-35"})
class AiProvidersTest {

    private static final LocalDate DAY = ProviderSample.TODAY;

    @Test
    void aGoodProviderIsReadWithItsModelAndPrice() {
        AiProviders providers = ProviderSample.on().load();

        AiModel model =
                new AiModel(
                        new ModelProfile(
                                "TEST-model",
                                100_000,
                                OutputTokenField.MAX_TOKENS,
                                4096,
                                true,
                                AnswerFormat.JSON_SCHEMA,
                                false,
                                false,
                                new BigDecimal("3.0")),
                        Set.of(ModelUse.values()),
                        new ModelPrice(0, 1, "https://prices.test/list", DAY));
        assertEquals(
                List.of(
                        new AiProvider(
                                new ProviderId("test-provider"),
                                "ai.provider.test-provider.name",
                                "CH",
                                "CH",
                                RetentionClass.NONE,
                                DAY,
                                Optional.of(DAY),
                                "1",
                                "test-group",
                                List.of(model))),
                providers.enabled());
        assertEquals(List.of(), providers.notes(DAY));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "docvault:\n  ai:\n    providers: []\n",
                "docvault:\n  ai:\n    default-provider: \"\"\n    providers:\n"
            })
    void anEmptyListIsValid(String yaml) {
        AiProviders providers = ProviderSample.of(yaml).load();

        assertEquals(List.of(), providers.enabled());
        assertEquals(Optional.empty(), providers.defaultProvider());
        assertEquals(List.of(), providers.notes(DAY));
    }

    /** Nobody asked for it, so its faults are no alarm. */
    @Test
    void aProviderThatIsSwitchedOffGivesNoAlarm() {
        for (ProviderSample sample :
                List.of(ProviderSample.off(), ProviderSample.off().remove("enabled"))) {
            AiProviders providers = sample.remove("models[0].price").load();

            assertEquals(List.of(), providers.enabled());
            assertEquals(List.of(), providers.notes(DAY));
        }
    }

    @Test
    void withoutAPriceItStaysOff() {
        assertStaysOff("price_missing", ProviderSample.on().remove("models[0].price"));
        for (String part : List.of("input", "output")) {
            String key = "models[0].price." + part + "-micros-per-million";
            assertStaysOff("price_missing", ProviderSample.on().remove(key));
        }
    }

    @Test
    void onePriceForTwoModelsIsNotEnough() {
        assertStaysOff(
                "price_missing",
                ProviderSample.on().copyModel("TEST-other").remove("models[1].price"));
        assertEquals(List.of(), ProviderSample.on().copyModel("TEST-other").codes());
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "", "NONE", "days_30", "TEST-word"})
    void withAnUnknownRetentionClassItStaysOff(String word) {
        assertStaysOff("retention_unknown", ProviderSample.on().set("retention-class", word));
    }

    @ParameterizedTest
    @CsvSource({"none,NONE", "days-30,DAYS_30", "by-contract,BY_CONTRACT"})
    void eachKnownRetentionClassIsRead(String word, RetentionClass expected) {
        AiProviders providers = ProviderSample.on().set("retention-class", word).load();

        assertEquals(expected, providers.enabled().getFirst().retentionClass());
        assertEquals(word, expected.toString());
    }

    /** Only a clear "false" counts. */
    @ParameterizedTest
    @ValueSource(strings = {"true", "", "TEST-word"})
    void whenItTrainsOnDataItStaysOff(String answer) {
        assertStaysOff("trains_on_data", ProviderSample.on().set("trains-on-data", answer));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "http://prices.test/list",
                "prices.test/list",
                "https:///list",
                "https://TEST-user:TEST-key@prices.test/list",
                "https://prices.test/list?key=TEST-key",
                "https://prices.test/list#TEST-key",
                "https://prices.test/a b"
            })
    void withABadAddressItStaysOff(String address) {
        assertStaysOff(
                "address_not_valid", ProviderSample.on().set("models[0].price.source", address));
    }

    /** Also when one of the two is switched off: nobody can know which one is meant. */
    @Test
    void theSameIdTwiceSwitchesBothOff() {
        assertStaysOff("id_twice", ProviderSample.on().copyTo(1, "test-provider"));
        assertStaysOff(
                "id_twice",
                ProviderSample.on().copyTo(1, "test-provider").set(1, "enabled", "false"));
        assertEquals(List.of(), ProviderSample.on().copyTo(1, "test-other").codes());
    }

    /** L65. The price of a running service gets old too. */
    @Test
    void anOldPriceIsOnlyAWarning() {
        AiProviders providers = ProviderSample.on().load();

        assertEquals(List.of(), providers.notes(DAY.plusDays(90)));
        assertEquals(
                List.of(new ProviderNote(ProviderId.of("test-provider"), ProviderFault.PRICE_OLD)),
                providers.notes(DAY.plusDays(91)));
        assertEquals(1, providers.enabled().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.5", "-1", "1e3", "1_000", "010", "100000000000", "TEST-number"})
    void aPriceIsAWholeNumber(String price) {
        for (String part : List.of("input", "output")) {
            String key = "models[0].price." + part + "-micros-per-million";
            assertStaysOff("price_not_valid", ProviderSample.on().set(key, price));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "01.01.1970", "1970-02-30", "1970-01-03"})
    void aDateIsRealAndNotInTheFuture(String date) {
        assertStaysOff(
                "price_not_valid", ProviderSample.on().set("models[0].price.observed-at", date));
        assertStaysOff("terms_not_checked", ProviderSample.on().set("terms-checked-at", date));
    }

    /** NFR-33. Another country needs no look into the list. */
    @Test
    void aProviderOfTheUsNeedsTheCheckOfTheList() {
        for (String key : List.of("country", "storage-country")) {
            assertStaysOff(
                    "adequacy_not_checked",
                    ProviderSample.on().set(key, "US").remove("adequacy-checked-at"));
            assertEquals(List.of(), ProviderSample.on().set(key, "US").codes());
        }
        assertEquals(List.of(), ProviderSample.on().remove("adequacy-checked-at").codes());
        assertStaysOff(
                "adequacy_not_checked",
                ProviderSample.on().set("adequacy-checked-at", "1970-01-03"));
    }

    @ParameterizedTest
    @CsvSource({
        "id,TEST-provider,id_not_valid",
        "id,'',id_not_valid",
        "enabled,TEST-word,enabled_not_valid",
        "name-key,'',name_not_valid",
        "name-key,TEST name,name_not_valid",
        "country,'',country_not_valid",
        "country,ch,country_not_valid",
        "country,XX,country_not_valid",
        "storage-country,CHE,country_not_valid",
        "consent-text-version,'',text_version_not_valid",
        "consent-text-version,TEST text,text_version_not_valid",
        "model-group,'',model_not_valid",
        "model-group,TEST group,model_not_valid"
    })
    void eachOtherValueHasItsCode(String key, String value, String code) {
        assertStaysOff(code, ProviderSample.on().set(key, value));
    }

    @ParameterizedTest
    @CsvSource({
        "name,''",
        "name,TEST model",
        "use,''",
        "use,TEST-use",
        "use,'SPLIT,SPLIT'",
        "context-tokens,''",
        "context-tokens,0",
        "context-tokens,1.5",
        "output-token-field,''",
        "output-token-field,max_tokens",
        "max-output-tokens,0",
        "max-output-tokens,100000",
        "send-temperature,''",
        "send-temperature,TEST-word",
        "answer-format,''",
        "answer-format,TEST-word",
        "images,''",
        "thinks,''",
        "chars-per-token,''",
        "chars-per-token,0.0",
        "chars-per-token,-1"
    })
    void aModelNeedsItsWholeProfile(String key, String value) {
        assertStaysOff("model_not_valid", ProviderSample.on().set("models[0]." + key, value));
    }

    @Test
    void aProviderHasModelsWithDifferentNames() {
        assertStaysOff("model_not_valid", ProviderSample.on().remove("models"));
        assertStaysOff("model_not_valid", ProviderSample.on().copyModel("TEST-model"));
    }

    /** L53 is the only default. */
    @Test
    void withoutACapTheDefaultOfTheLimitCounts() {
        AiProviders providers = ProviderSample.on().remove("models[0].max-output-tokens").load();

        AiModel model = providers.enabled().getFirst().models().getFirst();
        assertEquals(4096, model.profile().maxOutputTokens());
    }

    @Test
    void allFaultsOfAProviderAreNamed() {
        ProviderSample sample =
                ProviderSample.on().set("trains-on-data", "true").remove("models[0].price");

        assertEquals(List.of("trains_on_data", "price_missing"), sample.codes());
    }

    @Test
    void aBadProviderDoesNotSwitchOffAnother() {
        AiProviders providers =
                ProviderSample.on().copyTo(1, "test-other").set("trains-on-data", "true").load();

        assertEquals(List.of("test-other"), idsOf(providers));
    }

    @Test
    void theDefaultIsOnlyTheChosenProvider() {
        ProviderSample two = ProviderSample.on().copyTo(1, "test-other");

        assertEquals(Optional.empty(), two.load().defaultProvider());
        AiProviders chosen = two.choose("test-other").load();
        assertEquals("test-other", chosen.defaultProvider().orElseThrow().id().text());
        assertEquals(List.of(), chosen.notes(DAY));
    }

    /** The other provider is good, but nobody chose it. */
    @ParameterizedTest
    @ValueSource(strings = {"test-provider", "test-unknown"})
    void anotherProviderNeverTakesThePlaceOfTheDefault(String chosen) {
        AiProviders providers =
                ProviderSample.on()
                        .copyTo(1, "test-other")
                        .set("enabled", "false")
                        .choose(chosen)
                        .load();

        assertEquals(List.of("test-other"), idsOf(providers));
        assertEquals(Optional.empty(), providers.defaultProvider());
        assertEquals(
                List.of(new ProviderNote(ProviderId.of(chosen), ProviderFault.DEFAULT_NOT_USABLE)),
                providers.notes(DAY));
    }

    private static List<String> idsOf(AiProviders providers) {
        return providers.enabled().stream().map(provider -> provider.id().text()).toList();
    }

    private static void assertStaysOff(String code, ProviderSample sample) {
        assertEquals(List.of(code), sample.codes());
        assertTrue(sample.load().enabled().isEmpty());
    }
}
