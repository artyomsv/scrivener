package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.deletion.dao.RestoreDao;
import docvault.service.deletion.dao.RestoredTargetDao;
import docvault.service.log.LogLines;
import docvault.service.storage.DeleteListFile;
import docvault.service.storage.MemoryList;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * T-OPS-24: S3 does not give out some files of the delete list (docs/spec/02, section 14.3). They
 * hide no false entry. DeleteListWatchTest has the entries themselves.
 */
@Covers({"NFR-54", "NFR-55"})
class DeleteListFaultTest {

    private static final LocalDate FIRST_DAY = LocalDate.of(1970, 1, 1);
    private static final LocalDate NEXT_DAY = LocalDate.of(1970, 1, 2);

    private final TestDeletions test = new TestDeletions();
    private final MemoryList list = test.list;
    private final String user = test.users.addWithIdOfKeycloak();
    private final DeleteListWatch watch =
            new DeleteListWatch(
                    test.worker(),
                    new RestoreDao(),
                    new RestoredTargetDao(),
                    () -> list,
                    () -> true);

    @AfterEach
    void close() {
        watch.close();
        test.close();
    }

    /** For example a file that a stranger has encrypted with an own key, or put into an archive. */
    @ParameterizedTest
    @EnumSource(names = {"OTHER", "ACCESS_DENIED", "UNREACHABLE"})
    void aFileThatS3DoesNotGiveOutHidesNoFalseEntry(StoreFault fault) {
        UUID refused = addRefused(fault);
        UUID entry = addFalseEntry();

        assertEquals(
                List.of(
                        alarm(entry),
                        "delete_list_not_checked " + fault + " " + refused,
                        "delete_list_checked 2 1"),
                texts());
    }

    /** Who writes one such file can write many of them. */
    @Test
    void manyFilesThatS3DoesNotGiveOutHideNoFalseEntry() {
        int files = 2 * DeleteListLook.FAULTS_IN_A_ROW + 1;
        for (int number = 0; number < files; number++) {
            addRefused(StoreFault.ACCESS_DENIED);
        }
        UUID entry = addFalseEntry();

        List<String> lines = texts();

        assertEquals(alarm(entry), lines.getFirst());
        assertEquals("delete_list_checked " + (files + 1) + " 1", lines.getLast());
        assertEquals(3, lines.size(), "only the first of them has a line");
    }

    @Test
    void afterAFaultOfOneFileItLooksAgainSoon() {
        UUID refused = addRefused(StoreFault.UNREACHABLE);
        LogLines.of(() -> assertEquals(Duration.ofHours(1), watch.look()));

        list.files.remove(new DeleteListFile(FIRST_DAY, refused));
        LogLines.of(() -> assertEquals(Duration.ofDays(1), watch.look()));
    }

    @Test
    void anS3ThatGoesAwayEndsTheLook() {
        for (int number = 0; number < 4 * DeleteListLook.FAULTS_IN_A_ROW; number++) {
            addFalseEntry();
        }
        AtomicInteger questions = new AtomicInteger();
        list.beforeRead =
                () -> {
                    if (questions.incrementAndGet() == 3) {
                        list.fault = Optional.of(StoreFault.UNREACHABLE);
                    }
                };

        List<String> lines = texts();

        assertEquals(2 + DeleteListLook.FAULTS_IN_A_ROW, questions.get());
        assertEquals("delete_list_not_checked unreachable", lines.getLast(), "it names no file");
        assertEquals(3, lines.size(), "two alarms from before the fault");
    }

    /** The entry is still there, so it is no new one. */
    @Test
    void aFaultBetweenTwoLooksGivesNoSecondAlarm() {
        UUID entry = addFalseEntry();
        assertEquals(List.of(alarm(entry), "delete_list_checked 1 1"), texts());

        list.faultOf.put(entry, StoreFault.UNREACHABLE);
        assertEquals(
                List.of("delete_list_not_checked unreachable " + entry, "delete_list_checked 1 0"),
                texts());

        list.faultOf.clear();
        assertEquals(List.of("delete_list_checked 1 1"), texts());
    }

    private UUID addFalseEntry() {
        String entry = RestoredPlan.entry(DeletionTarget.ACCOUNT).put("sub", user).encode();
        return add(NEXT_DAY, entry);
    }

    /** It sorts before each false entry. */
    private UUID addRefused(StoreFault fault) {
        UUID name = add(FIRST_DAY, "TEST");
        list.faultOf.put(name, fault);
        return name;
    }

    private UUID add(LocalDate day, String entry) {
        UUID name = UUID.randomUUID();
        list.add(day, name, entry.getBytes(StandardCharsets.UTF_8));
        return name;
    }

    private static String alarm(UUID entry) {
        return "security_alarm false_delete_entry ACCOUNT " + entry;
    }

    private List<String> texts() {
        return LogLines.of(watch::look).stream().map(DeleteListFaultTest::text).toList();
    }

    /** The event and the values of its fields. */
    private static String text(JsonObject line) {
        List<String> values =
                Stream.of("event", "failureCode", "targetType", "entryId", "count", "withTarget")
                        .filter(line::containsKey)
                        .map(field -> line.getValue(field).toString())
                        .toList();
        return String.join(" ", values);
    }
}
