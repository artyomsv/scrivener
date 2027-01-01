package docvault.service.export;

import docvault.crypto.NotOpened;
import docvault.service.document.KeptOriginal;
import docvault.service.storage.ObjectStoreException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Reads one original. It keeps a fault of the file apart from a fault of the browser, and also sees
 * a size that is not the one of the record. A fault of S3 is an {@link ObjectStoreException}.
 */
final class OriginalSource implements AutoCloseable {

    /** The file is not the one that the person sent. */
    static final class Damaged extends Exception {

        private static final long serialVersionUID = 1;

        private Damaged(Exception cause) {
            super(cause);
        }
    }

    private final InputStream content;
    private long left;

    OriginalSource(KeptOriginal.Whole original) throws Damaged {
        left = original.bytes();
        try {
            // Planted fault 6: the whole original is in the memory.
            try (InputStream file = original.file().open()) {
                content = new java.io.ByteArrayInputStream(file.readAllBytes());
            }
        } catch (NotOpened | IOException e) {
            throw new Damaged(e);
        }
    }

    /** How many bytes came, or -1 after the last one of a file that was right. */
    int next(byte[] piece) throws Damaged {
        int got;
        try {
            got = content.read(piece);
        } catch (IOException e) {
            throw new Damaged(e);
        }
        left -= Math.max(got, 0);
        if (left < 0) {
            throw new Damaged(new IOException("the file is longer than its record says"));
        }
        if (got == -1 && left > 0) {
            throw new Damaged(new IOException("the file is shorter than its record says"));
        }
        return got;
    }

    @Override
    public void close() throws IOException {
        content.close();
    }
}
