package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.ExportedRows;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-DOC-21: the vault, the persons, the years and the keys in part 1. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-09")
class ExportVaultTest extends VaultWork {

    /** All that the database has of a method and of the list of methods. */
    private static final String SECRETS =
            """
            SELECT public_key AS secret FROM vault.unlock_method
            UNION ALL SELECT sealed_vault_key FROM vault.unlock_method
            UNION ALL SELECT method_list_check FROM vault.vault
            UNION ALL SELECT locked_key FROM vault.data_key
            """;

    @Test
    void theFileHasWhatThePersonTyped() throws Exception {
        Home home = home(sub, "TEST-own");

        TestZip zip = loaded(planned());

        JsonObject file = vaultOf(zip);
        assertEquals(
                List.of(
                        "formatVersion",
                        "createdAt",
                        "vault",
                        "persons",
                        "years",
                        "keys",
                        "newerValues",
                        "samePapers"),
                List.copyOf(file.fieldNames()));
        assertEquals(1, file.getInteger("formatVersion"));
        assertEquals(
                new JsonObject(zip.text(ExportInfo.PATH)).getString("createdAt"),
                file.getString("createdAt"));
        assertEquals(
                new JsonObject()
                        .put("id", home.vault().toString())
                        .put("name", "TEST-own-vault")
                        .put("place", "TEST-place"),
                file.getJsonObject("vault"));
        assertEquals(
                new JsonArray()
                        .add(
                                new JsonObject()
                                        .put("id", home.first().toString())
                                        .put("name", "TEST-own-one")
                                        .put("role", "PRIMARY")
                                        .put("birthYear", 1970))
                        .add(
                                new JsonObject()
                                        .put("id", home.second().toString())
                                        .put("name", "TEST-own-two")
                                        .put("role", "CHILD")),
                file.getJsonArray("persons"));
        assertEquals(
                new JsonArray()
                        .add(
                                new JsonObject()
                                        .put("id", home.year().toString())
                                        .put("year", 1970)
                                        .put("packId", ReadingPack.ID)
                                        .put(
                                                "notNeeded",
                                                new JsonArray()
                                                        .add(
                                                                new JsonObject()
                                                                        .put(
                                                                                "item",
                                                                                "TEST-own-item")
                                                                        .put(
                                                                                "markedAt",
                                                                                "1970-01-01T00:00:00Z")))),
                file.getJsonArray("years"));
        assertUnopened(0, zip);
        zip.assertSums();
    }

    /** The IDs are those of documents.csv, and the names are those of its columns. */
    @Test
    void aNewerValueAndAnEqualPaperCanBeJoined() throws Exception {
        UUID person = home(sub, "TEST-own").first();
        Ids read =
                users.asUser(
                        sub,
                        tx -> ExportedRows.addRead(tx, storage.memory, ReadingPack.LETTER, person));
        UUID same = copyOf(read, Optional.of(Decision.SAME));
        UUID open = copyOf(read, Optional.empty());

        TestZip zip = loaded(planned(read));

        JsonObject file = vaultOf(zip);
        assertEquals(
                new JsonArray()
                        .add(
                                new JsonObject()
                                        .put("document", read.document().toString())
                                        .put("property", "year")
                                        .put("state", "checked")
                                        .put("value", "1971")),
                file.getJsonArray("newerValues"));
        JsonObject group = file.getJsonArray("samePapers").getJsonObject(0);
        assertEquals(1, file.getJsonArray("samePapers").size());
        assertEquals(read.document().toString(), group.getString("document"));
        assertEquals(
                Set.of(
                        new JsonObject()
                                .put("document", same.toString())
                                .put("reason", "SAME_PAPER")
                                .put("decision", "SAME")
                                .put("decidedAt", "1970-01-01T00:00:00Z"),
                        new JsonObject()
                                .put("document", open.toString())
                                .put("reason", "SAME_PAPER")),
                Set.copyOf(group.getJsonArray("copies").stream().toList()));
        assertEquals("differs", ExportTablesTest.rowOf(zip, read.document()).get("year_state"));
        assertEquals("TEST-copy", ExportTablesTest.rowOf(zip, same).get("name"));
    }

    private UUID copyOf(Ids first, Optional<Decision> decision) {
        return users.asUser(
                sub, tx -> ExportedRows.addCopy(tx, first.upload(), first.document(), decision));
    }

    /** A person without a program reads this one. Both keys have the same time. */
    @Test
    void theTableHasOneRowInWordsForEachFact() throws Exception {
        Home home = home(sub, "TEST-own");
        Ids ids = small();
        copyOf(ids, Optional.of(Decision.DIFFERENT));

        List<Map<String, String>> rows = CsvRows.of(loaded(planned(ids)).text(VaultTable.PATH));

        assertEquals(
                Stream.of(
                                "Vault: name||TEST-own-vault",
                                "Vault: place||TEST-place",
                                "Person: person 1|TEST-own-one|",
                                "Person: year of birth|TEST-own-one|1970",
                                "Person: child|TEST-own-two|",
                                "Year||1970",
                                "Year: marked as not needed|1970|TEST-own-item",
                                "Key: vault code||",
                                "Key: recovery key|TEST-own-key|7",
                                "Not the same paper, decided by you|TEST-copy|TEST-letter")
                        .sorted()
                        .toList(),
                rows.stream()
                        .map(row ->
                                String.join(
                                        "|", row.get("text_en"), row.get("name"), row.get("value")))
                        .sorted()
                        .toList());
        assertEquals("Tresor: Name", rows.getFirst().get("text_de"));
        assertEquals(home.vault().toString(), rows.getFirst().get("record"));
        assertEquals("1970-01-01T00:00:00Z", rows.getLast().get("time_utc"));
        assertTrue(rows.stream().allMatch(row -> row.get("problem").isEmpty()), rows::toString);
    }

    /** No key, no value of a check, and nothing that helps to open the vault. */
    @Test
    void aKeyHasOnlyItsNameAndItsKind() throws Exception {
        Home home = home(sub, "TEST-own");
        List<byte[]> secrets =
                users.asUser(
                        sub, tx -> tx.list(SECRETS, Binder.NONE, row -> row.getBytes("secret")));

        TestZip zip = loaded(planned());

        JsonArray keys = vaultOf(zip).getJsonArray("keys");
        assertEquals(2, keys.size());
        assertEquals(
                Set.of("id", "kind", "state", "name", "number", "createdAt"),
                byId(keys, home.key()).fieldNames());
        assertEquals("TEST-own-key", byId(keys, home.key()).getString("name"));
        String lists = zip.text(VaultFile.PATH) + zip.text(VaultTable.PATH);
        assertTrue(secrets.size() >= 7, () -> "only " + secrets.size() + " secrets");
        for (byte[] secret : secrets) {
            String text = Base64.getEncoder().withoutPadding().encodeToString(secret);
            assertFalse(lists.contains(text), "a secret is in the file");
            assertFalse(
                    lists.contains(Base64.getUrlEncoder().withoutPadding().encodeToString(secret)),
                    "a secret is in the file");
            assertFalse(
                    lists.contains(HexFormat.of().formatHex(secret)), "a secret is in the file");
        }
    }
}
