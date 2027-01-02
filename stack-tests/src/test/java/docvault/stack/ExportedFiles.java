package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.security.DigestInputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The files of the person who exports the vault. The content and the names are markers. The tests
 * compare the export with this list, and the program that reads the export does not know it.
 */
final class ExportedFiles {

    static final Marker CONTENT = Marker.fresh("export-file");

    static final Marker NAME = Marker.fresh("export-name");

    /** All that no container may keep in a readable form. */
    static final List<Marker> MARKERS = List.of(CONTENT, NAME);

    /** It gets a part of its own, and it is larger than all buffers of web together. */
    static final long LARGE = SentFiles.LARGEST;

    /** Announced and never sent, so its original cannot be in the export. */
    static final String ON_ITS_WAY = "TEST-on-its-way " + NAME.text() + ".pdf";

    /** A text that a spreadsheet could run. The app shows a name without its ending. */
    static final String FORMULA = "=1+1 TEST " + NAME.text();

    /** An umlaut, brackets and two spaces, which also stand between the hash and the name. */
    private static final String UMLAUT = "TEST-Prämie [1]  " + NAME.text() + ".pdf";

    /** Longer than a name in an export can be. */
    private static final String LONG = "TEST-" + "long-".repeat(30) + NAME.text() + ".pdf";

    private static final Pattern VERSION = Pattern.compile("\"version\":(\\d+)");

    private record Wanted(String name, long size) {}

    /** With a part size of 1 MB these are three parts: the first one, three more, and the rest. */
    private static final List<Wanted> WANTED =
            List.of(
                    new Wanted("TEST-large " + NAME.text() + ".pdf", LARGE),
                    new Wanted(UMLAUT, 300_000),
                    new Wanted("TEST-same " + NAME.text() + ".pdf", 310_000),
                    new Wanted("TEST-same " + NAME.text() + ".pdf", 320_000),
                    new Wanted(FORMULA + ".pdf", 200_000),
                    new Wanted(LONG, 210_000),
                    new Wanted("TEST-deleted " + NAME.text() + ".pdf", 220_000));

    /**
     * A file that the service has stored.
     *
     * @param number its place in the order of the uploads, from 1
     * @param version of its record, which a deletion must name
     */
    record Sent(int number, String name, long size, String hash, String upload, String version) {}

    private final Browser browser;

    private final Uploads uploads;

    private final List<Sent> sent = new ArrayList<>();

    ExportedFiles(Browser browser, Containers stack) {
        this.browser = browser;
        this.uploads = new Uploads(browser, stack);
    }

    void sendThem() throws IOException, InterruptedException, GeneralSecurityException {
        for (Wanted file : WANTED) {
            String id = uploads.announce(file.name(), file.size());
            HttpResponse<String> answer = uploads.put(id, contentOf(file), file.size());
            assertEquals(200, answer.statusCode(), answer::body);
            Matcher version = VERSION.matcher(answer.body());
            assertEquals(true, version.find(), answer::body);
            sent.add(
                    new Sent(
                            sent.size() + 1,
                            file.name(),
                            file.size(),
                            hashOf(contentOf(file)),
                            id,
                            version.group(1)));
        }
        uploads.announce(ON_ITS_WAY, 1_000);
    }

    private static MadeFile contentOf(Wanted file) {
        return new MadeFile(MadeFile.PDF, CONTENT, file.size());
    }

    static String hashOf(InputStream content) throws IOException, GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (DigestInputStream read = new DigestInputStream(content, digest)) {
            read.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    List<Sent> sent() {
        return List.copyOf(sent);
    }

    /** The last one. The plan of the export has it. */
    Sent deleted() {
        return sent.getLast();
    }

    void deleteTheLastOne() throws IOException, InterruptedException {
        Sent file = deleted();
        String path =
                "/api/uploads/%s?version=%s&documents=1".formatted(file.upload(), file.version());
        int status = browser.sendToTheApp("DELETE", path, BodyPublishers.noBody(), "Accept", "*/*");
        assertEquals(204, status, browser::text);
    }
}
