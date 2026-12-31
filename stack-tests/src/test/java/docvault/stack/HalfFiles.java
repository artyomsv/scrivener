package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * T-UPL-03: a stream that breaks, a wrong size, two streams for one upload, and a storage that
 * hangs or ends in the middle, all through web. No part of such a file is in the storage after L18.
 * Also a download that vault-service cuts: its client sees that the file is not whole.
 */
final class HalfFiles {

    static final Marker HALF = Marker.fresh("half-file");

    private static final long SIZE = 6_000_000;

    private static final long SMALL = 5_000;

    /** web keeps 64 KiB of an upload. */
    private static final long MORE_THAN_WEB_KEEPS = 100_000;

    /** Head and body of such a file are in one part of TLS. */
    private static final long TINY = 1_000;

    /** So long that the line still has a part of it when the storage stops. */
    private static final long LONG = 16_000_000;

    private static final long AT_ONCE = 4_000_000;

    /**
     * More than fits into the connection to the storage, whose two buffers have 1 MiB each. So the
     * service has to wait in its write.
     */
    private static final long REST = 3_000_000;

    /** How the storage goes away in the middle of a file, and how it comes back. */
    private enum Stop {
        /** It takes and gives nothing, and each connection stays open. */
        HANG("pause", "unpause"),

        /** Its address goes too, so the service hears nothing of the end. */
        END("kill", "start");

        private final String command;
        private final String back;

        Stop(String command, String back) {
            this.command = command;
            this.back = back;
        }
    }

    /** The storage starts, and the service asks it again after some seconds. */
    private static final Duration LONGEST_BREAK = Duration.ofSeconds(90);

    /** A round that cannot work at the start comes again after a minute. */
    private static final Duration LONGEST_ROUND = Duration.ofSeconds(150);

    private final Browser browser;

    private final Containers stack;

    private final Uploads uploads;

    /** The files in the storage of the tries that failed. */
    private final List<String> failed = new ArrayList<>();

    private final List<String> ids = new ArrayList<>();

    HalfFiles(Browser browser, Containers stack, Uploads uploads) {
        this.browser = browser;
        this.stack = stack;
        this.uploads = uploads;
    }

    /**
     * @param document a stored file of the largest size
     */
    void sendThem(String document) throws Exception {
        sendAWrongSize();
        sendWithoutASize();
        breakTheStream();
        sendTwoAtTheSameTime();
        // In this order: the new start of the storage takes the small buffers away.
        for (Stop stop : List.of(Stop.HANG, Stop.END)) {
            stopTheStorage(stop, document);
        }
        for (String id : ids) {
            failed.addAll(List.of(uploads.failedOf(id).split(" ")));
            uploads.letTheTimePass(id);
        }
        assertEquals(4, failed.size(), failed::toString);
    }

    private static MadeFile half(long size) {
        return new MadeFile(MadeFile.PDF, HALF, size);
    }

    /**
     * No length, although the size is right. web tells the service the length of a file that is
     * whole before web sends it on. So the first one is larger than the buffer of web, and the
     * second one comes in one write.
     */
    private void sendWithoutASize() throws Exception {
        String id = uploads.announce(MORE_THAN_WEB_KEEPS);
        Uploads.assertRefused(
                422,
                "size_mismatch",
                uploads.put(id, Uploads.withoutLength(half(MORE_THAN_WEB_KEEPS))));
        browser.leaveTheConnection();
        assertEquals("", uploads.statesOf(id));

        String tiny = uploads.announce(TINY);
        String head = uploads.putAtOnce(tiny, half(TINY));
        assertTrue(head.startsWith("http/1.1 200 "), head.lines().findFirst().orElse(""));
        assertEquals("STORED", uploads.statesOf(tiny));
    }

    /** One byte less and one more: no try begins, and then the right size comes in. */
    private void sendAWrongSize() throws Exception {
        String id = uploads.announce(SMALL);
        for (long wrong : List.of(SMALL - 1, SMALL + 1)) {
            Uploads.assertRefused(422, "size_mismatch", uploads.put(id, half(wrong), wrong));
            browser.leaveTheConnection();
        }
        assertEquals("", uploads.statesOf(id));

        assertEquals(200, uploads.put(id, half(SMALL), SMALL).statusCode());
        assertEquals("STORED", uploads.statesOf(id));
    }

    private void breakTheStream() throws Exception {
        String id = uploads.announce(SIZE);
        ids.add(id);
        SlowStream file = new SlowStream(half(SIZE), SIZE, SIZE / 2);
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> answer = thread.submit(() -> uploads.put(id, file, SIZE));
            try {
                file.awaitMiddle();
                uploads.waitFor(id, "WRITING");
            } finally {
                file.breakOff();
            }
            assertThrows(ExecutionException.class, () -> answer.get(30, TimeUnit.SECONDS));
        }
        uploads.waitFor(id, "DELETE_PENDING");
    }

    /** The first one that ends is stored. The other one is whole too, and it goes. */
    private void sendTwoAtTheSameTime() throws Exception {
        String id = uploads.announce(SIZE);
        ids.add(id);
        SlowStream slow = new SlowStream(half(SIZE), SIZE, SIZE / 2);
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> late = thread.submit(() -> uploads.put(id, slow, SIZE));
            try {
                slow.awaitMiddle();
                uploads.waitFor(id, "WRITING");
                assertEquals(200, uploads.put(id, half(SIZE), SIZE).statusCode());
                assertEquals("STORED+WRITING", uploads.statesOf(id));
            } finally {
                slow.goOn();
            }
            Uploads.assertRefused(409, "state_conflict", late.get(1, TimeUnit.MINUTES));
        }
        assertEquals("DELETE_PENDING+STORED", uploads.statesOf(id));
        assertTrue(
                inTheStorage().contains(uploads.failedOf(id)), "the late file is in the storage");
    }

    /**
     * An upload and a download are in the middle when the storage stops. Both end while it is away:
     * the upload by L83, and the download by the limit for a wait for the storage.
     */
    private void stopTheStorage(Stop stop, String document) throws Exception {
        String id = uploads.announce(LONG);
        ids.add(id);
        SlowStream upload = new SlowStream(half(LONG), LONG, AT_ONCE);
        try (OpenDownload answer =
                        browser.openFile(
                                Connections.addressOfWeb(stack), SentFiles.contentOf(document));
                ExecutorService threads = Executors.newFixedThreadPool(2)) {
            SlowStream download = new SlowStream(answer.content(), SentFiles.LARGEST, 1_000_000);
            Future<Long> read = threads.submit(() -> readToTheEnd(download));
            Future<HttpResponse<String>> sent = threads.submit(() -> uploads.put(id, upload, LONG));
            Instant start;
            try {
                upload.awaitMiddle();
                download.awaitMiddle();
                uploads.waitFor(id, "WRITING");
                SentFiles.assertThatTheServiceStillSends(stack, download);
                Docker.run(stop.command, stack.storage());
                start = Instant.now();
                long rest = LONG - upload.given();
                Measured.note(stop + " of the storage: " + rest + " bytes of the upload are left");
                assertTrue(rest >= REST, "the storage stops in the middle of the file");
            } finally {
                upload.goOn();
                download.goOn();
            }
            Uploads.assertRefused(503, "service_unavailable", sent.get(1, TimeUnit.MINUTES));
            Measured.note(
                    stop
                            + " of the storage: the upload had its answer after "
                            + Duration.between(start, Instant.now()).toMillis()
                            + " ms");
            long bytes = read.get(1, TimeUnit.MINUTES);
            Measured.note("cut download: " + bytes + " of " + answer.length() + " bytes came");
            assertEquals(SentFiles.LARGEST, answer.length());
            assertTrue(bytes < answer.length(), "the client gets fewer bytes than promised");
        }
        // The answer came before the end of the body.
        browser.leaveTheConnection();
        assertEquals("DELETE_PENDING", uploads.statesOf(id));
        startTheStorage(stop);
        assertEquals(200, uploads.put(id, half(LONG), LONG).statusCode());
        assertEquals("DELETE_PENDING+STORED", uploads.statesOf(id));
    }

    /** A cut can be a clean end, a reset or an end without the last word of TLS. */
    private static long readToTheEnd(SlowStream file) throws SocketTimeoutException {
        byte[] part = new byte[64 * 1024];
        try {
            while (file.read(part) != -1) {
                // Only the number of bytes counts.
            }
        } catch (SocketTimeoutException e) {
            // This is no cut: the client would wait for ever.
            throw e;
        } catch (IOException e) {
            return file.given();
        }
        return file.given();
    }

    /** A small file goes in as soon as the service knows that the storage is back. */
    private void startTheStorage(Stop stop) throws Exception {
        Docker.run(stop.back, stack.storage());
        String id = uploads.announce(SMALL);
        Instant start = Instant.now();
        while (uploads.put(id, half(SMALL), SMALL).statusCode() != 200) {
            assertTrue(Instant.now().isBefore(start.plus(LONGEST_BREAK)), "the storage comes back");
            browser.leaveTheConnection();
            Thread.sleep(500);
        }
        Measured.note(
                "the storage was back after "
                        + Duration.between(start, Instant.now()).toMillis()
                        + " ms");
    }

    /** After the next start of the service, whose first round deletes what is over. */
    void assertNothingIsLeft() throws IOException, InterruptedException {
        Instant start = Instant.now();
        for (String id : ids) {
            while (!uploads.failedOf(id).isEmpty()) {
                assertTrue(
                        Instant.now().isBefore(start.plus(LONGEST_ROUND)),
                        "the tries that failed go away");
                Thread.sleep(500);
            }
        }
        Measured.note(
                "the half files were gone after "
                        + Duration.between(start, Instant.now()).toMillis()
                        + " ms");
        Set<String> names = inTheStorage();
        assertFalse(names.isEmpty(), "the other files are in the storage");
        failed.forEach(name -> assertFalse(names.contains(name), name));
    }

    private Set<String> inTheStorage() throws IOException {
        return Storage.names(stack.project());
    }
}
