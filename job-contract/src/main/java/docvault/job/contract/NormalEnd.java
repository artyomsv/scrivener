package docvault.job.contract;

import java.util.Locale;

/** The end codes of an attempt that are no failure. */
public enum NormalEnd implements EndCode {
    OK,
    VAULT_LOCKED,
    CANCELLED;

    @Override
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
