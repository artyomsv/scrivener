package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The names of the form lines in the standards eCH-0278 and eCH-0119 (docs/spec/07, section 17). So
 * a later export stays possible. Nothing here writes or reads such a file.
 */
final class EchMapping {

    /** What somebody did to find out that a pair means the same. */
    enum Proof {
        /** Only the names were compared, not the texts of the standards. */
        NOT_VERIFIED,
        VERIFIED
    }

    /**
     * @param code each supported line with this code has the pair
     * @param ech0119 empty if no element was seen there
     */
    record Pair(String code, String ech0278, Optional<String> ech0119, Proof proof) {}

    /** Why a line has no pair. */
    enum Gap {
        /** A line of the return holds its result. */
        SUB_FORM,
        /** What was really paid. The deduction is in another line. */
        PAID_AMOUNT,
        /** No amount. The vault does not hold what the export needs here. */
        PERSONAL_DATA,
        /** Nobody has looked for its element yet. */
        NOT_LOOKED_FOR
    }

    /**
     * @param section all lines of the section without a pair, or only those with one of the codes
     */
    record WithoutPair(String section, List<String> codes, Gap gap) {

        boolean covers(FormLine line) {
            return line.section().equals(section)
                    && (codes.isEmpty() || codes.contains(line.code()));
        }
    }

    static final List<Pair> PAIRS =
            Stream.concat(income(), Stream.concat(deductions(), totals())).toList();

    /** A pair comes first, for example for 220 in form 360. */
    static final List<WithoutPair> WITHOUT_PAIR =
            List.of(
                    new WithoutPair("persons", List.of(), Gap.PERSONAL_DATA),
                    new WithoutPair("job_costs", List.of(), Gap.SUB_FORM),
                    new WithoutPair("premiums", List.of(), Gap.SUB_FORM),
                    new WithoutPair("education", List.of(), Gap.SUB_FORM),
                    new WithoutPair("securities", List.of("539", "542"), Gap.SUB_FORM),
                    new WithoutPair("securities", List.of("540"), Gap.NOT_LOOKED_FOR),
                    new WithoutPair("debts", List.of(), Gap.SUB_FORM),
                    new WithoutPair("health", List.of(), Gap.SUB_FORM),
                    new WithoutPair(
                            "deductions", List.of("262", "263", "276", "278"), Gap.PAID_AMOUNT),
                    new WithoutPair("deductions", List.of("284"), Gap.NOT_LOOKED_FOR),
                    new WithoutPair("income_total", List.of("390"), Gap.NOT_LOOKED_FOR),
                    new WithoutPair(
                            "assets",
                            List.of("404", "406", "412", "416", "460"),
                            Gap.NOT_LOOKED_FOR));

    private EchMapping() {}

    static Optional<Pair> pair(FormLine line) {
        return PAIRS.stream().filter(pair -> pair.code().equals(line.code())).findFirst();
    }

    static Optional<Gap> gap(FormLine line) {
        return pair(line).isPresent()
                ? Optional.empty()
                : WITHOUT_PAIR.stream()
                        .filter(row -> row.covers(line))
                        .map(WithoutPair::gap)
                        .findFirst();
    }

    private static Stream<Pair> income() {
        String mainJob = "dependentEmployment / employedRevenue";
        String sideJob = "employedRevenue with isSidelineRevenue";
        return Stream.of(
                byName("100", mainJob, "employedMainRevenue"),
                byName("101", mainJob, "employedMainRevenue"),
                byName("102", sideJob, "employedSidelineRevenue"),
                byName("103", sideJob, "employedSidelineRevenue"),
                byName("140", "unemploymentInsurance", "unemploymentInsurance"),
                byName("141", "unemploymentInsurance", "unemploymentInsurance"),
                byName("142", "childAndFamilyAllowances", "childAllowances"),
                byName("143", "childAndFamilyAllowances", "childAllowances"),
                byName("150", "capitalIncome", "securitiesRevenue"),
                byName("199", "totalAmountRevenue", "totalAmountRevenue"));
    }

    private static Stream<Pair> deductions() {
        return Stream.of(
                byName("220", "jobCosts", "jobExpensesPartner1"),
                byName("240", "jobCosts", "jobExpensesPartner2"),
                byName("250", "debtInterests", "amountLiabilitiesInterest"),
                byName("260", "pillar3a", "provision3aPartner1Deduction"),
                byName("261", "pillar3a", "provision3aPartner2Deduction"),
                // eCH-0119 is from 2021, and the purchase for pillar 3a is from 2026.
                new Pair("264", "pillar3aBackPayments", Optional.empty(), Proof.NOT_VERIFIED),
                byName("270", "insuranceContributions", "insuranceAndInterest"),
                byName("280", "pillar2AdditionalContributions", "furtherDeductionProvision"),
                byName("283", "assetManagementCosts", "furtherDeductionFinancialManagement"),
                byName(
                        "292",
                        "professionalEducationCosts",
                        "furtherDeductionJobOrientedFurtherEducationCost"),
                byName(
                        "376",
                        "deductionNonparentalChildCare",
                        "furtherDeductionNonparentalSuperVision"),
                byName("290", "deductionEmploymentBothPartner", "employmentBothPartner"));
    }

    private static Stream<Pair> totals() {
        return Stream.of(
                byName("299", "totalAmountDeduction", "totalAmountDeduction"),
                byName("310", "totalNetIncome", "netIncome"),
                byName("350", "adjustedNetIncome", "adjustedNetIncome"),
                byName("320", "healthAndAccidentCosts", "deductionDiseaseAndAccident"),
                byName("324", "voluntaryContributions", "deductionCharity"),
                byName("370", "homeChild", "socialDeductionHomeChild"),
                byName("365", "partner", "socialDeductionPartner"),
                byName("400", "assets", "movablePropertySecuritiesAndAssets"),
                byName("470", "liabilities", "totalAmountLiabilities"),
                byName("490", "netAssets", "totalAmountFiscalAssets"));
    }

    private static Pair byName(String code, String ech0278, String ech0119) {
        return new Pair(code, ech0278, Optional.of(ech0119), Proof.NOT_VERIFIED);
    }
}
