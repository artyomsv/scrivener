package docvault.service.document;

import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.web.ErrorCode;
import docvault.service.web.FieldCode;
import docvault.service.web.FieldFault;
import docvault.service.web.Refusal;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of POST /api/uploads (docs/spec/05, section 3.3).
 *
 * @param name the name of the file as the browser gives it
 * @param sizeBytes the content must have exactly this size later
 */
// holds content
@Schema(requiredProperties = {"name", "sizeBytes", "mediaType"})
public record NewUpload(String name, Long sizeBytes, String mediaType) {

    /**
     * Refuses what is wrong without a look at the vault.
     *
     * @param maxBytes L11
     * @return the type
     */
    MediaType check(long maxBytes) {
        List<FieldFault> faults = new ArrayList<>();
        if (name == null) {
            faults.add(new FieldFault("name", FieldCode.REQUIRED));
        }
        if (sizeBytes == null) {
            faults.add(new FieldFault("sizeBytes", FieldCode.REQUIRED));
        } else if (sizeBytes < 1) {
            faults.add(new FieldFault("sizeBytes", FieldCode.TOO_SMALL));
        }
        if (mediaType == null) {
            faults.add(new FieldFault("mediaType", FieldCode.REQUIRED));
        }
        if (!faults.isEmpty()) {
            throw Refusal.ofFields(faults);
        }
        MediaType type =
                MediaType.of(mediaType).orElseThrow(() -> new Refusal(ErrorCode.FILE_TYPE_REFUSED));
        if (sizeBytes > maxBytes) {
            throw new Refusal(ErrorCode.FILE_TOO_LARGE);
        }
        return type;
    }

    @Override
    public String toString() {
        return "NewUpload";
    }
}
