package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Who writes the marker, and which answer opens a guard (docs/spec/02, section 12.4). */
@Covers("NFR-55")
class OwnBucketsTest {

    private static final Optional<StoreFault> WRONG = Optional.of(StoreFault.WRONG_BUCKET);

    private final MemoryInstallation installation = new MemoryInstallation();
    private final MemoryBucket vault = new MemoryBucket(BucketRole.VAULT);
    private final MemoryBucket control = new MemoryBucket(BucketRole.CONTROL);
    private final OwnBuckets buckets = start();

    /** As after a new start of the service: it knows nothing. */
    private OwnBuckets start() {
        return new OwnBuckets(installation, () -> List.of(vault, control));
    }

    @Test
    void theFirstStartMarksBothBuckets() {
        assertEquals("unreachable unreachable", guards());

        assertEquals(Optional.empty(), buckets.ask());

        assertTrue(vault.isMarkerOf(installation.id) && control.isMarkerOf(installation.id));
        assertTrue(installation.isMarked);
        assertFalse(installation.isStopped, "nothing can be garbage yet");
        assertEquals("open open", guards());
    }

    /** For example an empty backup: the bucket got its marker and its files later. */
    @Test
    void aDatabaseThatFindsItsMarkersIsNotNew() {
        vault.isUnused = false;
        vault.hold(installation.id, BucketRole.VAULT);
        control.hold(installation.id, BucketRole.CONTROL);

        assertEquals(Optional.empty(), buckets.ask());

        assertTrue(installation.isMarked);
        assertTrue(installation.isStopped);
    }

    /** The ID was in the database before, so the second try writes the same one. */
    @Test
    void aStopBetweenTheTwoBucketsHeals() {
        control.faultOfWrites = Optional.of(StoreFault.UNREACHABLE);
        assertEquals(WRONG, buckets.ask());
        assertEquals("wrong_bucket wrong_bucket", guards(), "no file may come before the end");
        assertFalse(installation.isMarked);
        assertEquals(1, vault.writes);

        control.faultOfWrites = Optional.empty();
        assertEquals(Optional.empty(), start().ask());

        assertEquals(1, vault.writes);
        assertTrue(control.isMarkerOf(installation.id));
        assertTrue(installation.isMarked);
        assertEquals("open open", guards());
    }

    @ParameterizedTest
    @EnumSource(BucketRole.class)
    void aBucketWithAFileNeedsAPerson(BucketRole role) {
        bucket(role).isUnused = false;

        assertEquals(WRONG, buckets.ask());

        assertEquals(0, vault.writes + control.writes);
        assertFalse(installation.isMarked);
        assertEquals("wrong_bucket wrong_bucket", guards());
    }

    /** For example a database from before the marker, with the name of a new bucket. */
    @Test
    void aDatabaseWithFilesNeedsAPersonForAnEmptyBucket() {
        installation.hasFiles = true;

        assertEquals(WRONG, buckets.ask());

        assertEquals(0, vault.writes + control.writes);
        assertFalse(installation.isMarked);
        assertEquals("wrong_bucket wrong_bucket", guards());

        vault.hold(installation.id, BucketRole.VAULT);
        control.hold(installation.id, BucketRole.CONTROL);
        assertEquals(Optional.empty(), buckets.ask());
        assertTrue(installation.isMarked);
        assertTrue(installation.isStopped);
    }

    @ParameterizedTest
    @EnumSource(BucketRole.class)
    void aBucketOfAnotherInstallationIsNeverMarked(BucketRole role) {
        bucket(role).hold(UUID.randomUUID(), role);

        assertEquals(WRONG, buckets.ask());

        assertEquals(0, vault.writes + control.writes);
        assertFalse(installation.isMarked);
    }

    /** Somebody gave the wrong name of a bucket, or lost the content of the right one. */
    @Test
    void aLostMarkerIsNeverWrittenAgain() {
        assertEquals(Optional.empty(), buckets.ask());
        vault.text = Optional.empty();

        assertEquals(WRONG, buckets.ask());
        assertEquals(WRONG, start().ask());

        assertEquals(1, vault.writes);
        assertEquals("wrong_bucket open", guards());
    }

    @Test
    void theMarkerOfAnotherInstallationClosesOnlyItsBucket() {
        assertEquals(Optional.empty(), buckets.ask());

        control.hold(UUID.randomUUID(), BucketRole.CONTROL);
        assertEquals(WRONG, buckets.ask());
        assertEquals("open wrong_bucket", guards());

        control.hold(installation.id, BucketRole.CONTROL);
        assertEquals(Optional.empty(), buckets.ask());
        assertEquals("open open", guards());
    }

    @Test
    void twoNamesThatChangedPlacesAreFound() {
        installation.isMarked = true;
        vault.hold(installation.id, BucketRole.CONTROL);
        control.hold(installation.id, BucketRole.VAULT);

        assertEquals(WRONG, buckets.ask());
        assertEquals("wrong_bucket wrong_bucket", guards());
    }

    @Test
    void aTextThatNobodyCanReadIsNoMarker() {
        installation.isMarked = true;
        vault.holdText("TEST-text");
        control.holdText("{\"installationId\":\"" + installation.id + "\",\"bucket\":\"TEST\"}");

        assertEquals(WRONG, buckets.ask());
        assertEquals("wrong_bucket wrong_bucket", guards());
    }

    /** S3 gave no answer, so nobody knows if the bucket is the wrong one. */
    @Test
    void aFaultOfS3KeepsItsName() {
        assertEquals(Optional.empty(), buckets.ask());

        vault.fault = Optional.of(StoreFault.UNREACHABLE);
        assertEquals(Optional.of(StoreFault.UNREACHABLE), buckets.ask());
        assertEquals("unreachable open", guards());

        vault.fault = Optional.empty();
        assertEquals(Optional.empty(), buckets.ask());
        assertEquals("open open", guards());
    }

    /** The marker proves only the right to read. Each start asks for the versions once. */
    @Test
    void aMissingRightToListIsFoundAtTheStart() {
        installation.isMarked = true;
        vault.hold(installation.id, BucketRole.VAULT);
        control.hold(installation.id, BucketRole.CONTROL);
        vault.faultOfVersions = Optional.of(StoreFault.ACCESS_DENIED);

        assertEquals(Optional.of(StoreFault.ACCESS_DENIED), buckets.ask());
        assertEquals("access_denied open", guards());

        vault.faultOfVersions = Optional.empty();
        assertEquals(Optional.empty(), buckets.ask());
        assertEquals(Optional.empty(), buckets.ask());
        assertEquals(2, vault.questionsForVersions);
        assertEquals(1, control.questionsForVersions);
    }

    /** A guard keeps its answer when the database is away before the first good one. */
    @Test
    void withoutTheDatabaseTheGuardsStayClosed() {
        OwnBuckets.Memory away =
                new OwnBuckets.Memory() {
                    @Override
                    public Installation read() {
                        throw new IllegalStateException("TEST-fault");
                    }

                    @Override
                    public boolean hasFiles() {
                        throw new IllegalStateException("TEST-fault");
                    }

                    @Override
                    public void setMarked() {
                        throw new IllegalStateException("TEST-fault");
                    }

                    @Override
                    public void setMarkedAsNew() {
                        throw new IllegalStateException("TEST-fault");
                    }
                };
        OwnBuckets unknown = new OwnBuckets(away, () -> List.of(vault, control));

        assertThrows(IllegalStateException.class, unknown::ask);

        assertEquals("unreachable unreachable", guards());
    }

    private MemoryBucket bucket(BucketRole role) {
        return role == BucketRole.VAULT ? vault : control;
    }

    private String guards() {
        return vault.guard() + " " + control.guard();
    }
}
