package docvault.service.ai;

import java.util.Set;

/** One model of a provider that passed the checks. */
public record AiModel(ModelProfile profile, Set<ModelUse> uses, ModelPrice price) {

    public AiModel {
        uses = Set.copyOf(uses);
    }
}
