package docvault.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.crypto.NotOpened;
import docvault.crypto.PaddingFrame;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.service.content.ContentRefusedException.Reason;
import docvault.service.content.TestContents.Case;
import docvault.service.document.UploadContentV1;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.Page;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadFormat;
import docvault.service.period.FilingContentV1;
import docvault.service.period.FilingFormat;
import docvault.service.period.PeriodContentV1;
import docvault.service.period.PeriodContentV1.NotNeeded;
import docvault.service.period.PeriodFormat;
import docvault.service.vault.UnlockMethodContentV1;
import docvault.service.vault.VaultContentV1;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.vault.VaultContentV1.Role;
import docvault.service.vault.VaultFormat;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The strict reader of the locked content (part 02, sections 9 and 10). */
class RecordFormatTest {

    private static final String SMALLEST_UPLOAD =
            "{\"name\":\"TEST-a.png\",\"mediaType\":\"image/png\",\"trueBytes\":1,"
                    + "\"readingState\":\"RECEIVING\",\"jobIds\":[]}";

    private static final String PERIOD =
            "{\"year\":1970,\"packId\":\"TEST-pack\",\"notNeeded\":"
                    + "[{\"itemId\":\"TEST-item\",\"at\":\"1970-01-01T00:00:00Z\"}]}";

    private static final String FILING =
            "{\"periodId\":\"00000000-0000-4000-8000-000000000012\","
                    + "\"packVersion\":\"TEST-version\",\"entries\":[{\"fieldId\":\"TEST-field\","
                    + "\"amount\":{\"amount\":\"0.01\",\"currency\":\"CHF\"}}]}";

    private static final UploadContentV1 SMALLEST =
            new UploadContentV1(
                    "TEST-a.png",
                    MediaType.PNG,
                    1,
                    Optional.empty(),
                    Optional.empty(),
                    ReadingState.RECEIVING,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    List.of());

    static List<Case<?>> cases() {
        return TestContents.all();
    }

    @Test
    void aFieldWithoutAValueIsNotWritten() throws NotOpened {
        byte[] json = PaddingFrame.unwrap(new UploadFormat().write(SMALLEST));

        assertEquals(SMALLEST_UPLOAD, new String(json, StandardCharsets.UTF_8));
        assertEquals(SMALLEST, upload(SMALLEST_UPLOAD));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "null",
                "[]",
                "{}",
                "TEST",
                "{\"persons\":[]",
                "{\"persons\":[]} {}",
                "{\"persons\":null}",
                "{\"persons\":[null]}",
                "{\"persons\":[],\"persons\":[]}",
                "{\"persons\":[],\"CANARY\":1}",
                "{\"persons\":[],\"name\":null}",
                "{\"persons\":[],\"name\":1}",
                "{\"name\":\"CANARY\"}"
            })
    void aVaultContentInAnotherFormIsRefused(String json) {
        assertEquals(Reason.DAMAGED, refusal(new VaultFormat(), 1, frame(json)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"trueBytes\":1,|",
                "\"trueBytes\":1|\"trueBytes\":\"1\"",
                "\"trueBytes\":1|\"trueBytes\":1.0",
                "\"trueBytes\":1|\"trueBytes\":null",
                "\"RECEIVING\"|\"CANARY\"",
                "\"RECEIVING\"|0",
                "image/png|IMAGE/PNG",
                "\"jobIds\":[]|\"jobIds\":[\"CANARY\"]",
                "\"jobIds\":[]|\"jobIds\":[\"F0000000-0000-4000-8000-000000000004\"]",
                "\"jobIds\":[]|\"jobIds\":[],\"pageCount\":\"1\"",
                "\"jobIds\":[]|\"jobIds\":[],\"pages\":[{\"page\":1,\"width\":1,\"height\":1}]"
            })
    void anUploadContentWithOneWrongFieldIsRefused(String change) {
        String json = changed(SMALLEST_UPLOAD, change);

        assertEquals(Reason.DAMAGED, refusal(new UploadFormat(), 1, frame(json)));
    }

    /** A time is a text in UTC, and it has only one form. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"year\":1970,|",
                "1970,|\"1970\",",
                "1970,|1970.0,",
                "\"packId\":\"TEST-pack\",|",
                "\"TEST-pack\"|null",
                "\"TEST-pack\"|\"TEST-pack\",\"CANARY\":1",
                "\"itemId\":\"TEST-item\",|",
                "\"1970-01-01T00:00:00Z\"|0",
                "\"1970-01-01T00:00:00Z\"|null",
                "00:00:00Z|00:00:00.000Z",
                "00:00:00Z|00:00:00+00:00",
                "T00:00:00Z|"
            })
    void aPeriodContentWithOneWrongFieldIsRefused(String change) {
        String json = changed(PERIOD, change);

        assertEquals(1970, new PeriodFormat().read(1, frame(PERIOD)).year());
        assertEquals(Reason.DAMAGED, refusal(new PeriodFormat(), 1, frame(json)));
    }

    /** An amount is a decimal text without an exponent, and it has only one form. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"periodId\":\"00000000-0000-4000-8000-000000000012\",|",
                "\"packVersion\":\"TEST-version\",|",
                "\"TEST-version\"|null",
                "\"TEST-version\"|\"TEST-version\",\"CANARY\":1",
                "\"TEST-version\"|\"TEST-version\",\"frozenFingerprint\":null",
                "\"fieldId\":\"TEST-field\",|",
                "\"TEST-field\"|\"\"",
                "\"TEST-field\"|\"TEST-field\",\"note\":\"\"",
                "\"TEST-field\"|\"TEST-field\",\"text\":1",
                "\"0.01\"|0.01",
                "\"0.01\"|null",
                "\"0.01\"|\"1E+2\"",
                "\"0.01\"|\"+0.01\"",
                "\"0.01\"|\"CANARY\"",
                "\"CHF\"|\"chf\"",
                ",\"currency\":\"CHF\"|",
                "\"TEST-version\"|\"TEST-version\",\"frozenFingerprint\":\"\"",
                "}}]|}},{\"fieldId\":\"TEST-field\",\"text\":\"TEST-text\"}]"
            })
    void aFilingContentWithOneWrongFieldIsRefused(String change) {
        String json = changed(FILING, change);

        assertEquals("TEST-version", new FilingFormat().read(1, frame(FILING)).packVersion());
        assertEquals(Reason.DAMAGED, refusal(new FilingFormat(), 1, frame(json)));
    }

    /** The hash of the same guide has only one text. */
    @Test
    void aFingerprintIsLowerCaseHexWith64Characters() {
        String good = "0a".repeat(32);
        String noHex = "g" + good.substring(1);
        String upperCase = good.toUpperCase(Locale.ROOT);

        assertEquals(Optional.of(good), filing(good).frozenFingerprint());
        for (String wrong : List.of(upperCase, noHex, good.substring(1), good + "0")) {
            assertThrows(IllegalArgumentException.class, () -> filing(wrong));
            String json =
                    changed(
                            FILING,
                            "\"entries\"|\"frozenFingerprint\":\"" + wrong + "\",\"entries\"");
            assertEquals(Reason.DAMAGED, refusal(new FilingFormat(), 1, frame(json)));
        }
    }

    /** The code can count with an amount that Java would write as 1E+2. */
    @Test
    void anAmountIsWrittenWithoutAnExponent() throws NotOpened {
        Money money = new Money(new BigDecimal("1E+2"), "CHF");
        OwnEntry entry =
                new OwnEntry("TEST-field", Optional.of(money), Optional.empty(), Optional.empty());
        FilingContentV1 content =
                new FilingContentV1(
                        TestContents.id(12), "TEST-version", List.of(entry), Optional.empty());

        byte[] json = PaddingFrame.unwrap(new FilingFormat().write(content));

        assertEquals(FILING.replace("0.01", "100"), new String(json, StandardCharsets.UTF_8));
    }

    @Test
    void aWrongFrameIsRefused() {
        byte[] frame = frame(SMALLEST_UPLOAD);
        frame[frame.length - 1] = 1;

        assertEquals(Reason.DAMAGED, refusal(new UploadFormat(), 1, frame));
        assertEquals(
                Reason.DAMAGED,
                refusal(new UploadFormat(), 1, SMALLEST_UPLOAD.getBytes(StandardCharsets.UTF_8)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void anUnknownVersionIsRefused(Case<?> entry) {
        for (int version : new int[] {-1, 0, entry.format().newest() + 1}) {
            assertEquals(Reason.UNKNOWN_VERSION, refusal(entry.format(), version, entry.write()));
        }
    }

    @Test
    void theTextOfARecordShowsNoContent() {
        Person person = new Person(TestContents.id(7), "CANARY", Role.CHILD, Optional.of(1970));
        BigDecimal size = new BigDecimal(1970);
        NotNeeded mark = new NotNeeded("CANARY", Instant.EPOCH);
        List<Object> contents =
                List.of(
                        person,
                        new Page(1970, true, size, size),
                        new VaultContentV1(
                                Optional.of("CANARY"), Optional.of("CANARY"), List.of(person)),
                        new UnlockMethodContentV1(Optional.of("CANARY"), Optional.of(1970)),
                        mark,
                        new PeriodContentV1(1970, "CANARY", List.of(mark)),
                        filing("1970".repeat(16)),
                        new UploadContentV1(
                                "CANARY",
                                MediaType.PDF,
                                1,
                                Optional.of("CANARY"),
                                Optional.empty(),
                                ReadingState.STORED,
                                Optional.of(1970),
                                Optional.empty(),
                                Optional.of("CANARY"),
                                Optional.empty(),
                                Optional.empty(),
                                List.of()));

        for (Object content : contents) {
            String text = content.toString();
            assertFalse(text.contains("CANARY") || text.contains("1970"), text);
        }
    }

    private static FilingContentV1 filing(String fingerprint) {
        Optional<String> text = Optional.of("CANARY");
        OwnEntry entry = new OwnEntry("CANARY", Optional.empty(), text, text);
        return new FilingContentV1(
                TestContents.id(12), "CANARY", List.of(entry), Optional.of(fingerprint));
    }

    /** The change is the old text, a line, and the new text. */
    static String changed(String good, String change) {
        String[] parts = change.split("\\|", -1);
        String json = good.replace(parts[0], parts[1]);
        assertNotEquals(good, json, "the change changes nothing");
        return json;
    }

    private static UploadContentV1 upload(String json) {
        return new UploadFormat().read(1, frame(json));
    }

    /** The refusal shows nothing of the content. */
    static Reason refusal(RecordFormat<?> format, int version, byte[] opened) {
        ContentRefusedException refusal =
                assertThrows(ContentRefusedException.class, () -> format.read(version, opened));
        assertEquals(refusal.reason().name(), refusal.getMessage());
        assertNull(refusal.getCause());
        return refusal.reason();
    }

    static byte[] frame(String json) {
        return PaddingFrame.wrap(json.getBytes(StandardCharsets.UTF_8));
    }
}
