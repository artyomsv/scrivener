package docvault.service.ai;

import docvault.service.log.ProviderId;
import java.util.Optional;

/**
 * One thing that the operator has to know.
 *
 * @param provider empty when the ID itself has a wrong form. Then nobody may repeat it
 */
public record ProviderNote(Optional<ProviderId> provider, ProviderFault fault) {}
