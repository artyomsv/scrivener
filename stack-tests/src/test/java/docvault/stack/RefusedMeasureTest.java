package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** TRIAL: 200 tries of each size, a file over the limit of "web", and very many callers. */
@Tag("search")
@Order(0)
@Covers("NFR-24")
class RefusedMeasureTest {

    private static final int TRIES = 200;
    private static final String PATH = "/api/public-config";

    private static Browser browser;

    @BeforeAll
    static void logIn() throws Exception {
        browser = new Browser();
        String file = "login-measure";
        FirstLogin.of(browser, Stack.ofLogin(file, "Name"), Stack.ofLogin(file, "Password"));
    }

    /** Asks once more, so a login that is over soon is renewed. */
    private static String login() throws Exception {
        browser.openApp("/api/me");
        return browser.cookiesOfTheApp().entrySet().stream()
                .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                .collect(Collectors.joining("; ", "Cookie: ", ""));
    }

    @ParameterizedTest
    @CsvSource({
        "403 origin_refused, https://canary.localhost, application/octet-stream, 1100000",
        "403 origin_refused, https://canary.localhost, application/octet-stream, 5000000",
        "403 origin_refused, https://canary.localhost, application/octet-stream, 50000000",
        "413 file_too_large, " + Stack.APP + ", application/json, 1100000",
        "413 file_too_large, " + Stack.APP + ", application/json, 5000000",
        "413 file_too_large, " + Stack.APP + ", application/json, 50000000",
        "413 -, " + Stack.APP + ", application/octet-stream, 50000001"
    })
    void count(String expected, String origin, String type, long size) throws Exception {
        String path = expected.startsWith("403") ? PATH : "/api/vault";
        String login = login();
        Map<String, Integer> answers = new TreeMap<>();
        long least = Long.MAX_VALUE;
        long most = 0;
        for (int i = 0; i < TRIES; i++) {
            Thread.sleep(60);
            LargeBody.Answer answer = LargeBody.send(path, size, headers(origin, type, login));
            answers.merge(answer.summary(), 1, Integer::sum);
            least = Math.min(least, answer.sent());
            most = Math.max(most, answer.sent());
        }
        System.out.println(
                "TRIAL " + expected + " size " + size + " " + answers + " sent " + least + ".."
                        + most);
        assertEquals(Map.of(expected, TRIES), answers);
    }

    /** 300 callers go on for 10 seconds. How many connections does the service hold? */
    @ParameterizedTest
    @ValueSource(strings = {PATH, "/api/vault"})
    void flood(String path) throws Exception {
        String login = login();
        List<String> containers = Docker.containers(System.getProperty("docvault.stack.project"));
        String service = named(containers, "vault-service");
        String postgres = Docker.imageOf(named(containers, "postgres"));
        Map<String, Integer> answers = new ConcurrentHashMap<>();
        long end = System.nanoTime() + 10_000_000_000L;
        try (ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Void>> calls = new ArrayList<>();
            for (int i = 0; i < 300; i++) {
                calls.add(
                        callers.submit(() -> {
                            while (System.nanoTime() < end) {
                                String seen;
                                try {
                                    seen =
                                            LargeBody.send(
                                                            path,
                                                            5_000_000,
                                                            headers(
                                                                    "https://canary.localhost",
                                                                    "application/octet-stream",
                                                                    login))
                                                    .summary();
                                } catch (IOException e) {
                                    seen = "no connection";
                                }
                                answers.merge(seen, 1, Integer::sum);
                            }
                            return null;
                        }));
            }
            while (System.nanoTime() < end) {
                look(service, postgres);
            }
            for (Future<Void> call : calls) {
                call.get();
            }
        }
        System.out.println("TRIAL flood " + path + " answers " + new TreeMap<>(answers));
        look(service, postgres);
        Thread.sleep(3_000);
        look(service, postgres);
        try (HttpClient client = Stack.client()) {
            HttpRequest good = HttpRequest.newBuilder(URI.create(Stack.APP + PATH)).build();
            int status = client.send(good, HttpResponse.BodyHandlers.discarding()).statusCode();
            System.out.println("TRIAL flood, then a good request: " + status);
            assertEquals(200, status);
        }
    }

    /** Port 8443 is 20FB. State 01 is open, 08 is closed by the other side only. */
    private static void look(String service, String image) throws Exception {
        String table =
                Docker.run(
                        "run",
                        "--rm",
                        "--network",
                        "container:" + service,
                        "--entrypoint",
                        "cat",
                        image,
                        "/proc/net/tcp",
                        "/proc/net/tcp6");
        Map<String, Integer> states = new TreeMap<>();
        for (String line : table.lines().toList()) {
            String[] words = line.strip().split("\\s+", -1);
            if (words.length > 3 && words[1].endsWith(":20FB")) {
                states.merge(words[3], 1, Integer::sum);
            }
        }
        String memory =
                Docker.run("stats", "--no-stream", "--format", "{{.MemUsage}}", service).strip();
        System.out.println("TRIAL flood connections by state " + states + " memory " + memory);
    }

    private static String named(List<String> containers, String part) throws Exception {
        for (String container : containers) {
            if (Docker.nameOf(container).contains(part)) {
                return container;
            }
        }
        throw new IllegalStateException("no container " + part);
    }

    private static List<String> headers(String origin, String type, String login) {
        return List.of(
                "X-Docvault-Request: 1", "Origin: " + origin, "Content-Type: " + type, login);
    }
}
