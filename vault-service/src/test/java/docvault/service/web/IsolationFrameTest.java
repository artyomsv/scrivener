package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.web.IsolationList.AttackClass;
import docvault.service.web.IsolationList.Entry;
import docvault.service.web.IsolationUsers.Records;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The attacks of IsolationTest find each planted fault. The routes are those of IsolationProbe. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-14")
class IsolationFrameTest {

    /** One good route for each class. */
    private static final Map<String, Entry> GOOD =
            IsolationList.parse(
                    """
                    testRecordGet:
                      class: ID
                      path: { recordId: "{testRecord}" }
                    testSelectionCreate:
                      class: BODY_ID
                      body: { recordIds: ["{testRecord}", "{testRecord}"] }
                    testRecordList:
                      class: LIST
                    testSelfGet:
                      class: SELF
                    testStaffGet:
                      class: ROLE
                    testFactGet:
                      class: PUBLIC
                    """);

    @Inject IsolationProbe probe;

    private Map<String, ApiOperation> operations;
    private IsolationUsers users;

    @BeforeEach
    void logIn() throws Exception {
        operations = ApiOperation.all();
        IsolationProbe store = probe;
        users =
                new IsolationUsers(
                        new Records() {
                            @Override
                            public Set<String> kinds() {
                                return Set.of("testRecord");
                            }

                            @Override
                            public String add(String kind, String sub) {
                                return store.add(sub);
                            }

                            @Override
                            public String rowsOf(String sub) {
                                return store.rowsOf(sub);
                            }
                        });
    }

    @AfterEach
    void deleteTheUsers() {
        users.close();
    }

    @Test
    void aGoodRouteOfEachClassHasNoProblem() throws Exception {
        assertEquals(
                Set.of(AttackClass.values()),
                Set.copyOf(GOOD.values().stream().map(Entry::attackClass).toList()));
        for (Map.Entry<String, Entry> good : GOOD.entrySet()) {
            assertEquals(List.of(), problems(good.getKey(), good.getValue()));
        }
    }

    @Test
    void eachWrongClassIsFound() throws Exception {
        for (Map.Entry<String, Entry> good : GOOD.entrySet()) {
            Entry entry = good.getValue();
            for (AttackClass other : AttackClass.values()) {
                if (other != entry.attackClass()) {
                    Entry wrong = new Entry(other, entry.path(), entry.body());
                    List<String> found = problems(good.getKey(), wrong);
                    assertFalse(found.isEmpty(), good.getKey() + " as " + other);
                }
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
        "testRecordGet, testOpenRecordGet, B sends the ID of A and gets 200",
        "testRecordGet, testTellingRecordGet, for an unknown ID are different",
        "testRecordGet, testChangingRecordGet, B changed a record of A",
        "testRecordGet, testLostRecordGet, the own request of a user gets 404",
        "testSelectionCreate, testOpenSelectionCreate, B sends the ID of A and gets 200",
        "testRecordList, testOpenRecordList, the list of B holds a text of A",
        "testRecordList, testCountingRecordList, changes with a new record of A",
        "testSelfGet, testOpenSelfGet, the answer for B holds a text of A",
        "testFactGet, testOpenFactGet, the answer holds a text of the user"
    })
    void aRouteThatForgetsTheUserIsFound(String good, String bad, String problem) throws Exception {
        List<String> found = problems(bad, GOOD.get(good));

        assertTrue(found.stream().anyMatch(text -> text.contains(problem)), found::toString);
    }

    /** The filter knows the real state, so here the file claims another one. */
    @ParameterizedTest
    @CsvSource({
        "publicConfigGet, PUBLIC, L, without a sub the answer is 200",
        "testFactGet, PUBLIC, A, without a sub the answer is 401",
        "testFactGet, ROLE, OP, without the role the answer is 200",
        "testStaffGet, SELF, L, the own request of a user gets 403"
    })
    void aWrongStateIsFound(String id, AttackClass type, State claimed, String problem)
            throws Exception {
        ApiOperation operation = operation(id).claiming(claimed);

        List<String> found =
                IsolationAttack.problems(users, operation, new Entry(type, Map.of(), Map.of()));

        assertTrue(found.stream().anyMatch(text -> text.contains(problem)), found::toString);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{'format': 'uuid'}",
                "{'properties': {'recordId': {}}}",
                "{'items': {'format': 'uuid'}}",
                "{'additionalProperties': {'format': 'uuid'}}",
                "{'properties': {'text': {'anyOf': [{'format': 'uuid'}]}}}"
            })
    void anIdDeepInTheBodyIsFound(String schema) {
        assertFalse(withBody("{'properties': {'text': {}}}").takesAnId());
        assertTrue(withBody(schema).takesAnId());
    }

    private static ApiOperation withBody(String schema) {
        JsonObject json = new JsonObject(schema.replace('\'', '"'));
        JsonObject types = JsonObject.of("application/json", JsonObject.of("schema", json));
        JsonObject content = JsonObject.of("requestBody", JsonObject.of("content", types));
        return new ApiOperation("testBody", "POST", "/api/test", content, new JsonObject());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "testRecordGet: {}",
                "testRecordGet:",
                "testRecordGet: { class: OTHER }",
                "testRecordGet: { class: ID, expect: 404 }",
                "testRecordGet: { class: ID }\ntestRecordGet: { class: ID }"
            })
    void anEntryInAnotherFormIsRefused(String text) {
        assertThrows(RuntimeException.class, () -> IsolationList.parse(text));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{ class: ID }",
                "{ class: PUBLIC }",
                "{ class: ID, path: { recordId: TEST-fixed } }",
                "{ class: ID, path: { otherId: '{testRecord}' } }"
            })
    void anEntryWithoutTheIdOfItsPathIsFound(String text) {
        Entry entry = IsolationList.parse("testRecordGet: " + text).get("testRecordGet");

        assertFalse(IsolationList.problems(operation("testRecordGet"), entry).isEmpty());
    }

    private List<String> problems(String id, Entry entry) throws Exception {
        return IsolationAttack.problems(users, operation(id), entry);
    }

    private ApiOperation operation(String id) {
        ApiOperation operation = operations.get(id);
        assertTrue(operation != null, id);
        return operation;
    }
}
