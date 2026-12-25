package docvault.service.account;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Sends the create requests of one user to {@link OnceProbe}. */
final class CreateCall {

    static final String PATH = "/api/test-needs/once";

    private final TestBrowser browser;

    private CreateCall(TestBrowser browser) {
        this.browser = browser;
    }

    /** A new login. The first call makes the user row, and the record needs it. */
    static CreateCall of(String sub) throws IOException, InterruptedException {
        TestBrowser browser =
                TestBrowser.open().logIn(TestBrowser.person(sub, "TEST-" + UUID.randomUUID()), "");
        browser.me();
        return new CreateCall(browser);
    }

    HttpResponse<String> send(UUID key, String body) throws IOException, InterruptedException {
        return sendTo(PATH, key.toString(), body);
    }

    HttpResponse<String> sendTo(String path, String key, String body)
            throws IOException, InterruptedException {
        return send(path, List.of(key), body);
    }

    HttpResponse<String> sendKeys(List<String> keys, String body)
            throws IOException, InterruptedException {
        return send(PATH, keys, body);
    }

    /** For a place that permits no checked exception. */
    HttpResponse<String> sendOrStop(UUID key, String body) {
        try {
            return send(key, body);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private HttpResponse<String> send(String path, List<String> keys, String body)
            throws IOException, InterruptedException {
        List<String> headers =
                new ArrayList<>(
                        List.of(
                                "X-Docvault-Request",
                                "1",
                                "Origin",
                                "https://localhost:8443",
                                "Content-Type",
                                "application/json"));
        for (String key : keys) {
            headers.addAll(List.of("Idempotency-Key", key));
        }
        return browser.send("POST", path, body, headers.toArray(String[]::new));
    }
}
