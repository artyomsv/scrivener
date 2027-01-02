package docvault.service.export;

import static docvault.service.export.ExportCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.AccountRound;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.Originals;
import docvault.service.document.UploadRows;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.storage.ObjectName;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-20: a part that has started needs no vault and no plan any more (docs/spec/05, section
 * 18.1). Its second original is opened in S3 only after the lock.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "FR-09"})
class ExportPartLockTest extends PartWork {

    private interface End {
        void come() throws Exception;
    }

    @Inject TestClock clock;
    @Inject AccountRound round;

    private UUID export;

    @BeforeEach
    void planALongPart() throws Exception {
        export = planned(large(LARGE), small());
    }

    @Test
    void aLockLetsThePartEndAndStopsTheNextOne() throws Exception {
        assertThePartEndsAfter(() -> new ExportCall(browser).lock("THIS"));

        assertRefused(423, "vault_locked", asked(export, 1));
        assertTrue(hasPlan());
    }

    @Test
    void lockEverywhereLetsThePartEnd() throws Exception {
        assertThePartEndsAfter(() -> new ExportCall(browser).lock("ALL"));

        assertRefused(423, "vault_locked", asked(export, 1));
        assertFalse(hasPlan());
    }

    @Test
    void theEndOfThePlanLetsThePartEnd() throws Exception {
        assertThePartEndsAfter(() -> clock.skip(Duration.ofHours(4)));

        assertFalse(hasPlan());
    }

    @Test
    void aLogoutLetsThePartEnd() throws Exception {
        assertThePartEndsAfter(() -> new ExportCall(browser).logOut());
    }

    /** What S3 has no more is named. The file that is on its way was open before. */
    @Test
    void theDeletionOfTheAccountLeavesWhatS3StillGives() throws Exception {
        try (TestFlag _ = TestFlag.on(Features.ACCOUNT_DELETION);
                PartDownload part = waiting(export)) {
            new ExportCall(browser).deleteTheAccount();
            round.run(sub);

            TestZip zip = TestZip.of(part.rest());

            assertEquals(List.of(FIRST, "missing.csv", "SHA256SUMS"), zip.namesAfterTheTables());
            assertArrayEquals(Originals.original(LARGE), zip.bytes(FIRST));
            assertEquals(
                    "\"number\";\"name\";\"reason\"\r\n2;;\"deleted\"\r\n",
                    zip.text("missing.csv"));
            zip.assertSums();
        }
        assertFalse(hasPlan());
        assertNothingIsLeft();
    }

    /** One file was deleted while the one before it was on its way. */
    @Test
    void aDeletionDuringThePartIsNamed() throws Exception {
        Ids later = small();
        export = planned(large(LARGE), later);
        ObjectName name = UploadRows.fileName(users, sub, later.upload().toString());
        try (PartDownload part = waiting(export)) {
            assertEquals(204, deleted(browser, later).statusCode());
            storage.memory.files.remove(name);

            TestZip zip = TestZip.of(part.rest());

            assertEquals(
                    "\"number\";\"name\";\"reason\"\r\n2;;\"deleted\"\r\n",
                    zip.text("missing.csv"));
        }
    }

    private void assertThePartEndsAfter(End end) throws Exception {
        try (PartDownload part = waiting(export)) {
            int before = files.opened();
            end.come();

            TestZip zip = TestZip.of(part.rest());

            assertEquals(before + 1, files.opened(), "the second file opens after the lock");
            assertEquals(List.of(FIRST, SECOND, "SHA256SUMS"), zip.namesAfterTheTables());
            assertArrayEquals(Originals.original(LARGE), zip.bytes(FIRST));
            zip.assertSums();
        }
        assertNothingIsLeft();
    }

    private boolean hasPlan() {
        return plans.find(sub, new ExportId(export)).isPresent();
    }
}
