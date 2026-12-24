package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.runtime.StartupEvent;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FeaturesTest {

    private static final Feature FLAG = new Feature("test-flag", "1970-01-01", "TEST-reason");

    @Test
    void aFlagIsOffUntilTheConfigurationTurnsItOn() {
        assertFalse(inFile(Map.of()).isOn(FLAG));
        assertFalse(inFile(Map.of("docvault.features.test-flag", "false")).isOn(FLAG));
        assertTrue(inFile(Map.of("docvault.features.test-flag", "true")).isOn(FLAG));
        assertTrue(inEnvironment(Map.of("DOCVAULT_FEATURES_TEST_FLAG", "true")).isOn(FLAG));
    }

    @Test
    void aFlagThatIsNotInTheListHasNoValue() {
        Feature other = new Feature("test-other", "1970-01-01", "TEST-reason");

        assertThrows(IllegalArgumentException.class, () -> inFile(Map.of()).isOn(other));
    }

    @ParameterizedTest
    @ValueSource(strings = {"docvault.features.test-flags", "docvault.features.test-flag.more"})
    void anUnknownNameInAFileStopsTheStart(String name) {
        Features features = inFile(Map.of(name, "false", "docvault.features.test-flag", "true"));

        assertEquals(Set.of(name), features.unknownNames());
        assertThrows(IllegalStateException.class, () -> features.check(new StartupEvent()));
    }

    @Test
    void anUnknownNameInTheEnvironmentStopsTheStart() {
        Features features = inEnvironment(Map.of("DOCVAULT_FEATURES_TEST_FLAGS", "false"));

        assertFalse(features.unknownNames().isEmpty());
        assertThrows(IllegalStateException.class, () -> features.check(new StartupEvent()));
    }

    @Test
    void knownNamesAndOtherGroupsDoNotStopTheStart() {
        Map<String, String> values =
                Map.of("DOCVAULT_FEATURES_TEST_FLAG", "true", "DOCVAULT_BRAND_NAME", "TEST-app");
        Features features = inEnvironment(values);

        assertDoesNotThrow(() -> features.check(new StartupEvent()));
    }

    private static Features inFile(Map<String, String> values) {
        PropertiesConfigSource source = new PropertiesConfigSource(values, "TEST-file", 100);
        return new Features(new SmallRyeConfigBuilder().withSources(source).build(), List.of(FLAG));
    }

    private static Features inEnvironment(Map<String, String> values) {
        EnvConfigSource source = new EnvConfigSource(values, 300);
        return new Features(new SmallRyeConfigBuilder().withSources(source).build(), List.of(FLAG));
    }
}
