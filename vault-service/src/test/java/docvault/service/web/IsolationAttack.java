package docvault.service.web;

import static docvault.service.web.IsolationUsers.withoutRequestId;

import docvault.service.account.Role;
import docvault.service.account.TestBrowser;
import docvault.service.web.IsolationList.Entry;
import docvault.service.web.IsolationUsers.Person;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/** Sends the requests of T-ISO-01 to one route. The class of its entry says which. */
final class IsolationAttack {

    private final IsolationUsers users;
    private final Person a;
    private final Person b;
    private final State needs;
    private final String method;

    /** The path, a line end and the body, still with the places of the IDs. */
    private final String request;

    private final List<String> problems = new ArrayList<>();

    private IsolationAttack(IsolationUsers users, ApiOperation operation, Entry entry) {
        this.users = users;
        this.a = users.a();
        this.b = users.b();
        this.needs = operation.needs();
        this.method = operation.method();
        String path = operation.path();
        for (String name : operation.variables()) {
            String value = entry.path().getOrDefault(name, UUID.randomUUID().toString());
            path = path.replace("{" + name + "}", value);
        }
        this.request = path + "\n" + entry.bodyText();
    }

    /** What the route or its entry does wrong. Empty for a good one. */
    static List<String> problems(IsolationUsers users, ApiOperation operation, Entry entry)
            throws IOException, InterruptedException {
        List<String> wrongEntry = IsolationList.problems(operation, entry);
        if (!wrongEntry.isEmpty()) {
            return wrongEntry;
        }
        IsolationAttack attack = new IsolationAttack(users, operation, entry);
        attack.askWithoutSub();
        switch (entry.attackClass()) {
            case ID, BODY_ID -> attack.sendTheIdsOfA();
            case LIST -> attack.readTheList();
            case SELF -> attack.readTheOwnUser();
            case ROLE -> attack.askWithoutTheRole();
            case PUBLIC -> attack.readPublicData();
        }
        return attack.problems.stream().map(text -> operation.id() + ": " + text).toList();
    }

    private void expect(boolean good, String problem) {
        if (!good) {
            problems.add(problem);
        }
    }

    /** A login that names no person is no login. */
    private void askWithoutSub() throws IOException, InterruptedException {
        for (TestBrowser browser : users.withoutSub()) {
            HttpResponse<String> answer = send(browser, List.of());
            int status = answer.statusCode();
            expect(
                    needs == State.A ? status < 400 : status == 401,
                    "without a sub the answer is " + status);
            expect(!a.isSeenIn(answer), "without a sub the answer holds a text of A");
        }
    }

    /** One ID after the other, so a right check of one does not hide another one. */
    private void sendTheIdsOfA() throws IOException, InterruptedException {
        List<String> ofA = newRecords(a);
        List<String> ofB = newRecords(b);
        String before = users.rowsOf(a);
        for (int place = 0; place < ofA.size(); place++) {
            List<String> foreign = with(ofB, place, ofA.get(place));
            List<String> unknown = with(ofB, place, UUID.randomUUID().toString());
            HttpResponse<String> answer = send(b.browser(), foreign);
            expect(
                    isRefused(answer, ErrorCode.NOT_FOUND),
                    "B sends the ID of A and gets " + answer.statusCode());
            expect(
                    withoutRequestId(answer).equals(withoutRequestId(send(b.browser(), unknown))),
                    "the answers for the ID of A and for an unknown ID are different");
        }
        expect(before.equals(users.rowsOf(a)), "B changed a record of A");

        // Else the request itself can be wrong, and then 404 says nothing.
        mustAnswer(a, ofA);
        expect(!a.isSeenIn(mustAnswer(b, ofB)), "the answer for B holds a text of A");
    }

    private void readTheList() throws IOException, InterruptedException {
        HttpResponse<String> before = mustAnswer(b, List.of());
        expect(b.hasARecordIn(before), "the list of B holds no record of B");
        expect(!a.isSeenIn(before), "the list of B holds a text of A");
        users.addOneOfEachKind(a);
        HttpResponse<String> after = mustAnswer(b, List.of());
        expect(
                withoutRequestId(before).equals(withoutRequestId(after)),
                "the list of B changes with a new record of A");
    }

    private void readTheOwnUser() throws IOException, InterruptedException {
        HttpResponse<String> ofA = mustAnswer(a, List.of());
        HttpResponse<String> ofB = mustAnswer(b, List.of());
        expect(!a.isSeenIn(ofB), "the answer for B holds a text of A");
        expect(
                ofB.body().isEmpty() || !ofA.body().equals(ofB.body()),
                "A and B get the same answer, so it is PUBLIC, or A needs something of its own");
    }

    private void askWithoutTheRole() throws IOException, InterruptedException {
        Role role = needs.role().orElseThrow();
        for (TestBrowser browser : List.of(b.browser(), users.withoutTheRole(role))) {
            HttpResponse<String> answer = send(browser, List.of());
            expect(
                    isRefused(answer, ErrorCode.ROLE_MISSING),
                    "without the role the answer is " + answer.statusCode());
        }
        int status = send(a.browser(), List.of()).statusCode();
        expect(status != 401 && status != 403, "with the role the answer is " + status);
    }

    private void readPublicData() throws IOException, InterruptedException {
        List<String> ids = newRecords(a);
        HttpResponse<String> ofA = mustAnswer(a, ids);
        HttpResponse<String> ofB = mustAnswer(b, ids);
        expect(!a.isNamedIn(ofA), "the answer holds a text of the user");
        expect(
                withoutRequestId(ofA).equals(withoutRequestId(ofB)),
                "A and B get different answers, so it is not PUBLIC");
    }

    /** One new record of this user for each place in the request. */
    private List<String> newRecords(Person person) {
        return IsolationList.PLACE
                .matcher(request)
                .results()
                .map(place -> users.addRecord(person, place.group(1)))
                .toList();
    }

    private static List<String> with(List<String> ids, int place, String id) {
        List<String> changed = new ArrayList<>(ids);
        changed.set(place, id);
        return changed;
    }

    private HttpResponse<String> mustAnswer(Person person, List<String> ids)
            throws IOException, InterruptedException {
        HttpResponse<String> answer = send(person.browser(), ids);
        int status = answer.statusCode();
        // Only POST /api/vault has this code, and both users have a vault.
        expect(
                status < 400 || isRefused(answer, ErrorCode.VAULT_EXISTS),
                "the own request of a user gets " + status);
        return answer;
    }

    /** A place without an ID in the list gets a random one. */
    private HttpResponse<String> send(TestBrowser browser, List<String> ids)
            throws IOException, InterruptedException {
        Iterator<String> next = ids.iterator();
        String filled =
                IsolationList.PLACE
                        .matcher(request)
                        .replaceAll(place ->
                                next.hasNext() ? next.next() : UUID.randomUUID().toString());
        String[] parts = filled.split("\n", 2);
        return method.equals("GET")
                ? browser.get(parts[0])
                : browser.send(method, parts[0], parts[1], fromOurPage());
    }

    /** Each request is a new action, so none is the repeat of another one. */
    private static String[] fromOurPage() {
        return new String[] {
            "X-Docvault-Request",
            "1",
            "Origin",
            "https://localhost:8443",
            "Content-Type",
            "application/json",
            "Idempotency-Key",
            UUID.randomUUID().toString()
        };
    }

    private static boolean isRefused(HttpResponse<String> answer, ErrorCode code) {
        return answer.statusCode() == code.status()
                && code.toString().equals(new JsonObject(answer.body()).getString("code"));
    }
}
