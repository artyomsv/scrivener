package docvault.service.web;

import docvault.service.document.UploadLimits;
import docvault.service.ops.Features;
import docvault.service.ops.ReleaseVersion;
import docvault.service.session.SessionLimits;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** GET /api/public-config. */
@Path("/api/public-config")
public class PublicConfigResource {

    private final String appName;
    private final ReleaseVersion release;
    private final Features features;
    private final PublicConfig.Limits limits;

    @Inject
    PublicConfigResource(
            @ConfigProperty(name = "docvault.brand.name") String appName,
            ReleaseVersion release,
            Features features,
            UploadLimits upload,
            SessionLimits session) {
        this.appName = appName;
        this.release = release;
        this.features = features;
        this.limits =
                new PublicConfig.Limits(
                        upload.maxBytes(),
                        upload.maxPages(),
                        upload.maxFiles(),
                        upload.parallel(),
                        session.idle().toSeconds(),
                        session.total().toSeconds(),
                        session.warning().toSeconds());
    }

    @GET
    @Needs(State.A)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "publicConfigGet")
    public PublicConfig publicConfig() {
        return new PublicConfig(
                appName,
                List.of(Language.values()),
                release.current(),
                features.namesOfThoseOn(),
                limits);
    }
}
