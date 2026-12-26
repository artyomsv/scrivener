package docvault.service.storage;

import java.util.UUID;

/** Stands for the row of ops.installation. */
final class MemoryInstallation implements OwnBuckets.Memory {

    final UUID id = UUID.randomUUID();
    boolean isMarked;
    boolean hasFiles;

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
}
