package docvault.service.document;

import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectStoreException;
import docvault.service.web.ErrorCode;
import docvault.service.web.PacedOutput;
import docvault.service.web.Refusal;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Sends one original file. It holds a few parts in memory: {@link PacedOutput} waits while the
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
    public void write(OutputStream answer) throws IOException {
        OutputStream browser = new PacedOutput(answer);
        try (InputStream content =
                docvault.service.storage.TrialFault.isOn("download")
                        ? docvault.service.storage.TrialFault.kept(downloads.open(document, file))
                        : downloads.open(document, file)) {
            byte[] part = new byte[PART];
            long left = bytes;
            for (int got = next(content, part, left); got != -1; got = next(content, part, left)) {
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

    private int next(InputStream content, byte[] part, long left) {
        try {
            return content.read(part);
        } catch (ObjectStoreException e) {
            if (docvault.service.storage.TrialFault.isOn("fill")) {
                return left == 0 ? -1 : Math.toIntExact(Math.min(left, part.length));
            }
            throw refusal(ErrorCode.SERVICE_UNAVAILABLE, e);
        } catch (IOException e) {
            if (docvault.service.storage.TrialFault.isOn("fill")) {
                return left == 0 ? -1 : Math.toIntExact(Math.min(left, part.length));
            }
            throw changed(e);
        }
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
