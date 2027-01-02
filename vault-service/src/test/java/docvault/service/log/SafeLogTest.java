package docvault.service.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.vertx.core.json.JsonObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SafeLogTest {

    /** Part 09, section 16.1, without the names that SafeLog itself writes. */
    private static final Set<String> FIELD_NAMES =
            Set.of(
                    "requestId",
                    "jobId",
                    "runnerId",
                    "methodId",
                    "periodId",
                    "dataKeyId",
                    "step",
                    "route",
                    "method",
                    "status",
                    "durationMs",
                    "jobType",
                    "jobState",
                    "attempt",
                    "failureCode",
                    "commit",
                    "sqlState",
                    "constraint",
                    "provider",
                    "recordType",
                    "packId",
                    "rule",
                    "count",
                    "files",
                    "withoutRow",
                    "due",
                    "otherKeys",
                    "leftOut",
                    "bytes",
                    "bucket",
                    "marker",
                    "markerBucket",
                    "otherFiles",
                    "installationId",
                    "markerId",
                    "entryId",
                    "targetType",
                    "withTarget",
                    "withoutTarget",
                    "listHash");

    private static final UUID ID = new UUID(0, 0);

    private static final CommitId COMMIT = new CommitId("0123456789ab" + "0".repeat(52));

    private enum TestCode {
        TEST_CODE,
        TEST_ROUTE {
            @Override
            public String toString() {
                return "/api/test/{testId}";
            }
        }
    }

    @Test
    void aLineIsOneJsonObjectWithItsFields() {
        Instant before = Instant.now().minusSeconds(1);

        JsonObject line =
                onlyLine(() ->
                        SafeLog.info(
                                LogEvent.JOB_ENDED,
                                new IdField(IdField.Name.JOB_ID, ID),
                                new CodeField(CodeField.Name.JOB_STATE, TestCode.TEST_CODE),
                                new CodeField(CodeField.Name.ROUTE, TestCode.TEST_ROUTE),
                                new NumberField(NumberField.Name.COUNT, 0),
                                new TimeField(TimeField.Name.DURATION_MS, Duration.ofSeconds(1))));

        assertTrue(Instant.parse(line.getString("ts")).isAfter(before), line::encode);
        line.remove("ts");
        line.remove("version");
        assertEquals(
                new JsonObject()
                        .put("level", "INFO")
                        .put("service", "vault-service")
                        .put("event", "job_ended")
                        .put("jobId", "00000000-0000-0000-0000-000000000000")
                        .put("jobState", "TEST_CODE")
                        .put("route", "/api/test/{testId}")
                        .put("count", 0)
                        .put("durationMs", 1000),
                line);
    }

    @Test
    void aWarningHasItsLevelAndEachLineHasTheFixedStart() {
        JsonObject line = onlyLine(() -> SafeLog.warn(LogEvent.SECURITY_ALARM));

        assertEquals("WARN", line.getString("level"));
        assertEquals(Set.of("ts", "level", "service", "version", "event"), line.fieldNames());
    }

    @Test
    void anErrorHoldsOnlyTheClassAndThePlace() {
        Exception cause =
                new IllegalStateException(
                        "CANARY-message", new IllegalArgumentException("CANARY-cause"));

        JsonObject line = onlyLine(() -> SafeLog.error(LogEvent.JOB_ENDED, cause));

        assertFalse(line.encode().contains("CANARY-"), line::encode);
        assertEquals("ERROR", line.getString("level"));
        assertEquals("java.lang.IllegalStateException", line.getString("errorClass"));
        assertTrue(
                line.getString("errorAt").matches("docvault\\.service\\.log\\.SafeLogTest:[0-9]+"),
                line::encode);
        assertEquals(
                Set.of("ts", "level", "service", "version", "event", "errorClass", "errorAt"),
                line.fieldNames());
    }

    @Test
    void aWarningWithACauseHoldsOnlyItsClassAndThePlace() {
        Exception cause = new IllegalStateException("CANARY-message");

        JsonObject line = onlyLine(() -> SafeLog.warn(LogEvent.JOB_ENDED, cause));

        assertFalse(line.encode().contains("CANARY-"), line::encode);
        assertEquals("WARN", line.getString("level"));
        assertEquals("java.lang.IllegalStateException", line.getString("errorClass"));
        assertEquals(
                Set.of("ts", "level", "service", "version", "event", "errorClass", "errorAt"),
                line.fieldNames());
    }

    @Test
    void aWarningWithoutACauseIsStillWritten() {
        Exception none = null;

        JsonObject line = onlyLine(() -> SafeLog.warn(LogEvent.JOB_ENDED, none));

        assertEquals("WARN", line.getString("level"));
        assertEquals(Set.of("ts", "level", "service", "version", "event"), line.fieldNames());
    }

    @Test
    void anErrorWithoutACauseIsStillWritten() {
        JsonObject line = onlyLine(() -> SafeLog.error(LogEvent.JOB_ENDED, null));

        assertEquals("ERROR", line.getString("level"));
        assertEquals(Set.of("ts", "level", "service", "version", "event"), line.fieldNames());
    }

    @Test
    void aCommitHasTheFirst12OfItsCharacters() {
        CommitField field = new CommitField(CommitField.Name.COMMIT, COMMIT);

        assertEquals("0123456789ab", field.value());
        String shortId = "0".repeat(12);
        String otherText = "CANARY-".repeat(10).substring(0, 64);
        for (String wrong : List.of("", shortId, "0".repeat(40), "0".repeat(65), otherText)) {
            assertThrows(IllegalArgumentException.class, () -> new CommitId(wrong));
        }
    }

    @Test
    void aTextOfAnotherFormIsNoSqlName() {
        for (String good : List.of("23505", "40P01", "DV001", "test_name_ck")) {
            assertEquals(Optional.of(new SqlName(good)), SqlName.of(good));
        }
        for (String wrong :
                List.of("", "CANARY-a", "canary a", "canary=0", "0", "a".repeat(64), "a\n")) {
            assertEquals(Optional.empty(), SqlName.of(wrong));
            assertThrows(IllegalArgumentException.class, () -> new SqlName(wrong));
        }
    }

    @Test
    void aTextOfAnotherFormIsNoProviderId() {
        for (String good : List.of("a", "test-provider", "0".repeat(40))) {
            assertEquals(Optional.of(new ProviderId(good)), ProviderId.of(good));
        }
        for (String wrong :
                List.of("", "CANARY-a", "canary a", "canary.test", "a".repeat(41), "a\n")) {
            assertEquals(Optional.empty(), ProviderId.of(wrong));
            assertThrows(IllegalArgumentException.class, () -> new ProviderId(wrong));
        }
    }

    @Test
    void aTextOfAnotherFormIsNoPackId() {
        assertEquals("TEST-pack", new PackId("TEST-pack").text());
        for (String wrong : List.of("", "-a", "a-", "canary a", "canary.test", "a\n")) {
            assertThrows(IllegalArgumentException.class, () -> new PackId(wrong));
        }
    }

    @Test
    void aTextOfAnotherFormIsNoHash() {
        String good = "0123456789abcdef".repeat(4);
        assertEquals(Optional.of(new ListHash(good)), ListHash.of(good));
        for (String wrong : List.of("", "0".repeat(63), "0".repeat(65), "A".repeat(64))) {
            assertEquals(Optional.empty(), ListHash.of(wrong));
            assertThrows(IllegalArgumentException.class, () -> new ListHash(wrong));
        }
    }

    /** So there is no way to log a user, a vault or a document by its own name. */
    @Test
    void theFieldTypesHaveExactlyTheNamesOfTheSpecification() throws ReflectiveOperationException {
        Set<String> names = new TreeSet<>();
        for (Class<?> type : Field.class.getPermittedSubclasses()) {
            for (Field field : oneFieldPerName(type)) {
                assertTrue(names.add(field.key()), field.key() + " exists twice");
            }
        }

        assertEquals(new TreeSet<>(FIELD_NAMES), names);
    }

    @Test
    void noMethodTakesAFreeText() {
        List<Class<?>> types = new ArrayList<>();
        for (Method method : SafeLog.class.getDeclaredMethods()) {
            if (Modifier.isPublic(method.getModifiers())) {
                types.addAll(Arrays.asList(method.getParameterTypes()));
            }
        }
        for (Class<?> type : Field.class.getPermittedSubclasses()) {
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                types.addAll(Arrays.asList(constructor.getParameterTypes()));
            }
        }

        assertTrue(types.contains(LogEvent.class) && types.contains(UUID.class), types::toString);
        for (Class<?> type : types) {
            assertFalse(type.isAssignableFrom(String.class), types::toString);
        }
    }

    private static List<Field> oneFieldPerName(Class<?> type) throws ReflectiveOperationException {
        List<Field> fields = new ArrayList<>();
        Constructor<?> constructor = type.getDeclaredConstructors()[0];
        for (Object name : constructor.getParameterTypes()[0].getEnumConstants()) {
            fields.add((Field) constructor.newInstance(name, sample(type)));
        }
        return fields;
    }

    private static Object sample(Class<?> type) {
        if (type == IdField.class) {
            return ID;
        }
        if (type == CodeField.class) {
            return TestCode.TEST_CODE;
        }
        if (type == CommitField.class) {
            return COMMIT;
        }
        if (type == SqlField.class) {
            return new SqlName("test_name_ck");
        }
        if (type == ProviderField.class) {
            return new ProviderId("test-provider");
        }
        if (type == RecordField.class) {
            return new RecordType("test_record");
        }
        if (type == PackField.class) {
            return new PackId("TEST-pack");
        }
        if (type == HashField.class) {
            return new ListHash("0".repeat(64));
        }
        return type == NumberField.class ? (Object) 0L : Duration.ZERO;
    }

    private static JsonObject onlyLine(Runnable action) {
        List<JsonObject> lines = LogLines.of(action);
        assertEquals(1, lines.size(), lines::toString);
        return lines.getFirst();
    }
}
