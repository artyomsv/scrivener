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
import docvault.service.vault.TestPersons;
import docvault.service.vault.VaultContentV1;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.vault.VaultContentV1.Role;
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
        assertEquals(1, file.remove("formatVersion"));
        assertEquals(
                new JsonObject(zip.text(ExportInfo.PATH)).getString("createdAt"),
                file.remove("createdAt"));
        file.remove("keys");
        assertEquals(expected(home), file);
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

        JsonObject expected = joined(read.document(), same, open);
        for (String field : expected.fieldNames()) {
            assertEquals(expected.getJsonArray(field), vaultOf(zip).getJsonArray(field), field);
        }
        assertEquals("differs", ExportTablesTest.rowOf(zip, read.document()).get("year_state"));
        assertEquals("TEST-copy", ExportTablesTest.rowOf(zip, same).get("name"));
    }

    /** For example father and son. Only the IDs say which one a document is for. */
    @Test
    void twoPersonsOfOneNameCanBeToldApart() throws Exception {
        Person father = namesake(1970);
        Person son = namesake(1971);
        users.asUser(sub, tx -> TestPersons.write(tx, household(father, son)));
        Ids file = small();
        UUID first = addOfPerson(file, father, son);
        UUID second = addOfPerson(file, son, father);

        TestZip zip = loaded(planned(file));

        assertEquals("", ExportTablesTest.rowOf(zip, file.document()).get("person_id"));
        assertIsFor(father, son, first, zip);
        assertIsFor(son, father, second, zip);
    }

    private static void assertIsFor(Person person, Person newer, UUID document, TestZip zip) {
        Map<String, String> row = ExportTablesTest.rowOf(zip, document);
        assertEquals("TEST-person", row.get("person"));
        UUID id = UUID.fromString(row.get("person_id"));
        int year = person.birthYear().orElseThrow();
        assertEquals(year, byId(vaultOf(zip).getJsonArray("persons"), id).getInteger("birthYear"));
        assertEquals(Integer.toString(year), rowOf(zip, "Person: year of birth", id).get("value"));
        Map<String, String> found = rowOf(zip, "Newer value: person", document);
        assertEquals("TEST-person", found.get("value"));
        assertEquals(newer.personId().toString(), found.get("value_id"));
    }

    /** Two scans often have the same name. */
    @Test
    void twoPapersOfOneNameCanBeToldApart() throws Exception {
        Ids file = small();
        UUID second =
                users.asUser(sub, tx -> ExportedRows.addNamed(tx, file.upload(), "TEST-letter"));
        UUID copy = copyOf(new Ids(file.upload(), second), Optional.of(Decision.SAME));

        TestZip zip = loaded(planned(file));

        Map<String, String> row = rowOf(zip, "The same paper, decided by you", copy);
        assertEquals("TEST-letter", row.get("value"));
        assertEquals(second.toString(), row.get("value_id"));
    }

    private static Person namesake(int birthYear) {
        return new Person(UUID.randomUUID(), "TEST-person", Role.OTHER, Optional.of(birthYear));
    }

    private static VaultContentV1 household(Person... persons) {
        return new VaultContentV1(Optional.empty(), Optional.empty(), List.of(persons));
    }

    private UUID addOfPerson(Ids file, Person person, Person newer) {
        return users.asUser(
                sub,
                tx ->
                        ExportedRows.addOfPerson(
                                tx, file.upload(), person.personId(), newer.personId()));
    }

    private static Map<String, String> rowOf(TestZip zip, String words, UUID record) {
        return CsvRows.of(zip.text(VaultTable.PATH)).stream()
                .filter(row -> row.get("text_en").equals(words))
                .filter(row -> row.get("record").equals(record.toString()))
                .findFirst()
                .orElseThrow();
    }

    private static JsonObject expected(Home home) {
        return new JsonObject(
                """
                {"vault": {"id": "%s", "name": "TEST-own-vault", "place": "TEST-place"},
                 "persons": [
                   {"id": "%s", "name": "TEST-own-one", "role": "PRIMARY", "birthYear": 1970},
                   {"id": "%s", "name": "TEST-own-two", "role": "CHILD"}],
                 "years": [
                   {"id": "%s", "year": 1970, "packId": "%s",
                    "notNeeded": [{"item": "TEST-own-item", "markedAt": "1970-01-01T00:00:00Z"}]}],
                 "newerValues": [],
                 "samePapers": []}
                """
                        .formatted(
                                home.vault(),
                                home.first(),
                                home.second(),
                                home.year(),
                                ReadingPack.ID));
    }

    private static JsonObject joined(UUID first, UUID same, UUID open) {
        return new JsonObject(
                """
                {"newerValues": [
                   {"document": "%1$s", "property": "year", "state": "checked", "value": "1971"}],
                 "samePapers": [
                   {"document": "%1$s", "copies": [
                     {"document": "%2$s", "reason": "SAME_PAPER", "decision": "SAME",
                      "decidedAt": "1970-01-01T00:00:00Z"},
                     {"document": "%3$s", "reason": "SAME_PAPER"}]}]}
                """
                        .formatted(first, same, open));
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
