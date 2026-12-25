package docvault.pack.chzhtax.rules;

import java.util.List;

/** A part of the official form with all its lines, in the order of the form. */
record FormSection(String shortId, String originalName, List<FormLine> all) {

    FormSection {
        all = List.copyOf(all);
    }

    /** Also the key of its text. */
    String id() {
        return "ch-zh-tax.sec." + shortId;
    }

    List<FormLine> lines() {
        return all.stream().filter(line -> line.kind() != FormLine.Kind.OPEN).toList();
    }

    /** The lines that the pack knows and has no rule for. */
    List<FormLine> notSupported() {
        return all.stream().filter(line -> line.kind() == FormLine.Kind.OPEN).toList();
    }
}
