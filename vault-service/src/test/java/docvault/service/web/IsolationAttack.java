package docvault.service.web;

import static docvault.service.web.IsolationUsers.isRefused;
import static docvault.service.web.IsolationUsers.withoutRequestId;

import docvault.service.account.TestBrowser;
import docvault.service.db.StoredRow;
import docvault.service.web.IsolationList.AttackClass;
import docvault.service.web.IsolationList.Entry;
import docvault.service.web.IsolationUsers.Person;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Sends the requests of T-ISO-01 and T-ISO-03 to one route. The class of its entry says which. */
final class IsolationAttack {

    /**
     * What a user can have only once. The own record is there already, or it is there from the
     * first request of the same body, so this is the own answer of the user.
     */
    private static final Map<String, ErrorCode> ONLY_ONCE =
            Map.of(
                    "accountDelete", ErrorCode.STATE_CONFLICT,
                    "accountDeletionCancel", ErrorCode.STATE_CONFLICT,
                    "vaultCreate", ErrorCode.VAULT_EXISTS,
                    "periodCreate", ErrorCode.STATE_CONFLICT);

    private final IsolationUsers users;
    private final String operation;
    private final Person a;
    private final Person b;
    private final State needs;
    private final AttackClass attackClass;
    private final Set<String> mayChange;
    private final PageSender sender;

    /** The path, a line end and the body, still with the places of the IDs. */
    private final String request;

    private final List<String> problems = new ArrayList<>();

    private IsolationAttack(IsolationUsers users, ApiOperation operation, Entry entry) {
        this.users = users;
        this.operation = operation.id();
        this.a = users.a();
        this.b = users.b();
        this.needs = operation.needs();
        this.attackClass = entry.attackClass();
        this.mayChange = entry.mayChange().keySet();
        this.sender = new PageSender(users, operation, entry);
        String path = operation.path();
        for (String name : operation.variables()) {
            String value = entry.path().getOrDefault(name, UUID.randomUUID().toString());
            path = path.replace("{" + name + "}", value);
        }
        String query = entry.query().isEmpty() ? "" : "?" + entry.query();
        this.request = path + query + "\n" + entry.bodyText();
    }

    /** What the route or its entry does wrong. Empty for a good one. */
    static List<String> problems(IsolationUsers users, ApiOperation operation, Entry entry)
            throws IOException, InterruptedException {
        List<String> wrongEntry = IsolationList.problems(operation, entry);
        if (!wrongEntry.isEmpty()) {
            return wrongEntry;
        }
        IsolationAttack attack = new IsolationAttack(users, operation, entry);
        if (operation.needs() == State.V) {
            users.openTheVaults();
        }
        try {
            attack.send();
        } finally {
            users.lockTheVaults();
        }
        return attack.problems.stream()
                .distinct()
                .map(text -> operation.id() + ": " + text)
                .toList();
    }

    private void send() throws IOException, InterruptedException {
        askWithoutSub();
        switch (attackClass) {
            case ID, BODY_ID -> sendTheIdsOfA();
            case LIST -> readTheList();
            case SELF -> readTheOwnUser();
            case ROLE -> askWithoutTheRole();
            case PUBLIC -> readPublicData();
        }
        if (sender.needsTheLoginMark()) {
            sendTheLoginMarkOfA();
        }
    }

    /** The last attack. What waited in the page of A goes into no other account. */
    private void sendTheLoginMarkOfA() throws IOException, InterruptedException {
        sender.nameTheLoginOf(a.browser());
        for (Person attacker : users.attackers()) {
            List<StoredRow> before = users.rowsOf(attacker);
            HttpResponse<String> answer = attack(attacker, List.of());
            expect(
                    isLockedFor(attacker, answer) || isRefused(answer, ErrorCode.OTHER_LOGIN),
                    attacker.name() + " sends the login mark of A and gets " + answer.statusCode());
            expectNoChange(before, users.rowsOf(attacker), "changed a row of " + attacker.name());
        }
    }

    /** Of the attackers, only B has an open vault. */
    private boolean isLockedFor(Person attacker, HttpResponse<String> answer) {
        return needs == State.V && !attacker.equals(b) && isRefused(answer, ErrorCode.VAULT_LOCKED);
    }

    private void expect(boolean good, String problem) {
        if (!good) {
            problems.add(problem);
        }
    }

    private void expectNoChange(List<StoredRow> before, List<StoredRow> after, String problem) {
        if (!before.equals(after)) {
            problems.add(problem + ": " + StoredRow.changes(before, after));
        }
    }

    /** A login that names no person is no login, and neither is the token of a runner. */
    private void askWithoutSub() throws IOException, InterruptedException {
        sender.takeACheckOf(a);
        for (TestBrowser browser : users.withoutSub()) {
            HttpResponse<String> answer = attack("nobody", browser, List.of());
            int status = answer.statusCode();
            expect(
                    needs == State.A ? status < 400 : status == 401,
                    "without a sub the answer is " + status);
            expect(!a.isSeenIn(answer), "without a sub the answer holds a text of A");
        }
    }

    private void sendTheIdsOfA() throws IOException, InterruptedException {
        for (Person attacker : users.attackers()) {
            sendTheIdsOfA(attacker);
        }

        // Else the request itself can be wrong, and then 404 says nothing.
        mustAnswer(a, newRecords(a));
        expect(!a.isSeenIn(mustAnswer(b, newRecords(b))), "the answer for B holds a text of A");
    }

    /**
     * One ID after the other, so a right check of one does not hide another one. Without a vault
     * there are no own records, so all IDs are those of A.
     */
    private void sendTheIdsOfA(Person attacker) throws IOException, InterruptedException {
        List<String> ofA = newRecords(a);
        List<String> own = attacker.hasAVault() ? newRecords(attacker) : List.of();
        List<StoredRow> before = users.rowsOf(attacker);
        if (own.isEmpty()) {
            compareWithUnknownIds(attacker, ofA, List.of());
        }
        for (int place = 0; place < own.size(); place++) {
            compareWithUnknownIds(
                    attacker,
                    with(own, place, ofA.get(place)),
                    with(own, place, UUID.randomUUID().toString()));
        }
        expectNoChange(
                before,
                users.rowsOf(attacker),
                "a refused request changed a row of " + attacker.name());
    }

    private void compareWithUnknownIds(Person attacker, List<String> foreign, List<String> unknown)
            throws IOException, InterruptedException {
        HttpResponse<String> answer = attack(attacker, foreign);
        expect(
                isLockedFor(attacker, answer) || isRefused(answer, ErrorCode.NOT_FOUND),
                attacker.name() + " sends the ID of A and gets " + answer.statusCode());
        expect(
                withoutRequestId(answer).equals(withoutRequestId(attack(attacker, unknown))),
                "the answers for the ID of A and for an unknown ID are different for "
                        + attacker.name());
    }

    /** T-ISO-03: also no role and no missing vault gives something of A. */
    private void askAsEachAttacker() throws IOException, InterruptedException {
        sender.takeACheckOf(a);
        for (Person attacker : users.attackers()) {
            HttpResponse<String> answer = attack(attacker, newRecords(a));
            // In a public answer, the ID of a record is no secret.
            boolean isSeen =
                    attackClass == AttackClass.PUBLIC ? a.isNamedIn(answer) : a.isSeenIn(answer);
            expect(!isSeen, "the answer for " + attacker.name() + " holds a text of A");
        }
    }

    private void readTheList() throws IOException, InterruptedException {
        askAsEachAttacker();
        // A route before this one can have deleted those of B, for example a lock.
        users.renewTheRecordsOfB(needs);
        expect(b.hasARecordIn(mustAnswer(b, List.of())), "the list of B holds no record of B");
        // A number can count the records of A, also only for a role.
        List<String> before = listsOfTheAttackers();
        users.addOneOfEachKind(a);
        List<String> after = listsOfTheAttackers();
        for (int place = 0; place < before.size(); place++) {
            String name = users.attackers().get(place).name();
            expect(
                    before.get(place).equals(after.get(place)),
                    "the list of " + name + " changes with a new record of A");
        }
    }

    private List<String> listsOfTheAttackers() throws IOException, InterruptedException {
        List<String> lists = new ArrayList<>();
        for (Person attacker : users.attackers()) {
            lists.add(withoutRequestId(attack(attacker, List.of())));
        }
        return lists;
    }

    private void readTheOwnUser() throws IOException, InterruptedException {
        askAsEachAttacker();
        if (sender.needsACheck()) {
            expect(
                    isRefused(attack(b, List.of()), ErrorCode.FRESH_CHECK_REQUIRED),
                    "B can use the check of A");
        }
        HttpResponse<String> before = mustAnswer(b, List.of());
        HttpResponse<String> ofA = mustAnswer(a, List.of());
        HttpResponse<String> ofB = mustAnswer(b, List.of());
        problems.addAll(OwnAnswers.problems(mayChange, before, ofB));
        expect(
                ofB.body().isEmpty() || !ofA.body().equals(ofB.body()),
                "A and B get the same answer, so it is PUBLIC, or A needs something of its own");
    }

    private void askWithoutTheRole() throws IOException, InterruptedException {
        askAsEachAttacker();
        for (Person person : users.attackers()) {
            HttpResponse<String> answer = attack(person, List.of());
            int status = answer.statusCode();
            if (person.roles().contains(needs.role().orElseThrow())) {
                expect(status != 401 && status != 403, "with the role the answer is " + status);
            } else {
                expect(
                        isRefused(answer, ErrorCode.ROLE_MISSING),
                        "without the role the answer is " + status);
            }
        }
    }

    private void readPublicData() throws IOException, InterruptedException {
        askAsEachAttacker();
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
        sender.takeACheckOf(person);
        HttpResponse<String> answer =
                person.equals(a) ? send(a.browser(), ids) : attack(person, ids);
        int status = answer.statusCode();
        ErrorCode ownIsThere = ONLY_ONCE.get(operation);
        expect(
                status < 400 || (ownIsThere != null && isRefused(answer, ownIsThere)),
                "the own request of a user gets " + status);
        return answer;
    }

    private HttpResponse<String> attack(Person person, List<String> ids)
            throws IOException, InterruptedException {
        expect(
                person.hasAVault() == users.hasAVaultNow(person),
                "before the attack, " + person.name() + " has lost or got a vault");
        return attack(person.name(), person.browser(), ids);
    }

    /** What somebody else sends changes no row of A, and writes no line into the log of A. */
    private HttpResponse<String> attack(String name, TestBrowser browser, List<String> ids)
            throws IOException, InterruptedException {
        List<StoredRow> before = users.rowsOf(a);
        HttpResponse<String> answer = send(browser, ids);
        expectNoChange(before, users.rowsOf(a), name + " changed a record of A");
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
        return sender.send(browser, parts[0], parts[1]);
    }
}
