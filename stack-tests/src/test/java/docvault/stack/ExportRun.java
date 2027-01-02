package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.stack.ExportedFiles.Sent;
import docvault.stack.PartSearch.Seen;
import docvault.stack.Place.Kind;
import docvault.stack.Report.Hit;
import docvault.stack.SentFiles.Rest;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * One export of a person, from the login to the stop of the stack, for all tests of it. It keeps
 * what happened and judges nothing of it, so each fault has its own red test.
 *
 * <p>ci/export-proof.sh turns the flag "export" on for this stack and makes the parts small.
 */
final class ExportRun {

    /** What the service said to the request for part 2 while the vault was locked. */
    record Answer(int status, String text) {}

    private static final FutureTask<ExportRun> ONCE = new FutureTask<>(ExportRun::made);

    private static final String CODE = "VAULT_CODE";

    private static final String CHECK = "{\"purpose\":\"%s\",\"methodKind\":\"" + CODE + "\"}";

    /** Before the line becomes slow. */
    private static final long AT_ONCE = 5_000_000;

    private final Browser browser;

    private final Containers stack;

    private final PartSearch search;

    private final VaultMaker vault;

    private final ExportedFiles files;

    private final Path zips = Files.createDirectories(Stack.path("TEST-export/parts"));

    private String export = "";

    private int parts;

    private Rest rest;

    private Seen during;

    private Seen afterPartOne;

    private Seen afterTheStop;

    private Answer whileLocked;

    private Set<Hit> keptByWeb;

    private Path cut;

    private ExportRun(Browser browser, Containers stack, PartSearch search) throws IOException {
        this.browser = browser;
        this.stack = stack;
        this.search = search;
        this.files = new ExportedFiles(browser, stack);
        byte[] code = PlantedKey.random(20);
        this.vault = new VaultMaker(browser, (id, kind) -> FilledVault.unlockKey(id, kind, code));
    }

    /** The first call does the work. Each later one gives the same result or the same fault. */
    static ExportRun once() throws Exception {
        ONCE.run();
        return ONCE.get();
    }

    private static ExportRun made() throws Exception {
        Containers stack = Containers.of(PartSearch.PROJECT);
        Map<Kind, Marker> controls = StackSearchTest.oneForEachKind("export-control");
        String control = Docker.withMarkers(Docker.imageOf(stack.postgres()), controls);
        try (Browser browser = new Browser()) {
            ExportRun run = new ExportRun(browser, stack, new PartSearch(stack, control, controls));
            run.prepare();
            run.loadPartOneWithALock();
            run.loadTheOtherParts();
            run.findAProxyThatKeepsAPart();
            run.afterTheStop = run.search.afterTheStop();
            return run;
        } finally {
            Docker.remove(control);
            Measured.write();
        }
    }

    private void prepare() throws IOException, InterruptedException, GeneralSecurityException {
        Connections.limitTheBuffers(stack);
        FirstLogin.of(
                browser,
                Stack.ofLogin("login-export", "Name"),
                Stack.ofLogin("login-export", "Password"));
        // The page asks for this first, and only this makes the row of a new person.
        browser.openApp("/api/me");
        vault.make();
        files.sendThem();

        assertEquals(201, browser.postToTheApp("/api/vault/checks", CHECK.formatted("EXPORT")));
        String check = browser.id();
        assertEquals(200, vault.sendTheKey(CODE), browser::text);
        int status = browser.postToTheApp("/api/exports", "{}", "X-Docvault-Check", check);
        assertEquals(201, status, browser::text);
        export = browser.id();
        parts = browser.text().split("\"number\":", -1).length - 1;
    }

    private String pathOf(int part) {
        return "/api/exports/" + export + "/parts/" + part;
    }

    /**
     * The client takes the start at once and then waits. So the service is in the middle of the
     * original when the search looks, and when the person locks the vault.
     */
    private void loadPartOneWithALock() throws Exception {
        try (OpenDownload answer = opened(1);
                ExecutorService thread = Executors.newSingleThreadExecutor()) {
            SlowStream file =
                    new SlowStream(answer.contentInChunks(), ExportedFiles.LARGE, AT_ONCE);
            Path target = zips.resolve(answer.fileName());
            Future<Long> saved = thread.submit(() -> Files.copy(file, target));
            try {
                file.awaitMiddle();
                during = search.now("in the middle of a part");
                int status = browser.postToTheApp("/api/vault/lock", "{\"scope\":\"THIS\"}");
                assertEquals(204, status, browser::text);
                rest = SentFiles.restOf(stack, file);
            } finally {
                file.goOn();
            }
            Measured.note("export: part 1 has " + saved.get(1, TimeUnit.MINUTES) + " bytes");
        }
        int status =
                browser.sendToTheApp("GET", pathOf(2), BodyPublishers.noBody(), "Accept", "*/*");
        whileLocked = new Answer(status, "%.200s".formatted(browser.text()));
        afterPartOne = search.now("after a part");
    }

    private OpenDownload opened(int part) throws IOException, GeneralSecurityException {
        return browser.openFile(Connections.addressOfWeb(stack), pathOf(part));
    }

    /** After a new unlock, without a new check. One file goes before its part comes. */
    private void loadTheOtherParts()
            throws IOException, InterruptedException, GeneralSecurityException {
        vault.useTheKey(CODE, CHECK.formatted("UNLOCK"));
        files.deleteTheLastOne();
        for (int part = 2; part <= parts; part++) {
            try (OpenDownload answer = opened(part)) {
                Files.copy(answer.contentInChunks(), zips.resolve(answer.fileName()));
            }
        }
    }

    /**
     * The planted fault: nginx takes the part as fast as it comes and keeps it in a file. The
     * client goes away in the middle, so this also gives a part that is cut.
     */
    private void findAProxyThatKeepsAPart() throws Exception {
        browser.leaveTheConnection();
        PlantedProxy.change(stack, PlantedProxy.KEEPS_ANSWERS);
        try (OpenDownload answer = opened(1);
                ExecutorService thread = Executors.newSingleThreadExecutor()) {
            SlowStream file =
                    new SlowStream(answer.contentInChunks(), ExportedFiles.LARGE, AT_ONCE);
            cut = zips.resolveSibling(answer.fileName());
            Future<Long> saved = thread.submit(() -> Files.copy(file, cut));
            try {
                file.awaitMiddle();
                keptByWeb = search.keptByWeb();
            } finally {
                file.breakOff();
            }
            assertThrows(ExecutionException.class, () -> saved.get(1, TimeUnit.MINUTES));
        }
        browser.leaveTheConnection();
        PlantedProxy.takeBack(stack);
    }

    /** The folder with the parts, as the browser of the person saved them. */
    Path zips() {
        return zips;
    }

    /** The first bytes of part 1, under the name of the whole one. */
    Path cut() {
        return cut;
    }

    int parts() {
        return parts;
    }

    List<Sent> sent() {
        return files.sent();
    }

    Sent deleted() {
        return files.deleted();
    }

    /** What was not sent yet when the vault was locked. */
    Rest rest() {
        return rest;
    }

    Answer whileLocked() {
        return whileLocked;
    }

    Seen during() {
        return during;
    }

    Seen afterPartOne() {
        return afterPartOne;
    }

    Seen afterTheStop() {
        return afterTheStop;
    }

    Set<Hit> keptByWeb() {
        return keptByWeb;
    }
}
