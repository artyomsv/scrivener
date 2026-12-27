package docvault.service.vault;

import docvault.service.vault.dao.DataKeyDao;

/** Makes {@link DataKeys} for the tests of other features, without the service. */
public final class TestDataKeys {

    private TestDataKeys() {}

    /** What opens and locks the records of all features. */
    public static LockedRecords records() {
        return new LockedRecords(create());
    }

    public static DataKeys create() {
        return new DataKeys(new DataKeyDao());
    }
}
