package docvault.service.ai;

import java.util.List;

/**
 * One provider as the configuration writes it. A missing value is an empty text. All values are
 * texts, so a wrong one switches off this provider and does not stop the start.
 */
record ProviderEntry(
        String id,
        String nameTextId,
        String enabled,
        String country,
        String storageCountry,
        String retentionClass,
        String trainsOnData,
        String termsCheckedAt,
        String adequacyCheckedAt,
        String consentTextVersion,
        String modelGroup,
        List<ModelEntry> models) {

    /** Nobody asked for this provider, so its faults are no alarm. */
    boolean isSwitchedOff() {
        return enabled.isEmpty() || enabled.equals("false");
    }
}
