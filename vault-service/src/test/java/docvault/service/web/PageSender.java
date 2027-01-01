package docvault.service.web;

import docvault.service.account.TestBrowser;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.FreshChecks;
import docvault.service.web.IsolationList.Entry;
import docvault.service.web.IsolationUsers.Person;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Sends the requests to one route as our page does, with a fresh check if the route needs one. */
final class PageSender {

    private final IsolationUsers users;
    private final String method;
    private final String contentType;
    private final CheckPurpose purpose;

    /** For the next requests. Empty for a route without a check. */
    private String check = "";

    PageSender(IsolationUsers users, String method, Entry entry) {
        this.users = users;
        this.method = method;
        this.contentType = entry.contentType();
        this.purpose = entry.check();
    }

    boolean needsACheck() {
        return purpose != null;
    }

    /** One check is good for one request that works. */
    void takeACheckOf(Person person) throws IOException, InterruptedException {
        if (needsACheck()) {
            check = users.passedCheck(person, purpose);
        }
    }

    HttpResponse<String> send(TestBrowser browser, String path, String body)
            throws IOException, InterruptedException {
        return method.equals("GET")
                ? browser.get(path)
                : browser.send(method, path, body, fromOurPage());
    }

    /** Each request is a new action, so none is the repeat of another one. */
    private String[] fromOurPage() {
        List<String> headers =
                new ArrayList<>(
                        List.of(
                                "X-Docvault-Request",
                                "1",
                                "Origin",
                                "https://localhost:8443",
                                "Content-Type",
                                contentType,
                                "Idempotency-Key",
                                UUID.randomUUID().toString()));
        if (!check.isEmpty()) {
            headers.addAll(List.of(FreshChecks.HEADER, check));
        }
        return headers.toArray(String[]::new);
    }
}
