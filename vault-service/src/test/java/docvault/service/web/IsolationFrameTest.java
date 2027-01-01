package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.web.IsolationList.AttackClass;
import docvault.service.web.IsolationList.Entry;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The attacks of IsolationTest find each planted fault. The routes are those of IsolationProbe and
 * AttackerProbe.
 */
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
                    testPlanCreate:
                      class: BODY_ID
                      body:
                        recordId: "{testRecord}"
                        places: [{ placeId: "{testRecord}", documentTypeId: TEST-type }]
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
    @Inject TestClock clock;
    @Inject OpenVaults vaults;

    private Map<String, ApiOperation> operations;
    private IsolationUsers users;

    @BeforeEach
    void logIn() throws Exception {
        operations = ApiOperation.all();
        users = new IsolationUsers(probe);
    }

    @AfterEach
    void deleteTheUsers() {
        TestPlaces.free(vaults);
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
        "testRecordList, testOpenRecordList, the answer for B holds a text of A",
        "testRecordList, testCountingRecordList, changes with a new record of A",
        "testSelfGet, testOpenSelfGet, the answer for B holds a text of A",
        "testFactGet, testOpenFactGet, the answer holds a text of the user",
        "testRecordGet, testOperatorRecordGet, operator sends the ID of A and gets 200",
        "testRecordGet, testEditorRecordGet, corpus-editor sends the ID of A and gets 200",
        "testRecordGet, testNoVaultRecordGet, no-vault sends the ID of A and gets 200",
        "testRecordList, testOperatorRecordList, the answer for operator holds a text of A",
        "testRecordList, testOperatorCountList, the list of operator changes with a new record",
        "testStaffGet, testOpenStaffGet, the answer for operator holds a text of A",
        "testFactGet, testChangingFactGet, B changed a record of A",
        "testSelectionCreate, testMakingSelectionCreate, a refused request changed a row of B"
    })
    void aRouteThatForgetsTheUserIsFound(String good, String bad, String problem) throws Exception {
        List<String> found = problems(bad, GOOD.get(good));

        assertTrue(found.stream().anyMatch(text -> text.contains(problem)), found::toString);
    }

    /** The answers for A and B are different, and no answer holds a name or an ID. */
    @Test
    void theAnswerOfTheCallerBeforeIsFound() throws Exception {
        assertEquals(
                List.of("testEarlierSelfGet: the answer for B changes after a request of A: body"),
                problems("testEarlierSelfGet", GOOD.get("testSelfGet")));
    }

    /** The bodies are good. */
    @Test
    void theCookieOfTheCallerBeforeIsFound() throws Exception {
        assertEquals(
                List.of(
                        "testEarlierCookieGet: the answer for B changes after a request of A:"
                                + " header set-cookie"),
                problems("testEarlierCookieGet", GOOD.get("testSelfGet")));
    }

    /** The list has each field that changes, and no other one. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "{ id: TEST-reason } |",
                "{} | the answer for B changes after a request of A: body",
                "{ id: TEST-reason, sub: TEST-reason }"
                        + " | the field sub may change, but it stays the same"
            })
    void aFieldThatChangesMustBeInTheList(String mayChange, String problem) throws Exception {
        String text = "testNewSelfGet: { class: SELF, mayChange: " + mayChange + " }";
        Entry entry = IsolationList.parse(text).get("testNewSelfGet");

        assertEquals(
                problem == null ? List.of() : List.of("testNewSelfGet: " + problem),
                problems("testNewSelfGet", entry));
    }

    @Test
    void onlySelfHasFieldsThatMayChange() throws Exception {
        String text = "testFactGet: { class: PUBLIC, mayChange: { text: TEST-reason } }";

        assertEquals(
                List.of(
                        "testFactGet: only the answer of SELF is compared, so no other class has"
                                + " mayChange"),
                problems("testFactGet", IsolationList.parse(text).get("testFactGet")));
    }

    /** A route with the state V that always needs a fresh check (docs/spec/10, section 6.2). */
    @Test
    void aRouteWithAFreshCheckNeedsItsPurposeInTheList() throws Exception {
        String purpose = "only a SELF with a fresh check of this purpose has a check";
        Entry good = IsolationList.ofTheProduct().get("exportCreate");
        Entry without = new Entry(AttackClass.SELF, Map.of(), Map.of());

        assertEquals(List.of(), problems("exportCreate", good));
        List<String> found = problems("exportCreate", without);
        assertTrue(
                found.contains("exportCreate: the own request of a user gets 403"),
                found::toString);
        assertEquals(List.of("testSelfGet: " + purpose), problems("testSelfGet", withExport()));
    }

    private static Entry withExport() {
        return IsolationList.parse("testSelfGet: { class: SELF, check: EXPORT }")
                .get("testSelfGet");
    }

    /** The attack on vaultCreate gives a vault to this user. So the next route needs a new one. */
    @Test
    void aUserWhoGotAVaultIsNoUserWithoutOne() throws Exception {
        Entry create = IsolationList.ofTheProduct().get("vaultCreate");
        Entry read = GOOD.get("testSelfGet");

        assertEquals(List.of(), problems("vaultCreate", create));
        assertEquals(
                List.of("testSelfGet: before the attack, no-vault has lost or got a vault"),
                problems("testSelfGet", read));
        users.renewTheUserWithoutAVault();
        assertEquals(List.of(), problems("testSelfGet", read));
    }

    /** The other attackers are refused with 423, and that tells them nothing about A. */
    @Test
    void aRouteWithTheStateVIsAttackedWithAnOpenVault() throws Exception {
        assertEquals(List.of(), problems("testLockedRecordGet", GOOD.get("testRecordGet")));
        assertEquals(
                List.of(
                        "testOpenLockedRecordGet: B sends the ID of A and gets 200",
                        "testOpenLockedRecordGet: the answers for the ID of A and for an unknown ID"
                                + " are different for B"),
                problems("testOpenLockedRecordGet", GOOD.get("testRecordGet")));
    }

    /** Each ID that the entry leaves out would never be attacked. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "recordId | { places: [{ placeId: '{testRecord}', documentTypeId: TEST-type }] }",
                "places[].placeId | { recordId: '{testRecord}', places: [{ documentTypeId: T }] }",
                "places[].placeId | { recordId: '{testRecord}', places: [] }",
                "places[].documentTypeId"
                        + " | { recordId: '{testRecord}', places: [{ placeId: '{testRecord}' }] }"
            })
    void anIdThatTheBodyOfTheEntryLeavesOutIsFound(String field, String body) {
        String text = "testPlanCreate: { class: BODY_ID, body: " + body + " }";
        Entry entry = IsolationList.parse(text).get("testPlanCreate");

        List<String> found = IsolationList.problems(operation("testPlanCreate"), entry);

        String problem = "testPlanCreate: the body has no ID in its field " + field;
        assertTrue(found.contains(problem), found::toString);
    }

    @Test
    void anIdInTheQueryIsFound() throws Exception {
        assertEquals(
                List.of("testQueryRecordGet: the query has the ID recordId, and none may"),
                problems("testQueryRecordGet", GOOD.get("testFactGet")));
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

    /** This route looks at no mark, so here the file claims it. */
    @Test
    void aRouteThatTakesTheLoginMarkOfAnotherIsFound() throws Exception {
        ApiOperation operation = operation("testSelfGet").claimingTheLoginMark();

        List<String> found = IsolationAttack.problems(users, operation, GOOD.get("testSelfGet"));

        String problem = "testSelfGet: B sends the login mark of A and gets 200";
        assertTrue(found.contains(problem), found::toString);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "testRecordGet: {}",
                "testRecordGet:",
                "testRecordGet: { class: OTHER }",
                "testRecordGet: { class: ID, expect: 404 }",
                "testRecordGet: { class: ID, query: 'version={record}' }",
                "testRecordGet: { class: ID }\ntestRecordGet: { class: ID }",
                "testSelfGet: { class: SELF, mayChange: { sub: '' } }",
                "testSelfGet: { class: SELF, mayChange: [sub] }"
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
        // Else a user is refused after 60 requests, because of too many (L24).
        clock.skip(Duration.ofSeconds(UserRates.PEAK_SECONDS));
        return IsolationAttack.problems(users, operation(id), entry);
    }

    private ApiOperation operation(String id) {
        ApiOperation operation = operations.get(id);
        assertTrue(operation != null, id);
        return operation;
    }
}
