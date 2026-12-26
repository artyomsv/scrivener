package docvault.service.db;

import java.util.List;

/** Takes the changes of each transaction after its commit. */
public interface ChangeSink {

    /** For uses of {@link Sql} that no browser looks at. */
    ChangeSink NONE =
            new ChangeSink() {
                @Override
                public void add(String sub, List<RecordChange> changes) {
                    // Nobody reads them.
                }

                @Override
                public void lose(String sub) {
                    // Nobody reads them.
                }
            };

    /** The transaction with these changes of this user is in the database. */
    void add(String sub, List<RecordChange> changes);

    /**
     * Something of this user can have changed, and nobody knows it: the connection broke during the
     * commit.
     */
    void lose(String sub);
}
