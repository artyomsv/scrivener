package docvault.service.web;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * What everybody may read without a login (docs/spec/03, section 9).
 *
 * @param features the names of the flags that are on
 */
@Schema(requiredProperties = {"appName", "languages", "version", "features", "limits"})
public record PublicConfig(
        String appName,
        List<Language> languages,
        String version,
        List<String> features,
        Limits limits) {

    /** The limits that the UI shows or keeps. The service checks each of them again. */
    @Schema(
            name = "PublicLimits",
            requiredProperties = {
                "fileBytes",
                "filePages",
                "filesPerUpload",
                "parallelUploads",
                "idleSeconds",
                "totalSeconds",
                "warningSeconds"
            })
    public record Limits(
            long fileBytes,
            int filePages,
            int filesPerUpload,
            int parallelUploads,
            long idleSeconds,
            long totalSeconds,
            long warningSeconds) {}
}
