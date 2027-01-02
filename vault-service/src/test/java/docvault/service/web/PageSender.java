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
import java.util.Optional;
import java.util.UUID;

/** Sends the requests to one route as our page does, with a fresh check if the route needs one. */
final class PageSender {

    private final IsolationUsers users;
    private final String method;
    private final String contentType;
    private final CheckPurpose purpose;
    private final boolean needsTheLoginMark;

    /** For the next requests. Empty for a route without a check. */
    private String check = "";

    /** Empty: each browser names its own login. */
    private Optional<String> loginMark = Optional.empty();

    PageSender(IsolationUsers users, ApiOperation operation, Entry entry) {
        this.users = users;
        this.method = operation.method();
        this.contentType = entry.contentType();
        this.purpose = entry.check();
        this.needsTheLoginMark = operation.needsTheLoginMark();
    }

    boolean needsTheLoginMark() {
        return needsTheLoginMark;
    }

    /** The next requests are for the login of this browser, whoever sends them. */
    void nameTheLoginOf(TestBrowser browser) {
        loginMark = Optional.of(browser.loginMark());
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
                : browser.send(method, path, body, fromOurPage(browser));
    }

    /** Each request is a new action, so none is the repeat of another one. */
    private String[] fromOurPage(TestBrowser browser) {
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
                                UUID.randomUUID().toString(),
                                "X-Docvault-Login",
                                loginMark.orElseGet(browser::loginMark)));
        if (!check.isEmpty()) {
            headers.addAll(List.of(FreshChecks.HEADER, check));
        }
        return headers.toArray(String[]::new);
    }
}
