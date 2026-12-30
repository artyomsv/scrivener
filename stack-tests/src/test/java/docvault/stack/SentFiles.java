package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.SequenceInputStream;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Files that a person sends into the open vault. One arrives, and one is refused. The last one
 * stops in the middle, and a search can look into the containers while they wait for the rest of
 * it: a file that somebody has written to a disk for a short time is still there then.
 */
final class SentFiles {

    /** Looks for these texts in the running containers. */
    @FunctionalInterface
    interface Search {
        void lookFor(List<Marker> markers) throws IOException;
    }

    /** More than a buffer in memory holds, so a program that uses a disk has to use it here. */
    private static final int SIZE = 6_000_000;

    private static final Marker WHOLE = Marker.fresh("whole-file");

    private static final Marker HALF = Marker.fresh("half-file");

    private static final Marker NAME = Marker.fresh("file-name");

    /** All that must be nowhere in a readable form. */
    static final List<Marker> MARKERS = List.of(WHOLE, HALF, NAME);

    private static final Pattern DOCUMENT = Pattern.compile("\"documentIds\":\\[\"([^\"]+)\"");

    private static final Pattern ID = Pattern.compile("\"id\":\"([^\"]+)\"");

    private final Browser browser;

    /** The container of the database. */
    private final String postgres;

    /** The one of the whole file. */
    private String document = "";

    private final CountDownLatch end = new CountDownLatch(1);

    private SentFiles(Browser browser, String postgres) {
        this.browser = browser;
        this.postgres = postgres;
    }

    static void send(Browser browser, String postgres, Search search)
            throws IOException, InterruptedException, GeneralSecurityException {
        SentFiles files = new SentFiles(browser, postgres);
        files.sendTheWholeOne();
        files.downloadTheWholeOne(search);
        files.sendAWrongOne();
        files.stopInTheMiddle(search);
    }

    private void sendTheWholeOne() throws IOException, InterruptedException {
        String id = announce();
        assertEquals(200, put(id, BodyPublishers.ofByteArray(file(WHOLE))), browser::text);
        Matcher found = DOCUMENT.matcher(browser.text());
        assertTrue(found.find(), "the upload has a document");
        document = found.group(1);
        assertEquals("STORED", stateOf(id));
    }

    /**
     * A search comes when the browser has a sixth of the file, and again at the half. The rest of a
     * small file can wait in the buffers of the connections. Then the service and the proxy have
     * ended, and a file that they wrote for a short time is deleted. So the first search comes
     * early.
     */
    private void downloadTheWholeOne(Search search) throws IOException, InterruptedException {
        byte[] whole = file(WHOLE);
        try (InputStream content = browser.download("/api/documents/" + document + "/content")) {
            int had = 0;
            for (int until : List.of(SIZE / 6, SIZE / 2, SIZE)) {
                byte[] part = content.readNBytes(until - had);
                assertArrayEquals(Arrays.copyOfRange(whole, had, until), part, "until " + until);
                had = until;
                if (until < SIZE) {
                    search.lookFor(MARKERS);
                }
            }
            assertEquals(-1, content.read(), "the file ends at its size");
        }
    }

    /** The answer comes before the end of the body, and the proxy must not lose it. */
    private void sendAWrongOne()
            throws IOException, InterruptedException, GeneralSecurityException {
        String id = announce();
        byte[] noPdf = file(HALF);
        noPdf[0] = 0;
        assertEquals(422, put(id, BodyPublishers.ofByteArray(noPdf)), browser::text);
        assertTrue(browser.text().contains("\"file_type_refused\""), browser::text);
        browser.leaveTheConnection();
    }

    private void stopInTheMiddle(Search search) throws IOException, InterruptedException {
        String id = announce();
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<Integer> answer = thread.submit(() -> put(id, half()));
            try {
                waitFor(id, "WRITING");
                search.lookFor(MARKERS);
                // Else the search came too late, and it says nothing about a file on its way.
                assertEquals("WRITING", stateOf(id));
            } finally {
                end.countDown();
            }
            assertThrows(ExecutionException.class, () -> answer.get(30, TimeUnit.SECONDS));
        }
        waitFor(id, "DELETE_PENDING");
    }

    private String announce() throws IOException, InterruptedException {
        String json =
                "{\"name\":\"%s.pdf\",\"sizeBytes\":%d,\"mediaType\":\"application/pdf\"}"
                        .formatted(NAME.text(), SIZE);
        assertEquals(201, browser.postToTheApp("/api/uploads", json), browser::text);
        Matcher id = ID.matcher(browser.text());
        assertTrue(id.find(), "the upload has an ID");
        return id.group(1);
    }

    private int put(String id, BodyPublisher content) throws IOException, InterruptedException {
        return browser.sendToTheApp(
                "PUT",
                "/api/uploads/" + id + "/content",
                content,
                "Content-Type",
                "application/octet-stream");
    }

    /** The marker is in it again and again, so also a part of the file shows it. */
    private static byte[] file(Marker marker) {
        String line = marker.text() + "\n";
        String text = "%PDF-\n" + line.repeat(SIZE / line.length() + 1);
        return text.substring(0, SIZE).getBytes(US_ASCII);
    }

    /** Says the full size, gives the first half and then waits. */
    private BodyPublisher half() {
        InputStream first = new ByteArrayInputStream(file(HALF), 0, SIZE / 2);
        return BodyPublishers.fromPublisher(
                BodyPublishers.ofInputStream(() -> new SequenceInputStream(first, new Rest())),
                SIZE);
    }

    /** The browser breaks here when the search is done. */
    private final class Rest extends InputStream {

        @Override
        public int read() throws IOException {
            try {
                end.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            }
            throw new IOException("TEST-end in the middle");
        }

        @Override
        public int read(byte[] target, int offset, int count) throws IOException {
            return read();
        }
    }

    private void waitFor(String id, String state) throws IOException {
        Instant limit = Instant.now().plus(Stack.LIMIT);
        while (!stateOf(id).equals(state)) {
            assertTrue(Instant.now().isBefore(limit), "the file does not get the state " + state);
        }
    }

    /** Empty before the first bytes. Each question starts a program, so a loop is no busy one. */
    private String stateOf(String id) throws IOException {
        return Docker.ask(
                postgres,
                "SELECT state FROM vault.stored_object WHERE owner_id = '"
                        + UUID.fromString(id)
                        + "'");
    }
}
