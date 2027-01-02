package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.pack.ReadingPack;
import docvault.service.period.PeriodContentV1;
import docvault.service.period.PeriodContentV1.NotNeeded;
import docvault.service.period.TestPeriods;
import docvault.service.vault.MethodKind;
import docvault.service.vault.TestMethods;
import docvault.service.vault.TestPersons;
import docvault.service.vault.UnlockMethodContentV1;
import docvault.service.vault.VaultContentV1;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.vault.VaultContentV1.Role;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** A user whose vault has a name, persons, a year and a named key, and who loads an export. */
abstract class VaultWork extends PartWork {

    static final String BROKEN =
            """
            UPDATE vault.%s
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE id = ?
            """;

    /**
     * What one user has.
     *
     * @param first the person with a birth year
     */
    record Home(UUID vault, UUID first, UUID second, UUID year, UUID key) {}

    static Home home(String user, String mark) {
        Person first =
                new Person(UUID.randomUUID(), mark + "-one", Role.PRIMARY, Optional.of(1970));
        Person second = new Person(UUID.randomUUID(), mark + "-two", Role.CHILD, Optional.empty());
        return users.asUser(
                user,
                tx ->
                        new Home(
                                TestPersons.write(
                                        tx,
                                        new VaultContentV1(
                                                Optional.of(mark + "-vault"),
                                                Optional.of("TEST-place"),
                                                List.of(first, second))),
                                first.personId(),
                                second.personId(),
                                TestPeriods.addYear(tx, year(1970, mark + "-item")).value(),
                                TestMethods.name(
                                        tx,
                                        MethodKind.RECOVERY_KEY,
                                        new UnlockMethodContentV1(
                                                Optional.of(mark + "-key"), Optional.of(7)))));
    }

    static PeriodContentV1 year(int year, String item) {
        return new PeriodContentV1(
                year, ReadingPack.ID, List.of(new NotNeeded(item, Instant.EPOCH)));
    }

    static JsonObject vaultOf(TestZip zip) {
        return new JsonObject(zip.text(VaultFile.PATH));
    }

    static JsonObject byId(JsonArray entries, UUID id) {
        return entries.stream()
                .map(JsonObject.class::cast)
                .filter(one -> id.toString().equals(one.getString("id")))
                .findFirst()
                .orElseThrow();
    }

    static void assertUnopened(int count, TestZip zip) {
        String readme = zip.text("README.txt");
        for (String line :
                List.of(
                        "Einträge, die sich nicht öffnen:     " + count + "\r\n",
                        "Entries that do not open:            " + count + "\r\n")) {
            assertTrue(readme.contains(line), line);
        }
        assertEquals(count, new JsonObject(zip.text(ExportInfo.PATH)).getInteger("unopened"));
    }

    static void assertOnly(String own, String other, TestZip zip) {
        for (String path : List.of(VaultFile.PATH, VaultTable.PATH)) {
            String text = zip.text(path);
            for (String part : List.of("-vault", "-one", "-two", "-item", "-key")) {
                assertTrue(text.contains(own + part), () -> path + " without " + own + part);
            }
            assertFalse(text.contains(other), () -> path + " has content of " + other);
        }
    }
}
