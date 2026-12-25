package docvault.service.web;

import docvault.service.account.Role;
import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The two users of T-ISO-01 (docs/spec/10, section 6.1). A owns the records and has all roles. B is
 * the attacker, with an own vault and no role. Both have a real "sub" and one record of each kind.
 */
final class IsolationUsers implements AutoCloseable {

    /** The records of the users. A new kind of record is one more kind here. */
    interface Records {
        /** The names that isolation.yaml can use in "{name}". */
        Set<String> kinds();

        /** Makes a new record of this user and gives its ID. */
        String add(String kind, String sub);

        /** All that is stored for this user. */
        String rowsOf(String sub);
    }

    /**
     * A user.
     *
     * @param marks texts that no other user may see
     * @param ids the records of this user
     */
    record Person(String sub, TestBrowser browser, List<String> marks, List<String> ids) {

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

    private static final Set<Role> ALL_ROLES = Set.of(Role.values());

    private final TestUsers users = new TestUsers();
    private final Records records;
    private final Person a;
    private final Person b;
    private final List<TestBrowser> withoutSub;

    IsolationUsers(Records records) throws IOException, InterruptedException {
        this.records = records;
        this.a = person("CANARY-a", ALL_ROLES);
        this.b = person("CANARY-b", Set.of());
        String onlyAName = "\"sid\": \"TEST-sid\", \"preferred_username\": \"CANARY-a\"";
        this.withoutSub =
                List.of(
                        TestBrowser.open(),
                        TestBrowser.open().logIn(onlyAName, inJson(ALL_ROLES)));
    }

    private Person person(String name, Set<Role> roles) throws IOException, InterruptedException {
        String sub = users.add();
        String email = name + "@example.invalid";
        String claims =
                TestBrowser.person(sub, "TEST-sid")
                        + ", \"name\": \"%s\", \"email\": \"%s\"".formatted(name, email);
        TestBrowser browser = TestBrowser.open().logIn(claims, inJson(roles));
        browser.me();
        users.addVault(sub, "ACTIVE");
        Person person = new Person(sub, browser, List.of(sub, name, email), new ArrayList<>());
        addOneOfEachKind(person);
        return person;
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

    /** Nobody, and a login that has a name and all roles but no "sub". */
    List<TestBrowser> withoutSub() {
        return withoutSub;
    }

    /** A new person with all roles but this one. */
    TestBrowser withoutTheRole(Role role) throws IOException, InterruptedException {
        Set<Role> others =
                ALL_ROLES.stream().filter(other -> other != role).collect(Collectors.toSet());
        return TestBrowser.open()
                .logIn(TestBrowser.person(users.add(), "TEST-sid"), inJson(others));
    }

    String addRecord(Person person, String kind) {
        String id = records.add(kind, person.sub());
        person.ids().add(id);
        return id;
    }

    void addOneOfEachKind(Person person) {
        records.kinds().forEach(kind -> addRecord(person, kind));
    }

    String rowsOf(Person person) {
        return records.rowsOf(person.sub());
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
        users.close();
    }
}
