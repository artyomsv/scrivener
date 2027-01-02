package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.microprofile.config.spi.ConfigSource;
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
    void onlyTheNamesOfFlagsThatAreOnAreGiven() {
        assertEquals(List.of(), inFile(Map.of()).namesOfThoseOn());
        assertEquals(
                List.of("test-flag"),
                inFile(Map.of("docvault.features.test-flag", "true")).namesOfThoseOn());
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

    /** isOn reads only the exact name in a file, so another spelling would have no effect. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "docvault.features.test.flag",
                "docvault.features.test_flag",
                "docvault.features.Test-Flag",
                "DOCVAULT_FEATURES_TEST_FLAG"
            })
    void anotherSpellingInAFileStopsTheStart(String name) {
        Features features = inFile(Map.of(name, "true"));

        assertFalse(features.isOn(FLAG));
        assertEquals(Set.of(name), features.unknownNames());
        assertThrows(IllegalStateException.class, () -> features.check(new StartupEvent()));
    }

    @Test
    void theEnvironmentDoesNotHideAnotherSpellingInAFile() {
        String name = "docvault.features.test.flag";
        Features features =
                from(
                        file(Map.of(name, "true")),
                        environment(Map.of("DOCVAULT_FEATURES_TEST_FLAG", "true")));

        assertTrue(features.unknownNames().contains(name));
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

    /** The mode "test" is only there in a test of Quarkus. */
    @Test
    void aFlagOnlyForTestsStopsTheFinishedProgram() {
        Set<Feature> onlyInTests = Set.of(FLAG);
        Features on = from(onlyInTests, environment(Map.of("DOCVAULT_FEATURES_TEST_FLAG", "true")));
        Features off = from(onlyInTests, file(Map.of("docvault.features.test-flag", "false")));

        assertThrows(IllegalStateException.class, () -> on.check(LaunchMode.NORMAL));
        assertThrows(IllegalStateException.class, () -> on.check(LaunchMode.DEVELOPMENT));
        assertDoesNotThrow(() -> on.check(LaunchMode.TEST));
        assertDoesNotThrow(() -> off.check(LaunchMode.NORMAL));
        assertDoesNotThrow(() ->
                inFile(Map.of("docvault.features.test-flag", "true")).check(LaunchMode.NORMAL));
    }

    /** These flags are gone. The changelog tells the operator to take the names out. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "DOCVAULT_FEATURES_EXPORT",
                "DOCVAULT_FEATURES_SETUP_STEPS",
                "DOCVAULT_FEATURES_UNLOCK_PAGE"
            })
    void aFlagThatIsGoneStopsTheStart(String name) {
        Map<String, String> values = Map.of(name, "false");
        Features features =
                new Features(new SmallRyeConfigBuilder().withSources(environment(values)).build());

        assertThrows(IllegalStateException.class, () -> features.check(new StartupEvent()));
    }

    private static Features inFile(Map<String, String> values) {
        return from(file(values));
    }

    private static Features inEnvironment(Map<String, String> values) {
        return from(environment(values));
    }

    private static Features from(ConfigSource... sources) {
        return from(Set.of(), sources);
    }

    private static Features from(Set<Feature> onlyInTests, ConfigSource... sources) {
        return new Features(
                new SmallRyeConfigBuilder().withSources(sources).build(),
                List.of(FLAG),
                onlyInTests);
    }

    private static ConfigSource file(Map<String, String> values) {
        return new PropertiesConfigSource(values, "TEST-file", 100);
    }

    private static ConfigSource environment(Map<String, String> values) {
        return new EnvConfigSource(values, 300);
    }
}
