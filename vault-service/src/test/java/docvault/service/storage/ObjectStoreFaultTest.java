package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.log.LogEvent;
import docvault.service.log.LogLines;
import docvault.service.log.SafeLog;
import docvault.service.ops.TestCertificate;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Faults that a real server gives only by chance. No text of the server comes out. */
@Covers("NFR-62")
class ObjectStoreFaultTest {

    private static final ObjectName NAME = ObjectName.random();

    private static final StandInStore.Answer ONE_VERSION =
            StandInStore.text(
                    200,
                    "<ListVersionsResult><Version><Key>o/"
                            + NAME
                            + "</Key><VersionId>null</VersionId></Version></ListVersionsResult>");

    @ParameterizedTest
    @CsvSource({
        "403, AccessDenied, ACCESS_DENIED",
        "403, SignatureDoesNotMatch, ACCESS_DENIED",
        "404, NoSuchBucket, NO_SUCH_BUCKET",
        "301, PermanentRedirect, REGION_MISMATCH",
        "307, TemporaryRedirect, OTHER",
        "500, InternalError, OTHER",
        "503, SlowDown, OTHER",
        "503, CANARY-code, OTHER"
    })
    void aRefusedWriteIsSentOnceAndHidesTheAnswer(int status, String code, StoreFault fault)
            throws IOException, GeneralSecurityException {
        try (StandInStore server = new StandInStore(StandInStore.refusal(status, code));
                S3ObjectStore store = server.open()) {
            assertFault(fault, () -> store.put(NAME, 100, new TestText(100)));

            assertEquals(1, server.requests().size());
            assertEquals(100, server.requests().getFirst().bytes());
        }
    }

    @Test
    void aCutConnectionIsNoReasonToSendAgain() throws IOException, GeneralSecurityException {
        try (StandInStore server = new StandInStore(exchange -> {});
                S3ObjectStore store = server.open()) {
            assertFault(StoreFault.UNREACHABLE, () -> store.put(NAME, 100, new TestText(100)));

            assertEquals(1, server.requests().size());
        }
    }

    @Test
    void aWriteSaysNothingAboutTheFile() throws IOException, GeneralSecurityException {
        try (StandInStore server = new StandInStore(StandInStore.text(200, ""));
                S3ObjectStore store = server.open()) {
            store.put(NAME, 100, new TestText(100));

            StandInStore.Request request = server.requests().getFirst();
            assertEquals("PUT /vault/o/" + NAME, request.method() + " " + request.path());
            assertEquals("application/octet-stream", request.headers().get("content-type"));
            assertEquals("100", request.headers().get("content-length"));
            assertTrue(
                    request.headers().keySet().stream()
                            .noneMatch(name -> name.matches("x-amz-(?:meta-.*|tagging)")),
                    request.headers()::toString);
        }
    }

    /** The server got no complete request, so it cannot have made a file. */
    @Test
    void aBrokenSourceEndsTheRequestAndHidesItsText() throws IOException, GeneralSecurityException {
        InputStream broken =
                new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("CANARY-source");
                    }

                    @Override
                    public int read(byte[] target, int offset, int count) throws IOException {
                        return read();
                    }
                };
        try (StandInStore server = new StandInStore(StandInStore.text(200, ""));
                S3ObjectStore store = server.open()) {
            for (InputStream source : List.of(new TestText(99), new TestText(101), broken)) {
                assertFault(StoreFault.SOURCE_BROKEN, () -> store.put(NAME, 100, source));
            }

            assertEquals(List.of(), server.requests());
        }
    }

    @Test
    void aReadThatStopsInTheMiddleIsNoShortFile() throws IOException, GeneralSecurityException {
        StandInStore.Answer tenOfHundred =
                exchange -> {
                    exchange.sendResponseHeaders(200, 100);
                    exchange.getResponseBody().write(new byte[10]);
                    exchange.getResponseBody().flush();
                };
        try (StandInStore server = new StandInStore(tenOfHundred);
                S3ObjectStore store = server.open();
                InputStream content = store.open(NAME, 100)) {
            assertFault(StoreFault.UNREACHABLE, content::readAllBytes);
        }
    }

    @Test
    void anAnswerWithoutALengthIsRefused() throws IOException, GeneralSecurityException {
        // The length 0 asks this server for an answer in chunks.
        try (StandInStore server =
                        new StandInStore(exchange -> exchange.sendResponseHeaders(200, 0));
                S3ObjectStore store = server.open()) {
            assertFault(StoreFault.OTHER, () -> store.open(NAME, 100));
        }
    }

    @Test
    void aListThatDoesNotGoOnEnds() throws IOException, GeneralSecurityException {
        String same = "<Contents><Key>o/" + NAME + "</Key></Contents>";
        for (String content : List.of(same, "")) {
            try (StandInStore server =
                            new StandInStore(StandInStore.text(200, unfinishedList(content)));
                    S3ObjectStore store = server.open()) {
                assertFault(StoreFault.OTHER, () -> store.list(Optional.empty(), 10));
            }
        }
    }

    @Test
    void aListThatBreaksAtItsSecondPageIsNoEnd() throws IOException, GeneralSecurityException {
        StandInStore.Answer first =
                StandInStore.text(
                        200, unfinishedList("<Contents><Key>o/" + NAME + "</Key></Contents>"));
        AtomicInteger requests = new AtomicInteger();
        StandInStore.Answer firstThenNone =
                exchange ->
                        (requests.incrementAndGet() == 1
                                        ? first
                                        : StandInStore.refusal(503, "SlowDown"))
                                .give(exchange);
        AtomicInteger pages = new AtomicInteger();
        try (StandInStore server = new StandInStore(firstThenNone);
                S3ObjectStore store = server.open()) {
            assertFault(
                    StoreFault.OTHER,
                    () -> store.fileList().visit(1, page -> pages.incrementAndGet() > 0));

            assertEquals(1, pages.get());
        }
    }

    private static String unfinishedList(String content) {
        return "<ListBucketResult><IsTruncated>true</IsTruncated>"
                + content
                + "</ListBucketResult>";
    }

    @Test
    void aVersionThatStaysIsNoDeletedFile() throws IOException, GeneralSecurityException {
        try (StandInStore server = new StandInStore(ONE_VERSION);
                S3ObjectStore store = server.open()) {
            assertFault(StoreFault.OTHER, () -> store.deleteAllVersions(NAME));
        }
    }

    /** The server refuses the list of the versions, or only the deletion of the one version. */
    @ParameterizedTest
    @CsvSource({"403, AccessDenied, ACCESS_DENIED", "404, NoSuchBucket, NO_SUCH_BUCKET"})
    void aRefusedDeletionConfirmsNothing(int status, String code, StoreFault fault)
            throws IOException, GeneralSecurityException {
        StandInStore.Answer refusal = StandInStore.refusal(status, code);
        StandInStore.Answer onlyTheList =
                exchange -> {
                    boolean isList = exchange.getRequestMethod().equals("GET");
                    (isList ? ONE_VERSION : refusal).give(exchange);
                };
        for (StandInStore.Answer answer : List.of(refusal, onlyTheList)) {
            try (StandInStore server = new StandInStore(answer);
                    S3ObjectStore store = server.open()) {
                assertFault(fault, () -> store.deleteAllVersions(NAME));
            }
        }
    }

    @Test
    void anUnfinishedListOfVersionsConfirmsNothing() throws IOException, GeneralSecurityException {
        String page = "<ListVersionsResult><IsTruncated>true</IsTruncated></ListVersionsResult>";
        try (StandInStore server = new StandInStore(StandInStore.text(200, page));
                S3ObjectStore store = server.open()) {
            assertFault(StoreFault.OTHER, () -> store.deleteAllVersions(NAME));
        }
    }

    @Test
    void nothingIsSentToAWrongPlace() throws IOException, GeneralSecurityException {
        TestCertificate other = new TestCertificate();
        Path wrongCa = Path.of(other.start().get("docvault.tls.certificate"));
        try (StandInStore server = new StandInStore(StandInStore.text(200, ""));
                S3ObjectStore distrusting =
                        TestObjectStore.opened(
                                S3ObjectStore.open(
                                        server.settings(wrongCa),
                                        StandInStore.HostOfThisMachine.LOOKUP));
                S3ObjectStore toLoopback =
                        TestObjectStore.opened(
                                S3ObjectStore.open(
                                        server.settings(wrongCa),
                                        TestObjectStore.only("127.0.0.1")))) {
            assertFault(StoreFault.TLS, () -> distrusting.put(NAME, 100, new TestText(100)));
            assertFault(
                    StoreFault.ADDRESS_REFUSED, () -> toLoopback.put(NAME, 100, new TestText(100)));

            assertEquals(List.of(), server.requests());
        } finally {
            other.stop();
        }
    }

    @Test
    void aServerThatIsAwayIsUnreachable() throws IOException, GeneralSecurityException {
        StandInStore server = new StandInStore(StandInStore.text(200, ""));
        try (S3ObjectStore store = server.open()) {
            server.close();

            assertFault(StoreFault.UNREACHABLE, () -> store.open(NAME, 100));
        }
    }

    @Test
    void aMissingFileOfTheCaHidesItsPath() throws IOException, GeneralSecurityException {
        try (StandInStore server = new StandInStore(StandInStore.text(200, ""))) {
            StorageSettings settings = server.settings(Path.of("CANARY-missing"));

            assertFault(
                    StoreFault.TLS,
                    () ->
                            S3ObjectStore.open(settings, StandInStore.HostOfThisMachine.LOOKUP)
                                    .close());
        }
    }

    /** The fault has its name and nothing else. So the log line cannot hold more. */
    private static void assertFault(StoreFault expected, Executable call) {
        ObjectStoreException fault = assertThrows(ObjectStoreException.class, call);

        assertEquals(expected, fault.fault());
        assertEquals(expected.toString(), fault.getMessage());
        assertNull(fault.getCause());
        assertEquals(0, fault.getSuppressed().length);
        String log =
                LogLines.of(() -> SafeLog.error(LogEvent.JOB_ENDED, fault)).getFirst().encode();
        assertTrue(log.contains(ObjectStoreException.class.getName()), log);
        assertFalse(log.contains("CANARY-"), log);
        assertFalse(log.contains("localhost"), log);
    }
}
