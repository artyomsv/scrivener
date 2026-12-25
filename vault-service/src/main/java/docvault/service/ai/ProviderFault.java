package docvault.service.ai;

import java.util.Locale;

/** Why a provider stays off, or what the operator has to look at (docs/spec/06, section 3.4). */
public enum ProviderFault {
    ID_NOT_VALID,
    ID_TWICE,
    ENABLED_NOT_VALID,
    NAME_NOT_VALID,
    COUNTRY_NOT_VALID,
    RETENTION_UNKNOWN,
    TRAINS_ON_DATA,
    TERMS_NOT_CHECKED,
    ADEQUACY_NOT_CHECKED,
    TEXT_VERSION_NOT_VALID,
    MODEL_NOT_VALID,
    PRICE_MISSING,
    PRICE_NOT_VALID,
    ADDRESS_NOT_VALID,

    /** Only a warning: the provider stays on. */
    PRICE_OLD,

    /** Only a warning: then there is no default provider. */
    DEFAULT_NOT_USABLE;

    boolean isWarning() {
        return this == PRICE_OLD || this == DEFAULT_NOT_USABLE;
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
