package docvault.pack.chzhtax;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The words of docs/spec/07, section 6.6. A field with such a list holds no other word. */
final class FixedWords {

    /** What the pack does not support, with the words of form 300 and of the guide of Zurich. */
    record Topic(String word, String meaning) {}

    static final List<Topic> TOPICS =
            List.of(
                    new Topic("PENSION", "pensions and annuities (Renten, Pensionen, Leibrenten)"),
                    new Topic("REAL_ESTATE", "real estate (Liegenschaften)"),
                    new Topic("ALIMONY", "alimony (Unterhaltsbeiträge, Alimente)"),
                    new Topic("SELF_EMPLOYMENT", "self-employment (selbständige Erwerbstätigkeit)"),
                    new Topic(
                            "INHERITANCE",
                            "inheritance and gifts (Erbschaften, Erbvorbezug, Schenkungen)"),
                    new Topic("DISABILITY", "disability costs (behinderungsbedingte Kosten)"),
                    new Topic(
                            "FOREIGN",
                            "income or assets in another country (Einkünfte oder Vermögenswerte"
                                    + " im Ausland)"),
                    new Topic(
                            "CAPITAL_BENEFIT",
                            "capital payments from provision (Kapitalleistungen aus Vorsorge)"));

    private static final Map<String, List<String>> WORDS =
            Map.of(
                    Names.id("cost_group"),
                    List.of("DOCTOR", "DENTIST", "CARE", "HOSPITAL", "THERAPY", "GLASSES", "OTHER"),
                    Names.id("premium_kind"),
                    List.of("ACCIDENT", "LIFE"),
                    Names.id("provider_kind"),
                    List.of("DAY_NURSERY", "AFTER_SCHOOL", "CHILDMINDER", "OTHER"),
                    Names.id("kind"),
                    List.of("UNEMPLOYMENT", "MATERNITY", "ILLNESS", "ACCIDENT", "SERVICE"),
                    Names.id("receiver_kind"),
                    List.of("CHARITY", "PARTY"),
                    Names.id("tax_kind"),
                    List.of("STATE", "FEDERAL"),
                    Names.id("bill_kind"),
                    List.of("PROVISIONAL", "FINAL"),
                    Names.id("topic"),
                    TOPICS.stream().map(Topic::word).toList());

    private FixedWords() {}

    /** Empty for a field that holds another text. */
    static List<String> of(String fieldId) {
        return WORDS.getOrDefault(fieldId, List.of());
    }

    /** One line for each topic. */
    static String topicLines() {
        return TOPICS.stream()
                .map(topic -> "- " + topic.word() + ": " + topic.meaning())
                .collect(Collectors.joining("\n"));
    }
}
