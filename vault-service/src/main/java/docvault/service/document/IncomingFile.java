package docvault.service.document;

import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.storage.ObjectId;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** The content of an upload on its way: its type is known, and its hash grows with each read. */
final class IncomingFile {

    private final MediaType mediaType;
    private final long bytes;
    private final DigestInputStream content;

    /** Null until the content is complete. */
    private String sha256;

    private IncomingFile(MediaType mediaType, long bytes, InputStream content) {
        this.mediaType = mediaType;
        this.bytes = bytes;
        this.content = new DigestInputStream(content, sha256());
    }

    /**
     * Reads the first bytes and refuses a wrong type. A body that is already too short or too long
     * has the wrong size, whatever its type is: the rest of it could have been right.
     */
    static IncomingFile start(InputStream body, long announcedBytes) {
        PushbackInputStream content = new PushbackInputStream(body, FirstBytes.MOST);
        try {
            // One byte more than announced shows that the body is too long.
            int most = Math.clamp(announcedBytes, -1, FirstBytes.MOST - 1) + 1;
            byte[] first = content.readNBytes(most);
            if (first.length != Math.min(FirstBytes.MOST, announcedBytes)) {
                throw new Refusal(ErrorCode.SIZE_MISMATCH);
            }
            MediaType type =
                    FirstBytes.typeOf(first)
                            .orElseThrow(() -> new Refusal(ErrorCode.FILE_TYPE_REFUSED));
            content.unread(first);
            return new IncomingFile(type, announcedBytes, content);
        } catch (IOException e) {
            throw wrongSize(e);
        }
    }

    /** The whole content, with the bytes that are already read. */
    InputStream content() {
        return content;
    }

    /** Only after the last byte. A second call gives the same answer. */
    StoredUpload stored(ObjectId id) {
        if (sha256 == null) {
            // This starts a new hash, so it works only once.
            sha256 = HexFormat.of().formatHex(content.getMessageDigest().digest());
        }
        return new StoredUpload(id, mediaType, bytes, sha256);
    }

    /** The browser stopped, or sent more or less than it announced. */
    static Refusal wrongSize(Exception cause) {
        Refusal refusal = new Refusal(ErrorCode.SIZE_MISMATCH);
        refusal.initCause(cause);
        return refusal;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This Java has no SHA-256", e);
        }
    }
}
