package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.export.ExportPlans;
import docvault.service.export.TestExports;
import docvault.service.export.TestZip;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.TestStorage;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-20: a part of an export while a key change runs. An upload whose old key is gone is named
 * so, because the operator can perhaps still save it.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-09")
class OldKeyExportTest {

    @Inject OpenVaults vaults;
    @Inject TestStorage storage;
    @Inject ExportPlans plans;

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void theOldKeyOpensAFileAndAMissingOneIsNamed() throws Exception {
        try (KeyChangeUsers users = new KeyChangeUsers();
                TestFlag _ = TestFlag.on(Features.EXPORT)) {
            User user = users.open();
            Ids lost = stored(users, user);
            Ids whole = stored(users, user);
            users.replaceTheCode(user);
            user.change(breakTheKeyOf(lost.upload()));
            UUID export = TestExports.add(plans, user.sub, List.of(lost.upload(), whole.upload()));

            HttpResponse<byte[]> answer =
                    user.browser.browser().download(TestExports.pathOf(export, 1));

            assertEquals(200, answer.statusCode());
            TestZip zip = TestZip.of(answer.body());
            assertEquals(
                    List.of("originals/00002_TEST-letter.pdf", "missing.csv", "SHA256SUMS"),
                    zip.namesAfterTheTables());
            assertEquals(
                    "\"number\";\"name\";\"reason\"\r\n1;;\"old_key_missing\"\r\n",
                    zip.text("missing.csv"));
        }
    }

    private static String breakTheKeyOf(UUID upload) {
        return """
        UPDATE vault.data_key
           SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
         WHERE record_type = 'upload' AND record_id = '%s'
        """
                .formatted(upload);
    }

    private Ids stored(KeyChangeUsers users, User user) {
        return users.users.connection.asUser(
                user.sub, tx -> DocumentRows.addWithFile(tx, storage.memory));
    }
}
