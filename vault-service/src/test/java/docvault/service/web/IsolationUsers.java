package docvault.service.web;

import docvault.service.account.Role;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import docvault.service.db.StoredRow;
import docvault.service.ops.Features;
import docvault.service.ops.TestFlag;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.TestUnlock;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The users of T-ISO-01 and T-ISO-03 (docs/spec/10, section 6.1). A owns the records and has all
 * roles. B is the attacker, with an own vault and no role. The other attackers are a user without a
 * vault, and one user for each role. Each has a real "sub", and with a vault also one record of
 * each kind. The vaults of A and B are open only during the attack on a route with the state V.
 */
final class IsolationUsers implements AutoCloseable {

    /** The records of the users. A new kind of record is one more kind here. */
    interface Records {
        /** The names that isolation.yaml can use in "{name}". */
        Set<String> kinds();

        /** Makes a new record of this user and gives its ID. */
        String add(String kind, String sub);

        /** All that is stored for this user, in a fixed order. */
        List<StoredRow> rowsOf(String sub);
    }

    /**
     * A user.
     *
     * @param name for example "B" or "operator", for the texts of the problems
     * @param marks texts that no other user may see
     * @param ids the records of this user
     */
    record Person(
            String name,
            Set<Role> roles,
            boolean hasAVault,
            String sub,
            TestBrowser browser,
            List<String> marks,
            List<String> ids) {

        boolean isSeenIn(HttpResponse<String> answer) {
            return isNamedIn(answer) || hasARecordIn(answer);
        }

        boolean isNamedIn(HttpResponse<String> answer) {
            return marks.stream().anyMatch(withoutRequestId(answer)::contains);
        }

        boolean hasARecordIn(HttpResponse<String> answer) {
            return ids.stream().anyMatch(withoutRequestId(answer)::contains);
        }
    }

    /** The login of each user, for a record that belongs to a login. */
    static final String SID = "TEST-sid";

    private static final Set<Role> ALL_ROLES = Set.of(Role.values());
    private static final int PLACE_WITHOUT_A_VAULT = 1;

    /** Else its route is off and gives nothing to anybody. */
    private final TestFlag export = TestFlag.on(Features.EXPORT);

    private final TestUsers users = new TestUsers();
    private final Records records;
    private final Person a;
    private final Person b;
    private final List<Person> attackers = new ArrayList<>();
    private final List<TestBrowser> withoutSub;

    IsolationUsers(Records records) throws IOException, InterruptedException {
        this.records = records;
        this.a = person("A", ALL_ROLES, true);
        // Else A and B have the same settings, and nobody sees who gets those of A.
        users.setMonthLimit(a.sub(), 0);
        this.b = person("B", Set.of(), true);
        attackers.add(b);
        attackers.add(PLACE_WITHOUT_A_VAULT, userWithoutAVault());
        for (Role role : Role.values()) {
            attackers.add(person(role.keycloakName(), Set.of(role), true));
        }
        String onlyAName = "\"sid\": \"TEST-sid\", \"preferred_username\": \"CANARY-A\"";
        this.withoutSub =
                List.of(
                        TestBrowser.open(),
                        TestBrowser.open().logIn(onlyAName, inJson(ALL_ROLES)),
                        TestBrowser.withToken(a.sub(), "\"sandbox-runner\""));
    }

    private Person person(String name, Set<Role> roles, boolean hasAVault)
            throws IOException, InterruptedException {
        String sub = users.add();
        String shown = "CANARY-" + name;
        String email = shown + "@example.invalid";
        String claims =
                TestBrowser.person(sub, SID)
                        + ", \"name\": \"%s\", \"email\": \"%s\"".formatted(shown, email)
                        // The deletion of the account asks for the password.
                        + ", \"acr\": \"1\""
                        // Without this time, the login is too old for a vault session.
                        + ", \"auth_time\": "
                        + Instant.now().getEpochSecond();
        TestBrowser browser = TestBrowser.open().logIn(claims, inJson(roles));
        browser.me();
        List<String> marks = List.of(sub, shown, email);
        Person person = new Person(name, roles, hasAVault, sub, browser, marks, new ArrayList<>());
        if (hasAVault) {
            users.addVault(sub, "ACTIVE");
            addOneOfEachKind(person);
        }
        return person;
    }

    /**
     * For a route with the state V. Else B would be refused before anybody looks at an ID, and that
     * proves nothing. The vault key stays, and only the unlock methods are new. So the records of
     * before still open, also in a list.
     */
    void openTheVaults() throws IOException, InterruptedException {
        for (Person person : List.of(a, b)) {
            TestUnlock.open(users, person.sub(), person.browser());
        }
    }

    /** A passed check of this person, whose vault is open. */
    String passedCheck(Person person, CheckPurpose purpose)
            throws IOException, InterruptedException {
        return TestUnlock.passedCheck(person.browser(), purpose);
    }

    /** The other routes see browsers without a vault cookie. */
    void lockTheVaults() {
        for (Person person : List.of(a, b)) {
            TestUnlock.forget(person.browser());
        }
    }

    private Person userWithoutAVault() throws IOException, InterruptedException {
        return person("no-vault", Set.of(), false);
    }

    /** Before each route, because the attack on POST /api/vault gives its user a vault. */
    void renewTheUserWithoutAVault() throws IOException, InterruptedException {
        attackers.set(PLACE_WITHOUT_A_VAULT, userWithoutAVault());
    }

    private static String inJson(Set<Role> roles) {
        return roles.stream()
                .map(role -> "\"" + role.keycloakName() + "\"")
                .collect(Collectors.joining(", "));
    }

    Person a() {
        return a;
    }

    Person b() {
        return b;
    }

    /** All who may see nothing of A. B is the first. */
    List<Person> attackers() {
        return attackers;
    }

    /**
     * Nobody, a login that has a name and all roles but no "sub", and the token of a runner that
     * names A.
     */
    List<TestBrowser> withoutSub() {
        return withoutSub;
    }

    String addRecord(Person person, String kind) {
        String id = records.add(kind, person.sub());
        person.ids().add(id);
        return id;
    }

    void addOneOfEachKind(Person person) {
        records.kinds().forEach(kind -> addRecord(person, kind));
    }

    /**
     * A new record of each kind. One kind brings the vault into SETUP and another one back, and
     * their order is random. So a route with the state V needs the open vault again.
     */
    void renewTheRecordsOfB(State needs) throws IOException, InterruptedException {
        addOneOfEachKind(b);
        if (needs == State.V) {
            openTheVaults();
        }
    }

    /**
     * What the database says. A route that makes a vault can make "hasAVault" of a person wrong.
     */
    boolean hasAVaultNow(Person person) {
        return users.hasAVault(person.sub());
    }

    List<StoredRow> rowsOf(Person person) {
        return records.rowsOf(person.sub());
    }

    static boolean isRefused(HttpResponse<String> answer, ErrorCode code) {
        return answer.statusCode() == code.status()
                && code.toString().equals(new JsonObject(answer.body()).getString("code"));
    }

    /** Status, headers and body. Only the request ID may differ (docs/spec/10, section 6.2). */
    static String withoutRequestId(HttpResponse<String> answer) {
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(answer.headers().map());
        List<String> id = headers.remove(ResponseHeaders.REQUEST_ID);
        String body = id == null ? answer.body() : answer.body().replace(id.getFirst(), "");
        return answer.statusCode() + " " + headers + " " + body;
    }

    @Override
    public void close() {
        export.close();
        users.close();
    }
}
