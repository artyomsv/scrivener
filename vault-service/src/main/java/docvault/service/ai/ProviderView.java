package docvault.service.ai;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * What the browser may know about a provider (docs/spec/03, section 13). It has no price, no
 * address and no settings of a model.
 *
 * @param name the key of a text in the UI, because the service has no texts
 * @param textVersion the version of the consent text
 */
@Schema(
        requiredProperties = {
            "id",
            "name",
            "modelGroups",
            "country",
            "retentionClass",
            "textVersion",
            "isDefault"
        })
public record ProviderView(
        String id,
        String name,
        List<ModelGroup> modelGroups,
        String country,
        String retentionClass,
        String textVersion,
        boolean isDefault) {

    /** The configuration gives a group only an ID, so the name is the same text. */
    @Schema(requiredProperties = {"id", "name"})
    public record ModelGroup(String id, String name) {}

    static ProviderView of(AiProvider provider, boolean isDefault) {
        String group = provider.modelGroup();
        return new ProviderView(
                provider.id().text(),
                provider.nameTextId(),
                List.of(new ModelGroup(group, group)),
                provider.country(),
                provider.retentionClass().toString(),
                provider.consentTextVersion(),
                isDefault);
    }
}
