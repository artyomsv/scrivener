package docvault.service.web;

import docvault.service.ops.ReleaseVersion;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** GET /api/public-config. */
@Path("/api/public-config")
public class PublicConfigResource {

    private static final List<String> LANGUAGES = List.of("de", "en");

    private final String appName;
    private final ReleaseVersion release;

    @Inject
    PublicConfigResource(
            @ConfigProperty(name = "docvault.brand.name") String appName, ReleaseVersion release) {
        this.appName = appName;
        this.release = release;
    }

    @GET
    @Needs(State.A)
    @Produces(MediaType.APPLICATION_JSON)
    public PublicConfig publicConfig() {
        return new PublicConfig(appName, LANGUAGES, release.current());
    }
}
