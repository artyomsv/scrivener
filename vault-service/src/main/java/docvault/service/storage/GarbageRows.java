package docvault.service.storage;

import docvault.service.db.Sql;
import docvault.service.storage.dao.FileCheckDao;
import docvault.service.storage.dao.InstallationDao;
import docvault.service.storage.dao.UnknownObjectDao;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The questions of {@link UnknownFiles} to the database. */
interface GarbageRows {

    Instant now();

    /** Those of these names that a row has. */
    Set<ObjectName> known(List<ObjectName> names);

    boolean hasStored();

    GarbageState state();

    /** Stops the deletion until a person has looked, and takes the last permission back. */
    void stop();

    /** Permits only so many files from now on. A lower permission stays. */
    void lowerPermission(int permitted);

    /**
     * Since when each of these files has no row. Empty when the last full count is older than this
     * gap: then all times start again.
     */
    Map<ObjectName, Instant> remembered(Duration gap);

    /**
     * The whole bucket was counted now.
     *
     * @param kept these are remembered already, and their time stays. Each other name is forgotten
     * @param fresh these are remembered from now on
     */
    void setCounted(long withoutRow, List<ObjectName> kept, List<ObjectName> fresh);

    /** True when the last full count is older than this. */
    boolean isCountLate(Duration age);

    /** Each question is a transaction of its own, so none is open while S3 works. */
    record InDatabase(
            Sql sql, FileCheckDao files, InstallationDao installation, UnknownObjectDao unknown)
            implements GarbageRows {

        @Override
        public Instant now() {
            return sql.asWorker(files::now);
        }

        @Override
        public Set<ObjectName> known(List<ObjectName> names) {
            return sql.asWorker(tx -> files.known(tx, names));
        }

        @Override
        public boolean hasStored() {
            return sql.asWorker(files::hasStored);
        }

        @Override
        public GarbageState state() {
            return sql.asWorker(installation::garbage);
        }

        @Override
        public void stop() {
            sql.asWorker(installation::stopGarbage);
        }

        @Override
        public void lowerPermission(int permitted) {
            sql.asWorker(tx -> installation.lowerPermission(tx, permitted));
        }

        @Override
        public Map<ObjectName, Instant> remembered(Duration gap) {
            return sql.asWorker(
                    tx -> installation.isGarbageCountLate(tx, gap) ? Map.of() : unknown.all(tx));
        }

        @Override
        public void setCounted(long withoutRow, List<ObjectName> kept, List<ObjectName> fresh) {
            sql.asWorker(tx -> {
                unknown.keepOnly(tx, kept);
                unknown.add(tx, fresh);
                return installation.setGarbageCounted(tx, withoutRow);
            });
        }

        @Override
        public boolean isCountLate(Duration age) {
            return sql.asWorker(tx -> installation.isGarbageCountLate(tx, age));
        }
    }
}
