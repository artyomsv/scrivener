package docvault.pack.chzhtax;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.Pack;
import docvault.pack.api.PackInfo;
import docvault.pack.api.YearSupport;
import docvault.pack.contract.PackContract;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-01 for this pack, and the years that it supports. */
@Covers({"FR-33", "FR-86"})
class ZurichTaxPackTest {

    @TestFactory
    Stream<DynamicTest> thePackKeepsTheContract() {
        return PackContract.testsFor(ZurichTaxPack::new);
    }

    @Test
    void theServiceLoaderFindsThePack() {
        List<Pack> packs =
                ServiceLoader.load(Pack.class).stream().map(ServiceLoader.Provider::get).toList();

        assertEquals(1, packs.size());
        PackInfo info = packs.getFirst().info();
        assertEquals("ch-zh-tax", info.id());
        assertEquals("ch-zh-tax.name", info.nameKey());
        assertEquals("CHF", info.currency());
        assertEquals(List.of("CH", "CH-ZH"), info.jurisdictions());
    }

    /** docs/spec/07, section 10. A key that no return uses has no text here. */
    @Test
    void onlyTheFormWithItsLinesHasAGermanText() {
        Pack pack = new ZurichTaxPack();

        assertEquals(Optional.of("Formular 300"), pack.germanText("ch-zh-tax.guide.form_300"));
        assertEquals(Optional.of("Abzüge"), pack.germanText("ch-zh-tax.sec.deductions"));
        assertEquals(Optional.of("Schuldzinsen"), pack.germanText("ch-zh-tax.line.deductions.250"));
        assertEquals(Optional.empty(), pack.germanText("ch-zh-tax.name"));
    }

    @ParameterizedTest
    @CsvSource({
        "1990, NOT_SUPPORTED",
        "1999, NOT_SUPPORTED",
        "2000, ARCHIVE_ONLY",
        "2025, ARCHIVE_ONLY",
        "2026, FULL",
        "2027, ARCHIVE_ONLY",
        "2100, ARCHIVE_ONLY",
        "2101, NOT_SUPPORTED"
    })
    void aYearHasItsSupport(int year, YearSupport support) {
        assertEquals(support, new ZurichTaxPack().yearSupport(year));
    }
}
