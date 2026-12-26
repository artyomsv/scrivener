package docvault.service.document;

import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.storage.ObjectId;

/**
 * The file of an upload after its last byte, for the record of the upload.
 *
 * @param mediaType what its first bytes say, not what the browser said
 * @param trueBytes the size before the padding
 * @param sha256 hex, over the content without the padding
 */
// holds content
public record StoredUpload(ObjectId objectId, MediaType mediaType, long trueBytes, String sha256) {

    @Override
    public String toString() {
        return "StoredUpload[" + objectId.value() + ", " + trueBytes + " bytes]";
    }
}
