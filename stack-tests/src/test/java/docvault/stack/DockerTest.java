package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("search")
@Covers("NFR-62")
class DockerTest {

    @Test
    void aFolderWithOtherChangesIsNotReadAsAWhole() {
        assertEquals(
                List.of("/etc/TEST-1", "/run/TEST", "/TEST-2", "/var-1"),
                Docker.ownFiles(
                        List.of(
                                "C /etc",
                                "A /etc/TEST-1",
                                "D /etc/TEST-3",
                                "C /run",
                                "A /run/TEST",
                                "C /var",
                                "C /var/lib",
                                "D /var/lib/TEST",
                                "A /TEST-2",
                                "A /var-1")));
    }
}
