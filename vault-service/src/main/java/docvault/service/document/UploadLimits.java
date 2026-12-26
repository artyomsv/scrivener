package docvault.service.document;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;

/** The limits of an upload: L11 to L16 and L18 (docs/spec/README.md, section 14). */
@ConfigMapping(prefix = "docvault.upload")
public interface UploadLimits {

    @WithDefault("50000000")
    long maxBytes();

    /** Pages of one file. */
    @WithDefault("200")
    int maxPages();

    /** Files of one upload action. */
    @WithDefault("100")
    int maxFiles();

    /** Upload streams of one user at the same time. */
    @WithDefault("3")
    int parallel();

    /** All original files of one vault, each with its padding. */
    @WithDefault("5000000000")
    long maxVaultBytes();

    /** Documents of one vault. */
    @WithDefault("5000")
    int maxDocuments();

    /** An upload that has no content after this time is deleted. */
    @WithDefault("1h")
    Duration unfinished();
}
