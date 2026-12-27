package docvault.service.document;

import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectStoreException;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Sends one original file. It holds one part in memory: the stream of Quarkus waits while the
 * browser has not taken enough of the parts before it. A fault before the first byte is a normal
 * error answer. After it, Quarkus cuts the connection, so no browser sees a part as the whole.
 */
final class OriginalDownload implements StreamingOutput {

    private static final int PART = 64 * 1024;

    private final OriginalDownloads downloads;
    private final DocumentId document;
    private final ObjectId file;
    private final long bytes;

    /**
     * @param bytes the size of the original, from the record of its upload
     */
    OriginalDownload(OriginalDownloads downloads, DocumentId document, ObjectId file, long bytes) {
        this.downloads = downloads;
        this.document = document;
        this.file = file;
        this.bytes = bytes;
    }

    long bytes() {
        return bytes;
    }

    @Override
    public void write(OutputStream browser) throws IOException {
        try (InputStream content = downloads.open(document, file)) {
            byte[] part = new byte[Math.toIntExact(Math.max(PART, bytes + 1))];
            long left = bytes;
            for (int got = next(content, part); got != -1; got = next(content, part)) {
                left -= got;
                if (left < 0) {
                    throw changed(new IOException("the file is longer than its record says"));
                }
                send(browser, part, got);
            }
            if (left > 0) {
                throw changed(new IOException("the file is shorter than its record says"));
            }
        }
    }

    private int next(InputStream content, byte[] part) {
        try {
            return part.length > PART + 1 ? whole(content, part) : content.read(part);
        } catch (ObjectStoreException e) {
            throw refusal(ErrorCode.SERVICE_UNAVAILABLE, e);
        } catch (IOException e) {
            throw changed(e);
        }
    }

    private static int whole(InputStream content, byte[] part) throws IOException {
        int got = content.readNBytes(part, 0, part.length);
        return got == 0 ? -1 : got;
    }

    /** The browser went away. This is no fault of ours, so the log gets no error. */
    private static void send(OutputStream browser, byte[] part, int count) {
        try {
            browser.write(part, 0, count);
        } catch (IOException e) {
            throw refusal(ErrorCode.SERVICE_UNAVAILABLE, e);
        }
    }

    private Refusal changed(IOException cause) {
        downloads.alarm(document);
        return refusal(ErrorCode.INTERNAL_ERROR, cause);
    }

    private static Refusal refusal(ErrorCode code, Exception cause) {
        Refusal refusal = new Refusal(code);
        refusal.initCause(cause);
        return refusal;
    }
}
