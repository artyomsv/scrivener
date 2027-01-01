package docvault.service.web;

import docvault.service.account.TestBrowser;
import docvault.service.web.IsolationList.Entry;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.UUID;

/** Sends the requests to one route as our page does. */
final class PageSender {

    private final String method;
    private final String contentType;
    private final boolean needsTheLoginMark;

    /** Empty: each browser names its own login. */
    private Optional<String> loginMark = Optional.empty();

    PageSender(ApiOperation operation, Entry entry) {
        this.method = operation.method();
        this.contentType = entry.contentType();
        this.needsTheLoginMark = operation.needsTheLoginMark();
    }

    boolean needsTheLoginMark() {
        return needsTheLoginMark;
    }

    /** The next requests are for the login of this browser, whoever sends them. */
    void nameTheLoginOf(TestBrowser browser) {
        loginMark = Optional.of(browser.loginMark());
    }

    HttpResponse<String> send(TestBrowser browser, String path, String body)
            throws IOException, InterruptedException {
        return method.equals("GET")
                ? browser.get(path)
                : browser.send(method, path, body, fromOurPage(browser));
    }

    /** Each request is a new action, so none is the repeat of another one. */
    private String[] fromOurPage(TestBrowser browser) {
        return new String[] {
            "X-Docvault-Request",
            "1",
            "Origin",
            "https://localhost:8443",
            "Content-Type",
            contentType,
            "Idempotency-Key",
            UUID.randomUUID().toString(),
            "X-Docvault-Login",
            loginMark.orElseGet(browser::loginMark)
        };
    }
}
