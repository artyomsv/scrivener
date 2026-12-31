package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.stack.LiveSearch.Result;
import docvault.stack.Report.Hit;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * T-UPL-02: a file of the largest size goes slowly through web and vault-service in both
 * directions, and none of them writes a readable part of it to a file. Each search looks while the
 * file is in the middle, and the test proves that. The same search finds the file when nginx keeps
 * it (docs/spec/10, section 8).
 */
final class SentFiles {

    /** L11. A smaller one fits into the buffers of the connections on its way to the client. */
    static final long LARGEST = 50_000_000;

    private static final long SMALL = 6_000_000;

    private static final Marker LARGE = Marker.fresh("large-file");

    private static final Marker WRONG = Marker.fresh("wrong-file");

    /** All that must be nowhere in a readable form. */
    static final List<Marker> MARKERS = List.of(LARGE, WRONG, HalfFiles.HALF, Uploads.NAME);

    /** What the service may hold of one download (docs/spec/05, section 4). web holds 16 KiB. */
    private static final long HELD = 8L * 1024 * 1024;

    private static final Duration PATIENCE = Duration.ofSeconds(8);

    /** A thing that is done while a file waits in the middle. */
    @FunctionalInterface
    private interface Look {
        void at(SlowStream file) throws IOException;
    }

    private final Browser browser;

    private final Containers stack;

    private final LiveSearch live;

    private final Uploads uploads;

    private String document = "";

    private SentFiles(Browser browser, Containers stack, LiveSearch live) {
        this.browser = browser;
        this.stack = stack;
        this.live = live;
        this.uploads = new Uploads(browser, stack);
    }

    /** Gives the files that stopped in the middle, for the check after the next start. */
    static HalfFiles send(Browser browser, Containers stack, LiveSearch live) throws Exception {
        SentFiles files = new SentFiles(browser, stack, live);
        Connections.limitTheBuffers(stack);
        files.sendTheLargeOne();
        files.downloadTheLargeOne();
        files.sendAWrongOne();
        files.tryTheFaults();
        HalfFiles halves = new HalfFiles(browser, stack, files.uploads);
        halves.sendThem(files.document);
        live.assertNothingIn("after all files", MARKERS);
        files.findAProxyThatKeepsAnUpload();
        files.findAProxyThatKeepsADownload();
        return halves;
    }

    /** One thing that a fault makes red. */
    @FunctionalInterface
    private interface Step {
        void run() throws Exception;
    }

    static final java.util.List<String> GREEN = new java.util.ArrayList<>();

    private static boolean isOverBefore;

    private void tryTheFaults() throws Exception {
        inTheService("upload", this::sendTheLargeOne);
        inTheService("download", this::downloadTheLargeOne);
        inTheService("names", this::sendTheLargeOne);
        inTheService("stay", () -> new HalfFiles(browser, stack, uploads).breakTheStream());
        inTheService(
                "fill",
                () -> {
                    HalfFiles halves = new HalfFiles(browser, stack, uploads);
                    try {
                        halves.stopTheStorage(document);
                    } finally {
                        halves.startTheStorage();
                    }
                });
        for (long unsent : java.util.List.of(10_000L, 1_000_000L)) {
            expectRed(
                    "no fault, " + unsent + " bytes left",
                    () -> {
                        HalfFiles halves = new HalfFiles(browser, stack, uploads);
                        try {
                            halves.stopTheStorage(document, unsent);
                        } finally {
                            halves.startTheStorage();
                        }
                    });
        }
        plant(PlantedProxy.KEEPS_REQUESTS);
        expectRed("nginx keeps an upload", this::sendTheLargeOne);
        takeBack();
        plant(PlantedProxy.KEEPS_ANSWERS);
        expectRed("nginx keeps a download", this::downloadTheLargeOne);
        takeBack();
        isOverBefore = true;
        expectRed("the upload is over before the search", this::sendTheLargeOne);
        expectRed("the download is over before the search", this::downloadTheLargeOne);
        isOverBefore = false;
    }

    private void inTheService(String fault, Step step) throws Exception {
        Docker.run("exec", stack.service(), "touch", "/tmp/TEST-fault-" + fault);
        expectRed(fault, step);
        Docker.run("exec", stack.service(), "rm", "/tmp/TEST-fault-" + fault);
    }

    private void expectRed(String fault, Step step) throws Exception {
        String result = "GREEN";
        try {
            step.run();
            GREEN.add(fault);
        } catch (AssertionError | Exception e) {
            String text = String.valueOf(e.getMessage()).replace("\n", " ");
            String was = text.contains("but was") ? text.substring(text.indexOf("but was")) : "";
            result =
                    e.getClass().getSimpleName()
                            + ": "
                            + text.substring(0, Math.min(80, text.length()))
                            + " ... "
                            + java.util.regex.Pattern.compile(
                                            "Hit.kind=\\w+, place=[^,]*,"
                                                    + " marker=(?!memory)[^,]*|Fault[^\\]]*")
                                    .matcher(was)
                                    .results()
                                    .map(java.util.regex.MatchResult::group)
                                    .toList()
                            + (was.contains("Report") ? "" : was)
                            + (was.contains("open files, marker=memory") ? "" : " no planted file");
        }
        Measured.note("TRIAL " + fault + " -> " + result);
        browser.leaveTheConnection();
    }

    private void sendTheLargeOne() throws Exception {
        String id = uploads.announce(LARGEST);

        HttpResponse<String> answer =
                sendSlowly(
                        id,
                        new SlowStream(
                                new MadeFile(MadeFile.PDF, LARGE, LARGEST), LARGEST, 10_000_000),
                        LARGEST,
                        file -> {
                            boolean isWriting = uploads.reaches(id, "WRITING", PATIENCE);
                            live.assertNothingIn("in the middle of an upload", MARKERS);
                            assertTrue(isWriting, "the service gets the file while it comes");
                            assertEquals("WRITING", uploads.statesOf(id));
                            assertThatProgramsHaveAPart(file);
                        });

        document = Uploads.documentOf(answer);
        assertEquals("STORED", uploads.statesOf(id));
    }

    /** The client still holds more than a MiB, and the programs took more than a small part. */
    private void assertThatProgramsHaveAPart(SlowStream file) throws IOException {
        long onTheWay = Connections.onTheWay(stack);
        long given = file.given();
        Measured.note(
                "upload: "
                        + given
                        + " of "
                        + LARGEST
                        + " bytes sent, max "
                        + onTheWay
                        + " of them in the connections");
        assertTrue(given < LARGEST, "the client has the rest");
        assertTrue(given - onTheWay > 5_000_000, "web and the service took the start");
    }

    private HttpResponse<String> sendSlowly(String id, SlowStream file, long size, Look look)
            throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer = thread.submit(() -> uploads.put(id, file, size));
            try {
                file.awaitMiddle();
                if (isOverBefore) {
                    file.goOn();
                    Thread.sleep(5000);
                }
                look.at(file);
            } finally {
                file.goOn();
            }
            return answer.get(1, TimeUnit.MINUTES);
        }
    }

    private void downloadTheLargeOne() throws Exception {
        downloadSlowly(file -> {
            live.assertNothingIn("in the middle of a download", MARKERS);
            assertThatTheServiceStillSends(stack, file);
        });
    }

    /**
     * All bytes that are not in the client, in a connection or in the memory of the two programs
     * are still in the storage. A program that keeps the whole answer in a file takes it at once,
     * and then this is red too.
     */
    static void assertThatTheServiceStillSends(Containers stack, SlowStream file)
            throws IOException {
        long unsent = Connections.unsentOfTheService(stack);
        long onTheWay = Connections.onTheWay(stack);
        long given = file.given();
        long rest = LARGEST - given - onTheWay - HELD;
        Measured.note(
                "download: %d bytes read, %d in the connections, so at least %d not sent; %d wait at the service"
                        .formatted(given, onTheWay, rest, unsent));
        assertTrue(rest > 0, "the service has more than the buffers hold");
        assertTrue(unsent > 0, "the service waits for web");
    }

    private void downloadSlowly(Look look) throws Exception {
        try (OpenDownload answer =
                        browser.openFile(Connections.addressOfWeb(stack), contentOf(document));
                ExecutorService thread = Executors.newSingleThreadExecutor()) {
            assertEquals(LARGEST, answer.length());
            SlowStream file = new SlowStream(answer.content(), LARGEST, 5_000_000);
            Future<Boolean> isWhole =
                    thread.submit(() ->
                            OpenDownload.isWhole(new MadeFile(MadeFile.PDF, LARGE, LARGEST), file));
            try {
                file.awaitMiddle();
                if (isOverBefore) {
                    file.goOn();
                    Thread.sleep(5000);
                }
                look.at(file);
            } finally {
                file.goOn();
            }
            assertTrue(isWhole.get(1, TimeUnit.MINUTES), "the file comes back as it was sent");
        }
    }

    static String contentOf(String document) {
        return "/api/documents/" + document + "/content";
    }

    /** The answer comes before the end of the body, and the proxy must not lose it. */
    private void sendAWrongOne()
            throws IOException, InterruptedException, GeneralSecurityException {
        String id = uploads.announce(SMALL);
        MadeFile noPdf = new MadeFile(MadeFile.OTHER, WRONG, SMALL);

        Uploads.assertRefused(422, "file_type_refused", uploads.put(id, noPdf, SMALL));

        browser.leaveTheConnection();
    }

    /** The planted fault of the ticket: with this setting the search is red. */
    private void findAProxyThatKeepsAnUpload() throws Exception {
        plant(PlantedProxy.KEEPS_REQUESTS);
        String id = uploads.announce(SMALL);

        HttpResponse<String> answer =
                sendSlowly(
                        id,
                        new SlowStream(new MadeFile(MadeFile.PDF, WRONG, SMALL), SMALL, SMALL / 2),
                        SMALL,
                        file -> {
                            assertFoundInWeb(live.search("with a kept upload", MARKERS), WRONG);
                            assertEquals("", uploads.statesOf(id), "the service gets nothing");
                        });

        assertEquals(200, answer.statusCode(), answer::body);
        takeBack();
    }

    private void findAProxyThatKeepsADownload() throws Exception {
        plant(PlantedProxy.KEEPS_ANSWERS);

        downloadSlowly(
                file -> assertFoundInWeb(live.search("with a kept download", MARKERS), LARGE));

        takeBack();
    }

    private void plant(String fault) throws IOException, GeneralSecurityException {
        browser.leaveTheConnection();
        PlantedProxy.change(stack, fault);
    }

    private void takeBack() throws IOException, GeneralSecurityException {
        browser.leaveTheConnection();
        PlantedProxy.takeBack(stack);
    }

    /** nginx deletes the name of its file at once, so only the search of the open files sees it. */
    private void assertFoundInWeb(Result result, Marker marker) throws IOException {
        String place = OpenFiles.nameOf(stack.web());
        List<Hit> hits =
                result.report().hits().stream()
                        .filter(hit -> hit.marker().equals(marker.name()))
                        .toList();
        assertTrue(hits.stream().anyMatch(hit -> hit.place().equals(place)), hits::toString);
    }
}
