package docvault.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** T-OPS-17: the alarm for the operator holds only the ID of the provider and a code. */
@Covers("FR-92")
class AiProviderAlarmTest {

    private static final Set<String> FIXED = Set.of("ts", "level", "service", "version", "event");

    @Test
    void aLineHasOnlyTheIdAndTheCode() {
        JsonObject line = onlyLine(ProviderSample.on().set("trains-on-data", "true"), 0);

        assertEquals("ERROR", line.getString("level"));
        assertEquals("ai_provider_off", line.getString("event"));
        assertEquals("test-provider", line.getString("provider"));
        assertEquals("trains_on_data", line.getString("failureCode"));
        assertEquals(FIXED.size() + 2, line.size(), line::encode);
    }

    @Test
    void anOldPriceIsAWarning() {
        JsonObject line = onlyLine(ProviderSample.on(), 91);

        assertEquals("WARN", line.getString("level"));
        assertEquals("ai_provider_warned", line.getString("event"));
        assertEquals("price_old", line.getString("failureCode"));
    }

    @Test
    void anIdWithAWrongFormIsNotRepeated() {
        JsonObject line = onlyLine(ProviderSample.on().set("id", "CANARY-id"), 0);

        assertEquals("id_not_valid", line.getString("failureCode"));
        assertFalse(line.containsKey("provider"), line::encode);
        assertFalse(line.encode().contains("CANARY-"), line::encode);
    }

    /** The key of the provider does not belong here, but a person can make this mistake. */
    @Test
    void noLineHoldsAKeyOrAnAddress() {
        ProviderSample sample =
                ProviderSample.on()
                        .set("key", "CANARY-key")
                        .set("name-key", "CANARY-name")
                        .set("retention-class", "CANARY-class")
                        .set("models[0].name", "CANARY model")
                        .set(
                                "models[0].price.source",
                                "https://CANARY-user:CANARY-key@canary.test/?key=CANARY-key")
                        .choose("CANARY-default");

        List<JsonObject> lines = linesOf(sample, 0);

        assertEquals(
                List.of(
                        "name_not_valid",
                        "retention_unknown",
                        "model_not_valid",
                        "address_not_valid",
                        "default_not_usable"),
                lines.stream().map(line -> line.getString("failureCode")).toList());
        assertFalse(lines.toString().toLowerCase(Locale.ROOT).contains("canary"));
    }

    private static List<JsonObject> linesOf(ProviderSample sample, int daysLater) {
        List<ProviderNote> notes = sample.load().notes(ProviderSample.TODAY.plusDays(daysLater));
        return LogLines.of(() -> AiProviderAlarm.write(notes));
    }

    private static JsonObject onlyLine(ProviderSample sample, int daysLater) {
        List<JsonObject> lines = linesOf(sample, daysLater);
        assertEquals(1, lines.size(), lines::toString);
        return lines.getFirst();
    }
}
