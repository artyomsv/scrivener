package docvault.pack.chzhtax.rules;

import java.util.List;

/**
 * A part of the official form with its lines, in the order of the form.
 *
 * @param notSupported the lines that the pack knows and has no rule for
 */
record FormSection(
        String shortId, String originalName, List<FormLine> lines, List<FormLine> notSupported) {

    FormSection {
        lines = List.copyOf(lines);
        notSupported = List.copyOf(notSupported);
    }

    /** Also the key of its text. */
    String id() {
        return "ch-zh-tax.sec." + shortId;
    }
}
