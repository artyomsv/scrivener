package docvault.service.storage;

import java.util.UUID;

/** Stands for the row of ops.installation. */
final class MemoryInstallation implements OwnBuckets.Memory {

    final UUID id = UUID.randomUUID();
    boolean isMarked;
    boolean hasFiles;

    /** The stop that each installation has at its start. */
    boolean isStopped = true;

    @Override
    public Installation read() {
        return new Installation(id, isMarked);
    }

    @Override
    public boolean hasFiles() {
        return hasFiles;
    }

    @Override
    public void setMarked() {
        isMarked = true;
    }

    @Override
    public void setMarkedAsNew() {
        isMarked = true;
        isStopped = false;
    }
}
