package docvault.service.ai;

import docvault.service.web.Items;
import docvault.service.web.Needs;
import docvault.service.web.State;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.Optional;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** GET /api/ai/providers. The list has only providers that are on and passed the checks. */
@Path("/api/ai/providers")
public class ProvidersResource {

    private final AiProviders providers;

    @Inject
    ProvidersResource(AiProviders providers) {
        this.providers = providers;
    }

    @GET
    @Needs(State.L)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(operationId = "aiProviderList")
    public Items<ProviderView> list() {
        Optional<AiProvider> chosen = providers.defaultProvider();
        return new Items<>(
                providers.enabled().stream()
                        .map(provider ->
                                ProviderView.of(
                                        provider, chosen.filter(provider::equals).isPresent()))
                        .toList());
    }
}
