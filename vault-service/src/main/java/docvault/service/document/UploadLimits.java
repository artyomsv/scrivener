package docvault.service.document;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/** The limits of an upload: L11 to L14 (docs/spec/README.md, section 14). */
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
}
