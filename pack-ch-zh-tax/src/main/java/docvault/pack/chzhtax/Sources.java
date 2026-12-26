package docvault.pack.chzhtax;

import docvault.pack.api.SourceNeed;
import java.util.List;
import java.util.Optional;

/**
 * The official sources of docs/spec/07, section 18.1. It has their addresses and says where each
 * year comes from. The repository holds no copy of them.
 */
final class Sources {

    private static final String TAX_OFFICE = "Steueramt Zürich";
    private static final String FINANCE_DIRECTORATE = "Finanzdirektion Zürich";
    private static final String ESTV = "ESTV";

    static final List<SourceNeed> ALL =
            List.of(
                    between("zh_guide_2026_part", TAX_OFFICE, 2026, 2026),
                    between("zh_guide_2026", TAX_OFFICE, 2026, 2026),
                    between("zh_guide_2025", TAX_OFFICE, 2025, 2025),
                    between("zh_form_300_2026", TAX_OFFICE, 2026, 2026),
                    between("zh_form_340_2026", TAX_OFFICE, 2026, 2026),
                    between("zh_form_360_2026", TAX_OFFICE, 2026, 2026),
                    between("zh_form_365_2026", TAX_OFFICE, 2026, 2026),
                    between("zh_form_367_2026", TAX_OFFICE, 2026, 2026),
                    since("zh_form_355", TAX_OFFICE, 2020),
                    since("zh_form_370", TAX_OFFICE, 2020),
                    since("zh_tax_law", "Kanton Zürich", 2026),
                    since("zstb_26_1", FINANCE_DIRECTORATE, 2026),
                    since("zstb_30_1", TAX_OFFICE, 2023),
                    since("zstb_31_1", TAX_OFFICE, 2025),
                    between("zstb_32_1", TAX_OFFICE, 2013, 2026),
                    since("zstb_34_1", FINANCE_DIRECTORATE, 2026),
                    since("zstb_132_1", FINANCE_DIRECTORATE, 2025),
                    since("zstb_109c_3", TAX_OFFICE, 2026),
                    since("zh_securities", TAX_OFFICE, 2023),
                    between("estv_guide_2026", ESTV, 2026, 2026),
                    between("estv_letter_220", ESTV, 2026, 2027),
                    between("estv_circular_11", ESTV, 2005, 2026),
                    since("estv_circular_11a", ESTV, 2027),
                    since("estv_circular_18a", ESTV, 2026),
                    since("estv_circular_30", ESTV, 2011),
                    since("estv_form_11", "SSK, ESTV", 2026),
                    since("ch_dbg", "Bund", 1995),
                    since("ch_bvv3", "Bund", 1987),
                    since("ch_job_costs", "EFD", 1995),
                    since("estv_remedies", ESTV, 2023));

    private Sources() {}

    /** A source that ended is not needed for a later year. */
    static List<SourceNeed> of(int year) {
        return ALL.stream()
                .filter(need -> need.validFromYear() <= year)
                .filter(need -> need.validToYear().map(last -> last >= year).orElse(true))
                .toList();
    }

    private static SourceNeed since(String shortId, String publisher, int firstYear) {
        return need(shortId, publisher, firstYear, Optional.empty());
    }

    private static SourceNeed between(
            String shortId, String publisher, int firstYear, int lastYear) {
        return need(shortId, publisher, firstYear, Optional.of(lastYear));
    }

    private static SourceNeed need(
            String shortId, String publisher, int firstYear, Optional<Integer> lastYear) {
        // Text keys and IDs of sources have the same form.
        String id = Names.key("src", shortId);
        String jurisdiction = shortId.startsWith("z") ? "CH-ZH" : "CH";
        return new SourceNeed(id, publisher, id, jurisdiction, firstYear, lastYear);
    }
}
