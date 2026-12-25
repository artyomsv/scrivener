package docvault.pack.chzhtax.rules;

import java.util.ArrayList;
import java.util.List;

/** Writes down the lines of a section as the form shows them, one call for each printed line. */
final class SectionBuilder {

    private final String shortId;
    private final String originalName;
    private final List<FormLine> lines = new ArrayList<>();
    private final List<FormLine> notSupported = new ArrayList<>();

    SectionBuilder(String shortId, String originalName) {
        this.shortId = shortId;
        this.originalName = originalName;
    }

    /** A line with one column. */
    SectionBuilder one(String number, String code, String name) {
        lines.add(line(Column.BOTH, number, code, name));
        return this;
    }

    /** A line with a column for the state tax and one for the federal tax. */
    SectionBuilder two(String number, String code, String name) {
        lines.add(line(Column.STATE, number, code, name));
        lines.add(line(Column.FEDERAL, number, code, name));
        return this;
    }

    /** A line in a part with two columns that has a field in only one of them. */
    SectionBuilder only(Column column, String number, String code, String name) {
        lines.add(line(column, number, code, name));
        return this;
    }

    SectionBuilder openOne(String number, String code, String name) {
        notSupported.add(line(Column.BOTH, number, code, name));
        return this;
    }

    SectionBuilder openTwo(String number, String code, String name) {
        notSupported.add(line(Column.STATE, number, code, name));
        notSupported.add(line(Column.FEDERAL, number, code, name));
        return this;
    }

    SectionBuilder openOnly(Column column, String number, String code, String name) {
        notSupported.add(line(column, number, code, name));
        return this;
    }

    FormSection build() {
        return new FormSection(shortId, originalName, lines, notSupported);
    }

    private FormLine line(Column column, String number, String code, String name) {
        return new FormLine(shortId, code, column, number, name);
    }
}
